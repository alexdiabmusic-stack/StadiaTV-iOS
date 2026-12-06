package com.nuvio.app.features.homeengine

import kotlin.random.Random

/** What the profile has to personalise with (decides which personal definitions are eligible). */
data class PersonalSignals(
    val hasHistory: Boolean = false,
    val hasRatings: Boolean = false,
    val hasWatchlist: Boolean = false,
    val hasSeries: Boolean = false,
    /** Personal sources that produced candidates in the last build. */
    val available: Set<PersonalSource> = emptySet(),
)

data class ComposerInput(
    val profileId: Int,
    val taste: ProfileTaste,
    val signals: PersonalSignals,
    val context: HomeContext,
    val settings: HomeEngineSettings = HomeEngineSettings(),
    val hiddenRows: Set<String> = emptySet(),
    val rowBoost: (String) -> Double = { 0.0 },
    /** True for a row the profile has repeatedly been shown and never used. */
    val ignored: (String) -> Boolean = { false },
    val anchorsAvailable: Set<HomeAnchor> = HomeAnchor.entries.toSet(),
    /** Rows on the page including anchors (spec: about 22-28). */
    val targetRows: Int = 26,
    val maxRows: Int = 28,
    /** Rows planned beyond the target, fetched so a row that comes back thin can be replaced. */
    val spareRows: Int = 8,
) {
    /** The anchor rows the app draws itself (Continue Watching, Top 10, Recommended, Explore); they count towards the page. */
    val appDrawnRows: Int get() = anchorsAvailable.count { it != HomeAnchor.NewOnDigital }
    /** How many rows the engine itself may fill, so that the whole page lands on [targetRows] and never passes [maxRows]. */
    val engineTarget: Int get() = (targetRows - appDrawnRows).coerceAtLeast(0)
    val engineMax: Int get() = (maxRows - appDrawnRows).coerceAtLeast(0)
}

data class PlannedRow(val definition: HomeRowDefinition, val estimate: Double, val exploration: Boolean = false, val reason: String = "")

/** What a provider returned for one planned row. */
data class FetchedRow(
    val items: List<HomeCandidate>,
    /** Fills "{subject}" in a dynamic title ("Because You Watched {subject}"). */
    val subject: String? = null,
    val collections: List<String> = emptyList(),
    val cacheAgeMs: Long = 0,
    val fetchMs: Long = 0,
    val requests: Int = 0,
    /** Where the row's sources stopped (null for rows that cannot go on: anchors, personal rows, collection cards). */
    val cursor: RowCursor? = null,
    /** How many titles TMDB has for the row's queries in all (their total_results): small = a narrow, specific row. */
    val poolSize: Int? = null,
)

data class RowDiagnostics(
    val definitionId: String,
    val title: String,
    val source: String,
    val retrieved: Int,
    val rejected: Map<RejectReason, Int>,
    val duplicatesRemoved: Int,
    val displayed: Int,
    val score: Double,
    val topTitles: List<Pair<String, Double>>,
    val seasonalBonus: Double,
    val contextBonus: Double,
    val cacheAgeMs: Long,
    val fetchMs: Long,
    val requests: Int,
    val exploration: Boolean,
    val outcome: String,
)

data class ComposedPage(val rows: List<HomeRowInstance>, val diagnostics: List<RowDiagnostics>)

/**
 * Phase 2: builds the page (spec 5.2). [plan] decides which definitions are worth fetching from cached knowledge only (taste,
 * context, feedback, exposure); [assemble] filters, ranks, orders and de-duplicates what was fetched. Both are pure.
 */
object HomePageComposer {
    private val CORE_DYNAMIC = setOf("trending-movies", "trending-series", "new-series", "coming-to-digital")

    /** Variants a parent may show at once (Genre Spotlight rotates between several). */
    private fun parentCap(parent: String?): Int = when (parent) {
        null -> Int.MAX_VALUE
        "genre-spotlight" -> 3
        else -> 1
    }

