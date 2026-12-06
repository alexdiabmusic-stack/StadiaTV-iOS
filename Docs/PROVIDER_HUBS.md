# Streaming service hubs (Netflix, Disney+, Prime Video, HBO Max, Apple TV, Peacock)

A row of six service icons on Home, under Recommended For You. Each icon opens that service's own "home screen":
its look, its header and tabs, its hero, its rows, built from the service's real regional catalogue.

Status: iPhone version built (shared Compose code, so Android gets it too). The Fire TV version, sports, live TV,
channels and the EPG are not built yet (see "Not done" below).

## Where it lives

| Part | File |
|---|---|
| Models (service, theme, header/hero/row styles, pages, rows) | `bannerCore/.../providerhub/ProviderHubModels.kt` |
| The six services: colours, tabs, brands, originals, row plans, categories | `bannerCore/.../providerhub/StreamingProviders.kt` |
| Shared row library (≈250 rows: genres, themes, moods, international, decades, seasonal) | `bannerCore/.../providerhub/ProviderRowLibrary.kt` |
| Hand-picked lists and franchise collections (all ids verified against TMDB on 2026-12-05) | `bannerCore/.../providerhub/ProviderHubSeeds.kt` |
| Engine: provider lookup, discover paging, availability checks, Top 10, hero, search, Browse All, saved pages | `bannerCore/.../providerhub/ProviderHubEngine.kt` |
| Page state and loading (rows a batch at a time, saved copy first) | `composeApp/.../providerhub/ProviderHubState.kt` |
| Heroes, cards, rows, brand tiles | `composeApp/.../providerhub/ProviderHubComponents.kt` |
| Hub screen: header, tabs, page, Search, My List, region picker, bottom bar | `composeApp/.../providerhub/ProviderHubScreen.kt` |
| See All, Browse All, Categories, the Home icon row | `composeApp/.../providerhub/ProviderHubPages.kt` |
| Routes | `ProviderHubRoute`, `ProviderRowRoute`, `ProviderBrowseRoute`, `ProviderCategoriesRoute` in `navigation/Routes.kt` |
| Home row | `HomeRowIds.STREAMING` (`"streaming"`), anchor 2 in `HomeScreen.kt` (Explore moved to anchor 3) |
| Icons | `composeResources/drawable/provider_*.png` (256×256, from the attached icons) |

Adding a service is a new `StreamingProvider` value plus its plan in `StreamingProviders.plan`; no new screens.

## Where the data comes from, and what the labels mean

- **"On Netflix in Canada"** = TMDB's watch-provider data (JustWatch) lists the title under the service's subscription,
  ad tier or free tier in that region. Rows use `discover` with `with_watch_providers` + `watch_region`; hand-picked
  titles are each checked with `append_to_response=watch/providers` before they are shown. It is catalogue
  membership, not a stream: playback goes through the app's usual sources. The footer and Search say so.
- **Provider ids** are looked up live by name (`watch/providers/movie|tv`), with verified fallbacks:
  Netflix 8 + 1796 (ads), Disney+ 337, Prime Video 119 (CA) / 9 (US) + 2100 (ads), Apple TV 350, HBO Max 1899,
  Peacock 386 + 387.
- **Regions.** Netflix, Disney+, Prime Video and Apple TV default to Canada. HBO Max and Peacock default to the US
  because TMDB lists no HBO Max or Peacock catalogue in Canada (0 results). The region can be changed per service
  (Search tab, or the footer); if the chosen region has no catalogue the hub shows the default region and says so.
- **Originals** = the service's own network commissioned the series (Netflix 213, Disney+ 2739, Prime Video 1024,
  Apple TV+ 2552, HBO 49 / Max 3186, Peacock 3353) or its own studio made the film (Netflix 178464, Amazon MGM
  210099 / 20580, Apple Studios 194232, HBO Films 7429). Availability alone never makes a title an Original.
