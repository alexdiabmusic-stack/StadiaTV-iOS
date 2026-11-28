package com.nuvio.app.features.downloads

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.playback.CompletionLedger
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.smartdownloads.AutoDeletePolicy
import com.nuvio.app.features.smartdownloads.BlockReason
import com.nuvio.app.features.smartdownloads.CatalogEpisode
import com.nuvio.app.features.smartdownloads.DeviceConditions
import com.nuvio.app.features.smartdownloads.DownloadFailures
import com.nuvio.app.features.smartdownloads.DownloadOrigin
import com.nuvio.app.features.smartdownloads.DownloadRecovery
import com.nuvio.app.features.smartdownloads.DownloadSourceSelector
import com.nuvio.app.features.smartdownloads.DownloadableSource
import com.nuvio.app.features.smartdownloads.EpisodeId
import com.nuvio.app.features.smartdownloads.EstimatedDownloadSize
import com.nuvio.app.features.smartdownloads.ForYouCandidate
import com.nuvio.app.features.smartdownloads.ForYouPlan
import com.nuvio.app.features.smartdownloads.ForYouPlanner
import com.nuvio.app.features.smartdownloads.StorageBudget
import com.nuvio.app.features.explore.ExploreTmdb
import com.nuvio.app.features.explore.ExploreTmdb.str
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.RecommendationEngine
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.smartdownloads.NextEpisodePlanner
import com.nuvio.app.features.smartdownloads.OfflineEntry
import com.nuvio.app.features.smartdownloads.OfflineRef
import com.nuvio.app.features.smartdownloads.OfflineStatus
import com.nuvio.app.features.smartdownloads.PlannedDownload
import com.nuvio.app.features.smartdownloads.RecoveryAction
import com.nuvio.app.features.smartdownloads.ReleaseDates
import com.nuvio.app.features.smartdownloads.SeriesContext
import com.nuvio.app.features.smartdownloads.SmartDownloadHistoryStore
import com.nuvio.app.features.smartdownloads.SmartDownloadPlan
import com.nuvio.app.features.smartdownloads.SmartDownloadSettings
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs Download Next Episode. The decisions are made by [NextEpisodePlanner] in the shared core; this reads the app's state
 * into the planner's terms, then carries out the plan through the existing [DownloadsRepository].
 *
 * It works whenever the app does something that could change the answer (an episode is finished, a download completes or
 * fails, the player closes, a setting changes, the app starts). It does not schedule work for when the app is closed: the
 * operating system keeps transfers it already has running, and the next run picks up from there.
 */
internal object SmartDownloadsCoordinator {
    private const val TAG = "Downloads/Smart"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val history by lazy { SmartDownloadHistoryStore(CoreKeyValueStateStore) }
    private val ledger by lazy { CompletionLedger(CoreKeyValueStateStore) }

