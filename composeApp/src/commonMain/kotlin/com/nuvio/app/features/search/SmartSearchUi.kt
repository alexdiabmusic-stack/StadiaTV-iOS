package com.nuvio.app.features.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.discovery.SearchChip
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.search_chip_remove
import nuvio.composeapp.generated.resources.search_smart_not_found
import org.jetbrains.compose.resources.stringResource

/**
 * What the search box understood from a described query ("crime series from the last five years"), as chips the viewer can take
 * off: nothing is silently guessed. Removing one searches again without it. Names that could not be found are said so.
 */
@Composable
internal fun SmartSearchChips(
    chips: List<SearchChip>,
    notFound: List<String>,
    onRemove: (SearchChip) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (chips.isEmpty()) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chips, key = { it.id }) { chip -> RemovableChip(chip, onRemove) }
        }
        if (notFound.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.search_smart_not_found, notFound.joinToString(", ")),
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun RemovableChip(chip: SearchChip, onRemove: (SearchChip) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val tint = MaterialTheme.colorScheme.onSurface
    val remove = stringResource(Res.string.search_chip_remove, chip.label)
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(tint.copy(alpha = 0.14f))
            .border(BorderStroke(1.dp, tint.copy(alpha = 0.28f)), shape)
            .semantics { contentDescription = remove }
            .clickable(role = Role.Button) { onRemove(chip) }
            .padding(start = 12.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = chip.label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Icon(imageVector = Icons.Rounded.Close, contentDescription = null, tint = tint.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
    }
}
