package com.nuvio.app.features.family

/**
 * Starting settings for each profile kind (the spec's §60 table). Parents can change every value afterwards; existing
 * profiles are never moved to a restricted preset without a parent doing it.
 */
object ProfilePresets {
    private val strictSensitivity = mapOf(
        SensitivityTopic.GraphicViolence to SensitivityLevel.Block,
        SensitivityTopic.SexualContent to SensitivityLevel.Block,
        SensitivityTopic.Nudity to SensitivityLevel.Block,
        SensitivityTopic.Horror to SensitivityLevel.Block,
        SensitivityTopic.DrugUse to SensitivityLevel.Block,
        SensitivityTopic.Gambling to SensitivityLevel.Block,
        SensitivityTopic.ExplicitPodcasts to SensitivityLevel.Block,
        SensitivityTopic.StrongLanguage to SensitivityLevel.Limit,
        SensitivityTopic.Violence to SensitivityLevel.Limit,
        SensitivityTopic.FrighteningImagery to SensitivityLevel.Limit,
    )

    fun forKind(kind: ProfileKind, profileIndex: Int, nowMs: Long = 0): ProfilePolicy = when (kind) {
        ProfileKind.Adult -> ProfilePolicy(profileIndex = profileIndex, kind = kind)
        ProfileKind.Teen -> ProfilePolicy(
            profileIndex = profileIndex,
            kind = kind,
            maturity = MaturityTier.Age13,
            catalogMode = CatalogMode.Restricted,
            unknownContent = UnknownContentPolicy.RequireApproval,
            sensitivity = mapOf(SensitivityTopic.Gambling to SensitivityLevel.Block),
            features = FeatureAccess(
                liveTv = LiveTvAccess.Filtered, externalSources = false, contentRequests = true, gamblingContent = false,
                thirdPartySync = false,
            ),
            liveTv = LiveTvRules(guideMode = GuideMode.FullGuideWithApproval, hideAdultChannels = true),
            sports = SportsAccess(fantasy = false),
            exitLocked = true,
        )
        ProfileKind.Kids -> ProfilePolicy(
            profileIndex = profileIndex,
            kind = kind,
            maturity = MaturityTier.Age7,
            catalogMode = CatalogMode.Restricted,
            unknownContent = UnknownContentPolicy.Block,
            sensitivity = strictSensitivity,
            features = FeatureAccess(
                liveTv = LiveTvAccess.ApprovedOnly, downloads = false, externalSources = false, contentRequests = true,
                gamblingContent = false, autoplayNextEpisode = false, autoplayNextMovie = false, autoplayPreviews = false,
                externalPlayers = false, thirdPartySync = false, castAndCrewPages = false, podcasts = false,
            ),
            liveTv = LiveTvRules(guideMode = GuideMode.SafeGuide, hideAdultChannels = true, hideNews = true, hidePayPerView = true),
            sports = SportsAccess(combatSports = false, sportsNews = false, sportsPodcasts = false, fantasy = false, notifications = false, multiview = false),
            exitLocked = true,
        )
        ProfileKind.LittleKids -> ProfilePolicy(
            profileIndex = profileIndex,
            kind = kind,
            maturity = MaturityTier.Preschool,
            catalogMode = CatalogMode.Restricted,
            unknownContent = UnknownContentPolicy.Block,
            sensitivity = strictSensitivity + mapOf(
                SensitivityTopic.Violence to SensitivityLevel.Block,
                SensitivityTopic.FrighteningImagery to SensitivityLevel.Block,
                SensitivityTopic.StrongLanguage to SensitivityLevel.Block,
            ),
            features = FeatureAccess(
                textSearch = false, liveTv = LiveTvAccess.Off, sports = false, downloads = false, externalSources = false,
                contentRequests = false, gamblingContent = false, trailers = false, autoplayNextEpisode = false,
                autoplayNextMovie = false, autoplayPreviews = false, externalPlayers = false, thirdPartySync = false,
                castAndCrewPages = false, podcasts = false, playbackSpeed = false, relatedRecommendations = false,
            ),
            liveTv = LiveTvRules(guideMode = GuideMode.SafeGuide),
            sports = SportsAccess(allLeagues = false, combatSports = false, sportsNews = false, sportsPodcasts = false, fantasy = false, notifications = false, multiview = false),
            exitLocked = true,
        )
        ProfileKind.Guest -> ProfilePolicy(
            profileIndex = profileIndex,
            kind = kind,
            maturity = MaturityTier.Age10,
            catalogMode = CatalogMode.Restricted,
            unknownContent = UnknownContentPolicy.Block,
            sensitivity = strictSensitivity,
            features = FeatureAccess(
                liveTv = LiveTvAccess.ApprovedOnly, downloads = false, externalSources = false, gamblingContent = false,
                externalPlayers = false, thirdPartySync = false,
            ),
            exitLocked = true,
            expiresAtMs = if (nowMs > 0) nowMs + 24 * 60 * 60 * 1000L else null,
        )
        ProfileKind.Custom -> ProfilePolicy(profileIndex = profileIndex, kind = kind, maturity = MaturityTier.Age13, catalogMode = CatalogMode.Restricted)
    }

