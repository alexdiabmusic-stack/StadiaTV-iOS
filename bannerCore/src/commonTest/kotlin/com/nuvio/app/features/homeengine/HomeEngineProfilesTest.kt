package com.nuvio.app.features.homeengine

import com.nuvio.app.features.homeengine.HomeFixtures.Profile
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 26: the eight simulated profiles and the six seasonal dates, run through the real engine, composer, ranking and TMDB
 * provider against a fake TMDB built from the verified registry. Each test prints the page it got, so the report can quote it.
 */
class HomeEngineProfilesTest {
    private suspend fun page(profile: Profile, date: String = HomeFixtures.TODAY, hour: Int = 20, id: Int = 7): Pair<HomeEngineState, HomeFixtures.FakeTmdb> {
        val fake = HomeFixtures.FakeTmdb()
        val (engine, _) = HomeFixtures.engine(fake, clock = { HomeFixtures.msOf(date, hour) })
        val state = engine.buildNow(HomeFixtures.inputs(profile, id, date, hour))
        val d = state.diagnostics!!
        println("=== $profile on $date ${hour}:00 — ${state.rows.size} rows, ${fake.requests} TMDB requests, ${d.totalMs} ms")
        state.rows.forEachIndexed { i, r ->
            println("  ${i + 1}. ${r.title} [${r.definition.id}/${r.definition.family}/${r.definition.layout}]${if (r.exploration) " (explore)" else ""} — " +
                r.items.take(4).joinToString { it.name } + " (${r.items.size})")
        }
        println(d.report())
        return state to fake
    }

    private fun HomeEngineState.ids() = rows.map { it.definition.id }

    /** Rules every page must keep, whatever the profile (spec 5.6, 17, 25). */
    private fun assertPageRules(state: HomeEngineState, profile: Profile) {
        val rows = state.rows
        // The fixture catalogue is the 448 verified titles, none released in the last year, so New on Digital, New Series,
        // Coming to Digital and New Episodes cannot fill here and small themed rows stay under their minimum. The 22-28 target
        // is checked against live TMDB in the app (see HOME_ENGINE_TEST_PLAN.md); here the page must still be well filled.
        // The page counts the 4 anchor rows the app draws itself (Continue Watching, Top 10, Recommended, Explore).
        val page = rows.size + 4
        assertTrue(page in 19..28, "$profile: ${rows.size} engine rows + 4 app rows")
        val ordinary = rows.filter { it.definition.duplicatePolicy == DuplicatePolicy.Suppress && it.definition.layout != RowLayout.CollectionCards }
        val counts = ordinary.flatMap { r -> r.items.map { it.key } }.groupingBy { it }.eachCount()
        // Each title is on one engine row only: the one it fits best.
        assertTrue(counts.values.all { it <= 1 }, "$profile: titles on more than one row: ${counts.filter { it.value > 1 }.keys.take(5)}")
        rows.zipWithNext().forEach { (a, b) ->
            assertFalse(a.definition.layout == RowLayout.Landscape && b.definition.layout == RowLayout.Landscape, "$profile: landscape rows back to back: ${a.definition.id}, ${b.definition.id}")
            assertFalse(a.definition.family == RowFamily.Genre && b.definition.family == RowFamily.Genre, "$profile: genre rows back to back: ${a.definition.id}, ${b.definition.id}")
        }
        rows.forEach { r -> assertTrue(r.items.size >= minOf(r.definition.minItems, 1), "$profile: ${r.definition.id} is empty") }
        // Every row can tell the member why it is there (the row menu shows it).
        rows.forEach { r -> assertFalse(r.memberReason.isNullOrBlank(), "$profile: ${r.definition.id} has no reason") }
        // A profile with no history is never told a row comes from its viewing.
        if (profile == Profile.New) assertTrue(rows.none { it.memberReason?.startsWith("Because you watch") == true || it.memberReason == "Based on what you have watched" }, "$profile: personal reason")
        // Seasonal rows only in season: none of Christmas or Halloween on Dec 4 except Christmas (in season from Nov 15).
        assertTrue(rows.none { it.definition.context.seasonalEvents.contains("halloween") }, "$profile: Halloween row in December")
        // Nothing the profile finished is offered again outside the rows made for that.
        val watched = HomeFixtures.historyFor(profile, HomeFixtures.msOf(HomeFixtures.TODAY)).filter { it.first.finishedMovie || it.first.seriesCompleted }.map { it.second.key }.toSet()
        rows.filterNot { HomeEligibility.allowsWatched(it.definition) }.forEach { r ->
            val again = r.items.filter { it.key in watched }
            assertTrue(again.isEmpty(), "$profile: ${r.definition.id} offers watched ${again.map { it.name }}")
        }
    }

