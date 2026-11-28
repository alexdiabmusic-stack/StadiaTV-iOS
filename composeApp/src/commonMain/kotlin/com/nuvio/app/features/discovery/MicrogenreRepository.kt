package com.nuvio.app.features.discovery

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A category and the titles that really belong to it. */
internal data class MicrogenreShelf(val def: Microgenre, val items: List<MetaPreview>)

/**
 * The microgenres ([MicrogenreCatalog]) as real lists. Each category is answered by the same pipeline that answers a described
 * search, so it is TMDB's own data, filtered the same way. A category with too few results is not shown (never padded), the ones the
 * profile's taste leans towards come first, and a season lifts the ones that suit it.
 */
internal object MicrogenreRepository {
    private val smart = SmartSearch(TmdbSmartSearchBackend)
    private val lock = Mutex()
    private val cache = HashMap<String, Pair<Long, List<MetaPreview>>>()
    private const val TTL_MS = 6L * 60 * 60 * 1000
    private const val ITEMS = 40

    /** The titles of one category. Kept for a few hours: asking again costs nothing. */
    suspend fun items(def: Microgenre): List<MetaPreview> {
        val now = WatchProgressClock.nowEpochMs()
        lock.withLock { cache[def.id]?.takeIf { now - it.first < TTL_MS }?.let { return it.second } }
        val found = withContext(Dispatchers.Default) {
            runCatching { smart.run(MicrogenreCatalog.search(def), limit = ITEMS).items.mapNotNull { it.preview } }.getOrDefault(emptyList())
        }
        // An empty answer is not kept: it is more likely a missing network than an empty category.
        if (found.isNotEmpty()) lock.withLock { cache[def.id] = now to found }
        return found
    }

    /**
     * The categories to show, best first, with their titles. [limit] asks for only the first few (Home shows two), and
     * [onlyWithTaste] leaves out categories the profile's taste has no lean towards.
     */
    suspend fun visible(tasteGenres: Map<Int, Double>, month: Int, limit: Int? = null, onlyWithTaste: Boolean = false): List<MicrogenreShelf> = coroutineScope {
        val affinity = MicrogenreCatalog.affinities(tasteGenres)
        var defs = MicrogenreCatalog.all
        if (onlyWithTaste) defs = defs.filter { (affinity[it.id] ?: 0.0) > 0.3 }
        // Best guess first, so a limit asks the network about as few categories as it can.
        defs = defs.sortedByDescending { (affinity[it.id] ?: 0.0) + if (month in it.seasonalMonths) 0.25 else 0.0 }
        val candidates = if (limit != null) defs.take(limit * 2) else defs
        val answered = candidates.map { def -> async { MicrogenreShelf(def, items(def)) } }.awaitAll()
        val counts = answered.associate { it.def.id to it.items.size }
        val order = MicrogenreCatalog.visible(counts, affinity, month, candidates.map { it })
            .mapNotNull { def -> answered.firstOrNull { it.def.id == def.id } }
        if (limit != null) order.take(limit) else order
    }
}