    /** The maturity presets shown as cards when a profile is set up. */
    val maturityChoices: List<MaturityTier> = listOf(
        MaturityTier.Preschool, MaturityTier.Age7, MaturityTier.Age10, MaturityTier.Age13, MaturityTier.Age16, MaturityTier.Unrestricted,
    )
}

/** Plain-language reasons. Parent text names the rule; child text never names the title or the rule's details. */
object ReasonText {
    fun parent(code: ReasonCode, profile: ProfilePolicy? = null): String = when (code) {
        ReasonCode.Ok -> "Allowed"
        ReasonCode.HouseholdBlock -> "Blocked for the whole household"
        ReasonCode.HouseholdMaturity -> "Above the household's limit for children"
        ReasonCode.DeviceRevoked -> "This device has been removed from the household"
        ReasonCode.DeviceProfileNotAllowed -> "This profile isn't allowed on this device"
        ReasonCode.DeviceCastingOff -> "Casting is turned off on this device"
        ReasonCode.DeviceExternalPlayerOff -> "Other players are turned off on this device"
        ReasonCode.ProfileBlock -> "Blocked for this profile"
        ReasonCode.HubDisabled -> "This streaming hub is turned off"
        ReasonCode.HubApprovedOnly -> "Only approved titles from this hub"
        ReasonCode.SourceBlocked -> "This source is blocked"
        ReasonCode.SourceNotApproved -> "Not from an approved source"
        ReasonCode.ChannelBlocked -> "This channel is blocked"
        ReasonCode.ChannelGroupBlocked -> "This channel group is blocked"
        ReasonCode.PlaylistBlocked -> "This playlist isn't approved"
        ReasonCode.AdultChannel -> "Adult channel"
        ReasonCode.NewsHidden -> "News channels are hidden"
        ReasonCode.InternationalHidden -> "International channels are hidden"
        ReasonCode.PayPerViewHidden -> "Pay-per-view is hidden"
        ReasonCode.MoviesOff -> "Movies are turned off"
        ReasonCode.SeriesOff -> "TV shows are turned off"
        ReasonCode.LiveTvOff -> "Live TV is turned off"
        ReasonCode.LiveTvApprovedOnly -> "Only approved channels"
        ReasonCode.SportsOff -> "Sports are turned off"
        ReasonCode.LeagueBlocked -> "This league is blocked"
        ReasonCode.LeagueNotApproved -> "This league isn't approved"
        ReasonCode.CombatSportsOff -> "Combat sports are turned off"
        ReasonCode.PodcastsOff -> "Podcasts are turned off"
        ReasonCode.DocumentariesOff -> "Documentaries are turned off"
        ReasonCode.GamblingHidden -> "Gambling content is hidden"
        ReasonCode.FeatureOff -> "Turned off for this profile"
        ReasonCode.ParentPaused -> "Viewing is paused by a parent"
        ReasonCode.Downtime -> "Downtime"
        ReasonCode.Bedtime -> "Bedtime"
        ReasonCode.BeforeMorning -> "Before the morning start time"
        ReasonCode.OutsideWindow -> "Outside today's viewing times"
        ReasonCode.AllowanceExhausted -> "Today's viewing time is used up"
        ReasonCode.BreakNeeded -> "Time for a break"
        ReasonCode.EpisodeLimit -> "Episode limit reached"
        ReasonCode.ApprovedException -> "Allowed by a parent's approval"
        ReasonCode.ApprovedPermanently -> "Always allowed by a parent"
        ReasonCode.AboveMaturity -> "Above the profile's limit" + (profile?.let { " (${it.maturity.label})" } ?: "")
        ReasonCode.Sensitivity -> "Contains something this profile restricts"
        ReasonCode.SensitivityUnknown -> "No reliable advisory information"
        ReasonCode.UnknownRating -> "No verified rating"
        ReasonCode.UnidentifiedContent -> "Couldn't be matched to a known title"
        ReasonCode.NotApproved -> "Not approved yet"
        ReasonCode.GuestExpired -> "This guest profile has expired"
        ReasonCode.AdminAuthNeeded -> "A parent needs to unlock this"
        ReasonCode.RoleTooLow -> "Your role can't change this"
    }

    /** What a child sees. Never names the restricted title. */
    fun child(code: ReasonCode): String = when (code) {
        ReasonCode.Bedtime -> "It's bedtime. See you tomorrow!"
        ReasonCode.BeforeMorning -> "It's a bit early. Come back a little later."
        ReasonCode.OutsideWindow -> "It's not watching time right now."
        ReasonCode.AllowanceExhausted -> "That's all the watching time for today."
        ReasonCode.BreakNeeded -> "Time for a short break."
        ReasonCode.EpisodeLimit -> "That's enough episodes for now."
        ReasonCode.ParentPaused, ReasonCode.Downtime -> "A grown-up paused watching for now."
        else -> "Ask a grown-up about this one."
    }
}
