# Project LumaOS Pro

A standalone, lightweight Android launcher and performance platform for older
and low-resource phones.

LumaOS Pro runs its own launcher logic, resource monitoring and optimization
routines. It does not depend on another launcher, or a third-party
optimizer to function.

Its current visual identity is **Luma Glass**: a restrained Liquid Glass /
Glassmorphism system driven by shared semantic tokens and used by both the
Views home screen and the Compose settings surfaces. When the system wallpaper
backdrop is selected, it shows through a legibility scrim; effects fall back to
opaque, readable surfaces on devices without blur support. See [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md).

---

## Documentation

| Document | What it covers |
|---|---|
| [CHANGELOG.md](CHANGELOG.md) | Every notable change, by release. Current source is 1.7.0 / `versionCode` 170; nothing has been published yet |
| [PRIVACY_POLICY_DRAFT.md](PRIVACY_POLICY_DRAFT.md) | Publisher-review draft for the Play Data safety form. Has placeholders — **not** a publishable policy |
| [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) | Design System v3.2 / Luma Glass reference: tokens, colour, type, iconography, shapes, motion, token map |
| [docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) | What has actually been verified versus what still needs a build or a device, plus the release acceptance gate |
| [docs/FOCUS_PROTECTION.md](docs/FOCUS_PROTECTION.md) | Focus Protection modes, sessions, schedules, reminders and progress: what each part does and does not do, the alarm design, permissions and privacy (no accessibility service) |
| [docs/VAULT.md](docs/VAULT.md) | LumaOS Vault: construction, storage layout, backup, known limitations |
| [docs/VAULT_THREAT_MODEL.md](docs/VAULT_THREAT_MODEL.md) | What the Vault defends, what it does **not**, and where that line sits |
| [docs/MANAGED_DEVICE_DEPLOYMENT.md](docs/MANAGED_DEVICE_DEPLOYMENT.md) | Optional kiosk / MDM deployment through Android's own `DevicePolicyManager` |
| [docs/design/v3.2/](docs/design/v3.2/README.md) | The authored v3.2 bundle: [spec](docs/design/v3.2/SPEC.md), one [token file per theme](docs/design/v3.2/tokens), and provenance. `DesignTokensParityTest` reads these JSON files, so they are load-bearing |
| [design-src/README.md](design-src/README.md) | The studio build the bundle was exported from, and the wallpaper pipeline |
| [store-assets/README.md](store-assets/README.md) | Play icon and feature graphic. Brand assets, **not** app screenshots |
| [docs/WIDGET_SYSTEM_AUDIT.md](docs/WIDGET_SYSTEM_AUDIT.md) | Native widget architecture, Theme Lab styling, and device-test checklist |
| [toolchain/manual-build/README.md](toolchain/manual-build/README.md) | Historical non-Gradle build pipeline, kept for provenance. Not the release path |

Dated point-in-time engineering reports (build, recovery, polish, UI-repair,
studio, shade, wallpaper/widget and Vault audit passes) were removed from this
tree. Their outcomes live in the code, in [CHANGELOG.md](CHANGELOG.md), and in
the `vault/`, `ui/theme/` and `widgets/` test sources; the two documents above
that stay current are `docs/DESIGN_SYSTEM.md` and `docs/QA_CHECKLIST.md`.

---

## Quick start

```bash
./build.sh assembleDebug      # debuggable APK, installs alongside other launchers
./build.sh test               # JVM unit + Robolectric regression suite
./build.sh lint               # Android lint
./build.sh assembleRelease    # minified APK; release signing is never debug-key fallback
./build.sh bundleRelease      # Android App Bundle for Play (requires upload-key signing)
```

`build.sh` provisions the JDK 17 / Gradle / Android SDK toolchain into
`~/.cache/lumaos-toolchain` on first run (the sandbox ships only JDK 11 and no
Android SDK). The toolchain lives outside the repo so it never bloats the
project snapshot.

