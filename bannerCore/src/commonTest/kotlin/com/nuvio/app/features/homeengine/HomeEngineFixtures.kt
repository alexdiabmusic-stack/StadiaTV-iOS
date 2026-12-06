package com.nuvio.app.features.homeengine

import com.nuvio.app.features.discovery.IsoDates
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.HomeSignals
import com.nuvio.app.features.recommendations.PersonalRow
import com.nuvio.app.features.recommendations.PersonalRowKind
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.recommendations.TitleMeta
import com.nuvio.app.features.recommendations.ViewingEvidence
import com.nuvio.app.features.tmdb.TmdbRuntime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Test fixtures: a fake TMDB that answers list, discover and details requests from the verified seed registry (448 real
 * titles with their real genres, dates, votes and runtimes), and the eight simulated profiles of the spec (section 26).
 */
object HomeFixtures {
    const val TODAY = "2026-12-04"
    val titles: List<SeedTitle> = HomeRegistryData.titles

    fun msOf(date: String, hour: Int = 20): Long = (IsoDates.epochDay(date)!! * 86_400_000L) + hour * 3_600_000L

    fun meta(t: SeedTitle): TitleMeta {
        val poster = t.poster?.let { "https://image.tmdb.org/t/p/w500$it" }
        return TitleMeta(
            tmdbId = t.tmdbId, tv = t.tv, name = t.name, genres = t.genres, language = t.language, releaseDate = t.date,
            voteAverage = t.voteAverage, voteCount = t.voteCount, popularity = t.popularity,
            preview = MetaPreview(id = "tmdb:${t.tmdbId}", type = if (t.tv) "series" else "movie", name = t.name, poster = poster, banner = t.backdrop?.let { "https://image.tmdb.org/t/p/w780$it" }, rawReleaseDate = t.date),
            runtime = t.runtime.takeIf { it > 0 }, status = t.status, seasons = t.seasons.takeIf { it > 0 }, originCountries = t.countries, seriesType = t.seriesType,
        )
    }

    // -------------------------------------------------------------------------------------------- Fake TMDB

    private fun json(t: SeedTitle): JsonObject = buildJsonObject {
        put("id", t.tmdbId)
        put(if (t.tv) "name" else "title", t.name)
        t.poster?.let { put("poster_path", it) }
        t.backdrop?.let { put("backdrop_path", it) }
        put("genre_ids", JsonArray(t.genres.map { JsonPrimitive(it) }))
        t.date?.let { put(if (t.tv) "first_air_date" else "release_date", it) }
        put("vote_average", t.voteAverage); put("vote_count", t.voteCount); put("popularity", t.popularity)
        t.language?.let { put("original_language", it) }
        if (t.tv) put("origin_country", JsonArray(t.countries.map { JsonPrimitive(it) }))
        put("overview", t.overview)
    }

    private fun details(t: SeedTitle, lastEpisode: Triple<String, Int, Int>?): JsonObject {
        val base = json(t).toMutableMap()
        if (t.runtime > 0) base[if (t.tv) "episode_run_time" else "runtime"] = if (t.tv) JsonArray(listOf(JsonPrimitive(t.runtime))) else JsonPrimitive(t.runtime)
        t.status?.let { base["status"] = JsonPrimitive(it) }
        if (t.tv) {
            base["number_of_seasons"] = JsonPrimitive(t.seasons)
            t.seriesType?.let { base["type"] = JsonPrimitive(it) }
            lastEpisode?.let { (date, s, e) ->
                base["last_episode_to_air"] = buildJsonObject { put("air_date", date); put("season_number", s); put("episode_number", e) }
            }
        }
        return JsonObject(base)
    }

    /** Keys of the seeds of every definition whose keyword rule names one of [keywordIds]. */
    fun themedTitles(keywordIds: Set<Int>): Set<String> = HomeRowRegistry.definitions.filter { d ->
        (d.sources + d.fallback).filterIsInstance<CandidateSource.Discover>().any { s ->
            s.keywords?.let { r -> KeywordRegistry.ids(r.anyOf + r.allOf).any { it in keywordIds } } == true
        }
    }.flatMap { d -> d.sources.filterIsInstance<CandidateSource.Curated>().flatMap { HomeRegistryData.seeds[it.seedList].orEmpty() } }.toSet()

