package com.nuvio.app.features.family

import kotlinx.serialization.Serializable

/** What kind of media a decision is about; selects the feature switch that applies. */
@Serializable
enum class MediaClass { Movie, Series, Episode, LiveChannel, LiveProgramme, SportsEvent, Podcast, PodcastEpisode, Trailer, Unidentified }

/** Whether something sensitive is known to be in a title. Absence of data is [Unknown], never [Absent]. */
@Serializable
enum class AdvisoryEvidence { Present, Absent, Unknown }

/**
 * Everything the engine needs to know about one piece of content. Built by [ContentFactsResolver] from canonical identity,
 * normalized certificates and verified advisories; the engine never fetches anything itself.
 */
data class ContentFacts(
    val ref: ContentRef,
    val mediaClass: MediaClass,
    /** Series, season, franchise, collections, genres, channel, channel group, league, teams… that contain [ref]. */
    val parents: Set<ContentRef> = emptySet(),
    val rating: NormalizedRating = NormalizedRating.Unknown,
    val advisories: Map<SensitivityTopic, AdvisoryEvidence> = emptyMap(),
    val documentary: Boolean = false,
    val educationalVerified: Boolean = false,
    /** The streaming hub the title is being reached through, if any. */
    val viaHub: String? = null,
    /** Add-on, playlist or provider key the stream comes from. */
    val source: String? = null,
    /** False when the content could not be matched to a canonical title (unknown add-on items, raw streams). */
    val identified: Boolean = true,
    val combatSport: Boolean = false,
    val gambling: Boolean = false,
    /** Adult channel or group as flagged by the playlist (used only to restrict, never to allow). */
    val flaggedAdult: Boolean = false,
    val news: Boolean = false,
    val international: Boolean = false,
    val payPerView: Boolean = false,
) {
    val lineage: Set<ContentRef> get() = parents + ref
}

/** The outcome kinds the spec names. */
@Serializable
enum class AccessOutcome {
    Allowed, Denied, RequiresParentApproval, RequiresAdminAuth, TemporarilyAllowed, MetadataUnavailable, AllowanceExhausted,
    OutsideSchedule, SourceProhibited, DeviceProhibited,
}

/** Machine-readable reasons. Parent-facing text comes from [ReasonText]; children see [ReasonText.child]. */
@Serializable
enum class ReasonCode {
    Ok, HouseholdBlock, HouseholdMaturity, DeviceRevoked, DeviceProfileNotAllowed, DeviceCastingOff, DeviceExternalPlayerOff,
    ProfileBlock, HubDisabled, HubApprovedOnly, SourceBlocked, SourceNotApproved, ChannelBlocked, ChannelGroupBlocked,
    PlaylistBlocked, AdultChannel, NewsHidden, InternationalHidden, PayPerViewHidden,
    MoviesOff, SeriesOff, LiveTvOff, LiveTvApprovedOnly, SportsOff, LeagueBlocked, LeagueNotApproved, CombatSportsOff,
    PodcastsOff, DocumentariesOff, GamblingHidden, FeatureOff,
    ParentPaused, Downtime, Bedtime, BeforeMorning, OutsideWindow, AllowanceExhausted, BreakNeeded, EpisodeLimit,
    ApprovedException, ApprovedPermanently, AboveMaturity, Sensitivity, SensitivityUnknown, UnknownRating, UnidentifiedContent,
    NotApproved, GuestExpired, AdminAuthNeeded, RoleTooLow,
}

data class PolicyDecision(
    val outcome: AccessOutcome,
    val reason: ReasonCode,
    /** Every reason that applied, most important first (for the parent's "Restricted because" list). */
    val reasons: List<ReasonCode> = listOf(reason),
    val approvalId: String? = null,
    /** True when a parent may be asked (request button shown). */
    val requestable: Boolean = false,
) {
    val allowed: Boolean get() = outcome == AccessOutcome.Allowed || outcome == AccessOutcome.TemporarilyAllowed

    companion object {
        val Allow = PolicyDecision(AccessOutcome.Allowed, ReasonCode.Ok)
    }
}

/** Where the decision is being made: browsing hides, playback stops. */
enum class Surface { Browse, Search, Details, Playback, Guide, Request }

