package com.nuvio.app.features.providerhub

import com.nuvio.app.features.providerhub.ProviderRowLibrary.G
import com.nuvio.app.features.providerhub.ProviderRowLibrary.franchise
import com.nuvio.app.features.providerhub.ProviderRowLibrary.seeded

/**
 * The six services: their look (from each app's own phone screenshots), their pages, brands and row plans.
 * TMDB provider ids are looked up live by name; the fallback ids were verified on 2026-12-05.
 */
object StreamingProviders {

    // --------------------------------------------------------------------------------------------- Services

    val netflix = StreamingProvider(
        id = StreamingProviderId.Netflix,
        name = "Netflix",
        tmdbProviderNames = listOf("Netflix", "Netflix Standard with Ads"),
        fallbackProviderIds = mapOf("CA" to listOf(8, 1796), "US" to listOf(8, 1796)),
        defaultRegion = "CA",
        theme = HubTheme(
            background = 0xFF080808, backgroundTop = 0xFF3A2216, surface = 0xFF121212, elevated = 0xFF1C1C1C,
            textSecondary = 0xFFB3B3B3, textMuted = 0xFF808080, accent = 0xFFE50914,
            primaryButton = 0xFFFFFFFF, primaryButtonText = 0xFF080808, secondaryButton = 0x55606060,
        ),
        header = HubHeaderStyle.NetflixPills,
        hero = HubHeroStyle.PortraitCard,
        shortcuts = listOf(
            HubShortcut("Shows", HubPage.Shows), HubShortcut("Movies", HubPage.Movies), HubShortcut("Categories", opensCategories = true),
            HubShortcut("New & Hot", HubPage.NewAndHot), HubShortcut("Only on Netflix", HubPage.Originals), HubShortcut("Kids & Family", HubPage.Kids),
        ),
        originalNetworks = listOf(213),
        originalCompanies = listOf(178464),
        originalLabel = "Netflix Original",
        availabilityLabel = "On Netflix",
    )

    val disney = StreamingProvider(
        id = StreamingProviderId.DisneyPlus,
        name = "Disney+",
        tmdbProviderNames = listOf("Disney Plus"),
        fallbackProviderIds = mapOf("CA" to listOf(337), "US" to listOf(337)),
        defaultRegion = "CA",
        theme = HubTheme(
            background = 0xFF0B101C, backgroundTop = 0xFF132036, surface = 0xFF151D2C, elevated = 0xFF232C3D,
            text = 0xFFF9FAFC, textSecondary = 0xFFB9C2CF, textMuted = 0xFF8995A6, accent = 0xFF79B8ED,
            primaryButton = 0xFFF9FAFC, primaryButtonText = 0xFF101827, secondaryButton = 0x40F9FAFC,
        ),
        header = HubHeaderStyle.CenteredWordmark,
        hero = HubHeroStyle.PortraitCarousel,
        shortcuts = listOf(
            HubShortcut("For You", HubPage.Home), HubShortcut("Movies", HubPage.Movies), HubShortcut("Series", HubPage.Shows),
            HubShortcut("Originals", HubPage.Originals), HubShortcut("Collections", opensCategories = true),
        ),
        brands = listOf(
            HubBrand("disney", "Disney", logoCompany = 2, movieCompanies = listOf(2, 6125, 3166), tvNetworks = listOf(54, 281, 44), tint = 0xFF0A2A66, tagline = "Stories that last forever"),
            HubBrand("pixar", "Pixar", logoCompany = 3, movieCompanies = listOf(3), tvCompanies = listOf(3), tint = 0xFF0B3A66, tagline = "Explore the wonderful world of Pixar"),
            HubBrand("marvel", "Marvel", logoCompany = 420, movieCompanies = listOf(420, 7505, 13252), tvCompanies = listOf(420, 7505, 13252), tint = 0xFF3D0A0A, tagline = "Earth's mightiest heroes"),
            HubBrand("starwars", "Star Wars", logoCompany = 1, movieCompanies = listOf(1), tvCompanies = listOf(1), tint = 0xFF05070F, tagline = "A galaxy far, far away"),
            HubBrand("natgeo", "National Geographic", logoNetwork = 43, movieCompanies = listOf(7521, 114038), tvNetworks = listOf(43), tint = 0xFF2A2400, tagline = "Explore our world"),
            HubBrand("hulu", "Hulu", logoNetwork = 453, movieCompanies = listOf(127928, 25, 127929, 43), tvNetworks = listOf(453, 88, 2), tint = 0xFF06281C, tagline = "Hulu, FX, ABC, 20th Century and Searchlight"),
        ),
        originalNetworks = listOf(2739),
        originalCompanies = emptyList(),
        originalLabel = "Disney+ Original",
        availabilityLabel = "Streaming on Disney+",
        myListLabel = "Watchlist",
        posterCornerDp = 6,
    )

    val prime = StreamingProvider(
        id = StreamingProviderId.PrimeVideo,
        name = "Prime Video",
        tmdbProviderNames = listOf("Amazon Prime Video", "Amazon Prime Video with Ads"),
        fallbackProviderIds = mapOf("CA" to listOf(119, 2100), "US" to listOf(9, 2100)),
        defaultRegion = "CA",
        theme = HubTheme(
            background = 0xFF0F171E, backgroundTop = 0xFF16222D, surface = 0xFF1B2530, elevated = 0xFF252F3A,
            textSecondary = 0xFFAAB4BE, textMuted = 0xFF79838D, accent = 0xFF1A98FF,
            primaryButton = 0xFFFFFFFF, primaryButtonText = 0xFF0F171E, secondaryButton = 0xFF33414E,
        ),
        header = HubHeaderStyle.BoxedChips,
        hero = HubHeroStyle.LandscapeCard,
        shortcuts = listOf(
            HubShortcut("Movies", HubPage.Movies), HubShortcut("TV shows", HubPage.Shows), HubShortcut("Originals", HubPage.Originals),
            HubShortcut("New & Popular", HubPage.NewAndHot), HubShortcut("Kids", HubPage.Kids), HubShortcut("Categories", opensCategories = true),
        ),
        brands = listOf(
            HubBrand("amazon-mgm", "Amazon MGM Studios", logoCompany = 210099, movieCompanies = listOf(210099, 20580, 21), tvNetworks = listOf(1024), tint = 0xFF0F2030),
            HubBrand("mgm", "MGM", logoCompany = 21, movieCompanies = listOf(21), tint = 0xFF2A2210),
        ),
        originalNetworks = listOf(1024),
        originalCompanies = listOf(210099, 20580),
        originalLabel = "Amazon Original",
        availabilityLabel = "Included with Prime",
        myListLabel = "Watchlist",
        posterCornerDp = 6,
    )

