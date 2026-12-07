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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.explore.ExploreBackButton
import com.nuvio.app.features.explore.rememberPageTop
import com.nuvio.app.features.explore.sideSafe
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.recommendations.RecommendationEngine
import com.nuvio.app.features.recommendations.forProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The hub's own bottom tabs. Netflix adds New & Hot, as its app does. */
internal enum class HubTab { Home, NewAndHot, Search, MyList }

@Composable
internal fun rememberHubProfile(): HubProfile {
    val raw by RecommendationEngine.state.collectAsState()
    val profileId = ProfileRepository.activeProfileId
    val rec = remember(raw, profileId) { raw.forProfile(profileId) }
    return remember(rec) { HubProfile(rec) }
}

/**
 * A streaming service's hub: its home page (or one of its pages: Movies, Shows, a brand...), drawn in that service's own style.
 * The page's shortcuts switch pages in place, as the services do; brand tiles, See All, Browse All and the categories directory
 * open as pages of their own so Back returns here.
 */
@Composable
fun ProviderHubScreen(
    providerKey: String,
    pageKey: String,
    onBack: () -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onOpenPage: (pageKey: String) -> Unit,
    onOpenRow: (rowId: String, pageKey: String) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenBrowse: (media: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val provider = remember(providerKey) { StreamingProviders.of(providerKey) } ?: return
    // Family rules: a hub the profile can't open (hubs off, or this one blocked) is never drawn, wherever it was opened from.
    val familyHubAllowed = run {
        val family by com.nuvio.app.features.family.FamilyRepository.state.collectAsState()
        remember(family, providerKey) { com.nuvio.app.features.family.FamilyFeatures.hubAllowed(providerKey) }
    }
    if (!familyHubAllowed) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
        return
    }
    val theme = provider.theme
    val isBrandPage = pageKey.startsWith("brand:")
    var currentPage by rememberSaveable(providerKey, pageKey) { mutableStateOf(pageKey) }
    var tab by rememberSaveable(providerKey, pageKey) { mutableStateOf(HubTab.Home) }
    val page = remember(currentPage) { HubPage.parse(currentPage) }
    val state = remember(provider, page) { HubPageStore.of(provider, page) }
    val profile = rememberHubProfile()
    var regionVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(state, profile.key, regionVersion) { HubLoader.open(state, profile) }
    var showRegions by remember { mutableStateOf(false) }

    val shownPageKey = if (tab == HubTab.NewAndHot) HubPage.NewAndHot.key else currentPage
    val shownPage = remember(shownPageKey) { HubPage.parse(shownPageKey) }
    val shownState = remember(provider, shownPage) { HubPageStore.of(provider, shownPage) }
    LaunchedEffect(shownState, profile.key, regionVersion) { HubLoader.open(shownState, profile) }

    val brand = page.brandId?.let { id -> provider.brands.firstOrNull { it.id == id } }
    val background = brand?.let { Color(it.tint) } ?: theme.bgTop

    BoxWithConstraints(modifier.fillMaxSize().background(theme.bg)) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        val top = rememberPageTop(alwaysShowBack = false)
        val tabsRow = !isBrandPage && (tab == HubTab.Home || tab == HubTab.NewAndHot) && provider.header != HubHeaderStyle.InlineTabs
        val headerHeight = top.barHeight + if (tabsRow) HEADER_TABS else 0.dp
        val bottomBar = BOTTOM_BAR + nuvioSafeBottomPadding(0.dp)

        // The service's colour wash at the top of the page, as Netflix tints its home with the hero's colours.
        Box(Modifier.fillMaxWidth().height(screenHeight * 0.75f).background(Brush.verticalGradient(listOf(background, theme.bg))))

        when (tab) {
            HubTab.Home, HubTab.NewAndHot -> HubPageContent(
                provider = provider,
                state = shownState,
                profile = profile,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                topPadding = if (provider.hero == HubHeroStyle.FullBleed && !isBrandPage && tab == HubTab.Home && shownState.heroes.isNotEmpty()) 0.dp else headerHeight + 6.dp,
                heroTopInset = headerHeight,
                bottomPadding = bottomBar + 24.dp,
                showHero = tab == HubTab.Home,
                largeTitle = if (provider.header == HubHeaderStyle.LargeTitle && !isBrandPage) pageTitle(provider, shownPage) else null,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                onSeeAll = { row -> onOpenRow(row.def.id, shownPageKey) },
                onBrand = { onOpenPage("brand:" + it.id) },
                onRegion = { showRegions = true },
                onRetry = { HubPageStore.forget(provider); regionVersion++ },
            )
            HubTab.Search -> HubSearchTab(provider, state, screenWidth, headerHeight, bottomBar, onPosterClick, onPosterLongClick, onOpenBrowse, onOpenCategories) { showRegions = true }
            HubTab.MyList -> HubMyListTab(provider, state, screenWidth, headerHeight, bottomBar, onPosterClick, onPosterLongClick)
        }

        val scrolled by remember(shownState) { derivedStateOf { shownState.listState.firstVisibleItemIndex > 0 || shownState.listState.firstVisibleItemScrollOffset > 40 } }
        HubHeader(
            provider = provider,
            state = state,
            page = page,
            brand = brand,
            tab = tab,
            top = top.barHeight,
            stripTop = top.stripTop,
            stripHeight = top.stripHeight,
            titleStart = if (top.native) top.titleStart else 12.dp,
            drawsBack = !top.native,
            filled = scrolled || tab == HubTab.Search || tab == HubTab.MyList,
            onBack = onBack,
            onSearch = { tab = HubTab.Search },
            onShortcut = { shortcut ->
                val target = shortcut.page
                when {
                    shortcut.opensCategories -> onOpenCategories()
                    target?.kind == HubPageKind.Brand -> onOpenPage(target.key)
                    target != null -> {
                        tab = HubTab.Home
                        currentPage = if (currentPage == target.key && !isBrandPage) HubPage.Home.key else target.key
                    }
                }
            },
            onClearPage = { currentPage = HubPage.Home.key },
            selectedKey = currentPage,
        )

        // Hidden while the keyboard is up (Search), as the services' own tab bars are.
        val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!isBrandPage && !keyboardOpen) {
            HubBottomBar(provider, tab, Modifier.align(Alignment.BottomCenter)) { picked ->
                if (picked == tab && picked == HubTab.Home) {
                    currentPage = HubPage.Home.key
                } else {
                    tab = picked
                }
            }
        }

        if (showRegions) RegionSheet(provider, onPick = { code ->
            ProviderHubEngine.setRegion(provider, code)
            HubPageStore.forget(provider)
            regionVersion++
        }, onDismiss = { showRegions = false })
    }
}

