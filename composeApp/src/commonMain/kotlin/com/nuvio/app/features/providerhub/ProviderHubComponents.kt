package com.nuvio.app.features.providerhub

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryClock
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toLibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------------- Colours and type

internal val HubTheme.bg: Color get() = Color(background)
internal val HubTheme.bgTop: Color get() = Color(backgroundTop)
internal val HubTheme.card: Color get() = Color(surface)
internal val HubTheme.raised: Color get() = Color(elevated)
internal val HubTheme.ink: Color get() = Color(text)
internal val HubTheme.ink2: Color get() = Color(textSecondary)
internal val HubTheme.muted: Color get() = Color(textMuted)
internal val HubTheme.tint: Color get() = Color(accent)
internal val HubTheme.line: Color get() = Color(divider)

/** Row headings as each service sets them: Apple TV and HBO Max heavier and larger, the rest a quieter semibold. */
internal fun rowTitleStyle(p: StreamingProvider): TextStyle = when (p.id) {
    StreamingProviderId.AppleTv -> TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    StreamingProviderId.HboMax -> TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
    StreamingProviderId.Netflix -> TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    else -> TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

/** How wide a row's cards are on this screen. */
internal fun cardWidth(layout: HubLayout, screen: Dp): Dp = when (layout) {
    HubLayout.Poster -> (screen * 0.29f).coerceIn(104.dp, 150.dp)
    // Large on a phone (about two and a half across); on an iPad about five across, not three giant ones.
    HubLayout.LargePoster -> if (screen >= 600.dp) (screen * 0.2f).coerceIn(150.dp, 190.dp) else (screen * 0.43f).coerceIn(150.dp, 220.dp)
    HubLayout.Landscape, HubLayout.Spotlight -> (screen * 0.62f).coerceIn(220.dp, 340.dp)
    HubLayout.Top10 -> (screen * 0.29f).coerceIn(104.dp, 150.dp)
}

/** HBO Max draws every poster row large; the others use the row's own layout. */
internal fun effectiveLayout(p: StreamingProvider, def: HubRowDef): HubLayout =
    if (p.id == StreamingProviderId.HboMax && def.layout == HubLayout.Poster) HubLayout.LargePoster else def.layout

// ---------------------------------------------------------------------------------------------------- Row header

@Composable
internal fun HubRowHeader(p: StreamingProvider, title: String, subtitle: String?, onSeeAll: (() -> Unit)?, modifier: Modifier = Modifier) {
    val t = p.theme
    // On the iPhone Duo the row titles and See All stop at the side strip; the cards below still scroll under it.
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp + com.nuvio.app.core.ui.verticalBarWidth()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth().then(if (onSeeAll != null) Modifier.clickable(onClick = onSeeAll) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = rowTitleStyle(p),
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // The title takes all the room the See All label does not (a chevron sits right after the title).
                modifier = Modifier.weight(1f, fill = onSeeAll != null && !p.rowChevrons).semantics { contentDescription = title },
            )
            if (onSeeAll != null) {
                if (p.rowChevrons) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "See all", tint = t.muted, modifier = Modifier.size(26.dp))
                } else {
                    Text(
                        if (p.id == StreamingProviderId.PrimeVideo) "See more" else "See All",
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = t.muted,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
        subtitle?.let { Text(it, style = TextStyle(fontSize = 11.sp), color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

// ---------------------------------------------------------------------------------------------------- Cards

@Composable
private fun Modifier.hubClick(item: MetaPreview, radius: Dp, onClick: (MetaPreview) -> Unit, onLongClick: ((MetaPreview) -> Unit)?): Modifier {
    val haptic = LocalHapticFeedback.current
    return posterCardClickable(
        onClick = { onClick(item) },
        onLongClick = onLongClick?.let { go -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); go(item) } },
        zoomImageUrl = item.poster,
        zoomCornerRadius = radius,
    )
}

/** A 2:3 poster, with the row's badge under it when the service labels its cards ("ONLY ON PEACOCK"). */
@Composable
internal fun HubPosterCard(
    p: StreamingProvider,
    item: MetaPreview,
    width: Dp,
    badge: String?,
    onClick: (MetaPreview) -> Unit,
    onLongClick: ((MetaPreview) -> Unit)?,
    /** The hub the card is shown in, for family rules; null when hub artwork is only used as a look (Home style). */
    hub: String? = p.id.key,
) {
    if (com.nuvio.app.features.family.FamilyBrowse.hides(item, hub = hub)) return
    val radius = p.posterCornerDp.dp
    Column(
        Modifier.width(width).clip(RoundedCornerShape(radius)).background(p.theme.card)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(item.name, item.releaseInfo?.take(4), badge).joinToString(", ") },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).hubClick(item, radius, onClick, onLongClick)) {
            if (item.poster != null) AsyncImage(model = item.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else PosterFallback(p, item.name)
        }
        if (badge != null) {
            Box(Modifier.fillMaxWidth().background(Color(0xFFE9E9E9)).padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
                Text(badge, style = TextStyle(fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp), color = Color(0xFF111111), maxLines = 1)
            }
        }
    }
}

@Composable
private fun PosterFallback(p: StreamingProvider, name: String) {
    Box(Modifier.fillMaxSize().background(p.theme.raised).padding(8.dp), contentAlignment = Alignment.Center) {
        Text(name, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = p.theme.ink2, textAlign = TextAlign.Center, maxLines = 4)
    }
}

/** 16:9 artwork with the title over the bottom. */
@Composable
internal fun HubLandscapeCard(
    p: StreamingProvider,
    item: MetaPreview,
    width: Dp,
    onClick: (MetaPreview) -> Unit,
    onLongClick: ((MetaPreview) -> Unit)?,
    progress: Float? = null,
    caption: String? = null,
    /** The hub the card is shown in, for family rules; null when hub artwork is only used as a look (Home style). */
    hub: String? = p.id.key,
) {
    if (com.nuvio.app.features.family.FamilyBrowse.hides(item, hub = hub)) return
    val radius = (p.posterCornerDp + 2).dp
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(radius)).background(p.theme.card)
                .hubClick(item, radius, onClick, onLongClick)
                .semantics(mergeDescendants = true) { contentDescription = item.name },
        ) {
            val art = item.banner ?: item.poster
            if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
            if (item.logo != null) {
                AsyncImage(
                    model = item.logo, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth(0.55f).heightIn(max = 44.dp),
                )
            } else {
                Text(
                    item.name,
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f)),
                    color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 9.dp),
                )
            }
            if (progress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0.03f, 1f)).background(if (p.id == StreamingProviderId.Netflix) Color(0xFFE50914) else p.theme.ink))
                }
            }
        }
        if (caption != null) Text(caption, style = TextStyle(fontSize = 12.sp), color = p.theme.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A Top 10 entry: Netflix's tall outlined numeral beside the poster, or Apple TV's number inside the card. */
@Composable
internal fun HubTop10Card(
    p: StreamingProvider,
    item: MetaPreview,
    rank: Int,
    posterWidth: Dp,
    onClick: (MetaPreview) -> Unit,
    onLongClick: ((MetaPreview) -> Unit)?,
    /** The hub the card is shown in, for family rules; null when hub artwork is only used as a look (Home style). */
    hub: String? = p.id.key,
) {
    if (com.nuvio.app.features.family.FamilyBrowse.hides(item, hub = hub)) return
    val radius = p.posterCornerDp.dp
    if (p.id == StreamingProviderId.AppleTv) {
        // Apple: the rank inside the card's corner, the genre under the card (never over the artwork's own title).
        Column(
            Modifier.width(posterWidth).semantics(mergeDescendants = true) { contentDescription = "Number $rank, ${item.name}" },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(radius)).background(p.theme.card)
                    .hubClick(item, radius, onClick, onLongClick),
            ) {
                if (item.poster != null) AsyncImage(model = item.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 0.22f to Color.Transparent)))
                Text("$rank", style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 10f)), color = Color.White, modifier = Modifier.padding(start = 10.dp, top = 4.dp))
            }
            item.genres.firstOrNull()?.let {
                Text(it, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = p.theme.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "Number $rank, ${item.name}" }, verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(if (rank >= 10) 92.dp else 58.dp).height(posterWidth * 1.5f), contentAlignment = Alignment.BottomEnd) {
            Text(
                "$rank",
                style = TextStyle(fontSize = 118.sp, lineHeight = 118.sp, fontWeight = FontWeight.Black, letterSpacing = (-8).sp, drawStyle = Stroke(width = 5f)),
                color = p.theme.ink2,
                modifier = Modifier.offset(x = 14.dp, y = 18.dp),
            )
        }
        Box(
            Modifier.width(posterWidth).aspectRatio(2f / 3f).clip(RoundedCornerShape(radius)).background(p.theme.card).hubClick(item, radius, onClick, onLongClick),
        ) {
            if (item.poster != null) AsyncImage(model = item.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** A sub-brand's tile (Disney, Pixar, Marvel...): the brand's logo in white on a dark tile. */
@Composable
internal fun HubBrandTile(p: StreamingProvider, brand: HubBrand, logo: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(p.theme.raised, p.theme.card)))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { contentDescription = brand.name },
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            AsyncImage(
                model = logo, contentDescription = null, contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn),
                modifier = Modifier.fillMaxWidth(0.86f).fillMaxHeight(0.62f),
            )
        } else {
            Text(brand.name, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Color.White, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Rows

/** One catalogue row in the service's style, loading more titles as it nears its end. */
@Composable
internal fun HubCatalogRow(
    p: StreamingProvider,
    row: HubRowUi,
    screenWidth: Dp,
    onSeeAll: (() -> Unit)?,
    onClick: (MetaPreview) -> Unit,
    onLongClick: ((MetaPreview) -> Unit)?,
) {
    val layout = effectiveLayout(p, row.def)
    val width = cardWidth(layout, screenWidth)
    // Judged as reached through this hub, so a hub a parent set to "approved titles only" shows only those.
    val items = com.nuvio.app.features.family.FamilyBrowse.visible(row.items, hub = p.id.key)
    val listState = row.listState
    LaunchedEffect(row, items.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            // A row the profile's rules empty entirely stops paging after a few pages instead of fetching the whole catalogue.
            val filteredOut = items.isEmpty() && row.items.size >= FILTERED_ROW_PAGE_LIMIT
            if (last >= items.size - 5 && !row.exhausted && !filteredOut) HubLoader.moreTitles(row)
        }
    }
    if (items.isEmpty() && row.items.isNotEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HubRowHeader(p, row.title, row.subtitle, onSeeAll = if (row.def.ranking == null && (!row.exhausted || row.items.size > 8)) onSeeAll else null)
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (layout == HubLayout.Top10 && p.id != StreamingProviderId.AppleTv) 0.dp else 8.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.type + ":" + it.id }) { index, item ->
                when (layout) {
                    HubLayout.Top10 -> HubTop10Card(p, item, index + 1, width, onClick, onLongClick)
                    HubLayout.Landscape, HubLayout.Spotlight -> HubLandscapeCard(p, item, width, onClick, onLongClick)
                    else -> HubPosterCard(p, item, width, row.def.badge, onClick, onLongClick)
                }
            }
        }
    }
}

