package com.nuvio.app.features.playback

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** The exact thing being watched: one profile's one movie, or one episode of one series. Never a bare series. */
data class ViewingTarget(
    val profileId: Int,
    /** Canonical media identity, e.g. `movie:tt0111161` or `series:tt0903747`. */
    val mediaKey: String,
    /** `s1e4`-style key for an episode; null for a movie. */
    val episodeKey: String?,
) {
    val key: String get() = "$profileId|$mediaKey|${episodeKey ?: "-"}"
}

/** What the viewer is watching, for the services that need a name or artwork when a completion is delivered. */
data class ViewingDescriptor(val title: String? = null, val posterUrl: String? = null, val episodeTitle: String? = null)

/** What one player sample did. */
sealed interface ViewingSampleOutcome {
    /** The sample belonged to an old session, or was not trustworthy (loading, a stale "ended"), and changed nothing. */
    data object Ignored : ViewingSampleOutcome

    /** The sample was counted and the viewing is still going. */
    data object Counted : ViewingSampleOutcome

    /** This sample completed the viewing; the event is recorded and is what every consumer reacts to. */
    data class Completed(val event: PlaybackCompletionEvent) : ViewingSampleOutcome

    /** The viewing had already completed (in this session or by another writer); nothing more is recorded. */
    data object AlreadyCompleted : ViewingSampleOutcome
}

/**
 * The lifecycle of viewings, made explicit. Each time a player opens a title it asks for a new session generation with [begin];
 * only samples carrying the current generation count, so a late sample from the previous episode or the previous screen can
 * never touch the current playback. A viewing's identity (which viewing of this title it is) comes from the ledger, so:
 *
 *  - closing and reopening a title that was completed starts a new viewing (a rewatch);
 *  - closing and reopening one that was not finished resumes it, with the coverage that really played and was saved;
 *  - an engine fallback or a stream change is [interrupt], not [begin], so it stays the same viewing with its coverage;
 *  - a stream that is a materially different cut of the title does not inherit the earlier cut's coverage.
 *
 * Nothing here knows about players, UI or storage beyond the two small stores it is given.
 */
