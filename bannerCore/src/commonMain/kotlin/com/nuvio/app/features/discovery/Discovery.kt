package com.nuvio.app.features.discovery

import com.nuvio.app.features.playback.PlaybackStateStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

// 4.2 Microgenres -------------------------------------------------------------------------------------------------------

data class Microgenre(
    val id: String,
    val title: String,
    val description: String,
    val types: Set<SearchMediaType>,
    val genreNames: List<String>,
    val keywords: List<String> = emptyList(),
    val exclusions: List<String> = emptyList(),
    val minResults: Int = 12,
    /** Months (1-12) when this is especially relevant; empty means all year. */
    val seasonalMonths: Set<Int> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    /** A rating floor (with a vote count behind it), for the categories whose point is quality. */
    val minRating: Double? = null,
)

object MicrogenreCatalog {
    val all: List<Microgenre> = listOf(
        Microgenre("mind-bending-scifi", "Mind-Bending Science Fiction", "Reality-twisting stories that stay with you.", setOf(SearchMediaType.MOVIE, SearchMediaType.SERIES), listOf("Science Fiction"), listOf("mind-bending")),
        Microgenre("dark-crime-thrillers", "Dark Crime Thrillers", "Tense, morally grey crime stories.", setOf(SearchMediaType.MOVIE, SearchMediaType.SERIES), listOf("Crime", "Thriller"), listOf("dark")),
        Microgenre("cozy-small-town-romance", "Cozy Small-Town Romance", "Warm, gentle love stories.", setOf(SearchMediaType.MOVIE), listOf("Romance"), listOf("cozy", "small town"), seasonalMonths = setOf(11, 12, 2)),
        Microgenre("clever-heists", "Clever Heist Movies", "Elaborate plans and bigger twists.", setOf(SearchMediaType.MOVIE), listOf("Crime"), listOf("heist")),
        Microgenre("workplace-comedies", "Workplace Comedies", "Office life, only funnier.", setOf(SearchMediaType.SERIES), listOf("Comedy"), listOf("workplace")),
        Microgenre("emotional-scifi", "Emotional Science Fiction", "Big ideas with a human heart.", setOf(SearchMediaType.MOVIE), listOf("Science Fiction", "Drama")),
        Microgenre("atmospheric-mystery-series", "Atmospheric Mystery Series", "Slow-burn, moody whodunits.", setOf(SearchMediaType.SERIES), listOf("Mystery"), listOf("atmospheric")),
        Microgenre("well-rated-2000s-thrillers", "Well-Rated 2000s Thrillers", "Thrillers from 2000 to 2009 that viewers rated well.", setOf(SearchMediaType.MOVIE), listOf("Thriller"), yearFrom = 2000, yearTo = 2009, minRating = 6.8),
        Microgenre("feel-good-escapes", "Feel-Good Escapes", "Easy, uplifting watches.", setOf(SearchMediaType.MOVIE, SearchMediaType.SERIES), listOf("Comedy", "Adventure"), listOf("feel-good")),
        Microgenre("political-suspense", "Political Suspense", "Power, secrets and consequences.", setOf(SearchMediaType.MOVIE, SearchMediaType.SERIES), listOf("Thriller", "Drama"), listOf("politics")),
    )

    fun find(id: String): Microgenre? = all.firstOrNull { it.id == id }

    /** A category as a search: the same pipeline that answers a described query answers it (see [SmartSearch]). */
    fun search(def: Microgenre, type: SearchMediaType? = null): ParsedSearch {
        val chips = buildList {
            add(SearchChip("mg:${def.id}", ChipKind.GENRE, def.title))
        }
        return ParsedSearch(
            raw = def.title,
            mediaType = type ?: def.types.singleOrNull(),
            genres = def.genreNames,
            keywords = def.keywords,
            yearFrom = def.yearFrom,
            yearTo = def.yearTo,
            minRating = def.minRating,
            chips = chips,
        )
    }

    /**
     * How much a profile's taste leans towards each category, 0 to 1: the average weight it gives the category's genres. Nothing
     * is claimed for a genre it has no weight for.
     */
    fun affinities(tasteGenres: Map<Int, Double>, defs: List<Microgenre> = all): Map<String, Double> {
        if (tasteGenres.isEmpty()) return emptyMap()
        val top = tasteGenres.values.maxOrNull()?.takeIf { it > 0.0 } ?: return emptyMap()
        return defs.associate { def ->
            val ids = SearchQueryParser.genreIdsFor(def.genreNames, SearchMediaType.MOVIE)
            def.id to (if (ids.isEmpty()) 0.0 else ids.map { (tasteGenres[it] ?: 0.0) / top }.average())
        }
    }

