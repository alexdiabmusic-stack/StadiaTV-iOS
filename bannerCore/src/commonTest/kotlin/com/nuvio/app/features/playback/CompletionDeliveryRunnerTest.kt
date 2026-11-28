package com.nuvio.app.features.playback

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Delivery of one completion to every consumer: offline play, retries, duplicates, rewatches, profile switches. */
class CompletionDeliveryRunnerTest {
    private class Fake(var next: DeliveryOutcome = DeliveryOutcome.Delivered) : CompletionConsumer {
        val received = ArrayList<String>()
        override suspend fun deliver(event: PlaybackCompletionEvent): DeliveryOutcome {
            received += event.eventId
            return next
        }
    }

    private var now = 1_000_000L
    private fun event(profile: Int = 1, media: String = "movie:tt1", viewing: Int = 0) =
        PlaybackCompletionEvent(profile, media, null, "s", PlaybackCompletionReason.NARRATIVE_COMPLETE, 1_000L, 0.9, 1L, viewing, title = "Heat")

    private fun harness(consumers: Map<String, CompletionConsumer>): Pair<CompletionLedger, CompletionDeliveryRunner> {
        val ledger = CompletionLedger(InMemoryPlaybackStateStore())
        return ledger to CompletionDeliveryRunner(ledger, consumers, { now })
    }

    @Test fun everyConsumerTakesTheEventOnce() = runBlocking {
        val a = Fake(); val b = Fake()
        val (ledger, runner) = harness(mapOf("a" to a, "b" to b))
        ledger.record(event(), providers = setOf("a", "b"))
        runner.deliverEvent(event())
        runner.deliverEvent(event()) // a second pass finds nothing left
        runner.deliverDue()
        assertEquals(1, a.received.size); assertEquals(1, b.received.size)
        assertTrue(ledger.pendingFor("a").isEmpty() && ledger.pendingFor("b").isEmpty())
    }

    @Test fun anOfflineServiceIsRetriedLaterAndDoesNotHoldAnotherBack() = runBlocking {
        val letterboxd = Fake(DeliveryOutcome.Retry("offline")); val history = Fake()
        val (ledger, runner) = harness(mapOf("letterboxd" to letterboxd, "history" to history))
        ledger.record(event(), providers = setOf("letterboxd", "history"))
        runner.deliverEvent(event())
        assertEquals(1, history.received.size, "the local history does not wait for the service")
        assertEquals(1, ledger.pendingFor("letterboxd").size)

        runner.deliverDue()                       // too soon: the first retry is 30 s away
        assertEquals(1, letterboxd.received.size)
        now += 31_000L; letterboxd.next = DeliveryOutcome.Delivered
        runner.deliverDue()                       // the network is back
        assertEquals(2, letterboxd.received.size)
        assertTrue(ledger.pendingFor("letterboxd").isEmpty())
    }

    @Test fun aConsumerThatThrowsIsRetriedNotLost() = runBlocking {
        val boom = object : CompletionConsumer { override suspend fun deliver(event: PlaybackCompletionEvent): DeliveryOutcome = error("service down") }
        val (ledger, runner) = harness(mapOf("serializd" to boom))
        ledger.record(event(), providers = setOf("serializd"))
        runner.deliverEvent(event())
        assertEquals(1, ledger.attemptOf("serializd", event().eventId)!!.count)
        assertEquals(1, ledger.pendingFor("serializd").size)
    }

    @Test fun anEventForAnotherProfileWaitsWithoutCountingAsAFailure() = runBlocking {
        var active = 1
        val history = object : CompletionConsumer {
            val got = ArrayList<Int>()
            override suspend fun deliver(event: PlaybackCompletionEvent): DeliveryOutcome =
                if (event.profileId != active) DeliveryOutcome.Wait else { got += event.profileId; DeliveryOutcome.Delivered }
        }
        val (ledger, runner) = harness(mapOf("history" to history))
        ledger.record(event(profile = 2), providers = setOf("history"))
        runner.deliverEvent(event(profile = 2))
        assertTrue(history.got.isEmpty())
        assertEquals(null, ledger.attemptOf("history", event(profile = 2).eventId), "waiting is not failing")
        active = 2
        runner.deliverDue()
        assertEquals(listOf(2), history.got)
    }

    @Test fun aRewatchIsANewDeliveryButARepeatOfTheSameViewingIsNot() = runBlocking {
        val a = Fake()
        val (ledger, runner) = harness(mapOf("a" to a))
        ledger.record(event(viewing = 0), providers = setOf("a"))
        runner.deliverEvent(event(viewing = 0))
        // The same viewing reported again (an engine fallback, a restart) is a duplicate: nothing queued, nothing sent.
        assertTrue(ledger.record(event(viewing = 0), providers = setOf("a")) is CompletionRecord.Duplicate)
        runner.deliverDue()
        assertEquals(1, a.received.size)
        // The next viewing of the same film is a new event and is delivered.
        ledger.record(event(viewing = 1), providers = setOf("a"))
        runner.deliverEvent(event(viewing = 1))
        assertEquals(2, a.received.size)
    }

    @Test fun twoPassesAtOnceDoNotDeliverTheSameEventTwice() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : CompletionConsumer {
            var count = 0
            override suspend fun deliver(event: PlaybackCompletionEvent): DeliveryOutcome { count++; gate.await(); return DeliveryOutcome.Delivered }
        }
        val (ledger, runner) = harness(mapOf("slow" to slow))
        ledger.record(event(), providers = setOf("slow"))
        val first = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { runner.deliverEvent(event()) }
        kotlinx.coroutines.delay(50)
        runner.deliverDue() // arrives while the first is still delivering
        gate.complete(Unit)
        first.join()
        assertEquals(1, slow.count)
    }

    @Test fun anEventThatNoConsumerIsRegisteredForStaysPendingForWhenItIs() = runBlocking {
        val (ledger, runner) = harness(emptyMap())
        ledger.record(event(), providers = setOf("later"))
        runner.deliverDue()
        assertEquals(1, ledger.pendingFor("later").size)
    }
}
