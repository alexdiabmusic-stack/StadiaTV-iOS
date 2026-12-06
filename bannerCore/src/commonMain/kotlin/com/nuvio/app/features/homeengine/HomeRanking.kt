package com.nuvio.app.features.homeengine

import kotlin.math.exp

// ---------------------------------------------------------------------------------------------------- Eligibility

/** Why a candidate was left out (diagnostics count these per row). */
enum class RejectReason { MediaType, Upcoming, Theme, Genre, Language, Origin, Year, Runtime, Quality, SeriesShape, NotCurated, EditorialReject, Watched, Feedback, Artwork, FamilySafety }

/** What the profile has said or done that rules titles out everywhere (never overridden by a score). */
data class ProfileConstraints(
    /** Canonical keys of titles fully watched (films) or completed (series). */
    val watched: Set<String> = emptySet(),
    /** Not Interested + Hide From Home + "not for me". */
    val excluded: Set<String> = emptySet(),
    /** True when the viewer has turned "show upcoming content" off. */
    val hideUpcoming: Boolean = false,
)

object HomeEligibility {
    private const val YEAR_DAYS = 365

    /** Personal sources whose whole point is titles the profile has seen. */
    private val WATCHED_ALLOWED = setOf(
        PersonalSource.RediscoverFavourites, PersonalSource.WatchItAgain, PersonalSource.UnfinishedSeries, PersonalSource.NewEpisodes,
        PersonalSource.NewSeasons,
    )

    fun allowsWatched(def: HomeRowDefinition): Boolean =
        def.duplicatePolicy == DuplicatePolicy.Exempt || def.sources.any { it is CandidateSource.Personal && it.source in WATCHED_ALLOWED }

