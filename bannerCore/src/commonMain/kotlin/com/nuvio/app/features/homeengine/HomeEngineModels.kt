package com.nuvio.app.features.homeengine

import com.nuvio.app.features.home.MetaPreview

/*
 * The Home engine's vocabulary. A [HomeRowDefinition] is one registered category ("Mind-Bending Movies"); the composer turns
 * the definitions that suit a profile and a moment into [HomeRowInstance]s, each filled with ranked [HomeCandidate]s.
 * Everything here is plain data: no network, no platform, so the whole engine can be exercised in tests.
 */

// ---------------------------------------------------------------------------------------------------- Identity

/** Canonical media identifiers, the unit of page-level duplicate suppression. A film and a series never collide. */
object CanonicalId {
    fun title(tv: Boolean, tmdbId: Int): String = (if (tv) "tv:" else "movie:") + tmdbId
    fun episode(seriesTmdbId: Int, season: Int, episode: Int): String = "episode:$seriesTmdbId:$season:$episode"

    /** The canonical key of a preview whose id is "tmdb:<id>"; null for other ids (IMDb ids need a known mapping). */
    fun ofTmdbPreview(preview: MetaPreview): String? {
        if (!preview.id.startsWith("tmdb:")) return null
        val id = preview.id.removePrefix("tmdb:").toIntOrNull() ?: return null
        return title(preview.type == "series" || preview.type == "tv", id)
    }

    fun isTv(key: String): Boolean = key.startsWith("tv:")
    fun tmdbId(key: String): Int? = key.substringAfter(':').substringBefore(':').toIntOrNull()
}

// ---------------------------------------------------------------------------------------------------- Definitions

/** The families the page is balanced across (spec 5.4: core, personal, editorial/genre, seasonal/contextual). */
enum class RowFamily { Core, Personal, Mood, Editorial, Genre, Seasonal }

enum class MediaScope { Movies, Series, Mixed }

/** Reusable row layouts (spec 17). Portrait posters dominate; landscape rows are never placed back to back. */
enum class RowLayout { Poster, Landscape, Top10, Episode, CollectionCards, WideFeature, CaptionedPoster, Upcoming }

/** Fixed positions at the top of the page (spec 5.3). The hero is not a row. */
enum class HomeAnchor(val order: Int) { ContinueWatching(0), Top10(1), RecommendedForYou(2), ExploreCollections(3), NewOnDigital(4) }

/** How strongly a personal signal must be present before a definition may be shown. */
enum class SignalRequirement {
    None,
    /** Some viewing history (at least a few meaningful titles). */
    History,
    /** Rated or loved titles. */
    Ratings,
    /** A watchlist. */
    Watchlist,
    /** A followed series (watched episodes). */
    Series,
    /** An established favourite person, studio, decade or franchise (checked by the provider). */
    Affinity,
}

/** How a definition treats titles already on the page. */
enum class DuplicatePolicy {
    /** Ordinary row: titles shown higher up are removed and the row refills from its own ranked candidates. */
    Suppress,
    /** Anchor-like rows that keep their authentic order (Top 10, Continue Watching, episode rows). */
    Exempt,
}

/** A keyword condition. TMDB supports "," (AND) and "|" (OR); grouped logic is done with separate queries. */
data class KeywordRule(
    /** Any of these (OR). */
    val anyOf: List<String> = emptyList(),
    /** All of these (AND), in addition. */
    val allOf: List<String> = emptyList(),
    /** None of these. */
    val noneOf: List<String> = emptyList(),
)

/** Local checks every candidate of a definition must pass (spec 22). */
data class CandidateFilter(
    val genresAll: Set<Int> = emptySet(),
    val genresAny: Set<Int> = emptySet(),
    val genresNone: Set<Int> = emptySet(),
    /** Rejects titles whose first (primary) genre is one of these unless a genre in [genresAll]/[genresAny] is in the first two. */
    val primaryGenreNot: Set<Int> = emptySet(),
    val languages: Set<String> = emptySet(),
    val languagesNot: Set<String> = emptySet(),
    val originCountries: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    /** Years before today (rolling windows such as "10-30 years ago"). */
    val minAgeYears: Int? = null,
    val maxAgeYears: Int? = null,
    /** Days since release, for "new" rows. */
    val maxAgeDays: Int? = null,
    val minAgeDays: Int? = null,
    val runtimeMin: Int? = null,
    val runtimeMax: Int? = null,
    val minVotes: Int = 0,
    /** Minimum confidence-adjusted quality (see [BayesianQuality]). */
    val minQuality: Double = 0.0,
    /** Popularity percentile ceiling within the row's own candidate pool (hidden gems), 0..1. */
    val maxPopularityPercentile: Double? = null,
    /** Series must have ended (completed stories) / have exactly this many seasons / be a miniseries. */
    val seriesEnded: Boolean = false,
    val exactSeasons: Int? = null,
    val maxSeasons: Int? = null,
    val miniseries: Boolean = false,
    /** Candidates must be among the definition's curated seeds or approved inclusions (no dynamic additions). */
    val curatedOnly: Boolean = false,
    /** Hard family-safety rule: no titles with these genres and only US ratings up to [maxCertification] in discovery. */
    val familySafe: Boolean = false,
)

