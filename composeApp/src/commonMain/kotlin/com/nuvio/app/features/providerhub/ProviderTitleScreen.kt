package com.nuvio.app.features.providerhub

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.platformPhysicalTopInset
import com.nuvio.app.navigation.LocalNativeNavigationBarHidden
import com.nuvio.app.navigation.LocalUseNativeNavigation
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.personalization.PreferenceReaction
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.PreferenceFeedbackRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/*
 * A title opened inside a streaming hub, drawn as that service's own title page (Netflix, Disney+, Prime Video, HBO Max,
 * Apple TV, Peacock), from the reference screenshots of each phone app.
 *
 * Only the look is the service's. Every action is the app's own and comes from the regular detail screen: Play resumes or
 * starts the next episode exactly as there, downloads and My List are the app's, and long-pressing an episode opens the
 * usual episode actions. What the page says stays honest:
 *  - "Included with Prime" and similar lines appear only when TMDB lists the title under the service in the hub's region.
 *  - "More Like This" is TMDB's recommendations and similar titles, kept only when the same service carries them there.
 *  - An "Original" mark appears only when the service's own network or studio made the title.
 *  - No picture or sound badges (HD, 5.1, Dolby): the app does not know what the service streams.
 */

/** What the page shows, worked out by the detail screen. */
internal class ProviderTitleState(
    val meta: MetaDetails,
    /** The id the page was opened with ("tmdb:<id>" from a hub), used to find the title on TMDB. */
    val routeId: String,
    val playLabel: String,
    val playEnabled: Boolean,
    /** How far into the title (or the episode Play resumes) the profile is, 0..1, when it is part-way. */
    val heroProgress: Float?,
    val heroRemainingMs: Long?,
    /** The episode Play starts or resumes, for series. */
    val actionVideo: MetaVideo?,
    val isSaved: Boolean,
    val isWatched: Boolean,
)

/** What the page can do; each is the regular detail screen's own action. */
internal class ProviderTitleActions(
    val onBack: () -> Unit,
    val onPlay: () -> Unit,
    val onPlayLongClick: (() -> Unit)?,
    val onPlayFromStart: (() -> Unit)?,
    val onDownload: (() -> Unit)?,
    val onToggleSaved: () -> Unit,
    val onSaveLongClick: () -> Unit,
    val onToggleWatched: () -> Unit,
    val onEpisodePlay: (MetaVideo) -> Unit,
    val onEpisodeLongPress: (MetaVideo) -> Unit,
    val onEpisodeDownload: ((MetaVideo) -> Unit)?,
    /** How far the profile is into an episode, 0..1 (1 when watched), or null. */
    val episodeProgress: (MetaVideo) -> Float?,
    val onOpenTitle: (MetaPreview) -> Unit,
    val onCastClick: ((MetaPerson) -> Unit)?,
    val onTrailer: (MetaTrailer) -> Unit,
)

