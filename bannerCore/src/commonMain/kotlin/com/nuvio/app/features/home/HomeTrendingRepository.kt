package com.nuvio.app.features.home
import com.nuvio.app.features.tmdb.TmdbRuntime
import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.CoreKeyValue

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.tmdb.buildTmdbUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The last curated lists, kept on the device so Home opens with them already in place and refreshes them quietly
 * (instead of showing grey placeholders until about four hundred TMDB lookups have finished). Only what a poster card
 * needs is stored, with the description shortened, so the blob stays small.
 */
internal object HomeTrendingSnapshot {
    @Serializable
    private data class Item(
        val id: String, val type: String, val name: String, val poster: String? = null, val banner: String? = null,
        val logo: String? = null, val description: String? = null, val releaseInfo: String? = null, val rawReleaseDate: String? = null,
        val popularity: Double? = null, val voteCount: Int? = null, val imdbRating: String? = null, val genres: List<String> = emptyList(),
        val rawPosterUrl: String? = null, val landscapePoster: String? = null, val rawLandscapePosterUrl: String? = null,
        val language: String? = null, val ageRating: String? = null,
    )

    @Serializable private data class Row(val key: String, val title: String, val items: List<Item>)

    @Serializable
    private data class Blob(val savedAtMs: Long, val top10: List<Item>, val comingSoon: List<Item>, val rows: List<Row>)

    private val json = Json { ignoreUnknownKeys = true }

    private fun MetaPreview.toItem() = Item(
        id, type, name, poster, banner, logo, description?.take(200), releaseInfo, rawReleaseDate, popularity, voteCount, imdbRating,
        genres.take(4), rawPosterUrl, landscapePoster, rawLandscapePosterUrl, language, ageRating,
    )

    private fun Item.toPreview() = MetaPreview(
        id = id, type = type, name = name, poster = poster, banner = banner, logo = logo, description = description, releaseInfo = releaseInfo,
        rawReleaseDate = rawReleaseDate, popularity = popularity, voteCount = voteCount, imdbRating = imdbRating, genres = genres,
        rawPosterUrl = rawPosterUrl, landscapePoster = landscapePoster, rawLandscapePosterUrl = rawLandscapePosterUrl, language = language, ageRating = ageRating,
    )

    fun encode(savedAtMs: Long, state: HomeTrendingState): String = json.encodeToString(
        Blob.serializer(),
        Blob(savedAtMs, state.top10.map { it.toItem() }, state.comingSoon.map { it.toItem() }, state.rows.map { r -> Row(r.key, r.title, r.items.map { it.toItem() }) }),
    )

    /** The saved time and the lists, or null when there is nothing usable (never throws). */
    fun decode(text: String?): Pair<Long, HomeTrendingState>? {
        if (text.isNullOrBlank()) return null
        val blob = runCatching { json.decodeFromString(Blob.serializer(), text) }.getOrNull() ?: return null
        if (blob.top10.isEmpty()) return null
        return blob.savedAtMs to HomeTrendingState(
            comingSoon = blob.comingSoon.map { it.toPreview() },
            top10 = blob.top10.map { it.toPreview() },
            rows = blob.rows.map { r -> CuratedRow(r.key, r.title, r.items.map { it.toPreview() }) },
            loadedOnce = true,
        )
    }
}

/** One curated row: a title and what is in it. */
data class CuratedRow(val key: String, val title: String, val items: List<MetaPreview>)

data class HomeTrendingState(
    /** Films whose digital release is still ahead, soonest first. */
    val comingSoon: List<MetaPreview> = emptyList(),
    /**
     * Top 10 Today: films and series in one ranking. The order is TMDB's daily trending chart for all media
     * ("trending/all/day"), which scores films and series on the same activity measure, so the two are directly
     * comparable; nothing is interleaved or mixed from separate lists. Titles that can't be watched at home and talk
     * or news shows are skipped, so a rank here is the title's place among what can be watched, not an official
     * viewing figure.
     */
    val top10: List<MetaPreview> = emptyList(),
    /** The rest of Home's curated lists, in the order they are shown. */
    val rows: List<CuratedRow> = emptyList(),
    /** True once the first load has finished, whether or not it found anything. */
    val loadedOnce: Boolean = false,
)

