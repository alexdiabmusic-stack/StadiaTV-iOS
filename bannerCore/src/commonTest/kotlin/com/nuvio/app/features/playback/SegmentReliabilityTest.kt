package com.nuvio.app.features.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A marker with no evidence is not "verified"; each use of a marker asks for the trust it needs. */
class SegmentReliabilityTest {
    private val duration = 130 * 60_000L

    private fun seg(
        type: PlaybackSegmentType = PlaybackSegmentType.CREDITS,
        start: Long = 121 * 60_000L,
        end: Long? = duration,
        source: SegmentSource = SegmentSource.INTRODB,
        quality: SegmentMatchQuality = SegmentMatchQuality.DURATION_AGNOSTIC,
        confidence: Double? = null,
        submissions: Int? = null,
    ) = PlaybackSegment(type, start, end, source, confidence, null, quality, submissions)

    @Test fun missingConfidenceAndSubmissionsIsUnverified_notVerified() {
        assertEquals(SegmentReliability.UNVERIFIED, seg().reliability())
        assertEquals(SegmentReliability.UNVERIFIED, seg(source = SegmentSource.SKIPDB, quality = SegmentMatchQuality.UNKNOWN).reliability())
    }

    @Test fun positiveEvidenceMakesItVerified() {
        assertEquals(SegmentReliability.VERIFIED, seg(confidence = 0.8).reliability())
        assertEquals(SegmentReliability.VERIFIED, seg(submissions = 3).reliability())
        assertEquals(SegmentReliability.VERIFIED, seg(source = SegmentSource.SKIPDB, quality = SegmentMatchQuality.DURATION_MATCHED).reliability())
        assertEquals(SegmentReliability.VERIFIED, seg(source = SegmentSource.CHAPTERS, quality = SegmentMatchQuality.EXACT_EDITION).reliability())
    }

    @Test fun curatedAnimeDatabasesAreTrustedWithoutAScore() {
        assertEquals(SegmentReliability.VERIFIED, seg(source = SegmentSource.ANISKIP).reliability())
        assertEquals(SegmentReliability.VERIFIED, seg(source = SegmentSource.ANIME_SKIP).reliability())
    }

    @Test fun looseOrLowConfidenceMarkersAreApproximate() {
        assertEquals(SegmentReliability.APPROXIMATE, seg(confidence = 0.2).reliability())
        assertEquals(SegmentReliability.APPROXIMATE, seg(submissions = 0).reliability())
        assertEquals(SegmentReliability.APPROXIMATE, seg(source = SegmentSource.HEURISTIC).reliability())
        assertEquals(SegmentReliability.APPROXIMATE, seg(quality = SegmentMatchQuality.DURATION_APPROXIMATE, confidence = 0.9).reliability())
    }

    @Test fun impossibleDataIsInvalid() {
        assertEquals(SegmentReliability.INVALID, seg(confidence = 1.5).reliability())
        assertEquals(SegmentReliability.INVALID, seg(confidence = -0.1).reliability())
        assertEquals(SegmentReliability.INVALID, seg(confidence = Double.NaN).reliability())
        assertEquals(SegmentReliability.INVALID, seg(submissions = -2).reliability())
        assertEquals(SegmentReliability.INVALID, seg(start = 500L, end = 400L).reliability())
        assertEquals(SegmentReliability.INVALID, seg(start = -1L).reliability())
    }

    @Test fun userCorrectionsAreNeverDowngradedByMissingNumbers() {
        assertEquals(SegmentReliability.VERIFIED, seg(source = SegmentSource.USER_CORRECTION, confidence = 0.1).reliability())
    }

    @Test fun eachUseAsksForTheTrustItNeeds() {
        val verified = seg(confidence = 0.9)
        val unverified = seg()
        val approximate = seg(confidence = 0.2)
        val invalid = seg(confidence = 3.0)

        for (use in SegmentUse.values()) assertTrue(verified.isUsableFor(use), "verified for $use")
        for (use in SegmentUse.values()) assertFalse(invalid.isUsableFor(use), "invalid for $use")

        for (marker in listOf(unverified, approximate)) {
            assertTrue(marker.isUsableFor(SegmentUse.MANUAL_SKIP))
            assertTrue(marker.isUsableFor(SegmentUse.PROTECTION))
            assertFalse(marker.isUsableFor(SegmentUse.AUTOMATIC_ACTION))
            assertFalse(marker.isUsableFor(SegmentUse.COMPLETION))
        }
    }

    @Test fun completionOnlyBuildsOnTrustedCredits_butKeepsEveryPlausibleProtectedScene() {
        val unverifiedCredits = seg()
        val verifiedCredits = seg(confidence = 0.9)
        val unverifiedScene = seg(type = PlaybackSegmentType.POST_CREDITS_SCENE, start = 128 * 60_000L)
        val invalidScene = seg(type = PlaybackSegmentType.MID_CREDITS_SCENE, start = 125 * 60_000L, confidence = 9.0)

        val kept = PlaybackSegments.forCompletion(listOf(unverifiedCredits, unverifiedScene, invalidScene), duration)
        assertEquals(listOf(PlaybackSegmentType.POST_CREDITS_SCENE), kept.map { it.type })
        assertEquals(listOf(PlaybackSegmentType.CREDITS), PlaybackSegments.forCompletion(listOf(verifiedCredits), duration).map { it.type })
    }

    @Test fun anUnverifiedCreditsMarkerDoesNotDecideWhenAFilmIsFinished() {
        val unverified = PlaybackSegments.forCompletion(listOf(seg(start = 100 * 60_000L)), duration)
        val coverage = com.nuvio.app.features.letterboxd.WatchedCoverage().add(0, 90 * 60_000L)
        // At the unverified credits start, with the narrative watched, the policy would complete: but it is not given the marker.
        assertFalse(PlaybackCompletionPolicy.assess(100 * 60_000L, duration, false, coverage, unverified).completes)
    }
}
