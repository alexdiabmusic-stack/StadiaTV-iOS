package com.nuvio.app.features.home

import com.nuvio.app.features.tmdb.CoreKeyValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Adapt row order to your taste": off by default, on this device. When on, and only while the viewer has not arranged the rows
 * themselves, the rows below Top 10, Recommended For You and Explore are ordered by how well they suit the profile. Arranging the
 * rows by hand always wins.
 */
internal object AdaptiveHomeSettings {
    private const val STORE = "home"
    private const val KEY = "adaptive_order"

    private val _enabled = MutableStateFlow(runCatching { CoreKeyValue.getString(STORE, KEY) == "on" }.getOrDefault(false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        runCatching { CoreKeyValue.putString(STORE, KEY, if (on) "on" else "off") }
    }
}

/** The order the viewer last saw, so a reorder can wait until they stop scrolling. */
internal class AdaptiveOrderMemory {
    var last: List<String> = emptyList()
}
