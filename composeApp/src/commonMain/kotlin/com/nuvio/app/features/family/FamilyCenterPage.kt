package com.nuvio.app.features.family

import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Settings › Family Center. */
internal fun LazyListScope.familyCenterSettingsContent(isTablet: Boolean) {
    item(key = "family_center") { FamilyCenterPage(isTablet) }
}

/** The one-line description on the Settings row. */
@Composable
internal fun familyCenterSummary(): String {
    val s by FamilyRepository.state.collectAsStateWithLifecycle()
    val pending = s.snapshot.requests.count { it.status == RequestStatus.Pending }
    return when {
        !s.available -> "Not available in this version"
        !s.inHousehold -> "Kids profiles, screen time and approvals"
        pending > 0 -> "$pending request${if (pending == 1) "" else "s"} waiting"
        else -> s.snapshot.householdName.ifBlank { "Household" } + " · " + s.role.label()
    }
}

internal fun HouseholdRole?.label(): String = when (this) {
    HouseholdRole.Owner -> "Owner"
    HouseholdRole.Admin -> "Parent"
    HouseholdRole.Caregiver -> "Caregiver"
    HouseholdRole.Member -> "Family member"
    HouseholdRole.KidsDevice -> "Kids device"
    null -> "Not set up"
}

private fun ProfileKind.title(): String = when (this) {
    ProfileKind.Adult -> "Adult"
    ProfileKind.Teen -> "Teen"
    ProfileKind.Kids -> "Kids"
    ProfileKind.LittleKids -> "Little kids"
    ProfileKind.Guest -> "Guest"
    ProfileKind.Custom -> "Custom"
}

private fun minutesLabel(m: Int): String = when {
    m <= 0 -> "0 min"
    m % 60 == 0 -> "${m / 60} h"
    m > 60 -> "${m / 60} h ${m % 60} min"
    else -> "$m min"
}