- **Top 10.** Netflix uses Netflix's own published global weekly Top 10 file
  (`netflix.com/tudum/top10/data/all-weeks-global.tsv`), matched to TMDB by title and labelled
  "Netflix's global Top 10 · week ending …". The per-country file is 33 MB and the Canada page renders in the browser,
  so the country list is not used. Every other service's "Top 10" is TMDB popularity within that catalogue and is
  shown without a caption. No service's own ranking is invented.
- **New Releases** means released recently *and* on the service now. TMDB has no "date added to the service", so the
  hubs never claim "Just added to Netflix" as a fact (HBO Max and Peacock call the row "Just Added" as their apps do;
  it is the same recently-released query).
- **Prime Video** carries more films than TMDB will page through (18,087 in Canada; TMDB stops at page 500 =
  10,000 titles). Browse All says "TMDB lists the first 10,000". Splitting by date to reach the rest is not done.

## What each hub has

Every service: its own colours, header, hero style and tab bar; Continue Watching and My List filtered to what the
service carries; a long home page that keeps loading rows as it is scrolled (each row also keeps loading titles);
Movies and Shows pages; Originals; Kids & Family (G/PG films only); See All for any row; Browse All Movies / Shows
with genre, decade and four sorts and TMDB's count; a categories directory of every row the service can show; search
limited to the service; a region picker.

| Service | Header | Hero | Notes |
|---|---|---|---|
| Netflix | "For <profile>", search, pills (Shows, Movies, Categories, New & Hot, Only on Netflix, Kids & Family) with ✕ to go back | One portrait card, logo, tags, Play + My List | Netflix Top 10 rows with outlined numerals; New & Hot tab; non-English Top 10s |
| Disney+ | Centred Disney+ wordmark, pills | Paged portrait carousel with dots | Brand tiles (Disney, Pixar, Marvel, Star Wars, National Geographic, Hulu) open brand pages; MCU and Star Wars timeline rows; Watchlist |
| Prime Video | Logo, boxed chips | Rounded 16:9 card, "AMAZON ORIGINAL", ✓ Included with Prime, dots | Bond, MGM; Networks & Studios row |
| HBO Max | Wordmark, underlined tabs (Home, Series, Movies, HBO, Kids & Family, Categories) | Full-bleed artwork with logo, year · genre, synopsis, dots | Large posters; 14 brands (HBO, DC, Warner Bros., A24, Ghibli, Adult Swim, Discovery, TCM…) |
| Apple TV | Large page title, chips, chevrons on row titles | Wide banner, auto-advancing | Apple-style Top 10 (number in the card, genre under it); floating tab bar; "Up Next" |
| Peacock | Logo with inline tabs | Portrait card, "STREAMING ONLY ON PEACOCK", yellow WATCH NOW | 12 brands (NBC, Bravo, Universal, DreamWorks, Illumination, Blumhouse…); floating tab bar; "My Stuff" |

Detail pages are the app's existing detail screen (as agreed), so Play / sources behave as everywhere else.

## Tests

- `bannerCore` unit tests: `ProviderHubTest` (8 tests): dates, every service's home ≥ 60 rows and directory ≥ 150,
  Movies/Shows pages keep to their medium, franchise rows count as films, seasonal rows only in season, the discover
  query, the diversity pass, page keys. Run: `xtask.sh <log> :bannerCore:macosArm64Test --tests '*ProviderHubTest*'`.
- Live audit (by hand, real TMDB): `xtask.sh <log> :bannerCore:macosArm64Test --tests '*ProviderHubLiveAuditTest*'
  -PhomeAudit=<dir> -PhomeAuditLabel=hubs` writes `hub-audit-hubs.md` (catalogue sizes, hero, first 36 rows with
  counts and first titles, a brand page, a search). The latest report is `Docs/provider-hubs/hub-audit-2026-12-05.md`.

Measured on 2026-12-05 (live TMDB, first 36 home rows each, no profile):

| Service | Region | Films / series on TMDB | Rows shown / hidden (too few titles) |
|---|---|---|---|
| Netflix | CA | 3,322 / 2,815 | 32 / 0 |
| Disney+ | CA | 1,813 / 964 | 32 / 2 |
| Prime Video | CA | 6,150 / 1,394 | 28 / 5 |
| HBO Max | US | 1,186 / 721 | 30 / 4 |
| Apple TV | CA | 118 / 182 | 25 / 9 |
| Peacock | US | 674 / 585 | 26 / 8 |

