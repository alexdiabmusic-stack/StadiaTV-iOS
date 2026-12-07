package com.nuvio.app.features.family

import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.explore.ExploreTmdb.str
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** One title a parent found while searching in Family Center. */
data class FamilyTitleHit(val ref: ContentRef, val name: String, val year: String?, val series: Boolean, val poster: String?)

/**
 * The parent's title search in Family Center: films and series by name, each with the canonical [ContentRef] the policy engine
 * matches (TMDB id), so allowing or blocking one applies to it everywhere it appears, including every episode of a series.
 */
object FamilyTitleSearch {
    suspend fun search(query: String, limit: Int = 8): List<FamilyTitleHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return runCatching { ExploreTmdb.results("search/multi", mapOf("query" to q, "include_adult" to "false")) }
            .getOrDefault(emptyList())
            .mapNotNull { o ->
                val type = o.str("media_type")
                val id = (o["id"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                when (type) {
                    "movie" -> FamilyTitleHit(ContentRef.movie(id), o.str("title") ?: return@mapNotNull null, o.str("release_date")?.take(4), false, o.str("poster_path")?.let { "https://image.tmdb.org/t/p/w185$it" })
                    "tv" -> FamilyTitleHit(ContentRef.series(id), o.str("name") ?: return@mapNotNull null, o.str("first_air_date")?.take(4), true, o.str("poster_path")?.let { "https://image.tmdb.org/t/p/w185$it" })
                    else -> null
                }
            }
            .take(limit)
    }
}
