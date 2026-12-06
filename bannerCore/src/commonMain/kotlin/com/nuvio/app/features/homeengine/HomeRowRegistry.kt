package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.EXPLICIT_KEYWORDS
import com.nuvio.app.features.homeengine.CandidateSource.Anchor
import com.nuvio.app.features.homeengine.CandidateSource.Collections
import com.nuvio.app.features.homeengine.CandidateSource.Curated
import com.nuvio.app.features.homeengine.CandidateSource.Dated
import com.nuvio.app.features.homeengine.CandidateSource.Discover
import com.nuvio.app.features.homeengine.CandidateSource.Episodes
import com.nuvio.app.features.homeengine.CandidateSource.Personal
import com.nuvio.app.features.homeengine.CandidateSource.TmdbList
import com.nuvio.app.features.homeengine.CandidateSource.Variants
import com.nuvio.app.features.homeengine.MediaScope.Mixed
import com.nuvio.app.features.homeengine.MediaScope.Movies
import com.nuvio.app.features.homeengine.MediaScope.Series
import com.nuvio.app.features.homeengine.RowFamily.Core
import com.nuvio.app.features.homeengine.RowFamily.Editorial
import com.nuvio.app.features.homeengine.RowFamily.Genre
import com.nuvio.app.features.homeengine.RowFamily.Mood
import com.nuvio.app.features.homeengine.RowFamily.Seasonal

/*
 * Phase 3: the catalogue of row definitions (spec 6-12). 110 primary definitions, numbered as in the spec, plus concrete
 * variants with their own ids, filters, seeds and titles. All are data: one generic provider fills them and the existing
 * row components draw them. Seeds live in HomeRegistryData (verified); keyword terms are resolved by KeywordRegistry.
 */

private object Gn {
    const val ACTION = 28; const val ADVENTURE = 12; const val ANIMATION = 16; const val COMEDY = 35; const val CRIME = 80
    const val DOCUMENTARY = 99; const val DRAMA = 18; const val FAMILY = 10751; const val FANTASY = 14; const val HISTORY = 36
    const val HORROR = 27; const val MUSIC = 10402; const val MYSTERY = 9648; const val ROMANCE = 10749; const val SCIFI = 878
    const val THRILLER = 53; const val WAR = 10752; const val WESTERN = 37
    const val TV_ACTION = 10759; const val TV_SCIFI = 10765; const val KIDS = 10762; const val TV_WAR = 10768; const val REALITY = 10764
}

/** Movie discovery base: no adult or explicit titles, US ratings up to R unless [rated] is false (older/international films). */
private fun mq(votes: Int = 200, rated: Boolean = true, sort: String = "popularity.desc", vararg extra: Pair<String, String>): Map<String, String> =
    buildMap {
        put("include_adult", "false"); put("sort_by", sort); put("vote_count.gte", votes.toString()); put("without_keywords", EXPLICIT_KEYWORDS)
        if (rated) { put("certification_country", "US"); put("certification.lte", "R") }
        putAll(extra)
    }

/** Series discovery base: no talk or news shows, no explicit titles. */
private fun tq(votes: Int = 100, sort: String = "popularity.desc", vararg extra: Pair<String, String>): Map<String, String> = buildMap {
    put("include_adult", "false"); put("sort_by", sort); put("vote_count.gte", votes.toString())
    put("without_genres", "10767,10763"); put("without_keywords", EXPLICIT_KEYWORDS)
    putAll(extra)
}

private fun movies(vararg q: Pair<String, String>, votes: Int = 200, rated: Boolean = true, kw: KeywordRule? = null, pool: String? = null, sort: String = "popularity.desc") =
    Discover(false, mq(votes, rated, sort, *q), kw, pool)

private fun series(vararg q: Pair<String, String>, votes: Int = 100, kw: KeywordRule? = null, pool: String? = null, sort: String = "popularity.desc") =
    Discover(true, tq(votes, sort, *q), kw, pool)

private fun any(vararg terms: String) = KeywordRule(anyOf = terms.toList())
private fun seeds(id: String, vararg explore: String) = Curated(id, explore.toList())
private fun genres(vararg ids: Int) = ids.joinToString("|")
private fun season(vararg events: String, onlyInSeason: Boolean = true) = ContextEligibility(seasonalEvents = events.toSet(), onlyInSeason = onlyInSeason)
private fun at(vararg parts: DayPart, weekend: Boolean = false) = ContextEligibility(dayParts = parts.toSet(), weekend = weekend)

/** For a row whose title names a time: shown only in these local hours (and lifted a little in its day parts). */
private fun onlyAt(vararg hours: IntRange, parts: Set<DayPart> = emptySet()) =
    ContextEligibility(dayParts = parts, onlyHours = hours.flatMap { it.toList() }.toSet())

/** Shows only what is family friendly: US ratings up to PG and no horror, crime, war or thrillers. */
private val FAMILY_FILTER = CandidateFilter(genresNone = setOf(Gn.HORROR, Gn.CRIME, Gn.WAR, Gn.THRILLER), familySafe = true)

object HomeRowRegistry {
    private fun d(
        n: Int, id: String, title: String, family: RowFamily, media: MediaScope, vararg sources: CandidateSource,
        filter: CandidateFilter = CandidateFilter(), layout: RowLayout = RowLayout.Poster, min: Int = 8, max: Int = 40,
        priority: Double = 0.5, taste: Set<Int> = emptySet(), context: ContextEligibility = ContextEligibility(),
        requires: SignalRequirement = SignalRequirement.None, dup: DuplicatePolicy = DuplicatePolicy.Suppress,
        refresh: Int = 24, fallback: List<CandidateSource> = emptyList(), reason: String? = null, parent: String? = null,
        viewAll: String? = null,
    ) = HomeRowDefinition(
        id = id, number = n, title = title, family = family, media = media, sources = sources.toList(), filter = filter,
        layout = layout, minItems = min, maxItems = max, basePriority = priority, tasteGenres = taste, context = context,
        requires = requires, duplicatePolicy = dup, refreshHours = refresh, fallback = fallback, reason = reason,
        parent = parent, viewAll = viewAll,
    )

    private fun p(n: Int, id: String, title: String, source: PersonalSource, media: MediaScope = Mixed, layout: RowLayout = RowLayout.CaptionedPoster,
                  requires: SignalRequirement = SignalRequirement.History, priority: Double = 0.7, min: Int = 6, dup: DuplicatePolicy = DuplicatePolicy.Suppress,
                  context: ContextEligibility = ContextEligibility()) =
        d(n, id, title, RowFamily.Personal, media, Personal(source), layout = layout, requires = requires, priority = priority, min = min, dup = dup, context = context)

