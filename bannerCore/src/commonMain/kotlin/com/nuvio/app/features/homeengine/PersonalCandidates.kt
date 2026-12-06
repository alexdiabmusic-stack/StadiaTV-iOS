package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.ExploreTmdb.int
import com.nuvio.app.features.explore.ExploreTmdb.str
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.HomeSignals
import com.nuvio.app.features.recommendations.PersonalRowKind
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.recommendations.TitleMeta
import com.nuvio.app.features.recommendations.ViewingEvidence
import kotlinx.serialization.json.JsonObject

/** A TMDB GET through the engine's scheduler: endpoint, query, how long an answer may be reused. */
fun interface TmdbFetch {
    suspend fun get(endpoint: String, query: Map<String, String>, ttlMs: Long): JsonObject?
}

/** What personal rows are built from: the last recommendation build, the profile's feedback, today. */
data class PersonalInput(
    val signals: HomeSignals?,
    val recommendations: RecommendationState?,
    val taste: ProfileTaste,
    val today: String,
    val nowMs: Long,
    val feedback: List<TitleFeedback> = emptyList(),
)

/**
 * Rows 13-32 (spec 7): every candidate and every label comes from what the profile actually did. Most rows reuse the
 * recommendation build ([HomeSignals]) and cost no requests; New Episodes, New Seasons, Favourite Decade and Favourite Studios
 * ask TMDB a little (cached).
 */
object PersonalCandidates {
    private const val DAY_MS = 86_400_000L
    private const val HOUR_MS = 3_600_000L

    // ------------------------------------------------------------------------------------------------ Taste input

    /** The profile's history as taste interactions (spec 4.1), merged per title, plus title feedback. */
    fun interactionsFromHistory(
        history: List<Pair<ViewingEvidence, TitleMeta>>,
        feedback: List<TitleFeedback> = emptyList(),
        useRatings: Boolean = true,
    ): List<TasteInteraction> {
        val out = ArrayList<TasteInteraction>()
        val byKey = history.associate { it.second.key to it.second }
        for ((e, m) in history.distinctBy { it.second.key }) {
            val facts = facts(m)
            val last = e.lastActivityEpochMs
            val rating = e.rating
            if (useRatings && rating != null) {
                when {
                    rating >= 10 -> out += TasteInteraction(InteractionKind.Love, facts, last)
                    rating >= 8 -> out += TasteInteraction(InteractionKind.HighRating, facts, last)
                    rating <= 4 -> out += TasteInteraction(InteractionKind.Dislike, facts, last)
                }
            }
            if (!e.tv && e.finishedMovie) {
                val times = e.activityEpochMs.ifEmpty { listOf(last) }.distinct().sorted()
                out += TasteInteraction(InteractionKind.CompletedMovie, facts, times.first())
                if (times.size >= 2) out += TasteInteraction(InteractionKind.Rewatched, facts, times.last())
            }
            if (e.tv) {
                if (e.seriesCompleted) out += TasteInteraction(InteractionKind.CompletedSeason, facts, last)
                if (e.episodesWatched > 0) out += TasteInteraction(InteractionKind.CompletedEpisode, facts, last, count = e.episodesWatched)
                // Each episode's own time is what the day-part habits are learned from (weight is spread by the count above).
            }
            val fraction = e.inProgressFraction ?: 0f
            if (!e.watched && fraction >= 0.15f) out += TasteInteraction(InteractionKind.MeaningfulSession, facts, last)
            if (e.saved) out += TasteInteraction(InteractionKind.Watchlist, facts, e.savedAtEpochMs ?: last)
        }
        feedback.forEach { f ->
            val kind = when (f.kind) {
                TitleFeedbackKind.MoreLikeThis -> InteractionKind.MoreLikeThis
                TitleFeedbackKind.NotInterested -> InteractionKind.NotInterested
                else -> return@forEach
            }
            val known = byKey[f.key]
            val facts = known?.let(::facts) ?: TitleFacts(f.key, f.name, CanonicalId.isTv(f.key), genres = f.genres, keywords = f.keywords)
            out += TasteInteraction(kind, facts, f.atMs)
        }
        return out
    }

