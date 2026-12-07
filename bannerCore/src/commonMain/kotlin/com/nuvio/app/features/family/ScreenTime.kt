package com.nuvio.app.features.family

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The household-local moment a screen-time decision is made for. Built from the trusted clock, never the raw device clock. */
data class LocalMoment(
    val epochMs: Long,
    /** yyyy-MM-dd in the household's time zone. */
    val date: String,
    /** Monday = 0 … Sunday = 6. */
    val dayIndex: Int,
    val minuteOfDay: Int,
) {
    companion object {
        fun of(epochMs: Long, timeZone: String): LocalMoment {
            val zone = runCatching { TimeZone.of(timeZone) }.getOrElse { TimeZone.currentSystemDefault() }
            val local = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone)
            return LocalMoment(
                epochMs = epochMs,
                date = local.date.toString(),
                dayIndex = local.date.dayOfWeek.ordinal,
                minuteOfDay = local.hour * 60 + local.minute,
            )
        }

        /** Monday of the week that holds [date], for weekly allowances. */
        fun weekStart(date: String): String {
            val d = LocalDate.parse(date)
            return LocalDate.fromEpochDays(d.toEpochDays() - (d.dayOfWeek.ordinal - DayOfWeek.MONDAY.ordinal)).toString()
        }
    }
}

/** Usage that counts against a profile's allowances, summed across devices (server totals plus this device's unsent time). */
@Serializable
data class UsageTotals(
    val todaySeconds: Long = 0,
    val weekSeconds: Long = 0,
    val todayEducationalSeconds: Long = 0,
    /** Minutes parents added today. */
    val grantedMinutesToday: Int = 0,
    /** Seconds watched without a break of [ViewingSchedule.breakMinutes]. */
    val continuousSeconds: Long = 0,
    /** Episodes played back to back in this sitting. */
    val consecutiveEpisodes: Int = 0,
    /** A parent paused viewing for this profile until this time (epoch ms), or indefinitely when [pausedIndefinitely]. */
    val pausedUntilMs: Long? = null,
    val pausedIndefinitely: Boolean = false,
    /** Grace already used today (seconds); the grace allowance can be used once a day only. */
    val graceUsedSeconds: Long = 0,
    /** Downtime switched on remotely until this time. */
    val downtimeUntilMs: Long? = null,
)

/** A warning the player shows before time runs out. */
enum class TimeWarning(val minutes: Int) { FifteenMinutes(15), FiveMinutes(5), OneMinute(1) }

data class ScreenTimeStatus(
    val allowed: Boolean,
    val reason: ReasonCode? = null,
    /** Seconds left today across every limit that applies (null = no limit). */
    val remainingSeconds: Long? = null,
    /** When viewing becomes possible again, minutes after local midnight (may be tomorrow's: see [availableTomorrow]). */
    val nextAvailableMinute: Int? = null,
    val availableTomorrow: Boolean = false,
    val warning: TimeWarning? = null,
    /** Seconds of finish-the-episode grace still available (only when [allowed] is false and an episode is running). */
    val graceSeconds: Long = 0,
)

/**
 * Turns a schedule, the household-local moment and the usage totals into a decision. Pure: the caller supplies time and usage,
 * so it is testable across time zones, daylight-saving changes and clock edits.
 *
 * Rules:
 * - a parent pause or remote downtime stops viewing at once;
 * - outside every viewing window, before morning or after bedtime, viewing is not allowed (event exceptions with
 *   [OverrideKind.Schedule] lift this for that event only);
 * - otherwise the remaining time is the smallest of the daily allowance (plus parent grants), the weekly allowance and the
 *   continuous-viewing limit;
 * - finish-the-episode grace is offered once a day, for at most [ViewingSchedule.finishEpisodeGraceMinutes] in total.
 */
object ScreenTimeEngine {
    fun allowanceFor(schedule: ViewingSchedule, moment: LocalMoment): DayAllowance =
        if (moment.date in schedule.holidayDates && schedule.holidayAllowance != null) schedule.holidayAllowance
        else schedule.days.getOrNull(moment.dayIndex) ?: DayAllowance()