    /** Looks at every downloaded series, or just [titleId]. */
    fun requestRun(titleId: String? = null) {
        scope.launch {
            mutex.withLock {
                try {
                    runPass(titleId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    InAppLogger.warn(TAG, "pass failed: ${error.message}")
                }
            }
        }
    }

    /** The viewer finished an episode. */
    fun onEpisodeCompleted(parentMetaId: String) = requestRun(parentMetaId)

    fun onDownloadCompleted(item: DownloadItem) {
        if (item.downloadOrigin.isAutomatic) history.recordSuccess(item.toRef(), DownloadsClock.nowEpochMs())
        // The replacement is on the device now, so what the viewer has finished can be cleared.
        if (item.isEpisode) requestRun(item.parentMetaId)
    }

    fun onDownloadFailed(item: DownloadItem, message: String) {
        if (!item.downloadOrigin.isAutomatic) return
        val kind = DownloadFailures.classify(httpStatus = null, message = message)
        val attemptsSoFar = history.attempt(item.toRef())?.attempts ?: 0
        val recovery = DownloadRecovery.next(kind, attemptsSoFar)
        InAppLogger.info(TAG, "download failed kind=$kind action=${recovery.action} title=${item.parentMetaId}")
        // A link that stopped working is replaced at once with a fresh one; anything else waits out the planner's back-off.
        history.recordAttempt(item.toRef(), DownloadsClock.nowEpochMs(), retryImmediately = recovery.action == RecoveryAction.REFRESH_SOURCE_AND_RETRY)
        if (recovery.action == RecoveryAction.REFRESH_SOURCE_AND_RETRY) {
            // A next-episode download looks at its own series; a For You pick is looked at again as a whole.
            if (item.downloadOrigin == DownloadOrigin.FOR_YOU) requestRun() else if (item.isEpisode) requestRun(item.parentMetaId)
        }
    }

    /** How many times this automatic download has been tried, from the history the planners use. */
    internal fun attemptsFor(item: DownloadItem): Int = history.attempt(item.toRef())?.attempts ?: 0

    /** The viewer removed an automatic download: it is not brought back. */
    fun onUserRemoved(item: DownloadItem) {
        history.markUserRemoved(item.toRef())
    }

    /** The profile a download belongs to. Older items have none; they are manual, so no automatic pass touches them. */
    private fun DownloadItem.owner(): Int = ownerProfileId ?: ProfileRepository.activeProfileId

    private fun DownloadItem.toRef() = OfflineRef(
        profileId = owner(),
        titleKey = parentMetaId,
        episode = if (seasonNumber != null && episodeNumber != null) EpisodeId(seasonNumber, episodeNumber) else null,
    )

    private fun DownloadItem.toEntry() = OfflineEntry(
        profileId = owner(),
        titleKey = parentMetaId,
        episode = if (seasonNumber != null && episodeNumber != null) EpisodeId(seasonNumber, episodeNumber) else null,
        origin = downloadOrigin,
        status = when (status) {
            DownloadStatus.Downloading -> OfflineStatus.DOWNLOADING
            DownloadStatus.Paused -> OfflineStatus.PAUSED
            DownloadStatus.Completed -> OfflineStatus.COMPLETED
            DownloadStatus.Failed -> OfflineStatus.FAILED
        },
        sizeBytes = totalBytes ?: downloadedBytes,
        pinned = pinned,
        playingNow = DownloadsRepository.isNowPlaying(this),
        createdAtMs = createdAtEpochMs,
    )

    /**
     * Which profile a planning pass is for, and which switch of profiles it began in. Both are checked again after every wait
     * (metadata, sources) and immediately before anything is started, cancelled or deleted: a pass that began for one profile never
     * acts for another, even after switching away and back.
     */
    private class PassScope(val profileId: Int, val generation: Long) {
        fun isCurrent() = ProfileRepository.activeProfileId == profileId && ProfileRepository.switchGeneration == generation
    }

    private suspend fun runPass(onlyTitleId: String?) {
        val scope = PassScope(ProfileRepository.activeProfileId, ProfileRepository.switchGeneration)
        SmartDownloadsSettingsRepository.ensureLoaded()
        DownloadsRepository.ensureLoaded()
        if (!scope.isCurrent()) return
        val settings = SmartDownloadsSettingsRepository.effective()
        val items = DownloadsRepository.uiState.value.items.filter { it.owner() == scope.profileId }
        // Nothing to start, and nothing of ours still running that a switched-off setting should stop.
        val nextEpisodeWork = settings.nextEpisodeEnabled || items.any { it.downloadOrigin == DownloadOrigin.NEXT_EPISODE && it.status != DownloadStatus.Completed }
        val forYouWork = settings.forYouEnabled || items.any { it.downloadOrigin == DownloadOrigin.FOR_YOU && it.status != DownloadStatus.Completed }
        if (!nextEpisodeWork && !forYouWork) return

        enforceBudget(scope, settings)
        if (nextEpisodeWork) {
            val titleIds = items.filter { it.isEpisode && (onlyTitleId == null || it.parentMetaId == onlyTitleId) }.map { it.parentMetaId }.distinct()
            for (titleId in titleIds) {
                if (!scope.isCurrent()) return
                planAndApply(titleId, scope)
            }
        }
        // Downloads for You looks at the profile's whole picture, so a pass for one series leaves it alone.
        if (forYouWork && onlyTitleId == null && scope.isCurrent()) runForYouPass(scope)
    }

    /**
     * The room the viewer gave the automatic downloads is kept to even when it has come down since they started: unfinished
     * automatic downloads of this profile beyond it are stopped, newest first. Finished ones leave by the viewer's own choice, and a
     * manual or kept download is never touched.
     */
    private suspend fun enforceBudget(scope: PassScope, settings: SmartDownloadSettings) {
        val entries = DownloadsRepository.uiState.value.items.map { it.toEntry() }
        val over = StorageBudget.cancelForBudget(settings, entries).filter { it.profileId == scope.profileId }
        if (over.isEmpty()) return
        withContext(Dispatchers.Main) {
            if (!scope.isCurrent()) return@withContext
            over.forEach { ref ->
                val item = find(ref) ?: return@forEach
                if (item.downloadOrigin.isAutomatic && !item.pinned && item.status != DownloadStatus.Completed) {
                    InAppLogger.info(TAG, "stopped ${item.parentMetaId}: over the storage budget")
                    DownloadsRepository.cancelDownload(item.id, byUser = false)
                }
            }
        }
    }

    private fun conditionsNow(): DeviceConditions {
        val free = DeviceStorage.freeBytes()
        return DeviceConditions(
            online = !NetworkStatusRepository.uiState.value.isOfflineLike,
            onWifi = DownloadNetworkGuard.isOnWifi(),
            // Unknown counts as not charging: an "only while charging" setting is never satisfied by a guess.
            charging = DeviceCharging.isCharging() == true,
            freeStorageBytes = free ?: 0L,
            storageKnown = free != null,
        )
    }

    private suspend fun planAndApply(titleId: String, scope: PassScope) {
        val profileId = scope.profileId
        val mine = DownloadsRepository.uiState.value.items.filter { it.owner() == profileId && it.parentMetaId == titleId && it.isEpisode }
        val type = mine.firstOrNull()?.parentMetaType ?: return

        // Switched off: what this feature started and has not finished is stopped without needing the episode list, so it works
        // offline and with no metadata. What finished stays, and nothing is deleted.
        val early = SmartDownloadsSettingsRepository.effective()
        if (!early.nextEpisodeEnabled) {
            val plan = NextEpisodePlanner.plan(
                settings = early, conditions = conditionsNow(),
                series = SeriesContext(profileId, titleId, emptyList(), emptySet(), restricted = false),
                deviceEntries = DownloadsRepository.uiState.value.items.map { it.toEntry() }, history = history, nowMs = DownloadsClock.nowEpochMs(),
            )
            apply(plan, scope, type, meta = null, settings = early)
            return
        }

        // The episode list is needed to know what comes next. Without it (offline, no metadata) nothing is decided.
        val meta = MetaDetailsRepository.fetch(type = type, id = titleId) ?: return
        if (!scope.isCurrent()) return

        // Everything the decision rests on is read again now that the wait is over: the settings, the downloads (and which of them
        // the viewer has since kept or started playing), the free space, what has been watched.
        val settings = SmartDownloadsSettingsRepository.effective()
        val now = DownloadsClock.nowEpochMs()
        val items = DownloadsRepository.uiState.value.items
        val episodes = meta.videos.mapNotNull { video ->
            val season = video.season ?: return@mapNotNull null
            val episode = video.episode ?: return@mapNotNull null
            if (season <= 0) return@mapNotNull null
            CatalogEpisode(
                id = EpisodeId(season, episode),
                aired = ReleaseDates.hasAired(video.released, video.available, now),
                estimatedBytes = EstimatedDownloadSize.forRuntime(video.runtime, settings.quality),
            )
        }.distinctBy { it.id }

        // "Finished" comes from the shared completion events, with the app's existing watched state for what was seen before they existed.
        val mediaKey = "series:$titleId"
        val watched = episodes.filter { episode ->
            ledger.hasCompleted(profileId, mediaKey, "s${episode.id.season}e${episode.id.episode}") ||
                WatchedRepository.isWatched(id = titleId, type = type, season = episode.id.season, episode = episode.id.episode)
        }.map { it.id }.toSet()

        val plan = NextEpisodePlanner.plan(
            settings = settings,
            conditions = conditionsNow(),
            series = SeriesContext(profileId, titleId, episodes, watched, restricted = MaturityRestrictions.isRestricted(profileId, titleId, type)),
            deviceEntries = items.map { it.toEntry() },
            history = history,
            nowMs = now,
        )
        if (!plan.isEmpty || plan.blocked.isNotEmpty()) {
            InAppLogger.info(
                TAG,
                "plan title=$titleId enqueue=${plan.enqueue.size} remove=${plan.remove.size} cancel=${plan.cancel.size} blocked=${plan.blocked.map { it.reason }}",
            )
        }
        apply(plan, scope, type, meta, settings)
        scheduleRetry(plan)
    }

    private var retryJob: Job? = null

    /**
     * An attempt that failed waits out the planner's back-off (15 minutes, 2 hours, 12 hours). The app does not poll for that: when
     * a plan says "try again at ...", one look is scheduled for then, replacing any earlier one. While the app is closed the
     * operating system keeps what it has running and the next start looks again.
     */
    private fun scheduleRetry(plan: SmartDownloadPlan) =
        scheduleRetryFrom(plan.blocked.mapNotNull { (it.reason as? BlockReason.RetryLater)?.untilMs })

    private fun scheduleRetryFrom(untils: List<Long>) {
        val untilMs = untils.minOrNull() ?: return
        retryJob?.cancel()
        retryJob = scope.launch {
            delay((untilMs - DownloadsClock.nowEpochMs()).coerceAtLeast(1_000L) + 1_000L)
            requestRun()
        }
    }

    /**
     * Carries out a plan. Nothing is started, cancelled or deleted unless the profile is still the one the pass began for and the
     * thing in question is still what the plan thought: automatic, not kept by the viewer, not open in the player, owned by this
     * profile, and (for a deletion) the viewer's setting still allows it.
     */
    private suspend fun apply(plan: SmartDownloadPlan, scope: PassScope, type: String, meta: MetaDetails?, settings: SmartDownloadSettings) {
        if (plan.cancel.isNotEmpty() || plan.remove.isNotEmpty()) {
            withContext(Dispatchers.Main) {
                if (!scope.isCurrent()) return@withContext
                val policy = SmartDownloadsSettingsRepository.effective().autoDelete
                plan.cancel.forEach { ref ->
                    val item = find(ref) ?: return@forEach
                    if (item.downloadOrigin.isAutomatic && !item.pinned && item.status != DownloadStatus.Completed) {
                        DownloadsRepository.cancelDownload(item.id, byUser = false)
                    }
                }
                plan.remove.forEach { ref ->
                    val item = find(ref) ?: return@forEach
                    // Decided again against the viewer's setting as it is now: what is theirs stays theirs unless they said otherwise.
                    val allowed = when (policy) {
                        AutoDeletePolicy.NEVER -> false
                        AutoDeletePolicy.AUTOMATIC_ONLY -> item.downloadOrigin.isAutomatic
                        AutoDeletePolicy.ALL_WATCHED -> true
                    }
                    if (allowed && item.status == DownloadStatus.Completed && !item.pinned && !DownloadsRepository.isNowPlaying(item)) {
                        DownloadsRepository.cancelDownload(item.id, byUser = false)
                    }
                }
            }
        }
        if (meta == null) return
        for (planned in plan.enqueue) {
            if (!scope.isCurrent()) return
            enqueue(planned, scope, meta, type, settings)
        }
    }

    /** The download a reference names: this profile's, for this title and episode. Another profile's is never returned. */
    private fun find(ref: OfflineRef): DownloadItem? = DownloadsRepository.uiState.value.items.firstOrNull {
        it.owner() == ref.profileId &&
            it.parentMetaId == ref.titleKey && it.seasonNumber == ref.episode?.season && it.episodeNumber == ref.episode?.episode
    }

    private suspend fun enqueue(planned: PlannedDownload, scope: PassScope, meta: MetaDetails, type: String, settings: SmartDownloadSettings) {
        val episode = planned.episode ?: return
        val video = meta.videos.firstOrNull { it.season == episode.season && it.episode == episode.episode } ?: return
        val ref = OfflineRef(planned.profileId, planned.titleKey, episode)
        val items = DownloadsRepository.uiState.value.items
        // Counted up front: a success clears it, and a try that never finishes still moves toward the limit.
        history.recordAttempt(ref, DownloadsClock.nowEpochMs())

        val streams = PlayerStreamsRepository.fetchOnce(type = type, videoId = video.id, season = episode.season, episode = episode.episode)
        val preferredAddon = items.firstOrNull { it.parentMetaId == planned.titleKey && it.owner() == scope.profileId && !it.providerAddonId.isNullOrBlank() }?.providerAddonId
        val chosen = chooseStream(streams, settings, preferredAddon, episode.season, episode.episode)
        if (chosen == null) {
            InAppLogger.info(TAG, "no downloadable source for ${planned.titleKey} S${episode.season}E${episode.episode} (streams=${streams.size})")
            return
        }
        val result = withContext(Dispatchers.Main) {
            // Finding a source took time. Before it is used: still this profile, still switched on, and the room is still there.
            val stillWanted = scope.isCurrent() &&
                SmartDownloadsSettingsRepository.effective().nextEpisodeEnabled &&
                (DeviceStorage.freeBytes()?.let { it >= planned.estimatedBytes } == true)
            if (!stillWanted) return@withContext null
            if (planned.replacesFailed) find(ref)?.takeIf { it.downloadOrigin.isAutomatic && !it.pinned }?.let { DownloadsRepository.cancelDownload(it.id, byUser = false) }
            DownloadsRepository.enqueueFromStream(
                contentType = type,
                videoId = video.id,
                parentMetaId = meta.id,
                parentMetaType = meta.type,
                title = meta.name,
                logo = meta.logo,
                poster = meta.poster,
                background = meta.background,
                seasonNumber = episode.season,
                episodeNumber = episode.episode,
                episodeTitle = video.title,
                episodeThumbnail = video.thumbnail,
                stream = chosen,
                origin = DownloadOrigin.NEXT_EPISODE,
                ownerProfileId = scope.profileId,
            )
        }
        InAppLogger.info(TAG, "enqueued ${planned.titleKey} S${episode.season}E${episode.episode}: ${result ?: "skipped, no longer wanted"}")
    }

    /** A stream with a direct file link wins; failing that, a few debrid-resolvable ones are tried in the order the providers listed them. */
    private suspend fun chooseStream(
        streams: List<StreamItem>,
        settings: SmartDownloadSettings,
        preferredAddonId: String?,
        season: Int?,
        episode: Int?,
    ): StreamItem? {
        val direct = streams.mapIndexedNotNull { index, stream ->
            val url = stream.playableDirectUrl ?: return@mapIndexedNotNull null
            if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) return@mapIndexedNotNull null
            DownloadableSource(
                id = index.toString(),
                addonId = stream.addonId,
                url = url,
                resolutionHeight = DownloadSourceSelector.resolutionFromLabel(stream.name, stream.title, stream.description),
            )
        }
        DownloadSourceSelector.pick(direct, settings.quality, preferredAddonId)?.let { picked -> return streams[picked.id.toInt()] }

        val resolvable = streams.filter { DirectDebridPlaybackResolver.shouldResolveToPlayableStream(it) }.take(MAX_DEBRID_TRIES)
        for (stream in resolvable) {
            val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(stream = stream, season = season, episode = episode)
            if (resolved is DirectDebridPlayableResult.Success && resolved.stream.playableDirectUrl?.let(DownloadSourceSelector::isDownloadable) == true) {
                return resolved.stream
            }
        }
        return null
    }

