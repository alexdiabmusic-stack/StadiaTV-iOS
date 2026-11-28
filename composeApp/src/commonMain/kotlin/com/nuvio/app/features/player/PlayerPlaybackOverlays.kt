package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.StillWatchingPrompt
import com.nuvio.app.features.player.skip.PostPlayEpisodeActions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.p2p.P2pLoadingStatus
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.skip.MovieRecommendationCard
import com.nuvio.app.features.player.skip.NextEpisodeCard
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipIntroButton
import com.nuvio.app.features.player.skip.SkipInterval

@Composable
internal fun BoxScope.PlayerPlaybackOverlays(
    playerControlsLocked: Boolean,
    useLegacyLayout: Boolean,
    lockedOverlayVisible: Boolean,
    showRemainingTime: Boolean = false,
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: Long,
    metrics: PlayerLayoutMetrics,
    horizontalSafePadding: Dp,
    onUnlock: () -> Unit,
    showOpeningOverlay: Boolean,
    backdropArtwork: String?,
    logo: String?,
    title: String,
    onBackWithProgress: () -> Unit,
    openingLoadingMessage: String?,
    openingNetworkSpeed: String? = null,
    p2pInitialLoadingProgress: Float?,
    showP2pRebufferStats: Boolean,
    p2pRebufferMessage: String?,
    p2pRebufferProgress: Float?,
    currentGestureFeedback: GestureFeedbackState?,
    renderedGestureFeedback: GestureFeedbackState?,
    initialLoadCompleted: Boolean,
    pausedOverlayVisible: Boolean,
    activeSkipInterval: SkipInterval?,
    skipsToPostCredits: Boolean,
    skipTargetKind: com.nuvio.app.features.playback.SkipTargetKind? = null,
    skipIntervalDismissed: Boolean,
    controlsVisible: Boolean,
    onSkipInterval: (SkipInterval) -> Unit,
    onDismissSkipInterval: () -> Unit,
    sliderEdgePadding: Dp,
    overlayBottomPadding: Dp,
    isSeries: Boolean,
    nextEpisodeInfo: NextEpisodeInfo?,
    showNextEpisodeCard: Boolean,
    nextEpisodeAutoPlaySearching: Boolean,
    nextEpisodeAutoPlaySourceName: String?,
    nextEpisodeAutoPlayCountdown: Int?,
    showSeriesFinaleRecommendations: Boolean = false,
    postPlayCountdownProgress: Float? = null,
    postPlayCountdownRemainingMs: Long? = null,
    postPlayCountdownFrozen: Boolean = false,
    blurUnwatchedEpisodes: Boolean,
    onPlayNextEpisode: () -> Unit,
    onDismissNextEpisode: () -> Unit,
    watchCreditsChosen: Boolean = false,
    onWatchCredits: () -> Unit = {},
    stillWatchingVisible: Boolean = false,
    onStillWatchingContinue: () -> Unit = {},
    onStillWatchingStop: () -> Unit = {},
    unairedReminder: (@Composable () -> Unit)? = null,
    movieRecommendations: List<MetaPreview> = emptyList(),
    showMovieRecommendationCard: Boolean = false,
    movieRecommendationStage: Int = 0,
    onOpenMovieRecommendation: (MetaPreview) -> Unit = {},
    onDismissMovieRecommendations: () -> Unit = {},
    errorMessage: String?,
    onDismissError: () -> Unit,
) {
    AnimatedVisibility(
        visible = playerControlsLocked && lockedOverlayVisible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        LockedPlayerOverlay(
            playbackSnapshot = playbackSnapshot,
            displayedPositionMs = displayedPositionMs,
            metrics = metrics,
            horizontalSafePadding = horizontalSafePadding,
            onUnlock = onUnlock,
            useLegacyLayout = useLegacyLayout,
            showRemainingTime = showRemainingTime,
            modifier = Modifier.fillMaxSize(),
        )
    }

    AnimatedVisibility(
        visible = showOpeningOverlay,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        OpeningOverlay(
            artwork = backdropArtwork,
            logo = logo,
            title = title,
            onBack = onBackWithProgress,
            horizontalSafePadding = horizontalSafePadding,
            modifier = Modifier.fillMaxSize(),
            message = openingLoadingMessage,
            networkSpeed = openingNetworkSpeed,
            progress = p2pInitialLoadingProgress,
        )
    }

    P2pLoadingStatus(
        visible = showP2pRebufferStats && errorMessage == null,
        message = p2pRebufferMessage,
        progress = p2pRebufferProgress,
        modifier = Modifier
            .align(Alignment.Center)
            .padding(top = 58.dp),
    )

    PlayerGestureOverlay(
        currentFeedback = currentGestureFeedback,
        renderedFeedback = renderedGestureFeedback,
        useLegacyLayout = useLegacyLayout,
        horizontalSafePadding = horizontalSafePadding,
        horizontalPadding = metrics.horizontalPadding,
    )

    if (!playerControlsLocked) {
        SkipIntroButton(
            interval = if (!initialLoadCompleted || pausedOverlayVisible) null else activeSkipInterval,
            skipsToPostCredits = skipsToPostCredits,
            skipTargetKind = skipTargetKind,
            dismissed = skipIntervalDismissed,
            controlsVisible = controlsVisible,
            onSkip = {
                activeSkipInterval?.let(onSkipInterval)
            },
            onDismiss = onDismissSkipInterval,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sliderEdgePadding, bottom = overlayBottomPadding),
        )
    }

    if (isSeries && !playerControlsLocked) {
        PostPlayEpisodeActions(
            nextEpisode = nextEpisodeInfo,
            visible = showNextEpisodeCard || nextEpisodeAutoPlaySearching || nextEpisodeAutoPlayCountdown != null,
            preparing = nextEpisodeAutoPlaySearching,
            countdownSec = nextEpisodeAutoPlayCountdown,
            countdownTotalSec = NEXT_EPISODE_COUNTDOWN_SECONDS,
            countdownProgress = postPlayCountdownProgress,
            countdownRemainingMs = postPlayCountdownRemainingMs,
            countdownFrozen = postPlayCountdownFrozen,
            unairedReminder = unairedReminder,
            watchCreditsChosen = watchCreditsChosen,
            onWatchCredits = onWatchCredits,
            onPlayNext = onPlayNextEpisode,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = sliderEdgePadding, bottom = overlayBottomPadding),
        )
    }

    StillWatchingPrompt(
        visible = stillWatchingVisible,
        onContinue = onStillWatchingContinue,
        onStop = onStillWatchingStop,
        modifier = Modifier.fillMaxSize(),
    )

    if ((!isSeries || showSeriesFinaleRecommendations) && !playerControlsLocked) {
        MovieRecommendationCard(
            recommendations = movieRecommendations,
            stage = movieRecommendationStage,
            dismissed = !showMovieRecommendationCard,
            controlsVisible = controlsVisible,
            onOpen = onOpenMovieRecommendation,
            onDismiss = onDismissMovieRecommendations,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = sliderEdgePadding, bottom = overlayBottomPadding),
        )
    }

    if (errorMessage != null) {
        ErrorModal(
            message = errorMessage.withoutStreamAddresses(),
            onDismiss = onDismissError,
        )
    }
}

private val AddressInText = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://\S+""")

/**
 * Error text from the player engine quotes the address it failed to open. An IPTV address carries the account's
 * username and password, so it must never be put on screen.
 */
internal fun String.withoutStreamAddresses(): String = replace(AddressInText, "the stream")
