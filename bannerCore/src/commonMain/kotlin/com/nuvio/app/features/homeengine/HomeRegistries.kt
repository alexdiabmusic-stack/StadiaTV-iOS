package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.CollectionKind
import com.nuvio.app.features.explore.ExploreCatalog
import com.nuvio.app.features.explore.SectionSource
import com.nuvio.app.features.explore.TitleRef
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.recommendations.Continuities

// ---------------------------------------------------------------------------------------------------- Generated records

/** A verified curated title with the metadata a card and the ranking need (see HomeRegistryData, generated). */
data class SeedTitle(
    val tmdbId: Int,
    val tv: Boolean,
    val name: String,
    val year: Int,
    val imdbId: String?,
    val genres: List<Int>,
    val language: String?,
    val countries: List<String>,
    val poster: String?,
    val backdrop: String?,
    val voteAverage: Double,
    val voteCount: Int,
    val popularity: Double,
    /** Minutes: the film's runtime, or a typical episode's. 0 = unknown. */
    val runtime: Int,
    val date: String?,
    val status: String?,
    val seasons: Int,
    val episodes: Int,
    val seriesType: String?,
    val overview: String,
) {
    val key: String get() = CanonicalId.title(tv, tmdbId)
}

data class KnownPerson(val tmdbId: Int, val name: String, val department: String)
data class KnownStudio(val tmdbId: Int, val name: String)

// ---------------------------------------------------------------------------------------------------- Keywords

/**
 * Semantic keyword terms -> TMDB keyword ids (spec 3.3). The ids ship resolved and verified (exact normalised name or a
 * listed alias, see scripts/home-engine/registry-report.md), so Home never searches keywords on an ordinary launch. A
 * term added later is resolved once at runtime through [resolveMissing] (exact matches only) and remembered for 30 days.
 */
object KeywordRegistry {
    private const val STORE = "home_engine"
    private const val KEY = "keywords_v1"
    private const val TTL_MS = 30L * 24 * 60 * 60 * 1000

    /** Hand-approved mappings that override everything (none needed today; see the report). */
    val manualApprovals: Map<String, Int> = emptyMap()

    private val runtime = HashMap<String, Pair<Int, Long>>()
    private var loaded = false

    fun normalize(term: String): String =
        term.lowercase().replace('-', ' ').replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun id(term: String): Int? = manualApprovals[term] ?: HomeRegistryData.keywords[term] ?: runtime[term]?.first

    /** Every term a definition uses that is not resolved (left out of its queries and listed in diagnostics). */
    fun unresolved(terms: Collection<String>): List<String> = terms.filter { id(it) == null }

    /** TMDB discover parameters for a rule: OR = "|", AND = ",". Unresolved terms are dropped, never guessed. */
    fun params(rule: KeywordRule): Map<String, String> = buildMap {
        val any = rule.anyOf.mapNotNull(::id).distinct()
        val all = rule.allOf.mapNotNull(::id).distinct()
        val none = rule.noneOf.mapNotNull(::id).distinct()
        when {
            all.isNotEmpty() && any.isNotEmpty() -> put("with_keywords", (all.map { it.toString() } + any.joinToString("|")).joinToString(","))
            all.isNotEmpty() -> put("with_keywords", all.joinToString(","))
            any.isNotEmpty() -> put("with_keywords", any.joinToString("|"))
        }
        if (none.isNotEmpty()) put("without_keywords", none.joinToString(","))
    }

    fun ids(terms: Collection<String>): Set<Int> = terms.mapNotNullTo(HashSet(), ::id)

    /**
     * Resolves terms the shipped data lacks, through [search] (TMDB /search/keyword: id and name). Only a result whose
     * normalised name equals the term is accepted; anything else stays unresolved.
     */
    suspend fun resolveMissing(terms: Collection<String>, nowMs: Long, search: suspend (String) -> List<Pair<Int, String>>): Map<String, Int?> {
        load(nowMs)
        val out = LinkedHashMap<String, Int?>()
        for (term in terms.distinct()) {
            if (id(term) != null) { out[term] = id(term); continue }
            val hit = runCatching { search(term) }.getOrDefault(emptyList()).firstOrNull { normalize(it.second) == normalize(term) }
            out[term] = hit?.first
            if (hit != null) runtime[term] = hit.first to nowMs
        }
        save()
        return out
    }

    private fun load(nowMs: Long) {
        if (loaded) return
        loaded = true
        runCatching { com.nuvio.app.features.tmdb.CoreKeyValue.getString(STORE, KEY) }.getOrNull()?.lineSequence()?.forEach { line ->
            val p = line.split('|')
            val id = p.getOrNull(1)?.toIntOrNull() ?: return@forEach
            val at = p.getOrNull(2)?.toLongOrNull() ?: return@forEach
            if (nowMs - at < TTL_MS) runtime[p[0]] = id to at
        }
    }