    private const val MAX_DEBRID_TRIES = 3

    // ------------------------------------------------------------------------------------------------ Downloads for You

    /** A pick the profile's own recommendations made, with what it takes to fetch it. */
    private class ForYouWork(
        val candidate: ForYouCandidate,
        val preview: MetaPreview,
        val imdbId: String,
        val type: String,
        val videoId: String,
        val season: Int?,
        val episode: Int?,
        val stream: StreamItem?,
        val verifiedAtMs: Long,
    )

    /** What was found about a title's downloadable sources, and when: asking the addons again for every pass would be wasteful. */
    private class SourceCheck(val atMs: Long, val stream: StreamItem?)
    private val sourceChecks = HashMap<String, SourceCheck>()
    private const val SOURCE_TTL_MS = 6L * 60 * 60_000L
    private const val SOURCE_FRESH_MS = 5L * 60_000L
    private const val FOR_YOU_LOOKAHEAD = 8
    private const val FOR_YOU_VERIFY = 5

    private suspend fun runForYouPass(scope: PassScope) {
        val profileId = scope.profileId
        val settings = SmartDownloadsSettingsRepository.effective()
        val now = DownloadsClock.nowEpochMs()
        val entries = DownloadsRepository.uiState.value.items.map { it.toEntry() }

        // Switched off: what it started and has not finished is stopped, without needing a recommendation or any metadata.
        if (!settings.forYouEnabled) {
            val plan = ForYouPlanner.plan(settings, conditionsNow(), profileId, emptyList(), entries, history, now)
            applyForYou(plan, scope, emptyMap(), settings)
            return
        }

        // Only this profile's own result is ever read, and only a personal one (a profile with no history has nothing "for" it).
        val recommendations = RecommendationEngine.state.value.takeIf { it.profileId == profileId && it.isPersonal && it.loaded } ?: return
        val work = forYouCandidates(recommendations, scope, settings, now)
        if (!scope.isCurrent()) return
        // The downloads are read again after the lookups: what finished or was removed meanwhile changes the room.
        val fresh = DownloadsRepository.uiState.value.items.map { it.toEntry() }
        val plan = ForYouPlanner.plan(settings, conditionsNow(), profileId, work.map { it.candidate }, fresh, history, now)
        if (plan.enqueue.isNotEmpty() || plan.remove.isNotEmpty() || plan.cancel.isNotEmpty() || plan.blocked.isNotEmpty()) {
            InAppLogger.info(
                TAG,
                "for-you plan enqueue=${plan.enqueue.size} remove=${plan.remove.size} cancel=${plan.cancel.size} " +
                    "blocked=${plan.blocked.map { it.reason }} excluded=${plan.excluded.map { it.reason }}",
            )
        }
        applyForYou(plan, scope, work.associateBy { it.candidate.titleKey }, settings)
        scheduleRetryFrom(plan.blocked.mapNotNull { (it.reason as? BlockReason.RetryLater)?.untilMs })
    }