    /**
     * Which categories to show, best first. A category with too few real results is hidden, never padded. Personal taste leads
     * and a seasonal match gets a lift; everything above the result threshold stays reachable.
     */
    fun visible(resultCounts: Map<String, Int>, tasteAffinity: Map<String, Double>, month: Int, defs: List<Microgenre> = all): List<Microgenre> =
        defs.filter { (resultCounts[it.id] ?: 0) >= it.minResults }
            .sortedByDescending { (tasteAffinity[it.id] ?: 0.0) + if (month in it.seasonalMonths) 0.25 else 0.0 }
}

// 4.3 New & Hot labels --------------------------------------------------------------------------------------------------

enum class ReleaseKind { THEATRICAL, DIGITAL, SEASON, EPISODE, RECENTLY_AVAILABLE, TRENDING }

data class UpcomingItem(
    val mediaKey: String,
    val kind: ReleaseKind,
    val dateMs: Long?,
    /** True only when an authorised source actually lists the title as playable. */
    val streamingConfirmed: Boolean = false,
)

/** What a row says about an upcoming or new title, tied to the real source of the information. */
data class ReleaseLabel(val kind: ReleaseKind, val dateMs: Long?, val upcoming: Boolean, val canPlayNow: Boolean, val showWatchlistAndRemind: Boolean)

object ReleaseLabeler {
    fun label(item: UpcomingItem, nowMs: Long): ReleaseLabel {
        val upcoming = item.dateMs != null && item.dateMs > nowMs
        // A theatrical date says nothing about streaming; only a confirmed listing makes a title playable.
        val canPlay = item.streamingConfirmed && !upcoming
        return ReleaseLabel(item.kind, item.dateMs, upcoming, canPlay, showWatchlistAndRemind = upcoming || !canPlay && item.kind != ReleaseKind.TRENDING)
    }
}

// 4.4 Reminders ---------------------------------------------------------------------------------------------------------

enum class ReminderStage { DATE_APPROACHING, DATE_REACHED_AVAILABILITY_UNKNOWN, AVAILABLE_CONFIRMED }

@Serializable
data class ReleaseReminder(
    val profileId: Int,
    val mediaKey: String,
    val kind: ReleaseKind,
    val releaseDateMs: Long?,
    val notified: List<ReminderStage> = emptyList(),
    /** The release date as a calendar date (yyyy-mm-dd), which is what a notification is scheduled for. */
    val releaseDateIso: String? = null,
    val title: String = "",
    val type: String = "",
    val id: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
)

sealed interface ReminderAction {
    data object None : ReminderAction
    data class Notify(val stage: ReminderStage) : ReminderAction
}

object ReminderEngine {
    private const val APPROACHING_WINDOW_MS = 24 * 60 * 60_000L

    /**
     * What to tell the viewer now. "Available to watch" is only ever sent once availability is confirmed, never from a date
     * alone; a date that has passed with no confirmation says exactly that, once. Each stage is sent at most once.
     */
    fun next(reminder: ReleaseReminder, nowMs: Long, availabilityConfirmed: Boolean): ReminderAction {
        fun due(stage: ReminderStage) = stage !in reminder.notified
        if (availabilityConfirmed && due(ReminderStage.AVAILABLE_CONFIRMED)) return ReminderAction.Notify(ReminderStage.AVAILABLE_CONFIRMED)
        val date = reminder.releaseDateMs ?: return ReminderAction.None
        return when {
            nowMs >= date && !availabilityConfirmed && due(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN) && ReminderStage.AVAILABLE_CONFIRMED !in reminder.notified ->
                ReminderAction.Notify(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN)
            nowMs < date && date - nowMs <= APPROACHING_WINDOW_MS && due(ReminderStage.DATE_APPROACHING) -> ReminderAction.Notify(ReminderStage.DATE_APPROACHING)
            else -> ReminderAction.None
        }
    }
}

/** Reminders per profile; cancelling removes one, and a changed release date re-arms the stages that depend on it. */
class ReminderStore(private val store: PlaybackStateStore, private val storeName: String = "release_reminders") {
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(ReleaseReminder.serializer())
    private fun load(profileId: Int) = store.get(storeName, "p$profileId")?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() }.orEmpty()
    private fun save(profileId: Int, list: List<ReleaseReminder>) = store.put(storeName, "p$profileId", json.encodeToString(ser, list))

    fun all(profileId: Int): List<ReleaseReminder> = load(profileId)

    fun add(reminder: ReleaseReminder) {
        val list = load(reminder.profileId).filterNot { it.mediaKey == reminder.mediaKey && it.kind == reminder.kind }
        save(reminder.profileId, list + reminder)
    }

    fun cancel(profileId: Int, mediaKey: String, kind: ReleaseKind) =
        save(profileId, load(profileId).filterNot { it.mediaKey == mediaKey && it.kind == kind })

    fun markNotified(profileId: Int, mediaKey: String, kind: ReleaseKind, stage: ReminderStage) =
        save(profileId, load(profileId).map { if (it.mediaKey == mediaKey && it.kind == kind) it.copy(notified = (it.notified + stage).distinct()) else it })

    fun updateReleaseDate(profileId: Int, mediaKey: String, kind: ReleaseKind, newDateMs: Long?) =
        save(profileId, load(profileId).map {
            if (it.mediaKey == mediaKey && it.kind == kind && it.releaseDateMs != newDateMs) {
                // A moved date re-arms the date-based stages; a confirmed availability stays confirmed.
                it.copy(releaseDateMs = newDateMs, notified = it.notified.filter { s -> s == ReminderStage.AVAILABLE_CONFIRMED })
            } else it
        })
}

