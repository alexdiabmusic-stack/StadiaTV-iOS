package com.nuvio.app.features.reminders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.discovery.IsoDates
import com.nuvio.app.features.discovery.ReleaseKind
import com.nuvio.app.features.discovery.ReleaseLabel
import com.nuvio.app.features.discovery.ReleaseLabeler
import com.nuvio.app.features.discovery.UpcomingItem
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.reminder_kind_digital
import nuvio.composeapp.generated.resources.reminder_kind_episode
import nuvio.composeapp.generated.resources.reminder_kind_season
import nuvio.composeapp.generated.resources.reminder_kind_theatrical
import nuvio.composeapp.generated.resources.reminder_notifications_off
import nuvio.composeapp.generated.resources.reminder_releases_on
import nuvio.composeapp.generated.resources.reminder_remind_me
import nuvio.composeapp.generated.resources.reminder_remove
import nuvio.composeapp.generated.resources.reminder_set
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A release still to come for a title, with what a label about it may truthfully say. */
internal data class UpcomingRelease(val kind: ReleaseKind, val dateIso: String, val label: ReleaseLabel)

/**
 * The next release of a title that has not happened yet, from the metadata the app already has: a series' next unaired episode (a
 * new season when it is the first of one), or a film's release date when the metadata carries a full date. Nothing is invented for
 * a title whose metadata has no future date.
 */
internal fun upcomingReleaseOf(meta: MetaDetails, todayIso: String): UpcomingRelease? {
    val today = IsoDates.epochDay(todayIso) ?: return null
    val nowMs = today * 86_400_000L
    fun release(kind: ReleaseKind, iso: String): UpcomingRelease? {
        val date = iso.take(10)
        val day = IsoDates.epochDay(date) ?: return null
        if (day <= today) return null
        val label = ReleaseLabeler.label(UpcomingItem(ReleaseReminderCenter.mediaKey(meta.type, meta.id), kind, day * 86_400_000L), nowMs)
        return UpcomingRelease(kind, date, label)
    }
    if (meta.type.equals("movie", ignoreCase = true)) {
        return meta.releaseInfo?.takeIf { it.length >= 10 }?.let { release(ReleaseKind.THEATRICAL, it) }
    }
    val next = meta.videos
        .filter { (it.season ?: 0) > 0 && it.released != null && IsoDates.epochDay(it.released!!.take(10))?.let { d -> d > today } == true }
        .minByOrNull { it.released!!.take(10) } ?: return null
    return release(if ((next.episode ?: 0) <= 1) ReleaseKind.SEASON else ReleaseKind.EPISODE, next.released!!)
}

@Composable
private fun kindLabel(kind: ReleaseKind): String = stringResource(
    when (kind) {
        ReleaseKind.THEATRICAL -> Res.string.reminder_kind_theatrical
        ReleaseKind.SEASON -> Res.string.reminder_kind_season
        ReleaseKind.EPISODE -> Res.string.reminder_kind_episode
        else -> Res.string.reminder_kind_digital
    },
)

@Composable
internal fun rememberIsReminded(type: String, id: String, kind: ReleaseKind): Boolean {
    val version by ReleaseReminderCenter.version.collectAsStateWithLifecycle()
    return remember(version, type, id, kind) { ReleaseReminderCenter.isReminded(ProfileRepository.activeProfileId, type, id, kind) }
}

/** Sets or removes a reminder; says so when notifications are off, so a missing alert is never a surprise. */
@Composable
internal fun rememberReminderToggle(target: ReminderTarget, kind: ReleaseKind, releaseDateIso: String): () -> Unit {
    val scope = rememberCoroutineScope()
    val reminded = rememberIsReminded(target.type, target.id, kind)
    return {
        scope.launch {
            val profile = ProfileRepository.activeProfileId
            if (reminded) {
                ReleaseReminderCenter.cancel(profile, target.type, target.id, kind)
            } else if (ReleaseReminderCenter.set(profile, target, kind, releaseDateIso) == ReminderResult.SET_WITHOUT_ALERTS) {
                NuvioToastController.show(getString(Res.string.reminder_notifications_off), 4500L)
            }
        }
    }
}

/** A small round bell on a card. */
@Composable
internal fun ReminderBell(target: ReminderTarget, kind: ReleaseKind, releaseDateIso: String, modifier: Modifier = Modifier) {
    val reminded = rememberIsReminded(target.type, target.id, kind)
    val toggle = rememberReminderToggle(target, kind, releaseDateIso)
    val description = stringResource(if (reminded) Res.string.reminder_remove else Res.string.reminder_remind_me)
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f))
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = toggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (reminded) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** On a title that has a release coming: when, what kind of release it is, and a way to be reminded. */
@Composable
internal fun UpcomingReleaseChip(meta: MetaDetails, modifier: Modifier = Modifier) {
    val upcoming = remember(meta.id, meta.videos, meta.releaseInfo) {
        upcomingReleaseOf(meta, com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate())
    } ?: return
    if (!upcoming.label.upcoming || !upcoming.label.showWatchlistAndRemind) return
    val target = remember(meta.id) { ReminderTarget(meta.type, meta.id, meta.name, meta.poster, meta.background) }
    ReminderActionChip(
        target = target,
        kind = upcoming.kind,
        releaseDateIso = upcoming.dateIso,
        text = stringResource(Res.string.reminder_releases_on, kindLabel(upcoming.kind), formatReleaseDateForDisplay(upcoming.dateIso)),
        modifier = modifier,
    )
}

/** A pill saying what is coming and when, which sets or removes the reminder when pressed. */
@Composable
internal fun ReminderActionChip(
    target: ReminderTarget,
    kind: ReleaseKind,
    releaseDateIso: String,
    text: String,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    val reminded = rememberIsReminded(target.type, target.id, kind)
    val toggle = rememberReminderToggle(target, kind, releaseDateIso)
    val shape = RoundedCornerShape(20.dp)
    val tint = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface
    val action = stringResource(if (reminded) Res.string.reminder_set else Res.string.reminder_remind_me)
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(tint.copy(alpha = if (reminded) 0.22f else 0.1f))
            .border(BorderStroke(1.dp, tint.copy(alpha = if (reminded) 0.5f else 0.18f)), shape)
            .semantics { contentDescription = "$text. $action" }
            .clickable(role = Role.Button, onClick = toggle)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (reminded) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            contentDescription = null, tint = tint, modifier = Modifier.size(18.dp),
        )
        Text(text = text, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(text = "·  $action", color = tint.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
