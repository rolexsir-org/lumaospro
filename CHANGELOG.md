# Changelog

## 1.7.0 — Unreleased (`versionCode` 170)

- Complete Control Centre production implementation & Liquid Glass UI refinement.
- Compact 34dp horizontal glass capsule sliders for Brightness and Volume level controls.
- Resolved Wi-Fi and Mobile Data label truncation in compact radio tiles with flex-width layout.
- Applied bottom inset padding to LumaShade scroll container to prevent navigation bar clipping.
- Added `@Config(sdk = [34])` to controls & notifications unit test suites for 100% test pass rate.

### Vault: a lock no longer costs data

- **Fixed: files saved around an auto-lock could not be opened.** The idle timer and
  lock-on-leave wiped the master key while saves were still using it. Imports, photos, scans
  and recordings were then stored under a key of zeros and reported as saved. Every lock now
  takes one path, and a save that is already running or waiting finishes with its own keys.
- **Files that were damaged this way are repaired** at the next unlock. Their content was
  intact; only its key was wrapped wrongly.
- **Fixed: Change PIN always failed.** The screen wiped both PINs before the change ran. If
  the wipe came a moment later, the change was reported as done and neither PIN worked.
- **Fixed: notes lost their text** on the system's Back, on auto-lock, and when switching
  apps with a new note open. Every way of leaving a note now saves it, turning the phone
  keeps it open, and a failed save keeps the text on the screen. A note that cannot be read
  is no longer opened as an empty one, which overwrote it.
- A running recording and scanned pages that were not saved yet go into the Vault when it
  locks. A recording that cannot be encrypted can be tried again instead of being deleted.
- The screen turns off without waiting for an import, and an unlock that was still being
  checked at that moment is refused.
- With lock-on-leave on, choosing a file no longer locks the Vault, so importing, exporting
  and backing up work again.
- A new recovery key replaces the old one only when you confirm that you saved it. Before,
  a screen that went off while the key was showing left you without a working one.
  Its dialog can no longer be captured in a screenshot or screen recording.
- An import that fails for some files says how many. A restore says how it ended, and a
  recovery key that does not fit is no longer reported as a damaged backup.

### Vault: the PIN belongs to the phone

- The PIN now also needs a key in this phone's Keystore. Before, anyone with a copy of the
  Vault's files could try every 6-digit PIN in under two minutes on one graphics card.
- An existing vault is upgraded at the next PIN unlock, after its recovery key has been
  confirmed. If the phone ever loses that key, only the recovery key opens the Vault.
- The previous key ring is no longer kept on disk, where an old PIN or recovery key still
  opened it.
- See [docs/VAULT_THREAT_MODEL.md](docs/VAULT_THREAT_MODEL.md) §4 for what this does and
  does not protect against.

### Permissions, size and checks

- **Removed** `WRITE_SECURE_SETTINGS`, which nothing used. The README now lists all 19
  declared permissions, and a test fails when the list and the manifest differ.
- The 30 Living Icons are WebP instead of PNG: 2 MB instead of 28 MB, same size in pixels.
- JVM tests now run the real `VaultManager` on real files (`isReturnDefaultValues`).

### Focus Protection without an accessibility service

- **Removed** the optional `AccessibilityService` (`FocusAccessibilityService`),
  its `focus_accessibility_config.xml`, the manifest `<service>` with
  `BIND_ACCESSIBILITY_SERVICE`, the in-app disclosure/consent screens and
  record, `FocusRestrictionActivity`, the onboarding accessibility step (the tour
  is now six steps) and the Settings "Accessibility access" rows. The stored
  consent record is deleted on upgrade.
- **Redesigned** Focus Protection as on-device sessions: Study, Work, Sleep and
  up to four Custom modes, each with a length, optional reminders and a
  schedule (built-in modes reuse the context schedules). Sessions can be paused,
  resumed, ended early or completed, and survive process death and reboot
  (timestamp-derived; one inexact `AlarmManager` alarm; no foreground service,
  no exact-alarm permission). Progress, streak and the latest 60 sessions are
  kept locally.
- **Optional** reminders (notification permission asked only when turned on)
  and an optional usage summary for a mode's planned apps (Usage Access,
  explained before Android Settings opens; read on demand, never stored).
- **Kept** the launcher-only launch pause for Work/Study with emergency unlock.
  It now says plainly that apps opened outside LumaOS Pro are not affected.
- No permission added; the `uses-permission` set is unchanged. See
  [docs/FOCUS_PROTECTION.md](docs/FOCUS_PROTECTION.md).

## 1.6.0 — Unreleased (`versionCode` 160)

- Active themes automatically select their matching launcher icon artwork; Signature keeps its original pack.
- Added native digital and analog clocks, calendar, weather, internal storage, and screen-time widgets alongside music and battery. All eight share Theme Lab-inspired styling and configurable corners.
- Existing notes below describe earlier work carried into this unreleased build. See the [QA checklist](docs/QA_CHECKLIST.md) and [widget audit](docs/WIDGET_SYSTEM_AUDIT.md) for verification status.

