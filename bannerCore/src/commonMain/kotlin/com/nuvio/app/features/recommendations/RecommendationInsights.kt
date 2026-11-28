package com.nuvio.app.features.recommendations

import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.personalization.MatchLabel
import com.nuvio.app.features.personalization.MatchPresentation
import com.nuvio.app.features.personalization.ReasonEvidence
import com.nuvio.app.features.personalization.ReasonKind
import com.nuvio.app.features.personalization.RecommendationExplainer

/** What can honestly be said about one title for one profile: how strong a match it is, and why it was picked. */
data class TitleInsight(
    val label: MatchLabel,
    /** A percentage, only when the profile has enough history and the scores spread out; otherwise null. */
    val percent: Int?,
    /** The strongest real reason the engine had, or null. The subject is the title it came from, or a sentence the engine wrote. */
    val reason: ReasonEvidence?,
) {
    val isEmpty: Boolean get() = label == MatchLabel.NONE && percent == null && reason == null
}

/**
 * Reads the recommendation engine's own output for a title: where it ranked among this profile's picks ([MatchPresentation] needs
 * enough evidence and a real spread before it says anything), and the evidence it recorded ([RecommendationExplainer] draws only from
 * that). A title the engine did not pick for this profile, or any result built from acclaimed titles rather than this profile's
 * history, has no insight: nothing is invented.
 */
object RecommendationInsights {
    private val genreIdByName: Map<String, Int> by lazy { ExploreTmdb.GENRE_NAMES.entries.associate { (id, name) -> name.lowercase() to id } }

    /** The TMDB genre ids for genre names as titles carry them; a name with no id is left out. */
    fun genreIds(names: List<String>): List<Int> = names.mapNotNull { genreIdByName[it.lowercase()] }

    fun forTitle(state: RecommendationState, id: String, name: String, year: Int?): TitleInsight? {
        if (!state.isPersonal || !state.loaded) return null
        val wanted = TitleIdentity.keys(id, name, year).toSet()
        fun same(p: MetaPreview) = TitleIdentity.keys(p).any { it in wanted }

        val mainItem = state.items.firstOrNull(::same)
        val rowHit = state.rows.firstNotNullOfOrNull { row -> row.items.firstOrNull(::same)?.let { row to it } }
        val item = mainItem ?: rowHit?.second ?: return null

        val evidence = ArrayList<ReasonEvidence>()
        state.reasons[item.id]?.takeIf { it.isNotBlank() }?.let { evidence += ReasonEvidence(ReasonKind.BECAUSE_YOU_WATCHED, it, 0.9) }
        rowHit?.let { (row, picked) ->
            val label = row.labels[picked.id]?.takeIf { it.isNotBlank() }
            when (row.kind) {
                PersonalRowKind.FavouriteActors -> label?.let { evidence += ReasonEvidence(ReasonKind.FAVOURITE_ACTOR, it, 0.8) }
                PersonalRowKind.CompleteFranchise, PersonalRowKind.ContinueUniverse ->
                    label?.let { evidence += ReasonEvidence(ReasonKind.CONTINUE_FRANCHISE, it, 0.85) }
                PersonalRowKind.ForgottenWatchlist -> label?.let { evidence += ReasonEvidence(ReasonKind.SAVED_TO_YOUR_LIST, it, 0.5) }
                PersonalRowKind.MightHaveMissed -> label?.let { evidence += ReasonEvidence(ReasonKind.FAVOURITE_ACTOR, it, 0.6) }
            }
        }
        if (!state.taste.isEmpty) {
            item.genres.mapNotNull { g -> genreIdByName[g.lowercase()]?.let { g to (state.taste.genres[it] ?: 0.0) } }
                .maxByOrNull { it.second }
                ?.takeIf { it.second > 0.0 }
                ?.let { (genre, weight) -> evidence += ReasonEvidence(ReasonKind.SIMILAR_GENRE, genre, (weight * 0.7).coerceAtMost(0.7)) }
        }

        val score = mainItem?.let { state.scores[it.id] }
        val distribution = state.scores.values.toList()
        val label = if (score != null) MatchPresentation.label(score, distribution, state.evidenceCount) else MatchLabel.NONE
        val percent = if (score != null) MatchPresentation.percent(score, distribution, state.evidenceCount) else null
        val insight = TitleInsight(label, percent, RecommendationExplainer.explain(evidence))
        return insight.takeUnless { it.isEmpty }
    }
}