    /**
     * The profile's top recommendations as candidates. Whether a source this app can really download exists is checked, not
     * assumed: the addons are asked (for a few of the best picks, and remembered for a while), so a title with only streaming links
     * is never queued. Anything the maturity policy restricts is passed on as restricted.
     */
    private suspend fun forYouCandidates(
        recommendations: com.nuvio.app.features.recommendations.RecommendationState,
        scope: PassScope,
        settings: SmartDownloadSettings,
        now: Long,
    ): List<ForYouWork> {
        val top = recommendations.scores.values.maxOrNull()?.takeIf { it > 0.0 } ?: return emptyList()
        val watchedKeys = WatchedRepository.uiState.value.watchedKeys + recommendations.watchedTmdbKeys
        val offline = DownloadsRepository.uiState.value.items.filter { it.owner() == scope.profileId }.map { it.parentMetaId }.toSet()
        val out = ArrayList<ForYouWork>()
        var verified = 0
        for (preview in recommendations.items.take(FOR_YOU_LOOKAHEAD)) {
            if (!scope.isCurrent()) return emptyList()
            val relevance = ((recommendations.scores[preview.id] ?: continue) / top).coerceIn(0.0, 1.0)
            val type = if (preview.type.equals("movie", ignoreCase = true)) "movie" else "series"
            val imdb = ImdbIds.forPreview(preview) ?: continue
            val season = if (type == "series") 1 else null
            val episode = if (type == "series") 1 else null
            val videoId = if (type == "series") "$imdb:1:1" else imdb
            val watched = WatchingState.isPosterWatched(watchedKeys, preview, emptySet()) ||
                WatchedRepository.isWatched(id = imdb, type = type, season = season, episode = episode)
            val restricted = MaturityRestrictions.isRestricted(scope.profileId, imdb, type)
            val cheap = !watched && !restricted && imdb !in offline && relevance >= ForYouPlanner.MIN_RELEVANCE
            // A real source is looked for only for picks that could still be chosen, and only a handful per pass.
            val cacheKey = "${scope.profileId}|$imdb"
            var check = sourceChecks[cacheKey]?.takeIf { now - it.atMs < SOURCE_TTL_MS }
            if (check == null && cheap && verified < FOR_YOU_VERIFY) {
                verified++
                val streams = runCatching { PlayerStreamsRepository.fetchOnce(type = type, videoId = videoId, season = season, episode = episode) }.getOrDefault(emptyList())
                check = SourceCheck(now, chooseStream(streams, settings, null, season, episode)).also { sourceChecks[cacheKey] = it }
            }
            val runtime = parseRuntimeMinutes(preview.runtime) ?: if (type == "movie") 110 else null
            out += ForYouWork(
                candidate = ForYouCandidate(
                    titleKey = imdb, episode = if (type == "series") EpisodeId(1, 1) else null, relevance = relevance,
                    estimatedBytes = EstimatedDownloadSize.forRuntime(runtime, settings.quality),
                    watched = watched, downloadAvailable = check?.stream != null, restricted = restricted,
                ),
                preview = preview, imdbId = imdb, type = type, videoId = videoId, season = season, episode = episode,
                stream = check?.stream, verifiedAtMs = check?.atMs ?: 0L,
            )
        }
        return out
    }

