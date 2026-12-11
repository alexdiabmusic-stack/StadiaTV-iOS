# Parental controls: test matrix

Result key: **Pass** (seen working), **Fixed → Pass** (failed, fixed, retested), **Unit** (covered by unit tests only),
**Not run**. Device: iPhone 17 simulator (iOS), debug build, live `bannertv` Supabase project. Test profile: Jasmine set to
Kids, 7+, 1 h a day, exit-locked. Test title: Gilmore Girls (US TV-14).

## Unit tests (`bannerCore`, `:bannerCore:macosArm64Test`)

| Suite | Tests | Covers |
|---|---|---|
| `FamilyPolicyEngineTest` | 28 | Precedence, certificates, unknown metadata, profile access and exit locks, approvals by scope, feature switches, Calm and Bedtime stopping autoplay |
| `FamilyScreenTimeAndPinTest` | 13 | Allowance, bedtime, windows, breaks, episode limits, grace, trusted clock against clock changes, PIN hashing and lockout |
| `TitleRatingsTest` | 5 | Certificate parsing and country fallback |

## On-device cases

| # | Case | Expected | Result | Evidence |
|---|---|---|---|---|
| 1 | Create a household | Household row, device is owner | Pass | SQL: household and device rows |
| 2 | Sync after a cold restart | "Home · Owner", no error | Pass | Screen |
| 3 | Parent unlock with PIN | Server session issued | Pass | Screen "Unlocked for 10 minutes" |
| 4 | Save a profile as Kids 7+ | Policy stored with the chosen values | Pass | SQL: `profile_policies` row |
| 5 | Kids profile opens a TV-14 episode from Continue Watching | Blocked screen | Pass | Screen |
| 6 | "Ask a grown-up" | Pending request with title ref, rating and reason | Pass | SQL: `requests` row |
| 7 | Request shows in Family Center › Requests | Title, rating, reason, scope choices | Pass | Screen: "US TV-14 · Above the profile's limit" |
| 8 | Parent approves the request "Once" | Request approved, linked to a one-viewing approval for that episode | Pass | SQL: status approved, `approval_id` set, scope OneViewing, key `tv:4586:s3:e7` |
| 9 | "Grown-up: allow with PIN" on the blocked screen | Approval created and consumed, episode plays | Pass | SQL: OneViewing, uses left 0; player playing |
| 10 | PIN pad in landscape (blocked screen) | All keys and buttons visible | Fixed → Pass | Screen: two-column pad |
| 11 | Next Episode from an episode allowed once | Next episode blocked | Pass | Player stopped: "Ask a grown-up about this one." |
| 12 | Screen time counts while playing | Usage slices on the server | Pass | SQL: 5 slices, 25 s, profile 3 |
| 13 | Relaunch the app on an exit-locked kids profile, pick an adult profile | Parent PIN asked | Fixed → Pass | Screen: "A parent needs to unlock this profile switch" |
| 14 | Cancel that PIN | Stays on the kids profile | Pass | Kids Home (orange avatar) |
| 15 | After allowing once with the PIN, open Family Center | PIN asked again (session closed) | Failed before fix: opened unlocked. Fix rebuilt, see 15b | Screen |
| 15b | Same, after the one-shot fix | PIN asked | Fixed → Pass | Screen: "Unlock with parent PIN" |
| 15c | Switch to an adult profile with the PIN, then open Family Center | PIN asked again (one switch per PIN) | Fixed → Pass | Screen: "Unlock with parent PIN" |
| 16 | Recovery code shown after creating a household | Dialog with the code once | Fixed → Pass | Screen: "Save your recovery code" |
| 16b | "Forgot the PIN?" with the recovery code | New PIN set; new PIN unlocks | Pass | Screen: unlocked with the new PIN |
| 16c | "Recent changes" (audit) | Unlocks, approvals, decisions listed | Pass | Screen |
| 16d | Delete the household | Every family row for it removed | Pass | SQL: all 15 `family` tables empty |
| 17 | Warnings at 15/5/1 min, stop at the limit, grace | As configured | Unit | |
| 18 | Remote pause from another device | Playback pauses within 30 s | Not run (one device) | |
| 19 | Join a second device with a pairing code | Device joins with the code's role | Not run | |
| 20 | Wrong PIN 5 times | Lockout ladder | Unit (device side); server not run | |
| 21 | External player for a blocked title | Refused | Not run | |
| 22 | Download / deep link / live TV for a blocked title | Blocked screen | Not run | |
| 23 | Offline: rules keep applying | Last snapshot used | Not run | |
| 24 | Fire TV, Mac | — | Not built | |

