package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.playback.MovieEndingStage
import com.nuvio.app.features.playback.PostPlayContext
import com.nuvio.app.features.playback.PostPlayPersonal
import com.nuvio.app.features.playback.PostPlayRanker
import com.nuvio.app.features.recommendations.PreferenceFeedbackRepository
import com.nuvio.app.features.recommendations.RecommendationEngine
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.player.skip.UnattendedViewing
import com.nuvio.app.features.player.skip.toPlaybackSegment
import com.nuvio.app.features.playback.NextEpisodeAvailability
import com.nuvio.app.features.playback.PlaybackSegments
import com.nuvio.app.features.playback.PostPlayDecision
import com.nuvio.app.features.playback.PostPlayInput
import com.nuvio.app.features.playback.PostPlayState
import com.nuvio.app.features.playback.PostPlayStateMachine
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration
import com.nuvio.app.features.watchprogress.WatchProgressClock

/** How long a prepared source is trusted. Links from debrid and some addons expire; past this one is looked up again before use. */
internal const val PREPARED_NEXT_EPISODE_TTL_MS = 10 * 60_000L

/** The next episode's source, found ahead of time. The countdown starts from the moment it is ready. */
internal data class PreparedNextEpisode(
    val video: MetaVideo,
    val stream: StreamItem? = null,
    val download: DownloadItem? = null,
    val sourceName: String? = null,
    val preparedAtMs: Long,
) {
    /** A downloaded file never expires; a link may. */
    fun isStale(nowMs: Long): Boolean = download == null && nowMs - preparedAtMs > PREPARED_NEXT_EPISODE_TTL_MS
}

/** The states in which the end-of-episode actions are on screen. Nothing else in the player decides this. */
private val ACTION_STATES = setOf(
    PostPlayState.CreditsEligible,
    PostPlayState.NextEpisodePreparing,
    PostPlayState.NextEpisodeReady,
    PostPlayState.NextEpisodeCountdown,
    PostPlayState.WatchCredits,
)

/** Reads the live player into the shared Post-Play input. The state machine decides; nothing here chooses a state. */
internal fun PlayerScreenRuntime.postPlayInput(nowMs: Long): PostPlayInput {
    val duration = playbackSnapshot.durationMs
    val info = nextEpisodeInfo
    val isEpisode = isEpisodePlayback
    val autoplayAllowed = playerSettingsUiState.streamAutoPlayNextEpisodeEnabled &&
        info?.hasAired == true && !isPartyControlLocked && !watchCreditsChosen &&
        // A parent can turn autoplay off; the next episode is still offered as a button.
        com.nuvio.app.features.family.FamilyFeatures.allowed(com.nuvio.app.features.family.Feature.AutoplayNextEpisode, args.profileId)
    val prepared = preparedNextEpisode?.takeUnless { it.isStale(nowMs) }
    val availability = when {
        !isEpisode || info == null -> NextEpisodeAvailability.NONE
        !info.hasAired -> NextEpisodeAvailability.NOT_RELEASED
        prepared != null -> NextEpisodeAvailability.READY
        // Autoplay finds the source itself, so until it has one the button says so; without autoplay the manual action is
        // available at once and the source is found when it is pressed.
        nextEpisodeAutoPlaySearching || autoplayAllowed -> NextEpisodeAvailability.PREPARING
        else -> NextEpisodeAvailability.READY
    }
    val movieStage = movieRecommendationStage
    return PostPlayInput(
        isMovie = isMoviePlayback,
        positionMs = playbackSnapshot.positionMs,
        durationMs = duration,
        // An error clip or cache placeholder "ending" is not the end of an episode: nothing is offered after it.
        isEnded = playbackSnapshot.isEnded && !isShortPlaceholderDuration(duration),
        segments = PlaybackSegments.validFor(skipIntervals.mapNotNull { it.toPlaybackSegment() }, duration),
        atNextEpisodeThreshold = isEpisode && info != null && !nextEpisodeCardDismissed && isAtNextEpisodeThreshold(),
        movieStage = movieStage,
        nextEpisode = availability,
        autoplayNextEpisode = autoplayAllowed,
        countdownMs = NEXT_EPISODE_COUNTDOWN_SECONDS * 1000L,
        nextEpisodeReadySinceMs = nextEpisodeReadySinceMs,
        nowMs = nowMs,
        hasMovieRecommendation = playerSettingsUiState.movieRecommendationsEnabled && movieRecommendationCandidates.isNotEmpty(),
        watchCreditsChosen = watchCreditsChosen,
        movieRecommendationDismissed = movieStage != 0 && movieRecommendationDismissedStage >= movieStage,
        stillWatchingPending = stillWatchingPending,
        transitioning = postPlayTransitionFromKey != null && postPlayTransitionFromKey == activePlaybackKey,
        interrupted = errorMessage != null || isScrubbingTimeline,
        isSeriesFinale = isEpisode && info == null && playerMetaVideos.isNotEmpty(),
        hasSeriesRecommendation = movieRecommendationCandidates.isNotEmpty(),
    )
}