    /** Carries out a Downloads for You plan under the same rules as any other: the pass's profile, the setting, and the room, checked again at the last moment. */
    private suspend fun applyForYou(plan: ForYouPlan, scope: PassScope, work: Map<String, ForYouWork>, settings: SmartDownloadSettings) {
        if (plan.cancel.isNotEmpty() || plan.remove.isNotEmpty()) {
            withContext(Dispatchers.Main) {
                if (!scope.isCurrent()) return@withContext
                val policy = SmartDownloadsSettingsRepository.effective().autoDelete
                plan.cancel.forEach { ref ->
                    val item = find(ref) ?: return@forEach
                    if (item.downloadOrigin == DownloadOrigin.FOR_YOU && !item.pinned && item.status != DownloadStatus.Completed) {
                        DownloadsRepository.cancelDownload(item.id, byUser = false)
                    }
                }
                plan.remove.forEach { ref ->
                    val item = find(ref) ?: return@forEach
                    val allowed = when (policy) {
                        AutoDeletePolicy.NEVER -> false
                        AutoDeletePolicy.AUTOMATIC_ONLY -> item.downloadOrigin.isAutomatic
                        AutoDeletePolicy.ALL_WATCHED -> true
                    }
                    if (allowed && item.status == DownloadStatus.Completed && !item.pinned && !DownloadsRepository.isNowPlaying(item)) {
                        DownloadsRepository.cancelDownload(item.id, byUser = false)
                    }
                }
            }
        }
        for (planned in plan.enqueue) {
            if (!scope.isCurrent()) return
            val w = work[planned.titleKey] ?: continue
            enqueueForYou(planned, scope, w, settings)
        }
    }

