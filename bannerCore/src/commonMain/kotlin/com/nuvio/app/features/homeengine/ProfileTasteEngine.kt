package com.nuvio.app.features.homeengine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/*
 * Phase 1: one evolving picture of a profile's interests, built from what the profile actually did. Every number below is a
 * starting value from the spec, kept in [InteractionWeights] / [DecayRules] so it can be tuned without code changes.
 */

/** What a profile did with a title (spec 4.1). Unfinished viewing is never a dislike; errors and previews are never recorded. */
enum class InteractionKind {
    Love, HighRating, Rewatched, CompletedMovie, CompletedSeason, CompletedEpisode, Favourite, Watchlist, MoreLikeThis,
    MeaningfulSession, OpenedDetails, Dislike, NotInterested,
}

/** Starting weights (spec 4.1). */
data class InteractionWeights(
    val weights: Map<InteractionKind, Double> = mapOf(
        InteractionKind.Love to 8.0, InteractionKind.HighRating to 6.0, InteractionKind.Rewatched to 5.0,
        InteractionKind.CompletedMovie to 4.0, InteractionKind.CompletedSeason to 4.0, InteractionKind.CompletedEpisode to 2.0,
        InteractionKind.Favourite to 5.0, InteractionKind.Watchlist to 2.0, InteractionKind.MoreLikeThis to 6.0,
        InteractionKind.MeaningfulSession to 1.0, InteractionKind.OpenedDetails to 0.25, InteractionKind.Dislike to -6.0,
        InteractionKind.NotInterested to -8.0,
    ),
    /** Episodes of one series count as at most this many "episode units" (sqrt growth), so a 150-episode sitcom stays a sitcom. */
    val maxEpisodeUnits: Double = 6.0,
) {
    operator fun get(kind: InteractionKind): Double = weights[kind] ?: 0.0
}

/** Half-lives in days (spec 4.2). Explicit likes and favourites do not decay. */
data class DecayRules(
    val recentHalfLifeDays: Double = 90.0,
    val longTermHalfLifeDays: Double = 365.0,
    val browsingHalfLifeDays: Double = 14.0,
    /** How the two horizons are blended into the affinity the ranking uses. */
    val recentShare: Double = 0.4,
) {
    fun decay(weight: Double, ageDays: Double, halfLife: Double): Double = weight * exp(-ln(2.0) * ageDays.coerceAtLeast(0.0) / halfLife)
}

/** The facts about a title that taste is learned from (all optional: a light record still teaches genres). */
data class TitleFacts(
    val key: String,
    val name: String,
    val tv: Boolean,
    val genres: List<Int> = emptyList(),
    val keywords: List<Int> = emptyList(),
    /** Billed cast, most prominent first. */
    val cast: List<Int> = emptyList(),
    /** Directors (films) or creators (series). */
    val creators: List<Int> = emptyList(),
    val studios: List<Int> = emptyList(),
    val language: String? = null,
    val year: Int? = null,
    val franchise: String? = null,
    val runtime: Int? = null,
)

/** One recorded interaction. [count] lets episodes of one series arrive as one record. */
data class TasteInteraction(
    val kind: InteractionKind,
    val facts: TitleFacts,
    val atEpochMs: Long,
    val count: Int = 1,
)

/** A normalised affinity vector: the strongest positive entry is 1.0, negatives down to -1.0. */
data class Affinity<K>(val values: Map<K, Double>) {
    operator fun get(key: K): Double = values[key] ?: 0.0
    fun top(n: Int): List<Pair<K, Double>> = values.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    val isEmpty: Boolean get() = values.none { it.value > 0 }

    /** Mean affinity of the keys present, positive part weighted more; 0 when none is known. */
    fun match(keys: Collection<K>): Double {
        if (keys.isEmpty() || values.isEmpty()) return 0.0
        val scores = keys.mapNotNull { values[it] }
        if (scores.isEmpty()) return 0.0
        val best = scores.max()
        return (0.6 * best + 0.4 * scores.average()).coerceIn(-1.0, 1.0)
    }

