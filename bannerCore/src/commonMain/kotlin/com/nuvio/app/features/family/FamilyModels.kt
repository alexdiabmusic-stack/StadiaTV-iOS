package com.nuvio.app.features.family

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The parental-control data model. A profile's [ProfilePolicy] is the single description of what that profile may see and do;
 * the [ParentalPolicyEngine] is the only code that reads it to make a decision. Everything here is plain data so it can be
 * stored on the device, synced through the family server and tested without a platform.
 */

/** What kind of person a profile is for. A kind gives the starting settings ([ProfilePresets]); parents can change any of them. */
@Serializable
enum class ProfileKind { Adult, Teen, Kids, LittleKids, Guest, Custom }

/**
 * Product-level maturity tiers. These are not legal ratings: each regional certificate is mapped to a tier by
 * [Certifications], and a profile allows every tier up to its own.
 */
@Serializable
enum class MaturityTier(val age: Int, val label: String) {
    Preschool(0, "Preschool"),
    Age7(7, "7+"),
    Age10(10, "10+"),
    Age13(13, "13+"),
    Age16(16, "16+"),
    Adult(18, "18+"),
    Unrestricted(99, "Unrestricted");

    fun allows(other: MaturityTier): Boolean = other.age <= age
}

/** What happens to a title or programme with no reliable rating. */
@Serializable
enum class UnknownContentPolicy { Allow, RequireApproval, Block, ApprovedSourcesOnly, ApprovedTitlesOnly }

/** How the catalog is built for a profile. */
@Serializable
enum class CatalogMode {
    /** Everything within the maturity tier. */
    RatingBased,
    /** Maturity plus sensitivity, source rules, approvals and blocks. */
    Restricted,
    /** Only titles, channels and events a parent approved. */
    ApprovedOnly,
}

@Serializable
enum class SensitivityTopic {
    Violence, GraphicViolence, StrongLanguage, SexualContent, Nudity, Horror, FrighteningImagery, DisturbingThemes,
    DrugUse, Alcohol, Tobacco, Gambling, ExplicitPodcasts, MatureThemes,
}

@Serializable
enum class SensitivityLevel { Allow, Limit, Block, RequireApprovalWhenUnknown }

/** How restricted programmes appear in the live guide. */
@Serializable
enum class GuideMode { SafeGuide, LockedGuide, FullGuideWithApproval }

/** Live TV access for a profile. */
@Serializable
enum class LiveTvAccess { Off, ApprovedOnly, Filtered, Full }

/** Every kind of thing a parent can approve or block. Keys are canonical (see [ContentRef]). */
@Serializable
enum class ContentKind {
    Movie, Series, Season, Episode, Collection, Franchise, Genre, Channel, ChannelGroup, Programme, League, Team, Event, Hub,
    Podcast, PodcastEpisode, Source, Character,
}

/**
 * A canonical reference to something a policy can name. Titles use TMDB ids ("movie:603", "tv:1399"), seasons and
 * episodes extend the series key ("tv:1399:s1", "tv:1399:s1:e3"); channels use the playlist-independent channel key; hubs the
 * provider key ("netflix"). Provider stream URLs are never used as identity.
 */
@Serializable
data class ContentRef(val kind: ContentKind, val key: String) {
    override fun toString(): String = "${kind.name}:$key"

    companion object {
        fun movie(tmdbId: Int) = ContentRef(ContentKind.Movie, "movie:$tmdbId")
        fun series(tmdbId: Int) = ContentRef(ContentKind.Series, "tv:$tmdbId")
        fun season(tmdbId: Int, season: Int) = ContentRef(ContentKind.Season, "tv:$tmdbId:s$season")
        fun episode(tmdbId: Int, season: Int, episode: Int) = ContentRef(ContentKind.Episode, "tv:$tmdbId:s$season:e$episode")
        fun hub(providerKey: String) = ContentRef(ContentKind.Hub, providerKey.lowercase())
        fun channel(channelKey: String) = ContentRef(ContentKind.Channel, channelKey.lowercase())
        fun channelGroup(group: String) = ContentRef(ContentKind.ChannelGroup, group.trim().lowercase())
        fun league(key: String) = ContentRef(ContentKind.League, key.lowercase())
        fun team(key: String) = ContentRef(ContentKind.Team, key.lowercase())
        fun event(key: String) = ContentRef(ContentKind.Event, key.lowercase())
        fun collection(key: String) = ContentRef(ContentKind.Collection, key.lowercase())
        fun franchise(tmdbCollectionId: Int) = ContentRef(ContentKind.Franchise, "collection:$tmdbCollectionId")
        fun genre(name: String) = ContentRef(ContentKind.Genre, name.trim().lowercase())
        fun source(key: String) = ContentRef(ContentKind.Source, key.lowercase())
    }
}