    private suspend fun enqueueForYou(planned: PlannedDownload, scope: PassScope, w: ForYouWork, settings: SmartDownloadSettings) {
        val ref = OfflineRef(planned.profileId, planned.titleKey, planned.episode)
        history.recordAttempt(ref, DownloadsClock.nowEpochMs())
        // A link verified a while ago may have expired: it is looked up again rather than trusted.
        val now = DownloadsClock.nowEpochMs()
        var stream = w.stream?.takeIf { now - w.verifiedAtMs < SOURCE_FRESH_MS }
        if (stream == null) {
            val streams = runCatching { PlayerStreamsRepository.fetchOnce(type = w.type, videoId = w.videoId, season = w.season, episode = w.episode) }.getOrDefault(emptyList())
            stream = chooseStream(streams, settings, null, w.season, w.episode)
            sourceChecks["${scope.profileId}|${w.imdbId}"] = SourceCheck(now, stream)
        }
        if (stream == null) {
            InAppLogger.info(TAG, "for-you: no downloadable source now for ${w.imdbId}")
            return
        }
        val meta = MetaDetailsRepository.fetch(type = w.type, id = w.imdbId)
        if (!scope.isCurrent()) return
        val video = if (w.type == "series") meta?.videos?.firstOrNull { it.season == w.season && it.episode == w.episode } else null
        val result = withContext(Dispatchers.Main) {
            val stillWanted = scope.isCurrent() &&
                SmartDownloadsSettingsRepository.effective().forYouEnabled &&
                (DeviceStorage.freeBytes()?.let { it >= planned.estimatedBytes } == true)
            if (!stillWanted) return@withContext null
            // A failed attempt for the same thing is replaced, not left beside the new one.
            find(ref)?.takeIf { it.downloadOrigin.isAutomatic && !it.pinned && it.status == DownloadStatus.Failed }
                ?.let { DownloadsRepository.cancelDownload(it.id, byUser = false) }
            DownloadsRepository.enqueueFromStream(
                contentType = w.type,
                videoId = video?.id ?: w.videoId,
                parentMetaId = w.imdbId,
                parentMetaType = w.type,
                title = meta?.name ?: w.preview.name,
                logo = meta?.logo ?: w.preview.logo,
                poster = meta?.poster ?: w.preview.poster,
                background = meta?.background ?: w.preview.banner,
                seasonNumber = w.season,
                episodeNumber = w.episode,
                episodeTitle = video?.title,
                episodeThumbnail = video?.thumbnail,
                stream = stream,
                origin = DownloadOrigin.FOR_YOU,
                ownerProfileId = scope.profileId,
            )
        }
        InAppLogger.info(TAG, "for-you enqueued ${w.imdbId}: ${result ?: "skipped, no longer wanted"}")
    }