private val HEADER_TABS = 50.dp
private val BOTTOM_BAR = 58.dp

private fun pageTitle(p: StreamingProvider, page: HubPage): String = when (page.kind) {
    HubPageKind.Home -> if (p.id == StreamingProviderId.AppleTv) "Apple TV" else "Home"
    HubPageKind.Movies -> "Movies"
    HubPageKind.Shows -> if (p.id == StreamingProviderId.DisneyPlus || p.id == StreamingProviderId.HboMax) "Series" else "TV Shows"
    HubPageKind.Originals -> p.originalLabel + "s"
    HubPageKind.NewAndHot -> if (p.id == StreamingProviderId.Netflix) "New & Hot" else "New & Popular"
    HubPageKind.Kids -> "Kids & Family"
    HubPageKind.Brand -> p.brands.firstOrNull { it.id == page.brandId }?.name ?: ""
}

// ---------------------------------------------------------------------------------------------------- Page

@Composable
private fun HubPageContent(
    provider: StreamingProvider,
    state: HubPageState,
    profile: HubProfile,
    screenWidth: Dp,
    screenHeight: Dp,
    topPadding: Dp,
    heroTopInset: Dp,
    bottomPadding: Dp,
    showHero: Boolean,
    largeTitle: String?,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onSeeAll: (HubRowUi) -> Unit,
    onBrand: (HubBrand) -> Unit,
    onRegion: () -> Unit,
    onRetry: () -> Unit,
) {
    val t = provider.theme
    val listState = state.listState
    val rows = state.rows
    // Family rules: a hub a parent set to "approved titles only" says so, and says so plainly when nothing in it is approved yet.
    val hubKey = provider.id.key
    val approvedOnly = com.nuvio.app.features.family.rememberRestrictedPolicy()?.let { hubKey in it.approvedOnlyHubs } == true
    // For a profile with rules, rows (and the hero) whose titles are all hidden get no list item at all, so the page doesn't
    // fill with the gaps between empty items.
    val restricted = com.nuvio.app.features.family.FamilyBrowse.rememberRestrictedProfile() != null
    val heroes = com.nuvio.app.features.family.FamilyBrowse.visibleBy(state.heroes, hub = hubKey) { it.preview }
    val emptiedRows = mutableSetOf<String>()
    var allJudged = true
    if (restricted) rows.forEach { row ->
        key(row.def.id) {
            if (row.items.isNotEmpty() && com.nuvio.app.features.family.FamilyBrowse.visible(row.items, hub = hubKey).isEmpty()) {
                emptiedRows += row.def.id
                if (!com.nuvio.app.features.family.FamilyBrowse.allHidden(row.items, hub = hubKey)) allJudged = false
            }
        }
    }
    // Nothing on the page for this profile, and every title on it already judged (not merely still being looked up).
    val nothingShown = restricted && allJudged && heroes.isEmpty() && rows.all { it.items.isEmpty() || it.def.id in emptiedRows }
    // The plan runs to a hundred rows or more; when the first stretch of it shows this profile nothing, the rest won't either,
    // so the page stops fetching instead of loading (and rating) the whole catalogue.
    val gaveUp = nothingShown && rows.size >= HUB_EMPTY_GIVE_UP_ROWS
    // Near the end of what is loaded, the next rows of the plan are fetched: the page goes on as long as the plan does.
    // Also asked again whenever a load ends, so a page whose new rows were all hidden by family rules doesn't stop at a placeholder.
    LaunchedEffect(state, rows.size, gaveUp) {
        if (gaveUp) return@LaunchedEffect
        snapshotFlow { Triple(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0, state.loadingRows, state.settled) }.collect { (last, _, _) ->
            if (last >= listState.layoutInfo.totalItemsCount - 4) HubLoader.more(state, profile)
        }
    }
    // The hero, rows and Continue Watching arrive at different times; a list keeps its first visible item in place when items are
    // added above it, which would open the page scrolled past the hero. Until the user scrolls, the page stays at its top.
    LaunchedEffect(state, state.heroes, state.continueWatching, rows.size, largeTitle) {
        if (!state.userScrolled && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
            listState.scrollToItem(0)
        }
    }
    val brandRowAfter = when {
        provider.brands.isEmpty() || state.page.kind != HubPageKind.Home -> -1
        provider.id == StreamingProviderId.DisneyPlus -> -1
        else -> 3
    }
    LazyColumn(
        state = listState,
        // Any touch on the page counts as the user taking over its scroll position (watched before the list sees it).
        modifier = Modifier.fillMaxSize().pointerInput(state) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                state.userScrolled = true
            }
        },
        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        if (largeTitle != null) item(key = "large-title") {
            Text(largeTitle, style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp), color = t.ink, modifier = Modifier.padding(horizontal = 16.dp).sideSafe())
        }
        // Family rules: the hero only features titles the profile may see through this hub.
        if (showHero && heroes.isNotEmpty()) item(key = "hero") {
            HubHero(provider, heroes, state.heroPage, screenWidth, screenHeight, heroTopInset, onPosterClick)
        }
        if (showHero && provider.id == StreamingProviderId.DisneyPlus && state.page.kind == HubPageKind.Home) item(key = "brands-grid") {
            HubBrandGrid(provider, state.brandLogos, onBrand)
        }
        if ((state.finished || gaveUp) && nothingShown && !state.failed) item(key = "nothing-for-profile") {
            if (approvedOnly) {
                HubMessage(provider, "Nothing approved here yet", "Only titles a grown-up has approved show in ${provider.name}. Ask a grown-up to approve something.", null) {}
            } else {
                HubMessage(provider, "Nothing to watch here on this profile", "None of these titles fit this profile's rules.", null) {}
            }
        } else if (approvedOnly) item(key = "approved-only") {
            Text(
                "Only titles a grown-up has approved show here.",
                style = TextStyle(fontSize = 13.sp), color = t.ink2,
                modifier = Modifier.padding(horizontal = 16.dp).sideSafe(),
            )
        }
        if (state.page.kind != HubPageKind.NewAndHot && state.continueWatching.isNotEmpty()) item(key = "continue") {
            HubContinueRow(provider, state.continueWatching, if (provider.id == StreamingProviderId.Netflix) "Continue Watching for ${profileName()}" else "Continue Watching", screenWidth, onPosterClick, onPosterLongClick)
        }
        rows.forEachIndexed { index, row ->
            if (row.def.id !in emptiedRows) item(key = "row:" + row.def.id) {
                HubCatalogRow(provider, row, screenWidth, onSeeAll = { onSeeAll(row) }, onClick = onPosterClick, onLongClick = onPosterLongClick)
            }
            if (index == brandRowAfter) item(key = "brands-row") {
                HubBrandRow(provider, if (provider.id == StreamingProviderId.HboMax) "Brands" else "Networks & Studios", state.brandLogos, onBrand)
            }
        }
        when {
            state.failed && state.ctx?.available == false -> item(key = "unavailable") {
                HubMessage(
                    provider,
                    "${provider.name} isn't listed in ${ProviderHubEngine.regionName(state.ctx?.region ?: "")}",
                    "There's no ${provider.name} catalogue for this region. Pick another region to browse it.",
                    "Change Region",
                    onRegion,
                )
            }
            state.failed -> item(key = "failed") {
                HubMessage(provider, "Nothing to show right now", "The catalogue couldn't be loaded. Check the connection and try again.", "Try Again", onRetry)
            }
            gaveUp -> Unit
            rows.isEmpty() || state.loadingRows || (!state.finished && !state.fromSnapshot) -> item(key = "loading") { HubSkeleton(provider, screenWidth) }
        }
        if (state.finished) item(key = "footer") { HubFooter(provider, state, onRegion) }
    }
}