Hidden rows are skipped and the page keeps loading further rows, so no page runs short. Apple TV's small catalogue
hides the most rows.

Checked by hand in the iPhone 17 simulator (2026-12-05), screenshots in `Docs/provider-hubs/screens/`:

| What | Result | Screenshot |
|---|---|---|
| Each hub opens from Home's Streaming Services row, in its own style, at the top of the page | all six | `<service>-home.png` |
| Netflix first rows on screen | about 1 s | |
| Continue Watching from the profile (Prime Video) | shows the profile's titles | |
| Search inside Disney+ ("toy story") | 11 titles | |
| Search inside Netflix ("squid"), keyboard up | 5 titles; the tab bar hides behind the keyboard | `netflix-search.png` |
| Pixar brand page | franchise rows | |
| See All on Trending Now (Disney+) | grid, "80+ titles", loads more on scroll | `disney-see-all.png` |
| Browse All Movies (Disney+) | 1,813 titles in Canada (same as the audit); Animation gives 456 | `disney-browse-animation.png` |
| Categories directory (Disney+) | 321 categories in groups | `disney-categories.png` |

Coming Soon is thin (one Disney+ title in Canada on the day): TMDB only lists a title under a service once a
streaming date is attached, so upcoming titles are rarely there. The Home row hides itself below 3 titles; the
directory entry still opens.

## Title pages

A title opened inside a hub (any row, See All, Browse, search, My List, or a related title on another title page)
opens as that service's own title page; `DetailRoute.providerKey` carries the service. The layout is drawn by
`composeApp/.../providerhub/ProviderTitleScreen.kt`, while every action (Play/Resume and which episode, the manual
source picker on long-press, downloads, My List, episode long-press actions, trailers) comes from the regular detail
screen (`MetaDetailsScreen`), so behaviour is identical. On iPad the artwork stays full width (height capped to 62% of the screen) and the text, buttons and lists sit in a centred column up to 760 pt wide; related grids show 5 across. Checked on the iPad Pro 11-inch simulator on 2026-12-06 (Apple TV title "Stick": hero about 60% of the screen, centred column, episodes 3 across, Related with no caption).

On iPad the hubs also adapt (`ProviderHubComponents.kt`, `wide = screenWidth >= 600.dp`): HBO's full-bleed hero and
Apple TV's banner switch to the landscape backdrop at about half the screen height (on a phone they keep the tall
portrait art), and HBO's large poster rows drop to about five across (150-190 pt) instead of three giant posters.
Netflix, Disney+ and Peacock keep their centred portrait card; Prime keeps its 16:10 card.

| Service | Layout (from the reference screenshots) |
|---|---|
| Netflix | 16:9 artwork, round close button, "N SERIES/FILM" only for Netflix originals, white Play and grey Download buttons, the episode Play starts, Cast/Creators lines, My List · Rate · Trailer, tabs with the red bar on top: Episodes · More Like This · Trailers & More |
| Disney+ | tall artwork with the title logo, rating chip, "2020 – 2024 • 5 Seasons • Comedy", progress with "16 min left", white PLAY/CONTINUE, RESTART · WATCHLIST · TRAILER · DOWNLOAD, tabs EPISODES · SUGGESTED · EXTRAS · DETAILS, season pill |
| Prime Video | artwork, logo left, "✓ Included with Prime" (only when TMDB lists it on Prime in the region), Play movie / Download, Watchlist · Like · Not for me · Trailer, tabs Episodes · Related · Trailers · More details |
| HBO Max | full-bleed artwork with the round play button, + and download on it, gradient progress line, big title, "S1 E1: …", "23 MIN [rating] 1994", "Seasons 1 2 3" tabs, full-width episode stills, then More Like This, Extras, Cast & Crew, Details |
| Apple TV | tall artwork, centred logo, "Drama · 2024 · 45 min · Apple TV ›", white Play/Resume pill, "S2, E1 · Title: …", season menu with sideways episode cards, Related, Trailers, Cast & Crew, About, Information; Up Next and download at the top right |
| Peacock | artwork, logo left, "2008 · Kids · 1h 32m", Starring line, rating box, gold WATCH NOW/RESUME, MY STUFF, tabs Episodes · You May Also Like · Extras · Details, episode stills with the title on them |

