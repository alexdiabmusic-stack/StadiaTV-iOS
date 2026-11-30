# Netflix-inspired streaming experience — implementation status

Working document for the roadmap in the task brief. The local working tree is authoritative; commit
`8896bf039de1148c76450cd3728938bedfaba402` (pushed to `main`) is the audit reference only.
Update this file at the end of every task. Never mark something done that was not built and run.

Legend: **Done** (built, tested, wired) · **Partial** (what exists is noted) · **Not started** · **Blocked**.

---

## Phase 0 — Architecture and regression baseline

**Status: Done (2026-11-27).**

### 0.0 Regression baseline (before any change)

| Check | Command | Result |
|---|---|---|
| Shared core unit tests | `:bannerCore:macosArm64Test` (mirror at `/Volumes/BannerBuild/src/nuvio-enhanced`, synced from the working tree) | **560 tests, 0 failures, 0 errors, 0 skipped** (52 result files) |
| composeApp tests | `composeApp` `androidHostTest`/`commonTest` have pre-existing compile errors (see `home-discovery` notes); new composeApp-level logic is therefore tested through `bannerCore` | not a baseline — documented limitation |

### 0.1 Playback lifecycle as it exists today

Title selected → `StreamsScreen`/`PlayerStreamsRepository` (source selection) → `PlayerDestination` → `PlayerScreenRuntime`
(`features/player/PlayerScreenRuntime*.kt`) → engine:

* **iOS:** `iosApp/iosApp/Player/PlaybackBackendPolicy.swift` chooses AetherEngine or libmpv (`PlaybackEngineChoice`:
  automatic / aether / mpv; pure, unit-tested; one fallback per attempt) → `HybridPlayerBridge` → `AetherBridgeAdapter` / `MPVPlayerBridge`.
* **Android:** `PlayerEngine.android.kt` (Media3). **Mac (native SwiftUI):** `macApp/.../PlayerScreen.swift` (libmpv).
* The engine publishes a `PlayerPlaybackSnapshot` (position, duration, isPlaying, isEnded, …) polled by the runtime.

Per snapshot the runtime (`PlayerScreenRuntimeEffects.kt`):

* persists progress (`WatchProgressRepository.upsertPlaybackProgress` / `flushPlaybackProgress`, 60 s tick + on pause/end/exit);
* drives external scrobbling through `TrackingScrobbleCoordinator` (start/pause/stop/seek, request generations guard stale starts);
* feeds `LetterboxdRuntime.onPlayerSnapshot` (movies) and `SerializdRuntime.onPlayerSnapshot` (episodes), each with its own coverage tracker;
* decides the Next Episode card (`PlayerNextEpisodeRules.shouldShowNextEpisodeCard`) and autoplay (`PlayerNextEpisodeAutoPlay`);
* decides the movie recommendation stage (`PlayerNextEpisodeRules.movieRecommendationStage`, reading `playerMeta.moreLikeThis`);
* loads skip data: `SkipIntroRepository` (IntroDB, AniSkip, Anime-Skip via ARM/Simkl id mapping) merged with embedded chapters
  (`ChapterSkipIntervals`, `mergeSkipIntervals`).

### 0.2 Ownership map (who owns what today)

| Concern | Owner today | Problem found |
|---|---|---|
| Playback session identity | `PlayerLaunch` + `activePlaybackKey` in the runtime | per-player-instance only; an engine fallback is not tied to a durable session id |
| Current position / duration | `PlayerPlaybackSnapshot` | fine |
| Actual viewing coverage | **only** `WatchedCoverage` inside `LetterboxdPlaybackTracker` (and a Serializd twin) | local Continue Watching and Trakt/Simkl never see coverage; exists only when those integrations are on |
| Narrative completion | nobody | credits start is used for *timing UI*, never for *completion* |
| User-marked completion | `WatchingActions` / `WatchedRepository` | fine, explicit override |
| History / scrobbling | `WatchedRepository`, `TrackingScrobbleCoordinator`, provider adapters | each provider decides independently |
| Continue Watching projection | `WatchProgressRepository` + `WatchProgressRules` + `watching/domain` policies | position-based completion |
| Next episode selection | `PlayerNextEpisodeRules.resolveNextEpisode` + `watching/domain` | sound; reused |
| Recommendation state | `bannerCore` `RecommendationEngine` (Home) | the player does not use it (reads `moreLikeThis`) |

### 0.2 Completion thresholds that exist today (all independent)

| Where | Rule | Source |
|---|---|---|
| Local Continue Watching / `isProgressComplete` | `isEnded` **or** position ≥ **90%** (position-based: dragging to 90% completes); streams < 121 s are treated as placeholders | `watching/domain/WatchingPolicies.kt:9,24` |
| Trakt progress projection | progress ≥ **90%** | `trakt/TraktProgressRepository.kt:48` |
| Simkl projection / scrobble stop | ≥ **80%** → scrobble, else pause | `simkl/SimklProjections.kt:781`, `SimklScrobbleResult.kt:132` |
| Letterboxd | unique **coverage** ≥ **95%**, or player end with coverage ≥ **60%**; seeks are not watching | `bannerCore/.../LetterboxdPlaybackTracker.kt` |
| Serializd | per-profile `completionThreshold` default **0.90**, coverage-based | `bannerCore/.../SerializdModels.kt:209`, `SerializdManager.kt:459` |
| Next Episode card | credits/outro start, else user threshold (97–100% or 0–3.5 min before end); heuristic post-credits scene | `PlayerNextEpisodeRules.kt` |
| Movie recommendation card | credits start + 4 s, else last 4 min, last 30 s, ended | `PlayerNextEpisodeRules.movieRecommendationStage` |

Platform-independent decisions: all of the above (they are pure functions of position, duration, segments, coverage).
Engine-dependent: only the snapshot source and seeking.

### 0.3 Defects confirmed against the current tree

1. **Movie credits ignored (confirmed).** `SkipModels.kt:53` emits type `movie-credits`; `PlayerNextEpisodeRules.OUTRO_SEGMENT_TYPES`
   is `{outro, ed, mixed-ed}`; `creditsStartMs()` filters by it, so a movie with valid IntroDB credits falls back to the "last 4 minutes" guess.
2. **No typed segment model (confirmed).** Segment categories are decided from raw strings in ≥ 8 places with disagreeing alias sets
   (`segmentCategory` knows `credits`/`ending` but not `movie-credits`; `OUTRO_SEGMENT_TYPES` knows none of them; `AutoSkipSegmentType` knows all;
   `SkipIntroButton`, `InternalSkipAction`, `PlayerScreenRuntimeEffects:1181`, `ChapterSkipIntervals` each carry their own).
3. **Early return on IntroDB opening (confirmed).** `SkipIntroRepository.getSkipIntervals` returns as soon as IntroDB has an opening
   (`:81-89`), so recap/credits from other providers are never resolved and the unfinished result is cached.
4. **Cache is IMDb-keyed, unbounded, in-memory (confirmed).** `HashMap` keyed `imdb:season:episode`; no edition, duration, expiry or negative cache.
5. **Sentinel end time.** Anime-Skip's open-ended ending uses `Double.MAX_VALUE`.
6. **Watch Credits reset (confirmed).** `PlayerScreenRuntimeEffects.kt:886-891` sets `nextEpisodeCardDismissed = false` when playback ends
   (and autoplay is on), undoing an explicit "Watch Credits". `movieRecommendationDismissedStage` is also reset when the stage returns to 0.
7. **`isProgressComplete` is position-only** — seeking to 90% completes a title.

### 0.4 Decisions

* New pure shared policy code lives in `bannerCore` (`com.nuvio.app.features.playback`), tested in `bannerCore/commonTest`
  (`:bannerCore:macosArm64Test`). `composeApp` adapts to it; no module migration beyond moving the dependency-free `SkipModels.kt`
  into `bannerCore` under the same package (source compatible).
* Existing behaviour is kept until the replacement is wired and verified.

---

## Status at a glance (Phases 0–5; Phases 6 and 7 are not started, by instruction)