@Composable
private fun profileName(): String {
    val profiles by ProfileRepository.state.collectAsState()
    return profiles.activeProfile?.name?.takeIf { it.isNotBlank() } ?: "You"
}

@Composable
private fun HubSkeleton(p: StreamingProvider, screenWidth: Dp) {
    val width = cardWidth(HubLayout.Poster, screenWidth)
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.padding(horizontal = 16.dp).width(150.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(p.theme.raised))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { Box(Modifier.width(width).aspectRatio(2f / 3f).clip(RoundedCornerShape(p.posterCornerDp.dp)).background(p.theme.card)) }
                }
            }
        }
    }
}

/** Where the catalogue comes from, and the region it is for, with a way to change it. */
@Composable
private fun HubFooter(p: StreamingProvider, state: HubPageState, onRegion: () -> Unit) {
    val ctx = state.ctx ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Region: ${ProviderHubEngine.regionName(ctx.region)}",
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = p.theme.ink,
            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, p.theme.ink.copy(alpha = 0.3f), RoundedCornerShape(50)).clickable(onClick = onRegion).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun HubMessage(p: StreamingProvider, title: String, body: String?, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = p.theme.ink, textAlign = TextAlign.Center)
        if (body != null) Text(body, style = TextStyle(fontSize = 14.sp), color = p.theme.ink2, textAlign = TextAlign.Center)
        if (action != null) Text(
            action,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = Color(p.theme.primaryButtonText),
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(p.theme.primaryButton)).clickable(onClick = onAction).padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

