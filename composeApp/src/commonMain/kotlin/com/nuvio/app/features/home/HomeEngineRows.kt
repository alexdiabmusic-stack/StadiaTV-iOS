package com.nuvio.app.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.explore.ExploreCatalog
import com.nuvio.app.features.explore.ExploreCollectionsRail
import com.nuvio.app.features.explore.ExploreEpisodeActions
import com.nuvio.app.features.explore.HolidayEpisodes
import com.nuvio.app.features.home.components.HomeComingToDigitalRow
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.homeengine.CandidateSource
import com.nuvio.app.features.homeengine.HomeCandidate
import com.nuvio.app.features.homeengine.HomeRowInstance
import com.nuvio.app.features.homeengine.RowFamily
import com.nuvio.app.features.homeengine.RowFeedbackKind
import com.nuvio.app.features.homeengine.RowLayout

/** One engine row, drawn in the layout its definition asks for, with the row menu (Show More / Show Less / Hide) in its header. */
@Composable
internal fun HomeEngineRow(
    row: HomeRowInstance,
    sectionPadding: Dp,
    modifier: Modifier = Modifier,
    isWatched: (MetaPreview) -> Boolean,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCollectionClick: ((String) -> Unit)?,
    onSeeAllCollections: (() -> Unit)?,
) {
    val menu: @Composable () -> Unit = { HomeEngineRowMenu(row) }
    val open: (MetaPreview) -> Unit = { preview ->
        HomeEngineHost.engine.recordEngagement(row.definition.id)
        onPosterClick?.invoke(preview)
    }
    val items = row.items
    when (row.definition.layout) {
        RowLayout.CollectionCards, RowLayout.WideFeature -> {
            val collections = items.mapNotNull { c -> ExploreCatalog[c.key.removePrefix("collection:")] }
            if (collections.isEmpty() || onCollectionClick == null) return
            ExploreCollectionsRail(
                collections = collections,
                sectionPadding = sectionPadding,
                onCollectionClick = { HomeEngineHost.engine.recordEngagement(row.definition.id); onCollectionClick(it.id) },
                onSeeAll = { onSeeAllCollections?.invoke() },
                modifier = modifier,
                title = row.title,
                headerAction = menu,
            )
        }
        RowLayout.Upcoming -> HomeComingToDigitalRow(
            items = items.map { it.preview },
            sectionPadding = sectionPadding,
            modifier = modifier,
            onPosterClick = open,
            onPosterLongClick = onPosterLongClick,
            title = row.title,
            headerAction = menu,
        )
        RowLayout.Episode -> {
            val registryId = row.definition.sources.filterIsInstance<CandidateSource.Episodes>().firstOrNull()?.registryId
            NuvioShelfSection(
                title = row.title,
                entries = items,
                modifier = modifier,
                headerHorizontalPadding = sectionPadding,
                rowContentPadding = PaddingValues(horizontal = sectionPadding),
                key = { it.key },
                headerAction = menu,
                // Rows go on as long as their sources have suitable titles: the next batch loads near the end.
                onEndReached = { HomeEngineHost.engine.loadMore(row.definition.id) },
            ) { c ->
                EngineEpisodeCard(
                    candidate = c,
                    onClick = {
                        HomeEngineHost.engine.recordEngagement(row.definition.id)
                        // A holiday episode plays the exact episode; a new episode of a followed series opens the series.
                        val episode = registryId?.let { id ->
                            HolidayEpisodes.of(id).firstOrNull { it.seriesTmdbId == c.tmdbId && it.season == c.season && it.episode == c.episode }
                        }
                        val play = ExploreEpisodeActions.play ?: ExploreEpisodeActions.openDetails
                        if (episode != null && play != null) play(episode) else onPosterClick?.invoke(c.preview)
                    },
                    onLongClick = { onPosterLongClick?.invoke(c.preview) },
                )
            }
        }
        else -> {
            val landscape = row.definition.layout == RowLayout.Landscape
            val captioned = !landscape && (row.definition.layout == RowLayout.CaptionedPoster ||
                (row.definition.family == RowFamily.Personal && items.any { !it.label.isNullOrBlank() }))
            NuvioShelfSection(
                title = row.title,
                entries = items,
                modifier = modifier,
                headerHorizontalPadding = sectionPadding,
                rowContentPadding = PaddingValues(horizontal = sectionPadding),
                key = { it.key },
                headerAction = menu,
                // Rows go on as long as their sources have suitable titles: the next batch loads near the end.
                onEndReached = { HomeEngineHost.engine.loadMore(row.definition.id) },
            ) { c ->
                val preview = c.preview
                if (captioned) {
                    LabeledPosterCard(
                        item = preview,
                        label = c.label,
                        isWatched = isWatched(preview),
                        onClick = { open(preview) },
                        onLongClick = onPosterLongClick?.let { { it(preview) } },
                    )
                } else {
                    HomePosterCard(
                        item = preview,
                        useLandscapeBackdropMode = landscape,
                        isWatched = isWatched(preview),
                        onClick = { open(preview) },
                        onLongClick = onPosterLongClick?.let { { it(preview) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeEngineRowMenu(row: HomeRowInstance) {
    val tokens = MaterialTheme.nuvio
    var expanded by remember { mutableStateOf(false) }
    Box {
        Icon(
            Icons.Rounded.MoreHoriz,
            contentDescription = "Options for ${row.title}",
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(32.dp).clip(CircleShape).clickable { expanded = true }.padding(4.dp),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (row.memberReason ?: row.definition.reason)?.let { reason ->
                DropdownMenuItem(text = { Text(reason, color = tokens.colors.textMuted) }, onClick = {}, enabled = false)
            }
            DropdownMenuItem(text = { Text("Show More Like This") }, onClick = {
                expanded = false
                HomeEngineHost.engine.rowFeedback(row.definition.id, RowFeedbackKind.ShowMore)
                NuvioToastController.show("You'll see more rows like \"${row.title}\"")
            })
            DropdownMenuItem(text = { Text("Show Less Like This") }, onClick = {
                expanded = false
                HomeEngineHost.engine.rowFeedback(row.definition.id, RowFeedbackKind.ShowLess)
                NuvioToastController.show("You'll see fewer rows like \"${row.title}\"")
            })
            DropdownMenuItem(text = { Text("Hide This Row") }, onClick = {
                expanded = false
                HomeEngineHost.engine.rowFeedback(row.definition.id, RowFeedbackKind.Hide)
                NuvioToastController.show("\"${row.title}\" hidden · Settings › Homescreen brings it back")
            })
        }
    }
}

/** A 16:9 episode still with the series name and the episode under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EngineEpisodeCard(candidate: HomeCandidate, onClick: () -> Unit, onLongClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val style = rememberPosterCardStyleUiState()
    val radius = style.cornerRadiusDp.dp
    val width = (style.widthDp * 1.9f).dp
    val artwork = candidate.preview.banner ?: candidate.preview.landscapePoster ?: candidate.preview.poster
    Column(Modifier.width(width).combinedClickable(onClick = onClick, onLongClick = onLongClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(radius)).background(tokens.colors.surface)) {
            artwork?.let { AsyncImage(model = it, contentDescription = candidate.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        Text(
            candidate.preview.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            color = tokens.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            // Holiday episodes: "S01E05 · The Episode"; new episodes of a followed series: their "New episode" label.
            listOfNotNull(
                candidate.label?.removePrefix("${candidate.preview.name} · "),
                candidate.name.takeIf { it != candidate.preview.name },
            ).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * An engine row's titles for Home in a streaming service's style, or null for the rows that keep their own look there
 * (episodes, collections). Taps are recorded for the row first, as the row itself does.
 */
internal fun homeEngineStyledRow(row: HomeRowInstance, onPosterClick: ((MetaPreview) -> Unit)?): com.nuvio.app.features.providerhub.HomeStyledRow? {
    val layout = when (row.definition.layout) {
        RowLayout.Poster, RowLayout.CaptionedPoster, RowLayout.Upcoming -> com.nuvio.app.features.providerhub.HubLayout.Poster
        RowLayout.Landscape -> com.nuvio.app.features.providerhub.HubLayout.Landscape
        RowLayout.Top10 -> com.nuvio.app.features.providerhub.HubLayout.Top10
        RowLayout.Episode, RowLayout.CollectionCards, RowLayout.WideFeature -> return null
    }
    return com.nuvio.app.features.providerhub.HomeStyledRow(
        items = row.items.map { it.preview },
        layout = layout,
        onEndReached = if (row.definition.layout == RowLayout.Upcoming || row.definition.layout == RowLayout.Top10) null else ({ HomeEngineHost.engine.loadMore(row.definition.id) }),
        onOpen = { preview ->
            HomeEngineHost.engine.recordEngagement(row.definition.id)
            onPosterClick?.invoke(preview)
        },
    )
}