    fun eligible(def: HomeRowDefinition, input: ComposerInput): Boolean {
        if (!def.enabled || def.id in input.hiddenRows) return false
        if (def.sources.any { it is CandidateSource.Variants }) return false
        if (!def.context.allowsTime(input.context)) return false
        def.sources.filterIsInstance<CandidateSource.Anchor>().firstOrNull()?.let { return it.anchor in input.anchorsAvailable }
        val s = input.settings
        val events = def.context.seasonalEvents
        if (events.isNotEmpty() && def.context.onlyInSeason) {
            if (!s.seasonal) return false
            if (SeasonalCalendar.relevance(events, input.context) < 0.05) return false
        }
        if (def.layout == RowLayout.Upcoming && !s.showUpcoming) return false
        val personal = def.sources.filterIsInstance<CandidateSource.Personal>().map { it.source }
        val personalOnly = personal.isNotEmpty() && def.sources.all { it is CandidateSource.Personal }
        if (personalOnly) {
            if (!s.personalize || !s.useHistory) return false
            if (personal.none { it in input.signals.available }) return false
        }
        val sig = input.signals
        return when (def.requires) {
            SignalRequirement.None -> true
            SignalRequirement.History -> sig.hasHistory && s.personalize
            SignalRequirement.Ratings -> sig.hasRatings && s.useRatings && s.personalize
            SignalRequirement.Watchlist -> sig.hasWatchlist && s.personalize
            SignalRequirement.Series -> sig.hasSeries && s.personalize
            SignalRequirement.Affinity -> s.personalize && personal.any { it in sig.available }
        }
    }

    /** Pre-fetch estimate of a row's value to this profile right now (0..1). */
    fun estimate(def: HomeRowDefinition, input: ComposerInput): Double {
        val taste = input.taste
        val relevance = when {
            def.family == RowFamily.Personal -> 0.85
            taste.isNew || !input.settings.personalize -> 0.4
            def.tasteGenres.isEmpty() -> 0.35
            else -> taste.genreFit(def.tasteGenres).coerceAtLeast(0.0)
        }
        val seasonal = if (input.settings.seasonal) SeasonalCalendar.relevance(def.context.seasonalEvents, input.context) else 0.0
        val ctx = (seasonal + DayPartAffinity.lift(def, input.context, taste.dayPartHabits) * 5).coerceIn(0.0, 1.0)
        val fresh = if (def.id in CORE_DYNAMIC || def.sources.any { it is CandidateSource.Dated }) 0.8 else 0.4
        val useful = (def.basePriority + input.rowBoost(def.id) - if (input.ignored(def.id)) 0.3 else 0.0).coerceIn(0.0, 1.0)
        val w = if (taste.isNew || !input.settings.personalize) RowWeights(relevance = 0.15, quality = 0.40) else RowWeights()
        return w.relevance * relevance + w.quality * def.basePriority + w.context * ctx + w.freshness * fresh + w.diversity + w.usefulness * useful
    }

    /** Stages 4-6: eligible definitions, estimated, selected within family targets, plus a few exploration rows. */
    fun plan(input: ComposerInput, definitions: List<HomeRowDefinition> = HomeRowRegistry.selectable, exclude: Set<String> = emptySet()): List<PlannedRow> {
        val eligible = definitions.filter { it.id !in exclude && eligible(it, input) }
        val anchors = eligible.filter { d -> d.sources.any { it is CandidateSource.Anchor } || d.id == "new-on-digital" }
            .sortedBy { anchorOrder(it) }
            .map { PlannedRow(it, 1.0, reason = "anchor") }
        val rest = eligible.filter { d -> anchors.none { it.definition.id == d.id } }
            .map { it to estimate(it, input) }
            .sortedWith(compareByDescending<Pair<HomeRowDefinition, Double>> { it.second }.thenBy { it.first.id })

        // Family targets for a ~26-row page (spec 5.4): flexible, unused places flow to the best remaining rows.
        val nonAnchorTarget = (input.targetRows - anchors.size).coerceAtLeast(0)
        val caps = mapOf(
            RowFamily.Core to 4, RowFamily.Personal to 8, RowFamily.Seasonal to 3,
            RowFamily.Mood to 4, RowFamily.Editorial to 4, RowFamily.Genre to 4,
        )
        val taken = ArrayList<PlannedRow>()
        val familyCount = HashMap<RowFamily, Int>()
        val parentCount = HashMap<String, Int>()
        fun fits(d: HomeRowDefinition, enforceFamily: Boolean): Boolean {
            if (taken.any { it.definition.id == d.id }) return false
            val parent = d.parent
            if (parent != null && (parentCount[parent] ?: 0) >= parentCap(parent)) return false
            if (enforceFamily && (familyCount[d.family] ?: 0) >= (caps[d.family] ?: 4)) return false
            return true
        }
        fun take(d: HomeRowDefinition, score: Double, exploration: Boolean, reason: String) {
            taken += PlannedRow(d, score, exploration, reason)
            familyCount[d.family] = (familyCount[d.family] ?: 0) + 1
            d.parent?.let { parentCount[it] = (parentCount[it] ?: 0) + 1 }
        }

        // A strongly in-season occasion always gets its best rows (up to two; spec 14: seasonal rows go early when it matters).
        if (input.settings.seasonal) {
            rest.filter { (d, _) -> d.family == RowFamily.Seasonal && SeasonalCalendar.relevance(d.context.seasonalEvents, input.context) >= 0.6 }
                .sortedByDescending { (d, s) -> s + SeasonalCalendar.relevance(d.context.seasonalEvents, input.context) }
                .forEach { (d, s) -> if (taken.size < 2 && fits(d, true)) take(d, s, false, "seasonal") }
        }

        // Exploration (spec 16): 10-15% of the nonessential rows, adjacent to the profile's taste, reproducible per day.
        val explorationSlots = if (input.taste.isNew) 0 else maxOf(2, (nonAnchorTarget * 0.12).toInt())
        val mainTarget = nonAnchorTarget - explorationSlots
        for ((d, s) in rest) { if (taken.size >= mainTarget) break; if (fits(d, true)) take(d, s, false, "estimate") }
        for ((d, s) in rest) { if (taken.size >= mainTarget) break; if (fits(d, false)) take(d, s, false, "estimate") }

        if (explorationSlots > 0) {
            val rng = Random(seed(input.profileId, input.context.epochDay, input.context.generation))
            val adjacent = rest.filter { (d, _) ->
                d.family in setOf(RowFamily.Mood, RowFamily.Editorial, RowFamily.Genre) && fits(d, false) && !input.ignored(d.id) &&
                    input.taste.genreFit(d.tasteGenres).let { it in 0.1..0.55 || d.tasteGenres.isEmpty() }
            }.shuffled(rng)
            adjacent.take(explorationSlots).forEach { (d, s) -> take(d, s, true, "exploration") }
        }
        // Spares: the next best rows, fetched in case others come back thin.
        val spares = rest.filter { (d, _) -> fits(d, false) }.take(input.spareRows).map { (d, s) -> PlannedRow(d, s, false, "spare") }
        return anchors + taken + spares
    }

