package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.toPlaybackSegment
import com.nuvio.app.features.playback.CompletionLedger
import com.nuvio.app.features.playback.CoverageStore
import com.nuvio.app.features.playback.PlaybackFeatureFlags
import com.nuvio.app.features.playback.PlaybackSegments
import com.nuvio.app.features.playback.PlaybackStateStore
import com.nuvio.app.features.playback.PlaybackViewingCoordinator
import com.nuvio.app.features.playback.ViewingDescriptor
import com.nuvio.app.features.playback.ViewingSampleOutcome
import com.nuvio.app.features.playback.ViewingTarget
import com.nuvio.app.features.tmdb.CoreKeyValue
import com.nuvio.app.features.watching.domain.isProgressComplete

/**
 * The app's one live view of the unified completion policy. The player opens a session for each title it plays ([begin]), feeds
 * it a sample about once a second, and closes it ([end]); the shared [PlaybackViewingCoordinator] keeps the viewing's identity,
 * the coverage that really played, and records a completion once.
 *
 * The lifecycle is explicit: every call after [begin] carries the session's generation, so a late sample from the previous
 * episode or screen is ignored, an engine fallback is an [interrupt] of the same viewing, and reopening a finished title is a new
 * viewing.
 *
 * The policy decides while `PlaybackFeatureFlags.unifiedCompletion` is on (the default). If it is switched off it only observes: the
 * old 90% rule decides, and any disagreement between the two is written to the in-app log.
 */
internal object PlaybackCompletionRuntime {
    private object CoreStore : PlaybackStateStore {
        override fun get(store: String, key: String): String? = CoreKeyValue.getString(store, key)
        override fun put(store: String, key: String, value: String) = CoreKeyValue.putString(store, key, value)
    }

    init {
        // The policy decides by default. A stored "off" (a support kill switch, set outside the UI) puts the old rules back in charge.
        if (runCatching { CoreKeyValue.getString("playback_flags", "unified_completion") }.getOrNull() == "off") {
            PlaybackFeatureFlags.unifiedCompletion = false
        }
    }

    internal val ledger by lazy { CompletionLedger(CoreStore) }
    private val coordinator by lazy {
        PlaybackViewingCoordinator(ledger, CoverageStore(CoreStore), providers = { CompletionDelivery.connectedProviders() })
    }

    private var lastDivergence: Pair<Boolean, Boolean>? = null

    /** The exact title [session] plays, or null for anything with no finish line (live TV, channels, unknown ids). */
    internal fun targetOf(session: WatchProgressPlaybackSession): ViewingTarget? {
        if (session.parentMetaId.isBlank()) return null
        val kind = when (session.parentMetaType.lowercase()) {
            "movie" -> "movie"
            "series", "tv", "show" -> "series"
            else -> return null
        }
        val s = session.seasonNumber
        val e = session.episodeNumber
        // A series without an episode number is not a viewing of anything in particular.
        if (kind == "series" && (s == null || e == null)) return null
        val episodeKey = if (s != null && e != null) "s${s}e$e" else null
        return ViewingTarget(session.profileId, "$kind:${session.parentMetaId}", episodeKey)
    }

    /** The player opened [session]. Returns the generation every later call must carry, or null when it is not a title. */
    fun begin(session: WatchProgressPlaybackSession): Long? {
        val target = targetOf(session) ?: return null
        // Tracking is an addition to playback, never a condition of it: if it cannot start, the film still plays.
        return runCatching { beginViewing(session, target) }.getOrNull()
    }

    private fun beginViewing(session: WatchProgressPlaybackSession, target: ViewingTarget): Long {
        lastDivergence = null
        // A viewing left unfinished under the old rule has a position but no record of what played: it carries on from there.
        val legacyProgressMs = WatchProgressRepository.progressForVideo(session.videoId, session.parentMetaId, session.seasonNumber, session.episodeNumber)
            ?.takeIf { it.completionBasis == WatchProgressCompletionBasis.LEGACY_INFERRED && !it.isEffectivelyCompleted }
            ?.lastPositionMs ?: 0L
        return coordinator.begin(
            target,
            WatchProgressClock.nowEpochMs(),
            ViewingDescriptor(title = session.title.takeIf { it.isNotBlank() }, posterUrl = session.poster, episodeTitle = session.episodeTitle),
            legacyProgressMs = legacyProgressMs,
        )
    }