    /** Null when [c] may appear in [def]'s row; otherwise the first rule it fails. */
    fun reject(def: HomeRowDefinition, c: HomeCandidate, today: String, constraints: ProfileConstraints): RejectReason? {
        val f = def.filter
        if (c.key in constraints.excluded) return RejectReason.Feedback
        // Collection cards draw their own artwork from the collection.
        if (!c.key.startsWith("collection:") && c.preview.poster.isNullOrBlank() && c.preview.banner.isNullOrBlank()) return RejectReason.Artwork
        when (def.media) {
            MediaScope.Movies -> if (c.tv && !c.curated && c.season == null) return RejectReason.MediaType
            MediaScope.Series -> if (!c.tv && !c.curated) return RejectReason.MediaType
            MediaScope.Mixed -> Unit
        }
        if (CuratedContentRegistry.isRejected(def.id, c.key)) return RejectReason.EditorialReject
        val upcomingRow = def.layout == RowLayout.Upcoming
        if (!upcomingRow && (c.availability == Availability.Upcoming || c.releaseDate?.let { it > today } == true)) return RejectReason.Upcoming
        if (upcomingRow && constraints.hideUpcoming) return RejectReason.Upcoming
        if (!allowsWatched(def) && c.key in constraints.watched) return RejectReason.Watched
        if (f.curatedOnly && !c.curated) return RejectReason.NotCurated
        // A seasonal row is about its occasion: hand-picked titles, or titles a keyword query found for it.
        if (def.family == RowFamily.Seasonal && !c.curated && c.matchedKeywords.isEmpty() &&
            def.sources.any { it is CandidateSource.Discover && it.keywords != null }) return RejectReason.Theme
        if (f.familySafe && c.genres.any { it in setOf(27, 80, 10752, 53) }) return RejectReason.FamilySafety
        // Curated seeds were chosen by an editor for this row: only the hard rules above and the shape rules below apply.
        if (!c.curated) {
            if (f.genresAll.isNotEmpty() && !c.genres.containsAll(f.genresAll)) return RejectReason.Genre
            if (f.genresAny.isNotEmpty() && c.genres.none { it in f.genresAny }) return RejectReason.Genre
            if (c.genres.any { it in f.genresNone }) return RejectReason.Genre
            if (f.primaryGenreNot.isNotEmpty()) {
                val primary = c.genres.firstOrNull()
                val wanted = f.genresAll + f.genresAny
                if (primary in f.primaryGenreNot && c.genres.take(2).none { it in wanted }) return RejectReason.Genre
            }
            if (f.languages.isNotEmpty() && c.language !in f.languages) return RejectReason.Language
            if (c.language != null && c.language in f.languagesNot) return RejectReason.Language
            if (f.originCountries.isNotEmpty() && c.originCountries.isNotEmpty() && c.originCountries.none { it in f.originCountries }) return RejectReason.Origin
            val year = c.year
            if (f.yearFrom != null && (year == null || year < f.yearFrom)) return RejectReason.Year
            if (f.yearTo != null && (year == null || year > f.yearTo)) return RejectReason.Year
            val thisYear = today.take(4).toInt()
            if (f.minAgeYears != null && (year == null || thisYear - year < f.minAgeYears)) return RejectReason.Year
            if (f.maxAgeYears != null && (year == null || thisYear - year > f.maxAgeYears)) return RejectReason.Year
            val ageDays = ageDays(c.releaseDate, today)
            if (f.maxAgeDays != null && (ageDays == null || ageDays > f.maxAgeDays)) return RejectReason.Year
            if (f.minAgeDays != null && (ageDays == null || ageDays < f.minAgeDays)) return RejectReason.Year
            if (f.minQuality > 0 && BayesianQuality.score(c.voteAverage, c.voteCount, c.tv) < f.minQuality) return RejectReason.Quality
            if (f.minVotes > 0 && c.voteCount < f.minVotes) return RejectReason.Quality
        }
        // Runtime and series shape are facts, checked for seeds too (a long film never joins "Under 90 Minutes").
        c.runtime?.let { rt ->
            if (f.runtimeMin != null && rt < f.runtimeMin) return RejectReason.Runtime
            if (f.runtimeMax != null && rt > f.runtimeMax) return RejectReason.Runtime
        }
        if (c.tv) {
            if (f.seriesEnded && c.status != null && c.status != "Ended") return RejectReason.SeriesShape
            if (f.exactSeasons != null && c.seasons != null && c.seasons != f.exactSeasons) return RejectReason.SeriesShape
            if (f.exactSeasons != null && c.status == "Returning Series") return RejectReason.SeriesShape
            if (f.maxSeasons != null && c.seasons != null && c.seasons > f.maxSeasons) return RejectReason.SeriesShape
            if (f.miniseries && !c.curated && c.seriesType != null && c.seriesType != "Miniseries") return RejectReason.SeriesShape
        }
        return null
    }

    fun ageDays(date: String?, today: String): Long? {
        val d = com.nuvio.app.features.discovery.IsoDates.epochDay(date?.take(10)) ?: return null
        val t = com.nuvio.app.features.discovery.IsoDates.epochDay(today) ?: return null
        return t - d
    }

    internal fun yearsAgo(date: String?, today: String): Double? = ageDays(date, today)?.let { it / YEAR_DAYS.toDouble() }
}

// ---------------------------------------------------------------------------------------------------- Ranking

/** Title-ranking weights (spec 4.4), tunable. */
data class TitleWeights(
    val taste: Double = 0.35,
    val category: Double = 0.20,
    val quality: Double = 0.15,
    val similarity: Double = 0.10,
    val context: Double = 0.10,
    val novelty: Double = 0.05,
    val freshness: Double = 0.05,
)

/** Row-ranking weights (spec 5.5), tunable. */
data class RowWeights(
    val relevance: Double = 0.35,
    val quality: Double = 0.20,
    val context: Double = 0.15,
    val freshness: Double = 0.10,
    val diversity: Double = 0.10,
    val usefulness: Double = 0.10,
)

data class ScoredCandidate(val candidate: HomeCandidate, val score: Double, val parts: Map<String, Double>)

