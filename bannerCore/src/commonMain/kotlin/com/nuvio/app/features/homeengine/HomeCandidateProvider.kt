package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.CollectionCategory
import com.nuvio.app.features.explore.ExploreCatalog
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.explore.ExploreTmdb.double
import com.nuvio.app.features.explore.ExploreTmdb.excluded
import com.nuvio.app.features.explore.ExploreTmdb.genreIds
import com.nuvio.app.features.explore.ExploreTmdb.int
import com.nuvio.app.features.explore.ExploreTmdb.str
import com.nuvio.app.features.explore.ExploreTmdb.toPreview
import com.nuvio.app.features.explore.HolidayEpisodes
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.HomeSignals
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.TmdbRuntime
import com.nuvio.app.features.tmdb.buildTmdbUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// ---------------------------------------------------------------------------------------------------- Request scheduling

/** Counts the network requests a coroutine (one row's fetch) caused, even while other rows fetch at the same time. */
class RequestCounter : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<RequestCounter>
    private val lock = Mutex()
    var count = 0
        private set
    suspend fun add() = lock.withLock { count++ }
}

/** One HTTP answer: status, body, and the server's Retry-After in seconds when it sent one. */
data class TransportResult(val status: Int, val body: String?, val retryAfterSeconds: Int? = null)

/** Request counters for diagnostics and the performance report. */
data class SchedulerStats(
    val network: Int = 0,
    val cacheHits: Int = 0,
    val coalesced: Int = 0,
    val rateLimited: Int = 0,
    val failures: Int = 0,
    val maxInFlight: Int = 0,
)

/**
 * The Home engine's TMDB client (spec 21): at most [maxConcurrent] requests in flight, identical requests coalesced into one,
 * answers reused for a per-call TTL, and HTTP 429 answered by waiting (Retry-After, else exponential back-off) and retrying a
 * bounded number of times. Nothing is logged; URLs carry the API key and never leave this class.
 */
class TmdbRequestScheduler(
    private val maxConcurrent: Int = 4,
    private val maxRetries: Int = 2,
    private val maxEntries: Int = 800,
    private val clock: () -> Long = { CoreClock.nowMs() },
    private val transport: suspend (url: String) -> TransportResult = DefaultTransport,
) : TmdbFetch {
    private val permits = Semaphore(maxConcurrent)
    private val lock = Mutex()
    private val cache = LinkedHashMap<String, Pair<Long, JsonObject>>()
    private val inFlight = HashMap<String, Deferred<JsonObject?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var running = 0
    var stats = SchedulerStats()
        private set

    suspend fun resetStats() = lock.withLock { stats = SchedulerStats() }

    /** Runs [block] under the same concurrency limit as the scheduler's own requests (availability checks). */
    suspend fun <T> withPermit(block: suspend () -> T): T = permits.withPermit {
        lock.withLock { running++; stats = stats.copy(maxInFlight = maxOf(stats.maxInFlight, running)) }
        try { block() } finally { lock.withLock { running-- } }
    }

    override suspend fun get(endpoint: String, query: Map<String, String>, ttlMs: Long): JsonObject? {
        val key = endpoint + "?" + query.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }
        val now = clock()
        val pending: Deferred<JsonObject?>
        var started = false
        lock.withLock {
            cache[key]?.let { (at, obj) -> if (now - at < ttlMs) { stats = stats.copy(cacheHits = stats.cacheHits + 1); return obj.takeUnless { it === NOT_FOUND } } }
            val existing = inFlight[key]
            if (existing != null) {
                stats = stats.copy(coalesced = stats.coalesced + 1)
                pending = existing
            } else {
                started = true
                pending = scope.async { fetch(endpoint, query) }
                inFlight[key] = pending
            }
        }
        if (started) kotlin.coroutines.coroutineContext[RequestCounter]?.add()
        val result = runCatching { pending.await() }.getOrNull()
        lock.withLock {
            if (result === NOT_FOUND) { inFlight.remove(key); cache[key] = clock() to NOT_FOUND; return null }
            if (inFlight[key] === pending) inFlight.remove(key)
            if (result != null) {
                cache.remove(key)
                cache[key] = clock() to result
                if (cache.size > maxEntries) cache.keys.take(cache.size - maxEntries).forEach(cache::remove)
            }
        }
        return result
    }

    private suspend fun fetch(endpoint: String, query: Map<String, String>): JsonObject? {
        val apiKey = TmdbRuntime.apiKey()
        if (apiKey.isBlank()) return null
        val url = buildTmdbUrl(endpoint, apiKey, mapOf("language" to TmdbRuntime.language()) + query)
        var attempt = 0
        while (true) {
            val r = withPermit {
                lock.withLock { stats = stats.copy(network = stats.network + 1) }
                runCatching { transport(url) }.getOrElse { TransportResult(-1, null) }
            }
            if (r.status == 429 && attempt < maxRetries) {
                lock.withLock { stats = stats.copy(rateLimited = stats.rateLimited + 1) }
                val waitMs = (r.retryAfterSeconds?.times(1000L) ?: (500L shl attempt)).coerceIn(250L, 10_000L)
                delay(waitMs)
                attempt++
                continue
            }
            // A definite "no such title" is remembered like an answer; network failures are not.
            if (r.status == 404) return NOT_FOUND
            val obj = if (r.status in 200..299) r.body?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() } else null
            if (obj == null) lock.withLock { stats = stats.copy(failures = stats.failures + 1) }
            return obj
        }
    }

    suspend fun clear() = lock.withLock { cache.clear() }

    companion object {
        private val NOT_FOUND = JsonObject(emptyMap())
        val DefaultTransport: suspend (String) -> TransportResult = { url ->
            val r = com.nuvio.app.features.addons.httpRequestRaw("GET", url, emptyMap(), "")
            val retry = r.headers.entries.firstOrNull { it.key.equals("retry-after", true) }?.value?.trim()?.toIntOrNull()
            TransportResult(r.status, r.body, retry)
        }
    }
}

