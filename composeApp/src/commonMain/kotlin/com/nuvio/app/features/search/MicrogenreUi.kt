package com.nuvio.app.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.discovery.Microgenre
import com.nuvio.app.features.discovery.MicrogenreCatalog
import com.nuvio.app.features.discovery.MicrogenreRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridRow
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import com.nuvio.app.features.home.components.posterGridColumnCountForWidth
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.microgenre_nothing
import org.jetbrains.compose.resources.stringResource

private val CARD_COLORS = listOf(Color(0xFF3E7BFA), Color(0xFF8E4EC6), Color(0xFFE5484D), Color(0xFFE38A1C), Color(0xFF2EA66B), Color(0xFF0E8FA6))

/** A category as a card: its name and what it is, on a colour of its own. */
@Composable
internal fun MicrogenreCard(def: Microgenre, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = CARD_COLORS[(def.id.hashCode().let { if (it < 0) -it else it }) % CARD_COLORS.size]
    Box(
        modifier = modifier
            .width(220.dp)
            .height(96.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f))))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
    ) {
        Column(Modifier.align(Alignment.CenterStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(def.title, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(def.description, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The titles of one category as a poster grid. */
@Composable
internal fun MicrogenrePageContent(
    id: String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    val def = MicrogenreCatalog.find(id)
    val items by produceState<List<MetaPreview>?>(null, id) { value = def?.let { MicrogenreRepository.items(it) }.orEmpty() }
    val visibleItems = items?.let { com.nuvio.app.features.family.FamilyBrowse.visible(it) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = posterGridColumnCountForWidth(maxWidth)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(NuvioTokens.Space.s16)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            def?.let { item(key = "about") { Text(it.description, color = tokens.colors.textMuted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp)) } }
            // Filtered as one list, so hidden titles never leave gaps in a grid row.
            val list = visibleItems
            when {
                list == null -> items(2) { PosterGridSkeletonRow(columns = columns, modifier = Modifier.padding(horizontal = 16.dp)) }
                list.isEmpty() -> item(key = "empty") {
                    Text(stringResource(Res.string.microgenre_nothing), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted, modifier = Modifier.padding(horizontal = 16.dp))
                }
                else -> items(count = (list.size + columns - 1) / columns, key = { "row-$it" }) { rowIndex ->
                    val first = rowIndex * columns
                    PosterGridRow(
                        items = list.subList(first, minOf(first + columns, list.size)),
                        columns = columns,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onPosterClick = onPosterClick,
                        onPosterLongClick = onPosterLongClick,
                    )
                }
            }
        }
    }
}