/** Continue Watching: what the profile started that this service carries, with how far it got. */
@Composable
internal fun HubContinueRow(p: StreamingProvider, items: List<HubPersonalItem>, title: String, screenWidth: Dp, onClick: (MetaPreview) -> Unit, onLongClick: ((MetaPreview) -> Unit)?) {
    val width = (screenWidth * 0.46f).coerceIn(170.dp, 260.dp)
    val items = com.nuvio.app.features.family.FamilyBrowse.visibleBy(items, hub = p.id.key) { it.preview }
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HubRowHeader(p, title, null, onSeeAll = null)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(items, key = { _, it -> "cw:" + it.preview.type + ":" + it.preview.id }) { _, entry ->
                HubLandscapeCard(p, entry.preview, width, onClick, onLongClick, progress = entry.progress ?: 0.04f, caption = entry.progress?.let { "${(it * 100).toInt().coerceIn(1, 99)}% watched" })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Heroes

/** The hero in the service's own style. */
@Composable
internal fun HubHero(
    p: StreamingProvider,
    heroes: List<HubHeroItem>,
    pageIndex: androidx.compose.runtime.MutableState<Int>,
    screenWidth: Dp,
    screenHeight: Dp,
    topInset: Dp,
    onOpen: (MetaPreview) -> Unit,
) {
    if (heroes.isEmpty()) return
    val wide = screenWidth >= 600.dp
    val pager =rememberPagerState(initialPage = pageIndex.value.coerceIn(0, heroes.lastIndex)) { heroes.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { pageIndex.value = it } }
    // The services that rotate their hero do it slowly; a touch pauses it until the next page settles.
    if (heroes.size > 1 && p.hero != HubHeroStyle.PortraitCard) {
        LaunchedEffect(pager, heroes.size) {
            while (true) {
                delay(7_000)
                if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % heroes.size)
            }
        }
    }
    when (p.hero) {
        HubHeroStyle.PortraitCard, HubHeroStyle.PortraitCarousel -> {
            val cardWidth = (screenWidth - 48.dp).coerceAtMost(420.dp)
            val cardHeight = minOf(cardWidth * 1.42f, screenHeight * 0.64f)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = (screenWidth - cardWidth) / 2),
                    pageSpacing = 10.dp,
                    modifier = Modifier.fillMaxWidth().height(cardHeight),
                ) { page ->
                    if (p.hero == HubHeroStyle.PortraitCard) PortraitHeroCard(p, heroes[page], onOpen) else DisneyHeroCard(p, heroes[page], onOpen)
                }
                if (heroes.size > 1) PagerDots(p, pager)
            }
        }
        HubHeroStyle.FullBleed -> {
            // A phone gets the tall portrait art; a wide screen (iPad) gets landscape art about half the screen tall.
            // The total (header included) is capped so the first row and the synopsis stay above the tab bar on short
            // screens (iPhone Duo cover and inner screens, iPhone SE); iPhone 17 and iPad sizes are unchanged by the cap.
            val raw = if (wide) minOf(screenWidth * 0.62f, screenHeight * 0.56f) + topInset else minOf(screenWidth * 1.42f, screenHeight * 0.74f) + topInset
            val height = minOf(raw, screenHeight * (if (wide) 0.62f else 0.86f))
            Box(Modifier.fillMaxWidth().height(height)) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page -> FullBleedHero(p, heroes[page], wide, onOpen) }
                if (heroes.size > 1) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) { PagerDots(p, pager) }
            }
        }
        HubHeroStyle.LandscapeCard -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    pageSpacing = 10.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) { page -> PrimeHeroCard(p, heroes[page], onOpen) }
                if (heroes.size > 1) PagerDots(p, pager)
            }
        }
        HubHeroStyle.WideBanner -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 0.98f)) { page -> AppleHeroBanner(p, heroes[page], wide, onOpen) }
                if (heroes.size > 1) PagerDots(p, pager)
            }
        }
    }
}

