package com.nuvio.app.features.homeengine

import com.nuvio.app.features.discovery.IsoDates

/** Parts of the day used as a soft ranking signal (spec 15). */
enum class DayPart { Morning, Daytime, Evening, LateNight;
    companion object {
        /** 6-11 morning, 11-17 daytime, 17-22 evening, 22-6 late night. */
        fun of(hour: Int): DayPart = when (hour) {
            in 6..10 -> Morning
            in 11..16 -> Daytime
            in 17..21 -> Evening
            else -> LateNight
        }
    }
}

/**
 * The moment Home is composed for: the viewer's local date and hour (never the server's), and a seed that keeps
 * exploration and rotation reproducible for a profile, a day and a refresh generation (spec 5.7, 16).
 */
data class HomeContext(
    /** Local ISO date, "2026-12-20". */
    val date: String,
    /** Local hour 0..23. */
    val hour: Int,
    /** ISO day of week 1 (Monday) .. 7 (Sunday). */
    val dayOfWeek: Int,
    val region: String = "US",
    /** Bumped by a deliberate refresh; same generation = same exploration picks. */
    val generation: Int = 0,
) {
    val month: Int get() = date.substring(5, 7).toInt()
    val day: Int get() = date.substring(8, 10).toInt()
    val year: Int get() = date.take(4).toInt()
    val dayPart: DayPart get() = DayPart.of(hour)
    /** Friday evening through Sunday. */
    val weekend: Boolean get() = dayOfWeek == 6 || dayOfWeek == 7 || (dayOfWeek == 5 && hour >= 17)
    val epochDay: Long get() = IsoDates.epochDay(date) ?: 0L

    companion object {
        /** Day of week for an ISO date (1 = Monday). 1970-01-01 was a Thursday. */
        fun dayOfWeek(isoDate: String): Int {
            val day = IsoDates.epochDay(isoDate) ?: return 1
            return (((day + 3) % 7 + 7) % 7 + 1).toInt()
        }

        fun of(isoDate: String, hour: Int, region: String = "US", generation: Int = 0) =
            HomeContext(isoDate, hour.coerceIn(0, 23), dayOfWeek(isoDate), region, generation)
    }
}

/**
 * One seasonal occasion with a relevance ramp. [points] are (day offset from the anchor date, relevance 0..1) pairs;
 * relevance between points is interpolated and is 0 outside the first and last point. An anchor is a month/day in the
 * year (Christmas = 12-25), so the same definition works every year without hard-coded month checks across views.
 */
data class SeasonalEvent(
    val id: String,
    val anchorMonth: Int,
    val anchorDay: Int,
    val points: List<Pair<Int, Double>>,
    /** Regions the event applies to; empty = everywhere. */
    val regions: Set<String> = emptySet(),
) {
    fun relevance(context: HomeContext): Double {
        if (regions.isNotEmpty() && context.region !in regions) return 0.0
        val today = context.epochDay
        // The anchor in this year, last year and next year, so ramps that cross the new year work (Christmas into January).
        return listOf(context.year - 1, context.year, context.year + 1).maxOf { y ->
            val anchor = IsoDates.epochDay("$y-${anchorMonth.pad()}-${anchorDay.pad()}") ?: return@maxOf 0.0
            interpolate((today - anchor).toInt())
        }
    }

    private fun interpolate(offset: Int): Double {
        if (points.isEmpty() || offset < points.first().first || offset > points.last().first) return 0.0
        for (i in 0 until points.size - 1) {
            val (d0, v0) = points[i]
            val (d1, v1) = points[i + 1]
            if (offset in d0..d1) return if (d1 == d0) v1 else v0 + (v1 - v0) * (offset - d0).toDouble() / (d1 - d0)
        }
        return points.last().second
    }

    private fun Int.pad() = toString().padStart(2, '0')
}

/**
 * The configurable calendar (spec 14). Ramps follow the spec: Christmas begins occasionally on Nov 15, is strong from Dec 1,
 * peaks Dec 15-25, fades Dec 26 - Jan 2 and is gone from Jan 3. Event ids are what row definitions reference.
 */
