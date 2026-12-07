package com.nuvio.app.features.player.skip

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.components.TrailerPlayerPopup
import com.nuvio.app.features.details.selectHeroTrailer
import com.nuvio.app.features.details.youtubePlaybackUrl
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.personalization.PreferenceReaction
import com.nuvio.app.features.playback.PostPlayPick
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.matchSentence
import com.nuvio.app.features.recommendations.rememberTitleInsight
import com.nuvio.app.features.playback.PostPlayReason
import com.nuvio.app.features.playback.PostPlayRect
import com.nuvio.app.features.playback.PostPlayWindow
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.action_play
import nuvio.composeapp.generated.resources.detail_tab_trailer
import nuvio.composeapp.generated.resources.poster_action_not_interested
import nuvio.composeapp.generated.resources.post_play_add_to_list
import nuvio.composeapp.generated.resources.post_play_back_to_credits
import nuvio.composeapp.generated.resources.post_play_details
import nuvio.composeapp.generated.resources.post_play_more_options
import nuvio.composeapp.generated.resources.post_play_more_to_watch
import nuvio.composeapp.generated.resources.post_play_pick_title
import nuvio.composeapp.generated.resources.post_play_reason_because
import nuvio.composeapp.generated.resources.post_play_reason_collection
import nuvio.composeapp.generated.resources.post_play_reason_for_you
import nuvio.composeapp.generated.resources.post_play_reason_rated
import nuvio.composeapp.generated.resources.post_play_reason_sequel
import nuvio.composeapp.generated.resources.post_play_reason_similar
import nuvio.composeapp.generated.resources.post_play_remove_from_list
import nuvio.composeapp.generated.resources.reaction_like
import nuvio.composeapp.generated.resources.reaction_like_undo
import nuvio.composeapp.generated.resources.reaction_love
import nuvio.composeapp.generated.resources.reaction_love_undo
import nuvio.composeapp.generated.resources.reaction_not_for_me
import nuvio.composeapp.generated.resources.reaction_not_for_me_undo
import nuvio.composeapp.generated.resources.trailer_no_playable_stream
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The gap kept around the shrunken video; the video's own layout and this panel both read it, so they always agree. */
internal val PostPlayWindowMargin: Dp = 16.dp

/**
 * What a film (or a series finale) shows once its credits begin: the video steps back into a window at the corner of the screen,
 * the same picture and the same sound still playing, and the rest of the screen offers what to watch next. The first pick is
 * featured with its picture, why it was chosen, a short description and what can be done with it (play it, see its trailer, save
 * it, more); the others sit in a strip that changes the featured one.
 *
 * Everything on it works: Play starts the title, Trailer plays its trailer, + saves it to My List, the menu opens its page or
 * hides it for good, tapping the small video or the close button brings the credits back full screen.
 */
