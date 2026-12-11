package com.nuvio.app.features.family

import kotlinx.serialization.Serializable

/** Where a certificate applies. Movie and TV certificates use different systems in most countries. */
@Serializable
enum class CertificationMedium { Movie, Tv }

/** How much a rating can be trusted for the thing being judged. */
@Serializable
enum class RatingConfidence {
    /** A certificate from the profile's preferred region, for this exact title. */
    Verified,
    /** No certificate from the preferred region; the strictest certificate from another region was used. */
    OtherRegion,
    /** A series-level certificate applied to one of its episodes (TMDB has no episode ratings). */
    SeriesLevel,
    /** A rating a parent set by hand. */
    ParentSet,
    /**
     * Live sport, which has no certificate system: every game counts as all ages, and what a profile may watch is decided by
     * the league, team and fight-sport rules instead (see `FamilySports`).
     */
    SportKind,
    /** Nothing usable. */
    Unknown,
}

/** One certificate as the metadata source gave it. */
@Serializable
data class ContentCertification(
    val country: String,
    val certification: String,
    val medium: CertificationMedium,
    /** "tmdb", "xmltv", "parent". */
    val source: String = "tmdb",
    /** Release type for movies (TMDB: 3 theatrical, 4 digital, …) or null. */
    val releaseType: Int? = null,
    val verifiedAtMs: Long = 0,
)

/** The rating the policy engine uses for one title: the tier, which certificate it came from, and how sure it is. */
@Serializable
data class NormalizedRating(
    val tier: MaturityTier?,
    val confidence: RatingConfidence,
    val chosen: ContentCertification? = null,
    /** Every certificate considered, for the parent's "why" view. */
    val considered: List<ContentCertification> = emptyList(),
) {
    val isKnown: Boolean get() = tier != null && confidence != RatingConfidence.Unknown

    companion object {
        val Unknown = NormalizedRating(null, RatingConfidence.Unknown)
    }
}

/**
 * Maps regional certificates to [MaturityTier]s. Each certificate is given the youngest age it is meant for, and the tier is
 * the first tier at or above that age, so a certificate never lands in a younger tier than its own system allows. Advisory
 * certificates (PG, TV-PG) use the age the major streaming services use for them (7).
 *
 * Systems covered: US MPA and TV Parental Guidelines; Canada (provincial film classifications, Québec Régie du cinéma, Canadian
 * TV classification); UK BBFC; France CNC/CSA; Germany FSK; Australia; Netherlands Kijkwijzer; Brazil ClassInd; plus a numeric
 * fallback for systems that print an age ("12", "16+"). Unknown, exempt and "not rated" strings give no tier.
 *
 * Jurisdiction rule ([normalize]): the profile's preferred region wins when it has a certificate. Otherwise the strictest
 * certificate from any region is used and marked [RatingConfidence.OtherRegion]. Ratings never come from popularity, votes,
 * genres or release years.
 */
object Certifications {
    private val unknownStrings = setOf("", "nr", "not rated", "unrated", "exempt", "e", "n/a", "na", "-", "tbc", "tba", "unknown", "none")

