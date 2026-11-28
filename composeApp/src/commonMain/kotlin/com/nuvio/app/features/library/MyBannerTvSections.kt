package com.nuvio.app.features.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.discovery.MyBannerSection
import com.nuvio.app.features.discovery.MyBannerTv
import com.nuvio.app.features.discovery.ReleaseKind
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.home.LabeledPosterCard
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.personalization.PreferenceReaction
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.PreferenceFeedbackRepository
import com.nuvio.app.features.reminders.ReleaseReminderCenter
import com.nuvio.app.features.reminders.ReminderBell
import com.nuvio.app.features.reminders.ReminderTarget
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.continueWatchingEntries
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.my_banner_continue_watching
import nuvio.composeapp.generated.resources.my_banner_liked_and_loved
import nuvio.composeapp.generated.resources.my_banner_recent_favourites
import nuvio.composeapp.generated.resources.my_banner_recently_watched
import nuvio.composeapp.generated.resources.my_banner_title
import nuvio.composeapp.generated.resources.my_banner_upcoming_reminders
import org.jetbrains.compose.resources.stringResource

/** One My BannerTV section as the Library shows it: titles to scroll, or upcoming reminders with their dates. */
internal data class MyBannerRow(
    val section: MyBannerSection,
    val items: List<MetaPreview>,
    /** For the reminders section: the line shown under each title ("Dec 18 · New season"), and what to remind about. */
    val reminderLabels: Map<String, String> = emptyMap(),
    val reminderTargets: Map<String, Triple<ReminderTarget, ReleaseKind, String>> = emptyMap(),
)

private const val ROW_LIMIT = 16
private const val FAVOURITE_WINDOW_MS = 60L * 24 * 60 * 60 * 1000

private fun MetaDetails.asPreview() = MetaPreview(
    id = id, type = type, name = name, poster = poster, banner = background, logo = logo, description = description,
    releaseInfo = releaseInfo, imdbRating = imdbRating, genres = genres,
)

/**
 * My BannerTV: the places a profile's own activity lives, gathered at the top of the Library without another tab. Continue Watching,
 * what was watched lately, what was liked or loved (and the favourites among those from the last two months), and the releases the
 * profile asked to be reminded of. Saved lists and Downloads keep their own, existing places on the same page. A section with
 * nothing in it is left out, and nothing here is shown for another profile.
 */
@Composable
internal fun rememberMyBannerRows(): List<MyBannerRow> {
    val profileId = ProfileRepository.activeProfileId
    val progress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val watched by remember { WatchedRepository.ensureLoaded(); WatchedRepository.uiState }.collectAsStateWithLifecycle()
    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val feedbackVersion by PreferenceFeedbackRepository.version.collectAsStateWithLifecycle()
    val reminderVersion by ReleaseReminderCenter.version.collectAsStateWithLifecycle()
    val downloads by remember { DownloadsRepository.ensureLoaded(); DownloadsRepository.uiState }.collectAsStateWithLifecycle()

    val continueWatching = remember(progress.entries) {
        progress.entries.continueWatchingEntries().take(ROW_LIMIT).map { e ->
            MetaPreview(id = e.parentMetaId, type = e.parentMetaType, name = e.title, poster = e.poster, banner = e.background, logo = e.logo)
        }.distinctBy { it.stableKey() }
    }
    val recentlyWatched = remember(watched.items) {
        watched.items.sortedByDescending { it.markedAtEpochMs }
            .distinctBy { "${it.type}:${it.id}" }.take(ROW_LIMIT)
            .map { MetaPreview(id = it.id, type = it.type, name = it.name, poster = it.poster, releaseInfo = it.releaseInfo) }
    }

    // Likes and loves are remembered by id and type only: what to show is found in what the app already holds, then asked for.
    val reacted by produceState(Pair(emptyList<MetaPreview>(), emptyList<MetaPreview>()), feedbackVersion, profileId, library.items, watched.items, progress.entries) {
        val entries = PreferenceFeedbackRepository.reactions(profileId)
            .filter { it.reaction == PreferenceReaction.LIKE || it.reaction == PreferenceReaction.LOVE }
            .sortedByDescending { it.updatedAtMs }.take(ROW_LIMIT)
        val known = HashMap<String, MetaPreview>()
        library.items.forEach { known[feedbackKeyOf(it.type, it.id)] = it.toMetaPreview() }
        watched.items.forEach {
            val key = feedbackKeyOf(it.type, it.id)
            if (key !in known) known[key] = MetaPreview(id = it.id, type = it.type, name = it.name, poster = it.poster, releaseInfo = it.releaseInfo)
        }
        progress.entries.forEach {
            val key = feedbackKeyOf(it.parentMetaType, it.parentMetaId)
            if (key !in known) known[key] = MetaPreview(id = it.parentMetaId, type = it.parentMetaType, name = it.title, poster = it.poster, banner = it.background, logo = it.logo)
        }
        val resolved = coroutineScope {
            entries.map { entry ->
                async {
                    val type = entry.mediaKey.substringBefore(':')
                    val id = entry.mediaKey.substringAfter(':')
                    entry to (known[entry.mediaKey]
                        ?: MetaDetailsRepository.peek(type, id)?.asPreview()
                        ?: runCatching { MetaDetailsRepository.fetch(type, id)?.asPreview() }.getOrNull())
                }
            }.awaitAll()
        }.filter { it.second != null }
        val now = WatchProgressClock.nowEpochMs()
        val all = resolved.map { it.second!! }
        val loved = resolved.filter { it.first.reaction == PreferenceReaction.LOVE && now - it.first.updatedAtMs <= FAVOURITE_WINDOW_MS }.map { it.second!! }
        value = Pair(all, loved)
    }

    val reminders = remember(reminderVersion, profileId) { ReleaseReminderCenter.reminders(profileId) }

    return remember(continueWatching, recentlyWatched, reacted, reminders, library.items.size, downloads) {
        val counts = mapOf(
            MyBannerSection.CONTINUE_WATCHING to continueWatching.size,
            MyBannerSection.RECENTLY_WATCHED to recentlyWatched.size,
            MyBannerSection.LIKED_AND_LOVED to reacted.first.size,
            MyBannerSection.UPCOMING_REMINDERS to reminders.size,
            MyBannerSection.RECENT_FAVOURITES to reacted.second.size,
        )
        MyBannerTv.sections(counts).mapNotNull { section ->
            when (section) {
                MyBannerSection.CONTINUE_WATCHING -> MyBannerRow(section, continueWatching)
                MyBannerSection.RECENTLY_WATCHED -> MyBannerRow(section, recentlyWatched)
                MyBannerSection.LIKED_AND_LOVED -> MyBannerRow(section, reacted.first)
                MyBannerSection.RECENT_FAVOURITES -> MyBannerRow(section, reacted.second)
                MyBannerSection.UPCOMING_REMINDERS -> {
                    val previews = reminders.map { r ->
                        MetaPreview(id = r.id, type = r.type, name = r.title.ifBlank { r.id }, poster = r.posterUrl, banner = r.backdropUrl, releaseInfo = r.releaseDateIso)
                    }
                    MyBannerRow(
                        section = section,
                        items = previews,
                        reminderLabels = reminders.associate { it.id to (it.releaseDateIso?.let(::formatReleaseDateForDisplay) ?: "") },
                        reminderTargets = reminders.filter { it.releaseDateIso != null }.associate { r ->
                            r.id to Triple(ReminderTarget(r.type, r.id, r.title, r.posterUrl, r.backdropUrl), r.kind, r.releaseDateIso!!)
                        },
                    )
                }
                // Saved lists and Downloads are the Library's own content, already on this page.
                MyBannerSection.WATCHLIST, MyBannerSection.DOWNLOADS -> null
            }
        }
    }
}

