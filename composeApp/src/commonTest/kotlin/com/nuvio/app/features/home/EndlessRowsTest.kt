package com.nuvio.app.features.home

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A row that keeps loading as it is scrolled: the extra pages obey the first page's rules, and a row only ends when its source does. */
class EndlessRowsTest {
    private fun p(id: String) = MetaPreview(id = id, type = "movie", name = id)

    private fun rows(scope: kotlinx.coroutines.CoroutineScope, vararg pages: List<MetaPreview>): EndlessRows {
        val queue = ArrayDeque(pages.toList())
        return EndlessRows(scope, loader = { _, _, _ -> queue.removeFirstOrNull().orEmpty() })
    }

    @Test
    fun extraPagesNeverRepeatHiddenWatchedOrAlreadyShownTitles() = runTest {
        val base = listOf(p("0"))
        val row = rows(this, listOf(p("a"), p("hidden"), p("watched"), p("shown"), p("0"), p("a")))
        val added = row.loadOnce(
            "row", base, shownIds = setOf("shown"), excluded = setOf("hidden"), eligible = { it.id != "watched" },
        )
        assertTrue(added)
        assertEquals(listOf("0", "a"), row.items("row", base).map { it.id })
    }

    @Test
    fun aPageWithNothingForThisViewerDoesNotEndTheRow() = runTest {
        val base = listOf(p("0"))
        val row = rows(this, listOf(p("watched")), listOf(p("good")), emptyList())
        val eligible: (MetaPreview) -> Boolean = { it.id != "watched" }
        assertFalse(row.loadOnce("row", base, emptySet(), eligible = eligible))
        assertFalse(row.isExhausted("row"))
        assertTrue(row.loadOnce("row", base, emptySet(), eligible = eligible))
        assertEquals(listOf("0", "good"), row.items("row", base).map { it.id })
    }

    @Test
    fun aRowEndsOnlyWhenItsSourceHasNothingMore() = runTest {
        val base = listOf(p("0"))
        val row = rows(this, emptyList())
        assertFalse(row.loadOnce("row", base, emptySet()))
        assertTrue(row.isExhausted("row"))
        assertEquals(listOf("0"), row.items("row", base).map { it.id })
    }

    @Test
    fun aPageIsCappedSoOneScrollNeverFloodsARow() = runTest {
        val row = rows(this, (1..50).map { p("n$it") })
        row.loadOnce("row", emptyList(), emptySet())
        assertEquals(16, row.items("row", emptyList()).size)
    }
}