    companion object {
        fun <K> of(raw: Map<K, Double>): Affinity<K> {
            val maxPos = raw.values.filter { it > 0 }.maxOrNull() ?: 0.0
            val maxNeg = raw.values.filter { it < 0 }.minOrNull()?.let { -it } ?: 0.0
            val scale = maxOf(maxPos, maxNeg).takeIf { it > 0 } ?: return Affinity(emptyMap())
            return Affinity(raw.mapValues { (it.value / scale).coerceIn(-1.0, 1.0) }.filterValues { it != 0.0 })
        }
    }
}

/** The profile's taste across every dimension the spec lists (4), on two time horizons blended into one. */
data class ProfileTaste(
    val profileId: Int,
    val genres: Affinity<Int> = Affinity(emptyMap()),
    val keywords: Affinity<Int> = Affinity(emptyMap()),
    val people: Affinity<Int> = Affinity(emptyMap()),
    val creators: Affinity<Int> = Affinity(emptyMap()),
    val studios: Affinity<Int> = Affinity(emptyMap()),
    val languages: Affinity<String> = Affinity(emptyMap()),
    val decades: Affinity<Int> = Affinity(emptyMap()),
    val franchises: Affinity<String> = Affinity(emptyMap()),
    /** Short-term genre vector alone (what the profile is into lately). */
    val recentGenres: Affinity<Int> = Affinity(emptyMap()),
    /** Share of positive weight on series, 0..1. */
    val seriesShare: Double = 0.5,
    /** Distinct titles with positive evidence. */
    val evidenceTitles: Int = 0,
    /** Titles rated or loved. */
    val ratedTitles: Int = 0,
    /** Typical length of the films the profile finishes, minutes. */
    val typicalMovieRuntime: Int? = null,
    /** How much more the profile watches at each part of the day than evenly, 0..1 lift. */
    val dayPartHabits: Map<DayPart, Double> = emptyMap(),
    /** 0 (new profile) .. 1 (enough history to trust every personal component). */
    val confidence: Double = 0.0,
) {
    val isNew: Boolean get() = evidenceTitles == 0

    /** How well a title fits this profile, 0..1 (negative evidence pulls it to 0). */
    fun match(c: HomeCandidate): Double {
        if (isNew) return 0.0
        val parts = ArrayList<Pair<Double, Double>>()
        parts += genres.match(c.genres) to 0.40
        if (c.keywords.isNotEmpty() || c.matchedKeywords.isNotEmpty()) parts += keywords.match(c.keywords + c.matchedKeywords) to 0.20
        c.language?.let { parts += languages[it] to 0.10 }
        c.year?.let { parts += decades[it / 10 * 10] to 0.10 }
        if (c.companies.isNotEmpty()) parts += studios.match(c.companies) to 0.10
        c.franchise?.let { parts += franchises[it] to 0.10 }
        val total = parts.sumOf { it.second }
        val raw = parts.sumOf { it.first * it.second } / total
        val format = if (c.tv) seriesShare else 1 - seriesShare
        return ((raw * 0.85 + format * 0.15)).coerceIn(0.0, 1.0)
    }

    /** Genre-only fit, for estimating a row before its candidates are fetched. */
    fun genreFit(genreIds: Collection<Int>): Double = if (isNew || genreIds.isEmpty()) 0.0 else genres.match(genreIds).coerceAtLeast(-1.0)

    companion object {
        fun empty(profileId: Int) = ProfileTaste(profileId)
    }
}

object ProfileTasteEngine {
    private const val DAY_MS = 86_400_000.0

    private val EXPLICIT = setOf(InteractionKind.Love, InteractionKind.Favourite, InteractionKind.HighRating, InteractionKind.MoreLikeThis)
    private val BROWSING = setOf(InteractionKind.OpenedDetails)