    private fun rankOf(state: HomeEngineState, predicate: (HomeRowInstance) -> Boolean): Int = state.rows.indexOfFirst(predicate).let { if (it < 0) 99 else it }

    @Test fun sciFiProfile() = runTest {
        val (s, _) = page(Profile.SciFi)
        assertPageRules(s, Profile.SciFi)
        assertTrue(s.rows.any { it.definition.family == RowFamily.Personal }, "personal rows")
        val sci = rankOf(s) { r -> r.definition.family != RowFamily.Personal && r.definition.family != RowFamily.Core && (878 in r.definition.tasteGenres || 10765 in r.definition.tasteGenres) }
        val horror = rankOf(s) { r -> r.definition.tasteGenres == setOf(27) }
        assertTrue(sci < horror, "a sci-fi row ($sci) should come before a horror row ($horror)")
        assertTrue(sci < 12, "first sci-fi themed row at $sci")
    }

    @Test fun sitcomProfile() = runTest {
        val (s, _) = page(Profile.Sitcom)
        assertPageRules(s, Profile.Sitcom)
        val comedySeries = rankOf(s) { r -> r.definition.family != RowFamily.Core && 35 in r.definition.tasteGenres && r.definition.media != MediaScope.Movies }
        assertTrue(comedySeries < 12, "first comedy-series row at $comedySeries")
    }

    @Test fun horrorProfile() = runTest {
        val (s, _) = page(Profile.Horror)
        assertPageRules(s, Profile.Horror)
        val horror = rankOf(s) { r -> 27 in r.definition.tasteGenres && r.definition.family != RowFamily.Seasonal }
        assertTrue(horror < 12, "first horror row at $horror")
    }

    @Test fun familyProfile() = runTest {
        val (s, _) = page(Profile.Family)
        assertPageRules(s, Profile.Family)
        val family = rankOf(s) { r -> r.definition.filter.familySafe || 10751 in r.definition.tasteGenres || 16 in r.definition.tasteGenres }
        assertTrue(family < 10, "first family row at $family")
        val horrorRows = s.rows.take(15).filter { r -> r.definition.tasteGenres.isNotEmpty() && r.definition.tasteGenres.all { it == 27 } }
        assertTrue(horrorRows.isEmpty(), "horror rows high on a family page: ${horrorRows.map { it.definition.id }}")
        s.rows.filter { it.definition.filter.familySafe }.forEach { r ->
            assertTrue(r.items.none { 27 in it.genres }, "${r.definition.id} has a horror title")
        }
    }

    @Test fun cinemaProfile() = runTest {
        val (s, _) = page(Profile.Cinema)
        assertPageRules(s, Profile.Cinema)
        val classic = rankOf(s) { r -> r.definition.family != RowFamily.Core && r.definition.family != RowFamily.Personal && 18 in r.definition.tasteGenres }
        assertTrue(classic < 14, "first drama/cinema row at $classic")
    }

    @Test fun animeProfile() = runTest {
        val (s, _) = page(Profile.Anime)
        assertPageRules(s, Profile.Anime)
        val anime = rankOf(s) { r -> 16 in r.definition.tasteGenres }
        assertTrue(anime < 14, "first animation row at $anime")
    }

