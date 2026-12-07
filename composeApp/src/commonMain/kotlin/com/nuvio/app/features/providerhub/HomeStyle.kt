package com.nuvio.app.features.providerhub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.CoreKeyValue
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Home style": a profile can have Home (and the titles opened from it) drawn the way one of the streaming services draws its
 * own app. Home keeps all of its rows, in the same order; only their look changes. Null is BannerTV's own look. Kept per
 * profile, on this device.
 */
internal object HomeStyleSettings {
    private const val STORE = "home"
    private fun key(profileId: Int) = "style_$profileId"

    /** Changed styles, by profile; read through [styleKey], which falls back to what is stored. */
    private val _styles = MutableStateFlow<Map<Int, String?>>(emptyMap())
    val styles: StateFlow<Map<Int, String?>> = _styles.asStateFlow()
    private val loaded = HashMap<Int, String?>()

    fun styleKey(profileId: Int): String? {
        val changed = _styles.value
        if (changed.containsKey(profileId)) return changed[profileId]
        return loaded.getOrPut(profileId) {
            runCatching { CoreKeyValue.getString(STORE, key(profileId)) }.getOrNull()?.takeIf { StreamingProviderId.of(it) != null }
        }
    }

    fun setStyle(profileId: Int, providerKey: String?) {
        loaded[profileId] = providerKey
        _styles.value = _styles.value + (profileId to providerKey)
        runCatching { CoreKeyValue.putString(STORE, key(profileId), providerKey ?: "") }
    }
}

/** The active profile's Home style, following profile switches and changes in Settings. */
@Composable
internal fun rememberHomeStyle(): StreamingProvider? {
    val profiles by ProfileRepository.state.collectAsState()
    val profileId = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val styles by HomeStyleSettings.styles.collectAsState()
    return remember(profileId, styles) { HomeStyleSettings.styleKey(profileId)?.let { StreamingProviders.of(it) } }
}

/** What a Home row hands over to be drawn in a service's style. */
internal class HomeStyledRow(
    val items: List<MetaPreview>,
    val layout: HubLayout,
    val onEndReached: (() -> Unit)? = null,
    val onSeeAll: (() -> Unit)? = null,
    /** Replaces the screen's poster click for this row (the engine rows record the tap first). */
    val onOpen: ((MetaPreview) -> Unit)? = null,
)

@Composable
private fun screenSize(): Pair<Dp, Dp> {
    val info = LocalWindowInfo.current
    val density = LocalDensity.current
    return with(density) { info.containerSize.width.toDp() to info.containerSize.height.toDp() }
}

/** A Home row in the service's style: its heading, then cards the way that service lays this kind of row out. */
@Composable
internal fun HomeStyledRowContent(
    p: StreamingProvider,
    title: String,
    row: HomeStyledRow,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val (screenWidth, _) = screenSize()
    val layout = if (p.id == StreamingProviderId.HboMax && row.layout == HubLayout.Poster) HubLayout.LargePoster else row.layout
    val width = cardWidth(layout, screenWidth)
    val open: (MetaPreview) -> Unit = row.onOpen ?: onPosterClick ?: {}
    val listState = rememberLazyListState()
    // Family rules: Home's rules, not the service's (the look is borrowed; the titles are Home's). A row left empty draws nothing.
    val items = com.nuvio.app.features.family.FamilyBrowse.visible(row.items)
    if (items.isEmpty() && row.items.isNotEmpty()) return
    if (row.onEndReached != null) {
        LaunchedEffect(listState, items.size) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                if (items.isNotEmpty() && last >= items.size - 5) row.onEndReached.invoke()
            }
        }
    }
    Column(modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HubRowHeader(p, title, null, onSeeAll = row.onSeeAll)
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (layout == HubLayout.Top10 && p.id != StreamingProviderId.AppleTv) 0.dp else 8.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.type + ":" + it.id }) { index, item ->
                when (layout) {
                    HubLayout.Top10 -> HubTop10Card(p, item, index + 1, width, open, onPosterLongClick, hub = null)
                    HubLayout.Landscape, HubLayout.Spotlight -> HubLandscapeCard(p, item, width, open, onPosterLongClick, hub = null)
                    else -> HubPosterCard(p, item, width, null, open, onPosterLongClick, hub = null)
                }
            }
        }
    }
}

