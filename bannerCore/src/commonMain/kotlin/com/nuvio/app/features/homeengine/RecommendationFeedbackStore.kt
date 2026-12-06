package com.nuvio.app.features.homeengine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A tiny string store the engine persists through; the default is the platform key-value store, tests use a map. */
interface EngineStore {
    fun read(key: String): String?
    fun write(key: String, value: String?)

    companion object {
        val platform: EngineStore = object : EngineStore {
            override fun read(key: String): String? = runCatching { com.nuvio.app.features.tmdb.CoreKeyValue.getString("home_engine", key) }.getOrNull()
            override fun write(key: String, value: String?) {
                runCatching { com.nuvio.app.features.tmdb.CoreKeyValue.putString("home_engine", key, value ?: "") }
            }
        }
    }
}

class MemoryEngineStore : EngineStore {
    val map = HashMap<String, String>()
    override fun read(key: String): String? = map[key]?.takeIf { it.isNotEmpty() }
    override fun write(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}

/** Title feedback (spec 18). Already Watched goes through the app's own watch history; it is recorded here only for undo. */
enum class TitleFeedbackKind { MoreLikeThis, NotInterested, HideFromHome, AlreadyWatched }

/** Row feedback (spec 18). */
enum class RowFeedbackKind { ShowMore, ShowLess, Hide }

@Serializable
data class TitleFeedback(val key: String, val kind: TitleFeedbackKind, val genres: List<Int> = emptyList(), val keywords: List<Int> = emptyList(), val atMs: Long = 0L, val name: String = "")

@Serializable
data class RowFeedback(val definitionId: String, val kind: RowFeedbackKind, val atMs: Long = 0L, val title: String = "")

/** One reversible change: what an entry was before (null = absent). */
@Serializable
data class FeedbackTransaction(
    val atMs: Long,
    val titleKey: String? = null,
    val previousTitle: TitleFeedback? = null,
    val rowId: String? = null,
    val previousRow: RowFeedback? = null,
    val description: String = "",
)

/** The profile's Home settings (spec 19). Defaults keep everything on. */
@Serializable
data class HomeEngineSettings(
    val personalize: Boolean = true,
    val useHistory: Boolean = true,
    val useRatings: Boolean = true,
    val seasonal: Boolean = true,
    val showUpcoming: Boolean = true,
)

@Serializable
private data class FeedbackBlob(
    val titles: List<TitleFeedback> = emptyList(),
    val rows: List<RowFeedback> = emptyList(),
    val undo: List<FeedbackTransaction> = emptyList(),
    val settings: HomeEngineSettings = HomeEngineSettings(),
)

/**
 * Per-profile recommendation feedback with an undo history (spec 18-20). Every record is keyed by profile; nothing is
 * shared between profiles. Reset clears derived data and feedback only, never history, favourites or the watchlist.
 */
class RecommendationFeedbackStore(private val store: EngineStore = EngineStore.platform, private val maxUndo: Int = 20) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val cache = HashMap<Int, FeedbackBlob>()

    private fun key(profileId: Int) = "feedback_p$profileId"

    private fun load(profileId: Int): FeedbackBlob = cache.getOrPut(profileId) {
        store.read(key(profileId))?.let { runCatching { json.decodeFromString(FeedbackBlob.serializer(), it) }.getOrNull() } ?: FeedbackBlob()
    }

    private fun save(profileId: Int, blob: FeedbackBlob) {
        cache[profileId] = blob
        store.write(key(profileId), json.encodeToString(FeedbackBlob.serializer(), blob))
    }

    fun titles(profileId: Int): List<TitleFeedback> = load(profileId).titles
    fun rows(profileId: Int): List<RowFeedback> = load(profileId).rows
    fun settings(profileId: Int): HomeEngineSettings = load(profileId).settings
    fun canUndo(profileId: Int): Boolean = load(profileId).undo.isNotEmpty()
    fun lastAction(profileId: Int): String? = load(profileId).undo.lastOrNull()?.description

