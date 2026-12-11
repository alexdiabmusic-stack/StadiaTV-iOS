package com.nuvio.app.features.family

import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.sports.SportsEvent
import com.nuvio.app.features.sports.SportsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps [SportsRepository.familyFilter] in step with the active profile's rules, so every sports list (scores, My Sports,
 * team cards, game pages) leaves out games in blocked leagues, leagues outside "only these leagues", and fight sports when
 * they are off. Unrestricted profiles get no filter. The filter is set before the first sports list can be read: [start]
 * runs from [FamilyRepository.start], and computes it once straight away.
 */
internal object FamilySportsFilter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        apply(ProfileRepository.activeProfileId)
        scope.launch {
            combine(FamilyRepository.state, ProfileRepository.state) { _, profiles ->
                profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
            }.collect { apply(it) }
        }
    }

    private fun apply(profileIndex: Int) {
        SportsRepository.familyFilter.value = predicate(profileIndex)
    }

    /** True when [leagueId] may be listed for [profileIndex] (Sports on, not blocked, inside "only these leagues"). */
    fun leagueAllowed(profileIndex: Int, leagueId: String): Boolean {
        if (FamilyRepository.isUnrestricted(profileIndex)) return true
        val p = FamilyRepository.policyFor(profileIndex)
        if (!p.features.sports) return false
        val key = FamilySports.leagueKey(leagueId)
        val s = p.sports
        if (key in s.blockedLeagues || key in FamilyRepository.state.value.snapshot.household.blocked.filter { it.kind == ContentKind.League }.map { it.key }) return false
        if (!s.allLeagues && key !in s.allowedLeagues) return false
        if (!s.combatSports && FamilySports.isFightSport(com.nuvio.app.features.sports.SportsCatalog.league(leagueId))) return false
        return true
    }

    /** Null for a profile with no rules; otherwise the engine's Browse decision for each game (errors hide the game). */
    fun predicate(profileIndex: Int): ((SportsEvent) -> Boolean)? {
        if (FamilyRepository.isUnrestricted(profileIndex)) return null
        val ctx = FamilyRepository.context(profileIndex, Surface.Browse)
        return { ev -> runCatching { ParentalPolicyEngine.evaluateContentAccess(FamilySports.facts(ev), ctx).allowed }.getOrDefault(false) }
    }
}
