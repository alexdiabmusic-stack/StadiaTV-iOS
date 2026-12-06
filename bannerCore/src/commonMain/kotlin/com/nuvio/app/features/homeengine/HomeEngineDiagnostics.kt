package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.ExploreTmdb

/** The profile's taste in a few readable lines (no titles, no ids that identify the person). */
data class TasteSummary(
    val confidence: Double,
    val evidenceTitles: Int,
    val ratedTitles: Int,
    val seriesShare: Double,
    val topGenres: List<Pair<String, Double>>,
    val recentGenres: List<Pair<String, Double>>,
    val topDecades: List<Pair<Int, Double>>,
    val topLanguages: List<Pair<String, Double>>,
    val dayPartHabits: Map<DayPart, Double>,
) {
    companion object {
        fun of(t: ProfileTaste): TasteSummary = TasteSummary(
            confidence = t.confidence, evidenceTitles = t.evidenceTitles, ratedTitles = t.ratedTitles, seriesShare = t.seriesShare,
            topGenres = t.genres.top(6).map { (ExploreTmdb.GENRE_NAMES[it.first] ?: it.first.toString()) to it.second },
            recentGenres = t.recentGenres.top(4).map { (ExploreTmdb.GENRE_NAMES[it.first] ?: it.first.toString()) to it.second },
            topDecades = t.decades.top(3), topLanguages = t.languages.top(3), dayPartHabits = t.dayPartHabits,
        )
    }
}

data class PlanEntry(val definitionId: String, val estimate: Double, val reason: String)

/**
 * Development diagnostics (spec 20): why each row is on the page (or isn't), what each row retrieved, rejected and showed,
 * request counts and timings. Holds no tokens, URLs or personal data beyond the taste summary.
 */
data class HomeEngineDiagnostics(
    val profileId: Int,
    val builtAtMs: Long,
    val context: HomeContext,
    val taste: TasteSummary,
    val plan: List<PlanEntry>,
    val rows: List<RowDiagnostics>,
    val scheduler: SchedulerStats,
    val planMs: Long,
    val fetchMs: Long,
    val assembleMs: Long,
    val totalMs: Long,
    val personalSources: List<String>,
    val registryVersion: String,
) {
    val shownRows: Int get() = rows.count { it.outcome == "shown" }

    fun report(): String = buildString {
        fun d(v: Double) = ((v * 100).toInt() / 100.0).toString()
        appendLine("Home engine · profile $profileId · ${context.date} ${context.hour}:00 (${context.dayPart}${if (context.weekend) ", weekend" else ""})")
        appendLine("Rows shown $shownRows · planned ${plan.size} · registry ${registryVersion}")
        appendLine("Time: plan ${planMs} ms, fetch ${fetchMs} ms, assemble ${assembleMs} ms, total ${totalMs} ms")
        appendLine(
            "TMDB: ${scheduler.network} requests, ${scheduler.cacheHits} cache hits, ${scheduler.coalesced} coalesced, " +
                "${scheduler.rateLimited} rate-limited, ${scheduler.failures} failed, max ${scheduler.maxInFlight} in flight",
        )
        appendLine("Taste: confidence ${d(taste.confidence)}, ${taste.evidenceTitles} titles, ${taste.ratedTitles} rated, series ${d(taste.seriesShare)}")
        appendLine("  genres " + taste.topGenres.joinToString { "${it.first} ${d(it.second)}" })
        appendLine("  lately " + taste.recentGenres.joinToString { "${it.first} ${d(it.second)}" })
        appendLine("  decades " + taste.topDecades.joinToString { "${it.first}s ${d(it.second)}" })
        val seasonal = SeasonalCalendar.active(context)
        if (seasonal.isNotEmpty()) appendLine("Seasonal: " + seasonal.joinToString { "${it.first} ${d(it.second)}" })
        appendLine("Personal sources available: " + personalSources.joinToString())
        appendLine()
        rows.forEach { r ->
            append(if (r.outcome == "shown") "● " else "○ ")
            append("${r.title} [${r.definitionId}] score ${d(r.score)} — ${r.outcome}")
            if (r.exploration) append(" (exploration)")
            appendLine()
            append("    ${r.source}: retrieved ${r.retrieved}, shown ${r.displayed}, duplicates removed ${r.duplicatesRemoved}")
            if (r.rejected.isNotEmpty()) append(", rejected " + r.rejected.entries.joinToString { "${it.key} ${it.value}" })
            appendLine()
            append("    ${r.requests} requests, ${r.fetchMs} ms")
            if (r.seasonalBonus > 0) append(", seasonal ${d(r.seasonalBonus)}")
            if (r.contextBonus > 0) append(", time of day +${d(r.contextBonus)}")
            appendLine()
            if (r.topTitles.isNotEmpty()) appendLine("    top: " + r.topTitles.joinToString { "${it.first} ${d(it.second)}" })
        }
        val notPlanned = HomeRowRegistry.selectable.map { it.id }.toSet() - plan.map { it.definitionId }.toSet()
        appendLine()
        appendLine("Not planned this time (${notPlanned.size}): " + notPlanned.sorted().joinToString())
    }
}