/** Where a definition's candidates come from (spec 5.1). A definition may combine several (hybrid). */
sealed interface CandidateSource {
    /** One of the fixed anchor rows, filled by the existing services. */
    data class Anchor(val anchor: HomeAnchor) : CandidateSource

    /** A TMDB list endpoint (trending, popular, top rated). */
    data class TmdbList(val endpoint: String, val tv: Boolean?, val query: Map<String, String> = emptyMap()) : CandidateSource

    /** TMDB discovery. Keywords are names from [KeywordRegistry], resolved to ids when the query is built. */
    data class Discover(
        val tv: Boolean,
        val query: Map<String, String> = emptyMap(),
        val keywords: KeywordRule? = null,
        /** Shared pool id: definitions with the same pool and query reuse one cached answer. */
        val pool: String? = null,
    ) : CandidateSource

    /** The definition's verified curated seeds ([CuratedContentRegistry]), optionally with Explore collection titles. */
    data class Curated(val seedList: String, val exploreCollections: List<String> = emptyList()) : CandidateSource

    /** Personal candidates computed from the profile's own data (see [PersonalSource]). */
    data class Personal(val source: PersonalSource) : CandidateSource

    /** Verified holiday episodes. */
    data class Episodes(val registryId: String) : CandidateSource

    /** Explore collection cards (franchise landing pages, moods, a spotlight). */
    data class Collections(val ids: List<String>, val pickFromCategory: String? = null) : CandidateSource

    /** Titles of verified universes the profile engages with, or all universes as landing cards. */
    data object Universes : CandidateSource

    /** Date-relative lists whose windows move with today (new and coming digital releases, new series). */
    data class Dated(val kind: DatedList) : CandidateSource

    /** A parent definition that is shown through one of its own concrete variants (Genre Spotlight, Cozy Autumn & Fresh Starts). */
    data class Variants(val ids: List<String>) : CandidateSource
}

enum class DatedList { NewOnDigital, ComingToDigital, NewSeries }

/** The profile-derived sources (rows 13-32 and the personal variants). */
enum class PersonalSource {
    Recommended, BecauseYouWatched, NewEpisodes, NewSeasons, ForgottenWatchlist, CompleteFranchise, ContinueUniverse,
    FavouriteActors, FavouriteDirectors, RediscoverFavourites, HiddenGemsForYou, NextBinge, UnfinishedSeries,
    FavouriteDecade, RecentRatings, BackOnYourRadar, MoreLikeFavourites, FavouriteStudios, WatchItAgain, FavouriteCreators,
    YouMightHaveMissed, TonightsPicks,
}

/** When a definition may be shown at all, and how much context lifts it (spec 14-15). */
data class ContextEligibility(
    /** Seasonal events ([SeasonalEvent] ids) the definition belongs to; empty = not seasonal. */
    val seasonalEvents: Set<String> = emptySet(),
    /** Seasonal rows outside their window are never promoted on Home (they stay in Explore and search). */
    val onlyInSeason: Boolean = true,
    /** Day parts that lift the row a little. */
    val dayParts: Set<DayPart> = emptySet(),
    val weekend: Boolean = false,
    /**
     * Local hours the row may be shown at all; empty = any time. Only for rows whose title names a time ("Late Night Laughs",
     * "Tonight's Movie Picks"): those would be wrong at any other hour, however well they suit the profile.
     */
    val onlyHours: Set<Int> = emptySet(),
    /** Shown only at the weekend (Friday evening to Sunday), for rows whose title says so ("Weekend Binges"). */
    val onlyWeekend: Boolean = false,
) {
    /** False when the row's title names a time that is not now. */
    fun allowsTime(context: HomeContext): Boolean =
        (onlyHours.isEmpty() || context.hour in onlyHours) && (!onlyWeekend || context.weekend)
}

