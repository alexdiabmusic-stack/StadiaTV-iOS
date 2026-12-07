package com.nuvio.app.features.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.features.explore.ExploreCollection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Browse filtering: what a restricted profile sees in Home rows, search, hubs, collections and details rails. A title is shown
 * only once [ParentalPolicyEngine] has allowed it on the Browse surface; until its certificate is known it stays hidden, so a
 * slow lookup never flashes something unsuitable. Profiles with no rules take the fast path and see every list unchanged.
 *
 * Decisions are cached per profile and stamped with the rules they were made under, so a policy edit, approval or household
 * block takes effect on the next sync without a restart. Certificates themselves are cached by [TitleRatings] (a week, on disk).
 */
internal object FamilyBrowse {
    private data class Verdict(val stamp: Int, val visible: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lookups = Semaphore(4)
    private val lock = Mutex()
    private val inFlight = mutableSetOf<String>()

    private val _verdicts = MutableStateFlow<Map<String, Verdict>>(emptyMap())
    private val verdicts: StateFlow<Map<String, Verdict>> = _verdicts.asStateFlow()

    /** [hub] is the streaming hub a list is shown in: a hub can be set to show only titles a parent approved. */
    private fun key(profileIndex: Int, item: MetaPreview, hub: String? = null) = "$profileIndex|${hub.orEmpty()}|${item.stableKey()}"

    /** Changes whenever anything that could change a browse decision for [profileIndex] changes. */
    private fun stamp(profileIndex: Int): Int {
        val s = FamilyRepository.state.value.snapshot
        return listOf(s.policies[profileIndex], s.household, s.device, s.approvals).hashCode()
    }

    /** True / false once decided under the current rules; null while the title is still being looked up. */
    private fun verdict(profileIndex: Int, item: MetaPreview, map: Map<String, Verdict>, stamp: Int, hub: String? = null): Boolean? =
        map[key(profileIndex, item, hub)]?.takeIf { it.stamp == stamp }?.visible

    /** Looks up every title in [items] that has no current decision (four at a time). */
    fun request(profileIndex: Int, items: List<MetaPreview>, hub: String? = null) {
        val stamp = stamp(profileIndex)
        val map = _verdicts.value
        items.forEach { item ->
            if (verdict(profileIndex, item, map, stamp, hub) != null) return@forEach
            val k = key(profileIndex, item, hub)
            scope.launch {
                if (!lock.withLock { inFlight.add("$stamp|$k") }) return@launch
                try {
                    val visible = lookups.withPermit { decide(profileIndex, item, hub) }
                    _verdicts.update { it + (k to Verdict(stamp, visible)) }
                } finally {
                    lock.withLock { inFlight.remove("$stamp|$k") }
                }
            }
        }
    }

    /** The engine's Browse decision for one title. Anything unexpected hides the title (fails closed). */
    suspend fun decide(profileIndex: Int, item: MetaPreview, hub: String? = null): Boolean = runCatching {
        val policy = FamilyRepository.policyFor(profileIndex)
        val type = when (item.type.lowercase()) {
            "series", "tv", "show" -> "series"
            "movie", "film" -> "movie"
            else -> null
        }
        val info = if (type != null && item.id.isNotBlank()) TitleRatings.lookup(item.id, type) else null
        val facts = TitleRatings.facts(info, region = policy.ratingRegion, viaHub = hub, fallbackKey = item.stableKey())
        ParentalPolicyEngine.evaluateContentAccess(facts, FamilyRepository.context(profileIndex, Surface.Browse)).allowed
    }.getOrDefault(false)

    /** The active profile when it has rules, else null (the fast path). */
    @Composable
    fun rememberRestrictedProfile(): Int? {
        val family by FamilyRepository.state.collectAsState()
        val profiles by ProfileRepository.state.collectAsState()
        val index = profiles.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
        return remember(family, index) { if (FamilyRepository.isUnrestricted(index)) null else index }
    }

    /** [items] without the titles the active profile can't see. Unchanged for profiles with no rules. */
    @Composable
    fun visible(items: List<MetaPreview>, hub: String? = null): List<MetaPreview> = visibleBy(items, hub = hub) { it }

    /**
     * The same filter for lists of anything that names a title (Continue Watching rows, library entries): [preview] says which
     * title an item belongs to (for an episode, its series), and the item is kept only when that title is allowed.
     */
    @Composable
    fun <T> visibleBy(items: List<T>, previewKey: Any? = null, hub: String? = null, preview: (T) -> MetaPreview): List<T> {
        val profile = rememberRestrictedProfile() ?: return items
        val map by verdicts.collectAsState()
        val previews = remember(items, previewKey) { items.map(preview) }
        val stamp = stamp(profile)
        LaunchedEffect(previews, profile, stamp, hub) { request(profile, previews, hub) }
        return remember(items, previews, map, profile, stamp, hub) {
            items.filterIndexed { i, _ -> verdict(profile, previews[i], map, stamp, hub) == true }
        }
    }

    /** True only once every title in [items] has been judged and hidden; false while any is still being looked up. */
    @Composable
    fun allHidden(items: List<MetaPreview>, hub: String? = null): Boolean {
        val profile = rememberRestrictedProfile() ?: return false
        val map by verdicts.collectAsState()
        val stamp = stamp(profile)
        LaunchedEffect(items, profile, stamp, hub) { request(profile, items, hub) }
        return remember(items, map, profile, stamp, hub) { items.isNotEmpty() && items.all { verdict(profile, it, map, stamp, hub) == false } }
    }

    /**
     * A collection card has no certificate of its own; what a child sees is its artwork and name, so it is judged by the
     * title it takes them from (its art title, else its logo title, else the first title in its story order). A
     * collection that names none can't be judged and stays hidden. The collection page itself filters every title.
     */
    fun collectionPreview(collection: ExploreCollection, resolved: Map<String, MetaPreview?> = artTitles.value): MetaPreview {
        val ref = collection.art ?: collection.logo ?: collection.storyOrder?.firstOrNull()
        if (ref != null) return MetaPreview(id = "tmdb:${ref.tmdbId}", type = if (ref.tv) "series" else "movie", name = collection.title)
        // No art title named in the catalog: judged by the title its artwork is taken from, once that is known.
        return resolved[collection.id] ?: MetaPreview(id = "", type = "collection", name = collection.title)
    }

    /** Art titles found for collections that don't name one (null when none could be found: the card stays hidden). */
    private val artTitles = MutableStateFlow<Map<String, MetaPreview?>>(emptyMap())

    private fun resolveArtTitles(items: List<ExploreCollection>) {
        val known = artTitles.value
        items.filter { (it.art ?: it.logo ?: it.storyOrder?.firstOrNull()) == null && it.id !in known }.forEach { c ->
            scope.launch {
                if (!lock.withLock { inFlight.add("art|${c.id}") }) return@launch
                try {
                    val title = lookups.withPermit { runCatching { com.nuvio.app.features.explore.ExploreResolver.artTitle(c) }.getOrNull() }
                    artTitles.update { it + (c.id to title) }
                } finally {
                    lock.withLock { inFlight.remove("art|${c.id}") }
                }
            }
        }
    }

    /** [items] without the collections whose artwork title the active profile can't see. */
    @Composable
    fun visibleCollections(items: List<ExploreCollection>): List<ExploreCollection> {
        if (rememberRestrictedProfile() == null) return items
        val resolved by artTitles.collectAsState()
        LaunchedEffect(items) { resolveArtTitles(items) }
        return visibleBy(items, previewKey = resolved) { collectionPreview(it, resolved) }
    }

    /** True when one collection card must not be drawn (a backstop for grids that don't filter their list). */
    @Composable
    fun hidesCollection(collection: ExploreCollection): Boolean {
        if (rememberRestrictedProfile() == null) return false
        val resolved by artTitles.collectAsState()
        LaunchedEffect(collection.id) { resolveArtTitles(listOf(collection)) }
        return hides(remember(collection.id, resolved[collection.id]) { collectionPreview(collection, resolved) })
    }

    /** True when one card must not be drawn for the active profile (a backstop for rows that don't filter their list). */
    @Composable
    fun hides(item: MetaPreview, hub: String? = null): Boolean {
        val profile = rememberRestrictedProfile() ?: return false
        val map by verdicts.collectAsState()
        val stamp = stamp(profile)
        LaunchedEffect(item.stableKey(), profile, stamp, hub) { request(profile, listOf(item), hub) }
        return verdict(profile, item, map, stamp, hub) != true
    }
}

/** Shorthand for [FamilyBrowse.visible]. */
@Composable
internal fun List<MetaPreview>.familyVisible(): List<MetaPreview> = FamilyBrowse.visible(this)