    val definitions: List<HomeRowDefinition> = listOf(
        // ------------------------------------------------------------------------------------------ Core discovery 1-12
        d(1, "continue-watching", "Continue Watching", Core, Mixed, Anchor(HomeAnchor.ContinueWatching), layout = RowLayout.Landscape, dup = DuplicatePolicy.Exempt, priority = 1.0, min = 1),
        d(2, "top10-today", "Top 10 Today", Core, Mixed, Anchor(HomeAnchor.Top10), layout = RowLayout.Top10, dup = DuplicatePolicy.Exempt, priority = 1.0, min = 3, refresh = 4),
        d(3, "explore-collections", "Explore Collections", Core, Mixed, Anchor(HomeAnchor.ExploreCollections), layout = RowLayout.CollectionCards, dup = DuplicatePolicy.Exempt, priority = 1.0, min = 1),
        d(4, "new-on-digital", "New on Digital", Core, Movies, Dated(DatedList.NewOnDigital), priority = 0.95, refresh = 8),
        d(5, "coming-to-digital", "Coming to Digital", Core, Movies, Dated(DatedList.ComingToDigital), layout = RowLayout.Upcoming, priority = 0.6, min = 4, refresh = 8, dup = DuplicatePolicy.Exempt),
        d(6, "trending-movies", "Trending Movies", Core, Movies, TmdbList("trending/movie/week", false), layout = RowLayout.Landscape, priority = 0.8, refresh = 12),
        d(7, "trending-series", "Trending Series", Core, Series, TmdbList("trending/tv/week", true), layout = RowLayout.Landscape, priority = 0.8, refresh = 12),
        d(8, "new-series", "New Series", Core, Series, Dated(DatedList.NewSeries), priority = 0.7, refresh = 12),
        d(9, "popular-movies", "Popular Movies", Core, Movies, TmdbList("movie/popular", false), priority = 0.45),
        d(10, "popular-series", "Popular Series", Core, Series, TmdbList("tv/popular", true), priority = 0.45),
        d(11, "spotlight-collection", "Spotlight", Core, Mixed, Collections(emptyList(), pickFromCategory = "featured"), layout = RowLayout.WideFeature, priority = 0.55, min = 1),
        d(12, "iconic-franchises", "Explore Iconic Franchises", Core, Mixed, CandidateSource.Universes, layout = RowLayout.CollectionCards, priority = 0.5, min = 4,
            taste = setOf(Gn.ACTION, Gn.ADVENTURE, Gn.SCIFI, Gn.FANTASY)),

        // ------------------------------------------------------------------------------------------ Personalized 13-32
        d(13, "recommended-for-you", "Recommended For You", RowFamily.Personal, Mixed, Anchor(HomeAnchor.RecommendedForYou), dup = DuplicatePolicy.Exempt, priority = 1.0, min = 6),
        p(14, "because-you-watched", "Because You Watched {subject}", PersonalSource.BecauseYouWatched, layout = RowLayout.Poster, priority = 0.9),
        p(15, "new-episodes-for-you", "New Episodes For You", PersonalSource.NewEpisodes, Series, RowLayout.Episode, SignalRequirement.Series, 0.95, min = 1, dup = DuplicatePolicy.Exempt),
        p(16, "new-seasons", "New Seasons of Shows You Love", PersonalSource.NewSeasons, Series, RowLayout.CaptionedPoster, SignalRequirement.Series, 0.9, min = 1),
        p(17, "forgotten-watchlist", "Forgotten Watchlist Gems", PersonalSource.ForgottenWatchlist, requires = SignalRequirement.Watchlist, priority = 0.7),
        p(18, "complete-franchise", "Complete the Franchise", PersonalSource.CompleteFranchise, Movies, priority = 0.85, min = 3),
        p(19, "continue-universe", "Continue Your Universe", PersonalSource.ContinueUniverse, priority = 0.8, min = 3),
        p(20, "favourite-actors", "More From Your Favourite Actors", PersonalSource.FavouriteActors, priority = 0.7),
        p(21, "favourite-directors", "More From Your Favourite Directors", PersonalSource.FavouriteDirectors, Movies, priority = 0.65, requires = SignalRequirement.Affinity),
        p(22, "rediscover-favourites", "Rediscover Your Favourites", PersonalSource.RediscoverFavourites, requires = SignalRequirement.Ratings, priority = 0.5),
        p(23, "hidden-gems-for-you", "Hidden Gems For You", PersonalSource.HiddenGemsForYou, layout = RowLayout.Poster, priority = 0.65),
        p(24, "your-next-binge", "Your Next Binge", PersonalSource.NextBinge, Series, RowLayout.Landscape, priority = 0.75),
        p(25, "unfinished-series", "Unfinished Series", PersonalSource.UnfinishedSeries, Series, RowLayout.CaptionedPoster, SignalRequirement.Series, 0.6, min = 2),
        p(26, "favourite-decade", "From Your Favourite Decade: {subject}", PersonalSource.FavouriteDecade, layout = RowLayout.Poster, requires = SignalRequirement.Affinity, priority = 0.55),
        p(27, "recent-ratings", "Based on Your Recent Ratings", PersonalSource.RecentRatings, layout = RowLayout.Poster, requires = SignalRequirement.Ratings, priority = 0.75),
        p(28, "back-on-your-radar", "Back on Your Radar", PersonalSource.BackOnYourRadar, requires = SignalRequirement.Watchlist, priority = 0.6, min = 3),
        p(29, "more-like-favourites", "More Like Your Favourites", PersonalSource.MoreLikeFavourites, layout = RowLayout.Poster, priority = 0.7),
        p(30, "favourite-studios", "More From {subject}", PersonalSource.FavouriteStudios, Movies, RowLayout.Poster, SignalRequirement.Affinity, 0.55),
        p(31, "watch-it-again", "Watch It Again", PersonalSource.WatchItAgain, layout = RowLayout.Poster, priority = 0.45, min = 5),
        p(32, "favourite-creators", "More From Your Favourite Creators", PersonalSource.FavouriteCreators, Series, requires = SignalRequirement.Affinity, priority = 0.55),

        // ------------------------------------------------------------------------------------------ Mood & occasions 33-49
        d(33, "tonights-movie-picks", "Tonight's Movie Picks", Mood, Movies, Personal(PersonalSource.TonightsPicks), seeds("tonights-movie-picks"),
            filter = CandidateFilter(runtimeMin = 80, runtimeMax = 150), priority = 0.6, context = onlyAt(16..23, parts = setOf(DayPart.Evening)), min = 8),
        d(34, "under-90-minutes", "Under 90 Minutes", Mood, Movies, seeds("under-90-minutes"),
            movies("with_runtime.gte" to "40", "with_runtime.lte" to "90", votes = 400),
            filter = CandidateFilter(runtimeMin = 40, runtimeMax = 90), priority = 0.45, context = at(DayPart.LateNight, DayPart.Daytime)),
        d(35, "quick-20-minute-watch", "A Quick 20-Minute Watch", Mood, Series, seeds("quick-20-minute-watch", "quick-episodes"),
            series("with_runtime.gte" to "10", "with_runtime.lte" to "30", "with_genres" to genres(Gn.COMEDY, Gn.ANIMATION), votes = 300),
            filter = CandidateFilter(runtimeMin = 10, runtimeMax = 30), layout = RowLayout.Landscape, priority = 0.5,
            context = at(DayPart.Morning, DayPart.LateNight), taste = setOf(Gn.COMEDY, Gn.ANIMATION)),
        d(36, "weekend-binges", "Weekend Binges", Mood, Series, seeds("weekend-binges", "weekend-binges"),
            series("vote_average.gte" to "7.5", votes = 300, kw = any("conspiracy", "cliffhanger", "mystery", "serialized story", "investigation")),
            layout = RowLayout.Landscape, priority = 0.55, context = ContextEligibility(weekend = true, onlyWeekend = true), taste = setOf(Gn.DRAMA, Gn.MYSTERY, Gn.TV_SCIFI, Gn.CRIME)),
        d(37, "date-night", "Perfect for Date Night", Mood, Movies, seeds("date-night", "love-is-in-the-air"),
            movies("with_genres" to "${Gn.ROMANCE}", votes = 800, kw = any("romantic comedy", "falling in love", "second chance", "relationship", "dating", "opposites attract")),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE)), priority = 0.45, context = onlyAt(17..23, parts = setOf(DayPart.Evening)), taste = setOf(Gn.ROMANCE, Gn.COMEDY)),
        d(38, "late-night-laughs", "Late Night Laughs", Mood, Mixed, seeds("late-night-laughs"),
            series("with_genres" to "${Gn.COMEDY}", votes = 300, kw = any("sitcom", "workplace comedy", "satire", "parody")),
            movies(votes = 20, rated = false, kw = any("stand-up comedy", "stand-up comedian", "comedy special")),
            filter = CandidateFilter(genresAny = setOf(Gn.COMEDY)), priority = 0.5, context = onlyAt(21..23, 0..4, parts = setOf(DayPart.LateNight)), taste = setOf(Gn.COMEDY)),
        d(39, "comfort-shows", "Comfort Shows", Mood, Series, seeds("comfort-shows", "30-minute-comfort"),
            series("with_genres" to "${Gn.COMEDY}", votes = 400, kw = any("friendship", "small town", "found family", "family life", "sitcom", "heartwarming")),
            filter = CandidateFilter(genresNone = setOf(Gn.CRIME, Gn.TV_WAR, Gn.HORROR)), priority = 0.55, context = at(DayPart.Morning, DayPart.LateNight), taste = setOf(Gn.COMEDY, Gn.FAMILY)),
        d(40, "movies-that-make-you-think", "Movies That Make You Think", Mood, Movies, seeds("movies-that-make-you-think"),
            movies(votes = 300, kw = any("philosophy", "existentialism", "free will", "identity", "morality", "simulation", "moral dilemma")),
            filter = CandidateFilter(minQuality = 7.0), priority = 0.5, taste = setOf(Gn.SCIFI, Gn.DRAMA, Gn.MYSTERY)),
        d(41, "bring-the-tissues", "Bring the Tissues", Mood, Movies, seeds("bring-the-tissues", "prepare-to-cry"),
            movies("with_genres" to "${Gn.DRAMA}", votes = 800, kw = any("grief", "loss", "family relationships", "terminal illness", "sacrifice", "bittersweet", "coming of age")),
            filter = CandidateFilter(minQuality = 6.8, genresNone = setOf(Gn.HORROR)), priority = 0.4, taste = setOf(Gn.DRAMA, Gn.ROMANCE)),
        d(42, "mind-bending", "Mind-Bending Movies", Mood, Movies, seeds("mind-bending", "mind-bending"),
            movies(votes = 800, kw = any("nonlinear timeline", "time loop", "parallel universe", "unreliable narrator", "alternate reality", "memory loss", "simulation")),
            filter = CandidateFilter(minQuality = 6.6), priority = 0.55, taste = setOf(Gn.SCIFI, Gn.MYSTERY, Gn.THRILLER), viewAll = "mind-bending"),
        d(43, "pure-escapism", "Pure Escapism", Mood, Movies, seeds("pure-escapism", "escape-reality"),
            movies("with_genres" to genres(Gn.FANTASY, Gn.ADVENTURE), votes = 1500, kw = any("fantasy world", "quest", "magic", "mythical creature", "imaginary world")),
            filter = CandidateFilter(genresAny = setOf(Gn.FANTASY, Gn.ADVENTURE)), priority = 0.5, context = at(weekend = true), taste = setOf(Gn.FANTASY, Gn.ADVENTURE)),
        d(44, "incredible-twists", "Movies With Incredible Twists", Mood, Movies, seeds("incredible-twists", "twists"),
            movies("with_genres" to genres(Gn.THRILLER, Gn.MYSTERY), votes = 400, kw = any("plot twist", "unreliable narrator", "secret identity", "deception")),
            filter = CandidateFilter(minQuality = 7.0), priority = 0.55, taste = setOf(Gn.THRILLER, Gn.MYSTERY), viewAll = "twists"),
        d(45, "nonstop-action", "Nonstop Action", Mood, Movies, seeds("nonstop-action", "pure-adrenaline"),
            movies("with_genres" to "${Gn.ACTION}", votes = 1000, kw = any("chase", "martial arts", "assassin", "high octane", "survival", "rescue mission")),
            filter = CandidateFilter(genresAll = setOf(Gn.ACTION)), priority = 0.5, taste = setOf(Gn.ACTION, Gn.THRILLER)),
        d(46, "one-night-one-story", "One Night, One Story", Mood, Movies, seeds("one-night-one-story"),
            movies("with_runtime.lte" to "110", "with_genres" to genres(Gn.THRILLER, Gn.DRAMA, Gn.MYSTERY), "vote_average.gte" to "7.3", votes = 1500),
            filter = CandidateFilter(runtimeMax = 180), priority = 0.4, context = onlyAt(16..23, parts = setOf(DayPart.Evening))),
        d(47, "so-bad-its-good", "So Bad It's Good", Mood, Movies, seeds("so-bad-its-good"),
            filter = CandidateFilter(curatedOnly = true), priority = 0.25, min = 5),
        d(48, "feel-good-comedies", "Feel-Good Comedies", Mood, Movies, seeds("feel-good-comedies", "feel-good"),
            movies("with_genres" to "${Gn.COMEDY}", "without_genres" to "27,53,80,10752", votes = 500, pool = "movie-comedy",
                kw = any("heartwarming", "friendship", "self discovery", "underdog", "optimism", "family comedy")),
            filter = CandidateFilter(genresAll = setOf(Gn.COMEDY), genresNone = setOf(Gn.HORROR, Gn.THRILLER, Gn.CRIME, Gn.WAR)), priority = 0.55, taste = setOf(Gn.COMEDY)),
        d(49, "family-movie-night", "Family Movie Night", Mood, Movies, seeds("family-movie-night", "family-movie-night"),
            movies("with_genres" to "${Gn.FAMILY}", "certification.lte" to "PG", votes = 800),
            filter = FAMILY_FILTER, priority = 0.5, context = onlyAt(15..21, parts = setOf(DayPart.Evening)), taste = setOf(Gn.FAMILY, Gn.ANIMATION)),

        // ------------------------------------------------------------------------------------------ Editorial 50-70
        d(50, "modern-classics", "Modern Classics", Editorial, Movies, seeds("modern-classics", "modern-essentials"),
            movies("vote_average.gte" to "7.8", votes = 5000, sort = "vote_count.desc"),
            filter = CandidateFilter(minAgeYears = 10, maxAgeYears = 30, minQuality = 7.6), priority = 0.55),
        d(51, "timeless-classics", "Timeless Classics", Editorial, Movies, seeds("timeless-classics", "golden-age"),
            movies("primary_release_date.lte" to "1975-12-31", "vote_average.gte" to "7.9", votes = 1500, rated = false, sort = "vote_count.desc"),
            filter = CandidateFilter(yearTo = 1975, minQuality = 7.6), priority = 0.35),
        d(52, "cult-classics", "Cult Classics", Editorial, Movies, seeds("cult-classics", "cult-classics"),
            movies(votes = 500, kw = any("cult film", "counterculture")), priority = 0.4, taste = setOf(Gn.COMEDY, Gn.SCIFI)),
        d(53, "award-winning-movies", "Award-Winning Movies", Editorial, Movies, seeds("award-winning-movies", "oscar-best-picture"),
            filter = CandidateFilter(curatedOnly = true), priority = 0.5, viewAll = "oscar-best-picture", reason = "Best Picture winners"),
        d(54, "award-winning-series", "Award-Winning Series", Editorial, Series, seeds("award-winning-series", "emmy-series"),
            filter = CandidateFilter(curatedOnly = true), priority = 0.5, viewAll = "emmy-series"),
        d(55, "hidden-masterpieces", "Hidden Masterpieces", Editorial, Movies, seeds("hidden-masterpieces"),
            movies("vote_average.gte" to "7.4", votes = 300, rated = false, sort = "vote_average.desc"),
            filter = CandidateFilter(minQuality = 7.0, maxPopularityPercentile = 0.5), priority = 0.45),
        d(56, "true-stories", "Based on True Stories", Editorial, Movies, seeds("true-stories"),
            movies(votes = 1000, kw = any("based on true story", "biography", "historical figure", "historical event", "true events")),
            filter = CandidateFilter(genresNone = setOf(Gn.DOCUMENTARY)), priority = 0.5, taste = setOf(Gn.DRAMA, Gn.HISTORY)),
        d(57, "one-season-wonders", "One-Season Wonders", Editorial, Series, seeds("one-season-wonders"),
            filter = CandidateFilter(curatedOnly = true, exactSeasons = 1), priority = 0.35, min = 5),
        d(58, "limited-series", "Limited Series", Editorial, Series, seeds("limited-series", "limited-series"),
            series("with_type" to "2", votes = 300),
            filter = CandidateFilter(miniseries = true), priority = 0.5, taste = setOf(Gn.DRAMA, Gn.CRIME)),
        d(59, "completed-series", "Completed Series to Binge", Editorial, Series, seeds("completed-series", "complete-series"),
            series("with_status" to "3", "vote_average.gte" to "7.8", votes = 1000),
            filter = CandidateFilter(seriesEnded = true), priority = 0.5, context = at(weekend = true)),
        d(60, "book-to-screen", "Book to Screen", Editorial, Mixed, seeds("book-to-screen"),
            movies(votes = 1500, kw = any("based on novel or book", "literary adaptation", "based on children's book", "based on short story")),
            priority = 0.45),
        d(61, "visually-stunning", "Visually Stunning Movies", Editorial, Movies, seeds("visually-stunning", "visually-stunning"),
            filter = CandidateFilter(curatedOnly = true), priority = 0.4),
        d(62, "incredible-soundtracks", "Movies With Incredible Soundtracks", Editorial, Movies, seeds("incredible-soundtracks"),
            filter = CandidateFilter(curatedOnly = true), priority = 0.35, min = 6),
        d(63, "international-cinema", "International Cinema", Editorial, Movies, seeds("international-cinema"),
            movies("with_original_language" to "fr|es|ko|ja|it|de|da|sv|pt|fa|ar|hi|zh|no|pl|tr", "vote_average.gte" to "7.3", votes = 500, rated = false),
            filter = CandidateFilter(languagesNot = setOf("en"), minQuality = 7.0), priority = 0.45),
        d(64, "stand-up-comedy", "Stand-Up Comedy", Editorial, Movies, seeds("stand-up-comedy"),
            movies(votes = 30, rated = false, kw = any("stand-up comedy", "stand-up comedian", "comedy special")),
            priority = 0.35, taste = setOf(Gn.COMEDY)),
        d(65, "music-concert-films", "Music & Concert Films", Editorial, Mixed, seeds("music-concert-films", "music-docs"),
            movies("with_genres" to genres(Gn.DOCUMENTARY, Gn.MUSIC), votes = 50, rated = false, kw = any("concert", "concert film", "live performance", "music documentary", "musician")),
            filter = CandidateFilter(genresAny = setOf(Gn.DOCUMENTARY, Gn.MUSIC)), priority = 0.3, taste = setOf(Gn.MUSIC, Gn.DOCUMENTARY)),
        d(66, "nostalgia-80s", "80s Nostalgia", Editorial, Movies, seeds("nostalgia-80s", "80s-classics"),
            movies("primary_release_date.gte" to "1980-01-01", "primary_release_date.lte" to "1989-12-31", votes = 1500, rated = false),
            filter = CandidateFilter(yearFrom = 1980, yearTo = 1989), priority = 0.4),
        d(67, "nostalgia-90s", "90s Nostalgia", Editorial, Mixed, seeds("nostalgia-90s", "90s-nostalgia"),
            movies("primary_release_date.gte" to "1990-01-01", "primary_release_date.lte" to "1999-12-31", votes = 2000),
            filter = CandidateFilter(yearFrom = 1990, yearTo = 1999), priority = 0.4),
        d(68, "nostalgia-2000s", "2000s Nostalgia", Editorial, Movies, seeds("nostalgia-2000s"),
            movies("primary_release_date.gte" to "2000-01-01", "primary_release_date.lte" to "2009-12-31", votes = 3000),
            filter = CandidateFilter(yearFrom = 2000, yearTo = 2009), priority = 0.4),
        d(69, "favourites-2010s", "2010s Favourites", Editorial, Movies, seeds("favourites-2010s", "2010s-essentials"),
            movies("primary_release_date.gte" to "2010-01-01", "primary_release_date.lte" to "2019-12-31", votes = 5000),
            filter = CandidateFilter(yearFrom = 2010, yearTo = 2019), priority = 0.4),
        // TMDB ratings are audience ratings, not critics' scores: the honest heading (spec 70).
        d(70, "critically-acclaimed-movies", "Highly Rated Movies", Editorial, Movies,
            movies("vote_average.gte" to "7.5", votes = 300, sort = "vote_average.desc"),
            filter = CandidateFilter(minQuality = 7.4), priority = 0.45, reason = "Rated highly by viewers"),

        // ------------------------------------------------------------------------------------------ Genres & subgenres 71-96
        d(71, "psychological-thrillers", "Psychological Thrillers", Genre, Movies, seeds("psychological-thrillers", "psychological-thrillers"),
            movies("with_genres" to "${Gn.THRILLER}", votes = 800, pool = "movie-thriller", kw = any("psychological thriller", "paranoia", "obsession", "mental breakdown", "unreliable narrator", "manipulation")),
            filter = CandidateFilter(genresAny = setOf(Gn.THRILLER, Gn.MYSTERY, Gn.DRAMA)), taste = setOf(Gn.THRILLER, Gn.MYSTERY), context = at(DayPart.LateNight)),
        d(72, "time-travel", "Time Travel Adventures", Genre, Mixed, seeds("time-travel"),
            movies(votes = 500, kw = any("time travel", "time machine", "time loop", "time paradox", "changing history", "alternate timeline")),
            series(votes = 200, kw = any("time travel", "time machine", "time loop")),
            taste = setOf(Gn.SCIFI, Gn.TV_SCIFI, Gn.ADVENTURE)),
        d(73, "supernatural-mysteries", "Supernatural Mysteries", Genre, Series, seeds("supernatural-mysteries", "paranormal-nights"),
            series(votes = 200, kw = any("supernatural", "paranormal investigation", "ghost", "demon", "unexplained phenomena", "haunted house", "occult")),
            filter = CandidateFilter(genresAny = setOf(Gn.MYSTERY, Gn.TV_SCIFI, Gn.DRAMA)), taste = setOf(Gn.HORROR, Gn.MYSTERY, Gn.TV_SCIFI)),
        d(74, "post-apocalyptic", "Post-Apocalyptic Worlds", Genre, Mixed, seeds("post-apocalyptic", "dystopian-futures"),
            movies(votes = 800, pool = "movie-scifi", kw = any("post-apocalyptic future", "apocalypse", "dystopia", "societal collapse", "nuclear fallout", "pandemic")),
            series(votes = 200, kw = any("post-apocalyptic future", "apocalypse", "dystopia")),
            taste = setOf(Gn.SCIFI, Gn.TV_SCIFI, Gn.ACTION)),
        d(75, "epic-fantasy", "Epic Fantasy Adventures", Genre, Mixed, seeds("epic-fantasy", "epic-fantasy"),
            movies("with_genres" to "${Gn.FANTASY}", votes = 1000, kw = any("high fantasy", "magic", "sword and sorcery", "dragon", "quest", "medieval fantasy", "mythology")),
            series("with_genres" to "${Gn.TV_SCIFI}", votes = 300, kw = any("high fantasy", "magic", "dragon", "sword and sorcery")),
            taste = setOf(Gn.FANTASY, Gn.TV_SCIFI, Gn.ADVENTURE), context = at(weekend = true)),
        d(76, "medical-dramas", "Medical Dramas", Genre, Series, seeds("medical-dramas", "medical-dramas"),
            series("with_genres" to "${Gn.DRAMA}", votes = 150, kw = any("hospital", "doctor", "medical drama", "surgeon", "medical profession")),
            taste = setOf(Gn.DRAMA)),
        d(77, "political-thrillers", "Political Thrillers", Genre, Mixed, seeds("political-thrillers"),
            movies("with_genres" to genres(Gn.THRILLER, Gn.DRAMA), votes = 500, kw = any("political intrigue", "government conspiracy", "political corruption", "president", "diplomacy")),
            series(votes = 150, kw = any("political intrigue", "politics", "president", "government conspiracy")),
            filter = CandidateFilter(genresAny = setOf(Gn.THRILLER, Gn.DRAMA, Gn.TV_WAR, Gn.MYSTERY)), taste = setOf(Gn.THRILLER, Gn.DRAMA)),
        d(78, "legal-dramas", "Legal Dramas", Genre, Mixed, seeds("legal-dramas", "legal-dramas"),
            series(votes = 150, kw = any("lawyer", "courtroom", "legal drama", "law firm")),
            movies(votes = 500, kw = any("courtroom", "trial", "lawyer", "legal drama")),
            filter = CandidateFilter(genresAny = setOf(Gn.DRAMA, Gn.CRIME, Gn.THRILLER)), taste = setOf(Gn.DRAMA, Gn.CRIME)),
        d(79, "small-town-mysteries", "Small-Town Mysteries", Genre, Series, seeds("small-town-mysteries"),
            series("with_genres" to genres(Gn.CRIME, Gn.MYSTERY), votes = 50, kw = KeywordRule(allOf = listOf("small town"))),
            filter = CandidateFilter(genresAny = setOf(Gn.MYSTERY, Gn.CRIME, Gn.DRAMA)), taste = setOf(Gn.MYSTERY, Gn.CRIME)),
        d(80, "coming-of-age", "Coming-of-Age Stories", Genre, Mixed, seeds("coming-of-age"),
            movies(votes = 800, kw = any("coming of age", "teenager", "adolescence", "high school", "first love")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR)), taste = setOf(Gn.DRAMA, Gn.COMEDY)),
        d(81, "period-dramas", "Period Dramas", Genre, Mixed, seeds("period-dramas", "period-pieces"),
            series("with_genres" to "${Gn.DRAMA}", votes = 150, kw = any("period drama", "historical fiction", "victorian era", "edwardian era", "aristocracy")),
            movies("with_genres" to "${Gn.DRAMA}", votes = 500, kw = any("period drama", "historical fiction", "victorian era", "aristocracy")),
            taste = setOf(Gn.DRAMA, Gn.HISTORY, Gn.ROMANCE)),
        d(82, "heist-movies", "Heist Movies", Genre, Mixed, seeds("heist-movies", "heists"),
            movies(votes = 800, kw = any("heist", "bank robbery", "robbery", "con artist", "safecracker", "getaway driver")),
            filter = CandidateFilter(genresAny = setOf(Gn.CRIME, Gn.THRILLER, Gn.ACTION, Gn.COMEDY)), taste = setOf(Gn.CRIME, Gn.THRILLER, Gn.ACTION)),
        d(83, "buddy-comedies", "Buddy Comedies", Genre, Movies, seeds("buddy-comedies"),
            movies("with_genres" to "${Gn.COMEDY}", votes = 800, pool = "movie-comedy", kw = any("buddy comedy", "buddy cop", "unlikely friendship", "best friend", "odd couple")),
            filter = CandidateFilter(genresAll = setOf(Gn.COMEDY)), taste = setOf(Gn.COMEDY, Gn.ACTION)),
        d(84, "animated-adventures", "Animated Adventures", Genre, Movies, seeds("animated-adventures"),
            movies("with_genres" to "${Gn.ANIMATION}", votes = 1500, kw = any("quest", "superhero", "friendship", "journey", "fantasy world", "animated adventure")),
            filter = CandidateFilter(genresAll = setOf(Gn.ANIMATION), genresAny = setOf(Gn.ADVENTURE, Gn.FANTASY, Gn.ACTION, Gn.FAMILY)), taste = setOf(Gn.ANIMATION, Gn.FAMILY, Gn.ADVENTURE)),
        d(85, "musicals", "Musicals & Musical Films", Genre, Movies, seeds("musicals"),
            movies(votes = 300, kw = any("musical", "broadway musical", "stage musical", "based on play or musical", "musical theatre")),
            filter = CandidateFilter(genresAny = setOf(Gn.MUSIC, Gn.DRAMA, Gn.ROMANCE, Gn.COMEDY, Gn.FAMILY, Gn.ANIMATION, Gn.FANTASY)), taste = setOf(Gn.MUSIC, Gn.ROMANCE)),
        d(85, "animated-musicals", "Animated Musicals", Genre, Movies,
            movies("with_genres" to "${Gn.ANIMATION}", votes = 500, kw = any("musical", "song and dance")),
            filter = CandidateFilter(genresAll = setOf(Gn.ANIMATION)), taste = setOf(Gn.ANIMATION, Gn.MUSIC, Gn.FAMILY), parent = "musicals"),
        d(86, "superhero-adventures", "Superhero Adventures", Genre, Mixed, seeds("superhero-adventures"),
            movies(votes = 2000, kw = any("superhero", "superhero team", "based on comic")),
            series(votes = 300, kw = any("superhero", "superhero team", "based on comic")),
            taste = setOf(Gn.ACTION, Gn.SCIFI, Gn.TV_ACTION, Gn.ADVENTURE)),
        d(87, "historical-epics", "Historical Epics", Genre, Movies, seeds("historical-epics"),
            movies("with_genres" to genres(Gn.HISTORY, Gn.WAR), votes = 300, kw = any("historical epic", "ancient rome", "medieval", "empire", "warrior", "historical battle")),
            filter = CandidateFilter(genresAny = setOf(Gn.HISTORY, Gn.WAR, Gn.ADVENTURE, Gn.ACTION)), taste = setOf(Gn.HISTORY, Gn.WAR, Gn.ACTION), context = at(weekend = true)),
        d(88, "survival-stories", "Survival Stories", Genre, Movies, seeds("survival-stories", "against-all-odds"),
            movies("with_genres" to genres(Gn.DRAMA, Gn.THRILLER, Gn.ADVENTURE), votes = 800, kw = any("survival", "stranded", "wilderness", "shipwreck", "isolation", "rescue")),
            taste = setOf(Gn.ADVENTURE, Gn.DRAMA, Gn.THRILLER)),
        d(89, "romantic-comedies", "Romantic Comedies", Genre, Movies, seeds("romantic-comedies", "rom-coms"),
            movies("with_genres" to "${Gn.ROMANCE},${Gn.COMEDY}", votes = 800, pool = "movie-comedy"),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE, Gn.COMEDY)), taste = setOf(Gn.ROMANCE, Gn.COMEDY)),
        d(90, "dark-comedies", "Dark Comedies", Genre, Mixed, seeds("dark-comedies", "dark-comedies"),
            movies("with_genres" to "${Gn.COMEDY}", votes = 800, pool = "movie-comedy", kw = any("dark comedy", "black comedy", "satire", "absurdism")),
            filter = CandidateFilter(genresAny = setOf(Gn.COMEDY, Gn.CRIME, Gn.DRAMA)), taste = setOf(Gn.COMEDY, Gn.CRIME)),
        d(91, "spy-espionage", "Spy & Espionage", Genre, Mixed, seeds("spy-espionage", "spy-thrillers"),
            movies(votes = 1000, kw = any("spy", "espionage", "secret agent", "undercover", "double agent")),
            series(votes = 200, kw = any("spy", "espionage", "secret agent", "double agent")),
            taste = setOf(Gn.ACTION, Gn.THRILLER)),
        d(92, "mystery-box-series", "Mystery Box Series", Genre, Series, seeds("mystery-box-series"),
            series("with_genres" to genres(Gn.MYSTERY, Gn.TV_SCIFI), votes = 300,
                kw = KeywordRule(anyOf = listOf("conspiracy", "hidden truth", "alternate reality", "unexplained phenomena", "secret organization"))),
            filter = CandidateFilter(genresAny = setOf(Gn.MYSTERY, Gn.TV_SCIFI), minQuality = 7.0), taste = setOf(Gn.MYSTERY, Gn.TV_SCIFI)),
        d(93, "space-adventures", "Space Adventures", Genre, Mixed, seeds("space-adventures", "space-exploration"),
            movies(votes = 1000, pool = "movie-scifi", kw = any("outer space", "space exploration", "spaceship", "astronaut", "space opera", "space colony", "alien planet")),
            series(votes = 200, kw = any("outer space", "space exploration", "spaceship", "space opera")),
            filter = CandidateFilter(genresAny = setOf(Gn.SCIFI, Gn.TV_SCIFI, Gn.ADVENTURE)), taste = setOf(Gn.SCIFI, Gn.TV_SCIFI)),
        d(94, "whodunits", "Whodunits", Genre, Mixed, seeds("whodunits", "murder-mysteries"),
            movies(votes = 500, kw = any("whodunit", "murder mystery", "locked room mystery")),
            series(votes = 150, kw = any("whodunit", "murder mystery")),
            filter = CandidateFilter(genresAny = setOf(Gn.MYSTERY, Gn.CRIME, Gn.COMEDY)), taste = setOf(Gn.MYSTERY, Gn.CRIME)),
        // Speculative AND emotional evidence: science fiction genre and one of the emotional themes, both required.
        d(95, "emotional-sci-fi", "Emotional Science Fiction", Genre, Movies, seeds("emotional-sci-fi"),
            movies("with_genres" to "${Gn.SCIFI}", votes = 800, pool = "movie-scifi",
                kw = any("human connection", "grief", "parent child relationship", "memory", "love", "sacrifice")),
            filter = CandidateFilter(genresAll = setOf(Gn.SCIFI)), taste = setOf(Gn.SCIFI, Gn.DRAMA)),
        d(96, "genre-spotlight", "Genre Spotlight", Genre, Mixed,
            Variants(listOf("binge-worthy-series", "edge-of-your-seat-thrillers", "crime-dramas", "sci-fi-fantasy", "anime", "korean-dramas",
                "documentaries", "scary-good-horror", "workplace-comedies", "you-might-have-missed", "explore-by-mood", "westerns", "war-dramas",
                "courtroom-thrillers", "canadian-cinema", "french-language-films", "historical-documentaries", "sports-movies",
                "biographical-dramas", "disaster-movies", "monster-movies", "adult-animation", "animated-classics"))),

        // Genre Spotlight variants (96.x)
        d(96, "binge-worthy-series", "Binge-Worthy Series", Genre, Series, seeds("binge-worthy-series"),
            series("vote_average.gte" to "8", votes = 1500, kw = any("serialized story", "cliffhanger", "conspiracy", "family conflict")),
            series("vote_average.gte" to "8", votes = 1500),
            layout = RowLayout.Landscape, parent = "genre-spotlight", priority = 0.55, taste = setOf(Gn.DRAMA, Gn.CRIME, Gn.TV_SCIFI)),
        d(96, "edge-of-your-seat-thrillers", "Edge-of-Your-Seat Thrillers", Genre, Movies, seeds("edge-of-your-seat-thrillers", "edge-of-your-seat"),
            movies("with_genres" to "${Gn.THRILLER}", votes = 800, pool = "movie-thriller", kw = any("suspense", "investigation", "danger", "kidnapping", "psychological thriller")),
            filter = CandidateFilter(genresAll = setOf(Gn.THRILLER)), parent = "genre-spotlight", taste = setOf(Gn.THRILLER, Gn.CRIME), context = at(DayPart.LateNight)),
        d(96, "crime-dramas", "Crime Dramas", Genre, Series, seeds("crime-dramas"),
            series("with_genres" to "${Gn.CRIME}", votes = 300, kw = any("crime investigation", "police", "organized crime", "detective", "criminal underworld")),
            series("with_genres" to "${Gn.CRIME}", votes = 300),
            filter = CandidateFilter(genresAll = setOf(Gn.CRIME)), parent = "genre-spotlight", taste = setOf(Gn.CRIME, Gn.DRAMA)),
        d(96, "sci-fi-fantasy", "Sci-Fi & Fantasy", Genre, Mixed, seeds("sci-fi-fantasy"),
            movies("with_genres" to genres(Gn.SCIFI, Gn.FANTASY), votes = 1000, pool = "movie-scifi"),
            series("with_genres" to "${Gn.TV_SCIFI}", votes = 300),
            filter = CandidateFilter(genresAny = setOf(Gn.SCIFI, Gn.FANTASY, Gn.TV_SCIFI)), parent = "genre-spotlight", taste = setOf(Gn.SCIFI, Gn.FANTASY, Gn.TV_SCIFI)),
        // Japanese animation evidence: animation genre AND Japanese original language AND Japanese origin.
        d(96, "anime", "Anime", Genre, Mixed, seeds("anime", "anime-beginners"),
            series("with_genres" to "${Gn.ANIMATION}", "with_original_language" to "ja", "with_origin_country" to "JP", votes = 200),
            movies("with_genres" to "${Gn.ANIMATION}", "with_original_language" to "ja", votes = 500, rated = false),
            filter = CandidateFilter(genresAll = setOf(Gn.ANIMATION), languages = setOf("ja")), parent = "genre-spotlight", taste = setOf(Gn.ANIMATION)),
        d(96, "korean-dramas", "Korean Dramas", Genre, Series, seeds("korean-dramas", "korean-dramas"),
            series("with_genres" to "${Gn.DRAMA}", "with_original_language" to "ko", "with_origin_country" to "KR", votes = 100),
            filter = CandidateFilter(languages = setOf("ko")), parent = "genre-spotlight", taste = setOf(Gn.DRAMA, Gn.ROMANCE)),
        d(96, "documentaries", "Documentaries", Genre, Mixed, seeds("documentaries", "essential-docs"),
            movies("with_genres" to "${Gn.DOCUMENTARY}", votes = 300, rated = false),
            series("with_genres" to "${Gn.DOCUMENTARY}", votes = 100),
            filter = CandidateFilter(genresAll = setOf(Gn.DOCUMENTARY)), parent = "genre-spotlight", taste = setOf(Gn.DOCUMENTARY), context = at(DayPart.Daytime)),
        // Horror must be the film's own genre: a horror keyword never turns an action or adventure film into horror.
        d(96, "scary-good-horror", "Scary Good Horror", Genre, Movies, seeds("scary-good-horror"),
            movies("with_genres" to "${Gn.HORROR}", votes = 800, kw = any("haunting", "supernatural horror", "demon", "slasher", "psychological horror")),
            movies("with_genres" to "${Gn.HORROR}", votes = 1500),
            filter = CandidateFilter(genresAll = setOf(Gn.HORROR), primaryGenreNot = setOf(Gn.ACTION, Gn.ADVENTURE)), parent = "genre-spotlight",
            taste = setOf(Gn.HORROR), context = at(DayPart.LateNight)),
        d(96, "workplace-comedies", "Workplace Comedies", Genre, Series, seeds("workplace-comedies", "mockumentaries"),
            series("with_genres" to "${Gn.COMEDY}", votes = 50, kw = any("workplace comedy", "office", "mockumentary", "coworker")),
            filter = CandidateFilter(genresAll = setOf(Gn.COMEDY)), parent = "genre-spotlight", taste = setOf(Gn.COMEDY), context = at(DayPart.Morning)),
        d(96, "you-might-have-missed", "You Might Have Missed", Genre, Mixed, Personal(PersonalSource.YouMightHaveMissed),
            filter = CandidateFilter(minAgeDays = 90), layout = RowLayout.CaptionedPoster, parent = "genre-spotlight", requires = SignalRequirement.History, priority = 0.55),
        d(96, "explore-by-mood", "Explore by Mood", Genre, Mixed, Collections(emptyList(), pickFromCategory = "Moods"),
            layout = RowLayout.CollectionCards, parent = "genre-spotlight", min = 4, priority = 0.35),
        d(96, "westerns", "Westerns", Genre, Movies, movies("with_genres" to "${Gn.WESTERN}", votes = 500, rated = false),
            filter = CandidateFilter(genresAll = setOf(Gn.WESTERN)), parent = "genre-spotlight", taste = setOf(Gn.WESTERN)),
        d(96, "war-dramas", "War Dramas", Genre, Movies, movies("with_genres" to "${Gn.WAR},${Gn.DRAMA}", votes = 800),
            filter = CandidateFilter(genresAll = setOf(Gn.WAR)), parent = "genre-spotlight", taste = setOf(Gn.WAR, Gn.HISTORY)),
        d(96, "courtroom-thrillers", "Courtroom Thrillers", Genre, Movies,
            movies("with_genres" to genres(Gn.THRILLER, Gn.DRAMA, Gn.CRIME), votes = 300, kw = any("courtroom", "legal thriller")),
            parent = "genre-spotlight", taste = setOf(Gn.THRILLER, Gn.CRIME)),
        d(96, "canadian-cinema", "Canadian Cinema", Genre, Movies, Curated("none", listOf("canadian-cinema")),
            movies("with_origin_country" to "CA", votes = 300, rated = false),
            filter = CandidateFilter(originCountries = setOf("CA")), parent = "genre-spotlight", priority = 0.4),
        d(96, "french-language-films", "French-Language Films", Genre, Movies, Curated("none", listOf("french-cinema")),
            movies("with_original_language" to "fr", "vote_average.gte" to "6.8", votes = 300, rated = false),
            filter = CandidateFilter(languages = setOf("fr")), parent = "genre-spotlight", priority = 0.35),
        d(96, "historical-documentaries", "Historical Documentaries", Genre, Mixed, Curated("none", listOf("historical-events")),
            movies("with_genres" to "${Gn.DOCUMENTARY},${Gn.HISTORY}", votes = 25, rated = false),
            filter = CandidateFilter(genresAll = setOf(Gn.DOCUMENTARY)), parent = "genre-spotlight", taste = setOf(Gn.DOCUMENTARY, Gn.HISTORY)),
        d(96, "sports-movies", "Sports Movies", Genre, Movies, Curated("none", listOf("inspirational-sports")),
            movies(votes = 300, kw = any("sports")),
            parent = "genre-spotlight", taste = setOf(Gn.DRAMA)),
        d(96, "biographical-dramas", "Biographical Dramas", Genre, Movies,
            movies("with_genres" to "${Gn.DRAMA}", votes = 1000, kw = any("biography")),
            filter = CandidateFilter(genresNone = setOf(Gn.DOCUMENTARY)), parent = "genre-spotlight", taste = setOf(Gn.DRAMA, Gn.HISTORY)),
        d(96, "disaster-movies", "Disaster Movies", Genre, Movies,
            movies("with_genres" to genres(Gn.ACTION, Gn.ADVENTURE, Gn.THRILLER, Gn.SCIFI), votes = 300, kw = any("disaster", "natural disaster")),
            parent = "genre-spotlight", taste = setOf(Gn.ACTION, Gn.ADVENTURE)),
        d(96, "monster-movies", "Monster Movies", Genre, Movies,
            movies("with_genres" to genres(Gn.HORROR, Gn.SCIFI, Gn.ACTION, Gn.ADVENTURE), votes = 500, kw = any("giant monster", "kaiju", "monster")),
            parent = "genre-spotlight", taste = setOf(Gn.HORROR, Gn.SCIFI, Gn.ACTION)),
        d(96, "adult-animation", "Adult Animation", Genre, Series, Curated("none", listOf("adult-animation")),
            series("with_genres" to "${Gn.ANIMATION}", "without_genres" to "10762,10751,10767,10763", "with_original_language" to "en", votes = 100, kw = any("adult animation")),
            filter = CandidateFilter(genresAll = setOf(Gn.ANIMATION), genresNone = setOf(Gn.KIDS, Gn.FAMILY)), parent = "genre-spotlight", taste = setOf(Gn.ANIMATION, Gn.COMEDY)),
        d(96, "animated-classics", "Animated Classics", Genre, Movies, Curated("none", listOf("disney-classics")),
            movies("with_genres" to "${Gn.ANIMATION}", "primary_release_date.lte" to "2000-12-31", votes = 1000, rated = false),
            filter = CandidateFilter(genresAll = setOf(Gn.ANIMATION), yearTo = 2000), parent = "genre-spotlight", taste = setOf(Gn.ANIMATION, Gn.FAMILY)),

        // International Cinema regional variants (63.x)
        d(63, "european-cinema", "European Cinema", Editorial, Movies, Curated("none", listOf("european-arthouse")),
            movies("with_original_language" to "fr|de|it|es|da|sv|no|pl|nl|pt|fi", "vote_average.gte" to "7.2", votes = 500, rated = false),
            filter = CandidateFilter(languagesNot = setOf("en")), parent = "international-cinema", priority = 0.4),
        d(63, "latin-american-cinema", "Latin American Cinema", Editorial, Movies, Curated("none", listOf("latin-american-cinema")),
            movies("with_origin_country" to "MX|AR|BR|CL|CO|PE|UY|CU", "vote_average.gte" to "7.0", votes = 200, rated = false),
            filter = CandidateFilter(languages = setOf("es", "pt")), parent = "international-cinema", priority = 0.35),
        d(63, "japanese-cinema", "Japanese Cinema", Editorial, Movies, Curated("none", listOf("japanese-cinema")),
            movies("with_original_language" to "ja", "without_genres" to "${Gn.ANIMATION}", "vote_average.gte" to "7.2", votes = 300, rated = false),
            filter = CandidateFilter(languages = setOf("ja"), genresNone = setOf(Gn.ANIMATION)), parent = "international-cinema", priority = 0.35),
        d(63, "middle-eastern-cinema", "Middle Eastern Cinema", Editorial, Movies,
            movies("with_original_language" to "fa|ar|he|tr", "vote_average.gte" to "7.0", votes = 150, rated = false),
            filter = CandidateFilter(languages = setOf("fa", "ar", "he", "tr")), parent = "international-cinema", priority = 0.3),

        // ------------------------------------------------------------------------------------------ Seasonal 97-110
        d(97, "christmas-classics", "Christmas Classics", Seasonal, Movies, seeds("christmas-classics", "christmas-classics"),
            movies(votes = 300, kw = any("christmas", "christmas eve", "santa claus", "christmas spirit", "christmas miracle")),
            context = season("christmas"), priority = 0.6, viewAll = "christmas-classics"),
        d(98, "christmas-romance", "Christmas Romance", Seasonal, Movies, seeds("christmas-romance", "christmas-romance"),
            movies("with_genres" to "${Gn.ROMANCE}", votes = 100, kw = KeywordRule(allOf = listOf("christmas"))),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE)), context = season("christmas"), priority = 0.5, taste = setOf(Gn.ROMANCE)),
        d(99, "christmas-comedies", "Christmas Comedies", Seasonal, Movies, seeds("christmas-comedies"),
            movies("with_genres" to "${Gn.COMEDY}", votes = 300, kw = KeywordRule(allOf = listOf("christmas"))),
            filter = CandidateFilter(genresAll = setOf(Gn.COMEDY)), context = season("christmas"), priority = 0.5, taste = setOf(Gn.COMEDY)),
        d(99, "christmas-family-specials", "Christmas Movies for the Whole Family", Seasonal, Movies, seeds("christmas-family-specials"),
            movies("with_genres" to "${Gn.FAMILY}", "certification.lte" to "PG", votes = 100, kw = KeywordRule(allOf = listOf("christmas"))),
            movies("with_genres" to "${Gn.ANIMATION}", "certification.lte" to "PG", votes = 40, kw = KeywordRule(allOf = listOf("christmas"))),
            filter = FAMILY_FILTER, context = season("christmas"), priority = 0.5, parent = "christmas-comedies", taste = setOf(Gn.FAMILY, Gn.ANIMATION)),
        d(100, "christmas-episodes", "Christmas Episodes", Seasonal, Series, Episodes("christmas-episodes"),
            layout = RowLayout.Episode, dup = DuplicatePolicy.Exempt, context = season("christmas"), priority = 0.6, viewAll = "christmas-episodes"),
        d(101, "cozy-winter", "Cozy Winter Watches", Seasonal, Mixed, seeds("cozy-winter", "cozy-winter"),
            movies(votes = 500, kw = any("winter", "snow", "cozy")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR, Gn.THRILLER)), context = season("winter"), priority = 0.4),
        d(102, "halloween-horror-classics", "Halloween Horror Classics", Seasonal, Movies, seeds("halloween-horror-classics", "halloween-essentials"),
            movies("with_genres" to "${Gn.HORROR}", votes = 800, kw = any("halloween", "slasher", "haunted house", "witch", "ghost", "supernatural horror")),
            filter = CandidateFilter(genresAll = setOf(Gn.HORROR)), context = season("halloween"), priority = 0.6, taste = setOf(Gn.HORROR)),
        d(103, "family-halloween", "Family-Friendly Halloween", Seasonal, Movies, seeds("family-halloween", "family-frights"),
            movies("with_genres" to genres(Gn.FAMILY, Gn.ANIMATION), "certification.lte" to "PG", votes = 300, kw = any("halloween", "witch", "ghost", "monster")),
            filter = CandidateFilter(genresNone = setOf(Gn.CRIME, Gn.WAR, Gn.THRILLER), familySafe = true), context = season("halloween"), priority = 0.5, taste = setOf(Gn.FAMILY, Gn.ANIMATION)),
        d(104, "halloween-episodes", "Halloween Episodes", Seasonal, Series, Episodes("halloween-episodes"),
            layout = RowLayout.Episode, dup = DuplicatePolicy.Exempt, context = season("halloween"), priority = 0.6, viewAll = "halloween-episodes"),
        d(105, "valentines", "Valentine's Day Movies", Seasonal, Movies, seeds("valentines", "valentines"),
            movies("with_genres" to "${Gn.ROMANCE}", votes = 400, kw = any("valentine's day", "true love", "love story")),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE)), context = season("valentines"), priority = 0.6, taste = setOf(Gn.ROMANCE)),
        d(105, "romantic-classics", "Romantic Classics", Seasonal, Movies, Curated("none", listOf("romantic-classics")),
            movies("with_genres" to "${Gn.ROMANCE}", "primary_release_date.lte" to "1999-12-31", votes = 800, rated = false),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE), yearTo = 1999), context = season("valentines"), parent = "valentines", priority = 0.45),
        d(105, "valentines-rom-coms", "Valentine's Romantic Comedies", Seasonal, Movies, seeds("romantic-comedies"),
            movies("with_genres" to "${Gn.ROMANCE},${Gn.COMEDY}", votes = 1000, pool = "movie-comedy"),
            filter = CandidateFilter(genresAll = setOf(Gn.ROMANCE, Gn.COMEDY)), context = season("valentines"), parent = "valentines", priority = 0.45),
        // Verified winners only (Explore's official lists); no nominee data is kept, so nothing is called a nominee.
        d(106, "award-season-spotlight", "Award Season Spotlight", Seasonal, Movies, Curated("award-winning-movies", listOf("oscar-best-picture", "bafta", "golden-globes")),
            filter = CandidateFilter(curatedOnly = true), context = season("awards"), priority = 0.55, reason = "Award winners"),
        d(107, "summer-blockbusters", "Summer Blockbusters", Seasonal, Movies, seeds("summer-blockbusters", "summer-blockbusters"),
            movies("with_genres" to genres(Gn.ACTION, Gn.ADVENTURE, Gn.SCIFI), votes = 5000, sort = "revenue.desc"),
            context = season("summer"), priority = 0.55, taste = setOf(Gn.ACTION, Gn.ADVENTURE, Gn.SCIFI)),
        d(108, "summer-road-trips", "Summer Adventures & Road Trips", Seasonal, Movies, seeds("summer-road-trips", "road-trips"),
            movies(votes = 500, kw = any("road trip", "summer vacation", "summer camp", "family vacation", "travel")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR)), context = season("summer"), priority = 0.5),
        d(108, "spring-break", "Spring Break Movies", Seasonal, Movies,
            movies(votes = 200, kw = any("spring break", "road trip", "summer vacation")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR)), context = season("spring-break"), parent = "summer-road-trips", priority = 0.45),
        d(109, "back-to-school", "Back to School", Seasonal, Mixed, seeds("back-to-school"),
            movies(votes = 800, kw = any("school", "high school", "teacher", "college", "school life")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR)), context = season("back-to-school"), priority = 0.5),
        d(110, "cozy-autumn-fresh-starts", "Cozy Autumn & Fresh Starts", Seasonal, Mixed,
            Variants(listOf("cozy-autumn", "family-gatherings", "new-year-new-adventures", "inspirational-movies", "fresh-starts")),
            context = season("autumn", "family-gatherings", "family-gatherings-ca", "fresh-starts")),
        d(110, "cozy-autumn", "Cozy Autumn Movies", Seasonal, Mixed, seeds("cozy-autumn"),
            movies(votes = 500, kw = any("autumn", "small town", "self discovery", "personal growth", "second chance")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR, Gn.THRILLER, Gn.WAR)), context = season("autumn"), parent = "cozy-autumn-fresh-starts", priority = 0.45),
        d(110, "family-gatherings", "Family Gatherings", Seasonal, Movies,
            movies("with_genres" to genres(Gn.COMEDY, Gn.DRAMA, Gn.FAMILY), votes = 500, kw = any("family gathering", "family")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR, Gn.THRILLER)), context = season("family-gatherings", "family-gatherings-ca"), parent = "cozy-autumn-fresh-starts", priority = 0.45),
        d(110, "new-year-new-adventures", "New Year, New Adventures", Seasonal, Movies, Curated("none", listOf("new-years")),
            movies("with_genres" to genres(Gn.ADVENTURE, Gn.COMEDY, Gn.DRAMA), votes = 150, kw = any("new year's eve", "new beginning", "self discovery")),
            context = season("fresh-starts"), parent = "cozy-autumn-fresh-starts", priority = 0.45),
        d(110, "inspirational-movies", "Inspirational Movies", Seasonal, Movies,
            movies("with_genres" to "${Gn.DRAMA}", "vote_average.gte" to "6.8", votes = 300, kw = any("underdog", "personal growth", "new beginning", "inspirational")),
            context = season("fresh-starts"), parent = "cozy-autumn-fresh-starts", priority = 0.45),
        d(110, "fresh-starts", "Fresh Starts", Seasonal, Movies, Curated("none", listOf("fresh-starts")),
            movies(votes = 300, kw = any("new beginning", "second chance", "self discovery")),
            filter = CandidateFilter(genresNone = setOf(Gn.HORROR)), context = season("fresh-starts"), parent = "cozy-autumn-fresh-starts", priority = 0.45),
    )

    private val byId: Map<String, HomeRowDefinition> = definitions.associateBy { it.id }

    operator fun get(id: String): HomeRowDefinition? = byId[id]

    /** The 110 primary definitions (one per spec number; variants excluded). */
    val primary: List<HomeRowDefinition> get() = definitions.filter { it.parent == null }

    /** Concrete variants of a parent definition. */
    fun variants(parentId: String): List<HomeRowDefinition> = definitions.filter { it.parent == parentId }

    /** Every definition that can fill a row by itself (primaries without a [CandidateSource.Variants] source, and variants). */
    val selectable: List<HomeRowDefinition> get() = definitions.filter { def -> def.enabled && def.sources.none { it is Variants } }

    /** Every keyword term the catalogue uses. */
    fun keywordTerms(): Set<String> = definitions.flatMap { def ->
        (def.sources + def.fallback).filterIsInstance<Discover>().flatMap { s -> s.keywords?.let { it.anyOf + it.allOf + it.noneOf }.orEmpty() }
    }.toSet()
}
