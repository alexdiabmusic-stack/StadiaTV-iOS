package com.nuvio.app.features.providerhub

import com.nuvio.app.features.addons.AddonHttp
import com.nuvio.app.features.addons.RawHttpResponse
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
 * A live audit of the streaming hubs against the real TMDB, run by hand only (same switch as the Home audit):
 *
 *     ./gradlew :bannerCore:macosArm64Test --tests '*ProviderHubLiveAuditTest*' -PhomeAudit=<output dir> [-PhomeAuditLabel=hubs]
 *
 * For each service: the region and provider ids found, the catalogue's size, the hero, and the first rows of its home page
 * (how many titles each found, and its first few), with hidden rows listed. The TMDB key is read from local.properties and
 * never printed. No profile is used, so personal rows are skipped.
 */
@OptIn(ExperimentalForeignApi::class)
class ProviderHubLiveAuditTest {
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
        val label = env("HOME_AUDIT_LABEL") ?: "hubs"
        val key = env("HOME_AUDIT_PROPS")?.let(::readLines).orEmpty()
            .firstOrNull { it.startsWith("TMDB_API_KEY=") }?.substringAfter("=")?.trim()
            ?: error("TMDB_API_KEY not found in local.properties")
        TmdbRuntime.apiKey = { key }
        val client = HttpClient(Darwin)
        AddonHttp.backend = object : AddonHttp.Backend {
            override suspend fun getText(url: String): String = client.get(url).bodyAsText()
            override suspend fun postJson(url: String, body: String): String = error("unused")
            override suspend fun getTextWithHeaders(url: String, headers: Map<String, String>): String = getText(url)
            override suspend fun postJsonWithHeaders(url: String, body: String, headers: Map<String, String>): String = error("unused")
            override suspend fun requestRaw(method: String, url: String, headers: Map<String, String>, body: String, followRedirects: Boolean, maxResponseBodyBytes: Int, bodyBytes: ByteArray?): RawHttpResponse = error("unused")
        }
        val today = CoreClock.todayIsoDate()
        val r = StringBuilder()
        r.append("# Streaming hubs live audit: $label ($today)\n\n")
        r.append("Live TMDB answers through the hub engine. No profile: Continue Watching, My List and the personal rows are not shown here. ")
        r.append("A row is hidden on the phone when it finds fewer titles than its minimum.\n\n")
        runBlocking {
            for (p in StreamingProviders.all) auditProvider(p, r)
        }
        client.close()
        write("$outDir/hub-audit-$label.md", r.toString())
    }

    private suspend fun auditProvider(p: StreamingProvider, r: StringBuilder) {
        val ctx = ProviderHubEngine.open(p)
        r.append("## ${p.name}\n\n")
        r.append("- Region ${ctx.region}${if (ctx.fellBackToDefault) " (fallback)" else ""}, provider ids ${ctx.providerIds}\n")
        val movies = ProviderHubEngine.browse(ctx, false, null, null, ProviderHubEngine.BrowseOrder.Popular, 1)
        val shows = ProviderHubEngine.browse(ctx, true, null, null, ProviderHubEngine.BrowseOrder.Popular, 1)
        r.append("- Catalogue: ${movies.totalResults} films, ${shows.totalResults} series (TMDB counts)\n")
        val seed = ProviderHubEngine.daySeed(p)
        val heroes = ProviderHubEngine.heroes(ctx, HubPage.Home, null, 5, seed)
        r.append("- Hero: ${heroes.joinToString { it.preview.name + (if (it.logoUrl != null) " [logo]" else "") + (if (it.isOriginal) " [original]" else "") }}\n")
        val plan = StreamingProviders.plan(p, HubPage.Home, ProviderHubEngine.month(), seed)
        r.append("- Home plan: ${plan.size} rows; directory: ${StreamingProviders.directory(p).size} categories\n\n")
        r.append("| # | Row | Titles (first load) | More? | First titles |\n|---|---|---|---|---|\n")
        var shown = 0
        var hidden = 0
        for ((i, def) in plan.take(36).withIndex()) {
            if (def.personal != null) continue
            val loaded = runCatching { ProviderHubEngine.loadRow(ctx, def, null) }.getOrNull()
            val items = loaded?.first?.items.orEmpty()
            val ok = items.size >= def.minItems
            if (ok) shown++ else hidden++
            val title = (loaded?.first?.title ?: def.title).replace("|", "/")
            r.append("| ${i + 1} | ${if (ok) title else "~~$title~~ (hidden)"} | ${items.size} | ${if (loaded?.first?.exhausted == false) "yes" else "no"} | ${items.take(4).joinToString { it.name.replace("|", "/") }} |\n")
        }
        r.append("\nFirst 36 plan rows: $shown shown, $hidden hidden.\n\n")
        val brand = p.brands.firstOrNull()
        if (brand != null) {
            val bp = StreamingProviders.plan(p, HubPage(HubPageKind.Brand, brand.id), ProviderHubEngine.month(), seed)
            val counts = bp.take(8).map { def -> def.title to (runCatching { ProviderHubEngine.loadRow(ctx, def, null)?.first?.items?.size }.getOrNull() ?: 0) }
            r.append("Brand page ${brand.name}: ${counts.joinToString { "${it.first} ${it.second}" }}\n\n")
        }
        val query = when (p.id) {
            StreamingProviderId.Netflix -> "stranger things"
            StreamingProviderId.DisneyPlus -> "toy story"
            StreamingProviderId.PrimeVideo -> "the boys"
            StreamingProviderId.HboMax -> "the last of us"
            StreamingProviderId.AppleTv -> "severance"
            StreamingProviderId.Peacock -> "the office"
        }
        val (found, checked) = ProviderHubEngine.search(ctx, query)
        r.append("Search \"$query\": ${found.size} carried of $checked matches: ${found.take(5).joinToString { it.name }}\n\n")
    }
}
