# Parental controls: architecture

How BannerTV decides what a profile may see and play, where the rules live, and how they reach every device.

## Layers

| Layer | Where | What it does |
|---|---|---|
| Policy model | `bannerCore/.../features/family/FamilyModels.kt` | Profile kinds, maturity tiers, feature switches, live TV and sports rules, viewing schedules, household and device policies, canonical `ContentRef` keys |
| Certificates | `Certifications.kt` | Maps regional certificates (US, CA incl. Québec, GB, FR, DE, AU, NL, BR, numeric fallback) to tiers. Preferred region wins; otherwise the strictest certificate, marked `OtherRegion` |
| Title facts | `TitleRatings.kt` | Looks up TMDB `release_dates` / `content_ratings`, genres, adult flag and keywords; caches 7 days in memory and on disk; builds `ContentFacts` for titles, episodes and live channels |
| Decisions | `ParentalPolicyEngine.kt` | The only place rules are applied: content, playback, features, profile switching, devices, sources, admin actions, time |
| Screen time | `ScreenTime.kt` | Pure screen-time engine (allowances, windows, bedtime, morning, breaks, episode limits, grace, weekly and educational time) and `TrustedClock` |
| Approvals | `Approvals.kt` | Scoped approvals (once, 24 h, until a time, always, episode, season, series, event), requests, event exceptions |
| PIN | `ParentalPin.kt` | PBKDF2-HMAC-SHA256 local verifier (60 000 rounds), lockout ladder, pure-Kotlin SHA-256 checked against RFC vectors |
| Household sync | `composeApp/.../features/family/FamilyRepository.kt`, `FamilyApi.kt` | Device credentials, 30-second pull, usage slices, approvals, requests, remote commands, offline snapshot |
| Gates | `FamilyGate.kt`, `FamilyProfileGate.kt`, `PlayerScreenRuntimeFamily.kt` | Playback chokepoint, profile-switch lock, in-player time limits and remote commands |
| UI | `FamilyCenterPage.kt`, `FamilyUi.kt` | Settings › Family Center, PIN pad, blocked screen with Ask a grown-up |
| Server | `family-backend/migrations/*.sql` on the `bannertv` Supabase project | Households, devices, sessions, policies, approvals, requests, usage, commands, audit |

## Precedence

`ParentalPolicyEngine.evaluateContentAccess` applies rules in this order; the first that decides wins:

1. Guest expiry, household blocks, household maturity cap for minors
2. Device rules (removed device, profile not assigned to the device)
3. Profile blocks (the title or anything containing it: series, season, genre, hub, source, channel group)
4. Sources and providers (hubs off or approved-only, blocked add-ons and playlists, channel and group blocks, adult / news / international / pay-per-view channels, approved-channels-only live TV)
5. Feature switches (movies, series, live TV, sports and leagues, podcasts, documentaries, gambling)
6. Schedule and screen time (playback only)
7. Approvals: a valid approval lifts only the override kinds it names, and only the rules after it
8. Maturity tier
9. Sensitivity rules (only known presence blocks; "require approval when unknown" asks a parent)
10. Defaults: approved-only catalogs, unidentified content, unknown ratings

Nothing below level 7 can be lifted by anything other than an approval; when two rules disagree the stricter wins.

## Unknown metadata

A title with no usable certificate has an unknown rating; content that can't be matched to TMDB is unidentified. Both follow the profile's unknown-content rule (Allow, Ask a parent, Block, Approved titles only, Approved sources only). Kids, Little kids and Guest presets block unknown content. A lookup that fails while offline uses the last stored answer; with none, the rating is unknown, never assumed safe. Keywords and genres can show that something sensitive is present; they never prove absence.

Episodes use the series certificate, marked `SeriesLevel`, because per-episode certificates aren't available from TMDB.

## Enforcement points

| Surface | How it is enforced | Status |
|---|---|---|
| In-app player (every launch path: details, Continue Watching, search, hubs, downloads, deep links, live TV, sports) | `PlayerDestination` evaluates `FamilyGate.check` before `PlayerScreen` is composed; blocked launches show `FamilyBlockedScreen` | Done |
| Next episode / Up Next / episode list inside the player | `BindFamilyEffects` re-checks when the active episode changes and stops if not allowed | Done |
| External players | `openExternalPlayback` and the in-player "open in" both check content and the External players switch | Done |
| Screen time | `BindFamilyEffects` counts 5-second ticks only while playing; warnings at 15 / 5 / 1 min; stops at the limit; finish-the-episode grace once a day | Done |
| Remote stop / pause / resume / lock | Server commands, delivered on the 30-second pull, acknowledged | Done (up to 30 s delay) |
| Profile switching | `FamilyProfileGate.guard` on every switch path (tab bar switcher, native switcher, profile picker, the launch picker after a relaunch). The current profile is read from the stored `last_profile`, and a PIN entered here allows one switch only. Every switch also ends any open parent session | Done |
| Home rows, Continue Watching, Top 10, hero, search results, hubs, collections, See all, details rails, library shelves | `FamilyBrowse` filters each list through the engine on the Browse surface; card-level backstop on shared poster cards (see Browse filtering) | Done (Compose app) |
| Live TV guide and channel lists | Not filtered; live playback is still checked by the player gate | Not done |
| Casting, AirPlay, picture in picture, downloads start | Feature switches exist in the engine; the buttons are not hidden yet | Not done |
| Settings | `familySettingsAllowed` replaces Settings with a "Settings are for grown-ups" page on any profile whose rules turn Settings off (every non-adult preset, or a device a parent locked). Switch profile and "Grown-up: open with PIN" are offered; the PIN session ends when Settings leaves the screen. On iOS each native tab has its own Compose host, so the gate also watches `NativeTabBridge.activeTab` and treats a tab change as leaving. Opening a page inside Settings (Family Center) is not leaving | Done |
| Banner Kids interface (kids Home, curated rows, character hubs) | Not built | Not done |

