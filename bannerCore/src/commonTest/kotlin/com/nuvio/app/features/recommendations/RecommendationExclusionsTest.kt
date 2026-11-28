package com.nuvio.app.features.recommendations

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RecommendationExclusionsTest {
    private fun movie(id: String) = MetaPreview(id = id, type = "movie", name = id)
    private fun series(id: String) = MetaPreview(id = id, type = "series", name = id)

    private val state = RecommendationState(
        profileId = 1,
        items = listOf(movie("tt1"), movie("tt2"), series("tt3")),
        reasons = mapOf("tt1" to "Heat", "tt2" to "Heat", "tt3" to "Lost"),
        rows = listOf(
            PersonalRow(PersonalRowKind.entries.first(), "Because", listOf(movie("tt1"), movie("tt4")), labels = mapOf("tt1" to "a", "tt4" to "b")),
            PersonalRow(PersonalRowKind.entries.first(), "Only one", listOf(movie("tt2"))),
        ),
        prominentRows = 2,
    )

    @Test fun aNotInterestedTitleDisappearsFromEveryListAtOnce() {
        val out = state.excluding(setOf(feedbackKey("movie", "tt1"), feedbackKey("movie", "tt2")))
        assertEquals(listOf("tt3"), out.items.map { it.id })
        assertEquals(listOf("tt4"), out.rows.single().items.map { it.id })
        assertEquals(mapOf("tt4" to "b"), out.rows.single().labels)
        assertEquals(setOf("tt3"), out.reasons.keys)
        assertEquals(1, out.prominentRows)
    }

    @Test fun theSameIdOfAnotherTypeIsNotHidden() {
        val out = state.excluding(setOf(feedbackKey("series", "tt1")))
        assertEquals(3, out.items.size)
    }

    @Test fun noExclusionsLeavesTheStateAsItWas() {
        assertSame(state, state.excluding(emptySet()))
    }

    @Test fun aRowThatEndsUpEmptyIsDropped() {
        val out = state.excluding(setOf(feedbackKey("movie", "tt2")))
        assertTrue(out.rows.none { it.title == "Only one" })
    }

    @Test
    fun anotherProfilesResultIsNothingForThisProfile() {
        val a = com.nuvio.app.features.home.MetaPreview("a", "movie", "A")
        val theirs = RecommendationState(profileId = 1, isPersonal = true, items = listOf(a), reasons = mapOf("a" to "Seed"), loaded = true)
        val mine = theirs.forProfile(2)
        kotlin.test.assertEquals(2, mine.profileId)
        kotlin.test.assertTrue(mine.items.isEmpty() && mine.reasons.isEmpty() && mine.taste.isEmpty && !mine.isPersonal)
        // Its own profile, and a state not yet assigned to any profile, are unchanged.
        kotlin.test.assertEquals(theirs, theirs.forProfile(1))
        val unassigned = RecommendationState()
        kotlin.test.assertEquals(unassigned, unassigned.forProfile(5))
    }
}
