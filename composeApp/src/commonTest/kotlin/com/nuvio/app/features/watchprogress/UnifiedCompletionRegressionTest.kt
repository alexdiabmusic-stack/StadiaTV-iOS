package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.playback.CompletionLedger
import com.nuvio.app.features.playback.CoverageStore
import com.nuvio.app.features.playback.InMemoryPlaybackStateStore
import com.nuvio.app.features.playback.PlaybackSegment
import com.nuvio.app.features.playback.PlaybackSegmentType
import com.nuvio.app.features.playback.PlaybackViewingCoordinator
import com.nuvio.app.features.playback.SegmentMatchQuality
import com.nuvio.app.features.playback.SegmentSource
import com.nuvio.app.features.playback.ViewingSampleOutcome
import com.nuvio.app.features.playback.ViewingTarget
import com.nuvio.app.features.watching.sync.ProgressSyncRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The shared completion policy, end to end through the application's own progress code: the viewing coordinator decides, the
 * progress row is built the way the repository builds it, and the row is encoded, reloaded and projected into Continue Watching.
 * The legacy 90% rule must never overrule a decision the policy has made.
 */
class UnifiedCompletionRegressionTest {
    private fun m(min: Int, sec: Int = 0) = (min * 60L + sec) * 1000L
    private val duration = m(130)
    private val movie = ViewingTarget(1, "movie:tt0113277", null)
    private val credits = PlaybackSegment(PlaybackSegmentType.CREDITS, m(121), null, SegmentSource.INTRODB, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)
    private val bonus = PlaybackSegment(PlaybackSegmentType.POST_CREDITS_SCENE, m(128), null, SegmentSource.INTRODB, matchQuality = SegmentMatchQuality.DURATION_AGNOSTIC)

    private val session = WatchProgressPlaybackSession(
        profileId = 1, contentType = "movie", parentMetaId = "tt0113277", parentMetaType = "movie",
        videoId = "tt0113277", title = "Heat",
    )

    private fun coordinator(): PlaybackViewingCoordinator {
        val store = InMemoryPlaybackStateStore()
        return PlaybackViewingCoordinator(CompletionLedger(store), CoverageStore(store))
    }

    /** The row the repository would save for this look at the player. */
    private fun savedRow(coordinator: PlaybackViewingCoordinator, positionMs: Long, now: Long): WatchProgressEntry {
        val verdict = coordinator.verdict(movie, positionMs, duration, isEnded = false)
        return buildPlaybackProgressEntry(
            session = session, effectiveParentMetaId = "tt0113277", positionMs = positionMs, durationMs = duration,
            isCompleted = verdict ?: false, verdict = verdict, nowEpochMs = now,
        )
    }

    @Test
    fun `a direct seek to ninety five percent stays incomplete through normalization, reload and Continue Watching`() {
        val c = coordinator()
        val g = c.begin(movie, 1_000L)
        c.updateSegments(g, listOf(credits))
        c.sample(g, m(10), duration, isPlaying = true, isLoading = false, isEnded = false, wallMs = 1_000L)
        val at95 = (duration * 0.95).toLong()
        c.sample(g, at95, duration, isPlaying = true, isLoading = false, isEnded = false, wallMs = 2_000L)

        val row = savedRow(c, at95, now = 2_000L)

        // The policy said no, and the row says so for good: the 90% position rule does not get to decide again.
        assertFalse(row.isEffectivelyCompleted)
        assertEquals(WatchProgressCompletionBasis.POLICY_INCOMPLETE, row.completionBasis)
        assertEquals(row, row.normalizedCompletion())
        assertEquals(at95, row.lastPositionMs)

        // Saved and loaded again (the codec also normalizes every row on load).
        val reloaded = WatchProgressCodec.decodeEntries(WatchProgressCodec.encodeEntries(listOf(row))).single()
        assertFalse(reloaded.isEffectivelyCompleted)
        assertEquals(at95, reloaded.lastPositionMs)

        // Continue Watching still offers it, as unfinished, at the position the viewer reached.
        val projected = listOf(reloaded).continueWatchingEntries()
        assertEquals(listOf(reloaded.videoId), projected.map { it.videoId })
        val item = projected.single().toContinueWatchingItem()
        assertTrue(item.completionIsAuthoritative)
        assertEquals(at95, item.resumePositionMs)

        // It is not announced as watched anywhere either.
        assertFalse(shouldCascadeCompletedProgressToWatchedHistory(reloaded, providerOwnsCompletedHistory = false))
    }