    fun facts(m: TitleMeta): TitleFacts = TitleFacts(
        key = m.key, name = m.name, tv = m.tv, genres = m.genres, keywords = m.keywords, cast = m.cast.map { it.id },
        creators = m.creators.map { it.id }, studios = m.companies, language = m.language, year = m.year,
        franchise = UniverseRegistry.universeOf(m.key, m.collectionId)?.id ?: m.collectionId?.let { "coll:$it" },
        runtime = m.runtime,
    )

    // ------------------------------------------------------------------------------------------------ Candidates

    fun fromMeta(m: TitleMeta, today: String, label: String? = null, reason: String? = null, personalScore: Double? = null): HomeCandidate? {
        val preview = m.preview ?: return null
        return HomeCandidate(
            key = m.key, tmdbId = m.tmdbId, tv = m.tv, name = m.name, preview = preview, genres = m.genres, keywords = m.keywords,
            language = m.language, originCountries = m.originCountries, releaseDate = m.releaseDate, voteAverage = m.voteAverage,
            voteCount = m.voteCount, popularity = m.popularity, runtime = m.runtime, status = m.status, seasons = m.seasons,
            seriesType = m.seriesType, companies = m.companies,
            franchise = UniverseRegistry.universeOf(m.key, m.collectionId)?.id ?: m.collectionId?.let { "coll:$it" },
            availability = availabilityOf(m.releaseDate, today), label = label, reason = reason, personalScore = personalScore,
        )
    }

    fun fromPreview(p: MetaPreview, today: String, label: String? = null): HomeCandidate? {
        val key = CanonicalId.ofTmdbPreview(p) ?: return null
        val tmdb = CanonicalId.tmdbId(key) ?: return null
        return HomeCandidate(
            key = key, tmdbId = tmdb, tv = CanonicalId.isTv(key), name = p.name, preview = p, releaseDate = p.rawReleaseDate,
            voteCount = p.voteCount ?: 0, popularity = p.popularity ?: 0.0, language = p.language,
            genres = p.genres.mapNotNull { name -> com.nuvio.app.features.explore.ExploreTmdb.GENRE_NAMES.entries.firstOrNull { it.value == name }?.key },
            availability = availabilityOf(p.rawReleaseDate, today), label = label,
        )
    }

    /** Released over two years ago counts as home-released; a newer one is checked by the provider before it is shown. */
    fun availabilityOf(date: String?, today: String): Availability = when {
        date.isNullOrBlank() -> Availability.ReleasedUnknown
        date > today -> Availability.Upcoming
        date < CuratedContentRegistry.minusYears(today, 2) -> Availability.ReleasedForHome
        else -> Availability.ReleasedUnknown
    }

    private fun monthsSince(ms: Long, nowMs: Long): Int = ((nowMs - ms) / (30 * DAY_MS)).toInt()

    /** Interleaves several ranked lists, so one seed or one person never fills a row. */
    private fun <T> roundRobin(lists: List<List<T>>, limit: Int): List<T> {
        val out = ArrayList<T>()
        var i = 0
        while (out.size < limit && lists.any { i < it.size }) {
            lists.forEach { l -> if (i < l.size && out.size < limit) out += l[i] }
            i++
        }
        return out
    }

    private fun excluded(input: PersonalInput): Set<String> = input.signals?.excluded.orEmpty()