### Browse filtering and the Settings gate (Kids 7+ profile)

| # | Case | Expected | Result | Evidence |
|---|---|---|---|---|
| 25 | Kids Home hero, Top 10, recommendations | Only titles the engine allows; Top 10 renumbered | Pass | Screen: Steps hero; TV-PG and younger titles only (checked against their US certificates) |
| 26 | Kids Continue Watching | A TV-MA series in progress is hidden | Failed (shown) → Fixed → Pass | Screen: only House of Mouse and Life of Pi |
| 27 | Search a TV-MA series by name | Series not listed | Pass | Screen: only PG and kids titles for "Breaking Bad" |
| 28 | Same search, Collections section | The series' collection card hidden | Failed (shown) → Fixed, see 28b | Screen: "Breaking Bad Collection" card |
| 28b | Same, after the fix; also the "Explore Collections" shelf on the Search start page | Card hidden; only collections with suitable artwork shown | Pass | Screen: no Collections section; shelf shows Christmas Classics and Nostalgia only |
| 29 | Kids profile opens Settings | "Settings are for grown-ups" page | Pass | Screen |
| 30 | "Grown-up: open with PIN" | Settings opens | Pass | Screen |
| 31 | After 30, tap Home, then open Settings again | Grown-ups page again | Failed (still open) → Fixed → Pass | Screen |
| 32 | After 30, open Family Center inside Settings | Stays open and unlocked | Pass | Screen: "Unlocked for 10 minutes" |
| 32b | From 32, tap Home, then open Settings again | Grown-ups page (shown over Family Center) | Pass | Screen |
| 33 | Parent unlocks Family Center on an adult profile, switches to the kids profile, opens Settings | Grown-ups page | Fixed → Pass | Screen; switching to the adult profile first asked for the PIN |
| 34 | Hubs, See all, collection pages, details rails, library shelves | Filtered | Hubs: Pass (see 50 to 55). Others: built, not run | |
| 35 | Live TV guide and channel lists | Filtered by guide mode | Built, not run (no IPTV playlist on the simulator) | |

All 55 unit tests passed on 2026-12-11 (`FamilyPolicyEngineTest` 29, `FamilyScreenTimeAndPinTest` 13, `FamilySportsTest` 5, `FamilyPolicySerializationTest` 3, `TitleRatingsTest` 5).

### Banner Kids, feature switches and modes (Kids 7+ profile "Ariana", build of 2026-12-07)