// ---------------------------------------------------------------------------------------------------- Header

@Composable
private fun HubHeader(
    provider: StreamingProvider,
    state: HubPageState,
    page: HubPage,
    brand: HubBrand?,
    tab: HubTab,
    top: Dp,
    stripTop: Dp,
    stripHeight: Dp,
    titleStart: Dp,
    drawsBack: Boolean,
    filled: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onShortcut: (HubShortcut) -> Unit,
    onClearPage: () -> Unit,
    selectedKey: String,
) {
    val t = provider.theme
    val showTabs = brand == null && tab != HubTab.Search && tab != HubTab.MyList
    val fill = if (filled) t.bg else Color.Transparent
    // iPhone Duo: the page draws under the side strip, but the strip's clock and camera sit over the top of it, so the
    // header's own content stops at the strip (the background still runs under it).
    val barClear = com.nuvio.app.core.ui.verticalBarWidth()
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(if (filled) fill else Color.Black.copy(alpha = 0.45f), fill)))) {
        Row(
            Modifier.fillMaxWidth().sideSafe().padding(top = stripTop, end = barClear).height(stripHeight).padding(start = titleStart, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (drawsBack) ExploreBackButton(onBack, always = true, overArtwork = true)
            when {
                brand != null -> {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val logo = state.brandLogos[brand.id]
                        if (logo != null) AsyncImage(model = logo, contentDescription = brand.name, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn), modifier = Modifier.height(30.dp).widthIn(max = 160.dp))
                        else Text(brand.name, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = t.ink)
                    }
                    Spacer(Modifier.width(32.dp))
                }
                tab == HubTab.Search -> Text("Search ${provider.name}", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = t.ink, modifier = Modifier.weight(1f))
                tab == HubTab.MyList -> Text(provider.myListLabel, style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = t.ink, modifier = Modifier.weight(1f))
                provider.header == HubHeaderStyle.NetflixPills -> {
                    Text("For ${profileName()}", style = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    HeaderIcon(Icons.Rounded.Search, "Search ${provider.name}", t.ink, onSearch)
                }
                provider.header == HubHeaderStyle.CenteredWordmark -> {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Wordmark(provider, state, 34.dp) }
                    Spacer(Modifier.width(32.dp))
                }
                provider.header == HubHeaderStyle.LargeTitle -> {
                    Spacer(Modifier.weight(1f))
                    HeaderIcon(Icons.Rounded.Search, "Search ${provider.name}", t.ink, onSearch)
                }
                provider.header == HubHeaderStyle.InlineTabs -> {
                    ProviderIcon(provider, 28.dp)
                    InlineTabs(provider, Modifier.weight(1f), selectedKey, onShortcut)
                }
                else -> {
                    Wordmark(provider, state, 26.dp)
                    Spacer(Modifier.weight(1f))
                    HeaderIcon(Icons.Rounded.Search, "Search ${provider.name}", t.ink, onSearch)
                }
            }
        }
        if (showTabs && provider.header != HubHeaderStyle.InlineTabs) {
            Box(Modifier.fillMaxWidth().padding(end = barClear).height(HEADER_TABS), contentAlignment = Alignment.CenterStart) {
                when (provider.header) {
                    HubHeaderStyle.UnderlinedTabs -> UnderlinedTabs(provider, selectedKey, onShortcut)
                    else -> PillTabs(provider, selectedKey, onShortcut, onClearPage)
                }
            }
        }
    }
}