/** How far into an entry the profile is, 0..1. */
internal fun progressFraction(entry: WatchProgressEntry): Float? = when {
    entry.isEffectivelyCompleted -> 1f
    entry.normalizedProgressPercent != null -> entry.normalizedProgressPercent!! / 100f
    entry.durationMs > 0L -> (entry.lastPositionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
    else -> null
}

// ---------------------------------------------------------------------------------------------------- Facts about the title

private class TitleFacts(val meta: MetaDetails) {
    val episodes: List<MetaVideo> = meta.videos.filter { it.season != null || it.episode != null }
    val isSeries: Boolean = meta.type == "series" || episodes.isNotEmpty()

    /** Seasons in order, specials last. */
    val seasons: List<Int> = episodes.mapNotNull { it.season }.distinct().sortedWith(compareBy<Int>({ it == 0 }, { it }))
    val seasonCount: Int = seasons.count { it > 0 }

    fun episodesOf(season: Int): List<MetaVideo> = episodes.filter { it.season == season }.sortedBy { it.episode ?: 0 }

    val startYear: String? = meta.releaseInfo?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    private val endYear: String? = meta.lastAirDate?.take(4)
        ?.takeIf { meta.status?.lowercase() in setOf("ended", "canceled", "cancelled") }
    val years: String? = if (isSeries && startYear != null && endYear != null && endYear != startYear) "$startYear – $endYear" else startYear
    val minutes: Int? = parseMinutes(meta.runtime)
    val seasonsText: String? = when {
        seasonCount <= 0 -> null
        seasonCount == 1 -> "1 Season"
        else -> "$seasonCount Seasons"
    }
    val cast: List<MetaPerson> = meta.cast.filterNot { it.isCrew }
    val crew: List<MetaPerson> = meta.cast.filter { it.isCrew }
    val directors: List<String> = meta.director.ifEmpty { crew.filter { it.role.equals("Director", true) }.map { it.name } }
    val creators: List<String> = crew.filter { it.role.equals("Creator", true) }.map { it.name }.ifEmpty { if (isSeries) meta.writer.take(3) else emptyList() }

    fun isOriginal(p: StreamingProvider): Boolean =
        meta.networks.any { it.tmdbId != null && it.tmdbId in p.originalNetworks } ||
            meta.productionCompanies.any { it.tmdbId != null && it.tmdbId in p.originalCompanies }

    fun defaultSeason(action: MetaVideo?): Int =
        action?.season?.takeIf { it in seasons } ?: seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 1
}

private fun parseMinutes(text: String?): Int? {
    val s = text?.lowercase()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val hours = Regex("(\\d+)\\s*h").find(s)
    if (hours != null) {
        val rest = s.substring(hours.range.last + 1)
        val mins = Regex("(\\d+)\\s*m").find(rest)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return hours.groupValues[1].toInt() * 60 + mins
    }
    return Regex("(\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..600 }
}

/** "1h 32m" / "45m". */
private fun hm(minutes: Int): String = if (minutes >= 60) "${minutes / 60}h" + (if (minutes % 60 > 0) " ${minutes % 60}m" else "") else "${minutes}m"

/** "1 hr 32 min" / "45 min" (Apple TV, Disney+). */
private fun hrMin(minutes: Int): String = if (minutes >= 60) "${minutes / 60} hr" + (if (minutes % 60 > 0) " ${minutes % 60} min" else "") else "$minutes min"

private fun remainingMinutes(ms: Long?): Int? = ms?.let { ((it + 59_999) / 60_000).toInt() }?.takeIf { it > 0 }

private fun seasonName(season: Int): String = if (season == 0) "Specials" else "Season $season"

private fun MetaVideo.isUpcoming(today: String): Boolean = released?.take(10)?.let { it.length == 10 && it > today } == true

private fun MetaTrailer.thumbnail(): String? = if (site.equals("YouTube", true)) "https://img.youtube.com/vi/$key/hqdefault.jpg" else null

// ---------------------------------------------------------------------------------------------------- Related titles

private class Related(val items: List<MetaPreview>, val carried: Boolean?, val region: String)

private suspend fun loadRelated(p: StreamingProvider, meta: MetaDetails, routeId: String): Related = try {
    val ctx = ProviderHubEngine.open(p)
    val region = ProviderHubEngine.regionName(ctx.region)
    val ref = ProviderHubEngine.tmdbRef(meta.type, routeId)
        ?: ProviderHubEngine.tmdbRef(meta.type, meta.id)
        ?: meta.imdbId?.let { ProviderHubEngine.tmdbRef(meta.type, it) }
    if (ref == null) {
        Related(emptyList(), null, region)
    } else {
        coroutineScope {
            val carried = async { ProviderHubEngine.carried(ctx, ref) != null }
            val more = async { ProviderHubEngine.moreLikeThis(ctx, ref) }
            Related(more.await(), carried.await(), region)
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    Related(emptyList(), null, "")
}

// ---------------------------------------------------------------------------------------------------- The page

private enum class TitleTab { Episodes, Related, Extras, Details }

private fun tabsFor(p: StreamingProvider, facts: TitleFacts): List<TitleTab> {
    val hasTrailers = facts.meta.trailers.isNotEmpty()
    return buildList {
        if (facts.isSeries && facts.episodes.isNotEmpty()) add(TitleTab.Episodes)
        add(TitleTab.Related)
        if (hasTrailers) add(TitleTab.Extras)
        if (p.id != StreamingProviderId.Netflix) add(TitleTab.Details)
    }
}

private fun tabLabel(p: StreamingProvider, tab: TitleTab): String = when (p.id) {
    StreamingProviderId.Netflix -> when (tab) {
        TitleTab.Episodes -> "Episodes"; TitleTab.Related -> "More Like This"; TitleTab.Extras -> "Trailers & More"; TitleTab.Details -> "Details"
    }
    StreamingProviderId.DisneyPlus -> when (tab) {
        TitleTab.Episodes -> "EPISODES"; TitleTab.Related -> "SUGGESTED"; TitleTab.Extras -> "EXTRAS"; TitleTab.Details -> "DETAILS"
    }
    StreamingProviderId.PrimeVideo -> when (tab) {
        TitleTab.Episodes -> "Episodes"; TitleTab.Related -> "Related"; TitleTab.Extras -> "Trailers"; TitleTab.Details -> "More details"
    }
    else -> when (tab) {
        TitleTab.Episodes -> "Episodes"; TitleTab.Related -> "You May Also Like"; TitleTab.Extras -> "Extras"; TitleTab.Details -> "Details"
    }
}

@Composable
internal fun ProviderTitlePage(provider: StreamingProvider, state: ProviderTitleState, actions: ProviderTitleActions) {
    val p = provider
    val t = p.theme
    val meta = state.meta
    val facts = remember(meta) { TitleFacts(meta) }
    val related by produceState<Related?>(null, p.id, state.routeId, meta.id) { value = loadRelated(p, meta, state.routeId) }
    val tabs = remember(p.id, facts) { tabsFor(p, facts) }
    var tab by remember(meta.id) { mutableStateOf(tabs.first()) }
    var season by remember(meta.id) { mutableStateOf(facts.defaultSeason(state.actionVideo)) }
    val listState = rememberLazyListState()
    // The bar turns solid once most of the artwork has scrolled away, not only after the whole hero has.
    val fillAfterPx = with(LocalDensity.current) { 260.dp.toPx() }
    val scrolled by remember(fillAfterPx) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > fillAfterPx }
    }
    val today = remember { CurrentDateProvider.todayIsoDate() }
    BoxWithConstraints(Modifier.fillMaxSize().background(t.bg)) {
      // iPad: the artwork stays full width with a capped height; everything else sits in a centred reading column.
      val layout = TitleLayout(wide = maxWidth >= 600.dp, width = maxWidth, height = maxHeight)
      val ctx = TitleContext(p, state, actions, facts, related, today, layout.wide)
      CompositionLocalProvider(LocalTitleLayout provides layout) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item(key = "hero") {
                when (p.id) {
                    StreamingProviderId.Netflix -> NetflixHero(ctx)
                    StreamingProviderId.DisneyPlus -> DisneyHero(ctx)
                    StreamingProviderId.PrimeVideo -> PrimeHero(ctx)
                    StreamingProviderId.HboMax -> HboHero(ctx)
                    StreamingProviderId.AppleTv -> AppleHero(ctx)
                    StreamingProviderId.Peacock -> PeacockHero(ctx)
                }
            }
            when (p.id) {
                StreamingProviderId.HboMax -> hboBody(ctx, season) { season = it }
                StreamingProviderId.AppleTv -> appleBody(ctx, season) { season = it }
                else -> tabbedBody(ctx, tabs, tab, { tab = it }, season) { season = it }
            }
            item(key = "bottom") { Spacer(Modifier.height(nuvioSafeBottomPadding(40.dp))) }
        }
        TitleTopBar(ctx, scrolled)
      }
    }
}

/** Phone or tablet, and the page's size. */
private class TitleLayout(val wide: Boolean, val width: Dp, val height: Dp)

private val LocalTitleLayout = staticCompositionLocalOf { TitleLayout(false, 0.dp, 0.dp) }

/** The widest the text, buttons and lists get on a tablet. */
private val PAGE_MAX = 760.dp

/** Full width on a phone; a centred column no wider than [PAGE_MAX] on a tablet. */
@Composable
private fun Modifier.pageColumn(): Modifier =
    if (LocalTitleLayout.current.wide) this.widthIn(max = PAGE_MAX).fillMaxWidth() else this.fillMaxWidth()

/** Hero artwork: [ratio] (width / height) on a phone; on a tablet full width with the height capped to 62% of the screen. */
@Composable
private fun Modifier.heroArt(ratio: Float): Modifier {
    val l = LocalTitleLayout.current
    return if (!l.wide) this.fillMaxWidth().aspectRatio(ratio) else this.fillMaxWidth().height(minOf(l.width / ratio, l.height * 0.62f))
}


/** Everything a section needs, in one place. */
private class TitleContext(
    val p: StreamingProvider,
    val state: ProviderTitleState,
    val actions: ProviderTitleActions,
    val facts: TitleFacts,
    val related: Related?,
    val today: String,
    /** A tablet-width page (see [TitleLayout]). */
    val wide: Boolean = false,
) {
    val meta: MetaDetails get() = state.meta
    val t: HubTheme get() = p.theme
}

/** The physical top inset (status bar / island), not counting a native toolbar above the page. */
@Composable
private fun topInset(): Dp = if (LocalUseNativeNavigation.current) platformPhysicalTopInset() else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/** True when iOS draws its own back button over the page, so the page must not draw a second one. */
@Composable
private fun nativeBackShown(): Boolean = LocalUseNativeNavigation.current && !LocalNativeNavigationBarHidden.current

// ---------------------------------------------------------------------------------------------------- Top bar

