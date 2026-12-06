package com.nuvio.app.features.providerhub

/**
 * The rows every hub can draw from. Each is a TMDB discover query (the engine adds the service, region and a vote floor), so
 * the same "Heist Movies" row means "heist films on Netflix in Canada" in the Netflix hub and "...on Peacock in the US" in
 * Peacock's. A row the service has too few titles for simply does not appear there.
 *
 * Every keyword, genre, company and network id here was checked against TMDB on 2026-12-05 (scripts in the progress doc).
 * Dates are tokens the engine fills in on the day: {TODAY}, {DAYS:-90} (90 days ago), {DAYS:60} (in 60 days).
 */
internal object ProviderRowLibrary {

    // ---------------------------------------------------------------------------------------------- TMDB ids

    object G {
        // Films
        const val ACTION = 28; const val ADVENTURE = 12; const val ANIMATION = 16; const val COMEDY = 35; const val CRIME = 80
        const val DOCUMENTARY = 99; const val DRAMA = 18; const val FAMILY = 10751; const val FANTASY = 14; const val HISTORY = 36
        const val HORROR = 27; const val MUSIC = 10402; const val MYSTERY = 9648; const val ROMANCE = 10749; const val SCIFI = 878
        const val THRILLER = 53; const val WAR = 10752; const val WESTERN = 37

        // Series
        const val TV_ACTION = 10759; const val TV_KIDS = 10762; const val TV_REALITY = 10764; const val TV_SCIFI = 10765
        const val TV_WAR_POLITICS = 10768; const val TV_SOAP = 10766
    }

    object K {
        const val HEIST = 10051; const val SPY = 470; const val SUPERHERO = 9715; const val TIME_TRAVEL = 4379; const val ZOMBIE = 12377
        const val VAMPIRE = 3133; const val WITCH = 616; const val SERIAL_KILLER = 10714; const val TRUE_CRIME = 33722
        const val STAND_UP = 9716; const val SITCOM = 193171; const val WORKPLACE_COMEDY = 210605; const val ROMCOM = 389245
        const val TEEN_DRAMA = 193400; const val COMING_OF_AGE = 10683; const val SPORTS = 6075; const val BASKETBALL = 6496
        const val SOCCER = 13042; const val AMERICAN_FOOTBALL = 579; const val ICE_HOCKEY = 6483; const val BOXING = 209476
        const val WRESTLING = 5970; const val COOKING = 1918; const val COOKING_COMPETITION = 222083; const val BAKING = 182282
        const val DATING_SHOW = 215119; const val REALITY_COMPETITION = 250845; const val TALENT_SHOW = 8290; const val GAME_SHOW = 4325
        const val HOME_RENOVATION = 182804; const val REAL_ESTATE = 179867; const val FASHION = 15479; const val MAKEOVER = 34130
        const val SURVIVAL = 10349; const val POST_APOCALYPTIC = 4458; const val CYBERPUNK = 12190; const val SPACE_OPERA = 161176
        const val ALIEN_INVASION = 14909; const val FOUND_FOOTAGE = 163053; const val FOLK_HORROR = 209568; const val SLASHER = 12339
        const val PSYCH_THRILLER = 12565; const val POLITICAL_THRILLER = 209817; const val COURTROOM_DRAMA = 214780
        const val LEGAL_DRAMA = 222517; const val POLICE_PROCEDURAL = 268067; const val ANIME = 210024; const val BASED_ON_MANGA = 13141
        const val BASED_ON_VIDEO_GAME = 41645; const val DINOSAUR = 12616; const val SHARK = 15097; const val WILDLIFE = 9902
        const val NATURE_DOC = 221355; const val SPACE_EXPLORATION = 191132; const val MUSICAL = 4344; const val PRINCESS = 7376
        const val FAIRY_TALE = 3205; const val PIRATE = 12988; const val ROYALTY = 9920; const val BIOGRAPHY = 5565
        const val TRUE_STORY = 9672; const val ROAD_TRIP = 7312; const val REVENGE = 9748; const val MARTIAL_ARTS = 779
        const val ASSASSIN = 782; const val CAR_CHASE = 382327; const val MILITARY = 162365; const val CHRISTMAS = 207317
        const val HALLOWEEN = 3335; const val VALENTINES = 160404; const val SUMMER = 13088; const val WEDDING = 13027
        const val HIGH_SCHOOL = 6270; const val COLLEGE = 3616; const val PRISON = 378; const val CULT = 6158
        const val NATURAL_DISASTER = 5096; const val PANDEMIC = 188973; const val AI = 310; const val ROBOT = 14544; const val MAGIC = 2343
        const val DRAGON = 12554; const val MYTHOLOGY = 2035; const val MINISERIES = 11162; const val COMEDY_SPECIAL = 362573
        const val SKETCH = 156203; const val MOCKUMENTARY = 11800; const val DARK_COMEDY = 10123; const val SATIRE = 8201
        const val PARODY = 9755; const val SPOOF = 11931; const val FRIENDSHIP = 6054; const val LGBT = 158718; const val AFRICAN_AMERICAN = 256015
        const val INDIGENOUS = 1551; const val ASIAN_AMERICAN = 280028; const val THANKSGIVING = 4543; const val NEW_YEARS_EVE = 613
        const val EASTER = 9921; const val MOTHERS_DAY = 173983; const val MEDICAL_DRAMA = 208788; const val MURDER_MYSTERY = 207046
        const val BASED_ON_NOVEL = 818; const val ALTERNATE_REALITY = 175629; const val CONSPIRACY = 10410; const val ORGANIZED_CRIME = 10291
        const val DETECTIVE = 703; const val FEEL_GOOD = 383896; const val HEARTWARMING = 319357; const val KAIJU = 161791
        const val DYSTOPIA = 4565; const val ESPIONAGE = 5265; const val HAUNTED_HOUSE = 3358; const val GHOST = 162846; const val DEMON = 15001
        const val ADULT_ANIMATION = 161919; const val MUSIC_DOC = 246377; const val CONCERT_FILM = 156205; const val BROADWAY = 165241
        const val HISTORICAL_EPIC = 278700; const val EXISTENTIALISM = 181324; const val MORAL_DILEMMA = 198423; const val FAMILY_KW = 18035
        const val NONLINEAR = 157171; const val PARALLEL_UNIVERSE = 243230; const val MONSTER = 1299; const val GIANT_MONSTER = 11100
        const val HIGH_FANTASY = 211227; const val MEDIEVAL = 161257; const val LIMITED_SERIES = 11162; const val CHRISTMAS_EVE = 260365
        const val HOLIDAY = 65; const val WOMEN = 298721; const val FEMINISM = 2383
    }

