package com.nuvio.app.features.player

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
                        channelGroup = streamSubtitle, source = providerAddonId,
                    )
                    val check = FamilyGate.evaluate(profile, facts)
                    if (!check.allowed) stop(FamilyGate.message(check))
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
