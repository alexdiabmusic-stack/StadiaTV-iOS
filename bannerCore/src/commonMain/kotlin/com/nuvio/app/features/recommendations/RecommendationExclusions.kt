package com.nuvio.app.features.recommendations

/** The key a title is remembered by in the profile's preference feedback: its type and the id the app stores for it. */
fun feedbackKey(type: String, id: String): String = "${type.lowercase()}:$id"

/**
 * The state with every title the profile marked Not Interested taken out, from the main list, from every personal row (and the
 * labels and reasons that went with them), at once. Rows left with nothing are dropped. Nothing else about the state changes.
 */
fun RecommendationState.excluding(suppressedKeys: Set<String>): RecommendationState {
    if (suppressedKeys.isEmpty()) return this
    fun hidden(type: String, id: String) = feedbackKey(type, id) in suppressedKeys
    val keptItems = items.filterNot { hidden(it.type, it.id) }
    val keptRows = rows.mapNotNull { row ->
        val rowItems = row.items.filterNot { hidden(it.type, it.id) }
        if (rowItems.isEmpty()) null else row.copy(items = rowItems, labels = row.labels.filterKeys { id -> rowItems.any { it.id == id } })
    }
    val keptIds = (keptItems + keptRows.flatMap { it.items }).map { it.id }.toSet()
    return copy(
        items = keptItems,
        rows = keptRows,
        prominentRows = prominentRows.coerceAtMost(keptRows.size),
        reasons = reasons.filterKeys { it in keptIds },
    )
}

/**
 * The state as it stands for [profileId]. While a profile switch is settling the engine may still hold the previous profile's
 * result; that is nothing at all for the new profile, never a flash of someone else's picks, taste or reasons.
 */
fun RecommendationState.forProfile(profileId: Int): RecommendationState =
    if (this.profileId == null || this.profileId == profileId) this else RecommendationState(profileId = profileId)