    /**
     * Why a row is on this profile's page, in words a member can read. Built only from what actually put it there: the row's
     * own editorial reason, exploration, the season, the profile's viewing, or a genre the profile watches a lot.
     */
    internal fun memberReason(def: HomeRowDefinition, plan: PlannedRow, input: ComposerInput): String {
        def.reason?.let { return it }
        if (plan.exploration) return "Something a little different to try"
        if (def.family == RowFamily.Seasonal) {
            val event = def.context.seasonalEvents.maxByOrNull { SeasonalCalendar.relevance(it, input.context) }
            val name = event?.removeSuffix("-ca")?.split('-')?.joinToString(" ")?.replaceFirstChar { it.uppercase() }
            return if (name != null) "In season: $name" else "In season now"
        }
        if (def.family == RowFamily.Personal) return "Based on what you have watched"
        if (input.settings.personalize) {
            val top = input.taste.genres.top(6).map { it.first }
            val matched = top.firstOrNull { it in def.tasteGenres }?.let { com.nuvio.app.features.explore.ExploreTmdb.GENRE_NAMES[it] }
            if (matched != null) return "Because you watch a lot of ${matched.lowercase()}"
        }
        if (def.context.dayParts.isNotEmpty() || def.context.weekend) return "Picked for this time of day"
        return if (def.family == RowFamily.Core) "Popular right now" else "Picked by BannerTV"
    }

    private fun anchorOrder(d: HomeRowDefinition): Int =
        d.sources.filterIsInstance<CandidateSource.Anchor>().firstOrNull()?.anchor?.order ?: HomeAnchor.NewOnDigital.order

    internal fun seed(profileId: Int, epochDay: Long, generation: Int): Long = profileId * 1_000_003L + epochDay * 31L + generation