    /**
     * Builds the taste from interactions. Interactions on the same title from several services are expected to have been
     * merged by title key already (see [interactionsFromHistory]); a second identical record is still ignored here.
     */
    fun build(
        profileId: Int,
        interactions: List<TasteInteraction>,
        nowMs: Long,
        weights: InteractionWeights = InteractionWeights(),
        decay: DecayRules = DecayRules(),
        utcOffsetMinutes: Int = 0,
    ): ProfileTaste {
        val unique = interactions.distinctBy { Triple(it.kind, it.facts.key, it.atEpochMs) }
        if (unique.isEmpty()) return ProfileTaste.empty(profileId)

        class Acc { val recent = HashMap<Any, Double>(); val long = HashMap<Any, Double>() }
        val dims = HashMap<String, Acc>()
        fun add(dim: String, key: Any, recent: Double, long: Double) {
            val acc = dims.getOrPut(dim) { Acc() }
            acc.recent[key] = (acc.recent[key] ?: 0.0) + recent
            acc.long[key] = (acc.long[key] ?: 0.0) + long
        }
        var seriesWeight = 0.0
        var movieWeight = 0.0
        val positiveTitles = HashSet<String>()
        val ratedTitles = HashSet<String>()
        val runtimes = ArrayList<Int>()
        val hourWeights = DoubleArray(24)

        for (i in unique) {
            val base = weights[i.kind] * when (i.kind) {
                InteractionKind.CompletedEpisode -> minOf(sqrt(i.count.toDouble()), weights.maxEpisodeUnits)
                else -> 1.0
            }
            val ageDays = (nowMs - i.atEpochMs) / DAY_MS
            val (recent, long) = when (i.kind) {
                in EXPLICIT -> base to base
                in BROWSING -> decay.decay(base, ageDays, decay.browsingHalfLifeDays).let { it to it }
                else -> decay.decay(base, ageDays, decay.recentHalfLifeDays) to decay.decay(base, ageDays, decay.longTermHalfLifeDays)
            }
            val f = i.facts
            if (base > 0) {
                positiveTitles += f.key
                if (f.tv) seriesWeight += long else movieWeight += long
                if (i.kind == InteractionKind.CompletedMovie) f.runtime?.takeIf { it > 0 }?.let(runtimes::add)
                if (i.kind != InteractionKind.Watchlist && i.kind != InteractionKind.OpenedDetails && i.atEpochMs > 0) {
                    val hour = (((i.atEpochMs / 3_600_000L) + utcOffsetMinutes / 60) % 24 + 24) % 24
                    hourWeights[hour.toInt()] += long
                }
            }
            if (i.kind == InteractionKind.HighRating || i.kind == InteractionKind.Love || i.kind == InteractionKind.Dislike) ratedTitles += f.key
            f.genres.forEach { add("genre", it, recent, long) }
            // Keywords are many per title: each counts a little so a single title can't own the vector.
            val kwShare = if (f.keywords.isEmpty()) 0.0 else 1.0 / sqrt(f.keywords.size.toDouble())
            f.keywords.forEach { add("keyword", it, recent * kwShare, long * kwShare) }
            f.cast.take(5).forEachIndexed { idx, p -> val s = 1.0 / (1 + idx); add("person", p, recent * s, long * s) }
            f.creators.forEach { add("creator", it, recent, long) }
            f.studios.take(3).forEach { add("studio", it, recent * 0.7, long * 0.7) }
            f.language?.let { add("language", it, recent, long) }
            f.year?.let { add("decade", it / 10 * 10, recent, long) }
            f.franchise?.let { add("franchise", it, recent, long) }
        }

        fun <K> blended(dim: String): Affinity<K> {
            val acc = dims[dim] ?: return Affinity(emptyMap())
            @Suppress("UNCHECKED_CAST")
            val r = Affinity.of(acc.recent as Map<K, Double>)
            @Suppress("UNCHECKED_CAST")
            val l = Affinity.of(acc.long as Map<K, Double>)
            val keys = r.values.keys + l.values.keys
            return Affinity.of(keys.associateWith { decay.recentShare * r[it] + (1 - decay.recentShare) * l[it] })
        }
        @Suppress("UNCHECKED_CAST")
        val recentGenres = Affinity.of((dims["genre"]?.recent ?: HashMap()) as Map<Int, Double>)

        val totalHour = hourWeights.sum()
        val habits = if (totalHour <= 0 || positiveTitles.size < 8) emptyMap() else DayPart.entries.associateWith { part ->
            val share = (0 until 24).filter { DayPart.of(it) == part }.sumOf { hourWeights[it] } / totalHour
            val even = (0 until 24).count { DayPart.of(it) == part } / 24.0
            ((share - even) / even).coerceIn(0.0, 1.0)
        }

        return ProfileTaste(
            profileId = profileId,
            genres = blended("genre"),
            keywords = blended("keyword"),
            people = blended("person"),
            creators = blended("creator"),
            studios = blended("studio"),
            languages = blended("language"),
            decades = blended("decade"),
            franchises = blended("franchise"),
            recentGenres = recentGenres,
            seriesShare = if (seriesWeight + movieWeight > 0) seriesWeight / (seriesWeight + movieWeight) else 0.5,
            evidenceTitles = positiveTitles.size,
            ratedTitles = ratedTitles.size,
            typicalMovieRuntime = runtimes.sorted().let { if (it.isEmpty()) null else it[it.size / 2] },
            dayPartHabits = habits,
            // Ten titles with positive evidence is enough to trust the personal components fully.
            confidence = (positiveTitles.size / 10.0).coerceIn(0.0, 1.0),
        )
    }
}