    /** Titles kept off Home: Not Interested and Hide From Home. */
    fun excludedKeys(profileId: Int): Set<String> =
        load(profileId).titles.filter { it.kind == TitleFeedbackKind.NotInterested || it.kind == TitleFeedbackKind.HideFromHome }.mapTo(HashSet()) { it.key }

    fun hiddenRows(profileId: Int): Set<String> = load(profileId).rows.filter { it.kind == RowFeedbackKind.Hide }.mapTo(HashSet()) { it.definitionId }

    /** +0.15 for Show More, -0.15 for Show Less (row usefulness). */
    fun rowBoost(profileId: Int, definitionId: String): Double = when (load(profileId).rows.firstOrNull { it.definitionId == definitionId }?.kind) {
        RowFeedbackKind.ShowMore -> 0.15
        RowFeedbackKind.ShowLess -> -0.15
        else -> 0.0
    }

    /** Keyword themes of titles marked Not Interested: a modest penalty for related titles, never a whole genre. */
    fun negativeKeywords(profileId: Int): Set<Int> =
        load(profileId).titles.filter { it.kind == TitleFeedbackKind.NotInterested }.flatMapTo(HashSet()) { it.keywords.take(5) }

    fun setTitle(profileId: Int, feedback: TitleFeedback, description: String) {
        val blob = load(profileId)
        val previous = blob.titles.firstOrNull { it.key == feedback.key }
        val tx = FeedbackTransaction(feedback.atMs, titleKey = feedback.key, previousTitle = previous, description = description)
        save(profileId, blob.copy(titles = blob.titles.filterNot { it.key == feedback.key } + feedback, undo = (blob.undo + tx).takeLast(maxUndo)))
    }

    fun clearTitle(profileId: Int, key: String, atMs: Long, description: String) {
        val blob = load(profileId)
        val previous = blob.titles.firstOrNull { it.key == key } ?: return
        val tx = FeedbackTransaction(atMs, titleKey = key, previousTitle = previous, description = description)
        save(profileId, blob.copy(titles = blob.titles.filterNot { it.key == key }, undo = (blob.undo + tx).takeLast(maxUndo)))
    }

    fun setRow(profileId: Int, feedback: RowFeedback, description: String) {
        val blob = load(profileId)
        val previous = blob.rows.firstOrNull { it.definitionId == feedback.definitionId }
        val tx = FeedbackTransaction(feedback.atMs, rowId = feedback.definitionId, previousRow = previous, description = description)
        save(profileId, blob.copy(rows = blob.rows.filterNot { it.definitionId == feedback.definitionId } + feedback, undo = (blob.undo + tx).takeLast(maxUndo)))
    }

    fun clearRow(profileId: Int, definitionId: String, atMs: Long, description: String) {
        val blob = load(profileId)
        val previous = blob.rows.firstOrNull { it.definitionId == definitionId } ?: return
        val tx = FeedbackTransaction(atMs, rowId = definitionId, previousRow = previous, description = description)
        save(profileId, blob.copy(rows = blob.rows.filterNot { it.definitionId == definitionId }, undo = (blob.undo + tx).takeLast(maxUndo)))
    }

    /** Reverses the most recent transaction. Returns it, or null when there is nothing to undo. */
    fun undo(profileId: Int): FeedbackTransaction? {
        val blob = load(profileId)
        val tx = blob.undo.lastOrNull() ?: return null
        var titles = blob.titles
        var rows = blob.rows
        tx.titleKey?.let { key -> titles = titles.filterNot { it.key == key } + listOfNotNull(tx.previousTitle) }
        tx.rowId?.let { id -> rows = rows.filterNot { it.definitionId == id } + listOfNotNull(tx.previousRow) }
        save(profileId, blob.copy(titles = titles, rows = rows, undo = blob.undo.dropLast(1)))
        return tx
    }

    fun updateSettings(profileId: Int, settings: HomeEngineSettings) {
        save(profileId, load(profileId).copy(settings = settings))
    }

    enum class ResetScope { Feedback, HiddenRowsAndTitles, Everything }