    @Test fun franchiseProfile() = runTest {
        val (s, _) = page(Profile.Franchise)
        assertPageRules(s, Profile.Franchise)
        assertTrue(s.ids().any { it == "iconic-franchises" || it == "continue-universe" || it == "complete-franchise" }, "a franchise row: ${s.ids()}")
    }

    @Test fun newProfileGetsAQualityPageWithoutPersonalRows() = runTest {
        val (s, _) = page(Profile.New)
        assertPageRules(s, Profile.New)
        assertTrue(s.rows.none { it.definition.family == RowFamily.Personal }, "personal rows for a new profile: ${s.ids()}")
        assertTrue(s.rows.none { it.exploration }, "no exploration without a taste to explore from")
        assertTrue(s.rows.take(6).any { it.definition.family == RowFamily.Core }, "core rows near the top")
    }

    @Test fun differentProfilesGetDifferentPages() = runTest {
        val sci = page(Profile.SciFi).first.ids().take(14)
        val fam = page(Profile.Family).first.ids().take(14)
        val shared = sci.intersect(fam.toSet()).size
        assertTrue(shared < 11, "sci-fi and family share $shared of their first 14 rows")
    }

    @Test fun theSamePageForTheSameDayAndProfile() = runTest {
        assertEquals(page(Profile.Horror).first.ids(), page(Profile.Horror).first.ids())
    }

    // -------------------------------------------------------------------------------------------- Seasonal dates (spec 26)

    private fun HomeEngineState.has(event: String) = rows.any { event in it.definition.context.seasonalEvents }

    @Test fun december20() = runTest {
        val (s, _) = page(Profile.SciFi, "2026-12-20")
        assertTrue(s.has("christmas"), s.ids().toString())
        assertFalse(s.has("halloween"))
        assertTrue(rankOf(s) { "christmas" in it.definition.context.seasonalEvents } < 8, "Christmas row early on Dec 20")
    }

    @Test fun october25() = runTest {
        val (s, _) = page(Profile.Sitcom, "2026-10-25")
        assertTrue(s.has("halloween"), s.ids().toString())
        assertFalse(s.has("christmas"))
    }

    @Test fun february14() = runTest {
        val (s, _) = page(Profile.Cinema, "2027-02-14")
        // Planned first as the in-season occasion. Shown only with enough titles: the fixture has 7 verified Valentine's seeds
        // and no keyword data, so here it may be reported as too thin; with TMDB the keyword query fills it.
        val plan = s.diagnostics!!.plan
        assertTrue(plan.any { p -> "valentines" in (HomeRowRegistry[p.definitionId]?.context?.seasonalEvents ?: emptySet()) && p.reason == "seasonal" }, plan.toString())
        assertFalse(s.has("christmas") || s.has("halloween"))
    }

    @Test fun july15() = runTest {
        val (s, _) = page(Profile.SciFi, "2026-07-15")
        assertTrue(s.has("summer"), s.ids().toString())
        assertFalse(s.has("christmas") || s.has("halloween") || s.has("valentines"))
    }

    @Test fun september1() = runTest {
        val (s, _) = page(Profile.Family, "2026-09-01")
        assertTrue(s.has("back-to-school"), s.ids().toString())
        assertFalse(s.has("christmas"))
    }

    @Test fun january10() = runTest {
        val (s, _) = page(Profile.New, "2027-01-10")
        assertTrue(s.has("fresh-starts") || s.has("winter"), s.ids().toString())
        assertFalse(s.has("christmas"), "Christmas is over by Jan 10")
    }

