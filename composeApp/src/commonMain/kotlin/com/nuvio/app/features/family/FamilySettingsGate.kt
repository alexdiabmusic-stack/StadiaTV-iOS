package com.nuvio.app.features.family

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NativeNavigationTab
import com.nuvio.app.core.ui.NativeTabBridge
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.delay

/**
 * Settings is for grown-ups. Returns true when Settings may be drawn; otherwise draws the grown-ups page and returns false.
 * On a profile whose rules turn Settings off (every non-adult profile, or any profile on a device a
 * parent locked), the Settings screen is replaced by a short "for grown-ups" page: the child can still switch profile (which
 * has its own exit lock), and a parent can open Settings with the PIN.
 *
 * Opening Settings this way starts the normal parent session; it is closed again as soon as Settings stops being on screen,
 * so a parent who hands the device back doesn't leave it unlocked.
 */
@Composable
internal fun familySettingsAllowed(
    isOnScreen: Boolean,
    onSwitchProfile: (() -> Unit)?,
): Boolean {
    val family by FamilyRepository.state.collectAsState()
    val profiles by ProfileRepository.state.collectAsState()
    val index = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    // Re-read the clock so the page locks again when the parent session runs out.
    val now by produceState(FamilyRepository.clock.nowMs(), family.parentUnlockedUntilMs) {
        while (true) {
            delay(5_000)
            value = FamilyRepository.clock.nowMs()
        }
    }
    val settingsOff = remember(family, index) {
        family.inHousehold && !ParentalPolicyEngine.evaluateFeatureAccess(
            Feature.Settings, FamilyRepository.policyFor(index), family.snapshot.device,
        ).allowed
    }
    var openedWithPin by remember(index) { mutableStateOf(false) }
    // The native iOS tab bar keeps each tab in its own host, so a tab switch there never reaches [isOnScreen]: remember which
    // native tab was showing when the PIN was typed and treat any change as leaving Settings.
    val nativeTab by NativeTabBridge.activeTab.collectAsState()
    var unlockedOnTab by remember(index) { mutableStateOf<NativeNavigationTab?>(null) }
    val unlocked = family.parentUnlockedUntilMs > now

    // Leaving Settings (another tab, or the screen going away) ends the session this page started. Opening a page inside
    // Settings (Family Center, say) is not leaving.
    LaunchedEffect(isOnScreen, nativeTab, openedWithPin) {
        val leftTab = unlockedOnTab != null && nativeTab != unlockedOnTab
        if (openedWithPin && (!isOnScreen || leftTab)) {
            FamilyRepository.lockParent()
            openedWithPin = false
            unlockedOnTab = null
        }
    }
    DisposableEffect(Unit) {
        onDispose { if (openedWithPin) FamilyRepository.lockParent() }
    }

    if (!settingsOff || unlocked) return true
    FamilyGrownUpsPage(
        onSwitchProfile = onSwitchProfile,
        onUnlocked = {
            openedWithPin = true
            unlockedOnTab = NativeTabBridge.activeTab.value
        },
    )
    return false
}

@Composable
private fun FamilyGrownUpsPage(onSwitchProfile: (() -> Unit)?, onUnlocked: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    var showPin by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(tokens.colors.background), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = tokens.colors.textPrimary, modifier = Modifier.size(40.dp))
            Text(
                "Settings are for grown-ups",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary, textAlign = TextAlign.Center,
            )
            Text(
                "Ask a grown-up if something needs changing.",
                style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            if (onSwitchProfile != null) {
                Button(
                    onClick = onSwitchProfile,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.colors.accent, contentColor = tokens.colors.onAccent),
                ) { Text("Switch profile", fontWeight = FontWeight.SemiBold) }
            }
            OutlinedButton(
                onClick = { showPin = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Grown-up: open with PIN", color = tokens.colors.textPrimary) }
        }
    }
    if (showPin) {
        FamilyPinDialog(
            subtitle = "Open Settings",
            onDismiss = { showPin = false },
            onUnlocked = {
                showPin = false
                onUnlocked()
            },
        )
    }
}