object HomeRankingEngine {
    /**
     * Ranks a row's eligible candidates. For a new profile the personal components (taste and similarity) are redistributed
     * to quality, editorial relevance and popularity in proportion to how little is known ([ProfileTaste.confidence]).
     */
    fun rankTitles(
        def: HomeRowDefinition,
        candidates: List<HomeCandidate>,
        taste: ProfileTaste,
        context: HomeContext,
        exposure: (String) -> Int = { 0 },
        negativeKeywords: Set<Int> = emptySet(),
        weights: TitleWeights = TitleWeights(),
    ): List<ScoredCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val confidence = taste.confidence
        val personal = (weights.taste + weights.similarity) * (1 - confidence)
        val wTaste = weights.taste * confidence
        val wSimilar = weights.similarity * confidence
        val wQuality = weights.quality + personal * 0.4
        val wCategory = weights.category + personal * 0.3
        val wPopularity = personal * 0.3
        val maxPop = candidates.maxOf { it.popularity }.coerceAtLeast(1.0)
        val seasonal = SeasonalCalendar.relevance(def.context.seasonalEvents, context)
        val dayPart = if (context.dayPart in def.context.dayParts) 1.0 else 0.0

        return candidates.map { c ->
            val tasteFit = taste.match(c)
            val category = when {
                c.curated -> 1.0
                c.matchedKeywords.isNotEmpty() -> 0.6 + 0.1 * minOf(c.matchedKeywords.size, 4)
                def.tasteGenres.isNotEmpty() -> if (c.genres.any { it in def.tasteGenres }) 0.6 else 0.3
                else -> 0.5
            }
            val quality = BayesianQuality.normalized(c.voteAverage, c.voteCount, c.tv)
            val similarity = c.personalScore ?: (taste.keywords.match(c.keywords + c.matchedKeywords).coerceAtLeast(0.0) * 0.7)
            val ctx = (0.5 * seasonal + 0.5 * dayPart).coerceIn(0.0, 1.0)
            val seen = exposure(c.key)
            val novelty = (1.0 - seen / 4.0).coerceIn(0.0, 1.0)
            val years = HomeEligibility.yearsAgo(c.releaseDate, context.date) ?: 10.0
            val freshness = exp(-years.coerceAtLeast(0.0) / 5.0)
            val popularity = (c.popularity / maxPop).coerceIn(0.0, 1.0)
            var score = wTaste * tasteFit + wCategory * category + wQuality * quality + wSimilar * similarity +
                weights.context * ctx + weights.novelty * novelty + weights.freshness * freshness + wPopularity * popularity
            // Penalties: related themes of titles the profile rejected (modest, never a whole genre), missing backdrop for wide layouts.
            if (negativeKeywords.isNotEmpty() && c.keywords.any { it in negativeKeywords }) score -= 0.05
            if (def.layout == RowLayout.Landscape && c.preview.banner.isNullOrBlank()) score -= 0.08
            ScoredCandidate(c, score, mapOf("taste" to tasteFit, "category" to category, "quality" to quality, "similarity" to similarity,
                "context" to ctx, "novelty" to novelty, "freshness" to freshness))
        }.sortedWith(compareByDescending<ScoredCandidate> { it.score }.thenBy { it.candidate.key })
    }

    /** Row score from its best titles (spec 5.5). [diversity] is 1 when the row adds something new to the page. */
    fun rowScore(
        def: HomeRowDefinition,
        top: List<ScoredCandidate>,
        taste: ProfileTaste,
        context: HomeContext,
        diversity: Double,
        usefulness: Double,
        weights: RowWeights = RowWeights(),
    ): Double {
        val head = top.take(8)
        val relevance = when {
            def.family == RowFamily.Personal -> 0.85
            taste.isNew -> def.basePriority
            head.isEmpty() -> taste.genreFit(def.tasteGenres).coerceAtLeast(0.0)
            else -> (0.6 * head.map { it.parts["taste"] ?: 0.0 }.average() + 0.4 * taste.genreFit(def.tasteGenres).coerceAtLeast(0.0))
        }
        val quality = if (head.isEmpty()) 0.5 else head.map { it.parts["quality"] ?: 0.5 }.average()
        val freshness = if (head.isEmpty()) 0.3 else head.map { it.parts["freshness"] ?: 0.3 }.average()
        val seasonal = SeasonalCalendar.relevance(def.context.seasonalEvents, context)
        val ctx = (seasonal + DayPartAffinity.lift(def, context, taste.dayPartHabits) * 5).coerceIn(0.0, 1.0)
        // Seasonal rows lean on context, personal rows on relevance (spec: adjust weights by family).
        val w = when (def.family) {
            RowFamily.Seasonal -> weights.copy(context = 0.30, relevance = 0.25, quality = 0.15)
            RowFamily.Personal -> weights.copy(relevance = 0.40, context = 0.10)
            else -> weights
        }
        return w.relevance * relevance + w.quality * quality + w.context * ctx + w.freshness * freshness +
            w.diversity * diversity + w.usefulness * usefulness
    }
}

