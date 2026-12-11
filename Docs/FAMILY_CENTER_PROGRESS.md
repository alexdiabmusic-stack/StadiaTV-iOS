# Family Center: progress

Status of each milestone in `FAMILY_CENTER_MASTER_PLAN.md`, as of 2026-12-07. "Verified" means seen working on the iPhone 17
simulator against the live `bannertv` Supabase project, with the server rows checked in SQL. "Built" means the code exists
and compiles but nobody has watched it work. Per-case detail is in `PARENTAL_CONTROL_TEST_MATRIX.md`.

Platform scope of everything below: the shared Compose app (iPhone, iPad, Android phone). The Fire TV app and the Mac app
have no family code yet.

| # | Milestone | Status |
|---|---|---|
| 1 | Policy engine and data model | **Done.** Engine, certificates, screen time, approvals, PIN and presets in `bannerCore`; 55 unit tests (engine 29, screen time and PIN 13, sports 5, policy serialization 3, ratings 5) |
| 2 | Household backend | **Done.** `family-backend/migrations/001`, `002` and `003` applied to the live project. Exercised through the app: create, PIN session, policy save, request, decide, grant, consume, usage, pause. Pairing, join and server PIN lockout are built but not exercised |
| 3 | Universal playback enforcement | **Done for the Compose app.** Verified: Continue Watching launch, next episode inside the player (now the blocked screen), profile switching including after a relaunch, and the stream picker check (a paused or blocked title stops before any source list). Built, not verified: external players, downloads, deep links, live channels and in-player channel switches |
| 4 | Screen time | **Partly verified.** Counting, upload and "Pause watching" from Family Center verified. Warnings, limit stop, grace and the trusted clock are covered by unit tests only |
| 5 | Family Center (parent) | **Built; core verified.** Verified: household setup (now opens unlocked), recovery code, unlock, PIN reset, profile editor with the new feature, hub, character, Live TV and mode switches (SQL version bump checked), Requests, audit, Pause / Resume watching, delete household. Built, not verified: join/pair, Devices, Watching now, change PIN. Verified since: the editor's "Titles" section, where a parent searches for a film or series and taps Allow or Block. Zootopia 2 allowed and Zootopia (2016) blocked on a Teen profile, saved as policy version 8 with names stored for display. Sports rules (2026-12-11): every league or only chosen leagues, hidden leagues, fights and wrestling, sports news; verified on Teen (NHL hidden, fights off, news off saved as version 9; NHL and UFC league rows and NHL news left out of search). Not built: the step-by-step profile wizard, an Overview of live sessions, Preview as Child |
| 6 | Ask a parent | **Done, verified.** Child request from the blocked screen; parent decides with a scope; "allow with PIN" creates and consumes a one-viewing approval for exactly that episode |
| 7 | Browse filtering | **Built; mostly verified.** `FamilyBrowse` filters Home rows, Continue Watching, Top 10, hero, search, collection cards, hubs, collections, See all, details rails and library shelves. `FamilyLive` filters the Live TV channel lists, guide, search and the in-player channel list by guide mode. Verified on Kids 7+: Home, search, collection cards, character hubs. Verified on Teen: streaming hub pages (hero, rows, Continue Watching), hubs set to "approved titles only" (empty Disney+ hub with a "Nothing approved here yet" message; after a parent allowed Zootopia 2 the hub's hero and every row showed only that title), a parent-blocked PG film hidden from search. Built, not verified: Live TV filtering (no IPTV playlist on the test device) |
| 8 | Banner Kids | **Built; verified.** Kids Home (greeting, Continue Watching, Characters rail of 17 franchise hubs, family rows; Little kids get preschool first), kids Search with family chips and no mood cards, tabs that disappear live when a feature is switched off (Search, Live TV, Sports), Settings gate. All seen on the simulator |
| 9 | Modes | **Partly built.** Calm mode (no self-playing previews) and Bedtime mode (no previews, no autoplay of the next episode or movie) are in the engine, unit-tested and switchable in the editor; the details-page trailer follows them. Not built: Family Mode (a shared watching profile), Educational mode, guest kids profiles, parent-made playlists |
| 10 | Activity and privacy | **Built; summary verified.** Family Center "Activity and privacy": per-profile minutes for 7 or 30 days, a per-day average and the most-watched titles (verified: 10 min over 7 days shows "About 1 min a day"), "Clear viewing history" (new `family_clear_profile_history`, migration 003, which keeps the profile's rules and today's minutes) and "Delete history older than 30 days". Built, not verified: the two delete buttons, data export |
| 11 | Platforms and release | **Not started.** No Fire TV or Mac work; no release build made with this feature |

### Feature switches and where they are enforced

Each switch is decided by `ParentalPolicyEngine.evaluateFeatureAccess` (`FamilyFeatures` in the app). Hiding a control is
never the only protection: the action itself is checked where it happens.

| Switch | What happens when it is off |
|---|---|
| Downloads | Download buttons hidden on the details page; `DownloadsRepository` refuses to queue (checked where every download starts) |
| Casting | Cast button left out of the player |
| Picture in picture, background playback | PiP button left out; the iOS controller turns off automatic PiP when the app goes to the background |
| External players | `PlayerDestination` and the external-player hand-off refuse it; the choice is hidden on the details page |
| Trailers | Trailer rails, the post-play trailer and the details-page hero trailer are dropped |
| Previews that play by themselves (and Calm / Bedtime) | Home hero preview and the details-page hero trailer don't start |
| Next episode by itself (and Bedtime) | The post-play countdown doesn't start; the next episode is still offered as a button |
| Playback speed, skip intro | Speed control and skip buttons left out; automatic skip doesn't run |
| Cast and crew pages, More like this, Character pages | Person links, the related rail and the Characters rail left out |
| Text search, Live TV, Sports, Sports news | Tabs taken out of the navigation live (`FamilyTabs`); a profile that lands on one is sent Home; live channels are still judged before they play |
| Podcasts | Podcast results left out of search |
| Letterboxd and Serializd sync | Both sync runtimes skip a restricted profile |
| Gambling | Odds left out of sports extras |
| AirPlay | **No effect yet.** The app has no AirPlay button of its own; system screen mirroring can't be blocked by an app |
| Next movie by itself | **No effect yet.** The app has no next-movie autoplay to stop; the engine switch is ready for it |

## Bugs found and fixed during on-device testing

1. **Relaunch bypass (security).** After quitting and relaunching, the launch profile picker let a child leave an exit-locked
   kids profile without the PIN: the family state wasn't loaded yet and the "current profile" was whatever the app restored.
   Fixed: the gate loads the family state itself and judges against the stored `last_profile`. Verified.
2. **Open parent session after one approval (security).** A PIN typed on the blocked screen left the device unlocked for 10
   minutes, so the child could then switch to an adult profile or open Family Center. Fixed: blocked-screen and profile-switch
   PINs close the session right after the one action. Verified for both.
3. **PIN pad cut off in landscape** on the blocked screen (player route is landscape). Two-column compact layout. Verified.
4. **Recovery code never shown** after creating a household (state lost when the setup section left the screen). Moved to
   repository state, shown from the household header. Verified.
5. **"Offline" shown when the server answered.** Error classification fixed; other sync errors get their own wording.
6. **Number pad had no Done key**, hiding the Create button. Tapping outside the fields now dismisses the keyboard.
7. **Kids preset had "Can ask a parent" off.** Turned on for Kids (still off for Little kids).
8. **Continue Watching wasn't filtered (security).** A TV-MA series showed on a Kids 7+ profile's Home. Now filtered by series.
   Verified.
9. **Parent session carried across a profile switch (security).** A parent who unlocked Family Center on their profile and
   then switched to a kids profile left Settings open to the child. Every profile switch now ends the parent session.
   Verified.
10. **Settings stayed unlocked after leaving it on iOS (security).** The PIN-opened Settings didn't relock when the child
    tapped another tab, because each native iOS tab keeps its own host and the screen never "left". The gate now watches the
    native tab. Verified, including from inside Family Center.
11. **Collection cards weren't filtered.** Searching a TV-MA series on a kids profile showed its collection card with the
    show's artwork. Collection cards are now judged by their artwork title, and hidden when they name none.
    Verified.

12. **In-player channel switch skipped the check (security).** Picking another channel from the player's channel list
    played it without asking the engine. Every channel switch now goes through the same gate as a fresh start.
13. **Offline PIN override failed.** Without a connection, "Allow with PIN" checked the PIN on the device but then still
    waited for a server approval, so nothing played. The confirmed PIN now allows this one launch directly (a parent override
    for that launch only) and the parent session is closed straight away.
14. **A blocked next episode stopped with a short message** instead of the blocked screen. It now shows the blocked screen
    with "Ask a grown-up".
15. **The stream picker opened before the family check.** A child could pick a source and only then see the blocked
    screen. The check now runs first, in portrait. Verified (paused profile: blocked screen, Go back returns to details).
16. **The app stayed in landscape after the player.** The orientation lock is released when the player closes.
17. **The keyboard covered the "Reset the parent PIN" fields in landscape.** The dialog scrolls with the keyboard.
18. **Family Center started locked right after creating a household.** The new PIN now opens a parent session.
19. **The Download button showed on a kids details page with downloads off.** Hidden, and the repository refuses.
20. **Character hubs were missing from Kids Home.** Collections without an art title were hidden; their art title is now
    resolved from the collection's own titles. Verified: all 17 hubs shown.
22. **Restricted hub pages never finished loading.** When every title in a row was hidden, the row kept its placeholder and
    the page kept asking for more rows without end, leaving a blank gap. Emptied rows are now skipped, the page stops after
    18 rows with nothing to show and says so, and a "nothing here for this profile" message replaces the spinner. Verified.
23. **Home styled as a streaming service applied that service's hub rules.** Cards on a Home styled as Disney+ were judged
    as if they were inside the Disney+ hub, so an "approved titles only" Disney+ setting would have emptied Home. Home cards
    are now judged without a hub.
24. **A fully filtered row paged through the whole catalogue.** A row whose titles were all hidden kept loading pages to find
    one to show. It now stops after 60 titles.
25. **Per-day wording.** Under one minute a day read as "About 0 min a day"; it now says "under 1 min a day".
26. **Sports rules had no effect (found by the new tests).** League, team and fight-sport rules existed in the engine, but
    nothing in the app asked it about a sports game. Games are now judged through `FamilySports` and filtered where the
    sports data is built.
27. **Every game was hidden on Kids profiles.** Games count as live, so "approved channels only" Live TV hid the whole
    schedule, even scores. Channel rules now apply to a game only when it is tied to a channel (watching it on a channel is
    still judged by them when it plays). Unit-tested.
28. **Search kept a hidden league after a rule change** until the query changed. The league list now recomputes with the
    policy. Verified.
29. **"Watched today: 0 h".** Zero minutes now reads "0 min".
21. **Kids Home went blank after a tab was hidden live.** Hiding Search rebuilt the native iOS tab bar, which made new
    Compose hosts that kept their first frame. Hidden tabs now drop out of the bar in place. Verified, hiding and restoring.

## Known rough edges

See "Known rough edges" in `PARENTAL_CONTROL_ARCHITECTURE.md` and "open gaps" in `PARENTAL_CONTROL_SECURITY.md`.

## Not production ready

Milestone 11 is not built, 9 is partial, 10 is built but its delete and export actions are not verified, several parent screens have never been exercised, and nothing has run on a real device or
the Fire TV. Treat this as a working foundation, not a releasable feature.
