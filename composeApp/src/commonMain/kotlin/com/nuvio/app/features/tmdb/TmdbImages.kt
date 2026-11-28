package com.nuvio.app.features.tmdb

import com.nuvio.app.features.personalization.ArtworkKind
import com.nuvio.app.features.personalization.ArtworkOption
import com.nuvio.app.features.personalization.ArtworkSelector
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal fun tmdbImageLanguages(language: String): String {
    val normalizedLanguage = normalizeTmdbLanguage(language)
    return listOf(normalizedLanguage.substringBefore("-"), normalizedLanguage, "en", "null")
        .distinct()
        .joinToString(",")
}

/**
 * The best image for [kind]. The language rules decide which images are eligible (the viewer's own language with its region, then
 * the language alone, then English, then textless, exactly as before); among the images of that best language, the shared
 * [ArtworkSelector] picks by shape, resolution and how the community rated them, with a fixed tie-break so the choice never changes
 * between visits. An image list without sizes (older caches) falls back to TMDB's own order.
 */
internal fun List<TmdbImage>.selectBestLocalizedImagePath(
    normalizedLanguage: String,
    kind: ArtworkKind = ArtworkKind.BACKDROP,
    stableSeed: String = "",
): String? {
    val languageCode = normalizedLanguage.substringBefore("-")
    val regionCode = normalizedLanguage.substringAfter("-", "").uppercase().takeIf { it.length == 2 }
        ?: defaultLanguageRegions[languageCode]
    fun tier(image: TmdbImage): Int = when {
        image.iso6391 == languageCode && image.iso31661 == regionCode -> 0
        image.iso6391 == languageCode && image.iso31661 == null -> 1
        image.iso6391 == languageCode -> 2
        image.iso6391 == "en" -> 3
        image.iso6391 == null -> 4
        else -> 5
    }
    val usable = filter { !it.filePath.isNullOrBlank() }
    val bestTier = usable.minOfOrNull(::tier) ?: return null
    val eligible = usable.filter { tier(it) == bestTier }
    return eligible.pickWithArtworkSelector(kind, languageCode, stableSeed) ?: eligible.first().filePath?.trim()
}

/** The shared artwork rules applied to images that already share a language: null when none has a usable size. */
private fun List<TmdbImage>.pickWithArtworkSelector(kind: ArtworkKind, preferredLanguage: String, stableSeed: String): String? =
    ArtworkSelector.select(
        options = mapNotNull { image ->
            val path = image.filePath?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            ArtworkOption(
                url = path, kind = kind, language = image.iso6391, width = image.width, height = image.height,
                voteAverage = image.voteAverage, voteCount = image.voteCount,
            )
        },
        kind = kind,
        preferredLanguage = preferredLanguage,
        stableSeed = stableSeed,
    )

internal fun List<TmdbImage>.selectTitleLogoPath(
    normalizedLanguage: String,
    originalLanguage: String?,
    preferOriginal: Boolean,
): String? {
    val languageCode = normalizedLanguage.substringBefore("-").lowercase()
    val regionCode = normalizedLanguage.substringAfter("-", "").uppercase().takeIf { it.length == 2 }
        ?: defaultLanguageRegions[languageCode]
    val original = originalLanguage?.substringBefore("-")?.lowercase()?.takeIf(String::isNotBlank)
    fun rank(image: TmdbImage): Int? {
        val iso = image.iso6391?.lowercase()
        return when {
            preferOriginal && original != null && iso == original -> 0
            iso == languageCode && image.iso31661 == regionCode -> 1
            iso == languageCode && image.iso31661 == null -> 2
            iso == languageCode -> 3
            iso == "en" -> 4
            original != null && iso == original -> 5
            iso == null -> 6
            else -> null
        }
    }
    val ranked = asSequence()
        .filter { !it.filePath.isNullOrBlank() }
        .mapNotNull { image -> rank(image)?.let { image to it } }
        .toList()
    val bestRank = ranked.minOfOrNull { it.second } ?: return null
    val best = ranked.filter { it.second == bestRank }.map { it.first }
    // Logos of the same language are told apart by resolution and community votes, never by anything about what they show.
    return best.pickWithArtworkSelector(ArtworkKind.LOGO, languageCode, "") ?: best.first().filePath?.trim()
}

private val defaultLanguageRegions = mapOf(
    "pt" to "PT",
    "es" to "ES",
)

@Serializable
internal data class TmdbImagesResponse(
    val logos: List<TmdbImage> = emptyList(),
    val backdrops: List<TmdbImage> = emptyList(),
    val posters: List<TmdbImage> = emptyList(),
)

@Serializable
internal data class TmdbImage(
    @SerialName("file_path") val filePath: String? = null,
    @SerialName("iso_639_1") val iso6391: String? = null,
    @SerialName("iso_3166_1") val iso31661: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("vote_count") val voteCount: Int = 0,
)
