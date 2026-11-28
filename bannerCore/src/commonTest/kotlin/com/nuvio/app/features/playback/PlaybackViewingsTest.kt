package com.nuvio.app.features.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The viewing lifecycle: new session generations, rewatches, resumes, interruptions, editions and stale samples. */
class PlaybackViewingsTest {
    private fun m(min: Int, sec: Int = 0) = (min * 60L + sec) * 1000L
    private val duration = m(130)
    private val movie = ViewingTarget(1, "movie:tt1", null)
    private val credits = PlaybackSegment(PlaybackSegmentType.CREDITS, m(121), null, SegmentSource.INTRODB, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)

    private class Harness(providers: Set<String> = emptySet()) {
        val store = InMemoryPlaybackStateStore()
        val ledger = CompletionLedger(store)
        val coverage = CoverageStore(store)
        val coordinator = PlaybackViewingCoordinator(ledger, coverage, { providers })
        var wall = 10_000_000L
    }

    /** One sample per second of steady playback. Returns the outcome of the last sample that was not merely counted. */
    private fun Harness.play(
        generation: Long, fromMs: Long, toMs: Long, durationMs: Long = duration, ended: Boolean = false,
    ): ViewingSampleOutcome {
        var pos = fromMs
        var last: ViewingSampleOutcome = ViewingSampleOutcome.Counted
        var completed: ViewingSampleOutcome.Completed? = null
        while (pos <= toMs) {
            val outcome = coordinator.sample(generation, pos, durationMs, isPlaying = true, isLoading = false, isEnded = ended && pos >= toMs, wallMs = wall)
            if (outcome is ViewingSampleOutcome.Completed) completed = outcome
            if (outcome !is ViewingSampleOutcome.Counted) last = outcome
            pos += 1_000; wall += 1_000
        }
        // The sample that completed the viewing is the interesting one, whatever "already completed" followed it.
        return completed ?: last
    }

    @Test fun reopeningACompletedMovieIsANewViewing_notTheOldOneContinuing() {
        val h = Harness()
        val first = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(first, listOf(credits))
        val firstOutcome = h.play(first, 0, m(122))
        assertIs<ViewingSampleOutcome.Completed>(firstOutcome)
        assertEquals(0, firstOutcome.event.viewingIndex)
        h.coordinator.end(first, h.wall)

        val second = h.coordinator.begin(movie, h.wall)
        assertTrue(second > first)
        h.coordinator.updateSegments(second, listOf(credits))
        val secondOutcome = h.play(second, 0, m(122))
        assertIs<ViewingSampleOutcome.Completed>(secondOutcome)
        assertEquals(1, secondOutcome.event.viewingIndex)
        assertEquals(2, h.ledger.nextViewingIndex(1, "movie:tt1", null))
    }

    @Test fun anUnfinishedViewingResumesWithItsSavedCoverage() {
        val h = Harness()
        val first = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(first, listOf(credits))
        h.play(first, 0, m(70))
        h.coordinator.end(first, h.wall)

        val second = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(second, listOf(credits))
        // Resumes at 70:00 and watches on to the credits: the first evening still counts.
        val outcome = h.play(second, m(70), m(122))
        assertIs<ViewingSampleOutcome.Completed>(outcome)
        assertEquals(0, outcome.event.viewingIndex)
    }