| # | Case | Expected | Result | Evidence |
|---|---|---|---|---|
| 36 | Kids Home | Greeting, Continue Watching, Characters, family rows; no hero trailer, Top 10 or hubs | Pass | Screen |
| 37 | Characters rail | All 17 franchise hubs | Failed (only those with an art title) → Fixed → Pass | Screen: Toy Story … Sonic |
| 38 | Kids Search start page | Family chips, no mood cards | Pass | Screen |
| 39 | Parent turns Search off in the editor | Policy saved; Search tab disappears while the app runs | Pass | SQL: version 2, `textSearch` false; screen: Home and Library only |
| 40 | Kids Home after 39 | Home still drawn | Failed (blank) → Fixed → Pass | Screen, hiding and then restoring the tab |
| 41 | Editor sections | Hubs, characters, Live TV, Calm and Bedtime, sync, podcasts shown | Pass | Screen |
| 42 | Settings after leaving it | Grown-ups page again | Pass | Screen |
| 43 | "Pause watching" in Family Center | Turns into "Resume watching" | Pass | Screen |
| 44 | Paused profile taps Play on a title page | Blocked screen ("A grown-up paused watching for now.") in portrait, before any source list | Fixed → Pass | Screen; Go back returns to the title page |
| 45 | Download button with downloads off | Hidden; repository refuses | Fixed in code, not rechecked on screen | |
| 46 | Next episode blocked inside the player | Blocked screen with "Ask a grown-up" | Fixed, not rerun | |
| 47 | Channel switch from the player's channel list to a blocked channel | Blocked screen | Fixed in code, not run (no playlist) | |
| 48 | Calm / Bedtime modes | No self-playing previews; Bedtime also no next-episode countdown | Unit | `bedtimeAndCalmModesStopAutoplay` |
| 49 | Casting, PiP, playback speed, skip intro off | Controls left out of the player | Built, not run | |

### Hubs, title rules and activity (profile "Ariana" switched to Teen, build of 2026-12-07)

| # | Case | Expected | Result | Evidence |
|---|---|---|---|---|
| 50 | Teen Home | Streaming Services row shown (hidden on Kids) | Pass | Screen |
| 51 | Disney+ set to "approved titles only", nothing approved | No titles; a note and "Nothing approved here yet"; no endless loading | Failed (placeholders never cleared, blank gap) → Fixed → Pass | Screen; SQL `approvedOnlyHubs` ["disney"] |
| 52 | Parent searches "Zootopia" in the editor's Titles section | Films and series with poster, kind and year | Pass | Screen |
| 53 | Allow Zootopia 2, block Zootopia (2016), Save | Saved; lists "Always allowed" and "Blocked" | Pass | SQL: version 8, `approved` movie:1084242, `blocked` movie:269149, both names in `titleNames` |
| 54 | Teen searches "Zootopia" | Zootopia 2 shown; the blocked PG film hidden although Teen allows PG | Pass | Screen |
| 55 | Teen opens the approved-only Disney+ hub after 53 | Hero and every row show only Zootopia 2 | Pass | Screen |
| 56 | Activity summary, 10 min over 7 days | "10 min watched", "About 1 min a day", Most watched list | Pass | Screen |
| 57 | Clear viewing history / Delete history older than 30 days | Past rows gone, rules and today's minutes kept | Built, not run | `family_clear_profile_history` applied (migration 003) |
| 58 | Engine: approved-only hub, title names never decide | Unit | Pass | `approvedOnlyHubShowsOnlyApprovedTitles`, `titleNamesNeverChangeADecision` |

### Sports rules (profile "Ariana", Teen, build of 2026-12-11)

| # | Case | Expected | Result | Evidence |
|---|---|---|---|---|
| 59 | Teen searches "NHL" before any sports rule | NHL league row and NHL news | Pass | Screen |
| 60 | Editor: hide NHL, fights and wrestling off, sports news off, Save | Saved | Pass | SQL: version 9, `blockedLeagues` ["hockey/nhl"], `combatSports` false, `sportsNews` false |
| 61 | Teen searches "NHL" after 60 | No NHL league row, no sports news | Failed (league row stayed until the query changed) → Fixed → Pass | Screen after rebuild |
| 62 | Teen searches "UFC" after 60 | No UFC league row | Pass | Screen (UFC podcasts still listed: podcasts follow the Podcasts switch) |
| 63 | Kids profile sees team sports scores with "approved channels only" Live TV | Listed | Failed (all hidden) → Fixed → Pass | Unit `gamesHaveNoCertificateButStillPassTheirRules` |
| 64 | A game on an unapproved channel, Kids | Needs approval | Pass | Unit `aGameOnAChannelStillFollowsTheChannelRules` |
| 65 | Sports tab lists, My Sports, game pages with a hidden league | Games left out | Built, not run (Sports tab needs a Live TV login) | `SportsRepository.familyFilter` |