/**
 * One tick of the end-of-episode layer, about every quarter second. Everything the viewer sees (whether the actions are shown,
 * whether a countdown runs and how far it has got, whether "still watching" is up) is the state machine's decision; the player's
 * own flags are only inputs to it or outputs of it. The countdown is the machine's, measured from when the source became ready, and
 * it stands still while the viewer has playback paused.
 */
internal fun PlayerScreenRuntime.updatePostPlay(nowMs: Long = WatchProgressClock.nowEpochMs()) {
    val last = postPlayLastTickMs
    postPlayLastTickMs = nowMs
    val readySince = nextEpisodeReadySinceMs
    val frozen = !playbackSnapshot.isPlaying && !playbackSnapshot.isEnded
    if (last != 0L && readySince != null && frozen) {
        // Paused (or backgrounded, or buffering): time passes but the countdown does not.
        nextEpisodeReadySinceMs = readySince + (nowMs - last).coerceAtLeast(0L)
    }
    if (postPlayTransitionFromKey != null && postPlayTransitionFromKey != activePlaybackKey) postPlayTransitionFromKey = null

    val decision = PostPlayStateMachine.decide(postPlayInput(nowMs))
    postPlayDecision = decision
    postPlayCountdownFrozen = frozen && decision.countdownRemainingMs != null
    nextEpisodeAutoPlayCountdown = decision.countdownRemainingMs?.let { ((it + 999L) / 1000L).toInt().coerceAtLeast(1) }
    val info = nextEpisodeInfo
    val show = info != null && decision.state in ACTION_STATES
    if (showNextEpisodeCard != show) showNextEpisodeCard = show

    // An automatic request (a source being found, a countdown running) belongs to the moment the viewer is at the end of the episode
    // with autoplay on. Seeking back, a Watch Credits, a dismissed card or autoplay being switched off ends it.
    if ((nextEpisodeAutoPlayAutomatic || nextEpisodeReadySinceMs != null) &&
        (!show || !playerSettingsUiState.streamAutoPlayNextEpisodeEnabled)
    ) {
        cancelNextEpisodeAutoPlay()
        return
    }

    // The countdown ran out: this is the one place the next episode starts by itself.
    if (decision.startNextEpisode && preparedNextEpisode != null) {
        commitPreparedNextEpisode(automatic = true)
        return
    }
    // Eligible with autoplay on and nothing found yet: go and find a source. The countdown starts when it is ready, not before.
    if (show && playerSettingsUiState.streamAutoPlayNextEpisodeEnabled && info?.hasAired == true && !isPartyControlLocked &&
        !watchCreditsChosen && !stillWatchingPending && preparedNextEpisode == null && !nextEpisodeAutoPlaySearching &&
        decision.state != PostPlayState.WatchCredits
    ) {
        playNextEpisode(automatic = true)
    }
}

/**
 * Starts the prepared next episode now. A source that has waited too long is not trusted: a fresh one is found and started the
 * moment it is ready, so an expired link never reaches the player.
 */
internal fun PlayerScreenRuntime.commitPreparedNextEpisode(automatic: Boolean) {
    val prepared = preparedNextEpisode ?: return
    val now = WatchProgressClock.nowEpochMs()
    preparedNextEpisode = null
    nextEpisodeReadySinceMs = null
    if (prepared.isStale(now)) {
        playNextEpisode(automatic = false)
        return
    }
    postPlayTransitionFromKey = activePlaybackKey
    if (automatic) UnattendedViewing.noteAutoAdvanced()
    prepared.download?.let { switchToDownloadedEpisode(it, prepared.video); return }
    prepared.stream?.let { switchToEpisodeStream(it, prepared.video) }
}

/** The countdown the machine is running, for the button: how far it has got and how long is left. Null when none runs. */
internal val PostPlayDecision.countdownRunning: Boolean get() = state == PostPlayState.NextEpisodeCountdown && countdownRemainingMs != null


/**
 * Ranks what to offer once the film or the series is over, from the title's own related list, the profile's recommendations and
 * what it has already watched or hidden. It is recomputed when any of those change (a title marked "Not interested" disappears at
 * once), and never shows another profile's recommendations: the engine's list is used only if it was built for this profile.
 */
