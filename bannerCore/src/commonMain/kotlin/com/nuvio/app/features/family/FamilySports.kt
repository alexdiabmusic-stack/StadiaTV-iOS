package com.nuvio.app.features.family

import com.nuvio.app.features.sports.League
import com.nuvio.app.features.sports.Sport
import com.nuvio.app.features.sports.SportsCatalog
import com.nuvio.app.features.sports.SportsEvent

/**
 * What the policy engine knows about a sports event. Live sport has no certificates, so a game counts as all ages
 * ([RatingConfidence.SportKind]) and a profile's sports rules decide: the Sports switch, blocked leagues, "only these
 * leagues" and fight sports. Fights and wrestling count as fight sports.
 */
object FamilySports {
    /** The key a league is stored under in [SportsAccess] (the Sports page's league id, lower case). */
    fun leagueKey(leagueId: String): String = ContentRef.league(leagueId).key

    fun isFightSport(league: League?): Boolean = league?.sport == Sport.FIGHTING || league?.sport == Sport.WRESTLING

    fun facts(ev: SportsEvent): ContentFacts {
        val league = SportsCatalog.league(ev.leagueId)
        val teams = ev.sides.map { ContentRef.team(it.team.key) }
        return ContentFacts(
            ref = ContentRef.event(ev.id),
            mediaClass = MediaClass.SportsEvent,
            parents = setOf(ContentRef.league(ev.leagueId)) + teams,
            rating = NormalizedRating(MaturityTier.Preschool, RatingConfidence.SportKind),
            advisories = emptyMap(),
            combatSport = isFightSport(league),
        )
    }
}
