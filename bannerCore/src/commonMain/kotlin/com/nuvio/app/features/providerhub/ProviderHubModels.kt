package com.nuvio.app.features.providerhub

/**
 * The streaming hubs: a page per service (Netflix, Disney+, Prime Video, HBO Max, Apple TV, Peacock) that looks and browses
 * like that service's own app, built from TMDB's regional watch-provider data.
 *
 * Everything a hub shows is described here as data: the service ([StreamingProvider]), its look ([HubTheme]), its pages
 * ([HubPage]), and its rows ([HubRowDef]). One engine ([ProviderHubEngine]) and one set of screens draw every service, so a
 * new service is a new [StreamingProvider] value, not new code.
 *
 * What the data can and cannot say:
 *  - "On Netflix in Canada" means TMDB (via JustWatch) lists the title under the service's subscription or ad tier in that
 *    region. It is catalogue membership, never a playable stream; playback goes through the app's usual sources.
 *  - "Original" means the service's own network commissioned it (series) or its own studio made it (films). Availability
 *    alone never makes a title an Original.
 *  - Rankings are TMDB popularity within the service's catalogue, labelled as such, except Netflix's published global
 *    weekly Top 10, which is labelled as Netflix's own.
 */

enum class StreamingProviderId(val key: String) {
    Netflix("netflix"),
    DisneyPlus("disney"),
    PrimeVideo("prime"),
    HboMax("hbomax"),
    AppleTv("appletv"),
    Peacock("peacock"),
    ;

    companion object {
        fun of(key: String): StreamingProviderId? = entries.firstOrNull { it.key == key }
    }
}

/** Colours as ARGB, so the shared code carries the look and each platform draws it. */
data class HubTheme(
    val background: Long,
    val backgroundTop: Long,
    val surface: Long,
    val elevated: Long,
    val text: Long = 0xFFFFFFFF,
    val textSecondary: Long,
    val textMuted: Long,
    val accent: Long,
    /** The main Play / Watch button. */
    val primaryButton: Long,
    val primaryButtonText: Long,
    val secondaryButton: Long,
    val secondaryButtonText: Long = 0xFFFFFFFF,
    val divider: Long = 0x1FFFFFFF,
)

/** How the top of a hub is drawn; each matches the service's own phone app. */
enum class HubHeaderStyle {
    /** Netflix: "For <name>" on the left, search on the right, pill filters below. */
    NetflixPills,

    /** Disney+: the wordmark centred, nothing else competing. */
    CenteredWordmark,

    /** HBO Max: wordmark left, underlined text tabs below. */
    UnderlinedTabs,

    /** Prime Video: logo left, boxed filter buttons below. */
    BoxedChips,

    /** Apple TV: large page title, rows with bold headings and chevrons. */
    LargeTitle,

    /** Peacock: logo and text tabs on one line ("Movies  TV Shows  Sports  More"). */
    InlineTabs,
}

enum class HubHeroStyle {
    /** A rounded portrait card with the title logo, tags and two buttons (Netflix, Peacock). */
    PortraitCard,

    /** A paged carousel of portrait cards with a tagline under the logo and dots (Disney+). */
    PortraitCarousel,

    /** Full-bleed artwork to the screen edges, logo, metadata, synopsis, dots (HBO Max). */
    FullBleed,

    /** A rounded 16:9 card with the logo and a status line, dots below (Prime Video). */
    LandscapeCard,

    /** Full-width 16:9 artwork with the logo and a genre line, auto-advancing (Apple TV). */
    WideBanner,
}

/** How a row's titles are drawn. */
enum class HubLayout {
    Poster,

    /** Larger posters, about two on screen (HBO Max). */
    LargePoster,

    /** 16:9 artwork with the title logo. */
    Landscape,

    /** Ranked 1–10 with large numerals. */
    Top10,

    /** One large editorial card. */
    Spotlight,
}

/** The service's sub-brands (Disney+: Pixar, Marvel...; HBO Max: HBO, DC...). */
data class HubBrand(
    val id: String,
    val name: String,
    /** The TMDB company whose logo is drawn on the tile (also the films' filter, when [movieCompanies] is empty). */
    val logoCompany: Int? = null,
    /** The TMDB network whose logo is drawn on the tile, when it is a network. */
    val logoNetwork: Int? = null,
    val movieCompanies: List<Int> = emptyList(),
    val tvCompanies: List<Int> = emptyList(),
    val tvNetworks: List<Int> = emptyList(),
    /** Extra discover filters for both media (a keyword, for instance). */
    val extra: Map<String, String> = emptyMap(),
    /** The brand page's own background colour (ARGB). */
    val tint: Long,
    val tagline: String = "",
)

enum class HubPageKind { Home, Movies, Shows, Originals, NewAndHot, Brand, Kids }

/** A destination inside a hub. [brandId] is set for a brand page. */
data class HubPage(val kind: HubPageKind, val brandId: String? = null) {
    val key: String get() = if (brandId != null) "brand:$brandId" else kind.name.lowercase()

