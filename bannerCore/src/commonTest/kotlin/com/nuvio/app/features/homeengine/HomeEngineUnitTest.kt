package com.nuvio.app.features.homeengine

import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeEngineUnitTest {
    private val day = 86_400_000L
    private val now = HomeFixtures.msOf(HomeFixtures.TODAY)

    private fun facts(key: String, vararg genres: Int, tv: Boolean = false, keywords: List<Int> = emptyList()) =
        TitleFacts(key, key, tv, genres = genres.toList(), keywords = keywords)

    private fun candidate(key: String, vararg genres: Int, date: String = "2015-05-01", va: Double = 7.5, vc: Int = 2000, runtime: Int? = null, tv: Boolean = false) =
        HomeCandidate(
            key = key, tmdbId = key.substringAfter(':').toInt(), tv = tv, name = key,
            preview = MetaPreview(id = "tmdb:${key.substringAfter(':')}", type = if (tv) "series" else "movie", name = key, poster = "p"),
            genres = genres.toList(), releaseDate = date, voteAverage = va, voteCount = vc, runtime = runtime,
            availability = Availability.ReleasedForHome,
        )

    // -------------------------------------------------------------------------------------------- Taste (phase 1)

    @Test fun recentViewingOutweighsOldViewingOfTheSameKind() {
        val taste = ProfileTasteEngine.build(
            1,
            listOf(
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:1", 27), now - 700 * day),
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:2", 878), now - 5 * day),
            ),
            now,
        )
        assertTrue(taste.genres[878] > taste.genres[27], "recent sci-fi ${taste.genres[878]} vs old horror ${taste.genres[27]}")
    }

    @Test fun explicitLoveDoesNotDecay() {
        val old = ProfileTasteEngine.build(1, listOf(TasteInteraction(InteractionKind.Love, facts("movie:1", 18), now - 900 * day)), now)
        val fresh = ProfileTasteEngine.build(1, listOf(TasteInteraction(InteractionKind.Love, facts("movie:1", 18), now - day)), now)
        assertEquals(fresh.genres[18], old.genres[18], 1e-9)
    }

    @Test fun aLongSitcomDoesNotDrownOutEverythingElse() {
        val taste = ProfileTasteEngine.build(
            1,
            listOf(
                TasteInteraction(InteractionKind.CompletedEpisode, facts("tv:1", 35, tv = true), now - day, count = 150),
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:2", 878), now - day),
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:3", 878), now - day),
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:4", 878), now - day),
            ),
            now,
        )
        assertTrue(taste.genres[878] >= taste.genres[35] * 0.9, "sci-fi ${taste.genres[878]} vs sitcom ${taste.genres[35]}")
    }

    @Test fun notInterestedPullsATitlesThemesDown() {
        val taste = ProfileTasteEngine.build(
            1,
            listOf(
                TasteInteraction(InteractionKind.CompletedMovie, facts("movie:1", 35), now - day),
                TasteInteraction(InteractionKind.NotInterested, facts("movie:9", 27, keywords = listOf(500)), now - day),
            ),
            now,
        )
        assertTrue(taste.genres[27] < 0, "horror after Not Interested: ${taste.genres[27]}")
        assertTrue(taste.match(candidate("movie:20", 27)) < taste.match(candidate("movie:21", 35)))
    }

    @Test fun aNewProfileHasNoTasteAndZeroConfidence() {
        val t = ProfileTasteEngine.build(1, emptyList(), now)
        assertTrue(t.isNew)
        assertEquals(0.0, t.confidence)
    }

    @Test fun bayesianQualityDistrustsAHandfulOfVotes() {
        assertTrue(BayesianQuality.score(9.2, 12, false) < BayesianQuality.score(8.0, 15_000, false))
        assertTrue(BayesianQuality.score(8.0, 15_000, false) > 7.8)
    }

    @Test fun historyBecomesInteractionsWithRatingsEpisodesAndRewatches() {
        val history = HomeFixtures.historyFor(HomeFixtures.Profile.Sitcom, now)
        val interactions = PersonalCandidates.interactionsFromHistory(history)
        assertTrue(interactions.any { it.kind == InteractionKind.Love })
        assertTrue(interactions.any { it.kind == InteractionKind.CompletedEpisode && it.count > 1 })
        val noRatings = PersonalCandidates.interactionsFromHistory(history, useRatings = false)
        assertTrue(noRatings.none { it.kind == InteractionKind.Love || it.kind == InteractionKind.HighRating })
    }

    // -------------------------------------------------------------------------------------------- Eligibility (negative fixtures)

    private val today = HomeFixtures.TODAY

    @Test fun aLongFilmNeverJoinsUnder90Minutes() {
        val def = HomeRowRegistry["under-90-minutes"]!!
        assertEquals(RejectReason.Runtime, HomeEligibility.reject(def, candidate("movie:1", 35, runtime = 128), today, ProfileConstraints()))
        assertNull(HomeEligibility.reject(def, candidate("movie:2", 35, runtime = 84), today, ProfileConstraints()))
    }

    @Test fun familyRowsRejectHorror() {
        val def = HomeRowRegistry.definitions.first { it.filter.familySafe }
        assertNotNull(HomeEligibility.reject(def, candidate("movie:1", 10751, 27), today, ProfileConstraints()))
    }

    @Test fun onlyMurdersIsNotASmallTownMystery() {
        val rejected = CuratedContentRegistry.rejected["small-town-mysteries"].orEmpty()
        assertEquals(1, rejected.size, "Only Murders in the Building should be a recorded editorial reject")
        assertTrue(CuratedContentRegistry.isRejected("small-town-mysteries", rejected.first()))
    }

    @Test fun upcomingAndWatchedTitlesStayOutOfOrdinaryRows() {
        val def = HomeRowRegistry["popular-movies"]!!
        val future = candidate("movie:1", 28, date = "2027-06-01").copy(availability = Availability.Upcoming)
        assertEquals(RejectReason.Upcoming, HomeEligibility.reject(def, future, today, ProfileConstraints()))
        val watched = ProfileConstraints(watched = setOf("movie:2"))
        assertEquals(RejectReason.Watched, HomeEligibility.reject(def, candidate("movie:2", 28), today, watched))
        assertNull(HomeEligibility.reject(HomeRowRegistry["watch-it-again"]!!, candidate("movie:2", 28), today, watched))
        assertEquals(RejectReason.Feedback, HomeEligibility.reject(def, candidate("movie:3", 28), today, ProfileConstraints(excluded = setOf("movie:3"))))
    }

    // -------------------------------------------------------------------------------------------- Diversity

    @Test fun aTitleAppearsAtMostTwiceAndOnceInTheFirstRows() {
        val pool = (1..40).map { candidate("movie:$it", 28) }
        val defs = (0 until 12).map { i -> HomeRowRegistry.selectable.filter { it.duplicatePolicy == DuplicatePolicy.Suppress }[i] }
        val out = HomeDiversityEngine.suppress(defs.map { it to pool }, DiversityRules())
        val counts = out.flatten().groupingBy { it.key }.eachCount()
        assertTrue(counts.values.all { it <= 2 }, "max appearances ${counts.values.maxOrNull()}")
        val firstRows = out.take(DiversityRules().exclusiveRows).flatten()
        assertEquals(firstRows.size, firstRows.distinctBy { it.key }.size, "first rows share a title")
    }

    @Test fun eachTitleGoesToTheOneRowItFitsBest() {
        val christmas = HomeRowRegistry["christmas-comedies"]!!
        val feelGood = HomeRowRegistry["feel-good-comedies"]!!
        // Four Christmas comedies are hand-picked for the Christmas row and also turn up in the generic comedy query.
        val shared = (1..4).map { candidate("movie:${100 + it}", 35) }
        val xmasOwn = (1..8).map { candidate("movie:${200 + it}", 35) }
        val comedyOwn = (1..10).map { candidate("movie:${300 + it}", 35) }
        fun scored(list: List<HomeCandidate>) = list.mapIndexed { i, c -> ScoredCandidate(c, 1.0 - i * 0.01, emptyMap()) }
        val placed = HomeDiversityEngine.place(
            listOf(
                PlacementRow(feelGood, scored(shared + comedyOwn), poolSize = 4000),
                PlacementRow(christmas, scored(shared.map { it.copy(curated = true) } + xmasOwn.map { it.copy(curated = true) }), poolSize = 150),
            ),
        )
        val feelGoodKeys = placed[0].map { it.key }.toSet()
        val christmasKeys = placed[1].map { it.key }.toSet()
        assertTrue(shared.all { it.key in christmasKeys }, "hand-picked Christmas comedies belong in the Christmas row")
        assertTrue(feelGoodKeys.intersect(christmasKeys).isEmpty(), "a title on two rows")
        assertEquals(10, feelGoodKeys.size, "the comedy row keeps its own titles")
    }

    @Test fun aRowShortOfItsMinimumTakesBackSharedTitles() {
        val wide = HomeRowRegistry["feel-good-comedies"]!!
        val narrow = HomeRowRegistry["christmas-comedies"]!!
        // The narrow row's titles all fit the wide row better; it still keeps its minimum, from a row that can spare them.
        val pool = (1..30).map { candidate("movie:${400 + it}", 35) }
        fun scored(list: List<HomeCandidate>) = list.mapIndexed { i, c -> ScoredCandidate(c, 1.0 - i * 0.01, emptyMap()) }
        val placed = HomeDiversityEngine.place(
            listOf(PlacementRow(wide, scored(pool.map { it.copy(curated = true) }), 100), PlacementRow(narrow, scored(pool.take(12)), 5000)),
        )
        assertTrue(placed[1].size >= narrow.minItems, "narrow row has ${placed[1].size}")
        assertTrue(placed[0].map { it.key }.intersect(placed[1].map { it.key }.toSet()).isEmpty())
    }

    @Test fun oneCharacterDoesNotBunchUpInARow() {
        val mickey = (1..7).map { i -> candidate("movie:${500 + i}", 16).let { it.copy(name = "Mickey's Christmas $i", preview = it.preview.copy(name = "Mickey's Christmas $i")) } }
        val others = (1..30).map { i -> "Holiday Film $i" }
            .mapIndexed { i, n -> candidate("movie:${600 + i}", 16).let { it.copy(name = n, preview = it.preview.copy(name = n)) } }
        val spread = TitleGroups.spread(mickey + others)
        assertEquals(37, spread.size, "nothing is dropped")
        val firstTwenty = spread.take(20)
        assertTrue(firstTwenty.count { TitleGroups.of(it) == "name:mickey" } <= 2, firstTwenty.joinToString { it.name })
        // Titles already on screen stay put when more are added.
        val more = TitleGroups.spread(spread.take(10) + mickey.take(2).map { it.copy(key = it.key + "x") }, keep = 10)
        assertEquals(spread.take(10).map { it.key }, more.take(10).map { it.key })
        assertEquals("mickey", TitleGroups.stem("Mickey Saves Christmas"))
        assertEquals("grinch", TitleGroups.stem("How the Grinch Stole Christmas"))
        assertEquals("clause", TitleGroups.stem("The Santa Clause 2"))
    }

    @Test fun rowsNamedForATimeOnlyAppearThen() {
        val lateNight = HomeRowRegistry["late-night-laughs"]!!
        val tonight = HomeRowRegistry["tonights-movie-picks"]!!
        val weekend = HomeRowRegistry["weekend-binges"]!!
        val dates = (1..7).map { "2026-12-0$it" }
        val weekday = dates.first { HomeContext.of(it, 12).dayOfWeek in 1..4 }
        val saturday = dates.first { HomeContext.of(it, 12).dayOfWeek == 6 }
        assertFalse(lateNight.context.allowsTime(HomeContext.of(weekday, 9)), "Late Night Laughs in the morning")
        assertTrue(lateNight.context.allowsTime(HomeContext.of(weekday, 23)))
        assertTrue(lateNight.context.allowsTime(HomeContext.of(weekday, 1)))
        assertFalse(tonight.context.allowsTime(HomeContext.of(weekday, 10)), "Tonight's Movie Picks at 10 am")
        assertTrue(tonight.context.allowsTime(HomeContext.of(weekday, 19)))
        assertFalse(weekend.context.allowsTime(HomeContext.of(weekday, 20)), "Weekend Binges on a weekday")
        assertTrue(weekend.context.allowsTime(HomeContext.of(saturday, 11)))
        // Rows that only lean on a time of day (Comfort Shows) are not held to it.
        assertTrue(HomeRowRegistry["comfort-shows"]!!.context.allowsTime(HomeContext.of(weekday, 15)))
        // The planner never offers a row out of its time.
        val input = ComposerInput(1, ProfileTaste.empty(1), PersonalSignals(), HomeContext.of(weekday, 9))
        assertFalse(HomePageComposer.eligible(lateNight, input))
        // A page from late at night is not reused in the morning.
        val cache = HomeSnapshotCache(MemoryEngineStore())
        assertTrue(cache.signature(HomeEngineSettings(), emptySet(), HomeContext.of(weekday, 23)) != cache.signature(HomeEngineSettings(), emptySet(), HomeContext.of(weekday, 9)))
    }

    @Test fun overlapIsTheSharedShareOfTheSmallerRow() {
        assertEquals(0.5, HomeDiversityEngine.overlap(listOf("a", "b", "c", "d"), listOf("a", "b", "x", "y")), 1e-9)
    }

    // -------------------------------------------------------------------------------------------- Seasonal calendar

    private fun ctx(date: String, hour: Int = 20, region: String = "US") = HomeContext.of(date, hour, region)

    @Test fun seasonalRelevanceOnTheSpecDates() {
        assertTrue(SeasonalCalendar.relevance("christmas", ctx("2026-12-20")) >= 0.95)
        assertEquals(0.0, SeasonalCalendar.relevance("halloween", ctx("2026-12-20")))
        assertTrue(SeasonalCalendar.relevance("halloween", ctx("2026-10-25")) >= 0.95)
        assertEquals(0.0, SeasonalCalendar.relevance("christmas", ctx("2026-10-25")))
        assertTrue(SeasonalCalendar.relevance("valentines", ctx("2027-02-14")) >= 0.95)
        assertTrue(SeasonalCalendar.relevance("summer", ctx("2026-07-15")) >= 0.7)
        assertEquals(0.0, SeasonalCalendar.relevance("christmas", ctx("2026-07-15")))
        assertTrue(SeasonalCalendar.relevance("back-to-school", ctx("2026-09-01")) >= 0.75)
        assertTrue(SeasonalCalendar.relevance("fresh-starts", ctx("2027-01-10")) >= 0.6)
        assertEquals(0.0, SeasonalCalendar.relevance("christmas", ctx("2027-01-10")))
        // Ramps reach across the new year: Christmas is still a little relevant on Jan 2.
        assertTrue(SeasonalCalendar.relevance("christmas", ctx("2027-01-02")) > 0.0)
    }

    @Test fun regionalEventsOnlyApplyInTheirRegion() {
        assertTrue(SeasonalCalendar.relevance("family-gatherings", ctx("2026-11-26", region = "US")) > 0.5)
        assertEquals(0.0, SeasonalCalendar.relevance("family-gatherings", ctx("2026-11-26", region = "CA")))
        assertTrue(SeasonalCalendar.relevance("family-gatherings-ca", ctx("2026-10-12", region = "CA")) > 0.5)
    }

    @Test fun dayPartsAndWeekends() {
        assertEquals(DayPart.Morning, ctx(today, 7).dayPart)
        assertEquals(DayPart.LateNight, ctx(today, 23).dayPart)
        assertTrue(ctx("2026-12-04", 19).weekend, "Friday evening counts as weekend") // 2026-12-04 is a Friday
        assertFalse(ctx("2026-12-02", 19).weekend)
    }

    // -------------------------------------------------------------------------------------------- Feedback, exposure, snapshots

    @Test fun feedbackIsPerProfileAndUndoable() {
        val store = RecommendationFeedbackStore(MemoryEngineStore())
        store.setTitle(1, TitleFeedback("movie:5", TitleFeedbackKind.NotInterested, keywords = listOf(10, 11), atMs = now), "no")
        store.setRow(1, RowFeedback("westerns", RowFeedbackKind.Hide, now), "hide")
        assertEquals(setOf("movie:5"), store.excludedKeys(1))
        assertEquals(setOf("westerns"), store.hiddenRows(1))
        assertTrue(store.excludedKeys(2).isEmpty(), "profile 2 must not see profile 1's feedback")
        assertEquals("hide", store.undo(1)?.description)
        assertTrue(store.hiddenRows(1).isEmpty())
        assertEquals("no", store.undo(1)?.description)
        assertTrue(store.excludedKeys(1).isEmpty())
        assertNull(store.undo(1))
    }

    @Test fun undoRestoresWhatAnEntryWasBefore() {
        val store = RecommendationFeedbackStore(MemoryEngineStore())
        store.setRow(1, RowFeedback("anime", RowFeedbackKind.ShowMore, now), "more")
        store.setRow(1, RowFeedback("anime", RowFeedbackKind.ShowLess, now), "less")
        assertEquals(-0.15, store.rowBoost(1, "anime"))
        store.undo(1)
        assertEquals(0.15, store.rowBoost(1, "anime"))
    }

    @Test fun resetKeepsSettingsAndScopesWhatItClears() {
        val store = RecommendationFeedbackStore(MemoryEngineStore())
        store.updateSettings(1, HomeEngineSettings(seasonal = false))
        store.setTitle(1, TitleFeedback("movie:1", TitleFeedbackKind.HideFromHome, atMs = now), "hide")
        store.setTitle(1, TitleFeedback("movie:2", TitleFeedbackKind.MoreLikeThis, atMs = now), "more")
        store.reset(1, RecommendationFeedbackStore.ResetScope.HiddenRowsAndTitles)
        assertEquals(listOf("movie:2"), store.titles(1).map { it.key })
        store.reset(1, RecommendationFeedbackStore.ResetScope.Everything)
        assertTrue(store.titles(1).isEmpty())
        assertFalse(store.settings(1).seasonal)
    }

    @Test fun feedbackSurvivesARestart() {
        val backing = MemoryEngineStore()
        RecommendationFeedbackStore(backing).setTitle(3, TitleFeedback("tv:7", TitleFeedbackKind.HideFromHome, atMs = now), "hide")
        assertEquals(setOf("tv:7"), RecommendationFeedbackStore(backing).excludedKeys(3))
    }

    @Test fun aRowShownThreeDaysAndNeverUsedIsRested() {
        val exposure = HomeExposureTracker(MemoryEngineStore())
        val d0 = 20_000L
        (0 until 3).forEach { exposure.recordPage(1, d0 + it, listOf("westerns" to listOf("movie:1"))) }
        assertTrue(exposure.ignored(1, d0 + 2, "westerns"))
        exposure.recordEngagement(1, d0 + 2, "westerns")
        assertFalse(exposure.ignored(1, d0 + 2, "westerns"))
        assertFalse(exposure.ignored(2, d0 + 2, "westerns"))
    }

    @Test fun snapshotsRoundTripAndExpire() {
        val store = MemoryEngineStore()
        val cache = HomeSnapshotCache(store, maxAgeMs = 1000)
        val def = HomeRowRegistry["popular-movies"]!!
        cache.save(1, 10_000, "sig", listOf(HomeRowInstance(def, "Popular Movies", listOf(candidate("movie:1", 28)), 0.7)))
        val snap = cache.load(1, 10_500)
        assertNotNull(snap)
        assertEquals("Popular Movies", snap.rows.single().title)
        assertEquals("movie:1", snap.rows.single().items.single().key)
        assertNull(cache.load(1, 12_000), "expired snapshot")
        assertNull(cache.load(2, 10_500), "another profile")
    }

    // -------------------------------------------------------------------------------------------- Request scheduler

    @Test fun identicalRequestsAreCoalescedIntoOne() = runTest {
        com.nuvio.app.features.tmdb.TmdbRuntime.apiKey = { "k" }
        var calls = 0
        val s = TmdbRequestScheduler(transport = { calls++; delay(50); TransportResult(200, "{\"results\":[]}") })
        (1..10).map { async { s.get("movie/popular", emptyMap(), 60_000) } }.awaitAll()
        assertEquals(1, calls)
        s.get("movie/popular", emptyMap(), 60_000)
        assertEquals(1, calls, "answer reused within its TTL")
    }

    @Test fun neverMoreThanFourRequestsInFlight() = runTest {
        com.nuvio.app.features.tmdb.TmdbRuntime.apiKey = { "k" }
        var running = 0
        var peak = 0
        val s = TmdbRequestScheduler(transport = {
            running++; peak = maxOf(peak, running); delay(20); running--
            TransportResult(200, "{}")
        })
        (1..20).map { i -> async { s.get("movie/$i", emptyMap(), 60_000) } }.awaitAll()
        assertTrue(peak <= 4, "peak $peak")
        assertEquals(4, s.stats.maxInFlight.coerceAtMost(4))
    }

    @Test fun rateLimitedRequestsWaitAndRetry() = runTest {
        com.nuvio.app.features.tmdb.TmdbRuntime.apiKey = { "k" }
        var calls = 0
        val s = TmdbRequestScheduler(transport = { calls++; if (calls == 1) TransportResult(429, null, 1) else TransportResult(200, "{\"ok\":1}") })
        assertNotNull(s.get("trending/all/day", emptyMap(), 1000))
        assertEquals(2, calls)
        assertEquals(1, s.stats.rateLimited)
        var always = 0
        val s2 = TmdbRequestScheduler(maxRetries = 2, transport = { always++; TransportResult(429, null) })
        assertNull(s2.get("x", emptyMap(), 1000))
        assertEquals(3, always, "bounded retries")
    }

    @Test fun anAnswerIsAskedAgainAfterItsTtl() = runTest {
        com.nuvio.app.features.tmdb.TmdbRuntime.apiKey = { "k" }
        var t = 0L
        var calls = 0
        val s = TmdbRequestScheduler(clock = { t }, transport = { calls++; TransportResult(200, "{}") })
        s.get("a", emptyMap(), 1000); t = 500; s.get("a", emptyMap(), 1000); t = 1600; s.get("a", emptyMap(), 1000)
        assertEquals(2, calls)
    }

    // -------------------------------------------------------------------------------------------- Keyword queries

    @Test fun keywordRulesBecomeTmdbOrAndNotParameters() {
        val terms = HomeRowRegistry.keywordTerms().take(3).toList()
        val p = KeywordRegistry.params(KeywordRule(anyOf = terms.take(2), noneOf = terms.drop(2)))
        assertTrue(p["with_keywords"]!!.contains("|"))
        assertNotNull(p["without_keywords"])
    }
}