@Composable
internal fun MoviePostPlayPanel(
    picks: List<PostPlayPick>,
    onPlay: (MetaPreview) -> Unit,
    onOpenDetails: (MetaPreview) -> Unit,
    onNotInterested: (MetaPreview) -> Unit,
    onDismiss: () -> Unit,
    onTrailerStarted: () -> Unit,
    modifier: Modifier = Modifier,
    /** The reaction the profile has made to a title (like, love, not for me), if any. */
    reactionOf: (MetaPreview) -> PreferenceReaction? = { null },
    /** Makes or takes back a reaction; null takes it back. */
    onReact: (MetaPreview, PreferenceReaction?) -> Unit = { _, _ -> },
) {
    if (picks.isEmpty()) return
    PlatformBackHandler(enabled = true, onBack = onDismiss)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }
        val heightPx = with(density) { maxHeight.roundToPx() }
        val marginPx = with(density) { PostPlayWindowMargin.roundToPx() }
        val window = remember(widthPx, heightPx, marginPx) { PostPlayWindow.rect(widthPx, heightPx, marginPx) }
        val wide = PostPlayWindow.isWide(widthPx, heightPx)

        var selected by remember(picks.map { it.preview.id }) { mutableIntStateOf(0) }
        val featured = picks[selected.coerceIn(0, picks.lastIndex)]
        val preview = featured.preview
        val details by produceState<MetaDetails?>(MetaDetailsRepository.peek(preview.type, preview.id), preview.type, preview.id) {
            val fetched = try {
                MetaDetailsRepository.fetch(preview.type, preview.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
            if (fetched != null) value = fetched
        }
        val artwork = preview.banner ?: preview.landscapePoster ?: preview.rawLandscapePosterUrl ?: details?.background ?: preview.poster

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0B0B))
                .drawWithContent {
                    // Everything but the video's own window is drawn; the window itself is left to the picture that is playing in it.
                    clipRect(
                        left = window.left.toFloat(), top = window.top.toFloat(),
                        right = window.right.toFloat(), bottom = window.bottom.toFloat(),
                        clipOp = ClipOp.Difference,
                    ) { this@drawWithContent.drawContent() }
                },
        ) {
            Crossfade(targetState = artwork, label = "postPlayBackdrop") { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.55f,
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xCC0B0B0B), Color(0xF20B0B0B))),
                ),
            )

            val windowWidthDp = with(density) { window.width.toDp() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(PostPlayWindowMargin),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (wide) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        // The video window is on the left; this space belongs to it.
                        Spacer(Modifier.width(windowWidthDp))
                        FeaturedDetails(
                            pick = featured,
                            details = details,
                            onPlay = onPlay,
                            onOpenDetails = onOpenDetails,
                            onNotInterested = onNotInterested,
                            onTrailerStarted = onTrailerStarted,
                            reactionOf = reactionOf,
                            onReact = onReact,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Spacer(Modifier.height(with(density) { window.height.toDp() }))
                    FeaturedDetails(
                        pick = featured,
                        details = details,
                        onPlay = onPlay,
                        onOpenDetails = onOpenDetails,
                        onNotInterested = onNotInterested,
                        onTrailerStarted = onTrailerStarted,
                        reactionOf = reactionOf,
                        onReact = onReact,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
                if (picks.size > 1) {
                    Text(
                        text = stringResource(Res.string.post_play_more_to_watch),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    PickStrip(picks = picks, selected = selected.coerceIn(0, picks.lastIndex), onSelect = { selected = it }, thumbHeight = if (wide) 72.dp else 90.dp)
                }
            }

            // Tapping the small video, or the close button, brings the credits back full screen.
            val backToCredits = stringResource(Res.string.post_play_back_to_credits)
            Box(
                modifier = Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(window.left, window.top) }
                    .size(with(density) { window.width.toDp() }, with(density) { window.height.toDp() })
                    .semantics { contentDescription = backToCredits }
                    .clickable(role = Role.Button, onClick = onDismiss),
            )
            CircleButton(
                icon = Icons.Rounded.Close,
                description = stringResource(Res.string.action_close),
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(PostPlayWindowMargin).size(34.dp),
            )
        }
    }
}