/** Everything outside the content itself that a decision depends on. */
data class PolicyContext(
    val profile: ProfilePolicy,
    val household: HouseholdPolicy = HouseholdPolicy(),
    val device: DevicePolicy? = null,
    val approvals: List<ContentApproval> = emptyList(),
    val nowMs: Long,
    val surface: Surface = Surface.Browse,
    /** Screen-time state (only consulted for playback). */
    val time: ScreenTimeStatus? = null,
    /** Sources (add-ons, playlists) the parent approved for "approved sources only". */
    val approvedSources: Set<String> = emptySet(),
    val blockedSources: Set<String> = emptySet(),
)

/** Every feature that can be switched off for a profile. */
enum class Feature {
    TextSearch, Downloads, LiveTv, Sports, StreamingHubs, ExternalSources, Casting, AirPlay, PictureInPicture, ExternalPlayers,
    Trailers, AutoplayNextEpisode, AutoplayNextMovie, AutoplayPreviews, ContentRequests, Podcasts, ThirdPartySync,
    CastAndCrewPages, RelatedRecommendations, CharacterBrowsing, BackgroundPlayback, PlaybackSpeed, SkipIntro, Settings,
    SportsNews, SportsPodcasts, Fantasy, SportsNotifications, Multiview, Gambling,
}

/**
 * The one place parental decisions are made. Every surface (Home rows, search, hubs, collections, details, the player, the
 * live guide) calls these functions; none of them re-implements a rule.
 *
 * Content precedence ([evaluateContentAccess]), first match wins:
 *  1. household blocks and the household maturity cap for minors;
 *  2. device rules (revoked, profile not allowed on this device);
 *  3. explicit profile blocks (the title or anything containing it);
 *  4. source and provider rules (hubs, add-ons, playlists, channel groups, adult/news/international/PPV channels);
 *  5. feature switches (movies, series, live TV, sports, podcasts, documentaries, gambling);
 *  6. schedule and screen time (playback only);
 *  7. a valid approval or permanent parent approval — it lifts only the rules after it, and only the kinds it names;
 *  8. maturity tier;
 *  9. sensitivity rules;
 * 10. defaults: approved-only catalogs and unknown-content handling.
 * When rules conflict the stricter one wins; nothing below level 7 can be lifted by anything but an approval.
 */
object ParentalPolicyEngine {

