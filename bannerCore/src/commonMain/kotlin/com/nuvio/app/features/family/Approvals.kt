package com.nuvio.app.features.family

import kotlinx.serialization.Serializable

/** How far a parent's approval reaches. */
@Serializable
enum class ApprovalScope { OneViewing, For24Hours, UntilTime, Always, EpisodeOnly, Season, Series, Event }

/** Which restriction an approval lifts. An approval never lifts household, device, block, source or feature rules. */
@Serializable
enum class OverrideKind {
    /** The title is above the profile's maturity tier. */
    Maturity,
    /** A sensitivity rule. */
    Sensitivity,
    /** The title has no reliable rating. */
    UnknownRating,
    /** The profile only sees approved titles. */
    ApprovedOnly,
    /** Bedtime / outside the viewing windows, for this event only. */
    Schedule,
    /** Viewing does not count against the daily allowance, for this event only. */
    Allowance,
}

/**
 * A parent's approval. It is bound to one household profile and one canonical [ref]; temporary approvals expire or are used
 * up. One-viewing approvals are consumed on the server (`family_consume_approval`), so the same approval cannot be replayed on
 * another device or profile.
 */
@Serializable
data class ContentApproval(
    val id: String,
    val profileIndex: Int,
    val ref: ContentRef,
    val scope: ApprovalScope,
    val overrides: Set<OverrideKind> = setOf(OverrideKind.Maturity, OverrideKind.Sensitivity, OverrideKind.UnknownRating, OverrideKind.ApprovedOnly),
    val createdAtMs: Long,
    val expiresAtMs: Long? = null,
    val usesLeft: Int? = null,
    val revoked: Boolean = false,
    val createdBy: String = "",
    /** Event exceptions: the channel the event airs on, allowed only inside [windowStartMs, windowEndMs]. */
    val channelKey: String? = null,
    val windowStartMs: Long? = null,
    val windowEndMs: Long? = null,
    /** Extra minutes granted with this approval (event exceptions). */
    val extraMinutes: Int = 0,
    val title: String? = null,
) {
    fun isActive(nowMs: Long): Boolean =
        !revoked && (expiresAtMs == null || nowMs < expiresAtMs) && (usesLeft == null || usesLeft > 0) &&
            (windowEndMs == null || nowMs < windowEndMs)

    /** True when this approval covers [facts] for [profile] at [nowMs]. */
    fun covers(profile: Int, facts: ContentFacts, nowMs: Long): Boolean {
        if (profile != profileIndex || !isActive(nowMs)) return false
        if (windowStartMs != null && nowMs < windowStartMs) return false
        val lineage = facts.lineage
        return when (scope) {
            ApprovalScope.EpisodeOnly -> facts.ref == ref
            ApprovalScope.Season -> facts.ref == ref || ref in facts.parents
            ApprovalScope.Series -> facts.ref == ref || ref in facts.parents
            ApprovalScope.Event -> facts.ref == ref || (channelKey != null && facts.ref == ContentRef.channel(channelKey))
            else -> ref in lineage
        }
    }
}

/** What a child or teen asked for. */
@Serializable
enum class RequestKind { Title, Episode, Season, Series, LiveProgramme, SportsEvent, MoreTime, BedtimeException, Feature }

@Serializable
enum class RequestStatus { Pending, Approved, Declined, Cancelled, Expired }

@Serializable
data class ApprovalRequest(
    val id: String,
    val profileIndex: Int,
    val kind: RequestKind,
    val ref: ContentRef? = null,
    /** Shown to the parent only. */
    val title: String? = null,
    val artwork: String? = null,
    val ratingLabel: String? = null,
    val confidence: RatingConfidence = RatingConfidence.Unknown,
    val runtimeMinutes: Int? = null,
    val source: String? = null,
    val reasons: List<ReasonCode> = emptyList(),
    val minutesRequested: Int? = null,
    val feature: String? = null,
    val deviceId: String = "",
    val deviceName: String = "",
    val createdAtMs: Long,
    val status: RequestStatus = RequestStatus.Pending,
    val decidedAtMs: Long? = null,
)

/** A parent's answer to a request, turned into an approval with an exact scope and expiry. */
object ApprovalFactory {
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    fun fromDecision(
        id: String,
        request: ApprovalRequest,
        ref: ContentRef,
        scope: ApprovalScope,
        nowMs: Long,
        untilMs: Long? = null,
        parentDevice: String,
    ): ContentApproval = ContentApproval(
        id = id,
        profileIndex = request.profileIndex,
        ref = ref,
        scope = scope,
        createdAtMs = nowMs,
        expiresAtMs = when (scope) {
            ApprovalScope.For24Hours -> nowMs + DAY_MS
            ApprovalScope.UntilTime -> requireNotNull(untilMs) { "UntilTime needs a time" }
            ApprovalScope.OneViewing -> nowMs + DAY_MS // an unused one-time approval still lapses
            else -> null
        },
        usesLeft = if (scope == ApprovalScope.OneViewing) 1 else null,
        createdBy = parentDevice,
        title = request.title,
    )

    /** Tonight's game: the event and its channel, only while it airs (plus the overtime/post-game margin). */
    fun eventException(
        id: String,
        profile: Int,
        event: ContentRef,
        channelKey: String?,
        startMs: Long,
        scheduledEndMs: Long,
        overtimeMinutes: Int,
        postGameMinutes: Int,
        allowPastBedtime: Boolean,
        exemptFromAllowance: Boolean,
        extraMinutes: Int,
        nowMs: Long,
        parentDevice: String,
        title: String?,
    ): ContentApproval {
        val end = scheduledEndMs + (overtimeMinutes + postGameMinutes) * 60_000L
        return ContentApproval(
            id = id,
            profileIndex = profile,
            ref = event,
            scope = ApprovalScope.Event,
            overrides = buildSet {
                add(OverrideKind.Maturity); add(OverrideKind.UnknownRating); add(OverrideKind.ApprovedOnly)
                if (allowPastBedtime) add(OverrideKind.Schedule)
                if (exemptFromAllowance) add(OverrideKind.Allowance)
            },
            createdAtMs = nowMs,
            expiresAtMs = end,
            channelKey = channelKey,
            windowStartMs = startMs - 15 * 60_000L,
            windowEndMs = end,
            extraMinutes = extraMinutes,
            createdBy = parentDevice,
            title = title,
        )
    }
}