    class FakeTmdb(private val airing: Map<Int, Triple<String, Int, Int>> = emptyMap()) {
        var requests = 0
            private set
        val endpoints = ArrayList<String>()

        suspend fun respond(url: String): TransportResult {
            requests++
            val path = url.substringAfter("/3/").substringBefore("?")
            endpoints += path
            val q = url.substringAfter("?", "").split("&").filter { it.contains("=") }.associate { it.substringBefore("=") to it.substringAfter("=") }
            val page = q["page"]?.toIntOrNull() ?: 1
            val segments = path.split("/")
            if (segments.size == 2 && (segments[0] == "movie" || segments[0] == "tv") && segments[1].toIntOrNull() != null) {
                val tv = segments[0] == "tv"
                val t = titles.firstOrNull { it.tv == tv && it.tmdbId == segments[1].toInt() } ?: return TransportResult(404, null)
                return TransportResult(200, details(t, airing[t.tmdbId]).toString())
            }
            val tv: Boolean? = when {
                path.endsWith("/tv") || path.startsWith("tv/") || path == "trending/tv/week" -> true
                path.endsWith("/movie") || path.startsWith("movie/") || path == "trending/movie/week" -> false
                else -> null
            }
            var list = titles.filter { tv == null || it.tv == tv }
            fun ints(v: String) = v.split(',', '|').mapNotNull { it.toIntOrNull() }
            // The registry has no per-title keywords, so a keyword query is answered with the verified titles of the rows that
            // use one of those keywords (what TMDB's keyword tags would mostly return), never with every title.
            q["with_keywords"]?.let { v -> val themed = themedTitles(ints(v).toSet()); list = list.filter { it.key in themed } }
            q["with_genres"]?.let { v -> list = if ('|' in v) list.filter { t -> ints(v).any { it in t.genres } } else list.filter { t -> t.genres.containsAll(ints(v)) } }
            q["without_genres"]?.let { v -> list = list.filter { t -> ints(v).none { it in t.genres } } }
            q["with_original_language"]?.let { v -> list = list.filter { it.language in v.split('|') } }
            q["with_origin_country"]?.let { v -> list = list.filter { t -> t.countries.any { it in v.split('|') } } }
            q["vote_count.gte"]?.toIntOrNull()?.let { v -> list = list.filter { it.voteCount >= v } }
            q["vote_average.gte"]?.toDoubleOrNull()?.let { v -> list = list.filter { it.voteAverage >= v } }
            q["with_runtime.gte"]?.toIntOrNull()?.let { v -> list = list.filter { it.runtime == 0 || it.runtime >= v } }
            q["with_runtime.lte"]?.toIntOrNull()?.let { v -> list = list.filter { it.runtime == 0 || it.runtime <= v } }
            listOf("primary_release_date", "release_date", "first_air_date", "air_date").forEach { k ->
                q["$k.gte"]?.let { v -> list = list.filter { (it.date ?: "") >= v } }
                q["$k.lte"]?.let { v -> list = list.filter { (it.date ?: "9999") <= v } }
            }
            list = when (q["sort_by"]) {
                "vote_count.desc" -> list.sortedByDescending { it.voteCount }
                "vote_average.desc" -> list.sortedByDescending { it.voteAverage }
                "primary_release_date.desc", "first_air_date.desc" -> list.sortedByDescending { it.date }
                else -> list.sortedByDescending { it.popularity }
            }
            val pageItems = list.drop((page - 1) * 20).take(20)
            val body = buildJsonObject {
                put("page", page)
                put("total_pages", (list.size + 19) / 20)
                put("results", JsonArray(pageItems.map { t -> JsonObject(json(t) + (if (tv == null) mapOf("media_type" to JsonPrimitive(if (t.tv) "tv" else "movie")) else emptyMap())) }))
            }
            return TransportResult(200, body.toString())
        }
    }

    // -------------------------------------------------------------------------------------------- Profiles

    enum class Profile { SciFi, Sitcom, Horror, Family, Cinema, Anime, Franchise, New }

    private fun pick(n: Int, predicate: (SeedTitle) -> Boolean): List<SeedTitle> =
        titles.filter(predicate).sortedByDescending { it.voteCount }.take(n)