/**
 * Home's own lists, the same for every user and built from TMDB rather than from whichever catalog addons a
 * person has installed. Everything in them can be watched at home today (see [DigitalAvailability]); the one
 * exception, Coming to Digital, is by definition what is about to be.
 *
 * The order follows how Netflix paces a page: the Top 10 first, then new and trending titles, with movies and
 * series taking turns so neither runs on, then themed rows ("Feel-Good Comedies", "Binge-Worthy Series") that
 * each have a mood rather than a catalog name, and the broad popular and top-rated lists last. Personal
 * "Because you watched" rows are slotted in between by the Home screen. A title appears in only one row.
 */
object HomeTrendingRepository {
    private const val MAX_AGE_MS = 3L * 60 * 60 * 1000
    private const val EMPTY_RETRY_MS = 60L * 1000
    private val TALK_AND_NEWS = setOf(10767, 10763)
    private const val MIN_ROW = 14
    private const val MIN_ROW_SHOWN = 10
    /** TMDB lists come 20 to a page; a page is rarely enough once titles that can't be watched yet are dropped. */
    private const val PAGES = 3

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val permits = Semaphore(10)
    private val _state = MutableStateFlow(HomeTrendingState())
    val state: StateFlow<HomeTrendingState> = _state.asStateFlow()
    private var loadedAtMs = 0L
    private var job: Job? = null
    private var restoreTried = false
    /** The lists on screen came from the saved copy: the refresh replaces them in one go instead of rebuilding them row by row. */
    private var shownFromSnapshot = false
    private const val SNAPSHOT_STORE = "home_trending"
    private const val SNAPSHOT_KEY = "snapshot_v1"
    private const val SNAPSHOT_MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000
    /** However long the lookups take, the grey placeholders go after this: rows that are ready are shown, the rest join as they land. */
    private const val PLACEHOLDER_MAX_MS = 5_000L
    /** After the first batch of rows (the ones on or just below the first screen) the rest follow at an easy pace. */
    private const val STAGE_GAP_MS = 900L
    /** How many rows, from the top, get their next titles fetched quietly in advance so a swipe finds them ready. */
    private const val WARM_ROWS = 6
    private const val WARM_START_MS = 2_500L
    private const val WARM_GAP_MS = 600L
    private var warmJob: Job? = null
    private val prefetchLock = Mutex()
    private val prefetched = HashMap<String, List<MetaPreview>>()

    private fun restoreSnapshot() {
        if (restoreTried) return
        restoreTried = true
        if (_state.value.top10.isNotEmpty()) return
        val (savedAt, state) = HomeTrendingSnapshot.decode(runCatching { CoreKeyValue.getString(SNAPSHOT_STORE, SNAPSHOT_KEY) }.getOrNull()) ?: return
        if (CoreClock.nowMs() - savedAt > SNAPSHOT_MAX_AGE_MS) return
        _state.value = state
        loadedAtMs = savedAt
        shownFromSnapshot = true
    }

    fun ensureLoaded() {
        if (job?.isActive == true) return
        restoreSnapshot()
        val s = _state.value
        // An empty result (offline, or TMDB had nothing) is retried soon, but not on every visit to Home.
        val maxAge = if (s.top10.isNotEmpty()) MAX_AGE_MS else EMPTY_RETRY_MS
        if (s.loadedOnce && CoreClock.nowMs() - loadedAtMs < maxAge) return
        job = scope.launch {
            // The placeholders have a time limit of their own; the load keeps going behind them.
            val watchdog = launch { delay(PLACEHOLDER_MAX_MS); _state.value = _state.value.copy(loadedOnce = true) }
            runCatching { load() }
            watchdog.cancel()
            _state.value = _state.value.copy(loadedOnce = true)
            runCatching { DigitalAvailability.persist() }
        }
    }

