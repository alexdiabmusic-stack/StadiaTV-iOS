package com.nuvio.app.features.family

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.explore.CollectionArt
import com.nuvio.app.features.explore.ExploreCatalog
import com.nuvio.app.features.explore.ExploreCollection
import com.nuvio.app.features.explore.ExploreResolver
import com.nuvio.app.features.explore.ExploreResolver.allItems
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.Flow

/**
 * Banner Kids: the Home a profile with the kids interface sees instead of the full one. No hero trailer, no Top 10, no
 * streaming hubs and no editorial rows for grown-ups: a greeting, what they were watching, their characters and a few calm
 * rows of family titles. Every list goes through [FamilyBrowse], so a title only appears once the engine has allowed it.
 *
 * Characters and rows come from collections already in the Explore catalog, each defined by fixed TMDB collection,
 * company or series ids (Toy Story is TMDB collection 10194, Pixar is company 3, and so on), not by text matching.
 */
internal object KidsCatalog {
    /** Character hubs, in the order they are offered. Each is an Explore collection built on fixed TMDB ids. */
    val characterHubs: List<String> = listOf(
        "toy-story", "finding-nemo", "cars", "monsters-inc", "incredibles", "despicable-me", "shrek", "kung-fu-panda",
        "how-to-train-your-dragon", "madagascar", "ice-age", "trolls", "croods", "lego", "hotel-transylvania", "pokemon", "sonic",
    )

    /** Rows for kids 7 and up (and teens on the kids interface). */
    val rows: List<String> = listOf(
        "family-movie-night", "pixar", "family-laughs", "magical-adventures", "animal-adventures", "dreamworks", "illumination", "preschool",
    )

    /** Rows for the youngest profiles: preschool series first. */
    val littleKidsRows: List<String> = listOf(
        "preschool", "family-laughs", "animal-adventures", "pixar", "magical-adventures", "family-movie-night",
    )

    fun rowsFor(kind: ProfileKind): List<ExploreCollection> =
        (if (kind == ProfileKind.LittleKids) littleKidsRows else rows).mapNotNull { ExploreCatalog[it] }

    fun hubs(policy: ProfilePolicy): List<ExploreCollection> =
        characterHubs.filter { it !in policy.hiddenCharacterHubs }.mapNotNull { ExploreCatalog[it] }
}

/** True when the active profile uses the kids interface (Banner Kids). */
@Composable
internal fun rememberKidsInterface(): ProfilePolicy? = rememberRestrictedPolicy()?.takeIf { it.usesKidsInterface }

@Composable
internal fun KidsHome(
    policy: ProfilePolicy,
    sectionPadding: Dp,
    listState: LazyListState,
    scrollToTopRequests: Flow<Unit>,
    continueWatching: LazyListScope.() -> Unit,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCollectionClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val profiles by ProfileRepository.state.collectAsState()
    val name = profiles.activeProfile?.name?.trim().orEmpty()
    val characters = rememberFamilyFeature(Feature.CharacterBrowsing)
    val hubs = FamilyBrowse.visibleCollections(remember(policy) { KidsCatalog.hubs(policy) })
    val rows = remember(policy.kind) { KidsCatalog.rowsFor(policy.kind) }
    LaunchedEffect(listState) { scrollToTopRequests.collect { listState.animateScrollToItem(0) } }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(24.dp)),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "kids-greeting") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = sectionPadding, end = sectionPadding, top = 18.dp)) {
                Text(
                    if (name.isBlank()) "Hi there" else "Hi, $name",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp),
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text("What shall we watch?", style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textMuted)
            }
        }
        continueWatching()
        if (characters && hubs.isNotEmpty()) {
            item(key = "kids-characters") {
                NuvioShelfSection(
                    title = "Characters",
                    entries = hubs,
                    headerHorizontalPadding = sectionPadding,
                    rowContentPadding = PaddingValues(horizontal = sectionPadding),
                    itemSpacing = 16.dp,
                    key = { it.id },
                ) { hub -> CharacterBubble(hub) { onCollectionClick?.invoke(hub.id) } }
            }
        }
        rows.forEach { collection ->
            item(key = "kids-row-${collection.id}") {
                KidsRow(collection, sectionPadding, onPosterClick, onPosterLongClick, onSeeAll = onCollectionClick?.let { { it(collection.id) } })
            }
        }
    }
}

/** One character hub: the franchise artwork in a circle with its name under it. */
@Composable
private fun CharacterBubble(collection: ExploreCollection, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val art by produceState<CollectionArt?>(null, collection.id) { value = runCatching { ExploreResolver.art(collection) }.getOrNull() }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, tween(120), label = "characterPress")
    Column(
        Modifier.width(96.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = collection.title },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(tokens.colors.surface)
                .border(2.dp, Color.White.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            art?.backdrop?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Text(
            collection.title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.colors.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A row of one collection's titles, filtered for the profile; it stays out until at least four are allowed. */
@Composable
private fun KidsRow(
    collection: ExploreCollection,
    sectionPadding: Dp,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onSeeAll: (() -> Unit)?,
) {
    val raw by produceState<List<MetaPreview>>(emptyList(), collection.id) {
        value = runCatching { ExploreResolver.resolve(collection).allItems().take(30) }.getOrDefault(emptyList())
    }
    val items = FamilyBrowse.visible(raw)
    if (items.size < 4) return
    NuvioShelfSection(
        title = collection.title,
        entries = items,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        itemSpacing = 12.dp,
        onViewAllClick = onSeeAll,
        key = { "${it.type}:${it.id}" },
    ) { item ->
        HomePosterCard(
            item = item,
            onClick = onPosterClick?.let { { it(item) } },
            onLongClick = onPosterLongClick?.let { { it(item) } },
        )
    }
}