    @Test
    fun `the same position with no policy decision is still completed by the legacy rule`() {
        val at95 = (duration * 0.95).toLong()
        val legacy = buildPlaybackProgressEntry(
            session = session, effectiveParentMetaId = "tt0113277", positionMs = at95, durationMs = duration,
            isCompleted = true, verdict = null, nowEpochMs = 2_000L,
        )
        assertEquals(WatchProgressCompletionBasis.LEGACY_INFERRED, legacy.completionBasis)
        assertTrue(legacy.isEffectivelyCompleted)
        assertEquals(duration, legacy.lastPositionMs) // the old rule's position rewrite is unchanged for old behaviour
    }

    @Test
    fun `rows stored before the completion basis existed still decode and still infer completion`() {
        val oldJson = """{"entries":[{"contentType":"movie","parentMetaId":"tt1","parentMetaType":"movie","videoId":"tt1","title":"Old",""" +
            """"lastPositionMs":950000,"durationMs":1000000,"lastUpdatedEpochMs":5}]}"""
        val decoded = WatchProgressCodec.decodeEntries(oldJson).single()
        assertEquals(WatchProgressCompletionBasis.LEGACY_INFERRED, decoded.completionBasis)
        assertTrue(decoded.isEffectivelyCompleted)
    }

    @Test
    fun `a row the viewer marked watched is completed whatever its position says`() {
        val marked = WatchProgressEntry(
            contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1", title = "Marked",
            lastPositionMs = 0L, durationMs = 1_000_000L, lastUpdatedEpochMs = 5L, completionBasis = WatchProgressCompletionBasis.USER_MARKED,
        )
        assertTrue(marked.isEffectivelyCompleted)
        assertTrue(marked.normalizedCompletion().isCompleted)
        assertTrue(listOf(marked).continueWatchingEntries().isEmpty())
    }

    @Test
    fun `an external row that says nothing about completion is still inferred from its numbers`() {
        val external = WatchProgressEntry(
            contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1", title = "Trakt",
            lastPositionMs = 0L, durationMs = 0L, lastUpdatedEpochMs = 5L, progressPercent = 96f, source = WatchProgressSourceTraktPlayback,
        )
        assertEquals(WatchProgressCompletionBasis.LEGACY_INFERRED, external.completionBasis)
        assertTrue(external.isEffectivelyCompleted)
    }

    @Test
    fun `completing during the credits keeps the real position so a bonus scene after them stays reachable`() {
        val c = coordinator()
        val g = c.begin(movie, 1_000L)
        c.updateSegments(g, listOf(credits, bonus))
        var wall = 1_000L
        var pos = 0L
        var completed: ViewingSampleOutcome? = null
        while (pos <= m(121, 30)) {
            val outcome = c.sample(g, pos, duration, isPlaying = true, isLoading = false, isEnded = false, wallMs = wall)
            if (outcome is ViewingSampleOutcome.Completed) completed = outcome
            pos += 1_000; wall += 1_000
        }
        assertIs<ViewingSampleOutcome.Completed>(completed)

        val row = savedRow(c, m(121, 30), now = wall)

        assertEquals(WatchProgressCompletionBasis.POLICY_COMPLETE, row.completionBasis)
        assertTrue(row.isEffectivelyCompleted)
        // Not rewritten to the end of the film: the bonus scene at 128:00 is still ahead of the saved position.
        assertEquals(m(121, 30), row.lastPositionMs)
        assertTrue(row.lastPositionMs < bonus.startMs)
        assertEquals(m(121, 30), row.resolveResumePosition(duration))
        // Older app versions read only numbers, so the copy sent to the server says finished; the local row is untouched.
        assertEquals(duration, row.forServerWire().lastPositionMs)
        assertEquals(m(121, 30), row.lastPositionMs)
        // And the completed row is not offered as something to resume.
        assertTrue(listOf(row).continueWatchingEntries().isEmpty())
    }

