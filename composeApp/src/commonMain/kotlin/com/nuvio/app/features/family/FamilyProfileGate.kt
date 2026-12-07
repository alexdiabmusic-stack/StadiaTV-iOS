package com.nuvio.app.features.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Profile switching. Leaving a profile whose parent locked it, opening a locked profile, or opening a profile this device isn't
 * assigned to needs the household PIN. Every switch path calls [guard]; the PIN pad is drawn by [FamilyProfileGateHost].
 */
internal object FamilyProfileGate {
    class Pending(val target: Int, val action: () -> Unit)

    val pending = MutableStateFlow<Pending?>(null)

    /** Composition hosts on screen, newest last; only the newest draws the PIN pad (native navigation has several). */
    private val hosts = MutableStateFlow<List<Long>>(emptyList())
    private var nextHost = 0L

    fun needsParent(target: Int): Boolean {
        // The launch profile picker runs before the main screen starts the family state: load it here, or a relaunch would
        // skip the exit lock.
        FamilyRepository.start()
        val s = FamilyRepository.state.value
        if (!s.inHousehold || FamilyRepository.parentUnlocked) return false
        val currentIndex = FamilyRepository.lastProfileIndex
            ?: ProfileRepository.state.value.activeProfile?.profileIndex
            ?: ProfileRepository.activeProfileId
        if (target == currentIndex) return false
        val decision = ParentalPolicyEngine.evaluateProfileAccess(
            target = FamilyRepository.policyFor(target),
            current = FamilyRepository.policyFor(currentIndex),
            device = s.snapshot.device,
            nowMs = FamilyRepository.clock.nowMs(),
        )
        return !decision.allowed
    }

    /** Runs [action] now, or after a parent enters the PIN. */
    fun guard(target: Int, action: () -> Unit) {
        val switch = {
            action()
            FamilyRepository.noteActiveProfile(target)
            // A parent session belongs to the profile it was opened on: switching (say, a parent who just edited the rules
            // hands the device to a child) ends it, so the child doesn't inherit Settings or a free exit for the rest of it.
            if (FamilyRepository.state.value.inHousehold) FamilyRepository.lockParent()
        }
        if (needsParent(target)) pending.value = Pending(target, switch) else switch()
    }

    internal fun register(): Long {
        val id = nextHost++
        hosts.value = hosts.value + id
        return id
    }

    internal fun unregister(id: Long) {
        hosts.value = hosts.value - id
    }

    internal val hostList get() = hosts
}

@Composable
internal fun FamilyProfileGateHost() {
    val id = remember { FamilyProfileGate.register() }
    DisposableEffect(id) { onDispose { FamilyProfileGate.unregister(id) } }
    val hosts by FamilyProfileGate.hostList.collectAsState()
    val pending by FamilyProfileGate.pending.collectAsState()
    val p = pending ?: return
    if (hosts.lastOrNull() != id) return
    FamilyPinDialog(
        title = "Parent PIN",
        subtitle = "A parent needs to unlock this profile switch",
        onDismiss = { FamilyProfileGate.pending.value = null },
        onUnlocked = {
            FamilyProfileGate.pending.value = null
            // One switch per PIN: keeping the parent session open would let the next switch (back out of a kids profile,
            // say) through without asking.
            FamilyRepository.lockParent()
            p.action()
        },
    )
}