@Composable
private fun FeaturedDetails(
    pick: PostPlayPick,
    details: MetaDetails?,
    onPlay: (MetaPreview) -> Unit,
    onOpenDetails: (MetaPreview) -> Unit,
    onNotInterested: (MetaPreview) -> Unit,
    onTrailerStarted: () -> Unit,
    reactionOf: (MetaPreview) -> PreferenceReaction?,
    onReact: (MetaPreview, PreferenceReaction?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview = pick.preview
    val scope = rememberCoroutineScope()
    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val saved by remember(library, preview.id, preview.type) { derivedStateOf { LibraryRepository.isSaved(preview.id, preview.type) } }
    var menuOpen by remember(preview.id) { mutableStateOf(false) }

    val familyTrailers = com.nuvio.app.features.family.rememberFamilyFeature(com.nuvio.app.features.family.Feature.Trailers)
    val trailer: MetaTrailer? = remember(details, familyTrailers) { details?.trailers?.takeIf { familyTrailers }?.let(::selectHeroTrailer) }
    val trailerState = rememberPostPlayTrailer(preview.id)
    val uriHandler = LocalUriHandler.current
    val inApp = AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP

    val meta = buildList {
        (preview.releaseInfo ?: details?.releaseInfo)?.takeIf { it.isNotBlank() }?.let(::add)
        (preview.ageRating ?: details?.ageRating)?.takeIf { it.isNotBlank() }?.let(::add)
        (preview.runtime ?: details?.runtime)?.takeIf { it.isNotBlank() }?.let(::add)
        (preview.imdbRating ?: details?.imdbRating)?.takeIf { it.isNotBlank() }?.let { add("★ $it") }
        (preview.genres.ifEmpty { details?.genres.orEmpty() }).take(2).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
    }.joinToString("  ·  ")

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        val insight = rememberTitleInsight(
            ProfileRepository.activeProfileId, preview.id, preview.name, preview.releaseInfo?.trim()?.take(4)?.toIntOrNull(),
        )
        // Why it is here, and (only when the engine really picked it and there is enough history behind it) how strong a match it is.
        val reasonLine = listOfNotNull(reasonText(pick), insight?.let { matchSentence(it) }).joinToString("  ·  ")
        Text(
            text = reasonLine,
            color = Color(0xFFE5B84B),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val logo = preview.logo ?: details?.logo
        if (!logo.isNullOrBlank()) {
            AsyncImage(
                model = logo,
                contentDescription = preview.name,
                modifier = Modifier.height(48.dp).widthIn(max = 260.dp),
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
            )
        } else {
            Text(
                text = preview.name,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (meta.isNotEmpty()) {
            Text(text = meta, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        (preview.description ?: details?.description)?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton(
                label = stringResource(Res.string.action_play),
                icon = Icons.Rounded.PlayArrow,
                filled = true,
                onClick = { onPlay(preview) },
            )
            // Only offered when the title really has a trailer to play.
            if (trailer != null) {
                PillButton(
                    label = stringResource(Res.string.detail_tab_trailer),
                    icon = Icons.Rounded.Movie,
                    filled = false,
                    onClick = {
                        onTrailerStarted()
                        if (inApp) {
                            trailerState.start(scope, trailer)
                        } else {
                            uriHandler.openUri(trailer.youtubePlaybackUrl())
                        }
                    },
                )
            }
            CircleButton(
                icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                description = stringResource(if (saved) Res.string.post_play_remove_from_list else Res.string.post_play_add_to_list),
                onClick = {
                    scope.launch {
                        try {
                            LibraryRepository.toggleSaved(preview.toLibraryItem(savedAtEpochMs = 0L))
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Throwable) {
                            // The saved mark is shown from the library's own state, so a failure simply leaves it as it was.
                        }
                    }
                },
                modifier = Modifier.size(36.dp),
            )
            Box {
                CircleButton(
                    icon = Icons.Rounded.MoreHoriz,
                    description = stringResource(Res.string.post_play_more_options),
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp),
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.post_play_details)) },
                        onClick = { menuOpen = false; onOpenDetails(preview) },
                    )
                    val reaction = reactionOf(preview)
                    DropdownMenuItem(
                        text = { Text(stringResource(if (reaction == PreferenceReaction.LIKE) Res.string.reaction_like_undo else Res.string.reaction_like)) },
                        onClick = { menuOpen = false; onReact(preview, if (reaction == PreferenceReaction.LIKE) null else PreferenceReaction.LIKE) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (reaction == PreferenceReaction.LOVE) Res.string.reaction_love_undo else Res.string.reaction_love)) },
                        onClick = { menuOpen = false; onReact(preview, if (reaction == PreferenceReaction.LOVE) null else PreferenceReaction.LOVE) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (reaction == PreferenceReaction.NOT_FOR_ME) Res.string.reaction_not_for_me_undo else Res.string.reaction_not_for_me)) },
                        onClick = { menuOpen = false; onReact(preview, if (reaction == PreferenceReaction.NOT_FOR_ME) null else PreferenceReaction.NOT_FOR_ME) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.poster_action_not_interested)) },
                        onClick = { menuOpen = false; onNotInterested(preview) },
                    )
                }
            }
        }
    }

    if (trailerState.visible) {
        TrailerPlayerPopup(
            visible = true,
            trailerTitle = trailerState.title,
            trailerType = trailerState.type,
            contentTitle = preview.name,
            playbackSource = trailerState.source,
            isLoading = trailerState.loading,
            errorMessage = trailerState.error,
            onDismiss = trailerState::close,
            onRetry = trailer?.let { t -> { trailerState.start(scope, t) } },
        )
    }
}

