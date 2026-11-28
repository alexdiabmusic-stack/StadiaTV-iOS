package com.nuvio.app.features.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class ScrobbleProgressTest {
    @Test fun withoutAPolicyThePlayheadIsReportedAsIs() = assertEquals(95f, ScrobbleProgress.forServices(95f, null))

    @Test fun aDragToNinetyFiveIsNotReportedAsWatchedWhenThePolicySaysNo() =
        assertEquals(79f, ScrobbleProgress.forServices(95f, false))

    @Test fun anEarlierPositionIsLeftAloneWhenTheViewingIsNotFinished() =
        assertEquals(42f, ScrobbleProgress.forServices(42f, false))

    @Test fun aViewingTheCreditsCompletedEarlyIsReportedAsFinished() =
        assertEquals(100f, ScrobbleProgress.forServices(72f, true))

    @Test fun aFinishedViewingKeepsItsRealPositionOnceAboveTheServiceThreshold() =
        assertEquals(93f, ScrobbleProgress.forServices(93f, true))

    @Test fun outOfRangeInputIsClamped() {
        assertEquals(100f, ScrobbleProgress.forServices(140f, null))
        assertEquals(0f, ScrobbleProgress.forServices(-5f, null))
    }
}