/**
 * One registered category. Configured entirely as data, rendered with the existing row components ([layout]).
 * [title] may contain "{subject}" for dynamic titles ("Because You Watched {subject}").
 */
data class HomeRowDefinition(
    val id: String,
    /** Spec catalog number (1-110); variants share their parent's number. */
    val number: Int,
    val title: String,
    val family: RowFamily,
    val media: MediaScope,
    val sources: List<CandidateSource>,
    val filter: CandidateFilter = CandidateFilter(),
    val layout: RowLayout = RowLayout.Poster,
    val minItems: Int = 8,
    val maxItems: Int = 40,
    /** Base row priority, 0..1: how good a row this is for an average viewer before any personal signal. */
    val basePriority: Double = 0.5,
    /** Genres that say "this row suits this viewer" (used to estimate relevance before fetching). */
    val tasteGenres: Set<Int> = emptySet(),
    val context: ContextEligibility = ContextEligibility(),
    val requires: SignalRequirement = SignalRequirement.None,
    val duplicatePolicy: DuplicatePolicy = DuplicatePolicy.Suppress,
    /** Hours before the row's candidates are fetched again. */
    val refreshHours: Int = 24,
    /** Used when the primary sources produce too few titles. */
    val fallback: List<CandidateSource> = emptyList(),
    /** The short reason a member could be shown for the row ("Because you like science fiction"). */
    val reason: String? = null,
    /** Variant parent ([HomeRowDefinition.id] of the Genre Spotlight etc.); null for primary definitions. */
    val parent: String? = null,
    /** Feature flag: false keeps the definition registered but never selected. */
    val enabled: Boolean = true,
    /** Explore collection opened by "See all". */
    val viewAll: String? = null,
)

// ---------------------------------------------------------------------------------------------------- Candidates

/** What is known about whether a title can be watched (spec 22.2). Never collapsed into "playable". */
enum class Availability {
    /** Released for home viewing (digital release in region, or listed by a service, or long since released). */
    ReleasedForHome,
    /** Released or aired, home availability not checked. */
    ReleasedUnknown,
    /** Not released yet. */
    Upcoming,
}

/** One title (or episode) a row may show, with the facts ranking and eligibility need. */
data class HomeCandidate(
    val key: String,
    val tmdbId: Int,
    val tv: Boolean,
    val name: String,
    val preview: MetaPreview,
    val genres: List<Int> = emptyList(),
    val keywords: List<Int> = emptyList(),
    val language: String? = null,
    val originCountries: List<String> = emptyList(),
    val releaseDate: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val popularity: Double = 0.0,
    val runtime: Int? = null,
    val status: String? = null,
    val seasons: Int? = null,
    val seriesType: String? = null,
    val companies: List<Int> = emptyList(),
    val franchise: String? = null,
    val availability: Availability = Availability.ReleasedUnknown,
    /** True for a curated seed or an approved inclusion of the row it was fetched for. */
    val curated: Boolean = false,
    /** Keyword ids of the query that found it (evidence the title matched the row's themes). */
    val matchedKeywords: Set<Int> = emptySet(),
    /** A truthful, short label shown under the poster ("Next in Dune · 1 of 2 watched"), or null. */
    val label: String? = null,
    /** The personal reason (from recorded evidence only). */
    val reason: String? = null,
    /** Personal relevance from the recommendation engine when it scored the title, 0..1. */
    val personalScore: Double? = null,
    /** Episode cards: season and episode. */
    val season: Int? = null,
    val episode: Int? = null,
) {
    val year: Int? get() = releaseDate?.take(4)?.toIntOrNull()
}

/** A definition chosen for this page, with what fills it. */
data class HomeRowInstance(
    val definition: HomeRowDefinition,
    val title: String,
    val items: List<HomeCandidate>,
    val score: Double,
    /** Why the row is here, for diagnostics ("taste 0.62, seasonal +0.40"). */
    val explanation: String = "",
    /** Explore collections for card rows. */
    val collections: List<String> = emptyList(),
    /** True for a row chosen as exploration (adjacent to taste, not yet proven). */
    val exploration: Boolean = false,
    /** The short reason shown to the member in the row's menu ("Because you watch a lot of comedy"); from real signals only. */
    val memberReason: String? = null,
) {
    /** Stable row id across rebuilds, also used by the user's row order. */
    val rowId: String get() = "engine:" + definition.id
}
