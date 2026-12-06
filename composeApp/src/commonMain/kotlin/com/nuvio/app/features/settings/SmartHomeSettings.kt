package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.home.HomeEngineHost
import com.nuvio.app.features.homeengine.RecommendationFeedbackStore
import com.nuvio.app.features.profiles.ProfileRepository

/**
 * Settings > Homescreen > Smart Home (spec 19-20): the engine switch, the profile's personalization choices, hidden rows and
 * titles with "show again", Reset Recommendations, and in debug builds the engine's diagnostics. Everything is per profile.
 */
@Composable
internal fun SmartHomeSettingsSection(isTablet: Boolean) {
    val enabled by HomeEngineHost.enabled.collectAsStateWithLifecycle()
    val state by HomeEngineHost.engine.state.collectAsStateWithLifecycle()
    val profileId = ProfileRepository.activeProfileId
    LaunchedEffect(profileId) { HomeEngineHost.engine.prime(profileId) }
    val settings = state.settings
    var showHidden by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }

    SettingsSection(title = "Smart Home", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = "Smart Home",
                description = "Builds Home for this profile from what it watches, the time of year and the time of day: about two dozen rows, each one filled only when there are enough good titles for it. Off brings back the previous Home.",
                checked = enabled,
                isTablet = isTablet,
                onCheckedChange = HomeEngineHost::setEnabled,
            )
            if (enabled) {
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Personalize Home",
                    description = "Choose and order rows by this profile's taste. Off shows the same well-reviewed, seasonal rows to everyone.",
                    checked = settings.personalize,
                    isTablet = isTablet,
                    onCheckedChange = { HomeEngineHost.engine.updateSettings(settings.copy(personalize = it)) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Use Viewing History",
                    description = "Let what this profile has watched shape Home. Off still uses ratings, favourites and your feedback.",
                    checked = settings.useHistory,
                    enabled = settings.personalize,
                    isTablet = isTablet,
                    onCheckedChange = { HomeEngineHost.engine.updateSettings(settings.copy(useHistory = it)) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Use Ratings and Favourites",
                    description = "Let titles you rated, loved or disliked count for more (or steer Home away).",
                    checked = settings.useRatings,
                    enabled = settings.personalize,
                    isTablet = isTablet,
                    onCheckedChange = { HomeEngineHost.engine.updateSettings(settings.copy(useRatings = it)) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Seasonal Recommendations",
                    description = "Rows for the time of year, such as Christmas episodes in December or horror in October.",
                    checked = settings.seasonal,
                    isTablet = isTablet,
                    onCheckedChange = { HomeEngineHost.engine.updateSettings(settings.copy(seasonal = it)) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = "Show Upcoming Content",
                    description = "Rows of titles that are not out yet, each with its release date. Off keeps Home to what you can watch now.",
                    checked = settings.showUpcoming,
                    isTablet = isTablet,
                    onCheckedChange = { HomeEngineHost.engine.updateSettings(settings.copy(showUpcoming = it)) },
                )
                if (state.canUndo && state.lastAction != null) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = "Undo",
                        description = state.lastAction,
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        isTablet = isTablet,
                        onClick = { HomeEngineHost.engine.undo()?.let { NuvioToastController.show("Undid: $it") } },
                    )
                }
                SettingsGroupDivider(isTablet = isTablet)
                val hiddenRows = remember(state) { HomeEngineHost.engine.hiddenRows() }
                val hiddenTitles = remember(state) { HomeEngineHost.engine.hiddenTitles() }
                SettingsNavigationRow(
                    title = "Hidden Rows and Titles",
                    description = when {
                        hiddenRows.isEmpty() && hiddenTitles.isEmpty() -> "Nothing hidden"
                        else -> listOfNotNull(
                            hiddenRows.size.takeIf { it > 0 }?.let { n -> if (n == 1) "1 row" else "$n rows" },
                            hiddenTitles.size.takeIf { it > 0 }?.let { n -> if (n == 1) "1 title" else "$n titles" },
                        ).joinToString(", ")
                    },
                    icon = Icons.Rounded.VisibilityOff,
                    isTablet = isTablet,
                    onClick = { showHidden = !showHidden },
                )
                if (showHidden) {
                    hiddenRows.forEach { r ->
                        HiddenEntry(r.title.ifBlank { r.definitionId }, "Row", isTablet) { HomeEngineHost.engine.unhideRow(r.definitionId) }
                    }
                    hiddenTitles.forEach { t ->
                        HiddenEntry(t.name.ifBlank { t.key }, if (t.kind.name == "NotInterested") "Not interested" else "Hidden from Home", isTablet) {
                            HomeEngineHost.engine.unhideTitle(t.key)
                        }
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = "Reset Recommendations",
                    description = "Clear this profile's Home feedback. Your watch history, ratings, favourites and watchlist stay.",
                    icon = Icons.Rounded.RestartAlt,
                    isTablet = isTablet,
                    onClick = { resetting = true },
                )
                if (com.nuvio.app.isDebugBuild) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = "Home Engine Diagnostics",
                        description = state.diagnostics?.let { "${it.shownRows} rows · built in ${it.totalMs} ms · ${it.scheduler.network} requests" } ?: "No build yet",
                        icon = Icons.Rounded.BugReport,
                        isTablet = isTablet,
                        onClick = { showDiagnostics = !showDiagnostics },
                    )
                    if (showDiagnostics) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { HomeEngineHost.engine.refresh() }) { Text("Rebuild now") }
                            Text(
                                state.diagnostics?.report() ?: "The engine has not built a page for this profile yet.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                color = MaterialTheme.nuvio.colors.textMuted,
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text("Reset Recommendations?") },
            text = {
                Text(
                    "Choose what to clear for this profile. Watch history, ratings, favourites and the watchlist are never touched. " +
                        "\"Everything\" also forgets which rows you have already seen, so Home starts fresh.",
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { resetting = false; reset(RecommendationFeedbackStore.ResetScope.Feedback, "Feedback cleared") }) { Text("Feedback Only") }
                    TextButton(onClick = { resetting = false; reset(RecommendationFeedbackStore.ResetScope.HiddenRowsAndTitles, "Hidden rows and titles restored") }) { Text("Hidden Rows and Titles") }
                    TextButton(onClick = { resetting = false; reset(RecommendationFeedbackStore.ResetScope.Everything, "Recommendations reset") }) { Text("Everything") }
                    TextButton(onClick = { resetting = false }) { Text("Cancel") }
                }
            },
        )
    }
}

private fun reset(scope: RecommendationFeedbackStore.ResetScope, message: String) {
    HomeEngineHost.engine.reset(scope)
    NuvioToastController.show(message)
}

@Composable
private fun HiddenEntry(name: String, kind: String, isTablet: Boolean, onShowAgain: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(kind, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted)
        }
        TextButton(onClick = onShowAgain) { Text("Show Again") }
    }
}
