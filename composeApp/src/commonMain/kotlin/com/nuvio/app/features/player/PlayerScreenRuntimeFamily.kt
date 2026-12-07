package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.family.FamilyGate
import com.nuvio.app.features.family.FamilyRepository
import com.nuvio.app.features.family.ReasonText
import com.nuvio.app.features.family.TimeWarning
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive

private const val TICK_SECONDS = 5

private val TIME_REASONS = setOf(
    com.nuvio.app.features.family.ReasonCode.Bedtime, com.nuvio.app.features.family.ReasonCode.BeforeMorning,
    com.nuvio.app.features.family.ReasonCode.OutsideWindow, com.nuvio.app.features.family.ReasonCode.AllowanceExhausted,
    com.nuvio.app.features.family.ReasonCode.Downtime, com.nuvio.app.features.family.ReasonCode.BreakNeeded,
    com.nuvio.app.features.family.ReasonCode.EpisodeLimit,
)

private val APPROVABLE_REASONS = setOf(
    com.nuvio.app.features.family.ReasonCode.AboveMaturity, com.nuvio.app.features.family.ReasonCode.Sensitivity,
    com.nuvio.app.features.family.ReasonCode.SensitivityUnknown, com.nuvio.app.features.family.ReasonCode.UnknownRating,
    com.nuvio.app.features.family.ReasonCode.UnidentifiedContent, com.nuvio.app.features.family.ReasonCode.NotApproved,
    com.nuvio.app.features.family.ReasonCode.LiveTvApprovedOnly, com.nuvio.app.features.family.ReasonCode.HubApprovedOnly,
)

/**
 * Family controls inside the player: counts viewing time while something actually plays (shared across the household's
 * devices), warns at 15, 5 and 1 minutes, stops at the limit (finishing the episode when the parent allowed that), checks every
 * next episode before it plays, and follows a parent's remote stop / pause / resume.
 */