// ---------------------------------------------------------------------------------------------------- Diversity

data class DiversityRules(
    /** Two nonessential rows sharing more than this share of their titles: only one of them stays (spec 5.6). */
    val maxOverlap: Double = 0.35,
    /** Ordinary appearances per title on the whole page. */
    val maxAppearances: Int = 2,
    /** Within the first N content rows a title appears once. */
    val exclusiveRows: Int = 8,
    /** Rows within this distance never repeat a title. */
    val nearbyRows: Int = 3,
    /** Titles from one franchise in an ordinary row. */
    val maxPerFranchise: Int = 3,
)

/**
 * What a title "belongs to" for spreading a row out: its verified universe, its franchise, or else the name it is built on
 * ("Mickey's Once Upon a Christmas" and "Mickey Saves Christmas" → "mickey"; "Home Alone 2" → "alone"). The name rule only
 * ever spreads titles apart in a row, it never removes one, so an occasional false match costs nothing.
 */
object TitleGroups {
    private val STOP = setOf(
        "the", "a", "an", "my", "your", "our", "his", "her", "their", "its", "it's", "this", "that", "these", "those", "one", "two",
        "three", "how", "why", "what", "when", "where", "who", "i", "we", "you", "it", "in", "on", "of", "to", "for", "and", "with",
        "from", "at", "by", "all", "no", "not", "last", "first", "little", "big", "great", "new", "old", "night", "nights", "day",
        "days", "christmas", "holiday", "holidays", "merry", "santa", "xmas", "very", "home", "love", "dear", "mr", "mrs", "miss",
        "dr", "saint", "st", "star", "dark", "black", "white", "red", "blue", "green", "man", "men", "woman", "women", "girl",
        "girls", "boy", "boys", "king", "queen", "house", "world", "life", "god", "death", "dead", "halloween", "winter", "summer",
        "snow", "jingle", "silent", "happy", "sweet", "family", "friends", "secret", "lost", "final", "under", "into", "after",
        "before", "beyond", "inside", "out", "up", "down", "back", "once", "upon", "time", "midnight", "morning", "tonight", "good",
        "bad", "best", "perfect", "true", "real", "wild", "fast", "high", "hard", "long", "small", "young", "golden", "american",
        "disney's", "disney", "s", "vs", "part", "chapter", "movie", "film", "show", "story", "tale", "tales", "special",
    )

    /** The name-based group of [name], or null when nothing distinctive leads it. */
    fun stem(name: String): String? {
        val words = name.lowercase().replace('’', '\'').split(Regex("[^a-z0-9']+")).filter { it.isNotBlank() }
        return words.asSequence().map { it.removeSuffix("'s").trim('\'') }
            .firstOrNull { it.length >= 3 && it !in STOP && it.toIntOrNull() == null }
    }

    fun of(c: HomeCandidate): String? =
        c.franchise ?: UniverseRegistry.universeOf(c.key)?.id?.let { "universe:$it" } ?: stem(c.preview.name.ifBlank { c.name })?.let { "name:$it" }