    companion object {
        val Home = HubPage(HubPageKind.Home)
        val Movies = HubPage(HubPageKind.Movies)
        val Shows = HubPage(HubPageKind.Shows)
        val Originals = HubPage(HubPageKind.Originals)
        val NewAndHot = HubPage(HubPageKind.NewAndHot)
        val Kids = HubPage(HubPageKind.Kids)

        fun parse(key: String): HubPage = when {
            key.startsWith("brand:") -> HubPage(HubPageKind.Brand, key.removePrefix("brand:"))
            else -> HubPageKind.entries.firstOrNull { it.name.lowercase() == key }?.let { HubPage(it) } ?: Home
        }
    }
}

/** A shortcut under the header: a page, or the categories directory. */
data class HubShortcut(val label: String, val page: HubPage? = null, val opensCategories: Boolean = false)

/** The groups of the categories directory, in the order they are listed. */
enum class HubFamily(val label: String) {
    Featured("Featured"),
    Originals("Originals & Exclusives"),
    Popular("Popular & Acclaimed"),
    Action("Action & Adventure"),
    Crime("Crime, Mystery & Suspense"),
    Comedy("Comedy"),
    Drama("Drama"),
    SciFi("Sci-Fi & Fantasy"),
    Horror("Horror"),
    Romance("Romance"),
    Documentary("Documentaries"),
    Reality("Reality & Lifestyle"),
    Animation("Animation, Anime & Family"),
    International("International"),
    Sports("Sports & Music"),
    Mood("Moods & Viewing Time"),
    Seasonal("Seasonal"),
    Franchise("Franchises & Universes"),
    Brands("Studios & Networks"),
    Decades("Decades"),
    Personal("For You"),
}

/** Rows that come from what the profile has done, not from a catalogue query. */
enum class PersonalKind { ContinueWatching, MyList, BecauseYouWatched, FavouriteGenres, WatchlistGems }

/** A row that is a ranking with a source that must be named. */
enum class RankingKind { NetflixGlobalFilmsEnglish, NetflixGlobalTvEnglish, NetflixGlobalFilmsOther, NetflixGlobalTvOther, PopularMovies, PopularShows }

/**
 * One row: a TMDB discover query per medium (the service's provider filter and region are added by the engine), and/or a
 * hand-picked list that is checked against the catalogue before anything is shown.
 */
data class HubRowDef(
    val id: String,
    val title: String,
    val family: HubFamily,
    /** Discover parameters for films; null when the row has no films. */
    val movie: Map<String, String>? = null,
    /** Discover parameters for series; null when the row has no series. */
    val tv: Map<String, String>? = null,
    /** Hand-picked titles as "movie:<id>" / "tv:<id>", shown first in this order when the service carries them. */
    val curated: List<String> = emptyList(),
    /** Only the hand-picked titles; no discover fill. */
    val curatedOnly: Boolean = false,
    val layout: HubLayout = HubLayout.Poster,
    val personal: PersonalKind? = null,
    val ranking: RankingKind? = null,
    /** Months (1–12) the row is offered in; null for all year. */
    val months: Set<Int>? = null,
    val minItems: Int = 6,
    /** A small label drawn on every card of the row, as the service does ("ONLY ON PEACOCK"). */
    val badge: String? = null,
    val subtitle: String? = null,
    /** Shown on the categories directory as a large tile with artwork. */
    val majorCategory: Boolean = false,
) {
    /** "collection:<id>" refs are TMDB film collections, so they count as films. */
    val hasMovies: Boolean get() = movie != null || curated.any { it.startsWith("movie:") || it.startsWith("collection:") }
    val hasShows: Boolean get() = tv != null || curated.any { it.startsWith("tv:") }

    fun isInSeason(month: Int): Boolean = months == null || month in months
}

data class StreamingProvider(
    val id: StreamingProviderId,
    val name: String,
    /** The provider names TMDB uses for the subscription and ad tiers. Ids are looked up by these names, live. */
    val tmdbProviderNames: List<String>,
    /** The ids to use if the live lookup fails (verified 2026-12-05). */
    val fallbackProviderIds: Map<String, List<Int>>,
    /** The catalogue region when the profile has not chosen one; the service must exist there. */
    val defaultRegion: String,
    val theme: HubTheme,
    val header: HubHeaderStyle,
    val hero: HubHeroStyle,
    val shortcuts: List<HubShortcut>,
    val brands: List<HubBrand> = emptyList(),
    /** The service's own network (series it commissioned), for Originals. */
    val originalNetworks: List<Int> = emptyList(),
    /** The service's own studios (films it made), for Originals. */
    val originalCompanies: List<Int> = emptyList(),
    /** What the service calls its originals ("Netflix Original", "Apple Original"). */
    val originalLabel: String,
    /** The label under a hero title, as the service words it ("Included with Prime"). */
    val availabilityLabel: String,
    /** The word for the main button ("Play", "Watch Now"). */
    val playLabel: String = "Play",
    val myListLabel: String = "My List",
    /** Row title style: Apple TV and HBO Max use heavier, larger headings. */
    val boldRowTitles: Boolean = false,
    val rowChevrons: Boolean = false,
    val posterCornerDp: Int = 4,
)
