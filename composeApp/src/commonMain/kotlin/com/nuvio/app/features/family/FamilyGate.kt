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
        val result = runCatching { check(launch) }.getOrElse {
            // Anything unexpected fails closed for restricted profiles.
            Check(PolicyDecision(AccessOutcome.MetadataUnavailable, ReasonCode.UnknownRating), null, FamilyRepository.policyFor(launch.profileId))
        }
        if (result.allowed) remember(launchId, result)
        return result
    }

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
