package com.nuvio.app.features.player.skip

import com.nuvio.app.features.playback.SkipTargetKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the player's Skip button does at the end of a film, through the shared protected-scene policy. */
class InternalSkipActionTest {
    private val durationMs = 130 * 60_000L
    private fun sec(min: Int, s: Int = 0) = (min * 60 + s).toDouble()
    private fun ms(min: Int, s: Int = 0) = (min * 60L + s) * 1000L

    private fun credits(startMin: Int, endMin: Int = 130, confidence: Double? = 0.9) =
        SkipInterval(sec(startMin), sec(endMin), "movie-credits", "introdb", confidence = confidence, submissionCount = if (confidence != null) 3 else null)

    private fun scene(type: String, startMin: Int, endMin: Int) =
        SkipInterval(sec(startMin), sec(endMin), type, "introdb", confidence = 0.9, submissionCount = 3)

    @Test fun creditsWithNoSceneSkipToTheEndOfTheCredits() {
        val c = credits(121, 130)
        val action = assertNotNull(c.internalSkipAction(listOf(c), durationMs, ms(121, 10)))
        assertEquals(SkipTargetKind.END_OF_MEDIA, action.kind)
        assertEquals(ms(130), action.targetMs)
    }

    @Test fun aSkipDuringCreditsLandsOnTheMidCreditsSceneNotPastIt() {
        val c = credits(121, 130)
        val bonus = scene("mid-credits", 125, 127)
        val action = assertNotNull(c.internalSkipAction(listOf(c, bonus), durationMs, ms(121, 10)))
        assertEquals(SkipTargetKind.BONUS_SCENE, action.kind)
        assertEquals(ms(125), action.targetMs)
        assertTrue(action.skipsToPostCredits)
    }

    @Test fun aPostCreditsSceneAfterTheCreditsIsTheTargetAndIsLabelledAsSuch() {
        val c = credits(121, 128)
        val post = scene("post-credits", 129, 130)
        val action = assertNotNull(c.internalSkipAction(listOf(c, post), durationMs, ms(122)))
        assertEquals(SkipTargetKind.POST_CREDITS_SCENE, action.kind)
        assertEquals(ms(129), action.targetMs)
    }

    @Test fun theSkipNeverSeeksAcrossAScene_evenWhenTheCreditsMarkerCoversIt() {
        // The credits marker runs through the whole tail, scene included: the skip still stops at the scene.
        val c = credits(121, 130)
        val bonus = scene("mid-credits", 124, 126)
        val action = assertNotNull(c.internalSkipAction(listOf(c, bonus), durationMs, ms(123)))
        assertTrue(action.targetMs <= ms(124))
    }

    @Test fun thereIsNoSkipWhileASceneIsPlaying() {
        val bonus = scene("mid-credits", 125, 127)
        assertNull(bonus.internalSkipAction(listOf(credits(121, 130), bonus), durationMs, ms(126)))
    }

    @Test fun creditsThatResumeAfterASceneSkipOnToTheEnd() {
        val c = credits(121, 130)
        val bonus = scene("mid-credits", 125, 127)
        val action = assertNotNull(c.internalSkipAction(listOf(c, bonus), durationMs, ms(128)))
        assertEquals(SkipTargetKind.END_OF_MEDIA, action.kind)
        assertEquals(ms(130), action.targetMs)
    }

    @Test fun anUnverifiedCreditsMarkerStillGivesTheViewerASkipButton() {
        val c = credits(121, 130, confidence = null)
        val action = c.internalSkipAction(listOf(c), durationMs, ms(122))
        assertNotNull(action)
    }

    @Test fun anIntroSkipsToItsEnd() {
        val intro = SkipInterval(sec(1), sec(2), "intro", "introdb", confidence = 0.9)
        val action = assertNotNull(intro.internalSkipAction(listOf(intro), durationMs, ms(1, 5)))
        assertNull(action.kind)
        assertEquals(ms(2), action.targetMs)
    }
}

class InternalSkipActionInsideSceneTest {
    private val durationMs = 130 * 60_000L
    private fun sec(min: Int) = (min * 60).toDouble()
    private fun ms(min: Int) = min * 60_000L

    @Test fun aCreditsMarkerThatSpansASceneOffersNoSkipWhileTheSceneIsPlaying() {
        val c = SkipInterval(sec(121), sec(130), "movie-credits", "introdb", confidence = 0.9, submissionCount = 3)
        val bonus = SkipInterval(sec(125), sec(127), "mid-credits", "introdb", confidence = 0.9, submissionCount = 3)
        assertNull(c.internalSkipAction(listOf(c, bonus), durationMs, ms(126)))
    }
}
