package com.nuvio.app.features.homeengine

import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.TmdbRuntime
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import kotlin.test.Test

/**
 * A live audit of the Home rows against the real TMDB, run by hand only:
 *
 *     ./gradlew :bannerCore:macosArm64Test --tests '*HomeLiveAuditTest*' -PhomeAudit=<output dir> [-PhomeAuditLabel=before]
 *
 * Without -PhomeAudit it does nothing, so the ordinary test run never touches the network. The TMDB key is read from the
 * project's local.properties and never printed; the report holds only titles, counts and row ids.
 *
 * Part A: every non-personal row on its own: how many titles it can show, and how far it reaches when scrolled.
 * Part B: whole pages for simulated profiles, morning and late at night: rows, titles per row, titles repeated across rows,
 * one group (franchise, character) bunching in a row, and rows named for a time.
 */
@OptIn(ExperimentalForeignApi::class)
class HomeLiveAuditTest {
    private fun env(name: String): String? = getenv(name)?.toKString()?.takeIf { it.isNotBlank() }

    private fun readLines(path: String): List<String> {
        val f = fopen(path, "r") ?: return emptyList()
        val out = ArrayList<String>()
        try {
            memScoped {
                val buf = allocArray<ByteVar>(4096)
                while (fgets(buf, 4096, f) != null) out += buf.toKString().trimEnd('\n', '\r')
            }
        } finally { fclose(f) }
        return out
    }

    private fun write(path: String, text: String) {
        val f = fopen(path, "w") ?: error("cannot write $path")
        try { fputs(text, f) } finally { fclose(f) }
    }

    @Test
    fun audit() {
        val outDir = env("HOME_AUDIT_OUT") ?: return
        val label = env("HOME_AUDIT_LABEL") ?: "audit"
        val key = env("HOME_AUDIT_PROPS")?.let(::readLines).orEmpty()
            .firstOrNull { it.startsWith("TMDB_API_KEY=") }?.substringAfter("=")?.trim()
            ?: error("TMDB_API_KEY not found in local.properties")
        TmdbRuntime.apiKey = { key }
        val client = HttpClient(Darwin)
        val scheduler = TmdbRequestScheduler(maxConcurrent = 4, maxEntries = 20_000, transport = { url ->
            val r = client.get(url)
            TransportResult(r.status.value, r.bodyAsText(), r.headers["Retry-After"]?.trim()?.toIntOrNull())
        })
        // Home availability is the app's own service; the audit counts titles as available, and says so in the report.
        val provider = TmdbHomeCandidateProvider(scheduler, availability = { _, _ -> true to null })
        val today = CoreClock.todayIsoDate()
        val report = StringBuilder()
        report.append("# Home live audit: $label ($today)\n\n")
        report.append("Live TMDB answers through the engine's own provider, eligibility, ranking and composer. Home availability is not ")
        report.append("checked here (every title counts as available), so the app can show slightly fewer recent titles.\n\n")
        runBlocking {
            partA(provider, scheduler, today, report)
            partB(provider, scheduler, today, report)
        }
        client.close()
        write("$outDir/home-audit-$label.md", report.toString())
    }

    // ------------------------------------------------------------------------------------------------ Part A: rows alone

