package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.skip.MoviePostPlayPanel
import com.nuvio.app.features.playback.PostPlayPick
import com.nuvio.app.features.playback.PostPlayReason
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Post-Play panel that fills the screen around the shrunken video once a film's credits begin. Every control on it has to do
 * something: this drives it the way a viewer would and checks what each one asks the player to do.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w874dp-h402dp-land")
class MoviePostPlayPanelTest {
    @get:Rule
    val compose = createComposeRule()

    private fun preview(id: String, name: String) = MetaPreview(
        id = id, type = "movie", name = name, releaseInfo = "2025", genres = listOf("Crime"),
        description = "$name description", banner = "https://img.invalid/$id.jpg",
    )

    private val sequel = PostPlayPick(preview("tt2", "Heat 2"), 1.5, PostPlayReason.SEQUEL, "Heat")
    private val other = PostPlayPick(preview("tt3", "Collateral"), 0.9, PostPlayReason.SIMILAR, "Heat")

    private val played = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val hidden = mutableListOf<String>()
    private var dismissals = 0
    private var trailers = 0
    private val picks = mutableStateOf(listOf(sequel, other))

    private fun show() {
        compose.setContent {
            NuvioTheme {
                MoviePostPlayPanel(
                    picks = picks.value,
                    onPlay = { played += it.id },
                    onOpenDetails = { opened += it.id },
                    onNotInterested = { hidden += it.id },
                    onDismiss = { dismissals++ },
                    onTrailerStarted = { trailers++ },
                )
            }
        }
    }

    @Test
    fun theFirstPickIsFeaturedWithWhyItWasChosen() {
        show()
        compose.onNodeWithText("Sequel to Heat").assertIsDisplayed()
        // The title is shown large, and once more as its own thumbnail in the strip of what else there is.
        compose.onAllNodesWithText("Heat 2").assertCountEquals(2)
        compose.onNodeWithText("Heat 2 description").assertIsDisplayed()
    }

    @Test
    fun playStartsTheFeaturedTitle() {
        show()
        compose.onNodeWithText("Play").performClick()
        compose.runOnIdle { assertEquals(listOf("tt2"), played) }
    }

    @Test
    fun choosingAnotherTitleFromTheStripFeaturesIt() {
        show()
        compose.onNodeWithContentDescription("Show Collateral").performClick()
        compose.onNodeWithText("Similar to Heat").assertIsDisplayed()
        compose.onNodeWithText("Play").performClick()
        compose.runOnIdle { assertEquals(listOf("tt3"), played) }
    }

    @Test
    fun theMenuOpensTheTitlesPageOrHidesItForGood() {
        show()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Details").performClick()
        compose.runOnIdle { assertEquals(listOf("tt2"), opened) }

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Not interested").performClick()
        compose.runOnIdle { assertEquals(listOf("tt2"), hidden) }
    }

    @Test
    fun theCloseButtonAndTheSmallVideoBothBringTheCreditsBack() {
        show()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithContentDescription("Back to the credits").performClick()
        compose.runOnIdle { assertEquals(2, dismissals) }
    }

    @Test
    fun noTrailerButtonIsOfferedForATitleWithoutOne() {
        show()
        // Nothing is known about a trailer for this title, so no button promises one.
        compose.runOnIdle { assertTrue(compose.onAllNodesWithText("Trailer").fetchSemanticsNodes().isEmpty()) }
        assertEquals(0, trailers)
    }

    @Test
    fun aTitleRemovedFromThePicksLeavesTheNextOneFeatured() {
        show()
        compose.runOnIdle { picks.value = listOf(other) }
        compose.onNodeWithText("Similar to Heat").assertIsDisplayed()
    }
}
