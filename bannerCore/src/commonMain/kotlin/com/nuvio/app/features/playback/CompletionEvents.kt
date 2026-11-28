package com.nuvio.app.features.playback

import com.nuvio.app.features.letterboxd.WatchedCoverage
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/** A small persistent string store. The shared core's key-value store implements it; tests use a map. */
interface PlaybackStateStore {
    fun get(store: String, key: String): String?
    fun put(store: String, key: String, value: String)
}

/** Memory-only store for tests and for hosts that have not registered a backend. */
class InMemoryPlaybackStateStore : PlaybackStateStore {
    private val map = HashMap<String, String>()
    override fun get(store: String, key: String): String? = map["$store/$key"]
    override fun put(store: String, key: String, value: String) { map["$store/$key"] = value }
}

/** One title finished, once, durably. Everything downstream (local history, Continue Watching, scrobbling) is driven by this. */
@Serializable
data class PlaybackCompletionEvent(
    val profileId: Int,
    /** Canonical media identity, e.g. `movie:tt0111161` or `series:tt0903747`. Never a URL. */
    val mediaKey: String,
    /** `s1e4`-style key for an episode; null for a movie. */
    val episodeKey: String?,
    val sessionId: String,
    val reason: PlaybackCompletionReason,
    val completedAtMs: Long,
    val coverageFraction: Double,
    /** Where the narrative ended (the credits start) when known. */
    val narrativeEndMs: Long?,
    /** Which viewing of this title this is: 0 the first time, 1 a rewatch, and so on. */
    val viewingIndex: Int,
    /** What the viewer saw (for services that need a name or artwork). Stored with the event so a retry after a restart still has it. */
    val title: String? = null,
    val posterUrl: String? = null,
    val episodeTitle: String? = null,
) {
    /** The same viewing always has the same id, whichever session or engine reports it. */
    val eventId: String get() = "$profileId|$mediaKey|${episodeKey ?: "-"}|$viewingIndex"
}

sealed interface CompletionRecord {
    data class Recorded(val event: PlaybackCompletionEvent) : CompletionRecord

    /** This viewing was already recorded; nothing changes and nothing is sent twice. */
    data class Duplicate(val eventId: String) : CompletionRecord
}

/**
 * The record of completed viewings per profile, and of which external services still have to hear about each one.
 * [record] is idempotent per viewing. Local completion is recorded first and never waits on a provider: a service that is
 * down just leaves its entry pending for a later retry, and one provider failing does not touch another's state.
 *
 * Every read-modify-write runs under one process-wide lock, so two writers (the player and a provider retry, say) cannot lose
 * each other's update. Retention only ever drops events nobody is still waiting for, and a viewing already counted can never be
 * recorded again even after its event has been dropped: duplicates are decided by the per-title viewing count, not by the log.
 */