    /** Candidates for one personal source. [fetch] is used only by the few sources that need fresh TMDB facts. */
    suspend fun build(source: PersonalSource, input: PersonalInput, fetch: TmdbFetch?): FetchedRow {
        val s = input.signals
        val recs = input.recommendations
        val today = input.today
        val now = input.nowMs
        val excl = excluded(input)
        val history = s?.history.orEmpty()
        fun row(kind: PersonalRowKind): FetchedRow {
            val r = recs?.rows?.firstOrNull { it.kind == kind } ?: return FetchedRow(emptyList())
            return FetchedRow(r.items.mapNotNull { fromPreview(it, today, r.labels[it.id]) })
        }
        return when (source) {
            PersonalSource.Recommended -> FetchedRow(recs?.items.orEmpty().mapNotNull { fromPreview(it, today, recs?.reasons?.get(it.id)) })
            PersonalSource.ForgottenWatchlist -> row(PersonalRowKind.ForgottenWatchlist)
            PersonalSource.CompleteFranchise -> row(PersonalRowKind.CompleteFranchise)
            PersonalSource.ContinueUniverse -> row(PersonalRowKind.ContinueUniverse)
            PersonalSource.FavouriteActors -> row(PersonalRowKind.FavouriteActors)
            PersonalSource.YouMightHaveMissed -> row(PersonalRowKind.MightHaveMissed)

            PersonalSource.BecauseYouWatched -> {
                // The strongest seed with enough fresh recommendations, named in the title.
                val pick = s?.seedRecommendations?.firstOrNull { (_, list) -> list.count { it.key !in excl && it.preview != null } >= 8 }
                    ?: return FetchedRow(emptyList())
                val (seed, list) = pick
                FetchedRow(
                    list.filter { it.key !in excl }.mapNotNull { fromMeta(it, today, reason = HomeExplanations.becauseYouWatched(seed.name)) },
                    subject = seed.name,
                )
            }

            PersonalSource.RecentRatings -> {
                val rated = history.filter { (e, _) -> (e.rating ?: 0) >= 8 }.sortedByDescending { it.first.lastActivityEpochMs }.take(4).map { it.second.key }.toSet()
                val lists = s?.seedRecommendations.orEmpty().filter { it.first.key in rated }.map { (_, l) -> l.filter { it.key !in excl } }
                FetchedRow(roundRobin(lists, 30).distinctBy { it.key }.mapNotNull { fromMeta(it, today, reason = HomeExplanations.similarToRated()) })
            }

            PersonalSource.MoreLikeFavourites -> {
                val loved = history.filter { (e, _) -> (e.rating ?: 0) >= 9 }.map { it.second.key }.toSet() +
                    input.feedback.filter { it.kind == TitleFeedbackKind.MoreLikeThis }.map { it.key }
                val lists = s?.seedRecommendations.orEmpty().filter { it.first.key in loved }.map { (_, l) -> l.filter { it.key !in excl } }
                FetchedRow(roundRobin(lists, 30).distinctBy { it.key }.mapNotNull { fromMeta(it, today) })
            }

            PersonalSource.FavouriteDirectors, PersonalSource.FavouriteCreators -> {
                val tv = source == PersonalSource.FavouriteCreators
                val lists = s?.creatorWork.orEmpty().values.map { (name, work) ->
                    work.filter { it.tv == tv && it.key !in excl && it.releasedBy(today) && it.voteCount >= 50 }
                        .sortedByDescending { it.voteCount }
                        .mapNotNull { fromMeta(it, today, label = if (tv) HomeExplanations.createdBy(name) else HomeExplanations.directedBy(name)) }
                }.filter { it.size >= 2 }
                FetchedRow(roundRobin(lists, 24).distinctBy { it.key })
            }

            PersonalSource.RediscoverFavourites -> FetchedRow(
                history.filter { (e, _) -> (e.rating ?: 0) >= 9 && e.watched && now - e.lastActivityEpochMs > 365 * DAY_MS }
                    .sortedByDescending { it.first.rating ?: 0 }
                    .mapNotNull { (e, m) -> fromMeta(m, today, label = HomeExplanations.ratedByYou((e.rating ?: 0) / 2.0)) },
            )

            PersonalSource.WatchItAgain -> FetchedRow(
                history.filter { (e, _) ->
                    !e.tv && e.finishedMovie && now - e.lastActivityEpochMs > 120 * DAY_MS && (e.rating ?: 0) !in 1..6 &&
                        (e.activityEpochMs.distinct().size >= 2 || (e.rating ?: 0) >= 8)
                }.filterNot { (e, _) -> (e.rating ?: 0) >= 9 && now - e.lastActivityEpochMs > 365 * DAY_MS }
                    .sortedByDescending { it.first.activityEpochMs.size * 10 + (it.first.rating ?: 0) }
                    .mapNotNull { (e, m) -> fromMeta(m, today, label = HomeExplanations.watchedAgo(monthsSince(e.lastActivityEpochMs, now))) },
            )

            PersonalSource.UnfinishedSeries -> FetchedRow(
                history.filter { (e, _) ->
                    e.tv && e.episodesWatched >= 2 && !e.seriesCompleted && (e.rating ?: 10) > 4 &&
                        now - e.lastActivityEpochMs in (45 * DAY_MS)..(3 * 365 * DAY_MS)
                }.sortedByDescending { it.first.episodesWatched }
                    .mapNotNull { (e, m) -> fromMeta(m, today, label = "${e.episodesWatched} episodes watched") },
            )

            PersonalSource.NextBinge -> FetchedRow(
                s?.pool.orEmpty().filter { (m, _) -> m.tv && m.key !in excl && m.voteCount >= 300 && m.voteAverage >= 7.4 }
                    .take(40).mapNotNull { (m, r) -> fromMeta(m, today, personalScore = r) },
            )

            PersonalSource.HiddenGemsForYou -> {
                val pool = s?.pool.orEmpty().filter { (m, _) -> m.key !in excl }
                val pops = pool.map { it.first.popularity }.sorted()
                val cut = pops.getOrNull(pops.size / 3) ?: 0.0
                FetchedRow(
                    pool.filter { (m, _) ->
                        m.popularity <= cut && m.voteCount in 100..4000 && BayesianQuality.score(m.voteAverage, m.voteCount, m.tv) >= 6.9
                    }.take(40).mapNotNull { (m, r) -> fromMeta(m, today, personalScore = r) },
                )
            }

            PersonalSource.TonightsPicks -> FetchedRow(
                s?.pool.orEmpty().filter { (m, _) -> !m.tv && m.key !in excl && m.voteCount >= 300 }
                    .take(40).mapNotNull { (m, r) -> fromMeta(m, today, personalScore = r) },
            )

            PersonalSource.FavouriteDecade -> favouriteDecade(input, fetch)
            PersonalSource.FavouriteStudios -> favouriteStudio(input, fetch)
            PersonalSource.BackOnYourRadar -> backOnRadar(input)
            PersonalSource.NewEpisodes, PersonalSource.NewSeasons -> airing(source, input, fetch)
        }
    }