    @Test fun anEngineFallbackIsTheSameViewing_andDoesNotCountTheJumpAsWatching() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        h.play(g, 0, m(60))
        h.coordinator.interrupt(g)
        // The new engine starts the stream again and the viewer is put back where they were, then it continues: no new viewing.
        val outcome = h.play(g, m(60), m(122))
        assertIs<ViewingSampleOutcome.Completed>(outcome)
        assertEquals(0, outcome.event.viewingIndex)
        assertTrue(h.coordinator.isCurrent(g))
    }

    @Test fun aJumpAfterAnInterruptionIsNotCreditedAsWatched() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        h.play(g, 0, m(20))
        h.coordinator.interrupt(g)
        // The first sample after the interruption is at 100:00; with no sampling state carried over, nothing between counts.
        val outcome = h.play(g, m(100), m(122))
        assertFalse(outcome is ViewingSampleOutcome.Completed)
    }

    @Test fun coverageClearedByACompletionIsNotRestoredByALaterFlush() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        assertIs<ViewingSampleOutcome.Completed>(h.play(g, 0, m(122)))
        // More credits, then the player flushes and closes.
        h.play(g, m(122), m(125))
        h.coordinator.flush(g, h.wall + 100_000)
        h.coordinator.end(g, h.wall + 100_000)
        assertTrue(h.coverage.load(1, "movie:tt1", null).ranges.isEmpty())
    }

    @Test fun aCompletedViewingStaysCompleted_whetherTheViewerWatchesMoreCreditsOrRewinds() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        h.play(g, 0, m(122))
        assertEquals(true, h.coordinator.verdict(movie, m(125), duration, false))
        // Rewinds to 30:00: still completed.
        assertEquals(true, h.coordinator.verdict(movie, m(30), duration, false))
        assertEquals(ViewingSampleOutcome.AlreadyCompleted, h.coordinator.sample(g, m(30), duration, true, false, false, h.wall))
        assertEquals(1, h.ledger.nextViewingIndex(1, "movie:tt1", null))
    }

    @Test fun aDragToNinetyFivePercentIsNotCompleted() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        // A single sample at 95%: a seek, not watching.
        h.coordinator.sample(g, m(10), duration, true, false, false, h.wall)
        h.coordinator.sample(g, (duration * 0.95).toLong(), duration, true, false, false, h.wall + 1_000)
        assertEquals(false, h.coordinator.verdict(movie, (duration * 0.95).toLong(), duration, false))
        assertEquals(0, h.ledger.nextViewingIndex(1, "movie:tt1", null))
    }

    @Test fun theVerdictIsForTheExactEpisode_notJustTheSeries() {
        val h = Harness()
        val ep1 = ViewingTarget(1, "series:tt9", "s1e1")
        val ep2 = ViewingTarget(1, "series:tt9", "s1e2")
        val g = h.coordinator.begin(ep1, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        h.play(g, 0, m(122))
        assertEquals(true, h.coordinator.verdict(ep1, m(122), duration, false))
        // Another episode of the same series is not what is being tracked: the old rule decides there.
        assertNull(h.coordinator.verdict(ep2, m(122), duration, false))
        assertNull(h.coordinator.verdict(ViewingTarget(2, "series:tt9", "s1e1"), m(122), duration, false))
    }

    @Test fun staleSamplesFromThePreviousSessionChangeNothing() {
        val h = Harness()
        val ep1 = ViewingTarget(1, "series:tt9", "s1e1")
        val ep2 = ViewingTarget(1, "series:tt9", "s1e2")
        val g1 = h.coordinator.begin(ep1, h.wall)
        h.coordinator.updateSegments(g1, listOf(credits))
        h.play(g1, 0, m(60))
        val g2 = h.coordinator.begin(ep2, h.wall)
        assertFalse(h.coordinator.isCurrent(g1))
        // A late sample of episode 1 (its end) must not complete episode 2, nor episode 1.
        assertEquals(ViewingSampleOutcome.Ignored, h.coordinator.sample(g1, duration, duration, false, false, true, h.wall))
        assertEquals(0, h.ledger.nextViewingIndex(1, "series:tt9", "s1e1"))
        assertEquals(0, h.ledger.nextViewingIndex(1, "series:tt9", "s1e2"))
        assertTrue(h.coordinator.isCurrent(g2))
    }

    @Test fun anEndedFrameFromThePreviousMediaCannotCompleteAnEpisodeThatNeverPlayed() {
        val h = Harness()
        val g = h.coordinator.begin(ViewingTarget(1, "series:tt9", "s1e2"), h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        val outcome = h.coordinator.sample(g, duration, duration, isPlaying = false, isLoading = false, isEnded = true, wallMs = h.wall)
        assertEquals(ViewingSampleOutcome.Ignored, outcome)
        assertEquals(0, h.ledger.nextViewingIndex(1, "series:tt9", "s1e2"))
    }

    @Test fun aMateriallyDifferentCutDoesNotInheritCoverage() {
        val h = Harness()
        val g1 = h.coordinator.begin(movie, h.wall)
        h.play(g1, 0, m(100), durationMs = m(130))
        h.coordinator.end(g1, h.wall)
        // The same title reopened from a 150-minute extended cut: the 100 minutes watched are of another timeline.
        val g2 = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g2, listOf(PlaybackSegment(PlaybackSegmentType.CREDITS, m(141), null, SegmentSource.INTRODB, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)))
        val outcome = h.play(g2, m(100), m(142), durationMs = m(150))
        assertFalse(outcome is ViewingSampleOutcome.Completed)
    }

    @Test fun aSlightlyRetimedStreamIsTheSameCut() {
        assertTrue(PlaybackEditions.sameCut(m(130), m(130) + 6_000))
        assertTrue(PlaybackEditions.sameCut(m(130), m(131)))
        assertFalse(PlaybackEditions.sameCut(m(130), m(150)))
    }

    @Test fun aStreamThatIsStillLoadingCountsNothing() {
        val h = Harness()
        val g = h.coordinator.begin(movie, h.wall)
        assertEquals(ViewingSampleOutcome.Ignored, h.coordinator.sample(g, 0, 0, false, true, false, h.wall))
    }

    @Test fun profilesNeverShareAViewing() {
        val h = Harness()
        val a = h.coordinator.begin(ViewingTarget(1, "movie:tt1", null), h.wall)
        h.coordinator.updateSegments(a, listOf(credits))
        assertIs<ViewingSampleOutcome.Completed>(h.play(a, 0, m(122)))
        val b = h.coordinator.begin(ViewingTarget(2, "movie:tt1", null), h.wall)
        h.coordinator.updateSegments(b, listOf(credits))
        val outcome = h.play(b, 0, m(122))
        assertIs<ViewingSampleOutcome.Completed>(outcome)
        assertEquals(0, outcome.event.viewingIndex)
    }

    @Test fun aCompletionIsQueuedForTheConnectedProviders() {
        val h = Harness(providers = setOf("trakt", "letterboxd"))
        val g = h.coordinator.begin(movie, h.wall)
        h.coordinator.updateSegments(g, listOf(credits))
        h.play(g, 0, m(122))
        assertEquals(1, h.ledger.pendingFor("trakt").size)
        assertEquals(1, h.ledger.pendingFor("letterboxd").size)
    }
}