    private suspend fun partA(provider: TmdbHomeCandidateProvider, scheduler: TmdbRequestScheduler, today: String, out: StringBuilder) {
        val ctx = ProviderContext(1, today, CoreClock.nowMs(), "US", ProfileTaste.empty(1), null, null)
        val hctx = HomeContext.of(today, 20)
        val defs = HomeRowRegistry.selectable.filter { d ->
            d.sources.none { it is CandidateSource.Personal || it is CandidateSource.Anchor || it is CandidateSource.Collections || it is CandidateSource.Universes } &&
                d.layout !in setOf(RowLayout.CollectionCards, RowLayout.WideFeature)
        }
        out.append("## A. Each row on its own (${defs.size} rows; neutral profile, nothing watched)\n\n")
        out.append("| Row | First load | Can show now | Reach when scrolled | Top group in first 20 | First titles |\n|---|---|---|---|---|---|\n")
        val reach = ArrayList<Pair<HomeRowDefinition, Int>>()
        val firstShown = ArrayList<Int>()
        val pools = LinkedHashMap<String, List<String>>()
        for (d in defs) {
            val f = runCatching { provider.fetch(d, ctx) }.getOrNull() ?: continue
            val ok = f.items.distinctBy { it.key }.filter { HomeEligibility.reject(d, it, today, ProfileConstraints()) == null }
            val ranked = HomeRankingEngine.rankTitles(d, ok, ProfileTaste.empty(1), hctx).map { it.candidate }
            val shown = minOf(ranked.size, d.maxItems)
            val deep = deepReach(provider, d, ctx, f, ok.mapTo(HashSet()) { it.key }, today)
            firstShown += shown
            reach += d to deep
            pools[d.id] = ranked.take(60).map { it.key }
            val head = ranked.take(20)
            val group = head.mapNotNull { TitleGroups.of(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val groupText = group?.takeIf { it.value >= 3 }?.let { "${it.key.substringAfter(':')} ×${it.value}" } ?: ""
            out.append("| ${d.title} `${d.id}` | ${f.items.distinctBy { it.key }.size} | $shown | $deep | $groupText | ")
            out.append(ranked.take(5).joinToString(", ") { it.name.replace("|", "/") }).append(" |\n")
        }
        val n = reach.size.coerceAtLeast(1)
        out.append("\n**Summary.** Rows: ${reach.size}. Titles a row shows today: median ${firstShown.sorted()[firstShown.size / 2]}, ")
        out.append("rows showing 20 or more: ${firstShown.count { it >= 20 }}. Reach when scrolled: rows with 100+: ${reach.count { it.second >= 100 }}, ")
        out.append("50-99: ${reach.count { it.second in 50..99 }}, under 50: ${reach.count { it.second < 50 }} (${reach.filter { it.second < 50 }.joinToString { "${it.first.id} ${it.second}" }}).\n\n")
        // How many rows each title could land in: the root of repetition across the page.
        val rowsPerTitle = pools.values.flatten().groupingBy { it }.eachCount()
        out.append("Titles in the first 60 of 3 or more rows: ${rowsPerTitle.count { it.value >= 3 }} of ${rowsPerTitle.size}. ")
        out.append("TMDB requests so far: ${scheduler.stats.network}, rate-limited ${scheduler.stats.rateLimited}, failed ${scheduler.stats.failures}.\n\n")
    }

    /** How many eligible titles the row reaches when scrolled to its end (or [CAP]), through the provider's own paging. */
    private suspend fun deepReach(provider: TmdbHomeCandidateProvider, d: HomeRowDefinition, ctx: ProviderContext, first: FetchedRow, seen: MutableSet<String>, today: String): Int {
        var cursor = first.cursor
        var count = seen.size
        var calls = 0
        while (count < CAP && cursor != null && !cursor.exhausted && calls < 12) {
            val more = provider.more(d, ctx, cursor, seen, 30)
            calls++
            cursor = more.cursor
            val fresh = more.items.filter { it.key !in seen && HomeEligibility.reject(d, it, today, ProfileConstraints()) == null }
            fresh.forEach { seen += it.key }
            count += fresh.size
            if (more.items.isEmpty() && cursor?.exhausted != false) break
        }
        return count
    }

    // ------------------------------------------------------------------------------------------------ Part B: whole pages

    private suspend fun partB(provider: TmdbHomeCandidateProvider, scheduler: TmdbRequestScheduler, today: String, out: StringBuilder) {
        out.append("## B. Whole pages (simulated profiles)\n\n")
        val profiles = listOf(HomeFixtures.Profile.Sitcom, HomeFixtures.Profile.Family, HomeFixtures.Profile.SciFi, HomeFixtures.Profile.New)
        for (profile in profiles) for (hour in listOf(9, 23)) {
            val store = MemoryEngineStore()
            val engine = HomeEngine(provider, scheduler, RecommendationFeedbackStore(store), HomeExposureTracker(store), HomeSnapshotCache(store), rebuildAfterFeedback = false)
            val id = profile.ordinal + 10
            val inputs = HomeEngineInputs(id, HomeFixtures.recommendationsFor(profile, id, CoreClock.nowMs()), today = today, hour = hour)
            val state = runCatching { engine.buildNow(inputs) }.getOrNull() ?: continue
            val rows = state.rows
            val counts = rows.flatMap { r -> r.items.map { it.key }.distinct() }.groupingBy { it }.eachCount()
            val repeated = counts.filter { it.value > 1 }
            val names = rows.flatMap { it.items }.associate { it.key to it.name }
            val timed = rows.filter { it.definition.context.onlyHours.isNotEmpty() || it.definition.context.onlyWeekend || it.definition.context.dayParts.isNotEmpty() }
            out.append("### $profile at ${hour}:00 — ${rows.size} engine rows + app anchors\n\n")
            out.append("Titles per row: ${rows.joinToString { it.items.size.toString() }}. ")
            out.append("Titles on more than one row: ${repeated.size}")
            if (repeated.isNotEmpty()) out.append(" (" + repeated.entries.sortedByDescending { it.value }.take(12).joinToString { "${names[it.key]} ×${it.value}" } + ")")
            out.append(". Time-linked rows: ${timed.joinToString { it.definition.id }.ifBlank { "none" }}.\n\n")
            out.append("| # | Row | Titles | Top group in first 20 | First titles |\n|---|---|---|---|---|\n")
            rows.forEachIndexed { i, r ->
                val group = r.items.take(20).mapNotNull { TitleGroups.of(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }
                val g = group?.takeIf { it.value >= 3 }?.let { "${it.key.substringAfter(':')} ×${it.value}" } ?: ""
                out.append("| ${i + 1} | ${r.title.replace("|", "/")} | ${r.items.size} | $g | ${r.items.take(6).joinToString(", ") { it.name.replace("|", "/") }} |\n")
            }
            out.append("\n")
        }
        out.append("TMDB requests in all: ${scheduler.stats.network}, rate-limited ${scheduler.stats.rateLimited}, failed ${scheduler.stats.failures}.\n")
    }

    private companion object {
        const val CAP = 150
    }
}
