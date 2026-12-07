package com.nuvio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.family.FamilyBlockedScreen
import com.nuvio.app.features.family.FamilyGate
import com.nuvio.app.features.family.FamilyRepository
import com.nuvio.app.features.family.PlaybackRoute
import kotlinx.coroutines.launch
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.party.PartyMedia
import com.nuvio.app.features.player.ExternalPlayerIntentResult
import com.nuvio.app.features.player.ExternalPlayerPlatform
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.player.PlayerLaunchStore
import com.nuvio.app.features.player.PlayerScreen
import com.nuvio.app.features.watchprogress.ResumePromptRepository
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.PlayerRoute

@Composable
internal fun PlayerDestination(
    route: PlayerRoute,
    navController: NuvioNavigator,
    externalPlayerId: String?,
    externalPlayerNotConfiguredText: String,
    externalPlayerFailedText: String,
    onExternalPlayerLaunch: (PlayerLaunch) -> Unit,
    launchExternalPlayer: (ExternalPlayerIntentResult.Success) -> Boolean,
    openExternalStreamUrl: (String) -> Boolean,
    onOpenPartyMedia: (PartyMedia) -> Unit,
    onPlayMeta: ((com.nuvio.app.features.home.MetaPreview) -> Unit)? = null,
    onBackOverride: (() -> Unit)? = null,
) {
    val guardedOnBack = rememberGuardedPopBackStack(navController, route)
    val onBack = onBackOverride ?: guardedOnBack
    val launch = remember(route.launchId) { PlayerLaunchStore.get(route.launchId) }
    if (launch == null) {
        LaunchedEffect(route.launchId) {
            onBack()
        }
        Box(modifier = Modifier.fillMaxSize())
        return
    }
    // Family controls: nothing plays until the policy engine allows it (adults with no family rules pass at once).
    var check by remember(route.launchId) { mutableStateOf(FamilyGate.cachedCheck(route.launchId, launch)) }
    val gateScope = rememberCoroutineScope()
    if (check == null) {
        HoldPlayerAtFamilyCheck()
        LaunchedEffect(route.launchId) { check = FamilyGate.checkOnce(route.launchId, launch) }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val currentCheck = check!!
    if (!currentCheck.allowed) {
        HoldPlayerAtFamilyCheck()
        FamilyBlockedScreen(
            check = currentCheck,
            title = launch.title,
            onBack = onBack,
            onAllowed = { parentApproved ->
                gateScope.launch {
                    FamilyGate.forget(route.launchId)
                    val again = FamilyGate.checkOnce(route.launchId, launch)
                    // A parent who has just confirmed with the PIN allows this launch even if the approval hasn't synced yet
                    // (offline, or the server is slow); the parent session itself is already closed by then.
                    check = if (!again.allowed && (parentApproved || FamilyRepository.parentUnlocked)) FamilyGate.parentOverride(route.launchId, again) else again
                }
            },
        )
        return
    }
    LaunchedEffect(launch.videoId) {
        launch.videoId?.let { ResumePromptRepository.markPlayerEntered(it) }
    }
    PlayerScreen(
        profileId = launch.profileId,
        title = launch.title,
        sourceUrl = launch.sourceUrl,
        sourceAudioUrl = launch.sourceAudioUrl,
        sourceHeaders = launch.sourceHeaders,
        sourceResponseHeaders = launch.sourceResponseHeaders,
        externalSubtitles = launch.externalSubtitles,
        streamType = launch.streamType,
        logo = launch.logo,
        poster = launch.poster,
        background = launch.background,
        seasonNumber = launch.seasonNumber,
        episodeNumber = launch.episodeNumber,
        episodeTitle = launch.episodeTitle,
        episodeThumbnail = launch.episodeThumbnail,
        streamTitle = launch.streamTitle,
        streamSubtitle = launch.streamSubtitle,
        initialBingeGroup = launch.bingeGroup,
        pauseDescription = launch.pauseDescription,
        providerName = launch.providerName,
        providerAddonId = launch.providerAddonId,
        contentType = launch.contentType,
        videoId = launch.videoId,
        parentMetaId = launch.parentMetaId,
        parentMetaType = launch.parentMetaType,
        torrentInfoHash = launch.torrentInfoHash,
        torrentFileIdx = launch.torrentFileIdx,
        torrentFilename = launch.torrentFilename,
        torrentTrackers = launch.torrentTrackers,
        initialPositionMs = launch.initialPositionMs,
        initialProgressFraction = launch.initialProgressFraction,
        contentLanguage = launch.contentLanguage,
        subtitleExtras = launch.subtitleExtras,
        launchId = route.launchId,
        sourceFilename = launch.sourceFilename,
        stream = launch.stream,
        onBack = onBack,
        onOpenInExternalPlayer = onOpenInExternalPlayer@{ request ->
            if (!FamilyGate.routeAllowed(launch.profileId, PlaybackRoute.ExternalPlayer)) {
                NuvioToastController.show("Other players are turned off for this profile")
                return@onOpenInExternalPlayer
            }
            val playerLaunch = PlayerLaunch(
                profileId = launch.profileId,
                title = launch.title,
                sourceUrl = request.sourceUrl,
                sourceHeaders = request.sourceHeaders,
                logo = launch.logo,
                poster = launch.poster,
                background = launch.background,
                seasonNumber = launch.seasonNumber,
                episodeNumber = launch.episodeNumber,
                episodeTitle = launch.episodeTitle,
                episodeThumbnail = launch.episodeThumbnail,
                streamTitle = request.streamTitle ?: launch.streamTitle,
                streamSubtitle = launch.streamSubtitle,
                bingeGroup = launch.bingeGroup,
                pauseDescription = launch.pauseDescription,
                providerName = launch.providerName,
                providerAddonId = launch.providerAddonId,
                contentType = launch.contentType,
                videoId = launch.videoId,
                parentMetaId = launch.parentMetaId,
                parentMetaType = launch.parentMetaType,
                initialPositionMs = request.resumePositionMs,
                subtitleExtras = launch.subtitleExtras,
            )
            onExternalPlayerLaunch(playerLaunch)
            val intentResult = ExternalPlayerPlatform.buildIntent(
                request = request,
                playerId = externalPlayerId,
            )
            when (intentResult) {
                is ExternalPlayerIntentResult.Success -> {
                    val launched = launchExternalPlayer(intentResult)
                    if (!launched) {
                        NuvioToastController.show(externalPlayerFailedText)
                    } else if (externalPlayerId == "infuse") {
                        onBack()
                    }
                }
                ExternalPlayerIntentResult.NotConfigured -> {
                    NuvioToastController.show(externalPlayerNotConfiguredText)
                }
                ExternalPlayerIntentResult.Failed -> {
                    NuvioToastController.show(externalPlayerFailedText)
                }
            }
        },
        onOpenExternalUrl = { url ->
            openExternalStreamUrl(url)
        },
        onOpenMetaDetails = { preview ->
            onBack()
            navController.navigate(
                DetailRoute(
                    type = preview.type,
                    id = preview.id,
                    title = preview.name,
                ),
            )
        },
        onPlayMeta = onPlayMeta?.let { play ->
            { preview ->
                onBack()
                play(preview)
            }
        },
        onOpenPartyMedia = onOpenPartyMedia,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Keeps the phone upright while this player route is at the family check or the blocked screen. */
@Composable
private fun HoldPlayerAtFamilyCheck() {
    androidx.compose.runtime.DisposableEffect(Unit) {
        FamilyGate.holdingPlayer.value += 1
        onDispose { FamilyGate.holdingPlayer.value -= 1 }
    }
}