    /** An engine fallback, stream switch or similar: the same viewing continues, but nothing that happened in between counts. */
    fun interrupt(generation: Long?) {
        if (generation != null) coordinator.interrupt(generation)
    }

    /** The player closed. Saves what played, makes the generation stale, and lets deliveries that waited for the player go. */
    fun end(generation: Long?) {
        if (generation != null) {
            coordinator.end(generation, WatchProgressClock.nowEpochMs())
            CompletionDelivery.retryDue()
        }
    }

    /** Delivers whatever is due or was waiting (app start, a profile change). Safe to call as often as is useful. */
    fun retryDeliveries() = CompletionDelivery.retryDue()

    /** True while the player is on exactly this title. */
    fun isPlaying(target: ViewingTarget): Boolean = coordinator.currentTarget() == target

    /** Saves what has really played. Called when progress is flushed (pause, end, leaving the player). */
    fun flush(generation: Long?) {
        if (generation != null) coordinator.flush(generation, WatchProgressClock.nowEpochMs())
    }

    /** One sample from the player (about once a second). Cheap when there is no session. */
    fun onSnapshot(
        generation: Long?,
        session: WatchProgressPlaybackSession,
        snapshot: PlayerPlaybackSnapshot,
        skipIntervals: List<SkipInterval>,
    ) {
        if (generation == null) return
        val target = targetOf(session) ?: return
        val duration = snapshot.durationMs
        // Only markers with evidence behind them decide when a title is finished; the others still protect scenes and feed manual skips.
        coordinator.updateSegments(generation, PlaybackSegments.forCompletion(skipIntervals.mapNotNull { it.toPlaybackSegment() }, duration))
        val now = WatchProgressClock.nowEpochMs()
        val outcome = coordinator.sample(
            generation = generation,
            positionMs = snapshot.positionMs,
            durationMs = duration,
            isPlaying = snapshot.isPlaying,
            isLoading = snapshot.isLoading,
            isEnded = snapshot.isEnded,
            wallMs = now,
        )

        // Shadow comparison: record when the policy and the old rule disagree (once per change, never every second).
        val legacy = isProgressComplete(snapshot.positionMs, duration, snapshot.isEnded)
        val unified = outcome is ViewingSampleOutcome.Completed ||
            outcome is ViewingSampleOutcome.AlreadyCompleted ||
            coordinator.verdict(target, snapshot.positionMs, duration, snapshot.isEnded) == true
        if (outcome != ViewingSampleOutcome.Ignored && legacy != unified && lastDivergence != (legacy to unified)) {
            lastDivergence = legacy to unified
            InAppLogger.info(
                "Player/Completion",
                "policy=$unified legacy=$legacy media=${target.mediaKey} ep=${target.episodeKey ?: "-"} " +
                    "pos=${snapshot.positionMs / 1000}s dur=${duration / 1000}s",
            )
        }

        if (outcome is ViewingSampleOutcome.Completed) {
            val event = outcome.event
            InAppLogger.info("Player/Completion", "completed ${event.mediaKey} ${event.episodeKey ?: ""} reason=${event.reason} viewing=${event.viewingIndex}")
            // Every consumer reacts to this one event (history, Letterboxd, Serializd, Trakt, SIMKL, Smart Downloads, recommendations);
            // none keeps a percentage of its own.
            CompletionDelivery.onCompleted(event)
        }
    }

    /**
     * The policy's verdict for [session], or null when the old rule should decide (flag off, not a title, or a different title
     * from the one being tracked). The title must match exactly, the episode as well as the series. Called where progress is
     * saved, so with the flag on a drag to 90% no longer completes a title.
     */
    fun verdictFor(session: WatchProgressPlaybackSession, snapshot: PlayerPlaybackSnapshot): Boolean? {
        if (!PlaybackFeatureFlags.unifiedCompletion) return null
        val target = targetOf(session) ?: return null
        // Saving progress never depends on the completion runtime: if it cannot answer, the old rule decides and the row is saved.
        return runCatching { coordinator.verdict(target, snapshot.positionMs, snapshot.durationMs, snapshot.isEnded) }.getOrNull()
    }
}
