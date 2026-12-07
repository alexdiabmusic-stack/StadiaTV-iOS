# Family Center: progress

Status of each milestone in `FAMILY_CENTER_MASTER_PLAN.md`, as of 2026-12-07. "Verified" means seen working on the iPhone 17
simulator against the live `bannertv` Supabase project, with the server rows checked in SQL. "Built" means the code exists
and compiles but nobody has watched it work. Per-case detail is in `PARENTAL_CONTROL_TEST_MATRIX.md`.

Platform scope of everything below: the shared Compose app (iPhone, iPad, Android phone). The Fire TV app and the Mac app
have no family code yet.

| # | Milestone | Status |
|---|---|---|
| 1 | Policy engine and data model | **Done.** Engine, certificates, screen time, approvals, PIN and presets in `bannerCore`; 45 unit tests |
| 2 | Household backend | **Done.** `family-backend/migrations/001` and `002` applied to the live project. Exercised through the app: create, PIN session, policy save, request, decide, grant, consume, usage. Pairing, join, recovery and PIN reset are built but not exercised |
| 3 | Universal playback enforcement | **Done for the Compose app.** Verified: Continue Watching launch, next episode inside the player, profile switching including after a relaunch. Built, not verified: external players, downloads, deep links, live TV |
| 4 | Screen time | **Partly verified.** Counting while playing and upload to the server verified. Warnings, limit stop, grace, remote pause and the trusted clock are covered by unit tests only |
| 5 | Family Center (parent) | **Built; core verified.** Verified: household setup, recovery-code dialog, unlock, PIN reset with the recovery code, profile editor save, Requests list and decision, audit list, delete household. Built, not verified: join/pair, Devices, Watching now, change PIN |
| 6 | Ask a parent | **Done, verified.** Child request from the blocked screen; parent decides in Family Center with a scope; parent "allow with PIN" on the spot creates and consumes a one-viewing approval for exactly that episode |
| 7 | Browse filtering | **Built; partly verified.** `FamilyBrowse` filters Home rows, Continue Watching, Top 10, hero, search results, collection cards, hubs, collections, See all, details rails and library shelves through the engine. Verified on a Kids 7+ profile: Home (hero, Continue Watching, Top 10 renumbered, recommendations) and search (a TV-MA series and its collection card hidden). Built, not verified: hubs, See all, collection pages, details rails, library. Not done: the Live TV guide and channel lists |
| 8 | Banner Kids | **Partly built.** Settings gate done and verified: a kids profile sees "Settings are for grown-ups" with Switch profile and "Grown-up: open with PIN"; leaving Settings ends that session. Kids tab bar (Home, Search, Library) already existed. Not built: a kids-specific Home, curated rows, character hubs |
| 9 | Modes | **Not started** beyond the presets in the engine |
| 10 | Activity and privacy | **Backend only.** `family_activity`, `family_export`, `family_delete_profile_data` and `family_trim_history` exist and are wired in `FamilyRepository`; no screens |
| 11 | Platforms and release | **Not started.** No Fire TV or Mac work; no release build made with this feature |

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

## Known rough edges

See "Known rough edges" in `PARENTAL_CONTROL_ARCHITECTURE.md` and "open gaps" in `PARENTAL_CONTROL_SECURITY.md`.

## Not production ready

Milestones 9 to 11 are not built, 7 and 8 are partial, several parent screens have never been exercised, and nothing has run on a real device or
the Fire TV. Treat this as a working foundation, not a releasable feature.