class CompletionLedger(
    private val store: PlaybackStateStore,
    private val storeName: String = "playback_completion",
    private val maxRetainedEvents: Int = MAX_EVENTS,
) {
    @Serializable
    private data class State(
        val completed: Map<String, Int> = emptyMap(),
        val events: List<PlaybackCompletionEvent> = emptyList(),
        /** provider -> event ids still to send. */
        val pending: Map<String, List<String>> = emptyMap(),
        /** "provider|eventId" -> how often delivery failed, and when to try again. */
        val attempts: Map<String, DeliveryAttempt> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private fun load(): State = store.get(storeName, STATE_KEY)?.let { runCatching { json.decodeFromString(State.serializer(), it) }.getOrNull() } ?: State()
    private fun save(state: State) = store.put(storeName, STATE_KEY, json.encodeToString(State.serializer(), state))

    private fun titleKey(profileId: Int, mediaKey: String, episodeKey: String?) = "$profileId|$mediaKey|${episodeKey ?: "-"}"

    /** How many times this profile has finished this title: the index the next viewing will carry. */
    fun nextViewingIndex(profileId: Int, mediaKey: String, episodeKey: String?): Int = synchronized(lock) {
        load().completed[titleKey(profileId, mediaKey, episodeKey)] ?: 0
    }

    fun hasCompleted(profileId: Int, mediaKey: String, episodeKey: String?): Boolean = nextViewingIndex(profileId, mediaKey, episodeKey) > 0

    /** Records the viewing and queues it for [providers]. Returns [CompletionRecord.Duplicate] if it was already recorded. */
    fun record(event: PlaybackCompletionEvent, providers: Set<String> = emptySet()): CompletionRecord = synchronized(lock) {
        val state = load()
        val key = titleKey(event.profileId, event.mediaKey, event.episodeKey)
        // A viewing at or below the count already completed has been recorded, whether or not its event is still retained.
        if (event.viewingIndex < (state.completed[key] ?: 0) || state.events.any { it.eventId == event.eventId }) {
            return@synchronized CompletionRecord.Duplicate(event.eventId)
        }
        val pending = state.pending.toMutableMap()
        for (provider in providers) {
            val waiting = pending[provider].orEmpty()
            if (event.eventId !in waiting) pending[provider] = waiting + event.eventId
        }
        save(
            retained(
                state.copy(
                    completed = state.completed + (key to maxOf(state.completed[key] ?: 0, event.viewingIndex + 1)),
                    events = state.events + event,
                    pending = pending,
                ),
            ),
        )
        CompletionRecord.Recorded(event)
    }

    /** Events a provider has not been told about yet, oldest first. */
    fun pendingFor(provider: String): List<PlaybackCompletionEvent> = synchronized(lock) {
        val state = load()
        val ids = state.pending[provider].orEmpty().toSet()
        state.events.filter { it.eventId in ids }
    }

    /** The events [provider] still has to hear about whose next attempt is due at [nowMs], oldest first. */
    fun dueFor(provider: String, nowMs: Long): List<PlaybackCompletionEvent> = synchronized(lock) {
        val state = load()
        val ids = state.pending[provider].orEmpty().toSet()
        state.events.filter { it.eventId in ids && (state.attempts[attemptKey(provider, it.eventId)]?.nextAtMs ?: 0L) <= nowMs }
    }

    /** A delivery failed: counts it and schedules the next attempt with growing, capped delays. Nothing is ever given up on. */
    fun recordFailure(provider: String, eventId: String, nowMs: Long, error: String? = null): DeliveryAttempt = synchronized(lock) {
        val state = load()
        val key = attemptKey(provider, eventId)
        val count = (state.attempts[key]?.count ?: 0) + 1
        val attempt = DeliveryAttempt(count = count, nextAtMs = nowMs + DeliveryBackoff.delayMs(count), lastError = error)
        save(state.copy(attempts = state.attempts + (key to attempt)))
        attempt
    }

    fun attemptOf(provider: String, eventId: String): DeliveryAttempt? = synchronized(lock) { load().attempts[attemptKey(provider, eventId)] }

    private fun attemptKey(provider: String, eventId: String) = "$provider|$eventId"

    /** Adds [eventId] to what [provider] still has to hear (used when a provider is connected after the viewing). */
    fun queueFor(provider: String, eventId: String) = synchronized(lock) {
        val state = load()
        if (state.events.none { it.eventId == eventId }) return@synchronized
        val waiting = state.pending[provider].orEmpty()
        if (eventId in waiting) return@synchronized
        save(state.copy(pending = state.pending + (provider to waiting + eventId)))
    }

    fun markSynced(provider: String, eventId: String) = synchronized(lock) {
        val state = load()
        save(
            retained(
                state.copy(
                    pending = state.pending + (provider to state.pending[provider].orEmpty().filterNot { it == eventId }),
                    attempts = state.attempts - attemptKey(provider, eventId),
                ),
            ),
        )
    }

    /** Every event ever retained, oldest first (for consumers that rebuild from the log). */
    fun events(): List<PlaybackCompletionEvent> = synchronized(lock) { load().events }

    /**
     * Drops the oldest events beyond the cap, but never one a provider still has to be told about: delivery matters more than
     * the size of the log.
     */
    private fun retained(state: State): State {
        val undelivered = state.pending.values.flatten().toSet()
        val overflow = state.events.size - maxRetainedEvents
        if (overflow <= 0) return state
        var toDrop = overflow
        val kept = ArrayList<PlaybackCompletionEvent>(state.events.size)
        for (event in state.events) {
            if (toDrop > 0 && event.eventId !in undelivered) toDrop-- else kept += event
        }
        return state.copy(events = kept)
    }

    private companion object {
        const val STATE_KEY = "state"
        const val MAX_EVENTS = 500
        val lock = SynchronizedObject()
    }
}

/** How a provider's delivery of one event has gone so far. */
@Serializable
data class DeliveryAttempt(val count: Int = 0, val nextAtMs: Long = 0L, val lastError: String? = null)

/** When to try a failed delivery again: quickly at first, then less often, never more rarely than once a day. */
object DeliveryBackoff {
    private val steps = longArrayOf(30_000L, 120_000L, 600_000L, 3_600_000L, 21_600_000L, 86_400_000L)

    fun delayMs(failures: Int): Long = steps[(failures - 1).coerceIn(0, steps.size - 1)]
}

/** What has really played for one unfinished viewing, and which cut of the title it was played from. */
@Serializable
data class StoredCoverage(
    val coverage: WatchedCoverage = WatchedCoverage(),
    /** The runtime of the stream the coverage was measured on; 0 when unknown (older records). */
    val referenceDurationMs: Long = 0L,
)

/** What has really played, kept between sessions so a film watched over two evenings is one viewing. */
class CoverageStore(private val store: PlaybackStateStore, private val storeName: String = "playback_coverage") {
    private val json = Json { ignoreUnknownKeys = true }
    private fun key(profileId: Int, mediaKey: String, episodeKey: String?) = "$profileId|$mediaKey|${episodeKey ?: "-"}"

    fun loadStored(profileId: Int, mediaKey: String, episodeKey: String?): StoredCoverage {
        val raw = store.get(storeName, key(profileId, mediaKey, episodeKey)) ?: return StoredCoverage()
        return runCatching { json.decodeFromString(serializer<StoredCoverage>(), raw) }.getOrNull()
            // Records written before the reference duration existed hold a bare coverage.
            ?: runCatching { StoredCoverage(coverage = json.decodeFromString(serializer<WatchedCoverage>(), raw)) }.getOrNull()
            ?: StoredCoverage()
    }

    fun load(profileId: Int, mediaKey: String, episodeKey: String?): WatchedCoverage = loadStored(profileId, mediaKey, episodeKey).coverage

    fun save(profileId: Int, mediaKey: String, episodeKey: String?, coverage: WatchedCoverage, referenceDurationMs: Long = 0L) =
        store.put(
            storeName,
            key(profileId, mediaKey, episodeKey),
            json.encodeToString(serializer<StoredCoverage>(), StoredCoverage(coverage, referenceDurationMs)),
        )

    /** After a completion the next viewing starts from nothing. */
    fun clear(profileId: Int, mediaKey: String, episodeKey: String?) = save(profileId, mediaKey, episodeKey, WatchedCoverage(), 0L)
}

/**
 * One viewing's view of completion: feeds player samples to the coverage accumulator, asks the shared policy, and returns a
 * [PlaybackCompletionEvent] the first time the viewing completes. Engine switches and stream changes are [onInterrupted], not a
 * new viewing, so a fallback never looks like one.
 *
 * Once the viewing completes it stays completed: more credits, a rewind or a seek change nothing, no second event is produced,
 * and the viewing stops collecting coverage so nothing from it can be saved as the start of the next viewing.
 */
class PlaybackSessionTracker(
    val sessionId: String,
    val profileId: Int,
    val mediaKey: String,
    val episodeKey: String?,
    private val viewingIndex: Int,
    initialCoverage: WatchedCoverage = WatchedCoverage(),
    private val config: PlaybackCompletionConfig = PlaybackCompletionConfig(),
    initialReferenceDurationMs: Long = 0L,
) {
    private val accumulator = PlaybackCoverageAccumulator(initialCoverage)
    private var segments: List<PlaybackSegment> = emptyList()
    private var emitted = false
    private var lastPositionMs = -1L

    /** The runtime of the cut the coverage was measured on; 0 until a real duration is seen. */
    var referenceDurationMs: Long = initialReferenceDurationMs
        private set

    val coverage: WatchedCoverage get() = accumulator.coverage

    /** True from the moment this viewing completed. A completed viewing never goes back. */
    val isViewingComplete: Boolean get() = emitted

    /** The validated segments for the video that is playing (see [PlaybackSegments.validFor]). */
    fun updateSegments(validated: List<PlaybackSegment>) { segments = validated }

    fun creditSkipped(startMs: Long, endMs: Long) {
        if (!emitted) accumulator.creditSkipped(startMs, endMs)
    }

    /** The player went away (engine switch, stream change, background): the next sample starts fresh, with no jump counted. */
    fun onInterrupted() {
        accumulator.onInterrupted()
        lastPositionMs = -1L
    }

    /**
     * Tells the tracker how long the stream actually is. The first real duration becomes the reference; a later one that is
     * materially different means a different cut of the title (an extended edition, another encode with other credits), whose
     * timeline the coverage no longer describes, so the coverage is dropped. Returns true when it was.
     */
    fun onDuration(durationMs: Long): Boolean {
        if (durationMs < PlaybackSegmentValidator.MIN_REAL_CONTENT_DURATION_MS) return false
        if (referenceDurationMs <= 0L) {
            referenceDurationMs = durationMs
            return false
        }
        if (PlaybackEditions.sameCut(referenceDurationMs, durationMs)) return false
        referenceDurationMs = durationMs
        if (!emitted) accumulator.reset()
        segments = emptyList()
        lastPositionMs = -1L
        return true
    }

    /**
     * A forward jump out of a validated intro or recap is the viewer skipping it (the button, a double-tap or a drag): the rest
     * of that segment counts as seen, so skipping a real opening never stops a title from completing. Skipping from before the
     * segment, or into credits, is not credited: only a viewer already inside the segment chose to skip it.
     */
    private fun creditSkippedOpening(fromMs: Long, toMs: Long, durationMs: Long) {
        if (fromMs < 0L || toMs - fromMs < SKIP_JUMP_MIN_MS) return
        for (segment in segments) {
            if (segment.type != PlaybackSegmentType.INTRO && segment.type != PlaybackSegmentType.RECAP) continue
            val end = segment.resolvedEndMs(durationMs)
            if (fromMs >= segment.startMs && fromMs < end && toMs >= end - SKIP_LANDING_TOLERANCE_MS) {
                accumulator.creditSkipped(fromMs, end)
            }
        }
    }

    /** Where this viewing stands right now, without emitting anything (for diagnostics and the UI). */
    fun assess(positionMs: Long, durationMs: Long, isEnded: Boolean): PlaybackCompletionAssessment =
        PlaybackCompletionPolicy.assess(positionMs, durationMs, isEnded, coverage, segments, config)

    /** Whether this viewing counts as finished at this moment: already completed, or completing now. */
    fun verdict(positionMs: Long, durationMs: Long, isEnded: Boolean): Boolean =
        emitted || assess(positionMs, durationMs, isEnded).completes

    fun onSample(positionMs: Long, durationMs: Long, isPlaying: Boolean, isEnded: Boolean, wallMs: Long): PlaybackCompletionEvent? {
        if (emitted) {
            lastPositionMs = positionMs
            return null
        }
        onDuration(durationMs)
        creditSkippedOpening(lastPositionMs, positionMs, durationMs)
        accumulator.onSample(positionMs, isPlaying, wallMs)
        lastPositionMs = positionMs
        val assessment = assess(positionMs, durationMs, isEnded)
        val reason = assessment.reason ?: return null
        val event = PlaybackCompletionEvent(
            profileId = profileId,
            mediaKey = mediaKey,
            episodeKey = episodeKey,
            sessionId = sessionId,
            reason = reason,
            completedAtMs = wallMs,
            coverageFraction = coverage.fraction(durationMs),
            narrativeEndMs = assessment.narrativeEndMs,
            viewingIndex = viewingIndex,
        )
        emitted = true
        // The next viewing starts from nothing; nothing from this one is kept in memory to be saved by a later flush.
        accumulator.reset()
        return event
    }
}

/** When two streams are the same cut of a title, so one timeline (and one set of markers) describes both. */
object PlaybackEditions {
    /** The tolerance covers frame-rate retimes (23.976 vs 24, a few seconds) but not an extended cut or other credits. */
    fun sameCut(aDurationMs: Long, bDurationMs: Long): Boolean {
        if (aDurationMs <= 0L || bDurationMs <= 0L) return true
        val longer = maxOf(aDurationMs, bDurationMs)
        val tolerance = maxOf(45_000L, (longer * 0.015).toLong())
        return kotlin.math.abs(aDurationMs - bDurationMs) <= tolerance
    }
}

private const val SKIP_JUMP_MIN_MS = 4_000L
private const val SKIP_LANDING_TOLERANCE_MS = 2_000L

/** Switches for the unified playback behaviour. */
object PlaybackFeatureFlags {
    /**
     * When true (the default), the shared completion policy decides when a title counts as watched, and every service that hears
     * about it hears it from the one completion event. It was held off until the session and normalization defects found in review
     * were fixed and the policy had been replayed against representative viewing traces (see UnifiedCompletionScenariosTest);
     * that is done, so it is on. The host can still switch it off with a stored override, as a support kill switch.
     * While it is off the old rules stay in charge and the policy only runs alongside them so its verdict can be compared.
     */
    var unifiedCompletion: Boolean = true
}
