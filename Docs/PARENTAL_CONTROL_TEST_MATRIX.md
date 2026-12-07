# Parental controls: test matrix

Result key: **Pass** (seen working), **Fixed → Pass** (failed, fixed, retested), **Unit** (covered by unit tests only),
**Not run**. Device: iPhone 17 simulator (iOS), debug build, live `bannertv` Supabase project. Test profile: Jasmine set to
Kids, 7+, 1 h a day, exit-locked. Test title: Gilmore Girls (US TV-14).

## Unit tests (`bannerCore`, `:bannerCore:macosArm64Test`)

| Suite | Tests | Covers |
|---|---|---|
| `FamilyPolicyEngineTest` | 27 | Precedence, certificates, unknown metadata, profile access and exit locks, approvals by scope, feature switches |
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