object SeasonalCalendar {
    val events: List<SeasonalEvent> = listOf(
        // Anchor Dec 25. Nov 15 = -40, Dec 1 = -24, Dec 15 = -10, Jan 2 = +8.
        SeasonalEvent("christmas", 12, 25, listOf(-40 to 0.25, -24 to 0.7, -10 to 1.0, 0 to 1.0, 1 to 0.6, 8 to 0.15)),
        // Anchor Oct 31. Oct 1 = -30, Nov 2 = +2.
        SeasonalEvent("halloween", 10, 31, listOf(-30 to 0.45, -14 to 0.8, -7 to 1.0, 0 to 1.0, 2 to 0.3)),
        // Anchor Feb 14: Feb 1 .. Feb 15.
        SeasonalEvent("valentines", 2, 14, listOf(-13 to 0.5, -5 to 0.9, 0 to 1.0, 1 to 0.4)),
        // Jan 1 .. Jan 20.
        SeasonalEvent("fresh-starts", 1, 1, listOf(0 to 0.8, 10 to 0.7, 19 to 0.3)),
        // Oscars season (ceremony early-mid March): mid January to mid March.
        SeasonalEvent("awards", 3, 10, listOf(-55 to 0.3, -30 to 0.6, 0 to 0.9, 4 to 0.3)),
        // March-April.
        SeasonalEvent("spring-break", 3, 15, listOf(-14 to 0.5, 0 to 0.7, 30 to 0.6, 46 to 0.2)),
        // May - August (anchor Jul 1: May 1 = -61, Aug 31 = +61).
        SeasonalEvent("summer", 7, 1, listOf(-61 to 0.4, -30 to 0.7, 0 to 0.8, 45 to 0.7, 61 to 0.3)),
        // Late August - September (anchor Sep 1).
        SeasonalEvent("back-to-school", 9, 1, listOf(-14 to 0.6, 0 to 0.8, 21 to 0.5, 29 to 0.2)),
        // September - November (anchor Oct 15).
        SeasonalEvent("autumn", 10, 15, listOf(-44 to 0.4, -20 to 0.6, 20 to 0.6, 46 to 0.3)),
        // December - February (anchor Jan 15).
        SeasonalEvent("winter", 1, 15, listOf(-45 to 0.4, 0 to 0.6, 44 to 0.3)),
        // Late November family gatherings (US Thanksgiving, Canadian in October handled by region).
        SeasonalEvent("family-gatherings", 11, 26, listOf(-12 to 0.4, 0 to 0.7, 4 to 0.2), regions = setOf("US")),
        SeasonalEvent("family-gatherings-ca", 10, 12, listOf(-10 to 0.4, 0 to 0.7, 3 to 0.2), regions = setOf("CA")),
    )

    private val byId = events.associateBy { it.id }

    fun relevance(eventId: String, context: HomeContext): Double = byId[eventId]?.relevance(context) ?: 0.0

    /** The strongest of a definition's events right now; 0 when none is in season. */
    fun relevance(eventIds: Set<String>, context: HomeContext): Double = eventIds.maxOfOrNull { relevance(it, context) } ?: 0.0

    /** Every event with a non-zero relevance today, strongest first (diagnostics and tests). */
    fun active(context: HomeContext): List<Pair<String, Double>> =
        events.map { it.id to it.relevance(context) }.filter { it.second > 0.0 }.sortedByDescending { it.second }
}

/**
 * Soft time-of-day and weekend lifts (spec 15). Never strong enough to outweigh taste: at most +0.08 on a row score, and
 * a profile's own day-part habits (learned from its viewing times) take over once there is enough history.
 */
object DayPartAffinity {
    fun lift(definition: HomeRowDefinition, context: HomeContext, habits: Map<DayPart, Double> = emptyMap()): Double {
        var lift = 0.0
        if (context.dayPart in definition.context.dayParts) lift += 0.05
        if (definition.context.weekend && context.weekend) lift += 0.05
        // Learned habit: how much more this profile watches the row's genres at this part of the day than on average.
        lift += (habits[context.dayPart] ?: 0.0).coerceIn(0.0, 0.03)
        return lift.coerceAtMost(0.08)
    }
}
