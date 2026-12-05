package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeTrendingSnapshotTest {
    private fun preview(id: String, desc: String? = "d") = MetaPreview(
        id = id, type = "movie", name = "Title $id", poster = "/p$id.jpg", banner = "/b$id.jpg", description = desc, releaseInfo = "2025",
        rawReleaseDate = "2025-01-02", imdbRating = "7.4", genres = listOf("Drama", "Crime", "A", "B", "C"),
    )

    private val state = HomeTrendingState(
        comingSoon = listOf(preview("c1")),
        top10 = (1..10).map { preview("t$it") },
        rows = listOf(CuratedRow("new-digital", "New on Digital", (1..14).map { preview("r$it", "x".repeat(500)) })),
        loadedOnce = false,
    )

    @Test
    fun theSavedListsComeBackAsTheyWereSaved() {
        val (at, restored) = HomeTrendingSnapshot.decode(HomeTrendingSnapshot.encode(123_456L, state))!!
        assertEquals(123_456L, at)
        assertEquals(state.top10.map { it.id }, restored.top10.map { it.id })
        assertEquals(state.comingSoon.map { it.name }, restored.comingSoon.map { it.name })
        assertEquals("New on Digital", restored.rows.single().title)
        assertEquals(14, restored.rows.single().items.size)
        assertEquals("/pt1.jpg", restored.top10.first().poster)
        // A restored copy counts as loaded, so Home shows no placeholders for it.
        assertTrue(restored.loadedOnce)
    }

    @Test
    fun descriptionsAreShortenedSoTheSavedCopyStaysSmall() {
        val restored = HomeTrendingSnapshot.decode(HomeTrendingSnapshot.encode(1L, state))!!.second
        assertEquals(200, restored.rows.single().items.first().description!!.length)
    }

    @Test
    fun nothingUsableIsNull() {
        assertNull(HomeTrendingSnapshot.decode(null))
        assertNull(HomeTrendingSnapshot.decode(""))
        assertNull(HomeTrendingSnapshot.decode("{not json"))
        // A saved copy without a Top 10 is not worth showing.
        assertNull(HomeTrendingSnapshot.decode(HomeTrendingSnapshot.encode(1L, state.copy(top10 = emptyList()))))
    }
}