    private fun parseRuntimeMinutes(text: String?): Int? {
        val t = text?.lowercase()?.trim().orEmpty()
        if (t.isEmpty()) return null
        val hours = Regex("""(\d+)\s*h""").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = Regex("""(\d+)\s*m""").find(t)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            hours > 0 || minutes != null -> hours * 60 + (minutes ?: 0)
            else -> t.takeWhile { it.isDigit() }.toIntOrNull()
        }?.takeIf { it > 0 }
    }
}

/** The IMDb id addons identify a title by, for a recommendation that carries only a TMDB id. Remembered, since it never changes. */
internal object ImdbIds {
    private val known = HashMap<String, String?>()

    suspend fun forPreview(preview: MetaPreview): String? {
        if (preview.id.startsWith("tt")) return preview.id
        val tmdb = ExploreTmdb.tmdbId(preview.id) ?: return null
        val tv = !preview.type.equals("movie", ignoreCase = true)
        val key = "${if (tv) "tv" else "movie"}:$tmdb"
        if (known.containsKey(key)) return known[key]
        val imdb = runCatching { ExploreTmdb.get("${if (tv) "tv" else "movie"}/$tmdb/external_ids")?.str("imdb_id") }.getOrNull()
        // A failed lookup is not remembered as "has none": it may simply have been offline.
        if (imdb != null) known[key] = imdb
        return imdb
    }
}

/**
 * Where the centralized maturity restrictions will plug in. There is no maturity policy in the app yet (Phase 6), so nothing is
 * restricted here and the app does not enforce any: this is only the place the coordinator will ask once there is one.
 */
internal object MaturityRestrictions {
    var isRestricted: (profileId: Int, titleKey: String, type: String) -> Boolean = { _, _, _ -> false }
}
