package com.nuvio.app.features.playback

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.TitleIdentity
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** What the viewer has just watched, for deciding what to offer after it. */
data class PostPlayContext(
    val id: String,
    val type: String,
    val name: String,
    val genres: List<String> = emptyList(),
    val language: String? = null,
    val year: Int? = null,
    /** Other titles of the same collection or franchise, in any order; may include the watched title itself. */
    val collection: List<MetaPreview> = emptyList(),
)

/**
 * What the profile's own recommendations know, taken from the engine that already builds Recommended For You. Empty when the
 * profile has too little history: nothing here is invented, and nothing is called "for you" without it.
 */
data class PostPlayPersonal(
    /** False when the engine fell back to acclaimed titles: the lists below are then not about this profile. */
    val isPersonal: Boolean = false,
    /** The engine's list for this profile, most relevant first. */
    val recommended: List<MetaPreview> = emptyList(),
    /** Why the engine picked a title (the name of the title it was seeded from), by preview id. */
    val reasons: Map<String, String> = emptyMap(),
    /** The profile's genre preferences by genre name, 0..1, strongest 1. */
    val genreAffinity: Map<String, Double> = emptyMap(),
)

/** Why a title is on the screen. The view turns each into a sentence; nothing here is text. */
enum class PostPlayReason { SEQUEL, SAME_COLLECTION, BECAUSE_YOU_WATCHED, PICKED_FOR_YOU, SIMILAR, HIGHLY_RATED }

data class PostPlayPick(
    val preview: MetaPreview,
    val score: Double,
    val reason: PostPlayReason,
    /** The title the reason refers to ("Sequel to X", "Because you watched X"), when there is one. */
    val reasonTitle: String? = null,
)

/**
 * Ranks what follows a film or a series finale. The related titles come from the title's own "more like this"; the order
 * comes from three things the viewer would recognise: what this title is (its franchise and genres), what this profile has
 * shown it likes (the existing recommendation engine's output, never a second taste model), and how well liked the title is.
 * Titles the viewer has watched or marked "Not interested" never appear, and a sequel to what was just watched comes first.
 */
object PostPlayRanker {
    const val DEFAULT_LIMIT = 10

    private const val SEQUEL_BONUS = 1.0
    private const val COLLECTION_BONUS = 0.45
    private const val DIVERSITY_PENALTY = 0.22

    fun rank(
        related: List<MetaPreview>,
        context: PostPlayContext,
        personal: PostPlayPersonal = PostPlayPersonal(),
        isExcluded: (MetaPreview) -> Boolean = { false },
        limit: Int = DEFAULT_LIMIT,
    ): List<PostPlayPick> {
        val watchedKeys = identities(context.id, context.type, context.name, context.year).toSet()
        fun usable(p: MetaPreview): Boolean = !isExcluded(p) && identities(p).none { it in watchedKeys }

        val pool = LinkedHashMap<String, MetaPreview>()
        val seen = HashSet<String>()
        fun add(p: MetaPreview) {
            if (!usable(p)) return
            val keys = identities(p)
            if (keys.any { it in seen }) return
            seen += keys
            pool[keys.first()] = p
        }
        related.forEach(::add)
        context.collection.forEach(::add)
        // A film with a short "more like this" list is filled from the profile's own recommendations, never padded with guesses.
        if (personal.isPersonal && pool.size < limit) {
            for (p in personal.recommended) {
                if (pool.size >= limit) break
                add(p)
            }
        }
        if (pool.isEmpty()) return emptyList()

        val contextGenres = context.genres.map { it.lowercase() }.toSet()
        val recommendedRank = personal.recommended.withIndex()
            .flatMap { (i, p) -> identities(p).map { it to i } }
            .toMap()
        val collectionKeys = context.collection.flatMap { identities(it) }.toSet()
        val sequel = nextInCollection(context, watchedKeys, pool.values.toList())
        val sequelKeys = sequel?.let { identities(it) }.orEmpty().toSet()

        val scored = pool.values.map { p ->
            val keys = identities(p)
            val genres = p.genres.map { it.lowercase() }.toSet()
            val isSequel = keys.any { it in sequelKeys }
            val inCollection = keys.any { it in collectionKeys }
            val rank = keys.mapNotNull { recommendedRank[it] }.minOrNull()
            val recommended = personal.isPersonal && rank != null

            var score = 0.0
            score += 0.45 * jaccard(contextGenres, genres)
            if (!context.language.isNullOrBlank() && context.language.equals(p.language, ignoreCase = true)) score += 0.08
            score += 0.07 * eraCloseness(context.year, year(p))
            if (recommended) score += 0.35 + 0.25 * (1.0 - rank!!.toDouble() / max(1, personal.recommended.size))
            if (personal.isPersonal && personal.genreAffinity.isNotEmpty() && p.genres.isNotEmpty()) {
                val taste = p.genres.sumOf { personal.genreAffinity[it] ?: 0.0 } / sqrt(p.genres.size.toDouble())
                score += 0.30 * min(1.0, taste)
            }
            p.imdbRating?.toDoubleOrNull()?.let { score += 0.15 * ((it - 5.0) / 5.0).coerceIn(0.0, 1.0) }
            if (isSequel) score += SEQUEL_BONUS else if (inCollection) score += COLLECTION_BONUS
            if (hasArtwork(p)) score += 0.05

            val seed = personal.reasons[p.id]?.takeIf { personal.isPersonal && it.isNotBlank() }
            val (reason, title) = when {
                isSequel -> PostPlayReason.SEQUEL to context.name
                inCollection -> PostPlayReason.SAME_COLLECTION to null
                seed != null -> PostPlayReason.BECAUSE_YOU_WATCHED to seed
                recommended -> PostPlayReason.PICKED_FOR_YOU to null
                contextGenres.isNotEmpty() && genres.any { it in contextGenres } -> PostPlayReason.SIMILAR to context.name
                (p.imdbRating?.toDoubleOrNull() ?: 0.0) >= 7.5 -> PostPlayReason.HIGHLY_RATED to null
                else -> PostPlayReason.SIMILAR to context.name
            }
            PostPlayPick(p, score, reason, title)
        }

        // Greedy selection that discounts a title for resembling what is already chosen, so the strip is not five of one kind.
        val remaining = scored.sortedByDescending { it.score }.toMutableList()
        val chosen = ArrayList<PostPlayPick>()
        while (remaining.isNotEmpty() && chosen.size < limit) {
            val best = remaining.maxByOrNull { candidate ->
                val genres = candidate.preview.genres.map { it.lowercase() }.toSet()
                val similarity = chosen.maxOfOrNull { jaccard(genres, it.preview.genres.map { g -> g.lowercase() }.toSet()) } ?: 0.0
                candidate.score - DIVERSITY_PENALTY * similarity
            }!!
            chosen += best
            remaining -= best
        }
        return featuredWithArtwork(chosen)
    }