@Composable
private fun PagerDots(p: StreamingProvider, pager: PagerState) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(pager.pageCount) { i ->
            val on = i == pager.currentPage
            Box(Modifier.size(if (on) 7.dp else 5.dp).clip(CircleShape).background(if (on) p.theme.ink else p.theme.muted.copy(alpha = 0.6f)))
        }
    }
}

@Composable
private fun HeroLogo(hero: HubHeroItem, maxWidthFraction: Float, maxHeight: Dp, align: Alignment, textSize: Int = 30) {
    if (hero.logoUrl != null) {
        AsyncImage(
            model = hero.logoUrl, contentDescription = hero.preview.name, contentScale = ContentScale.Fit, alignment = align,
            modifier = Modifier.fillMaxWidth(maxWidthFraction).heightIn(max = maxHeight),
        )
    } else {
        Text(
            hero.preview.name,
            style = TextStyle(fontSize = textSize.sp, lineHeight = (textSize + 3).sp, fontWeight = FontWeight.Black, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 14f)),
            color = Color.White,
            textAlign = if (align == Alignment.Center || align == Alignment.BottomCenter) TextAlign.Center else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun heroMeta(hero: HubHeroItem): String =
    listOfNotNull(hero.preview.releaseInfo?.take(4), hero.tags.firstOrNull()).joinToString(" • ")

@Composable
private fun SaveButton(p: StreamingProvider, item: MetaPreview, modifier: Modifier = Modifier, label: String = p.myListLabel) {
    val scope = rememberCoroutineScope()
    val library by LibraryRepository.uiState.collectAsState()
    val saved = remember(library, item.id, item.type) { LibraryRepository.isSaved(item.id, item.type) }
    Row(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(if (p.id == StreamingProviderId.Netflix) 4.dp else 50.dp))
            .background(Color(p.theme.secondaryButton))
            .clickable { scope.launch { runCatching { LibraryRepository.toggleSaved(item.toLibraryItem(LibraryClock.nowEpochMs())) } } }
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = if (saved) "Remove from $label" else "Add to $label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(if (saved) Icons.Rounded.Check else Icons.Rounded.Add, contentDescription = null, tint = Color(p.theme.secondaryButtonText), modifier = Modifier.size(22.dp))
        Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = Color(p.theme.secondaryButtonText), maxLines = 1)
    }
}