The Robolectric suite exercises the app's **real** Android-dependent code on
the JVM, including inflating the actual layouts and driving `HomeActivity`
through its lifecycle. No emulator is required for those tests. They do not
replace a fresh build, lint run, or testing on physical devices; see
[§"Running the code without a device"](#running-the-code-without-a-device) below for the scope and limits.

On first launch LumaOS Pro offers to become the default launcher. Skipping is a
first-class outcome — it stays fully usable as an app, and the choice remains
available in Settings at any time.

### Install on a connected Android device

```bash
./build.sh assembleDebug
```

The debug build uses the separate application ID `com.lumaos.pro.launcher.debug`.
For a release APK, run `./build.sh assembleRelease`; install
`app/build/outputs/apk/release/app-release.apk`. Release variants are unsigned
unless valid local upload-key credentials are configured; they are never signed
with the debug key. Google Play distribution uses the signed AAB from
`./build.sh bundleRelease` at `app/build/outputs/bundle/release/app-release.aab`.

#### Upload-key setup

Release signing is driven by an optional `keystore.properties` at the repository
root. It is gitignored, along with `*.jks`, `*.keystore`, `*.p12`, `*.pfx` and
`*.key`, so no credential or private key is ever committed. Create the file
locally with all four fields:

```properties
storeFile=keystore/lumaos-pro-upload.jks
storePassword=your-store-password
keyAlias=lumaos-pro-upload
keyPassword=your-key-password
```

`storeFile` resolves relative to the repository root. `app/build.gradle.kts`
fails the build if the file exists but a field is blank or the keystore it
names is missing — it never falls back to the debug key, so a release output is
either correctly signed or unsigned. Keep the keystore and its passwords backed
up outside the repository: with Play App Signing enrolled, losing the upload key
means losing the ability to publish further updates. No `keystore/` directory
is checked in.

### Google Play release checklist

Release APKs and AABs are not committed. Build with `./build.sh assembleRelease`
or `./build.sh bundleRelease`, then verify the artifacts under `app/build/outputs/`.
A debug-signed APK is not a Play release artifact.

- The project targets Android 16 / API 36. Recheck the target-API requirement
  at submission time; Google Play's policy requires API 36 for submissions from
  August 31, 2026 ([current policy](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)).
- The Home activity has both HOME and LAUNCHER entry points: users can choose
  LumaOS Pro as their default launcher or open it normally from the app drawer/Play
  Store. Verify both flows from a fresh install.
- Build a signed AAB from the current source, enroll in Play App Signing, and
  verify the package identity and signature. `bundleRelease` never falls back
  to a debug key; without a valid upload key the output is not uploadable.
- Complete the Play Console Data safety form and provide a public privacy-policy
  URL ([Data safety requirements](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)).
  [PRIVACY_POLICY_DRAFT.md](PRIVACY_POLICY_DRAFT.md) is a publisher-review draft with placeholders,
  not a publishable policy. LumaOS Pro stores preferences, layouts, launch history
  and diagnostics locally; Android backup may transfer some of this data.
  Optional voice commands hand audio to the installed Android speech-recognition
  app, which may process it on-device or remotely under its own policy. Add the
  final public policy URL and publisher contact in Play Console and the app once
  supplied; reconcile the wording with the final Data safety answers.
- Complete the store listing (including publisher/support contact, app-content
  declarations and real screenshots captured from verified devices). Review
  the supplied 512 × 512 icon and 1024 × 500 feature graphic in [store-assets/](store-assets/);
  those brand assets are not application screenshots.
- The publisher selected **LumaOS Pro** as the replacement brand; app labels,
  package namespace, and listing artwork have been updated in source. Confirm
  `com.lumaos.pro.launcher` is available and permanent, and obtain trademark
  clearance before first upload. `versionCode` follows
  `major * 100 + minor * 10 + patch` (1.7.0 → 170), so increment it on each
  later upload and follow any account-specific Play testing gates shown in
  Console. The new name and package have not been independently cleared.

---

## Project identity

| Property | Value |
|---|---|
| Application ID | `com.lumaos.pro.launcher` (provisional; verify availability before first upload) |
| minSdk | 26 (Android 8.0) |
| targetSdk / compileSdk | 36 (Android 16) |
| Build tools | JDK 17 · Gradle 8.13 · AGP 8.13.2 · Kotlin 2.2.21 |
| Version | 1.7.0 (versionCode 170) |
| UI | Views for the launcher hot path; Jetpack Compose for settings, Studio and diagnostics |
| Signing | Optional local upload key (`keystore.properties`, gitignored); unsigned release if absent |

### Move data from the older test build

The selected rebrand keeps `com.lumaos.pro.launcher`. Android treats it as a
different app from older `com.rolexm.launcher` and
`com.rolexm.launcher.debug` installs, so the old
app cannot be updated in place and Android does not let the new app read the old
app's private storage. To move settings and layouts:

1. In the old test app, open **Settings → Backup and restore → Export backup**
   and save the JSON file somewhere accessible (for example, Downloads or a
   cloud drive you control).
2. Install LumaOS Pro, open **Settings → Backup and restore → Restore backup**,
   and select that file. The new app accepts the old backup format.
3. Confirm the restored layout and settings before uninstalling the old test
   app.

Manual backup does not include widgets or launch history. This is the supported
migration path while retaining the new application ID; it is not automatic.

---

## Design system (v3.2)

The appearance layer is **LumaOS Design System v3.2**, adopted from the authored
bundle in [docs/design/v3.2/](docs/design/v3.2/): a written specification, one
token file per theme, and a parity test that fails if the Kotlin constants and the
bundle ever disagree. The bundle's studio build is kept in
[design-src/v3.2/](design-src/v3.2/).

Three identities, one grammar. They differ in composition, typography, icon
treatment, surface material and motion — not just in accent hue:

| Identity | **Signature** | **Atmosphere** | **Monolith** |
| --- | --- | --- | --- |
| Character | Refined, timeless | Cinematic, adaptive | Architectural, exact |
| Accent | `#7C86FF` indigo-violet | `#46E0B0` aurora mint | `#FF5A2B` vermilion |
| Radii (xl→xs) | 34 / 26 / 16 / 10 / 6 | 38 / 30 / 20 / 12 / 8 | 8 / 4 / 2 / 2 / 2 |
| Material | blur 26 dp · sat 135 % | blur 34 dp · sat 165 % | **no blur** · solid |
| Clock | 64 sp light, caps date | 58 sp light, sentence date | 84 sp semibold, mono date |
| Label | 10.5 sp | 11 sp | 9 sp |

| Area | Where it lives | Summary |
| --- | --- | --- |
| Tokens | `ui/theme/LumaDesignTokens.kt` | Authored v3.2 colour, shape, material, type, spacing and motion; parity-tested against [docs/design/v3.2/tokens](docs/design/v3.2/tokens) |
| Colour | `ui/theme/ThemeModel.kt`, `SemanticColors.kt`, `ThemeEngine.kt` | Authored roles for v3.2 themes, seed-derived for retained palettes and custom colours; contrast enforced on both paths |
| Type | `ui/theme/TypeSystem.kt`, `res/font/*` | Inter and Space Grotesk (SIL OFL 1.1), one 10-role ladder, five voices |
| Icons | `ui/IconCatalog.kt`, `res/drawable/ic_rx_*.xml` | 60 glyphs on one 24 dp grid; `LumaIcon` exposes 42 of them (39 base + 3 filled, used only for selection), the shade and quick controls reference 17 more directly. Per-theme tile shape at 58 dp |
| Wallpaper | `ui/theme/WallpaperArt.kt`, `ui/theme/WallpaperResources.kt`, `wallpaper/WallpaperCatalog.kt`, `drawable-nodpi` | 36 packaged WebP: 3 theme-linked legacy artworks (the only ones with landscape variants) + 30 Wallpaper Studio compositions across 6 collections. v3.2 paints its own backdrop or follows the system wallpaper |
| Shapes | `ResolvedTheme.radius(RadiusRole…)`, `ui/theme/Components.kt` | Authored per-theme radii, with the pre-3.2 scaled path kept for retained palettes |
| Motion | `ui/theme/MotionIdentity.kt`, `LumaDesignTokens.Motion` | Subtle / cinematic / exact (+ retained quiet, expressive) with hard invariants |
| Home | `res/layout/activity_home.xml`, `launcher/HomeActivity.kt` | One composition; blur, label size and radii come from the theme's tokens |
| Switching | `ui/theme/ThemeEngine.kt` | One resolver feeding View and Compose surfaces |

* [Design system reference](docs/DESIGN_SYSTEM.md)
* [Design QA checklist](docs/QA_CHECKLIST.md) — separates static checks performed
  here from the device verification that is still required
* [Design bundle provenance](docs/design/v3.2/README.md) — zip hash, what was and
  was not copied, why Inter stands in for "Luma Display/Text", and two measured
  token discrepancies in the authored colours

**Compatibility.** Nothing is removed. Twelve identities ship: the v3.2 three
(Signature, Atmosphere, Monolith), a premium trio (Obsidian, Ivory, Aurora), four
retained palettes (Zen, Void, Graphite, Chroma) and the two 2026-11 reference
identities (Luma Glass, Luma Mono). The pre-3.2 palettes keep their storage keys,
seeds, geometry and voices — a stored `aurora`, `porcelain` or `vector` still
resolves to the same palette — and the typography keys `precision`, `serene`,
`grotesk`, `serif`, `mono` all still load (joined by `ambient` and `monograph`).
Obsidian and Aurora graduated into the premium collection under their original
keys, so an existing choice is upgraded in place rather than reset.

A fresh install follows the system: **Signature** in dark mode and **Ivory** in
light mode. Ivory is an authored light identity, so the light default no longer
borrows a retained palette; an *upgrade* still maps a stored pre-3.2
`THEME_MODE=light` preference to Zen, so nobody's saved palette is swapped. The
v3.2 trio remains authored dark and the specification's light *surface* variant is
not implemented yet.

**Status:** the sources compile with the project's Kotlin version against the Android 36
SDK, and the JVM tests that need no Robolectric pass (December 2026). Those include exact
token parity between the bundle JSON and Kotlin, and the measured contrast of every
authored pair (two authored roles fall short of the specification's own targets —
see the provenance page). The Gradle build, the Robolectric suite, lint and any on-device
rendering remain outstanding; do not present these screens as device-verified until
section D of the QA checklist is complete.

---

## Architecture

Single Gradle module with strict package separation. A multi-module split was
considered and rejected: it would add build overhead and inter-module API
surface for eight objects with no distinct scoping rules, which conflicts with
the project's own "minimise overhead" rule.

```
com.lumaos.pro.launcher
├── core/            LumaApp, LumaCore, LumaLog, RoleHelper
│   ├── apps/        AppRepository (LauncherApps), IconCache, DefaultDockResolver
│   ├── prefs/       LumaPrefs — DataStore, every setting
│   ├── model/       ComponentKey
│   └── util/
├── launcher/        HomeActivity, LauncherViewModel, adapters, IconLoader
│   ├── model/       HomeItem, HomeLayout, HomeLayoutOps, HomeLayoutCodec, GestureAction
│   └── view/        AlphaIndexView, FolderIconDrawable
├── intelligence/    DeviceCapability, Profile(+Resolver), Rules, Cooldown,
│                    IntelligenceEngine, FrameMonitor, Samplers (MemorySampler,
│                    BatterySampler), StartupTracker, FrameStats
├── optimizer/       Optimizer — the four supported actions
├── diagnostics/     Reading<T>, DiagnosticsStore (SQLite), DiagnosticsRepository (StartupStats, formatting)
├── settings/        SettingsActivity, SettingsScreen, Studio, DashboardScreen (Compose)
├── vault/           LumaOS Vault — core/ (pure crypto + storage), platform/ (Android
│                    façade), ui/ (Activities). See docs/VAULT.md.
├── onboarding/      OnboardingActivity, OnboardingFlow, OnboardingScreens (Compose;
│                    six-step walkthrough, replayable from Settings)
└── ui/              IconCatalog (LumaIcon), ThemeMode compatibility, glass/ components
    └── theme/       ThemeRepository, ThemeEngine, LumaDesignTokens (v3.2),
                     contrast, atmosphere, presets
```

### Appearance and theme system

Signature, Atmosphere and Monolith are LumaOS Pro's signature themes (Design
System v3.2), resolved by one shared engine for the View-based home, drawer,
folders, menus, hosted-widget frames, and Compose settings/Studio:

- **Signature** — a midnight ramp (`#06070B → #0F1219`), indigo-violet accents on
  translucent surfaces, blur 26 dp, and a light 64 sp clock.
- **Atmosphere** — a wallpaper-led screen with aurora-mint and sky accents, the
  deepest blur (34 dp, 165 % saturation), a 58 sp clock and a cinematic motion
  profile.
- **Monolith** — stone neutrals, a vermilion signal, near-square geometry
  (8/4/2/2/2), **no blur at all**, an 84 sp Space Grotesk clock and mono labels.

Ivory, Luma Glass and Luma Mono (`ivory`, `luma_glass`, `luma_mono`) were added
after v3.2; Obsidian and Aurora were promoted into the premium collection.
Aurora, Zen, Void, Obsidian, Graphite and Chroma remain available with their
historical storage keys (`porcelain` and `vector` included) so no saved preference
is rewritten or used to reset the home layout. Theme
selection persists through DataStore and does not change app placement,
folders, widget IDs/configuration, icon-pack choice, or unrelated preferences.
The Studio keeps custom color/type/icon/backdrop overrides when a preset
changes. New installations start with the Liquid experience. System, scheduled,
and context-profile switching remain available. A custom accent or background
deliberately switches the palette to the seed-derived path, which can guarantee
contrast for an arbitrary colour — the authored v3.2 roles are used only while
the theme's own colours are in force.