    private suspend fun load() = coroutineScope {
        val today = CoreClock.todayIsoDate()
        val region = DigitalAvailability.region()

        // First the rows at the top of the page, so they appear before the rest has finished.
        val chart = async { available("trending/all/day", emptyMap(), mediaType = null, limit = 10) }
        val soon = async { comingToDigital(today, region) }
        val top10 = chart.await()
        val live = shownFromSnapshot
        // With a saved copy on screen nothing is published until the fresh lists are complete, so rows never shrink and regrow.
        if (!live) _state.value = _state.value.copy(top10 = top10)
        val comingSoon = soon.await()
        if (!live) _state.value = _state.value.copy(comingSoon = comingSoon)

        val digitalNow = mapOf(
            "region" to region, "with_release_type" to "4",
            "release_date.gte" to today.plusDays(-45), "release_date.lte" to today, "sort_by" to "popularity.desc",
        )
        val newShows = mapOf(
            "first_air_date.gte" to today.plusDays(-120), "first_air_date.lte" to today,
            "sort_by" to "popularity.desc", "without_genres" to "10767,10763",
        )
        fun movies(genres: String, extra: Map<String, String> = emptyMap()) =
            mapOf("with_genres" to genres, "sort_by" to "popularity.desc", "vote_count.gte" to "300", "include_adult" to "false") + extra
        fun series(extra: Map<String, String>) =
            mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "300", "without_genres" to "10767,10763") + extra
        // Every row aims for a full shelf: up to 18 titles, never fewer than 12 (see the backfill below).
        val wanted = 18
        val fill = wanted + 4
        class Spec(val key: String, val title: String, val endpoint: String, val query: Map<String, String>, val mediaType: String) {
            suspend fun fetch(): List<MetaPreview> = available(endpoint, query, mediaType, fill) { used -> pagingSources[key]?.nextPage = used + 1 }
        }
        fun m(key: String, title: String, endpoint: String, q: Map<String, String> = emptyMap()) = Spec(key, title, endpoint, q, "movie")
        fun t(key: String, title: String, endpoint: String, q: Map<String, String> = emptyMap()) = Spec(key, title, endpoint, q, "tv")
        // Movies and series take turns, personal rows and Coming to Digital are slotted in by the Home screen.
        val specs = listOf(
            m("new-digital", "New on Digital", "discover/movie", digitalNow),
            t("trending-series", "Trending Series", "trending/tv/week"),
            m("trending-movies", "Trending Movies", "trending/movie/week"),
            t("new-series", "New Series", "discover/tv", newShows),
            m("comedies", "Feel-Good Comedies", "discover/movie", movies("35", mapOf("without_genres" to "27,53,80,10752"))),
            t("binge", "Binge-Worthy Series", "discover/tv", series(mapOf("vote_average.gte" to "8", "vote_count.gte" to "1500"))),
            m("thrillers", "Edge-of-Your-Seat Thrillers", "discover/movie", movies("53")),
            t("crime", "Crime Dramas", "discover/tv", series(mapOf("with_genres" to "80"))),
            m("scifi", "Sci-Fi & Fantasy", "discover/movie", movies("878|14")),
            t("anime", "Anime", "discover/tv", series(mapOf("with_genres" to "16", "with_original_language" to "ja"))),
            m("family", "Family Movie Night", "discover/movie", movies("10751")),
            t("kdramas", "Korean Dramas", "discover/tv", series(mapOf("with_genres" to "18", "with_original_language" to "ko"))),
            m("acclaimed", "Critically Acclaimed Movies", "movie/top_rated"),
            m("documentaries", "Documentaries", "discover/movie", movies("99")),
            m("horror", "Scary Good Horror", "discover/movie", movies("27")),
            t("popular-series", "Popular Series", "tv/popular"),
            m("popular-movies", "Popular Movies", "movie/popular"),
        )

