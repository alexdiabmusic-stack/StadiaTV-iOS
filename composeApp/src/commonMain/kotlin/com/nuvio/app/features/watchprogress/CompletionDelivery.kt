package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.downloads.SmartDownloadsCoordinator
import com.nuvio.app.features.letterboxd.LetterboxdRuntime
import com.nuvio.app.features.playback.CompletionConsumer
import com.nuvio.app.features.playback.CompletionDeliveryRunner
import com.nuvio.app.features.playback.DeliveryOutcome
import com.nuvio.app.features.playback.PlaybackCompletionEvent
import com.nuvio.app.features.playback.PlaybackCompletionReason
import com.nuvio.app.features.playback.PlaybackFeatureFlags
import com.nuvio.app.features.playback.ViewingTarget
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.RecommendationSignals
import com.nuvio.app.features.serializd.SerializdRuntime
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One completion event, delivered to every consumer that cares, exactly once each.
 *
 * The event is already recorded in the ledger (locally, first, whatever the network is doing) with the list of consumers that
 * still have to hear about it. Delivery goes through this object only: each consumer is tried, marked done in the ledger when it
 * took the event, and left pending with a growing delay when it did not. A service being down never holds back another consumer
 * or the local history; a retry after a restart still has the title and artwork because the event carries them.
 *
 * Consumers: the local watched history (and with it Continue Watching), Letterboxd (films), Serializd (episodes), Trakt and SIMKL
 * (the live scrobble when it got through, a history entry when it did not), Smart Downloads and the recommendation refresh.
 */
internal object CompletionDelivery {
    const val LOCAL_HISTORY = "local_history"
    const val LETTERBOXD = "letterboxd"
    const val SERIALIZD = "serializd"
    const val TRAKT = "trakt"
    const val SIMKL = "simkl"
    const val SMART_DOWNLOADS = "smart_downloads"
    const val RECOMMENDATIONS = "recommendations"

    private val ALL = listOf(LOCAL_HISTORY, LETTERBOXD, SERIALIZD, TRAKT, SIMKL, SMART_DOWNLOADS, RECOMMENDATIONS)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = SynchronizedObject()
    private var started = false

    /** "profile|media|episode" -> (provider -> when its live scrobble finished the title). Only for this run of the app. */
    private val scrobbleFinished = HashMap<String, MutableMap<String, Long>>()

    private fun kindOf(event: PlaybackCompletionEvent) = if (event.mediaKey.startsWith("movie:")) "movie" else "series"
    private fun metaIdOf(event: PlaybackCompletionEvent) = event.mediaKey.substringAfter(':')
    private fun seasonEpisodeOf(event: PlaybackCompletionEvent): Pair<Int, Int>? {
        val key = event.episodeKey ?: return null
        val match = Regex("^s(\\d+)e(\\d+)$").matchEntire(key) ?: return null
        return match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }

    /**
     * The consumers that should hear about a completion on this profile, decided when it completes. While the shared policy is not
     * yet the one deciding, only what already reacted to the event before it was switched on (Smart Downloads) and the
     * recommendation refresh are used, so nothing is delivered twice by the old rule and the new one.
     */
    fun connectedProviders(): Set<String> {
        val providers = mutableSetOf(SMART_DOWNLOADS, RECOMMENDATIONS)
        if (!PlaybackFeatureFlags.unifiedCompletion) return providers
        providers += LOCAL_HISTORY
        providers += LETTERBOXD
        providers += SERIALIZD
        val connected = runCatching { TrackingProviderRegistry.connectedScrobblers().map { it.providerId.storageId }.toSet() }.getOrDefault(emptySet())
        if (TRAKT in connected) providers += TRAKT
        if (SIMKL in connected) providers += SIMKL
        return providers
    }

    /** A viewing just completed and is already in the ledger. Delivers it to everything waiting for it. */
    fun onCompleted(event: PlaybackCompletionEvent) {
        ensureStarted()
        scope.launch { deliverEvent(event) }
    }

    /** The live scrobble for this title finished with these services confirming it. */
    fun onScrobbleStopped(target: ViewingTarget, confirmedBy: Set<String>) {
        if (confirmedBy.isEmpty()) return
        val now = WatchProgressClock.nowEpochMs()
        synchronized(lock) {
            val perProvider = scrobbleFinished.getOrPut(target.key) { mutableMapOf() }
            confirmedBy.forEach { perProvider[it] = now }
        }
    }

    /** App start, a profile change, a closed player: whatever is due and waiting is tried now. */
    fun retryDue() {
        ensureStarted()
        scope.launch { deliverDue() }
    }

    private fun ensureStarted() {
        val first = synchronized(lock) { (!started).also { started = true } }
        if (!first) return
        // Failed deliveries come due with time, not only with events; a light check keeps them moving while the app is open.
        scope.launch {
            while (true) {
                delay(RETRY_CHECK_MS)
                deliverDue()
            }
        }
    }