Honesty: no HD/5.1/Dolby badges (unknown); "More Like This" is TMDB's recommendations and similar titles kept only when
the same service carries them in the hub's region (`ProviderHubEngine.moreLikeThis`), shown without a caption.

On iPhone the page uses iOS's own back button (top left) instead of drawing a second one; Netflix keeps only its close
button when iOS draws none. The top bar turns solid with the title once most of the artwork has scrolled away. A hub
title's "tmdb:" id is turned into its IMDb id before the page opens (as everywhere else in the app), so watch progress
and My List match.

Checked on the iPhone 17 simulator (screens in `Docs/provider-hubs/screens/*-title*.png`):

| Service | Title opened | Seen |
|---|---|---|
| Netflix | Trinity; Doing Life (film) | hero, Play/Download S1:E1, Cast/Creators, More Like This (9 Netflix titles), Trailers & More; the film shows "N FILM", 1h 52m, Director, and no Episodes tab |
| Disney+ | The Remarried Empress → Arthdal Chronicles | logo hero, PLAY S1 E1, WATCHLIST · TRAILER · DOWNLOAD, episode list, Suggested (5 Disney+ titles); a suggested title opens in Disney+ style too |
| Prime Video | Spider-Noir | "Included with Prime", "Next Up · S1 E3", Watchlist · Like · Not for me · Trailer, IMDb 7.6, episode rows with air dates |
| HBO Max | Task | round play, ✓ (in My List) and download, progress line, "S1 E1: Crossings", "Seasons 1", full-width episode stills |
| Apple TV | Ted Lasso | centred logo, "Drama · 2020 · 33 min · Apple TV ›", Play S1 E1, ✓ and download top right, season menu with sideways cards |
| Peacock | ted | logo left, Starring line, TV-MA box, gold PLAY S1 E1, MY STUFF, DOWNLOAD, episode stills with titles on them |

The hubs' Continue Watching percentage is how much of the series the history says was watched; the title page's Play
button follows the app's own next-episode logic (same as the regular page), so the two can differ (Ted Lasso: 85% vs
Play S1 E1).

## Loading

The page opens from the last saved copy when there is one. Otherwise rows appear one by one as they arrive, in the
plan's order; the hero is fetched first, and Continue Watching / My List (many availability checks) and the brand logos
only after the first rows are up. TMDB requests run 10 at a time.

## Fire TV / Android TV

Same engine, same data rules: `bannertv-tv` copies `bannerCore/.../providerhub` at build time (`syncSerializdShared`
in `bannertv-tv/app/build.gradle.kts`), so plans, rows, Top 10, brands, originals and More Like This are the phone's.
Only the screens are TV-specific (Compose for TV, D-pad focus):

| Piece | File (`bannertv-tv/app/src/main/java/com/nuvio/tv/...`) |
|---|---|
| Streaming Services row on Home (six 112 dp tiles, row id `streaming` like the phone) | `ui/screens/home/HomeCuratedRows.kt` (`StreamingServicesRail`), `HomeRowOrder.kt` |
| Hub page: header with the service's tabs, spotlight backdrop that follows the focused card, hero with the service's Play / More Info, Continue Watching, My List, Brands, plan rows (Top 10 numerals, landscape, poster), endless rows | `ui/screens/providerhub/TvProviderHubScreen.kt`, `TvProviderHubState.kt` |
| Service look of the regular detail page (background, Play button colour and corner, Disney capitals, "N SERIES" / "DISNEY+ ORIGINAL" / "Included with Prime" line, More Like This limited to the service with its caption) | `ui/screens/providerhub/TvServiceSkin.kt`, `ui/screens/detail/HeroSection.kt`, `MetaDetailsScreen.kt` |
| Routes: `provider_hub/{providerKey}`, and `providerKey` on the detail route (kept for nested titles and saved child routes) | `ui/navigation/Screen.kt`, `NuvioNavHost.kt`, `DetailChildHost.kt` |

