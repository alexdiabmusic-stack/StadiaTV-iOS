package com.nuvio.app.features.homeengine

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Prints Docs/HOME_ROW_CATALOG.md's table straight from the registry, so the document cannot drift from the code. The output
 * sits between ROW_CATALOG_BEGIN and ROW_CATALOG_END in the test's standard output.
 */
class HomeRowCatalogExport {
    private fun source(s: CandidateSource): String = when (s) {
        is CandidateSource.Anchor -> "app anchor (${s.anchor})"
        is CandidateSource.TmdbList -> "TMDB `${s.endpoint}`"
        is CandidateSource.Discover -> "TMDB discover/${if (s.tv) "tv" else "movie"}" + (if (s.keywords != null) " + keywords" else "")
        is CandidateSource.Curated -> "curated `${s.seedList}`" + if (s.exploreCollections.isEmpty()) "" else " + Explore ${s.exploreCollections.joinToString()}"
        is CandidateSource.Personal -> "personal ${s.source}"
        is CandidateSource.Episodes -> "episodes `${s.registryId}`"
        is CandidateSource.Collections -> if (s.ids.isNotEmpty()) "Explore cards ${s.ids.size}" else "Explore cards (${s.pickFromCategory})"
        CandidateSource.Universes -> "universe cards"
        is CandidateSource.Dated -> "dated ${s.kind}"
        is CandidateSource.Variants -> "variants: ${s.ids.size}"
    }

    @Test
    fun exportCatalog() {
        val defs = HomeRowRegistry.definitions
        val out = buildString {
            appendLine("ROW_CATALOG_BEGIN")
            appendLine("| # | id | Title | Family | Media | Source | Layout | Min | Context | Requires | Parent | On |")
            appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")
            for (d in defs.sortedWith(compareBy({ it.number }, { it.parent != null }, { it.id }))) {
                val ctx = buildList {
                    if (d.context.seasonalEvents.isNotEmpty()) add("season: " + d.context.seasonalEvents.joinToString())
                    if (d.context.dayParts.isNotEmpty()) add(d.context.dayParts.joinToString { it.name.lowercase() })
                    if (d.context.weekend) add("weekend")
                }.joinToString("; ")
                val src = (d.sources.map(::source) + d.fallback.map { "fallback " + source(it) }).joinToString("<br>")
                appendLine(
                    "| ${d.number} | `${d.id}` | ${d.title} | ${d.family} | ${d.media} | $src | ${d.layout} | ${d.minItems} | $ctx | " +
                        "${if (d.requires == SignalRequirement.None) "" else d.requires.name} | ${d.parent ?: ""} | ${if (d.enabled) "yes" else "no"} |",
                )
            }
            appendLine()
            appendLine("Totals: ${defs.size} definitions; ${HomeRowRegistry.primary.size} primary; ${defs.count { it.parent != null }} variants; " +
                "${HomeRowRegistry.selectable.size} selectable; spec numbers covered ${defs.map { it.number }.toSet().size} of 110.")
            appendLine("By family: " + RowFamily.entries.joinToString { f -> "$f ${defs.count { it.family == f }}" })
            appendLine("By layout: " + RowLayout.entries.joinToString { l -> "$l ${defs.count { it.layout == l }}" })
            appendLine("ROW_CATALOG_END")
        }
        println(out)
        assertTrue(defs.isNotEmpty())
    }
}
