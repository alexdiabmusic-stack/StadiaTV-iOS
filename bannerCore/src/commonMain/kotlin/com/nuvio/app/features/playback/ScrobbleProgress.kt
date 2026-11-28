package com.nuvio.app.features.playback

/**
 * What progress a tracking service (Trakt, SIMKL) is told. Those services decide for themselves that something is watched once
 * a scrobble reaches their own threshold (80%), from the position alone, so a drag to 95% would complete a title there even
 * when the shared completion policy says it was not watched. While the policy is deciding, the service is told the truth the
 * policy found: below its threshold when the viewing is not finished, at or above it when it is.
 */
object ScrobbleProgress {
    /** The progress at which the services treat a title as watched. */
    const val SERVICE_COMPLETE_PERCENT = 80f

    /** Just under it, so a viewing that is not finished is never "watched" there. */
    const val SERVICE_JUST_BELOW_PERCENT = 79f

    /**
     * [rawPercent] is where the playhead is. [policyComplete] is the shared policy's verdict for this viewing, or null when the
     * policy is not deciding (the old behaviour: the playhead position is reported as it is).
     */
    fun forServices(rawPercent: Float, policyComplete: Boolean?): Float {
        val raw = rawPercent.coerceIn(0f, 100f)
        return when (policyComplete) {
            null -> raw
            true -> if (raw >= SERVICE_COMPLETE_PERCENT) raw else 100f
            false -> minOf(raw, SERVICE_JUST_BELOW_PERCENT)
        }
    }
}
