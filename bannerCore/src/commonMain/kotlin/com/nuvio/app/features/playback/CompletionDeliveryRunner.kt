package com.nuvio.app.features.playback

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** What one consumer did with one completion event. */
sealed interface DeliveryOutcome {
    /** Taken. The ledger forgets it was pending for this consumer. */
    data object Delivered : DeliveryOutcome

    /** Nothing to do for this event and nothing to wait for (no account connected, not a film). */
    data object NotApplicable : DeliveryOutcome

    /** Not yet, and not a failure: the right profile is not active, or the player is still on the title. No attempt is counted. */
    data object Wait : DeliveryOutcome

    /** It did not work (offline, a service error). Counted, and tried again later with growing delays. */
    data class Retry(val reason: String) : DeliveryOutcome
}

/** One place a completion goes: local history, a tracking service, a download planner, the recommendations. */
fun interface CompletionConsumer {
    suspend fun deliver(event: PlaybackCompletionEvent): DeliveryOutcome
}

/**
 * Delivers recorded completions to their consumers, each exactly once, whatever the network and the profile are doing.
 *
 * The event is already in the [CompletionLedger] with the consumers that still have to hear about it, so nothing here decides
 * whether the viewing counted: local completion never waits for this. A consumer that fails is retried with growing delays and
 * never holds another back; one that waits (wrong profile, player still open) is asked again at the next pass without being
 * counted as failing; one that takes the event is crossed off for good, so a retry, a restart or a second pass cannot deliver it
 * again. Two passes running at once cannot deliver the same event to the same consumer twice.
 */
class CompletionDeliveryRunner(
    private val ledger: CompletionLedger,
    private val consumers: Map<String, CompletionConsumer>,
    private val clock: () -> Long,
    private val onFailure: (provider: String, attempt: DeliveryAttempt, reason: String) -> Unit = { _, _, _ -> },
) {
    private val lock = SynchronizedObject()
    private val inFlight = HashSet<String>()

    /** Every consumer still waiting for [event] gets it now (a failed one only when its next attempt is due). */
    suspend fun deliverEvent(event: PlaybackCompletionEvent) {
        val now = clock()
        for (provider in consumers.keys) {
            if (ledger.dueFor(provider, now).any { it.eventId == event.eventId }) deliver(provider, event)
        }
    }

    /** Everything due, for every consumer: the app start, a profile change, a closed player, a timer. */
    suspend fun deliverDue() {
        val now = clock()
        for (provider in consumers.keys) {
            for (event in ledger.dueFor(provider, now)) deliver(provider, event)
        }
    }

    private suspend fun deliver(provider: String, event: PlaybackCompletionEvent) {
        val consumer = consumers[provider] ?: return
        val key = "$provider|${event.eventId}"
        if (!synchronized(lock) { inFlight.add(key) }) return
        try {
            val outcome = try {
                consumer.deliver(event)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                DeliveryOutcome.Retry(error.message ?: error::class.simpleName.orEmpty())
            }
            when (outcome) {
                DeliveryOutcome.Delivered, DeliveryOutcome.NotApplicable -> ledger.markSynced(provider, event.eventId)
                DeliveryOutcome.Wait -> Unit
                is DeliveryOutcome.Retry -> onFailure(provider, ledger.recordFailure(provider, event.eventId, clock(), outcome.reason), outcome.reason)
            }
        } finally {
            synchronized(lock) { inFlight.remove(key) }
        }
    }
}
