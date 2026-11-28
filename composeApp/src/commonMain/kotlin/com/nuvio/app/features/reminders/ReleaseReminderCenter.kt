package com.nuvio.app.features.reminders

import com.nuvio.app.core.deeplink.buildMetaDeepLinkUrl
import com.nuvio.app.features.discovery.IsoDates
import com.nuvio.app.features.discovery.ReleaseKind
import com.nuvio.app.features.discovery.ReleaseReminder
import com.nuvio.app.features.discovery.ReminderAction
import com.nuvio.app.features.discovery.ReminderEngine
import com.nuvio.app.features.discovery.ReminderPlanner
import com.nuvio.app.features.discovery.ReminderStage
import com.nuvio.app.features.discovery.ReminderStore
import com.nuvio.app.features.downloads.CoreKeyValueStateStore
import com.nuvio.app.features.home.DigitalAvailability
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.recommendations.TmdbRecommendationData
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.reminder_notif_available
import nuvio.composeapp.generated.resources.reminder_notif_soon_digital
import nuvio.composeapp.generated.resources.reminder_notif_soon_episode
import nuvio.composeapp.generated.resources.reminder_notif_soon_season
import nuvio.composeapp.generated.resources.reminder_notif_soon_theatrical
import nuvio.composeapp.generated.resources.reminder_notif_today_digital
import nuvio.composeapp.generated.resources.reminder_notif_today_episode
import nuvio.composeapp.generated.resources.reminder_notif_today_season
import nuvio.composeapp.generated.resources.reminder_notif_today_theatrical
import org.jetbrains.compose.resources.getString

/** The title a reminder is for. */
internal data class ReminderTarget(
    val type: String,
    val id: String,
    val title: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
)

internal enum class ReminderResult { SET_WITH_ALERTS, SET_WITHOUT_ALERTS }

/**
 * "Remind me" for a release: kept per profile on the device, scheduled with the device's own notification scheduler, and honest
 * about what a date means. A date produces "tomorrow" and "today" notifications that say only that a release is scheduled; only a
 * confirmed listing (the title can really be streamed, rented or bought) produces "now available", and that is only checked for
 * films, where such a listing exists.
 */
internal object ReleaseReminderCenter {
    private val store by lazy { ReminderStore(CoreKeyValueStateStore) }
    private val _version = MutableStateFlow(0L)

    /** Moves whenever a reminder is added, removed or changes stage, so screens showing reminders update. */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun mediaKey(type: String, id: String) = "${type.lowercase()}:$id"

    fun reminders(profileId: Int): List<ReleaseReminder> = store.all(profileId).sortedBy { it.releaseDateIso ?: "9999" }

    fun isReminded(profileId: Int, type: String, id: String, kind: ReleaseKind): Boolean =
        store.all(profileId).any { it.mediaKey == mediaKey(type, id) && it.kind == kind }

    suspend fun set(profileId: Int, target: ReminderTarget, kind: ReleaseKind, releaseDateIso: String): ReminderResult {
        store.add(
            ReleaseReminder(
                profileId = profileId, mediaKey = mediaKey(target.type, target.id), kind = kind,
                releaseDateMs = IsoDates.toEpochMs(releaseDateIso), releaseDateIso = releaseDateIso,
                title = target.title, type = target.type, id = target.id, posterUrl = target.posterUrl, backdropUrl = target.backdropUrl,
            ),
        )
        _version.value = _version.value + 1
        val allowed = runCatching { EpisodeReleaseNotificationPlatform.notificationsAuthorized() || EpisodeReleaseNotificationPlatform.requestAuthorization() }
            .getOrDefault(false)
        reschedule(profileId)
        return if (allowed) ReminderResult.SET_WITH_ALERTS else ReminderResult.SET_WITHOUT_ALERTS
    }

    suspend fun cancel(profileId: Int, type: String, id: String, kind: ReleaseKind) {
        store.cancel(profileId, mediaKey(type, id), kind)
        _version.value = _version.value + 1
        reschedule(profileId)
    }