    /** Stages 8-12: eligibility, title ranking, row ranking, page diversity and duplicate suppression, final order. */
    fun assemble(
        input: ComposerInput,
        planned: List<PlannedRow>,
        fetched: Map<String, FetchedRow>,
        constraints: ProfileConstraints,
        exposure: (String) -> Int = { 0 },
        negativeKeywords: Set<Int> = emptySet(),
        rules: DiversityRules = DiversityRules(),
    ): ComposedPage {
        val today = input.context.date
        class Built(val plan: PlannedRow, val ranked: List<ScoredCandidate>, val score: Double, val fetched: FetchedRow, val rejected: Map<RejectReason, Int>)

        val built = planned.mapNotNull { p ->
            val f = fetched[p.definition.id] ?: return@mapNotNull null
            val rejected = HashMap<RejectReason, Int>()
            val ok = f.items.distinctBy { it.key }.filter { c ->
                val r = HomeEligibility.reject(p.definition, c, today, constraints)
                if (r != null) rejected[r] = (rejected[r] ?: 0) + 1
                r == null
            }
            val keepOrder = p.definition.duplicatePolicy == DuplicatePolicy.Exempt ||
                p.definition.layout in setOf(RowLayout.CollectionCards, RowLayout.WideFeature, RowLayout.Episode, RowLayout.Upcoming)
            val ranked = if (keepOrder) {
                // Authentic order kept (Top 10, Continue Watching, episode lists, collection cards, release dates).
                ok.map { ScoredCandidate(it, 0.0, emptyMap()) }
            } else {
                // Personal rows come pre-ranked by the recommendation engine; their own order is the strongest signal.
                val scored = HomeRankingEngine.rankTitles(p.definition, ok, input.taste, input.context, exposure, negativeKeywords)
                if (p.definition.family == RowFamily.Personal) {
                    val order = ok.withIndex().associate { it.value.key to it.index }
                    scored.sortedBy { order[it.candidate.key] ?: Int.MAX_VALUE }
                } else scored
            }
            val usefulness = (p.definition.basePriority + input.rowBoost(p.definition.id)).coerceIn(0.0, 1.0)
            val score = if (p.reason == "anchor") 10.0 - anchorOrder(p.definition)
            else HomeRankingEngine.rowScore(p.definition, ranked, input.taste, input.context, 1.0, usefulness)
            Built(p, ranked, score, f, rejected)
        }

        // Placement (spec 5.6, stricter): each title goes to the one row it fits best, so nothing repeats down the page and
        // titles land where they belong. It does not depend on page order, so the rows are placed once and ordered after.
        val usable = built.filter { it.ranked.size >= minOf(it.plan.definition.minItems, it.ranked.size + 1) }
        val placed = HomeDiversityEngine.place(usable.map { PlacementRow(it.plan.definition, it.ranked, it.fetched.poolSize) })
        val itemsOf = usable.indices.associate { usable[it].plan.definition.id to placed[it] }
        val survivors = usable.filter { (itemsOf[it.plan.definition.id]?.size ?: 0) >= it.plan.definition.minItems }
        val byId = survivors.associateBy { it.plan.definition.id }
        val inOrder = order(survivors.map { it.plan.definition to it.score }, input).mapNotNull { byId[it] }

        val rows = ArrayList<HomeRowInstance>()
        val diagnostics = ArrayList<RowDiagnostics>()
        inOrder.forEach { b ->
            val def = b.plan.definition
            val items = itemsOf[def.id].orEmpty()
            val shown = items.size >= def.minItems && rows.size < input.engineMax && (b.plan.reason != "spare" || rows.size < input.engineTarget)
            val title = def.title.replace("{subject}", b.fetched.subject ?: "").let { t ->
                if ("{subject}" in def.title && b.fetched.subject.isNullOrBlank()) fallbackTitle(def) else t
            }
            if (shown) rows += HomeRowInstance(def, title, items, b.score, b.plan.reason, b.fetched.collections, b.plan.exploration, memberReason(def, b.plan, input))
            diagnostics += RowDiagnostics(
                definitionId = def.id, title = title, source = def.sources.joinToString(" + ") { sourceName(it) },
                retrieved = b.fetched.items.size, rejected = b.rejected,
                duplicatesRemoved = (minOf(b.ranked.size, def.maxItems) - items.size).coerceAtLeast(0),
                displayed = if (shown) items.size else 0, score = b.score,
                topTitles = items.take(5).map { c -> c.name to (b.ranked.firstOrNull { it.candidate.key == c.key }?.score ?: 0.0) },
                seasonalBonus = SeasonalCalendar.relevance(def.context.seasonalEvents, input.context),
                contextBonus = DayPartAffinity.lift(def, input.context, input.taste.dayPartHabits),
                cacheAgeMs = b.fetched.cacheAgeMs, fetchMs = b.fetched.fetchMs, requests = b.fetched.requests, exploration = b.plan.exploration,
                outcome = if (shown) "shown" else "page full",
            )
        }
        built.filter { b -> b !in usable }.forEach { b ->
            diagnostics += RowDiagnostics(b.plan.definition.id, b.plan.definition.title, b.plan.definition.sources.joinToString { sourceName(it) },
                b.fetched.items.size, b.rejected, 0, 0, b.score, b.ranked.take(5).map { it.candidate.name to it.score }, 0.0, 0.0, b.fetched.cacheAgeMs,
                b.fetched.fetchMs, b.fetched.requests, b.plan.exploration, "too few eligible titles (${b.ranked.size})")
        }
        usable.filter { it !in survivors }.forEach { b ->
            diagnostics += RowDiagnostics(b.plan.definition.id, b.plan.definition.title, b.plan.definition.sources.joinToString { sourceName(it) },
                b.fetched.items.size, b.rejected, 0, 0, b.score, b.ranked.take(5).map { it.candidate.name to it.score }, 0.0, 0.0, b.fetched.cacheAgeMs,
                b.fetched.fetchMs, b.fetched.requests, b.plan.exploration, "its titles fit other rows better (${b.ranked.size} eligible)")
        }
        return ComposedPage(rows, diagnostics)
    }

