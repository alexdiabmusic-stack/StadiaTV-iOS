package com.nuvio.app.features.player.skip

import com.nuvio.app.features.playback.PlaybackSegmentType
import com.nuvio.app.features.playback.SegmentLookupOutcome
import com.nuvio.app.features.playback.SegmentMatchQuality
import com.nuvio.app.features.playback.SegmentMediaContext
import com.nuvio.app.features.playback.SegmentReliability
import com.nuvio.app.features.playback.reliability
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a provider says about its own data survives every adapter between the wire and the completion policy. */
class SkipProvenanceTest {
    @Test fun introDbMovieCreditsKeepTheirConfidenceAndSubmissionCount() {
        val response = IntroDbSegmentsResponse(
            outro = IntroDbSegment(startSec = 7260.0, endSec = 7800.0, confidence = 0.92, submissionCount = 6),
            postCredits = IntroDbSegment(startSec = 7700.0, endSec = 7800.0, confidence = 0.8, submissionCount = 2),
        )
        val intervals = response.movieSkipIntervals()
        assertEquals(setOf(0.92, 0.8), intervals.mapNotNull { it.confidence }.toSet())
        assertEquals(setOf(6, 2), intervals.mapNotNull { it.submissionCount }.toSet())
        val credits = intervals.first { it.isMovieCredits }.toPlaybackSegment()!!
        assertEquals(0.92, credits.confidence)
        assertEquals(6, credits.submissionCount)
        assertEquals(SegmentReliability.VERIFIED, credits.reliability())
    }

    @Test fun introDbDataWithNoEvidenceIsUnverifiedNotVerified() {
        val response = IntroDbSegmentsResponse(outro = IntroDbSegment(startSec = 7260.0, endSec = 7800.0))
        val credits = response.movieSkipIntervals().single().toPlaybackSegment()!!
        assertNull(credits.confidence)
        assertNull(credits.submissionCount)
        assertEquals(SegmentReliability.UNVERIFIED, credits.reliability())
        assertFalse(response.movieSkipIntervals().single().isTrustedForAutomaticAction())
    }

    @Test fun anIntervalCarriesEveryProvenanceFieldBothWays() {
        val interval = SkipInterval(
            startTime = 60.0, endTime = 120.0, type = "intro", provider = "skipdb", confidence = 0.7,
            matchQuality = SegmentMatchQuality.DURATION_MATCHED, submissionCount = 4, referenceDurationMs = 2_700_000L,
            editionIdentity = "bluray-2019", verifiedAtMs = 1_700_000_000_000L,
        )
        val segment = interval.toPlaybackSegment()!!
        assertEquals(4, segment.submissionCount)
        assertEquals(2_700_000L, segment.referenceDurationMs)
        assertEquals("bluray-2019", segment.editionIdentity)
        assertEquals(1_700_000_000_000L, segment.verifiedAtMs)
        val back = segment.toSkipInterval("skipdb")!!
        assertEquals(interval.submissionCount, back.submissionCount)
        assertEquals(interval.referenceDurationMs, back.referenceDurationMs)
        assertEquals(interval.editionIdentity, back.editionIdentity)
        assertEquals(interval.verifiedAtMs, back.verifiedAtMs)
        assertEquals(interval.confidence, back.confidence)
    }

    @Test fun skipDbRecordsTheLengthItMatchedTheTimestampsTo() {
        val body = """{"imdb_id":"tt1","season":1,"episode":1,"segments":{"intro":{"start_ms":1000,"end_ms":61000,"match":"exact","confidence":0.9}}}"""
        val outcome = assertIs<SegmentLookupOutcome.Segments>(SkipDbProvider.parse(body, SegmentMediaContext.EPISODE, requestedDurationMs = 2_700_000L))
        val intro = outcome.segments.single { it.type == PlaybackSegmentType.INTRO }
        assertEquals(2_700_000L, intro.referenceDurationMs)
        assertEquals(SegmentMatchQuality.DURATION_MATCHED, intro.matchQuality)
    }

    @Test fun skipDbDoesNotClaimAReferenceLengthItNeverMatched() {
        val body = """{"imdb_id":"tt1","season":1,"episode":1,"segments":{"intro":{"start_ms":1000,"end_ms":61000,"match":"agnostic"}}}"""
        val outcome = assertIs<SegmentLookupOutcome.Segments>(SkipDbProvider.parse(body, SegmentMediaContext.EPISODE, requestedDurationMs = 2_700_000L))
        assertNull(outcome.segments.single().referenceDurationMs)
        assertTrue(outcome.segments.single().reliability() != SegmentReliability.VERIFIED)
    }
}