    private fun save() {
        val text = runtime.entries.joinToString("\n") { (t, v) -> "$t|${v.first}|${v.second}" }
        runCatching { com.nuvio.app.features.tmdb.CoreKeyValue.putString(STORE, KEY, text) }
    }

    /** Counts for the report: resolved, unresolved. */
    fun summary(): Pair<Int, Int> = HomeRegistryData.keywords.size to HomeRegistryData.unresolvedKeywords.size
}

// ---------------------------------------------------------------------------------------------------- Curated titles

/**
 * The versioned curated seed registry (spec 3.4): verified seeds per definition (generated), Explore's verified editorial
 * lists, and per-definition manual inclusions and rejections. Nothing here is an unverified id.
 */
object CuratedContentRegistry {
    val version: String get() = HomeRegistryData.VERIFIED_ON

    private val byKey: Map<String, SeedTitle> by lazy { HomeRegistryData.titles.associateBy { it.key } }

    fun title(key: String): SeedTitle? = byKey[key]
    val titleCount: Int get() = byKey.size

    /** The verified seeds of a list, in editorial order. */
    fun seeds(listId: String): List<SeedTitle> = HomeRegistryData.seeds[listId].orEmpty().mapNotNull { byKey[it] }

    /** Titles hand-checked in an Explore collection (only its hand-picked shelves; queries are not curated). */
    fun exploreRefs(collectionId: String): List<TitleRef> {
        val c = ExploreCatalog[collectionId] ?: return emptyList()
        return (c.sections.flatMap { (it.source as? SectionSource.Titles)?.refs.orEmpty() } + c.storyOrder.orEmpty()).distinct()
    }

    /**
     * Manual decisions per definition: titles an editor rejected although a query or keyword would let them in (spec 22,
     * negative fixtures). Keys are canonical ids from the verified registry.
     */
    val rejected: Map<String, Set<String>> by lazy {
        fun keyOf(list: String, name: String) = seeds(list).firstOrNull { it.name == name }?.key
        mapOf(
            // Only Murders in the Building is a mystery but not a small-town one (spec 79).
            "small-town-mysteries" to setOfNotNull(keyOf("whodunits", "Only Murders in the Building")),
        )
    }

    fun isRejected(definitionId: String, key: String): Boolean = rejected[definitionId]?.contains(key) == true

    /** A card-ready candidate for a seed. Opened by its IMDb id when known, else by "tmdb:<id>". */
    fun candidate(seed: SeedTitle, today: String): HomeCandidate {
        val poster = seed.poster?.let { "https://image.tmdb.org/t/p/w500$it" }
        val preview = MetaPreview(
            id = seed.imdbId ?: "tmdb:${seed.tmdbId}",
            type = if (seed.tv) "series" else "movie",
            name = seed.name,
            poster = poster,
            rawPosterUrl = poster,
            banner = seed.backdrop?.let { "https://image.tmdb.org/t/p/w780$it" },
            description = seed.overview.ifBlank { null },
            releaseInfo = seed.year.takeIf { it > 0 }?.toString(),
            rawReleaseDate = seed.date,
            popularity = seed.popularity,
            voteCount = seed.voteCount,
            language = seed.language,
            genres = seed.genres.mapNotNull(com.nuvio.app.features.explore.ExploreTmdb.GENRE_NAMES::get),
        )
        val released = seed.date?.let { it <= today } == true
        return HomeCandidate(
            key = seed.key, tmdbId = seed.tmdbId, tv = seed.tv, name = seed.name, preview = preview, genres = seed.genres,
            language = seed.language, originCountries = seed.countries, releaseDate = seed.date, voteAverage = seed.voteAverage,
            voteCount = seed.voteCount, popularity = seed.popularity, runtime = seed.runtime.takeIf { it > 0 }, status = seed.status,
            seasons = seed.seasons.takeIf { it > 0 }, seriesType = seed.seriesType,
            // A seed released over two years ago is home-released in practice; recent ones are checked by the provider.
            availability = when {
                !released -> Availability.Upcoming
                seed.date != null && seed.date < minusYears(today, 2) -> Availability.ReleasedForHome
                else -> Availability.ReleasedUnknown
            },
            curated = true,
        )
    }

    internal fun minusYears(isoDate: String, years: Int): String = "${(isoDate.take(4).toInt() - years)}${isoDate.drop(4)}"
}

// ---------------------------------------------------------------------------------------------------- Universes

/** How the members of a universe relate (spec 8.3): never everything flattened into one collection. */
enum class UniverseRelation {
    /** One shared continuity (every member happens in the same story world). */
    SharedContinuity,
    /** A franchise family with several continuities, reboots or alternate timelines. */
    FranchiseFamily,
    /** Separate franchises that cross over. */
    Crossover,
}