@Composable
internal fun PlayerScreenRuntime.BindPostPlayPicks() {
    val recommendations by RecommendationEngine.state.collectAsStateWithLifecycle()
    val feedbackVersion by PreferenceFeedbackRepository.version.collectAsStateWithLifecycle()
    val meta = playerMeta?.takeIf { it.id == parentMetaId }
    val enabled = playerSettingsUiState.movieRecommendationsEnabled && !isLiveTvPlayback
    LaunchedEffect(
        enabled, meta?.id, meta?.moreLikeThis, meta?.collectionItems, watchedUiState.watchedKeys,
        recommendations, feedbackVersion, args.profileId,
    ) {
        postPlayPicks = if (!enabled || meta == null) {
            emptyList()
        } else {
            val mine = recommendations.takeIf { it.profileId == args.profileId && it.loaded }
            PostPlayRanker.rank(
                related = meta.moreLikeThis,
                context = PostPlayContext(
                    id = meta.id,
                    type = meta.type,
                    name = meta.name,
                    genres = meta.genres,
                    language = meta.language,
                    year = meta.releaseInfo?.trim()?.take(4)?.toIntOrNull(),
                    collection = meta.collectionItems,
                ),
                personal = PostPlayPersonal(
                    isPersonal = mine?.isPersonal == true,
                    recommended = mine?.items.orEmpty(),
                    reasons = mine?.reasons.orEmpty(),
                    genreAffinity = mine?.taste?.genres.orEmpty().mapNotNull { (id, weight) ->
                        ExploreTmdb.GENRE_NAMES[id]?.let { it to weight }
                    }.toMap(),
                ),
                isExcluded = {
                    WatchingState.isPosterWatched(watchedKeys = watchedUiState.watchedKeys, item = it) ||
                        PreferenceFeedbackRepository.isNotInterested(args.profileId, it.type, it.id)
                },
            )
        }
    }
}

/**
 * The film (or the series) is at its ending and there is something to offer: the video steps back into a window and the Post-Play
 * panel takes the rest of the screen. A film whose credits are known starts it a few seconds into them; one whose credits are not
 * known waits for its last thirty seconds, because the last minutes of such a film may still be its story. A series finale waits for
 * the end. A protected scene still ahead (a mid- or post-credits scene) holds it back through the state machine.
 */
internal val PlayerScreenRuntime.postPlayCinematic: Boolean
    get() {
        val state = postPlayDecision.state
        val finale = state == PostPlayState.SeriesCompletionRecommendation
        if (!finale && state != PostPlayState.MovieRecommendation) return false
        if (!showMovieRecommendationCard || postPlayPicks.isEmpty() || args.onOpenMetaDetails == null) return false
        val needed = when {
            finale -> MovieEndingStage.ENDED
            PlayerNextEpisodeRules.creditsStartMs(skipIntervals, playbackSnapshot.durationMs) != null -> MovieEndingStage.FIRST
            else -> MovieEndingStage.FINAL
        }
        return movieRecommendationStage >= needed
    }

/**
 * Which stage of the film's ending the player is in, and whether the recommendations are offered at it. The last episode of a series
 * with nothing more to come ends with recommendations, not with a dead "Next Episode": the Post-Play state machine says so (series
 * finale, player reached the end).
 */
internal fun PlayerScreenRuntime.updateMovieRecommendation() {
    val seriesFinale = postPlayDecision.state == PostPlayState.SeriesCompletionRecommendation
    if (!(isMoviePlayback || seriesFinale) || !playerSettingsUiState.movieRecommendationsEnabled || movieRecommendationCandidates.isEmpty()) {
        showMovieRecommendationCard = false
        movieRecommendationStage = 0
        return
    }
    if (seriesFinale) {
        movieRecommendationStage = MovieEndingStage.ENDED
        showMovieRecommendationCard = movieRecommendationStage > movieRecommendationDismissedStage
        return
    }
    val stage = PlayerNextEpisodeRules.movieRecommendationStage(
        positionMs = playbackSnapshot.positionMs,
        durationMs = playbackSnapshot.durationMs,
        isEnded = playbackSnapshot.isEnded,
        creditsStartMs = PlayerNextEpisodeRules.creditsStartMs(skipIntervals, playbackSnapshot.durationMs),
        protectedSceneAhead = PlayerNextEpisodeRules.protectedSceneAhead(
            skipIntervals, playbackSnapshot.positionMs, playbackSnapshot.durationMs,
        ),
    )
    if (stage == 0 && movieRecommendationDismissedStage != 0) {
        movieRecommendationDismissedStage = 0
    }
    movieRecommendationStage = stage
    showMovieRecommendationCard = stage > movieRecommendationDismissedStage
}

/** The viewer closed the end-of-film layer (the card, or the Post-Play panel): the credits come back full screen until the next stage. */
internal fun PlayerScreenRuntime.dismissPostPlayLayer() {
    movieRecommendationDismissedStage = PlayerNextEpisodeRules.movieRecommendationStage(
        positionMs = playbackSnapshot.positionMs,
        durationMs = playbackSnapshot.durationMs,
        isEnded = playbackSnapshot.isEnded,
        creditsStartMs = PlayerNextEpisodeRules.creditsStartMs(skipIntervals, playbackSnapshot.durationMs),
        protectedSceneAhead = PlayerNextEpisodeRules.protectedSceneAhead(
            skipIntervals, playbackSnapshot.positionMs, playbackSnapshot.durationMs,
        ),
    )
    showMovieRecommendationCard = false
}