    /** Sets up the notifications this profile's reminders need, replacing whatever was scheduled before (another profile's included). */
    suspend fun reschedule(profileId: Int) {
        val today = CurrentDateProvider.todayIsoDate()
        val items = store.all(profileId).flatMap { reminder ->
            ReminderPlanner.plan(reminder, today).map { planned ->
                ReminderNotification(
                    id = planned.id,
                    title = reminder.title.ifBlank { reminder.id },
                    body = body(reminder.kind, planned.stage),
                    fireDateIso = planned.fireDateIso,
                    deepLinkUrl = buildMetaDeepLinkUrl(reminder.type, reminder.id),
                    backdropUrl = reminder.backdropUrl,
                )
            }
        }
        runCatching { ReleaseReminderPlatform.replaceAll(items) }
    }

    /**
     * Called when the app opens or a profile is chosen: stages whose day has gone are recorded as delivered, a film whose date has come
     * is checked for a confirmed listing (and the viewer told, once, if it is there), reminders long past are dropped, and the
     * schedule is rebuilt.
     */
    suspend fun onAppOpened(profileId: Int, nowMs: Long) {
        val today = CurrentDateProvider.todayIsoDate()
        for (reminder in store.all(profileId)) {
            ReminderPlanner.deliveredStages(reminder, today).forEach { stage ->
                store.markNotified(profileId, reminder.mediaKey, reminder.kind, stage)
            }
            val current = store.all(profileId).firstOrNull { it.mediaKey == reminder.mediaKey && it.kind == reminder.kind } ?: continue
            val confirmed = ReminderPlanner.shouldCheckAvailability(current, nowMs) && listingConfirmed(current)
            val action = ReminderEngine.next(current, nowMs, availabilityConfirmed = confirmed)
            if (action is ReminderAction.Notify && action.stage == ReminderStage.AVAILABLE_CONFIRMED) {
                store.markNotified(profileId, current.mediaKey, current.kind, ReminderStage.AVAILABLE_CONFIRMED)
                runCatching {
                    ReleaseReminderPlatform.showNow(
                        ReminderNotification(
                            id = "${ReminderPlanner.id(current, ReminderStage.AVAILABLE_CONFIRMED)}", title = current.title.ifBlank { current.id },
                            body = getString(Res.string.reminder_notif_available), fireDateIso = today,
                            deepLinkUrl = buildMetaDeepLinkUrl(current.type, current.id), backdropUrl = current.backdropUrl,
                        ),
                    )
                }
            }
            // Long past and nothing more to tell: it leaves the list.
            val ended = current.releaseDateIso?.let { IsoDates.epochDay(it) }?.let { it < (IsoDates.epochDay(today) ?: 0L) - 14 } == true
            if (ended) store.cancel(profileId, current.mediaKey, current.kind)
        }
        _version.value = _version.value + 1
        reschedule(profileId)
    }

    /** A real listing to stream, rent or buy exists. Only films can be asked; for a series a date is all there is. */
    private suspend fun listingConfirmed(reminder: ReleaseReminder): Boolean {
        if (reminder.kind != ReleaseKind.DIGITAL || !reminder.type.equals("movie", ignoreCase = true)) return false
        val tmdbId = runCatching { TmdbRecommendationData.tmdbId("movie", reminder.id) }.getOrNull() ?: return false
        return runCatching { DigitalAvailability.check("movie", tmdbId) != null }.getOrDefault(false)
    }

    private suspend fun body(kind: ReleaseKind, stage: ReminderStage): String {
        val soon = stage == ReminderStage.DATE_APPROACHING
        return getString(
            when (kind) {
                ReleaseKind.THEATRICAL -> if (soon) Res.string.reminder_notif_soon_theatrical else Res.string.reminder_notif_today_theatrical
                ReleaseKind.SEASON -> if (soon) Res.string.reminder_notif_soon_season else Res.string.reminder_notif_today_season
                ReleaseKind.EPISODE -> if (soon) Res.string.reminder_notif_soon_episode else Res.string.reminder_notif_today_episode
                else -> if (soon) Res.string.reminder_notif_soon_digital else Res.string.reminder_notif_today_digital
            },
        )
    }
}