/** Continue Watching (and Upcoming) in the service's style: wide cards with how far each got. Taps resume as they always do. */
@Composable
internal fun HomeStyledContinueRow(
    p: StreamingProvider,
    title: String,
    items: List<ContinueWatchingItem>,
    onClick: ((ContinueWatchingItem) -> Unit)?,
    onLongClick: ((ContinueWatchingItem) -> Unit)?,
) {
    val (screenWidth, _) = screenSize()
    val width = (screenWidth * 0.46f).coerceIn(170.dp, 260.dp)
    val byKey = remember(items) { items.associateBy { it.cardKey() } }
    val previews = remember(items) {
        items.map { item ->
            MetaPreview(
                id = item.cardKey(),
                type = item.parentMetaType,
                name = item.title,
                poster = item.poster,
                banner = item.background ?: item.imageUrl ?: item.episodeThumbnail ?: item.poster,
                logo = item.logo,
            )
        }
    }
    Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HubRowHeader(p, title, null, onSeeAll = null)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(previews, key = { _, it -> "cw:" + it.id }) { index, preview ->
                val item = items[index]
                val caption = when {
                    item.seasonNumber != null && item.episodeNumber != null -> "S${item.seasonNumber} E${item.episodeNumber}" + (item.episodeTitle?.let { " · $it" } ?: "")
                    item.subtitle.isNotBlank() -> item.subtitle
                    else -> null
                }
                HubLandscapeCard(
                    p, preview, width,
                    onClick = { byKey[it.id]?.let { cw -> onClick?.invoke(cw) } },
                    onLongClick = onLongClick?.let { handler -> { pv: MetaPreview -> byKey[pv.id]?.let { handler(it) }; Unit } },
                    progress = item.progressFraction.takeIf { it > 0f }?.coerceIn(0.04f, 1f) ?: 0.04f,
                    caption = caption,
                    hub = null,
                )
            }
        }
    }
}

private fun ContinueWatchingItem.cardKey(): String = "$parentMetaType:$parentMetaId:$videoId"

/** Heroes already built for Home, so coming back to Home (or switching style) shows them at once. */
private object HomeHeroCache {
    val heroes = HashMap<String, HubHeroItem>()
}

/** Home's featured titles in the service's own hero: the same titles Home features, with clean artwork and logos. */
@Composable
internal fun HomeStyledHero(p: StreamingProvider, items: List<MetaPreview>, onOpen: (MetaPreview) -> Unit) {
    val items = com.nuvio.app.features.family.FamilyBrowse.visible(items)
    if (items.isEmpty()) return
    val (screenWidth, screenHeight) = screenSize()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val keys = remember(items) { items.map { it.type + ":" + it.id } }
    var heroes by remember(keys) { mutableStateOf(keys.mapNotNull { HomeHeroCache.heroes[it] }.takeIf { it.size == keys.size }) }
    LaunchedEffect(keys) {
        if (heroes != null) return@LaunchedEffect
        val built = coroutineScope {
            items.map { item ->
                async {
                    val key = item.type + ":" + item.id
                    HomeHeroCache.heroes[key] ?: run {
                        val tv = item.type == "series" || item.type == "tv"
                        val tmdb = runCatching { TmdbService.ensureTmdbId(item.id, if (tv) "tv" else "movie") }.getOrNull()
                        val hero = tmdb?.let { runCatching { ProviderHubEngine.heroFor(item, it) }.getOrNull() }
                            ?: HubHeroItem(item, key, item.logo, item.poster, item.banner, item.genres.take(3), false, item.description)
                        HomeHeroCache.heroes[key] = hero
                        hero
                    }
                }
            }.awaitAll()
        }
        heroes = built
    }
    val pageIndex = remember { mutableStateOf(0) }
    val ready = heroes
    if (ready == null) {
        // The space the hero will take, in the service's colour, so the rows don't jump when it arrives.
        Box(Modifier.fillMaxWidth().height((screenHeight * 0.6f)).background(p.theme.bg))
        return
    }
    if (p.hero == HubHeroStyle.FullBleed) {
        HubHero(p, ready, pageIndex, screenWidth, screenHeight, statusBar, onOpen)
    } else {
        // The card heroes sit below the clock and the profile button, as they sit below each service's header in its hub.
        Box(Modifier.padding(top = statusBar + 56.dp)) {
            HubHero(p, ready, pageIndex, screenWidth, screenHeight, statusBar, onOpen)
        }
    }
}