// ---------------------------------------------------------------------------------------------------- JSON mapping

internal object HomeJson {
    fun results(o: JsonObject?): List<JsonObject> = (o?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** A list entry as a candidate (light facts only), or null for anything that must never be shown. */
    fun candidate(o: JsonObject, tvHint: Boolean?, today: String): HomeCandidate? {
        val tv = tvHint ?: when (o.str("media_type")) { "tv" -> true; "movie" -> false; else -> return null }
        if (o.excluded(tv)) return null
        val id = o.int("id") ?: return null
        val preview = o.toPreview(tv) ?: return null
        val date = o.str("release_date") ?: o.str("first_air_date")
        return HomeCandidate(
            key = CanonicalId.title(tv, id), tmdbId = id, tv = tv, name = preview.name, preview = preview, genres = o.genreIds(),
            language = o.str("original_language"),
            originCountries = (o["origin_country"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            releaseDate = date, voteAverage = o.double("vote_average") ?: 0.0, voteCount = o.int("vote_count") ?: 0,
            popularity = o.double("popularity") ?: 0.0, availability = PersonalCandidates.availabilityOf(date, today),
        )
    }

    /** Adds what only a title's own details carry (runtime, status, seasons, type, companies, keywords). */
    fun enrich(c: HomeCandidate, o: JsonObject): HomeCandidate {
        val runtime = o.int("runtime")?.takeIf { it > 0 }
            ?: (o["episode_run_time"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { v -> v > 0 } }
        val keywords = ((o["keywords"] as? JsonObject)?.let { it["keywords"] ?: it["results"] } as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.int("id") }
        return c.copy(
            runtime = runtime ?: c.runtime, status = o.str("status") ?: c.status, seasons = o.int("number_of_seasons") ?: c.seasons,
            seriesType = o.str("type") ?: c.seriesType,
            companies = (o["production_companies"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.int("id") }.ifEmpty { c.companies },
            keywords = keywords.ifEmpty { c.keywords },
        )
    }
}

// ---------------------------------------------------------------------------------------------------- Provider

/** What a provider may use for one profile and one page build. */
data class ProviderContext(
    val profileId: Int,
    val today: String,
    val nowMs: Long,
    val region: String,
    val taste: ProfileTaste,
    val signals: HomeSignals?,
    val recommendations: RecommendationState?,
    val feedback: List<TitleFeedback> = emptyList(),
    /** Preview ids already on the page above the engine (Top 10, Continue Watching): kept out of ordinary rows. */
    val anchorPreviewIds: Set<String> = emptySet(),
)

/**
 * How far each of a row's sources has been read, so the row can go on when it is scrolled to its end. Sources are numbered
 * in order: the definition's sources, then its fallback sources. A paged source (TMDB list, discovery, dated list) records the
 * last page read; a curated list and an episode list the number of entries handed out.
 */
data class RowCursor(
    val read: Map<Int, Int> = emptyMap(),
    val done: Set<Int> = emptySet(),
    /** Nothing more to read from any source. */
    val exhausted: Boolean = false,
)

/** Fills a definition with candidates (spec 3.1: the generic provider every data-only definition uses). */
interface HomeCandidateProvider {
    suspend fun fetch(def: HomeRowDefinition, ctx: ProviderContext): FetchedRow

    /**
     * The next titles for a row that was scrolled to its end: at least [want] that are not in [exclude] when the sources have
     * them, read from where [cursor] stopped. The returned row carries the new cursor.
     */
    suspend fun more(def: HomeRowDefinition, ctx: ProviderContext, cursor: RowCursor, exclude: Set<String>, want: Int): FetchedRow =
        FetchedRow(emptyList(), cursor = cursor.copy(exhausted = true))
}

/**
 * The TMDB-backed provider. Every source of a definition contributes (hybrid), the fallback sources only when the primary
 * ones come back short. A first load reads up to [INITIAL_PAGES] pages of each paged source, stopping once the row has
 * enough; [more] continues each source from where it stopped when the row is scrolled to its end, so rows go on as long as
 * TMDB has suitable titles. Recent titles are checked for home availability ([availability]) through the scheduler's
 * permits; titles needing facts that lists lack (runtime, series shape) are enriched from cached details.
 */
class TmdbHomeCandidateProvider(
    private val scheduler: TmdbRequestScheduler,
    /** True/false when known; the default asks [com.nuvio.app.features.home.DigitalAvailability]. Returns the IMDb id when known. */
    private val availability: suspend (tv: Boolean, tmdbId: Int) -> Pair<Boolean, String?> = { tv, id ->
        val r = runCatching { com.nuvio.app.features.home.DigitalAvailability.check(if (tv) "tv" else "movie", id) }.getOrNull()
        (r != null) to r?.imdbId
    },
) : HomeCandidateProvider {
    private companion object {
        const val HOUR_MS = 3_600_000L
        const val ENRICH = 40
        const val AVAILABILITY_CHECKS = 48
        const val INITIAL_PAGES = 3
        /** Deepest page read from one source (20 titles a page). */
        const val MAX_PAGE = 30
        /** Pages one [more] call may read from one source before handing over to the next. */
        const val PAGES_PER_MORE = 3
        const val DEEP_MIN_VOTES = 30
        const val DEEP_MIN_AVERAGE = 6.0
    }

    /** One source's contribution and where it stopped. */
    private class Part(val row: FetchedRow, val read: Int, val done: Boolean)

    private fun sourcesOf(def: HomeRowDefinition): List<CandidateSource> = def.sources + def.fallback

    /**
     * What a row reads when it is scrolled: its own sources, then a deeper copy of each discovery source with a looser vote
     * floor (a third, at least [DEEP_MIN_VOTES]) and a rating floor of [DEEP_MIN_AVERAGE]. A deeper copy is read only after
     * its original ran out, so the row goes on with less famous titles of the same kind instead of stopping. The pairs are
     * (source, index of the source it deepens, or null).
     */
    private fun scrollSourcesOf(def: HomeRowDefinition): List<Pair<CandidateSource, Int?>> {
        val base = sourcesOf(def)
        val deeper = base.mapIndexedNotNull { i, s ->
            if (s !is CandidateSource.Discover) return@mapIndexedNotNull null
            val votes = s.query["vote_count.gte"]?.toIntOrNull() ?: return@mapIndexedNotNull null
            val lower = maxOf(DEEP_MIN_VOTES, votes / 3)
            if (lower >= votes) return@mapIndexedNotNull null
            val average = maxOf(DEEP_MIN_AVERAGE, s.query["vote_average.gte"]?.toDoubleOrNull() ?: 0.0)
            s.copy(query = s.query + ("vote_count.gte" to lower.toString()) + ("vote_average.gte" to average.toString())) to i
        }
        return base.map { it to null } + deeper
    }

    override suspend fun fetch(def: HomeRowDefinition, ctx: ProviderContext): FetchedRow {
        val started = kotlin.time.TimeSource.Monotonic.markNow()
        val counter = RequestCounter()
        return kotlinx.coroutines.withContext(counter) { fetchCounted(def, ctx, started, counter) }
    }

    private suspend fun fetchCounted(def: HomeRowDefinition, ctx: ProviderContext, started: kotlin.time.TimeSource.Monotonic.ValueTimeMark, counter: RequestCounter): FetchedRow {
        val ttl = def.refreshHours.coerceAtLeast(1) * HOUR_MS
        val sources = sourcesOf(def)
        val read = HashMap<Int, Int>()
        val done = HashSet<Int>()
        fun take(i: Int, p: Part): FetchedRow { read[i] = p.read; if (p.done) done += i; return p.row }
        val parts = def.sources.indices.map { i -> take(i, collect(def, sources[i], ctx, ttl, 0, initial = true)) }
        var items = parts.flatMap { it.items }
        var subject = parts.firstNotNullOfOrNull { it.subject }
        var collections = parts.flatMap { it.collections }
        val pool = parts.mapNotNull { it.poolSize }.takeIf { it.isNotEmpty() }?.sum()
        if (items.distinctBy { it.key }.size < def.minItems + 4 && def.fallback.isNotEmpty()) {
            val more = def.fallback.indices.map { j -> val i = def.sources.size + j; take(i, collect(def, sources[i], ctx, ttl, 0, initial = true)) }
            items = items + more.flatMap { it.items }
            subject = subject ?: more.firstNotNullOfOrNull { it.subject }
            collections = collections + more.flatMap { it.collections }
        }
        // Curated seeds first (an editor chose them for this row), then the rest in source order.
        items = items.distinctBy { it.key }.let { list -> list.filter { it.curated } + list.filterNot { it.curated } }
        if (def.duplicatePolicy == DuplicatePolicy.Suppress && ctx.anchorPreviewIds.isNotEmpty()) {
            items = items.filter { it.preview.id !in ctx.anchorPreviewIds }
        }
        items = enrichIfNeeded(def, items)
        items = checkAvailability(def, items)
        return FetchedRow(
            items = items, subject = subject, collections = collections.distinct(),
            fetchMs = started.elapsedNow().inWholeMilliseconds, requests = counter.count,
            cursor = RowCursor(read, done, exhausted = scrollSourcesOf(def).indices.all { it in done }), poolSize = pool,
        )
    }

    override suspend fun more(def: HomeRowDefinition, ctx: ProviderContext, cursor: RowCursor, exclude: Set<String>, want: Int): FetchedRow {
        if (cursor.exhausted) return FetchedRow(emptyList(), cursor = cursor)
        val counter = RequestCounter()
        return kotlinx.coroutines.withContext(counter) {
            val ttl = def.refreshHours.coerceAtLeast(1) * HOUR_MS
            val sources = scrollSourcesOf(def)
            val read = cursor.read.toMutableMap()
            val done = cursor.done.toMutableSet()
            val seen = HashSet(exclude)
            val found = ArrayList<HomeCandidate>()
            for (i in sources.indices) {
                if (found.size >= want) break
                val (source, deepens) = sources[i]
                // A deeper copy waits until the source it loosens has nothing left.
                if (deepens != null && deepens !in done) continue
                var rounds = 0
                while (i !in done && found.size < want && rounds < PAGES_PER_MORE) {
                    val before = read[i] ?: 0
                    val p = collect(def, source, ctx, ttl, before, initial = false)
                    rounds++
                    read[i] = p.read
                    if (p.done) done += i
                    p.row.items.forEach { c ->
                        if (seen.add(c.key) && HomeEligibility.reject(def, c, ctx.today, ProfileConstraints()) == null) found += c
                    }
                    // A page that could not be read (network) stops this source for now without ending it.
                    if (!p.done && p.read == before) break
                }
            }
            var items = found.filter { def.duplicatePolicy != DuplicatePolicy.Suppress || it.preview.id !in ctx.anchorPreviewIds }
            items = enrichIfNeeded(def, items)
            items = checkAvailability(def, items)
            FetchedRow(items, requests = counter.count, cursor = RowCursor(read, done, exhausted = sources.indices.all { it in done }))
        }
    }

    private suspend fun collect(def: HomeRowDefinition, source: CandidateSource, ctx: ProviderContext, ttl: Long, from: Int, initial: Boolean): Part = when (source) {
        is CandidateSource.Anchor, is CandidateSource.Variants -> Part(FetchedRow(emptyList()), 0, true)
        is CandidateSource.TmdbList -> pages(source.endpoint, source.query, source.tv, def, ctx, ttl, from, initial)
        is CandidateSource.Discover -> discover(source, def, ctx, ttl, from, initial)
        is CandidateSource.Curated -> curated(source, def, ctx, from, initial)
        // Personal rows hold what the recommendation engine scored for the profile; they end where its list ends.
        is CandidateSource.Personal -> if (initial) Part(
            PersonalCandidates.build(source.source, PersonalInput(ctx.signals, ctx.recommendations, ctx.taste, ctx.today, ctx.nowMs, ctx.feedback), scheduler),
            1, true,
        ) else Part(FetchedRow(emptyList()), from, true)
        is CandidateSource.Episodes -> episodes(source.registryId, def, ctx, from, initial)
        is CandidateSource.Collections -> Part(if (initial) collections(source, ctx) else FetchedRow(emptyList()), 1, true)
        CandidateSource.Universes -> Part(if (initial) universes(ctx) else FetchedRow(emptyList()), 1, true)
        is CandidateSource.Dated -> dated(source.kind, def, ctx, from, initial)
    }

    /**
     * Pages of a TMDB list after page [from]. A first load reads up to [INITIAL_PAGES], stopping once the row has enough
     * titles of its own kind; a later call reads one. Done when TMDB has no more pages (or [MAX_PAGE] is reached).
     */
    private suspend fun pages(
        endpoint: String, query: Map<String, String>, tv: Boolean?, def: HomeRowDefinition, ctx: ProviderContext, ttl: Long,
        from: Int, initial: Boolean,
    ): Part {
        val out = ArrayList<HomeCandidate>()
        var page = from
        var done = false
        var total: Int? = null
        val limit = if (initial) INITIAL_PAGES else 1
        for (n in 0 until limit) {
            val o = scheduler.get(endpoint, query + ("page" to (page + 1).toString()), ttl) ?: break
            page++
            if (total == null) total = o.int("total_results")
            val batch = HomeJson.results(o).mapNotNull { HomeJson.candidate(it, tv, ctx.today) }
            out += batch
            if (batch.isEmpty() || (o.int("total_pages") ?: 1) <= page || page >= MAX_PAGE) { done = true; break }
            if (initial && out.count { HomeEligibility.reject(def, it, ctx.today, ProfileConstraints()) == null } >= def.maxItems + 12) break
        }
        return Part(FetchedRow(out, poolSize = total), page, done)
    }

    /** The discovery query of a source with its keyword rule resolved, and the keyword ids it matched; null if a keyword is unknown. */
    private fun discoverQuery(source: CandidateSource.Discover): Pair<Map<String, String>, Set<Int>>? {
        val rule = source.keywords ?: return source.query to emptySet()
        // A keyword row whose keywords are unknown would become a plain genre row: it contributes nothing instead.
        val any = KeywordRegistry.ids(rule.anyOf)
        val all = KeywordRegistry.ids(rule.allOf)
        if ((rule.anyOf.isNotEmpty() && any.isEmpty()) || all.size < rule.allOf.size) return null
        val merged = source.query.toMutableMap()
        KeywordRegistry.params(rule).forEach { (k, v) ->
            val existing = merged[k]
            merged[k] = if (k == "without_keywords" && !existing.isNullOrBlank()) "$existing,$v" else v
        }
        return merged to (any + all)
    }

    private suspend fun discover(source: CandidateSource.Discover, def: HomeRowDefinition, ctx: ProviderContext, ttl: Long, from: Int, initial: Boolean): Part {
        val (query, matched) = discoverQuery(source) ?: return Part(FetchedRow(emptyList()), from, true)
        val p = pages(if (source.tv) "discover/tv" else "discover/movie", query, source.tv, def, ctx, ttl, from, initial)
        if (matched.isEmpty()) return p
        return Part(FetchedRow(p.row.items.map { it.copy(matchedKeywords = matched) }, poolSize = p.row.poolSize), p.read, p.done)
    }

    /**
     * The definition's verified seeds in editorial order, then Explore's hand-checked titles of the named collections, a
     * slice at a time: the first load hands out enough to fill the row, each later call 30 more ([from] = how many entries of
     * seeds + Explore titles were handed out already). Long hand-picked lists therefore keep coming as the row is scrolled.
     */
    private suspend fun curated(source: CandidateSource.Curated, def: HomeRowDefinition, ctx: ProviderContext, from: Int, initial: Boolean): Part {
        val allSeeds = CuratedContentRegistry.seeds(source.seedList)
        val seedList = allSeeds.filterNot { CuratedContentRegistry.isRejected(def.id, it.key) }
        val seedKeys = allSeeds.mapTo(HashSet()) { it.key }
        val refs = source.exploreCollections.flatMap { CuratedContentRegistry.exploreRefs(it) }
            .filter { it.key !in seedKeys && !CuratedContentRegistry.isRejected(def.id, it.key) }
            .distinctBy { it.key }
        val total = seedList.size + refs.size
        val end = minOf(total, from + if (initial) def.maxItems + 12 else 30)
        val seeds = (from until minOf(end, seedList.size)).map { CuratedContentRegistry.candidate(seedList[it], ctx.today) }
        val slice = refs.subList((from - seedList.size).coerceIn(0, refs.size), (end - seedList.size).coerceIn(0, refs.size))
        val extra = coroutineScope {
            slice.map { ref ->
                async {
                    CuratedContentRegistry.title(ref.key)?.let { return@async CuratedContentRegistry.candidate(it, ctx.today) }
                    val o = scheduler.get(if (ref.tv) "tv/${ref.tmdbId}" else "movie/${ref.tmdbId}", emptyMap(), 7 * 24 * HOUR_MS) ?: return@async null
                    HomeJson.candidate(o, ref.tv, ctx.today)?.let { HomeJson.enrich(it, o) }?.copy(curated = true)
                }
            }.awaitAll().filterNotNull()
        }
        return Part(FetchedRow(seeds + extra), end, end >= total)
    }

    /** The occasion's verified episodes, this week's order, a slice at a time. */
    private fun episodes(registryId: String, def: HomeRowDefinition, ctx: ProviderContext, from: Int, initial: Boolean): Part {
        val week = (com.nuvio.app.features.discovery.IsoDates.epochDay(ctx.today) ?: 0L) / 7
        val all = HolidayEpisodes.featured(HolidayEpisodes.of(registryId), week)
        val slice = all.drop(from).take(if (initial) def.maxItems + 12 else 30)
        val items = slice.map { ep ->
            val preview = MetaPreview(
                id = ep.seriesAppId, type = "series", name = ep.seriesName, poster = ep.seriesPosterUrl(), rawPosterUrl = ep.seriesPosterUrl(),
                banner = ep.artwork(), description = ep.overview.ifBlank { null }, releaseInfo = ep.airDate.take(4), rawReleaseDate = ep.airDate,
            )
            HomeCandidate(
                key = CanonicalId.episode(ep.seriesTmdbId, ep.season, ep.episode), tmdbId = ep.seriesTmdbId, tv = true, name = ep.title,
                preview = preview, releaseDate = ep.airDate, runtime = ep.runtime, availability = Availability.ReleasedForHome,
                curated = true, label = "${ep.seriesName} · ${ep.code}", season = ep.season, episode = ep.episode,
            )
        }
        val read = from + slice.size
        return Part(FetchedRow(items), read, read >= all.size)
    }

    /** Explore collection cards: the given ids, or the in-season collections of a category ranked by the profile's genres. */
    private fun collections(source: CandidateSource.Collections, ctx: ProviderContext): FetchedRow {
        val month = ctx.today.substring(5, 7).toIntOrNull() ?: 1
        val ids = source.ids.ifEmpty {
            val category = source.pickFromCategory ?: return FetchedRow(emptyList())
            ExploreCatalog.all.filter { c ->
                c.published && (c.months.isEmpty() || month in c.months) &&
                    (if (category == "featured") c.featured else c.category.name.equals(category, true) || c.category.title.equals(category, true))
            }.sortedByDescending { c -> c.priority + 10 * ctx.taste.genreFit(c.affinity) }.map { it.id }
        }
        return FetchedRow(ids.mapNotNull(::collectionCard), collections = ids)
    }

    private fun universes(ctx: ProviderContext): FetchedRow {
        val engaged = ctx.taste.franchises
        val ids = UniverseRegistry.landingIds().sortedByDescending { engaged[it] }
        return FetchedRow(ids.mapNotNull(::collectionCard), collections = ids)
    }

    /** A collection as a page item, so collection rows go through the same assembly; the UI draws the card from the id. */
    private fun collectionCard(id: String): HomeCandidate? {
        val c = ExploreCatalog[id] ?: return null
        val preview = MetaPreview(id = "collection:$id", type = "collection", name = c.title, description = c.description)
        return HomeCandidate(key = "collection:$id", tmdbId = 0, tv = false, name = c.title, preview = preview, curated = true, availability = Availability.ReleasedForHome)
    }

    private suspend fun dated(kind: DatedList, def: HomeRowDefinition, ctx: ProviderContext, from: Int, initial: Boolean): Part {
        val today = ctx.today
        fun shift(days: Int): String = com.nuvio.app.features.discovery.IsoDates.epochDay(today)?.let {
            com.nuvio.app.features.discovery.IsoDates.fromEpochDay(it + days)
        } ?: today
        return when (kind) {
            DatedList.NewOnDigital -> pages(
                "discover/movie",
                mapOf(
                    "region" to ctx.region, "with_release_type" to "4", "release_date.gte" to shift(-45), "release_date.lte" to today,
                    "sort_by" to "popularity.desc", "include_adult" to "false",
                ),
                false, def, ctx, 8 * HOUR_MS, from, initial,
            )
            DatedList.NewSeries -> pages(
                "discover/tv",
                mapOf(
                    "first_air_date.gte" to shift(-120), "first_air_date.lte" to today, "sort_by" to "popularity.desc",
                    "without_genres" to "10767,10763", "vote_count.gte" to "20",
                ),
                true, def, ctx, 12 * HOUR_MS, from, initial,
            )
            DatedList.ComingToDigital -> {
                if (!initial) return Part(FetchedRow(emptyList()), from, true)
                val picks = HomeJson.results(
                    scheduler.get(
                        "discover/movie",
                        mapOf(
                            "region" to ctx.region, "with_release_type" to "4", "release_date.gte" to shift(1), "release_date.lte" to shift(90),
                            "sort_by" to "popularity.desc", "include_adult" to "false",
                        ),
                        8 * HOUR_MS,
                    ),
                ).filter { it.str("backdrop_path") != null }.take(24)
                val items = coroutineScope {
                    picks.map { o ->
                        async {
                            val id = o.int("id") ?: return@async null
                            val date = scheduler.withPermit {
                                runCatching { com.nuvio.app.features.home.DigitalAvailability.digitalReleaseDate(id) }.getOrNull()
                            } ?: return@async null
                            if (date <= today) return@async null
                            HomeJson.candidate(o, false, today)?.let {
                                it.copy(
                                    releaseDate = date, availability = Availability.Upcoming,
                                    preview = it.preview.copy(rawReleaseDate = date), label = "On digital ${date.substring(5)}",
                                )
                            }
                        }
                    }.awaitAll().filterNotNull().sortedBy { it.releaseDate }
                }
                Part(FetchedRow(items), 1, true)
            }
        }
    }

    private fun needsDetails(def: HomeRowDefinition): Boolean {
        val f = def.filter
        // A shape TMDB discovery already filtered on (with_status 3 = ended, with_type 2 = miniseries) needs no title lookups.
        val discover = def.sources.filterIsInstance<CandidateSource.Discover>()
        fun queried(key: String) = discover.isNotEmpty() && discover.all { it.query.containsKey(key) }
        return (f.seriesEnded && !queried("with_status")) || f.exactSeasons != null || f.maxSeasons != null || (f.miniseries && !queried("with_type")) ||
            ((f.runtimeMin != null || f.runtimeMax != null) && def.sources.none { s -> s is CandidateSource.Discover && s.query.keys.any { it.startsWith("with_runtime") } })
    }

    private suspend fun enrichIfNeeded(def: HomeRowDefinition, items: List<HomeCandidate>): List<HomeCandidate> {
        if (!needsDetails(def)) return items
        val todo = items.filter { !it.curated && it.tmdbId > 0 && it.season == null }.take(ENRICH).map { it.key }.toSet()
        if (todo.isEmpty()) return items
        val enriched = coroutineScope {
            items.filter { it.key in todo }.map { c ->
                async {
                    val o = scheduler.get(if (c.tv) "tv/${c.tmdbId}" else "movie/${c.tmdbId}", emptyMap(), 7 * 24 * HOUR_MS)
                    c.key to (o?.let { HomeJson.enrich(c, it) } ?: c)
                }
            }.awaitAll().toMap()
        }
        // Unchecked titles beyond the budget are dropped from shape rows rather than shown unverified.
        return items.mapNotNull { c -> enriched[c.key] ?: c.takeIf { it.curated || it.season != null } }
    }

    /**
     * Recent titles (released in the last two years) are shown only once a service or a digital release is confirmed; the
     * answer also gives the IMDb id the rest of the app opens titles by. Older titles and curated seeds are kept as they are.
     */
    private suspend fun checkAvailability(def: HomeRowDefinition, items: List<HomeCandidate>): List<HomeCandidate> {
        if (def.layout == RowLayout.Upcoming) return items
        val toCheck = items.filter { it.availability == Availability.ReleasedUnknown && it.tmdbId > 0 && it.season == null }.take(AVAILABILITY_CHECKS)
        if (toCheck.isEmpty()) return items
        val answers = coroutineScope {
            toCheck.map { c -> async { c.key to scheduler.withPermit { availability(c.tv, c.tmdbId) } } }.awaitAll().toMap()
        }
        return items.mapNotNull { c ->
            val a = answers[c.key] ?: return@mapNotNull c.takeIf { it.availability != Availability.ReleasedUnknown || it.curated || it.season != null }
            if (!a.first) return@mapNotNull null
            val imdb = a.second
            c.copy(availability = Availability.ReleasedForHome, preview = if (imdb != null && c.preview.id.startsWith("tmdb:")) c.preview.copy(id = imdb) else c.preview)
        }
    }
}
