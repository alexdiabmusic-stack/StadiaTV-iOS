package com.nuvio.app.features.recommendations

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * The last successful recommendations of a profile, kept on the device so Home has something to show the moment the app opens
 * (and with no network). One record per profile; a record is only ever read for the profile it was written for. The taste profile is
 * kept only as far as Home and Post-Play read it (the genre weights); a fresh build replaces all of it.
 */

@Serializable
internal data class StoredPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val posterShape: String = PosterShape.Poster.name,
    val description: String? = null,
    val releaseInfo: String? = null,
    val rawReleaseDate: String? = null,
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    val rawLandscapePosterUrl: String? = null,
    val runtime: String? = null,
    val status: String? = null,
    val ageRating: String? = null,
    val language: String? = null,
)

@Serializable
internal data class StoredRow(
    val kind: String,
    val title: String,
    val items: List<StoredPreview>,
    val labels: Map<String, String> = emptyMap(),
)

@Serializable
internal data class StoredRecommendations(
    val version: Int = VERSION,
    val profileId: Int,
    val fingerprint: Long,
    val builtAtMs: Long,
    val isPersonal: Boolean,
    val items: List<StoredPreview>,
    val reasons: Map<String, String> = emptyMap(),
    val rows: List<StoredRow> = emptyList(),
    val prominentRows: Int = 0,
    val scores: Map<String, Double> = emptyMap(),
    val evidenceCount: Int = 0,
    val genreTaste: Map<Int, Double> = emptyMap(),
    val seriesShare: Double = 0.5,
    val watchedTmdbKeys: List<String> = emptyList(),
    val completedSeriesTmdbKeys: List<String> = emptyList(),
) {
    companion object {
        const val VERSION = 1
    }
}

/** A restored record: what was built, when, and from which fingerprint of the inputs. */
internal data class RestoredRecommendations(val fingerprint: Long, val builtAtMs: Long, val state: RecommendationState)

internal object RecommendationSnapshots {
    const val STORE = "recommendations"
    fun key(profileId: Int) = "p$profileId"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(profileId: Int, fingerprint: Long, builtAtMs: Long, state: RecommendationState): String =
        json.encodeToString(
            StoredRecommendations.serializer(),
            StoredRecommendations(
                profileId = profileId,
                fingerprint = fingerprint,
                builtAtMs = builtAtMs,
                isPersonal = state.isPersonal,
                items = state.items.map(::storedPreview),
                reasons = state.reasons,
                rows = state.rows.map { StoredRow(it.kind.name, it.title, it.items.map(::storedPreview), it.labels) },
                prominentRows = state.prominentRows,
                scores = state.scores,
                evidenceCount = state.evidenceCount,
                genreTaste = state.taste.genres,
                seriesShare = state.taste.seriesShare,
                watchedTmdbKeys = state.watchedTmdbKeys.toList(),
                completedSeriesTmdbKeys = state.completedSeriesTmdbKeys.toList(),
            ),
        )

    /** The record for [profileId], or null when there is none, it is damaged, or it belongs to another profile or format. */
    fun decode(text: String?, profileId: Int): RestoredRecommendations? {
        if (text.isNullOrBlank()) return null
        val stored = runCatching { json.decodeFromString(StoredRecommendations.serializer(), text) }.getOrNull() ?: return null
        if (stored.version != StoredRecommendations.VERSION || stored.profileId != profileId) return null
        val rows = stored.rows.mapNotNull { row ->
            val kind = PersonalRowKind.entries.firstOrNull { it.name == row.kind } ?: return@mapNotNull null
            PersonalRow(kind, row.title, row.items.map(::preview), row.labels)
        }
        val state = RecommendationState(
            profileId = profileId,
            isPersonal = stored.isPersonal,
            items = stored.items.map(::preview),
            reasons = stored.reasons,
            rows = rows,
            prominentRows = stored.prominentRows.coerceAtMost(rows.size),
            taste = if (stored.genreTaste.isEmpty()) TasteProfile.EMPTY
            else TasteProfile(stored.genreTaste, emptyMap(), emptyMap(), emptyMap(), stored.seriesShare),
            scores = stored.scores,
            evidenceCount = stored.evidenceCount,
            watchedTmdbKeys = stored.watchedTmdbKeys.toSet(),
            completedSeriesTmdbKeys = stored.completedSeriesTmdbKeys.toSet(),
            loaded = true,
            restored = true,
        )
        return RestoredRecommendations(stored.fingerprint, stored.builtAtMs, state)
    }

    private fun storedPreview(p: MetaPreview) = StoredPreview(
        p.id, p.type, p.name, p.poster, p.banner, p.logo, p.posterShape.name, p.description, p.releaseInfo, p.rawReleaseDate,
        p.popularity, p.voteCount, p.imdbRating, p.genres, p.rawPosterUrl, p.landscapePoster, p.rawLandscapePosterUrl,
        p.runtime, p.status, p.ageRating, p.language,
    )

    private fun preview(s: StoredPreview) = MetaPreview(
        id = s.id, type = s.type, name = s.name, poster = s.poster, banner = s.banner, logo = s.logo,
        posterShape = PosterShape.entries.firstOrNull { it.name == s.posterShape } ?: PosterShape.Poster,
        description = s.description, releaseInfo = s.releaseInfo, rawReleaseDate = s.rawReleaseDate, popularity = s.popularity,
        voteCount = s.voteCount, imdbRating = s.imdbRating, genres = s.genres, rawPosterUrl = s.rawPosterUrl,
        landscapePoster = s.landscapePoster, rawLandscapePosterUrl = s.rawLandscapePosterUrl, runtime = s.runtime,
        status = s.status, ageRating = s.ageRating, language = s.language,
    )
}
