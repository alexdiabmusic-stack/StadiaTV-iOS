package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsUiState
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.PreferenceFeedbackRepository
import com.nuvio.app.features.tmdb.CoreKeyValue
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The end of a film in the live player: what it offers is ranked for the viewer, the video steps back into a window only when
 * the credits are really under way, the viewer can bring the credits back, and a title hidden with "Not interested" is gone at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerMoviePostPlayTest {
    @get:Rule
    val compose = createComposeRule()
    private val scope = CoroutineScope(StandardTestDispatcher())
    private val visible = mutableStateOf(true)
    private val memory = HashMap<String, String>()
    private val duration = 130 * 60_000L

    private fun preview(id: String, name: String, year: Int, genres: List<String> = listOf("Crime")) =
        MetaPreview(id = id, type = "movie", name = name, releaseInfo = year.toString(), genres = genres, banner = "https://img.invalid/$id.jpg")

    private val sequel = preview("tt2", "Heat 2", 2025)
    private val similar = preview("tt3", "Collateral", 2004)
    private val watched = preview("tt4", "Already Seen", 1999)

    @Before
    fun installStore() {
        CoreKeyValue.backend = object : CoreKeyValue.Backend {
            override fun getString(store: String, key: String) = memory["$store/$key"]
            override fun putString(store: String, key: String, value: String) { memory["$store/$key"] = value }
        }
    }

    @After
    fun cleanup() {
        visible.value = false
        compose.waitForIdle()
        scope.cancel()
        CoreKeyValue.backend = null
        WatchProgressRepository.clearLocalState()
    }

    private fun movieRuntime(): PlayerScreenRuntime {
        WatchProgressStorage.initialize(RuntimeEnvironment.getApplication())
        WatchProgressRepository.clearLocalState()
        val runtime = PlayerScreenRuntime(
            PlayerScreenArgs(
                profileId = ProfileRepository.activeProfileId,
                title = "Heat", sourceUrl = "https://example.com/heat.mp4", sourceAudioUrl = null, sourceHeaders = emptyMap(),
                sourceResponseHeaders = emptyMap(), streamType = null, providerName = "Test", streamTitle = "Heat", streamSubtitle = null,
                initialBingeGroup = null, pauseDescription = null, onBack = {}, onOpenInExternalPlayer = null, onOpenExternalUrl = null,
                onOpenMetaDetails = {}, modifier = Modifier, logo = null, poster = null, background = null,
                seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
                contentType = "movie", videoId = "tt0113277", parentMetaId = "tt0113277", parentMetaType = "movie",
                providerAddonId = "test", torrentInfoHash = null, torrentFileIdx = null, torrentFilename = null,
                torrentTrackers = emptyList(), initialPositionMs = 0L, initialProgressFraction = null,
            ),
        ).apply {
            scope = this@PlayerMoviePostPlayTest.scope
            playerSettingsUiState = PlayerSettingsUiState(skipIntroEnabled = false, movieRecommendationsEnabled = true)
            // "Already Seen" is in the viewer's watched history, so the film's own related list must not offer it again.
            watchedUiState = WatchedUiState(watchedKeys = watchedItemKeys("movie", watched.id))
            metaUiState = MetaDetailsUiState(
                meta = MetaDetails(
                    id = "tt0113277", type = "movie", name = "Heat", releaseInfo = "1995", genres = listOf("Crime", "Drama"),
                    moreLikeThis = listOf(similar, watched, sequel),
                    collectionItems = listOf(preview("tt0113277", "Heat", 1995), sequel),
                ),
            )
        }
        compose.setContent {
            if (visible.value) {
                runtime.BindPlayerRuntimeEffects()
                runtime.BindPostPlayPicks()
            }
        }
        return runtime
    }

    private fun snapshot(positionMs: Long, ended: Boolean = false) = PlayerPlaybackSnapshot(
        isLoading = false, isPlaying = !ended, isEnded = ended, positionMs = positionMs, durationMs = duration,
    )

    @Test
    fun theSequelLeadsTheRankedPicksAndTheEndingTakesOverTheScreen() {
        val runtime = movieRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration, ended = true)) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(listOf("tt2", "tt3"), runtime.postPlayPicks.map { it.preview.id }.take(2))
            assertTrue(runtime.postPlayCinematicActive)
        }
    }

    @Test
    fun theMiddleOfTheFilmNeverTakesOverTheScreen() {
        val runtime = movieRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration / 2)) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(runtime.postPlayPicks.isNotEmpty())
            assertFalse(runtime.postPlayCinematicActive)
        }
    }

    @Test
    fun aFilmWithKnownCreditsStepsBackWhenTheyBeginButOneWithoutWaitsForItsLastSeconds() {
        val runtime = movieRuntime()
        val creditsStart = duration - 9 * 60_000L
        compose.runOnIdle {
            runtime.skipIntervals = listOf(
                SkipInterval(creditsStart / 1000.0, duration / 1000.0, "movie-credits", "introdb", confidence = 0.9, submissionCount = 3),
            )
            runtime.updatePlaybackSnapshot(snapshot(creditsStart + 30_000L))
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(runtime.postPlayCinematicActive) }

        // The same moment in a film whose credits are not known is still the story: nothing takes over yet.
        compose.runOnIdle {
            runtime.skipIntervals = emptyList()
            runtime.updatePlaybackSnapshot(snapshot(duration - 2 * 60_000L))
        }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(runtime.postPlayCinematicActive) }
    }

    @Test
    fun closingThePanelBringsTheCreditsBackAndRewindingRearmsIt() {
        val runtime = movieRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration, ended = true)) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(runtime.postPlayCinematicActive) }

        compose.runOnIdle { runtime.dismissPostPlayLayer() }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(runtime.postPlayCinematicActive) }

        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration / 2)) }
        compose.waitForIdle()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration, ended = true)) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(runtime.postPlayCinematicActive) }
    }

    @Test
    fun aTitleMarkedNotInterestedLeavesThePicksAtOnce() {
        val runtime = movieRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration, ended = true)) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(runtime.postPlayPicks.any { it.preview.id == "tt2" }) }

        compose.runOnIdle { PreferenceFeedbackRepository.setNotInterested(runtime.args.profileId, "movie", "tt2", true) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(runtime.postPlayPicks.any { it.preview.id == "tt2" })
            assertTrue(runtime.postPlayPicks.any { it.preview.id == "tt3" })
            PreferenceFeedbackRepository.setNotInterested(runtime.args.profileId, "movie", "tt2", false)
        }
    }

    @Test
    fun withTheSettingOffNothingIsOfferedAndTheScreenIsNeverTakenOver() {
        val runtime = movieRuntime()
        compose.runOnIdle { runtime.playerSettingsUiState = runtime.playerSettingsUiState.copy(movieRecommendationsEnabled = false) }
        compose.runOnIdle { runtime.updatePlaybackSnapshot(snapshot(duration, ended = true)) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(runtime.postPlayPicks.isEmpty())
            assertFalse(runtime.postPlayCinematicActive)
        }
    }
}
