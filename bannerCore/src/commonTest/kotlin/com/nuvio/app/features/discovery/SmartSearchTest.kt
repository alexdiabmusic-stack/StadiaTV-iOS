package com.nuvio.app.features.discovery

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.TitleMeta
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The smart search end to end against a fake provider: what is asked of TMDB, what is applied on the device, and what is ranked. */
class SmartSearchTest {
    private fun m(id: Int, tv: Boolean, name: String, genres: List<Int> = emptyList(), year: Int = 2015, average: Double = 7.5, votes: Int = 1000) =
        TitleMeta(
            id, tv, name, genres = genres, releaseDate = "$year-06-01", voteAverage = average, voteCount = votes, popularity = 50.0,
            preview = MetaPreview(id = "tmdb:$id", type = if (tv) "series" else "movie", name = name, poster = "p$id"),
        )

    private class Fake : SmartSearchBackend {
        val people = HashMap<String, Int>(); val keywords = HashMap<String, Int>(); val companies = HashMap<String, Int>()
        var titles = HashMap<String, TitleRef>()
        val discoverCalls = ArrayList<Pair<Boolean, Map<String, String>>>()
        var movies: List<TitleMeta> = emptyList(); var shows: List<TitleMeta> = emptyList()
        var recs: List<TitleMeta> = emptyList(); val credits = HashMap<Int, List<TitleMeta>>()
        val unavailable = HashSet<String>(); var availabilityChecks = 0
        override suspend fun personId(name: String) = people[name]
        override suspend fun keywordId(name: String) = keywords[name]
        override suspend fun companyId(name: String) = companies[name]
        override suspend fun titleRef(name: String, type: SearchMediaType?) = titles[name]
        override suspend fun discover(tv: Boolean, params: Map<String, String>): List<TitleMeta> { discoverCalls += tv to params; return if (tv) shows else movies }
        override suspend fun recommendationsOf(ref: TitleRef) = recs
        override suspend fun creditsOf(personId: Int, tv: Boolean) = credits[personId].orEmpty().filter { it.tv == tv }
        override suspend fun available(meta: TitleMeta): Boolean { availabilityChecks++; return meta.key !in unavailable }
    }

    private fun parse(q: String) = SearchQueryParser.parse(q, 2026)

    @Test
    fun anOrdinaryTitleSearchIsNeverRunThroughTheSmartPath() = runTest {
        val fake = Fake()
        val r = SmartSearch(fake).run(parse("Heat"))
        assertTrue(r.items.isEmpty()); assertTrue(fake.discoverCalls.isEmpty())
    }

    @Test
    fun aGenreAndTypeBecomeADiscoverRequestForThatTypeOnly() = runTest {
        val fake = Fake().also { it.shows = listOf(m(1, true, "Show", listOf(80))) }
        val r = SmartSearch(fake).run(parse("crime series"))
        assertEquals(listOf(true), fake.discoverCalls.map { it.first })
        assertEquals("80", fake.discoverCalls.single().second["with_genres"])
        assertEquals(listOf("Show"), r.items.map { it.name })
    }

    @Test
    fun withoutATypeBothFilmsAndSeriesAreSearchedAndRankedTogether() = runTest {
        val fake = Fake().also {
            it.movies = listOf(m(1, false, "Good Film", average = 8.4, votes = 8000), m(2, false, "Meh Film", average = 6.0, votes = 500))
            it.shows = listOf(m(3, true, "Good Show", average = 8.9, votes = 9000))
        }
        val r = SmartSearch(fake).run(parse("crime"))
        assertEquals(2, fake.discoverCalls.size)
        assertEquals(listOf("Good Show", "Good Film", "Meh Film"), r.items.map { it.name })
    }

    @Test
    fun aPersonOnFilmsIsLookedUpAndAskedForByDiscover() = runTest {
        val fake = Fake().also { it.people["Tom Hanks"] = 31; it.movies = listOf(m(1, false, "Big")) }
        SmartSearch(fake).run(parse("movies with Tom Hanks"))
        assertEquals("31", fake.discoverCalls.single().second["with_people"])
    }

    @Test
    fun aPersonOnSeriesUsesTheirOwnCreditsBecauseTmdbCannotFilterShowsByCast() = runTest {
        val fake = Fake().also {
            it.people["Bryan Cranston"] = 17419
            it.credits[17419] = listOf(m(1, true, "Breaking Bad", listOf(18, 80)), m(2, true, "Sitcom", listOf(35)), m(3, false, "A Film"))
        }
        val r = SmartSearch(fake).run(parse("crime series starring Bryan Cranston"))
        assertTrue(fake.discoverCalls.isEmpty())
        assertEquals(listOf("Breaking Bad"), r.items.map { it.name }) // the comedy and the film are narrowed out
    }

    @Test
    fun keywordsAndExcludedCompaniesAreResolvedAndNamesThatCannotBeFoundAreReported() = runTest {
        val fake = Fake().also { it.keywords["heist"] = 10051; it.movies = listOf(m(1, false, "Heist Film")) }
        val r = SmartSearch(fake).run(parse("heist movies not Disney"))
        assertEquals("10051", fake.discoverCalls.single().second["with_keywords"])
        assertTrue("without_companies" !in fake.discoverCalls.single().second)
        assertEquals(listOf("Disney"), r.notFound)

        fake.companies["Disney"] = 2
        fake.discoverCalls.clear()
        SmartSearch(fake).run(parse("heist movies not Disney"))
        assertEquals("2", fake.discoverCalls.single().second["without_companies"])
    }

    @Test
    fun similarToATitleUsesItsRecommendationsNarrowedByTheOtherFilters() = runTest {
        val fake = Fake().also {
            it.titles["Breaking Bad"] = TitleRef(true, 1396, "Breaking Bad")
            it.recs = listOf(m(1, true, "Better Call Saul", listOf(80, 18)), m(2, true, "Comedy Show", listOf(35)), m(3, false, "A Film", listOf(80)))
        }
        val r = SmartSearch(fake).run(parse("crime series similar to Breaking Bad"))
        assertTrue(fake.discoverCalls.isEmpty())
        assertEquals(listOf("Better Call Saul"), r.items.map { it.name })
    }

    @Test
    fun theWatchedSavedAndAvailableFiltersAreAppliedOnTheDevice() = runTest {
        val fake = Fake().also {
            it.movies = listOf(m(1, false, "Seen"), m(2, false, "Saved Unseen"), m(3, false, "Elsewhere"))
            it.unavailable += "movie:3"
        }
        val filters = SmartSearchFilters(isWatched = { it.name == "Seen" }, isSaved = { it.name.startsWith("Saved") })
        assertEquals(setOf("Saved Unseen", "Elsewhere"), SmartSearch(fake).run(parse("movies i haven't watched"), filters).items.map { it.name }.toSet())
        assertEquals(listOf("Saved Unseen"), SmartSearch(fake).run(parse("movies in my list"), filters).items.map { it.name })
        assertEquals(setOf("Seen", "Saved Unseen"), SmartSearch(fake).run(parse("movies available now"), filters).items.map { it.name }.toSet())
    }

    @Test
    fun theResultIsCappedAndItemsWithoutAPictureAreLeftOut() = runTest {
        val noPicture = m(99, false, "No poster").copy(preview = null)
        val fake = Fake().also { it.movies = (1..50).map { i -> m(i, false, "F$i", average = 5.0 + i / 20.0) } + noPicture }
        val r = SmartSearch(fake).run(parse("movies"), limit = 10)
        assertEquals(10, r.items.size)
        assertTrue(r.items.none { it.name == "No poster" })
    }
}
