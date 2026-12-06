package com.nuvio.app.features.homeengine

import com.nuvio.app.features.home.MetaPreview
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The last composed page per profile (spec 21: progressive loading, snapshot stability). Home opens with it at once and a
 * fresh build replaces it in one go. The plan (which rows, in which order) is reused for [stableForMs] unless the profile's
 * settings or the seasonal situation changed, so rows don't reshuffle on every launch. Only what a card needs is stored.
 */
class HomeSnapshotCache(
    private val store: EngineStore = EngineStore.platform,
    private val maxAgeMs: Long = 3L * 24 * 60 * 60 * 1000,
    val stableForMs: Long = 8L * 60 * 60 * 1000,
) {
    @Serializable
    private data class Item(
        val key: String, val tmdb: Int, val tv: Boolean, val id: String, val type: String, val name: String,
        val poster: String? = null, val banner: String? = null, val description: String? = null, val date: String? = null,
        val genres: List<Int> = emptyList(), val label: String? = null, val reason: String? = null,
        val season: Int? = null, val episode: Int? = null, val upcoming: Boolean = false,
    )

    @Serializable
    private data class Row(val id: String, val title: String, val items: List<Item>, val score: Double, val exploration: Boolean = false, val collections: List<String> = emptyList(), val why: String? = null)

    @Serializable
    private data class Blob(val version: Int = 1, val savedAtMs: Long, val signature: String, val rows: List<Row>)

    data class Snapshot(val savedAtMs: Long, val signature: String, val rows: List<HomeRowInstance>)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private fun key(profileId: Int) = "snapshot_p$profileId"

    /** What a snapshot's plan depends on besides time: settings, hidden rows, the in-season events and the registry. */
    fun signature(settings: HomeEngineSettings, hiddenRows: Set<String>, ctx: HomeContext): String {
        val seasonal = SeasonalCalendar.events.filter { SeasonalCalendar.relevance(it.id, ctx) >= 0.05 }.joinToString(",") { it.id }
        // The part of the day and the weekend change which rows suit now (and allow the rows named for a time), so a page built
        // late at night is not kept into the morning.
        val timeRows = HomeRowRegistry.definitions.filter { it.context.onlyHours.isNotEmpty() || it.context.onlyWeekend }
            .filter { it.context.allowsTime(ctx) }.joinToString(",") { it.id }
        return listOf(
            settings.toString().hashCode(), hiddenRows.sorted().hashCode(), seasonal, CuratedContentRegistry.version, HomeRowRegistry.definitions.size,
            ctx.dayPart.name, ctx.weekend, timeRows,
        ).joinToString("|")
    }

    fun save(profileId: Int, nowMs: Long, signature: String, rows: List<HomeRowInstance>) {
        val blob = Blob(
            savedAtMs = nowMs, signature = signature,
            rows = rows.map { r ->
                Row(r.definition.id, r.title, r.items.map { c ->
                    val p = c.preview
                    Item(
                        c.key, c.tmdbId, c.tv, p.id, p.type, p.name, p.poster, p.banner, p.description?.take(180), c.releaseDate, c.genres.take(4),
                        c.label, c.reason, c.season, c.episode, c.availability == Availability.Upcoming,
                    )
                }, r.score, r.exploration, r.collections, r.memberReason)
            },
        )
        store.write(key(profileId), json.encodeToString(Blob.serializer(), blob))
    }

    /** The saved page, or null when there is none, it is too old, or a definition it names no longer exists. */
    fun load(profileId: Int, nowMs: Long): Snapshot? {
        val text = store.read(key(profileId)) ?: return null
        val blob = runCatching { json.decodeFromString(Blob.serializer(), text) }.getOrNull() ?: return null
        if (nowMs - blob.savedAtMs > maxAgeMs) return null
        val rows = blob.rows.mapNotNull { r ->
            val def = HomeRowRegistry[r.id] ?: return@mapNotNull null
            HomeRowInstance(def, r.title, r.items.map { i ->
                val preview = MetaPreview(
                    id = i.id, type = i.type, name = i.name, poster = i.poster, rawPosterUrl = i.poster, banner = i.banner,
                    description = i.description, releaseInfo = i.date?.take(4), rawReleaseDate = i.date,
                )
                HomeCandidate(
                    key = i.key, tmdbId = i.tmdb, tv = i.tv, name = i.name, preview = preview, genres = i.genres, releaseDate = i.date,
                    label = i.label, reason = i.reason, season = i.season, episode = i.episode,
                    availability = if (i.upcoming) Availability.Upcoming else Availability.ReleasedForHome,
                )
            }, r.score, "snapshot", r.collections, r.exploration, r.why)
        }
        return Snapshot(blob.savedAtMs, blob.signature, rows)
    }

    fun clear(profileId: Int) = store.write(key(profileId), null)
}