The Studio previews the user's installed app icons and Android wallpaper color
seeds. Android exposes wallpaper colors here, not the wallpaper image, so that
preview uses a clearly approximate gradient; the actual launcher continues to
show the system wallpaper when Wallpaper is selected. Home widgets are hosted
through Android's real `AppWidgetHost` and their provider apps. The preview shows no
weather or calendar data; those are separate widgets, described below. LumaOS Pro cannot redesign
Android-controlled surfaces — the system notification shade, Quick Settings, the
lock screen or the navigation UI — so its own shade and controls panel are built
from real readings of those systems instead of replacing them.

### Wallpaper and widgets

Open **Wallpaper Studio** from Settings or Home edit mode to preview the existing
Luma art, favorite images, import a private photo copy, and set Android's home,
lock, or both wallpapers. Pure and Liquid may use their own backdrop; choose
**Show system wallpaper on Luma Home** to change only that setting. Chroma can
follow Android wallpaper colors on API 27+, and the system picker remains available
for live/OEM wallpapers. Android controls cropping and the secure lock screen.

The widget picker includes **Luma Glass Music** and **Luma Glass Battery**, hosted
through the existing Android widget system. Music requires the optional Android
notification-access grant described before the system permission screen. It
follows compatible active sessions and exposes only advertised controls. Battery
uses Android's real reading: it updates while Luma Home receives battery events,
and otherwise uses Android's 30-minute-or-longer widget refresh; the check time
is displayed. The system may delay updates and notification-listener access may
be restricted by the device. Existing clock/date UI and third-party providers
remain available.