    fun evaluateContentAccess(facts: ContentFacts, ctx: PolicyContext): PolicyDecision {
        val p = ctx.profile
        val lineage = facts.lineage
        val minor = p.kind != ProfileKind.Adult

        // 0. Guest expiry
        if (p.expiresAtMs != null && ctx.nowMs >= p.expiresAtMs) return deny(ReasonCode.GuestExpired)
        // 1. Household
        if (lineage.any { it in ctx.household.blocked }) return deny(ReasonCode.HouseholdBlock)
        if (minor && ctx.household.maxTierForMinors != MaturityTier.Unrestricted) {
            val tier = facts.rating.tier
            if (tier != null && !ctx.household.maxTierForMinors.allows(tier)) return deny(ReasonCode.HouseholdMaturity)
        }
        // 2. Device
        evaluateDeviceAccess(p.profileIndex, ctx.device)?.let { return it }
        // 3. Profile blocks
        if (lineage.any { it in p.blocked }) return deny(ReasonCode.ProfileBlock)
        // 4. Sources and providers
        evaluateSourceAccess(facts, ctx)?.let { return it }
        // 5. Features
        featureGate(facts, p)?.let { return deny(it) }
        // 6. Time (playback only)
        if (ctx.surface == Surface.Playback) {
            val t = ctx.time
            if (t != null && !t.allowed) {
                val exception = ctx.approvals.firstOrNull { it.covers(p.profileIndex, facts, ctx.nowMs) }
                val lifted = exception != null && when (t.reason) {
                    ReasonCode.Bedtime, ReasonCode.BeforeMorning, ReasonCode.OutsideWindow -> OverrideKind.Schedule in exception.overrides
                    ReasonCode.AllowanceExhausted -> OverrideKind.Allowance in exception.overrides
                    else -> false
                }
                if (!lifted) return timeDecision(t)
            }
        }
        // 7. Approvals
        val approval = ctx.approvals.firstOrNull { it.covers(p.profileIndex, facts, ctx.nowMs) }
        val permanent = lineage.any { it in p.approved }
        val lifts: Set<OverrideKind> = when {
            approval != null -> approval.overrides
            permanent -> setOf(OverrideKind.Maturity, OverrideKind.Sensitivity, OverrideKind.UnknownRating, OverrideKind.ApprovedOnly)
            else -> emptySet()
        }
        val granted: PolicyDecision? = when {
            approval != null -> PolicyDecision(
                if (approval.expiresAtMs != null || approval.usesLeft != null) AccessOutcome.TemporarilyAllowed else AccessOutcome.Allowed,
                ReasonCode.ApprovedException, approvalId = approval.id,
            )
            permanent -> PolicyDecision(AccessOutcome.Allowed, ReasonCode.ApprovedPermanently)
            else -> null
        }
        val requestable = p.features.contentRequests && p.kind != ProfileKind.LittleKids

        // 8. Maturity
        val tier = facts.rating.tier
        if (tier != null && !p.maturity.allows(tier) && OverrideKind.Maturity !in lifts) {
            return PolicyDecision(
                if (requestable) AccessOutcome.RequiresParentApproval else AccessOutcome.Denied,
                ReasonCode.AboveMaturity, requestable = requestable,
            )
        }
        // 9. Sensitivity
        if (p.catalogMode != CatalogMode.RatingBased && OverrideKind.Sensitivity !in lifts) {
            sensitivityGate(facts, p)?.let { (code, outcome) ->
                return PolicyDecision(
                    if (outcome == AccessOutcome.RequiresParentApproval && !requestable) AccessOutcome.Denied else outcome,
                    code, requestable = requestable,
                )
            }
        }
        // 10. Defaults
        if (p.catalogMode == CatalogMode.ApprovedOnly && OverrideKind.ApprovedOnly !in lifts) {
            return PolicyDecision(if (requestable) AccessOutcome.RequiresParentApproval else AccessOutcome.Denied, ReasonCode.NotApproved, requestable = requestable)
        }
        if (!facts.identified && OverrideKind.UnknownRating !in lifts) {
            unknownDecision(p.unknownContent, facts, ctx, requestable, ReasonCode.UnidentifiedContent)?.let { return it }
        }
        if (!facts.rating.isKnown && OverrideKind.UnknownRating !in lifts) {
            unknownDecision(p.unknownContent, facts, ctx, requestable, ReasonCode.UnknownRating)?.let { return it }
        }
        return granted ?: PolicyDecision.Allow
    }

    /** Playback adds the screen-time state and the device's playback routes on top of content access. */
    fun evaluatePlaybackAccess(
        facts: ContentFacts,
        ctx: PolicyContext,
        route: PlaybackRoute = PlaybackRoute.InApp,
    ): PolicyDecision {
        val content = evaluateContentAccess(facts, ctx.copy(surface = Surface.Playback))
        if (!content.allowed) return content
        val f = ctx.profile.features
        val routeDenied = when (route) {
            PlaybackRoute.InApp -> null
            PlaybackRoute.Casting -> if (!f.casting) ReasonCode.FeatureOff else if (ctx.device?.castingAllowed == false) ReasonCode.DeviceCastingOff else null
            PlaybackRoute.AirPlay -> if (!f.airPlay) ReasonCode.FeatureOff else if (ctx.device?.castingAllowed == false) ReasonCode.DeviceCastingOff else null
            PlaybackRoute.ExternalPlayer -> if (!f.externalPlayers) ReasonCode.FeatureOff else if (ctx.device?.externalPlayersAllowed == false) ReasonCode.DeviceExternalPlayerOff else null
            PlaybackRoute.PictureInPicture -> if (!f.pictureInPicture) ReasonCode.FeatureOff else null
            PlaybackRoute.Download -> if (!f.downloads) ReasonCode.FeatureOff else null
            PlaybackRoute.Background -> if (!f.backgroundPlayback) ReasonCode.FeatureOff else null
        }
        return routeDenied?.let { PolicyDecision(AccessOutcome.Denied, it) } ?: content
    }

