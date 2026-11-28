package com.nuvio.app.features.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Shadow-mode validation: representative playback traces replayed through the viewing coordinator, side by side with the old
 * 90%-of-the-runtime rule. Every disagreement between the two is listed here on purpose, and the new policy is the one that is
 * right in each of them. This is the evidence the unified completion policy is switched on with.
 */
class UnifiedCompletionScenariosTest {
    private fun m(min: Int, sec: Int = 0) = (min * 60L + sec) * 1000L
    private val duration = m(130)
    private val movie = ViewingTarget(1, "movie:tt1", null)
    private val credits = PlaybackSegment(PlaybackSegmentType.CREDITS, m(121), null, SegmentSource.INTRODB, confidence = 0.9, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)
    private val intro = PlaybackSegment(PlaybackSegmentType.INTRO, m(1), m(3), SegmentSource.INTRODB, confidence = 0.9, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)
    private val bonus = PlaybackSegment(PlaybackSegmentType.POST_CREDITS_SCENE, m(128), null, SegmentSource.INTRODB, confidence = 0.9, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)

    /** The rule the app used before: finished at 90% of the runtime, or when the player says it ended. */
    private fun legacyComplete(positionMs: Long, durationMs: Long, ended: Boolean) =
        durationMs >= 121_000L && (ended || positionMs.toDouble() / durationMs >= 0.9)

    private class World {
        val store = InMemoryPlaybackStateStore()
        val ledger = CompletionLedger(store)
        val coordinator = PlaybackViewingCoordinator(ledger, CoverageStore(store))
        var wall = 5_000_000L
    }

    private fun World.watch(g: Long, from: Long, to: Long, d: Long = duration, ended: Boolean = false): Boolean {
        var done = false
        var pos = from
        while (pos <= to) {
            val outcome = coordinator.sample(g, pos, d, true, false, ended && pos >= to, wall)
            if (outcome is ViewingSampleOutcome.Completed) done = true
            pos += 1_000; wall += 1_000
        }
        return done
    }

    @Test fun anOrdinaryWatchThroughTheCreditsCompletesUnderBothRules() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(g, listOf(credits))
        assertTrue(w.watch(g, 0, m(122)))
        assertTrue(legacyComplete(m(122), duration, false))
    }

    @Test fun draggingStraightToNinetyFivePercentIsNotWatching_disagreementWithTheOldRule() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(g, listOf(credits))
        w.watch(g, 0, m(5))
        val done = w.watch(g, (duration * 0.95).toLong(), (duration * 0.95).toLong() + 3_000)
        assertFalse(done)
        assertTrue(legacyComplete((duration * 0.95).toLong(), duration, false), "the old rule would have finished it")
    }

    @Test fun seekingToTheVeryEndAndLettingItEndIsNotWatching_disagreementWithTheOldRule() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(g, listOf(credits))
        val done = w.watch(g, duration - 2_000, duration, ended = true)
        assertFalse(done)
        assertTrue(legacyComplete(duration, duration, true))
    }

    @Test fun skippingARealIntroDoesNotStopTheEpisodeFromCompleting() {
        val w = World(); val d = m(45)
        val epCredits = credits.copy(startMs = m(42))
        val target = ViewingTarget(1, "series:tt9", "s1e1")
        val g = w.coordinator.begin(target, w.wall)
        w.coordinator.updateSegments(g, listOf(intro, epCredits))
        w.watch(g, 0, m(1, 30), d)
        w.coordinator.sample(g, m(3), d, true, false, false, w.wall) // Skip Intro
        w.wall += 1_000
        assertTrue(w.watch(g, m(3), m(42, 5), d))
    }

    @Test fun watchingOverTwoEveningsIsOneViewing() {
        val w = World()
        val first = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(first, listOf(credits))
        w.watch(first, 0, m(70)); w.coordinator.end(first, w.wall)
        val second = w.coordinator.begin(movie, w.wall + 86_400_000L)
        w.coordinator.updateSegments(second, listOf(credits))
        assertTrue(w.watch(second, m(70), m(122)))
        assertEquals(1, w.ledger.nextViewingIndex(1, "movie:tt1", null))
    }

    @Test fun aFilmLeftUnfinishedBeforeCoverageWasTrackedCanStillBeFinished() {
        val w = World()
        // Saved by the old rule at 85%: no record of what played, only where it had got to.
        val g = w.coordinator.begin(movie, w.wall, legacyProgressMs = (duration * 0.85).toLong())
        w.coordinator.updateSegments(g, listOf(credits))
        assertTrue(w.watch(g, (duration * 0.85).toLong(), m(122)))
    }

    @Test fun anEngineFallbackMidFilmStaysOneViewing() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(g, listOf(credits))
        w.watch(g, 0, m(50)); w.coordinator.interrupt(g)
        assertTrue(w.watch(g, m(50), m(122)))
        assertEquals(1, w.ledger.nextViewingIndex(1, "movie:tt1", null))
    }

    @Test fun aFilmWithAPostCreditsSceneCompletesAtTheCreditsAndTheSceneStaysAhead() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        w.coordinator.updateSegments(g, listOf(credits, bonus))
        assertTrue(w.watch(g, 0, m(122)))
        // Still completed when the viewer goes on to the scene.
        assertEquals(true, w.coordinator.verdict(movie, m(128, 30), duration, false))
    }

    @Test fun withNoMarkersAWholeWatchCompletesAtTheEndOfTheRuntimeButASeekToTheEndDoesNot() {
        val whole = World(); val g1 = whole.coordinator.begin(movie, whole.wall)
        assertTrue(whole.watch(g1, 0, (duration * 0.98).toLong()))
        val jump = World(); val g2 = jump.coordinator.begin(movie, jump.wall)
        jump.watch(g2, 0, m(3))
        assertFalse(jump.watch(g2, (duration * 0.98).toLong(), (duration * 0.98).toLong() + 4_000))
    }

    @Test fun aShortErrorClipNeverCompletesAnything() {
        val w = World(); val g = w.coordinator.begin(movie, w.wall)
        assertFalse(w.watch(g, 0, 40_000L, d = 45_000L, ended = true))
        assertFalse(legacyComplete(45_000L, 45_000L, true))
    }

    @Test fun theSameFilmWatchedAgainIsASecondViewing() {
        val w = World()
        val a = w.coordinator.begin(movie, w.wall); w.coordinator.updateSegments(a, listOf(credits))
        assertTrue(w.watch(a, 0, m(122))); w.coordinator.end(a, w.wall)
        val b = w.coordinator.begin(movie, w.wall); w.coordinator.updateSegments(b, listOf(credits))
        assertTrue(w.watch(b, 0, m(122)))
        assertEquals(2, w.ledger.nextViewingIndex(1, "movie:tt1", null))
        assertIs<CompletionRecord.Duplicate>(w.ledger.record(w.ledger.events().first()))
    }
}