// 4.5 My BannerTV -------------------------------------------------------------------------------------------------------

enum class MyBannerSection { CONTINUE_WATCHING, WATCHLIST, DOWNLOADS, RECENTLY_WATCHED, LIKED_AND_LOVED, UPCOMING_REMINDERS, RECENT_FAVOURITES }

object MyBannerTv {
    /** The sections to show, in a fixed order, leaving out any that are empty. Existing Library content is untouched. */
    fun sections(counts: Map<MyBannerSection, Int>): List<MyBannerSection> =
        MyBannerSection.entries.filter { (counts[it] ?: 0) > 0 }
}

// 4.4b Scheduling a reminder ---------------------------------------------------------------------------------------------

/** Calendar-date arithmetic without a time zone: a release date is a date, not an instant. */
object IsoDates {
    /** Days since 1970-01-01 for a yyyy-mm-dd date, or null when it is not one. */
    fun epochDay(iso: String?): Long? {
        val p = iso?.trim()?.take(10)?.split("-") ?: return null
        if (p.size != 3) return null
        val y = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val d = p[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        // Howard Hinnant's days-from-civil.
        val yy = if (m <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    fun fromEpochDay(day: Long): String {
        val z = day + 719468L
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val year = (if (m <= 2) y + 1 else y).toInt()
        return "${year.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }

    fun plusDays(iso: String, days: Int): String? = epochDay(iso)?.let { fromEpochDay(it + days) }

    /** The date as epoch milliseconds at UTC midnight, the form the reminder engine compares against. */
    fun toEpochMs(iso: String?): Long? = epochDay(iso)?.let { it * 86_400_000L }
}

/** One notification a reminder needs: which stage it is for and the calendar day it should appear on. */
data class PlannedReminder(val id: String, val stage: ReminderStage, val fireDateIso: String)

object ReminderPlanner {
    fun id(reminder: ReleaseReminder, stage: ReminderStage): String =
        "reminder:${reminder.profileId}:${reminder.mediaKey}:${reminder.kind.name}:${stage.name}"

    /**
     * The notifications that can be set up in advance: "coming soon" the day before, and "the date is here" on the day. Neither says
     * a title can be played: that one is only sent once availability is confirmed ([ReminderEngine]), so it is never planned from a
     * date. Stages already sent are not planned again; dates already past are left for the platform to skip.
     */
    fun plan(reminder: ReleaseReminder, todayIso: String): List<PlannedReminder> {
        val date = reminder.releaseDateIso ?: return emptyList()
        if (IsoDates.epochDay(date) == null) return emptyList()
        if (ReminderStage.AVAILABLE_CONFIRMED in reminder.notified) return emptyList()
        val today = IsoDates.epochDay(todayIso) ?: return emptyList()
        val day = IsoDates.epochDay(date)!!
        if (day < today) return emptyList()
        return buildList {
            val before = IsoDates.plusDays(date, -1)
            if (ReminderStage.DATE_APPROACHING !in reminder.notified && before != null && IsoDates.epochDay(before)!! >= today) {
                add(PlannedReminder(id(reminder, ReminderStage.DATE_APPROACHING), ReminderStage.DATE_APPROACHING, before))
            }
            if (ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN !in reminder.notified) {
                add(PlannedReminder(id(reminder, ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN), ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN, date))
            }
        }
    }

    /**
     * The date-based stages whose day has passed: the device has had its chance to show them, so they are not scheduled again. A
     * stage whose day is today or still to come is left alone.
     */
    fun deliveredStages(reminder: ReleaseReminder, todayIso: String): List<ReminderStage> {
        val date = reminder.releaseDateIso ?: return emptyList()
        val today = IsoDates.epochDay(todayIso) ?: return emptyList()
        val day = IsoDates.epochDay(date) ?: return emptyList()
        return buildList {
            if (day - 1 < today) add(ReminderStage.DATE_APPROACHING)
            if (day < today) add(ReminderStage.DATE_REACHED_AVAILABILITY_UNKNOWN)
        }.filter { it !in reminder.notified }
    }

    /** Whether an availability check is worth making: the date has come (or passed) and the confirmation has not been sent. */
    fun shouldCheckAvailability(reminder: ReleaseReminder, nowMs: Long): Boolean {
        val date = reminder.releaseDateMs ?: return false
        return nowMs >= date && ReminderStage.AVAILABLE_CONFIRMED !in reminder.notified
    }
}