@Composable
private fun TitleTopBar(ctx: TitleContext, scrolled: Boolean) {
    val p = ctx.p
    val t = ctx.t
    val top = topInset()
    val native = nativeBackShown()
    if (p.id == StreamingProviderId.Netflix) {
        // Netflix: a round close button over the artwork, nothing else (iOS shows its own back button instead).
        // Once the artwork has scrolled away, a solid strip keeps text out from under the status bar.
        if (scrolled) Box(Modifier.fillMaxWidth().height(top).background(t.bg))
        if (native) return
        Box(Modifier.fillMaxWidth().padding(top = top + 8.dp, end = 12.dp), contentAlignment = Alignment.TopEnd) {
            RoundIcon(Icons.Rounded.Close, "Close", Color(0xCC181818), Color.White, 32.dp, onClick = ctx.actions.onBack)
        }
        return
    }
    val filled = scrolled
    Row(
        Modifier.fillMaxWidth()
            .background(if (filled) t.bg else Color.Transparent)
            .padding(top = top + 4.dp, bottom = 6.dp, start = 8.dp, end = 8.dp)
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val plain = p.id == StreamingProviderId.PrimeVideo || p.id == StreamingProviderId.HboMax
        if (native) {
            Spacer(Modifier.width(48.dp))
        } else if (plain && !filled) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x55000000)).clickable(role = Role.Button, onClick = ctx.actions.onBack).semantics { contentDescription = "Back" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        } else if (plain) {
            Box(Modifier.size(40.dp).clickable(role = Role.Button, onClick = ctx.actions.onBack).semantics { contentDescription = "Back" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        } else {
            RoundIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", Color(0x66000000), Color.White, 38.dp, onClick = ctx.actions.onBack)
        }
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (filled) {
                Text(
                    ctx.meta.name,
                    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = t.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(if (p.id == StreamingProviderId.DisneyPlus) Alignment.CenterStart else Alignment.Center),
                )
            }
        }
        if (p.id == StreamingProviderId.AppleTv) {
            // Apple TV keeps "Up Next" and download at the top right.
            RoundIcon(if (ctx.state.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, if (ctx.state.isSaved) "Remove from Up Next" else "Add to Up Next", Color(0x66000000), Color.White, 36.dp, onClick = ctx.actions.onToggleSaved)
            ctx.actions.onDownload?.let { download ->
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Rounded.Download, "Download", Color(0x66000000), Color.White, 36.dp, onClick = download)
            }
        } else {
            Spacer(Modifier.width(40.dp))
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, bg: Color, tint: Color, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.62f))
    }
}

// ---------------------------------------------------------------------------------------------------- Shared pieces

@Composable
private fun Backdrop(url: String?, modifier: Modifier, fadeTo: Color?, fadeStart: Float = 0.55f, topShade: Boolean = false) {
    Box(modifier) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (topShade) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.3f).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))))
        }
        if (fadeTo != null) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color.Transparent, fadeStart to Color.Transparent, 1f to fadeTo),
                ),
            )
        }
    }
}

/** The title's logo art when it has one, its name otherwise. */
@Composable
private fun TitleArt(ctx: TitleContext, align: Alignment.Horizontal, maxHeight: Dp, maxWidthFraction: Float, fallback: TextStyle, modifier: Modifier = Modifier) {
    val logo = ctx.meta.logo
    var failed by remember(logo) { mutableStateOf(false) }
    Box(modifier.fillMaxWidth(), contentAlignment = if (align == Alignment.CenterHorizontally) Alignment.Center else Alignment.CenterStart) {
        if (!logo.isNullOrBlank() && !failed) {
            AsyncImage(
                model = logo,
                contentDescription = ctx.meta.name,
                contentScale = ContentScale.Fit,
                alignment = if (align == Alignment.CenterHorizontally) Alignment.Center else Alignment.CenterStart,
                onError = { failed = true },
                modifier = Modifier.fillMaxWidth(maxWidthFraction).heightIn(max = maxHeight).height(maxHeight),
            )
        } else {
            Text(
                ctx.meta.name,
                style = fallback,
                color = ctx.t.ink,
                textAlign = if (align == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.press(onClick: () -> Unit, onLongClick: (() -> Unit)?, label: String? = null): Modifier =
    this.combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)

/** A thin progress line. */
@Composable
private fun ProgressLine(fraction: Float, track: Color, fill: Brush, height: Dp = 3.dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().background(fill))
    }
}

/** An episode or title image with the profile's progress along its bottom edge. */
@Composable
private fun Thumb(url: String?, progress: Float?, bar: Color, corner: Dp, play: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(corner)).background(Color(0xFF1A1A1A))) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (play) {
            Box(
                Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(Color(0x88000000)).border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
        }
        if (progress != null && progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.03f, 1f)).fillMaxHeight().background(bar))
            }
        }
    }
}

@Composable
private fun RatingBox(text: String, color: Color, modifier: Modifier = Modifier, filled: Color? = null) {
    Box(
        modifier
            .clip(RoundedCornerShape(3.dp))
            .then(if (filled != null) Modifier.background(filled) else Modifier.border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(3.dp)))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) { Text(text, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = color) }
}

/** An icon with a caption under it (Netflix, Disney+, Prime Video action rows). */
@Composable
private fun CaptionedAction(icon: ImageVector, label: String, tint: Color, caption: Color, onClick: () -> Unit, captionStyle: TextStyle = TextStyle(fontSize = 11.sp), modifier: Modifier = Modifier) {
    Column(
        modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
        Text(label, style = captionStyle, color = caption, maxLines = 1)
    }
}

@Composable
private fun rememberReaction(type: String, id: String): Pair<PreferenceReaction?, (PreferenceReaction) -> Unit> {
    val profileId = ProfileRepository.activeProfileId
    val version by PreferenceFeedbackRepository.version.collectAsState()
    val current = remember(version, profileId, type, id) { PreferenceFeedbackRepository.reactionFor(profileId, type, id) }
    return current to { target: PreferenceReaction ->
        PreferenceFeedbackRepository.setReaction(profileId, type, id, if (PreferenceFeedbackRepository.reactionFor(profileId, type, id) == target) null else target)
    }
}

/** The episode Play acts on, "S3:E3 The Coup" style. */
private fun episodeHeading(video: MetaVideo, sep: String = ":", spaced: Boolean = false): String {
    val code = if (spaced) "S${video.season ?: 1} E${video.episode ?: 1}" else "S${video.season ?: 1}${sep}E${video.episode ?: 1}"
    return "$code ${video.title}".trim()
}

private fun castLine(facts: TitleFacts, count: Int = 3): String? = facts.cast.take(count).map { it.name }.takeIf { it.isNotEmpty() }?.joinToString(", ")

// ---------------------------------------------------------------------------------------------------- Netflix