data class Universe(
    val id: String,
    val name: String,
    val relation: UniverseRelation,
    /** Canonical keys of verified members. */
    val members: Set<String>,
    /** TMDB movie collections whose films are all members. */
    val collectionIds: Set<Int>,
    /** The Explore landing page, when there is one. */
    val exploreId: String?,
)

/**
 * The cross-media universes (spec 8.3). Members come from the Explore catalogue's hand-checked lists and TMDB collections,
 * plus two universes Explore lacks (MonsterVerse and the DC Universe), resolved by the registry script.
 */
object UniverseRegistry {
    /** The spec's 20 universes -> Explore id (or a registry addition) and relationship type. */
    private val specUniverses: List<Triple<String, String, UniverseRelation>> = listOf(
        Triple("mcu", "Marvel Cinematic Universe", UniverseRelation.SharedContinuity),
        Triple("dceu", "DC Extended Universe", UniverseRelation.SharedContinuity),
        Triple("dcu", "DC Universe", UniverseRelation.SharedContinuity),
        Triple("wizarding-world", "Wizarding World", UniverseRelation.SharedContinuity),
        Triple("star-wars", "Star Wars", UniverseRelation.SharedContinuity),
        Triple("middle-earth", "Middle-earth", UniverseRelation.SharedContinuity),
        Triple("star-trek", "Star Trek", UniverseRelation.FranchiseFamily),
        Triple("walking-dead", "The Walking Dead", UniverseRelation.SharedContinuity),
        Triple("game-of-thrones", "Game of Thrones", UniverseRelation.SharedContinuity),
        Triple("breaking-bad", "Breaking Bad", UniverseRelation.SharedContinuity),
        Triple("cars", "Cars", UniverseRelation.SharedContinuity),
        Triple("conjuring", "The Conjuring Universe", UniverseRelation.SharedContinuity),
        Triple("monsterverse", "MonsterVerse", UniverseRelation.SharedContinuity),
        Triple("jurassic", "Jurassic Universe", UniverseRelation.FranchiseFamily),
        Triple("karate-kid", "The Karate Kid", UniverseRelation.FranchiseFamily),
        Triple("the-boys", "The Boys", UniverseRelation.SharedContinuity),
        Triple("avatar-tla", "Avatar Universe", UniverseRelation.FranchiseFamily),
        Triple("sonic", "Sonic Universe", UniverseRelation.SharedContinuity),
        Triple("rocky-creed", "Rocky and Creed", UniverseRelation.SharedContinuity),
        Triple("alien", "Alien and Predator", UniverseRelation.Crossover),
    )

    val all: List<Universe> by lazy {
        val continuities = Continuities.all.associateBy { it.id }
        val fromSpec = specUniverses.mapNotNull { (id, name, relation) ->
            HomeRegistryData.universeAdditions[id]?.let { (n, members) ->
                return@mapNotNull Universe(id, n, relation, members.toSet(), emptySet(), null)
            }
            val c = ExploreCatalog[id] ?: return@mapNotNull null
            val refs = (c.sections.flatMap { (it.source as? SectionSource.Titles)?.refs.orEmpty() } + c.storyOrder.orEmpty()).map { it.key }.toMutableSet()
            val collections = c.sections.mapNotNullTo(HashSet()) { (it.source as? SectionSource.MovieCollection)?.tmdbCollectionId }
            // Alien and Predator are two franchises that cross over: both Explore pages make up the family.
            if (id == "alien") ExploreCatalog["predator"]?.let { p ->
                p.sections.forEach { s -> (s.source as? SectionSource.Titles)?.refs?.forEach { refs += it.key } }
                p.sections.mapNotNullTo(collections) { (it.source as? SectionSource.MovieCollection)?.tmdbCollectionId }
            }
            Universe(id, name, relation, refs, collections, id)
        }
        // The remaining verified continuities of the Explore catalogue (Yellowstone, Dexter, NCIS, ...).
        val extra = continuities.values.filter { u -> fromSpec.none { it.id == u.id } }.map {
            Universe(it.id, it.name, UniverseRelation.SharedContinuity, it.refs, it.collectionIds, it.id)
        }
        fromSpec + extra
    }

    val specCount: Int get() = specUniverses.count { (id) -> all.any { it.id == id } }

    fun universeOf(key: String, collectionId: Int? = null): Universe? =
        all.firstOrNull { key in it.members || (collectionId != null && collectionId in it.collectionIds) }

    /** Explore franchise pages for the "Explore Iconic Franchises" cards, in a stable order. */
    fun landingIds(): List<String> = all.mapNotNull { it.exploreId }.filter { id -> ExploreCatalog[id]?.kind == CollectionKind.Franchise }
}