class PlaybackViewingEndTest {
    private fun m(min: Int) = min * 60_000L
    private val duration = m(130)
    private val movie = ViewingTarget(1, "movie:tt1", null)

    @Test fun theFinalSaveAsThePlayerClosesIsStillJudgedByTheEndedViewing() {
        val store = InMemoryPlaybackStateStore()
        val c = PlaybackViewingCoordinator(CompletionLedger(store), CoverageStore(store))
        val g = c.begin(movie, 1_000L)
        c.sample(g, m(10), duration, true, false, false, 1_000L)
        val at95 = (duration * 0.95).toLong()
        c.sample(g, at95, duration, true, false, false, 2_000L)
        c.end(g, 3_000L)
        // The session is over (late samples change nothing) but the last save still gets the policy's verdict, not the old rule's.
        assertFalse(c.isCurrent(g))
        assertNull(c.currentTarget())
        assertEquals(false, c.verdict(movie, at95, duration, false))
        assertEquals(ViewingSampleOutcome.Ignored, c.sample(g, at95 + 1_000, duration, true, false, false, 4_000L))
    }

    @Test fun aNewSessionReplacesTheEndedOne() {
        val store = InMemoryPlaybackStateStore()
        val c = PlaybackViewingCoordinator(CompletionLedger(store), CoverageStore(store))
        val g1 = c.begin(movie, 1_000L); c.end(g1, 2_000L)
        val g2 = c.begin(ViewingTarget(1, "movie:tt2", null), 3_000L)
        assertNull(c.verdict(movie, 0L, duration, false), "the ended viewing of another title no longer answers")
        assertTrue(c.isCurrent(g2))
    }
}