@Composable
private fun PickStrip(picks: List<PostPlayPick>, selected: Int, onSelect: (Int) -> Unit, thumbHeight: Dp) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(end = 56.dp),
    ) {
        itemsIndexed(picks, key = { _, pick -> "${pick.preview.type}:${pick.preview.id}" }) { index, pick ->
            val shape = RoundedCornerShape(8.dp)
            val label = stringResource(Res.string.post_play_pick_title, pick.preview.name)
            Box(
                modifier = Modifier
                    .height(thumbHeight)
                    .aspectRatio(16f / 9f)
                    .clip(shape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(
                        BorderStroke(if (index == selected) 2.dp else 1.dp, Color.White.copy(alpha = if (index == selected) 0.95f else 0.18f)),
                        shape,
                    )
                    .semantics { contentDescription = label }
                    .clickable(role = Role.Button) { onSelect(index) },
            ) {
                AsyncImage(
                    model = pick.preview.banner ?: pick.preview.landscapePoster ?: pick.preview.poster,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
                )
                Text(
                    text = pick.preview.name,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun reasonText(pick: PostPlayPick): String = when (pick.reason) {
    PostPlayReason.SEQUEL -> stringResource(Res.string.post_play_reason_sequel, pick.reasonTitle.orEmpty())
    PostPlayReason.SAME_COLLECTION -> stringResource(Res.string.post_play_reason_collection)
    PostPlayReason.BECAUSE_YOU_WATCHED -> stringResource(Res.string.post_play_reason_because, pick.reasonTitle.orEmpty())
    PostPlayReason.PICKED_FOR_YOU -> stringResource(Res.string.post_play_reason_for_you)
    PostPlayReason.SIMILAR -> stringResource(Res.string.post_play_reason_similar, pick.reasonTitle.orEmpty())
    PostPlayReason.HIGHLY_RATED -> stringResource(Res.string.post_play_reason_rated)
}

@Composable
private fun PillButton(label: String, icon: ImageVector, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(shape)
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.16f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = if (filled) 0f else 0.3f)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = if (filled) Color.Black else Color.White, modifier = Modifier.size(20.dp))
        Text(text = label, color = if (filled) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun CircleButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)), CircleShape)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** The trailer of the featured title: resolved on demand, played in the same popup the title's own page uses. */
@Composable
private fun rememberPostPlayTrailer(titleId: String): PostPlayTrailerState = remember(titleId) { PostPlayTrailerState() }

internal class PostPlayTrailerState {
    var visible by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set
    var type by mutableStateOf("")
        private set
    var source by mutableStateOf<TrailerPlaybackSource?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var token = 0

    fun start(scope: kotlinx.coroutines.CoroutineScope, trailer: MetaTrailer) {
        visible = true
        title = trailer.displayName ?: trailer.name
        type = trailer.type
        source = null
        error = null
        loading = true
        val mine = ++token
        scope.launch {
            val resolved = try {
                TrailerPlaybackResolver.resolveFromYouTubeUrl(trailer.youtubePlaybackUrl())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
            if (mine != token) return@launch
            source = resolved
            error = if (resolved == null) getString(Res.string.trailer_no_playable_stream) else null
            loading = false
        }
    }

    fun close() {
        token++
        visible = false
        source = null
        loading = false
        error = null
    }
}
