package com.nuvio.app.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute : NavKey {
    val title: String?
        get() = null

    val subtitle: String?
        get() = null

    /** Full-screen destinations such as the video player keep native navigation chrome hidden. */
    val hidesNavigationBar: Boolean
        get() = false

    /** Stable enough to apply Navigation 3 launchSingleTop semantics in SwiftUI. */
    val navigationIdentity: String
        get() = toString()

    /** Lets an explicitly cross-tab route select its native SwiftUI stack. */
    val preferredTabName: String?
        get() = null
}

@Serializable
sealed interface SettingsDestinationRoute : AppRoute {
    override val preferredTabName: String
        get() = "Settings"
}

@Serializable
data object TabsRoute : AppRoute

@Serializable
data class DetailRoute(
    val type: String,
    val id: String,
    override val title: String? = null,
    val initialSeasonNumber: Int? = null,
    val initialEpisodeNumber: Int? = null,
    /** Set when the title was opened inside a streaming hub: the page is then drawn in that service's style. */
    val providerKey: String? = null,
) : AppRoute

@Serializable
data class PersonDetailRoute(
    val personId: Int,
    val personName: String,
    val personPhoto: String? = null,
    val castAvatarTransitionKey: String? = null,
    val preferCrew: Boolean = false,
) : AppRoute {
    // The page shows the name itself; a navigation-bar title would repeat it above the profile.
    override val title: String
        get() = ""
}

@Serializable
data class EntityBrowseRoute(
    val entityKind: String,
    val entityId: Int,
    val entityName: String,
    val sourceType: String = "tv",
) : AppRoute {
    override val title: String
        get() = entityName
}

/** One Explore collection's page (see features/explore). The page draws its own title over the artwork. */
@Serializable
data class ExploreCollectionRoute(val collectionId: String) : AppRoute {
    override val title: String
        get() = ""
}

/** Every Explore collection, by family. */
@Serializable
data class ExploreBrowserRoute(val placeholder: String = "") : AppRoute {
    override val title: String
        get() = ""
}

/** A streaming service's hub (features/providerhub): its home, or one of its pages ("movies", "brand:pixar"). It draws its own header. */
@Serializable
data class ProviderHubRoute(val providerKey: String, val pageKey: String = "home") : AppRoute {
    override val title: String
        get() = ""
}

/** One hub row in full (See All). */
@Serializable
data class ProviderRowRoute(val providerKey: String, val rowId: String, val pageKey: String = "home") : AppRoute {
    override val title: String
        get() = ""
}

/** Every film or series on a service, with filters ([media] is "movie" or "tv"). */
@Serializable
data class ProviderBrowseRoute(val providerKey: String, val media: String = "movie") : AppRoute {
    override val title: String
        get() = ""
}

/** A service's categories directory. */
@Serializable
data class ProviderCategoriesRoute(val providerKey: String) : AppRoute {
    override val title: String
        get() = ""
}

/** A settings leaf promoted from the former in-screen page state machine. */
@Serializable
data class SettingsPageRoute(
    val pageName: String,
    override val title: String,
) : SettingsDestinationRoute

@Serializable
data class HomescreenSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class MetaScreenSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class ContinueWatchingSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class PartyRoute(
    val code: String = "",
    override val title: String = "",
) : SettingsDestinationRoute

@Serializable
data class DownloadsRoute(override val title: String = "") : AppRoute {
    override val preferredTabName: String
        get() = "Library"
}

@Serializable
data class SportsRoute(override val title: String = "") : AppRoute {
    // The Sports tab only exists in the other layouts; in Sports focus a game opens on the tab you are on.
    override val preferredTabName: String?
        get() = if (com.nuvio.app.features.experience.ExperienceRepository.mode.value == com.nuvio.app.features.experience.ExperienceMode.SportsFocus) null else "Sports"
}

@Serializable
data class SportsGameRoute(val eventId: String, override val title: String = "") : AppRoute {
    // The Sports tab only exists in the other layouts; in Sports focus a game opens on the tab you are on.
    override val preferredTabName: String?
        get() = if (com.nuvio.app.features.experience.ExperienceRepository.mode.value == com.nuvio.app.features.experience.ExperienceMode.SportsFocus) null else "Sports"
}

@Serializable
data class SportsLeagueRoute(val leagueId: String, override val title: String = "") : AppRoute {
    // The Sports tab only exists in the other layouts; in Sports focus a game opens on the tab you are on.
    override val preferredTabName: String?
        get() = if (com.nuvio.app.features.experience.ExperienceRepository.mode.value == com.nuvio.app.features.experience.ExperienceMode.SportsFocus) null else "Sports"
}

/** Browse and search sports podcasts. */
@Serializable
data class PodcastsRoute(override val title: String = "Sports Talk") : AppRoute

/** One podcast's page. Carries what the catalogue knows so the page can draw before its feed arrives. */
@Serializable
data class PodcastShowRoute(
    val feedUrl: String,
    override val title: String = "",
    val publisher: String = "",
    val imageUrl: String? = null,
    val sport: String? = null,
) : AppRoute

/** A news story opened in the app's own reader. Carries what the feed already knows so it opens at once. */
@Serializable
data class ArticleRoute(
    val url: String,
    val headline: String,
    val summary: String = "",
    val imageUrl: String? = null,
    val publisher: String = "",
    val author: String? = null,
    val publishedMs: Long = 0L,
    val leagueShort: String? = null,
    override val title: String = "",
) : AppRoute {
    override val hidesNavigationBar: Boolean
        get() = true
}

@Serializable
data class DownloadShowRoute(
    val showId: String,
    override val title: String,
) : AppRoute

@Serializable
data class AddonsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class PluginsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class AccountSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class SupportersContributorsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class LicensesAttributionsSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class WhatsNewSettingsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class ProfileEditRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class CollectionsRoute(override val title: String = "") : SettingsDestinationRoute

@Serializable
data class CollectionEditorRoute(
    val collectionId: String? = null,
    override val title: String = "",
) : AppRoute

@Serializable
data class CollectionEditorPageRoute(
    val collectionId: String? = null,
    val pageName: String,
    override val title: String,
) : AppRoute

@Serializable
data class FolderDetailRoute(
    val collectionId: String,
    val folderId: String,
    override val title: String = "",
) : AppRoute

@Serializable
data class StreamRoute(
    val launchId: Long,
    override val title: String = "",
) : AppRoute

@Serializable
data class CatalogRoute(
    val launchId: Long,
    override val title: String = "",
    override val subtitle: String? = null,
) : AppRoute

@Serializable
data class PlayerRoute(
    val launchId: Long,
    override val title: String = "",
) : AppRoute {
    override val hidesNavigationBar: Boolean
        get() = true
}
