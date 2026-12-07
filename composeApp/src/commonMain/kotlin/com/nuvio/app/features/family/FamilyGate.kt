package com.nuvio.app.features.family

import com.nuvio.app.features.player.PlayerLaunch

/**
 * The playback chokepoint. Every way of starting playback (the in-app player, external players, downloads, live channels,
 * deep links, Continue Watching, the next episode) asks here first; the decision itself comes from [ParentalPolicyEngine].
 */
internal object FamilyGate {
    data class Check(
        val decision: PolicyDecision,
        val facts: ContentFacts?,
        val profile: ProfilePolicy,
    ) {
        val allowed: Boolean get() = decision.allowed
    }

    /** What is known about the content a launch would play. */
    suspend fun factsFor(
        profileIndex: Int,
        contentType: String?,
        parentMetaId: String,
        parentMetaType: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
        channelId: String?,
        channelName: String,
        channelGroup: String?,
        source: String?,
    ): ContentFacts {
        val policy = FamilyRepository.policyFor(profileIndex)
        if (contentType == "live" || parentMetaType == "live") {
            return TitleRatings.channelFacts(channelId ?: parentMetaId, channelName, channelGroup, source = "live-tv")
        }
        val type = if (parentMetaType == "series" || parentMetaType == "tv" || contentType == "series") "series" else "movie"
        val info = parentMetaId.takeIf { it.isNotBlank() }?.let { TitleRatings.lookup(it, type) }
        return TitleRatings.facts(
            info,
            region = policy.ratingRegion,
            season = seasonNumber,
            episode = episodeNumber,
            source = source?.takeIf { it.isNotBlank() },
            fallbackKey = parentMetaId.ifBlank { channelName },
        )
    }

    suspend fun check(launch: PlayerLaunch, route: PlaybackRoute = PlaybackRoute.InApp): Check {
        val policy = FamilyRepository.policyFor(launch.profileId)
        if (FamilyRepository.isUnrestricted(launch.profileId)) return Check(PolicyDecision.Allow, null, policy)
        val facts = factsFor(
            profileIndex = launch.profileId,
            contentType = launch.contentType,
            parentMetaId = launch.parentMetaId,
            parentMetaType = launch.parentMetaType,
            seasonNumber = launch.seasonNumber,
            episodeNumber = launch.episodeNumber,
            channelId = launch.videoId,
            channelName = launch.streamTitle.ifBlank { launch.title },
            channelGroup = launch.streamSubtitle,
            source = launch.providerAddonId,
        )
        return evaluate(launch.profileId, facts, route)
    }

    suspend fun evaluate(profileIndex: Int, facts: ContentFacts, route: PlaybackRoute = PlaybackRoute.InApp): Check {
        val policy = FamilyRepository.policyFor(profileIndex)
        val episode = facts.mediaClass == MediaClass.Episode
        val ctx = FamilyRepository.context(profileIndex, Surface.Playback, playingEpisode = episode, educational = facts.educationalVerified)
        var decision = ParentalPolicyEngine.evaluatePlaybackAccess(facts, ctx, route)
        // A one-time approval is used up on the server, so it can't be replayed on another device or profile.
        val approval = decision.approvalId?.let { id -> ctx.approvals.firstOrNull { it.id == id } }
        if (decision.allowed && approval != null && approval.usesLeft != null && !FamilyRepository.consumeApproval(approval)) {
            decision = PolicyDecision(AccessOutcome.RequiresParentApproval, ReasonCode.NotApproved, requestable = decision.requestable)
        }
        return Check(decision, facts, policy)
    }

    /**
     * Allowed launches, by launch id. The player re-reads its launch after a configuration change; an allowed launch must not be
     * checked again (its one-time approval has already been used).
     */
    private val allowedLaunches = mutableMapOf<Long, Check>()

    /** A decision available without waiting: an earlier allowed check of this launch, or the no-rules fast path. */
    fun cachedCheck(launchId: Long, launch: PlayerLaunch): Check? {
        allowedLaunches[launchId]?.let { return it }
        if (FamilyRepository.isUnrestricted(launch.profileId)) return Check(PolicyDecision.Allow, null, FamilyRepository.policyFor(launch.profileId))
        return null
    }

    suspend fun checkOnce(launchId: Long, launch: PlayerLaunch): Check {
        allowedLaunches[launchId]?.let { return it }
        var result = runCatching { check(launch) }.getOrElse {
            // Anything unexpected fails closed for restricted profiles.
            Check(PolicyDecision(AccessOutcome.MetadataUnavailable, ReasonCode.UnknownRating), null, FamilyRepository.policyFor(launch.profileId))
        }
        // A parent allowed this title with the PIN at the source list a moment ago: honour it once.
        if (!result.allowed && consumePreApproval(launch.profileId, launch.parentMetaId, launch.seasonNumber, launch.episodeNumber)) {
            result = result.copy(decision = PolicyDecision(AccessOutcome.TemporarilyAllowed, ReasonCode.ApprovedException))
        }
        if (result.allowed) remember(launchId, result)
        return result
    }