@Composable
internal fun PlayerScreenRuntime.BindFamilyEffects() {
    val profile = profileId
    val unrestricted = remember(profile) { FamilyRepository.isUnrestricted(profile) }
    val tracked = remember(profile) {
        val p = FamilyRepository.policyFor(profile)
        FamilyRepository.state.value.inHousehold && (p.isRestricted || p.reportingEnabled)
    }

    fun stop(message: String) {
        shouldPlay = false
        playerController?.pause()
        flushWatchProgress()
        NuvioToastController.show(message, durationMillis = 5000L)
        args.onBack()
    }

    // Picture in picture and background playback are routes a parent can turn off. The buttons are already hidden; this also
    // stops iOS from starting picture in picture on its own when the app is sent to the background, and pauses playback that
    // would otherwise carry on with the app in the background.
    if (!unrestricted) {
        val pipAllowed = remember(profile) { FamilyGate.routeAllowed(profile, com.nuvio.app.features.family.PlaybackRoute.PictureInPicture) }
        val backgroundAllowed = remember(profile) { FamilyGate.routeAllowed(profile, com.nuvio.app.features.family.PlaybackRoute.Background) }
        DisposableEffect(pipAllowed) {
            com.nuvio.app.features.family.familySetAutomaticPictureInPicture(pipAllowed)
            onDispose { com.nuvio.app.features.family.familySetAutomaticPictureInPicture(true) }
        }
        if (!backgroundAllowed || !pipAllowed) {
            LaunchedEffect(Unit) {
                com.nuvio.app.core.sync.AppForegroundMonitor.events().collect { visibility ->
                    if (visibility == com.nuvio.app.core.sync.AppVisibility.Background) {
                        shouldPlay = false
                        playerController?.pause()
                        flushWatchProgress()
                    }
                }
            }
        }
    }

    // The next episode (autoplay, Up Next, the episode list) is a new title: check it before it plays on.
    if (!unrestricted) {
        LaunchedEffect(Unit) {
            snapshotFlow { activeSeasonNumber to activeEpisodeNumber }
                .distinctUntilChanged()
                .drop(1)
                .collect { (season, episode) ->
                    if (season == null || episode == null) return@collect
                    val facts = FamilyGate.factsFor(
                        profileIndex = profile, contentType = contentType, parentMetaId = parentMetaId, parentMetaType = parentMetaType,
                        seasonNumber = season, episodeNumber = episode, channelId = activeVideoId, channelName = activeStreamTitle,
                        channelGroup = activeStreamSubtitle, source = activeProviderAddonId,
                    )
                    val check = FamilyGate.evaluate(profile, facts)
                    // The same blocked screen as at launch, with "Ask a grown-up" and the parent PIN.
                    if (!check.allowed) raiseFamilyBlock(check, listOfNotNull(title, "S${season}E$episode").joinToString(" "))
                }
        }
    }

    // Rules can change while something plays (a parent edits the profile, an approval runs out, bedtime starts) and a live
    // channel moves on to new programmes. What is playing is checked again whenever the family state changes and, for live
    // TV, at every programme boundary in the guide (IPTV guides carry no programme ratings, so the channel is judged again).
    if (!unrestricted) {
        LaunchedEffect(Unit) {
            FamilyRepository.state
                .drop(1)
                .collect { recheckFamily() }
        }
        if (isLiveTvPlayback) {
            LaunchedEffect(activeVideoId) {
                while (isActive) {
                    val now = com.nuvio.app.features.family.FamilyRepository.clock.nowMs()
                    val programmes = com.nuvio.app.features.livetv.LiveTvRepository.uiState.value.epgPrograms[activeVideoId.orEmpty()].orEmpty()
                    val current = programmes.firstOrNull { it.isAiringAt(now) }
                    // Without a guide the channel is still re-checked every 15 minutes (schedules and approvals change).
                    val wait = ((current?.endMillis ?: (now + 15 * 60_000L)) - now).coerceIn(5_000L, 30 * 60_000L)
                    delay(wait + 1_000L)
                    recheckFamily()
                }
            }
        }
    }

    if (tracked) {
        val session = remember(activeVideoId, activeSeasonNumber, activeEpisodeNumber) {
            FamilyRepository.beginSession(
                profileIndex = profile,
                title = if (isLiveTvPlayback) activeStreamTitle else listOfNotNull(title, activeEpisodeNumber?.let { "S${activeSeasonNumber}E$it" }).joinToString(" "),
                contentKey = if (isLiveTvPlayback) "channel:${activeVideoId.orEmpty()}" else parentMetaId,
                kind = if (isLiveTvPlayback) "live" else if (isSeries) "series" else "movie",
                educational = false,
                episode = isSeries && activeEpisodeNumber != null,
            )
        }
        DisposableEffect(session) { onDispose { FamilyRepository.endSession(session) } }
        LaunchedEffect(session) {
            val warned = mutableSetOf<TimeWarning>()
            var graceLeft: Long? = null
            while (isActive) {
                delay(TICK_SECONDS * 1000L)
                if (!playbackSnapshot.isPlaying) continue
                val inGrace = graceLeft != null
                FamilyRepository.recordViewing(session, TICK_SECONDS, inGrace = inGrace)
                if (unrestricted) continue
                val status = FamilyRepository.screenTime(profile, playingEpisode = session.episode)
                if (status.allowed) {
                    status.warning?.let { w ->
                        if (warned.add(w)) NuvioToastController.show("${w.minutes} minute${if (w.minutes == 1) "" else "s"} of watching left today", 4000L)
                    }
                    continue
                }
                if (graceLeft == null && status.graceSeconds > 0) {
                    graceLeft = status.graceSeconds
                    NuvioToastController.show("Time's up after this episode", 4000L)
                    continue
                }
                if (graceLeft != null) {
                    graceLeft -= TICK_SECONDS
                    if (graceLeft > 0) continue
                }
                stop(ReasonText.child(status.reason ?: com.nuvio.app.features.family.ReasonCode.AllowanceExhausted))
                break
            }
        }
    }

    if (FamilyRepository.state.value.inHousehold) {
        LaunchedEffect(Unit) {
            FamilyRepository.commands.collect { cmd ->
                if (cmd.profileIndex != null && cmd.profileIndex != profile) return@collect
                when (cmd.kind) {
                    "stop", "lock" -> stop("A grown-up stopped watching for now.")
                    "pause" -> { shouldPlay = false; playerController?.pause() }
                    "resume" -> { shouldPlay = true; playerController?.play() }
                }
            }
        }
    }
}

