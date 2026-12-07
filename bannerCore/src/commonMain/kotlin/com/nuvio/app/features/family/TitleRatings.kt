package com.nuvio.app.features.family

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.tmdb.CoreClock
import com.nuvio.app.features.tmdb.CoreKeyValue
import com.nuvio.app.features.tmdb.TmdbRuntime
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.buildTmdbUrl
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** What is known about one title from its metadata: every country's certificate, genres, the adult flag and keywords. */
@Serializable
data class TitleInfo(
    val tmdbId: Int,
    val series: Boolean,
    val certifications: List<ContentCertification> = emptyList(),
    val genreIds: Set<Int> = emptySet(),
    val adult: Boolean = false,
    val keywords: Set<String> = emptySet(),
    val fetchedAtMs: Long = 0,
)

/**
 * Looks up certificates for titles (TMDB `release_dates` for movies, `content_ratings` for series) and turns them into the
 * [ContentFacts] the policy engine needs. Results are cached in memory and on disk for a week so a restricted profile keeps
 * working offline; a title that cannot be looked up gets an unknown rating, which restricted profiles treat by their
 * unknown-content rule (never as allowed by default).
 */
object TitleRatings {
    private const val STORE = "family_title_ratings"
    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val GENRE_DOCUMENTARY = 99
    private const val GENRE_HORROR = 27
    private const val GENRE_ANIMATION = 16
    private const val GENRE_FAMILY = 10751
    private const val GENRE_KIDS = 10762
    private const val GENRE_NEWS = 10763

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }
    private val memory = mutableMapOf<String, TitleInfo>()
    private val lock = Mutex()

    /**
     * Keywords that show something IS in a title. Keywords never prove absence, so a missing keyword leaves the topic unknown.
     */
    private val keywordTopics: Map<String, SensitivityTopic> = mapOf(
        "gore" to SensitivityTopic.GraphicViolence,
        "graphic violence" to SensitivityTopic.GraphicViolence,
        "torture" to SensitivityTopic.GraphicViolence,
        "dismemberment" to SensitivityTopic.GraphicViolence,
        "splatter" to SensitivityTopic.GraphicViolence,
        "violence" to SensitivityTopic.Violence,
        "murder" to SensitivityTopic.Violence,
        "shootout" to SensitivityTopic.Violence,
        "nudity" to SensitivityTopic.Nudity,
        "female nudity" to SensitivityTopic.Nudity,
        "male nudity" to SensitivityTopic.Nudity,
        "full frontal nudity" to SensitivityTopic.Nudity,
        "sex scene" to SensitivityTopic.SexualContent,
        "erotic movie" to SensitivityTopic.SexualContent,
        "erotica" to SensitivityTopic.SexualContent,
        "sexual content" to SensitivityTopic.SexualContent,
        "drug use" to SensitivityTopic.DrugUse,
        "drugs" to SensitivityTopic.DrugUse,
        "cocaine" to SensitivityTopic.DrugUse,
        "heroin" to SensitivityTopic.DrugUse,
        "drug addiction" to SensitivityTopic.DrugUse,
        "alcoholism" to SensitivityTopic.Alcohol,
        "gambling" to SensitivityTopic.Gambling,
        "casino" to SensitivityTopic.Gambling,
        "poker" to SensitivityTopic.Gambling,
        "sports betting" to SensitivityTopic.Gambling,
        "suicide" to SensitivityTopic.DisturbingThemes,
        "self harm" to SensitivityTopic.DisturbingThemes,
        "rape" to SensitivityTopic.DisturbingThemes,
        "sexual abuse" to SensitivityTopic.DisturbingThemes,
        "profanity" to SensitivityTopic.StrongLanguage,
        "slasher" to SensitivityTopic.Horror,
        "demonic possession" to SensitivityTopic.FrighteningImagery,
    )

    /** The metadata for [id] (an IMDb id, `tmdb:` id or bare TMDB id) of [type] (`movie`, `series`/`tv`). */
    suspend fun lookup(id: String, type: String): TitleInfo? {
        val series = type == "series" || type == "tv"
        val mediaType = if (series) "tv" else "movie"
        val tmdb = runCatching { TmdbService.ensureTmdbId(id, mediaType) }.getOrNull()?.toIntOrNull() ?: return null
        val key = "$mediaType:$tmdb"
        val now = CoreClock.nowMs()
        lock.withLock { memory[key] }?.takeIf { now - it.fetchedAtMs < TTL_MS }?.let { return it }
        val stored = CoreKeyValue.getString(STORE, key)?.let { runCatching { json.decodeFromString<TitleInfo>(it) }.getOrNull() }
        if (stored != null && now - stored.fetchedAtMs < TTL_MS) {
            lock.withLock { memory[key] = stored }
            return stored
        }
        val fresh = runCatching { fetch(tmdb, series, now) }.getOrNull()
        // Offline: an older stored answer is still better than none (certificates rarely change).
        val result = fresh ?: stored ?: return null
        lock.withLock { memory[key] = result }
        if (fresh != null) CoreKeyValue.putString(STORE, key, json.encodeToString(fresh))
        return result
    }

    private suspend fun fetch(tmdbId: Int, series: Boolean, now: Long): TitleInfo? {
        val apiKey = TmdbRuntime.apiKey()
        if (apiKey.isBlank()) return null
        val endpoint = if (series) "tv/$tmdbId" else "movie/$tmdbId"
        val append = if (series) "content_ratings,keywords" else "release_dates,keywords"
        val url = buildTmdbUrl(endpoint = endpoint, apiKey = apiKey, query = mapOf("append_to_response" to append))
        val root = json.parseToJsonElement(httpGetText(url)).jsonObject
        return parse(root, tmdbId, series, now)
    }

    /** Reads a TMDB details response (with the certificate and keyword appends). Public for tests. */
    fun parse(root: JsonObject, tmdbId: Int, series: Boolean, now: Long): TitleInfo {
        val certs = mutableListOf<ContentCertification>()
        if (series) {
            val results = (root["content_ratings"] as? JsonObject)?.get("results") as? JsonArray
            results.orEmpty().mapNotNull { it as? JsonObject }.forEach { r ->
                val country = r.str("iso_3166_1") ?: return@forEach
                val rating = r.str("rating")?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                certs += ContentCertification(country, rating, CertificationMedium.Tv, verifiedAtMs = now)
            }
        } else {
            val results = (root["release_dates"] as? JsonObject)?.get("results") as? JsonArray
            results.orEmpty().mapNotNull { it as? JsonObject }.forEach { r ->
                val country = r.str("iso_3166_1") ?: return@forEach
                (r["release_dates"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { d ->
                    val cert = d.str("certification")?.trim()?.takeIf { it.isNotEmpty() }
                    if (cert != null) {
                        certs += ContentCertification(
                            country, cert, CertificationMedium.Movie,
                            releaseType = (d["type"] as? JsonPrimitive)?.intOrNull, verifiedAtMs = now,
                        )
                    }
                }
            }
        }
        val genres = (root["genres"] as? JsonArray).orEmpty().mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.intOrNull }.toSet()
        val kw = (root["keywords"] as? JsonObject)?.let { k -> (k["keywords"] ?: k["results"]) as? JsonArray }
        val keywords = kw.orEmpty().mapNotNull { (it as? JsonObject)?.str("name")?.lowercase() }.toSet()
        val adult = (root["adult"] as? JsonPrimitive)?.contentOrNull == "true"
        return TitleInfo(tmdbId, series, certs.distinct(), genres, adult, keywords, now)
    }

    /**
     * Builds [ContentFacts] for a title (and optionally one episode of it). Episodes use the series certificate (marked
     * series-level) because per-episode certificates aren't available.
     */
    fun facts(
        info: TitleInfo?,
        region: String,
        season: Int? = null,
        episode: Int? = null,
        viaHub: String? = null,
        source: String? = null,
        fallbackKey: String? = null,
    ): ContentFacts {
        if (info == null) {
            return ContentFacts(
                ref = ContentRef(ContentKind.Movie, "unidentified:${fallbackKey ?: "unknown"}"),
                mediaClass = MediaClass.Unidentified,
                identified = false,
                source = source,
                viaHub = viaHub,
            )
        }
        val baseRating = Certifications.normalize(info.certifications, region)
        val advisories = mutableMapOf<SensitivityTopic, AdvisoryEvidence>()
        info.keywords.forEach { k -> keywordTopics[k]?.let { advisories[it] = AdvisoryEvidence.Present } }
        if (GENRE_HORROR in info.genreIds) advisories[SensitivityTopic.Horror] = AdvisoryEvidence.Present
        val genreRefs = info.genreIds.map { ContentRef(ContentKind.Genre, "genre:$it") }.toSet()
        val isEpisode = info.series && season != null && episode != null
        val ref = when {
            !info.series -> ContentRef.movie(info.tmdbId)
            isEpisode -> ContentRef.episode(info.tmdbId, season!!, episode!!)
            else -> ContentRef.series(info.tmdbId)
        }
        val parents = buildSet {
            addAll(genreRefs)
            if (isEpisode) {
                add(ContentRef.series(info.tmdbId))
                add(ContentRef.season(info.tmdbId, season!!))
            }
            if (viaHub != null) add(ContentRef.hub(viaHub))
            if (source != null) add(ContentRef.source(source))
        }
        val rating = when {
            info.adult -> NormalizedRating(MaturityTier.Adult, RatingConfidence.Verified, null, emptyList())
            isEpisode -> Certifications.forEpisode(baseRating)
            else -> baseRating
        }
        return ContentFacts(
            ref = ref,
            mediaClass = when { !info.series -> MediaClass.Movie; isEpisode -> MediaClass.Episode; else -> MediaClass.Series },
            parents = parents,
            rating = rating,
            advisories = advisories,
            documentary = GENRE_DOCUMENTARY in info.genreIds,
            viaHub = viaHub,
            source = source,
            news = GENRE_NEWS in info.genreIds,
            gambling = advisories[SensitivityTopic.Gambling] == AdvisoryEvidence.Present,
        )
    }

    private val adultWords = listOf("adult", "xxx", "18+", "porn", "erotic", "playboy", "hustler", "brazzers", "redlight", "red light")
    private val newsWords = listOf("news", "cnn", "msnbc", "fox news", "cbc news", "ctv news", "sky news", "bbc world", "al jazeera", "cnbc", "bloomberg")
    private val ppvWords = listOf("ppv", "pay per view", "pay-per-view", "event only")

    /**
     * Facts for a live channel. Playlist names and groups are used only to restrict (adult, news, pay-per-view); a channel is
     * never treated as safe because its name sounds child-friendly. Programmes have no verified rating.
     */
    fun channelFacts(channelId: String, name: String, group: String?, source: String? = null): ContentFacts {
        val text = "${name.lowercase()} | ${group.orEmpty().lowercase()}"
        return ContentFacts(
            ref = ContentRef.channel(channelId),
            mediaClass = MediaClass.LiveChannel,
            parents = buildSet {
                group?.takeIf { it.isNotBlank() }?.let { add(ContentRef.channelGroup(it)) }
                source?.let { add(ContentRef.source(it)) }
            },
            rating = NormalizedRating.Unknown,
            source = source,
            flaggedAdult = adultWords.any { it in text },
            news = newsWords.any { it in text },
            payPerView = ppvWords.any { it in text },
        )
    }

    /** True for titles TMDB files under children's genres (used to pick rows for Banner Kids, never to allow content). */
    fun isKidsGenre(info: TitleInfo): Boolean =
        GENRE_KIDS in info.genreIds || GENRE_FAMILY in info.genreIds || GENRE_ANIMATION in info.genreIds

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