@Composable
private fun NetflixHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    val top = topInset()
    val (reaction, react) = rememberReaction(ctx.meta.type, ctx.meta.id)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(top))
        Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.heroArt(16f / 9f), fadeTo = null)
        if (s.heroProgress != null) {
            ProgressLine(s.heroProgress, Color(0xFF4D4D4D), Brush.horizontalGradient(listOf(Color(0xFFE50914), Color(0xFFE50914))), 3.dp)
        }
        Column(Modifier.pageColumn().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (f.isOriginal(ctx.p)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("N", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Black), color = Color(0xFFE50914))
                    Text(if (f.isSeries) "S E R I E S" else "F I L M", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp), color = t.ink2)
                }
            }
            Text(ctx.meta.name, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold), color = t.ink)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                f.years?.let { Text(it, style = TextStyle(fontSize = 13.sp), color = t.ink2) }
                ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, Color(0xFFDDDDDD), filled = Color(0xFF414141)) }
                (if (f.isSeries) f.seasonsText else f.minutes?.let(::hm))?.let { Text(it, style = TextStyle(fontSize = 13.sp), color = t.ink2) }
            }
            NetflixButton(s.playLabel, Icons.Rounded.PlayArrow, Color.White, Color.Black, ctx.actions.onPlay, ctx.actions.onPlayLongClick, enabled = s.playEnabled)
            ctx.actions.onDownload?.let { download ->
                val label = s.actionVideo?.let { "Download S${it.season ?: 1}:E${it.episode ?: 1}" } ?: "Download"
                NetflixButton(label, Icons.Rounded.Download, Color(0xFF262626), Color.White, download, null)
            }
            remainingMinutes(s.heroRemainingMs)?.let { Text("${hm(it)} remaining", style = TextStyle(fontSize = 12.sp), color = t.ink2) }
            val episode = s.actionVideo
            if (episode != null) {
                Text(episodeHeading(episode), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = t.ink)
                (episode.overview ?: ctx.meta.description)?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp), color = t.ink) }
            } else {
                ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp), color = t.ink) }
            }
            castLine(f)?.let { Text("Cast: $it", style = TextStyle(fontSize = 12.sp), color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val makers = if (f.isSeries) f.creators else f.directors
            if (makers.isNotEmpty()) {
                Text((if (f.isSeries) "Creators: " else "Director: ") + makers.take(3).joinToString(", "), style = TextStyle(fontSize = 12.sp), color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CaptionedAction(if (s.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, "My List", Color.White, t.muted, ctx.actions.onToggleSaved)
                CaptionedAction(if (reaction == PreferenceReaction.LIKE) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, if (reaction == PreferenceReaction.LIKE) "Rated" else "Rate", Color.White, t.muted, { react(PreferenceReaction.LIKE) })
                ctx.meta.trailers.firstOrNull()?.let { trailer -> CaptionedAction(Icons.Rounded.Movie, "Trailer", Color.White, t.muted, { ctx.actions.onTrailer(trailer) }) }
            }
            LetterboxdAfterReaction(ctx, reaction)
        }
    }
}

@Composable
private fun NetflixButton(label: String, icon: ImageVector, bg: Color, fg: Color, onClick: () -> Unit, onLongClick: (() -> Unit)?, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(4.dp)).background(if (enabled) bg else bg.copy(alpha = 0.5f))
            .press(onClick, onLongClick, label),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------------- Disney+

@Composable
private fun DisneyHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heroArt(0.92f)) {
            Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.fillMaxSize(), fadeTo = t.bg, fadeStart = 0.45f, topShade = true)
            TitleArt(
                ctx, Alignment.CenterHorizontally, 96.dp, 0.72f,
                TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold),
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
        Column(Modifier.pageColumn().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, t.ink, filled = Color(0x33FFFFFF)) }
            val line = listOfNotNull(f.years, if (f.isSeries) f.seasonsText else f.minutes?.let(::hrMin), ctx.meta.genres.take(2).takeIf { it.isNotEmpty() }?.joinToString(", "))
            if (line.isNotEmpty()) Text(line.joinToString(" • "), style = TextStyle(fontSize = 13.sp), color = t.ink2, textAlign = TextAlign.Center)
            if (s.heroProgress != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProgressLine(s.heroProgress, Color(0x33FFFFFF), Brush.horizontalGradient(listOf(Color(0xFF1ECBE1), Color(0xFF1ECBE1))), 3.dp, Modifier.weight(1f))
                    remainingMinutes(s.heroRemainingMs)?.let { Text("$it min left", style = TextStyle(fontSize = 12.sp), color = t.ink2) }
                }
            }
            val label = (if (s.heroProgress != null) "Continue" else s.playLabel).uppercase()
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(5.dp)).background(if (s.playEnabled) Color(0xFFF9F9F9) else Color(0x80F9F9F9))
                    .press(ctx.actions.onPlay, ctx.actions.onPlayLongClick, label),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF0E0B14), modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp), color = Color(0xFF0E0B14))
            }
            val caption = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                ctx.actions.onPlayFromStart?.let { CaptionedAction(Icons.Rounded.Replay, "RESTART", t.ink, t.ink2, it, caption) }
                CaptionedAction(if (s.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, "WATCHLIST", if (s.isSaved) Color(0xFF1ECBE1) else t.ink, t.ink2, ctx.actions.onToggleSaved, caption)
                ctx.meta.trailers.firstOrNull()?.let { trailer -> CaptionedAction(Icons.Rounded.Movie, "TRAILER", t.ink, t.ink2, { ctx.actions.onTrailer(trailer) }, caption) }
                ctx.actions.onDownload?.let { CaptionedAction(Icons.Rounded.Download, "DOWNLOAD", t.ink, t.ink2, it, caption) }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val episode = s.actionVideo
                if (episode != null) {
                    Text(episodeHeading(episode), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = t.ink)
                    (episode.overview ?: ctx.meta.description)?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                } else {
                    ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

// ---------------------------------------------------------------------------------------------------- Prime Video

@Composable
private fun PrimeHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    val (reaction, react) = rememberReaction(ctx.meta.type, ctx.meta.id)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heroArt(1.25f)) {
            Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.fillMaxSize(), fadeTo = t.bg, fadeStart = 0.5f, topShade = true)
        }
        Column(Modifier.pageColumn().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TitleArt(ctx, Alignment.Start, 78.dp, 0.75f, TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold))
            if (ctx.related?.carried == true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF1A98FF), modifier = Modifier.size(17.dp))
                    Text(ctx.p.availabilityLabel, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = t.ink)
                }
            }
            if (s.heroProgress != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProgressLine(s.heroProgress, Color(0x33FFFFFF), Brush.horizontalGradient(listOf(Color(0xFF1A98FF), Color(0xFF1A98FF))), 4.dp, Modifier.weight(1f))
                    remainingMinutes(s.heroRemainingMs)?.let { Text("${hm(it)} left", style = TextStyle(fontSize = 12.sp), color = t.ink2) }
                }
            }
            val label = when {
                s.heroProgress != null -> s.playLabel
                !f.isSeries -> "Play movie"
                else -> s.playLabel
            }
            PrimeButton(label, Icons.Rounded.PlayArrow, Color.White, Color(0xFF0F171E), ctx.actions.onPlay, ctx.actions.onPlayLongClick, s.playEnabled)
            ctx.actions.onDownload?.let { PrimeButton("Download", Icons.Rounded.Download, Color(0xFF33414E), Color.White, it, null) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CaptionedAction(if (s.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, "Watchlist", Color.White, t.ink2, ctx.actions.onToggleSaved, TextStyle(fontSize = 12.sp))
                CaptionedAction(if (reaction == PreferenceReaction.LIKE) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, "Like", Color.White, t.ink2, { react(PreferenceReaction.LIKE) }, TextStyle(fontSize = 12.sp))
                CaptionedAction(if (reaction == PreferenceReaction.NOT_FOR_ME) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown, "Not for me", Color.White, t.ink2, { react(PreferenceReaction.NOT_FOR_ME) }, TextStyle(fontSize = 12.sp))
                ctx.meta.trailers.firstOrNull()?.let { trailer -> CaptionedAction(Icons.Rounded.Movie, "Trailer", Color.White, t.ink2, { ctx.actions.onTrailer(trailer) }, TextStyle(fontSize = 12.sp)) }
            }
            LetterboxdAfterReaction(ctx, reaction)
            ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            val bits = listOfNotNull(
                ctx.meta.imdbRating?.takeIf { it.isNotBlank() }?.let { "IMDb $it" },
                f.startYear,
                if (f.isSeries) f.seasonsText else f.minutes?.let { "${it} min" },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (bits.isNotEmpty()) Text(bits.joinToString("   "), style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = t.ink2)
                ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, t.ink2) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PrimeButton(label: String, icon: ImageVector, bg: Color, fg: Color, onClick: () -> Unit, onLongClick: (() -> Unit)?, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(8.dp)).background(if (enabled) bg else bg.copy(alpha = 0.5f))
            .press(onClick, onLongClick, label),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------------- HBO Max

private val hboGradient = Brush.horizontalGradient(listOf(Color(0xFF8E5BFF), Color(0xFF3A5BFF), Color(0xFF34B6FF)))

@Composable
private fun HboHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heroArt(0.82f)) {
            Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.fillMaxSize(), fadeTo = t.bg, fadeStart = 0.4f, topShade = true)
            Column(Modifier.align(Alignment.BottomCenter).pageColumn().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape)
                            .press(ctx.actions.onPlay, ctx.actions.onPlayLongClick, s.playLabel),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(38.dp)) }
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = ctx.actions.onToggleSaved).semantics { contentDescription = if (s.isSaved) "Remove from My List" else "Add to My List" }, contentAlignment = Alignment.Center) {
                        Icon(if (s.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    ctx.actions.onDownload?.let { download ->
                        Spacer(Modifier.width(12.dp))
                        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = download).semantics { contentDescription = "Download" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
                ProgressLine(s.heroProgress ?: 0f, Color(0x33FFFFFF), hboGradient, 3.dp)
            }
        }
        Column(Modifier.pageColumn().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ctx.meta.name, style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp), color = t.ink)
            s.actionVideo?.let { episode ->
                Text("S${episode.season ?: 1} E${episode.episode ?: 1}: ${episode.title}", style = TextStyle(fontSize = 19.sp), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                val minutes = s.actionVideo?.runtime ?: f.minutes
                minutes?.let { Text("$it MIN", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = t.ink2) }
                ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, Color(0xFF1A1A1A), filled = Color(0xFFF2C94C)) }
                f.startYear?.let { Text(it, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = t.ink2) }
                if (f.isSeries) f.seasonsText?.let { Text(it.uppercase(), style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = t.ink2) }
            }
            ((s.actionVideo?.overview) ?: ctx.meta.description)?.let {
                Text(it, style = TextStyle(fontSize = 15.sp, lineHeight = 21.sp), color = t.ink2, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun LazyListScope.hboBody(ctx: TitleContext, season: Int, onSeason: (Int) -> Unit) {
    val f = ctx.facts
    val t = ctx.t
    if (f.isSeries && f.seasons.isNotEmpty()) {
        item(key = "hbo-seasons") {
            Row(
                Modifier.pageColumn().padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                Text("Seasons", style = TextStyle(fontSize = 17.sp), color = t.ink2, modifier = Modifier.padding(bottom = 10.dp))
                f.seasons.forEach { number ->
                    val selected = number == season
                    Column(Modifier.clickable(role = Role.Tab) { onSeason(number) }.semantics { contentDescription = seasonName(number) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (number == 0) "Specials" else number.toString(), style = TextStyle(fontSize = 18.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal), color = if (selected) t.ink else t.ink2)
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.width(if (number == 0) 70.dp else 36.dp).height(3.dp).background(if (selected) hboGradient else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        }
        items(f.episodesOf(season), key = { "hbo-ep:" + it.id + ":" + it.season + ":" + it.episode }) { video -> HboEpisode(ctx, video) }
    }
    relatedRow(ctx, "hbo", if (f.isSeries) "More Like This" else "You May Also Like", large = true)
    trailersRow(ctx, "hbo", "Extras")
    castRow(ctx, "hbo", "Cast & Crew")
    item(key = "hbo-details") { DetailsBlock(ctx, Modifier.pageColumn().padding(horizontal = 18.dp, vertical = 12.dp)) }
}

@Composable
private fun HboEpisode(ctx: TitleContext, video: MetaVideo) {
    val t = ctx.t
    val upcoming = video.isUpcoming(ctx.today)
    Column(
        Modifier.pageColumn().press({ ctx.actions.onEpisodePlay(video) }, { ctx.actions.onEpisodeLongPress(video) }, "Play ${video.title}")
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Thumb(video.thumbnail ?: ctx.meta.background, ctx.actions.episodeProgress(video), Color(0xFF3A5BFF), 4.dp, play = false, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${video.episode ?: ""}. ${video.title}".trimStart('.', ' '), style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (upcoming) "AVAILABLE ${HubDates.pretty(video.released!!.take(10)).uppercase()}" else video.runtime?.let { "$it MIN" } ?: "",
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = t.ink2,
                )
            }
            ctx.actions.onEpisodeDownload?.takeIf { !upcoming }?.let { download ->
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { download(video) }.semantics { contentDescription = "Download ${video.title}" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }
        video.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp), color = t.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

// ---------------------------------------------------------------------------------------------------- Apple TV

@Composable
private fun AppleHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heroArt(0.8f)) {
            Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.fillMaxSize(), fadeTo = t.bg, fadeStart = 0.42f, topShade = true)
            Column(Modifier.align(Alignment.BottomCenter).pageColumn().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (f.isOriginal(ctx.p)) Text(ctx.p.originalLabel, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = t.ink2)
                TitleArt(ctx, Alignment.CenterHorizontally, 92.dp, 0.78f, TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp))
                val bits = listOfNotNull(
                    ctx.meta.genres.firstOrNull(),
                    f.startYear,
                    (s.actionVideo?.runtime ?: f.minutes)?.let(::hrMin),
                )
                val line = buildAnnotatedString {
                    append(bits.joinToString(" · "))
                    if (ctx.related?.carried == true) {
                        if (bits.isNotEmpty()) append(" · ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = t.ink)) { append("Apple TV ›") }
                    }
                }
                if (line.isNotEmpty()) Text(line, style = TextStyle(fontSize = 13.sp), color = t.ink2, textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.pageColumn().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height(4.dp))
            val label = when {
                s.heroProgress != null && f.isSeries -> "Resume Episode"
                s.heroProgress != null -> "Resume"
                else -> s.playLabel
            }
            Row(
                Modifier.fillMaxWidth(0.78f).height(50.dp).clip(RoundedCornerShape(14.dp)).background(if (s.playEnabled) Color.White else Color(0x80FFFFFF))
                    .press(ctx.actions.onPlay, ctx.actions.onPlayLongClick, label),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = Color.Black, maxLines = 1)
            }
            if (s.heroProgress != null) {
                Row(Modifier.fillMaxWidth(0.78f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProgressLine(s.heroProgress, Color(0x40FFFFFF), Brush.horizontalGradient(listOf(Color.White, Color.White)), 4.dp, Modifier.weight(1f))
                    remainingMinutes(s.heroRemainingMs)?.let { Text("$it min left", style = TextStyle(fontSize = 12.sp), color = t.ink2) }
                }
            }
            val episode = s.actionVideo
            val text = buildAnnotatedString {
                if (episode != null) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = t.ink)) { append("S${episode.season ?: 1}, E${episode.episode ?: 1} · ${episode.title}: ") }
                    append(episode.overview ?: ctx.meta.description.orEmpty())
                } else {
                    append(ctx.meta.description.orEmpty())
                }
            }
            if (text.isNotBlank()) Text(text, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink2, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, t.ink2) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun LazyListScope.appleBody(ctx: TitleContext, season: Int, onSeason: (Int) -> Unit) {
    val f = ctx.facts
    val t = ctx.t
    if (f.isSeries && f.seasons.isNotEmpty()) {
        item(key = "apple-season") {
            Box(Modifier.pageColumn().padding(horizontal = 20.dp, vertical = 6.dp)) {
                SeasonPicker(ctx, season, onSeason) { label, open ->
                    Row(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(t.raised).clickable(role = Role.Button, onClick = open).padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = t.ink)
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = t.ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        item(key = "apple-episodes") {
            LazyRow(Modifier.pageColumn(), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(f.episodesOf(season), key = { it.id + ":" + it.season + ":" + it.episode }) { video -> AppleEpisodeCard(ctx, video) }
            }
        }
    }
    relatedRow(ctx, "apple", "Related", large = false)
    trailersRow(ctx, "apple", "Trailers")
    castRow(ctx, "apple", "Cast & Crew")
    item(key = "apple-about") {
        Column(Modifier.pageColumn().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("About", style = rowTitleStyle(ctx.p), color = t.ink)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ctx.meta.name, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = t.ink)
                ctx.meta.genres.takeIf { it.isNotEmpty() }?.let { Text(it.take(3).joinToString(", ").uppercase(), style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp), color = t.muted) }
                ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink2) }
            }
            Text("Information", style = rowTitleStyle(ctx.p), color = t.ink, modifier = Modifier.padding(top = 8.dp))
            InfoGrid(ctx)
        }
    }
}

@Composable
private fun AppleEpisodeCard(ctx: TitleContext, video: MetaVideo) {
    val t = ctx.t
    val upcoming = video.isUpcoming(ctx.today)
    Column(
        Modifier.width(270.dp).clip(RoundedCornerShape(12.dp)).press({ ctx.actions.onEpisodePlay(video) }, { ctx.actions.onEpisodeLongPress(video) }, "Play ${video.title}"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Thumb(video.thumbnail ?: ctx.meta.background, ctx.actions.episodeProgress(video), Color.White, 12.dp, play = false, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(
            if (upcoming) "COMING ${HubDates.pretty(video.released!!.take(10)).uppercase()}" else "EPISODE ${video.episode ?: ""}",
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
            color = t.muted,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(video.title, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        video.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp), color = t.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        video.runtime?.let { Text(hrMin(it), style = TextStyle(fontSize = 12.sp), color = t.muted) }
    }
}

// ---------------------------------------------------------------------------------------------------- Peacock

@Composable
private fun PeacockHero(ctx: TitleContext) {
    val t = ctx.t
    val s = ctx.state
    val f = ctx.facts
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.heroArt(1.3f)) {
            Backdrop(ctx.meta.background ?: ctx.meta.poster, Modifier.fillMaxSize(), fadeTo = t.bg, fadeStart = 0.55f, topShade = true)
        }
        Column(Modifier.pageColumn().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TitleArt(ctx, Alignment.Start, 84.dp, 0.72f, TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Black))
            val bits = listOfNotNull(
                f.startYear,
                ctx.meta.genres.firstOrNull(),
                if (f.isSeries) f.seasonsText else f.minutes?.let(::hm),
            )
            if (bits.isNotEmpty()) Text(bits.joinToString(" · "), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = t.ink)
            ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink2, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            castLine(f)?.let {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = t.muted)) { append("Starring  ") }
                        withStyle(SpanStyle(color = t.ink, fontWeight = FontWeight.Medium)) { append(it) }
                    },
                    style = TextStyle(fontSize = 13.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, t.ink2) }
            if (s.heroProgress != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProgressLine(s.heroProgress, Color(0x33FFFFFF), Brush.horizontalGradient(listOf(Color(0xFFFCCC12), Color(0xFFF5A623))), 3.dp, Modifier.weight(1f))
                    remainingMinutes(s.heroRemainingMs)?.let { Text("${hm(it)} left", style = TextStyle(fontSize = 12.sp), color = t.ink2) }
                }
            }
            val label = when {
                s.heroProgress != null -> "Resume"
                f.isSeries -> s.playLabel
                else -> "Watch Now"
            }.uppercase()
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp))
                    .background(if (s.playEnabled) Brush.horizontalGradient(listOf(Color(0xFFFCD535), Color(0xFFF3B61F))) else Brush.horizontalGradient(listOf(Color(0x80FCD535), Color(0x80F3B61F))))
                    .press(ctx.actions.onPlay, ctx.actions.onPlayLongClick, label),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF111111), modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp), color = Color(0xFF111111), maxLines = 1)
            }
            PeacockPill(if (s.isSaved) Icons.Rounded.Check else Icons.Rounded.Add, "MY STUFF", ctx.actions.onToggleSaved, ctx.actions.onSaveLongClick)
            ctx.actions.onDownload?.let { PeacockPill(Icons.Rounded.Download, "DOWNLOAD", it, null) }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun PeacockPill(icon: ImageVector, label: String, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp)).background(Color(0xFF202020)).press(onClick, onLongClick, label),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp), color = Color.White)
    }
}

