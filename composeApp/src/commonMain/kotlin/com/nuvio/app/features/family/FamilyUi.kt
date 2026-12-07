package com.nuvio.app.features.family

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch

/** Plain-language text for a server or PIN refusal. */
internal fun familyErrorText(code: String?): String = when (code) {
    null -> ""
    "wrong_pin" -> "That PIN isn't right"
    "locked" -> "Too many tries. Wait a moment and try again."
    "weak_pin" -> "Choose 4 to 8 digits that aren't easy to guess"
    "offline" -> "Can't reach the household right now"
    "admin_auth_required" -> "Enter the parent PIN again"
    "role_too_low" -> "This device's role can't change that"
    "version_conflict" -> "Someone else changed this. Try again."
    "code_invalid" -> "That code is wrong or has expired"
    "wrong_code" -> "That recovery code isn't right"
    "too_many_requests" -> "There are already lots of requests waiting"
    "device_revoked" -> "This device was removed from the household"
    "not_configured" -> "Family features aren't set up in this build"
    else -> if (code.startsWith("sync_failed")) "Couldn't update family settings. They'll refresh shortly." else "Something went wrong. Try again."
}

/**
 * The parent PIN pad. On success the parent is unlocked for 10 minutes (5 when offline). Shows lockout time after repeated
 * wrong PINs; never says how many tries are left.
 */