private fun feedbackKeyOf(type: String, id: String) = com.nuvio.app.features.recommendations.feedbackKey(type, id)

@Composable
private fun sectionTitle(section: MyBannerSection): String = stringResource(
    when (section) {
        MyBannerSection.CONTINUE_WATCHING -> Res.string.my_banner_continue_watching
        MyBannerSection.RECENTLY_WATCHED -> Res.string.my_banner_recently_watched
        MyBannerSection.LIKED_AND_LOVED -> Res.string.my_banner_liked_and_loved
        MyBannerSection.UPCOMING_REMINDERS -> Res.string.my_banner_upcoming_reminders
        MyBannerSection.RECENT_FAVOURITES -> Res.string.my_banner_recent_favourites
        MyBannerSection.WATCHLIST, MyBannerSection.DOWNLOADS -> Res.string.my_banner_title
    },
)

/** The My BannerTV rows, as shelves in the Library's list. */
internal fun LazyListScope.myBannerTvRows(
    rows: List<MyBannerRow>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    rows.forEach { row ->
        item(key = "my-banner-${row.section.name}") {
            NuvioShelfSection(
                title = sectionTitle(row.section),
                entries = row.items,
                modifier = Modifier.padding(bottom = 12.dp),
                headerHorizontalPadding = 16.dp,
                rowContentPadding = PaddingValues(horizontal = 16.dp),
                key = { it.stableKey() },
            ) { pick ->
                val target = row.reminderTargets[pick.id]
                Box {
                    val watched = WatchingState.isPosterWatched(watchedKeys, pick, fullyWatchedSeriesKeys)
                    val label = row.reminderLabels[pick.id]?.takeIf { it.isNotBlank() }
                    if (label != null) {
                        LabeledPosterCard(
                            item = pick, label = label, isWatched = watched,
                            onClick = onPosterClick?.let { { it(pick) } }, onLongClick = onPosterLongClick?.let { { it(pick) } },
                        )
                    } else {
                        HomePosterCard(
                            item = pick, isWatched = watched,
                            onClick = onPosterClick?.let { { it(pick) } }, onLongClick = onPosterLongClick?.let { { it(pick) } },
                        )
                    }
                    // A reminder can be taken back from where it is listed.
                    if (target != null) {
                        ReminderBell(target.first, target.second, target.third, Modifier.align(Alignment.TopEnd).padding(6.dp))
                    }
                }
            }
        }
    }
}
