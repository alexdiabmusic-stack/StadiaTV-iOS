package com.nuvio.app.features.providerhub

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.recommendations.ViewingEvidence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** One row on a hub page: what it is, what it shows so far, and its own scroll position. */
internal class HubRowUi(
    val def: HubRowDef,
    title: String,
    subtitle: String?,
    items: List<MetaPreview>,
    /** Null for a row restored from the saved copy; it is replaced by a live row once the page has loaded. */
    val cursor: ProviderHubEngine.RowCursor?,
    exhausted: Boolean,
) {
    var title by mutableStateOf(title)
    var subtitle by mutableStateOf(subtitle)
    var items by mutableStateOf(items)
    var exhausted by mutableStateOf(exhausted)
    var loadingMore by mutableStateOf(false)
    val listState = LazyListState()
}

/** A title the profile has started or saved, with how far it got (for the progress bar). */
internal data class HubPersonalItem(val preview: MetaPreview, val progress: Float?)

/** Everything a hub page knows. It outlives the screen, so opening a title and coming back lands in the same place. */
internal class HubPageState(val provider: StreamingProvider, val page: HubPage) {
    /** Set at the first touch on the page; until then it is kept at its top while the hero and personal rows arrive. */
    var userScrolled = false
    var ctx by mutableStateOf<HubContext?>(null)
    var heroes by mutableStateOf<List<HubHeroItem>>(emptyList())
    var rows by mutableStateOf<List<HubRowUi>>(emptyList())
    var continueWatching by mutableStateOf<List<HubPersonalItem>>(emptyList())
    var myList by mutableStateOf<List<MetaPreview>>(emptyList())
    var myListLoaded by mutableStateOf(false)
    var brandLogos by mutableStateOf<Map<String, String>>(emptyMap())
    var wordmark by mutableStateOf<String?>(null)
    var fromSnapshot by mutableStateOf(false)
    var loadingRows by mutableStateOf(false)
    var finished by mutableStateOf(false)
    /** Goes up each time the page's opening work ends, so a page waiting at its end asks for the next rows again. */
    var settled by mutableStateOf(0)
    var failed by mutableStateOf(false)
    val listState = LazyListState()
    val heroPage = mutableStateOf(0)

    internal var plan: List<HubRowDef> = emptyList()
    internal var next = 0
    internal val front = HashSet<String>()
    internal var job: Job? = null
    internal var profileKey: String? = null
    internal var openedRegion: String? = null
}

internal object HubPageStore {
    private const val MAX = 14
    private val states = LinkedHashMap<String, HubPageState>()

    fun of(provider: StreamingProvider, page: HubPage): HubPageState {
        val key = provider.id.key + "|" + page.key
        val state = states.remove(key) ?: HubPageState(provider, page)
        states[key] = state
        while (states.size > MAX) states.remove(states.keys.first())
        return state
    }

    /** After a region change every page of the service starts over. */
    fun forget(provider: StreamingProvider) {
        states.keys.filter { it.startsWith(provider.id.key + "|") }.forEach { states.remove(it) }
    }
}

/**
 * The profile as the hubs see it: what it has watched, started and saved, as TMDB refs ("movie:603", "tv:1396"). Built from the
 * recommendation engine's resolved history (which has already turned IMDb and add-on ids into TMDB ids), plus the library's own
 * TMDB items for a profile whose history has not been built yet.
 */
internal class HubProfile(rec: RecommendationState) : HubProfileSource {
    private val history: List<ViewingEvidence> = rec.homeSignals?.history.orEmpty().map { it.first }
    private fun ViewingEvidence.ref() = (if (tv) "tv:" else "movie:") + tmdbId
    private val watched: Set<String> = history.filter { it.finishedMovie || it.seriesCompleted }.mapTo(HashSet()) { it.ref() }
    private val genres: List<String> = rec.taste.genres.entries.sortedByDescending { it.value }.mapNotNull { ExploreTmdb.GENRE_NAMES[it.key] }

    val key: String = "${rec.profileId}:${rec.homeSignals?.builtAtMs ?: 0}:${history.size}"