@Composable
private fun PlayButton(p: StreamingProvider, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(if (p.id == StreamingProviderId.Netflix) 4.dp else 50.dp))
            .background(Color(p.theme.primaryButton))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(p.theme.primaryButtonText), modifier = Modifier.size(24.dp))
        Text(
            if (p.id == StreamingProviderId.Peacock) label.uppercase() else label,
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = if (p.id == StreamingProviderId.Peacock) 0.8.sp else 0.sp),
            color = Color(p.theme.primaryButtonText),
            maxLines = 1,
        )
    }
}

/** Netflix and Peacock: one rounded portrait card, title logo, tags and the buttons, all on the card. */
@Composable
private fun PortraitHeroCard(p: StreamingProvider, hero: HubHeroItem, onOpen: (MetaPreview) -> Unit) {
    val shape = RoundedCornerShape(if (p.id == StreamingProviderId.Netflix) 10.dp else 14.dp)
    Box(
        Modifier.fillMaxSize().clip(shape).background(p.theme.card)
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .clickable { onOpen(hero.preview) }
            .semantics(mergeDescendants = true) { contentDescription = "Featured: ${hero.preview.name}" },
    ) {
        AsyncImage(model = hero.portraitUrl ?: hero.preview.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.92f))))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HeroLogo(hero, 0.72f, 96.dp, Alignment.BottomCenter)
            if (p.id == StreamingProviderId.Peacock) {
                if (hero.isOriginal) {
                    Text(
                        "STREAMING ONLY ON PEACOCK",
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
                Text(heroMeta(hero), style = TextStyle(fontSize = 13.sp), color = Color.White.copy(alpha = 0.85f))
                PlayButton(p, p.playLabel, Modifier.width(160.dp)) { onOpen(hero.preview) }
            } else {
                if (hero.tags.isNotEmpty()) Text(hero.tags.take(3).joinToString("  •  "), style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = Color.White.copy(alpha = 0.9f), maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlayButton(p, p.playLabel, Modifier.weight(1f)) { onOpen(hero.preview) }
                    SaveButton(p, hero.preview, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Disney+: portrait artwork in a paged carousel, logo, a line about it, rating year and genre. */
@Composable
private fun DisneyHeroCard(p: StreamingProvider, hero: HubHeroItem, onOpen: (MetaPreview) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.fillMaxSize().clip(shape).background(p.theme.card).clickable { onOpen(hero.preview) }
            .semantics(mergeDescendants = true) { contentDescription = "Featured: ${hero.preview.name}" },
    ) {
        AsyncImage(model = hero.portraitUrl ?: hero.preview.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroLogo(hero, 0.74f, 84.dp, Alignment.BottomCenter)
            if (hero.isOriginal) Text("Only on ${p.name}", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = Color.White)
            Text(heroMeta(hero), style = TextStyle(fontSize = 12.sp), color = Color.White.copy(alpha = 0.8f))
        }
    }
}

/** HBO Max: artwork to the screen edges, logo, year and genre, the synopsis, all centred. */
@Composable
private fun FullBleedHero(p: StreamingProvider, hero: HubHeroItem, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    Box(Modifier.fillMaxSize().clickable { onOpen(hero.preview) }.semantics(mergeDescendants = true) { contentDescription = "Featured: ${hero.preview.name}" }) {
        AsyncImage(model = if (wide) hero.backdropUrl ?: hero.portraitUrl else hero.portraitUrl ?: hero.backdropUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.2f to Color.Transparent, 0.55f to Color.Transparent, 0.82f to p.theme.bg.copy(alpha = 0.85f), 1f to p.theme.bg),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hero.isOriginal) Text(p.originalLabel.uppercase(), style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp), color = Color.White.copy(alpha = 0.85f))
            HeroLogo(hero, 0.7f, 90.dp, Alignment.BottomCenter)
            Text(heroMeta(hero), style = TextStyle(fontSize = 13.sp), color = Color.White.copy(alpha = 0.85f))
            hero.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp), color = Color.White.copy(alpha = 0.9f), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Prime Video: a rounded 16:9 card with the title logo, then its labels and "Included with Prime" under it. */
@Composable
private fun PrimeHeroCard(p: StreamingProvider, hero: HubHeroItem, onOpen: (MetaPreview) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onOpen(hero.preview) }.semantics(mergeDescendants = true) { contentDescription = "Featured: ${hero.preview.name}" }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp)).background(p.theme.card)) {
            AsyncImage(model = hero.backdropUrl ?: hero.preview.banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
            Box(Modifier.align(Alignment.BottomStart).padding(14.dp).fillMaxWidth(0.62f)) { HeroLogo(hero, 1f, 64.dp, Alignment.BottomStart, textSize = 24) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hero.isOriginal) {
                Text(
                    p.originalLabel.uppercase(),
                    style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                    color = Color(0xFF0F171E),
                    modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(Color.White).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Text(heroMeta(hero), style = TextStyle(fontSize = 12.sp), color = p.theme.ink2)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = p.theme.tint, modifier = Modifier.size(16.dp))
            Text(p.availabilityLabel, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = p.theme.ink)
        }
    }
}