// ---------------------------------------------------------------------------------------------------- Tabbed body (Netflix, Disney+, Prime Video, Peacock)

private fun LazyListScope.tabbedBody(ctx: TitleContext, tabs: List<TitleTab>, tab: TitleTab, onTab: (TitleTab) -> Unit, season: Int, onSeason: (Int) -> Unit) {
    item(key = "tabs") { TitleTabs(ctx, tabs, tab, onTab) }
    when (tab) {
        TitleTab.Episodes -> {
            item(key = "season-picker") {
                Box(Modifier.pageColumn().padding(horizontal = 14.dp, vertical = 10.dp)) { SeasonButton(ctx, season, onSeason) }
            }
            items(ctx.facts.episodesOf(season), key = { "ep:" + it.id + ":" + it.season + ":" + it.episode }) { video ->
                when (ctx.p.id) {
                    StreamingProviderId.Peacock -> PeacockEpisode(ctx, video)
                    else -> ListEpisode(ctx, video)
                }
            }
        }
        TitleTab.Related -> relatedGrid(ctx)
        TitleTab.Extras -> items(ctx.meta.trailers, key = { "trailer:" + it.id + ":" + it.key }) { trailer -> TrailerRow(ctx, trailer) }
        TitleTab.Details -> {
            item(key = "details") { DetailsBlock(ctx, Modifier.pageColumn().padding(horizontal = 16.dp, vertical = 14.dp)) }
            castRow(ctx, "details", "Cast")
        }
    }
}

