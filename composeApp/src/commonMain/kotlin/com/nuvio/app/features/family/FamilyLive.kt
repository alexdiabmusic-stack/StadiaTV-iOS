package com.nuvio.app.features.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvUiState
import com.nuvio.app.features.profiles.ProfileRepository

/**
 * Live TV for a restricted profile: which channels its lists, guide and search show. Each channel is judged by the engine the
 * same way the player judges it before it plays ([FamilyGate] uses the same channel facts), so a list never offers a channel
 * the player would refuse in the Safe guide, and the player still checks every channel it is asked to play.
 *
 * Guide modes:
 *  * Safe guide: only channels the profile may watch are listed.
 *  * Locked guide and Full guide with approval: channels that need a grown-up stay listed (playing one shows the blocked
 *    screen, where a grown-up can allow it), but channels that are blocked outright (adult channels, blocked groups,
 *    channels or playlists) are never listed.
 */
internal object FamilyLive {
    fun channelDecision(profileIndex: Int, channel: LiveTvChannel): PolicyDecision = runCatching {
        val facts = TitleRatings.channelFacts(channel.id, channel.name, channel.group, source = "live-tv")
        ParentalPolicyEngine.evaluateContentAccess(facts, FamilyRepository.context(profileIndex, Surface.Guide))
    }.getOrElse { PolicyDecision(AccessOutcome.Denied, ReasonCode.UnknownRating) }

    /** Whether [channel] appears in [policy]'s lists. */
    fun listed(profileIndex: Int, policy: ProfilePolicy, channel: LiveTvChannel): Boolean {
        val decision = channelDecision(profileIndex, channel)
        if (decision.allowed) return true
        return when (policy.liveTv.guideMode) {
            GuideMode.SafeGuide -> false
            GuideMode.LockedGuide, GuideMode.FullGuideWithApproval ->
                decision.outcome == AccessOutcome.RequiresParentApproval
        }
    }

    /** [state] with only the channels (and their listings) the profile's lists may show; unchanged for profiles with no rules. */
    fun filter(state: LiveTvUiState, profileIndex: Int): LiveTvUiState {
        val policy = FamilyFeatures.restrictedPolicy(profileIndex) ?: return state
        if (!FamilyFeatures.allowed(Feature.LiveTv, profileIndex)) {
            return state.copy(channels = emptyList(), epgPrograms = emptyMap(), favoriteChannelIds = emptySet(), recentChannelIds = emptyList(), lastWatchedChannelId = null)
        }
        val channels = state.channels.filter { listed(profileIndex, policy, it) }
        val ids = channels.mapTo(HashSet()) { it.id }
        val epgKeys = channels.flatMapTo(HashSet()) { listOfNotNull(it.id, it.epgId) }
        return state.copy(
            channels = channels,
            epgPrograms = state.epgPrograms.filterKeys { it in epgKeys },
            favoriteChannelIds = state.favoriteChannelIds.filterTo(HashSet()) { it in ids },
            recentChannelIds = state.recentChannelIds.filter { it in ids },
            lastWatchedChannelId = state.lastWatchedChannelId?.takeIf { it in ids },
        )
    }
}

/** The Live TV state as the active profile may see it, recomputed when the rules, the profile or the channels change. */
@Composable
internal fun rememberFamilyLiveState(raw: LiveTvUiState): LiveTvUiState {
    val family by FamilyRepository.state.collectAsState()
    val profiles by ProfileRepository.state.collectAsState()
    val index = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    return remember(raw, family, index) { FamilyLive.filter(raw, index) }
}
