package com.nuvio.app.features.recommendations

import com.nuvio.app.features.home.MetaPreview

/**
 * The ways one title can be named. The same film arrives with an IMDb id from one source and a "tmdb:" id from another, so a title is
 * known by its id and also by its name with its year; two titles are the same if any of those agree.
 */
object TitleIdentity {
    fun year(releaseInfo: String?, rawReleaseDate: String? = null): Int? =
        (releaseInfo ?: rawReleaseDate)?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1870..2200 }

    fun keys(id: String, name: String, year: Int?): List<String> = buildList {
        if (id.isNotBlank()) add("id:${id.lowercase()}")
        val normalized = name.lowercase().filter { it.isLetterOrDigit() }
        if (normalized.isNotEmpty()) add("name:$normalized|${year ?: "?"}")
    }

    fun keys(p: MetaPreview): List<String> = keys(p.id, p.name, year(p.releaseInfo, p.rawReleaseDate))
}
