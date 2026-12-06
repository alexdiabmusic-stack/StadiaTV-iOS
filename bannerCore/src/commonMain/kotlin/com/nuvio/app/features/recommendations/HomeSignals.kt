package com.nuvio.app.features.recommendations

/**
 * What a recommendation build already learned that the Home page engine can reuse without asking TMDB again: the
 * resolved history with its evidence, each seed's TMDB recommendations, the favourite people's work and the scored
 * candidate pool. Held in memory with the [RecommendationState] it came from; never saved (a restored state has none, and
 * the personal Home rows wait for the next build).
 *
 * This package must not depend on the Home engine (the TV app copies it without the engine), so this is plain data.
 */
data class HomeSignals(
    /** Every resolved title of the profile (watched, started, saved) with what the profile did with it. */
    val history: List<Pair<ViewingEvidence, TitleMeta>> = emptyList(),
    /** Seeds (the titles that best describe the profile now), strongest first, each with TMDB's recommendations for it. */
    val seedRecommendations: List<Pair<TitleMeta, List<TitleMeta>>> = emptyList(),
    /** The profile's most-watched directors and creators: id to (name, their work). */
    val creatorWork: Map<Int, Pair<String, List<TitleMeta>>> = emptyMap(),
    /** Every candidate the build scored, best first, with its relevance (0..1 roughly). */
    val pool: List<Pair<TitleMeta, Double>> = emptyList(),
    /** Keys ("movie:1", "tv:2") of everything watched, started, saved or disliked. */
    val excluded: Set<String> = emptySet(),
    val builtAtMs: Long = 0L,
)