@Composable
private fun HeaderIcon(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun Wordmark(p: StreamingProvider, state: HubPageState, height: Dp) {
    val logo = state.wordmark
    if (logo != null) {
        AsyncImage(model = logo, contentDescription = p.name, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn), modifier = Modifier.height(height).widthIn(max = 130.dp))
    } else {
        Text(p.name, style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Black), color = p.theme.ink)
    }
}

@Composable
internal fun ProviderIcon(p: StreamingProvider, size: Dp) {
    androidx.compose.foundation.Image(
        painter = org.jetbrains.compose.resources.painterResource(providerIcon(p.id)),
        contentDescription = p.name,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
    )
}

/** Netflix / Disney+ / Prime Video / Apple TV: the shortcuts as pills (Prime's boxed), the chosen one filled. */
@Composable
private fun PillTabs(p: StreamingProvider, selectedKey: String, onShortcut: (HubShortcut) -> Unit, onClear: () -> Unit) {
    val t = p.theme
    val boxed = p.header == HubHeaderStyle.BoxedChips
    val shape = RoundedCornerShape(if (boxed) 6.dp else 50.dp)
    val onPage = selectedKey != HubPage.Home.key
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onPage && p.header == HubHeaderStyle.NetflixPills) item(key = "clear") {
            Box(Modifier.size(34.dp).clip(CircleShape).border(1.dp, t.ink.copy(alpha = 0.45f), CircleShape).clickable(onClick = onClear), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, contentDescription = "Back to Home", tint = t.ink, modifier = Modifier.size(18.dp))
            }
        }
        val shortcuts = p.shortcuts.filter { !(p.header == HubHeaderStyle.NetflixPills && onPage && it.page?.key != selectedKey && !it.opensCategories) }
        items(shortcuts, key = { it.label }) { s ->
            val selected = s.page?.let { it.key == selectedKey && it.kind != HubPageKind.Home } == true
            Row(
                Modifier.height(34.dp).clip(shape)
                    .background(if (selected) t.ink.copy(alpha = 0.92f) else if (boxed) t.raised.copy(alpha = 0.7f) else Color.Transparent)
                    .border(1.dp, if (selected) Color.Transparent else t.ink.copy(alpha = if (boxed) 0.22f else 0.45f), shape)
                    .clickable { onShortcut(s) }
                    .padding(horizontal = 14.dp)
                    .semantics { contentDescription = if (selected) "${s.label}, selected" else s.label },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(s.label, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = if (selected) t.bg else t.ink, maxLines = 1)
                if (s.opensCategories) Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = t.ink, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** HBO Max: text tabs, the chosen one bold with a line under it. */
@Composable
private fun UnderlinedTabs(p: StreamingProvider, selectedKey: String, onShortcut: (HubShortcut) -> Unit) {
    val t = p.theme
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
        items(p.shortcuts, key = { it.label }) { s ->
            val selected = s.page?.key == selectedKey
            Column(Modifier.clickable { onShortcut(s) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(s.label, style = TextStyle(fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium), color = if (selected) t.ink else t.ink2)
                Box(Modifier.width(if (selected) 28.dp else 0.dp).height(2.dp).background(t.ink))
            }
        }
    }
}

/** Peacock: the tabs sit on the logo's line. */
@Composable
private fun InlineTabs(p: StreamingProvider, modifier: Modifier, selectedKey: String, onShortcut: (HubShortcut) -> Unit) {
    val t = p.theme
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        items(p.shortcuts, key = { it.label }) { s ->
            val selected = s.page?.key == selectedKey
            Row(Modifier.clickable { onShortcut(s) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.label, style = TextStyle(fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium), color = if (selected) t.tint else t.ink)
                if (s.opensCategories) Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = t.ink, modifier = Modifier.size(16.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Bottom bar

private fun tabs(p: StreamingProvider): List<HubTab> =
    if (p.id == StreamingProviderId.Netflix) listOf(HubTab.Home, HubTab.NewAndHot, HubTab.Search, HubTab.MyList)
    else listOf(HubTab.Home, HubTab.Search, HubTab.MyList)

private fun HubTab.label(p: StreamingProvider) = when (this) {
    HubTab.Home -> "Home"
    HubTab.NewAndHot -> "New & Hot"
    HubTab.Search -> "Search"
    HubTab.MyList -> p.myListLabel
}

private fun HubTab.icon() = when (this) {
    HubTab.Home -> Icons.Rounded.Home
    HubTab.NewAndHot -> Icons.Rounded.Whatshot
    HubTab.Search -> Icons.Rounded.Search
    HubTab.MyList -> Icons.Rounded.Bookmark
}

/** The service's tab bar: a floating pill for Apple TV and Peacock, a flat bar for the others. */
@Composable
private fun HubBottomBar(p: StreamingProvider, selected: HubTab, modifier: Modifier, onPick: (HubTab) -> Unit) {
    val t = p.theme
    val floating = p.id == StreamingProviderId.AppleTv || p.id == StreamingProviderId.Peacock
    val bottom = nuvioSafeBottomPadding(0.dp)
    val content: @Composable (Modifier) -> Unit = { m ->
        Row(m.height(BOTTOM_BAR), verticalAlignment = Alignment.CenterVertically) {
            tabs(p).forEach { tab ->
                val on = tab == selected
                val color = if (on) (if (p.id == StreamingProviderId.AppleTv) Color(0xFF2F8CFF) else t.ink) else t.muted
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onPick(tab) }.semantics { contentDescription = if (on) "${tab.label(p)}, selected" else tab.label(p) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon(), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
                    Text(tab.label(p), style = TextStyle(fontSize = 10.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), color = color, maxLines = 1)
                    if (p.id == StreamingProviderId.Peacock) Box(Modifier.padding(top = 3.dp).width(if (on) 18.dp else 0.dp).height(2.dp).background(t.tint))
                }
            }
        }
    }
    if (floating) {
        Box(modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = bottom + 4.dp)) {
            content(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(t.raised).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(30.dp)))
        }
    } else {
        Column(modifier.fillMaxWidth().background(t.bg)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
            content(Modifier.fillMaxWidth())
            Spacer(Modifier.height(bottom))
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Search

@Composable
private fun HubSearchTab(
    p: StreamingProvider,
    state: HubPageState,
    screenWidth: Dp,
    headerHeight: Dp,
    bottomBar: Dp,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onOpenBrowse: (String) -> Unit,
    onOpenCategories: () -> Unit,
    onRegion: () -> Unit,
) {
    val t = p.theme
    var query by rememberSaveable(p.id) { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MetaPreview>?>(null) }
    var checked by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query, state.ctx) {
        val ctx = state.ctx ?: return@LaunchedEffect
        if (query.trim().length < 2) { results = null; return@LaunchedEffect }
        delay(380)
        searching = true
        val (found, looked) = runCatching { ProviderHubEngine.search(ctx, query) }.getOrDefault(emptyList<MetaPreview>() to 0)
        results = found
        checked = looked
        searching = false
    }
    val columns = if (screenWidth > 560.dp) 5 else 3
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerHeight + 4.dp, bottom = bottomBar + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "field", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(if (p.id == StreamingProviderId.Netflix) 4.dp else 10.dp)).background(t.raised).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = t.muted, modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search shows, movies…", style = TextStyle(fontSize = 15.sp), color = t.muted)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp, color = t.ink),
                        cursorBrush = SolidColor(t.tint),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search ${p.name}" },
                    )
                }
                if (query.isNotEmpty()) Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = t.muted, modifier = Modifier.size(20.dp).clickable { query = "" })
            }
        }
        val found = results
        when {
            found == null -> {
                item(key = "browse", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Text("Browse ${p.name}", style = rowTitleStyle(p), color = t.ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BrowseTile(p, "All Movies", Modifier.weight(1f)) { onOpenBrowse("movie") }
                            BrowseTile(p, if (p.id == StreamingProviderId.DisneyPlus || p.id == StreamingProviderId.HboMax) "All Series" else "All TV Shows", Modifier.weight(1f)) { onOpenBrowse("tv") }
                        }
                        BrowseTile(p, "Categories", Modifier.fillMaxWidth()) { onOpenCategories() }
                        val region = state.ctx?.region
                        if (region != null) {
                            BrowseTile(p, "Region: ${ProviderHubEngine.regionName(region)}  ·  Change", Modifier.fillMaxWidth(), onRegion)
                        }
                    }
                }
            }
            searching && found.isEmpty() -> item(key = "searching", span = { GridItemSpan(maxLineSpan) }) {
                Text("Searching…", style = TextStyle(fontSize = 14.sp), color = t.muted, modifier = Modifier.padding(top = 12.dp))
            }
            found.isEmpty() -> item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                HubMessage(p, "No matches on ${p.name}", if (checked > 0) "$checked ${if (checked == 1) "title" else "titles"} matched \"$query\", but ${p.name} doesn't carry any of them in ${ProviderHubEngine.regionName(state.ctx?.region ?: "")}." else null, null) {}
            }
            else -> {
                item(key = "count", span = { GridItemSpan(maxLineSpan) }) {
                    Text("${found.size} on ${p.name}", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = t.ink2)
                }
                items(found, key = { "s:" + it.type + ":" + it.id }) { item ->
                    HubPosterCard(p, item, (screenWidth - 32.dp - 8.dp * (columns - 1)) / columns, null, onPosterClick, onPosterLongClick)
                }
            }
        }
    }
}

