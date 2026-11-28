package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.SkipInterval

/**
 * Reads the chapters once per source, when it has loaded: libmpv lists them itself, ExoPlayer
 * reads them from the file (when allowed), so a rebuffer must not read them again.
 */
internal suspend fun PlayerScreenRuntime.loadChaptersIfNeeded() {
    val controller = playerController ?: return
    val sourceUrl = activeSourceUrl
    if (!isControllerOnActivePlayback() || chaptersLoadedForSourceUrl == sourceUrl) return
    val loaded = PlayerChapters.normalize(controller.getChapters())
    if (activeSourceUrl != sourceUrl || playerController !== controller) return
    chaptersLoadedForSourceUrl = sourceUrl
    // Fork: "Show Chapters" only hides the chapter UI; chapter-based skip detection still runs.
    chapters = if (playerSettingsUiState.androidExoChaptersEnabled) loaded else emptyList()
    onChaptersLoaded(loaded)
}

internal fun PlayerScreenRuntime.clearChaptersIfDisabled() {
    if (playerSettingsUiState.androidExoChaptersEnabled) return
    chapters = emptyList()
    chaptersLoadedForSourceUrl = null
    showChaptersPanel = false
}

internal fun PlayerScreenRuntime.openChaptersPanel() {
    if (chapters.isEmpty()) return
    showChaptersPanel = true
    showSourcesPanel = false
    showEpisodesPanel = false
    showQualityPanel = false
    showSpeedPanel = false
    showLiveChannelsPanel = false
    controlsVisible = false
}

internal fun PlayerScreenRuntime.selectChapter(index: Int) {
    val chapter = chapters.getOrNull(index) ?: return
    showChaptersPanel = false
    lastManualSkipSeekPositions = playbackSnapshot.positionMs to chapter.startMs
    finishTimelineScrub(chapter.startMs)
    playerController?.seekTo(chapter.startMs)
    scheduleProgressSyncAfterSeek()
    controlsVisible = true
}

/**
 * Fork: engines that do not implement getChapters (iOS mpv) or read them asynchronously publish
 * chapters on the playback snapshot instead; use those for skip detection and, when "Show
 * Chapters" is on, for the chapter UI.
 */
internal fun PlayerScreenRuntime.adoptSnapshotChaptersIfNeeded() {
    val fromSnapshot = PlayerChapters.normalize(playbackSnapshot.chapters)
    if (fromSnapshot.isEmpty()) return
    if (skipDetectionChapters.isEmpty()) onChaptersLoaded(fromSnapshot)
    if (playerSettingsUiState.androidExoChaptersEnabled && chapters.isEmpty()) chapters = fromSnapshot
}

/**
 * Store raw chapters for skip detection (independent of UI list) and compute intervals.
 */
private fun PlayerScreenRuntime.onChaptersLoaded(chapters: List<PlayerChapter>) {
    skipDetectionChapters = chapters
    skipChaptersComputedForDuration = 0L
    // Chapters also say where the credits are, which the completion policy and Post-Play use whether or not the Skip button is on.
    tryComputeChapterSkipIntervals()
}

private fun PlayerScreenRuntime.tryComputeChapterSkipIntervals(): Boolean {
    val chapters = skipDetectionChapters.takeIf { it.size >= 2 } ?: return false
    val durationMs = playbackSnapshot.durationMs.takeIf { it > 0L } ?: return false
    if (skipChaptersComputedForDuration == durationMs) return false
    skipChaptersComputedForDuration = durationMs
    chapterSkipIntervals = ChapterSkipIntervals.fromChapters(chapters, durationMs)
    recomputeMergedSkipIntervals()
    return true
}

/**
 * Called from the playback tick. Retries once duration is known, then stops.
 */
internal fun PlayerScreenRuntime.recomputeChapterSkipIntervalsIfNeeded() {
    if (skipChaptersComputedForDuration > 0L) return
    tryComputeChapterSkipIntervals()
}

internal fun PlayerScreenRuntime.clearChapterSkipState() {
    skipDetectionChapters = emptyList()
    chapterSkipIntervals = emptyList()
    skipChaptersComputedForDuration = 0L
}

/**
 * Takes a provider's answer, unless it is stale: asked about an earlier title or cut (the epoch moved on), or asked with less
 * knowledge of the stream than the markers already on screen (an answer started before the duration was known must not replace
 * one that was fitted to it).
 */
internal fun PlayerScreenRuntime.acceptApiSkipIntervals(update: List<SkipInterval>, askedInEpoch: Int, askedWithDurationMs: Long) {
    if (askedInEpoch != skipEditionEpoch) return
    if (askedWithDurationMs < apiSkipIntervalsDurationMs) return
    apiSkipIntervalsDurationMs = askedWithDurationMs
    apiSkipIntervals = update
    recomputeMergedSkipIntervals()
}

/** Recompute the merged skipIntervals from chapters (priority) + API (gap-fill). */
internal fun PlayerScreenRuntime.recomputeMergedSkipIntervals() {
    val isMovie = (contentType ?: parentMetaType).equals("movie", ignoreCase = true)
    skipIntervals = mergeSkipIntervals(apiSkipIntervals, chapterSkipIntervals, isMovie = isMovie)
}