    fun evaluateFeatureAccess(feature: Feature, profile: ProfilePolicy, device: DevicePolicy? = null): PolicyDecision {
        val f = profile.features
        val s = profile.sports
        val on = when (feature) {
            Feature.TextSearch -> f.textSearch
            Feature.Downloads -> f.downloads
            Feature.LiveTv -> f.liveTv != LiveTvAccess.Off
            Feature.Sports -> f.sports
            Feature.StreamingHubs -> f.streamingHubs
            Feature.ExternalSources -> f.externalSources && profile.kind == ProfileKind.Adult
            Feature.Casting -> f.casting && device?.castingAllowed != false
            Feature.AirPlay -> f.airPlay && device?.castingAllowed != false
            Feature.PictureInPicture -> f.pictureInPicture
            Feature.ExternalPlayers -> f.externalPlayers && device?.externalPlayersAllowed != false
            Feature.Trailers -> f.trailers
            // Bedtime mode winds down: nothing starts by itself.
            Feature.AutoplayNextEpisode -> f.autoplayNextEpisode && !profile.bedtimeMode
            Feature.AutoplayNextMovie -> f.autoplayNextMovie && !profile.bedtimeMode
            Feature.AutoplayPreviews -> f.autoplayPreviews && !profile.bedtimeMode && !profile.sensoryFriendly
            Feature.ContentRequests -> f.contentRequests
            Feature.Podcasts -> f.podcasts
            Feature.ThirdPartySync -> f.thirdPartySync
            Feature.CastAndCrewPages -> f.castAndCrewPages
            Feature.RelatedRecommendations -> f.relatedRecommendations
            Feature.CharacterBrowsing -> f.characterBrowsing
            Feature.BackgroundPlayback -> f.backgroundPlayback
            Feature.PlaybackSpeed -> f.playbackSpeed
            Feature.SkipIntro -> f.skipIntro
            Feature.Settings -> profile.kind == ProfileKind.Adult && device?.settingsLocked != true
            Feature.SportsNews -> f.sports && s.sportsNews
            Feature.SportsPodcasts -> f.sports && s.sportsPodcasts && f.podcasts
            Feature.Fantasy -> f.sports && s.fantasy
            Feature.SportsNotifications -> f.sports && s.notifications
            Feature.Multiview -> f.sports && s.multiview
            Feature.Gambling -> f.gamblingContent && profile.kind == ProfileKind.Adult
        }
        return if (on) PolicyDecision.Allow else PolicyDecision(AccessOutcome.Denied, ReasonCode.FeatureOff)
    }

    /**
     * Switching into a profile. Locked or unrestricted profiles need a parent when the current profile is restricted; a
     * kids-only device needs a parent for any profile not assigned to it.
     */
    fun evaluateProfileAccess(target: ProfilePolicy, current: ProfilePolicy?, device: DevicePolicy?, nowMs: Long): PolicyDecision {
        if (target.expiresAtMs != null && nowMs >= target.expiresAtMs) return deny(ReasonCode.GuestExpired)
        if (device?.revoked == true) return PolicyDecision(AccessOutcome.DeviceProhibited, ReasonCode.DeviceRevoked)
        val notAssigned = device != null && device.allowedProfiles.isNotEmpty() && target.profileIndex !in device.allowedProfiles
        val leavingLocked = current != null && current.profileIndex != target.profileIndex && current.exitLocked
        val enteringLocked = target.entryLocked
        val kidsOnlyDevice = device?.kidsOnly == true && !target.usesKidsInterface
        return if (notAssigned || leavingLocked || enteringLocked || kidsOnlyDevice) {
            PolicyDecision(AccessOutcome.RequiresAdminAuth, ReasonCode.AdminAuthNeeded)
        } else PolicyDecision.Allow
    }

    /** Device-level rules for a profile, or null when the device allows it. */
    fun evaluateDeviceAccess(profileIndex: Int, device: DevicePolicy?): PolicyDecision? {
        device ?: return null
        if (device.revoked) return PolicyDecision(AccessOutcome.DeviceProhibited, ReasonCode.DeviceRevoked)
        if (device.allowedProfiles.isNotEmpty() && profileIndex !in device.allowedProfiles) {
            return PolicyDecision(AccessOutcome.DeviceProhibited, ReasonCode.DeviceProfileNotAllowed)
        }
        return null
    }