/** Stops playback and shows the family blocked screen over the player for [check]. */
internal fun PlayerScreenRuntime.raiseFamilyBlock(check: FamilyGate.Check, blockedTitle: String) {
    shouldPlay = false
    playerController?.pause()
    flushWatchProgress()
    familyBlockTitle = blockedTitle
    familyBlock = check
}

/** Judges what is playing now against the current rules, and blocks it if it is no longer allowed. */
internal suspend fun PlayerScreenRuntime.recheckFamily() {
    if (familyBlock != null || FamilyRepository.isUnrestricted(profileId)) return
    val facts = runCatching {
        FamilyGate.factsFor(
            profileIndex = profileId, contentType = contentType, parentMetaId = if (isLiveTvPlayback) activeVideoId.orEmpty() else parentMetaId,
            parentMetaType = if (isLiveTvPlayback) "live" else parentMetaType,
            seasonNumber = activeSeasonNumber, episodeNumber = activeEpisodeNumber, channelId = activeVideoId,
            channelName = activeStreamTitle, channelGroup = activeStreamSubtitle, source = activeProviderAddonId,
        )
    }.getOrNull() ?: return
    // Approvals already granted for this viewing stay valid while it plays: a one-time approval was used at launch, so a
    // re-check that is denied only for lack of approval keeps playing; anything else (bedtime, a new block) stops it.
    val ctx = FamilyRepository.context(profileId, com.nuvio.app.features.family.Surface.Playback, playingEpisode = activeEpisodeNumber != null)
    val decision = com.nuvio.app.features.family.ParentalPolicyEngine.evaluatePlaybackAccess(facts, ctx)
    if (decision.allowed) return
    // Viewing time has its own loop above (warnings, the finish-the-episode grace), so time reasons are left to it.
    if (decision.reason in TIME_REASONS) return
    // A grown-up already allowed this viewing: only a new outright block (household or profile block, a blocked source or
    // channel, a feature switched off, a guest profile expiring) stops it, not the rating that the approval covered.
    if (familyAllowedAtLaunch && decision.reason in APPROVABLE_REASONS) return
    raiseFamilyBlock(FamilyGate.Check(decision, facts, FamilyRepository.policyFor(profileId)), activeStreamTitle.ifBlank { title })
}

/** The blocked screen over the player, while family rules have stopped what was playing. */
@Composable
internal fun PlayerScreenRuntime.RenderFamilyBlock() {
    val check = familyBlock ?: return
    val blockScope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
    ) {
        com.nuvio.app.features.family.FamilyBlockedScreen(
            check = check,
            title = familyBlockTitle,
            onBack = {
                familyBlock = null
                familyPendingChannel = null
                args.onBack()
            },
            onAllowed = { parentApproved ->
                blockScope.launch {
                    val facts = check.facts
                    val again = facts?.let { runCatching { FamilyGate.evaluate(profileId, it) }.getOrNull() }
                    if (again?.allowed == true || parentApproved) {
                        familyBlock = null
                        val pending = familyPendingChannel
                        familyPendingChannel = null
                        familyAllowedAtLaunch = true
                        if (pending != null) {
                            switchToAllowedLiveChannel(pending)
                        } else {
                            shouldPlay = true
                            playerController?.play()
                        }
                    } else if (again != null) {
                        familyBlock = again
                    }
                }
            },
        )
    }
}
