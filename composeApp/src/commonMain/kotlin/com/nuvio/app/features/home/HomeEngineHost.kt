package com.nuvio.app.features.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.VisibilityOff
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.features.homeengine.HomeAnchor
import com.nuvio.app.features.homeengine.HomeCandidate
import com.nuvio.app.features.homeengine.HomeEngine
import com.nuvio.app.features.homeengine.HomeEngineInputs
import com.nuvio.app.features.homeengine.HomeRowInstance
import com.nuvio.app.features.homeengine.TmdbHomeCandidateProvider
import com.nuvio.app.features.homeengine.TmdbRequestScheduler
import com.nuvio.app.features.recommendations.RecommendationState
import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.CoreKeyValue
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app's one Home engine (bannerCore homeengine) and the switch that turns it on. With it off, or while it has nothing for
 * the profile yet, Home shows the previous rows, so the engine can be rolled back from Settings without an update.
 */
internal object HomeEngineHost {
    private const val STORE = "home"
    private const val KEY = "smart_home"

    private val _enabled = MutableStateFlow(runCatching { CoreKeyValue.getString(STORE, KEY) != "off" }.getOrDefault(true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        com.nuvio.app.features.recommendations.RecommendationEngine.wantsHomeSignals = on
        runCatching { CoreKeyValue.putString(STORE, KEY, if (on) "on" else "off") }
    }

    val scheduler: TmdbRequestScheduler by lazy { TmdbRequestScheduler() }
    val engine: HomeEngine by lazy { HomeEngine(TmdbHomeCandidateProvider(scheduler), scheduler) }

    /** Called by Home whenever what the page depends on may have changed; the engine skips builds that would not differ. */
    fun update(
        profileId: Int,
        recommendations: RecommendationState,
        anchors: Set<HomeAnchor>,
        anchorPreviewIds: Set<String>,
        region: String,
    ) {
        val (today, hour) = localMoment()
        engine.prime(profileId, com.nuvio.app.features.homeengine.HomeContext.of(today, hour, region))
        // The build needs the recommendation engine's signals (history, ratings, seeds). A state restored from disk has none, so
        // until the fresh one arrives Home shows the saved page (or the previous rows) instead of building a generic page twice.
        if (recommendations.homeSignals == null) {
            HomeEngineTiming.mark("waiting for recommendation signals")
            return
        }
        HomeEngineTiming.mark("recommendation signals ready (${recommendations.homeSignals?.history?.size ?: 0} history titles)")
        val startOfDay = CurrentDateProvider.localStartOfDayEpochMs(today)
        val utcMidnight = com.nuvio.app.features.discovery.IsoDates.epochDay(today)?.let { it * 86_400_000L }
        val offset = if (startOfDay != null && utcMidnight != null) ((utcMidnight - startOfDay) / 60_000L).toInt() else 0
        engine.update(
            HomeEngineInputs(
                profileId = profileId,
                recommendations = recommendations,
                anchorsAvailable = anchors,
                anchorPreviewIds = anchorPreviewIds,
                today = today,
                hour = hour,
                utcOffsetMinutes = offset,
                region = region,
            ),
        )
    }

    /** The viewer's local date and hour (0-23). */
    fun localMoment(): Pair<String, Int> {
        val today = CurrentDateProvider.todayIsoDate()
        val startOfDay = CurrentDateProvider.localStartOfDayEpochMs(today)
        val hour = startOfDay?.let { ((CoreClock.nowMs() - it) / 3_600_000L).toInt().coerceIn(0, 23) } ?: 20
        return today to hour
    }

    /**
     * Changes whenever the rows that suit "now" may change: a new date, another part of the day, the weekend starting or ending,
     * or a row named for a time ("Late Night Laughs") coming into or out of its hours. Home re-runs [update] when it changes, so
     * a page open since last night is rebuilt for the morning without a relaunch.
     */
    fun momentKey(region: String): String {
        val (today, hour) = localMoment()
        val ctx = com.nuvio.app.features.homeengine.HomeContext.of(today, hour, region)
        val timeRows = com.nuvio.app.features.homeengine.HomeRowRegistry.definitions
            .filter { (it.context.onlyHours.isNotEmpty() || it.context.onlyWeekend) && it.context.allowsTime(ctx) }
            .joinToString(",") { it.id }
        return "$today|${ctx.dayPart}|${ctx.weekend}|$timeRows"
    }

    /** The engine row and candidate a poster on Home belongs to, if it is on an engine row. */
    fun find(previewId: String): Pair<HomeRowInstance, HomeCandidate>? {
        for (row in engine.state.value.rows) {
            row.items.firstOrNull { it.preview.id == previewId }?.let { return row to it }
        }
        return null
    }

    /** "Not interested" from the long-press menu, mirrored into the engine so its rows drop the title at once (and Undo works). */
    fun notInterested(previewId: String, value: Boolean) {
        val found = find(previewId)
        if (value) found?.let { engine.notInterested(it.second) }
    }

    /** "Mark watched" from the long-press menu: the app's history records it; the engine drops the title and can undo it. */
    fun markedWatched(previewId: String) {
        find(previewId)?.let { engine.alreadyWatched(it.second) }
    }

    fun opened(previewId: String) {
        find(previewId)?.let { engine.recordEngagement(it.first.definition.id) }
    }

    /**
     * The engine's own long-press actions for a title on an engine row: More Like This and Hide From Home, plus Undo for the
     * last change. Nothing for titles elsewhere on Home (their rows are not the engine's).
     */
    fun overlayActions(previewId: String): List<PosterZoomOverlayAction> {
        val state = engine.state.value
        val found = find(previewId)
        return buildList {
            if (found != null) {
                val c = found.second
                add(PosterZoomOverlayAction(icon = Icons.Rounded.AutoAwesome, label = "More Like This", onSelected = { engine.moreLikeThis(c) }))
                add(PosterZoomOverlayAction(icon = Icons.Rounded.VisibilityOff, label = "Hide From Home", onSelected = { engine.hideFromHome(c) }))
            }
            if (state.canUndo && state.lastAction != null) {
                add(PosterZoomOverlayAction(icon = Icons.AutoMirrored.Rounded.Undo, label = "Undo: ${state.lastAction}", onSelected = { engine.undo() }))
            }
        }
    }
}

/**
 * Debug timings for the old-versus-engine comparison: when Home first had its rows, measured from the Home screen's first
 * composition. Printed once per launch (and once per engine build) to the console; nothing is stored or sent anywhere.
 */
internal object HomeEngineTiming {
    private var startMs = 0L
    private var oldLogged = false
    private var engineLogged = false
    private var lastBuildLogged: Long? = null

