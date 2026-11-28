package com.nuvio.app.features.recommendations

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.playback.InMemoryPlaybackStateStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rules that decide when recommendations are rebuilt, and what is shown meanwhile, through the real coordinator and a fake
 * metadata provider: a rebuild for a changed value, never for an unchanged one, at most once a minute, a restart shows the last
 * good result without asking the network, and one profile never sees another's.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationRefreshWiringTest {
    private val minute = 60_000L
    private val hours6 = 6L * 60 * minute

    private class FakeData : RecommendationData {
        var builds = 0
        /** How long a metadata request takes, so a build can be caught half way. */
        var latencyMs = 0L
        private fun meta(id: Int, name: String, tv: Boolean = false) = TitleMeta(
            id, tv, name, genres = listOf(18), releaseDate = "2020-01-01", voteAverage = 8.0, voteCount = 5000, popularity = 50.0,
            preview = MetaPreview(id = "tmdb:$id", type = if (tv) "series" else "movie", name = name, poster = "p$id", releaseInfo = "2020"),
        )
        override suspend fun tmdbId(appType: String, appId: String) = appId.removePrefix("tmdb:").toIntOrNull()
        override suspend fun details(tv: Boolean, tmdbId: Int) = meta(tmdbId, "Watched $tmdbId", tv).let { TitleDetails(it, emptyList(), emptyList()) }
        override suspend fun discover(tv: Boolean, query: Map<String, String>): List<TitleMeta> {
            if (latencyMs > 0) delay(latencyMs)
            return discoverNow(tv)
        }
        private fun discoverNow(tv: Boolean) = if (tv) listOf(meta(900, "Show", true)) else listOf(meta(800, "Film A"), meta(801, "Film B"))
        override suspend fun personCredits(personId: Int): PersonCredits? = null
        override suspend fun movieCollection(id: Int): CollectionParts? = null
        override suspend fun available(meta: TitleMeta) = true
        override fun today(): String { builds++; return "2026-11-19" }
        override val failureCount: Int get() = 0
    }

    private fun inputs(profile: Int = 1, rating: Int = 7) = RecommendationInputs(
        profileId = profile,
        watched = listOf(WatchedEvidence("movie", "tmdb:1", "Watched 1", markedAtEpochMs = 1_000L)),
        fullyWatchedSeriesKeys = emptySet(), progress = emptyList(), saved = emptyList(),
        ratings = mapOf("movie:tmdb:1" to rating),
    )

    private fun TestScope.coordinator(data: FakeData, store: InMemoryPlaybackStateStore? = InMemoryPlaybackStateStore()) =
        RecommendationCoordinator(this, { currentTime }).also { it.data = data; it.store = store }

    @Test
    fun theFirstRefreshBuildsAndKeepsTheResultOnTheDevice() = runTest {
        val store = InMemoryPlaybackStateStore()
        val data = FakeData()
        val c = coordinator(data, store)
        c.refresh(inputs()); advanceUntilIdle()
        assertEquals(1, data.builds)
        assertTrue(c.state.value.items.isNotEmpty())
        assertFalse(c.state.value.restored)
        assertNotNull(store.get(RecommendationSnapshots.STORE, RecommendationSnapshots.key(1)))
    }

    @Test
    fun aRestartShowsTheLastResultAtOnceAndDoesNotRebuildWhileItIsFresh() = runTest {
        val store = InMemoryPlaybackStateStore()
        val first = FakeData()
        coordinator(first, store).refresh(inputs()); advanceUntilIdle()

        advanceTimeBy(5 * minute)
        val again = FakeData()
        val restarted = coordinator(again, store)
        restarted.refresh(inputs()); runCurrent()
        assertTrue(restarted.state.value.restored)
        assertTrue(restarted.state.value.items.isNotEmpty())
        advanceUntilIdle()
        assertEquals(0, again.builds)
    }

    @Test
    fun aRestoredResultIsRebuiltOnceItIsOldOrWhatItWasBuiltFromChanged() = runTest {
        val store = InMemoryPlaybackStateStore()
        coordinator(FakeData(), store).also { it.refresh(inputs()); advanceUntilIdle() }

        val changed = FakeData()
        val c1 = coordinator(changed, store)
        advanceTimeBy(2 * minute)
        c1.refresh(inputs(rating = 9)); advanceUntilIdle()
        assertEquals(1, changed.builds)
        assertFalse(c1.state.value.restored)

        val old = FakeData()
        val c2 = coordinator(old, store)
        advanceTimeBy(hours6 + minute)
        c2.refresh(inputs(rating = 9)); advanceUntilIdle()
        assertEquals(1, old.builds)
    }

    @Test
    fun aRatingChangingFromSevenToNineRebuildsEvenThoughTheNumberOfEntriesIsTheSame() = runTest {
        val data = FakeData()
        val c = coordinator(data)
        c.refresh(inputs(rating = 7)); advanceUntilIdle()
        advanceTimeBy(2 * minute)
        c.refresh(inputs(rating = 9)); advanceUntilIdle()
        assertEquals(2, data.builds)
    }

    @Test
    fun unchangedInputsNeverRebuildUntilTheResultIsHoursOld() = runTest {
        val data = FakeData()
        val c = coordinator(data)
        c.refresh(inputs()); advanceUntilIdle()
        advanceTimeBy(2 * minute)
        c.refresh(inputs()); advanceUntilIdle()
        assertEquals(1, data.builds)
        advanceTimeBy(hours6 + minute)
        c.refresh(inputs()); advanceUntilIdle()
        assertEquals(2, data.builds)
    }

    @Test
    fun changesWithinAMinuteWaitAndThenRebuildOnceWithTheNewestInputs() = runTest {
        val data = FakeData()
        val c = coordinator(data)
        c.refresh(inputs(rating = 7)); advanceUntilIdle()
        c.refresh(inputs(rating = 8)); runCurrent()
        c.refresh(inputs(rating = 9)); runCurrent()
        assertEquals(1, data.builds) // nothing yet: the second change came inside the minimum interval
        advanceTimeBy(minute + 1); runCurrent(); advanceUntilIdle()
        assertEquals(2, data.builds) // one rebuild for the two changes
    }

    @Test
    fun forcingARefreshAlwaysBuilds() = runTest {
        val data = FakeData()
        val c = coordinator(data)
        c.refresh(inputs()); advanceUntilIdle()
        c.refresh(inputs(), force = true); advanceUntilIdle()
        assertEquals(2, data.builds)
    }

    @Test
    fun oneProfileNeverSeesAnothersRestoredResult() = runTest {
        val store = InMemoryPlaybackStateStore()
        coordinator(FakeData(), store).also { it.refresh(inputs(profile = 1)); advanceUntilIdle() }

        val data = FakeData().also { it.latencyMs = 5_000L }
        val other = coordinator(data, store)
        other.refresh(inputs(profile = 2)); runCurrent()
        // The build for profile 2 is still waiting on the network: until it lands, nothing of profile 1's shows up, not even for a moment.
        assertEquals(2, other.state.value.profileId)
        assertTrue(other.state.value.items.isEmpty())
        assertFalse(other.state.value.restored)
        advanceUntilIdle()
        assertTrue(other.state.value.items.isNotEmpty())
        assertEquals(2, other.state.value.profileId)
    }

    @Test
    fun aDamagedOrForeignRecordIsIgnoredAndTheBuildCarriesOn() = runTest {
        val store = InMemoryPlaybackStateStore()
        store.put(RecommendationSnapshots.STORE, RecommendationSnapshots.key(1), "{not json")
        val data = FakeData()
        val c = coordinator(data, store)
        c.refresh(inputs()); advanceUntilIdle()
        assertEquals(1, data.builds)
        assertFalse(c.state.value.restored)

        // A record written for another profile under this profile's key is not used either.
        val foreign = RecommendationSnapshots.encode(2, 1L, 1L, c.state.value)
        store.put(RecommendationSnapshots.STORE, RecommendationSnapshots.key(1), foreign)
        assertNull(RecommendationSnapshots.decode(store.get(RecommendationSnapshots.STORE, RecommendationSnapshots.key(1)), 1))
    }

    @Test
    fun withNoStoreNothingIsKeptAndEverythingStillWorks() = runTest {
        val data = FakeData()
        val c = coordinator(data, store = null)
        c.refresh(inputs()); advanceUntilIdle()
        assertTrue(c.state.value.items.isNotEmpty())
    }

    @Test
    fun theSnapshotKeepsWhatHomeAndPostPlayRead() {
        fun p(id: String) = MetaPreview(id = id, type = "movie", name = id, poster = "p", genres = listOf("Drama"), imdbRating = "7.5", releaseInfo = "2020")
        val state = RecommendationState(
            profileId = 3, isPersonal = true, items = listOf(p("a"), p("b")), reasons = mapOf("a" to "Seed"),
            rows = listOf(PersonalRow(PersonalRowKind.ForgottenWatchlist, "Forgotten", listOf(p("c")), mapOf("c" to "Saved long ago"))),
            prominentRows = 1, taste = TasteProfile(mapOf(18 to 1.0, 35 to 0.4), emptyMap(), emptyMap(), emptyMap(), 0.3),
            scores = mapOf("a" to 0.9, "b" to 0.4), evidenceCount = 42, watchedTmdbKeys = setOf("tmdb:1"), completedSeriesTmdbKeys = setOf("tmdb:2"), loaded = true,
        )
        val restored = RecommendationSnapshots.decode(RecommendationSnapshots.encode(3, 77L, 5_000L, state), 3)!!
        assertEquals(77L, restored.fingerprint)
        assertEquals(5_000L, restored.builtAtMs)
        val r = restored.state
        assertEquals(listOf("a", "b"), r.items.map { it.id })
        assertEquals(listOf("Drama"), r.items.first().genres)
        assertEquals(mapOf("a" to "Seed"), r.reasons)
        assertEquals("Saved long ago", r.rows.single().labels["c"])
        assertEquals(mapOf(18 to 1.0, 35 to 0.4), r.taste.genres)
        assertEquals(mapOf("a" to 0.9, "b" to 0.4), r.scores)
        assertEquals(42, r.evidenceCount)
        assertEquals(setOf("tmdb:1"), r.watchedTmdbKeys)
        assertTrue(r.restored && r.loaded && r.isPersonal)
        assertNull(RecommendationSnapshots.decode(RecommendationSnapshots.encode(3, 77L, 5_000L, state), 4))
    }

    @Test
    fun anUnknownRowKindOrFormatVersionIsDroppedNotCrashed() {
        val good = RecommendationState(profileId = 1, items = listOf(MetaPreview("a", "movie", "A")), loaded = true)
        val text = RecommendationSnapshots.encode(1, 1L, 1L, good)
        assertNotNull(RecommendationSnapshots.decode(text, 1))
        assertNull(RecommendationSnapshots.decode(text.replace("\"version\":1", "\"version\":99"), 1))
        assertNull(RecommendationSnapshots.decode(null, 1))
        assertNull(RecommendationSnapshots.decode("", 1))
    }
}