    private val us = mapOf(
        CertificationMedium.Movie to mapOf("g" to 0, "pg" to 7, "pg-13" to 13, "r" to 17, "nc-17" to 18),
        CertificationMedium.Tv to mapOf(
            "tv-y" to 0, "tv-g" to 0, "tv-y7" to 7, "tv-y7-fv" to 7, "tv-pg" to 7, "tv-14" to 14, "tv-ma" to 17,
        ),
    )
    private val ca = mapOf(
        CertificationMedium.Movie to mapOf(
            "g" to 0, "pg" to 7, "14a" to 14, "18a" to 18, "r" to 18, "a" to 18,
            // Québec (Régie du cinéma) as TMDB sometimes reports it under CA
            "13+" to 13, "16+" to 16, "18+" to 18,
        ),
        CertificationMedium.Tv to mapOf("c" to 0, "c8" to 8, "g" to 0, "pg" to 7, "14+" to 14, "18+" to 18, "13+" to 13, "16+" to 16, "8+" to 8),
    )
    private val gb = mapOf("u" to 0, "uc" to 0, "pg" to 7, "12a" to 12, "12" to 12, "15" to 15, "18" to 18, "r18" to 18)
    private val fr = mapOf("u" to 0, "tp" to 0, "tous publics" to 0, "tout public" to 0, "10" to 10, "-10" to 10, "12" to 12, "-12" to 12, "16" to 16, "-16" to 16, "18" to 18, "-18" to 18)
    private val de = mapOf("0" to 0, "6" to 6, "12" to 12, "16" to 16, "18" to 18)
    private val au = mapOf("p" to 0, "c" to 0, "g" to 0, "pg" to 7, "m" to 15, "ma15+" to 15, "av15+" to 15, "r18+" to 18, "x18+" to 18)
    private val nl = mapOf("al" to 0, "6" to 6, "9" to 9, "12" to 12, "14" to 14, "16" to 16, "18" to 18)
    private val br = mapOf("l" to 0, "10" to 10, "12" to 12, "14" to 14, "16" to 16, "18" to 18)

    /** The youngest age a certificate is meant for, or null when the string carries no rating. */
    fun minimumAge(country: String, certification: String, medium: CertificationMedium): Int? {
        val c = certification.trim().lowercase().replace('–', '-')
        if (c in unknownStrings) return null
        val table: Map<String, Int>? = when (country.uppercase()) {
            "US" -> us[medium]
            "CA" -> ca[medium]
            "GB", "UK", "IE" -> gb
            "FR" -> fr
            "DE", "AT" -> de
            "AU", "NZ" -> au
            "NL", "BE" -> nl
            "BR" -> br
            else -> null
        }
        table?.get(c)?.let { return it }
        // Any system that prints an age: "12", "16+", "-12", "R-18", "15A"
        val digits = Regex("""(\d{1,2})""").find(c)?.groupValues?.get(1)?.toIntOrNull()
        if (digits != null && digits in 0..21) return digits
        return when (c) {
            "g", "u", "al", "l", "tp" -> 0
            "x", "xxx", "adult" -> 18
            else -> null
        }
    }

    /** The tier a certificate belongs to. */
    fun tierFor(country: String, certification: String, medium: CertificationMedium): MaturityTier? =
        minimumAge(country, certification, medium)?.let(::tierForAge)

    fun tierForAge(age: Int): MaturityTier =
        MaturityTier.entries.filter { it != MaturityTier.Unrestricted }.firstOrNull { it.age >= age } ?: MaturityTier.Adult

    /**
     * Chooses the rating for a title from all its certificates. Digital and TV releases are preferred over theatrical when one
     * region has several (re-releases are sometimes re-rated), but within a region the strictest of the candidates is kept.
     */
    fun normalize(certs: List<ContentCertification>, preferredRegion: String): NormalizedRating {
        val rated = certs.mapNotNull { c -> tierFor(c.country, c.certification, c.medium)?.let { c to it } }
        if (rated.isEmpty()) return NormalizedRating(null, RatingConfidence.Unknown, considered = certs)
        val preferred = rated.filter { it.first.country.equals(preferredRegion, true) }
        val pool = preferred.ifEmpty { rated }
        val strictest = pool.maxBy { it.second.age }
        return NormalizedRating(
            tier = strictest.second,
            confidence = if (preferred.isNotEmpty()) {
                if (strictest.first.source == "parent") RatingConfidence.ParentSet else RatingConfidence.Verified
            } else RatingConfidence.OtherRegion,
            chosen = strictest.first,
            considered = certs,
        )
    }

    /** A series rating applied to an episode or season: same tier, marked as series-level. */
    fun forEpisode(series: NormalizedRating): NormalizedRating =
        if (series.isKnown) series.copy(confidence = RatingConfidence.SeriesLevel) else series
}