/** Feature switches a parent can turn off. Off means unavailable everywhere in the app for that profile, not just hidden. */
@Serializable
data class FeatureAccess(
    val movies: Boolean = true,
    val series: Boolean = true,
    val liveTv: LiveTvAccess = LiveTvAccess.Full,
    val sports: Boolean = true,
    val documentaries: Boolean = true,
    val educational: Boolean = true,
    val podcasts: Boolean = true,
    val streamingHubs: Boolean = true,
    val downloads: Boolean = true,
    val externalSources: Boolean = true,
    val textSearch: Boolean = true,
    val characterBrowsing: Boolean = true,
    val contentRequests: Boolean = false,
    val gamblingContent: Boolean = true,
    val trailers: Boolean = true,
    val autoplayNextEpisode: Boolean = true,
    val autoplayNextMovie: Boolean = true,
    val autoplayPreviews: Boolean = true,
    val skipIntro: Boolean = true,
    val pictureInPicture: Boolean = true,
    val airPlay: Boolean = true,
    val casting: Boolean = true,
    val backgroundPlayback: Boolean = true,
    val externalPlayers: Boolean = true,
    val playbackSpeed: Boolean = true,
    val thirdPartySync: Boolean = true,
    val castAndCrewPages: Boolean = true,
    val relatedRecommendations: Boolean = true,
    /** Highest video height the profile may play (0 = no cap). */
    val maxVideoHeight: Int = 0,
    val sleepTimerMinutes: Int = 0,
)

/** Sports permissions: leagues and teams are canonical keys from the sports catalog ("nhl", "nhl:ott"). */
@Serializable
data class SportsAccess(
    val allLeagues: Boolean = true,
    val allowedLeagues: Set<String> = emptySet(),
    val blockedLeagues: Set<String> = emptySet(),
    val allowedTeams: Set<String> = emptySet(),
    val combatSports: Boolean = true,
    val sportsNews: Boolean = true,
    val sportsPodcasts: Boolean = true,
    val fantasy: Boolean = true,
    val notifications: Boolean = true,
    val multiview: Boolean = true,
)

/** Live TV rules beyond the on/off switch. */
@Serializable
data class LiveTvRules(
    val guideMode: GuideMode = GuideMode.FullGuideWithApproval,
    val allowedPlaylists: Set<String> = emptySet(),
    val blockedPlaylists: Set<String> = emptySet(),
    val blockedGroups: Set<String> = emptySet(),
    val allowedChannels: Set<String> = emptySet(),
    val blockedChannels: Set<String> = emptySet(),
    val hideAdultChannels: Boolean = true,
    val hideNews: Boolean = false,
    val hideInternational: Boolean = false,
    val hidePayPerView: Boolean = false,
    /** A channel with no guide data or no programme ratings follows the profile's unknown-content policy when true. */
    val unknownProgrammesFollowPolicy: Boolean = true,
)

/** One window of the day when viewing is allowed, in minutes after local midnight (end may pass midnight). */
@Serializable
data class ViewingWindow(val startMinute: Int, val endMinute: Int)

/** Allowance for one day of the week. Null minutes means no daily limit. */
@Serializable
data class DayAllowance(
    val minutes: Int? = null,
    val windows: List<ViewingWindow> = emptyList(),
)

@Serializable
data class ViewingSchedule(
    val enabled: Boolean = false,
    /** Indexed Monday = 0 … Sunday = 6. */
    val days: List<DayAllowance> = List(7) { DayAllowance() },
    /** Minutes after midnight when viewing stops for the night (null = none). */
    val bedtimeMinute: Int? = null,
    /** Minutes after midnight when viewing may start (null = any time). */
    val morningMinute: Int? = null,
    val maxContinuousMinutes: Int? = null,
    val breakMinutes: Int = 10,
    val maxConsecutiveEpisodes: Int? = null,
    /** Minutes a running episode may continue past the limit, at most once a day. */
    val finishEpisodeGraceMinutes: Int = 0,
    val weeklyMinutes: Int? = null,
    val educationalMinutes: Int? = null,
    /** Dates (yyyy-MM-dd) that use [holidayAllowance] instead of their weekday. */
    val holidayDates: Set<String> = emptySet(),
    val holidayAllowance: DayAllowance? = null,
)