    val hbo = StreamingProvider(
        id = StreamingProviderId.HboMax,
        name = "HBO Max",
        tmdbProviderNames = listOf("HBO Max"),
        fallbackProviderIds = mapOf("US" to listOf(1899)),
        // TMDB lists HBO Max in the US only today; Canadians reach HBO through Crave, so the US catalogue is the default.
        defaultRegion = "US",
        theme = HubTheme(
            background = 0xFF05051A, backgroundTop = 0xFF141446, surface = 0xFF0E0E2C, elevated = 0xFF1A1A44,
            textSecondary = 0xFFC9C9DE, textMuted = 0xFF8A8AA8, accent = 0xFF3A5BFF,
            primaryButton = 0x33FFFFFF, primaryButtonText = 0xFFFFFFFF, secondaryButton = 0x33FFFFFF,
        ),
        header = HubHeaderStyle.UnderlinedTabs,
        hero = HubHeroStyle.FullBleed,
        shortcuts = listOf(
            HubShortcut("Home", HubPage.Home), HubShortcut("Series", HubPage.Shows), HubShortcut("Movies", HubPage.Movies),
            HubShortcut("HBO", HubPage(HubPageKind.Brand, "hbo")), HubShortcut("Kids & Family", HubPage.Kids), HubShortcut("Categories", opensCategories = true),
        ),
        brands = listOf(
            HubBrand("hbo", "HBO", logoNetwork = 49, movieCompanies = listOf(7429, 14914), tvNetworks = listOf(49), tint = 0xFF0A0A0A, tagline = "It's not TV. It's HBO."),
            HubBrand("max-originals", "Max Originals", logoNetwork = 3186, tvNetworks = listOf(3186), tint = 0xFF0C1240),
            HubBrand("dc", "DC", logoCompany = 429, movieCompanies = listOf(9993, 429, 128064, 184898), tvCompanies = listOf(9993, 429, 184898), tint = 0xFF061433, tagline = "Heroes and villains of the DC Universe"),
            HubBrand("warner", "Warner Bros.", logoCompany = 174, movieCompanies = listOf(174), tint = 0xFF0A1A33),
            HubBrand("newline", "New Line Cinema", logoCompany = 12, movieCompanies = listOf(12), tint = 0xFF111111),
            HubBrand("a24", "A24", logoCompany = 41077, movieCompanies = listOf(41077), tvCompanies = listOf(41077), tint = 0xFF101010),
            HubBrand("ghibli", "Studio Ghibli", logoCompany = 10342, movieCompanies = listOf(10342), tint = 0xFF0E2A3A),
            HubBrand("cartoon-network", "Cartoon Network", logoNetwork = 56, tvNetworks = listOf(56), tint = 0xFF111111),
            HubBrand("adult-swim", "Adult Swim", logoNetwork = 80, tvNetworks = listOf(80), tint = 0xFF000000),
            HubBrand("discovery", "Discovery", logoNetwork = 64, tvNetworks = listOf(64), tint = 0xFF06223A),
            HubBrand("hgtv", "HGTV", logoNetwork = 210, tvNetworks = listOf(210), tint = 0xFF0A2E1A),
            HubBrand("tlc", "TLC", logoNetwork = 84, tvNetworks = listOf(84), tint = 0xFF2A0A2A),
            HubBrand("id", "Investigation Discovery", logoNetwork = 244, tvNetworks = listOf(244), tint = 0xFF2A0A0A),
            HubBrand("tcm", "Turner Classic Movies", logoCompany = 10915, movieCompanies = listOf(174, 21, 12), extra = mapOf("primary_release_date.lte" to "1975-12-31"), tint = 0xFF1A1410, tagline = "Classic films from Hollywood's golden age"),
        ),
        originalNetworks = listOf(49, 3186),
        originalCompanies = listOf(7429),
        originalLabel = "HBO Original",
        availabilityLabel = "Streaming on HBO Max",
        boldRowTitles = true,
        posterCornerDp = 6,
    )

    val appleTv = StreamingProvider(
        id = StreamingProviderId.AppleTv,
        name = "Apple TV",
        tmdbProviderNames = listOf("Apple TV", "Apple TV Plus"),
        fallbackProviderIds = mapOf("CA" to listOf(350), "US" to listOf(350)),
        defaultRegion = "CA",
        theme = HubTheme(
            background = 0xFF000000, backgroundTop = 0xFF000000, surface = 0xFF1C1C1E, elevated = 0xFF2C2C2E,
            textSecondary = 0xFFAEAEB2, textMuted = 0xFF8E8E93, accent = 0xFFFFFFFF,
            primaryButton = 0xFFFFFFFF, primaryButtonText = 0xFF000000, secondaryButton = 0x3DFFFFFF,
        ),
        header = HubHeaderStyle.LargeTitle,
        hero = HubHeroStyle.WideBanner,
        shortcuts = listOf(
            HubShortcut("Home", HubPage.Home), HubShortcut("Movies", HubPage.Movies), HubShortcut("TV Shows", HubPage.Shows),
            HubShortcut("Apple Originals", HubPage.Originals), HubShortcut("Categories", opensCategories = true),
        ),
        originalNetworks = listOf(2552),
        originalCompanies = listOf(194232),
        originalLabel = "Apple Original",
        availabilityLabel = "Apple TV",
        myListLabel = "Up Next",
        boldRowTitles = true,
        rowChevrons = true,
        posterCornerDp = 10,
    )

