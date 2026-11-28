package com.nuvio.app.features.player.skip

import com.nuvio.app.features.playback.PlaybackSegments
import com.nuvio.app.features.playback.ProtectedScenePolicy
import com.nuvio.app.features.playback.SegmentUse
import com.nuvio.app.features.playback.SkipTargetKind
import com.nuvio.app.features.playback.isUsableFor
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration

internal data class InternalSkipAction(
    val targetMs: Long,
    val skipsToPostCredits: Boolean,
    /** Where a credits skip lands (a mid-credits scene, a post-credits scene, the end of the credits); null for an intro or recap. */
    val kind: SkipTargetKind? = null,
)

/**
 * What pressing Skip on this marker does at [positionMs]. A credits skip is decided by the shared protected-scene policy: it never
 * crosses a mid- or post-credits scene (it lands on the next one), there is no skip while one is playing, and it is never a seek
 * across a scene whatever the credits marker says. Intros and recaps skip to their end.
 */
internal fun SkipInterval.internalSkipAction(
    intervals: List<SkipInterval>,
    durationMs: Long = 0L,
    positionMs: Long = (startTime * 1000.0).toLong(),
): InternalSkipAction? {
    if (isShortPlaceholderDuration(durationMs)) return null
    // A mid- or post-credits scene is something to watch, never something a button skips.
    if (isProtectedScene()) return null
    val isMovieCredits = this.isMovieCredits
    // Episode providers may use Double.MAX_VALUE as an open-ended segment sentinel.
    if (isMovieCredits && !hasValidSeekTimes()) return null
    if (!isCredits()) return InternalSkipAction(targetMs = (endTime * 1000.0).toLong(), skipsToPostCredits = false)

    // Credits: the shared policy, over every marker the viewer's Skip button may use, cut so no credits cover a scene.
    val segments = PlaybackSegments.creditsAroundScenes(
        PlaybackSegments.validFor(intervals.mapNotNull { it.toPlaybackSegment() }, durationMs)
            .filter { it.isUsableFor(if (it.type.isProtectedScene) SegmentUse.PROTECTION else SegmentUse.MANUAL_SKIP) },
        durationMs,
    )
    val position = maxOf(positionMs, (startTime * 1000.0).toLong())
    // A scene the viewer is watching is never skipped, even though a credits marker that spans it says "credits" here.
    if (ProtectedScenePolicy.isInsideProtectedScene(position, segments, durationMs)) return null
    val target = ProtectedScenePolicy.creditsSkipTarget(position, segments, durationMs)
    if (target != null) {
        val toScene = target.kind == SkipTargetKind.BONUS_SCENE || target.kind == SkipTargetKind.POST_CREDITS_SCENE
        val hasTail = target.kind != SkipTargetKind.END_OF_MEDIA && hasUnmarkedTail(target.targetMs, durationMs)
        return InternalSkipAction(
            targetMs = target.targetMs,
            skipsToPostCredits = toScene || hasTail,
            kind = target.kind,
        )
    }
    // This interval is not among the usable markers (or its own times do not fit): fall back to its own end, as before.
    if (!hasValidSeekTimes()) return null
    val end = (endTime * 1000.0).toLong()
    return InternalSkipAction(targetMs = end, skipsToPostCredits = hasUnmarkedTail(end, durationMs), kind = SkipTargetKind.END_OF_CREDITS)
}

/** Video that remains after the credits end with nothing marking it: possibly something to see, but nothing says what. */
private fun hasUnmarkedTail(creditsEndMs: Long, durationMs: Long): Boolean =
    durationMs > 0L && durationMs - creditsEndMs > POST_CREDITS_GAP_MS

private const val POST_CREDITS_GAP_MS = 5_000L

private fun SkipInterval.hasValidSeekTimes(): Boolean =
    startTime.isFinite() && endTime.isFinite() && startTime >= 0 && endTime > startTime &&
        endTime * 1000.0 < Long.MAX_VALUE.toDouble()