    /** Source, provider, hub and channel rules, or null when none applies. */
    fun evaluateSourceAccess(facts: ContentFacts, ctx: PolicyContext): PolicyDecision? {
        val p = ctx.profile
        val live = p.liveTv
        fun src(code: ReasonCode) = PolicyDecision(AccessOutcome.SourceProhibited, code)
        facts.viaHub?.lowercase()?.let { hub ->
            if (!p.features.streamingHubs || hub in p.blockedHubs) return src(ReasonCode.HubDisabled)
            if (hub in p.approvedOnlyHubs && facts.lineage.none { it in p.approved } &&
                ctx.approvals.none { it.covers(p.profileIndex, facts, ctx.nowMs) }
            ) return src(ReasonCode.HubApprovedOnly)
        }
        facts.source?.lowercase()?.let { s ->
            if (s in ctx.blockedSources || s in live.blockedPlaylists) return src(ReasonCode.SourceBlocked)
            if (live.allowedPlaylists.isNotEmpty() && facts.mediaClass.isLive && s !in live.allowedPlaylists) return src(ReasonCode.PlaylistBlocked)
        }
        // Channel rules judge something on a channel. A sports game on its own (a score, a fixture) names no channel; the
        // channel it is watched on is judged by these same rules when it plays.
        val onChannel = facts.lineage.any { it.kind == ContentKind.Channel || it.kind == ContentKind.ChannelGroup }
        if (facts.mediaClass.isLive && (facts.mediaClass != MediaClass.SportsEvent || onChannel)) {
            val channel = facts.lineage.firstOrNull { it.kind == ContentKind.Channel }?.key
            val groups = facts.lineage.filter { it.kind == ContentKind.ChannelGroup }.map { it.key }
            if (channel != null && channel in live.blockedChannels) return src(ReasonCode.ChannelBlocked)
            if (groups.any { it in live.blockedGroups }) return src(ReasonCode.ChannelGroupBlocked)
            val minor = p.kind != ProfileKind.Adult
            if (facts.flaggedAdult && (live.hideAdultChannels || minor)) return src(ReasonCode.AdultChannel)
            if (facts.news && live.hideNews) return src(ReasonCode.NewsHidden)
            if (facts.international && live.hideInternational) return src(ReasonCode.InternationalHidden)
            if (facts.payPerView && live.hidePayPerView) return src(ReasonCode.PayPerViewHidden)
            if (p.features.liveTv == LiveTvAccess.ApprovedOnly) {
                val approvedChannel = channel != null && channel in live.allowedChannels
                val approvedRef = facts.lineage.any { it in p.approved } || ctx.approvals.any { it.covers(p.profileIndex, facts, ctx.nowMs) }
                if (!approvedChannel && !approvedRef) return src(ReasonCode.LiveTvApprovedOnly)
            }
        }
        return null
    }

    fun evaluateAdministrativeAccess(action: AdminAction, role: HouseholdRole?, adminSessionValid: Boolean): PolicyDecision = when {
        role == null || role.rank < action.minimum.rank -> PolicyDecision(AccessOutcome.Denied, ReasonCode.RoleTooLow)
        !adminSessionValid -> PolicyDecision(AccessOutcome.RequiresAdminAuth, ReasonCode.AdminAuthNeeded)
        else -> PolicyDecision.Allow
    }

    fun evaluateTimeAllowance(
        profile: ProfilePolicy,
        moment: LocalMoment,
        usage: UsageTotals,
        playingEpisode: Boolean = false,
        educational: Boolean = false,
        exception: ContentApproval? = null,
    ): ScreenTimeStatus = ScreenTimeEngine.status(profile.schedule, moment, usage, playingEpisode, educational, exception)

    // ------------------------------------------------------------------------------------------------------------------

    private fun deny(code: ReasonCode) = PolicyDecision(AccessOutcome.Denied, code)

    private fun timeDecision(t: ScreenTimeStatus): PolicyDecision {
        val code = t.reason ?: ReasonCode.AllowanceExhausted
        val outcome = when (code) {
            ReasonCode.Bedtime, ReasonCode.BeforeMorning, ReasonCode.OutsideWindow, ReasonCode.Downtime -> AccessOutcome.OutsideSchedule
            ReasonCode.ParentPaused -> AccessOutcome.Denied
            else -> AccessOutcome.AllowanceExhausted
        }
        return PolicyDecision(outcome, code)
    }

