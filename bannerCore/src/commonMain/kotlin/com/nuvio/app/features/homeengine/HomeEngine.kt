package com.nuvio.app.features.homeengine

import com.nuvio.app.features.recommendations.HomeSignals
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.tmdb.CoreClock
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
import kotlinx.coroutines.sync.withLock

/** What the app tells the engine about the page above it and the moment. Everything is for one profile. */
data class HomeEngineInputs(
    val profileId: Int,
    val recommendations: RecommendationState?,
    /** Anchors the app is actually showing (Continue Watching only when there is something to continue). */
    val anchorsAvailable: Set<HomeAnchor> = HomeAnchor.entries.toSet(),
    /** Preview ids of Top 10 and Continue Watching, kept out of the ordinary rows below them. */
    val anchorPreviewIds: Set<String> = emptySet(),
    val today: String = CoreClock.todayIsoDate(),
    val hour: Int = 20,
    val utcOffsetMinutes: Int = 0,
    val region: String = "US",
)

data class HomeEngineState(
    val profileId: Int? = null,
    /** Engine rows, to be shown below the fixed anchors (New on Digital first). */
    val rows: List<HomeRowInstance> = emptyList(),
    val loading: Boolean = false,
    val fromSnapshot: Boolean = false,
    val builtAtMs: Long = 0L,
    /** Rows have been decided at least once for this profile (from a snapshot or a build). */
    val ready: Boolean = false,
    val settings: HomeEngineSettings = HomeEngineSettings(),
    val canUndo: Boolean = false,
    val lastAction: String? = null,
    val diagnostics: HomeEngineDiagnostics? = null,
)

/**
 * The Home page engine (spec 2-5, 21): plans which of the registered rows suit the profile now, fetches them through the
 * shared scheduler, ranks and de-duplicates them, and publishes rows progressively. Every record is per profile and a change
 * of profile cancels whatever was being built for the previous one.
 */