This section replaces the earlier one after an independent review of commit `ee6d3ced` found phases 1–5 incomplete. It reports nine separate
statuses per item, because "the tests pass" and "the user can use it" are different claims. A phase is **not** marked complete while any
requested feature in it cannot be reached or used.

Legend: ✓ yes · ◐ partly (the note says what is missing) · ✗ no · — not applicable.
**Core** = decision logic in `bannerCore` · **Runtime** = called by the live app · **UI** = a user can reach it · **Persist** = survives a restart ·
**Sync** = reaches external services / other devices · **Unit** = unit tests · **Integ** = tests through the app's own wiring ·
**Built** = compiled for Android and the iOS simulator (the Xcode app build is a separate line below) · **Device** = run on a real device.
**No row has been verified on a real device.** "simulator ✓" in the Device column means the item was seen working on the iPhone 17 simulator (see *Simulator evidence*); that is not a device run.

| Item | Core | Runtime | UI | Persist | Sync | Unit | Integ | Built | Device |
|---|---|---|---|---|---|---|---|---|---|
| **1.1 Segment model + reliability** (verified / unverified / approximate / invalid, per-use rules) | ✓ | ✓ | ✓ | — | — | ✓ | ✓ | ✓ | ✗ |
| 1.3 Providers: SkipDB, IntroDB (confidence, submissions, reference length now preserved) | ✓ | ✓ | ✓ | — | ◐ not run against the live services | ✓ | ◐ | ✓ | ✗ |
| 1.3 TheIntroDB | ✗ | ✗ | ✗ | — | ✗ | ✗ | ✗ | — | ✗ — blocked: no verified API contract |
| 1.6 Credits Skip target, Skip to Bonus Scene / Post-Credits, never across a scene | ✓ | ✓ | ✓ | — | — | ✓ | ✓ | ✓ | ✗ |
| 1.6 Lookup independent of the Skip Intro preference; stale/refined race guard; revalidation on a new cut | ✓ | ✓ | — | — | — | ✓ | ◐ epoch logic is in the player, not unit-tested on its own | ✓ | ✗ |
| **1.7 Unified completion** (policy, coverage, session generations, sticky completion, edition check) | ✓ | ✓ **on by default** | — | ✓ | ◐ | ✓ | ✓ app-level regression + 11 replayed scenarios | ✓ | ✗ |
| 1.7 Authoritative completion state on progress rows (legacy / user / policy / policy-incomplete) | ✓ | ✓ | ✓ Continue Watching | ✓ | ◐ server echo handled; other devices still infer from numbers | ✓ | ✓ | ✓ | ✗ |
| **1.8 Delivery pipeline** (one event → local history, Letterboxd, Serializd, Trakt, SIMKL, Smart Downloads, recommendations; retry, dedupe, profile waits) | ✓ | ✓ | — | ✓ ledger | ◐ Letterboxd/Serializd hand to their own engines; Trakt/SIMKL via scrobble or history mirror; none run against live accounts | ✓ | ◐ | ✓ | ✗ |
| 2.1 Post-Play state machine drives the live player | ✓ | ✓ | ✓ | — | — | ✓ | ◐ Robolectric overlay tests | ✓ | ✗ |
| 2.2–2.4 Two end actions, 5 s countdown from the machine, sticky Watch Credits (fixed to media-only reset) | ✓ | ✓ | ✓ | — | — | ✓ | ◐ | ✓ | ✗ |
| 2.5 Next-episode source preparation, expiry recovery (10 min trust, re-find before use), unaired handling | ✓ | ✓ | ✓ | — | — | ◐ | ◐ | ✓ | ✗ |
| 2.5 Audio / subtitle preference reuse for the next episode | ✓ existing | ✓ existing | — | ✓ per series | — | ◐ existing tests | ✗ | ✓ | ✗ — the player already keeps an explicit audio/subtitle choice per series and restores it on the next episode by language, name and forced flag (not by index); provider / resolution / HDR / speed carry-over was **not** added |
| 2.6 Cinematic movie Post-Play (the video steps back into a window on the **same** surface; featured title with reason, Play / Trailer / + / more, a strip of other picks) | ✓ window geometry, ranker | ✓ | ✓ | — | — | ✓ | ✓ `PlayerMoviePostPlayTest`, `MoviePostPlayPanelTest` | ✓ | ✗ — **simulator ✓** (window, featured title, Play / Trailer / more menu seen); starts a few seconds into known credits, otherwise in the last 30 s; the old card remains only on fold / camera-band layouts |
| 2.7 Contextual ranking of recommendations (franchise sequel first, genre fit, the profile's own recommendations and taste, quality; never watched or hidden titles; varied) | ✓ `PostPlayRanker` | ✓ | ✓ reason line | — | — | ✓ 14 | ✓ | ✓ | ✗ |
| 2.8 Trailers during Post-Play | ✓ existing resolver | ✓ | ✓ Trailer button, only when the featured title has one; plays in the title page's own popup (film paused) or opens externally per the app setting | — | — | ◐ absent case only | ◐ | ✓ | ✗ — **simulator ✓**: the trailer opened in its popup; never played on a device |
| 2.9 Series finale shows recommendations (not a dead Next Episode); a reminder for an announced but unaired next episode or season | ✓ machine | ✓ | ✓ same panel as a film; **Remind me** beside an unaired next episode | ✓ reminder | ✓ device scheduler | ✓ | ◐ | ✓ | ✗ — related titles come from the title's own "more like this"; there is no spin-off or sequel-series logic |
| 2.10 "Still watching?" with input-based (not controls-visible) detection | ✓ | ✓ | ✓ | ◐ in memory per sitting | — | ✓ | ✗ | ✓ | ✗ |
| 3.1 Rating consolidation feeds the recommendations (Letterboxd history **and BannerTV reactions**; other services' bulk ratings are not available) | ✓ | ✓ | — | ✓ | — | ✓ | ✗ | ✓ | ✗ |
| 3.2 Feedback: Not interested **and** like / love / not for me, per profile, applied at once | ✓ | ✓ | ✓ poster menu, title page, Post-Play menu | ✓ | — | ✓ | ✓ Post-Play (hides at once) | ✓ | ✗ — simulator ✓ (menu, title-page row, Not interested) |
| 3.3 Recommendations rebuild only for a real change (a value counts), at most once a minute, or when 6 h old; the last good result of each profile is kept and restored at start | ✓ `RecommendationRefreshPolicy` in `RecommendationCoordinator` | ✓ | — | ✓ | — | ✓ 13 | ✓ coordinator with a fake provider | ✓ | ✗ |
| 3.4 Endless rows obey the first page's rules (shown, hidden, watched never return; a row ends only when its source does) | ✓ | ✓ | ✓ Home rows | — | — | ✓ | ✓ `EndlessRowsTest` | ✓ | ✗ |
| 3.5 Hero selection (varied, stable all day, shown-yesterday ranks lower, ranked by the engine's match when it has one) | ✓ `HeroSelector`, `HeroHistory` | ✓ | ✓ Home carousel | ✓ | — | ✓ | ✗ | ✓ | ✗ |
| 3.6 Match label / percentage only with enough evidence | ✓ | ✓ | ✓ title page, Post-Play | — | — | ✓ | ✗ | ✓ | ✗ |
| 3.7 Explanations from the engine's recorded evidence | ✓ `RecommendationInsights` | ✓ | ✓ title page, Post-Play | — | — | ✓ | ✗ | ✓ | ✗ |
| 3.8 Adaptive Home order (off by default; anchors fixed; a manual order always wins; nothing moves while scrolling) | ✓ | ✓ | ✓ switch in Home settings | ✓ | — | ✓ | ✗ | ✓ | ✗ — simulator: the switch is there and stores its state; a re-ordered Home was not compared |
| 3.9 Artwork selection (language rules pick the tier; shape, size and community votes pick within it) | ✓ | ✓ TMDB backdrops and title logos | — | — | — | ✓ | ✗ | ✓ | ✗ — posters are not chosen this way |
| 4.1 Described search: parse → editable chips → names looked up → TMDB Discover (or recommendations / credits) → watched, saved and availability filters on the device → ranked, shown above the exact-title results | ✓ `SmartSearch` | ✓ | ✓ chips under the box + "Matches for your description" | — | ✓ TMDB | ✓ 9 | ✓ core with a fake provider | ✓ | ✗ — **simulator ✓** (live TMDB, one described query, chips removed and re-searched) |
| 4.2 Microgenres | ✓ | ✓ | ✓ Explore shelf and page, two taste-led Home rows | — | ✓ TMDB | ✓ | ✗ | ✓ | ✗ — simulator ✓ (Browse by mood shelf, a Workplace Comedies Home row) |
| 4.3 Release labels from real dates (Coming to Digital date, next unaired episode, a film's full date) | ✓ | ✓ | ✓ card bell, title-page chip, Post-Play | — | — | ✓ | ✓ `ReleaseReminderCenterTest` | ✓ | ✗ — simulator ✓ (labels and bell on Coming to Digital) |
| 4.4 Reminders: per profile, a "tomorrow" and a "today" notification that only say a release is scheduled; "now available" only after a confirmed listing (films, checked when the app opens) | ✓ `ReminderPlanner` | ✓ | ✓ | ✓ | ✓ Android WorkManager, iOS UserNotifications | ✓ | ✓ up to the device scheduler | ✓ | ✗ — **simulator**: set and cancel work and the day-before / release-day ids are scheduled and cleared; no notification has ever arrived; no background availability check |
| 4.5 My BannerTV in the Library (Continue Watching, recently watched, liked and loved, recent favourites, reminders; Saved lists and Downloads stay where they were) | ✓ | ✓ | ✓ rows under the quick-access cards, no new tab | ✓ | — | ✓ | ✗ | ✓ | ✗ — simulator ✓ |
| 5.1 Download Next Episode (profile-attributed, revalidated, storage-unknown defers, charging signal, retry timer, disabling cancels without metadata) | ✓ | ✓ | ✓ | ✓ | — | ✓ | ✗ | ✓ | ✗ — never run against real addon streams |
| 5.2 Downloads for You (a few of the profile's own recommendations, only those with a real downloadable source, within the budget; failed ones back off and stop at 3 tries) | ✓ | ✓ | ✓ switch in Settings | ✓ | — | ✓ | ✗ | ✓ | ✗ — **simulator ✓**: three real transfers started from this profile's picks and stopped by the switch; never finished a transfer, survived an app kill, or run on a device |
| 5.4 Reconciliation of automatic downloads at launch (finished while away, lost with the app, expired link, missing file), storage-budget enforcement for unfinished automatic downloads, expired-link replacement for next-episode and For You | ✓ | ✓ automatic downloads only; manual downloads behave as before | — | ✓ | — | ✓ | ✗ | ✓ | ✗ |
| 6 Profiles / parental, 7 parity / performance | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | — | ✗ not started, by instruction |

**Phases 1, 2, 3, 4 and 5 are therefore not complete.** Phase 1 is complete except TheIntroDB (blocked) and live-service verification.

Test and build results for this work are under *Validation*.

---

## Phase 1 — Playback segments and unified completion

| Task | Status | Wired into the app? |
|---|---|---|
| 1.1 Movie credits recognition / typed categories | **Done** | Yes (every raw-string site uses the normalizer) |
| 1.2 Shared segment contract + validation | **Done** | Yes: arbitration, validation and `creditsStartMs` use it. `PlaybackSegment` is the contract; `SkipInterval` stays the player's carrier |
| 1.3 SkipDB provider | **Done** | Yes (queried with the playing video's duration; 404 = no data, 429/5xx = retryable error) |
| 1.3 TheIntroDB provider | **Blocked** | No: its raw HTTP contract is not stated in its public docs, so nothing was guessed |
| 1.4 Segment-level arbitration, no early return | **Done** | Yes (`SkipIntroRepository` no longer returns at the first IntroDB opening; results are published incrementally) |
| 1.5 Edition-aware, bounded cache | **Done** | Yes (`SegmentCache`; negative caching for SkipDB only, see limits) |
| 1.6 Protected scenes | **Done** (not device-verified) | The takeover holdback is wired; the Skip button now uses `ProtectedScenePolicy.creditsSkipTarget` ("Skip to Bonus Scene" / "Skip to Post-Credits"), is absent inside a scene, and never seeks across one |
| 1.7 Unified completion policy | **On by default** (not device-verified) | `PlaybackCompletionRuntime` wraps the shared `PlaybackViewingCoordinator` (session generations, rewatch vs resume, interruption, edition check, sticky completion); the verdict is stored on the progress row (`WatchProgressCompletionBasis`) so the old 90% rule cannot overrule it; the flag was switched on after replaying representative traces (`UnifiedCompletionScenariosTest`) |
| 1.8 Completion events | **Partial** | The ledger is lock-protected, keeps undelivered events, cannot re-record a delivered viewing and backs off failed deliveries; `CompletionDelivery` hands each event to local history, Letterboxd, Serializd, Trakt, SIMKL, Smart Downloads and recommendations. Not run against live accounts |
| 1.9 Continue Watching behaviour | Not verified | Existing behaviour untouched |

### What was discovered, decided and built

* **Existing implementation** (Phase 0 §0.3): the movie-credits defect was real — IntroDB's `movie-credits` was in no outro set, so movie credits never
  triggered the recommendation. Five independent completion thresholds existed (local 90%, Trakt 90%, Simkl 80%, Letterboxd 95% coverage / 60% ended,
  Serializd 0.90).
* **Decisions:** one typed category normalized in one place (matching is on the whole label: `Opening Credits` → intro, `credits roll` → unknown);
  provenance kept (`SegmentSource`, `SegmentMediaContext`); a segment must pass validation (placeholder < 121 s, plausible location, 2% duration
  tolerance, edition match) before any automatic action; low-confidence and approximate matches are manual-skip only; completion is coverage-based
  (a seek adds nothing) and runs beside, not instead of, the old rule until it is judged on real playback.
* **bannerCore, `features/playback/`:** `PlaybackSegment`, `SegmentValidation`, `ProtectedScenes`, `PlaybackCompletion`, `MovieEndingStage`,
  `SegmentArbiter` (rank: user correction → chapters → matched provider → consensus → loose → low-confidence; clusters by stretch; credits cut around
  scenes), `SegmentCache` (bounded, TTL, negative TTL, stale grace, injected clock), `CompletionEvents` (ledger, coverage store, session tracker,
  feature flag), `PostPlay` (see Phase 2). **`features/player/skip/`:** `SkipModels.kt` (moved from composeApp, same package), `SkipIntervalSegments.kt`,
  `SkipDbProvider.kt`.
* **composeApp:** `SkipIntroRepository` (rewritten: arbitration, duration refinement, cache), `PlayerNextEpisodeRules`, `InternalSkipAction`,
  `AutoSkipSegmentType` (auto-skip also requires a trusted segment), `SkipIntroButton`, `PlayerScreenRuntimeEffects/Ui/SourceActions/PlaybackActions`,
  `PlayerPlaybackOverlays`, new `watchprogress/PlaybackCompletionRuntime.kt`, `WatchProgressRepository.upsert` (consults the policy only when the flag is on).
* **Behaviour changes to be aware of (intended):** (1) movies with IntroDB credits show the end-of-movie recommendation 4 s after the credits start instead
  of in the last 4 minutes, which is why the protected-scene holdback is wired with it; (2) `segmentCategory("movie-credits")` is now `"ending"`.
* **Tests:** `PlaybackSegmentTypeTest` 9, `IntroDbMovieCreditsRegressionTest` 7 (real IntroDB movie response), `SegmentValidationTest` 14,
  `ProtectedScenePolicyTest` 9, `PlaybackCompletionPolicyTest` 16, `PlaybackCoverageAccumulatorTest` 6, `MovieEndingStageTest` 6, `SegmentArbiterTest` 10 +
  limit 1, `SegmentCacheTest` 7, `SkipDbProviderTest` 10, `SkipFlowSemanticsTest` 3, `CompletionEventsTest` 11, `SkippedOpeningCreditTest` 5.
* **Mutation checks:** removing the `movie-credits` alias fails exactly the 5 targeted tests (restored).

### Phase 1 acceptance cases

| Case | Covered by |
|---|---|
| IntroDB movie-credits normalization | `IntroDbMovieCreditsRegressionTest` |
| Opening credits vs end credits | `PlaybackSegmentTypeTest`, `ProtectedScenePolicyTest`, `SegmentValidationTest` |
| Movie with several protected bonus scenes | `ProtectedScenePolicyTest` (130-min scenario), `PlaybackCompletionPolicyTest` |
| No timestamp data / unknown credits | `PlaybackCompletionPolicyTest`, `IntroDbMovieCreditsRegressionTest` |
| Different theatrical / extended editions | `SegmentValidationTest`, `SegmentArbiterTest`, `SegmentCacheTest` |
| Invalid or overlapping timestamps | `SegmentValidationTest`, `SkipDbProviderTest` |
| Provider disagreement, several same-type segments | `SegmentArbiterTest` |
| Stream switching during a segment | `PlaybackCoverageAccumulatorTest` (accumulator only) |
| Seeking directly to 99%, two sessions, skipped intro, credits, protected scene exit, rewatch, error clips | `PlaybackCompletionPolicyTest`, `SkippedOpeningCreditTest` |
| Confirmed absent vs no data vs provider error | `SkipDbProviderTest`, `SegmentCacheTest` (negative caching) |
| Duplicate / offline completion events | `CompletionEventsTest` (ledger only; no provider adapters yet) |
| Profile switch during playback, stale async responses | partly (cache keys; session-scoped results) — **no app-level test** |

---

## Phase 2 — Post-Play

| Task | Status |
|---|---|
| 2.1 Shared state machine | **Core done and now the live source of truth** (`PostPlayStateMachine`; `PlayerScreenRuntimePostPlay.kt` reads the player into its input and applies its decision: visibility, countdown, still-watching, series finale) |
| 2.2 TV episode ending experience | **Done, wired** — `PostPlayEpisodeActions` (identifier text, *Watch Credits* secondary, *Next Episode* primary with a countdown fill, accessibility descriptions) replaces the old `NextEpisodeCard` (left in the tree, now unused) |
| 2.3 Autoplay countdown | **Done, wired** — 5 s, measured by the state machine from when the source became ready; stands still while paused; the button's fill resumes from the machine's progress after a remount; cancelled by seeking back, dismissing, Watch Credits or autoplay being switched off |
| 2.4 Watch Credits | **Done, wired** — sticky for the whole media session: it is reset only when the media changes, no longer by a network change, the Skip Intro preference or the end of the file |
| 2.5 Next-episode preparation (semantic track matching, expiry fallback) | **Partly done** — the source is found ahead of the countdown, trusted for 10 minutes, and re-found before use if it waited longer; an unaired episode shows only its date. Audio/subtitle choices already carry over per series by language and name (existing behaviour). Provider / resolution / HDR / speed reuse not added |
| 2.6 Cinematic movie Post-Play | **Done, wired** — once a film's credits are under way the video steps back into a small window at the corner, **the same surface and the same decoder** (only its size changes, animated, with the controls and gestures set aside), and the rest of the screen shows the featured title: its picture, why it was chosen, year / rating / runtime, a short description, **Play** (starts it through the app's own play flow), **Trailer**, **+ My List**, a **more** menu (details, like / love / not for me, not interested) and a strip of the other picks. Tapping the small video or ✕ brings the credits back full screen. It starts about four seconds into credits whose start is known, or in the last thirty seconds when it is not (the last minutes of such a film may still be its story), and waits for a mid- or post-credits scene. On a fold or behind a camera band the earlier small card is kept. `PostPlayWindow` (geometry), `MoviePostPlayPanel`, `PlayerScreenRuntimePostPlay.kt`. Reference NuvioTV's player screens have an end-of-episode prompt only; nothing to copy for a film |
| 2.7 Movie recommendation ranking | **Done, wired** — `PostPlayRanker`: a sequel to what was watched first, then genre fit, language and era, the profile's own recommendations and genre taste (only from the engine's result for **this** profile), and quality; never what was watched or hidden; varied, and the featured title has a picture. Reasons are real ("Sequel to X", "Because you watched X", "Picked for you", "Similar to X") and a match label or percentage appears only with enough evidence |
| 2.8 Trailers during Post-Play | **Done, wired** — the **Trailer** button appears only when the featured title has a trailer; it pauses the film and plays it in the title page's own popup, or opens it externally when the app is set to that. Never played on a device |
| 2.9 Final-episode recommendations | **Done, wired** for the panel and the reminder — a series finale ends with the same panel; **Remind me** sits beside an announced but unaired next episode or season. Related titles come from the title's own "more like this": there is no spin-off logic |
| 2.10 Are You Still Watching? | **Done, wired** — `UnattendedViewingTracker` (3 automatic episodes, or 90 minutes on TV; a 6 h gap resets it); a manual seek, skip, or a real press or key at the player root count as interaction. Interaction detection is heuristic |

Tests: `PostPlayStateMachineTest` 19, `UnattendedViewingTrackerTest` 5. A real defect was found by the state-machine tests (automatic takeover stayed allowed
in not-yet-eligible branches while a protected scene was ahead) and fixed once in `decide`. **No visual or device verification of the new post-play UI.**

---

## Phase 3 — Advanced personalization

`bannerCore/.../features/personalization/Personalization.kt` (20 tests) plus the wiring below. **Wired into the app; nothing run on a device.**

| Task | Where it is used |
|---|---|
| 3.1 Signals | `RatingConsolidator` — newest rating wins, ties go to source priority. Letterboxd viewings **and the profile's own reactions** (like = 8, love = 10, not for me = 1) enter it; the result is the engine's rating input |
| 3.2 Feedback | `PreferenceFeedbackStore` (per profile). **Not interested** and **Like / Love / Not for me** are on a poster's long-press sheet, on the title page (a row under the actions) and in Post-Play's menu. Not interested leaves every recommendation list, endless row and Post-Play list at once and never touches history; a reaction changes the next rebuild |
| 3.3 Refresh | `RecommendationRefreshPolicy` now decides inside `RecommendationCoordinator`: rebuild for a real change (a rating's value counts), at most once a minute (a change inside the minute waits, then builds once with the newest inputs), or after 6 h. The last successful result of **each profile** is kept on the device (`RecommendationSnapshots`) and restored at start, so Home and offline start with it; a damaged record or another profile's is ignored |
| 3.4 Endless rows | `EndlessRowPolicy` through `EndlessRows`: extra pages never repeat a title already on Home, never include a hidden or watched one (with hiding on), and a row ends only when its source has nothing more. Used by Recommended For You, the personal rows and the TMDB rows |
| 3.5 Hero | `HeroSelector` replaces the random shuffle: genre cap 2, franchise cap 1, artwork required, ranked by the engine's match when there is one, titles shown on earlier days rank lower (`HeroHistory`, per profile), and the same answer all day |
| 3.6 Match | `MatchPresentation` through `RecommendationInsights`: a label from the standing among this profile's picks (needs ≥ 5 pieces of evidence), a percentage only with ≥ 30 and a real spread. Shown on the title page and in Post-Play. A title the engine did not pick, or any result built from acclaimed titles, shows nothing |
| 3.7 Explanations | `RecommendationExplainer` through `RecommendationInsights`, drawn only from what the engine recorded: the title it was seeded from, the row's own reason ("With …", "Saved a year ago"), or a genre the profile watches a lot |
| 3.8 Adaptive order | `AdaptiveHomeOrder.orderIds`: **off by default**; a switch in Home settings. Top 10, Recommended For You and Explore stay put; the rows below rank by taste; **an order the viewer arranged always wins**; nothing moves while scrolling |
| 3.9 Artwork | `ArtworkSelector` inside TMDB image choice: the existing language rules pick the eligible images, then shape, resolution and community votes pick one (backdrops and title logos). Posters are not chosen this way |

A profile switch never shows the previous profile's result: Home, Search, collection pages and Post-Play read the engine's state through `forProfile` / the profile check.

---

## Phase 4 — Intelligent discovery

`bannerCore/.../features/discovery/` (`SearchQuery.kt`, `Discovery.kt`, `SmartSearch.kt`) plus the wiring below. **Wired into the app and run on the iPhone simulator against live TMDB (described search, chips, Browse by mood, a Home microgenre row, Coming to Digital, a reminder set and cancelled); not run on a physical device, and no reminder notification has been seen arriving.**

| Task | Where it is used |
|---|---|
| 4.1 Described search | `SearchQueryParser` reads "crime series similar to Breaking Bad" into **editable chips** under the search box (✕ takes one off and searches again). `SmartSearch` looks up people, keywords and excluded companies, asks TMDB Discover (a series with a person uses that person's credits, since TMDB cannot filter shows by cast; "similar to" uses the title's recommendations), applies watched / saved / available-now **on the device**, and ranks. The result is one more shelf, **Matches for your description**, above the exact-title results, which are untouched; an ordinary title query is not parsed into anything. Names TMDB cannot find are listed |
| 4.2 Microgenres | The ten categories are answered by the same pipeline. Explore (the Search start page) has a **Browse by mood** shelf and a page per category; Home shows the two the profile's taste leans towards as ordinary rows. A category with fewer than 12 real titles is hidden |
| 4.3 Release labels | `ReleaseLabeler` is fed real dates: the **Coming to Digital** cards (a bell on each), a title page's next unaired episode / new season / a film's full release date, and Post-Play's unaired next episode. A theatrical date never makes a title playable |
| 4.4 Reminders | `ReminderStore` (per profile, with the title and artwork) and `ReminderPlanner`: a "tomorrow" and a "today" notification that say only that a release is scheduled; **"now available" is sent only after a confirmed listing**, which exists only for films (checked when the app opens). Scheduled with `ReleaseReminderPlatform` (Android WorkManager, iOS UserNotifications) at 09:00 local; the existing notification permission and channel are used. Stages whose day has passed are recorded, reminders long past are dropped, and a moved date re-arms the date stages |
| 4.5 My BannerTV | Rows at the top of the Library's Saved view, under the Downloads / Calendar cards, with no new tab: Continue Watching, Recently Watched, Liked and Loved, Recent Favourites, Upcoming Reminders (with a bell to take one back). Saved lists and Downloads stay exactly where they were. An empty section is left out |

---

## Phase 5 — Smart Downloads

| Task | Status |
|---|---|
| 5.1 Download Next Episode | **Done, wired** (not yet exercised against real addon streams) |
| 5.2 Downloads for You | **Done, wired** — a second switch under Download Next Episode. The coordinator reads only **this profile's** personal recommendations, looks for a source this app can really download (the addons are asked for the best handful; the answer is remembered for hours), and `ForYouPlanner` picks within the slots and the storage budget; a title that keeps failing waits out the back-off and stops after 3 tries. Finished automatic downloads are cleared by the viewer's auto-delete choice; turning it off stops unfinished ones without needing any metadata. **Run once on the simulator against the real addons** (three real transfers started, then stopped by the switch; see Simulator evidence); never seen finishing a transfer, surviving an app kill, or on a physical device |
| 5.3 Settings | **Mostly** — switch, storage limit, quality, episodes to keep ready (1–3) and delete-finished policy are on the Downloads settings page. "Wi-Fi only" is the existing *Allow mobile data* setting (inverted), not a second switch |
| 5.4 Native execution | Existing background mechanisms untouched. At launch `DownloadReconciler` now judges every **automatic** download by what the system actually has (finished while away → completed; lost with the app → resume or start over; expired link → a fresh source; missing file → failed); manual downloads are left exactly as the platform restored them. `StorageBudget` stops unfinished automatic downloads beyond a lowered limit (finished, manual and kept ones are never touched). Retries are still timed only while the app is open |

### How 5.1 works

* **Core (`bannerCore/.../features/smartdownloads/`):** `NextEpisodePlanner` reads settings, device conditions, the series' episode list, the finished episodes
  (from the shared completion events) and what is on the device, and returns *cancel, remove, enqueue* plus a reason for everything it did not do.
  * Only a series the viewer has downloaded something of is managed, and only once they have finished an episode.
  * It keeps the next 1–3 aired, unwatched episodes after the last finished one. A finished episode is deleted **only after the replacements are on the
    device**; it is given up first only when the replacement cannot fit otherwise, and never when it still would not fit.
  * Never deleted: pinned, retained, playing, an unfinished transfer, the series' last aired episode (unless the viewer chooses), and — by default —
    anything the viewer downloaded themselves (the delete policy is *Never / Automatic ones / All finished*; "All finished" is the viewer's explicit choice).
  * Gates: offline, cellular when Wi-Fi only, charging, free space above a 1 GB reserve, device-wide automatic limit, per-profile budget (manual downloads
    never count against either), retry back-off (15 min, 2 h, 12 h), 3 attempts, and a removal by the viewer is final.
  * Turning the feature off cancels unfinished automatic transfers and keeps everything finished.
  * `DownloadRecovery`, `DownloadFailures` (HTTP status or message → expired / gone / network / storage / file), `DownloadSourceSelector` (direct HTTP files only,
    quality cap, the viewer's provider breaks ties), `DownloadReconciler`, `SmartDownloadHistoryStore`, `ReleaseDates`, `EstimatedDownloadSize`.
* **App wiring (composeApp, `features/downloads/`):** `SmartDownloadsCoordinator` runs on: an episode finished (`PlaybackCompletionRuntime`), a download completed or
  failed, the player closing, a setting change, and app start. It builds the planner's inputs, then carries the plan out through the existing
  `DownloadsRepository` (on the main dispatcher). `PlayerStreamsRepository.fetchOnce` finds a source without touching the player's panels (it does not wake
  paused local plugin search). A direct file link wins; otherwise up to three debrid-resolvable streams are tried. `DownloadItem` gained `origin` and `pinned`
  (defaulted, so saved downloads load unchanged); an automatic request never replaces anything but a failed automatic attempt; `cancelDownload(byUser = false)`
  keeps the coordinator's own removals from being read as the viewer saying no. The Downloads screen labels automatic downloads and has a *Keep* button.
  `DeviceStorage` (Android `StatFs`, iOS file-system attributes) supplies free space. New strings are in the default `strings.xml` only.

### Phase 5 acceptance cases

| Case | Covered by |
|---|---|
| Completion queues next download | `NextEpisodePlannerTest.finishingEpisodeOne…` |
| Already downloaded next episode | `…anAlreadyDownloadedNextEpisode…` |
| Insufficient storage | `…insufficientStorage…`, `…aFinishedAutomaticEpisodeIsGivenUpFirst…`, `…freeingEverythingDeletable…` |
| Offline device / cellular restrictions | `…anOfflineDevice…`, `…cellularRestrictions…` |
| Source unavailable | `…anUnavailableSource…`, `DownloadRecoveryTest.sourcesThatCannotBeSaved…` |
| Expired stream URL | `DownloadRecoveryTest.anExpiredStreamUrl…`, `DownloadReconcilerTest.aSourceThatExpired…`, `SmartDownloadHelpersTest` |
| Interrupted download / app terminated by the OS | `DownloadReconcilerTest` (core only — see 5.4) |
| Manual download remains protected / last episode | `NextEpisodePlannerTest.manualDownloadsRemainProtected…`, `…theLastEpisode…`, `ForYouPlannerTest.manualDownloadsAreNeverCleared…` |
| Profile-specific storage budgets | `…storageBudgetsArePerProfile…`, `ForYouPlannerTest.theBudgetAndStorage…` |
| Smart Downloads disabled during transfer | `…disablingSmartDownloadsMidTransfer…`, `ForYouPlannerTest.disablingStops…` |
| Restricted title cannot be automatically downloaded | planner: `…aRestrictedTitle…`, `ForYouPlannerTest.excludes…`. **The app always passes `restricted = false`** — there is no maturity model until Phase 6 |

Mutation check: letting automatic-delete touch manual downloads and ignoring `pinned` fails exactly the 2 targeted tests (restored).

---

## Validation (this work)

| Step | Result |
|---|---|
| `:bannerCore:macosArm64Test` | **842 tests ran, 0 failed, 0 errors** — a fresh run after cleaning the results (2026-11-28), on the tree this document describes. (The "773" quoted in early notes cannot be reproduced and is withdrawn.) |
| `:composeApp:testAndroidHostTest` (the app's own tests, run through Robolectric on the JVM) | **2154 tests ran: 2116 passed, 30 failed, 8 skipped** (a forced rerun on the final tree). The 30 failures are the same 30, class for class, as in the first run of this suite (2128 tests); the 26 tests added since (the Post-Play panel and the player's movie ending, reminders, endless rows, image choice) all pass. The failing classes are listed below |
| Tests added through the app's wiring (composeApp) | `UnifiedCompletionRegressionTest` (10: seek to 95% stays incomplete through normalization, reload, Continue Watching; legacy rows; bonus-scene position; server echo; cascade), `InternalSkipActionTest` (9), `PlayerNextEpisodeTransitionTest` (4, rewritten for the new Next Episode actions) |
| `:composeApp:compileKotlinIosSimulatorArm64`, `:composeApp:compileAndroidMain` | BUILD SUCCESSFUL (both are also exercised by the Xcode and Android builds below) |
| Android app, `:androidApp:assembleFullDebug` | **BUILD SUCCESSFUL** (173 MB debug APK). Not installed or run on an emulator or device |
| Full Xcode build of the iOS app (simulator, Debug) | **BUILD SUCCEEDED** on the final tree (cinematic Post-Play, search, reminders, Downloads for You and the partial-file fix), installed on and run in the iPhone 17 simulator — see *Simulator evidence*. **Release archive 324 (`/Volumes/BannerBuild/archives/StadiaTV-2.0.0-324.xcarchive`) was made before Steps 5–8 and the partial-file fix: it does not contain them, and no new archive has been made** |
| Mac app | `:bannerCore:assembleBannerCoreDebugXCFramework` and the Swift debug build of the Mac app **built** against the final `bannerCore`; the Mac app was **not launched** |
| Fire TV app (`bannertv-tv`, its own project) | `:app:compileFullDebugKotlin` **BUILD SUCCESSFUL** against the final `bannerCore` (it copies the Serializd, watchlist and Letterboxd-tracker files from the shared core at build time, and `SerializdManager.kt` changed in this work). No APK was assembled and nothing was run on a stick |
| Physical device (iPhone, iPad, Android phone, Fire TV, Mac run); real Trakt / SIMKL / Letterboxd / Serializd accounts; real playback of a film to its credits with IntroDB data; a notification arriving | **not run** — everything above ran in tests or on the iPhone 17 simulator |
| App-side delivery consumers (`CompletionDelivery.kt`: local history, Letterboxd, Serializd, Trakt, SIMKL, Smart Downloads, recommendations) | **No app-level test.** The runner they plug into is tested with fake consumers (retries, duplicates, offline, rewatch, profile waits) in `CompletionDeliveryRunnerTest`, but each adapter calls singleton repositories directly and would need a seam to be tested without them |

Test files repaired so the app's tests compile (they had drifted from the code): `AndroidDownloadTransferTest` (now uses a download sink), `PlayerSurfaceGesturesTest`,
`PlayerGestureOverlayTest`, `NextEpisodeCardTest` (new gesture parameters), `FloatingNavigationBarGestureTest` (content lambda), `NavigationBarGlassSettingsTest`
(touch-injection API), `ProfileAvatarBorderColorTest` (the tested resolver did not exist; it was added to production and used), `EpisodeShuffleTest`,
`NavigationSavedStateConfigurationTest`, `WatchProgressIdentityTest` (a 1-second "episode" is below the placeholder-length guard, so it now uses a real length).

Failing app tests that are **not** from this work and were **not** fixed (they could not be run at all before, so they are not proven to have passed earlier either):
`PlayerGestureOverlayTest` 5, `DownloadSubtitlesTest` 4, `WhatsNewSnapshotBuilderTest` 3, `HomeHeroSectionTest` 3, `AndroidDownloadLifecycleTest` 2, `HomeHeroPagerTest` 2, `SettingsPagesTest` 2, `StreamOrientationTest` 2,
`RootTabHostTest` 2, `RatingsVisibilityTest` 1, `ThemeSettingsRepositoryTest` 1, `AvatarPickerTest` 1, `BackendRateLimitTest` 1 (expects a 60 s retry, gets 30 s), `HomeCatalogSettingsRepositoryTest` 1.
They fail on missing UI nodes, layout sizes, a retry delay and file-system fixtures; none touches the code changed here. `PlayerGestureOverlayTest` was one of the files repaired to compile, so its
5 failures are in the repaired test, not proof of a bug in the overlay.

## Simulator evidence (iPhone 17, iOS 27.2 simulator, full Xcode Debug build; not a physical device)

Run against the app built by `xcodebuild` (BUILD SUCCEEDED), with real network playback of Party Down S1E7 and the seeded profile.

| What was done | What was observed | Evidence |
|---|---|---|
| Opened Home, long-pressed a poster | The poster menu shows **Not interested** next to Mark as watched; tapping it stored `movie:tt36586020` as not interested for profile 1 (`music.preference_feedback.p1`) | `docs/screenshots/poster-action-not-interested.png`, `home-recommended-for-you.png` |
| Played S1E7 and dragged the timeline to ~99% | The end-of-episode layer appeared over the credits: **S1 · E8**, a glass **Watch Credits** and a white **Next Episode** (Skip Outro bottom left) | `docs/screenshots/player-end-of-episode-actions.png` |
| Same viewing, inspected the saved row | `lastPositionMs 1593070 of 1606981` saved as `isCompleted: false`, `completionBasis: POLICY_INCOMPLETE`, and **no completion event** was recorded: a drag to the end is not watching. The old rule would have marked it watched (episodes 1–6, saved earlier, show `LEGACY_INFERRED` and completed) | plist read from the app container |
| Pressed **Watch Credits** | The button disappeared, the credits kept playing, **Next Episode** stayed | observed |
| Pressed **Next Episode** | A source was found and S1E8 began loading ("Buffering…") | observed |
| Coverage record | `{"coverage": {...}, "referenceDurationMs": 1606981}`: the new format with the cut's length | plist |

### Second pass (Phases 2–5 wiring, same simulator, the build with the cinematic Post-Play and the new search / reminders / downloads)

All of this ran against the **real network** (TMDB and the profile's addons) with the seeded profile *Alex + Layal*. Screenshots are in `Docs/screenshots/`.

| What was done | What was observed | Evidence |
|---|---|---|
| Played a film to the credits, let the cinematic Post-Play open | The film shrank into a window at the corner on the same surface, the rest of the screen showed the featured title with its reason, **Play**, **Trailer**, **+ My List**, a **more** menu and a strip of other picks | `post-play-movie-cinematic.png`, `post-play-movie-more-menu.png` |
| Chose **Not interested** in the menu | The title left the strip at once | `post-play-movie-after-not-interested.png` |
| Pressed **Trailer** | The film paused and the title's trailer opened in its popup | `post-play-trailer-opened.png` |
| Opened a title page | The feedback row (Like / Love / Not for me / Not interested) is under the actions | `details-feedback-row.png` |
| Opened Library | **My BannerTV** rows sit under the Downloads and Release Calendar cards, with no new tab | `library-my-bannertv.png` |
| Typed **crime series from the last five years** in Search | Three editable chips (*Last 5 years*, *TV series*, *Crime*) and a **Matches for your description** shelf of real TMDB results (Tulsa King, MobLand, Reacher) | `search-described-chips.png` |
| Pressed ✕ on the *Last 5 years* chip | The chip went and the shelf was searched again with a different result set | `search-described-chip-removed.png` |
| Scrolled Home | A **Workplace Comedies** microgenre row of real titles (The Bear, Brooklyn Nine-Nine, Archer) between the ordinary rows; **Coming to Digital** cards carry *DIGITAL · DEC 1* labels and a bell | `home-microgenre-row.png` |
| Pressed the bell on *Street Fighter* | The bell filled. Stored: `music.release_reminders.p1` holds the reminder (DIGITAL, 2026-12-01, with artwork) and `release_reminder_scheduled_ids` holds the **day-before** and **release-day** ids only; no "available" id, because nothing confirms a listing | app preferences read from the container |
| Pressed the bell again | The reminder list became `[]` and the scheduled ids were cleared | same |
| Settings → Layout → Home Layout | **Adapt row order to your taste** is there, off by default; switching it on stored `music.home.adaptive_order = on` (switched back off afterwards). That Home actually re-ordered was **not** compared | same |
| Library → Downloads → settings | **Downloads for You** with storage limit, quality, episodes to keep ready and delete-finished | — |
| Switched **Downloads for You** on | Within about 20 seconds the coordinator chose three titles from this profile's recommendations, found direct sources for them, and started **three real transfers** (Sherlock Jr. 5.8 GB, Tommy Boy 4.5 GB, Cats & Dogs: The Revenge of Kitty Galore 6.5 GB; origin `FOR_YOU`, not pinned, within the 25 GB limit), recording one attempt each in `music.smart_download_history.p1`. Each had 68–121 MB when stopped | `downloads-for-you-active.png` |
| Switched it off again | All three transfers stopped and left the list; the pinned next-episode download, the manual downloads and the kept *Inception* were untouched (the list returned to its four original rows) | list read from the container |

Found by that last test and fixed: the three stopped transfers left their partial files (about 420 MB) in the app's temporary folder. The iOS downloader cancels with resume data (that is how *pause* works), the system keeps the bytes
named in that data, and throwing the data away on delete or switch-off never removed them. `removeSystemPartialFile` in `DownloadsPlatformDownloader.ios.kt` now does. After a rebuild the same test was repeated: two automatic transfers (252 MB and 204 MB in, different picks this time) were stopped by the switch and **no partial file remained** in the app's temporary folder 4, 10 and 20 seconds later, with the resume-data folder empty. The check is a before/after on the simulator, not a unit test (`NSURLSession` resume data cannot be produced in a test), and it was not run on a device.
Incidentally, the next-episode download that was still "Downloading" when the app was closed (*The Kingsroad*) was **Completed** after the relaunch. Whether the platform's own restore or `DownloadReconciler` set that is not distinguishable from what was observed, so it is not counted as evidence for the reconciler.

Not exercised on the simulator: the autoplay countdown fill (autoplay for the next episode was off in this profile), pause freezing the countdown, "Still watching?", an unaired next episode,
the series-finale card, a film with a post-credits scene, Skip to Bonus Scene, rewatch, profile switching during playback, a reminder notification actually arriving (it is due at 09:00 on the day; the
notification permission state was not observed either), a "now available" check, Downloads for You finishing a transfer or surviving an app kill, launch-time reconciliation of a real interrupted transfer,
any tracking service. Those are covered only by the tests listed above.

## Fire TV evidence (Fire TV Stick `AFTKRT`, Android 11 / API 30, 32-bit ARM, about 1.6 GB RAM, the user's own profile and add-ons)

The Fire TV app (`bannertv-tv`) reuses the shared core by copying the files at build time (Gradle `syncSerializdShared`): `PostPlayRanker`, `RecommendationEngine` / `RecommendationCoordinator`, `PreferenceFeedbackStore`,
`SmartSearch` / `SearchQueryParser`, `MicrogenreCatalog`, `PlaybackCoverageAccumulator` / `PlaybackCompletionPolicy` and `SkipDbProvider`, with the TV supplying only the host seams (TMDB key, clock, key-value store,
OkHttp, `SharedPreferences`, active profile). A release APK (build 4) was installed on the stick and driven with `adb` key events; screenshots are in `Docs/screenshots/firetv/`. The adapters are covered by
`TvSharedCoreAdaptersTest` and `TvCompletionTest` (16 tests, green).

| What was done | What was observed | Evidence |
|---|---|---|
| Opened Home, long-pressed a poster, used Search, Settings → reset | Shared recommendations ("Recommended for you"), a taste-led microgenre row, long-press **Not interested** / reactions (the title leaves the row), described search with removable chips, and a reset in Settings | `home-recommended-for-you.png`, `home-microgenre-row.png`, `home-long-press-feedback.png`, `home-not-interested-applied.png`, `search-described-chips.png`, `settings-reset-feedback.png` |
| Finished films and episodes into the Post-Play layer | Sequel / collection / similar picks with their reason line and the feedback menu | `post-play-sequel.png`, `post-play-collection.png`, `post-play-similar.png`, `post-play-feedback-menu.png` |
| Played Game of Thrones S1E3, S1E4 and S1E5 from the start | **Skip Intro** appears bottom-left at the start of all three (SkipDB: 0 to 110.2 s on E3, 0 to 31.8 s on E4, 0 to 115.7 s on E5). Pressing OK on it (plain `DPAD_CENTER`, `ENTER` and a long press all tried) jumped to the end of the intro (`SEEK_SOURCE toMs=110200` in the player log). The button hides itself after 10 s by design, so it has to be pressed inside that window | `skip-intro-got-s1e3.png`, `skip-intro-got-s1e4.png`, `skip-intro-got-s1e5.png` |
| Resumed S1E5 about a minute before its credits (SkipDB outro starts at 53:11) and let it play | The credits rolled with **Skip Ending** bottom-left and the **Next Episode** card bottom-right ("S1 E6 · A Golden Crown", "Playing via ...", a Play button) on screen while the names were still scrolling; then "Preparing stream...", and S1E6 started by itself with its opening | `credits-next-episode-card.png`, `next-episode-preparing-stream.png` |
| Same viewing, then left the new episode | Continue Watching shows **S1 E6, 51m left**; S1E5 is no longer there (it counted as watched because it was really played through to the credits) | observed |
| Dragged S1E4 to about 95% and left | Continue Watching shows **S1 E4, 2m left**, not Next Up, and it stayed that way after force-stopping the app and again hours later after a full restart (the saved "not finished" mark survives the server echo) | observed |
| Dragged S1E5 to about 96% and left | **S1 E5, 1m left** (also not watched) | observed |

Found and fixed on the stick: the server keeps only a position and a length, so the echo of a dragged-to-the-end row read as watched. The unfinished mark now survives the echo of the same viewing
(`WatchProgressPreferences.mergeDisplayMetadata` / `sameViewing`), and a custom JSON reader keeps it across restarts.

Found and not explained: one drag of S1E3 to 97.2% followed by leaving made it watched (the card showed a check and Continue Watching offered S1E4). It happened with build 4 before the audio problem below was cleared; drags to about 95-96% on S1E4 and S1E5 did not do it
(those stopped short of 97%, so the exact 97% case was not repeated), and the code paths that can mark a title watched were read without finding the cause. Watch for it.

Known limits of the rule, seen during these runs: the earlier part of a half-watched title is credited as watched when it is resumed (`seedResume`), because only a position is saved, not the coverage. A viewer who drags to
97%, leaves, comes back and then jumps over the credits (or lets the next episode start) therefore completes it; a drag alone, or a drag then leaving, does not.

Stick behaviour to know when testing: after hours of uptime and a few hundred rapid seeks the stick's audio output stopped consuming frames (AudioFlinger "Frames written" frozen, the app's track idle). The player then reports
"playing" with a frozen picture and a fixed position until the stick is rebooted; the app is not the cause. Rapid `adb` key presses are also throttled, so scrub with `input keyevent 22 22 22 ...` in one call (about 10 s per press).

Not on the Fire TV, so not equal to the iOS app: (**Letterboxd** has since been added: it signs in with a pasted sign-in code, see the last section of this file), the **AniList**, **WeTrakr** and **PublicMetaDB** tracking / ratings providers,
and the OMDb episode-ratings service. IntroDB has no base URL configured on either platform (`INTRODB_API_URL` is empty in both builds), so SkipDB, AniSkip and Anime-Skip are the working skip sources everywhere. Serializd is on the TV (its own port of the shared engine) but never
run with a real account there. Downloads do not apply to the TV.

## Known limitations

* **Nothing in this document has run on a device.** The completion policy is on by default but has only been replayed in tests; watch for wrong "watched" results
  during the first real viewing. A stored override (`playback_flags` / `unified_completion` = `off`) puts the old rules back.
* TheIntroDB is not integrated (no documented wire contract). IntroDB and the anime clients swallow errors, so they cannot yet report "provider error" apart
  from "no data"; only SkipDB feeds negative caching. AniSkip and Anime-Skip carry no score, so they are trusted by source (moderated databases); IntroDB with
  no confidence and no submissions is now **unverified**: it still gets a Skip button but is never skipped automatically and does not decide completion.
* The server stores only a position and a duration. Another device running an older build, or any service that infers completion from numbers, can still
  call a policy-incomplete 95% row "watched"; this device keeps its own decision. A policy-completed row is sent to the server with its position at the end.
* With the shared policy deciding, the per-service "mark as watched after 90 / 95 / 98%" choices on the Letterboxd and Serializd pages are hidden (they would do nothing).
* Trakt and SIMKL: the live scrobble progress is held under 80% until the policy says finished, and lifted to 100% when it is; a title the scrobble did not reach is
  added to history through the existing watched-history mirror once the player has closed. Not run against real accounts.
* Post-Play: the movie ending, ranking, trailer and reminder are now built (see 2.6–2.9) but **never seen on a device**. A film whose credits are not known only gets the panel in its last
  30 seconds; on a fold or behind a camera band the earlier small card is used; **Play** follows the app's own play flow (a film starts straight away, a series resumes or starts, anything
  unresolved opens the title's page); a series' related titles are the title's own "more like this" (no spin-offs). A "season finale with the next season not in the metadata" is treated as a finale.
* The "still watching" count is in memory per sitting. A viewer's input is a press or a key at the player root; a wireless remote that sends no key events would not count.
* Smart Downloads: both automatic features attribute every download to the profile that asked for it, re-check profile, settings, protection and free space after each wait
  and before each action, and defer when free space is unknown. Downloads for You, launch-time reconciliation, source verification and budget enforcement are built. Downloads for You and its switch-off
  have run once on the simulator against the real addons (direct HTTP files); **launch-time reconciliation, budget enforcement, a finished transfer and a real interrupted transfer have not run on any device**. Retries are timed only while the app is open. Charging uses the platform battery state (unknown counts as not charging). A source is verified by
  asking the addons for the best handful of picks (remembered for hours), so a pass can be quiet for a profile whose addons have no direct links. No maturity policy exists, so nothing is
  restricted and the app does not claim to enforce any (`MaturityRestrictions` is the place Phase 6 will plug in).
* Recommendations: every Phase 3 component is wired (see the Phase 3 table). The restored copy of a profile's result keeps the genre weights but not the full taste profile until the next
  rebuild. The hero is chosen when Home builds its rows, so on a cold start before the engine has answered it is chosen without relevance (a varied set) and is then stable for the day.
  Reactions (like / love / not for me) are the only new input to taste; their weight comes from the existing rating scale.
* Search and discovery (Phase 4) are wired and were run once on the simulator against live TMDB (one described query, the chips, the mood shelf and a Home microgenre row; a person or studio query, "similar to" and the
  available-now filter were **not** tried): the keyword / person / company look-ups take the first result TMDB returns, the "available now" filter checks TMDB's
  watch-provider data for the top results only, a described query never replaces the exact-title results, and a runtime filter is applied by TMDB for Discover but not for the recommendations /
  credits paths. Microgenre keywords are matched against TMDB's keyword search, not a curated list; "Underrated 2000s Thrillers" was renamed **Well-Rated 2000s Thrillers** because "underrated" is not
  something the data can verify.
* Reminders: a reminder is a date plus the device's own scheduler, so it can arrive a little late on Android (WorkManager) and is not delivered if notifications are off (the viewer is told when it is
  saved). "Now available" is checked only when the app opens, for films, from TMDB's watch-provider data; there is no background availability check, and a series never gets one.
* My BannerTV shows Saved lists and Downloads where they already were; Continue Watching and the other rows are the new part. Titles liked or loved are shown from what the app already holds, then asked for
  from the metadata sources (a title that cannot be loaded is left out).

## Manual validation still required

* Movie with IntroDB credits: recommendation ~4 s after credits begin; with a post-credits scene it must wait for the scene; Skip lands on the bonus scene and never crosses it.
* Drag a film to 95% and leave: it must stay in Continue Watching at that position and must not become watched (also on Trakt / SIMKL / Letterboxd).
* Episode end: the two actions, the 5 s countdown standing still while paused, *Watch Credits* surviving a network change and the end of the file, an unaired next
  episode showing only its date, *Still watching?* after 3 automatic episodes with no real input.
* Rewatch a finished film: a new viewing, a new diary entry. Close and reopen a half-watched film: the first evening still counts.
* Switch profile during a download pass and during a completion delivery: nothing lands on the other profile.
* Download a show manually, finish episode 1, confirm: episode 2 stays, the next episode appears as *Added automatically*, episode 1 is removed only after
  that one finishes (with *All finished*) and is kept by default; *Keep* protects an episode; deleting an automatic download by hand does not bring it back;
  switching the feature off mid-transfer stops unfinished automatic downloads (also offline).
* Smart Downloads with real addon streams, a debrid-only setup, an expiring link, low storage, mobile data, "only while charging", and an app relaunch mid-transfer.
* Existing Downloads screen and manual download flow unchanged (replace, pause, resume, delete).

## Remaining work

1. **Device and live-service verification of everything above** (the biggest gap). The cinematic Post-Play, its trailer, described search, microgenres, reminders (set and cancel) and Downloads for You have now been
   seen on the iPhone **simulator** against the live network. Still never run: anything on a physical device; a reminder notification arriving; a "now available" check; a person, studio or "similar to" search;
   Downloads for You finishing a transfer or surviving an app kill; launch-time reconciliation of a genuinely interrupted transfer; storage-budget enforcement; a film's credits with real IntroDB data; and every
   tracking service (Trakt, SIMKL, Letterboxd, Serializd) with a real account.
2. Step 9 leftovers: app-level tests for the seven delivery adapters in `CompletionDelivery.kt` (they need a seam in front of the singleton repositories they call); the 30 app tests in untouched areas that fail;
   a Release archive that contains Steps 5–8 (archive 324 predates them) and has to be uploaded by the owner through Organizer; Android and Mac were built but never launched; Fire TV was installed on a Fire TV Stick and exercised (see Fire TV evidence), but only with Game of Thrones, a few films and the user's own add-ons.
3. TheIntroDB once its contract is verified.
4. Phases 6 and 7 (by instruction, not started).

## Letterboxd on the Fire TV and the Mac desktop app (2026-11-29)

Letterboxd now runs on the Fire TV through the shared manager. A TV cannot show Letterboxd's sign-in page, so the sign-in is handed over as a
"sign-in code" (see `SIGN_IN_CODE.md`). Verified on the Stick: the Letterboxd page, the QR page the TV serves on the home network, a pasted
code reaching the TV (a deliberately damaged code and a well-formed but fake one were both refused with the right message), and the server
stopping when the dialog closes. Not verified: a real Letterboxd account (credentials are never typed by the assistant).
Screenshots: `screenshots/firetv/letterboxd-*.png`.