    /** TMDB series status filter: 0 returning, 3 ended, 4 cancelled. Series type: 2 miniseries, 3 reality, 4 scripted. */
    private const val RETURNING = "0"

    // ---------------------------------------------------------------------------------------------- Builders

    private fun ids(vararg v: Int): String = v.joinToString("|")
    private fun all(vararg v: Int): String = v.joinToString(",")

    /** A row of one or both media. */
    private fun row(
        id: String,
        title: String,
        family: HubFamily,
        movie: Map<String, String>? = null,
        tv: Map<String, String>? = null,
        layout: HubLayout = HubLayout.Poster,
        months: Set<Int>? = null,
        major: Boolean = false,
        minItems: Int = 6,
    ) = HubRowDef(id, title, family, movie = movie, tv = tv, layout = layout, months = months, majorCategory = major, minItems = minItems)

    private fun kw(id: String, title: String, family: HubFamily, keyword: Int, movies: Boolean = true, shows: Boolean = true, months: Set<Int>? = null) =
        row(id, title, family, movie = if (movies) mapOf("with_keywords" to "$keyword") else null, tv = if (shows) mapOf("with_keywords" to "$keyword") else null, months = months)

    private fun kwAny(id: String, title: String, family: HubFamily, vararg keywords: Int, movies: Boolean = true, shows: Boolean = true, months: Set<Int>? = null) =
        row(id, title, family, movie = if (movies) mapOf("with_keywords" to ids(*keywords)) else null, tv = if (shows) mapOf("with_keywords" to ids(*keywords)) else null, months = months)

    private fun mg(id: String, title: String, family: HubFamily, genres: String, extra: Map<String, String> = emptyMap(), major: Boolean = false) =
        row(id, title, family, movie = mapOf("with_genres" to genres) + extra, major = major)

    private fun tg(id: String, title: String, family: HubFamily, genres: String, extra: Map<String, String> = emptyMap(), major: Boolean = false) =
        row(id, title, family, tv = mapOf("with_genres" to genres) + extra, major = major)

    private fun lang(id: String, title: String, languages: String, family: HubFamily = HubFamily.International) =
        row(id, title, family, movie = mapOf("with_original_language" to languages), tv = mapOf("with_original_language" to languages))

    private fun country(id: String, title: String, countries: String, family: HubFamily = HubFamily.International) =
        row(id, title, family, movie = mapOf("with_origin_country" to countries), tv = mapOf("with_origin_country" to countries))

    private fun movieDecade(start: Int) = row(
        "decade-movies-$start", "Movies From the ${start}s", HubFamily.Decades,
        movie = mapOf("primary_release_date.gte" to "$start-01-01", "primary_release_date.lte" to "${start + 9}-12-31"),
    )

    private fun tvDecade(start: Int) = row(
        "decade-shows-$start", "Shows From the ${start}s", HubFamily.Decades,
        tv = mapOf("first_air_date.gte" to "$start-01-01", "first_air_date.lte" to "${start + 9}-12-31"),
    )

    private val CHRISTMAS_MONTHS = setOf(11, 12)
    private val HALLOWEEN_MONTHS = setOf(9, 10)

    // ---------------------------------------------------------------------------------------------- Shared rows