    @Test
    fun `a completed viewing stays completed after the viewer rewinds`() {
        val c = coordinator()
        val g = c.begin(movie, 1_000L)
        c.updateSegments(g, listOf(credits))
        var wall = 1_000L
        var pos = 0L
        while (pos <= m(122)) {
            c.sample(g, pos, duration, true, false, false, wall)
            pos += 1_000; wall += 1_000
        }
        val rewound = savedRow(c, m(40), now = wall)
        assertTrue(rewound.isEffectivelyCompleted)
        assertEquals(WatchProgressCompletionBasis.POLICY_COMPLETE, rewound.completionBasis)
    }

    @Test
    fun `a server echo of our own policy row keeps the decision and the real position`() {
        val at95 = (duration * 0.95).toLong()
        val local = WatchProgressEntry(
            contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1", title = "Heat",
            lastPositionMs = at95, durationMs = duration, lastUpdatedEpochMs = 777L, progressKey = "k1",
            completionBasis = WatchProgressCompletionBasis.POLICY_INCOMPLETE,
        )
        val echo = ProgressSyncRecord(contentId = "tt1", contentType = "movie", videoId = "tt1", position = at95, duration = duration, lastWatched = 777L, progressKey = "k1")

        val merged = WatchProgressRepository.mergeWatchProgressEntriesPreservingUnsynced(
            serverEntries = listOf(echo), localEntries = listOf(local), dirtyProgressKeys = emptySet(),
        ).values.single()

        assertEquals(WatchProgressCompletionBasis.POLICY_INCOMPLETE, merged.completionBasis)
        assertFalse(merged.isEffectivelyCompleted)
    }

    @Test
    fun `another device's write of the same numbers is external progress and is inferred as before`() {
        val at95 = (duration * 0.95).toLong()
        val local = WatchProgressEntry(
            contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1", title = "Heat",
            lastPositionMs = at95, durationMs = duration, lastUpdatedEpochMs = 777L, progressKey = "k1",
            completionBasis = WatchProgressCompletionBasis.POLICY_INCOMPLETE,
        )
        val other = ProgressSyncRecord(contentId = "tt1", contentType = "movie", videoId = "tt1", position = at95, duration = duration, lastWatched = 900L, progressKey = "k1")

        val merged = WatchProgressRepository.mergeWatchProgressEntriesPreservingUnsynced(
            serverEntries = listOf(other), localEntries = listOf(local), dirtyProgressKeys = emptySet(),
        ).values.single()

        assertEquals(WatchProgressCompletionBasis.LEGACY_INFERRED, merged.completionBasis)
        assertNotEquals(local.completionBasis, merged.completionBasis)
    }

    @Test
    fun `a policy completed row is delivered through the completion event, not the progress cascade`() {
        val completed = WatchProgressEntry(
            contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1", title = "Heat",
            lastPositionMs = m(121, 30), durationMs = duration, lastUpdatedEpochMs = 5L,
            completionBasis = WatchProgressCompletionBasis.POLICY_COMPLETE,
        )
        assertFalse(shouldCascadeCompletedProgressToWatchedHistory(completed, providerOwnsCompletedHistory = false))
        val legacy = completed.copy(completionBasis = WatchProgressCompletionBasis.LEGACY_INFERRED, isCompleted = true)
        assertTrue(shouldCascadeCompletedProgressToWatchedHistory(legacy, providerOwnsCompletedHistory = false))
    }
}