    fun status(
        schedule: ViewingSchedule,
        moment: LocalMoment,
        usage: UsageTotals,
        playingEpisode: Boolean = false,
        educational: Boolean = false,
        exception: ContentApproval? = null,
    ): ScreenTimeStatus {
        val now = moment.epochMs
        if (usage.pausedIndefinitely || (usage.pausedUntilMs != null && now < usage.pausedUntilMs)) {
            return ScreenTimeStatus(false, ReasonCode.ParentPaused)
        }
        if (usage.downtimeUntilMs != null && now < usage.downtimeUntilMs) {
            return ScreenTimeStatus(false, ReasonCode.Downtime)
        }
        if (!schedule.enabled) return ScreenTimeStatus(true)
        val bypassSchedule = exception?.overrides?.contains(OverrideKind.Schedule) == true && exception.isActive(now)
        val bypassAllowance = exception?.overrides?.contains(OverrideKind.Allowance) == true && exception.isActive(now)
        val day = allowanceFor(schedule, moment)
        val minute = moment.minuteOfDay

        if (!bypassSchedule) {
            schedule.morningMinute?.let { morning ->
                if (minute < morning) return ScreenTimeStatus(false, ReasonCode.BeforeMorning, nextAvailableMinute = morning)
            }
            schedule.bedtimeMinute?.let { bed ->
                val morning = schedule.morningMinute ?: 0
                // Bedtime after midnight (e.g. 00:30) applies to the small hours; otherwise from bedtime to midnight.
                val inBedtime = if (bed >= morning) minute >= bed else minute in bed until morning
                if (inBedtime) return ScreenTimeStatus(false, ReasonCode.Bedtime, nextAvailableMinute = morning, availableTomorrow = bed >= morning)
            }
            if (day.windows.isNotEmpty() && day.windows.none { inWindow(minute, it) }) {
                val next = day.windows.map { it.startMinute }.filter { it > minute }.minOrNull()
                return ScreenTimeStatus(false, ReasonCode.OutsideWindow, nextAvailableMinute = next ?: day.windows.minOf { it.startMinute }, availableTomorrow = next == null)
            }
        }

        val limits = mutableListOf<Long>()
        if (!bypassAllowance) {
            day.minutes?.let { m ->
                val extra = usage.grantedMinutesToday + (exception?.extraMinutes ?: 0)
                val counted = if (educational && schedule.educationalMinutes != null) 0 else usage.todaySeconds
                limits += (m + extra) * 60L - counted
            }
            if (educational) schedule.educationalMinutes?.let { limits += it * 60L - usage.todayEducationalSeconds }
            schedule.weeklyMinutes?.let { limits += it * 60L - usage.weekSeconds }
        }
        val continuousLeft = schedule.maxContinuousMinutes?.let { it * 60L - usage.continuousSeconds }
        if (continuousLeft != null && continuousLeft <= 0) {
            return ScreenTimeStatus(false, ReasonCode.BreakNeeded, remainingSeconds = 0, nextAvailableMinute = (minute + schedule.breakMinutes) % 1440)
        }
        schedule.maxConsecutiveEpisodes?.let { max ->
            if (playingEpisode && usage.consecutiveEpisodes >= max) return ScreenTimeStatus(false, ReasonCode.EpisodeLimit, remainingSeconds = 0)
        }
        // Time left before the next window closes or bedtime starts.
        if (!bypassSchedule) {
            val windowEnd = day.windows.firstOrNull { inWindow(minute, it) }?.let { minutesUntil(minute, it.endMinute) }
            val bedEnd = schedule.bedtimeMinute?.let { minutesUntil(minute, it) }
            listOfNotNull(windowEnd, bedEnd).minOrNull()?.let { limits += it * 60L }
        }
        continuousLeft?.let { limits += it }
        val remaining = limits.minOrNull()
        if (remaining != null && remaining <= 0) {
            val graceTotal = schedule.finishEpisodeGraceMinutes * 60L
            val grace = if (playingEpisode) (graceTotal - usage.graceUsedSeconds).coerceAtLeast(0) else 0
            return ScreenTimeStatus(false, ReasonCode.AllowanceExhausted, remainingSeconds = 0, graceSeconds = grace, availableTomorrow = true)
        }
        val warning = remaining?.let { r ->
            when {
                r <= 60 -> TimeWarning.OneMinute
                r <= 5 * 60 -> TimeWarning.FiveMinutes
                r <= 15 * 60 -> TimeWarning.FifteenMinutes
                else -> null
            }
        }
        return ScreenTimeStatus(true, remainingSeconds = remaining, warning = warning)
    }

    private fun inWindow(minute: Int, w: ViewingWindow): Boolean =
        if (w.endMinute > w.startMinute) minute in w.startMinute until w.endMinute
        else minute >= w.startMinute || minute < w.endMinute

    private fun minutesUntil(from: Int, to: Int): Int = if (to > from) to - from else to + 1440 - from
}

/**
 * The clock screen time uses. It starts from the family server's time and moves forward with the device's monotonic clock, so
 * changing the device's date or time zone does not give back time. Without a server answer it falls back to the device clock
 * but never lets time run backwards past the last trusted reading (stored by the host).
 */
class TrustedClock(
    private val systemNowMs: () -> Long,
    private val monotonicMs: () -> Long,
) {
    private var anchorServerMs: Long? = null
    private var anchorMonotonicMs: Long = 0
    var lastTrustedMs: Long = 0
        private set

    /** Records the server's time. */
    fun sync(serverNowMs: Long) {
        anchorServerMs = serverNowMs
        anchorMonotonicMs = monotonicMs()
        lastTrustedMs = maxOf(lastTrustedMs, serverNowMs)
    }

    /** Restores the highest time seen before the app was closed. */
    fun restore(lastTrusted: Long) {
        lastTrustedMs = maxOf(lastTrustedMs, lastTrusted)
    }

    fun nowMs(): Long {
        val anchored = anchorServerMs?.let { it + (monotonicMs() - anchorMonotonicMs) }
        val now = anchored ?: maxOf(systemNowMs(), lastTrustedMs)
        lastTrustedMs = maxOf(lastTrustedMs, now)
        return now
    }

    /** True when the device clock disagrees with the server-anchored clock by more than two minutes. */
    fun deviceClockSuspicious(): Boolean {
        val anchored = anchorServerMs?.let { it + (monotonicMs() - anchorMonotonicMs) } ?: return false
        return kotlin.math.abs(systemNowMs() - anchored) > 120_000
    }
}
