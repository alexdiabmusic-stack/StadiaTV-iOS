package com.nuvio.app.features.reminders

import android.app.Application
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.discovery.ReleaseKind
import com.nuvio.app.features.discovery.ReminderStage
import com.nuvio.app.features.tmdb.CoreKeyValue
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reminders through the app's own wiring: the center keeps them per profile, finds the release a title's own metadata describes, and
 * plans only what a date can honestly promise. (The device scheduler itself is a platform call; with no app context it does nothing, so
 * what is checked here is everything up to it.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReleaseReminderCenterTest {
    private val memory = HashMap<String, String>()
    private val target = ReminderTarget("movie", "tt9", "Dune 3", posterUrl = "p", backdropUrl = "b")

    @Before
    fun store() {
        CoreKeyValue.backend = object : CoreKeyValue.Backend {
            override fun getString(store: String, key: String) = memory["$store/$key"]
            override fun putString(store: String, key: String, value: String) { memory["$store/$key"] = value }
        }
    }

    @After
    fun clear() { CoreKeyValue.backend = null }

    @Test
    fun aReminderIsKeptForTheProfileThatSetItAndCanBeTakenBack() = runTest {
        val result = ReleaseReminderCenter.set(1, target, ReleaseKind.DIGITAL, "2027-01-15")
        // No device scheduler in a unit test, so no alert can be promised, but the reminder itself is saved.
        assertEquals(ReminderResult.SET_WITHOUT_ALERTS, result)
        assertTrue(ReleaseReminderCenter.isReminded(1, "movie", "tt9", ReleaseKind.DIGITAL))
        assertFalse(ReleaseReminderCenter.isReminded(2, "movie", "tt9", ReleaseKind.DIGITAL))
        assertFalse(ReleaseReminderCenter.isReminded(1, "movie", "tt9", ReleaseKind.THEATRICAL))
        val saved = ReleaseReminderCenter.reminders(1).single()
        assertEquals("Dune 3", saved.title); assertEquals("2027-01-15", saved.releaseDateIso); assertEquals("b", saved.backdropUrl)

        ReleaseReminderCenter.cancel(1, "movie", "tt9", ReleaseKind.DIGITAL)
        assertTrue(ReleaseReminderCenter.reminders(1).isEmpty())
    }

    @Test
    fun remindersAreListedSoonestFirst() = runTest {
        ReleaseReminderCenter.set(1, target.copy(id = "late", title = "Late"), ReleaseKind.THEATRICAL, "2027-06-01")
        ReleaseReminderCenter.set(1, target.copy(id = "soon", title = "Soon"), ReleaseKind.DIGITAL, "2027-01-15")
        assertEquals(listOf("Soon", "Late"), ReleaseReminderCenter.reminders(1).map { it.title })
    }

    @Test
    fun aDayThatHasPassedIsRecordedAsDeliveredAndAReminderLongPastLeavesTheList() = runTest {
        ReleaseReminderCenter.set(1, target, ReleaseKind.DIGITAL, "2020-01-15")
        // The date is years behind us: both date stages are done, and (being old) it is dropped.
        ReleaseReminderCenter.onAppOpened(1, nowMs = System.currentTimeMillis())
        assertTrue(ReleaseReminderCenter.reminders(1).isEmpty())

        // One whose day is only just behind us stays, with its stages recorded as delivered.
        val yesterday = com.nuvio.app.features.discovery.IsoDates.plusDays(
            com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate(), -1,
        )!!
        ReleaseReminderCenter.set(1, target.copy(id = "recent"), ReleaseKind.THEATRICAL, yesterday)
        ReleaseReminderCenter.onAppOpened(1, nowMs = System.currentTimeMillis())
        val recent = ReleaseReminderCenter.reminders(1).single()
        assertTrue(ReminderStage.DATE_APPROACHING in recent.notified)
        assertTrue(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN in recent.notified)
        // A film's theatrical date never produces "available to watch".
        assertFalse(ReminderStage.AVAILABLE_CONFIRMED in recent.notified)
    }

    // ---- what a title's own metadata says is coming

    private fun series(vararg episodes: Triple<Int, Int, String?>) = MetaDetails(
        id = "tt1", type = "series", name = "Show",
        videos = episodes.map { (s, e, date) -> MetaVideo(id = "tt1:$s:$e", title = "E$e", released = date, season = s, episode = e) },
    )

    @Test
    fun aSeriesReleaseIsItsNextUnairedEpisodeAndAFirstEpisodeIsANewSeason() {
        val today = "2026-11-28"
        val upcoming = upcomingReleaseOf(series(Triple(1, 1, "2026-01-01T00:00:00.000Z"), Triple(2, 1, "2027-02-10T00:00:00.000Z"), Triple(2, 2, "2027-02-17T00:00:00.000Z")), today)
        assertNotNull(upcoming)
        assertEquals(ReleaseKind.SEASON, upcoming.kind)
        assertEquals("2027-02-10", upcoming.dateIso)
        assertTrue(upcoming.label.upcoming && upcoming.label.showWatchlistAndRemind)
        assertFalse(upcoming.label.canPlayNow)

        val midSeason = upcomingReleaseOf(series(Triple(2, 1, "2026-10-01"), Triple(2, 2, "2026-12-05"), Triple(2, 3, "2026-12-12")), today)
        assertEquals(ReleaseKind.EPISODE, midSeason?.kind)
        assertEquals("2026-12-05", midSeason?.dateIso)
    }

    @Test
    fun nothingIsInventedForATitleWithNothingComing() {
        val today = "2026-11-28"
        assertNull(upcomingReleaseOf(series(Triple(1, 1, "2025-01-01"), Triple(1, 2, "2025-01-08")), today))
        assertNull(upcomingReleaseOf(series(Triple(1, 1, null)), today))
        // A film whose metadata carries only a year has no date to remind about.
        assertNull(upcomingReleaseOf(MetaDetails(id = "tt2", type = "movie", name = "Film", releaseInfo = "2027"), today))
        val dated = upcomingReleaseOf(MetaDetails(id = "tt2", type = "movie", name = "Film", releaseInfo = "2027-03-04"), today)
        assertEquals(ReleaseKind.THEATRICAL, dated?.kind)
        assertEquals("2027-03-04", dated?.dateIso)
        // A film already out has nothing to be reminded of.
        assertNull(upcomingReleaseOf(MetaDetails(id = "tt3", type = "movie", name = "Old", releaseInfo = "2020-03-04"), today))
    }
}
