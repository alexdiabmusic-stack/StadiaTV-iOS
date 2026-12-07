package com.nuvio.app.features.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.features.profiles.ProfileRepository

/**
 * Feature switches for the active profile (downloads, casting, picture in picture, trailers, search…), decided by
 * [ParentalPolicyEngine.evaluateFeatureAccess]. Screens use these to leave out controls a profile can't use; the actions
 * behind them are still checked where they happen (the player, downloads, external players), so hiding is never the only
 * protection.
 */
internal object FamilyFeatures {
    /** The active profile's index, as the rest of the app reads it. */
    fun activeIndex(): Int = ProfileRepository.state.value.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId

    /** Whether [profileIndex] may use [feature] right now. Devices outside a household and unrestricted profiles always may. */
    fun allowed(feature: Feature, profileIndex: Int = activeIndex()): Boolean {
        val state = FamilyRepository.state.value
        if (!state.inHousehold) return true
        // Settings is decided for every profile (a parent can lock it on a device); the rest only bind restricted profiles.
        if (feature != Feature.Settings && FamilyRepository.isUnrestricted(profileIndex)) return true
        return ParentalPolicyEngine.evaluateFeatureAccess(feature, FamilyRepository.policyFor(profileIndex), state.snapshot.device).allowed
    }

    /** Whether a streaming hub ([hubKey], e.g. "netflix") may be opened: hubs switched on and this one not blocked. */
    fun hubAllowed(hubKey: String, profileIndex: Int = activeIndex()): Boolean {
        val policy = restrictedPolicy(profileIndex) ?: return true
        return policy.features.streamingHubs && hubKey.lowercase() !in policy.blockedHubs.map { it.lowercase() }
    }

    /** The active profile's policy, or null when there are no rules for it (the fast path). */
    fun restrictedPolicy(profileIndex: Int = activeIndex()): ProfilePolicy? =
        if (!FamilyRepository.state.value.inHousehold || FamilyRepository.isUnrestricted(profileIndex)) null
        else FamilyRepository.policyFor(profileIndex)
}

/** [FamilyFeatures.allowed] for the active profile, recomposed when the family rules or the profile change. */
@Composable
internal fun rememberFamilyFeature(feature: Feature): Boolean {
    val family by FamilyRepository.state.collectAsState()
    val profiles by ProfileRepository.state.collectAsState()
    val index = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    return remember(family, index, feature) { FamilyFeatures.allowed(feature, index) }
}

/** The active profile's policy when it has rules (recomposed with them), else null. */
@Composable
internal fun rememberRestrictedPolicy(): ProfilePolicy? {
    val family by FamilyRepository.state.collectAsState()
    val profiles by ProfileRepository.state.collectAsState()
    val index = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    return remember(family, index) { FamilyFeatures.restrictedPolicy(index) }
}

/**
 * A title page as a restricted profile may see it: no trailers when Trailers is off (which also stops the page's hero
 * trailer), and no related-titles rail when related recommendations are off. Unchanged for profiles with no rules.
 */
@Composable
internal fun rememberFamilyDetailsMeta(meta: com.nuvio.app.features.details.MetaDetails): com.nuvio.app.features.details.MetaDetails {
    val trailers = rememberFamilyFeature(Feature.Trailers)
    val related = rememberFamilyFeature(Feature.RelatedRecommendations)
    return remember(meta, trailers, related) {
        if (trailers && related) meta
        else meta.copy(
            trailers = if (trailers) meta.trailers else emptyList(),
            moreLikeThis = if (related) meta.moreLikeThis else emptyList(),
            moreLikeThisHasMore = related && meta.moreLikeThisHasMore,
        )
    }
}