    /**
     * Reorders a ranked row so no group bunches up: at most [perWindow] titles of one group in any [window] consecutive places
     * and at least [gap] places between two of them. Nothing is dropped; when only one group is left, it closes the row.
     */
    fun spread(
        items: List<HomeCandidate>, window: Int = 20, perWindow: Int = 2, gap: Int = 4, keep: Int = 0,
        groupOf: (HomeCandidate) -> String? = ::of,
    ): List<HomeCandidate> {
        if (items.size - keep < 2) return items
        val groups = items.associate { it.key to groupOf(it) }
        val counts = groups.values.filterNotNull().groupingBy { it }.eachCount()
        if (counts.values.none { it > 1 }) return items
        // The first [keep] titles are already on screen: they stay, and only what follows is arranged around them.
        val pending = items.drop(keep).toMutableList()
        val out = ArrayList<HomeCandidate>(items.size).apply { addAll(items.take(keep)) }
        while (pending.isNotEmpty()) {
            val pick = pending.firstOrNull { c ->
                val g = groups[c.key] ?: return@firstOrNull true
                val recent = out.takeLast(window)
                recent.count { groups[it.key] == g } < perWindow && out.takeLast(gap).none { groups[it.key] == g }
            } ?: pending.first()
            pending.remove(pick)
            out += pick
        }
        return out
    }
}

/** A row taking part in [HomeDiversityEngine.place]: its definition, its ranked titles and how narrow its TMDB queries are. */
class PlacementRow(val definition: HomeRowDefinition, val ranked: List<ScoredCandidate>, val poolSize: Int? = null)

object HomeDiversityEngine {
    /**
     * How well a title fits a row, from how the row found it: an editor put it there, it is new, the row's keywords found it,
     * its genre matched, or a broad list (trending, popular) has it. Narrow rows (few TMDB results) and a high place in the
     * row's own ranking add a little. Used to give each title to the one row it suits best.
     */
    fun fit(row: PlacementRow, s: ScoredCandidate, rank: Int): Double {
        val def = row.definition
        val c = s.candidate
        val kind = when {
            def.family == RowFamily.Personal -> if (!c.reason.isNullOrBlank() || !c.label.isNullOrBlank()) 0.85 else 0.6
            c.curated -> 0.95
            def.sources.any { it is CandidateSource.Dated } || def.layout == RowLayout.Upcoming -> 0.8
            c.matchedKeywords.isNotEmpty() -> 0.7
            def.filter.genresAll.isNotEmpty() || def.filter.genresAny.isNotEmpty() ||
                def.sources.any { it is CandidateSource.Discover && (it.query.containsKey("with_genres") || it.query.containsKey("with_original_language") || it.query.containsKey("with_origin_country")) } -> 0.5
            else -> 0.3
        }
        val seasonal = if (def.family == RowFamily.Seasonal) 0.1 else 0.0
        // 100 results → +0.10, 1,000 → +0.05, 10,000 or more → 0.
        val narrow = row.poolSize?.let { n -> (0.15 - 0.05 * kotlin.math.log10(n.coerceAtLeast(10).toDouble()) + 0.05).coerceIn(0.0, 0.15) } ?: 0.05
        val position = 0.3 * (1.0 - rank.toDouble() / row.ranked.size.coerceAtLeast(1))
        return kind + seasonal + narrow + position
    }