## Browse filtering

`composeApp/.../features/family/FamilyBrowse.kt`. For a restricted profile, every title shown in a list is decided by
`ParentalPolicyEngine.evaluateContentAccess(…, Surface.Browse)` using the same `TitleRatings` facts the player uses. Rules:

* **Fails closed.** A title stays hidden until its decision is known; a lookup error hides it. Rows therefore fill in a moment
  after they appear on a slow connection, and a row whose titles are all hidden is not drawn at all.
* **Unrestricted profiles take the fast path**: `FamilyRepository.isUnrestricted` returns early, no lookups, lists unchanged.
* **Decisions are stamped** with a hash of the profile's policy, the household, the device and the approvals, so a rule
  change, approval or household block takes effect on the next sync without restarting. Certificates are cached a week by
  `TitleRatings`; decisions are cached in memory per profile. Four lookups run at a time.
* **Episodes count as their series** (Continue Watching, Up Next), matching the series-level certificate the player uses.
* Lists are filtered where they are built (`HomeCatalogRowSection`, `PosterGridRow`, Top 10 before ranking, hero, hubs,
  collections, See all, Continue Watching, trailer history); `HomePosterCard`, `HubPosterCard` and `LabeledPosterCard` also
  refuse to draw a hidden title as a backstop for lists that aren't filtered.
* **Collection cards** have no certificate: a card is judged by the title its artwork and logo come from (`art`, else
  `logo`, else the first title in its story order) and hidden when it names none. Lists of cards are filtered in the Home
  rail and search; `ExploreCollectionCard` refuses to draw a hidden card as a backstop for the collections browser grids.
* Titles that need a parent's approval are hidden in browse like blocked ones; a child can still ask from the blocked screen
  (reached from a deep link or a title a parent shared), not from a browse row.

## Data flow

```
Settings › Family Center (parent, PIN)          Player / profile switch (any profile)
        │ family_put_policy …                            │ FamilyGate / FamilyProfileGate
        ▼                                                ▼
 bannertv Supabase (family schema) ◀── family_pull every 30 s ── FamilyRepository (snapshot in Keychain)
                                   ◀── family_report_usage (5 s ticks, sent each pull)
```

## Known rough edges (not security holes)

* The stream picker opens before the family check, so a child picks a source and only then sees the blocked screen.
* The blocked screen sits on the player route, which forces landscape on phones; the PIN pad has a two-column landscape
  layout for this. After leaving the player, the app can stay in landscape until the phone is turned.
* When the next episode is blocked inside the player, playback stops with a short message and returns to the source list
  instead of showing the blocked screen with "Ask a grown-up".
* In landscape, the on-screen keyboard covers the fields of the "Reset the parent PIN" dialog while typing (Return
  dismisses it). Portrait is fine.
* After creating a household, Family Center starts locked; the parent must type the new PIN once to edit anything.
* Browse rows fill in after the certificate lookups finish (pending titles are hidden), so on a cold cache rows appear a
  moment later and Top 10 numbers can shift while titles are decided.
* Grid screens filter each grid row separately, so a row can come out shorter than its neighbours.
* A hidden title inside a row that isn't filtered at list level leaves its spacing behind (card backstop only). The same
  goes for hidden collection cards in the collections browser grid.
* Collections with no art title (episode collections and a few others) are hidden from restricted profiles altogether.

## Sync and conflicts

* Profile policies carry a version. `family_put_policy` refuses a stale version (`version_conflict`); the editor reloads.
* Usage slices are idempotent by `(session_id, seq)` and clamped to 0–120 s, so retries never double-count.
* Approvals are consumed on the server atomically: a one-time approval can't be used twice or on another profile.
* The device keeps the last snapshot (policies, approvals, usage, pauses) so restrictions keep working offline.

## Migration

A profile with no stored policy is an unrestricted Adult profile, the same as before the feature. A device that is not in a household takes the fast path everywhere (no lookups, no change in behaviour).
