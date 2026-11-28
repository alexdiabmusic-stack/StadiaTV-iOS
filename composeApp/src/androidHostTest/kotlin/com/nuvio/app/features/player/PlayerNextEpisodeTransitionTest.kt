package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerNextEpisodeTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    private val searching = mutableStateOf(false)
    private val countdown = mutableStateOf<Int?>(null)
    private val position = mutableStateOf(30_000L)
    private val countdownProgress = mutableStateOf<Float?>(null)
    private val countdownRemainingMs = mutableStateOf<Long?>(null)
    private val watchCreditsChosen = mutableStateOf(false)
    private var watchCreditsPresses = 0

    @Test
    fun theNextEpisodeActionsShowFindingSourceThenTheCountdownUntilPlaybackStarts() {
        showOverlays(visible = true)
        compose.onNodeWithText("Watch Credits").assertIsDisplayed()

        compose.runOnIdle { searching.value = true }
        compose.onNodeWithText("Finding source…").assertIsDisplayed()

        compose.runOnIdle {
            searching.value = false
            countdown.value = 3
            countdownProgress.value = 0.4f
            countdownRemainingMs.value = 3_000L
        }
        // The countdown is the Next Episode button itself: its label is steady and the countdown is its accessible description.
        compose.onNodeWithText("Next Episode").assertIsDisplayed()
        compose.onNode(hasContentDescription("Next episode starts in 3 seconds")).assertIsDisplayed()
        compose.runOnIdle { countdown.value = 1; countdownRemainingMs.value = 1_000L }
        compose.onNode(hasContentDescription("Next episode starts in 1 seconds")).assertIsDisplayed()
    }

    @Test
    fun watchCreditsIsOfferedUntilChosenAndThenOnlyNextEpisodeRemains() {
        showOverlays(visible = true)
        compose.onNodeWithText("Watch Credits").performClick()
        compose.runOnIdle { assertEquals(1, watchCreditsPresses) }
        compose.runOnIdle { watchCreditsChosen.value = true }
        compose.onNodeWithText("Watch Credits").assertDoesNotExist()
        compose.onNodeWithText("Next Episode").assertIsDisplayed()
    }

    @Test
    fun anUnairedNextEpisodeOffersNoPlayableAction() {
        showOverlays(visible = true, aired = false)
        compose.onNodeWithText("Next Episode").assertDoesNotExist()
        compose.onNodeWithText("Watch Credits").assertDoesNotExist()
        compose.onNodeWithText("Airs Sep 12").assertIsDisplayed()
    }

    @Test
    fun nothingIsShownBeforeTheEndOfTheEpisodeLayerIsActive() {
        showOverlays(visible = false)
        compose.onNodeWithText("Next Episode").assertDoesNotExist()
        compose.onNodeWithText("Watch Credits").assertDoesNotExist()
    }

    private fun showOverlays(visible: Boolean = false, aired: Boolean = true) {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(640.dp, 360.dp)) {
                    PlayerPlaybackOverlays(
                        playerControlsLocked = false,
                        useLegacyLayout = false,
                        lockedOverlayVisible = false,
                        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = position.value, durationMs = 3_600_000L),
                        displayedPositionMs = position.value,
                        metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                        horizontalSafePadding = 0.dp,
                        onUnlock = {},
                        showOpeningOverlay = false,
                        backdropArtwork = null,
                        logo = null,
                        title = "Series",
                        onBackWithProgress = {},
                        openingLoadingMessage = null,
                        p2pInitialLoadingProgress = null,
                        showP2pRebufferStats = false,
                        p2pRebufferMessage = null,
                        p2pRebufferProgress = null,
                        currentGestureFeedback = null,
                        renderedGestureFeedback = null,
                        initialLoadCompleted = true,
                        pausedOverlayVisible = false,
                        activeSkipInterval = null,
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        sliderEdgePadding = 20.dp,
                        overlayBottomPadding = 84.dp,
                        isSeries = true,
                        nextEpisodeInfo = NextEpisodeInfo(
                            videoId = "series:1:2", season = 1, episode = 2,
                            title = "Next episode", thumbnail = null, overview = null,
                            released = null, hasAired = aired, isWatched = false, unairedMessage = if (aired) null else "Airs Sep 12",
                        ),
                        showNextEpisodeCard = visible,
                        nextEpisodeAutoPlaySearching = searching.value,
                        nextEpisodeAutoPlaySourceName = "Source",
                        nextEpisodeAutoPlayCountdown = countdown.value,
                        postPlayCountdownProgress = countdownProgress.value,
                        postPlayCountdownRemainingMs = countdownRemainingMs.value,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        watchCreditsChosen = watchCreditsChosen.value,
                        onWatchCredits = { watchCreditsPresses++ },
                        errorMessage = null,
                        onDismissError = {},
                    )
                }
            }
        }
    }
}
