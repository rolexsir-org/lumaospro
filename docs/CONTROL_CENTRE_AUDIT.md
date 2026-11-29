# Adaptive Control Centre — implementation and verification record

## Status

Integrated source changes, **not a verified Android build or production-readiness verdict**. Existing widget changes in the same working tree are preserved; their separate limitations remain in `WIDGET_SYSTEM_AUDIT.md`.

## Architecture reviewed before shade integration

- `context/ContextProfile`, `ContextEngine`, `ContextScheduleManager`, receivers: exactly Work, Study, Personal, Sleep. Manual choices and scheduled decisions share the existing schedule mutex. Focus Protection is an optional policy in Work/Study, not another mode.
- `LumaPrefs`, `FocusEnforcement`, `FocusSafety`: authoritative per-context pins, visibility, restrictions, emergency unlock and opt-in DND preferences. No additional preference store, service, mode manager or AI system introduced.
- `LumaCore`, `ThemeRepository`, glass materials, typography/tokens: existing context/theme/DND observers and authored material system remain authoritative.
- `LumaShade`, `HomeActivity`, gesture routing: retained the existing overlay, header, gestures, notification adapter and controls controller. `HomeActivity.onStop` already closes the shade; shutdown releases controls and views.
- `QuickControlsModel/Controller/View`, `DeviceControls`, `MediaSessionSource`: existing public-API capabilities, Android settings destinations, open-only observers, coalesced worker snapshots and existing visible-only audio readback loop retained.
- `NotificationHub`, extractor, policy, cards, access: existing listener owns platform notification objects and actions; grouping, reply drafts, ongoing protections and access gating are retained.
- `SettingsScreen`, settings model, `BackupCodec`, LauncherViewModel/Vault concealment: reused existing app picker, DataStore, backup whitelist, installed-app list and concealment observer.

## Behavior now implemented

`ShadeModePolicy` is the deterministic presentation policy. Its input is one atomic DataStore projection, with existing installed-app and Vault concealment signals composed in LauncherViewModel. It cannot write device settings.

| Context | Section emphasis after Connectivity | Context actions |
| --- | --- | --- |
| Work | System, Display/sound, Media | Focus Protection first; permitted existing pins |
| Study | System, Display/sound, Media | Focus Protection first; Android clock timer destination; permitted pins |
| Personal | Media, Display/sound, System (original order) | Vault first; unrestricted-by-Focus pins, still visibility filtered |
| Sleep | Display/sound, System, Media | Android alarms destination; actual next Android alarm when reported; DND state |

- One adaptive context section, not a replacement shade or a copy of its controls. Every available original tile remains exactly once. Connectivity partitioning now uses tile identities instead of positional `take/drop` assumptions.
- Context title, actual Focus state, explicit change-mode/resume-schedule actions, manual-override status, restriction count, configured emergency-pause duration and resume/end actions.
- Start/end and pause/resume modify the existing Focus preferences (the launcher-only **launch pause**; shade wording now says "launch pause" / "paused apps"). They do not start or end Focus Protection sessions, which live in Settings → Advanced → Focus Protection (see `docs/FOCUS_PROTECTION.md`). Active-profile/expected-state checks reject stale actions. Rapid shade actions serialize; closing cancels the UI-owned work/dialog. Focus settings remain available through the existing shortcut.
- Session timestamps are recorded only on real profile changes or Focus enable transitions in the existing shared setters. Same-profile writes do not reset an existing start. Legacy/missing/future timestamps display unavailable, not an invented start. Elapsed means wall-clock session elapsed, including pauses, not productive study time. A process recreation keeps device-local timestamps; backup restoration clears them. No countdown, scheduled bedtime or active timer is invented.
- Up to three existing pinned apps are filtered through current-context visibility, Vault concealment, installed-app presence, restrictions, safety exceptions and profile-bound unlock state. Tap revalidates against a fresh projection and uses the existing launcher launch path.
- Vault, Focus Protection, Customize and context-targeted Wallpaper Studio remain reachable. Work/Study move the existing Focus shortcut first. No duplicate shortcut sections.
- Per-context **Control Centre priority apps** in Settings use the existing app picker. Selection is package-wide and reversible; stored with the existing DataStore and backup whitelist. This is ordering only, NOT Android interruption/DND access or a Focus bypass.
- Notifications rank calls/alarms/emergency categories, ongoing cards, selected apps, Work conversations, then recency. Hub retains up to 60 presentation candidates before the shade's original 24-card display cap, so a selected older card can be promoted before truncation. The existing bounded-list limit remains; additional notifications are still in their originating apps. No notification is silently dismissed/muted or assigned an Android exception.
- Existing real grouping/expansion, dismissal, clear-all, ongoing protections, actions and replies are retained. Categories are copied from original Android notifications, not inferred from message text.

## Controls and media