    val peacock = StreamingProvider(
        id = StreamingProviderId.Peacock,
        name = "Peacock",
        tmdbProviderNames = listOf("Peacock Premium", "Peacock Premium Plus"),
        fallbackProviderIds = mapOf("US" to listOf(386, 387)),
        defaultRegion = "US",
        theme = HubTheme(
            background = 0xFF000000, backgroundTop = 0xFF1A1A1A, surface = 0xFF141414, elevated = 0xFF202020,
            textSecondary = 0xFFB8B8B8, textMuted = 0xFF777777, accent = 0xFFFCCC12,
            primaryButton = 0xFFFCCC12, primaryButtonText = 0xFF101010, secondaryButton = 0xFF202020,
        ),
        header = HubHeaderStyle.InlineTabs,
        hero = HubHeroStyle.PortraitCard,
        shortcuts = listOf(
            HubShortcut("Movies", HubPage.Movies), HubShortcut("TV Shows", HubPage.Shows), HubShortcut("Originals", HubPage.Originals),
            HubShortcut("Kids", HubPage.Kids), HubShortcut("More", opensCategories = true),
        ),
        brands = listOf(
            HubBrand("peacock-originals", "Peacock Originals", logoNetwork = 3353, tvNetworks = listOf(3353), tint = 0xFF111111),
            HubBrand("nbc", "NBC", logoNetwork = 6, tvNetworks = listOf(6), tint = 0xFF101828),
            HubBrand("bravo", "Bravo", logoNetwork = 74, tvNetworks = listOf(74), tint = 0xFF1A1030),
            HubBrand("universal", "Universal Pictures", logoCompany = 33, movieCompanies = listOf(33), tint = 0xFF0A1628),
            HubBrand("dreamworks", "DreamWorks", logoCompany = 521, movieCompanies = listOf(521), tvCompanies = listOf(521, 42141), tint = 0xFF0B2240),
            HubBrand("illumination", "Illumination", logoCompany = 6704, movieCompanies = listOf(6704), tint = 0xFF2A2000),
            HubBrand("focus", "Focus Features", logoCompany = 10146, movieCompanies = listOf(10146), tint = 0xFF141414),
            HubBrand("blumhouse", "Blumhouse", logoCompany = 3172, movieCompanies = listOf(3172), tvCompanies = listOf(3172), tint = 0xFF1A0505),
            HubBrand("usa", "USA Network", logoNetwork = 30, tvNetworks = listOf(30), tint = 0xFF0A1430),
            HubBrand("syfy", "Syfy", logoNetwork = 77, tvNetworks = listOf(77), tint = 0xFF140A2A),
            HubBrand("e", "E!", logoNetwork = 76, tvNetworks = listOf(76), tint = 0xFF2A0A14),
            HubBrand("oxygen", "Oxygen", logoNetwork = 132, tvNetworks = listOf(132), tint = 0xFF1A0A1A),
        ),
        originalNetworks = listOf(3353),
        originalCompanies = emptyList(),
        originalLabel = "Peacock Original",
        availabilityLabel = "Streaming on Peacock",
        playLabel = "Watch Now",
        myListLabel = "My Stuff",
        posterCornerDp = 6,
    )

    val all: List<StreamingProvider> = listOf(netflix, disney, prime, hbo, appleTv, peacock)

    fun of(id: StreamingProviderId): StreamingProvider = all.first { it.id == id }
    fun of(key: String): StreamingProvider? = StreamingProviderId.of(key)?.let(::of)

    // --------------------------------------------------------------------------------------------- Service rows

    /** The service's own originals, films and series, as one row. */
    fun originals(p: StreamingProvider, title: String = "Only on ${p.name}", layout: HubLayout = HubLayout.Poster): HubRowDef = HubRowDef(
        id = "originals", title = title, family = HubFamily.Originals,
        movie = p.originalCompanies.takeIf { it.isNotEmpty() }?.let { mapOf("with_companies" to it.joinToString("|")) },
        tv = p.originalNetworks.takeIf { it.isNotEmpty() }?.let { mapOf("with_networks" to it.joinToString("|")) },
        layout = layout, majorCategory = true,
    )

    private fun originalsBy(p: StreamingProvider, id: String, title: String, movieExtra: Map<String, String>?, tvExtra: Map<String, String>?): HubRowDef = HubRowDef(
        id = "originals-$id", title = title, family = HubFamily.Originals,
        movie = if (movieExtra == null || p.originalCompanies.isEmpty()) null else mapOf("with_companies" to p.originalCompanies.joinToString("|")) + movieExtra,
        tv = if (tvExtra == null || p.originalNetworks.isEmpty()) null else mapOf("with_networks" to p.originalNetworks.joinToString("|")) + tvExtra,
    )

