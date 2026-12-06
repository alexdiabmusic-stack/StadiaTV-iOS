package com.nuvio.app.features.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.home.HomeCatalogSettingsItem
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeHeroStyle
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_icon_original
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Check
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.action_reset
import nuvio.composeapp.generated.resources.layout_hide_unreleased
import nuvio.composeapp.generated.resources.layout_hide_unreleased_sub
import nuvio.composeapp.generated.resources.layout_catalog_type
import nuvio.composeapp.generated.resources.layout_catalog_type_sub
import nuvio.composeapp.generated.resources.settings_homescreen_empty_message
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style_card
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style_card_description
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style_description
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style_full_bleed
import nuvio.composeapp.generated.resources.settings_homescreen_hero_style_full_bleed_description
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_delay
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_unmuted
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_unmuted_description
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_delay_description
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_delay_instant
import nuvio.composeapp.generated.resources.settings_hero_trailer_start_delay_value
import nuvio.composeapp.generated.resources.settings_homescreen_hero_trailer_playback
import nuvio.composeapp.generated.resources.settings_homescreen_hero_trailer_playback_description
import nuvio.composeapp.generated.resources.settings_homescreen_catalogs_source
import nuvio.composeapp.generated.resources.settings_homescreen_empty_title
import nuvio.composeapp.generated.resources.settings_homescreen_keep_home_focused
import nuvio.composeapp.generated.resources.settings_homescreen_limit_reached
import nuvio.composeapp.generated.resources.settings_homescreen_load_failed_title
import nuvio.composeapp.generated.resources.settings_homescreen_no_sources_selected
import nuvio.composeapp.generated.resources.settings_homescreen_pin_to_move_toast
import nuvio.composeapp.generated.resources.settings_homescreen_section_catalogs
import nuvio.composeapp.generated.resources.settings_homescreen_section_catalogs_collections
import nuvio.composeapp.generated.resources.settings_homescreen_section_collections
import nuvio.composeapp.generated.resources.settings_homescreen_section_hero
import nuvio.composeapp.generated.resources.settings_homescreen_section_hero_sources
import nuvio.composeapp.generated.resources.settings_homescreen_selected_count
import nuvio.composeapp.generated.resources.settings_homescreen_show_hero
import nuvio.composeapp.generated.resources.settings_homescreen_show_hero_description
import nuvio.composeapp.generated.resources.settings_homescreen_summary
import nuvio.composeapp.generated.resources.settings_homescreen_summary_hint
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal fun LazyListScope.homescreenSettingsContent(
    isTablet: Boolean,
    heroEnabled: Boolean,
    heroTrailerPlaybackEnabled: Boolean,
    heroTrailerStartDelaySeconds: Int,
    heroTrailerStartUnmuted: Boolean,
    showCatalogType: Boolean,
    hideUnreleasedContent: Boolean,
    items: List<HomeCatalogSettingsItem>,
    isCatalogLoading: Boolean,
    catalogErrorMessage: String?,
) {
    val selectedHeroSourceCount = items.count { it.heroSourceEnabled }
    val enabledCatalogCount = items.count { it.enabled }
    val showHeroTrailerPlaybackSetting = AppFeaturePolicy.heroTrailerPlaybackSupported &&
        AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP
    item {
        HomescreenSummaryCard(
            isTablet = isTablet,
            enabledCatalogCount = enabledCatalogCount,
            totalCatalogCount = items.size,
            selectedHeroSourceCount = selectedHeroSourceCount,
        )
    }
    item { HomeStyleSection(isTablet = isTablet) }
    item {
        SettingsSection(
            title = stringResource(Res.string.settings_homescreen_section_hero),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_homescreen_show_hero),
                    description = stringResource(Res.string.settings_homescreen_show_hero_description),
                    checked = heroEnabled,
                    isTablet = isTablet,
                    onCheckedChange = HomeCatalogSettingsRepository::setHeroEnabled,
                )
                if (heroEnabled && showHeroTrailerPlaybackSetting) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_homescreen_hero_trailer_playback),
                        description = stringResource(Res.string.settings_homescreen_hero_trailer_playback_description),
                        checked = heroTrailerPlaybackEnabled,
                        isTablet = isTablet,
                        onCheckedChange = HomeCatalogSettingsRepository::setHeroTrailerPlaybackEnabled,
                    )
                    if (heroTrailerPlaybackEnabled) {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSwitchRow(
                            title = stringResource(Res.string.settings_hero_trailer_start_unmuted),
                            description = stringResource(Res.string.settings_hero_trailer_start_unmuted_description),
                            checked = heroTrailerStartUnmuted,
                            isTablet = isTablet,
                            onCheckedChange = HomeCatalogSettingsRepository::setHeroTrailerStartUnmuted,
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSliderRow(
                            title = stringResource(Res.string.settings_hero_trailer_start_delay),
                            description = stringResource(Res.string.settings_hero_trailer_start_delay_description),
                            value = heroTrailerStartDelaySeconds,
                            formatValue = { seconds ->
                                if (seconds <= 0) {
                                    stringResource(Res.string.settings_hero_trailer_start_delay_instant)
                                } else {
                                    stringResource(Res.string.settings_hero_trailer_start_delay_value, seconds)
                                }
                            },
                            valueRange = HomeCatalogSettingsRepository.MIN_HERO_TRAILER_START_DELAY_SECONDS..
                                HomeCatalogSettingsRepository.MAX_HERO_TRAILER_START_DELAY_SECONDS,
                            step = 1,
                            isTablet = isTablet,
                            onValueChange = HomeCatalogSettingsRepository::setHeroTrailerStartDelaySeconds,
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.layout_catalog_type),
                    description = stringResource(Res.string.layout_catalog_type_sub),
                    checked = showCatalogType,
                    isTablet = isTablet,
                    onCheckedChange = HomeCatalogSettingsRepository::setShowCatalogType,
                )
                SettingsGroupDivider(isTablet = isTablet)
                val homeSettings by HomeCatalogSettingsRepository.uiState.collectAsStateWithLifecycle()
                SettingsSwitchRow(
                    title = "Show addon catalogs on Home",
                    description = "Home is built from BannerTV's own lists. Turn this on to also show the catalogs your addons provide, such as Trakt lists, under them.",
                    checked = homeSettings.showAddonCatalogs,
                    isTablet = isTablet,
                    onCheckedChange = HomeCatalogSettingsRepository::setShowAddonCatalogs,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Show details on the Home carousel",
                    description = "Adds the type, year, runtime, ratings and synopsis under each featured title. Off keeps the carousel to the artwork, genres and buttons.",
                    checked = homeSettings.showHeroMetadata,
                    isTablet = isTablet,
                    onCheckedChange = HomeCatalogSettingsRepository::setShowHeroMetadata,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.layout_hide_unreleased),
                    description = stringResource(Res.string.layout_hide_unreleased_sub),
                    checked = hideUnreleasedContent,
                    isTablet = isTablet,
                    onCheckedChange = HomeCatalogSettingsRepository::setHideUnreleasedContent,
                )
                SettingsGroupDivider(isTablet = isTablet)
                val hideWatchedRows by com.nuvio.app.features.watched.HomeWatchedFilter.hideWatched.collectAsStateWithLifecycle()
                SettingsSwitchRow(
                    title = "Hide watched titles in rows",
                    description = "Leave films you have watched (and series you have finished) out of Home's discovery rows and Recommended For You. Top 10, collections and your lists still show them, marked with a check.",
                    checked = hideWatchedRows,
                    isTablet = isTablet,
                    onCheckedChange = com.nuvio.app.features.watched.HomeWatchedFilter::setHideWatched,
                )
                SettingsGroupDivider(isTablet = isTablet)
                val adaptiveOrder by com.nuvio.app.features.home.AdaptiveHomeSettings.enabled.collectAsStateWithLifecycle()
                SettingsSwitchRow(
                    title = "Adapt row order to your taste",
                    description = "Orders the rows under Top 10, Recommended For You and Explore by how well they suit what you watch. If you arrange the rows yourself, your order always wins.",
                    checked = adaptiveOrder,
                    isTablet = isTablet,
                    onCheckedChange = com.nuvio.app.features.home.AdaptiveHomeSettings::setEnabled,
                )
            }
        }
    }
    item {
        SmartHomeSettingsSection(isTablet = isTablet)
    }
    item {
        val catalogOnlyItems = items.filter { !it.isCollection }
        if (heroEnabled && catalogOnlyItems.isNotEmpty()) {
            val settingsUiState by remember {
                HomeCatalogSettingsRepository.uiState
            }.collectAsStateWithLifecycle()
            var heroSourcesExpanded by remember { mutableStateOf(false) }
            SettingsSection(
                title = stringResource(Res.string.settings_homescreen_section_hero_sources),
                isTablet = isTablet,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroStyleOptions(
                        isTablet = isTablet,
                        selectedStyle = settingsUiState.heroStyle,
                    )
                    HeroSourcesDropdown(
                        isTablet = isTablet,
                        items = catalogOnlyItems,
                        selectedHeroSourceCount = selectedHeroSourceCount,
                        expanded = heroSourcesExpanded,
                        onExpandedChange = { heroSourcesExpanded = it },
                    )
                }
            }
        }
    }
    item { HomeRowOrderSection(isTablet = isTablet) }
    item {
        if (isCatalogLoading && items.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                NuvioLoadingIndicator(
                    modifier = Modifier.size(28.dp),
                )
            }
        } else if (catalogErrorMessage != null && items.isEmpty()) {
            HomeEmptyStateCard(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.settings_homescreen_load_failed_title),
                message = catalogErrorMessage,
                actionLabel = stringResource(Res.string.action_retry),
                onActionClick = AddonRepository::refreshAll,
            )
        } else if (items.isEmpty()) {
            HomeEmptyStateCard(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.settings_homescreen_empty_title),
                message = stringResource(Res.string.settings_homescreen_empty_message),
            )
        } else {
            val catalogCount = items.count { !it.isCollection }
            val collectionCount = items.count { it.isCollection }
            val sectionTitle = when {
                collectionCount > 0 && catalogCount > 0 -> stringResource(Res.string.settings_homescreen_section_catalogs_collections)
                collectionCount > 0 -> stringResource(Res.string.settings_homescreen_section_collections)
                else -> stringResource(Res.string.settings_homescreen_section_catalogs)
            }
            SettingsSection(
                title = sectionTitle,
                isTablet = isTablet,
                actions = {
                    NuvioActionLabel(
                        text = stringResource(Res.string.action_reset),
                        onClick = HomeCatalogSettingsRepository::resetToDefaults,
                    )
                },
            ) {
                val hapticFeedback = LocalHapticFeedback.current
                val pinToMoveToast = stringResource(Res.string.settings_homescreen_pin_to_move_toast)

                HomescreenCatalogList(
                    isTablet = isTablet,
                    items = items,
                    onPinnedDragAttempt = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        NuvioToastController.show(pinToMoveToast)
                    },
                )
            }
        }
    }
}