private fun clockLabel(minuteOfDay: Int): String {
    val h = minuteOfDay / 60
    val m = minuteOfDay % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

private fun policySummary(p: ProfilePolicy): String {
    if (!p.isRestricted && p.kind == ProfileKind.Adult) return "No restrictions"
    val parts = mutableListOf(p.kind.title())
    if (p.maturity != MaturityTier.Unrestricted) parts += p.maturity.label
    p.schedule.takeIf { it.enabled }?.days?.firstOrNull()?.minutes?.let { parts += "${minutesLabel(it)} a day" }
    p.schedule.takeIf { it.enabled }?.bedtimeMinute?.let { parts += "bed ${clockLabel(it)}" }
    return parts.joinToString(" · ")
}

@Composable
private fun FamilyCenterPage(isTablet: Boolean) {
    val state by FamilyRepository.state.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(FamilyRepository.clock.nowMs()) }
    LaunchedEffect(Unit) {
        FamilyRepository.start()
        FamilyRepository.refreshSoon()
        while (true) {
            delay(5_000)
            now = FamilyRepository.clock.nowMs()
        }
    }
    val unlocked = state.parentUnlockedUntilMs > now
    Column(verticalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(bottom = 24.dp)) {
        when {
            !state.available -> SettingsSection("Family Center", isTablet) {
                SettingsGroup(isTablet) { Note("Family features need the household service, which isn't set up in this build.") }
            }
            !state.inHousehold -> SetupSection(isTablet)
            else -> {
                HouseholdHeader(state, unlocked, isTablet)
                if (unlocked && !state.offlineParentUnlock) {
                    RequestsSection(state, isTablet)
                    WatchingNowSection(state, isTablet)
                    ProfilesSection(state, isTablet)
                    DevicesSection(state, isTablet)
                    ActivitySection(state, isTablet)
                    SecuritySection(state, isTablet)
                } else {
                    LockedProfilesSection(state, isTablet)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------- setup

@Composable
private fun SetupSection(isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(0) } // 0 choose, 1 create, 2 join
    var name by remember { mutableStateOf("Home") }
    var device by remember { mutableStateOf("Phone") }
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val focus = LocalFocusManager.current
    SettingsSection("Family Center", isTablet) {
        SettingsGroup(isTablet) {
            // The iOS number pad has no Done key: tapping anywhere outside a field closes it.
            Column(
                Modifier.pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Set up your household", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.nuvio.colors.textPrimary)
                Text(
                    "Give children their own profiles with age limits, screen time and bedtimes. Rules follow each profile to every device in your household, and only a parent PIN can change them.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted,
                )
                when (mode) {
                    0 -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Create a household", Modifier.weight(1f)) { mode = 1 }
                        SecondaryButton("Join with a code", Modifier.weight(1f)) { mode = 2 }
                    }
                    1 -> {
                        Field("Household name", name) { name = it.take(40) }
                        Field("This device's name", device) { device = it.take(40) }
                        PinField("Parent PIN (4 to 8 digits)", pin) { pin = it }
                        PinField("Enter the PIN again", pin2) { pin2 = it }
                        error?.let { ErrorText(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Back", Modifier.weight(1f)) { mode = 0; error = null }
                            PrimaryButton(if (busy) "Creating…" else "Create", Modifier.weight(1f), enabled = !busy) {
                                val problem = ParentalPin.validate(pin) ?: if (pin != pin2) "The two PINs don't match" else null
                                if (problem != null) { error = problem; return@PrimaryButton }
                                busy = true; error = null
                                scope.launch {
                                    val tz = runCatching { kotlinx.datetime.TimeZone.currentSystemDefault().id }.getOrDefault("America/Toronto")
                                    FamilyRepository.createHousehold(name, pin, device, tz)
                                        .onFailure { error = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                                    busy = false
                                    pin = ""; pin2 = ""
                                }
                            }
                        }
                    }
                    else -> {
                        Note("On a parent's device, open Family Center › Devices › Add a device to get a code.")
                        Field("This device's name", device) { device = it.take(40) }
                        Field("Code", code) { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(12) }
                        error?.let { ErrorText(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Back", Modifier.weight(1f)) { mode = 0; error = null }
                            PrimaryButton(if (busy) "Joining…" else "Join", Modifier.weight(1f), enabled = !busy && code.length >= 6) {
                                busy = true; error = null
                                scope.launch {
                                    FamilyRepository.join(code, device).onFailure { error = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------------------------------------------- header

@Composable
private fun HouseholdHeader(state: FamilyUiState, unlocked: Boolean, isTablet: Boolean) {
    var showPin by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    val tokens = MaterialTheme.nuvio
    state.pendingRecoveryCode?.let { rc ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Save your recovery code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("If the parent PIN is ever forgotten, this code resets it. It's shown only once. Write it down and keep it away from children.")
                    Text(rc, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = { TextButton(onClick = { FamilyRepository.recoveryCodeSaved() }) { Text("I've saved it") } },
        )
    }
    SettingsSection("Family Center", isTablet) {
        SettingsGroup(isTablet) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(state.snapshot.householdName.ifBlank { "Household" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = tokens.colors.textPrimary)
                Text(
                    "This device: ${state.role.label()}" + when {
                        state.syncing -> " · Syncing"
                        state.lastError == "offline" -> " · Offline, using the last saved rules"
                        state.lastError != null -> " · " + familyErrorText(state.lastError)
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted,
                )
                Spacer(Modifier.height(6.dp))
                if (unlocked) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (state.offlineParentUnlock) "Unlocked offline: changes need a connection" else "Unlocked for 10 minutes",
                            style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, modifier = Modifier.weight(1f),
                        )
                        SecondaryButton("Lock") { FamilyRepository.lockParent() }
                    }
                } else {
                    PrimaryButton("Unlock with parent PIN", Modifier.fillMaxWidth()) { showPin = true }
                    Text(
                        "Forgot the PIN?",
                        style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted,
                        modifier = Modifier.clickable { showReset = true }.padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
    if (showPin) FamilyPinDialog(onDismiss = { showPin = false }, onUnlocked = { showPin = false; FamilyRepository.refreshSoon() })
    if (showReset) ResetPinDialog(onDismiss = { showReset = false })
}

@Composable
private fun ResetPinDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // In landscape the keyboard takes most of the height: the dialog sits above it and its fields scroll into view.
        modifier = Modifier.imePadding(),
        title = { Text("Reset the parent PIN") },
        text = {
            Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Enter the recovery code you saved when the household was created. Only parent devices can do this.")
                Field("Recovery code", code) { code = it.uppercase().take(30) }
                PinField("New PIN", pin) { pin = it }
                error?.let { ErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val problem = ParentalPin.validate(pin)
                if (problem != null) { error = problem; return@TextButton }
                busy = true
                scope.launch {
                    FamilyRepository.resetPin(code, pin).onSuccess { onDismiss() }
                        .onFailure { error = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                    busy = false
                }
            }) { Text("Reset") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// -------------------------------------------------------------------------------------------------------------- profiles

@Composable
private fun rememberProfiles(): List<NuvioProfile> {
    val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
    return profiles.profiles.ifEmpty { listOf(NuvioProfile(profileIndex = 1, name = "Main")) }
}

@Composable
private fun LockedProfilesSection(state: FamilyUiState, isTablet: Boolean) {
    val profiles = rememberProfiles()
    SettingsSection("Profiles", isTablet) {
        SettingsGroup(isTablet) {
            profiles.forEachIndexed { i, p ->
                if (i > 0) SettingsGroupDivider(isTablet)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name.ifBlank { "Profile ${p.profileIndex}" }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.nuvio.colors.textPrimary)
                        Text(policySummary(state.snapshot.policies[p.profileIndex] ?: ProfilePolicy(p.profileIndex)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilesSection(state: FamilyUiState, isTablet: Boolean) {
    val profiles = rememberProfiles()
    var open by remember { mutableStateOf<Int?>(null) }
    SettingsSection("Profiles", isTablet) {
        SettingsGroup(isTablet) {
            profiles.forEachIndexed { i, p ->
                if (i > 0) SettingsGroupDivider(isTablet)
                val policy = state.snapshot.policies[p.profileIndex] ?: ProfilePolicy(p.profileIndex)
                val expanded = open == p.profileIndex
                Row(
                    Modifier.fillMaxWidth().clickable { open = if (expanded) null else p.profileIndex }
                        .semantics { role = Role.Button }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name.ifBlank { "Profile ${p.profileIndex}" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.nuvio.colors.textPrimary)
                        Text(policySummary(policy), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                    }
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.nuvio.colors.textMuted, modifier = Modifier.rotate(if (expanded) 180f else 0f))
                }
                if (expanded) ProfileEditor(p, policy, state, isTablet)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditor(profile: NuvioProfile, policy: ProfilePolicy, state: FamilyUiState, isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var draft by remember(policy) { mutableStateOf(policy) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val idx = profile.profileIndex
    val f = draft.features
    val sch = draft.schedule

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        ChipGroup("Profile type", "Starting rules you can change below") {
            ProfileKind.entries.forEach { k ->
                Chip(k.title(), draft.kind == k, onClick = { draft = ProfilePresets.forKind(k, idx, FamilyRepository.clock.nowMs()).copy(version = draft.version, ratingRegion = draft.ratingRegion) })
            }
        }
        ChipGroup("Age limit", "Titles above this are hidden and can't play") {
            ProfilePresets.maturityChoices.forEach { t -> Chip(if (t == MaturityTier.Unrestricted) "All" else t.label, draft.maturity == t, onClick = { draft = draft.copy(maturity = t) }) }
        }
        ChipGroup("Ratings from", "The country whose certificates count first") {
            listOf("US", "CA", "GB", "AU", "FR", "DE").forEach { r -> Chip(r, draft.ratingRegion == r, onClick = { draft = draft.copy(ratingRegion = r) }) }
        }
        ChipGroup("No verified rating", "What happens when a title's rating isn't known") {
            listOf(UnknownContentPolicy.Allow to "Allow", UnknownContentPolicy.RequireApproval to "Ask a parent", UnknownContentPolicy.Block to "Block")
                .forEach { (v, l) -> Chip(l, draft.unknownContent == v, onClick = { draft = draft.copy(unknownContent = v) }) }
        }
        ChipGroup("Catalog", "Approved only shows just the titles a parent allowed") {
            listOf(CatalogMode.RatingBased to "By rating", CatalogMode.Restricted to "Rating and topics", CatalogMode.ApprovedOnly to "Approved only")
                .forEach { (v, l) -> Chip(l, draft.catalogMode == v, onClick = { draft = draft.copy(catalogMode = v) }) }
        }
        ChipGroup("Live TV", null) {
            listOf(LiveTvAccess.Off to "Off", LiveTvAccess.ApprovedOnly to "Approved channels", LiveTvAccess.Filtered to "Filtered", LiveTvAccess.Full to "Full")
                .forEach { (v, l) -> Chip(l, f.liveTv == v, onClick = { draft = draft.copy(features = f.copy(liveTv = v)) }) }
        }
        if (f.liveTv != LiveTvAccess.Off) {
            val live = draft.liveTv
            ChipGroup("Channel guide", "Safe shows only allowed channels; the others also list channels a grown-up can allow") {
                listOf(GuideMode.SafeGuide to "Safe", GuideMode.LockedGuide to "Locked", GuideMode.FullGuideWithApproval to "Full, ask to watch")
                    .forEach { (v, l) -> Chip(l, live.guideMode == v, onClick = { draft = draft.copy(liveTv = live.copy(guideMode = v)) }) }
            }
            Switch("Hide news channels", live.hideNews, isTablet) { draft = draft.copy(liveTv = live.copy(hideNews = it)) }
            Switch("Hide pay-per-view channels", live.hidePayPerView, isTablet) { draft = draft.copy(liveTv = live.copy(hidePayPerView = it)) }
        }
        Switch("Search", f.textSearch, isTablet) { draft = draft.copy(features = f.copy(textSearch = it)) }
        Switch("Sports", f.sports, isTablet) { draft = draft.copy(features = f.copy(sports = it)) }
        if (f.sports) SportsRules(draft, isTablet) { draft = it }
        Switch("Streaming hubs", f.streamingHubs, isTablet) { draft = draft.copy(features = f.copy(streamingHubs = it)) }
        Switch("Downloads", f.downloads, isTablet) { draft = draft.copy(features = f.copy(downloads = it)) }
        Switch("Trailers", f.trailers, isTablet) { draft = draft.copy(features = f.copy(trailers = it)) }
        Switch("Play the next episode automatically", f.autoplayNextEpisode, isTablet) { draft = draft.copy(features = f.copy(autoplayNextEpisode = it)) }
        Switch("Other video players", f.externalPlayers, isTablet) { draft = draft.copy(features = f.copy(externalPlayers = it)) }
        Switch("Casting", f.casting, isTablet) { draft = draft.copy(features = f.copy(casting = it)) }
        Switch("AirPlay", f.airPlay, isTablet) { draft = draft.copy(features = f.copy(airPlay = it)) }
        Switch("Picture in picture", f.pictureInPicture, isTablet) { draft = draft.copy(features = f.copy(pictureInPicture = it)) }
        Switch("Keep playing in the background", f.backgroundPlayback, isTablet) { draft = draft.copy(features = f.copy(backgroundPlayback = it)) }
        Switch("Playback speed", f.playbackSpeed, isTablet) { draft = draft.copy(features = f.copy(playbackSpeed = it)) }
        Switch("Skip intro", f.skipIntro, isTablet) { draft = draft.copy(features = f.copy(skipIntro = it)) }
        Switch("Previews that play by themselves", f.autoplayPreviews, isTablet) { draft = draft.copy(features = f.copy(autoplayPreviews = it)) }
        Switch("Cast and crew pages", f.castAndCrewPages, isTablet) { draft = draft.copy(features = f.copy(castAndCrewPages = it)) }
        Switch("More like this", f.relatedRecommendations, isTablet) { draft = draft.copy(features = f.copy(relatedRecommendations = it)) }
        Switch("Character pages", f.characterBrowsing, isTablet) { draft = draft.copy(features = f.copy(characterBrowsing = it)) }
        Switch("Podcasts", f.podcasts, isTablet) { draft = draft.copy(features = f.copy(podcasts = it)) }
        Switch("Letterboxd and Serializd sync", f.thirdPartySync, isTablet) { draft = draft.copy(features = f.copy(thirdPartySync = it)) }
        if (f.streamingHubs) {
            ChipGroup("Hidden streaming hubs", "Tap a service to hide its hub from this profile") {
                com.nuvio.app.features.providerhub.StreamingProviders.all.forEach { p ->
                    val key = p.id.key
                    val hidden = key in draft.blockedHubs
                    Chip(p.name, hidden, onClick = { draft = draft.copy(blockedHubs = if (hidden) draft.blockedHubs - key else draft.blockedHubs + key) })
                }
            }
            val openHubs = com.nuvio.app.features.providerhub.StreamingProviders.all.filter { it.id.key !in draft.blockedHubs }
            if (openHubs.isNotEmpty()) {
                ChipGroup("Approved titles only", "In these hubs, this profile sees only titles you have approved") {
                    openHubs.forEach { p ->
                        val key = p.id.key
                        val on = key in draft.approvedOnlyHubs
                        Chip(p.name, on, onClick = { draft = draft.copy(approvedOnlyHubs = if (on) draft.approvedOnlyHubs - key else draft.approvedOnlyHubs + key) })
                    }
                }
            }
        }
        if (f.characterBrowsing && draft.usesKidsInterface) {
            ChipGroup("Hidden characters", "Tap a character to take it off this profile's Home") {
                KidsCatalog.characterHubs.forEach { id ->
                    val title = com.nuvio.app.features.explore.ExploreCatalog[id]?.title ?: return@forEach
                    val hidden = id in draft.hiddenCharacterHubs
                    Chip(title, hidden, onClick = { draft = draft.copy(hiddenCharacterHubs = if (hidden) draft.hiddenCharacterHubs - id else draft.hiddenCharacterHubs + id) })
                }
            }
        }
        TitleRules(draft) { draft = it }
        SubHeader("Modes")
        Switch("Calm mode: no previews that play by themselves", draft.sensoryFriendly, isTablet) { draft = draft.copy(sensoryFriendly = it) }
        Switch("Bedtime mode: no previews and no next episode on its own", draft.bedtimeMode, isTablet) { draft = draft.copy(bedtimeMode = it) }
        Switch("Can ask a parent", f.contentRequests, isTablet) { draft = draft.copy(features = f.copy(contentRequests = it)) }
        Switch("Leaving this profile needs the PIN", draft.exitLocked, isTablet) { draft = draft.copy(exitLocked = it) }
        Switch("Opening this profile needs the PIN", draft.entryLocked, isTablet) { draft = draft.copy(entryLocked = it) }
        Switch("Activity reports", draft.reportingEnabled, isTablet) { draft = draft.copy(reportingEnabled = it) }

        SubHeader("Screen time")
        Switch("Limit viewing time", sch.enabled, isTablet) { draft = draft.copy(schedule = sch.copy(enabled = it)) }
        if (sch.enabled) {
            val daily = sch.days.firstOrNull()?.minutes
            ChipGroup("Each day", "Shared across every device") {
                listOf(30, 60, 90, 120, 180, null).forEach { m ->
                    Chip(m?.let(::minutesLabel) ?: "No limit", daily == m, onClick = { draft = draft.copy(schedule = sch.copy(days = sch.days.map { d -> d.copy(minutes = m) })) })
                }
            }
            ChipGroup("Bedtime", null) {
                listOf(null, 19 * 60 + 30, 20 * 60, 20 * 60 + 30, 21 * 60, 22 * 60).forEach { m ->
                    Chip(m?.let(::clockLabel) ?: "None", sch.bedtimeMinute == m, onClick = { draft = draft.copy(schedule = sch.copy(bedtimeMinute = m)) })
                }
            }
            ChipGroup("Morning start", null) {
                listOf(null, 6 * 60 + 30, 7 * 60, 8 * 60).forEach { m ->
                    Chip(m?.let(::clockLabel) ?: "Any time", sch.morningMinute == m, onClick = { draft = draft.copy(schedule = sch.copy(morningMinute = m)) })
                }
            }
            ChipGroup("Finish the episode", "Extra time once a day when the limit is reached mid-episode") {
                listOf(0, 10, 20, 30).forEach { m -> Chip(if (m == 0) "Off" else "$m min", sch.finishEpisodeGraceMinutes == m, onClick = { draft = draft.copy(schedule = sch.copy(finishEpisodeGraceMinutes = m)) }) }
            }
            ChipGroup("Episodes in a row", null) {
                listOf(null, 2, 3, 5).forEach { n -> Chip(n?.toString() ?: "No limit", sch.maxConsecutiveEpisodes == n, onClick = { draft = draft.copy(schedule = sch.copy(maxConsecutiveEpisodes = n)) }) }
            }
            ChipGroup("Break after", null) {
                listOf(null, 30, 45, 60, 90).forEach { m -> Chip(m?.let(::minutesLabel) ?: "No breaks", sch.maxContinuousMinutes == m, onClick = { draft = draft.copy(schedule = sch.copy(maxContinuousMinutes = m)) }) }
            }
        }
        message?.let { Note(it) }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Undo changes", Modifier.weight(1f), enabled = draft != policy && !busy) { draft = policy; message = null }
            PrimaryButton(if (busy) "Saving…" else "Save", Modifier.weight(1f), enabled = draft != policy && !busy) {
                busy = true
                scope.launch {
                    FamilyRepository.savePolicy(draft)
                        .onSuccess { message = "Saved. Other devices update within a minute." }
                        .onFailure { message = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                    busy = false
                }
            }
        }

        // Today and quick actions
        SubHeader("Today")
        val usage = FamilyRepository.usageFor(idx)
        val st = state.snapshot.profileState[idx]
        val paused = st?.pausedIndefinitely == true || (st?.pausedUntilMs ?: 0) > FamilyRepository.clock.nowMs()
        Note("Watched today: ${minutesLabel((usage.todaySeconds / 60).toInt())}" + if (usage.grantedMinutesToday > 0) " · ${usage.grantedMinutesToday} min added" else "")
        FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("+15 min", false, onClick = { scope.launch { FamilyRepository.addTime(idx, 15).onFailure { message = familyErrorText((it as? FamilyApiException)?.code) } } })
            Chip("+30 min", false, onClick = { scope.launch { FamilyRepository.addTime(idx, 30).onFailure { message = familyErrorText((it as? FamilyApiException)?.code) } } })
            Chip(if (paused) "Resume watching" else "Pause watching", paused, onClick = {
                scope.launch {
                    FamilyRepository.setProfileState(idx, if (paused) FamilyProfileState() else FamilyProfileState(pausedIndefinitely = true))
                        .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                }
            })
        }
        val approvals = state.snapshot.approvals.filter { it.profileIndex == idx }
        if (approvals.isNotEmpty()) {
            SubHeader("Allowed by a parent")
            approvals.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.title ?: a.ref.key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                        Text(scopeLabel(a), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted)
                    }
                    TextButton(onClick = { scope.launch { FamilyRepository.revokeApproval(a.id) } }) { Text("Remove") }
                }
            }
        }
    }
}

/**
 * Titles a parent always allows or always blocks for this profile, found by searching. Saved with the rest of the profile's
 * rules; the engine matches them by TMDB id, so a series covers every season and episode.
 */
/**
 * Sports rules: every league or only chosen ones, blocked leagues, fight sports and sports news. Enforced by
 * [FamilySportsFilter] (sports lists and game pages), search, and the News tab.
 */
@Composable
private fun SportsRules(draft: ProfilePolicy, isTablet: Boolean, onChange: (ProfilePolicy) -> Unit) {
    val s = draft.sports
    val chosen = s.allowedLeagues + s.blockedLeagues
    val leagues = remember(chosen) {
        val shown = runCatching { com.nuvio.app.features.sports.SportsRepository.activeLeagues() }.getOrDefault(emptyList())
        (shown + com.nuvio.app.features.sports.SportsCatalog.all.filter { FamilySports.leagueKey(it.id) in chosen }).distinctBy { it.id }
    }
    ChipGroup("Sports leagues", "Every league, or only the leagues you pick") {
        Chip("All leagues", s.allLeagues, onClick = { onChange(draft.copy(sports = s.copy(allLeagues = true))) })
        Chip("Only leagues I pick", !s.allLeagues, onClick = { onChange(draft.copy(sports = s.copy(allLeagues = false))) })
    }
    if (s.allLeagues) {
        ChipGroup("Hidden leagues", "Tap a league to hide its games from this profile") {
            leagues.forEach { l ->
                val key = FamilySports.leagueKey(l.id)
                val on = key in s.blockedLeagues
                Chip(l.name, on, onClick = { onChange(draft.copy(sports = s.copy(blockedLeagues = if (on) s.blockedLeagues - key else s.blockedLeagues + key))) })
            }
        }
    } else {
        ChipGroup("Leagues this profile can see", if (s.allowedLeagues.isEmpty()) "None picked yet: no games are shown" else null) {
            leagues.forEach { l ->
                val key = FamilySports.leagueKey(l.id)
                val on = key in s.allowedLeagues
                Chip(l.name, on, onClick = { onChange(draft.copy(sports = s.copy(allowedLeagues = if (on) s.allowedLeagues - key else s.allowedLeagues + key))) })
            }
        }
    }
    Switch("Fights and wrestling", s.combatSports, isTablet) { onChange(draft.copy(sports = s.copy(combatSports = it))) }
    Switch("Sports news", s.sportsNews, isTablet) { onChange(draft.copy(sports = s.copy(sportsNews = it))) }
}

@Composable
private fun TitleRules(draft: ProfilePolicy, onChange: (ProfilePolicy) -> Unit) {
    val tokens = MaterialTheme.nuvio
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<FamilyTitleHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { hits = emptyList(); return@LaunchedEffect }
        delay(400)
        searching = true
        hits = FamilyTitleSearch.search(query)
        searching = false
    }
    fun name(ref: ContentRef) = draft.titleNames[ref.toString()] ?: ref.key
    fun set(ref: ContentRef, name: String, allow: Boolean?) {
        val k = ref.toString()
        onChange(
            draft.copy(
                approved = if (allow == true) draft.approved + ref else draft.approved - ref,
                blocked = if (allow == false) draft.blocked + ref else draft.blocked - ref,
                titleNames = if (allow == null) draft.titleNames - k else draft.titleNames + (k to name),
            ),
        )
    }
    SubHeader("Titles")
    Note("Search for a film or series to always allow it on this profile, or to block it whatever its rating.")
    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Field("Search titles", query) { query = it } }
    if (searching && hits.isEmpty()) Note("Searching…")
    if (!searching && query.trim().length >= 2 && hits.isEmpty()) Note("No titles found.")
    hits.forEach { hit ->
        val allowed = hit.ref in draft.approved
        val blocked = hit.ref in draft.blocked
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.foundation.layout.Box(
                Modifier.width(36.dp).height(54.dp).clip(RoundedCornerShape(6.dp)).background(tokens.colors.surface),
            ) {
                hit.poster?.let {
                    coil3.compose.AsyncImage(model = it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
            }
            Column(Modifier.weight(1f)) {
                Text(hit.name, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, maxLines = 2)
                Text(listOfNotNull(if (hit.series) "Series" else "Film", hit.year).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
            }
            Chip(if (allowed) "Allowed" else "Allow", allowed, onClick = { set(hit.ref, hit.name, if (allowed) null else true) })
            Chip(if (blocked) "Blocked" else "Block", blocked, onClick = { set(hit.ref, hit.name, if (blocked) null else false) })
        }
    }
    val titleRefs = { refs: Set<ContentRef> -> refs.filter { it.kind == ContentKind.Movie || it.kind == ContentKind.Series } }
    listOf("Always allowed" to titleRefs(draft.approved), "Blocked" to titleRefs(draft.blocked)).forEach { (label, refs) ->
        if (refs.isEmpty()) return@forEach
        Note(label)
        refs.sortedBy { name(it).lowercase() }.forEach { ref ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name(ref), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary)
                TextButton(onClick = { set(ref, name(ref), null) }) { Text("Remove") }
            }
        }
    }
}

private fun scopeLabel(a: ContentApproval): String = when (a.scope) {
    ApprovalScope.OneViewing -> "Once"
    ApprovalScope.For24Hours -> "For 24 hours"
    ApprovalScope.UntilTime -> "For a while"
    ApprovalScope.Always -> "Always"
    ApprovalScope.EpisodeOnly -> "This episode"
    ApprovalScope.Season -> "This season"
    ApprovalScope.Series -> "Whole series"
    ApprovalScope.Event -> "This event"
}

// -------------------------------------------------------------------------------------------------------------- requests

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsSection(state: FamilyUiState, isTablet: Boolean) {
    val pending = state.snapshot.requests.filter { it.status == RequestStatus.Pending }
    if (pending.isEmpty()) return
    val scope = rememberCoroutineScope()
    val profiles = rememberProfiles()
    var error by remember { mutableStateOf<String?>(null) }
    SettingsSection("Requests", isTablet) {
        SettingsGroup(isTablet) {
            pending.forEachIndexed { i, r ->
                if (i > 0) SettingsGroupDivider(isTablet)
                val who = profiles.firstOrNull { it.profileIndex == r.profileIndex }?.name ?: "Profile ${r.profileIndex}"
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (r.kind == RequestKind.MoreTime) "$who asked for ${r.minutesRequested ?: 15} more minutes" else "$who asked to watch ${r.title ?: "a title"}",
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.nuvio.colors.textPrimary,
                    )
                    val details = listOfNotNull(
                        r.ratingLabel,
                        r.reasons.firstOrNull()?.let { ReasonText.parent(it) },
                        r.deviceName.takeIf { it.isNotBlank() },
                    )
                    if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        fun decide(approve: Boolean, s: ApprovalScope?) {
                            scope.launch { FamilyRepository.decideRequest(r, approve, s).onFailure { error = familyErrorText((it as? FamilyApiException)?.code) } }
                        }
                        if (r.kind == RequestKind.MoreTime) {
                            Chip("Add time", false, onClick = { decide(true, null) })
                        } else {
                            Chip("Once", false, onClick = { decide(true, ApprovalScope.OneViewing) })
                            Chip("For 24 hours", false, onClick = { decide(true, ApprovalScope.For24Hours) })
                            Chip("Always", false, onClick = { decide(true, ApprovalScope.Always) })
                        }
                        Chip("Decline", false, onClick = { decide(false, null) })
                    }
                }
            }
            error?.let { ErrorText(it, Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun WatchingNowSection(state: FamilyUiState, isTablet: Boolean) {
    val live = state.snapshot.live
    if (live.isEmpty()) return
    val scope = rememberCoroutineScope()
    val profiles = rememberProfiles()
    SettingsSection("Watching now", isTablet) {
        SettingsGroup(isTablet) {
            live.forEachIndexed { i, l ->
                if (i > 0) SettingsGroupDivider(isTablet)
                val who = profiles.firstOrNull { it.profileIndex == l.profileIndex }?.name ?: "Profile ${l.profileIndex}"
                val where = state.snapshot.devices.firstOrNull { it.id == l.deviceId }?.name ?: "a device"
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$who on $where", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.nuvio.colors.textPrimary)
                        l.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted) }
                    }
                    TextButton(onClick = { scope.launch { FamilyRepository.sendCommand(l.deviceId, l.profileIndex, "stop") } }) { Text("Stop") }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------------------------------------------- devices

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DevicesSection(state: FamilyUiState, isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var pairingRole by remember { mutableStateOf(HouseholdRole.KidsDevice) }
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val me = state.credentials?.deviceId
    SettingsSection("Devices", isTablet) {
        SettingsGroup(isTablet) {
            state.snapshot.devices.filterNot { it.revoked }.forEachIndexed { i, d ->
                if (i > 0) SettingsGroupDivider(isTablet)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name + if (d.id == me) " (this device)" else "", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.nuvio.colors.textPrimary)
                        Text(d.role.label(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                    }
                    if (d.id != me && d.role != HouseholdRole.Owner) {
                        TextButton(onClick = { scope.launch { FamilyRepository.updateDevice(d.id, revoked = true).onFailure { error = familyErrorText((it as? FamilyApiException)?.code) } } }) { Text("Remove") }
                    }
                }
            }
            SettingsGroupDivider(isTablet)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!adding) {
                    SecondaryButton("Add a device", Modifier.fillMaxWidth()) { adding = true; code = null }
                } else {
                    Text("What will the new device be?", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.nuvio.colors.textPrimary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(HouseholdRole.KidsDevice, HouseholdRole.Member, HouseholdRole.Caregiver, HouseholdRole.Admin).forEach { r ->
                            Chip(r.label(), pairingRole == r, onClick = { pairingRole = r; code = null })
                        }
                    }
                    code?.let {
                        Text(it, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = MaterialTheme.nuvio.colors.textPrimary)
                        Note("On the new device: Settings › Family Center › Join with a code. The code works once, for 10 minutes.")
                    }
                    error?.let { ErrorText(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton("Done", Modifier.weight(1f)) { adding = false; code = null }
                        PrimaryButton("Get a code", Modifier.weight(1f)) {
                            scope.launch { FamilyRepository.createPairingCode(pairingRole).onSuccess { code = it; error = null }.onFailure { error = familyErrorText((it as? FamilyApiException)?.code) } }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------------- activity

/** One profile's viewing summary, as the server adds it up from the usage records. */
private data class ActivitySummary(
    val totalSeconds: Long,
    val days: List<Pair<String, Long>>,
    val learningSeconds: Long,
    val titles: List<Pair<String, Long>>,
    val devices: List<Pair<String, Long>>,
    val requests: Map<String, Int>,
)

private fun parseActivity(o: JsonObject): ActivitySummary {
    fun arr(key: String) = (o[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
    val days = arr("by_day").mapNotNull { d -> d.text("day")?.let { it to d.num("seconds") } }
    return ActivitySummary(
        totalSeconds = days.sumOf { it.second },
        days = days,
        learningSeconds = arr("by_kind").filter { it.text("educational") == "true" }.sumOf { it.num("seconds") },
        titles = arr("top_titles").mapNotNull { t -> t.text("title")?.let { it to t.num("seconds") } }.take(8),
        devices = arr("by_device").mapNotNull { d -> d.text("device")?.let { it to d.num("seconds") } }.sortedByDescending { it.second },
        requests = arr("requests").mapNotNull { r -> r.text("status")?.let { it to r.num("n").toInt() } }.toMap(),
    )
}

private fun watchedLabel(seconds: Long): String = if (seconds < 60) "less than 1 min" else minutesLabel((seconds / 60).toInt())

/**
 * Activity and privacy: what a profile watched (only parents who unlocked with the PIN see this), and the household's data
 * controls. Clearing a profile's history keeps its rules and today's viewing, so it can't be used to lift restrictions or
 * reset screen time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivitySection(state: FamilyUiState, isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    val profiles = rememberProfiles()
    val role = state.role
    val canSee = role == HouseholdRole.Owner || role == HouseholdRole.Admin || role == HouseholdRole.Caregiver
    if (!canSee) return
    val canManage = role == HouseholdRole.Owner || role == HouseholdRole.Admin
    val owner = role == HouseholdRole.Owner
    var profileIndex by remember { mutableStateOf(profiles.firstOrNull { state.snapshot.policies[it.profileIndex]?.isRestricted == true }?.profileIndex ?: profiles.first().profileIndex) }
    var days by remember { mutableStateOf(7) }
    var summary by remember { mutableStateOf<ActivitySummary?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmTrim by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(profileIndex, days, reload) {
        loading = true
        FamilyRepository.activity(profileIndex, days)
            .onSuccess { summary = parseActivity(it); message = null }
            .onFailure { summary = null; message = familyErrorText((it as? FamilyApiException)?.code) }
        loading = false
    }
    val fileLauncher = com.nuvio.app.features.settings.rememberSettingsConfigFileLauncher(
        onSaved = { message = "Household data saved" },
        onSaveFailed = { message = "Couldn't save the file" },
        onLoaded = {},
        onLoadFailed = {},
    )
    val name = profiles.firstOrNull { it.profileIndex == profileIndex }?.name ?: "this profile"
    SettingsSection("Activity and privacy", isTablet) {
        SettingsGroup(isTablet) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    profiles.forEach { p -> Chip(p.name, p.profileIndex == profileIndex, onClick = { profileIndex = p.profileIndex }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "Last 7 days", 30 to "Last 30 days").forEach { (d, label) -> Chip(label, days == d, onClick = { days = d }) }
                }
                val s = summary
                when {
                    loading && s == null -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    s == null -> Unit
                    s.totalSeconds == 0L -> Note("Nothing watched on $name in this period.")
                    else -> {
                        Text("${watchedLabel(s.totalSeconds)} watched", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                        val perDay = s.totalSeconds / days
                        val extras = buildList {
                            add(if (perDay < 60) "under 1 min a day" else "about ${watchedLabel(perDay)} a day")
                            if (s.learningSeconds > 0) add("${watchedLabel(s.learningSeconds)} of it learning")
                        }
                        Text(extras.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                        if (s.titles.isNotEmpty()) {
                            SubHeader("Most watched")
                            s.titles.forEach { (title, sec) -> ActivityLine(title, watchedLabel(sec)) }
                        }
                        if (s.days.size > 1) {
                            SubHeader("By day")
                            s.days.takeLast(7).reversed().forEach { (day, sec) -> ActivityLine(day, watchedLabel(sec)) }
                        }
                        if (s.devices.size > 1) {
                            SubHeader("By device")
                            s.devices.forEach { (device, sec) -> ActivityLine(device, watchedLabel(sec)) }
                        }
                        val asked = s.requests.values.sum()
                        if (asked > 0) {
                            val approved = s.requests["approved"] ?: 0
                            Text("Asked a grown-up $asked ${if (asked == 1) "time" else "times"}, $approved allowed", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
                        }
                    }
                }
                HorizontalDivider(thickness = MaterialTheme.nuvio.borders.hairline, color = MaterialTheme.nuvio.colors.borderSubtle)
                Note("Viewing history stays in your household's account. Only grown-ups with the PIN can see it.")
                if (canManage) {
                    SecondaryButton("Clear $name's viewing history", Modifier.fillMaxWidth()) { confirmClear = true }
                    SecondaryButton("Delete history older than 30 days", Modifier.fillMaxWidth()) { confirmTrim = true }
                }
                if (owner) {
                    SecondaryButton("Download the household's data", Modifier.fillMaxWidth()) {
                        scope.launch {
                            FamilyRepository.exportData()
                                .onSuccess { fileLauncher.save("bannertv-family-data.json", it) }
                                .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                        }
                    }
                }
                message?.let { Note(it) }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear $name's history?") },
            text = { Text("Past viewing records and answered requests are deleted. $name's rules and approvals stay, and today's viewing still counts towards today's time.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        FamilyRepository.clearProfileHistory(profileIndex)
                            .onSuccess { message = "History cleared"; reload++ }
                            .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                    }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
    if (confirmTrim) {
        AlertDialog(
            onDismissRequest = { confirmTrim = false },
            title = { Text("Delete older history?") },
            text = { Text("Viewing records older than 30 days are deleted for every profile in the household. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTrim = false
                    scope.launch {
                        FamilyRepository.trimHistory(30)
                            .onSuccess { message = "Older history deleted"; reload++ }
                            .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmTrim = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActivityLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted)
    }
}

// -------------------------------------------------------------------------------------------------------------- security

@Composable
private fun SecuritySection(state: FamilyUiState, isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var audit by remember { mutableStateOf<List<String>?>(null) }
    val owner = state.role == HouseholdRole.Owner
    SettingsSection("Security", isTablet) {
        SettingsGroup(isTablet) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (owner) {
                    if (!changing) SecondaryButton("Change the parent PIN", Modifier.fillMaxWidth()) { changing = true }
                    else {
                        PinField("New PIN", pin) { pin = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Cancel", Modifier.weight(1f)) { changing = false; pin = "" }
                            PrimaryButton("Change", Modifier.weight(1f)) {
                                val problem = ParentalPin.validate(pin)
                                if (problem != null) { message = problem; return@PrimaryButton }
                                scope.launch {
                                    FamilyRepository.changePin(pin).onSuccess { message = "PIN changed"; changing = false }
                                        .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                                    pin = ""
                                }
                            }
                        }
                    }
                }
                SecondaryButton(if (audit == null) "Recent changes" else "Hide recent changes", Modifier.fillMaxWidth()) {
                    if (audit != null) { audit = null; return@SecondaryButton }
                    scope.launch {
                        FamilyRepository.auditLog().onSuccess { arr -> audit = arr.take(30).mapNotNull { auditLine(it as? JsonObject) } }
                            .onFailure { message = familyErrorText((it as? FamilyApiException)?.code) }
                    }
                }
                audit?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted) }
                message?.let { Note(it) }
                HorizontalDivider(thickness = MaterialTheme.nuvio.borders.hairline, color = MaterialTheme.nuvio.colors.borderSubtle)
                SecondaryButton("Remove this device from the household", Modifier.fillMaxWidth()) { confirmLeave = true }
                if (owner) SecondaryButton("Delete the household", Modifier.fillMaxWidth()) { confirmDelete = true }
            }
        }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Remove this device?") },
            text = { Text("This device stops following the household's rules and forgets its settings. Other devices are not changed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    val me = state.credentials?.deviceId
                    scope.launch {
                        if (me != null) FamilyRepository.updateDevice(me, revoked = true)
                        FamilyRepository.leaveLocally()
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete the household?") },
            text = { Text("Every profile rule, approval, request, device and viewing record for this household is deleted from the server. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { FamilyRepository.deleteHousehold().onFailure { message = familyErrorText((it as? FamilyApiException)?.code) } }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun auditLine(o: JsonObject?): String? {
    o ?: return null
    val action = (o["action"] as? JsonPrimitive)?.contentOrNull ?: return null
    val device = (o["device"] as? JsonPrimitive)?.contentOrNull ?: "A removed device"
    val words = action.replace('_', ' ').replaceFirstChar { it.uppercase() }
    val at = (o["at"] as? JsonPrimitive)?.longOrNull
    val tz = FamilyRepository.state.value.snapshot.timeZone
    val time = at?.let { LocalMoment.of(it, tz) }?.let { "${it.date} ${clockLabel(it.minuteOfDay)}" }.orEmpty()
    return "$time  $words · $device"
}

// ------------------------------------------------------------------------------------------------------------- pieces

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(title: String, description: String?, chips: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.nuvio.colors.textPrimary)
        description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

@Composable
private fun Switch(title: String, checked: Boolean, isTablet: Boolean, onChange: (Boolean) -> Unit) {
    SettingsSwitchRow(title = title, checked = checked, isTablet = isTablet, onCheckedChange = onChange)
}

@Composable
private fun SubHeader(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.nuvio.colors.textMuted, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textMuted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

@Composable
private fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = modifier)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PinField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(ParentalPin.MAX_LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = tokens.colors.accent, contentColor = tokens.colors.onAccent,
            disabledContainerColor = tokens.colors.accent.copy(alpha = 0.4f), disabledContentColor = tokens.colors.onAccent.copy(alpha = 0.7f),
        ),
    ) { Text(text, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp)) {
        Text(text, color = MaterialTheme.nuvio.colors.textPrimary)
    }
}