    fun screenShown() {
        if (startMs == 0L) startMs = CoreClock.nowMs()
    }

    private fun since(): Long = if (startMs == 0L) -1 else CoreClock.nowMs() - startMs

    private val marks = HashSet<String>()

    fun mark(what: String) {
        if (!com.nuvio.app.isDebugBuild || !marks.add(what.substringBefore(" ("))) return
        println("[HomeTiming] $what at ${since()} ms")
    }

    fun oldRows(count: Int) {
        if (oldLogged || count == 0 || !com.nuvio.app.isDebugBuild) return
        oldLogged = true
        println("[HomeTiming] previous Home: $count TMDB rows at ${since()} ms")
    }

    fun engineRows(count: Int, fromSnapshot: Boolean, buildMs: Long?) {
        if (!com.nuvio.app.isDebugBuild) return
        if (!engineLogged) {
            engineLogged = true
            println("[HomeTiming] engine Home: $count rows at ${since()} ms (${if (fromSnapshot) "saved page" else "fresh build"})")
        }
        if (buildMs != null && buildMs != lastBuildLogged) {
            lastBuildLogged = buildMs
            val d = HomeEngineHost.engine.state.value.diagnostics
            println("[HomeTiming] engine build: $count rows, total $buildMs ms, plan ${d?.planMs} ms, fetch ${d?.fetchMs} ms, network ${d?.scheduler?.network}, cache hits ${d?.scheduler?.cacheHits}, max in flight ${d?.scheduler?.maxInFlight}, 429s ${d?.scheduler?.rateLimited}, at ${since()} ms")
            d?.let { println("[HomeEngineReport]\n" + it.report() + "[/HomeEngineReport]") }
        }
    }
}
