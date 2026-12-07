# Family Center, Banner Kids and parental controls: master plan

The plan for the Family Center specification (18 phases, 11 milestones), in the order it is being built. Status is kept in
`FAMILY_CENTER_PROGRESS.md`; this file says what each milestone means and what "done" requires.

## Repository audit (what existed before)

* Profiles come from the upstream Nuvio backend (`ProfileRepository`, up to 6 profiles, optional per-profile PIN checked by
  the backend's `verify_profile_pin`). That backend whitelists the data it stores, so parental data can't live there.
* There was no maturity, screen-time or approval concept anywhere. `MetaPreview.ageRating` exists but is display-only.
* Every in-app playback path ends at `PlayerLaunchStore.put` + `PlayerRoute`, rendered by `PlayerDestination`; external
  players go through `openExternalPlayback`. These are the chokepoints.
* Live TV channels carry name, group and playlist; no ratings.
* The Fire TV app (`bannertv-tv`) and the Mac app share none of this yet.

## Decisions

* **Backend:** the user's own `bannertv` Supabase project (chosen by the user). Tables in a private schema, all access through
  device-authenticated `SECURITY DEFINER` functions, parent sessions issued after a bcrypt PIN check. See
  `PARENTAL_CONTROL_SECURITY.md`.
* **Ratings:** TMDB certificates only (never popularity, votes, genre or year). Unknown is a first-class outcome.
* **One engine:** every surface calls `ParentalPolicyEngine`; no surface re-implements a rule.
* **Migration:** existing profiles stay unrestricted Adult profiles until a parent changes them.
* **Fail closed:** for restricted profiles, anything unexpected (lookup failure, unidentified stream) is treated as unknown,
  and unknown follows the profile's rule.

## Milestones

| # | Milestone | Done means |
|---|---|---|
| 1 | Policy engine and data model | Engine, certificates, screen time, approvals, PIN, presets in `bannerCore`, with unit tests |
| 2 | Household backend | Schema, functions, roles, sessions, lockouts, pairing, recovery, audit; checked with SQL tests on the live project |
| 3 | Universal playback enforcement | Every playback path, the next episode, external players, profile switching |
| 4 | Screen time | Counting while playing, warnings, limits, grace, remote pause, cross-device totals, trusted clock |
| 5 | Family Center (parent) | Household setup, join, unlock, profile editor, requests, devices, security, watching now |
| 6 | Ask a parent | Child request from the blocked screen; parent decides with an exact scope |
| 7 | Browse filtering | Home rows, search, hubs, collections, details and the guide hide what a profile can't watch |
| 8 | Banner Kids | Kids home, kids navigation with a grown-ups gate, character hubs, curated rows |
| 9 | Modes | Family Mode, Bedtime, Sensory-friendly, Educational, Guest kids, parent playlists |
| 10 | Activity and privacy | Reports, data export, deletion, retention |
| 11 | Platforms and release | Fire TV and Mac parity, platform validation, final report |

## Out of scope for this pass

Per-episode certificates (not available from TMDB), verified content advisories (no reliable free source), and purchase
controls (the app sells nothing).
