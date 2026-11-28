package com.nuvio.app.features.reminders

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.settings.AppIconPlatform
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal actual object ReleaseReminderPlatform {
    private const val preferencesName = "nuvio_release_reminders_platform"
    private const val idsKey = "scheduled_ids"
    private const val workTag = "release_reminders"
    private const val notifyHour = 9
    private const val maxScheduled = 60

    @Volatile
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual suspend fun replaceAll(items: List<ReminderNotification>) {
        val context = appContext ?: return
        val work = WorkManager.getInstance(context)
        tracked(context).forEach { work.cancelUniqueWork(workName(it)) }
        val now = System.currentTimeMillis()
        val scheduled = linkedSetOf<String>()
        items.distinctBy { it.id }
            .mapNotNull { item -> triggerAt(item.fireDateIso)?.takeIf { it > now }?.let { item to it } }
            .sortedBy { it.second }
            .take(maxScheduled)
            .forEach { (item, at) ->
                val data = Data.Builder()
                    .putString("id", item.id).putString("title", item.title).putString("body", item.body)
                    .putString("deeplink", item.deepLinkUrl)
                    .build()
                val request = OneTimeWorkRequestBuilder<ReleaseReminderWorker>()
                    .setInitialDelay(at - now, TimeUnit.MILLISECONDS)
                    .setInputData(data)
                    .addTag(workTag)
                    .build()
                work.enqueueUniqueWork(workName(item.id), ExistingWorkPolicy.REPLACE, request)
                scheduled += item.id
            }
        preferences(context).edit().putStringSet(idsKey, scheduled).apply()
    }

    actual suspend fun showNow(item: ReminderNotification) {
        val context = appContext ?: return
        post(context, item.id, item.title, item.body, item.deepLinkUrl)
    }

    actual suspend fun cancelAll() {
        val context = appContext ?: return
        WorkManager.getInstance(context).cancelAllWorkByTag(workTag)
        preferences(context).edit().remove(idsKey).apply()
    }

    /** Shows the notification, if the app is allowed to. Used by the scheduled work and by [showNow]. */
    internal fun post(context: Context, id: String, title: String, body: String, deepLink: String) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val launch = Intent().apply {
            component = AppIconPlatform.currentLauncherComponent(context)
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse(deepLink)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val requestCode = kotlin.math.abs(id.hashCode())
        val pending = android.app.PendingIntent.getActivity(
            context, requestCode, launch, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, EpisodeReleaseNotificationPlatform.channelId)
            .setSmallIcon(com.nuvio.app.R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(requestCode, notification) }
    }

    private fun workName(id: String) = "release-reminder:$id"

    private fun preferences(context: Context) = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    private fun tracked(context: Context): Set<String> = preferences(context).getStringSet(idsKey, emptySet()).orEmpty().toSet()

    private fun triggerAt(dateIso: String): Long? = runCatching {
        LocalDate.parse(dateIso).atTime(notifyHour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

/** Shows a scheduled reminder when its day arrives. */
class ReleaseReminderWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result {
        val data = inputData
        val id = data.getString("id") ?: return Result.success()
        runCatching {
            ReleaseReminderPlatform.post(
                applicationContext, id, data.getString("title").orEmpty(), data.getString("body").orEmpty(), data.getString("deeplink").orEmpty(),
            )
        }
        return Result.success()
    }
}