        // Fetched a few at a time and shown as each batch lands, so the top of the page doesn't wait for the bottom.
        // Each title shows once down the page: a later row skips anything an earlier one (or a Top 10) already has.
        pagingSources.clear()
        warmJob?.cancel()
        prefetchLock.withLock { prefetched.clear() }
        specs.forEach { pagingSources[it.key] = PagingSource(it.endpoint, it.query, it.mediaType) }
        val seen = top10.mapTo(HashSet()) { it.id }
        val rows = ArrayList<CuratedRow>()
        for ((index, batch) in specs.chunked(4).withIndex()) {
            // The first batch (the rows on and just below the first screen) goes straight away; the others wait a moment each, so
            // the network and the screen belong to what is being looked at, and they stay in step with the add-on rows.
            if (index > 0) delay(STAGE_GAP_MS)
            val fetched = batch.map { spec -> async { spec to runCatching { spec.fetch() }.getOrDefault(emptyList()) } }.awaitAll()
            fetched.forEach { (spec, items) ->
                val fresh = items.filter { seen.add(it.id) }.take(wanted)
                // Fresh titles lead; when a row has run short, titles already shown elsewhere top it up so no
                // shelf is thin (Netflix repeats titles across rows too).
                val topUp = items.filter { a -> fresh.none { it.id == a.id } }
                val row = (fresh + topUp).take(maxOf(fresh.size, MIN_ROW))
                if (row.size >= MIN_ROW_SHOWN) rows += CuratedRow(spec.key, spec.title, row)
            }
            if (!live) _state.value = _state.value.copy(rows = rows.toList())
        }
        // An offline or empty answer never replaces a saved copy that was good.
        if (top10.isNotEmpty() || !live) {
            _state.value = _state.value.copy(top10 = top10, comingSoon = comingSoon, rows = rows.toList())
            shownFromSnapshot = false
            loadedAtMs = CoreClock.nowMs()
            if (top10.isNotEmpty()) runCatching { CoreKeyValue.putString(SNAPSHOT_STORE, SNAPSHOT_KEY, HomeTrendingSnapshot.encode(loadedAtMs, _state.value)) }
            warmAhead()
        }
    }

    /**
     * Quietly fetches the next titles of the first few rows, one row at a time, so that swiping a row to its end finds more
     * already waiting instead of fetching then. Everything else (the lower rows) is fetched only when a row is actually scrolled.
     */
    private fun warmAhead() {
        warmJob?.cancel()
        warmJob = scope.launch {
            delay(WARM_START_MS)
            for (row in _state.value.rows.take(WARM_ROWS)) {
                if (prefetchLock.withLock { prefetched.containsKey(row.key) }) continue
                val state = _state.value
                val onPage = HashSet<String>().apply { state.top10.forEach { add(it.id) }; state.comingSoon.forEach { add(it.id) }; state.rows.forEach { r -> r.items.forEach { add(it.id) } } }
                val more = runCatching { fetchMore(row.key, row.items, onPage) }.getOrDefault(emptyList())
                if (more.isNotEmpty()) prefetchLock.withLock { prefetched[row.key] = more }
                delay(WARM_GAP_MS)
            }
        }
    }

    // ---- endless rows ------------------------------------------------------------------------------------------------

    private class PagingSource(val endpoint: String?, var query: Map<String, String>, val mediaType: String) {
        var nextPage = PAGES + 1
        var windowShifts = 0
        var seedCursor = 0
        var recPage = 1
        var exhausted = false
        var loading = false
    }

    private val pagingSources = HashMap<String, PagingSource>()
    private val tmdbIdCache = HashMap<String, Int>()

    /**
     * More titles for a row that has been scrolled near its end. A row built from a TMDB list gets the list's next
     * pages; every other row (the personal ones) gets what TMDB recommends alongside the row's own titles. [base] is
     * the row as shown, [shown] every id already on the page, so a title appears once. Empty when nothing more is found
     * (then the row is finished).
     */
    suspend fun loadMore(key: String, base: List<MetaPreview>, shown: Set<String>): List<MetaPreview> {
        // What was fetched in advance goes first (minus anything that has meanwhile appeared elsewhere on the page).
        val ready = prefetchLock.withLock { prefetched.remove(key) }.orEmpty().filter { it.id !in shown }
        if (ready.size >= 6) return ready
        return ready + fetchMore(key, base, shown + ready.map { it.id })
    }

    private suspend fun fetchMore(key: String, base: List<MetaPreview>, shown: Set<String>): List<MetaPreview> {
        val src = pagingSources.getOrPut(key) { PagingSource(null, emptyMap(), "movie") }
        if (src.exhausted || src.loading) return emptyList()
        src.loading = true
        try {
            val known = HashSet(shown)
            val fresh = ArrayList<MetaPreview>()
            var rounds = 0
            while (fresh.size < 8 && rounds < 4 && !src.exhausted) {
                rounds++
                val batch = if (src.endpoint != null) {
                    if (src.nextPage > 40) { src.exhausted = true; emptyList() } else {
                        val raw = results(src.endpoint, src.query, pages = 2, startPage = src.nextPage)
                        src.nextPage += 2
                        // A list limited to a date window (New on Digital, New Series) continues with the window before it.
                        if (raw.isEmpty() && !shiftWindow(src)) src.exhausted = true
                        narrow(raw, src.mediaType, 18, known)
                    }
                } else related(src, base + fresh, known)
                batch.forEach { if (known.add(it.id)) fresh += it }
            }
            return fresh
        } finally {
            src.loading = false
        }
    }

    private fun shiftWindow(src: PagingSource): Boolean {
        if (src.windowShifts >= 8) return false
        for ((field, span) in listOf("release_date" to 45, "first_air_date" to 120)) {
            val gte = src.query["$field.gte"] ?: continue
            val lte = src.query["$field.lte"] ?: continue
            // The window has the same length as it started with: the span is fixed per field.
            val newLte = gte.plusDays(-1)
            src.query = src.query + mapOf("$field.lte" to newLte, "$field.gte" to newLte.plusDays(-span))
            src.nextPage = 1
            src.windowShifts++
            return true
        }
        return false
    }

    private suspend fun related(src: PagingSource, base: List<MetaPreview>, known: Set<String>): List<MetaPreview> {
        if (base.isEmpty() || src.recPage > 6) { src.exhausted = true; return emptyList() }
        val seeds = (0 until 3).map { base[(src.seedCursor + it) % base.size] }
        src.seedCursor += 3
        if (src.seedCursor >= base.size) { src.seedCursor = 0; src.recPage++ }
        val out = ArrayList<MetaPreview>()
        for (seed in seeds) {
            val type = if (seed.type == "series" || seed.type == "tv") "tv" else "movie"
            val tmdb = tmdbIdFor(seed.id, type) ?: continue
            val raw = results("$type/$tmdb/recommendations", emptyMap(), pages = 1, startPage = src.recPage)
            out += narrow(raw, type, 18, known + out.map { it.id })
        }
        return out.distinctBy { it.id }
    }

    private suspend fun tmdbIdFor(id: String, type: String): Int? {
        if (id.startsWith("tmdb:")) return id.removePrefix("tmdb:").toIntOrNull()
        tmdbIdCache[id]?.let { return it }
        if (!id.startsWith("tt")) return null
        val key = TmdbRuntime.apiKey()
        if (key.isBlank()) return null
        val found = runCatching {
            val text = httpGetText(buildTmdbUrl(endpoint = "find/$id", apiKey = key, query = mapOf("external_source" to "imdb_id")))
            val arr = json.parseToJsonElement(text).jsonObject[if (type == "tv") "tv_results" else "movie_results"] as? JsonArray
            (arr?.firstOrNull() as? JsonObject)?.get("id")?.let { (it as? JsonPrimitive)?.intOrNull }
        }.getOrNull() ?: return null
        tmdbIdCache[id] = found
        return found
    }

    /** Raw TMDB results narrowed to what can be watched at home, skipping ids already [exclude]d. */
    private suspend fun narrow(raw: List<JsonObject>, mediaType: String, limit: Int, exclude: Set<String>): List<MetaPreview> {
        val candidates = raw
            .filter { it.str("poster_path") != null }
            .filterNot { o -> (o["genre_ids"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.intOrNull in TALK_AND_NEWS } }
        val found = ArrayList<MetaPreview>()
        for (window in candidates.chunked(10)) {
            if (found.size >= limit) break
            coroutineScope {
                window.map { o ->
                    async {
                        val tmdbId = (o["id"] as? JsonPrimitive)?.intOrNull ?: return@async null
                        val ok = permits.withPermit { DigitalAvailability.check(mediaType, tmdbId) } ?: return@async null
                        if (ok.imdbId in exclude) return@async null
                        o.toPreview(ok.imdbId, mediaType == "tv")
                    }
                }.awaitAll().filterNotNull()
            }.let { found += it }
        }
        return found.distinctBy { it.id }.take(limit)
    }

    private suspend fun results(endpoint: String, query: Map<String, String>, pages: Int = PAGES, startPage: Int = 1): List<JsonObject> {
        val key = TmdbRuntime.apiKey()
        if (key.isBlank()) return emptyList()
        val language = TmdbRuntime.language()
        return coroutineScope {
            (startPage until startPage + pages).map { page ->
                async {
                    runCatching {
                        val q = mapOf("language" to language, "page" to page.toString()) + query
                        val text = httpGetText(buildTmdbUrl(endpoint = endpoint, apiKey = key, query = q))
                        (json.parseToJsonElement(text).jsonObject["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().distinctBy { (it["id"] as? JsonPrimitive)?.intOrNull }
        }
    }

    /**
     * A TMDB list narrowed to what can be watched at home, in the list's own order, with the ids the app opens
     * titles by. Candidates are checked ten at a time and the checking stops as soon as the row is full.
     */
    /** [mediaType] is "movie" or "tv", or null for a mixed list where each entry says what it is. */
    private suspend fun available(endpoint: String, query: Map<String, String>, mediaType: String?, limit: Int, onPagesUsed: (Int) -> Unit = {}): List<MetaPreview> {
        val found = ArrayList<MetaPreview>()
        var page = 1
        // One TMDB page (20 titles) at a time, and the next only when the row is still short: most rows are full after one or two.
        while (found.size < limit && page <= PAGES) {
            val raw = results(endpoint, query, pages = 1, startPage = page)
            page++
            if (raw.isEmpty()) break
            val candidates = raw
                .filter { it.str("poster_path") != null }
                .filter { mediaType != null || it.str("media_type") == "movie" || it.str("media_type") == "tv" }
                // Late-night and news shows chart every day and say nothing about what is worth watching.
                .filterNot { o -> (o["genre_ids"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.intOrNull in TALK_AND_NEWS } }
            for (window in candidates.chunked(10)) {
                if (found.size >= limit) break
                coroutineScope {
                    window.map { o ->
                        async {
                            val tmdbId = (o["id"] as? JsonPrimitive)?.intOrNull ?: return@async null
                            val type = mediaType ?: o.str("media_type") ?: return@async null
                            val ok = permits.withPermit { DigitalAvailability.check(type, tmdbId) } ?: return@async null
                            o.toPreview(ok.imdbId, type == "tv")
                        }
                    }.awaitAll().filterNotNull()
                }.let { found += it }
            }
        }
        onPagesUsed(page - 1)
        return found.distinctBy { it.id }.take(limit)
    }

    /**
     * Films whose digital release (streaming, rent or buy) is still to come, soonest first: what the viewer
     * can look forward to watching at home, not what is only in cinemas.
     */
    private suspend fun comingToDigital(today: String, region: String): List<MetaPreview> {
        val picks = results(
            "discover/movie",
            mapOf(
                "region" to region, "with_release_type" to "4",
                "release_date.gte" to today.plusDays(1), "release_date.lte" to today.plusDays(90),
                "sort_by" to "popularity.desc", "include_adult" to "false",
            ),
        ).filter { it.str("backdrop_path") != null && it.str("overview") != null }.take(36)
        return coroutineScope {
            picks.map { o ->
                async {
                    val id = (o["id"] as? JsonPrimitive)?.intOrNull ?: return@async null
                    val date = permits.withPermit { DigitalAvailability.digitalReleaseDate(id) } ?: return@async null
                    // A date that has already arrived belongs on the available rows instead.
                    if (date <= today) return@async null
                    o.toPreview(id = "tmdb:$id", tv = false)?.copy(rawReleaseDate = date)
                }
            }.awaitAll().filterNotNull().sortedBy { it.rawReleaseDate }.take(18)
        }
    }

    /** ISO date arithmetic, enough for "45 days ago" and "ninety days out". */
    private fun String.plusDays(days: Int): String {
        val (y, m, d) = split("-").map { it.toInt() }
        var year = y; var month = m; var day = d + days
        fun dim(yr: Int, mo: Int) = when (mo) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            else -> if (yr % 4 == 0 && (yr % 100 != 0 || yr % 400 == 0)) 29 else 28
        }
        while (day > dim(year, month)) { day -= dim(year, month); month++; if (month > 12) { month = 1; year++ } }
        while (day < 1) { month--; if (month < 1) { month = 12; year-- }; day += dim(year, month) }
        return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    }

    private fun JsonObject.toPreview(id: String, tv: Boolean): MetaPreview? {
        val name = str("title") ?: str("name") ?: return null
        val poster = str("poster_path")?.let { "https://image.tmdb.org/t/p/w500$it" }
        val date = str("release_date") ?: str("first_air_date")
        return MetaPreview(
            id = id,
            type = if (tv) "series" else "movie",
            name = name,
            poster = poster,
            rawPosterUrl = poster,
            banner = str("backdrop_path")?.let { "https://image.tmdb.org/t/p/w780$it" },
            description = str("overview"),
            releaseInfo = date?.take(4),
            rawReleaseDate = date,
            popularity = (this["popularity"] as? JsonPrimitive)?.doubleOrNull,
            voteCount = (this["vote_count"] as? JsonPrimitive)?.intOrNull,
        )
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}
