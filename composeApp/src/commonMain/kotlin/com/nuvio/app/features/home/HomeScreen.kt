package com.nuvio.app.features.home

import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import com.nuvio.app.core.ui.nuvio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import com.nuvio.app.features.home.components.HomeComingToDigitalRow
import androidx.compose.foundation.layout.PaddingValues
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.core.ui.NuvioShelfSection
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.DynamicArtworkBackground
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberHeroStretchState
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.cloud.findPlaybackTargetForProgress
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SeriesPrimaryAction
import com.nuvio.app.features.details.seriesPrimaryAction
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.home.components.HomeTop10Row
import com.nuvio.app.features.explore.ExploreCollectionsRail
import com.nuvio.app.features.explore.ExploreSelection
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.recommendations.RecommendationEngine
import com.nuvio.app.features.recommendations.excluding
import com.nuvio.app.features.recommendations.forProfile
import com.nuvio.app.features.recommendations.RecommendationInputs
import com.nuvio.app.features.recommendations.installRecommendationEngine
import com.nuvio.app.features.recommendations.toEvidence
import com.nuvio.app.features.home.components.HomeContinueWatchingSection
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.HomeHeroReservedSpace
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.HomeSkeletonHero
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.HomeContinueWatchingSectionBottomPadding
import com.nuvio.app.features.home.components.ContinueWatchingLayout
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.letterboxd.LetterboxdRuntime
import com.nuvio.app.features.watched.HomeWatchedFilter
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedTmdbIndex
import com.nuvio.app.features.watched.withoutWatched
import com.nuvio.app.features.recommendations.letterboxdRatings
import androidx.compose.runtime.rememberCoroutineScope
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.WatchedUiState
import com.nuvio.app.features.watched.episodePlaybackId
import com.nuvio.app.features.watched.resolveWatchedBadgesBulk
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watchprogress.CachedInProgressItem
import com.nuvio.app.features.watchprogress.CachedNextUpItem
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesUiState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingSortMode
import com.nuvio.app.features.watchprogress.isMalformedNextUpSeedContentId
import com.nuvio.app.features.watchprogress.isSeriesTypeForContinueWatching
import com.nuvio.app.features.watchprogress.nextUpDismissKey
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import com.nuvio.app.features.watchprogress.resolvedProgressKey
import com.nuvio.app.features.watchprogress.shouldTreatAsInProgressForContinueWatching
import com.nuvio.app.features.watchprogress.shouldUseAsCompletedSeedForContinueWatching
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressSourceCoordinator
import com.nuvio.app.features.watchprogress.buildContinueWatchingEpisodeSubtitle
import com.nuvio.app.features.watchprogress.continueWatchingEntries
import com.nuvio.app.features.watchprogress.toContinueWatchingItem
import com.nuvio.app.features.watchprogress.toUpNextContinueWatchingItem
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watching.domain.isReleasedBy
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.home.components.HomeCollectionRowSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import com.nuvio.app.features.home.components.continueWatchingHeroViewportReserveHeight
import com.nuvio.app.features.home.components.homeSectionHorizontalPaddingForWidth
import com.nuvio.app.features.home.components.rememberContinueWatchingLayout
import kotlinx.coroutines.CancellationException
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    animateCollectionGifs: Boolean = true,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
    onCatalogClick: ((HomeCatalogSection) -> Unit)? = null,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onHeroPlayClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    onContinueWatchingClick: ((ContinueWatchingItem) -> Unit)? = null,
    onContinueWatchingLongPress: ((ContinueWatchingItem) -> Unit)? = null,
    onExploreCollectionClick: ((String) -> Unit)? = null,
    onExploreBrowseClick: (() -> Unit)? = null,
    onStreamingServiceClick: ((String) -> Unit)? = null,
    continueWatchingDisintegrationRequest: DisintegrationRequest<String>? = null,
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)? = null,
    onFirstCatalogRendered: (() -> Unit)? = null,
) {
    LaunchedEffect(Unit) {
        HomeEngineTiming.screenShown()
        AddonRepository.initialize()
        CollectionRepository.initialize()
        ContinueWatchingPreferencesRepository.ensureLoaded()
        WatchedRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        HomeTrendingRepository.ensureLoaded()
        val authState = AuthRepository.state.value
        if (authState !is AuthState.Authenticated || authState.isAnonymous) {
            WatchProgressSourceCoordinator.ensureStarted()
        }
    }

    val addonsUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val homeUiState by HomeRepository.uiState.collectAsStateWithLifecycle()
    // Home drawn in a streaming service's style (Settings > Home > Style); null is BannerTV's own look.
    val homeStyle = com.nuvio.app.features.providerhub.rememberHomeStyle()
    val trending by HomeTrendingRepository.state.collectAsStateWithLifecycle()
    val homeHeroState = rememberHomeHeroState(homeUiState.heroItems)
    // Family rules: no autoplaying trailer previews for a profile that has them (or trailers) switched off.
    val familyAutoplayPreviews = com.nuvio.app.features.family.rememberFamilyFeature(com.nuvio.app.features.family.Feature.AutoplayPreviews)
    val familyTrailers = com.nuvio.app.features.family.rememberFamilyFeature(com.nuvio.app.features.family.Feature.Trailers)
    val familyHeroPreviews = familyAutoplayPreviews && familyTrailers
    val homeSettingsUiState by remember {
        HomeCatalogSettingsRepository.snapshot()
        HomeCatalogSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val homeListState = rememberLazyListState()
    val continueWatchingListState = rememberLazyListState()
    val upcomingListState = rememberLazyListState()
    ScreenActivityEffect(homeListState, continueWatchingListState, upcomingListState) { active ->
        if (!active) {
            homeListState.stopScroll(MutatePriority.PreventUserInput)
            continueWatchingListState.stopScroll(MutatePriority.PreventUserInput)
            upcomingListState.stopScroll(MutatePriority.PreventUserInput)
        }
    }
    val collections by CollectionRepository.collections.collectAsStateWithLifecycle()
    val continueWatchingPreferences by ContinueWatchingPreferencesRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val rawRecommendations by RecommendationEngine.state.collectAsStateWithLifecycle()
    // Titles this profile marked Not Interested leave every recommendation list the moment they are marked, and the marks that apply
    // are the shown state's own profile's, never whichever profile happens to be active while a switch is settling.
    val feedbackVersion by com.nuvio.app.features.recommendations.PreferenceFeedbackRepository.version.collectAsStateWithLifecycle()
    val activeProfileForRecs = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile?.profileIndex ?: 1
    val recommendations = remember(rawRecommendations, feedbackVersion, activeProfileForRecs) {
        // While a switch settles the engine may still hold the previous profile's result: for this profile that is nothing.
        val shown = rawRecommendations.forProfile(activeProfileForRecs)
        val owner = shown.profileId ?: activeProfileForRecs
        shown.excluding(com.nuvio.app.features.recommendations.PreferenceFeedbackRepository.suppressedKeys(owner))
    }
    val fullyWatchedForBecause by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    // Discovery rows leave out what the member has watched (Settings > Layout > Homescreen). The engine's TMDB keys cover
    // titles whose history entry is stored under a TMDB id rather than the IMDb id the row uses.
    val hideWatchedRows by HomeWatchedFilter.hideWatched.collectAsStateWithLifecycle()
    val rowWatchedKeys = remember(watchedUiState.watchedKeys, recommendations.watchedTmdbKeys) { watchedUiState.watchedKeys + recommendations.watchedTmdbKeys }
    val rowFinishedSeries = remember(fullyWatchedForBecause, recommendations.completedSeriesTmdbKeys) { fullyWatchedForBecause + recommendations.completedSeriesTmdbKeys }
    // Titles the profile hid with "Not interested", and what a row may take in: extra pages obey the same rules as the first.
    val rowOwner = rawRecommendations.profileId ?: ProfileRepository.activeProfileId
    val hiddenTitleIds = remember(feedbackVersion, rowOwner) {
        com.nuvio.app.features.recommendations.PreferenceFeedbackRepository.suppressedKeys(rowOwner).map { it.substringAfter(':') }.toSet()
    }
    val rowEligible: (MetaPreview) -> Boolean = remember(hideWatchedRows, rowWatchedKeys, rowFinishedSeries) {
        { preview -> listOf(preview).withoutWatched(hideWatchedRows, rowWatchedKeys, rowFinishedSeries).isNotEmpty() }
    }
    // Adaptive row order (off by default): the rows under the anchors, ranked by how well they suit this profile's taste.
    val adaptiveOrderEnabled by AdaptiveHomeSettings.enabled.collectAsStateWithLifecycle()
    val adaptiveMemory = remember { AdaptiveOrderMemory() }
    val rowTaste = recommendations.taste
    fun rowRelevance(items: List<MetaPreview>): Double {
        if (rowTaste.isEmpty || items.isEmpty()) return 0.0
        return items.take(12).map { rowTaste.genreMatch(com.nuvio.app.features.recommendations.RecommendationInsights.genreIds(it.genres)) }.average()
    }
    // Microgenres this profile's taste leans towards (two at most), each a real list; none for a profile with no taste yet.
    val homeMonth = remember { com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate().drop(5).take(2).toIntOrNull() ?: 1 }
    val microShelves by androidx.compose.runtime.produceState<List<com.nuvio.app.features.discovery.MicrogenreShelf>>(
        emptyList(), activeProfileForRecs, rowTaste.genres.keys,
    ) {
        value = if (rowTaste.isEmpty) {
            emptyList()
        } else {
            com.nuvio.app.features.discovery.MicrogenreRepository.visible(rowTaste.genres, homeMonth, limit = 2, onlyWithTaste = true)
        }
    }
    // Endless rows: scrolling to a TMDB row's end loads more, and a row that hiding watched titles left short is refilled.
    val endlessScope = rememberCoroutineScope()
    val endless = remember { EndlessRows(endlessScope) }
    fun shownOnHome(): Set<String> = buildSet {
        trending.top10.forEach { add(it.id) }
        trending.rows.forEach { row -> endless.items(row.key, row.items).forEach { add(it.id) } }
        recommendations.items.forEach { add(it.id) }
        recommendations.rows.forEach { r -> r.items.forEach { add(it.id) } }
    }
    LaunchedEffect(trending.rows, rowWatchedKeys, rowFinishedSeries, hideWatchedRows) {
        if (!hideWatchedRows) return@LaunchedEffect
        for (row in trending.rows) {
            var rounds = 0
            while (rounds++ < HOME_REFILL_ROUNDS) {
                val visible = endless.items(row.key, row.items).withoutWatched(true, rowWatchedKeys, rowFinishedSeries)
                if (visible.size >= HOME_REFILL_TARGET || endless.isExhausted(row.key)) break
                if (!endless.loadOnce(row.key, row.items, shownOnHome(), hiddenTitleIds, rowEligible)) break
            }
        }
    }
    val libraryUiState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val watchProgressUiState by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val effectiveWatchProgressSource = watchProgressUiState.source
    val cloudLibraryUiState by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val trackingSettingsUiState by remember {
        TrackingSettingsRepository.ensureLoaded()
        TrackingSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    var observedOfflineState by remember { mutableStateOf(false) }

    ScreenActivityEffect(scrollToTopRequests) { active ->
        if (!active) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            homeListState.animateScrollToItem(0)
        }
    }

    ScreenActivityEffect(networkStatusUiState.condition) { active ->
        if (!active) return@ScreenActivityEffect
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (observedOfflineState) {
                    observedOfflineState = false
                    HomeRepository.refresh(addonsUiState.addons.enabledAddons(), force = true)
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    val progressProviderOwnsCompletedHistory = remember(effectiveWatchProgressSource) {
        WatchProgressRepository.activeProviderOwnsCompletedHistoryProjection()
    }
    val continueWatchingCutoffEpochMs = remember(
        effectiveWatchProgressSource,
        trackingSettingsUiState.continueWatchingDaysCap,
    ) {
        WatchProgressRepository.activeProviderContinueWatchingCutoffEpochMs(
            daysCap = trackingSettingsUiState.continueWatchingDaysCap,
            nowEpochMs = WatchProgressClock.nowEpochMs(),
        )
    }

    val nextUpWatchedItems = remember(watchedUiState.items, progressProviderOwnsCompletedHistory) {
        if (progressProviderOwnsCompletedHistory) emptyList() else watchedUiState.items
    }

    val effectiveWatchProgressEntries = remember(
        watchProgressUiState.entries,
        watchProgressUiState.hiddenContentIds,
        continueWatchingCutoffEpochMs,
    ) {
        val visibleProviderEntries = watchProgressUiState.entries.filterNot { entry ->
            entry.parentMetaId in watchProgressUiState.hiddenContentIds ||
                WatchProgressRepository.isDroppedShow(entry.parentMetaId)
        }
        filterEntriesForContinueWatchingWindow(
            entries = visibleProviderEntries,
            cutoffEpochMs = continueWatchingCutoffEpochMs,
        )
    }

    val nextUpProgressSeedEntries = remember(watchProgressUiState.entries) {
        val nowEpochMs = WatchProgressClock.nowEpochMs()
        watchProgressUiState.entries.filter { entry ->
            WatchProgressRepository.shouldUseAsNextUpSeed(entry, nowEpochMs)
        }
    }

    val allNextUpSeedCandidates = remember(
        nextUpProgressSeedEntries,
        watchProgressUiState.hiddenContentIds,
        nextUpWatchedItems,
        progressProviderOwnsCompletedHistory,
        continueWatchingPreferences.upNextFromFurthestEpisode,
    ) {
        buildHomeNextUpSeedCandidates(
            progressEntries = nextUpProgressSeedEntries,
            watchedItems = nextUpWatchedItems,
            providerOwnsCompletedHistory = progressProviderOwnsCompletedHistory,
            preferFurthestEpisode = continueWatchingPreferences.upNextFromFurthestEpisode,
            nowEpochMs = WatchProgressClock.nowEpochMs(),
            shouldUseProgressSeed = WatchProgressRepository::shouldUseAsNextUpSeed,
            isContentHidden = { contentId ->
                contentId in watchProgressUiState.hiddenContentIds ||
                    WatchProgressRepository.isDroppedShow(contentId)
            },
            canonicalSeedContentId = WatchProgressRepository::nextUpSeedContentId,
        )
    }

    val recentNextUpSeedCandidates = remember(
        allNextUpSeedCandidates,
        continueWatchingCutoffEpochMs,
    ) {
        filterHomeNextUpCandidatesForContinueWatchingWindow(
            candidates = allNextUpSeedCandidates,
            cutoffEpochMs = continueWatchingCutoffEpochMs,
        )
    }

    val activeNextUpSeedContentIds = remember(allNextUpSeedCandidates) {
        allNextUpSeedCandidates.mapTo(mutableSetOf()) { candidate -> candidate.content.id }
    }

    val currentNextUpSeedByContentId = remember(allNextUpSeedCandidates) {
        allNextUpSeedCandidates.associate { candidate ->
            candidate.content.id to (candidate.seasonNumber to candidate.episodeNumber)
        }.toMap()
    }

    val visibleContinueWatchingEntries = remember(effectiveWatchProgressEntries) {
        effectiveWatchProgressEntries.continueWatchingEntries(limit = HomeContinueWatchingMaxRecentProgressItems)
    }

    val watchProgressSeedKey = remember(watchProgressUiState.entries) {
        watchProgressUiState.entries.map { entry ->
            Triple(entry.parentMetaId, entry.seasonNumber, entry.episodeNumber)
        }
    }

    ScreenActivityEffect(visibleContinueWatchingEntries) { active ->
        if (!active) return@ScreenActivityEffect
        if (visibleContinueWatchingEntries.any(WatchProgressEntry::isCloudLibraryProgressEntry)) {
            CloudLibraryRepository.ensureLoaded()
        }
    }

    val latestCompletedAtBySeries = remember(allNextUpSeedCandidates) {
        allNextUpSeedCandidates
            .groupBy { candidate -> candidate.content.id }
            .mapValues { (_, candidates) -> candidates.maxOfOrNull { candidate -> candidate.markedAtEpochMs } ?: Long.MIN_VALUE }
    }

    val nextUpSuppressedSeriesIds = remember(visibleContinueWatchingEntries, latestCompletedAtBySeries) {
        visibleContinueWatchingEntries
            .asSequence()
            .filter { entry -> entry.parentMetaType.isSeriesTypeForContinueWatching() }
            .filter { entry ->
                shouldTreatAsActiveInProgressForNextUpSuppression(
                    progress = entry,
                    latestCompletedAt = latestCompletedAtBySeries[entry.parentMetaId],
                )
            }
            .map { entry -> entry.parentMetaId }
            .filter(String::isNotBlank)
            .toSet()
    }

    val completedSeriesCandidates = remember(recentNextUpSeedCandidates, nextUpSuppressedSeriesIds) {
        recentNextUpSeedCandidates.filter { candidate ->
            candidate.content.id !in nextUpSuppressedSeriesIds
        }
    }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val activeProfileId = profileState.activeProfile?.profileIndex ?: 1
    // Recommended For You and the personal rows, rebuilt in the background when this profile's history changes.
    // Every watched film is known by TMDB id (the engine looks up only a sample of titles itself), and the member's Letterboxd
    // ratings tell it which films they loved and which they disliked.
    val tmdbIndexVersion by WatchedTmdbIndex.version.collectAsStateWithLifecycle()
    val letterboxdViewings by LetterboxdRuntime.manager.engine.viewings.collectAsStateWithLifecycle()
    LaunchedEffect(watchedUiState.items.size) { WatchedTmdbIndex.resolveMissing(watchedUiState.items) }
    // Reminders: record the stages whose day has passed, check a film whose date has come for a confirmed listing, and set up the
    // notifications this profile's reminders still need.
    LaunchedEffect(activeProfileId) {
        com.nuvio.app.features.reminders.ReleaseReminderCenter.onAppOpened(activeProfileId, com.nuvio.app.features.watchprogress.WatchProgressClock.nowEpochMs())
    }
    // A finished viewing, a rating or a "not interested" mark moves this counter; ratings and history are keyed by their content,
    // not by how many there are, so changing a rating without adding an entry still rebuilds the recommendations (the engine's own
    // signature then decides whether anything really differs).
    val tasteChanges by com.nuvio.app.features.recommendations.RecommendationSignals.tasteChanges.collectAsStateWithLifecycle()
    LaunchedEffect(activeProfileId, watchedUiState.items, fullyWatchedForBecause, watchProgressUiState.entries, libraryUiState.items, tmdbIndexVersion, letterboxdViewings, tasteChanges) {
        installRecommendationEngine()
        RecommendationEngine.refresh(
            RecommendationInputs(
                profileId = activeProfileId,
                watched = watchedUiState.items.map { it.toEvidence() },
                fullyWatchedSeriesKeys = fullyWatchedForBecause,
                progress = watchProgressUiState.entries.map { it.toEvidence() },
                saved = libraryUiState.items.map { it.toEvidence() },
                ratings = com.nuvio.app.features.recommendations.consolidatedRatings(letterboxdViewings, activeProfileId),
                extraWatchedMovieTmdb = WatchedTmdbIndex.tmdbIdsOf(watchedUiState.items),
                feedback = com.nuvio.app.features.recommendations.PreferenceFeedbackRepository.reactionFingerprintInput(activeProfileId),
            ),
        )
    }
    // The week's collection selection; it changes only with the week or the profile's top genres.
    val topGenres = recommendations.taste.genres.entries.sortedByDescending { it.value }.take(3).map { it.key }
    val exploreRail = remember(activeProfileId, topGenres) { ExploreSelection.forHomeToday(recommendations.taste, com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate()) }
    val cwCacheGeneration by ContinueWatchingEnrichmentCache.generation.collectAsStateWithLifecycle()
    var hasUserScrolledContinueWatching by remember(activeProfileId) { mutableStateOf(false) }
    var hasUserScrolledUpcoming by remember(activeProfileId) { mutableStateOf(false) }

    LaunchedEffect(activeProfileId, continueWatchingListState) {
        snapshotFlow { continueWatchingListState.isScrollInProgress }.collect { isScrolling ->
            if (isScrolling) hasUserScrolledContinueWatching = true
        }
    }

    LaunchedEffect(activeProfileId, upcomingListState) {
        snapshotFlow { upcomingListState.isScrollInProgress }.collect { isScrolling ->
            if (isScrolling) hasUserScrolledUpcoming = true
        }
    }

    var nextUpItemsBySeries by remember(activeProfileId, effectiveWatchProgressSource) {
        mutableStateOf<Map<String, Pair<Long, ContinueWatchingItem>>>(emptyMap())
    }
    var processedNextUpContentIds by remember(activeProfileId, effectiveWatchProgressSource) {
        mutableStateOf<Set<String>>(emptySet())
    }

    LaunchedEffect(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration) {
        nextUpItemsBySeries = emptyMap()
        processedNextUpContentIds = emptySet()
    }

    var cachedSnapshots by remember(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration) {
        mutableStateOf(
            ContinueWatchingEnrichmentCache.getSnapshots(
                profileId = activeProfileId,
                source = effectiveWatchProgressSource,
            ),
        )
    }
    var cachedProjectionGeneration by remember(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration) {
        mutableStateOf(0)
    }
    ScreenActivityEffect(activeProfileId, effectiveWatchProgressSource, cwCacheGeneration) { active ->
        if (!active) return@ScreenActivityEffect
        cachedSnapshots = ContinueWatchingEnrichmentCache.getSnapshots(
            profileId = activeProfileId,
            source = effectiveWatchProgressSource,
        )
        cachedProjectionGeneration += 1
    }
    val cachedNextUpReleases = remember(cachedSnapshots.first) {
        cachedSnapshots.first.map(::CachedNextUpRelease)
    }
    val shouldValidateMissingNextUpSeeds = remember(
        watchProgressUiState.hasLoadedRemoteProgress,
        watchedUiState.isLoaded,
        watchedUiState.hasLoadedRemoteItems,
        progressProviderOwnsCompletedHistory,
    ) {
        isHomeNextUpSeedSourceLoaded(
            providerOwnsCompletedHistory = progressProviderOwnsCompletedHistory,
            hasLoadedRemoteProgress = watchProgressUiState.hasLoadedRemoteProgress,
            hasLoadedWatchedItems = watchedUiState.isLoaded,
            hasLoadedRemoteWatchedItems = watchedUiState.hasLoadedRemoteItems,
        )
    }
    val cachedNextUpItems = remember(
        cachedNextUpReleases,
        cachedProjectionGeneration,
        continueWatchingPreferences.dismissedNextUpKeys,
        activeNextUpSeedContentIds,
        currentNextUpSeedByContentId,
        progressProviderOwnsCompletedHistory,
        watchProgressUiState.hasLoadedRemoteProgress,
        shouldValidateMissingNextUpSeeds,
        processedNextUpContentIds,
        nextUpItemsBySeries,
        continueWatchingPreferences.showUnairedNextUp,
        watchedUiState.isLoaded,
        watchProgressUiState.hiddenContentIds,
    ) {
        val nowEpochMs = WatchProgressClock.nowEpochMs()
        cachedNextUpReleases.mapNotNull { cachedRelease ->
            val cached = cachedRelease.item
            if (
                shouldValidateMissingNextUpSeeds &&
                cached.contentId !in activeNextUpSeedContentIds
            ) {
                return@mapNotNull null
            }
            val currentSeed = currentNextUpSeedByContentId[cached.contentId]
            if (currentSeed != null) {
                val (currentSeason, currentEpisode) = currentSeed
                if (
                    hasHomeNextUpSeedChangedFromCache(
                        currentSeason = currentSeason,
                        currentEpisode = currentEpisode,
                        cachedSeason = cached.seedSeason,
                        cachedEpisode = cached.seedEpisode,
                    )
                ) {
                    return@mapNotNull null
                }
            }
            if (
                progressProviderOwnsCompletedHistory &&
                watchProgressUiState.hasLoadedRemoteProgress &&
                cached.contentId in processedNextUpContentIds &&
                cached.contentId !in nextUpItemsBySeries.keys
            ) {
                return@mapNotNull null
            }
            if (nextUpDismissKey(cached.contentId, cached.seedSeason, cached.seedEpisode) in continueWatchingPreferences.dismissedNextUpKeys) {
                return@mapNotNull null
            }
            val releaseEpochMs = cachedRelease.epochMs()
            if (
                !cachedNextUpHasAired(cached, nowEpochMs, releaseEpochMs) &&
                !continueWatchingPreferences.showUnairedNextUp
            ) {
                return@mapNotNull null
            }
            if (
                cached.contentId in watchProgressUiState.hiddenContentIds ||
                WatchProgressRepository.isDroppedShow(cached.contentId)
            ) {
                return@mapNotNull null
            }
            val item = cached.toContinueWatchingItem(releaseEpochMs, nowEpochMs)
            val sortTimestamp = if (item.isReleaseAlert) {
                releaseEpochMs ?: cached.lastWatched
            } else {
                cached.lastWatched
            }
            cached.contentId to (sortTimestamp to item)
        }.toMap()
    }
    val cachedInProgressItems = remember(
        cachedSnapshots.second,
        effectiveWatchProgressSource,
        watchProgressUiState.hiddenContentIds,
    ) {
        cachedSnapshots.second.mapNotNull { cached ->
            if (
                cached.contentId in watchProgressUiState.hiddenContentIds ||
                WatchProgressRepository.isDroppedShow(cached.contentId)
            ) {
                return@mapNotNull null
            }
            cached.resolvedProgressKey() to cached.toContinueWatchingItem()
        }.toMap()
    }

    val effectivNextUpItems = remember(
        nextUpItemsBySeries,
        cachedNextUpItems,
        continueWatchingPreferences.dismissedNextUpKeys,
        activeNextUpSeedContentIds,
        currentNextUpSeedByContentId,
        shouldValidateMissingNextUpSeeds,
        processedNextUpContentIds,
    ) {
        val liveNextUpItems = filterNextUpItemsByCurrentSeeds(
            nextUpItemsBySeries = nextUpItemsBySeries,
            activeSeedContentIds = activeNextUpSeedContentIds,
            currentSeedByContentId = currentNextUpSeedByContentId,
            shouldDropItemsWithoutActiveSeed = shouldValidateMissingNextUpSeeds,
        ).filterValues { (_, item) ->
            nextUpDismissKey(
                item.parentMetaId,
                item.nextUpSeedSeasonNumber,
                item.nextUpSeedEpisodeNumber,
            ) !in continueWatchingPreferences.dismissedNextUpKeys
        }
        dropNextUpItemsClaimedByOtherSeries(
            nextUpItemsBySeries = mergeHomeNextUpItemsWithCache(
                resolvedItems = liveNextUpItems,
                cachedItems = cachedNextUpItems,
                conclusivelyProcessedContentIds = processedNextUpContentIds,
            ),
            canonicalSeedContentId = WatchProgressRepository::nextUpSeedContentId,
            seriesIdentityIds = { item ->
                if (effectiveWatchProgressSource != WatchProgressSource.SIMKL) {
                    emptyList()
                } else {
                    MetaDetailsRepository.peek(item.parentMetaType, item.parentMetaId)
                        ?.tvdbId
                        ?.let { tvdbId -> listOf("tvdb:$tvdbId") }
                        .orEmpty()
                }
            },
        )
    }

    val cwPosterPattern by com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
        repo.ensureLoaded()
        kotlinx.coroutines.flow.combine(repo.pattern, repo.enabledScreens) { pattern, screens ->
            if (com.nuvio.app.core.poster.CustomPosterScreen.CONTINUE_WATCHING in screens) pattern else ""
        }
    }.collectAsStateWithLifecycle(initialValue = com.nuvio.app.core.poster.CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.CONTINUE_WATCHING))

    val allContinueWatchingItems = remember(
        visibleContinueWatchingEntries,
        cachedInProgressItems,
        effectivNextUpItems,
        nextUpSuppressedSeriesIds,
        continueWatchingPreferences.sortMode,
        cloudLibraryUiState,
        cwPosterPattern,
    ) {
        buildHomeContinueWatchingItems(
            visibleEntries = visibleContinueWatchingEntries,
            cachedInProgressByProgressKey = cachedInProgressItems,
            nextUpItemsBySeries = effectivNextUpItems,
            nextUpSuppressedSeriesIds = nextUpSuppressedSeriesIds,
            sortMode = continueWatchingPreferences.sortMode,
            todayIsoDate = CurrentDateProvider.todayIsoDate(),
            cloudLibraryUiState = cloudLibraryUiState,
        ).let { items ->
            items.withCustomPosterUrls(cwPosterPattern)
        }
    }
    val shuffleCandidates = remember(completedSeriesCandidates, continueWatchingPreferences.dismissedNextUpKeys) {
        completedSeriesCandidates.filter { candidate ->
            nextUpDismissKey(candidate.content.id, candidate.seasonNumber, candidate.episodeNumber) !in
                continueWatchingPreferences.dismissedNextUpKeys
        }
    }
    val rawShuffledContinueWatchingItems = rememberShuffleHomeItems(
        activeProfileId, allContinueWatchingItems, shuffleCandidates,
        watchProgressUiState.entries, watchedUiState.watchedKeys, visibleContinueWatchingEntries,
    )
    val shuffledContinueWatchingItems = remember(rawShuffledContinueWatchingItems, cwPosterPattern) {
        rawShuffledContinueWatchingItems.withCustomPosterUrls(cwPosterPattern)
    }
    val (continueWatchingItems, upcomingItems) = remember(
        shuffledContinueWatchingItems,
        continueWatchingPreferences.sortMode,
    ) {
        splitUpcomingItems(
            items = shuffledContinueWatchingItems,
            mode = continueWatchingPreferences.sortMode,
        )
    }
    val hasContinueWatchingRows = continueWatchingItems.isNotEmpty() || upcomingItems.isNotEmpty()

    // The intelligent Home engine (Settings > Homescreen > Smart Home). It plans and fills the rows below Explore Collections;
    // the hero, Continue Watching, Top 10, Recommended For You and Explore Collections stay the app's own. Until it has a page
    // for this profile, and with it switched off, Home keeps the previous rows.
    val smartHomeEnabled by HomeEngineHost.enabled.collectAsStateWithLifecycle()
    val engineState by HomeEngineHost.engine.state.collectAsStateWithLifecycle()
    val engineAnchors = buildSet {
        if (hasContinueWatchingRows) add(com.nuvio.app.features.homeengine.HomeAnchor.ContinueWatching)
        if (trending.top10.size >= 3 || !trending.loadedOnce) add(com.nuvio.app.features.homeengine.HomeAnchor.Top10)
        if (recommendations.items.size >= 6) add(com.nuvio.app.features.homeengine.HomeAnchor.RecommendedForYou)
        if (exploreRail.isNotEmpty()) add(com.nuvio.app.features.homeengine.HomeAnchor.ExploreCollections)
        add(com.nuvio.app.features.homeengine.HomeAnchor.NewOnDigital)
    }
    // Checked every minute: a new part of the day (or a row named for a time starting or ending) rebuilds the page while Home is
    // open, so a page from last night never carries "Late Night Laughs" into the morning.
    val engineMoment by androidx.compose.runtime.produceState(HomeEngineHost.momentKey(DigitalAvailability.region())) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            value = HomeEngineHost.momentKey(DigitalAvailability.region())
        }
    }
    LaunchedEffect(smartHomeEnabled, activeProfileForRecs, recommendations.homeSignals?.builtAtMs, engineAnchors, engineMoment) {
        if (!smartHomeEnabled) return@LaunchedEffect
        val anchorIds = buildSet {
            // The hero's titles count as shown, so the first engine row does not open with the title just featured above it.
            homeUiState.heroItems.forEach { add(it.id) }
            trending.top10.forEach { add(it.id) }
            recommendations.items.forEach { add(it.id) }
            continueWatchingItems.forEach { add(it.parentMetaId) }
        }
        HomeEngineHost.update(activeProfileForRecs, recommendations, engineAnchors, anchorIds, DigitalAvailability.region())
    }
    val engineActive = smartHomeEnabled && engineState.ready && engineState.profileId == activeProfileForRecs && engineState.rows.isNotEmpty()
    if (engineActive) HomeEngineTiming.engineRows(engineState.rows.size, engineState.fromSnapshot, engineState.diagnostics?.totalMs)

    ScreenActivityEffect(activeProfileId, continueWatchingItems.isNotEmpty(), hasUserScrolledContinueWatching) { active ->
        if (!active) return@ScreenActivityEffect
        if (!hasUserScrolledContinueWatching && continueWatchingItems.isNotEmpty()) {
            snapshotFlow {
                continueWatchingListState.firstVisibleItemIndex to
                    continueWatchingListState.firstVisibleItemScrollOffset
            }.collect { (index, offset) ->
                if (
                    !hasUserScrolledContinueWatching &&
                    !continueWatchingListState.isScrollInProgress &&
                    (index != 0 || offset != 0)
                ) {
                    continueWatchingListState.scrollToItem(0)
                }
            }
        }
    }
    ScreenActivityEffect(activeProfileId, upcomingItems.isNotEmpty(), hasUserScrolledUpcoming) { active ->
        if (!active) return@ScreenActivityEffect
        if (!hasUserScrolledUpcoming && upcomingItems.isNotEmpty()) {
            snapshotFlow {
                upcomingListState.firstVisibleItemIndex to
                    upcomingListState.firstVisibleItemScrollOffset
            }.collect { (index, offset) ->
                if (
                    !hasUserScrolledUpcoming &&
                    !upcomingListState.isScrollInProgress &&
                    (index != 0 || offset != 0)
                ) {
                    upcomingListState.scrollToItem(0)
                }
            }
        }
    }
    val enabledAddons = remember(addonsUiState.addons) {
        addonsUiState.addons.enabledAddons()
    }
    val availableManifests = remember(enabledAddons) {
        enabledAddons.mapNotNull { addon -> addon.manifest }
    }

    val metaProviderKey = remember(availableManifests) {
        availableManifests
            .filter { manifest -> manifest.resources.any { resource -> resource.name == "meta" } }
            .map { manifest -> manifest.transportUrl }
            .sorted()
    }
    val metaProviderReadinessKey = remember(enabledAddons) {
        enabledAddons
            .sortedBy { addon -> addon.manifestUrl }
            .joinToString(separator = "|") { addon ->
                "${addon.manifestUrl}:${addon.manifest != null}:${addon.isRefreshing}:${addon.errorMessage.orEmpty()}"
            }
    }
    var nextUpResolutionRetryAttempt by remember(
        activeProfileId,
        effectiveWatchProgressSource,
        completedSeriesCandidates,
        metaProviderKey,
        metaProviderReadinessKey,
        networkStatusUiState.condition,
        continueWatchingPreferences.showUnairedNextUp,
        continueWatchingPreferences.upNextFromFurthestEpisode,
        continueWatchingPreferences.dismissedNextUpKeys,
        cwCacheGeneration,
    ) {
        mutableStateOf(0)
    }

    ScreenActivityEffect(activeProfileId, collections) { active ->
        if (!active) return@ScreenActivityEffect
        HomeCatalogSettingsRepository.syncCollections(collections)
    }

    val preparedProjectionGeneration = cachedProjectionGeneration
    ScreenActivityEffect(
        preparedProjectionGeneration,
        completedSeriesCandidates,
        metaProviderKey,
        metaProviderReadinessKey,
        networkStatusUiState.condition,
        nextUpResolutionRetryAttempt,
        continueWatchingPreferences.showUnairedNextUp,
        continueWatchingPreferences.upNextFromFurthestEpisode,
        continueWatchingPreferences.dismissedNextUpKeys,
        watchProgressSeedKey,
        visibleContinueWatchingEntries,
        nextUpWatchedItems,
        watchedUiState.isLoaded,
        watchedUiState.hasLoadedRemoteItems,
        watchProgressUiState.hasLoadedRemoteProgress,
        activeProfileId,
        effectiveWatchProgressSource,
        cwCacheGeneration,
    ) { active ->
        if (!active || preparedProjectionGeneration != cachedProjectionGeneration) return@ScreenActivityEffect
        if (
            !isHomeNextUpSeedSourceLoaded(
                providerOwnsCompletedHistory = progressProviderOwnsCompletedHistory,
                hasLoadedRemoteProgress = watchProgressUiState.hasLoadedRemoteProgress,
                hasLoadedWatchedItems = watchedUiState.isLoaded,
                hasLoadedRemoteWatchedItems = watchedUiState.hasLoadedRemoteItems,
            )
        ) {
            return@ScreenActivityEffect
        }

        if (completedSeriesCandidates.isEmpty()) {
            nextUpItemsBySeries = emptyMap()
            processedNextUpContentIds = emptySet()
            saveContinueWatchingSnapshots(
                profileId = activeProfileId,
                source = effectiveWatchProgressSource,
                cacheGeneration = cwCacheGeneration,
                nextUpItemsBySeries = emptyMap(),
                visibleContinueWatchingEntries = visibleContinueWatchingEntries,
                todayIsoDate = CurrentDateProvider.todayIsoDate(),
                seedLastWatchedMap = emptyMap(),
            )
            return@ScreenActivityEffect
        }

        withContext(Dispatchers.Default) {
            val cachedResolvedNextUpItems = completedSeriesCandidates.mapNotNull { candidate ->
                val cached = cachedNextUpItems[candidate.content.id] ?: return@mapNotNull null
                val item = cached.second
                if (
                    item.nextUpSeedSeasonNumber != candidate.seasonNumber ||
                    item.nextUpSeedEpisodeNumber != candidate.episodeNumber
                ) {
                    return@mapNotNull null
                }
                if (!hasUsableHomeNextUpMetadata(item)) {
                    return@mapNotNull null
                }
                candidate.content.id to cached
            }.toMap()
            val candidatesToResolve = completedSeriesCandidates.filter { candidate ->
                candidate.content.id !in cachedResolvedNextUpItems
            }
            val resolutionPlan = planHomeNextUpResolutionCandidates(candidatesToResolve)
            val resolutionCandidates = resolutionPlan.initialCandidates
            val deferredResolutionCandidates = resolutionPlan.deferredCandidates
            val seedLastWatchedMap = completedSeriesCandidates.associate { it.content.id to it.markedAtEpochMs }
            if (candidatesToResolve.isEmpty()) {
                val cachedResults = mergeHomeNextUpItemsWithCache(
                    resolvedItems = cachedResolvedNextUpItems,
                    cachedItems = cachedNextUpItems,
                    conclusivelyProcessedContentIds = cachedResolvedNextUpItems.keys,
                )
                withContext(Dispatchers.Main) {
                    nextUpItemsBySeries = cachedResults
                    processedNextUpContentIds = cachedResolvedNextUpItems.keys
                }
                saveContinueWatchingSnapshots(
                    profileId = activeProfileId,
                    source = effectiveWatchProgressSource,
                    cacheGeneration = cwCacheGeneration,
                    nextUpItemsBySeries = cachedResults,
                    visibleContinueWatchingEntries = visibleContinueWatchingEntries,
                    todayIsoDate = CurrentDateProvider.todayIsoDate(),
                    seedLastWatchedMap = seedLastWatchedMap,
                )
                return@withContext
            }

            val todayIsoDate = CurrentDateProvider.todayIsoDate()
            val semaphore = Semaphore(NEXT_UP_RESOLUTION_CONCURRENCY)
            val freshResults = mutableMapOf<String, Pair<Long, ContinueWatchingItem>>()
            val processedFreshContentIds = mutableSetOf<String>()

            suspend fun resolveCandidatesStreaming(
                candidates: List<CompletedSeriesCandidate>,
            ) {
                if (candidates.isEmpty()) return

                val results = Channel<HomeNextUpCandidateResolution>(Channel.UNLIMITED)
                candidates.forEach { completedEntry ->
                    launch {
                        val attempt = try {
                            semaphore.withPermit {
                                resolveHomeNextUpCandidate(
                                    completedEntry = completedEntry,
                                    watchProgressEntries = watchProgressUiState.entries,
                                    watchedItems = nextUpWatchedItems,
                                    cachedFallbackItem = cachedNextUpItems[completedEntry.content.id]?.second,
                                    todayIsoDate = todayIsoDate,
                                    preferFurthestEpisode = continueWatchingPreferences.upNextFromFurthestEpisode,
                                    showUnairedNextUp = continueWatchingPreferences.showUnairedNextUp,
                                    dismissedNextUpKeys = continueWatchingPreferences.dismissedNextUpKeys,
                                    providerOwnsCompletedHistory = progressProviderOwnsCompletedHistory,
                                )
                            }
                        } catch (error: Throwable) {
                            if (error is CancellationException) throw error
                            HomeNextUpResolutionAttempt.transientFailure()
                        }
                        results.send(
                            HomeNextUpCandidateResolution(
                                candidate = completedEntry,
                                attempt = attempt,
                            ),
                        )
                    }
                }

                repeat(candidates.size) {
                    val resolution = results.receive()
                    if (resolution.attempt.isConclusive) {
                        processedFreshContentIds += resolution.candidate.content.id
                    }

                    var changed = false
                    resolution.attempt.resolved?.let { (contentId, item) ->
                        if (cachedResolvedNextUpItems.size + freshResults.size < HomeContinueWatchingMaxRecentProgressItems) {
                            val previous = freshResults.put(contentId, item)
                            changed = previous != item
                        }
                    }

                    if (changed || resolution.attempt.isConclusive) {
                        val resolvedResults = cachedResolvedNextUpItems + freshResults
                        val conclusiveContentIds = cachedResolvedNextUpItems.keys + processedFreshContentIds
                        val progressiveResults = mergeHomeNextUpItemsWithCache(
                            resolvedItems = resolvedResults,
                            cachedItems = cachedNextUpItems,
                            conclusivelyProcessedContentIds = conclusiveContentIds,
                        )
                        withContext(Dispatchers.Main) {
                            nextUpItemsBySeries = progressiveResults
                            processedNextUpContentIds = conclusiveContentIds
                        }
                        saveContinueWatchingSnapshots(
                            profileId = activeProfileId,
                            source = effectiveWatchProgressSource,
                            cacheGeneration = cwCacheGeneration,
                            nextUpItemsBySeries = progressiveResults,
                            visibleContinueWatchingEntries = visibleContinueWatchingEntries,
                            todayIsoDate = todayIsoDate,
                            seedLastWatchedMap = seedLastWatchedMap,
                        )
                    }
                    yield()
                }
                results.close()
            }

            resolveCandidatesStreaming(candidates = resolutionCandidates)

            val resolvedResults = cachedResolvedNextUpItems + freshResults
            val conclusiveContentIds = cachedResolvedNextUpItems.keys + processedFreshContentIds
            val results = mergeHomeNextUpItemsWithCache(
                resolvedItems = resolvedResults,
                cachedItems = cachedNextUpItems,
                conclusivelyProcessedContentIds = conclusiveContentIds,
            )
            withContext(Dispatchers.Main) {
                nextUpItemsBySeries = results
                processedNextUpContentIds = conclusiveContentIds
            }

            saveContinueWatchingSnapshots(
                profileId = activeProfileId,
                source = effectiveWatchProgressSource,
                cacheGeneration = cwCacheGeneration,
                nextUpItemsBySeries = results,
                visibleContinueWatchingEntries = visibleContinueWatchingEntries,
                todayIsoDate = todayIsoDate,
                seedLastWatchedMap = seedLastWatchedMap,
            )

            if (deferredResolutionCandidates.isNotEmpty()) {
                resolveCandidatesStreaming(
                    candidates = deferredResolutionCandidates,
                )

                val deferredResolvedResults = cachedResolvedNextUpItems + freshResults
                val deferredConclusiveContentIds = cachedResolvedNextUpItems.keys + processedFreshContentIds
                val deferredResults = mergeHomeNextUpItemsWithCache(
                    resolvedItems = deferredResolvedResults,
                    cachedItems = cachedNextUpItems,
                    conclusivelyProcessedContentIds = deferredConclusiveContentIds,
                )
                withContext(Dispatchers.Main) {
                    nextUpItemsBySeries = deferredResults
                    processedNextUpContentIds = deferredConclusiveContentIds
                }
                saveContinueWatchingSnapshots(
                    profileId = activeProfileId,
                    source = effectiveWatchProgressSource,
                    cacheGeneration = cwCacheGeneration,
                    nextUpItemsBySeries = deferredResults,
                    visibleContinueWatchingEntries = visibleContinueWatchingEntries,
                    todayIsoDate = todayIsoDate,
                    seedLastWatchedMap = seedLastWatchedMap,
                )
            }

            val transientContentIds = candidatesToResolve
                .asSequence()
                .map { candidate -> candidate.content.id }
                .filterNot { contentId -> contentId in processedFreshContentIds }
                .toList()
            if (
                transientContentIds.isNotEmpty() &&
                nextUpResolutionRetryAttempt < MAX_NEXT_UP_RESOLUTION_RETRIES &&
                networkStatusUiState.condition == NetworkCondition.Online
            ) {
                val retryDelayMs = NEXT_UP_RESOLUTION_RETRY_BASE_DELAY_MS *
                    (1L shl nextUpResolutionRetryAttempt)
                delay(retryDelayMs)
                withContext(Dispatchers.Main) {
                    nextUpResolutionRetryAttempt += 1
                }
            }
        }
    }

    val hasActiveAddons = enabledAddons.any { it.manifest != null }
    val serversUiState by remember {
        ServerRepository.ensureLoaded()
        ServerRepository.uiState
    }.collectAsStateWithLifecycle()
    val hasServerLibraries = serversUiState.enabledConnections.any { it.selectedLibraries.isNotEmpty() }
    val addonManifestsLoading = enabledAddons.any { it.isRefreshing }
    val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
    val isResolvingHeroSources = addonManifestsLoading || homeUiState.isLoading
    var firstCatalogReported by remember { mutableStateOf(false) }

    LaunchedEffect(homeUiState.sections.firstOrNull()?.key, onFirstCatalogRendered) {
        if (firstCatalogReported || homeUiState.sections.isEmpty()) return@LaunchedEffect
        firstCatalogReported = true
        onFirstCatalogRendered?.invoke()
    }

    val visibleCollections = remember(collections) {
        collections.filter { it.folders.isNotEmpty() }
    }
    val collectionsMap = remember(visibleCollections) {
        visibleCollections.associateBy { "collection_${it.id}" }
    }
    val sectionsMap = remember(homeUiState.sections) {
        homeUiState.sections.associateBy(HomeCatalogSection::key)
    }
    // Home is built from the app's own rows. Catalogs from addons (Cinemeta, Trakt lists...) stay hidden unless the
    // person turns them on in Home settings; they still work everywhere else. If the curated rows can't be loaded
    // (no TMDB), the addon rows show so Home is never bare. Collections are the person's own and always show.
    val hideAddonCatalogs = !homeSettingsUiState.showAddonCatalogs && (trending.rows.isNotEmpty() || !trending.loadedOnce)
    val enabledHomeItems = remember(homeSettingsUiState.items, hideAddonCatalogs) {
        homeSettingsUiState.items.filter { it.enabled && !(hideAddonCatalogs && !it.isCollection) }
    }
    val keyedEnabledHomeItems = remember(enabledHomeItems) {
        enabledHomeItems.withDuplicateSafeLazyKeys(HomeCatalogSettingsItem::key)
    }
    val resolvedBadgeInputs = remember(activeProfileId, effectiveWatchProgressSource) {
        mutableStateOf<Triple<WatchedUiState, List<WatchProgressEntry>, String>?>(null)
    }
    ScreenActivityEffect(
        activeProfileId,
        effectiveWatchProgressSource,
        watchedUiState,
        watchProgressUiState.entries,
    ) { active ->
        if (!active) return@ScreenActivityEffect
        val inputs = Triple(watchedUiState, watchProgressUiState.entries, CurrentDateProvider.todayIsoDate())
        if (resolvedBadgeInputs.value == inputs) return@ScreenActivityEffect
        if (
            resolveWatchedBadgesBulk(
                watchedItems = watchedUiState.items,
                progressEntries = watchProgressUiState.entries,
                todayIsoDate = inputs.third,
            )
        ) {
            resolvedBadgeInputs.value = inputs
        }
    }
    val hasRenderableCollectionRows = remember(enabledHomeItems, collectionsMap) {
        enabledHomeItems.any { item ->
            item.isCollection && collectionsMap[item.key] != null
        }
    }
    val hasRenderableHomeRows = homeUiState.sections.isNotEmpty() || hasRenderableCollectionRows
    val showHeroSlot = shouldShowHomeHeroSlot(
        heroEnabled = homeSettingsUiState.heroEnabled,
        hasHeroItems = homeUiState.heroItems.isNotEmpty(),
        isResolvingHeroSources = isResolvingHeroSources,
        hasRenderableHomeRows = hasRenderableHomeRows,
    )
    val showHeroSkeleton = showHeroSlot &&
        homeUiState.heroItems.isEmpty() &&
        isResolvingHeroSources
    val isInitialHomeContentLoading = shouldShowInitialHomeLoading(
        hasRenderableHomeRows = hasRenderableHomeRows,
        addonManifestsLoading = addonManifestsLoading,
        homeCatalogLoading = homeUiState.isLoading,
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val homeSectionPadding = homeSectionHorizontalPaddingForWidth(maxWidth.value)
        val posterCardStyle = rememberPosterCardStyleUiState()
        val continueWatchingLayout = rememberContinueWatchingLayout(maxWidth.value, posterCardStyle)
        // Banner Kids: a profile with the kids interface gets its own calm Home (no hero, Top 10 or hubs).
        val kidsPolicy = com.nuvio.app.features.family.rememberKidsInterface()
        if (kidsPolicy != null) {
            com.nuvio.app.features.family.KidsHome(
                policy = kidsPolicy,
                sectionPadding = homeSectionPadding,
                listState = homeListState,
                scrollToTopRequests = scrollToTopRequests,
                continueWatching = {
                    homeContinueWatchingSections(
                        preferences = continueWatchingPreferences,
                        continueWatchingItems = continueWatchingItems,
                        upcomingItems = emptyList(),
                        dataSourceKey = effectiveWatchProgressSource,
                        sectionPadding = homeSectionPadding,
                        layout = continueWatchingLayout,
                        continueWatchingListState = continueWatchingListState,
                        upcomingListState = upcomingListState,
                        onItemClick = onContinueWatchingClick,
                        onItemLongPress = onContinueWatchingLongPress,
                        disintegrationRequest = continueWatchingDisintegrationRequest,
                    )
                },
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                onCollectionClick = onExploreCollectionClick,
            )
            return@BoxWithConstraints
        }
        val nativeBottomNavigationOverlayHeight =
            if (LocalNuvioBottomNavigationOverlayPadding.current > 0.dp) {
                nuvioSafeBottomPadding()
            } else {
                0.dp
            }
        val mobileHeroBelowSectionHeightHint = remember(
            maxWidth.value,
            continueWatchingPreferences.isVisible,
            continueWatchingPreferences.style,
            hasContinueWatchingRows,
            continueWatchingLayout,
            posterCardStyle.widthDp,
            nativeBottomNavigationOverlayHeight,
        ) {
            if (
                maxWidth.value < 600f &&
                continueWatchingPreferences.isVisible &&
                hasContinueWatchingRows
            ) {
                continueWatchingHeroViewportReserveHeight(
                    style = continueWatchingPreferences.style,
                    layout = continueWatchingLayout,
                    basePosterWidthDp = posterCardStyle.widthDp,
                ) + nativeBottomNavigationOverlayHeight
            } else {
                null
            }
        }

        val heroStretchState = rememberHeroStretchState(homeListState)
        val heroStretchModifier = if (showHeroSlot) {
            Modifier.nestedScroll(heroStretchState.nestedScrollConnection)
        } else {
            Modifier
        }

        var activeHeroArtworkUrl by remember { mutableStateOf<String?>(null) }
        val onActiveHeroArtworkChange: (String?) -> Unit = remember {
            { url -> activeHeroArtworkUrl = url }
        }

        // Read here: inside the Box below, maxHeight would be ambiguous between the two scopes.
        val homeViewportHeight = maxHeight
        DynamicArtworkBackground(artworkUrl = if (homeStyle != null) null else activeHeroArtworkUrl) {
          androidx.compose.foundation.layout.Box(
              Modifier.fillMaxSize().then(
                  if (homeStyle != null) Modifier.background(androidx.compose.ui.graphics.Color(homeStyle.theme.background)) else Modifier,
              ),
          ) {
            NuvioScreen(
                modifier = Modifier.fillMaxSize().then(heroStretchModifier),
                horizontalPadding = 0.dp,
                topPadding = if (showHeroSlot) 0.dp else null,
                listState = homeListState,
                autoHidesNativeTabBar = true,
            ) {
                if (showHeroSlot) {
                    item(key = "home_hero", contentType = "hero") {
                        Crossfade(
                            targetState = showHeroSkeleton,
                            modifier = Modifier.nuvioHorizontalScrollBleed(LocalVerticalBarPadding.current),
                            animationSpec = tween(320),
                            label = "HomeHeroLoading",
                        ) { isLoading ->
                            when {
                                isLoading -> HomeSkeletonHero(
                                    modifier = Modifier,
                                    viewportHeight = homeViewportHeight,
                                    mobileBelowSectionHeightHint = mobileHeroBelowSectionHeightHint,
                                    heroStyle = homeSettingsUiState.heroStyle,
                                )

                                homeUiState.heroItems.isNotEmpty() && homeStyle != null -> com.nuvio.app.features.providerhub.HomeStyledHero(
                                    p = homeStyle,
                                    items = homeHeroState.items,
                                    onOpen = { onPosterClick?.invoke(it) },
                                )

                                homeUiState.heroItems.isNotEmpty() -> HomeHeroSection(
                                    items = homeHeroState.items,
                                    modifier = Modifier,
                                    viewportHeight = homeViewportHeight,
                                    mobileBelowSectionHeightHint = mobileHeroBelowSectionHeightHint,
                                    heroStyle = homeSettingsUiState.heroStyle,
                                    listState = homeListState,
                                    stretchPx = { heroStretchState.stretchPx },
                                    // animateCollectionGifs doubles as "Home is the visible route" — it already
                                    // turns false whenever a screen (like Details) is pushed on top of it, which
                                    // is also exactly when hero trailer playback must stop, not just pause.
                                    trailerPlaybackEnabled = homeSettingsUiState.heroTrailerPlaybackEnabled &&
                                        animateCollectionGifs && familyHeroPreviews,
                                    trailerStartDelaySeconds = homeSettingsUiState.heroTrailerStartDelaySeconds,
                                    trailerStartUnmuted = homeSettingsUiState.heroTrailerStartUnmuted,
                                    showImdbRating = homeHeroState.showImdbRating,
                                    showMdbListRatings = homeHeroState.showMdbListRatings,
                                    onItemClick = onPosterClick,
                                    onPlayClick = onHeroPlayClick,
                                    onActiveArtworkChange = onActiveHeroArtworkChange,
                                )

                                else -> HomeHeroReservedSpace(
                                    modifier = Modifier,
                                    viewportHeight = homeViewportHeight,
                                    mobileBelowSectionHeightHint = mobileHeroBelowSectionHeightHint,
                                    heroStyle = homeSettingsUiState.heroStyle,
                                )
                            }
                        }
                    }
                }

                when {
                    isInitialHomeContentLoading -> {
                        homeContinueWatchingSections(
                            preferences = continueWatchingPreferences,
                            continueWatchingItems = continueWatchingItems,
                            upcomingItems = upcomingItems,
                            dataSourceKey = effectiveWatchProgressSource,
                            sectionPadding = homeSectionPadding,
                            layout = continueWatchingLayout,
                            continueWatchingListState = continueWatchingListState,
                            upcomingListState = upcomingListState,
                            onItemClick = onContinueWatchingClick,
                            onItemLongPress = onContinueWatchingLongPress,
                        disintegrationRequest = continueWatchingDisintegrationRequest,
                            homeStyle = homeStyle,
                        )
                        items(3, contentType = { HOME_SKELETON_ROW_CONTENT_TYPE }) {
                            HomeSkeletonRow(
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }

                    !hasActiveAddons && !hasServerLibraries && !hasRenderableCollectionRows -> {
                        homeContinueWatchingSections(
                            preferences = continueWatchingPreferences,
                            continueWatchingItems = continueWatchingItems,
                            upcomingItems = upcomingItems,
                            dataSourceKey = effectiveWatchProgressSource,
                            sectionPadding = homeSectionPadding,
                            layout = continueWatchingLayout,
                            continueWatchingListState = continueWatchingListState,
                            upcomingListState = upcomingListState,
                            onItemClick = onContinueWatchingClick,
                            onItemLongPress = onContinueWatchingLongPress,
                        disintegrationRequest = continueWatchingDisintegrationRequest,
                            homeStyle = homeStyle,
                        )
                        item {
                            when {
                                networkStatusUiState.isOfflineLike && addonManifestErrorMessage != null -> {
                                    NuvioNetworkOfflineCard(
                                        condition = networkStatusUiState.condition,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        onRetry = {
                                            NetworkStatusRepository.requestRefresh(force = true)
                                            AddonRepository.refreshAll()
                                        },
                                    )
                                }

                                addonManifestErrorMessage != null -> {
                                    HomeEmptyStateCard(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        title = stringResource(Res.string.home_load_failed_title),
                                        message = addonManifestErrorMessage,
                                        actionLabel = stringResource(Res.string.action_retry),
                                        onActionClick = {
                                            NetworkStatusRepository.requestRefresh(force = true)
                                            AddonRepository.refreshAll()
                                        },
                                    )
                                }

                                else -> {
                                    HomeEmptyStateCard(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        title = stringResource(Res.string.home_empty_no_sources_title),
                                        message = stringResource(Res.string.home_empty_no_sources_message),
                                    )
                                }
                            }
                        }
                    }

                    homeUiState.sections.isEmpty() && homeUiState.heroItems.isEmpty() &&
                        (!continueWatchingPreferences.isVisible || !hasContinueWatchingRows) &&
                        !hasRenderableCollectionRows -> {
                        item {
                            val loadFailed = !homeUiState.errorMessage.isNullOrBlank()
                            if (networkStatusUiState.isOfflineLike && loadFailed) {
                                NuvioNetworkOfflineCard(
                                    condition = networkStatusUiState.condition,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    onRetry = {
                                        NetworkStatusRepository.requestRefresh(force = true)
                                        HomeRepository.refresh(addonsUiState.addons.enabledAddons(), force = true)
                                    },
                                )
                            } else {
                                HomeEmptyStateCard(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    title = stringResource(
                                        if (loadFailed) {
                                            Res.string.home_load_failed_title
                                        } else {
                                            Res.string.home_empty_no_rows_title
                                        },
                                    ),
                                    message = homeUiState.errorMessage
                                        ?: stringResource(Res.string.home_empty_no_rows_message),
                                    actionLabel = if (loadFailed) stringResource(Res.string.action_retry) else null,
                                    onActionClick = if (loadFailed) {
                                        {
                                            NetworkStatusRepository.requestRefresh(force = true)
                                            HomeRepository.refresh(addonsUiState.addons.enabledAddons(), force = true)
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }

                    else -> {
                        homeContinueWatchingSections(
                            preferences = continueWatchingPreferences,
                            continueWatchingItems = continueWatchingItems,
                            upcomingItems = upcomingItems,
                            dataSourceKey = effectiveWatchProgressSource,
                            sectionPadding = homeSectionPadding,
                            layout = continueWatchingLayout,
                            continueWatchingListState = continueWatchingListState,
                            upcomingListState = upcomingListState,
                            onItemClick = onContinueWatchingClick,
                            onItemLongPress = onContinueWatchingLongPress,
                        disintegrationRequest = continueWatchingDisintegrationRequest,
                            homeStyle = homeStyle,
                        )

                        // The rows below Continue Watching are collected first and emitted in the user's order
                        // (HomeRowOrder; synced with the profile), which defaults to the order they are listed in here.
                        val rows = ArrayList<HomeRow>()

                        // Top 10 Today: films and series in one ranking (see HomeTrendingState.top10).
                        if (trending.top10.size >= 3) {
                            rows += HomeRow(HomeRowIds.TOP10, "Top 10 Today", "home_top10", HOME_CATALOG_ROW_CONTENT_TYPE, anchor = 0, styled = com.nuvio.app.features.providerhub.HomeStyledRow(trending.top10, com.nuvio.app.features.providerhub.HubLayout.Top10)) {
                                HomeTop10Row(
                                    items = trending.top10,
                                    sectionPadding = homeSectionPadding,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                    title = "Top 10 Today",
                                    onPosterClick = onPosterClick,
                                    onPosterLongClick = onPosterLongClick,
                                )
                            }
                        }

                        // Recommended For You, straight under the Top 10 and without repeating it. A profile with no
                        // history yet gets the acclaimed-titles fallback under its own, honest title.
                        val topTitleKeys = trending.top10.mapTo(HashSet()) { it.homeTitleKey() }
                        val recommended = endless.items("recommended", recommendations.items).filter { it.homeTitleKey() !in topTitleKeys }.withoutWatched(hideWatchedRows, rowWatchedKeys, rowFinishedSeries)
                        if (recommended.size >= 6) {
                            rows += HomeRow(
                                HomeRowIds.RECOMMENDED,
                                if (recommendations.isPersonal) "Recommended For You" else "Acclaimed Picks to Start With",
                                "home_recommended",
                                HOME_CATALOG_ROW_CONTENT_TYPE,
                                anchor = 1,
                                styled = com.nuvio.app.features.providerhub.HomeStyledRow(recommended, com.nuvio.app.features.providerhub.HubLayout.Poster, onEndReached = { endless.more("recommended", recommendations.items, shownOnHome(), hiddenTitleIds, rowEligible) }),
                            ) {
                                NuvioShelfSection(
                                    title = if (recommendations.isPersonal) "Recommended For You" else "Acclaimed Picks to Start With",
                                    entries = recommended,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                    headerHorizontalPadding = homeSectionPadding,
                                    rowContentPadding = PaddingValues(horizontal = homeSectionPadding),
                                    key = { it.stableKey() },
                                    onEndReached = { endless.more("recommended", recommendations.items, shownOnHome(), hiddenTitleIds, rowEligible) },
                                ) { pick ->
                                    HomePosterCard(
                                        item = pick,
                                        isWatched = WatchingState.isPosterWatched(rowWatchedKeys, pick, rowFinishedSeries),
                                        onClick = onPosterClick?.let { { it(pick) } },
                                        onLongClick = onPosterLongClick?.let { { it(pick) } },
                                    )
                                }
                            }
                        }

                        // Streaming Services: one icon per service, each opening that service's own hub.
                        if (onStreamingServiceClick != null) {
                            rows += HomeRow(HomeRowIds.STREAMING, "Streaming Services", "home_streaming_services", HOME_STREAMING_ROW_CONTENT_TYPE, anchor = 2) {
                                com.nuvio.app.features.providerhub.StreamingServicesRow(
                                    sectionPadding = homeSectionPadding,
                                    onOpen = onStreamingServiceClick,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                )
                            }
                        }

                        // Explore Collections: this profile's selection for the week, with See All for the rest.
                        if (exploreRail.isNotEmpty() && onExploreCollectionClick != null) {
                            rows += HomeRow(HomeRowIds.EXPLORE, "Explore Collections", "home_explore_collections", HOME_EXPLORE_ROW_CONTENT_TYPE, anchor = 3) {
                                ExploreCollectionsRail(
                                    collections = exploreRail,
                                    sectionPadding = homeSectionPadding,
                                    onCollectionClick = { onExploreCollectionClick(it.id) },
                                    onSeeAll = { onExploreBrowseClick?.invoke() },
                                    modifier = Modifier.padding(bottom = 12.dp),
                                )
                            }
                        }

                        if (engineActive) {
                            // The engine's page: New on Digital, then the rows it chose for this profile, in its order.
                            engineState.rows.forEach { engineRow ->
                                val visible = if (hideWatchedRows) engineRow.copy(items = engineRow.items.filter { rowEligible(it.preview) }) else engineRow
                                // Hiding watched titles can thin a row further; below its minimum it goes rather than showing a few.
                                if (visible.items.size < minOf(engineRow.definition.minItems, engineRow.items.size).coerceAtLeast(1)) return@forEach
                                rows += HomeRow(
                                    engineRow.rowId, engineRow.title, "home_${engineRow.rowId}", "home_engine_${engineRow.definition.layout.name}",
                                    relevance = 1.0 - rows.size * 0.01,
                                    styled = homeEngineStyledRow(visible, onPosterClick),
                                ) {
                                    HomeEngineRow(
                                        row = visible,
                                        sectionPadding = homeSectionPadding,
                                        modifier = Modifier.padding(bottom = 12.dp),
                                        isWatched = { WatchingState.isPosterWatched(rowWatchedKeys, it, rowFinishedSeries) },
                                        onPosterClick = onPosterClick,
                                        onPosterLongClick = onPosterLongClick,
                                        onCollectionClick = onExploreCollectionClick,
                                        onSeeAllCollections = onExploreBrowseClick,
                                    )
                                }
                            }
                        } else {
                        // Home's own lists, the same for everyone: New on Digital first, then trending, new and themed.
                        // Placeholders only while there is nothing yet to show: once the Top 10 or any row is in, later rows just join below.
                        if (!trending.loadedOnce && trending.top10.isEmpty() && trending.rows.isEmpty()) {
                            item(key = "home_curated_skeleton", contentType = HOME_CATALOG_ROW_CONTENT_TYPE) {
                                Column {
                                    repeat(2) { HomeSkeletonRow(modifier = Modifier.padding(start = homeSectionPadding, bottom = 16.dp)) }
                                }
                            }
                        }
                        // Netflix-style pacing: Coming to Digital breaks up the first run of rows, and the personal
                        // rows are spaced out between the universal ones: the most relevant (RecommendationState
                        // .prominentRows of them) after the 3rd, 6th and 9th, any others further down.
                        val contextualRows = recommendations.rows
                        // A row that is mostly watched titles is dropped rather than shown thin.
                        val curatedRows = trending.rows.mapNotNull { row ->
                            val items = endless.items(row.key, row.items).withoutWatched(hideWatchedRows, rowWatchedKeys, rowFinishedSeries)
                            if (items.size >= HOME_MIN_UNWATCHED_ROW) row.copy(items = items) else null
                        }
                        HomeEngineTiming.oldRows(curatedRows.size)
                        curatedRows.forEachIndexed { rowIndex, row ->
                            rows += HomeRow(
                                HomeRowIds.curated(row.key), row.title, "home_curated_${row.key}", HOME_CATALOG_ROW_CONTENT_TYPE, relevance = rowRelevance(row.items),
                                styled = com.nuvio.app.features.providerhub.HomeStyledRow(
                                    row.items, if (rowIndex % 3 == 2) com.nuvio.app.features.providerhub.HubLayout.Landscape else com.nuvio.app.features.providerhub.HubLayout.Poster,
                                    onEndReached = { endless.more(row.key, trending.rows.firstOrNull { it.key == row.key }?.items ?: row.items, shownOnHome(), hiddenTitleIds, rowEligible) },
                                ),
                            ) {
                                NuvioShelfSection(
                                    title = row.title,
                                    entries = row.items,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                    headerHorizontalPadding = homeSectionPadding,
                                    rowContentPadding = PaddingValues(horizontal = homeSectionPadding),
                                    key = { it.stableKey() },
                                    onEndReached = { endless.more(row.key, trending.rows.firstOrNull { it.key == row.key }?.items ?: row.items, shownOnHome(), hiddenTitleIds, rowEligible) },
                                ) { pick ->
                                    // Every third row switches to wide artwork, so Home isn't one poster rail after another.
                                    HomePosterCard(
                                        item = pick,
                                        useLandscapeBackdropMode = rowIndex % 3 == 2,
                                        isWatched = WatchingState.isPosterWatched(rowWatchedKeys, pick, rowFinishedSeries),
                                        onClick = onPosterClick?.let { { it(pick) } },
                                        onLongClick = onPosterLongClick?.let { { it(pick) } },
                                    )
                                }
                            }
                            if (rowIndex == 1 && trending.comingSoon.isNotEmpty()) {
                                rows += HomeRow(HomeRowIds.COMING_TO_DIGITAL, "Coming to Digital", "home_coming_to_digital", HOME_CATALOG_ROW_CONTENT_TYPE, relevance = 0.3, styled = com.nuvio.app.features.providerhub.HomeStyledRow(trending.comingSoon, com.nuvio.app.features.providerhub.HubLayout.Poster)) {
                                    HomeComingToDigitalRow(
                                        items = trending.comingSoon,
                                        sectionPadding = homeSectionPadding,
                                        modifier = Modifier.padding(bottom = 12.dp),
                                        onPosterClick = onPosterClick,
                                        onPosterLongClick = onPosterLongClick,
                                    )
                                }
                            }
                            // A personal row after the 3rd, 6th and 9th universal rows; when only a few loaded, the rest
                            // follow the last one.
                            val slotHere = if (rowIndex >= 2 && (rowIndex - 2) % 3 == 0) (rowIndex - 2) / 3 else null
                            val placedThrough = if (rowIndex >= 2) (rowIndex - 2) / 3 + 1 else 0
                            val personalHere = buildList {
                                slotHere?.let { contextualRows.getOrNull(it)?.let(::add) }
                                if (trending.loadedOnce && rowIndex == curatedRows.lastIndex) addAll(contextualRows.drop(placedThrough))
                            }
                            personalHere.forEach { allPicks ->
                                val personalKey = HomeRowIds.personal(allPicks.kind.name)
                                val picks = allPicks.copy(items = endless.items(personalKey, allPicks.items).withoutWatched(hideWatchedRows, rowWatchedKeys, rowFinishedSeries))
                                if (picks.items.size < HOME_MIN_UNWATCHED_PERSONAL_ROW) return@forEach
                                rows += HomeRow(
                                    HomeRowIds.personal(picks.kind.name), picks.title, "home_personal_${picks.kind.name}", HOME_PERSONAL_ROW_CONTENT_TYPE, relevance = 1.0 - rows.size * 0.02,
                                    styled = com.nuvio.app.features.providerhub.HomeStyledRow(picks.items, com.nuvio.app.features.providerhub.HubLayout.Poster, onEndReached = { endless.more(personalKey, allPicks.items, shownOnHome(), hiddenTitleIds, rowEligible) }),
                                ) {
                                    NuvioShelfSection(
                                        title = picks.title,
                                        entries = picks.items,
                                        modifier = Modifier.padding(bottom = 12.dp),
                                        headerHorizontalPadding = homeSectionPadding,
                                        rowContentPadding = PaddingValues(horizontal = homeSectionPadding),
                                        key = { it.stableKey() },
                                        onEndReached = { endless.more(personalKey, allPicks.items, shownOnHome(), hiddenTitleIds, rowEligible) },
                                    ) { pick ->
                                        LabeledPosterCard(
                                            item = pick,
                                            isWatched = WatchingState.isPosterWatched(rowWatchedKeys, pick, rowFinishedSeries),
                                            label = picks.labels[pick.id],
                                            onClick = onPosterClick?.let { { it(pick) } },
                                            onLongClick = onPosterLongClick?.let { { it(pick) } },
                                        )
                                    }
                                }
                            }
                        }

                        microShelves.forEach { shelf ->
                            val titles = shelf.items.withoutWatched(hideWatchedRows, rowWatchedKeys, rowFinishedSeries)
                            if (titles.size >= 6) {
                                rows += HomeRow(HomeRowIds.personal("mg:${shelf.def.id}"), shelf.def.title, "home_mg_${shelf.def.id}", HOME_CATALOG_ROW_CONTENT_TYPE, relevance = 0.8, styled = com.nuvio.app.features.providerhub.HomeStyledRow(titles, com.nuvio.app.features.providerhub.HubLayout.Poster)) {
                                    NuvioShelfSection(
                                        title = shelf.def.title,
                                        entries = titles,
                                        modifier = Modifier.padding(bottom = 12.dp),
                                        headerHorizontalPadding = homeSectionPadding,
                                        rowContentPadding = PaddingValues(horizontal = homeSectionPadding),
                                        key = { it.stableKey() },
                                    ) { pick ->
                                        HomePosterCard(
                                            item = pick,
                                            isWatched = WatchingState.isPosterWatched(rowWatchedKeys, pick, rowFinishedSeries),
                                            onClick = onPosterClick?.let { { it(pick) } },
                                            onLongClick = onPosterLongClick?.let { { it(pick) } },
                                        )
                                    }
                                }
                            }
                        }

                        }

                        keyedEnabledHomeItems.forEach { keyedSettingsItem ->
                            val settingsItem = keyedSettingsItem.value
                            if (settingsItem.isCollection) {
                                val collection = collectionsMap[settingsItem.key]
                                if (collection != null) {
                                    rows += HomeRow(HomeRowIds.catalog(settingsItem.key), collection.title, keyedSettingsItem.lazyKey, HOME_COLLECTION_ROW_CONTENT_TYPE) {
                                        HomeCollectionRowSection(
                                            collection = collection,
                                            modifier = Modifier.padding(bottom = 12.dp),
                                            sectionPadding = homeSectionPadding,
                                            animateGifs = animateCollectionGifs,
                                            onFolderClick = onFolderClick,
                                        )
                                    }
                                }
                            } else {
                                val section = sectionsMap[settingsItem.key]
                                if (section != null && section.items.isNotEmpty()) {
                                    rows += HomeRow(
                                        HomeRowIds.catalog(settingsItem.key), settingsItem.displayTitle, keyedSettingsItem.lazyKey, HOME_CATALOG_ROW_CONTENT_TYPE, relevance = rowRelevance(section.items),
                                        styled = com.nuvio.app.features.providerhub.HomeStyledRow(
                                            section.items.take(HOME_CATALOG_PREVIEW_LIMIT), com.nuvio.app.features.providerhub.HubLayout.Poster,
                                            onSeeAll = if (section.canOpenCatalog(HOME_CATALOG_PREVIEW_LIMIT)) onCatalogClick?.let { { it(section) } } else null,
                                        ),
                                    ) {
                                        HomeCatalogRowSection(
                                            section = section,
                                            entries = section.items.take(HOME_CATALOG_PREVIEW_LIMIT),
                                            modifier = Modifier.padding(bottom = 12.dp),
                                            sectionPadding = homeSectionPadding,
                                            onViewAllClick = if (section.canOpenCatalog(HOME_CATALOG_PREVIEW_LIMIT)) {
                                                onCatalogClick?.let { { it(section) } }
                                            } else {
                                                null
                                            },
                                            watchedKeys = watchedUiState.watchedKeys,
                                            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                            onPosterClick = onPosterClick,
                                            onPosterLongClick = onPosterLongClick,
                                        )
                                    }
                                }
                            }
                        }

                        // Published in the default order; the arrange screen applies the saved order itself, so it can
                        // show the default again after a reset.
                        HomeRowRegistry.publish(rows.map { HomeRowInfo(it.id, it.title) })
                        // The viewer's own arrangement always wins. Only with none, and with adaptive order switched on, are the rows below
                        // the anchors ranked by taste, and nothing moves while the viewer is scrolling.
                        val manualOrder = homeSettingsUiState.rowOrder
                        val ordered = if (engineActive && manualOrder.isEmpty()) {
                            // The engine already paced and ordered its rows; adaptive order would only undo that.
                            rows
                        } else if (adaptiveOrderEnabled && manualOrder.isEmpty()) {
                            val scrolling = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { homeListState.isScrollInProgress }
                            val ids = com.nuvio.app.features.personalization.AdaptiveHomeOrder.orderIds(
                                rows = rows.map {
                                    com.nuvio.app.features.personalization.HomeRowEntry(it.id, anchorOrder = it.anchor, relevance = it.relevance)
                                },
                                previous = adaptiveMemory.last,
                                adaptiveEnabled = true,
                                userCustomizedOrder = false,
                                isScrolling = scrolling,
                            )
                            adaptiveMemory.last = ids
                            val byId = rows.associateBy { it.id }
                            ids.mapNotNull(byId::get)
                        } else {
                            HomeRowOrder.apply(rows, manualOrder) { it.id }
                        }
                        ordered.forEach { row ->
                            val styled = row.styled
                            if (homeStyle != null && styled != null && styled.items.isNotEmpty()) {
                                item(key = row.lazyKey, contentType = "styled_" + styled.layout.name) {
                                    com.nuvio.app.features.providerhub.HomeStyledRowContent(homeStyle, row.title, styled, onPosterClick, onPosterLongClick)
                                }
                            } else {
                                item(key = row.lazyKey, contentType = row.contentType) {
                                    // Family rules: a row whose titles are all hidden for this profile draws nothing, not a bare header.
                                    val shown = styled?.let { com.nuvio.app.features.family.FamilyBrowse.visible(it.items) }
                                    if (styled == null || styled.items.isEmpty() || !shown.isNullOrEmpty()) row.content(this)
                                }
                            }
                        }
                    }
                }
            }
            HomeTopScrim(homeListState, showHeroSlot)
          }
        }
    }
}

/**
 * Once the hero has scrolled away, a soft dark fade behind the status bar and the profile button, so rows never
 * slide under the clock and the avatar sits on something calm instead of on poster art.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.HomeTopScrim(listState: LazyListState, hasHero: Boolean) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val statusBar = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val target by remember(listState, hasHero) {
        derivedStateOf {
            val first = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            when {
                first > (if (hasHero) 1 else 0) -> 1f
                hasHero && first == 0 -> {
                    // Fade in over the last stretch of the hero.
                    val heroHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return@derivedStateOf 0f
                    val fadeStart = heroHeight - with(density) { 180.dp.roundToPx() }
                    ((offset - fadeStart).toFloat() / with(density) { 120.dp.toPx() }).coerceIn(0f, 1f)
                }
                hasHero -> 1f
                else -> (offset / with(density) { 40.dp.toPx() }).coerceIn(0f, 1f)
            }
        }
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(target, label = "HomeTopScrim")
    if (alpha <= 0.01f) return
    val bg = MaterialTheme.nuvio.colors.background
    androidx.compose.foundation.layout.Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(maxOf(statusBar, 47.dp) + 76.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to bg.copy(alpha = 0.97f),
                    0.62f to bg.copy(alpha = 0.85f),
                    1f to bg.copy(alpha = 0f),
                ),
            ),
    )
}

private fun LazyListScope.homeContinueWatchingSections(
    preferences: ContinueWatchingPreferencesUiState,
    continueWatchingItems: List<ContinueWatchingItem>,
    upcomingItems: List<ContinueWatchingItem>,
    dataSourceKey: WatchProgressSource,
    sectionPadding: Dp,
    layout: ContinueWatchingLayout,
    continueWatchingListState: LazyListState,
    upcomingListState: LazyListState,
    onItemClick: ((ContinueWatchingItem) -> Unit)?,
    onItemLongPress: ((ContinueWatchingItem) -> Unit)?,
    disintegrationRequest: DisintegrationRequest<String>?,
    homeStyle: com.nuvio.app.features.providerhub.StreamingProvider? = null,
) {
    if (!preferences.isVisible) return

    if (homeStyle != null) {
        if (continueWatchingItems.isNotEmpty()) item(key = HOME_CONTINUE_WATCHING_SECTION_KEY, contentType = HOME_CONTINUE_WATCHING_ROW_CONTENT_TYPE) {
            com.nuvio.app.features.providerhub.HomeStyledContinueRow(
                p = homeStyle,
                title = stringResource(Res.string.compose_settings_page_continue_watching),
                items = continueWatchingItems,
                onClick = onItemClick,
                onLongClick = onItemLongPress,
            )
        }
        if (upcomingItems.isNotEmpty()) item(key = HOME_UPCOMING_SECTION_KEY, contentType = HOME_CONTINUE_WATCHING_ROW_CONTENT_TYPE) {
            com.nuvio.app.features.providerhub.HomeStyledContinueRow(
                p = homeStyle,
                title = stringResource(Res.string.upcoming_section_title),
                items = upcomingItems,
                onClick = onItemClick,
                onLongClick = onItemLongPress,
            )
        }
        return
    }

    if (continueWatchingItems.isNotEmpty()) {
        item(key = HOME_CONTINUE_WATCHING_SECTION_KEY, contentType = HOME_CONTINUE_WATCHING_ROW_CONTENT_TYPE) {
            HomeContinueWatchingSection(
                items = continueWatchingItems,
                dataSourceKey = dataSourceKey,
                style = preferences.style,
                useEpisodeThumbnails = preferences.useEpisodeThumbnails,
                blurNextUp = preferences.blurNextUp,
                modifier = Modifier.padding(bottom = HomeContinueWatchingSectionBottomPadding),
                sectionPadding = sectionPadding,
                layout = layout,
                listState = continueWatchingListState,
                onItemClick = onItemClick,
                onItemLongPress = onItemLongPress,
                disintegrationRequest = disintegrationRequest,
            )
        }
    }

    if (upcomingItems.isNotEmpty()) {
        item(key = HOME_UPCOMING_SECTION_KEY, contentType = HOME_CONTINUE_WATCHING_ROW_CONTENT_TYPE) {
            HomeContinueWatchingSection(
                items = upcomingItems,
                dataSourceKey = dataSourceKey,
                style = preferences.style,
                useEpisodeThumbnails = preferences.useEpisodeThumbnails,
                blurNextUp = preferences.blurNextUp,
                modifier = Modifier.padding(bottom = HomeContinueWatchingSectionBottomPadding),
                title = stringResource(Res.string.upcoming_section_title),
                sectionPadding = sectionPadding,
                layout = layout,
                listState = upcomingListState,
                onItemClick = onItemClick,
                onItemLongPress = onItemLongPress,
                disintegrationRequest = disintegrationRequest,
            )
        }
    }
}

private const val HOME_CATALOG_PREVIEW_LIMIT = 18
private const val HOME_MIN_UNWATCHED_ROW = 4
private const val HOME_REFILL_TARGET = 14
private const val HOME_REFILL_ROUNDS = 8
private const val HOME_MIN_UNWATCHED_PERSONAL_ROW = 3
private const val HOME_CONTINUE_WATCHING_SECTION_KEY = "home_continue_watching"
private const val HOME_UPCOMING_SECTION_KEY = "home_upcoming"

private const val HOME_CATALOG_ROW_CONTENT_TYPE = "home_catalog_row"
private const val HOME_EXPLORE_ROW_CONTENT_TYPE = "home_explore_row"
private const val HOME_STREAMING_ROW_CONTENT_TYPE = "home_streaming_row"
private const val HOME_PERSONAL_ROW_CONTENT_TYPE = "home_personal_row"

/** A poster with one quiet line under it ("Saved 4 months ago", "With Emily Blunt"); the poster itself is untouched. */
@Composable
internal fun LabeledPosterCard(item: MetaPreview, label: String?, onClick: (() -> Unit)?, onLongClick: (() -> Unit)?, isWatched: Boolean = false) {
    if (com.nuvio.app.features.family.FamilyBrowse.hides(item)) return
    val width = com.nuvio.app.core.ui.rememberPosterCardStyleUiState().widthDp.dp
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HomePosterCard(item = item, isWatched = isWatched, onClick = onClick, onLongClick = onLongClick)
        Text(
            text = label.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.nuvio.colors.textMuted,
            // Two lines, so "Next in Captain America · 3 of 4 watched" isn't cut short; every card keeps both lines so
            // the posters stay aligned.
            minLines = 2,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** Name and year: Home's TMDB lists and the recommendations use different ids for the same title. */
private fun MetaPreview.homeTitleKey(): String = name.trim().lowercase() + "|" + (releaseInfo?.take(4) ?: "")
private const val HOME_COLLECTION_ROW_CONTENT_TYPE = "home_collection_row"
private const val HOME_CONTINUE_WATCHING_ROW_CONTENT_TYPE = "home_continue_watching_row"
private const val HOME_SKELETON_ROW_CONTENT_TYPE = "home_skeleton_row"
internal const val HomeContinueWatchingMaxRecentProgressItems = 300
internal const val HomeNextUpInitialResolutionLimit = 32
private const val NEXT_UP_RESOLUTION_CONCURRENCY = 4
private const val MAX_NEXT_UP_RESOLUTION_RETRIES = 3
private const val NEXT_UP_RESOLUTION_RETRY_BASE_DELAY_MS = 1_500L

private fun String.isHomeSeriesLikeType(): Boolean =
    trim().lowercase() in setOf("series", "show", "tv", "tvshow")

internal data class HomeNextUpResolutionPlan(
    val initialCandidates: List<CompletedSeriesCandidate>,
    val deferredCandidates: List<CompletedSeriesCandidate>,
)

internal fun planHomeNextUpResolutionCandidates(
    candidates: List<CompletedSeriesCandidate>,
): HomeNextUpResolutionPlan =
    HomeNextUpResolutionPlan(
        initialCandidates = candidates.take(HomeNextUpInitialResolutionLimit),
        deferredCandidates = candidates.drop(HomeNextUpInitialResolutionLimit),
    )

internal fun filterEntriesForContinueWatchingWindow(
    entries: List<WatchProgressEntry>,
    cutoffEpochMs: Long?,
): List<WatchProgressEntry> = cutoffEpochMs
    ?.let { cutoff -> entries.filter { entry -> entry.lastUpdatedEpochMs >= cutoff } }
    ?: entries

internal fun filterHomeNextUpCandidatesForContinueWatchingWindow(
    candidates: List<CompletedSeriesCandidate>,
    cutoffEpochMs: Long?,
): List<CompletedSeriesCandidate> = cutoffEpochMs
    ?.let { cutoff -> candidates.filter { candidate -> candidate.markedAtEpochMs >= cutoff } }
    ?: candidates

internal fun buildHomeNextUpSeedCandidates(
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    providerOwnsCompletedHistory: Boolean,
    preferFurthestEpisode: Boolean,
    nowEpochMs: Long,
    shouldUseProgressSeed: (WatchProgressEntry, Long) -> Boolean = { entry, _ ->
        entry.shouldUseAsCompletedSeedForContinueWatching()
    },
    isContentHidden: (String) -> Boolean = { false },
    canonicalSeedContentId: (String) -> String = { it },
): List<CompletedSeriesCandidate> {
    val progressSeeds = progressEntries
        .asSequence()
        .filterNot { entry -> isContentHidden(entry.parentMetaId) }
        .filter { entry -> entry.parentMetaType.isSeriesTypeForContinueWatching() }
        .filter { entry -> entry.seasonNumber != null && entry.episodeNumber != null && entry.seasonNumber != 0 }
        .filter { entry -> !isMalformedNextUpSeedContentId(entry.parentMetaId) }
        .filter { entry -> shouldUseProgressSeed(entry, nowEpochMs) }
        .toList()
    val watchedSeeds = if (providerOwnsCompletedHistory) {
        emptyList()
    } else {
        watchedItems.filter { item ->
            !isContentHidden(item.id) &&
                item.type.isSeriesTypeForContinueWatching() &&
                item.season != null &&
                item.episode != null &&
                item.season != 0 &&
                !isMalformedNextUpSeedContentId(item.id)
        }
    }

    return WatchingState.latestCompletedBySeries(
        progressEntries = progressSeeds,
        watchedItems = watchedSeeds,
        preferFurthestEpisode = preferFurthestEpisode,
    ).mapNotNull { (content, completed) ->
        if (!content.type.isSeriesTypeForContinueWatching()) return@mapNotNull null
        if (completed.seasonNumber == 0) return@mapNotNull null
        if (isMalformedNextUpSeedContentId(content.id)) return@mapNotNull null
        CompletedSeriesCandidate(
            content = content,
            seasonNumber = completed.seasonNumber,
            episodeNumber = completed.episodeNumber,
            markedAtEpochMs = completed.markedAtEpochMs,
        )
    }.sortedWith(
        compareByDescending<CompletedSeriesCandidate> { candidate -> candidate.markedAtEpochMs }
            .thenByDescending { candidate -> candidate.seasonNumber }
            .thenByDescending { candidate -> candidate.episodeNumber },
    ).distinctBySeedContentIdentity(canonicalSeedContentId)
}

private fun List<CompletedSeriesCandidate>.distinctBySeedContentIdentity(
    canonicalSeedContentId: (String) -> String,
): List<CompletedSeriesCandidate> {
    if (size < 2) return this
    val canonicalIds = map { candidate -> canonicalSeedContentId(candidate.content.id) }
    if (indices.none { index -> this[index].content.id != canonicalIds[index] }) return this
    val keptGroups = mutableSetOf<String>()
    return filterIndexed { index, _ -> keptGroups.add(canonicalIds[index]) }
}

internal fun dropNextUpItemsClaimedByOtherSeries(
    nextUpItemsBySeries: Map<String, Pair<Long, ContinueWatchingItem>>,
    canonicalSeedContentId: (String) -> String,
    seriesIdentityIds: (ContinueWatchingItem) -> List<String> = { emptyList() },
): Map<String, Pair<Long, ContinueWatchingItem>> {
    if (nextUpItemsBySeries.size < 2) return nextUpItemsBySeries
    val seriesByCanonical = nextUpItemsBySeries.keys.associateBy(canonicalSeedContentId)
    return nextUpItemsBySeries.filter { (contentId, pair) ->
        val videoId = pair.second.videoId
        val claimedByVideo = canonicalSeedContentId(videoId)
            .takeIf { canonical -> canonical != videoId }
            ?.let(seriesByCanonical::get)
        val claimedBySeries = seriesIdentityIds(pair.second).firstNotNullOfOrNull { identityId ->
            seriesByCanonical[canonicalSeedContentId(identityId)]?.takeIf { owner -> owner != contentId }
        }
        (claimedByVideo == null || claimedByVideo == contentId) && claimedBySeries == null
    }
}

internal fun filterNextUpItemsByCurrentSeeds(
    nextUpItemsBySeries: Map<String, Pair<Long, ContinueWatchingItem>>,
    activeSeedContentIds: Set<String>,
    currentSeedByContentId: Map<String, Pair<Int, Int>>,
    shouldDropItemsWithoutActiveSeed: Boolean,
): Map<String, Pair<Long, ContinueWatchingItem>> =
    nextUpItemsBySeries.filter { (contentId, pair) ->
        if (shouldDropItemsWithoutActiveSeed && contentId !in activeSeedContentIds) {
            return@filter false
        }
        val item = pair.second
        val currentSeed = currentSeedByContentId[contentId] ?: return@filter true
        item.nextUpSeedSeasonNumber == currentSeed.first &&
            item.nextUpSeedEpisodeNumber == currentSeed.second
    }

internal fun isHomeNextUpSeedSourceLoaded(
    providerOwnsCompletedHistory: Boolean,
    hasLoadedRemoteProgress: Boolean,
    hasLoadedWatchedItems: Boolean,
    hasLoadedRemoteWatchedItems: Boolean,
): Boolean = hasLoadedRemoteProgress && (
    providerOwnsCompletedHistory || (hasLoadedWatchedItems && hasLoadedRemoteWatchedItems)
)

internal fun cachedNextUpHasAired(
    cached: CachedNextUpItem,
    nowEpochMs: Long = WatchProgressClock.nowEpochMs(),
    releaseEpochMs: Long? = com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs(cached.released),
): Boolean =
    releaseEpochMs?.let { nowEpochMs >= it }
        ?: cached.hasAired

internal fun hasHomeNextUpSeedChangedFromCache(
    currentSeason: Int,
    currentEpisode: Int,
    cachedSeason: Int?,
    cachedEpisode: Int?,
): Boolean {
    if (cachedSeason == null || cachedEpisode == null) return false
    return currentSeason != cachedSeason || currentEpisode != cachedEpisode
}

internal fun hasUsableHomeNextUpMetadata(item: ContinueWatchingItem): Boolean {
    val hasResolvedTitle = item.title.isNotBlank() &&
        !item.title.equals(item.parentMetaId, ignoreCase = true)
    val hasArtwork = listOf(
        item.imageUrl,
        item.poster,
        item.background,
        item.episodeThumbnail,
    ).any { value -> !value.isNullOrBlank() }
    return hasResolvedTitle && hasArtwork
}

internal fun mergeHomeNextUpItemsWithCache(
    resolvedItems: Map<String, Pair<Long, ContinueWatchingItem>>,
    cachedItems: Map<String, Pair<Long, ContinueWatchingItem>>,
    conclusivelyProcessedContentIds: Set<String>,
): Map<String, Pair<Long, ContinueWatchingItem>> {
    val retainedCachedItems = cachedItems.filterKeys { contentId ->
        contentId !in conclusivelyProcessedContentIds || contentId in resolvedItems
    }
    val resolvedItemsWithCacheFallback = resolvedItems.mapValues { (contentId, pair) ->
        pair.first to pair.second.withFallbackMetadata(cachedItems[contentId]?.second)
    }
    return retainedCachedItems + resolvedItemsWithCacheFallback
}

internal enum class HomeNextUpCandidateMetadataOutcome {
    Ready,
    Dismissed,
    Transient,
}

internal data class HomeNextUpCandidateMetadataDecision(
    val item: ContinueWatchingItem,
    val outcome: HomeNextUpCandidateMetadataOutcome,
)

internal fun classifyHomeNextUpCandidateMetadata(
    freshItem: ContinueWatchingItem,
    cachedFallbackItem: ContinueWatchingItem?,
    dismissedNextUpKeys: Set<String>,
): HomeNextUpCandidateMetadataDecision {
    val mergedItem = freshItem.withFallbackMetadata(cachedFallbackItem)
    val dismissKey = nextUpDismissKey(
        mergedItem.parentMetaId,
        mergedItem.nextUpSeedSeasonNumber,
        mergedItem.nextUpSeedEpisodeNumber,
    )
    val outcome = when {
        dismissKey in dismissedNextUpKeys -> HomeNextUpCandidateMetadataOutcome.Dismissed
        hasUsableHomeNextUpMetadata(mergedItem) -> HomeNextUpCandidateMetadataOutcome.Ready
        else -> HomeNextUpCandidateMetadataOutcome.Transient
    }
    return HomeNextUpCandidateMetadataDecision(
        item = mergedItem,
        outcome = outcome,
    )
}

private suspend fun resolveHomeNextUpCandidate(
    completedEntry: CompletedSeriesCandidate,
    watchProgressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    cachedFallbackItem: ContinueWatchingItem?,
    todayIsoDate: String,
    preferFurthestEpisode: Boolean,
    showUnairedNextUp: Boolean,
    dismissedNextUpKeys: Set<String>,
    providerOwnsCompletedHistory: Boolean,
): HomeNextUpResolutionAttempt {
    val contentId = completedEntry.content.id
    val meta = try {
        MetaDetailsRepository.fetch(
            type = completedEntry.content.type,
            id = contentId,
        )
    } catch (error: Throwable) {
        if (error is CancellationException) throw error
        null
    }
    if (meta == null) {
        return HomeNextUpResolutionAttempt.transientFailure()
    }

    val resolvedProgressEntries = WatchProgressRepository.prepareNextUpProgressEntries(
        entries = watchProgressEntries,
        contentId = contentId,
    )
    val resolvedWatchedItems = watchedItems
    val resolvedWatchedKeys = resolvedWatchedItems.mapTo(linkedSetOf()) { item ->
        watchedItemKey(item.type, item.id, item.season, item.episode)
    }

    if (!providerOwnsCompletedHistory) {
        WatchedRepository.reconcileFullyWatchedSeriesState(
            meta = meta,
            todayIsoDate = todayIsoDate,
            isEpisodeWatched = { episode ->
                watchedItemKey(meta.type, meta.id, episode.season, episode.episode) in resolvedWatchedKeys
            },
            isEpisodeCompleted = { episode ->
                val playbackId = meta.episodePlaybackId(episode)
                resolvedProgressEntries.any { entry ->
                    entry.videoId == playbackId && entry.isEffectivelyCompleted
                }
            },
        )
    }

    val action = meta.seriesPrimaryAction(
        content = completedEntry.content,
        entries = resolvedProgressEntries,
        watchedItems = resolvedWatchedItems,
        todayIsoDate = todayIsoDate,
        preferFurthestEpisode = preferFurthestEpisode,
        showUnairedNextUp = showUnairedNextUp,
    )
    if (action == null) {
        return HomeNextUpResolutionAttempt.conclusiveNone()
    }
    if (action.resumePositionMs != null) {
        return HomeNextUpResolutionAttempt.conclusiveNone()
    }

    val nextEpisode = meta.videoForSeriesAction(action)
    if (nextEpisode == null) {
        return HomeNextUpResolutionAttempt.conclusiveNone()
    }
    val metadataDecision = classifyHomeNextUpCandidateMetadata(
        freshItem = completedEntry.toContinueWatchingSeed(meta)
            .toUpNextContinueWatchingItem(nextEpisode),
        cachedFallbackItem = cachedFallbackItem,
        dismissedNextUpKeys = dismissedNextUpKeys,
    )
    val item = metadataDecision.item
    if (metadataDecision.outcome == HomeNextUpCandidateMetadataOutcome.Dismissed) {
        return HomeNextUpResolutionAttempt.conclusiveNone()
    }
    if (metadataDecision.outcome == HomeNextUpCandidateMetadataOutcome.Transient) {
        return HomeNextUpResolutionAttempt.transientFailure()
    }

    val sortTimestamp = if (item.isReleaseAlert) {
        com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs(item.released) ?: completedEntry.markedAtEpochMs
    } else {
        completedEntry.markedAtEpochMs
    }
    return HomeNextUpResolutionAttempt.success(
        contentId to (sortTimestamp to item),
    )
}

private fun MetaDetails.videoForSeriesAction(action: SeriesPrimaryAction): MetaVideo? {
    if (action.seasonNumber != null && action.episodeNumber != null) {
        videos.firstOrNull { video ->
            video.season == action.seasonNumber &&
                video.episode == action.episodeNumber
        }?.let { return it }
    }
    return videos.firstOrNull { video ->
        com.nuvio.app.features.watchprogress.buildPlaybackVideoId(
            parentMetaId = id,
            seasonNumber = video.season,
            episodeNumber = video.episode,
            fallbackVideoId = video.id,
        ) == action.videoId || video.id == action.videoId
    }
}

private fun shouldTreatAsActiveInProgressForNextUpSuppression(
    progress: WatchProgressEntry,
    latestCompletedAt: Long?,
): Boolean {
    if (!progress.shouldTreatAsInProgressForContinueWatching()) return false
    if (latestCompletedAt == null || latestCompletedAt == Long.MIN_VALUE) return true
    return progress.lastUpdatedEpochMs >= latestCompletedAt
}

internal fun buildHomeContinueWatchingItems(
    visibleEntries: List<WatchProgressEntry>,
    cachedInProgressByProgressKey: Map<String, ContinueWatchingItem> = emptyMap(),
    nextUpItemsBySeries: Map<String, Pair<Long, ContinueWatchingItem>>,
    nextUpSuppressedSeriesIds: Set<String>? = null,
    sortMode: ContinueWatchingSortMode = ContinueWatchingSortMode.DEFAULT,
    todayIsoDate: String = "",
    cloudLibraryUiState: CloudLibraryUiState? = null,
): List<ContinueWatchingItem> {
    val suppressedSeriesIds = nextUpSuppressedSeriesIds
        ?: visibleEntries
            .asSequence()
            .filter { entry -> entry.parentMetaType.isSeriesTypeForContinueWatching() }
            .map { entry -> entry.parentMetaId }
            .filter(String::isNotBlank)
            .toSet()

    val candidates = buildList {
        addAll(
            visibleEntries.map { entry ->
                val liveItem = entry.toContinueWatchingItem()
                HomeContinueWatchingCandidate(
                    lastUpdatedEpochMs = entry.lastUpdatedEpochMs,
                    item = liveItem
                        .withFallbackMetadata(
                            fallback = cachedInProgressByProgressKey[entry.resolvedProgressKey()],
                            preserveFallbackPlaybackIdentity = true,
                        )
                        .withCloudLibraryMetadata(cloudLibraryUiState),
                    isProgressEntry = true,
                )
            },
        )
        addAll(
            nextUpItemsBySeries.values.mapNotNull { (lastUpdatedEpochMs, item) ->
                if (item.parentMetaId in suppressedSeriesIds) return@mapNotNull null
                HomeContinueWatchingCandidate(
                    lastUpdatedEpochMs = lastUpdatedEpochMs,
                    item = item,
                    isProgressEntry = false,
                )
            },
        )
    }

    // Deduplicate by series/content id first (order-stable)
    val seen = mutableSetOf<String>()
    val deduplicated = candidates
        .sortedWith(
            compareByDescending<HomeContinueWatchingCandidate> { it.lastUpdatedEpochMs }
                .thenByDescending { it.isProgressEntry },
        )
        .filter { candidate -> candidate.item.shouldDisplayInContinueWatching() }
        .filter { candidate ->
            val key = candidate.item.parentMetaId.ifBlank { candidate.item.videoId }
            seen.add(key)
        }

    return when (sortMode) {
        ContinueWatchingSortMode.DEFAULT,
        ContinueWatchingSortMode.SPLIT_UPCOMING,
        -> deduplicated.map(HomeContinueWatchingCandidate::item)
        ContinueWatchingSortMode.STREAMING_STYLE -> applyStreamingStyleSort(deduplicated, todayIsoDate)
    }
}

/**
 * Splits unaired next-up episodes into a dedicated row when [ContinueWatchingSortMode.SPLIT_UPCOMING]
 * is active. The main row keeps its recency ordering, while Upcoming is ordered by the nearest
 * release instant with unknown dates last.
 */
internal fun splitUpcomingItems(
    items: List<ContinueWatchingItem>,
    mode: ContinueWatchingSortMode,
    nowEpochMs: Long = WatchProgressClock.nowEpochMs(),
): Pair<List<ContinueWatchingItem>, List<ContinueWatchingItem>> {
    if (mode != ContinueWatchingSortMode.SPLIT_UPCOMING) {
        return items to emptyList()
    }

    val (upcoming, main) = items.partition { item ->
        item.isNextUp && parseReleaseDateToEpochMs(item.released)
            ?.let { releaseEpochMs -> releaseEpochMs > nowEpochMs } == true
    }
    val sortedUpcoming = upcoming.sortedWith { first, second ->
        val firstRelease = parseReleaseDateToEpochMs(first.released)
        val secondRelease = parseReleaseDateToEpochMs(second.released)
        when {
            firstRelease == null && secondRelease == null -> 0
            firstRelease == null -> 1
            secondRelease == null -> -1
            else -> firstRelease.compareTo(secondRelease)
        }
    }
    return main to sortedUpcoming
}

private fun applyStreamingStyleSort(
    candidates: List<HomeContinueWatchingCandidate>,
    todayIsoDate: String,
): List<ContinueWatchingItem> {
    val (released, unreleased) = candidates.partition { candidate ->
        val item = candidate.item
        if (!item.isNextUp) {
            true // in-progress items are always "released"
        } else {
            val itemReleased = item.released
            if (itemReleased.isNullOrBlank() || todayIsoDate.isBlank()) {
                true // no date info → treat as released
            } else {
                isReleasedBy(todayIsoDate = todayIsoDate, releasedDate = itemReleased)
            }
        }
    }

    // Released: most recently watched first (already sorted by dedup pass)
    val sortedReleased = released.map(HomeContinueWatchingCandidate::item)

    // Unaired: soonest air date first; unknown dates go to the end
    val sortedUnreleased = unreleased
        .sortedWith { a, b ->
            val dateA = a.item.released?.takeIf { it.isNotBlank() }
            val dateB = b.item.released?.takeIf { it.isNotBlank() }
            when {
                dateA == null && dateB == null -> 0
                dateA == null -> 1
                dateB == null -> -1
                else -> dateA.compareTo(dateB)
            }
        }
        .map(HomeContinueWatchingCandidate::item)

    return sortedReleased + sortedUnreleased
}

internal data class CompletedSeriesCandidate(
    val content: WatchingContentRef,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val markedAtEpochMs: Long,
)

private data class HomeContinueWatchingCandidate(
    val lastUpdatedEpochMs: Long,
    val item: ContinueWatchingItem,
    val isProgressEntry: Boolean,
)

private data class HomeNextUpCandidateResolution(
    val candidate: CompletedSeriesCandidate,
    val attempt: HomeNextUpResolutionAttempt,
)

private data class HomeNextUpResolutionAttempt(
    val resolved: Pair<String, Pair<Long, ContinueWatchingItem>>?,
    val isConclusive: Boolean,
) {
    companion object {
        fun success(
            resolved: Pair<String, Pair<Long, ContinueWatchingItem>>,
        ): HomeNextUpResolutionAttempt =
            HomeNextUpResolutionAttempt(
                resolved = resolved,
                isConclusive = true,
            )

        fun conclusiveNone(): HomeNextUpResolutionAttempt =
            HomeNextUpResolutionAttempt(
                resolved = null,
                isConclusive = true,
            )

        fun transientFailure(): HomeNextUpResolutionAttempt =
            HomeNextUpResolutionAttempt(
                resolved = null,
                isConclusive = false,
            )
    }
}

private fun saveContinueWatchingSnapshots(
    profileId: Int,
    source: WatchProgressSource,
    cacheGeneration: Int,
    nextUpItemsBySeries: Map<String, Pair<Long, ContinueWatchingItem>>,
    visibleContinueWatchingEntries: List<WatchProgressEntry>,
    todayIsoDate: String,
    seedLastWatchedMap: Map<String, Long>,
) {
    val nextUpCache = nextUpItemsBySeries.mapNotNull { (contentId, pair) ->
        val item = pair.second
        CachedNextUpItem(
            contentId = contentId,
            contentType = item.parentMetaType,
            name = item.title,
            poster = item.poster,
            backdrop = item.background,
            logo = item.logo,
            videoId = item.videoId,
            season = item.seasonNumber,
            episode = item.episodeNumber,
            episodeTitle = item.episodeTitle,
            episodeThumbnail = item.episodeThumbnail,
            pauseDescription = item.pauseDescription,
            released = item.released,
            hasAired = item.released?.let { released ->
                isReleasedBy(todayIsoDate = todayIsoDate, releasedDate = released)
            } ?: true,
            lastWatched = seedLastWatchedMap[contentId] ?: pair.first,
            sortTimestamp = pair.first,
            seedSeason = item.nextUpSeedSeasonNumber,
            seedEpisode = item.nextUpSeedEpisodeNumber,
            isReleaseAlert = item.isReleaseAlert,
            isNewSeasonRelease = item.isNewSeasonRelease,
        )
    }
    val inProgressCache = buildHomeInProgressCacheSnapshot(
        visibleEntries = visibleContinueWatchingEntries,
        cachedEntries = ContinueWatchingEnrichmentCache.getInProgressSnapshot(
            profileId = profileId,
            source = source,
        ),
    )
    ContinueWatchingEnrichmentCache.saveSnapshots(
        profileId = profileId,
        source = source,
        generation = cacheGeneration,
        nextUp = nextUpCache,
        inProgress = inProgressCache,
    )
}

internal fun buildHomeInProgressCacheSnapshot(
    visibleEntries: List<WatchProgressEntry>,
    cachedEntries: List<CachedInProgressItem>,
): List<CachedInProgressItem> {
    val cachedByProgressKey = cachedEntries.associateBy(CachedInProgressItem::resolvedProgressKey)
    return visibleEntries.map { entry ->
        val item = entry
            .toContinueWatchingItem()
            .withFallbackMetadata(
                fallback = cachedByProgressKey[entry.resolvedProgressKey()]?.toContinueWatchingItem(),
                preserveFallbackPlaybackIdentity = true,
            )
        CachedInProgressItem(
            contentId = entry.parentMetaId,
            contentType = entry.contentType,
            name = item.title,
            poster = item.poster,
            backdrop = item.background,
            logo = item.logo,
            videoId = entry.videoId,
            season = entry.seasonNumber,
            episode = entry.episodeNumber,
            episodeTitle = item.episodeTitle,
            episodeThumbnail = item.episodeThumbnail,
            pauseDescription = item.pauseDescription,
            position = entry.lastPositionMs,
            duration = entry.durationMs,
            lastWatched = entry.lastUpdatedEpochMs,
            progressPercent = entry.progressPercent,
            progressKey = entry.resolvedProgressKey(),
        )
    }
}

internal fun CompletedSeriesCandidate.toContinueWatchingSeed(meta: com.nuvio.app.features.details.MetaDetails) =
    WatchProgressEntry(
        contentType = content.type,
        parentMetaId = content.id,
        parentMetaType = content.type,
        videoId = "${content.id}:${seasonNumber}:${episodeNumber}",
        title = meta.name,
        logo = meta.logo,
        poster = meta.poster,
        background = meta.background,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        lastPositionMs = 0L,
        durationMs = 0L,
        lastUpdatedEpochMs = markedAtEpochMs,
        isCompleted = true,
    )

private fun ContinueWatchingItem.shouldDisplayInContinueWatching(): Boolean =
    isNextUp || completionIsAuthoritative || progressFraction < 0.995f

private fun CachedNextUpItem.toContinueWatchingItem(
    releaseEpochMs: Long?,
    nowEpochMs: Long,
): ContinueWatchingItem {
    val alertState = com.nuvio.app.features.watchprogress.calculateReleaseAlertState(
        seedLastUpdatedEpochMs = lastWatched,
        seedSeasonNumber = seedSeason,
        nextSeasonNumber = season,
        releasedIso = released,
        releaseEpochMs = releaseEpochMs,
        nowEpochMs = nowEpochMs,
    )
    val resolvedPoster = poster.nonBlankOrNull()
    val resolvedBackdrop = backdrop.nonBlankOrNull()
    val resolvedEpisodeThumbnail = episodeThumbnail.nonBlankOrNull()
    return ContinueWatchingItem(
        parentMetaId = contentId,
        parentMetaType = contentType,
        videoId = videoId,
        title = name,
        subtitle = buildContinueWatchingEpisodeSubtitle(
            seasonNumber = season,
            episodeNumber = episode,
            episodeTitle = episodeTitle,
        ),
        imageUrl = resolvedEpisodeThumbnail ?: resolvedBackdrop ?: resolvedPoster,
        logo = logo.nonBlankOrNull(),
        poster = resolvedPoster,
        background = resolvedBackdrop,
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = episodeTitle.nonBlankOrNull(),
        episodeThumbnail = resolvedEpisodeThumbnail,
        pauseDescription = pauseDescription.nonBlankOrNull(),
        released = released.nonBlankOrNull(),
        isNextUp = true,
        nextUpSeedSeasonNumber = seedSeason,
        nextUpSeedEpisodeNumber = seedEpisode,
        resumePositionMs = 0L,
        resumeProgressFraction = null,
        durationMs = 0L,
        progressFraction = 0f,
        isReleaseAlert = alertState.isReleaseAlert,
        isNewSeasonRelease = alertState.isNewSeasonRelease,
    )
}

private fun CachedInProgressItem.toContinueWatchingItem(): ContinueWatchingItem {
    val explicitResumeProgressFraction = progressPercent
        ?.takeIf { duration <= 0L && it > 0f }
        ?.let { (it / 100f).coerceIn(0f, 1f) }
    val normalizedProgressFraction = progressPercent
        ?.let { (it / 100f).coerceIn(0f, 1f) }
        ?: if (duration > 0L) {
            (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    val resolvedPoster = poster.nonBlankOrNull()
    val resolvedBackdrop = backdrop.nonBlankOrNull()
    val resolvedEpisodeThumbnail = episodeThumbnail.nonBlankOrNull()

    return ContinueWatchingItem(
        parentMetaId = contentId,
        parentMetaType = contentType,
        videoId = videoId,
        title = name,
        subtitle = buildContinueWatchingEpisodeSubtitle(
            seasonNumber = season,
            episodeNumber = episode,
            episodeTitle = episodeTitle,
        ),
        imageUrl = resolvedEpisodeThumbnail ?: resolvedBackdrop ?: resolvedPoster,
        logo = logo.nonBlankOrNull(),
        poster = resolvedPoster,
        background = resolvedBackdrop,
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = episodeTitle.nonBlankOrNull(),
        episodeThumbnail = resolvedEpisodeThumbnail,
        pauseDescription = pauseDescription.nonBlankOrNull(),
        isNextUp = false,
        nextUpSeedSeasonNumber = null,
        nextUpSeedEpisodeNumber = null,
        resumePositionMs = if (explicitResumeProgressFraction != null) 0L else position,
        resumeProgressFraction = explicitResumeProgressFraction,
        durationMs = duration,
        progressFraction = normalizedProgressFraction,
    )
}

private fun ContinueWatchingItem.withFallbackMetadata(
    fallback: ContinueWatchingItem?,
    preserveFallbackPlaybackIdentity: Boolean = false,
): ContinueWatchingItem {
    val nonBlankFallbackTitle = fallback?.title?.takeIf { it.isNotBlank() }
    val fallbackHasPlaceholderTitle = fallback?.hasPlaceholderHomeTitle() == true
    val fallbackTitle = nonBlankFallbackTitle
        ?.takeUnless { fallbackHasPlaceholderTitle }

    return copy(
        title = when {
            title.isBlank() && nonBlankFallbackTitle != null -> nonBlankFallbackTitle
            hasPlaceholderHomeTitle() && fallbackTitle != null -> fallbackTitle
            else -> title
        },
        subtitle = when {
            subtitle.isBlank() -> fallback?.subtitle?.takeIf { it.isNotBlank() }.orEmpty()
            preserveFallbackPlaybackIdentity && !fallback?.subtitle.isNullOrBlank() -> fallback.subtitle
            else -> subtitle
        },
        imageUrl = imageUrl.orNonBlank(fallback?.imageUrl),
        logo = logo.orNonBlank(fallback?.logo),
        poster = poster.orNonBlank(fallback?.poster),
        background = background.orNonBlank(fallback?.background),
        videoId = if (preserveFallbackPlaybackIdentity) {
            fallback?.videoId?.takeIf { it.isNotBlank() } ?: videoId
        } else {
            videoId
        },
        episodeTitle = episodeTitle.orNonBlank(fallback?.episodeTitle),
        episodeThumbnail = episodeThumbnail.orNonBlank(fallback?.episodeThumbnail),
        pauseDescription = pauseDescription.orNonBlank(fallback?.pauseDescription),
        released = released.orNonBlank(fallback?.released),
    )
}

private fun String?.nonBlankOrNull(): String? = this?.takeIf { it.isNotBlank() }

private fun String?.orNonBlank(fallback: String?): String? =
    nonBlankOrNull() ?: fallback.nonBlankOrNull()

private fun ContinueWatchingItem.withCloudLibraryMetadata(
    cloudLibraryUiState: CloudLibraryUiState?,
): ContinueWatchingItem {
    if (!isCloudLibraryContinueWatchingItem() || cloudLibraryUiState == null) return this
    val target = cloudLibraryUiState.findPlaybackTargetForProgress(
        contentId = parentMetaId,
        videoId = videoId,
    ) ?: return this
    val fileName = target.file.name.trim().takeIf { it.isNotBlank() }
        ?: target.item.name.trim().takeIf { it.isNotBlank() }
        ?: return this
    return copy(
        title = fileName,
        pauseDescription = pauseDescription
            ?: target.item.name.takeIf { itemName -> itemName.isNotBlank() && itemName != fileName },
    )
}

private fun ContinueWatchingItem.hasPlaceholderHomeTitle(): Boolean {
    val normalizedTitle = title.trim()
    return normalizedTitle.equals(parentMetaId, ignoreCase = true) ||
        (isCloudLibraryContinueWatchingItem() && normalizedTitle.equals(videoId, ignoreCase = true))
}

private fun ContinueWatchingItem.isCloudLibraryContinueWatchingItem(): Boolean =
    parentMetaType.equals(CloudLibraryContentType, ignoreCase = true)

private fun WatchProgressEntry.isCloudLibraryProgressEntry(): Boolean =
    contentType.equals(CloudLibraryContentType, ignoreCase = true) ||
        parentMetaType.equals(CloudLibraryContentType, ignoreCase = true)

/** One Home row below Continue Watching: its shared id, title, lazy-list key and content. */
private class HomeRow(
    val id: String,
    val title: String,
    val lazyKey: Any,
    val contentType: Any,
    /** A fixed place when rows are ordered adaptively (Top 10, Recommended For You, Explore); null for the rest. */
    val anchor: Int? = null,
    /** How well the row suits the profile, 0 to 1, for adaptive ordering. */
    val relevance: Double = 0.0,
    /** The row's titles, for drawing it in a streaming service's style when the profile has picked one (Home style). */
    val styled: com.nuvio.app.features.providerhub.HomeStyledRow? = null,
    val content: @Composable LazyItemScope.() -> Unit,
)