    private val runner by lazy {
        CompletionDeliveryRunner(
            ledger = PlaybackCompletionRuntime.ledger,
            consumers = mapOf(
                LOCAL_HISTORY to CompletionConsumer { localHistory(it) },
                LETTERBOXD to CompletionConsumer { letterboxd(it) },
                SERIALIZD to CompletionConsumer { serializd(it) },
                TRAKT to CompletionConsumer { trackerHistory(TRAKT, it) },
                SIMKL to CompletionConsumer { trackerHistory(SIMKL, it) },
                SMART_DOWNLOADS to CompletionConsumer { smartDownloads(it) },
                RECOMMENDATIONS to CompletionConsumer { RecommendationSignals.onTasteChanged(); DeliveryOutcome.Delivered },
            ),
            clock = { WatchProgressClock.nowEpochMs() },
            onFailure = { provider, attempt, reason ->
                InAppLogger.info("Player/Completion", "$provider delivery failed (attempt ${attempt.count}): $reason")
            },
        )
    }

    private suspend fun deliverDue() = runner.deliverDue()

    private suspend fun deliverEvent(event: PlaybackCompletionEvent) = runner.deliverEvent(event)

    private fun watchedItemOf(event: PlaybackCompletionEvent): WatchedItem {
        val seasonEpisode = seasonEpisodeOf(event)
        val meta = metaIdOf(event)
        return WatchedItem(
            id = meta,
            type = kindOf(event),
            name = event.title?.takeIf { it.isNotBlank() } ?: meta,
            poster = event.posterUrl,
            season = seasonEpisode?.first,
            episode = seasonEpisode?.second,
            markedAtEpochMs = event.completedAtMs,
        )
    }

    /** The profile's own watched history. It belongs to the active profile, so another profile's event waits for its turn. */
    private fun localHistory(event: PlaybackCompletionEvent): DeliveryOutcome {
        if (event.profileId != ProfileRepository.activeProfileId) return DeliveryOutcome.Wait
        WatchingActions.markCompletedViewing(watchedItemOf(event), syncRemote = true)
        return DeliveryOutcome.Delivered
    }

    private suspend fun letterboxd(event: PlaybackCompletionEvent): DeliveryOutcome {
        if (kindOf(event) != "movie") return DeliveryOutcome.NotApplicable
        val manager = LetterboxdRuntime.manager
        if (manager.accountOf(event.profileId) == null) return DeliveryOutcome.NotApplicable
        val tmdbId = LetterboxdRuntime.tmdbIdFor(metaIdOf(event)) ?: return DeliveryOutcome.Retry("The film's TMDB id could not be resolved")
        val handed = manager.onSharedCompletion(
            profileId = event.profileId, tmdbId = tmdbId, title = event.title ?: metaIdOf(event), posterUrl = event.posterUrl,
            viewingKey = event.eventId, completedAtMs = event.completedAtMs, watchedFraction = event.coverageFraction,
            playerReportedEnd = event.reason == PlaybackCompletionReason.PLAYER_REPORTED_END,
        )
        return if (handed) DeliveryOutcome.Delivered else DeliveryOutcome.NotApplicable
    }

    private suspend fun serializd(event: PlaybackCompletionEvent): DeliveryOutcome {
        val seasonEpisode = seasonEpisodeOf(event) ?: return DeliveryOutcome.NotApplicable
        val manager = SerializdRuntime.manager
        if (manager.accountOf(event.profileId) == null) return DeliveryOutcome.NotApplicable
        val tmdbId = SerializdRuntime.showTmdbId(metaIdOf(event)) ?: return DeliveryOutcome.Retry("The show's TMDB id could not be resolved")
        val handed = manager.onSharedCompletion(
            profileId = event.profileId, showTmdbId = tmdbId, seasonNumber = seasonEpisode.first, episodeNumber = seasonEpisode.second,
            showName = event.title ?: metaIdOf(event), episodeTitle = event.episodeTitle, posterUrl = event.posterUrl,
            viewingKey = event.eventId, completedAtMs = event.completedAtMs, watchedFraction = event.coverageFraction,
        )
        return if (handed) DeliveryOutcome.Delivered else DeliveryOutcome.NotApplicable
    }

    /**
     * Trakt and SIMKL hear about a finished title through the live scrobble, which ends when the player does. If it got through,
     * that is the delivery. If the player is still on the title the event waits; if the player is gone and no scrobble finished
     * it (offline, a failure), the title goes to the service's history instead, once.
     */
    private fun trackerHistory(provider: String, event: PlaybackCompletionEvent): DeliveryOutcome {
        if (event.profileId != ProfileRepository.activeProfileId) return DeliveryOutcome.Wait
        val target = ViewingTarget(event.profileId, event.mediaKey, event.episodeKey)
        if (PlaybackCompletionRuntime.isPlaying(target)) return DeliveryOutcome.Wait
        val confirmedAt = synchronized(lock) { scrobbleFinished[target.key]?.get(provider) }
        if (confirmedAt != null && confirmedAt >= event.completedAtMs) return DeliveryOutcome.Delivered
        val connected = TrackingProviderRegistry.connectedScrobblers().any { it.providerId.storageId == provider }
        if (!connected) return DeliveryOutcome.NotApplicable
        WatchedRepository.markWatched(watchedItemOf(event))
        return DeliveryOutcome.Delivered
    }

    private fun smartDownloads(event: PlaybackCompletionEvent): DeliveryOutcome {
        if (event.episodeKey == null || !event.mediaKey.startsWith("series:")) return DeliveryOutcome.NotApplicable
        if (event.profileId != ProfileRepository.activeProfileId) return DeliveryOutcome.Wait
        SmartDownloadsCoordinator.onEpisodeCompleted(metaIdOf(event))
        return DeliveryOutcome.Delivered
    }

    private const val RETRY_CHECK_MS = 60_000L
}
