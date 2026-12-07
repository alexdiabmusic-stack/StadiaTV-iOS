package com.nuvio.app.features.providerhub

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.explore.ExploreBackButton
import com.nuvio.app.features.explore.rememberPageTop
import com.nuvio.app.features.explore.sideSafe
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.provider_appletv
import nuvio.composeapp.generated.resources.provider_disney
import nuvio.composeapp.generated.resources.provider_hbo
import nuvio.composeapp.generated.resources.provider_netflix
import nuvio.composeapp.generated.resources.provider_peacock
import nuvio.composeapp.generated.resources.provider_prime
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

internal fun providerIcon(id: StreamingProviderId): DrawableResource = when (id) {
    StreamingProviderId.Netflix -> Res.drawable.provider_netflix
    StreamingProviderId.DisneyPlus -> Res.drawable.provider_disney
    StreamingProviderId.PrimeVideo -> Res.drawable.provider_prime
    StreamingProviderId.HboMax -> Res.drawable.provider_hbo
    StreamingProviderId.AppleTv -> Res.drawable.provider_appletv
    StreamingProviderId.Peacock -> Res.drawable.provider_peacock
}

// ---------------------------------------------------------------------------------------------------- Home row

/** "Streaming Services" on Home: one icon per service, each opening that service's hub. */
@Composable
fun StreamingServicesRow(sectionPadding: Dp, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    // Family rules: only the hubs this profile may open (none when hubs are switched off).
    val family by com.nuvio.app.features.family.FamilyRepository.state.collectAsState()
    val activeProfile = com.nuvio.app.features.profiles.ProfileRepository.state.collectAsState().value.activeProfile?.profileIndex
    val providers = remember(family, activeProfile) {
        StreamingProviders.all.filter { com.nuvio.app.features.family.FamilyFeatures.hubAllowed(it.id.key) }
    }
    if (providers.isEmpty()) return
    NuvioShelfSection(
        title = "Streaming Services",
        entries = providers,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        itemSpacing = 14.dp,
        key = { it.id.key },
    ) { provider ->
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.93f else 1f, tween(120), label = "serviceIconPress")
        Column(
            Modifier.width(84.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                .clickable(interactionSource = interaction, indication = null) { onOpen(provider.id.key) }
                .semantics(mergeDescendants = true) { contentDescription = "Open ${provider.name}" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Image(
                painter = painterResource(providerIcon(provider.id)),
                contentDescription = null,
                modifier = Modifier.size(80.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)),
            )
            // The icon says which service it is; no name under it (VoiceOver still reads "Open <service>").
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Shared page frame

/** A hub sub-page: the service's colours, a title in the top bar, and a grid. */
@Composable
private fun HubSubPage(
    p: StreamingProvider,
    title: String,
    onBack: () -> Unit,
    content: @Composable (top: Dp, bottom: Dp, width: Dp) -> Unit,
) {
    val t = p.theme
    BoxWithConstraints(Modifier.fillMaxSize().background(t.bg)) {
        val top = rememberPageTop(alwaysShowBack = false)
        Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(listOf(t.bgTop, t.bg))))
        content(top.barHeight + 4.dp, nuvioSafeBottomPadding(24.dp), maxWidth)
        Box(Modifier.fillMaxWidth().height(top.barHeight).background(t.bg))
        Row(
            Modifier.fillMaxWidth().sideSafe().padding(top = top.stripTop, end = com.nuvio.app.core.ui.verticalBarWidth()).height(top.stripHeight).padding(start = if (top.native) top.titleStart else 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!top.native) ExploreBackButton(onBack, always = true, overArtwork = true)
            ProviderIcon(p, 24.dp)
            Text(title, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun gridColumns(width: Dp): Int = when {
    width > 900.dp -> 7
    width > 560.dp -> 5
    else -> 3
}

private fun tileWidth(width: Dp, columns: Int): Dp = (width - 32.dp - 8.dp * (columns - 1)) / columns

// ---------------------------------------------------------------------------------------------------- See All

/** A row's full list, as a grid that keeps loading as it is scrolled. */
@Composable
fun ProviderRowScreen(
    providerKey: String,
    rowId: String,
    pageKey: String,
    onBack: () -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val p = remember(providerKey) { StreamingProviders.of(providerKey) } ?: return
    val def = remember(p, rowId, pageKey) { StreamingProviders.row(p, rowId, HubPage.parse(pageKey), ProviderHubEngine.month(), ProviderHubEngine.daySeed(p)) }
    val profile = rememberHubProfile()
    var title by remember { mutableStateOf(def?.title ?: "") }
    var subtitle by remember { mutableStateOf(def?.subtitle) }
    var items by remember { mutableStateOf<List<MetaPreview>>(emptyList()) }
    var cursor by remember { mutableStateOf<ProviderHubEngine.RowCursor?>(null) }
    var loading by remember { mutableStateOf(true) }
    var exhausted by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    LaunchedEffect(def, profile.key) {
        if (def == null) { loading = false; exhausted = true; return@LaunchedEffect }
        val ctx = ProviderHubEngine.open(p)
        val loaded = runCatching { ProviderHubEngine.loadRow(ctx, def, profile, first = 42) }.getOrNull()
        if (loaded != null) {
            title = loaded.first.title
            subtitle = loaded.first.subtitle
            items = loaded.first.items
            exhausted = loaded.first.exhausted
            cursor = loaded.second
        } else exhausted = true
        loading = false
    }
    LaunchedEffect(grid, cursor) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            val c = cursor ?: return@collect
            if (!loading && !exhausted && last >= grid.layoutInfo.totalItemsCount - 12) {
                loading = true
                scope.launch {
                    val have = items.mapTo(HashSet()) { it.type + ":" + it.id }
                    val more = runCatching { c.more(36) }.getOrDefault(emptyList()).filter { (it.type + ":" + it.id) !in have }
                    items = items + more
                    exhausted = c.exhausted || more.isEmpty()
                    loading = false
                }
            }
        }
    }
    HubSubPage(p, title, onBack) { top, bottom, width ->
        // Family rules: only titles the profile may see through this hub (Top 10 ranks follow the filtered list).
        @Suppress("NAME_SHADOWING") val items = com.nuvio.app.features.family.FamilyBrowse.visible(items, hub = p.id.key)
        val columns = gridColumns(width)
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize().sideSafe(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = bottom),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(title, style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold), color = p.theme.ink)
                    val line = listOfNotNull(subtitle, if (items.isNotEmpty()) (if (exhausted) titleCount(items.size) else "${items.size}+ titles") else null).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, style = TextStyle(fontSize = 13.sp), color = p.theme.muted)
                }
            }
            if (def?.layout == HubLayout.Top10) {
                items(items.withIndex().toList(), key = { "t:" + it.value.type + ":" + it.value.id }) { (i, item) ->
                    Box {
                        HubPosterCard(p, item, tileWidth(width, columns), null, onPosterClick, onPosterLongClick)
                        Text("${i + 1}", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Black), color = Color.White, modifier = Modifier.clip(RoundedCornerShape(bottomEnd = 8.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
            } else {
                items(items, key = { it.type + ":" + it.id }) { item -> HubPosterCard(p, item, tileWidth(width, columns), def?.badge, onPosterClick, onPosterLongClick) }
            }
            if (loading) item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                Text("Loading…", style = TextStyle(fontSize = 13.sp), color = p.theme.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
            } else if (items.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                HubMessage(p, "Nothing here right now", "${p.name} doesn't carry any of this row's titles in ${ProviderHubEngine.regionName(ProviderHubEngine.region(p))} at the moment.", null) {}
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Browse All

private val MOVIE_GENRES = listOf(28, 12, 16, 35, 80, 99, 18, 10751, 14, 36, 27, 10402, 9648, 10749, 878, 53, 10752, 37)
private val TV_GENRES = listOf(10759, 16, 35, 80, 99, 18, 10751, 10762, 9648, 10764, 10765, 10768, 37)
private val GENRE_LABELS = mapOf(
    28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
    14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 53 to "Thriller",
    10752 to "War", 37 to "Western", 10759 to "Action & Adventure", 10762 to "Kids", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10768 to "War & Politics",
)

/** Every film (or series) on the service, with a genre, a decade and a sort. The count is TMDB's own for that query. */
@Composable
fun ProviderBrowseScreen(
    providerKey: String,
    media: String,
    onBack: () -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val p = remember(providerKey) { StreamingProviders.of(providerKey) } ?: return
    val t = p.theme
    var tv by rememberSaveable(providerKey, media) { mutableStateOf(media == "tv") }
    var genre by rememberSaveable(providerKey, media) { mutableStateOf<Int?>(null) }
    var decade by rememberSaveable(providerKey, media) { mutableStateOf<Int?>(null) }
    var order by rememberSaveable(providerKey, media) { mutableStateOf(ProviderHubEngine.BrowseOrder.Popular) }
    var items by remember { mutableStateOf<List<MetaPreview>>(emptyList()) }
    var total by remember { mutableIntStateOf(-1) }
    var page by remember { mutableIntStateOf(0) }
    var pages by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var ctx by remember { mutableStateOf<HubContext?>(null) }
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()

    suspend fun load(reset: Boolean) {
        val c = ctx ?: ProviderHubEngine.open(p).also { ctx = it }
        val next = if (reset) 1 else page + 1
        val result = runCatching { ProviderHubEngine.browse(c, tv, genre, decade, order, next) }.getOrNull() ?: return
        val have = if (reset) emptySet() else items.mapTo(HashSet()) { it.type + ":" + it.id }
        items = (if (reset) emptyList() else items) + result.items.filter { (it.type + ":" + it.id) !in have }
        page = result.page
        pages = minOf(result.totalPages, 500)
        if (reset) total = result.totalResults
    }

    LaunchedEffect(tv, genre, decade, order) {
        loading = true
        items = emptyList()
        total = -1
        grid.scrollToItem(0)
        load(reset = true)
        loading = false
    }
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (!loading && page in 1 until pages && last >= grid.layoutInfo.totalItemsCount - 12) {
                loading = true
                scope.launch { load(reset = false); loading = false }
            }
        }
    }

    val seriesNoun = if (p.id == StreamingProviderId.DisneyPlus || p.id == StreamingProviderId.HboMax) "Series" else "TV Shows"
    val noun = if (tv) seriesNoun else "Movies"
    HubSubPage(p, "All $noun", onBack) { top, bottom, width ->
        // Family rules: only titles the profile may see through this hub (Top 10 ranks follow the filtered list).
        @Suppress("NAME_SHADOWING") val items = com.nuvio.app.features.family.FamilyBrowse.visible(items, hub = p.id.key)
        val columns = gridColumns(width)
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize().sideSafe(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = bottom),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "controls", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    Text("All $noun on ${p.name}", style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold), color = t.ink)
                    Text(
                        when {
                            total < 0 -> "Counting…"
                            total > 10_000 -> "${formatCount(total)} titles"
                            else -> "${formatCount(total)} ${if (total == 1) "title" else "titles"}"
                        },
                        style = TextStyle(fontSize = 13.sp), color = t.muted,
                    )
                    ChipRow(p, listOf("Movies" to false, seriesNoun to true), tv) { tv = it; genre = null }
                    ChipRow(p, ProviderHubEngine.BrowseOrder.entries.map { it.label to it }, order) { order = it }
                    ChipRow(p, listOf<Pair<String, Int?>>("All Genres" to null) + (if (tv) TV_GENRES else MOVIE_GENRES).map { (GENRE_LABELS[it] ?: "$it") to it }, genre) { genre = it }
                    ChipRow(p, listOf<Pair<String, Int?>>("Any Year" to null) + (2020 downTo 1950 step 10).map { "${it}s" to it }, decade) { decade = it }
                }
            }
            items(items, key = { "b:" + it.type + ":" + it.id }) { item -> HubPosterCard(p, item, tileWidth(width, columns), null, onPosterClick, onPosterLongClick) }
            if (loading) item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                Text("Loading…", style = TextStyle(fontSize = 13.sp), color = t.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
            } else if (items.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                HubMessage(p, "No titles match", "Try another genre or decade.", null) {}
            }
        }
    }
}

