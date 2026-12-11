package com.nuvio.app.features.family

import com.nuvio.app.features.tmdb.CoreClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlin.random.Random
import kotlin.time.TimeSource

/** This device's membership of a household. Kept only in [FamilySecureStore]. */
@Serializable
internal data class FamilyCredentials(
    val householdId: String,
    val deviceId: String,
    val secret: String,
    val role: HouseholdRole,
)

@Serializable
internal data class FamilyDeviceInfo(
    val id: String,
    val name: String,
    val kind: String,
    val role: HouseholdRole,
    val revoked: Boolean = false,
    val activeProfile: Int? = null,
    val lastSeenMs: Long = 0,
    val policy: DevicePolicy? = null,
)

@Serializable
internal data class FamilyLiveSession(
    val sessionId: String,
    val deviceId: String,
    val profileIndex: Int,
    val title: String? = null,
    val kind: String? = null,
    val startedAtMs: Long = 0,
)

@Serializable
internal data class FamilyProfileState(
    val pausedUntilMs: Long? = null,
    val pausedIndefinitely: Boolean = false,
    val downtimeUntilMs: Long? = null,
)

/** The last state the server sent, kept so restrictions keep working offline. */
@Serializable
internal data class FamilySnapshot(
    val householdName: String = "",
    val timeZone: String = "America/Toronto",
    val household: HouseholdPolicy = HouseholdPolicy(),
    val device: DevicePolicy? = null,
    val policies: Map<Int, ProfilePolicy> = emptyMap(),
    val approvals: List<ContentApproval> = emptyList(),
    val requests: List<ApprovalRequest> = emptyList(),
    val serverUsage: Map<Int, UsageTotals> = emptyMap(),
    val profileState: Map<Int, FamilyProfileState> = emptyMap(),
    val grants: Map<Int, Int> = emptyMap(),
    val today: String = "",
    val devices: List<FamilyDeviceInfo> = emptyList(),
    val live: List<FamilyLiveSession> = emptyList(),
    val lastTrustedMs: Long = 0,
    val lastSyncMs: Long = 0,
)

/** One slice of viewing waiting to be sent. Slices are idempotent on the server by (session, seq). */
@Serializable
internal data class UsageSlice(
    val sessionId: String,
    val seq: Int,
    val profileIndex: Int,
    val seconds: Int,
    val atMs: Long,
    val educational: Boolean,
    val kind: String,
    val title: String?,
    val contentKey: String?,
)

/** A parent's remote command for this device (stop, pause, lock…). */
internal data class FamilyCommand(val id: String, val kind: String, val profileIndex: Int?)

internal data class FamilyUiState(
    val available: Boolean = FamilyApi.configured,
    val credentials: FamilyCredentials? = null,
    val snapshot: FamilySnapshot = FamilySnapshot(),
    val parentUnlockedUntilMs: Long = 0,
    val offlineParentUnlock: Boolean = false,
    val syncing: Boolean = false,
    val lastError: String? = null,
    /** The recovery code from household creation, held only until the parent confirms they saved it. Never stored. */
    val pendingRecoveryCode: String? = null,
) {
    val inHousehold: Boolean get() = credentials != null
    val role: HouseholdRole? get() = credentials?.role
}

/**
 * The family state for this device: household membership, every profile's policy, approvals, requests, screen-time usage and
 * remote commands. Restrictions are decided by [ParentalPolicyEngine]; this object only supplies the facts and keeps them in
 * sync with the household (pull every 30 s while the app runs, usage pushed every 30 s while something plays).
 *
 * Migration rule: a profile with no stored policy is an unrestricted Adult profile, exactly as before this feature.
 */
