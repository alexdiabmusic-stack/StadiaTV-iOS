package com.nuvio.app.features.reminders

/** One reminder notification to be shown on a calendar day, at the same morning hour as episode release notifications. */
internal data class ReminderNotification(
    val id: String,
    val title: String,
    val body: String,
    /** The local calendar date (yyyy-mm-dd) it appears on. */
    val fireDateIso: String,
    val deepLinkUrl: String,
    val backdropUrl: String? = null,
)

/**
 * The device's own scheduler for reminder notifications (Android WorkManager, iOS UserNotifications). It is separate from the
 * episode release notifications, which clear and rebuild their own set whenever they refresh: a reminder is never lost to that.
 * Permission is the existing notification permission ([com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform]).
 */
internal expect object ReleaseReminderPlatform {
    /** Makes the scheduled reminder notifications exactly [items]; ones scheduled before and not in it are removed. Past dates are skipped. */
    suspend fun replaceAll(items: List<ReminderNotification>)

    /** A notification now, for a confirmation that arrives while the app is open. */
    suspend fun showNow(item: ReminderNotification)

    suspend fun cancelAll()
}