@Composable
private fun TitleTabs(ctx: TitleContext, tabs: List<TitleTab>, selected: TitleTab, onTab: (TitleTab) -> Unit) {
    val p = ctx.p
    val t = ctx.t
    val accent = when (p.id) {
        StreamingProviderId.Netflix -> Color(0xFFE50914)
        StreamingProviderId.Peacock -> Color(0xFFFCCC12)
        else -> Color.White
    }
    val style = when (p.id) {
        StreamingProviderId.DisneyPlus -> TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        StreamingProviderId.Netflix -> TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold)
        else -> TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
    val barOnTop = p.id == StreamingProviderId.Netflix
    Column(Modifier.pageColumn()) {
        if (barOnTop) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(t.line))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = if (barOnTop) 12.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (p.id == StreamingProviderId.DisneyPlus) 26.dp else 22.dp)) {
            tabs.forEach { tab ->
                val on = tab == selected
                Column(Modifier.width(IntrinsicSize.Max).clickable(role = Role.Tab) { onTab(tab) }, horizontalAlignment = Alignment.Start) {
                    if (barOnTop) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(if (on) accent else Color.Transparent))
                        Spacer(Modifier.height(10.dp))
                    } else {
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(tabLabel(p, tab), style = style, color = if (on) t.ink else t.muted, maxLines = 1)
                    if (!barOnTop) {
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(3.dp).background(if (on) accent else Color.Transparent))
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
        if (!barOnTop) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
    }
}