internal object FamilyRepository {
    private const val KEY_CREDENTIALS = "credentials"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_PIN = "pin_verifier"
    private const val KEY_PIN_ATTEMPTS = "pin_attempts"
    private const val KEY_PENDING = "pending_usage"
    private const val KEY_LAST_PROFILE = "last_profile"
    private const val ADMIN_SESSION_MS = 10 * 60 * 1000L
    private const val OFFLINE_UNLOCK_MS = 5 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; explicitNulls = false }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val monotonic = TimeSource.Monotonic.markNow()
    val clock = TrustedClock({ CoreClock.nowMs() }, { monotonic.elapsedNow().inWholeMilliseconds })

    private val _state = MutableStateFlow(FamilyUiState())
    val state: StateFlow<FamilyUiState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<FamilyCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<FamilyCommand> = _commands.asSharedFlow()

    /** Parent session token: memory only, never stored or logged. */
    private var adminToken: String? = null
    private var pending = mutableListOf<UsageSlice>()
    private var syncJob: Job? = null
    private var started = false

    /** Seconds watched since the last break, and episodes in a row, per profile (this device only). */
    private val continuous = mutableMapOf<Int, Pair<Long, Long>>() // profile -> (seconds, lastTickMs)
    private val episodesInRow = mutableMapOf<Int, Int>()
    private val graceUsed = mutableMapOf<Int, Long>()

    fun start() {
        if (started) return
        started = true
        val creds = FamilySecureStore.read(KEY_CREDENTIALS)?.let { runCatching { json.decodeFromString<FamilyCredentials>(it) }.getOrNull() }
        val snap = FamilySecureStore.read(KEY_SNAPSHOT)?.let { runCatching { json.decodeFromString<FamilySnapshot>(it) }.getOrNull() } ?: FamilySnapshot()
        pending = FamilySecureStore.read(KEY_PENDING)?.let { runCatching { json.decodeFromString<List<UsageSlice>>(it) }.getOrNull() }?.toMutableList() ?: mutableListOf()
        clock.restore(snap.lastTrustedMs)
        _state.update { it.copy(credentials = creds, snapshot = snap) }
        syncJob = scope.launch {
            while (isActive) {
                if (_state.value.inHousehold) runCatching { sync() }
                delay(30_000)
            }
        }
        FamilySportsFilter.start()
    }

    // ------------------------------------------------------------------------------------------------------------ policy

    fun policyFor(profileIndex: Int): ProfilePolicy {
        start() // a deep link can reach playback before the app finishes starting; never decide on an unloaded state
        return _state.value.snapshot.policies[profileIndex] ?: ProfilePolicy(profileIndex = profileIndex)
    }

    /** True when nothing in the household could restrict [profileIndex] (the fast path every surface takes for adults). */
    fun isUnrestricted(profileIndex: Int): Boolean {
        start()
        val s = _state.value
        if (!s.inHousehold) return true
        val p = policyFor(profileIndex)
        val defaults = ProfilePolicy(profileIndex = profileIndex)
        val sameAsDefault = p.copy(version = 0, updatedAtMs = 0, ratingRegion = defaults.ratingRegion) == defaults
        val device = s.snapshot.device
        val deviceRules = device != null && (device.kidsOnly || device.allowedProfiles.isNotEmpty() || device.revoked)
        val state = s.snapshot.profileState[profileIndex]
        val paused = state != null && (state.pausedIndefinitely || state.pausedUntilMs != null || state.downtimeUntilMs != null)
        return sameAsDefault && s.snapshot.household.blocked.isEmpty() && !deviceRules && !paused
    }

    fun context(profileIndex: Int, surface: Surface, playingEpisode: Boolean = false, educational: Boolean = false): PolicyContext {
        val s = _state.value.snapshot
        val now = clock.nowMs()
        return PolicyContext(
            profile = policyFor(profileIndex),
            household = s.household,
            device = s.device,
            approvals = s.approvals,
            nowMs = now,
            surface = surface,
            time = if (surface == Surface.Playback) screenTime(profileIndex, playingEpisode, educational) else null,
        )
    }

    fun usageFor(profileIndex: Int): UsageTotals {
        val s = _state.value.snapshot
        val base = s.serverUsage[profileIndex] ?: UsageTotals()
        val unsent = pending.filter { it.profileIndex == profileIndex }
        val unsentTotal = unsent.filterNot { it.educational }.sumOf { it.seconds.toLong() }
        val unsentEdu = unsent.filter { it.educational }.sumOf { it.seconds.toLong() }
        val st = s.profileState[profileIndex]
        val now = clock.nowMs()
        val cont = continuous[profileIndex]?.let { (secs, last) ->
            val breakMs = policyFor(profileIndex).schedule.breakMinutes * 60_000L
            if (now - last >= breakMs) 0L else secs
        } ?: 0L
        return base.copy(
            todaySeconds = base.todaySeconds + unsentTotal,
            weekSeconds = base.weekSeconds + unsentTotal + unsentEdu,
            todayEducationalSeconds = base.todayEducationalSeconds + unsentEdu,
            grantedMinutesToday = s.grants[profileIndex] ?: 0,
            continuousSeconds = cont,
            consecutiveEpisodes = episodesInRow[profileIndex] ?: 0,
            pausedUntilMs = st?.pausedUntilMs,
            pausedIndefinitely = st?.pausedIndefinitely ?: false,
            downtimeUntilMs = st?.downtimeUntilMs,
            graceUsedSeconds = graceUsed[profileIndex] ?: 0,
        )
    }

    fun screenTime(profileIndex: Int, playingEpisode: Boolean = false, educational: Boolean = false): ScreenTimeStatus {
        val s = _state.value.snapshot
        val moment = LocalMoment.of(clock.nowMs(), s.timeZone)
        val exception = s.approvals.firstOrNull {
            val start = it.windowStartMs
            it.profileIndex == profileIndex && it.isActive(moment.epochMs) && start != null && moment.epochMs >= start
        }
        return ScreenTimeEngine.status(policyFor(profileIndex).schedule, moment, usageFor(profileIndex), playingEpisode, educational, exception)
    }

    // --------------------------------------------------------------------------------------------------------- household

    suspend fun createHousehold(name: String, pin: String, deviceName: String, timeZone: String): Result<String> = runCatching {
        ParentalPin.validate(pin)?.let { throw FamilyApiException("weak_pin") }
        val r = FamilyApi.call(
            "family_create_household",
            jsonOf("p_name" to name, "p_time_zone" to timeZone, "p_pin" to pin, "p_device_name" to deviceName, "p_device_kind" to deviceKind()),
        ).jsonObject
        val creds = FamilyCredentials(r.str("household_id")!!, r.str("device_id")!!, r.str("device_secret")!!, HouseholdRole.Owner)
        saveCredentials(creds)
        storeLocalPin(pin)
        val recovery = r.str("recovery_code")!!
        _state.update { it.copy(pendingRecoveryCode = recovery) }
        sync()
        // The parent has just chosen the PIN, so open a parent session with it: Family Center is ready to set up profiles
        // without asking for the PIN again. It locks after the usual 10 minutes, or when Family Center closes.
        unlock(pin)
        recovery
    }

    fun recoveryCodeSaved() {
        _state.update { it.copy(pendingRecoveryCode = null) }
    }

    suspend fun join(code: String, deviceName: String): Result<HouseholdRole> = runCatching {
        val r = FamilyApi.call("family_join", jsonOf("p_code" to code.trim().uppercase(), "p_device_name" to deviceName, "p_device_kind" to deviceKind())).jsonObject
        val role = json.decodeFromJsonElement(HouseholdRole.serializer(), r["role"]!!)
        val creds = FamilyCredentials(r.str("household_id")!!, r.str("device_id")!!, r.str("device_secret")!!, role)
        saveCredentials(creds)
        sync()
        role
    }

    /** Removes this device's household membership and cached state from this device only. */
    /**
     * The profile this device last switched to through the family gate. At launch the app shows the profile picker before the
     * profile repository knows which profile was active, so the exit lock is judged against this, not against "nothing".
     */
    val lastProfileIndex: Int?
        get() {
            start()
            return FamilySecureStore.read(KEY_LAST_PROFILE)?.toIntOrNull()
        }

    fun noteActiveProfile(index: Int) {
        if (!_state.value.inHousehold) return
        runCatching { FamilySecureStore.write(KEY_LAST_PROFILE, index.toString()) }
    }

    fun leaveLocally() {
        FamilySecureStore.write(KEY_CREDENTIALS, null)
        FamilySecureStore.write(KEY_SNAPSHOT, null)
        FamilySecureStore.write(KEY_PENDING, null)
        FamilySecureStore.write(KEY_PIN, null)
        FamilySecureStore.write(KEY_PIN_ATTEMPTS, null)
        FamilySecureStore.write(KEY_LAST_PROFILE, null)
        adminToken = null
        pending.clear()
        _state.value = FamilyUiState()
    }

    private fun saveCredentials(creds: FamilyCredentials) {
        FamilySecureStore.write(KEY_CREDENTIALS, json.encodeToString(creds))
        _state.update { it.copy(credentials = creds) }
    }

    private fun deviceKind(): String = "phone"

    // ------------------------------------------------------------------------------------------------------ parent unlock

    val parentUnlocked: Boolean
        get() = _state.value.parentUnlockedUntilMs > clock.nowMs()

    /** Seconds until another PIN attempt is allowed on this device, or 0. */
    fun pinLockSeconds(): Long {
        val st = pinAttempts()
        val now = clock.nowMs()
        return if (ParentalPin.isLocked(st, now)) (st.lockedUntilMs - now + 999) / 1000 else 0
    }

    /**
     * Checks the household PIN. Online, the server checks it and issues a 10-minute parent session (needed for every change).
     * Offline, the local verifier unlocks this device for 5 minutes (leave a locked profile, allow one title) but cannot change
     * household settings.
     */
    suspend fun unlock(pin: String): Result<Unit> = runCatching {
        val creds = _state.value.credentials ?: throw FamilyApiException("not_in_household")
        if (pinLockSeconds() > 0) throw FamilyApiException("locked")
        val r = try {
            FamilyApi.call("family_admin_login", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_pin" to pin)).jsonObject
        } catch (e: FamilyApiException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (r == null) {
            val verifier = localVerifier() ?: throw FamilyApiException("offline")
            val ok = ParentalPin.verify(pin, verifier)
            savePinAttempts(ParentalPin.afterAttempt(pinAttempts(), ok, clock.nowMs()))
            if (!ok) throw FamilyApiException("wrong_pin")
            _state.update { it.copy(parentUnlockedUntilMs = clock.nowMs() + OFFLINE_UNLOCK_MS, offlineParentUnlock = true) }
            return@runCatching
        }
        if (r["ok"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != true) {
            savePinAttempts(ParentalPin.afterAttempt(pinAttempts(), false, clock.nowMs()))
            throw FamilyApiException(r.str("error") ?: "wrong_pin")
        }
        savePinAttempts(PinAttemptState())
        adminToken = r.str("token")
        storeLocalPin(pin)
        _state.update { it.copy(parentUnlockedUntilMs = clock.nowMs() + ADMIN_SESSION_MS, offlineParentUnlock = false) }
    }

    fun lockParent() {
        val token = adminToken
        val creds = _state.value.credentials
        adminToken = null
        _state.update { it.copy(parentUnlockedUntilMs = 0, offlineParentUnlock = false) }
        if (token != null && creds != null) {
            scope.launch { runCatching { FamilyApi.call("family_admin_logout", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_token" to token)) } }
        }
    }

    suspend fun resetPin(recoveryCode: String, newPin: String): Result<Unit> = runCatching {
        val creds = _state.value.credentials ?: throw FamilyApiException("not_in_household")
        val r = FamilyApi.call(
            "family_reset_pin",
            jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_recovery" to recoveryCode, "p_new_pin" to newPin),
        ).jsonObject
        if (r["ok"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != true) throw FamilyApiException(r.str("error") ?: "wrong_code")
        storeLocalPin(newPin)
    }

    suspend fun changePin(newPin: String): Result<Unit> = admin("family_change_pin", "p_new_pin" to newPin).map { storeLocalPin(newPin) }

    private fun storeLocalPin(pin: String) {
        val salt = Random.nextBytes(16)
        FamilySecureStore.write(KEY_PIN, json.encodeToString(ParentalPin.create(pin, salt)))
    }

    private fun localVerifier(): PinVerifier? =
        FamilySecureStore.read(KEY_PIN)?.let { runCatching { json.decodeFromString<PinVerifier>(it) }.getOrNull() }

    private fun pinAttempts(): PinAttemptState =
        FamilySecureStore.read(KEY_PIN_ATTEMPTS)?.let { runCatching { json.decodeFromString<PinAttemptState>(it) }.getOrNull() } ?: PinAttemptState()

    private fun savePinAttempts(s: PinAttemptState) = FamilySecureStore.write(KEY_PIN_ATTEMPTS, json.encodeToString(s))

    /** Calls a parent-only function with the device credentials and the current parent session. */
    private suspend fun admin(function: String, vararg args: Pair<String, Any?>): Result<JsonElement> = runCatching {
        val creds = _state.value.credentials ?: throw FamilyApiException("not_in_household")
        val token = adminToken?.takeIf { parentUnlocked && !_state.value.offlineParentUnlock } ?: throw FamilyApiException("admin_auth_required")
        FamilyApi.call(function, jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_admin" to token, *args))
    }.onFailure { e ->
        if (e is FamilyApiException && e.code == "admin_auth_required") {
            adminToken = null
            _state.update { it.copy(parentUnlockedUntilMs = 0) }
        }
    }

    // --------------------------------------------------------------------------------------------------- parent changes

    suspend fun savePolicy(policy: ProfilePolicy): Result<Long> {
        val current = _state.value.snapshot.policies[policy.profileIndex]
        val body = json.encodeToJsonElement(policy.copy(updatedAtMs = clock.nowMs()))
        return admin(
            "family_put_policy",
            "p_profile" to policy.profileIndex, "p_policy" to body, "p_expected_version" to current?.version,
        ).map { (it as JsonPrimitive).longOrNull ?: 0L }.onSuccess { v ->
            updateSnapshot { s -> s.copy(policies = s.policies + (policy.profileIndex to policy.copy(version = v))) }
        }
    }

    suspend fun saveHouseholdPolicy(policy: HouseholdPolicy, name: String? = null, timeZone: String? = null): Result<Unit> =
        admin("family_put_household_policy", "p_policy" to json.encodeToJsonElement(policy), "p_name" to name, "p_time_zone" to timeZone)
            .map { }.onSuccess { refreshSoon() }

    suspend fun grantApproval(approval: ContentApproval): Result<String> {
        val body = json.encodeToJsonElement(approval).jsonObject.filterKeys { it != "id" }
        return admin(
            "family_grant_approval",
            "p_profile" to approval.profileIndex, "p_body" to JsonObject(body), "p_expires_at" to approval.expiresAtMs, "p_uses" to approval.usesLeft,
        ).map { (it as JsonPrimitive).content }.onSuccess { refreshSoon() }
    }

    suspend fun revokeApproval(id: String): Result<Unit> = admin("family_revoke_approval", "p_approval" to id).map { }.onSuccess {
        updateSnapshot { s -> s.copy(approvals = s.approvals.filterNot { a -> a.id == id }) }
    }

    suspend fun decideRequest(request: ApprovalRequest, approve: Boolean, scope: ApprovalScope?): Result<Unit> {
        val creds = _state.value.credentials
        val ref = request.ref
        val approval = if (approve && ref != null && scope != null) {
            ApprovalFactory.fromDecision("", request, ref, scope, clock.nowMs(), parentDevice = creds?.deviceId.orEmpty())
        } else null
        val body = approval?.let { JsonObject(json.encodeToJsonElement(it).jsonObject.filterKeys { k -> k != "id" }) }
        return admin(
            "family_decide_request",
            "p_request" to request.id, "p_status" to if (approve) "approved" else "declined", "p_approval" to body,
            "p_expires_at" to approval?.expiresAtMs, "p_uses" to approval?.usesLeft,
        ).map { }.onSuccess {
            if (approve && request.kind == RequestKind.MoreTime) addTime(request.profileIndex, request.minutesRequested ?: 15, "Request approved")
            refreshSoon()
        }
    }

    suspend fun addTime(profileIndex: Int, minutes: Int, reason: String = ""): Result<Unit> =
        admin("family_add_time", "p_profile" to profileIndex, "p_minutes" to minutes, "p_reason" to reason).map { }.onSuccess {
            updateSnapshot { s -> s.copy(grants = s.grants + (profileIndex to (s.grants[profileIndex] ?: 0) + minutes)) }
        }

    suspend fun setProfileState(profileIndex: Int, state: FamilyProfileState): Result<Unit> = admin(
        "family_set_profile_state",
        "p_profile" to profileIndex, "p_paused_until" to state.pausedUntilMs, "p_paused_indefinitely" to state.pausedIndefinitely,
        "p_downtime_until" to state.downtimeUntilMs,
    ).map { }.onSuccess { updateSnapshot { s -> s.copy(profileState = s.profileState + (profileIndex to state)) } }

    suspend fun createPairingCode(role: HouseholdRole): Result<String> {
        val roleName = json.encodeToJsonElement(HouseholdRole.serializer(), role)
        return admin("family_create_pairing", "p_role" to roleName).map { (it.jsonObject["code"] as JsonPrimitive).content }
    }

    suspend fun updateDevice(target: String, name: String? = null, role: HouseholdRole? = null, policy: DevicePolicy? = null, revoked: Boolean? = null): Result<Unit> =
        admin(
            "family_update_device",
            "p_target" to target, "p_name" to name, "p_role" to role?.let { json.encodeToJsonElement(HouseholdRole.serializer(), it) },
            "p_policy" to policy?.let { json.encodeToJsonElement(it) }, "p_revoked" to revoked,
        ).map { }.onSuccess { refreshSoon() }

    suspend fun sendCommand(target: String, profileIndex: Int?, kind: String): Result<Unit> =
        admin("family_send_command", "p_target" to target, "p_profile" to profileIndex, "p_kind" to kind, "p_payload" to JsonObject(emptyMap())).map { }

    suspend fun activity(profileIndex: Int, days: Int): Result<JsonObject> =
        admin("family_activity", "p_profile" to profileIndex, "p_days" to days).map { it.jsonObject }

    suspend fun auditLog(): Result<JsonArray> = admin("family_audit_log").map { it as? JsonArray ?: JsonArray(emptyList()) }

    suspend fun deleteProfileData(profileIndex: Int): Result<Unit> = admin("family_delete_profile_data", "p_profile" to profileIndex).map { }

    suspend fun exportData(): Result<String> = admin("family_export").map { it.toString() }

    /** Past viewing records and decided requests for one profile. Its rules stay, and today's viewing still counts. */
    suspend fun clearProfileHistory(profileIndex: Int): Result<Unit> =
        admin("family_clear_profile_history", "p_profile" to profileIndex).map { }

    /** Deletes the household's viewing records older than [keepDays] days (the server keeps at least a week). */
    suspend fun trimHistory(keepDays: Int): Result<Unit> = admin("family_trim_history", "p_keep_days" to keepDays).map { }

    suspend fun deleteHousehold(): Result<Unit> = admin("family_delete_household").map { }.onSuccess { leaveLocally() }

    // --------------------------------------------------------------------------------------------------- child actions

    /** Ask a parent. The request names the title for the parent only. */
    suspend fun submitRequest(request: ApprovalRequest): Result<String> = runCatching {
        val creds = _state.value.credentials ?: throw FamilyApiException("not_in_household")
        val body = json.encodeToJsonElement(request).jsonObject.filterKeys { it !in setOf("id", "profileIndex", "status", "createdAtMs") }
        val r = FamilyApi.call("family_submit_request", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_profile" to request.profileIndex, "p_body" to JsonObject(body)))
        refreshSoon()
        (r as JsonPrimitive).content
    }

    /** Uses one viewing of a one-time approval on the server (cannot be replayed). Other approvals need no call. */
    suspend fun consumeApproval(approval: ContentApproval): Boolean {
        if (approval.usesLeft == null) return true
        val creds = _state.value.credentials ?: return false
        val ok = runCatching {
            (FamilyApi.call("family_consume_approval", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_approval" to approval.id, "p_profile" to approval.profileIndex)) as JsonPrimitive).booleanOrNull
        }.getOrNull() ?: false
        if (ok) updateSnapshot { s -> s.copy(approvals = s.approvals.map { if (it.id == approval.id) it.copy(usesLeft = (it.usesLeft ?: 1) - 1) else it }) }
        return ok
    }

    // ----------------------------------------------------------------------------------------------------- usage

    class Session internal constructor(
        val id: String,
        val profileIndex: Int,
        val title: String?,
        val contentKey: String?,
        val kind: String,
        val educational: Boolean,
        val episode: Boolean,
    ) {
        internal var seq = 0
    }

    fun beginSession(profileIndex: Int, title: String?, contentKey: String?, kind: String, educational: Boolean, episode: Boolean): Session {
        if (episode) episodesInRow[profileIndex] = (episodesInRow[profileIndex] ?: 0) + 1 else episodesInRow[profileIndex] = 0
        return Session(uuid(), profileIndex, title?.take(200), contentKey?.take(100), kind, educational, episode)
    }

    /** Counts [seconds] of viewing for [session] (called by the player while it plays). */
    fun recordViewing(session: Session, seconds: Int, inGrace: Boolean = false) {
        if (seconds <= 0) return
        val now = clock.nowMs()
        val (secs, last) = continuous[session.profileIndex] ?: (0L to now)
        val breakMs = policyFor(session.profileIndex).schedule.breakMinutes * 60_000L
        continuous[session.profileIndex] = (if (now - last >= breakMs) 0L else secs) + seconds to now
        if (inGrace) graceUsed[session.profileIndex] = (graceUsed[session.profileIndex] ?: 0) + seconds
        if (!_state.value.inHousehold) return
        scope.launch {
            lock.withLock {
                pending += UsageSlice(session.id, session.seq++, session.profileIndex, seconds.coerceIn(0, 120), now, session.educational, session.kind, session.title, session.contentKey)
                FamilySecureStore.write(KEY_PENDING, json.encodeToString(pending.takeLast(2000)))
            }
        }
    }

    fun endSession(session: Session) {
        val creds = _state.value.credentials ?: return
        scope.launch {
            flushUsage()
            runCatching { FamilyApi.call("family_end_session", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_session" to session.id)) }
        }
    }

    private suspend fun flushUsage() {
        val creds = _state.value.credentials ?: return
        val batch = lock.withLock { pending.take(200).toList() }
        if (batch.isEmpty()) return
        val events = JsonArray(batch.map { s ->
            JsonObject(jsonOf(
                "session_id" to s.sessionId, "seq" to s.seq, "profile_index" to s.profileIndex, "seconds" to s.seconds, "at" to s.atMs,
                "educational" to s.educational, "kind" to s.kind, "title" to s.title, "content_key" to s.contentKey,
            ))
        })
        val r = FamilyApi.call("family_report_usage", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_events" to events)).jsonObject
        (r["server_now"] as? JsonPrimitive)?.longOrNull?.let { clock.sync(it) }
        lock.withLock {
            val sent = batch.map { it.sessionId to it.seq }.toSet()
            pending.removeAll { (it.sessionId to it.seq) in sent }
            FamilySecureStore.write(KEY_PENDING, json.encodeToString(pending))
        }
    }

    // ------------------------------------------------------------------------------------------------------ sync

    fun refreshSoon() {
        scope.launch { runCatching { sync() } }
    }

    suspend fun sync() {
        val creds = _state.value.credentials ?: return
        _state.update { it.copy(syncing = true) }
        try {
            runCatching { flushUsage() }
            val r = FamilyApi.call("family_pull", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret)).jsonObject
            (r["server_now"] as? JsonPrimitive)?.longOrNull?.let { clock.sync(it) }
            val snap = parsePull(r, creds)
            val me = r["me"] as? JsonObject
            val role = me?.get("role")?.let { runCatching { json.decodeFromJsonElement(HouseholdRole.serializer(), it) }.getOrNull() }
            if (role != null && role != creds.role) saveCredentials(creds.copy(role = role))
            updateSnapshot { snap }
            _state.update { it.copy(lastError = null) }
            (r["commands"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { c ->
                val cmd = FamilyCommand(c.str("id") ?: return@forEach, c.str("kind") ?: return@forEach, (c["profile_index"] as? JsonPrimitive)?.intOrNull)
                handleCommand(cmd, creds)
            }
        } catch (e: FamilyApiException) {
            // The device was removed from the household: drop the credentials; restrictions stay as last synced until a parent resets.
            if (e.code == "device_revoked" || e.code == "device_not_recognised") {
                _state.update { it.copy(lastError = "This device was removed from the household") }
            } else {
                _state.update { it.copy(lastError = e.code) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Network failures are "offline"; anything else is a bug in handling the answer, named by type only (no data).
            val network = e is kotlinx.io.IOException || e::class.simpleName.orEmpty().let { n -> "Timeout" in n || "IOException" in n || "Darwin" in n }
            _state.update { it.copy(lastError = if (network) "offline" else "sync_failed:${e::class.simpleName}") }
        } finally {
            _state.update { it.copy(syncing = false) }
        }
    }

    private suspend fun handleCommand(cmd: FamilyCommand, creds: FamilyCredentials) {
        var status = "applied"
        when (cmd.kind) {
            "lock" -> lockParent()
            "unlock" -> Unit
            "refresh" -> Unit
            "sign_out" -> lockParent()
            "stop", "pause", "resume" -> Unit
            else -> status = "failed"
        }
        if (status == "applied" && !_commands.tryEmit(cmd)) status = "failed"
        runCatching {
            FamilyApi.call("family_ack_command", jsonOf("p_device" to creds.deviceId, "p_secret" to creds.secret, "p_command" to cmd.id, "p_status" to status, "p_error" to null))
        }
    }

    private fun parsePull(r: JsonObject, creds: FamilyCredentials): FamilySnapshot {
        val prev = _state.value.snapshot
        val hh = r["household"] as? JsonObject
        val tz = hh?.str("time_zone") ?: prev.timeZone
        val householdPolicy = (hh?.get("policy") as? JsonObject)?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { json.decodeFromJsonElement(HouseholdPolicy.serializer(), it) }.getOrNull() } ?: HouseholdPolicy()
        val me = r["me"] as? JsonObject
        val device = devicePolicy(me?.get("policy"), creds.deviceId, me?.str("name").orEmpty())
        val policies = (r["policies"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val idx = (o["profile_index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val p = runCatching { json.decodeFromJsonElement(ProfilePolicy.serializer(), o["policy"]!!) }.getOrNull() ?: return@mapNotNull null
            idx to p.copy(profileIndex = idx, version = (o["version"] as? JsonPrimitive)?.longOrNull ?: p.version)
        }.toMap()
        val approvals = (r["approvals"] as? JsonArray).orEmpty().mapNotNull {
            runCatching { json.decodeFromJsonElement(ContentApproval.serializer(), it) }.getOrNull()
        }
        val requests = (r["requests"] as? JsonArray).orEmpty().mapNotNull {
            runCatching { json.decodeFromJsonElement(ApprovalRequest.serializer(), it) }.getOrNull()
        }
        val usage = (r["usage"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val idx = (o["profile_index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            idx to UsageTotals(
                todaySeconds = (o["today_seconds"] as? JsonPrimitive)?.longOrNull ?: 0,
                weekSeconds = (o["week_seconds"] as? JsonPrimitive)?.longOrNull ?: 0,
                todayEducationalSeconds = (o["today_educational_seconds"] as? JsonPrimitive)?.longOrNull ?: 0,
            )
        }.toMap()
        val grants = (r["grants"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val idx = (o["profile_index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            idx to ((o["minutes"] as? JsonPrimitive)?.intOrNull ?: 0)
        }.toMap()
        val states = (r["state"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val idx = (o["profile_index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            idx to FamilyProfileState(
                pausedUntilMs = (o["paused_until"] as? JsonPrimitive)?.longOrNull,
                pausedIndefinitely = (o["paused_indefinitely"] as? JsonPrimitive)?.booleanOrNull ?: false,
                downtimeUntilMs = (o["downtime_until"] as? JsonPrimitive)?.longOrNull,
            )
        }.toMap()
        val devices = (r["devices"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            FamilyDeviceInfo(
                id = id, name = o.str("name").orEmpty(), kind = o.str("kind").orEmpty(),
                role = o["role"]?.let { runCatching { json.decodeFromJsonElement(HouseholdRole.serializer(), it) }.getOrNull() } ?: HouseholdRole.Member,
                revoked = (o["revoked"] as? JsonPrimitive)?.booleanOrNull ?: false,
                activeProfile = (o["active_profile"] as? JsonPrimitive)?.intOrNull,
                lastSeenMs = (o["last_seen"] as? JsonPrimitive)?.longOrNull ?: 0,
                policy = devicePolicy(o["policy"], id, o.str("name").orEmpty()),
            )
        }
        val live = (r["live"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            FamilyLiveSession(
                sessionId = o.str("session_id") ?: return@mapNotNull null, deviceId = o.str("device_id").orEmpty(),
                profileIndex = (o["profile_index"] as? JsonPrimitive)?.intOrNull ?: 0, title = o.str("title"), kind = o.str("kind"),
                startedAtMs = (o["started_at"] as? JsonPrimitive)?.longOrNull ?: 0,
            )
        }
        val today = r.str("today").orEmpty()
        // A new household day resets this device's own counters.
        if (today.isNotEmpty() && today != prev.today) {
            graceUsed.clear(); episodesInRow.clear()
        }
        return FamilySnapshot(
            householdName = hh?.str("name").orEmpty(), timeZone = tz, household = householdPolicy.copy(timeZone = tz),
            device = device, policies = policies, approvals = approvals, requests = requests, serverUsage = usage,
            profileState = states, grants = grants, today = today, devices = devices, live = live,
            lastTrustedMs = clock.lastTrustedMs, lastSyncMs = clock.nowMs(),
        )
    }

    private fun devicePolicy(element: JsonElement?, id: String, name: String): DevicePolicy {
        val obj = (element as? JsonObject).orEmpty()
        val merged = JsonObject(obj + mapOf("deviceId" to JsonPrimitive(id), "name" to JsonPrimitive(name)))
        return runCatching { json.decodeFromJsonElement(DevicePolicy.serializer(), merged) }.getOrNull() ?: DevicePolicy(id, name)
    }

    private fun updateSnapshot(transform: (FamilySnapshot) -> FamilySnapshot) {
        _state.update { it.copy(snapshot = transform(it.snapshot)) }
        val snap = _state.value.snapshot.copy(lastTrustedMs = clock.lastTrustedMs)
        runCatching { FamilySecureStore.write(KEY_SNAPSHOT, json.encodeToString(snap)) }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun uuid(): String {
        val b = Random.nextBytes(16)
        b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
        b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
        val h = b.toHex()
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
}