    private suspend fun favouriteDecade(input: PersonalInput, fetch: TmdbFetch?): FetchedRow {
        val taste = input.taste
        val (decade, strength) = taste.decades.top(1).firstOrNull() ?: return FetchedRow(emptyList())
        // Only a real lean: the decade must clearly lead and the profile must have enough history to say so.
        if (strength < 0.6 || taste.evidenceTitles < 12 || decade >= (input.today.take(4).toInt() / 10) * 10) return FetchedRow(emptyList())
        val excl = excluded(input)
        val inDecade = (input.signals?.pool.orEmpty().map { it.first } + input.signals?.seedRecommendations.orEmpty().flatMap { it.second })
            .filter { m -> m.year?.let { it / 10 * 10 == decade } == true && m.key !in excl }
            .distinctBy { it.key }
        var requests = 0
        val discovered = if (inDecade.size >= 14 || fetch == null) emptyList() else {
            val genres = taste.genres.top(2).joinToString("|") { it.first.toString() }
            requests++
            val o = fetch.get(
                "discover/movie",
                mapOf(
                    "primary_release_date.gte" to "$decade-01-01", "primary_release_date.lte" to "${decade + 9}-12-31",
                    "sort_by" to "vote_count.desc", "vote_count.gte" to "500", "include_adult" to "false",
                    "with_genres" to genres, "without_keywords" to com.nuvio.app.features.explore.EXPLICIT_KEYWORDS,
                ),
                7 * 24 * HOUR_MS,
            )
            HomeJson.results(o).mapNotNull { HomeJson.candidate(it, false, input.today) }.filter { it.key !in excl }
        }
        val items = inDecade.mapNotNull { fromMeta(it, input.today) } + discovered
        return FetchedRow(items.distinctBy { it.key }, subject = "${decade}s", requests = requests)
    }

