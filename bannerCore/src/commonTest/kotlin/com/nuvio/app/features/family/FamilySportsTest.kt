package com.nuvio.app.features.family

import com.nuvio.app.features.sports.GameState
import com.nuvio.app.features.sports.SportsEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Sports games as the app hands them to the engine ([FamilySports.facts]) against each sports rule. */
class FamilySportsTest {
    private val kids = ProfilePresets.forKind(ProfileKind.Kids, 2)
    private val teen = ProfilePresets.forKind(ProfileKind.Teen, 4)

    private fun game(leagueId: String) = SportsEvent(
        id = "$leagueId:1", leagueId = leagueId, startMs = 0, hasTime = true, state = GameState.PRE,
        title = "Game", subtitle = null, status = null, away = null, home = null,
    )

    private fun decide(p: ProfilePolicy, ev: SportsEvent) = ParentalPolicyEngine.evaluateContentAccess(
        FamilySports.facts(ev),
        PolicyContext(profile = p, household = HouseholdPolicy(), device = null, approvals = emptyList(), nowMs = 1_765_000_000_000L, surface = Surface.Browse, time = null),
    )

    @Test fun gamesHaveNoCertificateButStillPassTheirRules() {
        // No certificate: a game counts as all ages, so a Kids profile with strict unknown-content rules still sees team sports.
        assertTrue(decide(kids, game("hockey/nhl")).allowed)
        assertTrue(decide(teen, game("football/nfl")).allowed)
    }

    @Test fun fightSportsFollowTheirSwitch() {
        assertTrue(FamilySports.facts(game("mma/ufc")).combatSport)
        assertTrue(FamilySports.facts(game("guide/wwe")).combatSport)
        assertEquals(ReasonCode.CombatSportsOff, decide(kids, game("mma/ufc")).reason)
        assertTrue(decide(teen, game("mma/ufc")).allowed)
    }

    @Test fun blockedAndChosenLeagues() {
        val blocked = teen.copy(sports = teen.sports.copy(blockedLeagues = setOf(FamilySports.leagueKey("football/nfl"))))
        assertEquals(ReasonCode.LeagueBlocked, decide(blocked, game("football/nfl")).reason)
        assertTrue(decide(blocked, game("hockey/nhl")).allowed)
        val only = teen.copy(sports = teen.sports.copy(allLeagues = false, allowedLeagues = setOf(FamilySports.leagueKey("hockey/nhl"))))
        assertTrue(decide(only, game("hockey/nhl")).allowed)
        assertEquals(ReasonCode.LeagueNotApproved, decide(only, game("football/nfl")).reason)
    }

    @Test fun sportsOffHidesEveryGame() {
        val off = teen.copy(features = teen.features.copy(sports = false))
        assertFalse(decide(off, game("hockey/nhl")).allowed)
    }

    @Test fun aGameOnAChannelStillFollowsTheChannelRules() {
        // Kids: Live TV is "approved channels only". The fixture is listed, but watching it on an unapproved channel is not.
        val onChannel = FamilySports.facts(game("hockey/nhl")).let { it.copy(parents = it.parents + ContentRef.channel("tsn1")) }
        val ctx = PolicyContext(profile = kids, household = HouseholdPolicy(), device = null, approvals = emptyList(), nowMs = 1_765_000_000_000L, surface = Surface.Browse, time = null)
        assertEquals(ReasonCode.LiveTvApprovedOnly, ParentalPolicyEngine.evaluateContentAccess(onChannel, ctx).reason)
    }
}
