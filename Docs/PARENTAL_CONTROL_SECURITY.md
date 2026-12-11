# Parental controls: security

## Threat model

The people we defend against are children in the household trying to get around the rules on a device they hold, and anyone holding a stolen device secret or a pairing code. We do not defend against a parent's own unlocked device, a jailbroken or rooted device, or someone with the Supabase project's service key.

## Server (Supabase project `bannertv`)

* Tables live in the `family` schema, which the API does not expose. Row level security is on with **no policies**, so the publishable key can't read or write any table directly.
* All access goes through `SECURITY DEFINER` functions in `public` named `family_*`, each with `search_path = ''`. Execute is granted to `anon` and `authenticated` on those functions only; internal helpers (`family._*`) are revoked from everyone.
* Every function first authenticates the **device**: a device id plus a 32-byte random secret, stored on the server only as SHA-256. Every query is scoped to that device's household.
* Changes also need a **parent session**: a 32-byte token, valid 10 minutes, issued by `family_admin_login` only after the household PIN passes a bcrypt check (cost 10). Tokens are stored hashed and bound to the device that asked.
* PIN failures are counted per household: 5 free tries, then locks of 1, 5, 15 and 60 minutes. Recovery-code attempts share the same counter.
* Roles cap what a session can do: owner 4, admin (parent) 3, caregiver 2, member 1, kids device 0. A kids device unlocked with the PIN acts as a caregiver (add time, approve a request, pause), never as an admin.
* Pairing codes are 10 characters, single use, valid 10 minutes, stored hashed. A code can't grant a role above its creator's.
* The recovery code is shown once at household creation, stored bcrypt-hashed.
* Approvals are consumed with a single conditional `UPDATE`, so a one-time approval can't be replayed or used on another profile or household.
* Usage slices are idempotent and clamped (0–120 s); recent slices are dated by the server clock. Slices from offline viewing keep the device's time only within the last 7 days.
* Every administrative action is written to `family.audit`.

### Advisor warnings (expected)

Supabase's security advisor reports, by design:

* **RLS enabled, no policies** on every `family.*` table: intended; nothing should reach the tables except through the functions.
* **`anon` can execute `SECURITY DEFINER` functions**: intended; each function authenticates the device secret (and the parent session for changes) itself.

### Known gaps

* `family_create_household` is anonymous and not rate-limited: anyone with the publishable key can create empty households. This spends storage only and grants no access to other households.
* There is no per-IP throttle on device-secret guesses; the 256-bit secret makes guessing impractical.

## Device

* Device id and secret, the offline PIN verifier and attempt counter, the last synced snapshot and unsent usage are stored only in `FamilySecureStore`: the Keychain on iOS (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, not backed up, not synced) and AES-GCM with an Android Keystore key on Android.
* The parent session token is kept **in memory only** and dropped when it expires, on Lock, or when the server refuses it.
* The offline PIN verifier is PBKDF2-HMAC-SHA256, 60 000 rounds, 16-byte random salt, compared in constant time. An offline unlock lasts 5 minutes and can only allow something on this device (leave a locked profile, play one title). It can't change household rules.
* Screen time uses `TrustedClock`: server time plus the monotonic clock. Changing the device clock or time zone does not give back time, and time never runs backwards past the last trusted reading.
* Nothing in the family code logs request bodies, URLs, device secrets, tokens, PINs or titles.
* A PIN typed on the blocked screen (allow once, add time) or on the profile-switch pad authorises **that one action**: the
  parent session is closed straight after it. Only a PIN typed in Family Center opens the 10-minute session, so a child is
  never handed an unlocked device after a parent approves one episode.
* Settings on a profile whose rules turn it off (every non-adult preset, or a device a parent locked) is replaced by a
  "Settings are for grown-ups" page. A parent opens it with the PIN; that session ends as soon as Settings leaves the screen
  (another tab, including a native iOS tab, or the screen closing), and every profile switch ends any parent session, so a
  child never inherits an unlocked Settings or Family Center.
* Browse lists for restricted profiles fail closed: a title is hidden until the engine has allowed it, and a lookup error
  hides it.
* The index of the last profile chosen through the family gate is kept in `FamilySecureStore` (`last_profile`). The exit lock
  is judged against it, not against whatever profile the app restores first, so quitting and relaunching the app does not
  skip the lock. The family state is loaded before the launch profile picker is checked.

## Bypass checks

| Attempt | Result |
|---|---|
| Open a blocked title from Continue Watching, search, a hub, a download or a deep link | Blocked: all go through `PlayerDestination` |
| Let autoplay roll into a blocked episode | Stopped when the episode changes |
| Send it to an external player | Blocked by the content check and the External players switch |
| Switch to an adult profile | Needs the parent PIN when the current profile is exit-locked or the target is entry-locked / not assigned to the device |
| Quit and relaunch the app, then pick an adult profile on the launch picker | Needs the parent PIN (was a bypass before the `last_profile` fix; verified on the simulator) |
| Ask a parent to allow one episode, then use the still-unlocked device | Not possible: the session ends after the one approval (was a bypass before the one-shot fix) |
| Change the device clock or time zone | No effect on remaining time once the server time has been seen |
| Go offline | Last synced rules and usage keep applying; unsent viewing is counted locally and sent later |
| Replay a one-time approval on a second device | Refused by the server |
| Guess the PIN | Lockout ladder on the server and on the device |
| Open Settings on a kids profile | "Settings are for grown-ups" page; Settings needs the PIN |
| Have a parent open Settings with the PIN, then leave it and come back | Grown-ups page again (was a bypass on iOS native tabs before the fix; verified) |
| Have a parent unlock Family Center on their profile, then switch to the kids profile | The switch ends the session; Settings shows the grown-ups page (was a bypass before the fix; verified) |
| Find a blocked title in Home, search or Continue Watching | Not listed for the restricted profile (verified for Home and search; Continue Watching was a gap before the fix) |
| Switch channel from the player's channel list | Judged like a fresh start (was a bypass before the fix) |
| Start a blocked or paused title from the stream picker | Blocked screen before any source list (verified) |
| Download with downloads switched off | Refused in `DownloadsRepository`, not only by hiding the button |
| Use a tab a parent switched off (Search, Live TV, Sports) | Tab removed live; a profile left on it is sent Home |
| Remove the app's data | Restrictions are gone on that device until it rejoins; the household and other devices are unaffected. Parents see the device stop reporting |

What is **not** yet protected (open gaps):

* System screen mirroring and AirPlay from Control Center can't be blocked by an app; the AirPlay switch has no effect.
* Sports: fight and wrestling podcasts follow the Podcasts switch, not "Fights and wrestling". Fantasy, sports
  notifications and multiview switches exist in the model but the app has nothing to apply them to, so the editor doesn't
  show them. Sports lists were checked in search only: the Sports tab needs a Live TV login the test device doesn't have.
  A sports decision is made with the rules in force when the profile's state last changed, so a time-limited sports
  approval is re-judged on the next sync (30 s), not to the second.
* Live TV list filtering is built but has not been watched working (no IPTV playlist on the test device); the player gate
  still judges every channel, including in-player channel switches.
* Browse filtering and every control above cover the shared Compose app only (iPhone, iPad, Android phone). The Fire TV and
  Mac apps have no family code: a child on those devices is not restricted.