/** Everything a parent decides for one profile. Versioned so devices keep the newest. */
@Serializable
data class ProfilePolicy(
    val profileIndex: Int,
    val kind: ProfileKind = ProfileKind.Adult,
    val maturity: MaturityTier = MaturityTier.Unrestricted,
    val catalogMode: CatalogMode = CatalogMode.RatingBased,
    val unknownContent: UnknownContentPolicy = UnknownContentPolicy.Allow,
    val sensitivity: Map<SensitivityTopic, SensitivityLevel> = emptyMap(),
    val features: FeatureAccess = FeatureAccess(),
    val liveTv: LiveTvRules = LiveTvRules(),
    val sports: SportsAccess = SportsAccess(),
    val schedule: ViewingSchedule = ViewingSchedule(),
    /** Blocked everywhere, whatever the rating. */
    val blocked: Set<ContentRef> = emptySet(),
    /** Parent-approved permanently (subject to everything above maturity in [PolicyPrecedence]). */
    val approved: Set<ContentRef> = emptySet(),
    val blockedHubs: Set<String> = emptySet(),
    val approvedOnlyHubs: Set<String> = emptySet(),
    val hiddenCharacterHubs: Set<String> = emptySet(),
    /** Display names for the titles in [blocked] and [approved] (keyed by [ContentRef.toString]); never used for decisions. */
    val titleNames: Map<String, String> = emptyMap(),
    /** Region whose certificates are preferred (ISO 3166-1, e.g. "CA"). */
    val ratingRegion: String = "US",
    /** Leaving the profile needs the household PIN. */
    val exitLocked: Boolean = false,
    /** Switching into this profile needs the household PIN. */
    val entryLocked: Boolean = false,
    val reportingEnabled: Boolean = false,
    /** Approved collections: whether later additions need review. */
    val collectionApprovalMode: CollectionApprovalMode = CollectionApprovalMode.CurrentContentsOnly,
    /** Optional age range ("7-9"), never a birth date. */
    val ageRange: String? = null,
    /** Guest profiles stop working after this time (epoch ms). */
    val expiresAtMs: Long? = null,
    val bedtimeMode: Boolean = false,
    val sensoryFriendly: Boolean = false,
    val version: Long = 0,
    val updatedAtMs: Long = 0,
) {
    val isRestricted: Boolean
        get() = kind != ProfileKind.Adult || maturity != MaturityTier.Unrestricted || catalogMode != CatalogMode.RatingBased ||
            unknownContent != UnknownContentPolicy.Allow || blocked.isNotEmpty() || schedule.enabled

    val usesKidsInterface: Boolean get() = kind == ProfileKind.Kids || kind == ProfileKind.LittleKids
}

@Serializable
enum class CollectionApprovalMode {
    /** Only the titles in the collection when it was approved. */
    CurrentContentsOnly,
    /** Later additions wait for a parent. */
    FutureAfterReview,
    /** Later additions are allowed when they pass the profile's own rules (never by the approval alone). */
    FutureIfTheyPassRules,
}

/** A household-wide rule nobody below the owner can override (precedence level 1). */
@Serializable
data class HouseholdPolicy(
    val blocked: Set<ContentRef> = emptySet(),
    val maxTierForMinors: MaturityTier = MaturityTier.Unrestricted,
    val timeZone: String = "America/Toronto",
    val version: Long = 0,
)

/** Rules attached to a registered device (precedence level 2). */
@Serializable
data class DevicePolicy(
    val deviceId: String,
    val name: String = "",
    val kidsOnly: Boolean = false,
    val allowedProfiles: Set<Int> = emptySet(),
    val defaultProfile: Int? = null,
    val castingAllowed: Boolean = true,
    val externalPlayersAllowed: Boolean = true,
    val settingsLocked: Boolean = false,
    val revoked: Boolean = false,
)

/** Household roles: who may change what. */
@Serializable
enum class HouseholdRole {
    @SerialName("owner") Owner,
    @SerialName("admin") Admin,
    @SerialName("caregiver") Caregiver,
    @SerialName("member") Member,
    @SerialName("kids") KidsDevice,
}

/** Administrative actions that need a role and, for most, a fresh parent authentication. */
@Serializable
enum class AdminAction(val minimum: HouseholdRole) {
    CreateProfile(HouseholdRole.Admin),
    DeleteProfile(HouseholdRole.Owner),
    ChangeMaturity(HouseholdRole.Admin),
    ApproveContent(HouseholdRole.Caregiver),
    RemoveBlock(HouseholdRole.Admin),
    ChangeScreenTime(HouseholdRole.Admin),
    AddTime(HouseholdRole.Caregiver),
    DisableParentalControls(HouseholdRole.Owner),
    ManageSources(HouseholdRole.Admin),
    ManagePlaylists(HouseholdRole.Admin),
    ChangeSourceCredentials(HouseholdRole.Admin),
    ManageAddons(HouseholdRole.Admin),
    ManageDevices(HouseholdRole.Admin),
    ChangeSync(HouseholdRole.Admin),
    ExportData(HouseholdRole.Owner),
    ViewReports(HouseholdRole.Caregiver),
    ResetAccount(HouseholdRole.Owner),
    SwitchToUnrestrictedProfile(HouseholdRole.Caregiver),
    ClearAllowanceData(HouseholdRole.Admin),
    ManageAdministrators(HouseholdRole.Owner),
    ChangePin(HouseholdRole.Owner),
    PauseViewing(HouseholdRole.Caregiver),
}

/** Rank used to compare roles (higher can do more). */
val HouseholdRole.rank: Int
    get() = when (this) {
        HouseholdRole.Owner -> 4
        HouseholdRole.Admin -> 3
        HouseholdRole.Caregiver -> 2
        HouseholdRole.Member -> 1
        HouseholdRole.KidsDevice -> 0
    }