- Wi-Fi, mobile data, Bluetooth, airplane, hotspot, NFC, saver and location retain honest direct/system-route/unknown/unavailable capabilities. Hotspot now opens public wireless settings rather than the internet panel, which does not expose tethering on stock Android. OEM navigation still needs device verification.
- Brightness remains a manual drag with WRITE_SETTINGS gating; refused manual-mode changes do not proceed to a brightness write. Brightness and rotation now verify requested values. Android display settings explicitly cover adaptive brightness, timeout and appearance; no unsupported direct auto-brightness/timeout writes are claimed.
- Existing four audio streams and ringer controls remain; volume writes check actual stream readback. DND only reports success for the requested filter and preserves the existing automation-ownership callback and Android exception rules.
- Media retains real title/artist/app/art, capability-gated transport, progress, expanded seek and session-ID seek protection. Toggle-only sessions now receive a real play/pause media key rather than always `play()`. Already-playing/paused toggle requests can no-op based on reported state.
- Local/remote/unknown output is described only as the session reports it. A public Android volume-panel destination (sound-settings fallback) is provided independently of seek metadata; there is no invented device name or promise that every OEM panel has a picker. Cast remains the original separate system destination.
- Revoked media access gates snapshots, art, commands and seeking. Late destroyed/session-list callbacks cannot restart a stopped media source. Notification-access changes refresh that same source, not another media observer.
- Open-only next-alarm/time/timezone and DND-access broadcasts use the existing device receiver. Existing visible-only audio polling also detects WRITE_SETTINGS/DND capability changes and drops media state on revocation; no new background poll/service was added. Session minute text and emergency-unlock expiry use a cancellable, visible-only delay. Media progress callbacks stop explicitly on close.

## Tests added/extended (written, NOT executed)

- `ShadeModePolicyTest`: all 16 mode transitions; stable section/control sets; unique shortcuts; actual Focus support; hidden/restricted/safety pins; profile-bound unlock and exact expiry; legacy/future session timestamps; notification priority/cap, privacy and grouping.
- `ShadeModePrefsTest`: actual DataStore projection for every transition; stale profile/state/pause rejection; configured pause duration; unsupported/unknown profiles; reopen restoration; stable timestamps; backup timestamp exclusion/reset; package-level priority selection/clear/context independence.
- `ShadeLifecycleTest`: repeated open, live transitions, queued rapid actions, close/no collection, reopen and view recreation; exactly one mode collector and teardown.
- `QuickControlsViewTest`: repeated context layout changes without duplicate controls/headings; system/levels order; real output destination independent of progress metadata; revoked media access removes output UI; existing seek test updated to explicitly grant its fake host access.
- `ControlDenialTest`: WRITE_SETTINGS denial, notification access denial, no denied art/transport/seek, late refresh after stop, hotspot destination.
- `NotificationPolicyTest` and `ContextBackupTest`: candidate stage/category retention, limit bounds, priority backup round trip and timestamp exclusion.
- Existing controls policy/audio/progress/lifecycle and notification/context tests remain relevant regression coverage.

## Validation actually performed

| Check | Result |
| --- | --- |
| `./build.sh test` | BLOCKED before Gradle: toolchain bootstrap JDK download, curl exit 35 |
| `./build.sh lint` | BLOCKED at the same provisioning step |
| `./build.sh assembleDebug` | BLOCKED at the same provisioning step |
| `./build.sh assembleRelease` | BLOCKED at the same provisioning step |
| Changed/new Kotlin parsed with tree-sitter | PASS at source review time; syntax only, NOT Kotlin/Android type checking |
| Changed/new resource XML parsed | PASS at source review time; NOT aapt/resource compilation |
| `git diff --check` | PASS at source review time |
| Android runtime/device/emulator/APK inspection | NOT performed; no successful build/APK/toolchain |

Bootstrap failure: `curl: (35) OpenSSL SSL_connect: SSL_ERROR_SYSCALL in connection to api.adoptium.net:443`. The sandbox's allowed outbound hosts do not include that provisioning endpoint or the usual Android/Gradle/Maven distribution endpoints. No test/lint/build success is inferred from parsing or source review.

## Required next verification (all pending)

1. With a provisioned JDK/Android SDK/Gradle/dependency cache, run the full unit/Robolectric suite, lint, debug AND release assemblies. Resolve compile/lint/test findings before release.
2. Exercise actual shade gestures, scrolling, long-press, notification reply keyboard, large fonts, RTL, narrow/wide devices, rotation, dark/light/authored themes, reduced motion and screen-reader order. Visual/source integration is not a screenshot/device verdict.
3. Switch each mode manually, by schedule and externally while the shade is open. Test process kill/reopen, reboot, clock/timezone changes, future/legacy times, Focus setting changes, rapid actions and unlock expiry. Confirm no stale pins or duplicate section observers.
4. Verify Vault locked/unlocked/conceal/unhide and package uninstall/update while pins are shown. Verify restricted-app taps remain intercepted even during a concurrent mode change.
5. Verify calls/alarms/ongoing/selected notifications including >24 candidates, group summaries/children, privacy-hidden content, expand/collapse, actions/reply/dismiss/clear, listener disconnect/reconnect and revoked access.
6. On stock and representative OEM Android 26–36, test every direct control and Android route; denied/revoked grants, fixed volume, linked ring/notification streams, DND exceptions/ownership, hotspot navigation, auto brightness, timeout and appearance. Android 35+ DND behavior especially needs physical verification.
7. Test real media apps with play-only, pause-only, toggle-only, seekable/nonseekable, remote/local and destroyed sessions; rapid taps, player handoff, denied/revoked listener access and route fallback. A dispatched/accepted command is not proof that a remote player completed it.
8. Confirm listener/callback/worker teardown and no timers after close/onStop/shutdown across repeated opens and configuration changes. Existing audio readback cadence is not an exact-refresh promise.

This change does not certify the prior widget work, licensed Weather transport, widget orphan handling or the overall application for release.


## Integration with updated main

Merged `main` through `42f2108`, retaining source version 1.7.0 / versionCode 170, its Control Centre visual/inset improvements and test-stability fixes. The new shade lifecycle test now also pins Robolectric to SDK 34, matching upstream. Documentation conflicts were reconciled without treating upstream historical APK reports as verification of this combined source. `main`'s protected WRITE_SECURE_SETTINGS declaration is retained unchanged; the earlier unchanged-permission check describes the pre-merge patch. No new Android capability is inferred from that declaration.