@Composable
internal fun FamilyPinDialog(
    title: String = "Parent PIN",
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy || pin.length < ParentalPin.MIN_LENGTH) return
        busy = true
        error = null
        scope.launch {
            val r = FamilyRepository.unlock(pin)
            busy = false
            pin = ""
            r.onSuccess { onUnlocked() }.onFailure { e ->
                val code = (e as? FamilyApiException)?.code
                val wait = FamilyRepository.pinLockSeconds()
                error = if (wait > 0) "Too many tries. Try again in ${(wait + 59) / 60} min." else familyErrorText(code ?: "offline")
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Landscape phones (the blocked screen sits on the landscape player route) don't have the height for a stacked
            // pad: put the title and buttons beside the keys and size the keys to the space there is.
            val compact = maxHeight < 600.dp
            val keySize = if (compact) ((maxHeight - 72.dp) / 4 - 8.dp).coerceIn(40.dp, 60.dp) else 64.dp

            @Composable
            fun Header() {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = tokens.colors.textPrimary, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = tokens.colors.textPrimary)
                subtitle?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.semantics { contentDescription = "${pin.length} digits entered" }) {
                    repeat(maxOf(4, pin.length)) { i ->
                        Box(
                            Modifier.size(14.dp).clip(CircleShape)
                                .background(if (i < pin.length) tokens.colors.textPrimary else tokens.colors.textPrimary.copy(alpha = 0.18f)),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.heightIn(min = 22.dp), contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tokens.colors.textPrimary)
                    else error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                }
            }

            @Composable
            fun Keys() {
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "<")
                keys.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = if (compact) 4.dp else 6.dp)) {
                        row.forEach { k ->
                            Box(
                                Modifier.size(keySize).clip(CircleShape)
                                    .background(if (k.isEmpty()) tokens.colors.surfaceDialog else tokens.colors.textPrimary.copy(alpha = 0.08f))
                                    .clickable(enabled = k.isNotEmpty() && !busy) {
                                        error = null
                                        when (k) {
                                            "<" -> pin = pin.dropLast(1)
                                            else -> if (pin.length < ParentalPin.MAX_LENGTH) pin += k
                                        }
                                    }
                                    .semantics { contentDescription = if (k == "<") "Delete" else k },
                                contentAlignment = Alignment.Center,
                            ) {
                                when (k) {
                                    "<" -> Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = null, tint = tokens.colors.textPrimary)
                                    "" -> Unit
                                    else -> Text(k, style = MaterialTheme.typography.headlineSmall, color = tokens.colors.textPrimary)
                                }
                            }
                        }
                    }
                }
            }

            @Composable
            fun Buttons(modifier: Modifier) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Cancel", color = tokens.colors.textPrimary) }
                    Button(
                        onClick = ::submit,
                        enabled = pin.length >= ParentalPin.MIN_LENGTH && !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.colors.accent, contentColor = tokens.colors.onAccent),
                    ) { Text("Unlock", fontWeight = FontWeight.SemiBold) }
                }
            }

            val card = Modifier.clip(RoundedCornerShape(28.dp)).background(tokens.colors.surfaceDialog)
            if (compact) {
                Row(
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).then(card)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Header()
                        Spacer(Modifier.height(12.dp))
                        Buttons(Modifier.fillMaxWidth())
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Keys() }
                }
            } else {
                Column(
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(24.dp).then(card).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Header()
                    Spacer(Modifier.height(10.dp))
                    Keys()
                    Spacer(Modifier.height(16.dp))
                    Buttons(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * Shown instead of the player when something isn't allowed. A child sees a friendly reason that never names the title or the
 * rule, and can ask a parent; a parent can unlock with the PIN and allow it once.
 */
@Composable
internal fun FamilyBlockedScreen(
    check: FamilyGate.Check,
    title: String,
    onBack: () -> Unit,
    /** Called once something may have changed: [parentApproved] is true when a parent has just confirmed with the PIN. */
    onAllowed: (parentApproved: Boolean) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var showPin by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val decision = check.decision
    val profile = check.profile
    val isTime = decision.reason in setOf(
        ReasonCode.Bedtime, ReasonCode.BeforeMorning, ReasonCode.OutsideWindow, ReasonCode.AllowanceExhausted,
        ReasonCode.BreakNeeded, ReasonCode.EpisodeLimit, ReasonCode.ParentPaused, ReasonCode.Downtime,
    )
    val canAsk = FamilyRepository.state.value.inHousehold && profile.features.contentRequests &&
        profile.kind != ProfileKind.LittleKids && (decision.requestable || isTime)

    Box(Modifier.fillMaxSize().background(tokens.colors.background), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = tokens.colors.textPrimary, modifier = Modifier.size(40.dp))
            Text(
                FamilyGate.message(check),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary, textAlign = TextAlign.Center,
            )
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(6.dp))
            if (canAsk && !asked) {
                Button(
                    onClick = {
                        if (working) return@Button
                        working = true
                        scope.launch {
                            val facts = check.facts
                            val kind = when {
                                isTime -> RequestKind.MoreTime
                                facts?.mediaClass == MediaClass.Episode -> RequestKind.Episode
                                facts?.mediaClass == MediaClass.LiveChannel -> RequestKind.LiveProgramme
                                else -> RequestKind.Title
                            }
                            val creds = FamilyRepository.state.value.credentials
                            val result = FamilyRepository.submitRequest(
                                ApprovalRequest(
                                    id = "", profileIndex = profile.profileIndex, kind = kind,
                                    ref = if (isTime) null else facts?.ref, title = title,
                                    ratingLabel = facts?.rating?.chosen?.let { "${it.country} ${it.certification}" },
                                    confidence = facts?.rating?.confidence ?: RatingConfidence.Unknown,
                                    reasons = decision.reasons, minutesRequested = if (isTime) 15 else null,
                                    deviceId = creds?.deviceId.orEmpty(), createdAtMs = FamilyRepository.clock.nowMs(),
                                ),
                            )
                            working = false
                            result.onSuccess { asked = true; note = "Sent. A grown-up will see it on their device." }
                                .onFailure { note = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.colors.accent, contentColor = tokens.colors.onAccent),
                ) { Text(if (isTime) "Ask for more time" else "Ask a grown-up", fontWeight = FontWeight.SemiBold) }
            }
            if (FamilyRepository.state.value.inHousehold) {
                OutlinedButton(
                    onClick = { showPin = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Grown-up: allow with PIN", color = tokens.colors.textPrimary) }
            }
            Text(
                "Go back",
                style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textMuted,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onBack).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }

    if (showPin) {
        FamilyPinDialog(
            subtitle = if (isTime) "Add 15 minutes for today" else "Allow this once for ${profile.kind.label()} profile",
            onDismiss = { showPin = false },
            onUnlocked = {
                showPin = false
                scope.launch {
                    // The PIN here authorises this one decision. Close the parent session straight after, or the child would
                    // hold an unlocked device (profile switches, Family Center) for the rest of the session.
                    val offline = FamilyRepository.state.value.offlineParentUnlock
                    if (offline) { FamilyRepository.lockParent(); onAllowed(true); return@launch }
                    val facts = check.facts
                    val r = if (isTime) {
                        FamilyRepository.addTime(profile.profileIndex, 15, "Added at the player")
                    } else if (facts != null) {
                        FamilyRepository.grantApproval(
                            ContentApproval(
                                id = "", profileIndex = profile.profileIndex, ref = facts.ref, scope = ApprovalScope.OneViewing,
                                createdAtMs = FamilyRepository.clock.nowMs(), expiresAtMs = FamilyRepository.clock.nowMs() + 6 * 60 * 60 * 1000L,
                                usesLeft = 1, createdBy = FamilyRepository.state.value.credentials?.deviceId.orEmpty(), title = title,
                            ),
                        ).map { }
                    } else Result.success(Unit)
                    FamilyRepository.lockParent()
                    r.onSuccess {
                        FamilyRepository.sync()
                        onAllowed(true)
                    }.onFailure { note = familyErrorText((it as? FamilyApiException)?.code ?: "offline") }
                }
            },
        )
    }
}

internal fun ProfileKind.label(): String = when (this) {
    ProfileKind.Adult -> "the adult"
    ProfileKind.Teen -> "this teen"
    ProfileKind.Kids -> "this kids"
    ProfileKind.LittleKids -> "this little kids"
    ProfileKind.Guest -> "this guest"
    ProfileKind.Custom -> "this"
}
