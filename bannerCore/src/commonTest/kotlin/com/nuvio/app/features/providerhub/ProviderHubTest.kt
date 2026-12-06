package com.nuvio.app.features.providerhub

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.providerhub.StreamingProviders.onlyMovies
import com.nuvio.app.features.providerhub.StreamingProviders.onlyShows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderHubTest {

    @Test
    fun datesRoundTripAndShift() {
        for (iso in listOf("1970-01-01", "2000-02-29", "2026-12-05", "2024-03-01", "1999-12-31")) {
            assertEquals(iso, HubDates.fromDayNumber(HubDates.dayNumber(iso)))
        }
        assertEquals("2026-11-05", HubDates.shift("2026-12-05", -30))
        assertEquals("2024-02-29", HubDates.shift("2024-03-01", -1))
        assertEquals("2027-01-01", HubDates.shift("2026-12-31", 1))
        assertEquals("Nov 29, 2026", HubDates.pretty("2026-11-29"))
    }

    @Test
    fun everyServiceHasAFullHomeAndDirectory() {
        for (p in StreamingProviders.all) {
            val home = StreamingProviders.plan(p, HubPage.Home, month = 12, seed = 3)
            assertTrue(home.size >= 60, "${p.name} home has ${home.size} rows")
            assertEquals(home.size, home.map { it.id }.toSet().size, "${p.name} home repeats a row")
            assertEquals("continue-watching", home.first().id, "${p.name} home starts with Continue Watching")
            val directory = StreamingProviders.directory(p)
            assertTrue(directory.size >= 150, "${p.name} directory has ${directory.size} rows")
            assertEquals(directory.size, directory.map { it.id }.toSet().size)
            for (page in listOf(HubPage.Movies, HubPage.Shows, HubPage.Originals, HubPage.NewAndHot, HubPage.Kids)) {
                assertTrue(StreamingProviders.plan(p, page, 12, 3).isNotEmpty(), "${p.name} ${page.key} is empty")
            }
            for (brand in p.brands) {
                assertTrue(StreamingProviders.plan(p, HubPage(HubPageKind.Brand, brand.id), 12, 3).size >= 10, "${p.name} brand ${brand.id} is thin")
            }
        }
    }

    @Test
    fun moviesAndShowsPagesKeepToTheirMedium() {
        for (p in StreamingProviders.all) {
            val movies = StreamingProviders.plan(p, HubPage.Movies, 6, 1)
            assertTrue(movies.filter { it.personal == null && it.ranking == null }.all { it.tv == null && it.curated.none { c -> c.startsWith("tv:") } })
            val shows = StreamingProviders.plan(p, HubPage.Shows, 6, 1)
            assertTrue(shows.filter { it.personal == null && it.ranking == null }.all { it.movie == null && it.curated.none { c -> !c.startsWith("tv:") } })
        }
    }

    @Test
    fun franchiseRowsCountAsFilms() {
        val row = HubRowDef("f", "F", HubFamily.Franchise, curated = listOf("collection:10"), curatedOnly = true)
        assertTrue(row.hasMovies)
        assertFalse(row.hasShows)
        assertNotNull(row.onlyMovies())
        assertNull(row.onlyShows())
    }

    @Test
    fun seasonalRowsOnlyInTheirMonths() {
        val home = StreamingProviders.plan(StreamingProviders.netflix, HubPage.Home, month = 7, seed = 0)
        assertTrue(home.all { it.isInSeason(7) })
        val december = StreamingProviders.plan(StreamingProviders.netflix, HubPage.Home, month = 12, seed = 0)
        assertTrue(december.any { it.months?.contains(12) == true }, "December has a holiday row")
    }

    @Test
    fun discoverQueryAddsTheServiceAndExpandsDates() {
        val ctx = HubContext(StreamingProviders.netflix, "CA", listOf(8, 1796))
        val q = ProviderHubEngine.discoverQuery(ctx, tv = false, params = mapOf("primary_release_date.gte" to "{DAYS:-0}", "sort_by" to "vote_average.desc"))
        assertEquals("CA", q["watch_region"])
        assertEquals("8|1796", q["with_watch_providers"])
        assertEquals("vote_average.desc", q["sort_by"])
        assertFalse(q.getValue("primary_release_date.gte").contains('{'))
        assertEquals("10", ProviderHubEngine.discoverQuery(ctx, true, emptyMap())["vote_count.gte"])
    }

    @Test
    fun diversityMovesRepeatsBackButKeepsRankings() {
        fun m(id: String) = MetaPreview(id = id, type = "movie", name = id)
        val items = listOf(m("a"), m("b"), m("c"))
        val plain = HubRowDef("x", "X", HubFamily.Popular, movie = emptyMap())
        assertEquals(listOf("b", "c", "a"), HubDiversity.spread(plain, items, setOf("movie:a")).map { it.id })
        val ranked = plain.copy(ranking = RankingKind.PopularMovies)
        assertEquals(listOf("a", "b", "c"), HubDiversity.spread(ranked, items, setOf("movie:a")).map { it.id })
    }

    @Test
    fun pagesParseBack() {
        for (page in listOf(HubPage.Home, HubPage.Movies, HubPage.Kids, HubPage(HubPageKind.Brand, "pixar"))) {
            assertEquals(page, HubPage.parse(page.key))
        }
        assertEquals(StreamingProviders.hbo, StreamingProviders.of("hbomax"))
    }
}
