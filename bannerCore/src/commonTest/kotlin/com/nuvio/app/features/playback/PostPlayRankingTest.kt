package com.nuvio.app.features.playback

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PostPlayRankingTest {
    private fun p(
        id: String, name: String = id, year: Int? = null, genres: List<String> = emptyList(), rating: String? = null,
        art: Boolean = true, lang: String? = null, type: String = "movie",
    ) = MetaPreview(
        id = id, type = type, name = name, releaseInfo = year?.toString(), genres = genres, imdbRating = rating,
        banner = if (art) "https://img/$id.jpg" else null, language = lang,
    )

    private val heat = PostPlayContext("tt0113277", "movie", "Heat", genres = listOf("Crime", "Drama", "Thriller"), language = "en", year = 1995)

    @Test fun aSequelToWhatWasWatchedComesFirstWhateverElseScoresHigher() {
        val sequel = p("tt2", "Heat 2", 2025, listOf("Crime"), rating = "6.0")
        val pretty = p("tt3", "Great Crime Drama", 1996, listOf("Crime", "Drama", "Thriller"), rating = "9.0", lang = "en")
        val ctx = heat.copy(collection = listOf(p("tt0113277", "Heat", 1995), sequel))
        val picks = PostPlayRanker.rank(listOf(pretty), ctx)
        assertEquals("tt2", picks.first().preview.id)
        assertEquals(PostPlayReason.SEQUEL, picks.first().reason)
        assertEquals("Heat", picks.first().reasonTitle)
    }

    @Test fun anEarlierFilmOfTheFranchiseIsNeverCalledASequel() {
        val prequel = p("tt9", "Heat 0", 1990, listOf("Crime"))
        val picks = PostPlayRanker.rank(emptyList(), heat.copy(collection = listOf(p("tt0113277", "Heat", 1995), prequel)))
        assertEquals(PostPlayReason.SAME_COLLECTION, picks.single().reason)
    }

    @Test fun withoutAYearForTheWatchedTitleNothingIsCalledASequel() {
        val other = p("tt2", "Heat 2", 2025)
        val picks = PostPlayRanker.rank(emptyList(), heat.copy(year = null, collection = listOf(other)))
        assertNotEquals(PostPlayReason.SEQUEL, picks.single().reason)
    }

    @Test fun theWatchedTitleItselfAndExcludedTitlesNeverAppear() {
        val picks = PostPlayRanker.rank(
            related = listOf(p("tt0113277", "Heat", 1995), p("tt5", "Watched Already"), p("tt6", "Not Interested"), p("tt7", "Fine")),
            context = heat,
            isExcluded = { it.id == "tt5" || it.id == "tt6" },
        )
        assertEquals(listOf("tt7"), picks.map { it.preview.id })
    }

    @Test fun aRemakeWithTheSameNameAndYearUnderAnotherIdIsTheSameTitle() {
        val picks = PostPlayRanker.rank(listOf(p("tmdb:949", "Heat", 1995), p("tt8", "Casino", 1995)), heat)
        assertEquals(listOf("tt8"), picks.map { it.preview.id })
    }

    @Test fun theSameTitleFromTwoSourcesIsShownOnce() {
        val picks = PostPlayRanker.rank(listOf(p("tt8", "Casino", 1995), p("tmdb:524", "Casino", 1995)), heat)
        assertEquals(1, picks.size)
    }

    @Test fun whatTheProfileLikesRanksHigherAndSaysSoOnlyWithEvidence() {
        val a = p("a", "A", 2001, listOf("Comedy"))
        val b = p("b", "B", 2001, listOf("Comedy"))
        val personal = PostPlayPersonal(isPersonal = true, recommended = listOf(b), reasons = mapOf("b" to "The Office"))
        val picks = PostPlayRanker.rank(listOf(a, b), heat, personal)
        assertEquals("b", picks.first().preview.id)
        assertEquals(PostPlayReason.BECAUSE_YOU_WATCHED, picks.first().reason)
        assertEquals("The Office", picks.first().reasonTitle)

        // The same lists from an engine that fell back to acclaimed titles say nothing about this profile.
        val notPersonal = PostPlayRanker.rank(listOf(a, b), heat, personal.copy(isPersonal = false))
        assertTrue(notPersonal.none { it.reason == PostPlayReason.BECAUSE_YOU_WATCHED || it.reason == PostPlayReason.PICKED_FOR_YOU })
    }

    @Test fun genrePreferencesMoveTitlesUp() {
        val horror = p("h", "Horror", 1995, listOf("Horror"))
        val crime = p("c", "Crime", 1995, listOf("Crime"))
        val taste = PostPlayPersonal(isPersonal = true, genreAffinity = mapOf("Horror" to 1.0))
        assertEquals("h", PostPlayRanker.rank(listOf(crime, horror), heat.copy(genres = emptyList()), taste).first().preview.id)
    }

    @Test fun genresInCommonWithWhatWasWatchedLeadWhenThereIsNoPersonalEvidence() {
        val close = p("c", "Close", 1996, listOf("Crime", "Thriller"))
        val far = p("f", "Far", 2020, listOf("Animation"))
        val picks = PostPlayRanker.rank(listOf(far, close), heat)
        assertEquals(listOf("c", "f"), picks.map { it.preview.id })
        assertEquals(PostPlayReason.SIMILAR, picks.first().reason)
    }

    @Test fun aShortRelatedListIsFilledFromTheProfilesOwnRecommendationsOnly() {
        val own = (1..6).map { p("r$it", "Rec $it", 2000 + it, listOf("Drama")) }
        val filled = PostPlayRanker.rank(listOf(p("x", "X")), heat, PostPlayPersonal(isPersonal = true, recommended = own), limit = 5)
        assertEquals(5, filled.size)
        val unfilled = PostPlayRanker.rank(listOf(p("x", "X")), heat, PostPlayPersonal(isPersonal = false, recommended = own), limit = 5)
        assertEquals(listOf("x"), unfilled.map { it.preview.id })
    }

    @Test fun equallyRelevantTitlesAreNotAllOneKind() {
        val crimes = (1..5).map { p("c$it", "Crime $it", 1996, listOf("Crime", "Drama"), rating = "7.5") }
        val comedy = p("k", "Comedy", 1996, listOf("Comedy"), rating = "7.5")
        val picks = PostPlayRanker.rank(crimes + comedy, heat.copy(genres = emptyList()), limit = 3)
        assertTrue(picks.any { it.preview.id == "k" })
    }

    @Test fun relevanceToWhatWasWatchedStillBeatsVariety() {
        val crimes = (1..3).map { p("c$it", "Crime $it", 1996, listOf("Crime", "Drama", "Thriller"), rating = "7.5") }
        val comedy = p("k", "Comedy", 1996, listOf("Comedy"), rating = "7.5")
        val picks = PostPlayRanker.rank(crimes + comedy, heat, limit = 3)
        assertTrue(picks.none { it.preview.id == "k" })
    }

    @Test fun theFeaturedTitleHasAPictureWhenOneOfTheFirstFewDoes() {
        val noArt = p("n", "No art", 1996, listOf("Crime", "Drama", "Thriller"), art = false, rating = "9.0")
        val art = p("a", "Art", 1996, listOf("Crime", "Drama"), art = true, rating = "8.0")
        val picks = PostPlayRanker.rank(listOf(noArt, art), heat)
        assertEquals("a", picks.first().preview.id)
        assertEquals(2, picks.size)
    }

    @Test fun nothingRelatedMeansNothingOffered() {
        assertTrue(PostPlayRanker.rank(emptyList(), heat).isEmpty())
        assertFalse(PostPlayRanker.rank(listOf(p("tt0113277", "Heat", 1995)), heat).isNotEmpty())
    }

    @Test fun theLimitIsHonoured() {
        val many = (1..30).map { p("m$it", "M$it", 1990 + it % 10, listOf("Crime")) }
        assertEquals(PostPlayRanker.DEFAULT_LIMIT, PostPlayRanker.rank(many, heat).size)
    }
}