On the TV the title page is the app's own detail page re-skinned (not the phone's per-service layouts), because the
detail page carries the TV's D-pad behaviour, episodes, sources and trailer autoplay.

Focus rules: a fresh hub starts on the hero's Play button (it waits up to 3.5 s for the hero rather than settling on
the first card); coming back from a title restores the card, brand tile or hero that was focused; the hero advances
every 10 s only while it has focus, and any key press there restarts the timer (so OK never opens a title that changed
under the press); Back on Movies / TV Shows / a brand page goes to the hub's Home tab, then to the app's Home with the
service tile still focused.

Checked on a Fire TV Stick (screens in `Docs/provider-hubs/screens/tv-*.png`):

| Service | Seen |
|---|---|
| Netflix | hub with Netflix Top 10, spotlight following focus with the title logo; title page "N SERIES", square white Play, black page, More Like This limited to Netflix titles; Back restores the card. Captions re-checked after the TMDB wording was removed: `tv-apple-hub.png`, `tv-apple-morelike.png` |
| Disney+ | Continue Watching, Watchlist, Brands (Walt Disney Pictures, Pixar, Marvel, Lucasfilm, National Geographic), PLAY / DETAILS; title page "DISNEY+ ORIGINAL", PLAY S1 E1 in capitals |
| Prime Video | hub; title page "AMAZON ORIGINAL" |
| HBO Max | hub |
| Apple TV | hub opens on the hero, "APPLE ORIGINAL", Top 10 rows |
| Peacock | yellow pill Watch Now, Brands (Peacock, NBC, Bravo, Universal, DreamWorks); title page "PEACOCK ORIGINAL" (ted) with the yellow pill Play; Movies tab (own hero, Top 10 Movies); NBC brand page (Popular NBC, Now From NBC); Back from each |

Fixed while testing on the Stick: first focus landing on a card before the hero arrived; the hero advancing just
before OK; unreadable tabs over bright artwork (top scrim added); the Apple hub opening with nothing focused; Back from
a brand page not landing on the brand tile (switching pages removed the focused tile, focus briefly fell on a leftover
card of the old page and overwrote its remembered focus; pages now ignore focus while `away`) and showing an empty
spotlight (a brand tile keeps the hero's art).

The HBO Max icon (`provider_hbo.png`, phone and TV) had white corners baked in; they were made black so the icon
fills its square like the others.

## No captions, no data-source names on screen

Rows show only their title: no source or explanation lines ("Most popular on X in Canada", "Netflix's global Top 10 ·
week ending …", "In story order", "Only titles on X", "Similar titles X carries"), on every service, tab and title page,
phone, iPad and TV. The hubs drop their explanatory notes too (search hint, "Titles play through your own sources",
"N categories, each showing only what X carries", "N titles in Canada"); the footer is just "Region: Canada" as a
button. The Home row shows the six icons without names under them.

TMDB is named only in Settings (its own settings pages, ratings sources, the collection editor that takes TMDB ids, and
the licences/attributions page). Also gone: the regular title pages' "Powered by TMDB", the "Highly Rated Movies"
reason, "TMDB" in collection folder tabs, fallback row names and errors, and the TV's "from TMDB" line under rows built
from TMDB lists. Saved hub pages are keyed `page3:` so copies saved with old captions are not shown. Still showing TMDB
outside Settings: the TMDB rating badge next to IMDb on title pages (a rating source, switchable in Settings), and the
Live TV guide's channel-logo picker.

## Not done yet

- Sports, live TV, channels, the EPG (Peacock and Prime Video have these in their apps).
- Reaching past TMDB's 10,000-result cap (Prime Video films).
- A country-level Netflix Top 10 (only the global one is used).