    private fun fallbackTitle(def: HomeRowDefinition): String = when (def.id) {
        "favourite-studios" -> "From Your Favourite Studios"
        "favourite-decade" -> "From Your Favourite Decade"
        "because-you-watched" -> "Because You Watched"
        else -> def.title.replace("{subject}", "").trim()
    }

    private fun sourceName(s: CandidateSource): String = when (s) {
        is CandidateSource.Anchor -> "anchor:${s.anchor}"
        is CandidateSource.TmdbList -> s.endpoint
        is CandidateSource.Discover -> (if (s.tv) "discover/tv" else "discover/movie") + (s.keywords?.let { " +keywords" } ?: "")
        is CandidateSource.Curated -> "curated:${s.seedList}" + if (s.exploreCollections.isEmpty()) "" else "+explore"
        is CandidateSource.Personal -> "personal:${s.source}"
        is CandidateSource.Episodes -> "episodes:${s.registryId}"
        is CandidateSource.Collections -> "collections"
        CandidateSource.Universes -> "universes"
        is CandidateSource.Dated -> "dated:${s.kind}"
        is CandidateSource.Variants -> "variants"
    }

    /**
     * Page order (spec 5.3-5.4, 17): anchors first in their fixed order, then the rows by score with pacing rules: a personal
     * row about every third place, never two generic genre rows or two landscape rows in a row, at least four families in the
     * first twelve, and an in-season seasonal row near the top.
     */
    /** Two rows may sit next to each other: never two landscape rows, two genre rows or two episode rows in a row. */
    private fun pairOk(a: HomeRowDefinition, b: HomeRowDefinition): Boolean =
        !(a.layout == RowLayout.Landscape && b.layout == RowLayout.Landscape) &&
            !(a.family == RowFamily.Genre && b.family == RowFamily.Genre) &&
            !(a.layout == RowLayout.Episode && b.layout == RowLayout.Episode)

    fun order(rows: List<Pair<HomeRowDefinition, Double>>, input: ComposerInput): List<String> {
        val anchors = rows.filter { it.second >= 5.0 }.sortedByDescending { it.second }.map { it.first }
        val remaining = rows.filter { it.second < 5.0 }.sortedWith(compareByDescending<Pair<HomeRowDefinition, Double>> { it.second }.thenBy { it.first.id }).map { it.first }.toMutableList()
        val out = ArrayList<HomeRowDefinition>(anchors)
        var sincePersonal = 0
        val seasonalLead = remaining.firstOrNull { it.family == RowFamily.Seasonal && SeasonalCalendar.relevance(it.context.seasonalEvents, input.context) >= 0.7 }
        while (remaining.isNotEmpty()) {
            val prev = out.lastOrNull()
            val slot = out.size - anchors.size
            fun ok(d: HomeRowDefinition): Boolean {
                if (prev != null && !pairOk(prev, d)) return false
                if (out.size < 12 && out.count { it.family == d.family } >= 4 && d.family != RowFamily.Personal) return false
                return true
            }
            val pick = when {
                seasonalLead != null && seasonalLead in remaining && slot >= 1 -> seasonalLead
                sincePersonal >= 2 -> remaining.firstOrNull { it.family == RowFamily.Personal && ok(it) } ?: remaining.firstOrNull(::ok)
                else -> remaining.firstOrNull { it.family != RowFamily.Personal && ok(it) } ?: remaining.firstOrNull(::ok)
            }
            if (pick == null) {
                // Nothing left fits after the last row (typically only genre rows remain): put the next row between two
                // earlier rows it sits well with instead of next to a row of its own kind; append only if no such gap exists.
                val next = remaining.removeAt(0)
                val gap = (anchors.size + 1 until out.size).firstOrNull { i -> pairOk(out[i - 1], next) && pairOk(next, out[i]) }
                if (gap != null) out.add(gap, next) else out += next
                continue
            }
            remaining.remove(pick)
            out += pick
            sincePersonal = if (pick.family == RowFamily.Personal) 0 else sincePersonal + 1
        }
        return out.map { it.id }
    }
}