    @Test fun seasonalRowsCanBeTurnedOff() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val store = MemoryEngineStore()
        RecommendationFeedbackStore(store).updateSettings(9, HomeEngineSettings(seasonal = false))
        val (engine, _) = HomeFixtures.engine(fake, store, clock = { HomeFixtures.msOf("2026-12-20") })
        val s = engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 9, "2026-12-20"))
        assertTrue(s.rows.none { it.definition.family == RowFamily.Seasonal }, s.ids().toString())
    }

    // -------------------------------------------------------------------------------------------- Integration

    @Test fun feedbackChangesThePageAndUndoRestoresIt() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val (engine, _) = HomeFixtures.engine(fake)
        val inputs = HomeFixtures.inputs(Profile.SciFi, 3)
        val before = engine.buildNow(inputs)
        val victim = before.rows.first { it.definition.duplicatePolicy == DuplicatePolicy.Suppress && it.items.isNotEmpty() }.items.first()
        engine.notInterested(victim)
        assertTrue(engine.state.value.rows.none { r -> r.items.any { it.key == victim.key } }, "removed at once")
        val rebuilt = engine.buildNow(inputs)
        assertTrue(rebuilt.rows.none { r -> r.items.any { it.key == victim.key } }, "stays removed after a rebuild")
        val hiddenRow = rebuilt.rows.first { it.definition.family != RowFamily.Core }.definition.id
        engine.rowFeedback(hiddenRow, RowFeedbackKind.Hide)
        assertTrue(engine.buildNow(inputs).rows.none { it.definition.id == hiddenRow })
        assertEquals("Hid \"${rebuilt.rows.first { it.definition.id == hiddenRow }.title}\"", engine.undo())
        assertTrue(engine.buildNow(inputs).rows.any { it.definition.id == hiddenRow }, "row back after undo")
        engine.undo()
        assertTrue(engine.buildNow(inputs).rows.any { r -> r.items.any { it.key == victim.key } }, "title back after undo")
    }

    @Test fun profilesAreIsolated() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val store = MemoryEngineStore()
        val (engine, _) = HomeFixtures.engine(fake, store)
        val a = engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 1))
        val row = a.rows.first { it.definition.family != RowFamily.Core }.definition.id
        engine.rowFeedback(row, RowFeedbackKind.Hide)
        val b = engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 2))
        assertEquals(2, b.profileId)
        assertTrue(b.rows.any { it.definition.id == row }, "profile 2 still has $row")
        assertTrue(engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 1)).rows.none { it.definition.id == row })
    }

    @Test fun turningPersonalisationOffRemovesPersonalRows() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val (engine, _) = HomeFixtures.engine(fake)
        val inputs = HomeFixtures.inputs(Profile.Sitcom, 4)
        assertTrue(engine.buildNow(inputs).rows.any { it.definition.family == RowFamily.Personal })
        engine.updateSettings(HomeEngineSettings(personalize = false))
        assertTrue(engine.buildNow(inputs).rows.none { it.definition.family == RowFamily.Personal })
    }

    @Test fun newEpisodesComeFromSeriesTheProfileFollows() = runTest {
        val history = HomeFixtures.historyFor(Profile.Sitcom, HomeFixtures.msOf(HomeFixtures.TODAY))
        val followed = history.first { it.first.tv }.second
        val fake = HomeFixtures.FakeTmdb(airing = mapOf(followed.tmdbId to Triple("2026-12-01", 4, 6)))
        val (engine, _) = HomeFixtures.engine(fake)
        val s = engine.buildNow(HomeFixtures.inputs(Profile.Sitcom, 5))
        val row = s.rows.firstOrNull { it.definition.id == "new-episodes-for-you" }
        assertTrue(row != null, "New Episodes row: ${s.ids()}")
        assertEquals("New episode · S4 · E6", row.items.single().label)
    }

    @Test fun aRowGoesOnWhereItsSourcesStopped() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val (_, scheduler) = HomeFixtures.engine(fake)
        val provider = TmdbHomeCandidateProvider(scheduler, availability = { _, _ -> true to null })
        val def = HomeRowRegistry.selectable.first { d ->
            d.sources.any { it is CandidateSource.TmdbList } && d.sources.none { it is CandidateSource.Personal } && d.media == MediaScope.Movies
        }
        val ctx = ProviderContext(1, HomeFixtures.TODAY, HomeFixtures.msOf(HomeFixtures.TODAY), "US", ProfileTaste.empty(1), null, null)
        val first = provider.fetch(def, ctx)
        val cursor = assertNotNull(first.cursor, "${def.id} has no cursor")
        assertFalse(cursor.exhausted, "${def.id} should have more pages")
        val shown = first.items.mapTo(HashSet()) { it.key }
        val more = provider.more(def, ctx, cursor, shown, 30)
        assertTrue(more.items.size >= 20, "${def.id}: only ${more.items.size} more titles")
        assertTrue(more.items.none { it.key in shown }, "${def.id}: more repeated titles already shown")
        assertTrue((more.cursor?.read?.values?.sum() ?: 0) > cursor.read.values.sum(), "${def.id}: cursor did not move on")
        // Scrolled to the end, the row stops instead of asking forever.
        var c = more.cursor!!
        val seen = HashSet(shown + more.items.map { it.key })
        var rounds = 0
        while (!c.exhausted && rounds++ < 40) {
            val next = provider.more(def, ctx, c, seen, 30)
            next.items.forEach { seen += it.key }
            c = next.cursor!!
        }
        assertTrue(c.exhausted, "${def.id}: never reached the end")
    }

    /** A hand-picked list longer than a first load is not cut off: the rest of it comes as the row is scrolled. */
    @Test fun aLongHandPickedListKeepsComingWhenScrolled() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val (_, scheduler) = HomeFixtures.engine(fake)
        val provider = TmdbHomeCandidateProvider(scheduler, availability = { _, _ -> true to null })
        val ctx = ProviderContext(1, HomeFixtures.TODAY, HomeFixtures.msOf(HomeFixtures.TODAY), "US", ProfileTaste.empty(1), null, null)
        val def = HomeRowRegistry.selectable
            .filter { d -> d.filter.curatedOnly }
            .maxBy { d -> d.sources.filterIsInstance<CandidateSource.Curated>().sumOf { CuratedContentRegistry.seeds(it.seedList).size } }
        val listed = def.sources.filterIsInstance<CandidateSource.Curated>()
            .flatMap { CuratedContentRegistry.seeds(it.seedList) }
            .filterNot { CuratedContentRegistry.isRejected(def.id, it.key) }
            .map { CuratedContentRegistry.candidate(it, HomeFixtures.TODAY) }
            .filter { HomeEligibility.reject(def, it, HomeFixtures.TODAY, ProfileConstraints()) == null }
            .mapTo(HashSet()) { it.key }
        assertTrue(listed.size > def.maxItems + 12, "${def.id}: the longest curated-only list (${listed.size}) is not longer than a first load")
        val first = provider.fetch(def, ctx)
        val seen = first.items.mapTo(HashSet()) { it.key }
        assertTrue(seen.size < listed.size, "${def.id}: the first load handed out the whole list")
        var c = assertNotNull(first.cursor)
        var rounds = 0
        while (!c.exhausted && rounds++ < 100) {
            val next = provider.more(def, ctx, c, seen, 30)
            assertTrue(next.items.none { it.key in seen }, "${def.id}: scrolling repeated a title")
            next.items.forEach { seen += it.key }
            c = next.cursor!!
        }
        assertTrue(seen.containsAll(listed), "${def.id}: ${(listed - seen).size} hand-picked titles never came")
    }

    @Test fun requestBudgetAndCaching() = runTest {
        val fake = HomeFixtures.FakeTmdb()
        val (engine, scheduler) = HomeFixtures.engine(fake)
        engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 6))
        val first = fake.requests
        val stats1 = scheduler.stats
        engine.buildNow(HomeFixtures.inputs(Profile.SciFi, 6))
        val second = fake.requests - first
        println("Requests: first build $first (max in flight ${stats1.maxInFlight}, coalesced ${stats1.coalesced}), second build $second (cache hits ${scheduler.stats.cacheHits})")
        // Rows load about 40 titles at first (up to three pages per source; more pages come only when a row is scrolled).
        assertTrue(first <= 180, "first build used $first requests")
        assertTrue(second <= first / 4, "a second build within the TTL should mostly hit the cache ($second)")
        assertTrue(stats1.maxInFlight <= 4)
    }
}