    /** Clears feedback by scope. Watch history, favourites and the watchlist live elsewhere and are never touched. */
    fun reset(profileId: Int, scope: ResetScope) {
        val blob = load(profileId)
        val next = when (scope) {
            ResetScope.Feedback -> blob.copy(titles = blob.titles.filter { it.kind == TitleFeedbackKind.HideFromHome }, rows = blob.rows.filter { it.kind == RowFeedbackKind.Hide }, undo = emptyList())
            ResetScope.HiddenRowsAndTitles -> blob.copy(titles = blob.titles.filterNot { it.kind == TitleFeedbackKind.HideFromHome }, rows = blob.rows.filterNot { it.kind == RowFeedbackKind.Hide }, undo = emptyList())
            ResetScope.Everything -> FeedbackBlob(settings = blob.settings)
        }
        save(profileId, next)
    }
}

@Serializable
private data class ExposureBlob(
    /** Definition id -> epoch days it was on screen (last 14). */
    val rows: Map<String, List<Long>> = emptyMap(),
    /** Definition id -> last epoch day the profile opened something from it. */
    val engaged: Map<String, Long> = emptyMap(),
    /** Canonical key -> times shown in the last days (decays daily). */
    val titles: Map<String, Int> = emptyMap(),
    val day: Long = 0,
)

/**
 * What the profile has been shown (spec 16, 20): rows and titles per day, and which rows it actually used. Exploration rows
 * that were shown on three days without being used are rested for a week.
 */
class HomeExposureTracker(private val store: EngineStore = EngineStore.platform) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = HashMap<Int, ExposureBlob>()

    private fun key(profileId: Int) = "exposure_p$profileId"

    private fun load(profileId: Int, today: Long): ExposureBlob {
        val blob = cache.getOrPut(profileId) {
            store.read(key(profileId))?.let { runCatching { json.decodeFromString(ExposureBlob.serializer(), it) }.getOrNull() } ?: ExposureBlob(day = today)
        }
        if (blob.day == today) return blob
        // A new day: title counts halve, so a title shown yesterday is only slightly "familiar" today.
        val decayed = blob.copy(titles = blob.titles.mapValues { it.value / 2 }.filterValues { it > 0 }, day = today)
        cache[profileId] = decayed
        return decayed
    }

    private fun save(profileId: Int, blob: ExposureBlob) {
        cache[profileId] = blob
        store.write(key(profileId), json.encodeToString(ExposureBlob.serializer(), blob))
    }

    fun recordPage(profileId: Int, today: Long, rows: List<Pair<String, List<String>>>) {
        val blob = load(profileId, today)
        val rowDays = blob.rows.toMutableMap()
        rows.forEach { (id, _) -> rowDays[id] = ((rowDays[id].orEmpty() + today).distinct()).filter { today - it < 14 } }
        val titles = blob.titles.toMutableMap()
        rows.forEach { (_, keys) -> keys.take(8).forEach { titles[it] = minOf((titles[it] ?: 0) + 1, 8) } }
        save(profileId, blob.copy(rows = rowDays, titles = titles.entries.sortedByDescending { it.value }.take(600).associate { it.key to it.value }))
    }

    fun recordEngagement(profileId: Int, today: Long, definitionId: String) {
        val blob = load(profileId, today)
        save(profileId, blob.copy(engaged = blob.engaged + (definitionId to today)))
    }

    fun titleExposure(profileId: Int, today: Long, key: String): Int = load(profileId, today).titles[key] ?: 0

    /** True when the row was shown on three or more of the last 7 days and nothing in it was opened in that time. */
    fun ignored(profileId: Int, today: Long, definitionId: String): Boolean {
        val blob = load(profileId, today)
        val shown = blob.rows[definitionId].orEmpty().count { today - it < 7 }
        val engaged = blob.engaged[definitionId]?.let { today - it < 7 } == true
        return shown >= 3 && !engaged
    }

    fun reset(profileId: Int) {
        cache.remove(profileId)
        store.write(key(profileId), null)
    }
}