LumaOS Pro also has digital and analog clock, calendar, weather, internal storage and
screen-time widgets. The calendar widget reads the calendar only after the user allows
it. The weather widget works in debug builds for coordinates the user enters; release
builds say that no weather service is configured and send nothing. There is no photo
widget.

The device checks that remain for wallpaper and widgets are
[docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) §D4 and §D7.

### Notifications and quick controls

The launcher's own shade (`LumaShade`) lists the notifications Android reports to
a `NotificationListenerService` beneath a Quick Controls panel. It is
reachable only through the gesture the user binds (see **Gestures**), opens over
the home screen at the modal depth the widget picker already uses, and closes on
Back, on a tap of the scrim, or on an upward drag from the scrim. It remains an
in-launcher layer, not an overlay above other apps or Android Quick Settings. The
panel scrolls when needed and includes the time, date, battery, real device
controls, media, launcher shortcuts and notifications.

- **Cards show what the app posted** — icon, app name, title, body, time, group
  count and the app's own actions — and nothing else. A group summary is never
  listed alongside the children it summarises. Real grouped children can be
  expanded or collapsed, and content an app marked secret stays hidden.
- **Inline reply is the app's reply.** A reply field appears only when the
  posting app exposed a `RemoteInput` on one of its actions; sending it re-uses
  that action's own `PendingIntent`, so the message goes through the app exactly
  as it would from the system shade. Dismiss uses Android's listener API and
  opening a card fires the app's content intent.
- **Quick controls report real device state.** Wi-Fi, mobile data, Bluetooth,
  airplane mode and hotspot are read where Android allows a read and are changed
  through Android's own panels (`Settings.Panel`, Bluetooth/Airplane settings)
  wherever a third-party write is reserved to the system — a tile never claims a
  change it could not make. Brightness and rotation lock need the
  `WRITE_SETTINGS` app-op, Do Not Disturb needs Notification Policy Access, and both are
  requested through the real system screens with an explanation, never silently.
  Torch is offered only when the device has a flash unit that is not held by a
  camera app; battery comes from Android's sticky broadcast; media comes from the
  active `MediaSession`, shows an empty state when nothing is playing, and shows
  playback position only when the session supplies a position and duration;
  remote playback is labelled when the session reports it, without guessing a
  device name. Battery saver and location open their system settings where those pages are available.
- **Launcher shortcuts reuse existing screens.** Vault opens its normal lock flow;
  Focus Protection opens the Work/Study profile settings (it is distinct from Do
  Not Disturb); Customize opens the Studio.
- The shade reuses the optional notification-access grant the Luma Glass Music
  widget already asks for. Wi-Fi state uses a normal permission; brightness and
  rotation require the user-approved Modify system settings access, and Do Not
  Disturb requires notification policy access. The camera and cast destinations use
  `<queries>` intents so they can be resolved on Android 11+.

The per-control device checks — which tiles must move, which must route to a
system page, and which cannot be verified without hardware — are
[docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) §D12.

### Context profiles

The home screen has four independent contexts: Work, Study, Personal, and Sleep.
Each keeps its own shortcut/folder layout and app-visibility list in DataStore;
profiles without a customized layout inherit the existing launcher layout, so
upgrading does not blank or rearrange the current desktop. The drawer also
respects the selected profile's hidden-app list.

Work (weekdays, 09:00–17:00), Study (weekdays, 17:00–20:00), and Sleep
(daily, 22:00–07:00) have editable local-time schedules by default. Personal is
the fallback outside scheduled windows and can also be assigned its own window.
A single inexact `AlarmManager` alarm is recalculated at each schedule boundary
and after reboot or wall-clock/time-zone changes; there is no polling service or
exact-alarm permission. Overlaps resolve deterministically as Sleep, Work,
Study, then Personal. Context selection and all schedule/layout/visibility data
remain on-device. Optional voice commands use Android's installed recognition
activity to switch profiles or open apps; LumaOS Pro does not retain transcripts.

**Focus Protection** (Settings → Advanced → Focus Protection) adds Study,
Work, Sleep and up to four Custom modes with session timers (pause, resume,
end early, completion), schedules, optional break/check-in and bedtime
reminders, and on-device progress and history that survive restarts and
reboots. Built-in modes reuse the context schedules above; Custom modes have a
name, length, schedule and a list of apps used only for planning. An optional
usage summary shows today's foreground time for those apps after the user
grants Android's Usage Access; it is read on demand and never stored.

Work and Study can also pause chosen apps **launched from LumaOS Pro** (home,
drawer, dock, search, folders), with an emergency unlock. Apps opened from
notifications, Recents, other apps or another launcher are not affected:
LumaOS Pro uses **no accessibility service** and does not detect or block the
foreground app system-wide. Details are in
[docs/FOCUS_PROTECTION.md](docs/FOCUS_PROTECTION.md).