    /**
     * Page-level placement: every title appears in one engine row only, the one it fits best ([fit]), so the same film is not
     * repeated down the page and lands where it belongs (a Christmas comedy in Christmas Comedies, not in Feel-Good Comedies).
     * Each row takes at most its [HomeRowDefinition.maxItems] titles on the first load; a title its best row has no room for goes
     * to the next best. A row left below its minimum takes back titles it shares with rows that have plenty. Exempt rows (episode
     * lists) keep everything. Each row's titles stay in its own rank order and are then spread so one franchise or character
     * does not bunch up ([TitleGroups.spread]). Returns the rows' titles in the order given; a row below its minimum is empty.
     */
    fun place(rows: List<PlacementRow>): List<List<HomeCandidate>> {
        val owner = HashMap<String, Int>()
        val counts = IntArray(rows.size)
        rows.forEachIndexed { i, r ->
            if (r.definition.duplicatePolicy == DuplicatePolicy.Exempt) r.ranked.forEach { if (it.candidate.key !in owner) owner[it.candidate.key] = i }
        }
        class Claim(val row: Int, val key: String, val fit: Double)
        val claims = ArrayList<Claim>()
        rows.forEachIndexed { i, r ->
            if (r.definition.duplicatePolicy == DuplicatePolicy.Exempt) return@forEachIndexed
            r.ranked.distinctBy { it.candidate.key }.forEachIndexed { rank, s -> claims += Claim(i, s.candidate.key, fit(r, s, rank)) }
        }
        claims.sortWith(compareByDescending<Claim> { it.fit }.thenBy { it.row }.thenBy { it.key })
        for (c in claims) {
            if (c.key in owner || counts[c.row] >= rows[c.row].definition.maxItems) continue
            owner[c.key] = c.row
            counts[c.row]++
        }
        // Rescue: a row short of its minimum takes titles it shares with rows that can spare them (or that nobody took).
        rows.forEachIndexed { i, r ->
            val def = r.definition
            if (def.duplicatePolicy == DuplicatePolicy.Exempt || counts[i] >= def.minItems) return@forEachIndexed
            for (s in r.ranked) {
                if (counts[i] >= def.minItems + 4) break
                val key = s.candidate.key
                val o = owner[key]
                if (o == i) continue
                if (o == null) { owner[key] = i; counts[i]++; continue }
                val od = rows[o].definition
                if (od.duplicatePolicy == DuplicatePolicy.Exempt || counts[o] <= od.minItems + 8) continue
                owner[key] = i; counts[o]--; counts[i]++
            }
        }
        return rows.mapIndexed { i, r ->
            val def = r.definition
            if (def.duplicatePolicy == DuplicatePolicy.Exempt) return@mapIndexed r.ranked.map { it.candidate }.distinctBy { it.key }
            val mine = r.ranked.map { it.candidate }.distinctBy { it.key }.filter { owner[it.key] == i }
            if (mine.size < def.minItems) emptyList() else TitleGroups.spread(mine)
        }
    }

    /** Share of the smaller row's titles that the other row also has. */
    fun overlap(a: Collection<String>, b: Collection<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet()
        val inter = b.count { it in sa }
        return inter.toDouble() / minOf(a.size, b.size)
    }

    /** Keeps at most [max] titles per franchise, in rank order. */
    fun capFranchises(items: List<HomeCandidate>, max: Int): List<HomeCandidate> {
        val counts = HashMap<String, Int>()
        return items.filter { c ->
            val f = c.franchise ?: UniverseRegistry.universeOf(c.key)?.id ?: return@filter true
            val n = counts[f] ?: 0
            counts[f] = n + 1
            n < max
        }
    }

    /**
     * Page-level duplicate suppression over rows in page order. Each row brings its whole ranked list; a row takes titles in
     * rank order that are still allowed (not in a nearby row, not twice in the first rows, not over the page limit), so a
     * row whose top titles were taken refills from further down its own list. Exempt rows (Top 10, Continue Watching,
     * episode rows) keep everything and still count as appearances. Returns the rows with their final items; a row left
     * with fewer than its minimum is returned empty (the caller hides it).
     */
    fun suppress(rows: List<Pair<HomeRowDefinition, List<HomeCandidate>>>, rules: DiversityRules = DiversityRules()): List<List<HomeCandidate>> {
        val appearances = HashMap<String, Int>()
        val lastRow = HashMap<String, Int>()
        val result = ArrayList<List<HomeCandidate>>()
        rows.forEachIndexed { index, (def, ranked) ->
            val taken = ArrayList<HomeCandidate>()
            val seenInRow = HashSet<String>()
            if (def.duplicatePolicy == DuplicatePolicy.Exempt) {
                ranked.forEach { c -> if (seenInRow.add(c.key)) taken += c }
            } else {
                val source = capFranchises(ranked, rules.maxPerFranchise)
                for (c in source) {
                    if (taken.size >= def.maxItems) break
                    if (!seenInRow.add(c.key)) continue
                    val count = appearances[c.key] ?: 0
                    val last = lastRow[c.key]
                    if (count >= rules.maxAppearances) continue
                    if (last != null && index - last <= rules.nearbyRows) continue
                    if (count >= 1 && index < rules.exclusiveRows) continue
                    taken += c
                }
            }
            val final = if (taken.size < def.minItems) emptyList() else taken.take(def.maxItems)
            final.forEach { c ->
                appearances[c.key] = (appearances[c.key] ?: 0) + 1
                lastRow[c.key] = index
            }
            result += final
        }
        return result
    }
}