class PlaybackViewingCoordinator(
    private val ledger: CompletionLedger,
    private val coverageStore: CoverageStore,
    /** The providers that should be told about each completion; resolved when a viewing completes, not when it begins. */
    private val providers: () -> Set<String> = { emptySet() },
    private val persistIntervalMs: Long = DEFAULT_PERSIST_INTERVAL_MS,
) {
    private class Viewing(
        val generation: Long,
        val target: ViewingTarget,
        val tracker: PlaybackSessionTracker,
        val descriptor: ViewingDescriptor,
    ) {
        var lastPersistMs = 0L
        var sawPlayback = false
        /** The player is gone. The viewing still answers [verdict] for the final save of that session, and nothing else. */
        var ended = false
    }

    private fun live(generation: Long): Viewing? = current?.takeIf { it.generation == generation && !it.ended }

    private val lock = SynchronizedObject()
    private var nextGeneration = 1L
    private var current: Viewing? = null

    /** The generation of the session being tracked, or null when none is. */
    fun currentGeneration(): Long? = synchronized(lock) { current?.takeIf { !it.ended }?.generation }

    fun currentTarget(): ViewingTarget? = synchronized(lock) { current?.takeIf { !it.ended }?.target }

    fun isCurrent(generation: Long): Boolean = synchronized(lock) { live(generation) != null }

    /**
     * A player opened [target]. Whatever was being tracked before is saved and replaced: its generation is stale from now on.
     * Returns the new session's generation.
     */
    fun begin(
        target: ViewingTarget,
        nowMs: Long,
        descriptor: ViewingDescriptor = ViewingDescriptor(),
        /**
         * Where an unfinished viewing saved before coverage was tracked had got to, in milliseconds (0 when there is none). Nothing
         * recorded what played then, so a viewing with no saved coverage starts from "everything up to here was watched": the
         * trust the old rule gave it. Without it a film left at 85% before this existed could never be finished.
         */
        legacyProgressMs: Long = 0L,
    ): Long = synchronized(lock) {
        current?.let { persist(it, nowMs) }
        val generation = nextGeneration++
        val storedOnDisk = coverageStore.loadStored(target.profileId, target.mediaKey, target.episodeKey)
        val stored = if (storedOnDisk.coverage.ranges.isEmpty() && legacyProgressMs > 0L) {
            storedOnDisk.copy(coverage = storedOnDisk.coverage.add(0L, legacyProgressMs))
        } else {
            storedOnDisk
        }
        val tracker = PlaybackSessionTracker(
            sessionId = "g$generation-$nowMs",
            profileId = target.profileId,
            mediaKey = target.mediaKey,
            episodeKey = target.episodeKey,
            viewingIndex = ledger.nextViewingIndex(target.profileId, target.mediaKey, target.episodeKey),
            initialCoverage = stored.coverage,
            initialReferenceDurationMs = stored.referenceDurationMs,
        )
        current = Viewing(generation, target, tracker, descriptor).also { it.lastPersistMs = nowMs }
        generation
    }

    /** The player was interrupted (engine fallback, stream switch, backgrounding): same viewing, no jump counted as watching. */
    fun interrupt(generation: Long) = synchronized(lock) {
        live(generation)?.tracker?.onInterrupted()
        Unit
    }

    /** The validated segments of the stream that is playing now. Ignored for a stale generation. */
    fun updateSegments(generation: Long, validated: List<PlaybackSegment>) = synchronized(lock) {
        live(generation)?.tracker?.updateSegments(validated)
        Unit
    }

    /** The viewer skipped a validated segment on purpose; it counts as seen. */
    fun creditSkipped(generation: Long, startMs: Long, endMs: Long) = synchronized(lock) {
        live(generation)?.tracker?.creditSkipped(startMs, endMs)
        Unit
    }

    /** One look at the player. Cheap; safe to call every second. */
    fun sample(
        generation: Long,
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        isLoading: Boolean,
        isEnded: Boolean,
        wallMs: Long,
    ): ViewingSampleOutcome = synchronized(lock) {
        val viewing = live(generation) ?: return@synchronized ViewingSampleOutcome.Ignored
        val tracker = viewing.tracker
        if (tracker.isViewingComplete) return@synchronized ViewingSampleOutcome.AlreadyCompleted
        if (isLoading) {
            // The position of a stream that is still loading says nothing; the next steady sample must start fresh.
            tracker.onInterrupted()
            return@synchronized ViewingSampleOutcome.Ignored
        }
        // The first thing a new session can see is the previous media's last frame, which reads "ended". A viewing that has not
        // played yet cannot be finished by an end it never played towards.
        if (isEnded && !viewing.sawPlayback) return@synchronized ViewingSampleOutcome.Ignored
        if (isPlaying) viewing.sawPlayback = true

        val sampled = tracker.onSample(positionMs, durationMs, isPlaying, isEnded, wallMs)
        val event = sampled?.copy(
            title = viewing.descriptor.title, posterUrl = viewing.descriptor.posterUrl, episodeTitle = viewing.descriptor.episodeTitle,
        )
        if (event == null) {
            if (wallMs - viewing.lastPersistMs > persistIntervalMs) persist(viewing, wallMs)
            return@synchronized ViewingSampleOutcome.Counted
        }
        // The next viewing starts from nothing, and nothing a later flush saves can bring this one's coverage back.
        coverageStore.clear(target = viewing.target)
        when (ledger.record(event, providers())) {
            is CompletionRecord.Recorded -> ViewingSampleOutcome.Completed(event)
            is CompletionRecord.Duplicate -> ViewingSampleOutcome.AlreadyCompleted
        }
    }

    /**
     * Whether the viewing counts as finished at this moment, for saving progress. Null when [target] is not what is being
     * tracked, or the session is stale: the caller then falls back to the old rule. The target must match exactly, the episode
     * as well as the series.
     */
    fun verdict(target: ViewingTarget, positionMs: Long, durationMs: Long, isEnded: Boolean): Boolean? = synchronized(lock) {
        val viewing = current?.takeIf { it.target == target } ?: return@synchronized null
        viewing.tracker.verdict(positionMs, durationMs, isEnded)
    }

    /** Saves what has really played so far (progress flushes: pause, end, leaving the player). */
    fun flush(generation: Long, nowMs: Long) = synchronized(lock) {
        live(generation)?.let { persist(it, nowMs) }
        Unit
    }

    /** The player went away for good. Saves and stops tracking; the generation is stale afterwards. */
    fun end(generation: Long, nowMs: Long) = synchronized(lock) {
        val viewing = live(generation) ?: return@synchronized
        persist(viewing, nowMs)
        // Kept, not dropped: the progress of this session is saved once more as the player closes, and that save must still be
        // judged by this viewing (a drag to 95% and leaving must not become "watched" on the way out).
        viewing.ended = true
    }

    private fun persist(viewing: Viewing, nowMs: Long) {
        viewing.lastPersistMs = nowMs
        // A completed viewing has already cleared its coverage for the next one; saving would only put stale coverage back.
        if (viewing.tracker.isViewingComplete) return
        coverageStore.save(
            viewing.target.profileId,
            viewing.target.mediaKey,
            viewing.target.episodeKey,
            viewing.tracker.coverage,
            viewing.tracker.referenceDurationMs,
        )
    }

    private fun CoverageStore.clear(target: ViewingTarget) = clear(target.profileId, target.mediaKey, target.episodeKey)

    private companion object {
        const val DEFAULT_PERSIST_INTERVAL_MS = 30_000L
    }
}
