package com.nuvio.app.features.discovery

import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.explore.ExploreTmdb.int
import com.nuvio.app.features.explore.ExploreTmdb.str
import com.nuvio.app.features.recommendations.CandidateScoring
import com.nuvio.app.features.recommendations.TitleMeta
import com.nuvio.app.features.recommendations.TmdbRecommendationData
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.min

/** A title named in a search ("similar to Breaking Bad"), once found. */
data class TitleRef(val tv: Boolean, val tmdbId: Int, val name: String)

/** Everything a smart search asks of a metadata provider. TMDB in the app, a fake in tests. */
interface SmartSearchBackend {
    suspend fun personId(name: String): Int?
    suspend fun keywordId(name: String): Int?
    suspend fun companyId(name: String): Int?
    suspend fun titleRef(name: String, type: SearchMediaType?): TitleRef?
    suspend fun discover(tv: Boolean, params: Map<String, String>): List<TitleMeta>
    suspend fun recommendationsOf(ref: TitleRef): List<TitleMeta>
    suspend fun creditsOf(personId: Int, tv: Boolean): List<TitleMeta>
    suspend fun available(meta: TitleMeta): Boolean
}

/** What only the device knows: what has been watched and what is in the list. */
data class SmartSearchFilters(
    val isWatched: (TitleMeta) -> Boolean = { false },
    val isSaved: (TitleMeta) -> Boolean = { false },
)

data class SmartSearchResult(
    val items: List<TitleMeta>,
    /** Names the viewer typed that no provider could find, so the screen can say so instead of silently ignoring them. */
    val notFound: List<String> = emptyList(),
)

/**
 * Runs a parsed search ([SearchQueryParser]) against TMDB: names of people, keywords and companies are looked up, Discover is asked
 * for what it can answer, the filters it cannot (watched, saved, available now) are applied on the device, and the rest is ranked.
 * It never replaces an ordinary title search: the screen shows these as one more section and keeps the exact-title results.
 */
class SmartSearch(private val backend: SmartSearchBackend) {
    suspend fun run(parsed: ParsedSearch, filters: SmartSearchFilters = SmartSearchFilters(), limit: Int = 30): SmartSearchResult = coroutineScope {
        if (!parsed.isStructured) return@coroutineScope SmartSearchResult(emptyList())
        val notFound = ArrayList<String>()

        val people = parsed.people.map { name -> async { name to backend.personId(name) } }.awaitAll()
        val keywords = parsed.keywords.map { name -> async { name to backend.keywordId(name) } }.awaitAll()
        val companies = parsed.excluded.map { name -> async { name to backend.companyId(name) } }.awaitAll()
        val similar = parsed.similarTo
        val types = parsed.mediaType?.let { listOf(it) } ?: listOf(SearchMediaType.MOVIE, SearchMediaType.SERIES)
        val similarRef = similar?.let { backend.titleRef(it, parsed.mediaType) }

        people.filter { it.second == null }.forEach { notFound += it.first }
        keywords.filter { it.second == null }.forEach { notFound += it.first }
        companies.filter { it.second == null }.forEach { notFound += it.first }
        if (similar != null && similarRef == null) notFound += similar

        val personIds = people.mapNotNull { it.second }
        val keywordIds = keywords.mapNotNull { it.second }
        val companyIds = companies.mapNotNull { it.second }

        val found = types.map { type ->
            async {
                val tv = type == SearchMediaType.SERIES
                when {
                    // "Similar to X": its own recommendations, narrowed by everything else that was asked.
                    similarRef != null -> backend.recommendationsOf(similarRef).filter { it.tv == tv }.narrowedBy(parsed, type)
                    // TMDB cannot filter a series by who is in it, so the people's own credits are intersected.
                    personIds.isNotEmpty() && tv -> {
                        val lists = personIds.map { id -> async { backend.creditsOf(id, true).filter { it.tv } } }.awaitAll()
                        val common = lists.map { l -> l.map { it.key }.toSet() }.reduce { a, b -> a intersect b }
                        lists.first().filter { it.key in common }.distinctBy { it.key }.narrowedBy(parsed, type)
                    }
                    else -> {
                        val params = LinkedHashMap(SearchQueryParser.toDiscover(parsed, type).params)
                        if (keywordIds.isNotEmpty()) params["with_keywords"] = keywordIds.joinToString("|")
                        if (companyIds.isNotEmpty()) params["without_companies"] = companyIds.joinToString(",")
                        if (personIds.isNotEmpty()) params["with_people"] = personIds.joinToString(",")
                        // TMDB has already applied everything it understands.
                        backend.discover(tv, params)
                    }
                }
            }
        }.awaitAll().flatten().filter { it.preview != null }.distinctBy { it.key }

        // The filters only the device can answer.
        var items = found
        parsed.watched?.let { w -> items = items.filter { if (w == WatchedFilter.UNWATCHED) !filters.isWatched(it) else filters.isWatched(it) } }
        if (parsed.savedOnly) items = items.filter(filters.isSaved)

        items = items.sortedByDescending { score(it) }
        if (parsed.availableNow) {
            // Availability is a request per title, so only as many as could be shown are checked.
            val checked = items.take(limit * 2).map { m -> async { m to backend.available(m) } }.awaitAll()
            items = checked.filter { it.second }.map { it.first }
        }
        SmartSearchResult(items.take(limit), notFound.distinct())
    }