    /** Started and not finished, most recent first, with the furthest progress when known. */
    val inProgress: List<Pair<String, Float?>> = history
        .filter { !it.finishedMovie && !it.seriesCompleted && ((it.inProgressFraction ?: 0f) > 0.01f || it.episodesWatched > 0) }
        .sortedByDescending { it.lastActivityEpochMs }
        .map { it.ref() to it.inProgressFraction }

    /** Saved, most recently saved first. */
    val saved: List<String> = run {
        val fromHistory = history.filter { it.saved }.sortedByDescending { it.savedAtEpochMs ?: it.lastActivityEpochMs }.map { it.ref() }
        val fromLibrary = LibraryRepository.uiState.value.items.mapNotNull { item ->
            ExploreTmdb.tmdbId(item.id)?.let { id -> (if (item.type == "series" || item.type == "tv") "tv:" else "movie:") + id }
        }
        (fromHistory + fromLibrary).distinct()
    }

    override fun recentlyWatched(): List<String> = history.filter { it.started }.sortedByDescending { it.lastActivityEpochMs }.map { it.ref() }
    override fun favouriteGenres(): List<String> = genres
    override fun isWatched(ref: String): Boolean = ref in watched
}

/** Loads hub pages: the saved copy at once, then the live rows a few at a time as the page is scrolled. */
internal object HubLoader {
    private const val FIRST_BATCH = 8
    private const val BATCH = 6
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun heroCount(provider: StreamingProvider): Int = when (provider.hero) {
        HubHeroStyle.PortraitCard -> if (provider.id == StreamingProviderId.Netflix) 1 else 5
        else -> 6
    }

    /** Opens [state]'s page, or does nothing when it is already open (or opening) for this profile and region. */
    fun open(state: HubPageState, profile: HubProfile) {
        val region = ProviderHubEngine.region(state.provider)
        val fresh = state.profileKey == profile.key && state.openedRegion == region
        if (fresh && (state.job?.isActive == true || (state.rows.isNotEmpty() && !state.fromSnapshot) || state.failed)) return
        state.job?.cancel()
        state.profileKey = profile.key
        state.openedRegion = region
        state.failed = false
        state.finished = false
        state.job = scope.launch {
            val ctx = ProviderHubEngine.open(state.provider)
            state.ctx = ctx
            if (!ctx.available) {
                state.failed = true
                state.finished = true
                return@launch
            }
            val month = ProviderHubEngine.month()
            val seed = ProviderHubEngine.daySeed(state.provider)
            state.plan = StreamingProviders.plan(state.provider, state.page, month, seed)
            state.next = 0
            state.front.clear()

            // The last good copy, so the page is full at once. It is swapped for the live rows as a whole, never row by row.
            if (state.rows.isEmpty()) {
                val snap = ProviderHubEngine.loadSnapshot(ctx, state.page)
                if (snap.isNotEmpty()) {
                    state.rows = state.plan.mapNotNull { def ->
                        snap[def.id]?.let { (title, subtitle, items) -> HubRowUi(def, title, subtitle, items, null, exhausted = true) }
                    }
                    state.fromSnapshot = state.rows.isNotEmpty()
                }
            }

            // With nothing on screen, rows appear one by one as they arrive (in plan order). Rows already on screen (the saved
            // copy, or an earlier region's) stay until the first batch is ready, then are swapped as a whole.
            val live = state.rows.isEmpty()
            coroutineScope {
                // The hero goes first: it is the top of the page and needs only a few requests.
                val heroes = async {
                    runCatching { ProviderHubEngine.heroes(ctx, state.page, profile, heroCount(state.provider), seed) }.getOrDefault(emptyList())
                        .also { if (it.isNotEmpty()) state.heroes = it }
                }
                val first = loadBatch(state, ctx, profile, FIRST_BATCH, minimumShown = 5, live = live)
                if (!live) state.rows = first
                state.fromSnapshot = false
                state.finished = state.next >= state.plan.size
                heroes.await()
                if (first.isEmpty() && state.heroes.isEmpty()) state.failed = true
                ProviderHubEngine.saveSnapshot(ctx, state.page, first.map { HubRowResult(it.def, it.title, it.subtitle, it.items, it.exhausted) })
                // Continue Watching / My List (many availability checks) and brand logos wait until the rows are up.
                launch { loadLogos(state) }
                try {
                    loadPersonal(state, ctx, profile)
                } finally {
                    state.settled++
                }
            }
        }
    }