@Composable
private fun SeasonButton(ctx: TitleContext, season: Int, onSeason: (Int) -> Unit) {
    val p = ctx.p
    val t = ctx.t
    SeasonPicker(ctx, season, onSeason) { label, open ->
        when (p.id) {
            StreamingProviderId.Netflix -> Row(
                Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF2B2B2B)).clickable(role = Role.Button, onClick = open).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = t.ink)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = t.ink, modifier = Modifier.size(20.dp))
            }
            StreamingProviderId.PrimeVideo -> Row(
                Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = open).padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = t.ink)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = t.ink, modifier = Modifier.size(22.dp))
            }
            StreamingProviderId.Peacock -> Row(
                Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xFF202020)).clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label.uppercase(), style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp), color = t.ink)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = t.ink, modifier = Modifier.size(20.dp))
            }
            else -> Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(t.raised).clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = t.ink)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = t.ink, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** A season menu; [anchor] draws the button and calls the open action it is given. */
@Composable
private fun SeasonPicker(ctx: TitleContext, season: Int, onSeason: (Int) -> Unit, anchor: @Composable (label: String, open: () -> Unit) -> Unit) {
    val seasons = ctx.facts.seasons
    var open by remember { mutableStateOf(false) }
    Box {
        anchor(seasonName(season)) { if (seasons.size > 1) open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(ctx.t.raised)) {
            seasons.forEach { number ->
                DropdownMenuItem(
                    text = { Text(seasonName(number), color = if (number == season) ctx.t.ink else ctx.t.ink2, fontWeight = if (number == season) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        open = false
                        onSeason(number)
                    },
                )
            }
        }
    }
}

/** Netflix, Disney+ and Prime Video episode rows: artwork left, title and length right, synopsis under. */
@Composable
private fun ListEpisode(ctx: TitleContext, video: MetaVideo) {
    val p = ctx.p
    val t = ctx.t
    val upcoming = video.isUpcoming(ctx.today)
    val bar = when (p.id) {
        StreamingProviderId.Netflix -> Color(0xFFE50914)
        StreamingProviderId.DisneyPlus -> Color(0xFF1ECBE1)
        else -> Color(0xFF1A98FF)
    }
    val title = when (p.id) {
        StreamingProviderId.PrimeVideo -> "S${video.season ?: 1} E${video.episode ?: 1} - ${video.title}"
        else -> "${video.episode ?: ""}. ${video.title}".trimStart('.', ' ')
    }
    val sub = when {
        upcoming -> "Available ${HubDates.pretty(video.released!!.take(10))}"
        p.id == StreamingProviderId.PrimeVideo -> listOfNotNull(video.released?.take(10)?.takeIf { it.length == 10 }?.let(HubDates::pretty), video.runtime?.let { "${it}min" }).joinToString("  ")
        else -> video.runtime?.let { "${it}m" } ?: ""
    }
    Column(
        Modifier.pageColumn().press({ ctx.actions.onEpisodePlay(video) }, { ctx.actions.onEpisodeLongPress(video) }, "Play ${video.title}")
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(
                video.thumbnail ?: ctx.meta.background, ctx.actions.episodeProgress(video), bar,
                if (p.id == StreamingProviderId.Netflix) 4.dp else 6.dp, play = !upcoming,
                Modifier.width(if (p.id == StreamingProviderId.DisneyPlus) 150.dp else 136.dp).aspectRatio(16f / 9f),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = TextStyle(fontSize = 15.sp, fontWeight = if (p.id == StreamingProviderId.Netflix) FontWeight.Medium else FontWeight.SemiBold), color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub.isNotBlank()) Text(sub, style = TextStyle(fontSize = 13.sp), color = t.muted)
            }
            ctx.actions.onEpisodeDownload?.takeIf { !upcoming }?.let { download ->
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { download(video) }.semantics { contentDescription = "Download ${video.title}" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Download, null, tint = t.ink, modifier = Modifier.size(24.dp))
                }
            }
        }
        video.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp), color = t.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun PeacockEpisode(ctx: TitleContext, video: MetaVideo) {
    val t = ctx.t
    val upcoming = video.isUpcoming(ctx.today)
    Column(
        Modifier.pageColumn().press({ ctx.actions.onEpisodePlay(video) }, { ctx.actions.onEpisodeLongPress(video) }, "Play ${video.title}")
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
            Thumb(video.thumbnail ?: ctx.meta.background, ctx.actions.episodeProgress(video), Color(0xFFFCCC12), 10.dp, play = false, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to Color(0xCC000000))))
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(video.title, style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull("S${video.season ?: 1} E${video.episode ?: 1}", if (upcoming) "Coming ${HubDates.pretty(video.released!!.take(10))}" else video.runtime?.let(::hm)).joinToString(" · "),
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
            ctx.actions.onEpisodeDownload?.takeIf { !upcoming }?.let { download ->
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(38.dp).clip(CircleShape).background(Color(0x66000000)).clickable(role = Role.Button) { download(video) }.semantics { contentDescription = "Download ${video.title}" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }
        video.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp), color = t.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        ctx.meta.ageRating?.takeIf { it.isNotBlank() }?.let { RatingBox(it, t.ink2) }
    }
}

// ---------------------------------------------------------------------------------------------------- Related titles, trailers, cast, details

/** No caption under More Like This: the page already says which service it is. */
@Suppress("UNUSED_PARAMETER")
private fun relatedCaption(ctx: TitleContext): String? = null

