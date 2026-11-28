package com.nuvio.app.features.personalization

import com.nuvio.app.features.playback.InMemoryPlaybackStateStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PersonalizationWiringTest {
    private fun row(id: String, anchor: Int? = null, relevance: Double = 0.0, manual: Int? = null) =
        HomeRowEntry(id, anchorOrder = anchor, relevance = relevance, available = true, manualIndex = manual)

    private val rows = listOf(
        row("top10", anchor = 0), row("recommended", anchor = 1),
        row("a", relevance = 0.2), row("b", relevance = 0.9), row("c", relevance = 0.5),
    )

    @Test
    fun adaptiveOrderKeepsAnchorsFirstAndRanksTheRestByRelevance() {
        val ids = AdaptiveHomeOrder.orderIds(rows, emptyList(), adaptiveEnabled = true, userCustomizedOrder = false, isScrolling = false)
        assertEquals(listOf("top10", "recommended", "b", "c", "a"), ids)
    }

    @Test
    fun aManualOrderOrAdaptiveBeingOffIsNeverOverridden() {
        val manual = listOf(row("top10", anchor = 0), row("a", manual = 1), row("b", manual = 0), row("c", manual = 2))
        assertEquals(listOf("top10", "b", "a", "c"), AdaptiveHomeOrder.orderIds(manual, emptyList(), true, userCustomizedOrder = true, isScrolling = false))
        assertEquals(listOf("top10", "b", "a", "c"), AdaptiveHomeOrder.orderIds(manual, emptyList(), false, userCustomizedOrder = false, isScrolling = false))
    }

    @Test
    fun nothingMovesWhileTheViewerScrollsAndTheNewOrderComesWhenTheyStop() {
        val seen = AdaptiveHomeOrder.orderIds(rows, emptyList(), true, false, isScrolling = false)
        val changed = rows.map { if (it.id == "a") it.copy(relevance = 1.0) else it }
        assertEquals(seen, AdaptiveHomeOrder.orderIds(changed, seen, true, false, isScrolling = true))
        assertEquals(listOf("top10", "recommended", "a", "b", "c"), AdaptiveHomeOrder.orderIds(changed, seen, true, false, isScrolling = false))
    }

    @Test
    fun aRowThatArrivesWhileScrollingJoinsWithoutMovingTheOthersAndOneThatLeavesIsDropped() {
        val seen = AdaptiveHomeOrder.orderIds(rows, emptyList(), true, false, isScrolling = false)
        val next = rows.filter { it.id != "c" } + row("d", relevance = 0.7)
        val shown = AdaptiveHomeOrder.orderIds(next, seen, true, false, isScrolling = true)
        assertEquals(listOf("top10", "recommended", "b", "a", "d"), shown.filter { it != "d" } + shown.filter { it == "d" })
        assertTrue("c" !in shown && "d" in shown)
    }

    @Test
    fun theHeroIsStableWithinADayAndShownTitlesRankLowerTheNextDay() {
        val h = HeroHistory(InMemoryPlaybackStateStore())
        assertEquals(emptySet(), h.recentlyShown(1, 100))
        h.record(1, 100, listOf("a", "b", "c"))
        // The same day: its own picks are not held against it, so asking again changes nothing.
        assertEquals(emptySet(), h.recentlyShown(1, 100))
        h.record(1, 100, listOf("a", "b", "d"))
        assertEquals(emptySet(), h.recentlyShown(1, 100))
        // The next day, yesterday's picks count as recent.
        assertEquals(setOf("a", "b", "d"), h.recentlyShown(1, 101))
        h.record(1, 101, listOf("x"))
        assertEquals(setOf("a", "b", "d"), h.recentlyShown(1, 101))
        assertEquals(setOf("x", "a", "b", "d"), h.recentlyShown(1, 102))
    }

    @Test
    fun theHeroHistoryIsPerProfileAndBounded() {
        val store = InMemoryPlaybackStateStore()
        val h = HeroHistory(store)
        h.record(1, 1, listOf("one"))
        assertEquals(emptySet(), h.recentlyShown(2, 2))
        assertEquals(setOf("one"), h.recentlyShown(1, 2))
        (2..40).forEach { day -> h.record(1, day.toLong(), listOf("t$day")) }
        assertTrue(h.recentlyShown(1, 41).size <= 24)
    }
}