    /** The first pick is shown large, so it needs a picture: if it has none and one of the next two does, that one leads. */
    private fun featuredWithArtwork(picks: List<PostPlayPick>): List<PostPlayPick> {
        if (picks.size < 2 || hasArtwork(picks[0].preview)) return picks
        val index = (1..min(2, picks.lastIndex)).firstOrNull { hasArtwork(picks[it].preview) } ?: return picks
        return listOf(picks[index]) + picks.filterIndexed { i, _ -> i != index }
    }

    /** The first entry of the franchise released after what was watched (or the first unwatched when its date is unknown). */
    private fun nextInCollection(context: PostPlayContext, watchedKeys: Set<String>, pool: List<MetaPreview>): MetaPreview? {
        if (context.collection.isEmpty()) return null
        // Without the watched title's year there is no telling a sequel from a prequel, so nothing is called a sequel.
        val watchedYear = context.year
            ?: context.collection.firstOrNull { c -> identities(c).any { it in watchedKeys } }?.let(::year)
            ?: return null
        val collectionKeys = context.collection.flatMap { identities(it) }.toSet()
        return pool
            .filter { p -> identities(p).any { it in collectionKeys } }
            .mapNotNull { p -> year(p)?.takeIf { it > watchedYear }?.let { it to p } }
            .minByOrNull { it.first }
            ?.second
    }

    private fun hasArtwork(p: MetaPreview): Boolean =
        !p.banner.isNullOrBlank() || !p.landscapePoster.isNullOrBlank() || !p.rawLandscapePosterUrl.isNullOrBlank()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val common = a.count { it in b }
        return common.toDouble() / (a.size + b.size - common)
    }

    private fun eraCloseness(from: Int?, to: Int?): Double {
        if (from == null || to == null) return 0.0
        val gap = kotlin.math.abs(from - to)
        return when {
            gap <= 8 -> 1.0
            gap <= 20 -> 0.5
            else -> 0.0
        }
    }

    private fun year(p: MetaPreview): Int? = TitleIdentity.year(p.releaseInfo, p.rawReleaseDate)

    private fun identities(p: MetaPreview): List<String> = TitleIdentity.keys(p)

    private fun identities(id: String, @Suppress("UNUSED_PARAMETER") type: String, name: String, year: Int?): List<String> =
        TitleIdentity.keys(id, name, year)
}