/** Confidence-adjusted rating (spec 4.3): quality = v/(v+m)·R + m/(v+m)·C. */
object BayesianQuality {
    data class Params(val movieM: Double = 300.0, val tvM: Double = 100.0, val baseline: Double = 6.5)

    fun score(voteAverage: Double, voteCount: Int, tv: Boolean, params: Params = Params()): Double {
        val v = voteCount.coerceAtLeast(0).toDouble()
        val m = if (tv) params.tvM else params.movieM
        return (v / (v + m)) * voteAverage + (m / (v + m)) * params.baseline
    }

    /** The same on a 0..1 scale (5.0 -> 0, 9.0 -> 1). */
    fun normalized(voteAverage: Double, voteCount: Int, tv: Boolean, params: Params = Params()): Double =
        ((score(voteAverage, voteCount, tv, params) - 5.0) / 4.0).coerceIn(0.0, 1.0)

    /** The baseline C from a catalogue sample: the vote-weighted mean rating, or the default when the sample is thin. */
    fun baselineOf(sample: List<Pair<Double, Int>>, fallback: Double = 6.5): Double {
        val votes = sample.sumOf { it.second.toLong() }
        if (sample.size < 30 || votes <= 0) return fallback
        return sample.sumOf { it.first * it.second } / votes
    }
}

/**
 * Truthful, concise reasons (spec 4.5). Every function takes the recorded evidence it describes; nothing here can produce a
 * reason without it.
 */
object HomeExplanations {
    fun becauseYouWatched(title: String) = "Because you watched $title"
    fun withActor(name: String) = "With $name"
    fun directedBy(name: String) = "Directed by $name"
    fun createdBy(name: String) = "From $name"
    fun nextIn(franchise: String, watched: Int, total: Int) = "Next in $franchise · $watched of $total watched"
    fun fromUniverse(name: String) = "From $name"
    fun newEpisode(code: String) = "New episode · $code"
    fun newSeason(season: Int) = "Season $season is out"
    fun similarToRated() = "Similar to your highly rated titles"
    fun ratedByYou(stars: Double) = "You rated it ${stars.toString().removeSuffix(".0")}★"
    fun watchedAgo(months: Int) = if (months >= 12) "Watched ${months / 12} year${if (months >= 24) "s" else ""} ago" else "Watched $months months ago"
    fun fromStudio(name: String) = "From $name"
    fun fromDecade(decade: Int) = "From the ${decade % 100}s".let { if (decade < 2000) it else "From the ${decade}s" }
    fun savedAgo(months: Int) = if (months <= 1) "Saved a month ago" else "Saved $months months ago"
}
