package com.nuvio.app.features.providerhub

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.explore.ExploreTmdb.double
import com.nuvio.app.features.explore.ExploreTmdb.excluded
import com.nuvio.app.features.explore.ExploreTmdb.int
import com.nuvio.app.features.explore.ExploreTmdb.str
import com.nuvio.app.features.explore.ExploreTmdb.toPreview
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.CoreKeyValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A service opened in a region: the live provider ids TMDB uses there. Empty [providerIds] means the service is not offered there. */
data class HubContext(
    val provider: StreamingProvider,
    val region: String,
    val providerIds: List<Int>,
    /** True when the profile's region does not have the service and the default region is shown instead. */
    val fellBackToDefault: Boolean = false,
) {
    val available: Boolean get() = providerIds.isNotEmpty()
}

/** What the hub needs to know about the profile; supplied by the app. */
interface HubProfileSource {
    /** Titles watched, newest first, as "movie:<tmdb id>" / "tv:<tmdb id>". */
    fun recentlyWatched(): List<String>

    /** Genre names the profile watches most, most first ("Drama", "Comedy"). */
    fun favouriteGenres(): List<String>

    fun isWatched(ref: String): Boolean
}

/** A big artwork entry at the top of a page. */
data class HubHeroItem(
    val preview: MetaPreview,
    val ref: String,
    val logoUrl: String?,
    /** A poster without its title printed on it, for portrait heroes; falls back to the regular poster. */
    val portraitUrl: String?,
    val backdropUrl: String?,
    val tags: List<String>,
    val isOriginal: Boolean,
    val overview: String?,
)

/** A loaded row: its title as shown, the titles so far, and whether more can be asked for. */
data class HubRowResult(
    val def: HubRowDef,
    val title: String,
    val subtitle: String?,
    val items: List<MetaPreview>,
    val exhausted: Boolean,
)

object ProviderHubEngine {
    private const val STORE = "provider_hub"
    private val json = Json { ignoreUnknownKeys = true }

    // --------------------------------------------------------------------------------------------- Region and ids

    /** The region the profile picked for [provider], or the service's default. */
    fun region(provider: StreamingProvider): String =
        CoreKeyValue.getString(STORE, "region:${provider.id.key}")?.takeIf { it.length == 2 } ?: provider.defaultRegion

    fun setRegion(provider: StreamingProvider, region: String) = CoreKeyValue.putString(STORE, "region:${provider.id.key}", region.uppercase())

    /** Regions offered in the picker. */
    val regions: List<Pair<String, String>> = listOf(
        "CA" to "Canada", "US" to "United States", "GB" to "United Kingdom", "AU" to "Australia", "IE" to "Ireland",
        "NZ" to "New Zealand", "FR" to "France", "DE" to "Germany", "ES" to "Spain", "IT" to "Italy", "MX" to "Mexico",
        "BR" to "Brazil", "IN" to "India", "JP" to "Japan", "KR" to "South Korea", "LB" to "Lebanon", "AE" to "United Arab Emirates",
    )

    fun regionName(code: String): String = regions.firstOrNull { it.first == code }?.second ?: code