Optional context-change notifications are controlled by a master switch and a
per-profile preference, and request Android's notification permission only when
enabled. Per-profile Do Not Disturb is also opt-in: Android Notification Policy
Access is granted by the user in system Settings, and LumaOS Pro restores the prior
interruption filter when leaving a DND profile when it still owns that filter.
These features do not alter other apps' notification settings.

Location, calendar-event, and physical-activity triggers are not enabled yet, and
context profiles read no location or calendar data.

### Why Views for the home screen and Compose for settings

The home screen is created and drawn on every single return to the desktop, on
the weakest hardware LumaOS Pro targets. A static XML tree with a `RecyclerView`
binds in one pass with no runtime composition to schedule. Compose is used for
settings and diagnostics, where the screens are state-driven, opened
deliberately, and the flexibility is worth the runtime.

### State

What the home screen shows derives from `StateFlow`s in `LauncherViewModel` and from
DataStore, so orientation changes and process death both rebuild the same screen from
the same source. Its saved instance state holds only what is in progress: the page it is
on, a widget that is being added, and whether the first-run tour is starting.

---

## What LumaOS Pro measures (and what it refuses to fake)

Every reading on the diagnostics screen is a `Reading<T>` with one of three
states, rendered with a visible badge:

- **Measured** — from a real API, with the source named (`Reading.Measured`)
- **Estimate** — derived, with the basis stated (`Reading.Estimated`)
- **Unavailable** — the platform doesn't expose it, with the reason stated
  (`Reading.Unavailable`)

`Unavailable` is a first-class result, not a hidden error.

| Metric | Source | Notes |
|---|---|---|
| LumaOS Pro process memory | `ActivityManager.getProcessMemoryInfo` | PSS in KB |
| Startup | `SystemClock.uptimeMillis()` | `Application.onCreate` → first **populated** home frame. Not a cold-start figure: process fork happens before any app code can run, and there is no public API for it. |
| Frame rendering | `Choreographer.FrameCallback` | Slow = >1.5 refresh periods; frozen = >700 ms (Android vitals definitions). Period derived from the real panel refresh rate. |
| Battery | sticky `ACTION_BATTERY_CHANGED` | Current draw reported as absent when the device omits it, never as 0 |
| Device capability | `ActivityManager.MemoryInfo`, `isLowRamDevice()`, `Runtime.availableProcessors()` | Drives the default profile |

Optimization results separate `completed` from `measuredImprovement`. An action
can complete perfectly and show no improvement, and the dashboard says so
("no measurable change in PSS") rather than reporting a win.

---

## The optimizer: scope is stated, never implied

LumaOS Pro touches only its own process, caches and databases. Every action carries
a visible "Scope: …" line.

| Action | Scope |
|---|---|
| Trim icon cache | LumaOS Pro's own memory |
| Clear LumaOS Pro cache | LumaOS Pro's own files |
| Compact diagnostics database | LumaOS Pro's own database |
| Re-apply performance profile | LumaOS Pro's own settings |

**LumaOS Pro does not** — and cannot legitimately — stop other apps, clear other
apps' caches, control CPU governors, change system animation scale, or reclaim
system RAM. It also does not ask for the permissions that would be needed to
attempt any of that.

An emergency reset restores the default profile and clears LumaOS Pro's caches and
history. It deliberately keeps the home layout, dock, folders and appearance
settings: a reset that rearranged the user's home screen would be worse than
the problem it solves.

---

## Gestures

Swipe up, swipe down, double tap on empty space, long press on empty space —
each configurable.

**Open controls panel** is offered as a gesture action. It opens LumaOS Pro's own
shade — real notifications plus the Quick Controls panel — from inside the
launcher. It is *not* Android's system shade and it changes no gesture binding by
itself: bind it in **Settings → Gestures → Swipe down** (or any other slot) and
it becomes reachable. Nothing is reserved for it, so it cannot steal the drawer
swipe, the drag-to-move lift or the system's own edge gestures.

**Not offered, on purpose:** opening *Android's* notification shade. Android
exposes no public API for it; the only route is an `AccessibilityService`, which
would mean asking for a permission that can observe and act on everything on
screen. The same reasoning excludes "show recent apps" and "lock the screen"
(the latter needs Device Admin). Rather than ship a button that silently does
nothing, those options are absent — see the note in `GestureAction.kt`.

---

## LumaOS Vault

LumaOS Vault is a private, encrypted space inside this app — not a second APK and
not a separate package. It holds photos, documents, files, notes and voice
recordings, and it is reached from **Settings → Private → LumaOS Vault**.

- **Encryption.** Each vault has its own random 256-bit master key. Every object
  gets its own random data key, wrapped by the master key with HKDF-SHA-256
  domain separation. AES-256-GCM protects small objects; large media use a
  chunked streaming AEAD, so a video is never written to disk in the clear even
  while it plays.