    /**
     * The check before the source list opens, so a child never picks a source for something they can't watch. It does not use
     * up a one-time approval (the player's own check does, when playback really starts) and it knows no source yet, so the
     * player still checks the chosen source.
     */
    suspend fun precheck(launch: com.nuvio.app.features.streams.StreamLaunch): Check {
        val policy = FamilyRepository.policyFor(launch.profileId)
        if (FamilyRepository.isUnrestricted(launch.profileId)) return Check(PolicyDecision.Allow, null, policy)
        return runCatching {
            val facts = factsFor(
                profileIndex = launch.profileId,
                contentType = launch.type,
                parentMetaId = launch.parentMetaId ?: launch.videoId,
                parentMetaType = launch.parentMetaType ?: launch.type,
                seasonNumber = launch.seasonNumber,
                episodeNumber = launch.episodeNumber,
                channelId = null,
                channelName = launch.title,
                channelGroup = null,
                source = null,
            )
            val ctx = FamilyRepository.context(launch.profileId, Surface.Playback, playingEpisode = facts.mediaClass == MediaClass.Episode, educational = facts.educationalVerified)
            Check(ParentalPolicyEngine.evaluatePlaybackAccess(facts, ctx), facts, policy)
        }.getOrElse { Check(PolicyDecision(AccessOutcome.MetadataUnavailable, ReasonCode.UnknownRating), null, policy) }
    }

    private data class PreApproval(val profileIndex: Int, val metaId: String, val season: Int?, val episode: Int?, val untilMs: Long)
    private val preApprovals = mutableListOf<PreApproval>()

    /** A parent confirmed with the PIN at the source list; the player lets that title through once in the next 30 minutes. */
    fun preApprove(profileIndex: Int, metaId: String?, season: Int?, episode: Int?) {
        metaId ?: return
        preApprovals.removeAll { it.untilMs < FamilyRepository.clock.nowMs() }
        preApprovals += PreApproval(profileIndex, metaId, season, episode, FamilyRepository.clock.nowMs() + 30 * 60_000L)
    }

    private fun consumePreApproval(profileIndex: Int, metaId: String?, season: Int?, episode: Int?): Boolean {
        metaId ?: return false
        val now = FamilyRepository.clock.nowMs()
        val match = preApprovals.firstOrNull {
            it.profileIndex == profileIndex && it.metaId == metaId && it.season == season && it.episode == episode && it.untilMs >= now
        } ?: return false
        preApprovals.remove(match)
        return true
    }

    /** True when [launchId] was let through by an approval or a parent's PIN rather than by the rules themselves. */
    fun launchWasApproved(launchId: Long?): Boolean {
        val d = launchId?.let { allowedLaunches[it] }?.decision ?: return false
        return d.outcome == AccessOutcome.TemporarilyAllowed ||
            d.reason == ReasonCode.ApprovedException || d.reason == ReasonCode.ApprovedPermanently
    }

    /**
     * How many player routes are held at the family check (still deciding, or showing the blocked screen). The player turns
     * phones to landscape only once something will actually play, so the check and the blocked screen stay upright.
     */
    val holdingPlayer = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun forget(launchId: Long) {
        allowedLaunches.remove(launchId)
    }

    /** A parent just entered the PIN at the blocked screen: allow this launch only. */
    fun parentOverride(launchId: Long, check: Check): Check {
        val allowed = check.copy(decision = PolicyDecision(AccessOutcome.TemporarilyAllowed, ReasonCode.ApprovedException))
        remember(launchId, allowed)
        return allowed
    }

    private fun remember(launchId: Long, check: Check) {
        allowedLaunches[launchId] = check
        if (allowedLaunches.size > 16) allowedLaunches.keys.sorted().take(allowedLaunches.size - 16).forEach { allowedLaunches.remove(it) }
    }

    /** Whether the profile may use a playback route at all (other players, casting, picture in picture…). */
    fun routeAllowed(profileIndex: Int, route: PlaybackRoute): Boolean {
        if (FamilyRepository.isUnrestricted(profileIndex)) return true
        val feature = when (route) {
            PlaybackRoute.InApp -> return true
            PlaybackRoute.ExternalPlayer -> Feature.ExternalPlayers
            PlaybackRoute.Casting -> Feature.Casting
            PlaybackRoute.AirPlay -> Feature.AirPlay
            PlaybackRoute.PictureInPicture -> Feature.PictureInPicture
            PlaybackRoute.Download -> Feature.Downloads
            PlaybackRoute.Background -> Feature.BackgroundPlayback
        }
        return ParentalPolicyEngine.evaluateFeatureAccess(feature, FamilyRepository.policyFor(profileIndex), FamilyRepository.state.value.snapshot.device).allowed
    }

    /** What the child sees, or the parent-facing reason when the profile is an adult's. */
    fun message(check: Check): String =
        if (check.profile.kind == ProfileKind.Adult) ReasonText.parent(check.decision.reason, check.profile) else ReasonText.child(check.decision.reason)
}