    /** Originals by genre, for the Originals page and the directory. */
    fun originalFamily(p: StreamingProvider): List<HubRowDef> {
        val label = p.originalLabel.removeSuffix(" Original")
        return listOf(
            originalsBy(p, "series", "$label Original Series", null, emptyMap()),
            originalsBy(p, "movies", "$label Original Movies", emptyMap(), null),
            originalsBy(p, "new", "New $label Originals", mapOf("primary_release_date.gte" to "{DAYS:-365}", "primary_release_date.lte" to "{TODAY}", "vote_count.gte" to "3"), mapOf("first_air_date.gte" to "{DAYS:-365}", "first_air_date.lte" to "{TODAY}", "vote_count.gte" to "3")),
            originalsBy(p, "acclaimed", "Award-Winning $label Originals", mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "400"), mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "250")),
            originalsBy(p, "drama", "$label Original Dramas", mapOf("with_genres" to "${G.DRAMA}"), mapOf("with_genres" to "${G.DRAMA}")),
            originalsBy(p, "comedy", "$label Original Comedies", mapOf("with_genres" to "${G.COMEDY}"), mapOf("with_genres" to "${G.COMEDY}")),
            originalsBy(p, "crime", "$label Original Thrillers", mapOf("with_genres" to "${G.THRILLER}|${G.CRIME}"), mapOf("with_genres" to "${G.CRIME}|${G.MYSTERY}")),
            originalsBy(p, "scifi", "$label Original Sci-Fi & Fantasy", mapOf("with_genres" to "${G.SCIFI}|${G.FANTASY}"), mapOf("with_genres" to "${G.TV_SCIFI}")),
            originalsBy(p, "docs", "$label Original Documentaries", mapOf("with_genres" to "${G.DOCUMENTARY}"), mapOf("with_genres" to "${G.DOCUMENTARY}")),
            originalsBy(p, "reality", "$label Original Reality TV", null, mapOf("with_genres" to "${G.TV_REALITY}")),
            originalsBy(p, "animation", "$label Original Animation", mapOf("with_genres" to "${G.ANIMATION}"), mapOf("with_genres" to "${G.ANIMATION}")),
            originalsBy(p, "anime", "$label Original Anime", mapOf("with_keywords" to "${ProviderRowLibrary.K.ANIME}"), mapOf("with_keywords" to "${ProviderRowLibrary.K.ANIME}")),
            originalsBy(p, "standup", "$label Original Stand-Up", mapOf("with_keywords" to "${ProviderRowLibrary.K.STAND_UP}|${ProviderRowLibrary.K.COMEDY_SPECIAL}"), null),
            originalsBy(p, "international", "International $label Originals", mapOf("without_original_language" to "en"), mapOf("without_original_language" to "en")),
            originalsBy(p, "limited", "$label Original Limited Series", null, mapOf("with_type" to "2")),
            originalsBy(p, "kids", "$label Originals for Kids", mapOf("with_genres" to "${G.FAMILY}"), mapOf("with_genres" to "${G.TV_KIDS}|${G.FAMILY}")),
            originalsBy(p, "hidden", "Hidden $label Original Gems", mapOf("vote_average.gte" to "7.0", "vote_count.gte" to "50", "vote_count.lte" to "600"), mapOf("vote_average.gte" to "7.4", "vote_count.gte" to "30", "vote_count.lte" to "300")),
        )
    }

    private fun top10(p: StreamingProvider): Pair<HubRowDef, HubRowDef> = if (p.id == StreamingProviderId.Netflix) {
        HubRowDef("top10-shows", "Top 10 Shows This Week", HubFamily.Popular, ranking = RankingKind.NetflixGlobalTvEnglish, layout = HubLayout.Top10, minItems = 3) to
            HubRowDef("top10-movies", "Top 10 Movies This Week", HubFamily.Popular, ranking = RankingKind.NetflixGlobalFilmsEnglish, layout = HubLayout.Top10, minItems = 3)
    } else {
        HubRowDef("top10-shows", "Top 10 Series on ${p.name}", HubFamily.Popular, ranking = RankingKind.PopularShows, layout = HubLayout.Top10, minItems = 3) to
            HubRowDef("top10-movies", "Top 10 Movies on ${p.name}", HubFamily.Popular, ranking = RankingKind.PopularMovies, layout = HubLayout.Top10, minItems = 3)
    }

    private fun netflixNonEnglish(): List<HubRowDef> = listOf(
        HubRowDef("top10-shows-intl", "Top 10 Non-English Shows This Week", HubFamily.Popular, ranking = RankingKind.NetflixGlobalTvOther, layout = HubLayout.Top10, minItems = 3),
        HubRowDef("top10-movies-intl", "Top 10 Non-English Movies This Week", HubFamily.Popular, ranking = RankingKind.NetflixGlobalFilmsOther, layout = HubLayout.Top10, minItems = 3),
    )

    /** Franchise rows a service is known for. Only the instalments the service carries are shown. */
    fun franchises(p: StreamingProvider): List<HubRowDef> = when (p.id) {
        StreamingProviderId.Netflix -> listOf("Enola Holmes", "Extraction", "Knives Out" to "Benoit Blanc Mysteries", "Fear Street", "The Kissing Booth", "To All the Boys", "A Christmas Prince", "The Princess Switch", "The Christmas Chronicles", "The Old Guard", "Rebel Moon", "Army of the Dead", "Harry Potter", "The Lord of the Rings", "The Hunger Games", "Jurassic Park", "Mission: Impossible", "John Wick", "Fast & Furious", "Transformers", "Spider-Man", "Batman", "Shrek", "Kung Fu Panda", "Despicable Me", "Madagascar", "The Conjuring")
        StreamingProviderId.DisneyPlus -> listOf("Frozen", "Moana", "The Lion King", "Lilo & Stitch", "Aladdin", "Beauty and the Beast", "The Little Mermaid", "Cinderella", "Tinker Bell", "101 Dalmatians", "The Jungle Book", "Zootopia", "Wreck-It Ralph", "Pirates of the Caribbean", "National Treasure", "The Chronicles of Narnia", "The Santa Clause", "The Mighty Ducks", "Mary Poppins", "Maleficent", "Enchanted", "Hocus Pocus", "Tron", "The Princess Diaries", "Freaky Friday", "High School Musical", "Camp Rock", "Descendants", "Halloweentown", "Toy Story", "Cars", "The Incredibles", "Finding Nemo", "Monsters, Inc.", "Inside Out", "The Avengers", "Iron Man", "Captain America", "Thor", "Guardians of the Galaxy", "Spider-Man (MCU)", "Ant-Man", "Black Panther", "X-Men", "Deadpool", "Star Wars", "Indiana Jones", "Avatar", "Alien", "Predator", "Planet of the Apes (Reboot)", "Die Hard", "Home Alone", "Ice Age", "Night at the Museum", "Kingsman", "The Maze Runner")
        StreamingProviderId.PrimeVideo -> listOf("James Bond", "Rocky", "Creed", "Jack Ryan", "Blade Runner", "The Lord of the Rings", "The Hobbit", "Mission: Impossible", "Jack Reacher", "Jurassic Park", "Fast & Furious", "Transformers", "Terminator", "The Hunger Games", "Twilight", "Bad Boys", "Men in Black", "Paddington", "Hotel Transylvania", "Spider-Verse")
        StreamingProviderId.HboMax -> listOf("Harry Potter", "Fantastic Beasts", "The Lord of the Rings", "The Hobbit", "Dune", "The Matrix", "Mad Max", "MonsterVerse", "The Conjuring", "Annabelle", "The Nun", "It", "Final Destination", "The Dark Knight", "Batman", "Superman", "Wonder Woman", "Aquaman", "Shazam!", "Ocean's", "Sherlock Holmes", "Austin Powers", "Rush Hour", "Lethal Weapon", "The Hangover", "Godzilla")
        StreamingProviderId.AppleTv -> listOf()
        StreamingProviderId.Peacock -> listOf("Jurassic Park", "Fast & Furious", "Harry Potter", "Shrek", "Despicable Me", "Minions", "How to Train Your Dragon", "Kung Fu Panda", "The Bourne", "Back to the Future", "Pitch Perfect", "The Purge", "Jaws", "Madagascar", "Trolls", "The Croods", "The Boss Baby", "Puss in Boots", "Sing", "The Secret Life of Pets", "Halloween", "Five Nights at Freddy's", "Meet the Parents", "American Pie", "Fifty Shades", "Bridget Jones", "The Mummy", "Insidious", "Paranormal Activity")
    }.mapNotNull { entry ->
        when (entry) {
            is String -> franchise(entry)
            is Pair<*, *> -> franchise(entry.first as String, entry.second as String)
            else -> null
        }
    }.map { it.copy(id = it.id, family = HubFamily.Franchise) }

    /** The service's hand-picked rows. */
    fun signatureRows(p: StreamingProvider): List<HubRowDef> = when (p.id) {
        StreamingProviderId.Netflix -> listOf(
            seeded("netflix-flagship", "Netflix Fan Favorites", HubFamily.Originals, curatedOnly = false),
            seeded("netflix-films", "Netflix Blockbusters", HubFamily.Originals, layout = HubLayout.Landscape),
            seeded("netflix-docs", "Netflix Documentaries", HubFamily.Documentary, curatedOnly = false),
            seeded("netflix-reality", "Netflix Reality TV", HubFamily.Reality, curatedOnly = false),
        ) + netflixNonEnglish()
        StreamingProviderId.DisneyPlus -> listOf(
            seeded("disney-flagship", "Disney+ Favourites", HubFamily.Featured, curatedOnly = false),
            seeded("mcu-timeline", "Marvel Cinematic Universe: Timeline Order", HubFamily.Franchise, minItems = 4),
            seeded("starwars-timeline", "Star Wars: Chronological Order", HubFamily.Franchise, minItems = 4),
            HubRowDef("disney-animation", "Disney Animation Classics", HubFamily.Animation, movie = mapOf("with_companies" to "6125|3166", "with_genres" to "${G.ANIMATION}", "sort_by" to "primary_release_date.asc", "vote_count.gte" to "200")),
            HubRowDef("pixar-features", "The Wonderful World of Pixar", HubFamily.Animation, movie = mapOf("with_companies" to "3", "sort_by" to "primary_release_date.asc", "vote_count.gte" to "300")),
            HubRowDef("disney-channel", "Disney Channel Throwbacks", HubFamily.Animation, tv = mapOf("with_networks" to "54", "first_air_date.lte" to "2015-12-31")),
            HubRowDef("disney-junior", "Disney Junior", HubFamily.Animation, tv = mapOf("with_networks" to "281")),
            HubRowDef("hulu-originals", "Hulu Originals", HubFamily.Originals, tv = mapOf("with_networks" to "453")),
            HubRowDef("fx-originals", "FX Originals", HubFamily.Originals, tv = mapOf("with_networks" to "88")),
            HubRowDef("natgeo", "National Geographic", HubFamily.Documentary, movie = mapOf("with_companies" to "7521|114038"), tv = mapOf("with_networks" to "43"), layout = HubLayout.Landscape),
            HubRowDef("searchlight", "Searchlight Pictures", HubFamily.Brands, movie = mapOf("with_companies" to "127929|43")),
            HubRowDef("20th-century", "20th Century Studios", HubFamily.Brands, movie = mapOf("with_companies" to "127928|25")),
            HubRowDef("abc", "ABC Television", HubFamily.Brands, tv = mapOf("with_networks" to "2")),
            HubRowDef("simpsons-universe", "Animation for Grown-Ups", HubFamily.Animation, tv = mapOf("with_networks" to "19|453|88", "with_genres" to "${G.ANIMATION}")),
        )
        StreamingProviderId.PrimeVideo -> listOf(
            seeded("prime-flagship", "Amazon Originals: Fan Favorites", HubFamily.Originals, curatedOnly = false),
            HubRowDef("mgm-classics", "MGM Classics", HubFamily.Brands, movie = mapOf("with_companies" to "21", "primary_release_date.lte" to "1999-12-31")),
            HubRowDef("bond", "Bond 007", HubFamily.Franchise, curated = listOf("collection:645"), curatedOnly = true, minItems = 2),
        )
        StreamingProviderId.HboMax -> listOf(
            seeded("hbo-flagship", "Iconic HBO Series", HubFamily.Originals, curatedOnly = false),
            HubRowDef("wizarding-world", "Wizarding World", HubFamily.Franchise, curated = listOf("collection:1241", "collection:435259"), curatedOnly = true, minItems = 2),
            HubRowDef("dc-universe", "DC Universe", HubFamily.Franchise, movie = mapOf("with_companies" to "9993|429|128064|184898"), tv = mapOf("with_companies" to "9993|429|184898")),
            HubRowDef("a24-cinema", "A24 Cinema", HubFamily.Brands, movie = mapOf("with_companies" to "41077")),
            HubRowDef("ghibli", "Studio Ghibli", HubFamily.Animation, movie = mapOf("with_companies" to "10342", "sort_by" to "primary_release_date.asc")),
            HubRowDef("tcm", "Turner Classic Movies", HubFamily.Brands, movie = mapOf("primary_release_date.lte" to "1975-12-31", "vote_count.gte" to "100")),
            HubRowDef("adult-swim", "Adult Swim", HubFamily.Animation, tv = mapOf("with_networks" to "80")),
            HubRowDef("cartoon-network", "Cartoon Network", HubFamily.Animation, tv = mapOf("with_networks" to "56")),
            HubRowDef("discovery-reality", "Discovery, TLC & HGTV", HubFamily.Reality, tv = mapOf("with_networks" to "64|84|210")),
            HubRowDef("id-true-crime", "Investigation Discovery", HubFamily.Documentary, tv = mapOf("with_networks" to "244")),
        )
        StreamingProviderId.AppleTv -> listOf(
            seeded("apple-flagship", "Must-See Apple Originals", HubFamily.Originals, layout = HubLayout.Landscape, curatedOnly = false),
        )
        StreamingProviderId.Peacock -> listOf(
            seeded("peacock-flagship", "Peacock Picks", HubFamily.Featured, curatedOnly = false),
            HubRowDef("nbc-favorites", "NBC Favorites", HubFamily.Brands, tv = mapOf("with_networks" to "6"), layout = HubLayout.Landscape),
            HubRowDef("bravo-favorites", "Bravo Favorites", HubFamily.Reality, tv = mapOf("with_networks" to "74")),
            HubRowDef("universal-pictures", "Universal Pictures", HubFamily.Brands, movie = mapOf("with_companies" to "33")),
            HubRowDef("dreamworks", "DreamWorks Animation", HubFamily.Animation, movie = mapOf("with_companies" to "521")),
            HubRowDef("illumination", "Illumination", HubFamily.Animation, movie = mapOf("with_companies" to "6704")),
            HubRowDef("blumhouse", "Blumhouse Horror", HubFamily.Horror, movie = mapOf("with_companies" to "3172")),
            HubRowDef("focus", "Focus Features", HubFamily.Brands, movie = mapOf("with_companies" to "10146")),
            HubRowDef("universal-monsters", "Universal Monsters", HubFamily.Horror, movie = mapOf("with_companies" to "33", "with_genres" to "${G.HORROR}", "primary_release_date.lte" to "1960-12-31")),
            HubRowDef("usa-syfy", "USA & Syfy", HubFamily.Brands, tv = mapOf("with_networks" to "30|77")),
            HubRowDef("classic-nbc", "Classic NBC Comedy", HubFamily.Comedy, tv = mapOf("with_networks" to "6", "with_genres" to "${G.COMEDY}", "first_air_date.lte" to "2012-12-31")),
            HubRowDef("telemundo", "Telenovelas & Latino", HubFamily.International, tv = mapOf("with_original_language" to "es")),
        )
    }

    /** Every row a service can show, for its categories directory. */
    fun directory(p: StreamingProvider): List<HubRowDef> =
        (listOf(originals(p)) + originalFamily(p) + signatureRows(p) + franchises(p) + ProviderRowLibrary.shared)
            .distinctBy { it.id }

    // --------------------------------------------------------------------------------------------- Page plans

    /**
     * A page's rows in order: the fixed head (always where the service puts it), then the long tail. The engine hides
     * rows that come back too thin, so the plan can be generous.
     */
    fun plan(p: StreamingProvider, page: HubPage, month: Int, seed: Int): List<HubRowDef> {
        val lib = ProviderRowLibrary
        val (topShows, topMovies) = top10(p)
        val personal = lib.personal.associateBy { it.id }
        fun pr(id: String) = personal.getValue(id)
        val sig = signatureRows(p)
        val inSeason = { d: HubRowDef -> d.isInSeason(month) }
        return when (page.kind) {
            HubPageKind.Home -> {
                val head = when (p.id) {
                    StreamingProviderId.Netflix -> listOf(pr("continue-watching"), topShows, originals(p), pr("recommended"), topMovies, lib.core.byId("new-releases"), sig.byId("netflix-flagship"), lib.core.byId("binge-worthy"), pr("because-you-watched"), sig.byId("netflix-films"), lib.core.byId("critically-acclaimed-series"), pr("forgotten-gems"))
                    StreamingProviderId.DisneyPlus -> listOf(pr("continue-watching"), lib.core.byId("new-releases"), pr("recommended"), lib.core.byId("trending-now"), originals(p, "Disney+ Originals"), sig.byId("disney-flagship"), lib.core.byId("popular-movies"), lib.core.byId("popular-shows"), sig.byId("hulu-originals"), sig.byId("disney-animation"), sig.byId("pixar-features"), sig.byId("mcu-timeline"), sig.byId("starwars-timeline"), sig.byId("natgeo"), sig.byId("fx-originals"), sig.byId("disney-channel"))
                    StreamingProviderId.PrimeVideo -> listOf(pr("continue-watching"), originals(p, "Amazon Originals and Exclusives"), pr("recommended"), topMovies, sig.byId("prime-flagship"), lib.core.byId("new-movies"), topShows, pr("because-you-watched"), lib.genres.byId("documentary-films"))
                    StreamingProviderId.HboMax -> listOf(pr("continue-watching"), pr("recommended").copy(title = "Just For You"), originals(p, "HBO Originals"), lib.core.byId("trending-now"), sig.byId("hbo-flagship"), lib.core.byId("new-releases").copy(title = "Just Added"), lib.themes.byId("adult-animation").copy(title = "Exclusive Adult Animation"), lib.core.byId("blockbusters"), sig.byId("dc-universe"), sig.byId("wizarding-world"), sig.byId("a24-cinema"), lib.themes.byId("true-crime"), sig.byId("ghibli"), sig.byId("tcm"))
                    StreamingProviderId.AppleTv -> listOf(pr("continue-watching"), topShows.copy(title = "Top 10: Series on Apple TV"), topMovies.copy(title = "Top 10: Movies on Apple TV"), sig.byId("apple-flagship"), lib.core.byId("new-releases"), originals(p, "Apple Original Films").copy(id = "apple-films", tv = null), pr("recommended"), lib.core.byId("new-episodes").copy(title = "New Episodes This Week"))
                    StreamingProviderId.Peacock -> listOf(pr("continue-watching"), sig.byId("peacock-flagship"), pr("recommended"), lib.core.byId("new-releases").copy(title = "Just Added"), topShows, topMovies, originals(p, "Peacock Originals", HubLayout.Landscape), sig.byId("nbc-favorites"), sig.byId("bravo-favorites"), sig.byId("universal-pictures"), lib.core.byId("binge-worthy"))
                }
                val tail = (lib.seasonal.filter(inSeason) + sig + originalFamily(p).take(4) + franchises(p).rotate(seed).take(8) +
                    (lib.core + lib.genres + lib.themes + lib.moods + lib.international).rotate(seed)).filter(inSeason)
                (head + tail).distinctBy { it.id }
            }
            HubPageKind.Movies -> {
                val head = listOf(pr("continue-watching"), topMovies, originalsBy(p, "movies", "${p.originalLabel.removeSuffix(" Original")} Original Movies", emptyMap(), null), pr("recommended"), lib.core.byId("new-movies"), lib.core.byId("blockbusters"), lib.core.byId("critically-acclaimed-movies"), pr("because-you-watched"))
                val tail = lib.seasonal.filter(inSeason) + (lib.genres + lib.themes + lib.moods + lib.international + lib.decades + lib.core).rotate(seed) + franchises(p) + sig
                (head + tail).mapNotNull { it.onlyMovies() }.distinctBy { it.id }
            }
            HubPageKind.Shows -> {
                val head = listOf(pr("continue-watching"), topShows, originalsBy(p, "series", "${p.originalLabel.removeSuffix(" Original")} Original Series", null, emptyMap()), pr("recommended"), lib.core.byId("new-series"), lib.core.byId("new-episodes"), lib.core.byId("binge-worthy"), lib.core.byId("critically-acclaimed-series"), lib.themes.byId("limited-series"), lib.moods.byId("completed-series"), pr("because-you-watched"))
                val tail = lib.seasonal.filter(inSeason) + (lib.genres + lib.themes + lib.moods + lib.international + lib.decades + lib.core).rotate(seed) + sig
                (head + tail).mapNotNull { it.onlyShows() }.distinctBy { it.id }
            }
            HubPageKind.Originals -> (listOf(originals(p, "All ${p.originalLabel}s")) + originalFamily(p) + sig.filter { it.family == HubFamily.Originals }).distinctBy { it.id }
            HubPageKind.NewAndHot -> listOf(lib.core.byId("new-releases"), topShows, topMovies, lib.core.byId("new-movies"), lib.core.byId("new-series"), lib.core.byId("new-episodes"), lib.core.byId("coming-soon"), lib.core.byId("trending-now"))
                .plus(if (p.id == StreamingProviderId.Netflix) netflixNonEnglish() else emptyList())
            HubPageKind.Kids -> kidsRows(p, month)
            HubPageKind.Brand -> {
                val brand = p.brands.firstOrNull { it.id == page.brandId } ?: return emptyList()
                brandSignature(p, brand) + ProviderRowLibrary.brandRows(brand)
            }
        }.filter { it.isInSeason(month) }
    }

    /** Family viewing, kept to G/PG (TV-Y to TV-PG for series) so the page is safe to hand to a child. */
    private fun kidsRows(p: StreamingProvider, month: Int): List<HubRowDef> {
        val safeMovie = mapOf("certification_country" to "US", "certification.lte" to "PG")
        fun k(id: String, title: String, movie: Map<String, String>?, tv: Map<String, String>?, months: Set<Int>? = null) =
            HubRowDef("kids-$id", title, HubFamily.Animation, movie = movie?.plus(safeMovie), tv = tv, months = months)
        return listOf(
            k("popular", "Popular With Kids", mapOf("with_genres" to "${G.FAMILY}"), mapOf("with_genres" to "${G.TV_KIDS}")),
            k("animated-movies", "Animated Movies", mapOf("with_genres" to "${G.ANIMATION}"), null),
            k("cartoons", "Cartoons", null, mapOf("with_genres" to "${G.ANIMATION}|${G.TV_KIDS}", "without_keywords" to "${ProviderRowLibrary.K.ADULT_ANIMATION}")),
            k("family-night", "Family Movie Night", mapOf("with_genres" to "${G.FAMILY}", "vote_count.gte" to "1000"), null),
            k("fairy-tales", "Princesses & Fairy Tales", mapOf("with_keywords" to "${ProviderRowLibrary.K.PRINCESS}|${ProviderRowLibrary.K.FAIRY_TALE}"), null),
            k("adventures", "Family Adventures", mapOf("with_genres" to "${G.FAMILY},${G.ADVENTURE}"), null),
            k("musicals", "Animated Musicals", mapOf("with_genres" to "${G.ANIMATION}", "with_keywords" to "${ProviderRowLibrary.K.MUSICAL}"), null),
            k("dinosaurs", "Dinosaurs & Animals", mapOf("with_genres" to "${G.FAMILY}", "with_keywords" to "${ProviderRowLibrary.K.DINOSAUR}|${ProviderRowLibrary.K.WILDLIFE}"), null),
            k("family-comedies", "Family Comedies", mapOf("with_genres" to "${G.FAMILY},${G.COMEDY}"), mapOf("with_genres" to "${G.FAMILY},${G.COMEDY}")),
            k("family-tv", "Family TV", null, mapOf("with_genres" to "${G.FAMILY}")),
            k("christmas", "Christmas for Kids", mapOf("with_keywords" to "${ProviderRowLibrary.K.CHRISTMAS}", "with_genres" to "${G.FAMILY}"), null, setOf(11, 12)),
            k("spooky", "Spooky (Not Scary)", mapOf("with_keywords" to "${ProviderRowLibrary.K.HALLOWEEN}|${ProviderRowLibrary.K.WITCH}", "with_genres" to "${G.FAMILY}"), null, setOf(9, 10)),
            k("originals", "${p.originalLabel}s for Kids", p.originalCompanies.takeIf { it.isNotEmpty() }?.let { mapOf("with_companies" to it.joinToString("|"), "with_genres" to "${G.FAMILY}") }, p.originalNetworks.takeIf { it.isNotEmpty() }?.let { mapOf("with_networks" to it.joinToString("|"), "with_genres" to "${G.TV_KIDS}|${G.FAMILY}") }),
        ).filter { it.isInSeason(month) }
    }

    /** A brand page's own franchise rows, ahead of its standard rows. */
    private fun brandSignature(p: StreamingProvider, brand: HubBrand): List<HubRowDef> {
        val names: List<String> = when (brand.id) {
            "disney" -> listOf("Frozen", "Moana", "The Lion King", "Lilo & Stitch", "Aladdin", "Beauty and the Beast", "The Little Mermaid", "Cinderella", "Tinker Bell", "101 Dalmatians", "The Jungle Book", "Zootopia", "Wreck-It Ralph", "Pirates of the Caribbean", "National Treasure", "The Santa Clause", "The Mighty Ducks", "Mary Poppins", "Maleficent", "Enchanted", "Hocus Pocus", "Tron", "The Princess Diaries", "Freaky Friday", "High School Musical", "Camp Rock", "Descendants", "Halloweentown")
            "pixar" -> listOf("Toy Story", "Cars", "The Incredibles", "Finding Nemo", "Monsters, Inc.", "Inside Out")
            "marvel" -> listOf("The Avengers", "Iron Man", "Captain America", "Thor", "Guardians of the Galaxy", "Spider-Man (MCU)", "Ant-Man", "Black Panther", "X-Men", "Wolverine", "Deadpool", "Fantastic Four", "Spider-Verse", "Venom")
            "starwars" -> listOf("Star Wars")
            "hulu" -> listOf("Alien", "Predator", "Avatar", "Planet of the Apes (Reboot)", "Die Hard", "Home Alone", "Ice Age", "Night at the Museum", "Kingsman", "The Maze Runner")
            "dc" -> listOf("The Dark Knight", "Batman", "Superman", "Wonder Woman", "Aquaman", "Shazam!")
            "warner" -> listOf("Harry Potter", "Fantastic Beasts", "The Matrix", "Mad Max", "Dune", "MonsterVerse", "Ocean's", "Sherlock Holmes")
            "newline" -> listOf("The Lord of the Rings", "The Hobbit", "The Conjuring", "Annabelle", "It", "Final Destination", "Austin Powers", "Rush Hour")
            "universal" -> listOf("Jurassic Park", "Fast & Furious", "The Bourne", "Back to the Future", "Jaws", "The Purge", "Pitch Perfect", "The Mummy", "Meet the Parents", "American Pie")
            "dreamworks" -> listOf("Shrek", "How to Train Your Dragon", "Kung Fu Panda", "Madagascar", "Trolls", "The Croods", "The Boss Baby", "Puss in Boots")
            "illumination" -> listOf("Despicable Me", "Minions", "Sing", "The Secret Life of Pets")
            "blumhouse" -> listOf("Halloween", "Insidious", "Paranormal Activity", "The Purge", "Five Nights at Freddy's")
            "amazon-mgm", "mgm" -> listOf("James Bond", "Rocky", "Creed")
            else -> emptyList()
        }
        val extra = when (brand.id) {
            "marvel" -> listOfNotNull(signatureRows(p).firstOrNull { it.id == "mcu-timeline" } ?: seeded("mcu-timeline", "Marvel Cinematic Universe: Timeline Order", HubFamily.Franchise, minItems = 4))
            "starwars" -> listOfNotNull(signatureRows(p).firstOrNull { it.id == "starwars-timeline" } ?: seeded("starwars-timeline", "Star Wars: Chronological Order", HubFamily.Franchise, minItems = 4))
            else -> emptyList()
        }
        return extra + names.mapNotNull { franchise(it) }
    }

    /** A row by id, wherever the service shows it: [page] first, then every page and the directory. */
    fun row(p: StreamingProvider, rowId: String, page: HubPage = HubPage.Home, month: Int = 1, seed: Int = 0): HubRowDef? {
        val pages = listOf(page, HubPage.Home, HubPage.Movies, HubPage.Shows, HubPage.Originals, HubPage.NewAndHot, HubPage.Kids) +
            p.brands.map { HubPage(HubPageKind.Brand, it.id) }
        for (candidate in pages.distinct()) {
            plan(p, candidate, month, seed).firstOrNull { it.id == rowId }?.let { return it }
            // Seasonal rows outside their months are still reachable from a link made while they were shown.
            if (month != 12) plan(p, candidate, 12, seed).firstOrNull { it.id == rowId }?.let { return it }
        }
        return directory(p).firstOrNull { it.id == rowId }
    }

    /** The directory grouped by family, in the families' order, each family's rows in their library order. */
    fun directoryByFamily(p: StreamingProvider): List<Pair<HubFamily, List<HubRowDef>>> =
        directory(p).filter { it.personal == null }.groupBy { it.family }.entries.sortedBy { it.key.ordinal }.map { it.key to it.value }

    // --------------------------------------------------------------------------------------------- Helpers

    private fun List<HubRowDef>.byId(id: String): HubRowDef = first { it.id == id }

    /** The list turned by [seed], so the long tail differs from day to day but is stable within a day. */
    internal fun <T> List<T>.rotate(seed: Int): List<T> {
        if (isEmpty()) return this
        val shift = ((seed % size) + size) % size
        return drop(shift) + take(shift)
    }

    internal fun HubRowDef.onlyMovies(): HubRowDef? = when {
        personal != null -> this
        ranking != null -> takeIf { ranking in setOf(RankingKind.PopularMovies, RankingKind.NetflixGlobalFilmsEnglish, RankingKind.NetflixGlobalFilmsOther) }
        !hasMovies -> null
        else -> copy(tv = null, curated = curated.filter { !it.startsWith("tv:") })
    }

    internal fun HubRowDef.onlyShows(): HubRowDef? = when {
        personal != null -> this
        ranking != null -> takeIf { ranking in setOf(RankingKind.PopularShows, RankingKind.NetflixGlobalTvEnglish, RankingKind.NetflixGlobalTvOther) }
        !hasShows -> null
        else -> copy(movie = null, curated = curated.filter { it.startsWith("tv:") })
    }
}
