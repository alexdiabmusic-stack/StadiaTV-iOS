package com.nuvio.app.features.recommendations

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Something that changes taste happened": a finished viewing, a rating, a Not Interested mark. Recommendation consumers watch the
 * counter and decide for themselves, through the refresh policy, whether this is worth recomputing for. It carries no data, so a
 * missed signal can never leave a stale copy of anything behind; the next recompute reads the real state.
 */
object RecommendationSignals {
    private val _tasteChanges = MutableStateFlow(0L)
    val tasteChanges: StateFlow<Long> = _tasteChanges.asStateFlow()

    fun onTasteChanged() { _tasteChanges.value = _tasteChanges.value + 1 }
}
