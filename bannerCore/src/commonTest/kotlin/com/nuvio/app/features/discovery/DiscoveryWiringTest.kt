package com.nuvio.app.features.discovery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoveryWiringTest {
    // ---- calendar dates

    @Test
    fun isoDatesRoundTripAndDoArithmeticAcrossMonthsAndLeapYears() {
        assertEquals(0L, IsoDates.epochDay("1970-01-01"))
        assertEquals("2026-12-01", IsoDates.plusDays("2026-11-30", 1))
        assertEquals("2028-02-29", IsoDates.plusDays("2028-02-28", 1))
        assertEquals("2027-02-28", IsoDates.plusDays("2027-03-01", -1))
        assertEquals("2027-01-01", IsoDates.plusDays("2026-12-31", 1))
        for (d in listOf("1999-12-31", "2000-02-29", "2026-11-28", "2100-03-01")) {
            assertEquals(d, IsoDates.fromEpochDay(IsoDates.epochDay(d)!!))
        }
        assertNull(IsoDates.epochDay("not a date")); assertNull(IsoDates.epochDay("2026-13-01")); assertNull(IsoDates.epochDay(null))
        assertEquals(86_400_000L, IsoDates.toEpochMs("1970-01-02"))
    }

    // ---- microgenres as searches

    @Test
    fun aMicrogenreIsAStructuredSearchTheSamePipelineAnswers() {
        val heist = MicrogenreCatalog.find("clever-heists")!!
        val search = MicrogenreCatalog.search(heist)
        assertTrue(search.isStructured)
        assertEquals(SearchMediaType.MOVIE, search.mediaType) // it names only films
        assertEquals(listOf("Crime"), search.genres)
        assertEquals(listOf("heist"), search.keywords)
        // A category for both kinds is searched for both unless one is asked for.
        val both = MicrogenreCatalog.find("dark-crime-thrillers")!!
        assertNull(MicrogenreCatalog.search(both).mediaType)
        assertEquals(SearchMediaType.SERIES, MicrogenreCatalog.search(both, SearchMediaType.SERIES).mediaType)
    }

    @Test
    fun theYearAndRatingOfACategoryTravelWithIt() {
        val s = MicrogenreCatalog.search(MicrogenreCatalog.find("well-rated-2000s-thrillers")!!)
        assertEquals(2000, s.yearFrom); assertEquals(2009, s.yearTo); assertEquals(6.8, s.minRating)
        val q = SearchQueryParser.toDiscover(s)
        assertEquals("2000-01-01", q.params["primary_release_date.gte"])
        assertEquals("6.8", q.params["vote_average.gte"])
    }

    @Test
    fun tasteLeadsAndIsNeverInventedForAGenreTheProfileHasNoWeightFor() {
        val crimeAndThriller = mapOf(80 to 1.0, 53 to 0.8)
        val a = MicrogenreCatalog.affinities(crimeAndThriller)
        assertTrue(a.getValue("dark-crime-thrillers") > a.getValue("workplace-comedies"))
        assertEquals(0.0, a.getValue("workplace-comedies"))
        assertTrue(MicrogenreCatalog.affinities(emptyMap()).isEmpty())
        val shown = MicrogenreCatalog.visible(MicrogenreCatalog.all.associate { it.id to 20 }, a, month = 6).map { it.id }
        assertTrue(shown.indexOf("dark-crime-thrillers") < shown.indexOf("workplace-comedies"))
    }

    // ---- reminders

    private fun reminder(dateIso: String?, notified: List<ReminderStage> = emptyList(), kind: ReleaseKind = ReleaseKind.DIGITAL) = ReleaseReminder(
        profileId = 1, mediaKey = "movie:tt1", kind = kind, releaseDateMs = IsoDates.toEpochMs(dateIso),
        notified = notified, releaseDateIso = dateIso, title = "Film", type = "movie", id = "tt1",
    )

    @Test
    fun aReminderPlansTheDayBeforeAndTheDayAndNeverAnAvailableNotification() {
        val plan = ReminderPlanner.plan(reminder("2026-12-10"), todayIso = "2026-12-01")
        assertEquals(listOf("2026-12-09", "2026-12-10"), plan.map { it.fireDateIso })
        assertEquals(listOf(ReminderStage.DATE_APPROACHING, ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN), plan.map { it.stage })
        assertTrue(plan.none { it.stage == ReminderStage.AVAILABLE_CONFIRMED })
        assertEquals(2, plan.map { it.id }.toSet().size)
    }

    @Test
    fun stagesAlreadySentOrAlreadyPastAreNotPlannedAgain() {
        assertEquals(listOf("2026-12-10"), ReminderPlanner.plan(reminder("2026-12-10", listOf(ReminderStage.DATE_APPROACHING)), "2026-12-01").map { it.fireDateIso })
        // The day before has already passed: only the day itself is left.
        assertEquals(listOf("2026-12-10"), ReminderPlanner.plan(reminder("2026-12-10"), "2026-12-10").map { it.fireDateIso })
        // The date is behind us, or the title is confirmed available: nothing more to schedule.
        assertTrue(ReminderPlanner.plan(reminder("2026-12-10"), "2026-12-11").isEmpty())
        assertTrue(ReminderPlanner.plan(reminder("2026-12-10", listOf(ReminderStage.AVAILABLE_CONFIRMED)), "2026-12-01").isEmpty())
        assertTrue(ReminderPlanner.plan(reminder(null), "2026-12-01").isEmpty())
    }

    @Test
    fun anAvailabilityCheckIsOnlyWorthMakingOnceTheDateHasComeAndNothingWasConfirmed() {
        val r = reminder("2026-12-10")
        assertEquals(false, ReminderPlanner.shouldCheckAvailability(r, IsoDates.toEpochMs("2026-12-09")!!))
        assertEquals(true, ReminderPlanner.shouldCheckAvailability(r, IsoDates.toEpochMs("2026-12-10")!!))
        assertEquals(false, ReminderPlanner.shouldCheckAvailability(reminder("2026-12-10", listOf(ReminderStage.AVAILABLE_CONFIRMED)), IsoDates.toEpochMs("2026-12-12")!!))
    }

    @Test
    fun theReminderEngineStillNeverSaysAvailableFromADateAlone() {
        val r = reminder("2026-12-10")
        val onTheDay = IsoDates.toEpochMs("2026-12-10")!!
        assertEquals(ReminderAction.Notify(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN), ReminderEngine.next(r, onTheDay, availabilityConfirmed = false))
        assertEquals(ReminderAction.Notify(ReminderStage.AVAILABLE_CONFIRMED), ReminderEngine.next(r, onTheDay, availabilityConfirmed = true))
    }

    @Test
    fun theStoreKeepsTheTitleAndArtworkAndOneReminderPerTitleAndKind() {
        val store = ReminderStore(com.nuvio.app.features.playback.InMemoryPlaybackStateStore())
        store.add(reminder("2026-12-10").copy(posterUrl = "p", backdropUrl = "b"))
        store.add(reminder("2026-12-12")) // the same title and kind: replaced, not duplicated
        store.add(reminder("2026-12-20", kind = ReleaseKind.THEATRICAL))
        val all = store.all(1)
        assertEquals(2, all.size)
        assertEquals("Film", all.first { it.kind == ReleaseKind.DIGITAL }.title)
        store.cancel(1, "movie:tt1", ReleaseKind.THEATRICAL)
        assertEquals(1, store.all(1).size)
        assertNotNull(store.all(1).single().releaseDateIso)
        assertEquals(emptyList(), store.all(2))
    }

    @Test
    fun aStageIsDeliveredOnceItsDayHasPassedAndNotBefore() {
        val r = reminder("2026-12-10")
        assertEquals(emptyList(), ReminderPlanner.deliveredStages(r, "2026-12-08"))
        assertEquals(emptyList(), ReminderPlanner.deliveredStages(r, "2026-12-09")) // today is the day it is due
        assertEquals(listOf(ReminderStage.DATE_APPROACHING), ReminderPlanner.deliveredStages(r, "2026-12-10"))
        assertEquals(
            listOf(ReminderStage.DATE_APPROACHING, ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN),
            ReminderPlanner.deliveredStages(r, "2026-12-11"),
        )
        assertEquals(
            listOf(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN),
            ReminderPlanner.deliveredStages(reminder("2026-12-10", listOf(ReminderStage.DATE_APPROACHING)), "2026-12-11"),
        )
    }
}