/** Apple TV: wide artwork across the screen, logo, genre line and a white Play button. */
@Composable
private fun AppleHeroBanner(p: StreamingProvider, hero: HubHeroItem, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    Box(Modifier.fillMaxSize().clickable { onOpen(hero.preview) }.semantics(mergeDescendants = true) { contentDescription = "Featured: ${hero.preview.name}" }) {
        AsyncImage(model = if (wide) hero.backdropUrl ?: hero.portraitUrl else hero.portraitUrl ?: hero.backdropUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 0.85f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black)))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            HeroLogo(hero, 0.66f, 80.dp, Alignment.BottomCenter)
            Text(listOfNotNull(if (hero.isOriginal) p.originalLabel else null, hero.tags.firstOrNull(), hero.preview.releaseInfo?.take(4)).joinToString(" · "), style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = Color.White.copy(alpha = 0.85f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlayButton(p, p.playLabel, Modifier.width(150.dp)) { onOpen(hero.preview) }
                Box(Modifier.size(42.dp).clip(CircleShape).background(Color(p.theme.secondaryButton)).clickable { onOpen(hero.preview) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Info, contentDescription = "More info", tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** Disney+'s grid of brand tiles under the hero: four across, then the rest centred. */
@Composable
internal fun HubBrandGrid(p: StreamingProvider, logos: Map<String, String>, onBrand: (HubBrand) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val perRow = if (maxWidth > 560.dp) 6 else 3 // six brands: two even rows of three on a phone
        val tileWidth = (maxWidth - 8.dp * (perRow - 1)) / perRow
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            p.brands.chunked(perRow).forEach { chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunk.forEach { b -> HubBrandTile(p, b, logos[b.id], Modifier.width(tileWidth).aspectRatio(if (perRow == 3) 1.5f else 1.05f)) { onBrand(b) } }
                }
            }
        }
    }
}

/** The service's brands as a scrolling row of tiles (HBO Max, Peacock, Prime Video). */
@Composable
internal fun HubBrandRow(p: StreamingProvider, title: String, logos: Map<String, String>, onBrand: (HubBrand) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HubRowHeader(p, title, null, onSeeAll = null)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(p.brands, key = { _, b -> b.id }) { _, b ->
                HubBrandTile(p, b, logos[b.id], Modifier.width(148.dp).height(84.dp)) { onBrand(b) }
            }
        }
    }
}

/** How many titles a row fetches before it stops when family rules hide every one of them. */
private const val FILTERED_ROW_PAGE_LIMIT = 60
