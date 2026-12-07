package com.nuvio.app.features.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The tabs the active profile's rules take out of the navigation: Live TV, Sports (with Following and News) and Search when
 * those features are off. Every tab bar (Compose and the native iOS bar) leaves them out, and a profile that lands on one is
 * sent Home. The screens behind them still check the rules themselves (live channels are judged before they play).
 */
internal object FamilyTabs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _hidden = MutableStateFlow<Set<AppScreenTab>>(emptySet())
    val hidden: StateFlow<Set<AppScreenTab>> = _hidden.asStateFlow()
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(FamilyRepository.state, ProfileRepository.state) { _, profiles ->
                compute(profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId)
            }.collect { hidden ->
                _hidden.value = hidden
                familyPublishHiddenTabs(hidden.map { it.name })
            }
        }
    }

    fun compute(profileIndex: Int): Set<AppScreenTab> = buildSet {
        if (!FamilyFeatures.allowed(Feature.LiveTv, profileIndex)) add(AppScreenTab.LiveTv)
        if (!FamilyFeatures.allowed(Feature.Sports, profileIndex)) {
            add(AppScreenTab.Sports); add(AppScreenTab.Following)
        }
        if (!FamilyFeatures.allowed(Feature.SportsNews, profileIndex)) add(AppScreenTab.News)
        if (!FamilyFeatures.allowed(Feature.TextSearch, profileIndex)) add(AppScreenTab.Search)
    }
}

/** [tabs] without the ones the active profile's rules hide; recomposes when they change. */
@Composable
internal fun familyFilteredTabs(tabs: List<AppScreenTab>): List<AppScreenTab> {
    val hidden by FamilyTabs.hidden.collectAsState()
    return if (hidden.isEmpty()) tabs else tabs.filterNot { it in hidden }
}