    fun historyFor(profile: Profile, nowMs: Long): List<Pair<ViewingEvidence, TitleMeta>> {
        val day = 86_400_000L
        val chosen: List<SeedTitle> = when (profile) {
            Profile.SciFi -> pick(16) { !it.tv && 878 in it.genres && 27 !in it.genres }
            Profile.Sitcom -> pick(12) { it.tv && 35 in it.genres && 16 !in it.genres }
            Profile.Horror -> pick(16) { !it.tv && 27 in it.genres }
            Profile.Family -> pick(14) { !it.tv && (10751 in it.genres || 16 in it.genres) && it.genres.none { g -> g in setOf(27, 53, 80) } }
            Profile.Cinema -> pick(16) { !it.tv && 18 in it.genres && ((it.year in 1940..1985) || (it.language != "en")) }
            Profile.Anime -> pick(10) { 16 in it.genres && it.language == "ja" }
            Profile.Franchise -> {
                val members = UniverseRegistry.all.flatMap { it.members }.toSet()
                (titles.filter { it.key in members } + pick(10) { !it.tv && 12 in it.genres && 28 in it.genres }).distinctBy { it.key }.take(18)
            }
            Profile.New -> emptyList()
        }
        return chosen.mapIndexed { i, t ->
            val last = nowMs - (i * 9L + 2) * day - 2 * 3_600_000L
            val rating = when { i < 3 -> 10; i < 7 -> 8; else -> null }
            val e = if (t.tv) {
                ViewingEvidence(t.tmdbId, true, t.name, episodesWatched = 18 + i, seriesCompleted = i % 3 == 0, rating = rating, lastActivityEpochMs = last,
                    activityEpochMs = (0 until 6).map { last - it * day })
            } else {
                ViewingEvidence(t.tmdbId, false, t.name, finishedMovie = true, rating = rating, lastActivityEpochMs = last, activityEpochMs = listOf(last))
            }
            e to meta(t)
        }
    }

    /** A recommendation build as the engine would receive it: the history, seeds with TMDB-like recommendations, a scored pool. */
    fun recommendationsFor(profile: Profile, profileId: Int, nowMs: Long): RecommendationState {
        val history = historyFor(profile, nowMs)
        if (history.isEmpty()) return RecommendationState(profileId = profileId, loaded = true, homeSignals = HomeSignals(builtAtMs = nowMs))
        val seen = history.map { it.second.key }.toSet()
        fun similar(m: TitleMeta, n: Int) = titles.filter { it.key !in seen && it.tv == m.tv && it.genres.intersect(m.genres.toSet()).size >= 2 }
            .sortedByDescending { it.voteCount }.take(n).map(::meta)
        val seeds = history.take(5).map { it.second to similar(it.second, 14) }
        val pool = seeds.flatMap { it.second }.distinctBy { it.key }.mapIndexed { i, m -> m to (1.0 - i * 0.01).coerceAtLeast(0.2) }
        val main = pool.take(20).mapNotNull { it.first.preview }
        val missed = pool.drop(20).take(12).mapNotNull { it.first.preview }
        return RecommendationState(
            profileId = profileId, isPersonal = true, items = main, loaded = true,
            rows = listOf(PersonalRow(PersonalRowKind.MightHaveMissed, PersonalRowKind.MightHaveMissed.title, missed)),
            homeSignals = HomeSignals(history = history, seedRecommendations = seeds, pool = pool, excluded = seen, builtAtMs = nowMs),
        )
    }

    fun engine(fake: FakeTmdb, store: EngineStore = MemoryEngineStore(), clock: () -> Long = { msOf(TODAY) }): Pair<HomeEngine, TmdbRequestScheduler> {
        TmdbRuntime.apiKey = { "test-key" }
        val scheduler = TmdbRequestScheduler(clock = clock, transport = { fake.respond(it) })
        val provider = TmdbHomeCandidateProvider(scheduler, availability = { _, _ -> true to null })
        val engine = HomeEngine(
            provider, scheduler, RecommendationFeedbackStore(store), HomeExposureTracker(store), HomeSnapshotCache(store), clock,
            rebuildAfterFeedback = false,
        )
        return engine to scheduler
    }

    fun inputs(profile: Profile, profileId: Int, date: String = TODAY, hour: Int = 20): HomeEngineInputs =
        HomeEngineInputs(profileId, recommendationsFor(profile, profileId, msOf(date, hour)), today = date, hour = hour)

    fun genreName(id: Int): String = ExploreTmdb.GENRE_NAMES[id] ?: id.toString()
}
