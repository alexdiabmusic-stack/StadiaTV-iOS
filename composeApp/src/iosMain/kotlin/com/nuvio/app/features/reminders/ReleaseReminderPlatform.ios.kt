package com.nuvio.app.features.reminders

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

internal actual object ReleaseReminderPlatform {
    private const val idsKey = "release_reminder_scheduled_ids"
    private const val notifyHour = 9L
    private const val maxScheduled = 50

    actual suspend fun replaceAll(items: List<ReminderNotification>) {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        val previous = tracked()
        if (previous.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(previous)
        val now = NSDate().timeIntervalSince1970
        val scheduled = mutableListOf<String>()
        items.distinctBy { it.id }
            .mapNotNull { item ->
                val components = components(item.fireDateIso) ?: return@mapNotNull null
                val date = NSCalendar.currentCalendar.dateFromComponents(components) ?: return@mapNotNull null
                if (date.timeIntervalSince1970 <= now) null else Triple(item, components, date.timeIntervalSince1970)
            }
            .sortedBy { it.third }
            .take(maxScheduled)
            .forEach { (item, components, _) ->
                val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(dateComponents = components, repeats = false)
                if (add(UNNotificationRequest.requestWithIdentifier(item.id, content(item), trigger))) scheduled += item.id
            }
        NSUserDefaults.standardUserDefaults.setObject(scheduled.joinToString("|"), forKey = idsKey)
    }

    actual suspend fun showNow(item: ReminderNotification) {
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(timeInterval = 1.0, repeats = false)
        add(UNNotificationRequest.requestWithIdentifier(item.id, content(item), trigger))
    }

    actual suspend fun cancelAll() {
        val ids = tracked()
        if (ids.isNotEmpty()) UNUserNotificationCenter.currentNotificationCenter().removePendingNotificationRequestsWithIdentifiers(ids)
        NSUserDefaults.standardUserDefaults.removeObjectForKey(idsKey)
    }

    private fun tracked(): List<String> =
        NSUserDefaults.standardUserDefaults.stringForKey(idsKey)?.split('|')?.filter { it.isNotBlank() }.orEmpty()

    // Tapping it opens the title's page, through the same `deeplink` key every notification of the app uses.
    private fun content(item: ReminderNotification) = UNMutableNotificationContent().apply {
        setTitle(item.title)
        setBody(item.body)
        setUserInfo(mapOf("deeplink" to item.deepLinkUrl))
    }

    private suspend fun add(request: UNNotificationRequest): Boolean = suspendCancellableCoroutine { continuation ->
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request) { error -> continuation.resume(error == null) }
    }

    private fun components(iso: String): NSDateComponents? {
        val p = iso.split('-')
        if (p.size != 3) return null
        val year = p[0].toLongOrNull() ?: return null
        val month = p[1].toLongOrNull() ?: return null
        val day = p[2].toLongOrNull() ?: return null
        return NSDateComponents().apply {
            this.year = year; this.month = month; this.day = day; this.hour = notifyHour; this.minute = 0; this.second = 0
            this.calendar = NSCalendar.currentCalendar
            setTimeZone(NSCalendar.currentCalendar.timeZone)
        }
    }
}
