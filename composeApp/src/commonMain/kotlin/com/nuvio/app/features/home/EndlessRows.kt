package com.nuvio.app.features.home

import androidx.compose.runtime.mutableStateMapOf
import com.nuvio.app.features.personalization.EndlessRowPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The extra titles Home's TMDB rows have loaded as they were scrolled (or refilled after watched titles were hidden), so a
 * row never simply ends. [HomeTrendingRepository.loadMore] does the paging; this remembers what it returned for each row.
 */
internal class EndlessRows(
    private val scope: CoroutineScope,
    /** Fetches the next batch for a row. The app's TMDB paging by default; a test supplies its own. */
    private val loader: suspend (key: String, base: List<MetaPreview>, shown: Set<String>) -> List<MetaPreview> =
        { key, base, shown -> HomeTrendingRepository.loadMore(key, base, shown) },
) {
    private val extra = mutableStateMapOf<String, List<MetaPreview>>()
    private val exhausted = HashSet<String>()
    private val loading = HashSet<String>()

    fun isExhausted(key: String) = key in exhausted

    /** The row's own titles followed by everything loaded for it so far. */
    fun items(key: String, base: List<MetaPreview>): List<MetaPreview> {
        val more = extra[key]
        return if (more.isNullOrEmpty()) base else (base + more).distinctBy { it.id }
    }

    /**
     * Loads one more batch for the row; false when there was nothing more (the row is finished) or one is already loading. Every
     * page passes the same eligibility test as the first one ([EndlessRowPolicy]): a title already on Home, one the profile hid with
     * "Not interested" ([excluded]) or one [eligible] rejects (watched, with hiding on) never joins the row.
     */
    suspend fun loadOnce(
        key: String,
        base: List<MetaPreview>,
        shownIds: Set<String>,
        excluded: Set<String> = emptySet(),
        eligible: (MetaPreview) -> Boolean = { true },
    ): Boolean {
        if (key in exhausted || !loading.add(key)) return false
        try {
            val all = items(key, base)
            val more = runCatching { loader(key, all, shownIds) }.getOrDefault(emptyList())
            // Nothing came back at all: the source has no more, and the row is over. Titles that came back but were not eligible
            // only mean this page had nothing for this viewer; the next page may.
            if (more.isEmpty()) { exhausted += key; return false }
            val fresh = EndlessRowPolicy.nextPage(
                candidates = more,
                key = { it.id },
                shown = shownIds + all.map { it.id },
                excluded = excluded,
                eligible = eligible,
                pageSize = PAGE_SIZE,
            )
            if (fresh.isNotEmpty()) extra[key] = (extra[key].orEmpty() + fresh).distinctBy { it.id }
            return fresh.isNotEmpty()
        } finally {
            loading -= key
        }
    }

    /** Fire-and-forget [loadOnce], for a row that has been scrolled to its end. */
    fun more(
        key: String,
        base: List<MetaPreview>,
        shownIds: Set<String>,
        excluded: Set<String> = emptySet(),
        eligible: (MetaPreview) -> Boolean = { true },
    ) {
        scope.launch { loadOnce(key, base, shownIds, excluded, eligible) }
    }

    private companion object {
        const val PAGE_SIZE = 16
    }
}