    /** Always-useful catalogue rows, before any theme. */
    val core: List<HubRowDef> = listOf(
        row("popular-movies", "Popular Movies", HubFamily.Popular, movie = emptyMap(), major = true),
        row("popular-shows", "Popular Shows", HubFamily.Popular, tv = emptyMap(), major = true),
        row("trending-now", "Trending Now", HubFamily.Popular, movie = emptyMap(), tv = emptyMap()),
        row("new-releases", "New Releases", HubFamily.Featured, movie = mapOf("primary_release_date.gte" to "{DAYS:-120}", "primary_release_date.lte" to "{TODAY}", "vote_count.gte" to "5"), tv = mapOf("first_air_date.gte" to "{DAYS:-120}", "first_air_date.lte" to "{TODAY}", "vote_count.gte" to "3")),
        row("new-movies", "New Movies", HubFamily.Featured, movie = mapOf("primary_release_date.gte" to "{DAYS:-180}", "primary_release_date.lte" to "{TODAY}", "vote_count.gte" to "5")),
        row("new-series", "New Series", HubFamily.Featured, tv = mapOf("first_air_date.gte" to "{DAYS:-180}", "first_air_date.lte" to "{TODAY}", "vote_count.gte" to "3")),
        row("new-episodes", "New Episodes", HubFamily.Featured, tv = mapOf("air_date.gte" to "{DAYS:-10}", "air_date.lte" to "{TODAY}", "with_status" to RETURNING), layout = HubLayout.Landscape),
        row("coming-soon", "Coming Soon", HubFamily.Featured, movie = mapOf("primary_release_date.gte" to "{DAYS:1}", "primary_release_date.lte" to "{DAYS:90}", "vote_count.gte" to "0", "sort_by" to "primary_release_date.asc"), tv = mapOf("first_air_date.gte" to "{DAYS:1}", "first_air_date.lte" to "{DAYS:90}", "vote_count.gte" to "0", "sort_by" to "first_air_date.asc"), layout = HubLayout.Landscape, minItems = 3),
        row("critically-acclaimed-movies", "Critically Acclaimed Movies", HubFamily.Popular, movie = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "1500"), major = true),
        row("critically-acclaimed-series", "Critically Acclaimed Series", HubFamily.Popular, tv = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "600")),
        row("most-popular-all-time-movies", "Most Popular Movies of All Time", HubFamily.Popular, movie = mapOf("sort_by" to "vote_count.desc")),
        row("most-popular-all-time-shows", "Most Popular Shows of All Time", HubFamily.Popular, tv = mapOf("sort_by" to "vote_count.desc")),
        row("hidden-gems", "Hidden Gems", HubFamily.Popular, movie = mapOf("vote_average.gte" to "7.2", "vote_count.gte" to "80", "vote_count.lte" to "900", "sort_by" to "vote_average.desc"), tv = mapOf("vote_average.gte" to "7.6", "vote_count.gte" to "40", "vote_count.lte" to "400", "sort_by" to "vote_average.desc")),
        row("underrated-movies", "Underrated Movies", HubFamily.Popular, movie = mapOf("vote_average.gte" to "6.8", "vote_count.gte" to "150", "vote_count.lte" to "1200")),
        row("underrated-shows", "Underrated Shows", HubFamily.Popular, tv = mapOf("vote_average.gte" to "7.3", "vote_count.gte" to "60", "vote_count.lte" to "500")),
        row("modern-classics", "Modern Classics", HubFamily.Popular, movie = mapOf("primary_release_date.gte" to "1995-01-01", "primary_release_date.lte" to "2015-12-31", "vote_average.gte" to "7.5", "vote_count.gte" to "3000", "sort_by" to "vote_average.desc")),
        row("cult-favorites", "Cult Favorites", HubFamily.Popular, movie = mapOf("with_keywords" to "374649")),
        row("blockbusters", "Blockbuster Movies", HubFamily.Action, movie = mapOf("sort_by" to "revenue.desc"), major = true),
        row("binge-worthy", "Binge-Worthy Shows", HubFamily.Mood, tv = mapOf("vote_average.gte" to "7.8", "vote_count.gte" to "400", "with_type" to "4")),
        row("youre-missing-out", "You Might Have Missed", HubFamily.Popular, movie = mapOf("vote_average.gte" to "7.0", "vote_count.gte" to "300", "primary_release_date.lte" to "{DAYS:-1500}", "sort_by" to "vote_average.desc"), tv = mapOf("vote_average.gte" to "7.5", "vote_count.gte" to "150", "first_air_date.lte" to "{DAYS:-1500}", "sort_by" to "vote_average.desc")),
    )

    /** Genres, as the services list them: films and series kept apart, since TMDB's series genres differ. */
    val genres: List<HubRowDef> = listOf(
        mg("action-movies", "Action Movies", HubFamily.Action, "${G.ACTION}", major = true),
        mg("adventure-movies", "Adventure Movies", HubFamily.Action, "${G.ADVENTURE}"),
        mg("action-comedies", "Action Comedies", HubFamily.Action, all(G.ACTION, G.COMEDY)),
        mg("action-thrillers", "Action Thrillers", HubFamily.Action, all(G.ACTION, G.THRILLER)),
        tg("action-adventure-series", "Action & Adventure Series", HubFamily.Action, "${G.TV_ACTION}"),
        mg("comedy-movies", "Comedy Movies", HubFamily.Comedy, "${G.COMEDY}", major = true),
        tg("comedy-series", "Comedy Series", HubFamily.Comedy, "${G.COMEDY}"),
        mg("crime-movies", "Crime Movies", HubFamily.Crime, "${G.CRIME}", major = true),
        tg("crime-series", "Crime Series", HubFamily.Crime, "${G.CRIME}"),
        mg("thriller-movies", "Thriller Movies", HubFamily.Crime, "${G.THRILLER}", major = true),
        mg("mystery-movies", "Mystery Movies", HubFamily.Crime, "${G.MYSTERY}"),
        tg("mystery-series", "Mystery Series", HubFamily.Crime, "${G.MYSTERY}"),
        mg("drama-movies", "Drama Movies", HubFamily.Drama, "${G.DRAMA}", major = true),
        tg("drama-series", "Drama Series", HubFamily.Drama, "${G.DRAMA}"),
        mg("family-dramas", "Family Dramas", HubFamily.Drama, all(G.DRAMA, G.FAMILY)),
        mg("historical-dramas", "Historical Dramas", HubFamily.Drama, all(G.DRAMA, G.HISTORY)),
        tg("political-dramas", "Political Dramas", HubFamily.Drama, all(G.DRAMA, G.TV_WAR_POLITICS)),
        mg("war-movies", "War Movies", HubFamily.Drama, "${G.WAR}"),
        mg("westerns", "Westerns", HubFamily.Action, "${G.WESTERN}"),
        mg("scifi-movies", "Science Fiction Movies", HubFamily.SciFi, "${G.SCIFI}", major = true),
        mg("fantasy-movies", "Fantasy Movies", HubFamily.SciFi, "${G.FANTASY}"),
        tg("scifi-fantasy-series", "Sci-Fi & Fantasy Series", HubFamily.SciFi, "${G.TV_SCIFI}"),
        mg("horror-movies", "Horror Movies", HubFamily.Horror, "${G.HORROR}", major = true),
        mg("horror-comedies", "Horror Comedies", HubFamily.Horror, all(G.HORROR, G.COMEDY)),
        mg("romance-movies", "Romantic Movies", HubFamily.Romance, "${G.ROMANCE}", major = true),
        mg("romantic-dramas", "Romantic Dramas", HubFamily.Romance, all(G.ROMANCE, G.DRAMA)),
        tg("romantic-series", "Romantic Series", HubFamily.Romance, "${G.DRAMA}", mapOf("with_keywords" to "${K.ROMCOM}|9673|215295")),
        mg("documentary-films", "Documentary Films", HubFamily.Documentary, "${G.DOCUMENTARY}", major = true),
        tg("documentary-series", "Documentary Series", HubFamily.Documentary, "${G.DOCUMENTARY}"),
        mg("animated-movies", "Animated Movies", HubFamily.Animation, "${G.ANIMATION}", major = true),
        tg("animated-series", "Animated Series", HubFamily.Animation, "${G.ANIMATION}"),
        mg("family-movies", "Family Movie Night", HubFamily.Animation, "${G.FAMILY}", major = true),
        tg("family-series", "Family TV", HubFamily.Animation, "${G.FAMILY}"),
        tg("kids-series", "Kids' Shows", HubFamily.Animation, "${G.TV_KIDS}"),
        mg("music-movies", "Music & Musicals", HubFamily.Sports, "${G.MUSIC}"),
        mg("history-movies", "History Movies", HubFamily.Drama, "${G.HISTORY}"),
        tg("reality-tv", "Reality TV", HubFamily.Reality, "${G.TV_REALITY}", major = true),
        tg("war-politics-series", "War & Politics Series", HubFamily.Drama, "${G.TV_WAR_POLITICS}"),
        tg("soaps", "Soaps & Telenovelas", HubFamily.Drama, "${G.TV_SOAP}"),
    )

    /** Themes from TMDB keywords. */
    val themes: List<HubRowDef> = listOf(
        kw("heist", "Heist Movies & Series", HubFamily.Action, K.HEIST),
        kwAny("spy", "Spy Thrillers", HubFamily.Action, K.SPY, K.ESPIONAGE),
        kw("superhero", "Superheroes", HubFamily.Action, K.SUPERHERO),
        kw("martial-arts", "Martial Arts", HubFamily.Action, K.MARTIAL_ARTS),
        kw("revenge", "Revenge Stories", HubFamily.Action, K.REVENGE),
        kw("assassins", "Assassins", HubFamily.Action, K.ASSASSIN),
        kw("car-chase", "Car Chases", HubFamily.Action, K.CAR_CHASE, shows = false),
        kw("military-action", "Military Action", HubFamily.Action, K.MILITARY),
        kw("survival", "Survival Adventures", HubFamily.Action, K.SURVIVAL),
        kw("disaster-movies", "Disaster Movies", HubFamily.Action, K.NATURAL_DISASTER, shows = false),
        kw("pirates", "Pirates", HubFamily.Action, K.PIRATE),
        kw("serial-killers", "Serial Killers", HubFamily.Crime, K.SERIAL_KILLER),
        kw("detectives", "Detective Stories", HubFamily.Crime, K.DETECTIVE),
        kw("murder-mysteries", "Murder Mysteries", HubFamily.Crime, K.MURDER_MYSTERY),
        kw("police-procedurals", "Police Procedurals", HubFamily.Crime, K.POLICE_PROCEDURAL, movies = false),
        kw("psychological-thrillers", "Psychological Thrillers", HubFamily.Crime, K.PSYCH_THRILLER),
        kw("political-thrillers", "Political Thrillers", HubFamily.Crime, K.POLITICAL_THRILLER),
        kw("conspiracy", "Conspiracy Thrillers", HubFamily.Crime, K.CONSPIRACY),
        kwAny("courtroom", "Courtroom & Legal Dramas", HubFamily.Crime, K.COURTROOM_DRAMA, K.LEGAL_DRAMA),
        kw("organized-crime", "Organized Crime", HubFamily.Crime, K.ORGANIZED_CRIME),
        kw("prison", "Prison Stories", HubFamily.Crime, K.PRISON),
        kw("cults", "Cults", HubFamily.Crime, K.CULT),
        kwAny("mind-bending", "Mind-Bending Stories", HubFamily.SciFi, K.NONLINEAR, K.ALTERNATE_REALITY, K.PARALLEL_UNIVERSE),
        kw("sitcoms", "Sitcoms", HubFamily.Comedy, K.SITCOM, movies = false),
        kw("workplace-comedies", "Workplace Comedies", HubFamily.Comedy, K.WORKPLACE_COMEDY),
        kw("romantic-comedies", "Romantic Comedies", HubFamily.Romance, K.ROMCOM),
        kw("dark-comedies", "Dark Comedies", HubFamily.Comedy, K.DARK_COMEDY),
        kwAny("satire", "Satire & Parody", HubFamily.Comedy, K.SATIRE, K.PARODY, K.SPOOF),
        kw("mockumentaries", "Mockumentaries", HubFamily.Comedy, K.MOCKUMENTARY),
        kwAny("stand-up", "Stand-Up Comedy", HubFamily.Comedy, K.STAND_UP, K.COMEDY_SPECIAL),
        kw("sketch-comedy", "Sketch Comedy", HubFamily.Comedy, K.SKETCH),
        kw("teen-dramas", "Teen Dramas", HubFamily.Drama, K.TEEN_DRAMA),
        kw("coming-of-age", "Coming-of-Age Stories", HubFamily.Drama, K.COMING_OF_AGE),
        kw("medical-dramas", "Medical Dramas", HubFamily.Drama, K.MEDICAL_DRAMA),
        kw("biopics", "Biographical Dramas", HubFamily.Drama, K.BIOGRAPHY),
        kw("true-stories", "Based on True Stories", HubFamily.Drama, K.TRUE_STORY),
        kw("based-on-books", "Based on Books", HubFamily.Drama, K.BASED_ON_NOVEL),
        kw("royalty", "Royals & Palaces", HubFamily.Drama, K.ROYALTY),
        kw("high-school", "High School Stories", HubFamily.Drama, K.HIGH_SCHOOL),
        kw("college", "College Life", HubFamily.Drama, K.COLLEGE),
        kw("friendship", "Friendship Stories", HubFamily.Mood, K.FRIENDSHIP),
        kw("time-travel", "Time Travel", HubFamily.SciFi, K.TIME_TRAVEL),
        kw("dystopian", "Dystopian Futures", HubFamily.SciFi, K.DYSTOPIA),
        kw("post-apocalyptic", "Post-Apocalyptic Worlds", HubFamily.SciFi, K.POST_APOCALYPTIC),
        kwAny("ai-robots", "Artificial Intelligence", HubFamily.SciFi, K.AI, K.ROBOT),
        kwAny("space", "Space Adventures", HubFamily.SciFi, K.SPACE_OPERA, K.SPACE_EXPLORATION),
        kw("alien-encounters", "Alien Encounters", HubFamily.SciFi, K.ALIEN_INVASION),
        kw("cyberpunk", "Cyberpunk", HubFamily.SciFi, K.CYBERPUNK),
        kwAny("magic", "Magic & Witchcraft", HubFamily.SciFi, K.MAGIC, K.WITCH),
        kwAny("medieval-fantasy", "Medieval Fantasy", HubFamily.SciFi, K.HIGH_FANTASY, K.MEDIEVAL),
        kw("dragons", "Dragons", HubFamily.SciFi, K.DRAGON),
        kw("mythology", "Mythology", HubFamily.SciFi, K.MYTHOLOGY),
        kwAny("monsters", "Monster Movies", HubFamily.Horror, K.MONSTER, K.GIANT_MONSTER, K.KAIJU),
        kw("zombies", "Zombies", HubFamily.Horror, K.ZOMBIE),
        kw("vampires", "Vampire Stories", HubFamily.Horror, K.VAMPIRE),
        kwAny("haunted", "Haunted Houses & Ghosts", HubFamily.Horror, K.HAUNTED_HOUSE, K.GHOST),
        kw("demons", "Supernatural Horror", HubFamily.Horror, K.DEMON),
        kw("folk-horror", "Folk Horror", HubFamily.Horror, K.FOLK_HORROR),
        kw("slashers", "Slashers", HubFamily.Horror, K.SLASHER),
        kw("found-footage", "Found Footage", HubFamily.Horror, K.FOUND_FOOTAGE),
        kw("weddings", "Wedding Movies", HubFamily.Romance, K.WEDDING),
        kw("lgbtq", "LGBTQ+ Stories", HubFamily.Romance, K.LGBT),
        kw("true-crime", "True Crime", HubFamily.Documentary, K.TRUE_CRIME),
        kwAny("nature", "Nature & Wildlife", HubFamily.Documentary, K.WILDLIFE, K.NATURE_DOC),
        kw("music-docs", "Music Documentaries", HubFamily.Documentary, K.MUSIC_DOC),
        kw("concert-films", "Concert Films", HubFamily.Sports, K.CONCERT_FILM, shows = false),
        kwAny("musicals", "Musicals", HubFamily.Sports, K.MUSICAL, K.BROADWAY),
        kw("sports-stories", "Sports Stories", HubFamily.Sports, K.SPORTS),
        kw("basketball", "Basketball", HubFamily.Sports, K.BASKETBALL),
        kw("soccer", "Soccer", HubFamily.Sports, K.SOCCER),
        kw("football", "Football", HubFamily.Sports, K.AMERICAN_FOOTBALL),
        kw("hockey", "Hockey", HubFamily.Sports, K.ICE_HOCKEY),
        kw("boxing", "Boxing & Combat Sports", HubFamily.Sports, K.BOXING),
        kw("wrestling", "Professional Wrestling", HubFamily.Sports, K.WRESTLING),
        kw("cooking-competitions", "Cooking Competitions", HubFamily.Reality, K.COOKING_COMPETITION, movies = false),
        kw("baking", "Baking Shows", HubFamily.Reality, K.BAKING, movies = false),
        kw("dating-shows", "Dating Shows", HubFamily.Reality, K.DATING_SHOW, movies = false),
        kw("reality-competitions", "Reality Competitions", HubFamily.Reality, K.REALITY_COMPETITION, movies = false),
        kw("talent-shows", "Talent Competitions", HubFamily.Reality, K.TALENT_SHOW, movies = false),
        kw("game-shows", "Game Shows", HubFamily.Reality, K.GAME_SHOW, movies = false),
        kw("home-renovation", "Home Renovation", HubFamily.Reality, K.HOME_RENOVATION, movies = false),
        kw("real-estate", "Real Estate Shows", HubFamily.Reality, K.REAL_ESTATE, movies = false),
        kwAny("fashion", "Fashion & Makeovers", HubFamily.Reality, K.FASHION, K.MAKEOVER),
        kw("food", "Food & Cooking", HubFamily.Reality, K.COOKING),
        kw("anime", "Anime", HubFamily.Animation, K.ANIME),
        kw("anime-movies", "Anime Movies", HubFamily.Animation, K.ANIME, shows = false),
        kw("anime-series", "Anime Series", HubFamily.Animation, K.ANIME, movies = false),
        kw("manga", "Manga Adaptations", HubFamily.Animation, K.BASED_ON_MANGA),
        kw("adult-animation", "Adult Animation", HubFamily.Animation, K.ADULT_ANIMATION),
        kw("video-games", "Based on Video Games", HubFamily.Animation, K.BASED_ON_VIDEO_GAME),
        kwAny("fairy-tales", "Princesses & Fairy Tales", HubFamily.Animation, K.PRINCESS, K.FAIRY_TALE),
        kw("dinosaurs", "Dinosaurs", HubFamily.Animation, K.DINOSAUR),
        kw("sharks", "Shark Stories", HubFamily.Documentary, K.SHARK),
        kw("road-trips", "Road Trips", HubFamily.Mood, K.ROAD_TRIP),
        kwAny("feel-good", "Feel-Good Favorites", HubFamily.Mood, K.FEEL_GOOD, K.HEARTWARMING),
        kwAny("thought-provoking", "Thought-Provoking Stories", HubFamily.Mood, K.EXISTENTIALISM, K.MORAL_DILEMMA),
        kw("limited-series", "Limited Series", HubFamily.Mood, K.MINISERIES, movies = false),
        kw("black-stories", "Black Stories", HubFamily.Seasonal, K.AFRICAN_AMERICAN),
        kw("indigenous-stories", "Indigenous Stories", HubFamily.Seasonal, K.INDIGENOUS),
        kw("asian-stories", "Asian Stories", HubFamily.Seasonal, K.ASIAN_AMERICAN),
        kwAny("women-led", "Women-Led Stories", HubFamily.Seasonal, K.WOMEN, K.FEMINISM),
    )

    /** Rows offered only at their time of year. Christmas episodes come from the app's verified episode lists, not here. */
    val seasonal: List<HubRowDef> = listOf(
        kwAny("christmas", "Christmas Movies & Specials", HubFamily.Seasonal, K.CHRISTMAS, K.CHRISTMAS_EVE, months = CHRISTMAS_MONTHS),
        row("christmas-family", "Christmas Family Movies", HubFamily.Seasonal, movie = mapOf("with_keywords" to "${K.CHRISTMAS}", "with_genres" to "${G.FAMILY}"), months = CHRISTMAS_MONTHS),
        row("christmas-romcoms", "Christmas Romantic Comedies", HubFamily.Seasonal, movie = mapOf("with_keywords" to "${K.CHRISTMAS}", "with_genres" to "${G.ROMANCE}"), months = CHRISTMAS_MONTHS),
        row("animated-christmas", "Animated Christmas", HubFamily.Seasonal, movie = mapOf("with_keywords" to "${K.CHRISTMAS}", "with_genres" to "${G.ANIMATION}"), tv = mapOf("with_keywords" to "${K.CHRISTMAS}", "with_genres" to "${G.ANIMATION}"), months = CHRISTMAS_MONTHS),
        kw("new-years", "New Year's Stories", HubFamily.Seasonal, K.NEW_YEARS_EVE, months = setOf(12, 1)),
        kwAny("halloween", "Halloween Favorites", HubFamily.Seasonal, K.HALLOWEEN, months = HALLOWEEN_MONTHS),
        row("spooky-family", "Spooky Family Movies", HubFamily.Seasonal, movie = mapOf("with_keywords" to ids(K.HALLOWEEN, K.WITCH, K.GHOST), "with_genres" to "${G.FAMILY}"), months = HALLOWEEN_MONTHS),
        kw("valentines", "Valentine's Day", HubFamily.Seasonal, K.VALENTINES, months = setOf(2)),
        kw("summer", "Summer Adventures", HubFamily.Seasonal, K.SUMMER, months = setOf(6, 7, 8)),
        kw("thanksgiving", "Thanksgiving", HubFamily.Seasonal, K.THANKSGIVING, months = setOf(10, 11)),
        kw("easter", "Easter", HubFamily.Seasonal, K.EASTER, months = setOf(3, 4)),
        kw("mothers-day", "Mother's Day", HubFamily.Seasonal, K.MOTHERS_DAY, months = setOf(5)),
        row("awards-season", "Awards Season", HubFamily.Seasonal, movie = mapOf("vote_average.gte" to "7.4", "vote_count.gte" to "800", "primary_release_date.gte" to "{DAYS:-500}"), months = setOf(1, 2, 3)),
    )

    val international: List<HubRowDef> = listOf(
        country("canadian", "Canadian Movies & Shows", "CA"),
        row("french-canadian", "French-Canadian Entertainment", HubFamily.International, movie = mapOf("with_origin_country" to "CA", "with_original_language" to "fr"), tv = mapOf("with_origin_country" to "CA", "with_original_language" to "fr")),
        country("british", "British Entertainment", "GB"),
        row("british-crime", "British Crime Shows", HubFamily.International, tv = mapOf("with_origin_country" to "GB", "with_genres" to "${G.CRIME}")),
        row("british-comedy", "British Comedy", HubFamily.International, movie = mapOf("with_origin_country" to "GB", "with_genres" to "${G.COMEDY}"), tv = mapOf("with_origin_country" to "GB", "with_genres" to "${G.COMEDY}")),
        lang("korean", "Korean Movies & Shows", "ko"),
        row("k-dramas", "Korean Dramas", HubFamily.International, tv = mapOf("with_original_language" to "ko", "with_genres" to "${G.DRAMA}")),
        row("korean-thrillers", "Korean Thrillers", HubFamily.International, movie = mapOf("with_original_language" to "ko", "with_genres" to ids(G.THRILLER, G.CRIME))),
        lang("japanese", "Japanese Entertainment", "ja"),
        lang("spanish", "Spanish-Language Movies & Shows", "es"),
        country("mexican", "Mexican Entertainment", "MX"),
        country("latin-american", "Latin American Entertainment", "MX|AR|CO|CL|PE|BR"),
        country("brazilian", "Brazilian Entertainment", "BR"),
        lang("french", "French Movies & Series", "fr"),
        lang("german", "German Entertainment", "de"),
        lang("italian", "Italian Entertainment", "it"),
        lang("nordic", "Nordic Entertainment", "sv|da|no|fi|is"),
        lang("turkish", "Turkish Entertainment", "tr"),
        lang("arabic", "Arabic-Language Entertainment", "ar"),
        country("lebanese", "Lebanese Entertainment", "LB"),
        country("egyptian", "Egyptian Entertainment", "EG"),
        lang("bollywood", "Bollywood", "hi"),
        lang("indian-regional", "Indian Regional Cinema", "ta|te|ml|kn|bn|mr"),
        country("african", "African Entertainment", "NG|ZA|KE|GH"),
        country("australian", "Australian Entertainment", "AU"),
        country("new-zealand", "New Zealand Entertainment", "NZ"),
        lang("southeast-asian", "Southeast Asian Entertainment", "th|id|tl|vi|ms"),
        lang("chinese", "Chinese-Language Entertainment", "zh|cn"),
        row("international-series", "Trending International Shows", HubFamily.International, tv = mapOf("without_original_language" to "en")),
        row("international-movies", "International Movies", HubFamily.International, movie = mapOf("without_original_language" to "en")),
    )

    val decades: List<HubRowDef> = (1950..2020 step 10).map(::movieDecade) + (1980..2020 step 10).map(::tvDecade)

    /** Runtime and viewing time. */
    val moods: List<HubRowDef> = listOf(
        row("under-90", "Movies Under 90 Minutes", HubFamily.Mood, movie = mapOf("with_runtime.lte" to "90", "with_runtime.gte" to "60")),
        row("under-2h", "Movies Under Two Hours", HubFamily.Mood, movie = mapOf("with_runtime.lte" to "119", "with_runtime.gte" to "75")),
        row("epic-length", "Epic-Length Movies", HubFamily.Mood, movie = mapOf("with_runtime.gte" to "150")),
        row("short-episodes", "Shows With Short Episodes", HubFamily.Mood, tv = mapOf("with_runtime.lte" to "30", "with_runtime.gte" to "10")),
        row("completed-series", "Complete Series", HubFamily.Mood, tv = mapOf("with_status" to "3", "vote_count.gte" to "100")),
        row("returning-series", "Returning Series", HubFamily.Mood, tv = mapOf("with_status" to RETURNING, "vote_count.gte" to "100")),
        row("long-running", "Long-Running Shows", HubFamily.Mood, tv = mapOf("first_air_date.lte" to "2014-12-31", "with_status" to RETURNING)),
        row("weekend-binges", "Weekend Binges", HubFamily.Mood, tv = mapOf("with_type" to "2", "vote_average.gte" to "7.2")),
        row("dark-gritty", "Dark & Gritty", HubFamily.Mood, movie = mapOf("with_genres" to all(G.CRIME, G.THRILLER), "vote_average.gte" to "6.8"), tv = mapOf("with_genres" to all(G.CRIME, G.DRAMA), "vote_average.gte" to "7.5")),
        row("adrenaline", "Adrenaline Rush", HubFamily.Mood, movie = mapOf("with_genres" to all(G.ACTION, G.THRILLER))),
        row("laugh-out-loud", "Laugh-Out-Loud Comedies", HubFamily.Mood, movie = mapOf("with_genres" to "${G.COMEDY}", "without_genres" to ids(G.DRAMA, G.ROMANCE), "vote_average.gte" to "6.5")),
        row("easy-watching", "Easy Watching", HubFamily.Mood, tv = mapOf("with_keywords" to "${K.SITCOM}", "vote_average.gte" to "7.0")),
        row("epic-adventures", "Epic Adventures", HubFamily.Mood, movie = mapOf("with_genres" to all(G.ADVENTURE, G.FANTASY))),
        row("movie-night-friends", "Movie Night With Friends", HubFamily.Mood, movie = mapOf("with_genres" to ids(G.COMEDY, G.HORROR, G.ACTION), "vote_count.gte" to "2000")),
        row("tearjerkers", "Tearjerkers", HubFamily.Mood, movie = mapOf("with_genres" to all(G.DRAMA, G.ROMANCE), "vote_average.gte" to "7.2")),
        row("cozy-mysteries", "Cozy Mysteries", HubFamily.Mood, movie = mapOf("with_genres" to all(G.MYSTERY, G.COMEDY)), tv = mapOf("with_genres" to all(G.MYSTERY, G.COMEDY))),
    )

    /** Rows drawn from the profile, filtered to the service. */
    val personal: List<HubRowDef> = listOf(
        HubRowDef("continue-watching", "Continue Watching", HubFamily.Personal, personal = PersonalKind.ContinueWatching, layout = HubLayout.Landscape, minItems = 1),
        HubRowDef("recommended", "Recommended for You", HubFamily.Personal, personal = PersonalKind.FavouriteGenres),
        HubRowDef("because-you-watched", "Because You Watched", HubFamily.Personal, personal = PersonalKind.BecauseYouWatched),
        HubRowDef("my-list", "My List", HubFamily.Personal, personal = PersonalKind.MyList, minItems = 1),
        HubRowDef("forgotten-gems", "Forgotten Watchlist Gems", HubFamily.Personal, personal = PersonalKind.WatchlistGems, minItems = 3),
    )

    /** Everything above, for the categories directory and the long tail of a home page. */
    val shared: List<HubRowDef> by lazy { core + genres + themes + seasonal + international + decades + moods }

    /** A franchise row from a TMDB collection, by its verified name in [ProviderHubSeeds.collections]. */
    fun franchise(name: String, title: String = name): HubRowDef? {
        val collectionId = ProviderHubSeeds.collections[name] ?: return null
        return HubRowDef(
            id = "franchise-${slug(name)}", title = title, family = HubFamily.Franchise,
            curated = listOf("collection:$collectionId"), curatedOnly = true, minItems = 2, layout = HubLayout.Poster,
        )
    }

    /** A hand-picked row from [ProviderHubSeeds.lists]. */
    fun seeded(listId: String, title: String, family: HubFamily, layout: HubLayout = HubLayout.Poster, curatedOnly: Boolean = true, minItems: Int = 4, badge: String? = null, subtitle: String? = null): HubRowDef =
        HubRowDef(listId, title, family, curated = ProviderHubSeeds.lists[listId].orEmpty(), curatedOnly = curatedOnly, layout = layout, minItems = minItems, badge = badge, subtitle = subtitle)

    fun slug(text: String): String = text.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("").replace(Regex("-+"), "-").trim('-')

    // ---------------------------------------------------------------------------------------------- Rows scoped to a brand

    /** A brand's filters merged into a query of one medium (null when the brand has nothing in that medium). */
    fun brandMovie(brand: HubBrand, extra: Map<String, String> = emptyMap()): Map<String, String>? =
        if (brand.movieCompanies.isEmpty()) null else mapOf("with_companies" to brand.movieCompanies.joinToString("|")) + brand.extra + extra

    fun brandTv(brand: HubBrand, extra: Map<String, String> = emptyMap()): Map<String, String>? = when {
        brand.tvNetworks.isNotEmpty() -> mapOf("with_networks" to brand.tvNetworks.joinToString("|")) + brand.extra + extra
        brand.tvCompanies.isNotEmpty() -> mapOf("with_companies" to brand.tvCompanies.joinToString("|")) + brand.extra + extra
        else -> null
    }

    /** A brand page's standard rows: popular, new, films, series, best rated, then its genres. */
    fun brandRows(brand: HubBrand): List<HubRowDef> {
        val b = brand.id
        fun r(id: String, title: String, movie: Map<String, String>?, tv: Map<String, String>?, layout: HubLayout = HubLayout.Poster) =
            HubRowDef("brand-$b-$id", title, HubFamily.Brands, movie = movie, tv = tv, layout = layout)
        return listOf(
            r("popular", "Popular ${brand.name}", brandMovie(brand), brandTv(brand)),
            r("new", "New From ${brand.name}", brandMovie(brand, mapOf("primary_release_date.gte" to "{DAYS:-730}", "primary_release_date.lte" to "{TODAY}", "vote_count.gte" to "3")), brandTv(brand, mapOf("first_air_date.gte" to "{DAYS:-730}", "first_air_date.lte" to "{TODAY}", "vote_count.gte" to "3")), HubLayout.Landscape),
            r("movies", "${brand.name} Movies", brandMovie(brand), null),
            r("series", "${brand.name} Series", null, brandTv(brand)),
            r("acclaimed", "Award-Worthy ${brand.name}", brandMovie(brand, mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "500")), brandTv(brand, mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "200"))),
            r("classics", "${brand.name} Through the Years", brandMovie(brand, mapOf("sort_by" to "primary_release_date.asc", "vote_count.gte" to "100")), null),
            r("action", "Action & Adventure", brandMovie(brand, mapOf("with_genres" to "${G.ACTION}|${G.ADVENTURE}")), brandTv(brand, mapOf("with_genres" to "${G.TV_ACTION}"))),
            r("comedy", "Comedy", brandMovie(brand, mapOf("with_genres" to "${G.COMEDY}")), brandTv(brand, mapOf("with_genres" to "${G.COMEDY}"))),
            r("drama", "Drama", brandMovie(brand, mapOf("with_genres" to "${G.DRAMA}")), brandTv(brand, mapOf("with_genres" to "${G.DRAMA}"))),
            r("animation", "Animation", brandMovie(brand, mapOf("with_genres" to "${G.ANIMATION}")), brandTv(brand, mapOf("with_genres" to "${G.ANIMATION}"))),
            r("family", "Family", brandMovie(brand, mapOf("with_genres" to "${G.FAMILY}")), brandTv(brand, mapOf("with_genres" to "${G.FAMILY}|${G.TV_KIDS}"))),
            r("scifi", "Sci-Fi & Fantasy", brandMovie(brand, mapOf("with_genres" to "${G.SCIFI}|${G.FANTASY}")), brandTv(brand, mapOf("with_genres" to "${G.TV_SCIFI}"))),
            r("crime", "Crime & Thrillers", brandMovie(brand, mapOf("with_genres" to "${G.CRIME}|${G.THRILLER}")), brandTv(brand, mapOf("with_genres" to "${G.CRIME}|${G.MYSTERY}"))),
            r("horror", "Horror", brandMovie(brand, mapOf("with_genres" to "${G.HORROR}")), null),
            r("docs", "Documentaries", brandMovie(brand, mapOf("with_genres" to "${G.DOCUMENTARY}")), brandTv(brand, mapOf("with_genres" to "${G.DOCUMENTARY}"))),
            r("reality", "Reality", null, brandTv(brand, mapOf("with_genres" to "${G.TV_REALITY}"))),
        )
    }
}