    private fun score(m: TitleMeta): Double = CandidateScoring.quality(m) + 0.002 * min(m.popularity, 200.0)

    /** The filters Discover would have applied, for lists that did not come from Discover (recommendations, credits). */
    private fun List<TitleMeta>.narrowedBy(parsed: ParsedSearch, type: SearchMediaType): List<TitleMeta> {
        val genreIds = SearchQueryParser.genreIdsFor(parsed.genres, type)
        return filter { m ->
            val year = m.year
            (genreIds.isEmpty() || genreIds.all { it in m.genres }) &&
                (parsed.yearFrom == null || (year != null && year >= parsed.yearFrom)) &&
                (parsed.yearTo == null || (year != null && year <= parsed.yearTo)) &&
                (parsed.minRating == null || (m.voteAverage >= parsed.minRating && m.voteCount >= 200))
        }
    }
}

/** [SmartSearchBackend] on TMDB, through the same cached client the rest of the app's discovery uses. */
object TmdbSmartSearchBackend : SmartSearchBackend {
    private suspend fun firstId(endpoint: String, name: String): Int? =
        ExploreTmdb.results(endpoint, mapOf("query" to name, "include_adult" to "false")).firstOrNull()?.int("id")

    override suspend fun personId(name: String) = firstId("search/person", name)
    override suspend fun keywordId(name: String) = firstId("search/keyword", name.replace('-', ' '))
    override suspend fun companyId(name: String) = firstId("search/company", name)

    override suspend fun titleRef(name: String, type: SearchMediaType?): TitleRef? {
        suspend fun find(tv: Boolean): Pair<TitleRef, Double>? {
            val hit = ExploreTmdb.results(if (tv) "search/tv" else "search/movie", mapOf("query" to name, "include_adult" to "false")).firstOrNull() ?: return null
            val id = hit.int("id") ?: return null
            val title = hit.str("title") ?: hit.str("name") ?: name
            val popularity = (hit["popularity"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            return TitleRef(tv, id, title) to popularity
        }
        val candidates = when (type) {
            SearchMediaType.MOVIE -> listOfNotNull(find(false))
            SearchMediaType.SERIES -> listOfNotNull(find(true))
            null -> listOfNotNull(find(false), find(true))
        }
        return candidates.maxByOrNull { it.second }?.first
    }

    override suspend fun discover(tv: Boolean, params: Map<String, String>) =
        TmdbRecommendationData.discover(tv, params + ("include_adult" to "false"))

    override suspend fun recommendationsOf(ref: TitleRef): List<TitleMeta> {
        val d = TmdbRecommendationData.details(ref.tv, ref.tmdbId) ?: return emptyList()
        return (d.recommendations + d.similar).distinctBy { it.key }
    }

    override suspend fun creditsOf(personId: Int, tv: Boolean): List<TitleMeta> {
        val c = TmdbRecommendationData.personCredits(personId) ?: return emptyList()
        return (c.cast.map { it.meta } + c.directed).filter { it.tv == tv }.distinctBy { it.key }
    }

    override suspend fun available(meta: TitleMeta) = TmdbRecommendationData.available(meta)
}
