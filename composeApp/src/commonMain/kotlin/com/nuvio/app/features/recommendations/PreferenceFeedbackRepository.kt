package com.nuvio.app.features.recommendations

import com.nuvio.app.features.downloads.CoreKeyValueStateStore
import com.nuvio.app.features.personalization.PreferenceFeedbackStore
import com.nuvio.app.features.personalization.PreferenceReaction
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The profile's "Not interested" marks and reactions, kept per profile on the device. Every read names the profile it is for, so
 * switching profile can never show another profile's preferences, not even for a moment. Changing one tells the recommendation
 * surfaces at once; it never touches watch history.
 */
internal object PreferenceFeedbackRepository {
    private val store by lazy { PreferenceFeedbackStore(CoreKeyValueStateStore) }
    private val _version = MutableStateFlow(0L)

    /** Moves whenever any profile's feedback changes. Collectors read [suppressedKeys] for the profile they show. */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun suppressedKeys(profileId: Int): Set<String> = store.suppressedKeys(profileId)

    fun isNotInterested(profileId: Int, type: String, id: String): Boolean = store.isSuppressed(profileId, feedbackKey(type, id))

    fun setNotInterested(profileId: Int, type: String, id: String, value: Boolean) {
        store.setNotInterested(profileId, feedbackKey(type, id), value, WatchProgressClock.nowEpochMs())
        changed()
    }

    fun reactionFor(profileId: Int, type: String, id: String): PreferenceReaction? = store.reactionFor(profileId, feedbackKey(type, id))

    fun setReaction(profileId: Int, type: String, id: String, reaction: PreferenceReaction?) {
        store.setReaction(profileId, feedbackKey(type, id), reaction, WatchProgressClock.nowEpochMs())
        changed()
    }

    /** The reactions this profile has made, with when each was made. */
    fun reactions(profileId: Int): List<com.nuvio.app.features.personalization.FeedbackEntry> = store.reactions(profileId)

    /** The reactions as part of what the recommendations are built from: a change here is a change worth rebuilding for. */
    fun reactionFingerprintInput(profileId: Int): Map<String, String> =
        store.reactions(profileId).associate { it.mediaKey to "${it.reaction?.name}@${it.updatedAtMs}" }

    /** The Settings reset: forget this profile's feedback. Watch history is stored elsewhere and untouched. */
    fun reset(profileId: Int) {
        store.reset(profileId)
        changed()
    }

    private fun changed() {
        _version.value = _version.value + 1
        RecommendationSignals.onTasteChanged()
    }
}