    /** The provider ids for [provider] in [region], read from TMDB's own provider list by name. */
    suspend fun providerIds(provider: StreamingProvider, region: String): List<Int> {
        val names = provider.tmdbProviderNames.map { it.lowercase() }.toSet()
        val live = listOf("movie", "tv").flatMap { media ->
            (ExploreTmdb.get("watch/providers/$media", mapOf("watch_region" to region))?.get("results") as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .filter { it.str("provider_name")?.lowercase() in names }
                .mapNotNull { it.int("provider_id") }
        }.distinct()
        return live.ifEmpty { provider.fallbackProviderIds[region].orEmpty() }
    }

    /** Opens [provider]: its region, falling back to the default region when the service is not offered in the chosen one. */
    suspend fun open(provider: StreamingProvider): HubContext {
        val chosen = region(provider)
        val ids = providerIds(provider, chosen)
        if (ids.isNotEmpty() || chosen == provider.defaultRegion) return HubContext(provider, chosen, ids)
        return HubContext(provider, provider.defaultRegion, providerIds(provider, provider.defaultRegion), fellBackToDefault = true)
    }

    // --------------------------------------------------------------------------------------------- Discover

    data class DiscoverPage(val items: List<MetaPreview>, val page: Int, val totalPages: Int, val totalResults: Int)

    /** The provider filter, region and sensible floors, under the row's own parameters. */
    fun discoverQuery(ctx: HubContext, tv: Boolean, params: Map<String, String>): Map<String, String> {
        val base = mutableMapOf(
            "watch_region" to ctx.region,
            "with_watch_providers" to ctx.providerIds.joinToString("|"),
            "with_watch_monetization_types" to "flatrate|ads|free",
            "include_adult" to "false",
            "sort_by" to "popularity.desc",
            "vote_count.gte" to if (tv) "10" else "25",
        )
        if (!tv) base["include_video"] = "false"
        params.forEach { (k, v) -> base[k] = HubDates.expand(v) }
        return base
    }

    suspend fun discover(ctx: HubContext, tv: Boolean, params: Map<String, String>, page: Int): DiscoverPage {
        if (!ctx.available) return DiscoverPage(emptyList(), page, 0, 0)
        val obj = ExploreTmdb.get(if (tv) "discover/tv" else "discover/movie", discoverQuery(ctx, tv, params) + ("page" to page.toString()))
            ?: return DiscoverPage(emptyList(), page, page, 0)
        val items = (obj["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filterNot { it.excluded(tv) }
            .mapNotNull { it.toPreview(tv) }
        return DiscoverPage(items, page, obj.int("total_pages") ?: page, obj.int("total_results") ?: items.size)
    }

    // --------------------------------------------------------------------------------------------- Availability

    private val carriedCache = mutableMapOf<String, MetaPreview?>()
    private val carriedLock = Mutex()

    private fun JsonObject.carriedBy(ctx: HubContext): Boolean {
        val providers = (this["watch/providers"] as? JsonObject)?.get("results") as? JsonObject ?: return false
        val inRegion = providers[ctx.region] as? JsonObject ?: return false
        return listOf("flatrate", "ads", "free").any { kind ->
            (inRegion[kind] as? JsonArray).orEmpty().any { (it as? JsonObject)?.int("provider_id") in ctx.providerIds }
        }
    }

    /** The title behind [ref] when the service carries it in the context's region; null otherwise. */
    suspend fun carried(ctx: HubContext, ref: String): MetaPreview? {
        if (!ctx.available) return null
        val key = "${ctx.provider.id.key}:${ctx.region}:$ref"
        carriedLock.withLock { if (carriedCache.containsKey(key)) return carriedCache[key] }
        val tv = ref.startsWith("tv:")
        val id = ref.substringAfter(':').toIntOrNull() ?: return null
        val obj = ExploreTmdb.get(if (tv) "tv/$id" else "movie/$id", mapOf("append_to_response" to "watch/providers")) ?: return null
        val preview = if (obj.carriedBy(ctx) && !obj.excluded(tv)) obj.toPreview(tv) else null
        carriedLock.withLock {
            carriedCache[key] = preview
            if (carriedCache.size > 4000) carriedCache.keys.take(1000).forEach(carriedCache::remove)
        }
        return preview
    }

    /** Which of [refs] the service carries, in their order. Checked a few at a time. */
    suspend fun carriedAll(ctx: HubContext, refs: List<String>): List<MetaPreview> = coroutineScope {
        refs.chunked(8).flatMap { chunk -> chunk.map { async { carried(ctx, it) } }.awaitAll().filterNotNull() }
    }

    /**
     * The TMDB ref ("movie:<id>" / "tv:<id>") of an opened title, from its "tmdb:<id>" id or, for an IMDb id, TMDB's find
     * endpoint. Null when TMDB does not know the title.
     */
    suspend fun tmdbRef(type: String, id: String): String? {
        val tv = type == "series" || type == "tv"
        val prefix = if (tv) "tv:" else "movie:"
        if (id.startsWith("tmdb:")) return id.removePrefix("tmdb:").substringBefore(':').toIntOrNull()?.let { prefix + it }
        val imdb = id.substringBefore(':').takeIf { it.startsWith("tt") } ?: return null
        val obj = ExploreTmdb.get("find/$imdb", mapOf("external_source" to "imdb_id")) ?: return null
        val match = (obj[if (tv) "tv_results" else "movie_results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return match.int("id")?.let { prefix + it }
    }

    /**
     * "More Like This" on a service's title page: TMDB's recommendations for the title, then its similar titles, keeping only
     * what the service carries in the context's region, so the page never suggests something the service does not have.
     */
    suspend fun moreLikeThis(ctx: HubContext, ref: String, want: Int = 18): List<MetaPreview> {
        if (!ctx.available) return emptyList()
        val tv = ref.startsWith("tv:")
        val path = (if (tv) "tv/" else "movie/") + ref.substringAfter(':')
        val refs = LinkedHashSet<String>()
        for (endpoint in listOf("$path/recommendations", "$path/similar")) {
            for (page in 1..2) {
                val obj = ExploreTmdb.get(endpoint, mapOf("page" to page.toString())) ?: break
                val results = (obj["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                results.filterNot { it.excluded(tv) }.mapNotNull { it.int("id") }.forEach { refs += (if (tv) "tv:" else "movie:") + it }
                if (page >= (obj.int("total_pages") ?: 1)) break
            }
        }
        refs.remove(ref)
        val out = ArrayList<MetaPreview>()
        for (chunk in refs.chunked(16)) {
            out += carriedAll(ctx, chunk)
            if (out.size >= want) break
        }
        return out.take(want)
    }

    /** A TMDB film collection's films, in release order. */
    suspend fun collectionRefs(collectionId: Int): List<String> {
        val obj = ExploreTmdb.get("collection/$collectionId") ?: return emptyList()
        return (obj["parts"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .sortedBy { it.str("release_date") ?: "9999" }
            .filter { (it.str("release_date") ?: "9999") <= CoreClock.todayIsoDate() }
            .mapNotNull { o -> o.int("id")?.let { "movie:$it" } }
    }

    // --------------------------------------------------------------------------------------------- Search and Browse All

    /**
     * Titles matching [query] that the service carries in the context's region. TMDB's search knows nothing of providers, so
     * the first pages of matches are each checked against the catalogue; [checked] says how many were looked at.
     */
    suspend fun search(ctx: HubContext, query: String, pages: Int = 2): Pair<List<MetaPreview>, Int> {
        val q = query.trim()
        if (q.length < 2 || !ctx.available) return emptyList<MetaPreview>() to 0
        val refs = (1..pages).flatMap { page ->
            (ExploreTmdb.get("search/multi", mapOf("query" to q, "page" to "$page", "include_adult" to "false"))?.get("results") as? JsonArray).orEmpty()
        }.mapNotNull { it as? JsonObject }
            .filter { it.str("media_type") == "movie" || it.str("media_type") == "tv" }
            .sortedByDescending { it.double("popularity") ?: 0.0 }
            .mapNotNull { o -> o.int("id")?.let { "${o.str("media_type")}:$it" } }
            .distinct()
        return carriedAll(ctx, refs) to refs.size
    }

    /** Browse All's sorts, each a TMDB discover sort with the floor that keeps it meaningful. */
    enum class BrowseOrder(val label: String, val movieSort: String, val tvSort: String, val floor: Int?) {
        Popular("Popular", "popularity.desc", "popularity.desc", null),
        Newest("Newest", "primary_release_date.desc", "first_air_date.desc", null),
        TopRated("Top Rated", "vote_average.desc", "vote_average.desc", 300),
        AToZ("A–Z", "title.asc", "name.asc", null),
    }

    /** One page of Browse All: every title of one medium on the service, with optional genre and decade, in [order]. */
    suspend fun browse(ctx: HubContext, tv: Boolean, genre: Int?, decadeStart: Int?, order: BrowseOrder, page: Int): DiscoverPage {
        val dateKey = if (tv) "first_air_date" else "primary_release_date"
        val params = buildMap {
            put("sort_by", if (tv) order.tvSort else order.movieSort)
            order.floor?.let { put("vote_count.gte", "${if (tv) it / 2 else it}") }
            genre?.let { put("with_genres", "$it") }
            if (decadeStart != null) {
                put("$dateKey.gte", "$decadeStart-01-01")
                put("$dateKey.lte", "${decadeStart + 9}-12-31")
            }
            // Newest means released: nothing dated in the future.
            if (order == BrowseOrder.Newest) put("$dateKey.lte", if (decadeStart != null && decadeStart + 9 < CoreClock.todayIsoDate().take(4).toInt()) "${decadeStart + 9}-12-31" else "{TODAY}")
        }
        return discover(ctx, tv, params, page)
    }

    // --------------------------------------------------------------------------------------------- Rows

    /** Walks one row: hand-picked titles first (checked against the catalogue), then pages of its discover queries. */
    class RowCursor internal constructor(
        private val ctx: HubContext,
        val def: HubRowDef,
        private val profile: HubProfileSource?,
    ) {
        private val seen = HashSet<String>()
        private var curatedRefs: List<String>? = null
        private var curatedDone = 0
        private var moviePage = 0
        private var tvPage = 0
        private var movieTotal = Int.MAX_VALUE
        private var tvTotal = Int.MAX_VALUE
        private var personalQuery: Pair<Map<String, String>?, Map<String, String>?>? = null
        var title: String = def.title
            private set
        var subtitle: String? = def.subtitle
            private set
        var exhausted: Boolean = false
            private set

        private val movieParams: Map<String, String>? get() = personalQuery?.first ?: def.movie
        private val tvParams: Map<String, String>? get() = personalQuery?.second ?: def.tv

        private fun keep(items: List<MetaPreview>): List<MetaPreview> =
            items.filter { seen.add(it.type + ":" + it.id) }

        /** The next titles, about [want] of them. Empty and [exhausted] when the row has nothing more. */
        suspend fun more(want: Int = 20): List<MetaPreview> {
            if (exhausted) return emptyList()
            val out = ArrayList<MetaPreview>()
            // Hand-picked titles, in their order.
            if (def.curated.isNotEmpty()) {
                val refs = curatedRefs ?: def.curated.flatMap { ref ->
                    if (ref.startsWith("collection:")) collectionRefs(ref.substringAfter(':').toIntOrNull() ?: 0) else listOf(ref)
                }.distinct().also { curatedRefs = it }
                while (out.size < want && curatedDone < refs.size) {
                    val batch = refs.subList(curatedDone, minOf(refs.size, curatedDone + 12))
                    curatedDone += batch.size
                    out += keep(carriedAll(ctx, batch))
                }
                if (curatedDone < refs.size) return out
                if (def.curatedOnly) {
                    exhausted = true
                    return out
                }
            }
            var guard = 0
            while (out.size < want && guard++ < 4) {
                val movieOpen = movieParams != null && moviePage < movieTotal && moviePage < 500
                val tvOpen = tvParams != null && tvPage < tvTotal && tvPage < 500
                if (!movieOpen && !tvOpen) { exhausted = true; break }
                val pages = coroutineScope {
                    val m = if (movieOpen) async { discover(ctx, false, movieParams!!, moviePage + 1) } else null
                    val t = if (tvOpen) async { discover(ctx, true, tvParams!!, tvPage + 1) } else null
                    m?.await() to t?.await()
                }
                pages.first?.let { moviePage = it.page; movieTotal = if (it.items.isEmpty() && it.totalResults == 0) 0 else it.totalPages }
                pages.second?.let { tvPage = it.page; tvTotal = if (it.items.isEmpty() && it.totalResults == 0) 0 else it.totalPages }
                val merged = interleave(pages.first?.items.orEmpty(), pages.second?.items.orEmpty())
                out += keep(merged).filterNot { profile != null && def.personal != null && profile.isWatched(it.type.refPrefix() + it.id.removePrefix("tmdb:")) }
            }
            return out
        }

        /** Sets up a profile row: its query (and its "Because You Watched <title>" heading). */
        internal suspend fun preparePersonal(): Boolean {
            val source = profile ?: return false
            when (def.personal) {
                PersonalKind.FavouriteGenres -> {
                    val names = source.favouriteGenres().take(3)
                    if (names.isEmpty()) {
                        personalQuery = mapOf("vote_count.gte" to "800", "sort_by" to "vote_average.desc") to mapOf("vote_count.gte" to "300", "sort_by" to "vote_average.desc")
                        title = "Acclaimed on ${ctx.provider.name}"
                        return true
                    }
                    val movieIds = names.mapNotNull(HubGenres::movieId).distinct()
                    val tvIds = names.mapNotNull(HubGenres::tvId).distinct()
                    personalQuery = (if (movieIds.isEmpty()) null else mapOf("with_genres" to movieIds.joinToString("|"), "vote_count.gte" to "200")) to
                        (if (tvIds.isEmpty()) null else mapOf("with_genres" to tvIds.joinToString("|"), "vote_count.gte" to "80"))
                    return true
                }
                PersonalKind.BecauseYouWatched -> {
                    val recent = source.recentlyWatched().firstOrNull() ?: return false
                    val tv = recent.startsWith("tv:")
                    val id = recent.substringAfter(':').toIntOrNull() ?: return false
                    val details = ExploreTmdb.get(if (tv) "tv/$id" else "movie/$id") ?: return false
                    val name = details.str("title") ?: details.str("name") ?: return false
                    val recs = listOf(1, 2).flatMap { page ->
                        (ExploreTmdb.get(if (tv) "tv/$id/recommendations" else "movie/$id/recommendations", mapOf("page" to "$page"))?.get("results") as? JsonArray).orEmpty()
                    }.mapNotNull { it as? JsonObject }.mapNotNull { o ->
                        val media = o.str("media_type") ?: if (tv) "tv" else "movie"
                        o.int("id")?.let { "$media:$it" }
                    }.filterNot { source.isWatched(it) }.distinct().take(40)
                    curatedRefs = recs
                    title = "Because You Watched $name"
                    return recs.isNotEmpty()
                }
                else -> return false
            }
        }

        private fun String.refPrefix() = if (this == "series") "tv:" else "movie:"
    }

    /** Films and series together: alternate, so neither crowds out the other. */
    internal fun interleave(a: List<MetaPreview>, b: List<MetaPreview>): List<MetaPreview> {
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val out = ArrayList<MetaPreview>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let(out::add)
            b.getOrNull(i)?.let(out::add)
        }
        return out
    }

    /** A row on its own (See All): a fresh cursor, so its titles start from the first. */
    fun cursor(ctx: HubContext, def: HubRowDef, profile: HubProfileSource?): RowCursor = RowCursor(ctx, def, profile)

    /** Opens a row and loads its first titles. Null when it is a profile row with nothing to show. */
    suspend fun loadRow(ctx: HubContext, def: HubRowDef, profile: HubProfileSource?, first: Int = 20): Pair<HubRowResult, RowCursor>? {
        if (def.ranking != null) {
            val ranked = ranking(ctx, def.ranking)
            val result = HubRowResult(def, def.title, ranked.second ?: def.subtitle, ranked.first, exhausted = true)
            return result to RowCursor(ctx, def.copy(curated = emptyList(), movie = null, tv = null), profile)
        }
        val cursor = RowCursor(ctx, if (def.personal == PersonalKind.BecauseYouWatched) def.copy(curatedOnly = true) else def, profile)
        if (def.personal == PersonalKind.ContinueWatching || def.personal == PersonalKind.MyList || def.personal == PersonalKind.WatchlistGems) return null
        if (def.personal != null && !cursor.preparePersonal()) return null
        val items = cursor.more(first)
        return HubRowResult(def, cursor.title, cursor.subtitle, items, cursor.exhausted) to cursor
    }

    // --------------------------------------------------------------------------------------------- Rankings

    @Serializable
    private data class SavedRanking(val week: String, val savedAtMs: Long, val lists: Map<String, List<String>>)

    private val rankingLock = Mutex()

    /** A ranking's titles and the line naming its source. */
    suspend fun ranking(ctx: HubContext, kind: RankingKind): Pair<List<MetaPreview>, String?> = when (kind) {
        RankingKind.PopularMovies -> discover(ctx, false, mapOf("vote_count.gte" to "15"), 1).items.take(10) to null
        RankingKind.PopularShows -> discover(ctx, true, mapOf("vote_count.gte" to "8"), 1).items.take(10) to null
        else -> netflixTop10(ctx, kind)
    }

    private fun categoryOf(kind: RankingKind) = when (kind) {
        RankingKind.NetflixGlobalFilmsEnglish -> "Films (English)"
        RankingKind.NetflixGlobalTvEnglish -> "TV (English)"
        RankingKind.NetflixGlobalFilmsOther -> "Films (Non-English)"
        RankingKind.NetflixGlobalTvOther -> "TV (Non-English)"
        else -> ""
    }

    /**
     * Netflix's own weekly global Top 10 (its public data file), matched to TMDB by title. The matched list is kept for three
     * days, so the 1 MB file is read at most a couple of times a week.
     */
    private suspend fun netflixTop10(ctx: HubContext, kind: RankingKind): Pair<List<MetaPreview>, String?> {
        val saved = rankingLock.withLock {
            val cached = CoreKeyValue.getString(STORE, "netflix-top10")?.let { runCatching { json.decodeFromString(SavedRanking.serializer(), it) }.getOrNull() }
            if (cached != null && CoreClock.nowMs() - cached.savedAtMs < 3L * 24 * 60 * 60 * 1000) cached
            else fetchNetflixTop10()?.also { CoreKeyValue.putString(STORE, "netflix-top10", json.encodeToString(SavedRanking.serializer(), it)) } ?: cached
        } ?: return emptyList<MetaPreview>() to null
        val refs = saved.lists[categoryOf(kind)].orEmpty()
        val tv = kind == RankingKind.NetflixGlobalTvEnglish || kind == RankingKind.NetflixGlobalTvOther
        val items = coroutineScope {
            refs.map { ref -> async { ExploreTmdb.get(if (tv) "tv/${ref.substringAfter(':')}" else "movie/${ref.substringAfter(':')}")?.let { if (it.excluded(tv)) null else it.toPreview(tv) } } }.awaitAll()
        }.filterNotNull()
        return items to null
    }

    private suspend fun fetchNetflixTop10(): SavedRanking? {
        val body = runCatching { httpGetText("https://www.netflix.com/tudum/top10/data/all-weeks-global.tsv") }.getOrNull() ?: return null
        val lines = body.lineSequence().drop(1).map { it.split('\t') }.filter { it.size >= 4 }.toList()
        val week = lines.maxOfOrNull { it[0] } ?: return null
        val latest = lines.filter { it[0] == week }
        val lists = HashMap<String, List<String>>()
        for (category in listOf("Films (English)", "TV (English)", "Films (Non-English)", "TV (Non-English)")) {
            val tv = category.startsWith("TV")
            val rows = latest.filter { it[1] == category }.sortedBy { it[2].toIntOrNull() ?: 99 }
            lists[category] = coroutineScope {
                rows.map { row -> async { matchTitle(row[3], tv) } }.awaitAll()
            }.filterNotNull().distinct()
        }
        return SavedRanking(week, CoreClock.nowMs(), lists)
    }

    /** The TMDB title a ranking names: an exact name match first, else TMDB's best guess when it is popular enough. */
    private suspend fun matchTitle(name: String, tv: Boolean): String? {
        val results = (ExploreTmdb.get(if (tv) "search/tv" else "search/movie", mapOf("query" to name))?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun norm(s: String?) = s.orEmpty().lowercase().filter { it.isLetterOrDigit() }
        val exact = results.filter { norm(it.str("title") ?: it.str("name")) == norm(name) || norm(it.str("original_title") ?: it.str("original_name")) == norm(name) }
        val best = (exact.ifEmpty { results.take(1) }).maxByOrNull { it.double("popularity") ?: 0.0 } ?: return null
        return (if (tv) "tv:" else "movie:") + (best.int("id") ?: return null)
    }

    // --------------------------------------------------------------------------------------------- Hero

    /** The page's featured titles: recent originals (or the page's own popular titles), with logos and clean artwork. */
    suspend fun heroes(ctx: HubContext, page: HubPage, profile: HubProfileSource?, count: Int, seed: Int): List<HubHeroItem> {
        if (!ctx.available) return emptyList()
        val p = ctx.provider
        val recentMovie = mapOf("primary_release_date.gte" to "{DAYS:-730}", "vote_count.gte" to "40")
        val recentTv = mapOf("first_air_date.gte" to "{DAYS:-1460}", "vote_count.gte" to "30")
        val brand = page.brandId?.let { id -> p.brands.firstOrNull { it.id == id } }
        val studios = p.originalCompanies.takeIf { it.isNotEmpty() }?.let { mapOf("with_companies" to it.joinToString("|")) }
        val networks = p.originalNetworks.takeIf { it.isNotEmpty() }?.let { mapOf("with_networks" to it.joinToString("|")) }
        // A title is badged an Original only when it came from the service's own studio / network query.
        val (movieQ, tvQ) = when {
            brand != null -> ProviderRowLibrary.brandMovie(brand, mapOf("vote_count.gte" to "80")) to ProviderRowLibrary.brandTv(brand, mapOf("vote_count.gte" to "40"))
            page.kind == HubPageKind.Movies -> recentMovie + studios.orEmpty() to null
            page.kind == HubPageKind.Shows -> null to recentTv + networks.orEmpty()
            page.kind == HubPageKind.Kids -> mapOf("with_genres" to "10751", "certification_country" to "US", "certification.lte" to "PG", "vote_count.gte" to "300") to mapOf("with_genres" to "10762")
            else -> recentMovie + studios.orEmpty() to recentTv + networks.orEmpty()
        }
        val plainPage = brand == null && page.kind != HubPageKind.Kids
        val movieOriginal = plainPage && studios != null
        val tvOriginal = plainPage && networks != null
        val originals = HashSet<String>()
        val pool = coroutineScope {
            val m = movieQ?.let { async { discover(ctx, false, it, 1).items } }
            val t = tvQ?.let { async { discover(ctx, true, it, 1).items } }
            val movies = m?.await().orEmpty()
            val shows = t?.await().orEmpty()
            if (movieOriginal) movies.forEach { originals += ref(it) }
            if (tvOriginal) shows.forEach { originals += ref(it) }
            interleave(movies, shows)
        }.filter { it.banner != null }
            .filterNot { profile?.isWatched(ref(it)) == true }
            .let { list -> if (list.size < count) list + discover(ctx, false, emptyMap(), 1).items.filter { it.banner != null } else list }
            .distinctBy { ref(it) }
        val start = if (pool.isEmpty()) 0 else ((seed % minOf(pool.size, 8)) + minOf(pool.size, 8)) % minOf(pool.size, 8)
        val picks = (pool.drop(start) + pool.take(start)).take(count)
        return coroutineScope { picks.map { async { heroOf(ctx, it, ref(it) in originals) } }.awaitAll() }
    }

    fun ref(item: MetaPreview): String = (if (item.type == "series") "tv:" else "movie:") + item.id.removePrefix("tmdb:")

    private suspend fun heroOf(ctx: HubContext, item: MetaPreview, original: Boolean): HubHeroItem =
        heroFor(item, item.id.removePrefix("tmdb:"), original)

    /**
     * A hero for any title (Home in a service's style): the title's own logo, a poster and a backdrop without text. [tmdbId] is
     * the title's TMDB id; the returned item keeps [item] as it is, so opening it goes where the title would have gone anyway.
     */
    suspend fun heroFor(item: MetaPreview, tmdbId: String, original: Boolean = false): HubHeroItem {
        val tv = item.type == "series" || item.type == "tv"
        val id = tmdbId
        val images = ExploreTmdb.get(if (tv) "tv/$id/images" else "movie/$id/images", mapOf("include_image_language" to "en,null"))
        fun JsonObject.list(key: String) = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val logo = images?.list("logos")?.filter { it.str("iso_639_1") == "en" }?.maxByOrNull { (it.double("vote_average") ?: 0.0) * 10 + (it.int("width") ?: 0) / 1000.0 }?.str("file_path")
        val cleanPoster = images?.list("posters")?.filter { it.str("iso_639_1") == null }?.maxByOrNull { it.double("vote_average") ?: 0.0 }?.str("file_path")
        val backdrop = images?.list("backdrops")?.filter { it.str("iso_639_1") == null }?.maxByOrNull { it.double("vote_average") ?: 0.0 }?.str("file_path")
        return HubHeroItem(
            preview = item,
            ref = (if (tv) "tv:" else "movie:") + id,
            logoUrl = logo?.let { "https://image.tmdb.org/t/p/w500$it" },
            portraitUrl = cleanPoster?.let { "https://image.tmdb.org/t/p/w780$it" } ?: item.poster,
            backdropUrl = backdrop?.let { "https://image.tmdb.org/t/p/w1280$it" } ?: item.banner?.replace("/w780/", "/w1280/"),
            tags = item.genres.take(3),
            isOriginal = original,
            overview = item.description,
        )
    }

    // --------------------------------------------------------------------------------------------- Brand logos

    /** The logo of a brand tile, from TMDB's company or network record. */
    suspend fun brandLogo(brand: HubBrand): String? {
        val obj = when {
            brand.logoNetwork != null -> ExploreTmdb.get("network/${brand.logoNetwork}")
            brand.logoCompany != null -> ExploreTmdb.get("company/${brand.logoCompany}")
            else -> null
        } ?: return null
        return obj.str("logo_path")?.let { "https://image.tmdb.org/t/p/w300$it" }
    }

    // --------------------------------------------------------------------------------------------- Saved pages

    @Serializable
    private data class SnapItem(
        val id: String, val type: String, val name: String, val poster: String? = null, val banner: String? = null,
        val date: String? = null, val popularity: Double? = null, val language: String? = null, val genres: List<String> = emptyList(),
        val overview: String? = null,
    )

    @Serializable
    private data class SnapRow(val id: String, val title: String, val subtitle: String? = null, val items: List<SnapItem>)

    @Serializable
    private data class Snapshot(val savedAtMs: Long, val rows: List<SnapRow>)

    private fun MetaPreview.snap() = SnapItem(id, type, name, poster, banner, rawReleaseDate, popularity, language, genres.take(3), description?.take(240))
    private fun SnapItem.preview() = MetaPreview(
        id = id, type = type, name = name, poster = poster, rawPosterUrl = poster, banner = banner, rawReleaseDate = date,
        releaseInfo = date?.take(4), popularity = popularity, language = language, genres = genres, description = overview,
    )

    // "page3": copies saved while rows still carried captions are left behind.
    private fun snapKey(ctx: HubContext, page: HubPage) = "page3:${ctx.provider.id.key}:${ctx.region}:${page.key}"

    /** The last good copy of a page's first rows, so it opens instantly. Rows that came back empty are never saved over good ones. */
    fun saveSnapshot(ctx: HubContext, page: HubPage, rows: List<HubRowResult>) {
        val good = rows.filter { it.items.isNotEmpty() && it.def.personal == null }.take(14)
        if (good.size < 3) return
        val snap = Snapshot(CoreClock.nowMs(), good.map { r -> SnapRow(r.def.id, r.title, r.subtitle, r.items.take(20).map { it.snap() }) })
        CoreKeyValue.putString(STORE, snapKey(ctx, page), json.encodeToString(Snapshot.serializer(), snap))
    }

    /** The saved rows by row id, with their saved titles. */
    fun loadSnapshot(ctx: HubContext, page: HubPage): Map<String, Triple<String, String?, List<MetaPreview>>> {
        val raw = CoreKeyValue.getString(STORE, snapKey(ctx, page)) ?: return emptyMap()
        val snap = runCatching { json.decodeFromString(Snapshot.serializer(), raw) }.getOrNull() ?: return emptyMap()
        return snap.rows.associate { it.id to Triple(it.title, it.subtitle, it.items.map { i -> i.preview() }) }
    }

    /** The day-stable seed that turns the long tail and the hero. */
    fun daySeed(provider: StreamingProvider): Int {
        val day = HubDates.dayNumber(CoreClock.todayIsoDate())
        return day + provider.id.ordinal * 7
    }

    fun month(): Int = CoreClock.todayIsoDate().substring(5, 7).toIntOrNull() ?: 1

    /** The JSON object of a details response, for callers that need more than a preview. */
    internal fun parse(text: String): JsonObject? = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
}

/** TMDB genre names to ids, for the profile's favourite genres. Films and series use different ids for some genres. */
internal object HubGenres {
    private val TV_ONLY = setOf(10759, 10762, 10763, 10764, 10765, 10766, 10767, 10768)
    private val movie = ExploreTmdb.GENRE_NAMES.filterKeys { it !in TV_ONLY }.entries.associate { it.value to it.key }
    private val tvAliases = mapOf(
        "Action" to 10759, "Adventure" to 10759, "Action & Adventure" to 10759, "Science Fiction" to 10765, "Fantasy" to 10765,
        "Sci-Fi & Fantasy" to 10765, "War" to 10768, "War & Politics" to 10768, "Comedy" to 35, "Drama" to 18, "Crime" to 80,
        "Mystery" to 9648, "Animation" to 16, "Documentary" to 99, "Family" to 10751, "Western" to 37, "Reality" to 10764, "Kids" to 10762,
        "Romance" to 18, "Thriller" to 80, "Horror" to 9648, "History" to 18, "Music" to 99,
    )

    fun movieId(name: String): Int? = movie[name] ?: when (name) {
        "Action & Adventure" -> 28; "Sci-Fi & Fantasy" -> 878; "War & Politics" -> 10752; "Kids" -> 10751; else -> null
    }

    fun tvId(name: String): Int? = tvAliases[name]
}

/** Date tokens in row queries, and the little date arithmetic they need (no date library in shared code). */
object HubDates {
    /** "{TODAY}" and "{DAYS:-90}" in [value], filled in for today. */
    fun expand(value: String): String {
        if (!value.contains('{')) return value
        val today = CoreClock.todayIsoDate()
        var out = value.replace("{TODAY}", today)
        val re = Regex("\\{DAYS:(-?\\d+)\\}")
        out = re.replace(out) { m -> shift(today, m.groupValues[1].toInt()) }
        return out
    }

    /** Days since 1970-01-01 for an ISO date. */
    fun dayNumber(iso: String): Int {
        val y = iso.take(4).toIntOrNull() ?: 1970
        val m = iso.substring(5, 7).toIntOrNull() ?: 1
        val d = iso.substring(8, 10).toIntOrNull() ?: 1
        val yy = if (m <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    fun fromDayNumber(z0: Int): String {
        val z = z0 + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + (if (mp < 10) 3 else -9)
        val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }

    fun shift(iso: String, days: Int): String = fromDayNumber(dayNumber(iso) + days)

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "Nov 29, 2026" for an ISO date. */
    fun pretty(iso: String): String {
        val m = iso.substring(5, 7).toIntOrNull() ?: return iso
        return "${MONTHS[(m - 1).coerceIn(0, 11)]} ${iso.substring(8, 10).trimStart('0')}, ${iso.take(4)}"
    }
}

/** Keeps the top of a page varied: a title already near the front of an earlier row moves to the back of a later one. */
object HubDiversity {
    /** [items] with the ones in [shownUpFront] moved to the end. Rankings and franchises keep their order. */
    fun spread(def: HubRowDef, items: List<MetaPreview>, shownUpFront: Set<String>): List<MetaPreview> {
        if (def.ranking != null || def.family == HubFamily.Franchise || def.personal == PersonalKind.ContinueWatching) return items
        val (fresh, repeat) = items.partition { (it.type + ":" + it.id) !in shownUpFront }
        return fresh + repeat
    }

    /** The keys a row shows before scrolling, which later rows avoid repeating. */
    fun front(items: List<MetaPreview>, count: Int = 8): List<String> = items.take(count).map { it.type + ":" + it.id }
}