- **Three independent ways in, one key.** A PIN (stretched with
  PBKDF2-HMAC-SHA-256 and tied to a key in this phone's Keystore, so that copied
  files cannot be tried against every PIN), device biometrics through the
  system prompt and a Keystore-bound key, or a 54-character recovery key with a
  built-in checksum. The recovery key restores the original master key on a new
  phone, or on this one if its Keystore ever loses a key; the PIN and biometrics
  only ever unlock the copy already on this device.
- **Storage.** Everything lives in the app's `noBackupFilesDir` with opaque file
  names: no MediaStore entry, no gallery thumbnail, no plaintext cache, no log
  line. Android Auto Backup and device-to-device transfer cannot see it, and a
  test fails the build if a backup rule ever names the directory.
- **Lifecycle.** Lock on screen-off, conceal the moment the app leaves the
  foreground, lock after an inactivity timeout, `FLAG_SECURE` on every screen and
  no recents preview. An open note, a running recording and unsaved scans go into
  the vault when it locks. Keys are zeroized on lock, or as soon as a save that was
  already running is done; nothing is left decrypted in memory between sessions.
- **Backup.** Optional, explicit and ciphertext-only. Restoring on a new device
  needs the recovery key, and the file's integrity is verified before success is
  shown. The Security Centre reports what is actually true: Protected, Pending,
  Failed, Destination lost, or Not configured.
- **Honest limits.** Best-effort zeroization cannot defeat flash wear-levelling,
  and nothing here defends against root, a compromised OS or a keylogger. Video
  recording and unattended scheduled backups are not implemented yet.

`docs/VAULT.md` documents the exact construction, the storage layout, the backup
container format, the deliberate deviations, and what has and has not been
verified.

---

## Privacy

- No account, app-operated backend, analytics, or advertising SDK.
  LumaOS Pro itself does not upload app-list or diagnostics data.
- Installed app labels/icons are read from Android for launcher display and
  search. Preferences, home layout, launch history and diagnostics are stored
  locally.
- Android cloud backup may transfer preferences and layout. Device-to-device
  transfer also includes diagnostics history; cloud backup excludes it.
- Wallpaper Studio copies only user-selected photos into private storage. The
  copies may contain embedded metadata and are excluded from Android backup and
  device transfer. The manual Luma backup excludes photos and wallpaper favorites.
- The optional Luma Glass Music widget and the launcher shade share one Android
  notification-access grant. The grant can expose all notifications; the Music
  widget queries media sessions without reading or storing notification contents,
  and the Android widget host may cache the displayed media details. The shade
  reads notification content in memory to render a card and to send a reply
  through the posting app's own `PendingIntent`; it does not store, log or
  transmit titles, bodies or replies, and it keeps at most the newest cards in
  RAM for as long as the shade exists. The grant can be revoked in Android
  Settings at any time, and the shade then shows its revoked state instead of
  cards. No new permission is requested by either feature.
- Voice commands are optional and user-triggered. LumaOS Pro delegates recognition
  to the installed Android speech-recognition app; that provider may process
  audio locally or remotely under its own privacy policy. LumaOS Pro receives the
  recognized text to carry out the command and does not retain transcripts.
- **LumaOS Vault** content is encrypted before it is written, stored under
  `noBackupFilesDir` with opaque names, and excluded from Android cloud backup and
  device-to-device transfer. It is never placed in MediaStore, never logged, never
  shown in a notification, and never leaves the app except through a
  user-confirmed export or the user's own encrypted backup. The Vault requests
  `CAMERA` and `RECORD_AUDIO` only when the private camera, scanner or recorder is
  opened, and it needs no network permission of its own.
### Every permission the manifest declares

Nineteen. Seven of them do nothing until the user agrees: four through an Android
prompt, three through a switch in Android Settings. `ProjectPermissionsTest` fails if
this table and `AndroidManifest.xml` stop matching.