@Composable
private fun HeroStyleOptions(
    isTablet: Boolean,
    selectedStyle: HomeHeroStyle,
) {
    SettingsGroup(isTablet = isTablet) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(Res.string.settings_homescreen_hero_style),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(Res.string.settings_homescreen_hero_style_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroStyleOption(
                    modifier = Modifier.weight(1f),
                    style = HomeHeroStyle.FULL_BLEED,
                    selectedStyle = selectedStyle,
                    title = stringResource(Res.string.settings_homescreen_hero_style_full_bleed),
                    description = stringResource(
                        Res.string.settings_homescreen_hero_style_full_bleed_description,
                    ),
                )
                HeroStyleOption(
                    modifier = Modifier.weight(1f),
                    style = HomeHeroStyle.CARD,
                    selectedStyle = selectedStyle,
                    title = stringResource(Res.string.settings_homescreen_hero_style_card),
                    description = stringResource(
                        Res.string.settings_homescreen_hero_style_card_description,
                    ),
                )
            }
        }
    }
}

@Composable
private fun HeroStyleOption(
    modifier: Modifier,
    style: HomeHeroStyle,
    selectedStyle: HomeHeroStyle,
    title: String,
    description: String,
) {
    val selected = selectedStyle == style
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }

    Surface(
        modifier = modifier
            .heightIn(min = if (selected) 92.dp else 88.dp)
            .clickable { HomeCatalogSettingsRepository.setHeroStyle(style) },
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroSourcesDropdown(
    isTablet: Boolean,
    items: List<HomeCatalogSettingsItem>,
    selectedHeroSourceCount: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    val noSourcesSelected = stringResource(Res.string.settings_homescreen_no_sources_selected)
    SettingsGroup(isTablet = isTablet) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .clickable { onExpandedChange(!expanded) },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.settings_homescreen_catalogs_source),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(
                        Res.string.settings_homescreen_selected_count,
                        selectedHeroSourceCount,
                        HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = items.filter { it.heroSourceEnabled }
                        .joinToString(separator = ", ") { it.displayTitle }
                        .ifBlank { noSourcesSelected },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column {
                SettingsGroupDivider(isTablet = isTablet)
                items.forEachIndexed { index, item ->
                    if (index > 0) {
                        SettingsGroupDivider(isTablet = isTablet)
                    }
                    SettingsSwitchRow(
                        title = item.displayTitle,
                        description = if (!item.heroSourceEnabled &&
                            selectedHeroSourceCount >= HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT
                        ) {
                            stringResource(
                                Res.string.settings_homescreen_limit_reached,
                                item.addonName,
                                HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT,
                            )
                        } else {
                            item.addonName
                        },
                        checked = item.heroSourceEnabled,
                        enabled = item.heroSourceEnabled ||
                            selectedHeroSourceCount < HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT,
                        isTablet = isTablet,
                        onCheckedChange = { HomeCatalogSettingsRepository.setHeroSourceEnabled(item.key, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomescreenSummaryCard(
    isTablet: Boolean,
    enabledCatalogCount: Int,
    totalCatalogCount: Int,
    selectedHeroSourceCount: Int,
) {
    SettingsGroup(isTablet = isTablet) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_homescreen_keep_home_focused),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    Res.string.settings_homescreen_summary,
                    enabledCatalogCount,
                    totalCatalogCount,
                    selectedHeroSourceCount,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.settings_homescreen_summary_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomescreenCatalogList(
    isTablet: Boolean,
    items: List<HomeCatalogSettingsItem>,
    onPinnedDragAttempt: () -> Unit,
) {
    var expandedKey by remember { mutableStateOf<String?>(null) }
    val hapticFeedback = LocalHapticFeedback.current
    val lazyListState = rememberLazyListState()
    val reorderableLazyListState = rememberReorderableLazyListState(
        lazyListState = lazyListState,
    ) { from, to ->
        val fromItem = items.getOrNull(from.index)
        val toItem = items.getOrNull(to.index)
        if (fromItem?.isPinnedToTop == true || toItem?.isPinnedToTop == true) {
            return@rememberReorderableLazyListState
        }
        HomeCatalogSettingsRepository.moveByIndex(from.index, to.index)
        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    SettingsGroup(isTablet = isTablet) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = if (isTablet) 900.dp else 680.dp),
            state = lazyListState,
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                ReorderableItem(
                    reorderableLazyListState,
                    key = item.key,
                    enabled = !item.isPinnedToTop,
                ) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 4.dp else 0.dp)

                    Surface(shadowElevation = elevation) {
                        Column {
                            if (index > 0) {
                                SettingsGroupDivider(isTablet = isTablet)
                            }
                            HomescreenCatalogRow(
                                item = item,
                                isTablet = isTablet,
                                expanded = expandedKey == item.key,
                                onExpandedChange = { shouldExpand ->
                                    expandedKey = if (shouldExpand) item.key else null
                                },
                                onTitleChange = { HomeCatalogSettingsRepository.setCustomTitle(item.key, it) },
                                onEnabledChange = { HomeCatalogSettingsRepository.setEnabled(item.key, it) },
                                dragHandleScope = this@ReorderableItem,
                                onPinnedDragAttempt = onPinnedDragAttempt,
                            )
                        }
                    }
                }
            }
        }
    }
}


/**
 * Home style: BannerTV's own look, or Home drawn the way one of the streaming services draws its app (the same look as that
 * service's page in BannerTV, title pages included). Per profile.
 */
@Composable
private fun HomeStyleSection(isTablet: Boolean) {
    val profiles by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = profiles.activeProfile?.profileIndex ?: com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
    val styles by com.nuvio.app.features.providerhub.HomeStyleSettings.styles.collectAsStateWithLifecycle()
    val selected = remember(profileId, styles) { com.nuvio.app.features.providerhub.HomeStyleSettings.styleKey(profileId) }
    SettingsSection(title = "Style", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            HomeStyleRow(
                icon = Res.drawable.app_icon_original,
                label = "BannerTV",
                selected = selected == null,
                isTablet = isTablet,
                onClick = { com.nuvio.app.features.providerhub.HomeStyleSettings.setStyle(profileId, null) },
            )
            com.nuvio.app.features.providerhub.StreamingProviders.all.forEach { provider ->
                SettingsGroupDivider(isTablet = isTablet)
                HomeStyleRow(
                    icon = com.nuvio.app.features.providerhub.providerIcon(provider.id),
                    label = provider.name,
                    selected = selected == provider.id.key,
                    isTablet = isTablet,
                    onClick = { com.nuvio.app.features.providerhub.HomeStyleSettings.setStyle(profileId, provider.id.key) },
                )
            }
        }
    }
}

@Composable
private fun HomeStyleRow(
    icon: org.jetbrains.compose.resources.DrawableResource,
    label: String,
    selected: Boolean,
    isTablet: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (isTablet) 12.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.foundation.Image(
            painter = org.jetbrains.compose.resources.painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(34.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Default.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
