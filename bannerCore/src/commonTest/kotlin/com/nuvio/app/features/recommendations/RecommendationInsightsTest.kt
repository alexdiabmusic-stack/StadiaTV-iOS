package com.nuvio.app.features.recommendations

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.personalization.MatchLabel
import com.nuvio.app.features.personalization.ReasonKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecommendationInsightsTest {
    private fun p(id: String, name: String, year: Int = 2020, genres: List<String> = listOf("Drama")) =
        MetaPreview(id = id, type = "movie", name = name, releaseInfo = year.toString(), genres = genres)

    private fun state(
        items: List<MetaPreview>,
        scores: Map<String, Double> = emptyMap(),
        evidence: Int = 40,
        personal: Boolean = true,
        reasons: Map<String, String> = emptyMap(),
        rows: List<PersonalRow> = emptyList(),
        taste: TasteProfile = TasteProfile.EMPTY,
    ) = RecommendationState(
        profileId = 1, isPersonal = personal, items = items, scores = scores, evidenceCount = evidence, reasons = reasons,
        rows = rows, taste = taste, loaded = true,
    )

    // 25 titles with spread scores, so a percentile and a percentage both mean something.
    private val many = (1..25).map { p("tmdb:$it", "Title $it") }
    private val spread = many.associate { it.id to it.id.removePrefix("tmdb:").toDouble() / 25.0 }

    @Test
    fun theBestRankedTitleIsAStrongMatchWithAPercentageWhenTheEvidenceIsThere() {
        val insight = assertNotNull(RecommendationInsights.forTitle(state(many, spread), "tmdb:25", "Title 25", 2020))
        assertEquals(MatchLabel.STRONG_MATCH, insight.label)
        assertNotNull(insight.percent)
        assertTrue(insight.percent!! in 50..98)
    }

    @Test
    fun withLittleHistoryThereIsNoPercentageAndNoLabelBelowFiveTitles() {
        val thin = RecommendationInsights.forTitle(state(many, spread, evidence = 12), "tmdb:25", "Title 25", 2020)
        assertNull(thin?.percent)
        assertEquals(MatchLabel.STRONG_MATCH, thin?.label) // the qualitative label needs no calibration, only enough evidence

        val tiny = RecommendationInsights.forTitle(state(many, spread, evidence = 3), "tmdb:25", "Title 25", 2020)
        assertNull(tiny) // nothing to say: no label, no percentage, and no recorded reason
    }

    @Test
    fun scoresThatDoNotSpreadGiveNoPercentage() {
        val flat = many.associate { it.id to 0.5 }
        assertNull(RecommendationInsights.forTitle(state(many, flat), "tmdb:25", "Title 25", 2020)?.percent)
    }

    @Test
    fun aTitleTheEngineDidNotPickHasNoInsight() {
        assertNull(RecommendationInsights.forTitle(state(many, spread), "tt999", "Something Else", 2001))
    }

    @Test
    fun aResultBuiltFromAcclaimedTitlesIsNotAboutThisProfile() {
        assertNull(RecommendationInsights.forTitle(state(many, spread, personal = false), "tmdb:25", "Title 25", 2020))
    }

    @Test
    fun theSameFilmUnderAnotherIdIsFoundByNameAndYear() {
        val insight = RecommendationInsights.forTitle(state(many, spread), "tt0113277", "Title 25", 2020)
        assertNotNull(insight)
        assertEquals(MatchLabel.STRONG_MATCH, insight.label)
    }

    @Test
    fun theReasonComesFromEvidenceTheEngineRecorded() {
        val s = state(many, spread, reasons = mapOf("tmdb:25" to "The Wire"))
        val reason = RecommendationInsights.forTitle(s, "tmdb:25", "Title 25", 2020)?.reason
        assertEquals(ReasonKind.BECAUSE_YOU_WATCHED, reason?.kind)
        assertEquals("The Wire", reason?.subject)
    }

    @Test
    fun aGenreTheProfileWatchesALotIsAnHonestReasonWhenNothingElseIsKnown() {
        val taste = TasteProfile(mapOf(18 to 1.0), emptyMap(), emptyMap(), emptyMap(), 0.5)
        val reason = RecommendationInsights.forTitle(state(many, spread, taste = taste), "tmdb:3", "Title 3", 2020)?.reason
        assertEquals(ReasonKind.SIMILAR_GENRE, reason?.kind)
        assertEquals("Drama", reason?.subject)
    }

    @Test
    fun aRowPickCarriesTheRowsOwnReason() {
        val actorPick = p("tmdb:900", "Actor Film")
        val rows = listOf(PersonalRow(PersonalRowKind.FavouriteActors, "More From Your Favourite Actors", listOf(actorPick), mapOf("tmdb:900" to "With Robert De Niro")))
        val insight = RecommendationInsights.forTitle(state(many, spread, rows = rows), "tmdb:900", "Actor Film", 2020)
        assertEquals(ReasonKind.FAVOURITE_ACTOR, insight?.reason?.kind)
        assertEquals("With Robert De Niro", insight?.reason?.subject)
        assertEquals(MatchLabel.NONE, insight?.label) // it has no score in the main list, so no match standing is claimed
    }

    @Test
    fun theStrongestEvidenceWins() {
        val rows = listOf(PersonalRow(PersonalRowKind.ForgottenWatchlist, "Forgotten", listOf(many[24]), mapOf("tmdb:25" to "Saved a year ago")))
        val s = state(many, spread, reasons = mapOf("tmdb:25" to "Seed"), rows = rows)
        assertEquals(ReasonKind.BECAUSE_YOU_WATCHED, RecommendationInsights.forTitle(s, "tmdb:25", "Title 25", 2020)?.reason?.kind)
    }
}