private fun LazyListScope.relatedGrid(ctx: TitleContext) {
    val related = ctx.related
    val columns = if (ctx.wide) 5 else 3
    when {
        related == null -> item(key = "related-loading") {
            Row(Modifier.pageColumn().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(columns) { Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(ctx.p.posterCornerDp.dp)).background(ctx.t.card)) }
            }
        }
        related.items.isEmpty() -> item(key = "related-empty") {
            Text(
                "Nothing similar on ${ctx.p.name}" + (related.region.takeIf { it.isNotBlank() }?.let { " in $it" } ?: "") + " right now.",
                style = TextStyle(fontSize = 14.sp),
                color = ctx.t.muted,
                modifier = Modifier.pageColumn().padding(16.dp),
            )
        }
        else -> {
            val rows = related.items.chunked(columns)
            items(rows.size, key = { "related:$it" }) { index ->
                Row(Modifier.pageColumn().padding(horizontal = 14.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows[index].forEach { item -> RelatedPoster(ctx, item, Modifier.weight(1f)) }
                    repeat(columns - rows[index].size) { Spacer(Modifier.weight(1f)) }
                }
            }
            relatedCaption(ctx)?.let { caption ->
                item(key = "related-caption") { Text(caption, style = TextStyle(fontSize = 11.sp), color = ctx.t.muted, modifier = Modifier.pageColumn().padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
        }
    }
}

private fun LazyListScope.relatedRow(ctx: TitleContext, keyPrefix: String, title: String, large: Boolean) {
    val related = ctx.related ?: return
    if (related.items.isEmpty()) return
    item(key = "$keyPrefix-related") {
        Column(Modifier.pageColumn().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = rowTitleStyle(ctx.p), color = ctx.t.ink)
                relatedCaption(ctx)?.let { Text(it, style = TextStyle(fontSize = 11.sp), color = ctx.t.muted) }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(related.items, key = { it.type + ":" + it.id }) { item -> RelatedPoster(ctx, item, Modifier.width(if (large) 150.dp else 120.dp)) }
            }
        }
    }
}

@Composable
private fun RelatedPoster(ctx: TitleContext, item: MetaPreview, modifier: Modifier) {
    Box(
        modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(ctx.p.posterCornerDp.dp)).background(ctx.t.card)
            .clickable(role = Role.Button) { ctx.actions.onOpenTitle(item) }
            .semantics { contentDescription = item.name },
    ) {
        AsyncImage(model = item.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun LazyListScope.trailersRow(ctx: TitleContext, keyPrefix: String, title: String) {
    val trailers = ctx.meta.trailers
    if (trailers.isEmpty()) return
    item(key = "$keyPrefix-trailers") {
        Column(Modifier.pageColumn().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = rowTitleStyle(ctx.p), color = ctx.t.ink, modifier = Modifier.padding(horizontal = 18.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(trailers, key = { it.id + ":" + it.key }) { trailer ->
                    Column(Modifier.width(230.dp).clickable(role = Role.Button) { ctx.actions.onTrailer(trailer) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Thumb(trailer.thumbnail(), null, Color.White, 8.dp, play = true, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Text(trailer.displayName ?: trailer.name, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = ctx.t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailerRow(ctx: TitleContext, trailer: MetaTrailer) {
    Row(
        Modifier.pageColumn().clickable(role = Role.Button) { ctx.actions.onTrailer(trailer) }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(trailer.thumbnail(), null, Color.White, 6.dp, play = true, Modifier.width(150.dp).aspectRatio(16f / 9f))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(trailer.displayName ?: trailer.name, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = ctx.t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(trailer.type, style = TextStyle(fontSize = 13.sp), color = ctx.t.muted)
        }
    }
}

private fun LazyListScope.castRow(ctx: TitleContext, keyPrefix: String, title: String) {
    val people = (ctx.facts.cast + ctx.facts.crew).take(20)
    if (people.isEmpty()) return
    item(key = "$keyPrefix-cast") {
        Column(Modifier.pageColumn().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = rowTitleStyle(ctx.p), color = ctx.t.ink, modifier = Modifier.padding(horizontal = 18.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(people, key = { it.name + ":" + (it.role ?: "") }) { person ->
                    Column(
                        Modifier.width(84.dp).then(ctx.actions.onCastClick?.let { click -> Modifier.clickable(role = Role.Button) { click(person) } } ?: Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(76.dp).clip(CircleShape).background(ctx.t.card), contentAlignment = Alignment.Center) {
                            if (person.photo != null) {
                                AsyncImage(model = person.photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(person.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), color = ctx.t.ink2)
                            }
                        }
                        Text(person.name, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = ctx.t.ink, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                        person.role?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 11.sp), color = ctx.t.muted, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailsBlock(ctx: TitleContext, modifier: Modifier) {
    val t = ctx.t
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (ctx.p.id != StreamingProviderId.HboMax) {
            Text(ctx.meta.name, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = t.ink)
            ctx.meta.description?.let { Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), color = t.ink2) }
        } else {
            Text("Details", style = rowTitleStyle(ctx.p), color = t.ink)
        }
        InfoGrid(ctx)
        // These pages have no ⋯ menu: logging a title by hand is a quiet line at the end of its details.
        com.nuvio.app.features.letterboxd.LetterboxdLogLink(
            type = ctx.meta.type, metaId = ctx.meta.id, imdbId = ctx.meta.imdbId, title = ctx.meta.name, posterUrl = ctx.meta.poster,
            reacted = true, loved = false, color = t.muted,
        )
        com.nuvio.app.features.serializd.SerializdLogLink(
            type = ctx.meta.type, metaId = ctx.meta.id, imdbId = ctx.meta.imdbId, title = ctx.meta.name, posterUrl = ctx.meta.poster,
            reacted = true, color = t.muted,
        )
    }
}

/** The quiet "Log on Letterboxd" (film) or "Log on Serializd" (show) line, once the title has a reaction on this page. */
@Composable
private fun LetterboxdAfterReaction(ctx: TitleContext, reaction: PreferenceReaction?) {
    com.nuvio.app.features.letterboxd.LetterboxdLogLink(
        type = ctx.meta.type, metaId = ctx.meta.id, imdbId = ctx.meta.imdbId, title = ctx.meta.name, posterUrl = ctx.meta.poster,
        reacted = reaction != null, loved = reaction == PreferenceReaction.LOVE, color = ctx.t.muted,
    )
    com.nuvio.app.features.serializd.SerializdLogLink(
        type = ctx.meta.type, metaId = ctx.meta.id, imdbId = ctx.meta.imdbId, title = ctx.meta.name, posterUrl = ctx.meta.poster,
        reacted = reaction != null, color = ctx.t.muted,
    )
}

/** Plain facts: what the app knows, nothing assumed. */
@Composable
private fun InfoGrid(ctx: TitleContext) {
    val f = ctx.facts
    val meta = ctx.meta
    val rows = buildList {
        f.years?.let { add((if (f.isSeries) "Years" else "Released") to it) }
        if (f.isSeries) f.seasonsText?.let { add("Seasons" to it) } else f.minutes?.let { add("Duration" to hrMin(it)) }
        meta.genres.takeIf { it.isNotEmpty() }?.let { add("Genre" to it.joinToString(", ")) }
        meta.ageRating?.takeIf { it.isNotBlank() }?.let { add("Rating" to it) }
        if (f.directors.isNotEmpty()) add("Director" to f.directors.take(3).joinToString(", "))
        if (f.creators.isNotEmpty()) add("Created by" to f.creators.take(3).joinToString(", "))
        castLine(f, 6)?.let { add("Starring" to it) }
        meta.networks.takeIf { it.isNotEmpty() }?.let { add("Network" to it.take(3).joinToString(", ") { c -> c.name }) }
        meta.productionCompanies.takeIf { it.isNotEmpty() }?.let { add("Studio" to it.take(3).joinToString(", ") { c -> c.name }) }
        meta.language?.takeIf { it.isNotBlank() }?.let { add("Language" to it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { (label, value) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = ctx.t.muted)
                Text(value, style = TextStyle(fontSize = 14.sp), color = ctx.t.ink)
            }
        }
    }
}