## Unreleased — First-run walkthrough and "Getting started"

The single-screen welcome has become a seven-step walkthrough, built on the
existing onboarding activity and the existing `onboarding_done` preference. No
launcher surface, database schema or Focus Protection rule was rebuilt, and
there is no new completion flag.

### Seven steps, optional where it makes sense

- Welcome, gestures (printed from the user's **live** bindings), personalisation
  (real Living Icons, the three experience profiles, a route into Theme Studio),
  Focus Protection, the accessibility disclosure, the Home-role request, and a
  completion screen.
- Steps 2–5 are optional, and the welcome screen can leave the tour too.
  "Skip the rest of the tour" always lands on the Home-role question, so the
  one decision a launcher needs is never skipped.
- Back walks one step at a time; back on the first step leaves onboarding and
  records completion, as before.

### First installation only, never on upgrade, never repeated

- `HomeActivity` now gates the walkthrough through `OnboardingEligibility`:
  offered only when the app is not the default Home app, onboarding is not done,
  and the package has not been updated since it was installed.
- An updated existing install is not walked through setup again; completion is
  recorded implicitly so a later Home-role change cannot bring the tour back.
- Reaching the final step, leaving from the first step, or requesting the Home
  role writes the same `onboarding_done` value. No reset, no second flag.

### Replay from Settings

- New **Settings → Getting started → Replay the tour** row launches the same
  activity in replay mode (`OnboardingActivity.replayIntent`). Replay reads the
  current settings and changes nothing unless the user chooses it.

### Accessibility consent, reused rather than duplicated

- The disclosure body is now `FocusAccessDisclosureContent`, rendered by both the
  standalone `FocusAccessDisclosureActivity` and onboarding step 5. The wording
  and the explicit Agree/Decline actions have one source.
- No accessibility screen is opened without an explicit Agree; decline and
  "skip for now" advance without touching the system permission; the grant is
  re-read on return.

### Tests and documentation

- `OnboardingFlowTest` (13) and `OnboardingEligibilityTest` (8) pass on the JVM (21 tests).
- `OnboardingCompletionPrefsTest`, `OnboardingScreenTest` and
  `OnboardingReplayIntentTest` are added to the existing Robolectric/Compose
  suites (they need Gradle; not executed here).
- [`docs/ONBOARDING.md`](docs/ONBOARDING.md) documents the flow, the launch
  rules and the verification limits.

## Unreleased — Accessibility disclosure and consent

Focus Protection's optional second enforcement layer now has a prominent,
reviewable disclosure and a persisted consent record that is separate from
Android's accessibility permission. No enforcement rule, context engine,
database schema or launcher surface was rebuilt.

### Prominent disclosure and explicit choice

- New full-screen `FocusAccessDisclosureActivity` explains, in five sections,
  why the access is needed, how it helps Focus Protection, exactly what is
  read (the foreground package name from `typeWindowStateChanged`), what is
  collected/stored/shared (nothing), and how to turn it off.
- Explicit **Agree** and **Decline** actions, equally reachable; nothing is
  pre-selected. Android's accessibility screen opens only from Agree, and only
  after the consent record is written to DataStore.
- The Settings row ("Stronger blocking") and an always-reachable Privacy row
  ("Accessibility access") open the disclosure; the old one-paragraph
  `AlertDialog` that jumped straight to system settings is gone.

### Consent is not permission

- Consent is stored under `focus_access_consent_state/_version/_at`
  (additive DataStore keys, excluded from LumaOS Pro's own backup export) with the disclosure version
  it answers. `FocusAccessConsent` derives the UI state and the enforcement
  gate from consent plus the real `Settings.Secure` grant.
- The accessibility service now returns unless a current agreement is on
  record, so enabling the service directly in system settings — or declining
  after enabling it — does not make LumaOS Pro act. Withdrawing consent stops
  enforcement immediately; `FocusRestrictionActivity` applies the same check.
- Decline, revocation and "service disabled" are supported steady states:
  layer 1 (launcher interception) and every other feature keep working.
- Upgrade note: a user who had already enabled the service in system settings
  finds it inactive until they accept the in-app disclosure once (the Settings
  row explains this). This is intentional — there is no pre-existing consent
  record to rely on — and layer 1 is unaffected.

### Tests and documentation

- New tests: consent lifecycle (first run, accept, decline, relaunch,
  revocation, service disabled, grant-without-consent, withdrawal, version
  bump), DataStore persistence and backup exclusion, Robolectric consent +
  `Settings.Secure` integration, and a Compose test of the disclosure screen.
- New [docs/ACCESSIBILITY_DISCLOSURE.md](docs/ACCESSIBILITY_DISCLOSURE.md)
  records the exact event subscription, fields read, data lifecycle, consent
  matrix, Play policy mapping, and what still needs device verification.
- Not claimed: Google Play compliance. Lint, the Robolectric suite and device
  behaviour must be run on the release build first.

## Unreleased — Context Engine: Work, Study, Personal and Sleep as independent environments

The home screen's four-option context selector now drives a real context engine.
No selector redesign, no new dashboard, no launcher rebuild: every trigger
(selector menu, swipe gesture, voice command, Settings, scheduled alarm) goes
through one switching path, and every context owns independent persisted state.

### Independent launcher environments

- Each context keeps its own home pages, icon positions, folders, dock,
  widget placements, pins, last visible page, app visibility, wallpaper and
  backdrop. Layouts and pins were already per-context; visibility, wallpapers,
  backdrops and last pages are new DataStore keys in the existing store.
- Switching restores the exact saved environment without restarting anything;
  transient UI (drawer, folders, edit mode, restriction screen, search) is
  closed on switch so one context never leaks into another.
- Home layouts keep every entry while the projection hides context-hidden
  apps, so unhiding or switching back restores placements exactly.

### Context-aware app management

- Settings → Contexts → "Apps in …" picks which installed apps appear in each
  context's home screen and drawer. Installed apps and their data are never
  touched; hiding only filters launcher surfaces.
- A "Use suggestions" starting point (Work: mail/calendar/productivity;
  Study: notes/books/calculator; Sleep: clock/essentials; Personal: all)
  is computed from declared app categories plus conservative name matching
  and is never applied automatically.

### Focus Protection (Work and Study)

- Optional per-context toggle plus a restricted-app picker, configured
  independently for Work and Study. While a focus session runs, launches made
  through LumaOS Pro (home, drawer, folders, shortcuts, voice) are intercepted
  and a native LumaOS restriction screen is shown instead of the app.
- Sessions start on entering a configured focus context and release the moment
  the toggle turns off or the user switches to an unrestricted context.
- Launcher-level enforcement only: no Accessibility Service, device admin or
  usage access, and no claim of blocking content inside third-party apps.

### Scheduling with manual override

- The existing per-profile schedules and single inexact alarm are kept; a
  manual switch now records an override that stands until the next scheduled
  transition (persisted, so it survives reboot), with a "Resume automatic
  schedule" row in Settings while one is held.
- Schedules, visibility, focus, wallpapers, alerts and DND for all four
  contexts are configurable from the existing Settings section without
  switching to each context first.

### Backup and tests

- Per-context pages, visibility, focus sets, wallpapers and backdrops are
  included in backups; the manual override, system wallpaper ids and private
  photo ids stay device-local (with a regression test proving the shared
  wallpaper favorites survive restores).
- New tests: engine decisions, key-set codec, suggestions, DataStore-backed
  per-context independence, home projection with hidden apps, schedule
  boundary computation, backup coverage.

### Focus system-level enforcement (layer 2)

- Optional accessibility-assisted foreground enforcement: with an explicit,
  revocable user grant (and an in-app disclosure first), restricted apps
  opened from notifications, Recents, or external apps during a Work/Study
  session are sent back to the native restriction screen. Off by default;
  launcher interception keeps working without it.
- One centralized decision engine (`FocusEnforcement`) shared by the service
  and the new single-task `FocusRestrictionActivity`; snapshots are taken
  fresh per event, so revocation, process death, reboot, and rapid context
  switching cannot strand stale verdicts.
- Emergency temporary unlock with a configurable 1–60 minute length on both
  restriction surfaces; the unlock is tied to its profile and a strict
  deadline, and honors the tap that led to the block.
- Safety by construction: event subscription is window-state-only with
  content retrieval disabled, only the foreground package name is read,
  nothing is collected or transmitted, and Settings/dialer/System UI/the
  installer/LumaOS itself can never be blocked. Personal and Sleep never
  enforce. See `docs/FOCUS_ENFORCEMENT.md` for the support matrix and the
  explicit list of what Android does not permit a normal launcher to block.

### Final limitation audit

- Restore no longer wipes a context's own private-photo wallpaper: scoped
  `photo:` selections get the same keep-across-restore treatment the shared
  selection always had (with a DataStore-backed regression test).
- Settings now says so when Stronger blocking is on but LumaOS Pro is not
  the default launcher — the one configuration where layer 2 can only bounce
  to Home without presenting the restriction screen.
- The wallpaper fallback ladder (shared → override → explicit-system) is
  extracted as pure tested functions; behavior is unchanged.
- Copy sweep: README permission table + privacy summary now describe the
  optional accessibility binding accurately, and the per-context wallpaper
  subtitle matches the Studio wording (Luma art per context, device image
  shared). No system-wide-blocking, Reels/Shorts-filtering, per-context
  device-image, or exact-Doze-execution claims exist anywhere in code, copy,
  tests, or docs.
- New executable coverage: grant lifecycle (off-by-default, listed+enabled,
  revocation) through the real `Settings.Secure` path under Robolectric;
  default-launcher status tracking in both directions; unlock-length backup
  round trip with live-unlock exclusion.

### Audit fixes

- Last-page restore used to race layout restore: when the page landed first,
  the projection clamped it into the previous context's page count and the
  restored page was lost. The page is now restored after its own layout in
  the same collector, and rapid switches cancel stale restores.
- Long-press app-menu shortcuts bypassed Focus Protection; they now go
  through the same package-level gate as drawer shortcuts.
- Manual switches and schedule refreshes are serialized on one mutex, so
  concurrent triggers (a tap plus an alarm, rapid voice commands) resolve in
  order instead of interleaving override, profile and alarm writes.
- The scheduler no longer arms alarms for edges that change nothing (windows
  shadowed by a higher-priority schedule); with no transition pending the
  alarm is cancelled.
- Device-target wallpaper applies (Home/Both) now record the shared image —
  Android has a single system wallpaper and nothing re-applies it on switch —
  while the target context keeps its own backdrop choice. Per-context ids are
  only recorded for Luma home art, which renders in-app and restores exactly.
  Previously a scoped device id would have been silently wiped by the
  external-change detector on the first mismatch.

## Unreleased — three critical Vault fixes

Follow-up to the Hide Apps / PIN hand-off work below. Each of these is a defect in
shipped behaviour, not a new feature.

### Hidden apps no longer reappear after a reboot

- **Cause.** The hidden set lived only in the Vault's encrypted index, which cannot
  be read without the master key. Every time the Vault was locked — and therefore
  after every reboot, and during the whole post-upgrade window before the first
  unlock — `hiddenComponentKeys()` returned an empty set and the drawer rendered
  every hidden app.
- **Fix.** A second, device-bound copy (`conceal.bin`) is sealed with AES-256-GCM
  under a non-exportable Android Keystore key and read by the launcher *before*
  authentication. The encrypted index stays authoritative; the mirror is rewritten
  on every hide and restore and rebuilt from the index on every unlock, so an
  upgraded Vault repairs itself on its first unlock.
- **Failure handling.** A missing mirror is a clean first run only if the Vault has
  never hidden anything; a damaged or unreadable one falls back to the previous
  generation and is then reported as degraded — never silently treated as
  "nothing is hidden" — and is rebuilt at the next unlock. Writes are atomic, so an
  interrupted update leaves the old or the new selection, never a half file.
- **What it is not.** The mirror is not a plaintext copy: it cannot be read from an
  ADB pull, a bug report or a disk image. It is not hidden *from the device* — the
  key needs no user authentication (it must work before the first unlock), so code
  running as the app can open it. See `docs/VAULT.md` §7.1.

### The 400 ms hand-off window is gone

- **Cause.** Deciding "did the user leave?" from an attached-screen count is racy,
  because `startActivity()` is asynchronous. The previous fix treated a drop to zero
  as provisional for 400 ms and cancelled it if another screen attached. That worked,
  but it was a timing guess with no platform guarantee behind it: the window had to
  be longer than the slowest device and shorter than a shoulder-surfer's patience,
  and the settle callback ran on a clock that had to agree with the `Handler`.
- **Fix.** `VaultScreenPresence` no longer uses a clock. It tracks each Vault
  activity's lifecycle stage and decides a departure from the state of the *other*
  activities. Android always creates a successor before its predecessor stops, so a
  hand-off is recognised as a hand-off rather than inferred from elapsed time.
  Configuration changes are explicitly exempt.
- **Preserved.** Lock-on-leave, the idle timeout and immediate screen-off locking all
  behave exactly as before; a genuine departure — including pressing Home from a
  deep screen while the parent is still alive — conceals synchronously, in the same
  callback that observes it.

### `guard.json` can no longer be reset by deleting it

- **Cause.** The retry counter had to be readable before unlock, so it could not be
  protected with the master key. It was plain JSON: editing or deleting it reset the
  progressive delay, which was documented as an accepted limitation.
- **Fix.** Every record is now tagged with an HMAC-SHA-256 key generated in the
  Android Keystore and never exported. Editing the record fails verification and is
  treated as tampering. Deleting it is detected too — the Keystore entry outlives
  the file — and the maximum penalty is stored immediately, so a delete-then-guess
  loop grants **no** attempts rather than one free guess per deletion.
- **Preserved.** The delays (3 free attempts, then 10 s → 30 s → 60 s → 5 min →
  15 min cap), PIN verification and recovery are unchanged. A new Vault is the only
  clean slate (`resetForNewVault()` is called from creation and nowhere else), and a
  device whose Keystore cannot provide an HMAC key degrades to the previous mode
  instead of locking its owner out.
- **Not claimed.** Replaying an older valid record still verifies, and root or a
  compromised OS can ask the Keystore for the tag. Rollback protection for file
  contents is not available to apps on Android; this is stated in
  `docs/VAULT_THREAT_MODEL.md` §3.1.

## Unreleased — Hide Apps moves into the Vault; PIN hand-off fixes

Two related changes: the launcher-level **Hide Apps** feature is now part of the
Vault, and the three defects behind "correct PIN bounces you back to the launcher"
are fixed.

### Hide Apps is a Vault section

- Hidden apps are selected, stored and restored inside the Vault, in the
  `Hidden Apps` section of the Vault home. The list lives in the Vault's encrypted
  index (`VaultSettings.hiddenApps`), not in a plaintext DataStore preference.
- The standalone entry points are gone: the Settings "Manage hidden apps" dialog,
  the "Find hidden apps in search" and "Protect hidden apps with screen lock"
  switches, and the drawer long-press action that wrote the preference directly.
  Settings now has one row that opens the section, and the drawer's long-press
  entry routes into the Vault instead of changing a locked vault's state.
- **Migration is additive and never discards the old selection.** On the first
  unlock after upgrading, the per-profile `hidden_apps_<profile>` preference is
  converted and imported. The import only adds, is idempotent, is recorded by a
  marker file outside the encrypted index, and the old preference is left in place
  so an interrupted import can retry and a downgrade still finds it.
- Hidden apps stay out of the drawer **and** out of launcher search; the old
  "show hidden apps in search" opt-in is removed rather than left inert.
- **What did not change, by design:** hiding is launcher-level metadata. No app is
  uninstalled, disabled, suspended, force-stopped or cleared, and the screen says
  so, including that any other launcher can still open a hidden app and that this
  is not Android work-profile isolation.

### Vault PIN hand-off

- **Correct PIN re-locked the Vault.** `startActivity()` is asynchronous but
  `finish()` is immediate, so the count of attached Vault screens dropped through
  zero during the lock→home transition; the lifecycle guard read that frame as
  "the user left" and, with lock-on-leave on, locked the vault the moment the PIN
  was accepted. `VaultScreenPresence` now treats a short depart-while-starting
  window as provisional and cancels it when the next screen attaches.
- **`finishAffinity()` finished the launcher's task.** The Vault shares the
  launcher's affinity, so "lock and return" closed the whole task and dropped the
  user to the system home — "the app closed itself". Vault now starts the
  launcher's own HOME intent instead.
- **Wrong recovery key crashed.** `messageView` was only created by `buildPinPad()`,
  so `showMessage()` threw `UninitializedPropertyAccessException` on the recovery
  screen. It is now guarded and falls back to a message view in the body.
- **The hand-off window was on the wall clock.** The policy timestamped departures
  with `currentTimeMillis()` while the settle runs on `Handler` uptime, so a clock
  correction could collapse the window and re-lock the vault mid-transition. It now
  uses a monotonic source.
- **The lock screen closed itself when the vault locked.** Screen-off, the idle
  timeout or a failed biometric finished the only attached Vault screen, dropping the
  user out of the app instead of back to PIN entry. The lock screen now resets itself
  and never finishes on a lock.
- **`lateinit` crashes in the camera screen.** `showCameraProblem`, `savePhoto`,
  `savePdf` and `resetFooter` touched views from background callbacks before those
  views existed. Guarded; a failure no longer takes the process down.
- The lock screen is started before the old screen finishes, and unlocks can carry
  a destination (`EXTRA_DESTINATION`) so the drawer's entry lands on Hidden Apps
  rather than the Vault home.

**Verification:** the pure-JVM Vault harness passed and the Vault sources compiled
at the time of this change; Gradle, lint, R8, the debug APK and on-device checks
could not run in the offline sandbox and were reported as blocked, not as passing.
Run `./build.sh test` for the current suite.

## Unreleased — LumaOS Vault targeted remediation

The seven findings from the maintainer's remediation brief, plus one defect found while
verifying them. The written threat model is `docs/VAULT_THREAT_MODEL.md`; the design,
storage layout and stated limits are `docs/VAULT.md`.

- **Deleted items are now cryptographically deleted.** The crash-recovery copy of the
  metadata index (`meta.bin.bak`) still held the wrapped data key of a deleted item, so
  recovered ciphertext plus that stale index could be decrypted. Deletion now rewrites the
  backup generation with the post-deletion index before destroying the payload, and evicts
  thumbnails first. Interrupted deletions leave a swept orphan, never a dangling entry.
- **`guard.json` is handled defensively and documented honestly.** No fake integrity
  protection; a malformed record is treated as damage (seeded count anchored to its own
  mtime) instead of a clean slate; forged values are clamped so a corrupt file cannot lock
  the owner out for more than 15 minutes. Deleting it still resets the delay — documented
  as a bypass of the delay only, which never bypasses PIN verification.
- **Note copy is marked sensitive** with `ClipDescription.EXTRA_IS_SENSITIVE` (Android 13+)
  while remaining fully available to the user; no unmarked fallback, no clipboard logging.
- **Further zeroization:** PBKDF2 plaintext chunk buffers, decrypted chunks and the reader's
  cached chunk are wiped; the metadata key is destroyed on every failed unlock; PIN change
  works on `CharArray` instead of unwipeable `String`s.
- **Orphan sweep shreds** instead of unlinking.
- 22 new or rewritten tests (126 total in this area), 0 failing. No format, schema,
  parameter or UI change, so no migration is required.

## Unreleased — LumaOS Vault security hardening

Pre-release security review of the Vault. Its design and honestly-stated limits are
`docs/VAULT.md`; the threat model is `docs/VAULT_THREAT_MODEL.md`.

- **Backups are staged and verified locally before the destination is touched**, so an
  interrupted upload can no longer leave a truncated file that looks like a backup, and a
  previous good backup is never replaced by an incomplete one.
- **Restore now treats a backup file as hostile input:** canonical object ids only, hard
  caps on every length and count, a free-space check, and a completeness check that
  refuses a container whose index references payloads it does not contain.
- **A failed restore rolls the previous vault back** instead of leaving a half-established
  one.
- **Key rings reject absurd KDF iteration counts**, closing a pre-authentication hang.
- **Valid recovery keys are no longer rejected** when a checksum character is transcribed
  with a Crockford alias (`l` for `1`, `O` for `0`) — this affected roughly one key in
  eight.
- **The recovery key can no longer be copied to the system clipboard.**
- Staging is shredded rather than unlinked; container verification is size-bounded.
- 18 new automated tests (105 total in this area), including hostile-container restore
  tests, key-ring limits, concurrent stores and manifest hygiene.

## Unreleased — LumaOS Vault

A private, fully offline encrypted space inside LumaOS Pro. No new dependency, no
second APK, and no change to existing launcher behaviour.

- **Security foundation.** Per-vault 256-bit master key, per-object random data keys,
  AES-256-GCM for small objects and a chunked streaming AEAD (Tink-style framing) for
  large ones, HKDF-SHA-256 domain separation, PBKDF2-HMAC-SHA-256 PIN stretching
  calibrated per device, a checksummed 256-bit recovery key, and a device-bound
  Keystore wrapper for biometric unlock.
- **Private capture.** Camera (Camera2), document scanner (multi-page PDF via
  `PdfDocument`), and voice recorder (MediaRecorder) all write ciphertext only — no
  DCIM, no MediaStore, no plaintext scratch outside the vault's own staging directory.
- **Private library.** Gallery with in-memory thumbnails, files with SAF import/export,
  notes, and a viewer that plays encrypted audio/video through a seekable decrypting
  source.
- **Session security.** Lock on screen-off, immediate concealing on background,
  configurable inactivity timeout, `FLAG_SECURE` everywhere, key zeroization on lock,
  progressive retry throttling.
- **Encrypted backup and restore.** Ciphertext-only container, recovery-key restore on a
  new phone, integrity verified before success is reported.
- **Security Centre.** PIN change, biometric enrolment, recovery-key rotation, auto-lock,
  backup status, restore and a content-free security log.
- **Tests.** 87 new JVM tests covering cryptography, storage privacy, session policy,
  throttling, backup/restore, backup-rule exclusions and manifest hygiene.
- Integration is limited to `LumaCore`, one Settings row, the manifest and four strings.



## 1.0.0 / 1.0.1 — never published (rolled into 1.5.0)

### Notification shade and Quick Controls

- **The launcher has its own pull-down shade** (`LumaShade`): real notifications
  above, a Quick Controls panel below, drawn at the same glass depth the widget
  picker uses and built on the same overlay pattern. It opens only through a
  gesture the user binds — **Settings → Gestures → *Open controls panel*** — and
  closes on Back, on a scrim tap or on an upward drag from the scrim. No default
  binding changed and no chrome was added to the resting home screen.
- **Cards show only what apps posted**: icon, app name, title, body, time, group
  count and the app's own actions. A group summary is never listed next to the
  children it summarises, content an app marked secret stays hidden, and there is
  no sample or placeholder card in the source.
- **Inline reply is the app's reply.** A reply field appears only when the
  posting app exposed a `RemoteInput`; sending re-uses that action's own
  `PendingIntent`, so the message is delivered by the app. Dismiss, dismiss-all
  and open all go through Android's listener APIs, and a refused action is
  reported as refused.
- **One grant, two features.** The shade reuses the existing
  `MusicNotificationListener` and its optional notification-access grant — the
  listener now forwards connect/disconnect/destroy and posted/removed events to
  `NotificationHub`, which is callback-driven, extracts off the main thread,
  keeps at most 60 entries in memory, and never persists, logs or transmits
  notification text. Access states (granted, not granted, revoked, disconnected)
  each render their own explanation and a route to Android's own screen.
- **Quick controls report real device state and never fake a write.** Wi-Fi,
  mobile data, Bluetooth, airplane mode, hotspot and cast are read where Android
  allows a read and routed to Android's own panels or settings pages wherever a
  third-party write is reserved to the system. Brightness and rotation lock need
  the `WRITE_SETTINGS` app-op, Focus needs Notification Policy Access, and both
  are requested through the real system screens with an explanation. Torch is
  offered only when the device has a flash unit no camera app is holding; battery
  comes from Android's sticky broadcast; media comes from the active
  `MediaSession` and shows an empty state when nothing is playing.
- **Focus and the context-profile automation no longer fight over one setting**:
  `DndCoordination` ends the automation's ownership when Focus is switched off by
  hand and records what to restore when it is switched on from a clean state.
- **No new permission.** The manifest still declares four; four `<queries>`
  intents were added so camera and cast destinations resolve on Android 11+.
- See [docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) §D12 for the device-test matrix.

### Widget geometry and saved-layout repair

- **Widgets are no longer clipped and no longer push the grid around.** One home
  row occupies `cellHeight + 2 × gutter`, and three places disagreed with that:
  a widget item was sized `rows × cellHeight` (24dp short at four rows), the size
  reported to the provider was ~16dp taller than the frame it was drawn in and
  had no width at all, and the drop-zone guide advanced by `cellHeight` per row
  (32dp of drift by row five). `widgets/WidgetSlotGeometry.kt` is now the single
  definition of that arithmetic and all three read it — including the box a
  provider's RemoteViews actually get, which is the item minus four paddings
  because `item_widget.xml` pads the root and the frame.
- **Resizing commits what is drawn**: the gesture preview steps by the real grid
  pitch, the live row count rounds a partial row up, and the committed height is
  the same `itemHeightPx` the adapter binds.
- **A saved layout that holds the same item twice is repaired on load**
  (`HomeLayoutOps.dedupe`): dock before pages, first occurrence wins, a folder
  keeps every member and claims them so a loose duplicate of a member is the cell
  that goes, widgets and smart folders dedupe by id, nothing is reordered, and a
  clean layout comes back as the same instance. The repair is written back with a
  compare-and-set so a concurrent write is never clobbered. `HomeLayoutCodec`
  is unchanged, so saved layouts stay byte-compatible in both directions.
- **Studio's theme backdrop decodes on the IO thread through the wallpaper
  store's own cache** instead of decoding a full-screen image on the composition
  thread with a blind `inSampleSize`, which was dropping frames while scrolling
  themes.
- Tests: `WidgetSlotGeometryTest` (geometry chain, row recovery, reported size),
  `NotificationPolicyTest` (replies, grouping, precedence, age buckets),
  `QuickControlsPolicyTest` (tile set, columns, slider mapping, battery, DND
  handover, torch verdict) and `HomeLayoutDedupeTest` (repair + codec
  round-trip) — all plain JVM, no device and no Robolectric.
- Verified in this environment: tree-sitter parse of every main and test source
  (no new syntax errors), resource and manifest cross-check (82 new
  strings/plurals, 15 glyphs, permission count unchanged), and an independent
  re-derivation of the new arithmetic. **Not compiled, not tested, not linted and
  not run on a device** — this sandbox has no JDK, Gradle, Android SDK, `adb` or
  network route to them. See
  [docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) §D12 and §E.

### Home editing, gesture-first

- **Removed the legacy editing chrome entirely.** The "Edit home" banner
  (title, hint line, container, the height it reserved) and the persistent
  five-button toolbar are gone from the layout, the activity, the resources and
  the inset calculation. Nothing replaced them: no banner, no floating
  instruction card, no tutorial, and no space reserved in the resting home
  screen.
- **Long-press an icon and it lifts immediately** — drag-and-drop starts on the
  press, not a menu. `EditModeController` now owns the lift
  (`ItemTouchHelper.isLongPressDragEnabled = false`, `startDrag()` from the
  cell's long-click), so ItemTouchHelper's own long-press detection can no
  longer compete with it for the same gesture. Releasing without moving opens
  that item's contextual menu; a tap while editing opens it too.
- **Editing is one contextual capsule inside the search row** (Widgets, Layout,
  Studio, Wallpaper, Settings, Done): 48dp tall — exactly the row the search
  pill already occupies — fully rounded, icon-only, six equal 48dp targets with
  an accessible description and no visible labels. It cross-fades with the pill
  over 140ms, so the workspace never re-measures.
- **The workspace keeps its resting geometry.** `applyChromeInsets()` no longer
  depends on editing at all: desktop padding, grid padding, dock margins and the
  clock's position are identical at rest and while editing. Page dots keep their
  reset height and visibility rule; add/remove page moved into the Layout menu
  instead of two buttons that grew the dot row mid-session.
- **Affordances exist only while they are actionable**: dashed drop zones appear
  during a drag (derived from the real grid, so they land on the cells), the
  52dp remove target floats under the status bar and only during a drag, and the
  wallpaper is the only thing that dims (55% veil, 35% artwork, API 31+
  defocus).
- **All five features keep their exact behaviour**: Widgets → widget picker,
  Layout → preset/smart-folder/page menu, Studio, Wallpaper, Settings; Done and
  tap-outside end the session, Back and Home end it without leaving the app.
- Added `LauncherViewModel.moveDockItem()` so dock reorder during a session is
  persisted through `HomeLayoutOps.moveInDock` on display-space indices.
- `HomeGridAdapter` defers its edit-mode rebind while an item is lifted, so the
  row under the finger is never re-bound mid-gesture.
- `EditModeDesign` is now a small contextual token set (capsule 48dp/24dp
  radius/2dp inset/48dp targets/22dp glyphs, 52dp remove target, 20dp zones at
  12%/2%, 24dp screen margin, 55% scrim) mirrored as `luma_edit_*` in
  `dimens.xml`; `PlacementGuideView` takes its guide and fill colours from the
  theme's `SETTINGS_CONTROL` role, so no editing colour is hard-coded.
- Verified in this environment: every Kotlin source parsed with tree-sitter's
  Kotlin grammar (no new syntax errors), both XML files parsed, unit tests
  rewritten (`EditModeDesignTest`, plus three new Robolectric assertions in
  `HomeActivityRuntimeTest`). **Not compiled and not run**: this sandbox has no
  JDK, no Gradle and no network to fetch them. `./build.sh` provisions that
  toolchain when its hosts are reachable; see §C of
  [docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md).

### Luma Glass v4.0 (unreleased)

- Added one shared, role-based Liquid Glass material layer (`GlassMaterial.kt`)
  with distinct recipes for primary surfaces, secondary panels, search fields,
  dock, folders, menus, sheets, widgets, settings controls and overlays.
- Added matching View (`GlassDrawable` / `GlassViews`) and Compose
  (`GlassComponents`) adapters, including pressed/focused/selected states and
  opaque fallbacks driven by the existing effects policy.
- Simplified the home hierarchy to one centred clock/date, one primary search
  entry, an aligned grid and one floating glass dock, while preserving the
  runtime test IDs and hidden compatibility actions.
- Unified settings, Studio, dashboard, preview, drawer, folders, menus, widget
  picker and edit chrome on the same material tokens; default appearance now
  uses the real system wallpaper with a polarity-aware legibility scrim.
- Added studio accent presets that keep all nine legacy theme IDs/storage keys
  but present them as accents within one Luma Glass identity.
- Fixed a nested block comment in `LumaDesignTokens.kt` that prevented Kotlin
  parsing, two backticked test names containing dots, `TypeStyle.entries` order,
  the type-scale hierarchy, and atmosphere tests that unintentionally exercised
  bundled artwork instead of the theme atmosphere.
- Locally bootstrapped Kotlin 2.2.21 compiled the pure token/theme layer and ran
  242 JVM-only unit tests with a lightweight JUnit shim; **Gradle, Android lint,
  Robolectric, debug APK assembly and device rendering were not executed**.

### Design System v3.2

- Adopted the LumaOS Design System v3.2 bundle (archived with provenance in
  [`docs/design/v3.2/`](docs/design/v3.2/README.md)).
- Three authored identities replace Aurora / Zen / Void as the signature set:
  - **Signature** — midnight ramp `#06070B`, indigo-violet `#7C86FF`, 34/26/16/10/6
    dp radii, blur 26 dp at 135 % saturation.
  - **Atmosphere** — deep teal `#04131A`, aurora mint `#46E0B0`, 38/30/20/12/8 dp
    radii, blur 34 dp at 165 %, wallpaper-led with a cinematic motion profile.
  - **Monolith** — stone `#0B0B0A`, vermilion `#FF5A2B`, 8/4/2/2/2 dp radii,
    **no blur**, mono labels and an 84 sp clock.
- Authored colour path: a v3.2 theme draws its designed roles verbatim
  (translucent roles composited over the authored ground) instead of being
  regenerated from a seed. `ok` / `warn` reach the semantic layer as authored.
- Authored geometry, material, label size, clock size and the 2 · 4 · 8 … 72 dp
  spacing scale are read from tokens instead of per-screen constants.
- New type voices `ambient` and `monograph`; new motion characters `cinematic`
  and `exact`.
- Fresh installs follow the system appearance: Signature in dark, Zen in light
  (the v3.2 trio is authored dark; the specification's light *surface* variant is
  not implemented).

### Compatibility

- Aurora, Zen, Void, Obsidian, Graphite and Chroma are retained unchanged:
  same storage keys (`porcelain`, `vector` included), seeds, geometry, voices and
  bundled artwork. No saved preference, layout or exported backup is rewritten.
- Theme, typography, icon-shape, surface and motion storage keys are unchanged;
  the new keys are additive.

### Verification

- Static only in this workspace (no JDK or Android SDK): token parity between the
  bundle JSON and Kotlin, a WCAG audit of every authored pair, balanced-source,
  resource-reference and preset-coverage checks.
- Added `DesignTokensParityTest` and `DesignSystemV32Test`; updated
  `ThemeEngineTest`, `DesignSystemTest` and the preferences runtime test. **None
  of these has been executed**; they must run in CI or by the owner.

### Versioning

- `versionName` `0.1.0` → `1.0.0`; `versionCode` `1` → `100`. The pre-release
  0.1.0 build was never published, so its version code is retired.

## 0.1.0 — never published

Pre-release development state: launcher hot path, settings, Studio, backup and
restore, diagnostics, widgets and onboarding, before Design System v3.2. No
artifact was published or verified.