    private fun featureGate(facts: ContentFacts, p: ProfilePolicy): ReasonCode? {
        val f = p.features
        when (facts.mediaClass) {
            MediaClass.Movie -> if (!f.movies) return ReasonCode.MoviesOff
            MediaClass.Series, MediaClass.Episode -> if (!f.series) return ReasonCode.SeriesOff
            MediaClass.LiveChannel, MediaClass.LiveProgramme -> if (f.liveTv == LiveTvAccess.Off) return ReasonCode.LiveTvOff
            MediaClass.SportsEvent -> {
                if (!f.sports) return ReasonCode.SportsOff
                val leagues = facts.lineage.filter { it.kind == ContentKind.League }.map { it.key }
                val teams = facts.lineage.filter { it.kind == ContentKind.Team }.map { it.key }
                val s = p.sports
                if (leagues.any { it in s.blockedLeagues }) return ReasonCode.LeagueBlocked
                if (!s.allLeagues && leagues.none { it in s.allowedLeagues } && teams.none { it in s.allowedTeams }) return ReasonCode.LeagueNotApproved
                if (facts.combatSport && !s.combatSports) return ReasonCode.CombatSportsOff
            }
            MediaClass.Podcast, MediaClass.PodcastEpisode -> if (!f.podcasts) return ReasonCode.PodcastsOff
            MediaClass.Trailer -> if (!f.trailers) return ReasonCode.FeatureOff
            MediaClass.Unidentified -> Unit
        }
        if (facts.documentary && !f.documentaries) return ReasonCode.DocumentariesOff
        if (facts.gambling && (!f.gamblingContent || p.kind != ProfileKind.Adult)) return ReasonCode.GamblingHidden
        return null
    }

    /**
     * Sensitivity rules. Block: known presence denies. Limit: known presence denies above the 10+ tier (mild uses pass).
     * Require approval when unknown: no evidence either way needs a parent. Evidence comes only from verified sources; a
     * keyword or genre can show that something is present, never that it is absent.
     */
    private fun sensitivityGate(facts: ContentFacts, p: ProfilePolicy): Pair<ReasonCode, AccessOutcome>? {
        for ((topic, level) in p.sensitivity) {
            val ev = facts.advisories[topic] ?: AdvisoryEvidence.Unknown
            when (level) {
                SensitivityLevel.Allow -> Unit
                SensitivityLevel.Block -> if (ev == AdvisoryEvidence.Present) return ReasonCode.Sensitivity to AccessOutcome.Denied
                SensitivityLevel.Limit -> if (ev == AdvisoryEvidence.Present && (facts.rating.tier?.age ?: 99) > MaturityTier.Age10.age) {
                    return ReasonCode.Sensitivity to AccessOutcome.Denied
                }
                SensitivityLevel.RequireApprovalWhenUnknown -> when (ev) {
                    AdvisoryEvidence.Present -> return ReasonCode.Sensitivity to AccessOutcome.Denied
                    AdvisoryEvidence.Unknown -> return ReasonCode.SensitivityUnknown to AccessOutcome.RequiresParentApproval
                    AdvisoryEvidence.Absent -> Unit
                }
            }
        }
        return null
    }

    private fun unknownDecision(
        policy: UnknownContentPolicy,
        facts: ContentFacts,
        ctx: PolicyContext,
        requestable: Boolean,
        code: ReasonCode,
    ): PolicyDecision? = when (policy) {
        UnknownContentPolicy.Allow -> null
        UnknownContentPolicy.RequireApproval ->
            PolicyDecision(if (requestable) AccessOutcome.RequiresParentApproval else AccessOutcome.MetadataUnavailable, code, requestable = requestable)
        UnknownContentPolicy.Block, UnknownContentPolicy.ApprovedTitlesOnly -> PolicyDecision(AccessOutcome.MetadataUnavailable, code)
        UnknownContentPolicy.ApprovedSourcesOnly ->
            if (facts.source != null && facts.source.lowercase() in ctx.approvedSources) null
            else PolicyDecision(AccessOutcome.MetadataUnavailable, ReasonCode.SourceNotApproved)
    }
}

enum class PlaybackRoute { InApp, Casting, AirPlay, ExternalPlayer, PictureInPicture, Download, Background }

val MediaClass.isLive: Boolean get() = this == MediaClass.LiveChannel || this == MediaClass.LiveProgramme || this == MediaClass.SportsEvent