private fun formatCount(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
private fun <T> ChipRow(p: StreamingProvider, options: List<Pair<String, T>>, selected: T, onPick: (T) -> Unit) {
    val t = p.theme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options, key = { it.first }) { (label, value) ->
            val on = value == selected
            Text(
                label,
                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = if (on) t.bg else t.ink,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) t.ink else t.raised)
                    .clickable { onPick(value) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .semantics { contentDescription = if (on) "$label, selected" else label },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Categories

/** Every row the service can show, grouped as its own categories page groups them. */
@Composable
fun ProviderCategoriesScreen(
    providerKey: String,
    onBack: () -> Unit,
    onOpenRow: (String) -> Unit,
    onOpenBrowse: (String) -> Unit,
    onOpenPage: (String) -> Unit,
) {
    val p = remember(providerKey) { StreamingProviders.of(providerKey) } ?: return
    val t = p.theme
    val groups = remember(p) { StreamingProviders.directoryByFamily(p) }
    val count = remember(groups) { groups.sumOf { it.second.size } }
    HubSubPage(p, "Categories", onBack) { top, bottom, width ->
        val columns = if (width > 560.dp) 3 else 2
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize().sideSafe(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = bottom),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${p.name} Categories", style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold), color = t.ink)
                }
            }
            item(key = "all-movies") { CategoryTile(p, "All Movies", major = true) { onOpenBrowse("movie") } }
            item(key = "all-shows") { CategoryTile(p, if (p.id == StreamingProviderId.DisneyPlus || p.id == StreamingProviderId.HboMax) "All Series" else "All TV Shows", major = true) { onOpenBrowse("tv") } }
            if (p.brands.isNotEmpty()) {
                item(key = "brands-head", span = { GridItemSpan(maxLineSpan) }) { FamilyHeading(p, "Brands & Networks", p.brands.size) }
                items(p.brands, key = { "brand:" + it.id }) { b -> CategoryTile(p, b.name, major = false, tint = Color(b.tint)) { onOpenPage("brand:" + b.id) } }
            }
            groups.forEach { (family, rows) ->
                item(key = "h:" + family.name, span = { GridItemSpan(maxLineSpan) }) { FamilyHeading(p, family.label, rows.size) }
                items(rows, key = { "r:" + family.name + ":" + it.id }) { row -> CategoryTile(p, row.title, major = row.majorCategory) { onOpenRow(row.id) } }
            }
        }
    }
}

@Composable
private fun FamilyHeading(p: StreamingProvider, label: String, count: Int) {
    Row(Modifier.padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = rowTitleStyle(p), color = p.theme.ink)
        Text("$count", style = TextStyle(fontSize = 12.sp), color = p.theme.muted, modifier = Modifier.padding(bottom = 2.dp))
    }
}

@Composable
private fun CategoryTile(p: StreamingProvider, label: String, major: Boolean, tint: Color? = null, onClick: () -> Unit) {
    val t = p.theme
    val accent = tint ?: if (major) t.tint.copy(alpha = 0.35f) else t.raised
    Box(
        Modifier.fillMaxWidth().height(if (major) 72.dp else 58.dp).clip(RoundedCornerShape(8.dp))
            .background(Brush.linearGradient(listOf(accent, t.card)))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, style = TextStyle(fontSize = if (major) 15.sp else 13.sp, fontWeight = FontWeight.SemiBold), color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}


private fun titleCount(n: Int): String = if (n == 1) "1 title" else "$n titles"