    /** The next rows of the plan, appended, when the page is scrolled near its end. */
    fun more(state: HubPageState, profile: HubProfile) {
        val ctx = state.ctx ?: return
        if (state.loadingRows || state.fromSnapshot || state.finished || state.job?.isActive == true) return
        state.loadingRows = true
        state.job = scope.launch {
            try {
                loadBatch(state, ctx, profile, BATCH, minimumShown = 3, live = true)
                state.finished = state.next >= state.plan.size
            } finally {
                state.loadingRows = false
            }
        }
    }

    /** More titles for one row, when it is scrolled near its end. */
    fun moreTitles(row: HubRowUi) {
        val cursor = row.cursor ?: return
        if (row.exhausted || row.loadingMore) return
        row.loadingMore = true
        scope.launch {
            try {
                val have = row.items.mapTo(HashSet()) { it.type + ":" + it.id }
                val added = runCatching { cursor.more(24) }.getOrDefault(emptyList()).filter { (it.type + ":" + it.id) !in have }
                row.items = row.items + added
                row.exhausted = cursor.exhausted || added.isEmpty()
            } finally {
                row.loadingMore = false
            }
        }
    }

    /**
     * Loads plan rows until [minimumShown] have enough titles to show (or the plan ends). The rows of a group load together;
     * each is accepted as soon as every row before it is done, so the order is the plan's. With [live], each accepted row is
     * appended to the page at once.
     */
    private suspend fun loadBatch(state: HubPageState, ctx: HubContext, profile: HubProfile, size: Int, minimumShown: Int, live: Boolean): List<HubRowUi> {
        val out = ArrayList<HubRowUi>()
        while (out.size < minimumShown && state.next < state.plan.size) {
            val defs = state.plan.subList(state.next, minOf(state.plan.size, state.next + size)).toList()
            state.next += defs.size
            val done = BooleanArray(defs.size)
            val results = arrayOfNulls<Pair<HubRowResult, ProviderHubEngine.RowCursor>>(defs.size)
            var accepted = 0
            // Everything runs on the main dispatcher, so the slots need no lock.
            coroutineScope {
                defs.forEachIndexed { i, def ->
                    launch {
                        results[i] = runCatching { ProviderHubEngine.loadRow(ctx, def, profile) }.getOrNull()
                        done[i] = true
                        while (accepted < defs.size && done[accepted]) {
                            val row = accept(state, results[accepted])
                            accepted++
                            if (row != null) {
                                out += row
                                if (live) state.rows = state.rows + row
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun accept(state: HubPageState, loaded: Pair<HubRowResult, ProviderHubEngine.RowCursor>?): HubRowUi? {
        val (result, cursor) = loaded ?: return null
        if (result.items.size < result.def.minItems) return null
        // A title already near the front of an earlier row moves back here, so the top of the page stays varied.
        val items = HubDiversity.spread(result.def, result.items, state.front)
        state.front += HubDiversity.front(items)
        return HubRowUi(result.def, result.title, result.subtitle, items, cursor, result.exhausted)
    }

    private suspend fun loadPersonal(state: HubPageState, ctx: HubContext, profile: HubProfile) {
        val progress = profile.inProgress.take(30)
        val carried = runCatching { ProviderHubEngine.carriedAll(ctx, progress.map { it.first }) }.getOrDefault(emptyList())
        val byRef = progress.toMap()
        state.continueWatching = carried.map { HubPersonalItem(it, byRef[ProviderHubEngine.ref(it)]) }
        state.myList = runCatching { ProviderHubEngine.carriedAll(ctx, profile.saved.take(80)) }.getOrDefault(emptyList())
        state.myListLoaded = true
    }

    private suspend fun loadLogos(state: HubPageState) {
        val p = state.provider
        state.wordmark = p.originalNetworks.firstOrNull()?.let { id ->
            runCatching { ProviderHubEngine.brandLogo(HubBrand("wordmark", p.name, logoNetwork = id, tint = 0)) }.getOrNull()
        }
        val logos = coroutineScope {
            p.brands.map { b -> async { b.id to runCatching { ProviderHubEngine.brandLogo(b) }.getOrNull() } }.awaitAll()
        }
        state.brandLogos = logos.mapNotNull { (id, url) -> url?.let { id to it } }.toMap()
    }
}