class HomeEngine(
    private val provider: HomeCandidateProvider,
    private val scheduler: TmdbRequestScheduler?,
    private val feedback: RecommendationFeedbackStore = RecommendationFeedbackStore(),
    private val exposure: HomeExposureTracker = HomeExposureTracker(),
    private val snapshots: HomeSnapshotCache = HomeSnapshotCache(),
    private val clock: () -> Long = { CoreClock.nowMs() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val progressiveBatch: Int = 6,
    /** Rebuild quietly after feedback so rows refill (off in tests that check the immediate edit). */
    private val rebuildAfterFeedback: Boolean = true,
) {
    private val _state = MutableStateFlow(HomeEngineState())
    val state: StateFlow<HomeEngineState> = _state.asStateFlow()
    private val lock = Mutex()
    private var job: Job? = null
    private var lastInputs: HomeEngineInputs? = null
    private var lastSignature: String? = null
    private var generation = 0
    /** Set by feedback: the next build keeps the order of the rows on screen, so nothing moves under the viewer's finger. */
    private var keepOrderFor: Int? = null

    /** What the page on screen was built with, so a row scrolled to its end loads more with the same taste and rules. */
    private class PageContext(
        val profileId: Int, val provider: ProviderContext, val taste: ProfileTaste, val context: HomeContext,
        val constraints: ProfileConstraints, val negative: Set<Int>, val epochDay: Long,
    )
    private var pageContext: PageContext? = null
    /** Where each row's sources stopped (per definition id), and rows with nothing more to load. */
    private val cursors = HashMap<String, RowCursor>()
    private val finished = HashSet<String>()
    private val loadingMore = HashSet<String>()

    // ------------------------------------------------------------------------------------------------ Building

    /**
     * Called whenever what the page depends on may have changed. Rebuilds only when the result would differ: another profile,
     * new recommendation signals, changed settings or feedback, another day, or a deliberate [refresh].
     */
    fun update(inputs: HomeEngineInputs, force: Boolean = false) {
        lastInputs = inputs
        prime(inputs.profileId, contextOf(inputs))
        val signature = signatureOf(inputs)
        val snapFresh = _state.value.fromSnapshot && clock() - _state.value.builtAtMs < snapshots.stableForMs
        if (!force && signature == lastSignature && (snapFresh || !_state.value.fromSnapshot) && _state.value.ready) return
        if (!force && job?.isActive == true && signature == lastSignature) return
        lastSignature = signature
        job?.cancel()
        job = scope.launch { runCatching { build(inputs, signature) } }
    }

    /**
     * Switches to [profileId] without building: cancels the previous profile's build and shows this profile's saved page, if a
     * recent one exists, so Home has its rows before the recommendation signals the next build needs are ready.
     */
    fun prime(profileId: Int, now: HomeContext? = null) {
        if (_state.value.profileId == profileId) {
            // Rows named for a time ("Late Night Laughs") leave the screen as soon as their time is over, before any rebuild.
            if (now != null && _state.value.rows.any { !it.definition.context.allowsTime(now) }) {
                _state.value = _state.value.copy(rows = _state.value.rows.filter { it.definition.context.allowsTime(now) })
            }
            return
        }
        job?.cancel()
        if (lastInputs?.profileId != profileId) lastInputs = null
        pageContext = null
        cursors.clear()
        finished.clear()
        val settings = feedback.settings(profileId)
        val snap = snapshots.load(profileId, clock())
        val rows = snap?.rows.orEmpty().filter { now == null || it.definition.context.allowsTime(now) }
        _state.value = HomeEngineState(
            profileId = profileId, rows = rows, fromSnapshot = snap != null, builtAtMs = snap?.savedAtMs ?: 0L,
            ready = snap != null, settings = settings, canUndo = feedback.canUndo(profileId), lastAction = feedback.lastAction(profileId),
        )
        lastSignature = snap?.signature
    }

    /** Builds now and returns the result (tests and the diagnostics screen's "rebuild"). */
    suspend fun buildNow(inputs: HomeEngineInputs): HomeEngineState {
        if (_state.value.profileId != inputs.profileId) {
            job?.cancel()
            _state.value = HomeEngineState(profileId = inputs.profileId, settings = feedback.settings(inputs.profileId))
        }
        lastInputs = inputs
        val signature = signatureOf(inputs)
        lastSignature = signature
        build(inputs, signature)
        return _state.value
    }

    /** A deliberate pull to refresh: a new exploration generation and fresh answers. */
    fun refresh() {
        generation++
        lastInputs?.let { update(it, force = true) }
    }

    private fun contextOf(inputs: HomeEngineInputs) = HomeContext.of(inputs.today, inputs.hour, inputs.region, generation)

    private fun signatureOf(inputs: HomeEngineInputs): String {
        val p = inputs.profileId
        val signals = inputs.recommendations?.homeSignals
        val history = signals?.history.orEmpty()
        val historyHash = history.sumOf { (e, m) -> (m.key.hashCode() + 31 * (e.rating ?: 0) + 7 * e.episodesWatched + (if (e.finishedMovie) 3 else 0)).toLong() }
        return listOf(
            p, snapshots.signature(feedback.settings(p), feedback.hiddenRows(p), contextOf(inputs)), inputs.today, history.size, historyHash,
            feedback.titles(p).size, feedback.rows(p).hashCode(), inputs.anchorsAvailable.hashCode(), generation,
            signals != null,
        ).joinToString("#")
    }

    /** The taste the ranking uses, honouring the profile's settings (spec 19). */
    fun tasteFor(profileId: Int, signals: HomeSignals?, nowMs: Long, utcOffsetMinutes: Int = 0): ProfileTaste {
        val settings = feedback.settings(profileId)
        if (!settings.personalize) return ProfileTaste.empty(profileId)
        val history = if (settings.useHistory) signals?.history.orEmpty() else signals?.history.orEmpty().filter { (e, _) -> e.rating != null && !e.watched && !e.saved }
        val interactions = PersonalCandidates.interactionsFromHistory(history, feedback.titles(profileId), settings.useRatings)
        return ProfileTasteEngine.build(profileId, interactions, nowMs, utcOffsetMinutes = utcOffsetMinutes)
    }

    private suspend fun personalSignals(signals: HomeSignals?, recs: RecommendationState?, taste: ProfileTaste, today: String, nowMs: Long, fb: List<TitleFeedback>): PersonalSignals {
        val history = signals?.history.orEmpty()
        val hasSeries = history.any { (e, _) -> e.tv && e.episodesWatched > 0 }
        val input = PersonalInput(signals, recs, taste, today, nowMs, fb)
        val pure = PersonalSource.entries.filter { it !in NETWORK_SOURCES }
        val available = HashSet<PersonalSource>()
        if (signals != null || recs != null) {
            // Cheap sources are checked by building them (no requests); the few that ask TMDB are allowed when their premise holds.
            pure.forEach { s ->
                val rows = runCatching { PersonalCandidates.build(s, input, null) }.getOrNull()
                if (rows != null && rows.items.size >= 2) available += s
            }
            if (hasSeries) { available += PersonalSource.NewEpisodes; available += PersonalSource.NewSeasons }
            if (taste.studios.top(6).any { (id, v) -> v >= 0.35 && HomeRegistryData.studios.any { it.tmdbId == id } }) available += PersonalSource.FavouriteStudios
            if ((taste.decades.top(1).firstOrNull()?.second ?: 0.0) >= 0.6 && taste.evidenceTitles >= 12) available += PersonalSource.FavouriteDecade
        }
        return PersonalSignals(
            hasHistory = history.count { it.first.started } >= 3,
            hasRatings = history.any { it.first.rating != null },
            hasWatchlist = history.any { it.first.saved },
            hasSeries = hasSeries,
            available = available,
        )
    }

    private suspend fun build(inputs: HomeEngineInputs, signature: String) {
        val t0 = clock()
        val timer = kotlin.time.TimeSource.Monotonic.markNow()
        val p = inputs.profileId
        _state.value = _state.value.copy(loading = true)
        scheduler?.resetStats()
        val recs = inputs.recommendations?.takeIf { it.profileId == null || it.profileId == p }
        val signals = recs?.homeSignals
        val settings = feedback.settings(p)
        val ctx = contextOf(inputs)
        val fb = feedback.titles(p)
        val taste = tasteFor(p, signals, t0, inputs.utcOffsetMinutes)
        val personal = personalSignals(signals, recs, taste, inputs.today, t0, fb)
        val today = ctx.epochDay
        val composerInput = ComposerInput(
            profileId = p, taste = taste, signals = personal, context = ctx, settings = settings, hiddenRows = feedback.hiddenRows(p),
            rowBoost = { feedback.rowBoost(p, it) }, ignored = { id -> exposure.ignored(p, today, id) }, anchorsAvailable = inputs.anchorsAvailable,
        )
        val plan = HomePageComposer.plan(composerInput)
        val t1 = timer.elapsedNow().inWholeMilliseconds
        val providerCtx = ProviderContext(
            profileId = p, today = inputs.today, nowMs = t0, region = inputs.region, taste = taste, signals = signals, recommendations = recs,
            feedback = fb, anchorPreviewIds = inputs.anchorPreviewIds,
        )
        val constraints = constraintsFor(p, signals, settings)
        val negative = feedback.negativeKeywords(p)
        val showProgressively = !_state.value.ready || _state.value.rows.isEmpty()
        val fetched = LinkedHashMap<String, FetchedRow>()
        var page = ComposedPage(emptyList(), emptyList())
        for (batch in plan.filter { it.definition.sources.none { s -> s is CandidateSource.Anchor } }.chunked(progressiveBatch)) {
            val results = coroutineScope {
                batch.map { row -> async { row.definition.id to runCatching { provider.fetch(row.definition, providerCtx) }.getOrDefault(FetchedRow(emptyList())) } }.awaitAll()
            }
            results.forEach { (id, r) -> fetched[id] = r }
            if (showProgressively) {
                page = HomePageComposer.assemble(composerInput, plan, fetched, constraints, { exposure.titleExposure(p, today, it) }, negative)
                if (lastInputs?.profileId == p) _state.value = _state.value.copy(rows = page.rows, fromSnapshot = false, ready = true)
            }
        }
        page = HomePageComposer.assemble(composerInput, plan, fetched, constraints, { exposure.titleExposure(p, today, it) }, negative)
        // Second round: rows that came back thin or overlapped are replaced by the next best definitions, never by filler.
        var fullPlan = plan
        if (page.rows.size < composerInput.engineTarget) {
            val more = HomePageComposer.plan(composerInput, exclude = plan.mapTo(HashSet()) { it.definition.id })
                .filter { it.reason != "anchor" }.take(SECOND_ROUND).map { it.copy(reason = "spare") }
            if (more.isNotEmpty()) {
                val results = coroutineScope {
                    more.map { row -> async { row.definition.id to runCatching { provider.fetch(row.definition, providerCtx) }.getOrDefault(FetchedRow(emptyList())) } }.awaitAll()
                }
                results.forEach { (id, r) -> fetched[id] = r }
                fullPlan = plan + more
                page = HomePageComposer.assemble(composerInput, fullPlan, fetched, constraints, { exposure.titleExposure(p, today, it) }, negative)
            }
        }
        val t2 = timer.elapsedNow().inWholeMilliseconds
        val t3 = timer.elapsedNow().inWholeMilliseconds
        val savedAt = clock()
        if (lastInputs?.profileId != p) return
        if (keepOrderFor == p) {
            keepOrderFor = null
            // Rows already on screen stay where they are; rows that refill the page join at the end in the engine's order.
            val onScreen = _state.value.rows.withIndex().associate { (i, r) -> r.definition.id to i }
            if (onScreen.isNotEmpty()) page = page.copy(rows = page.rows.sortedBy { onScreen[it.definition.id] ?: Int.MAX_VALUE })
            // A row the viewer had scrolled far into keeps the titles it had loaded (still eligible, not on another row), so it
            // does not snap back to its first load under their finger.
            val previous = _state.value.rows.associateBy { it.definition.id }
            val used = page.rows.flatMapTo(HashSet()) { r -> r.items.map { it.key } }
            page = page.copy(rows = page.rows.map { r ->
                val before = previous[r.definition.id] ?: return@map r
                if (before.items.size <= r.items.size) return@map r
                val extra = before.items.filter { c -> c.key !in used && HomeEligibility.reject(r.definition, c, inputs.today, constraints) == null }
                extra.forEach { used += it.key }
                r.copy(items = r.items + extra)
            })
        }
        pageContext = PageContext(p, providerCtx, taste, ctx, constraints, negative, today)
        cursors.clear()
        finished.clear()
        fetched.forEach { (id, f) -> f.cursor?.let { cursors[id] = it } }
        exposure.recordPage(p, today, page.rows.map { it.definition.id to it.items.map { c -> c.key } })
        snapshots.save(p, savedAt, signature, page.rows)
        val stats = scheduler?.stats ?: SchedulerStats()
        val diagnostics = HomeEngineDiagnostics(
            profileId = p, builtAtMs = savedAt, context = ctx, taste = TasteSummary.of(taste), plan = fullPlan.map { PlanEntry(it.definition.id, it.estimate, it.reason) },
            rows = page.diagnostics, scheduler = stats, planMs = t1, fetchMs = t2 - t1, assembleMs = t3 - t2, totalMs = t3,
            personalSources = personal.available.map { it.name }.sorted(), registryVersion = CuratedContentRegistry.version,
        )
        lock.withLock {
            _state.value = _state.value.copy(
                profileId = p, rows = page.rows, loading = false, fromSnapshot = false, builtAtMs = savedAt, ready = true, settings = settings,
                canUndo = feedback.canUndo(p), lastAction = feedback.lastAction(p), diagnostics = diagnostics,
            )
        }
    }

    private fun pageContextFor(inputs: HomeEngineInputs): PageContext {
        val p = inputs.profileId
        val now = clock()
        val recs = inputs.recommendations?.takeIf { it.profileId == null || it.profileId == p }
        val signals = recs?.homeSignals
        val ctx = contextOf(inputs)
        val fb = feedback.titles(p)
        val taste = tasteFor(p, signals, now, inputs.utcOffsetMinutes)
        val provider = ProviderContext(p, inputs.today, now, inputs.region, taste, signals, recs, fb, inputs.anchorPreviewIds)
        return PageContext(p, provider, taste, ctx, constraintsFor(p, signals, feedback.settings(p)), feedback.negativeKeywords(p), ctx.epochDay)
    }

    // ------------------------------------------------------------------------------------------------ Endless rows

    /**
     * A row was scrolled to its end: loads its next titles from where its sources stopped and adds them to the row. They pass
     * the same rules as the first load (eligibility for this profile, nothing already on the page) and are ranked and spread the
     * same way. Does nothing while the row is loading, or once its sources have no more.
     */
    fun loadMore(definitionId: String) {
        val p = profile() ?: return
        if (definitionId in finished || !loadingMore.add(definitionId)) return
        scope.launch {
            try {
                val pc = pageContext?.takeIf { it.profileId == p }
                    ?: lastInputs?.takeIf { it.profileId == p }?.let { pageContextFor(it).also { c -> pageContext = c } }
                    ?: return@launch
                repeat(3) {
                    val row = _state.value.rows.firstOrNull { it.definition.id == definitionId } ?: return@launch
                    // A row from the saved page has no cursor yet: its sources are read again from the start, skipping what is shown.
                    val cursor = cursors[definitionId] ?: RowCursor()
                    if (cursor.exhausted) { finished += definitionId; return@launch }
                    val onPage = _state.value.rows.flatMapTo(HashSet()) { r -> r.items.map { it.key } }
                    val got = runCatching { provider.more(row.definition, pc.provider, cursor, onPage, MORE_BATCH) }.getOrNull() ?: return@launch
                    val next = got.cursor ?: cursor.copy(exhausted = true)
                    cursors[definitionId] = next
                    val fresh = got.items.distinctBy { it.key }
                        .filter { it.key !in onPage && HomeEligibility.reject(row.definition, it, pc.provider.today, pc.constraints) == null }
                    if (fresh.isNotEmpty()) {
                        val ranked = HomeRankingEngine.rankTitles(row.definition, fresh, pc.taste, pc.context, { exposure.titleExposure(p, pc.epochDay, it) }, pc.negative)
                            .map { it.candidate }
                        lock.withLock {
                            val current = _state.value
                            if (current.profileId != p) return@withLock
                            val taken = current.rows.filter { it.definition.id != definitionId }.flatMapTo(HashSet()) { r -> r.items.map { it.key } }
                            current.rows.firstOrNull { it.definition.id == definitionId }?.let { r ->
                                val own = r.items.mapTo(HashSet()) { it.key }
                                val add = ranked.filter { it.key !in own && it.key !in taken }
                                val items = TitleGroups.spread(r.items + add, keep = r.items.size)
                                _state.value = current.copy(rows = current.rows.map { if (it.definition.id == definitionId) it.copy(items = items) else it })
                            }
                        }
                        return@launch
                    }
                    if (next.exhausted) { finished += definitionId; return@launch }
                }
            } finally {
                loadingMore -= definitionId
            }
        }
    }

    private fun constraintsFor(profileId: Int, signals: HomeSignals?, settings: HomeEngineSettings): ProfileConstraints {
        val history = signals?.history.orEmpty()
        val watched = history.filter { (e, _) -> (!e.tv && e.finishedMovie) || (e.tv && e.seriesCompleted) }.mapTo(HashSet()) { it.second.key }
        val disliked = history.filter { it.first.disliked }.mapTo(HashSet()) { it.second.key }
        val alreadyWatched = feedback.titles(profileId).filter { it.kind == TitleFeedbackKind.AlreadyWatched }.map { it.key }
        return ProfileConstraints(watched = watched + alreadyWatched, excluded = feedback.excludedKeys(profileId) + disliked, hideUpcoming = !settings.showUpcoming)
    }

    // ------------------------------------------------------------------------------------------------ Feedback (spec 18)

    private fun profile(): Int? = _state.value.profileId

    /** Applies feedback at once to what is on screen, then rebuilds quietly so rows refill. */
    private fun afterChange(localEdit: (List<HomeRowInstance>) -> List<HomeRowInstance>) {
        val p = profile() ?: return
        _state.value = _state.value.copy(rows = localEdit(_state.value.rows), canUndo = feedback.canUndo(p), lastAction = feedback.lastAction(p))
        if (!rebuildAfterFeedback) return
        scope.launch {
            delay(1_200)
            lastInputs?.takeIf { it.profileId == p }?.let {
                keepOrderFor = p
                update(it, force = true)
            }
        }
    }

    private fun withoutTitle(key: String): (List<HomeRowInstance>) -> List<HomeRowInstance> = { rows ->
        rows.map { r -> r.copy(items = r.items.filterNot { it.key == key }) }.filter { it.items.isNotEmpty() }
    }

    fun moreLikeThis(c: HomeCandidate) {
        val p = profile() ?: return
        feedback.setTitle(p, TitleFeedback(c.key, TitleFeedbackKind.MoreLikeThis, c.genres, c.keywords.take(10), clock(), c.name), "More like ${c.name}")
        afterChange { it }
    }

    fun notInterested(c: HomeCandidate) {
        val p = profile() ?: return
        feedback.setTitle(p, TitleFeedback(c.key, TitleFeedbackKind.NotInterested, c.genres, c.keywords.take(10), clock(), c.name), "Not interested in ${c.name}")
        afterChange(withoutTitle(c.key))
    }

    fun hideFromHome(c: HomeCandidate) {
        val p = profile() ?: return
        feedback.setTitle(p, TitleFeedback(c.key, TitleFeedbackKind.HideFromHome, atMs = clock(), name = c.name), "Hid ${c.name}")
        afterChange(withoutTitle(c.key))
    }

    /** Marking watched goes through the app's history; this records it so Home drops the title at once and Undo can bring it back. */
    fun alreadyWatched(c: HomeCandidate) {
        val p = profile() ?: return
        feedback.setTitle(p, TitleFeedback(c.key, TitleFeedbackKind.AlreadyWatched, atMs = clock(), name = c.name), "Marked ${c.name} watched")
        afterChange(withoutTitle(c.key))
    }

    fun rowFeedback(definitionId: String, kind: RowFeedbackKind) {
        val p = profile() ?: return
        val title = _state.value.rows.firstOrNull { it.definition.id == definitionId }?.title ?: definitionId
        val description = when (kind) {
            RowFeedbackKind.ShowMore -> "Show more \"$title\""
            RowFeedbackKind.ShowLess -> "Show less \"$title\""
            RowFeedbackKind.Hide -> "Hid \"$title\""
        }
        feedback.setRow(p, RowFeedback(definitionId, kind, clock(), title), description)
        afterChange { rows -> if (kind == RowFeedbackKind.Hide) rows.filterNot { it.definition.id == definitionId } else rows }
    }

    fun unhideRow(definitionId: String) {
        val p = profile() ?: return
        feedback.clearRow(p, definitionId, clock(), "Showed $definitionId again")
        afterChange { it }
    }

    fun unhideTitle(key: String) {
        val p = profile() ?: return
        feedback.clearTitle(p, key, clock(), "Showed a title again")
        afterChange { it }
    }

    /** Reverses the last feedback. Returns its description, or null when there was nothing to undo. */
    fun undo(): String? {
        val p = profile() ?: return null
        val tx = feedback.undo(p) ?: return null
        afterChange { it }
        return tx.description
    }

    fun hiddenRows(): List<RowFeedback> = profile()?.let { p -> feedback.rows(p).filter { it.kind == RowFeedbackKind.Hide } }.orEmpty()
    fun hiddenTitles(): List<TitleFeedback> = profile()?.let { p -> feedback.titles(p).filter { it.kind == TitleFeedbackKind.HideFromHome || it.kind == TitleFeedbackKind.NotInterested } }.orEmpty()

    fun updateSettings(settings: HomeEngineSettings) {
        val p = profile() ?: return
        feedback.updateSettings(p, settings)
        _state.value = _state.value.copy(settings = settings)
        keepOrderFor = null
        if (rebuildAfterFeedback) lastInputs?.let { update(it, force = true) }
    }

    /** Reset Recommendations (spec 19-20): clears feedback, exposure and the snapshot; history, favourites and watchlist stay. */
    fun reset(scope: RecommendationFeedbackStore.ResetScope) {
        val p = profile() ?: return
        feedback.reset(p, scope)
        if (scope == RecommendationFeedbackStore.ResetScope.Everything) exposure.reset(p)
        snapshots.clear(p)
        _state.value = _state.value.copy(canUndo = feedback.canUndo(p), lastAction = null)
        keepOrderFor = null
        if (rebuildAfterFeedback) lastInputs?.let { update(it, force = true) }
    }

    /** A title on the page was opened: its row counts as used (exploration rows that are never used are rested). */
    fun recordEngagement(definitionId: String) {
        val p = profile() ?: return
        val inputs = lastInputs ?: return
        exposure.recordEngagement(p, contextOf(inputs).epochDay, definitionId)
    }

    private companion object {
        const val SECOND_ROUND = 14
        /** Titles a row asks for each time it is scrolled to its end. */
        const val MORE_BATCH = 30
        val NETWORK_SOURCES = setOf(PersonalSource.NewEpisodes, PersonalSource.NewSeasons, PersonalSource.FavouriteStudios, PersonalSource.FavouriteDecade)
    }
}
