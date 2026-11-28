package com.nuvio.app.features.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostPlayWindowTest {
    @Test fun aWidePlayerPutsASixteenByNineWindowAtTheTopLeft() {
        val r = PostPlayWindow.rect(874, 402, marginPx = 16)
        assertEquals(16, r.left); assertEquals(16, r.top)
        assertEquals((874 * 0.34f).toInt(), r.width)
        assertEquals((r.width * 9f / 16f).toInt(), r.height)
        // Leaves room under the window for the strip of other titles.
        assertTrue(402 - r.bottom > 150)
    }

    @Test fun aTallPlayerPutsTheWindowAcrossTheTop() {
        val r = PostPlayWindow.rect(402, 874, marginPx = 16)
        assertEquals(402 - 32, r.width)
        assertEquals(16, r.left); assertEquals(16, r.top)
        assertTrue(874 - r.bottom > 400)
    }

    @Test fun theStartOfTheAnimationIsTheWholePlayerAndTheEndIsTheWindow() {
        val w = PostPlayWindow.rect(874, 402, 16)
        assertEquals(PostPlayRect(0, 0, 874, 402), PostPlayWindow.lerp(874, 402, w, 0f))
        assertEquals(w, PostPlayWindow.lerp(874, 402, w, 1f))
        val mid = PostPlayWindow.lerp(874, 402, w, 0.5f)
        assertTrue(mid.width in w.width..874 && mid.height in w.height..402)
    }

    @Test fun aPlayerThatHasNotBeenMeasuredYetGivesAnEmptyButSafeRectangle() {
        assertEquals(PostPlayRect(0, 0, 0, 0), PostPlayWindow.rect(0, 0, 16))
    }
}