| Permission | Why | Needs the user's consent |
|---|---|---|
| `CAMERA` | Vault private camera and scanner | Prompt, when one is opened |
| `RECORD_AUDIO` | Vault recorder | Prompt, when a recording starts |
| `READ_CALENDAR` | The Calendar widget shows the next events; read-only | Prompt, from the widget's settings |
| `POST_NOTIFICATIONS` | Context alerts and Focus Protection reminders | Prompt, when they are turned on (Android 13+) |
| `PACKAGE_USAGE_STATS` | Screen Time widget and Focus Protection usage summary. If access was already granted, it also helps to choose the apps on a new home screen | Usage Access in Android Settings |
| `WRITE_SETTINGS` | Brightness and rotation lock in Quick Controls | Modify system settings in Android Settings |
| `ACCESS_NOTIFICATION_POLICY` | Do Not Disturb in Quick Controls and in context profiles | Do Not Disturb access in Android Settings |
| `INTERNET` | The Weather widget. Release builds have no weather service configured, so they connect to nothing | No |
| `ACCESS_NETWORK_STATE` | Shows the active connection in Quick Controls; skips a weather update while offline | No |
| `ACCESS_WIFI_STATE` | Shows whether Wi-Fi is on | No |
| `CHANGE_WIFI_STATE` | The Wi-Fi tile, up to Android 9 only; later versions open Android's own panel | No |
| `BLUETOOTH` | Shows whether Bluetooth is on, up to Android 11 only | No |
| `NFC` | Shows whether NFC is on | No |
| `MODIFY_AUDIO_SETTINGS` | Volume sliders and sound mode in Quick Controls | No |
| `REQUEST_DELETE_PACKAGES` | Opens Android's uninstall dialog, which asks for confirmation | No |
| `RECEIVE_BOOT_COMPLETED` | Rebuilds the next inexact context-profile and Focus Protection alarm after a restart | No |
| `SET_WALLPAPER` | Static wallpaper changes the user starts | No |
| `USE_BIOMETRIC` | Optional biometric Vault unlock through Android's own prompt | No |
| `USE_FINGERPRINT` | The same on older Android releases | No |

The build adds one more from AndroidX, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. It
keeps other apps from sending to receivers inside this one and grants nothing. The
notification-access grant that the Music widget and the launcher shade share is not in
the table because Android ties it to a service (`BIND_NOTIFICATION_LISTENER_SERVICE`),
and only the user can switch it on.

`CAMERA` and `RECORD_AUDIO` are both optional parts of the product: refusing the
microphone leaves the recorder explaining itself while every other Vault surface
still works, and refusing the camera leaves the scanner and private camera saying
so with existing content still accessible. Both `<uses-feature>` entries
(`android.hardware.camera.any`, `android.hardware.microphone`) are declared
`required="false"`, so neither is needed to install.

Deliberately **not** requested: `QUERY_ALL_PACKAGES` (app discovery uses
Android's `LauncherApps` API plus a declared `<queries>` block), `KILL_BACKGROUND_PROCESSES`
and `FORCE_STOP` (LumaOS Pro does not terminate other applications),
`WRITE_SECURE_SETTINGS`, any device-admin binding, any accessibility service binding
(`BIND_ACCESSIBILITY_SERVICE`; Focus Protection no longer uses one), exact-alarm
or overlay permission. The widgets are described in the
[Widget implementation audit](docs/WIDGET_SYSTEM_AUDIT.md).

---

## Running the code without a device

The JVM test suite uses Robolectric 4.16.1 (SDK 34), with
`isIncludeAndroidResources = true` so tests can use the merged Android
resources. These automated checks are useful but are not a substitute for a
fresh current-source build, lint run, or physical-device validation.

When run, they cover:

- `activity_home.xml` is valid, and every `R.id` that Kotlin touches exists in
  the layout **and is the expected view type** — the most common launcher crash
- `HomeActivity` completes `onCreate → onStart → onResume`, survives a
  configuration change, and does not finish on back press
- a cold start with zero installed apps does not crash
- adapters and layout managers attach to the grids
- DataStore round-trips (theme, profile, gestures, home layout) and real SQLite
  queries behave, including the history cap and `vacuum()`
- the optimizer deletes real files and reports the real byte count

Pure decisions are covered by plain JVM tests that need no device and no
Robolectric: widget slot geometry (`WidgetSlotGeometryTest`), what a notification
card shows and which notifications are listed at all (`NotificationPolicyTest`),
the quick-control tile set, slider mapping, battery reading, torch verdict and
the Do-Not-Disturb handover with context profiles (`QuickControlsPolicyTest`),
and the repair of a saved layout that holds the same item twice
(`HomeLayoutDedupeTest`).

They do **not** prove appearance, performance, or OEM-specific behaviour.
Robolectric draws no pixels and measures no jank. Build the current source and
validate it on supported physical devices before release; no verified APK/AAB
is checked into this repository.

## Known limitations

Location, calendar and physical-activity context triggers are not part of this
release: context profiles switch on local-time schedules only, and the manifest
declares no location or activity-recognition permission. Home-screen widgets are
implemented, but their provider consent, configuration and interaction still
need real-device validation. Android widget host IDs are not remapped after
system backup/restore, so restored placements may need to be added again. Imported
wallpaper photos are device-local and are not backed up. Some quick controls are
limited by Android itself rather than by this code — a tile that Android will not
let a launcher write opens the real system page, hotspot state is not readable
without carrier privileges, and Bluetooth state reads are restricted on API 33+.
Which controls are still unverified without a device is tracked in
[docs/QA_CHECKLIST.md](docs/QA_CHECKLIST.md) §D12; the release verification
boundary — what has actually been executed here versus what the owner must run
— is §C and the §E acceptance gate.