    private suspend fun favouriteStudio(input: PersonalInput, fetch: TmdbFetch?): FetchedRow {
        if (fetch == null) return FetchedRow(emptyList())
        val known = HomeRegistryData.studios.associateBy { it.tmdbId }
        val (studioId, strength) = input.taste.studios.top(6).firstOrNull { it.first in known } ?: return FetchedRow(emptyList())
        if (strength < 0.35) return FetchedRow(emptyList())
        val studio = known.getValue(studioId)
        val o = fetch.get(
            "discover/movie",
            mapOf("with_companies" to studioId.toString(), "sort_by" to "vote_count.desc", "vote_count.gte" to "200", "include_adult" to "false"),
            7 * 24 * HOUR_MS,
        )
        val excl = excluded(input)
        val items = HomeJson.results(o).mapNotNull { HomeJson.candidate(it, false, input.today) }
            .filter { it.key !in excl }.map { it.copy(label = HomeExplanations.fromStudio(studio.name), companies = listOf(studioId)) }
        return FetchedRow(items, subject = studio.name, requests = 1)
    }

    private fun backOnRadar(input: PersonalInput): FetchedRow {
        val today = input.today
        val todayDay = com.nuvio.app.features.discovery.IsoDates.epochDay(today) ?: return FetchedRow(emptyList())
        fun daysAgo(date: String?) = com.nuvio.app.features.discovery.IsoDates.epochDay(date?.take(10))?.let { todayDay - it }
        val items = input.signals?.history.orEmpty().filter { (e, _) -> e.saved && !e.started && (e.savedAtEpochMs ?: 0L) < input.nowMs - 45 * DAY_MS }
            .mapNotNull { (_, m) ->
                val released = daysAgo(m.releaseDate)
                val lastEp = m.lastEpisode
                when {
                    // A saved film that has come out since (released in the last four months).
                    !m.tv && released != null && released in 0..120 -> fromMeta(m, today, label = "Now available")
                    // A saved series with a season that started in the last two months.
                    m.tv && lastEp != null && lastEp.season >= 2 && (daysAgo(lastEp.airDate) ?: 999) in 0..60 ->
                        fromMeta(m, today, label = HomeExplanations.newSeason(lastEp.season))
                    else -> null
                }
            }
        return FetchedRow(items)
    }

    /**
     * New Episodes and New Seasons for the series the profile follows: a light, cached series lookup (12 h) for up to twelve
     * series watched in the last six months.
     */
    private suspend fun airing(source: PersonalSource, input: PersonalInput, fetch: TmdbFetch?): FetchedRow {
        if (fetch == null) return FetchedRow(emptyList())
        val today = input.today
        val todayDay = com.nuvio.app.features.discovery.IsoDates.epochDay(today) ?: return FetchedRow(emptyList())
        val followed = input.signals?.history.orEmpty().filter { (e, _) ->
            e.tv && (e.episodesWatched >= 2 || (e.inProgressFraction ?: 0f) > 0f) && (e.rating ?: 10) > 4 &&
                input.nowMs - e.lastActivityEpochMs < 180 * DAY_MS
        }.sortedByDescending { it.first.lastActivityEpochMs }.take(12)
        var requests = 0
        val out = ArrayList<HomeCandidate>()
        for ((e, m) in followed) {
            requests++
            val o = fetch.get("tv/${m.tmdbId}", emptyMap(), 12 * HOUR_MS) ?: continue
            val last = o["last_episode_to_air"] as? JsonObject ?: continue
            val season = last.int("season_number") ?: continue
            val episode = last.int("episode_number") ?: continue
            val aired = com.nuvio.app.features.discovery.IsoDates.epochDay(last.str("air_date")) ?: continue
            val age = todayDay - aired
            val base = fromMeta(m, today) ?: continue
            when (source) {
                PersonalSource.NewEpisodes -> if (age in 0..10 && !(episode == 1 && season >= 2 && e.episodesWatched == 0)) {
                    val code = "S$season · E$episode"
                    val still = last.str("still_path")?.let { "https://image.tmdb.org/t/p/w780$it" }
                    out += base.copy(
                        key = CanonicalId.episode(m.tmdbId, season, episode),
                        label = HomeExplanations.newEpisode(code), season = season, episode = episode,
                        preview = base.preview.copy(banner = still ?: base.preview.banner),
                        availability = Availability.ReleasedForHome,
                    )
                }
                PersonalSource.NewSeasons -> if (season >= 2 && episode <= 4 && age in 0..45) {
                    out += base.copy(label = HomeExplanations.newSeason(season), availability = Availability.ReleasedForHome)
                }
                else -> Unit
            }
        }
        return FetchedRow(out, requests = requests)
    }
}