@Composable
private fun BrowseTile(p: StreamingProvider, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(64.dp).clip(RoundedCornerShape(10.dp))
            .background(Brush.horizontalGradient(listOf(p.theme.raised, p.theme.card)))
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = p.theme.ink)
    }
}

// ---------------------------------------------------------------------------------------------------- My List

@Composable
private fun HubMyListTab(
    p: StreamingProvider,
    state: HubPageState,
    screenWidth: Dp,
    headerHeight: Dp,
    bottomBar: Dp,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val t = p.theme
    val columns = if (screenWidth > 560.dp) 5 else 3
    val list = state.myList
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerHeight + 8.dp, bottom = bottomBar + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.continueWatching.isNotEmpty()) {
            item(key = "cw-title", span = { GridItemSpan(maxLineSpan) }) { Text("Continue Watching", style = rowTitleStyle(p), color = t.ink) }
            items(state.continueWatching, key = { "cw:" + it.preview.type + ":" + it.preview.id }) { entry ->
                HubPosterCard(p, entry.preview, (screenWidth - 32.dp - 8.dp * (columns - 1)) / columns, null, onPosterClick, onPosterLongClick)
            }
        }
        item(key = "list-title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                if (list.isEmpty()) p.myListLabel else "${p.myListLabel} · ${list.size} on ${p.name}",
                style = rowTitleStyle(p), color = t.ink, modifier = Modifier.padding(top = 6.dp),
            )
        }
        when {
            !state.myListLoaded -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { Text("Checking your list…", style = TextStyle(fontSize = 14.sp), color = t.muted) }
            list.isEmpty() -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                HubMessage(p, "Nothing here yet", "Titles you save that ${p.name} carries show up here. Use ${p.myListLabel} on any title to add it.", null) {}
            }
            else -> items(list, key = { "ml:" + it.type + ":" + it.id }) { item ->
                HubPosterCard(p, item, (screenWidth - 32.dp - 8.dp * (columns - 1)) / columns, null, onPosterClick, onPosterLongClick)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Region

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegionSheet(p: StreamingProvider, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val current = ProviderHubEngine.region(p)
    NuvioModalBottomSheet(onDismissRequest = { scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) } }, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = nuvioSafeBottomPadding(16.dp))) {
            Text("${p.name} region", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            NuvioBottomSheetDivider()
            ProviderHubEngine.regions.forEach { (code, name) ->
                NuvioBottomSheetActionRow(title = name, selected = code == current, onClick = {
                    onPick(code)
                    scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) }
                })
            }
        }
    }
}

/** Rows loaded with nothing in them for the profile before a hub page stops fetching more. */
private const val HUB_EMPTY_GIVE_UP_ROWS = 18
