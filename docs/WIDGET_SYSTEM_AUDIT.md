# LumaOS Pro 1.7.0 — existing eight-widget audit and hardening

Audit date: **2026-11-27**. Scope: the eight existing widgets only, API 26–36. Current source identity after integrating `main`: **1.7.0 / `versionCode` 170**. The evidence below remains scoped to the source and environment actually inspected.

**Status: implementation changes made; NOT production signed off.** No Android toolchain, APK, emulator or physical device is available in this workspace. The requested test/lint/build commands were attempted and blocked during provisioning. Source review, test additions and XML checks are not substitutes for running Android tests or inspecting a packaged APK.

## Classification and evidence

- **COMPLETE**: the inspected source implements the stated bounded capability, not a claim of device or release verification.
- **PARTIALLY IMPLEMENTED**: a real implementation exists but has an explicitly listed limitation or missing test coverage.
- **VISUAL ONLY**: decoration that is not a data source; never evidence of real functionality.
- **BROKEN**: an identified defective path (the findings below distinguish original defects from fixes).
- **MISSING**: absent functionality or release prerequisite.
- **NEEDS DEVICE VALIDATION**: behavior/appearance that has not actually been exercised on Android hardware.

There are no fabricated agenda entries, cities, tracks, usage durations, charging estimates or storage readings in the inspected implementations. `WidgetLabArt` is **VISUAL ONLY**: its battery segments/storage meter/history bars consume readings; the fallback album pattern is decoration, not album metadata.

## Exact implementation paths

Paths below are relative to `app/src/main/` unless stated otherwise.

| Path key | Actual files and responsibilities |
| --- | --- |
| Builtins | `java/com/lumaos/pro/launcher/widgets/builtin/BuiltinWidgets.kt`: six provider classes, broadcast lifetime, per-ID rendering, theme subscription, foreground observers and midnight refresh. |
| Local data | `java/com/lumaos/pro/launcher/widgets/builtin/BuiltinWidgetData.kt`: Calendar Provider, StatFs, UsageStatsManager, ScreenTime/ForegroundTime interval reducers. |
| Weather | `java/com/lumaos/pro/launcher/widgets/builtin/WeatherRefreshJob.kt`: bounded HTTPS transport, parser/cache/failure state, JobScheduler network constraint/backoff/cancellation and release transport guard. |
| Settings | `java/com/lumaos/pro/launcher/widgets/builtin/BuiltinWidgetSettings.kt`, `WidgetSettingsActivity.kt`: ID-scoped radius/coordinates, restore/delete, native configuration result, permission settings/retry. |
| Music | `java/com/lumaos/pro/launcher/widgets/music/MusicWidgetProvider.kt`, `MusicBridge.kt`, `MusicLogic.kt`, `MusicAccessActivity.kt`: existing notification listener shared with NotificationHub, session discovery/callbacks, genuine metadata/artwork, supported controls, access UI. |
| Battery | `java/com/lumaos/pro/launcher/widgets/battery/BatteryWidgetProvider.kt`, `BatteryLogic.kt`; `java/com/lumaos/pro/launcher/launcher/home/ReadoutSources.kt`: sticky battery data, validation, existing foreground battery receiver. |
| Glass/art | `java/com/lumaos/pro/launcher/widgets/WidgetGlass.kt`, `WidgetLabArt.kt`; existing `ui/theme/ThemeModel.kt`, `ThemeEngine.kt` and theme radius/color tokens. |
| Layouts | `res/layout/widget_luma_digital.xml`, `widget_luma_analog.xml`, `widget_luma_reading.xml` (Calendar/Weather/Storage/Screen Time), `widget_luma_music.xml`, `widget_luma_battery.xml`. |
| Metadata/resources | `res/xml/luma_{digital,analog,calendar,weather,music,battery,storage,usage}_widget.xml`, `res/values/widget_builtin_strings.xml`, existing music/battery strings, `res/drawable/widget_clock_{dial,hour,minute}.xml`, condition and transport vectors, `AndroidManifest.xml`. |
| Host/picker | `java/com/lumaos/pro/launcher/widgets/WidgetHostController.kt`, `WidgetPicker.kt`, `WidgetPickerModel.kt`, `WidgetPlan.kt`, `WidgetSlotGeometry.kt`; `res/layout/item_widget.xml`. |
| Home/edit | `java/com/lumaos/pro/launcher/launcher/HomeActivity.kt` (add/consent/configure/result/size/undo), `launcher/home/HomeGridAdapter.kt` (hosted view attachment/resize/cancel), `launcher/home/EditModeController.kt` (drag/reorder), `launcher/LauncherViewModel.kt`. |
| Persistence/restore | `java/com/lumaos/pro/launcher/launcher/model/HomeLayout.kt`, `HomeLayoutCodec.kt`; `core/prefs/LumaPrefs.kt`; `widgets/WidgetHostRestoreReceiver.kt`. The receiver now receives the actual Android host-restore broadcast and uses the existing DataStore, not a second store. |
| Build/tests | Root `build.sh`, `toolchain/setup_toolchain.sh`, `app/build.gradle.kts` (min 26/compile and target 36), `gradle/libs.versions.toml`, `toolchain/checks/verify_widget_apk.py`, tests listed below. |

## Traces and concrete findings

### 1. Digital Clock

**Already implemented:** Android `TextClock` supplies real time and system 12/24-hour selection. The date is another TextClock, formatted with the current locale's best date pattern in Builtins. No app timer polls every minute. Native host time/time-zone handling remains intact.

**Original findings:** **PARTIALLY IMPLEMENTED** sizing: a wrap-content hero clock and date could compete for the minimum height at large fonts. Date-pattern regeneration depended on a launcher refresh; builtins had no theme subscription independent of Home.

**Changed:** digital layout gives the clock the remaining weighted height with native uniform autosizing, keeping space for the date. Builtins now observe resolved theme changes while widgets exist, handle time/date/locale broadcasts, and refresh on application configuration changes (`core/LumaApp.kt`). Clock/reading horizontal padding is aligned to the existing 16dp spacing scale. System-selected time format is deliberately not overridden by an app preference.

**Remaining:** **NEEDS DEVICE VALIDATION** minute boundary, DST/time-zone/locale/12–24 changes, host suspension/resume and large fonts. Native TextClock autosizing is not proven by XML inflation.

### 2. Analog Clock

**Already implemented:** real Android `AnalogClock` hands, vector dial/hands with matching viewports, native proportional downscaling, live date TextClock. It is not a static clock picture.

**Original findings:** **PARTIALLY IMPLEMENTED** expanded sizing: Android's AnalogClock scales down but does not generally enlarge a small intrinsic dial. The original 94dp intrinsic resources could leave a tiny clock in a large slot.

**Changed:** all three vector intrinsic sizes are now 320dp with unchanged, matching 94-unit viewports; Android can scale the entire assembly down into the available weighted height without distorting proportions. Date, glass and accent use the shared palette; dial/outlined hands retain the existing restrained dual-tone Luma artwork.

**Remaining:** **PARTIALLY IMPLEMENTED** theme integration: legacy native AnalogClock dial/hand artwork uses fixed dual-tone vector colors, not arbitrary resolved accent colors. A custom clock engine was deliberately not added. **NEEDS DEVICE VALIDATION** minimum/expanded proportions, light-theme dial/hand contrast, clipping, date scale, TalkBack's system time announcement and all supported API behavior. In particular, the fixed artwork must be visually approved rather than called fully theme-adaptive.

### 3. Calendar

**Already implemented:** read-only CalendarContract.Instances query of visible, non-canceled events in a seven-day range, ordered by start; real title/date, permission/empty/unavailable states; no demo agenda.

**Original defects:** **BROKEN** selection excluded NULL event statuses (SQL three-valued logic). UTC all-day markers could fall outside the current local day's query in negative offsets. All-day entries were not explicitly identified. **MISSING** live event-change observation while Home was displayed. Permission management offered no distinct route out of permanent denial.

**Changed:** Local data includes NULL statuses, excludes ended timed instances, treats all-day endpoints as UTC dates relative to the user's current local date and labels them “All day”. Titles are bounded before crossing RemoteViews. Builtins installs a debounced calendar ContentObserver only while Home is started, authorized and a calendar widget exists; it unregisters on stop. Settings includes an always-reachable app-permissions action. Each read rechecks permission; a failed read becomes unavailable, not an invented event.

**Remaining:** **PARTIALLY IMPLEMENTED** refresh: external hosts rely on native inexact updates/resize/time broadcasts rather than a resident ContentObserver service; a calendar can remain cached until that refresh. The widget intentionally shows only the next matching event, not a full agenda. **NEEDS DEVICE VALIDATION** real provider recurrence, all-day/multi-day events, time-zone changes, updates/removals, permission revoke/process kill and OEM provider failures.

### 4. Weather

**Already implemented:** manually entered, range-checked signed decimal coordinates; real Open-Meteo temperature/WMO code over HTTPS; no location permission; network-constrained JobScheduler work outside the widget broadcast; bounded response/cache/artwork and connect/read timeouts; no synthetic forecast.

**Original defects:** **BROKEN** freshness: only fetch time was retained, so old model data downloaded now looked fresh. **MISSING** explicit stale/offline/request-failed states and retry UI. Optional RemoteViews icons could survive a later no-data update because hosts may reapply the layout. Scheduled work could survive removal of the last configured location if an unconfigured weather widget remained.

**Changed:** request Unix source/model timestamps, parse and validate code/temperature/time, persist model time separately from download time, and reject future/outdated responses. Old cache entries without a model timestamp are intentionally ignored. Freshness requires both a recent fetch (<30 minutes) and recent source timestamp (<=60 minutes, allowing five minutes of clock skew). Data beyond 24 hours is not presented as current. Cache/failure history is bounded; failed requests preserve the last real sample. UI distinguishes unconfigured, waiting, offline, stale, stale+offline, failed, stale+failed and unavailable; it always has a separate source footer. Settings exposes retry for the saved location. A location change does not reuse another coordinate's cached sample. Scheduler reconciliation cancels when no configured locations remain. Android decides actual job/update timing; no exact half-hour guarantee is made.

**Commercial release blocker — MISSING licensed transport:** reviewed https://open-meteo.com/en/terms on 2026-11-27. The Free API is non-commercial only; the published limits include <10,000/day, 5,000/hour and 600/minute, and data uses CC-BY 4.0. Commercial products require an appropriate paid arrangement/endpoint or another transport; attribution alone is not permission to use the free service commercially. Public endpoint fetch/scheduling is now guarded by `BuildConfig.DEBUG`. Non-debug builds explicitly say the service is not configured and make no weather request. This guard prevents knowingly shipping the testing transport; it does NOT complete Weather for release. Resolve licensing, endpoint/security/key distribution, aggregate quota and attribution requirements, then test the chosen production transport before removing/replacing the guard. Never embed a shared paid secret casually in the APK.

**Remaining:** **NEEDS DEVICE VALIDATION** actual network response, job cancellation/retry, captive portal, no network/recovery, location changes, stale age on hosts that delay refresh, source visibility at large fonts. A displayed timestamp is a rendering-time snapshot, not a live network heartbeat. This sandbox did not contact the weather API.

### 5. Music

**Already implemented:** shared NotificationListenerService/MediaSessionManager bridge, ranked active sessions, real player/title/artist/artwork, supported-action gating and requery before commands; host Chronometer for normal-speed playback rather than app polling; bounded artwork decode/parcel size; no demo controls or track names. Session/theme callbacks stop when the last widget goes away.

**Original defects:** **BROKEN** RemoteViews reapplication could retain an old artwork PendingIntent when the next player had no sessionActivity, and a previous host Chronometer was not explicitly stopped for an empty/unsupported-duration update. URI artwork cache could cross selected-player boundaries. Battery/Music settings were not tappable on their normal card, and the generic Music configuration screen offered no notification-access route.

**Changed:** stop/reset the host clock before each update, clear old artwork click target/content description, invalidate artwork on selected session-token changes and release session callbacks if access disappears during render. Preserve real controls/session integration. Card background opens shared settings; artwork can still open the actual player, and controls still send only supported commands. Settings links to the existing MusicAccessActivity. At large fonts omit decorative artwork/player label and, in small slots, optional progress to prioritize track text and 48dp controls. Provider restore now marks IDs restored.

**Remaining:** **NEEDS DEVICE VALIDATION** real players, supported/unsupported controls, missing artwork/duration, slow content providers, player switching, live revocation and notification listener reconnect. Pure transport tests are not media playback tests.

### 6. Battery

**Already implemented:** genuine sticky battery level/scale/status with validation; existing foreground ReadoutSources battery receiver drives refresh; external hosts have native inexact updates. No speed, ETA or permission is invented. The charge arc uses the actual percentage.

**Original defects:** **BROKEN** minimum-height geometry: 68dp artwork + 28dp vertical padding + footer exceeded the 100dp resize minimum before large fonts. Generic configuration had no normal card click route. Restore completion flag was absent.

**Changed:** 56dp meter, 8dp vertical/16dp horizontal padding, autosizing percent and two-line status; themed size-aware shared glass; settings click; restore completion options. No second battery listener/service was introduced.

**Remaining:** **PARTIALLY IMPLEMENTED** external-host timeliness: no resident battery receiver is added, so external widgets may lag until the next platform update. **NEEDS DEVICE VALIDATION** charger plug/unplug, full/discharging/unknown, min size and 2x fonts. Battery readings are snapshots, not estimated remaining time.

### 7. Internal Storage

**Already implemented:** StatFs of Environment.getDataDirectory; available/total bytes with Android Formatter's consistent decimal device units, free/total text and actual used fraction. It does not request broad storage/media access. This is internal data-volume capacity, not a promise to match an OEM Settings category breakdown or include every adoptable/removable volume.

**Original findings:** **PARTIALLY IMPLEMENTED** refresh (return/resize/native periodic only), cramped common reading layout, stretched glass geometry.

**Changed:** foreground low/okay storage broadcasts now trigger a read; common responsive typography/visual thresholds and actual-aspect glass apply. StatFs failures remain unavailable. Ordinary file allocations are picked up on the next resume/size/native update, not by an invasive whole-volume file watcher or a polling service.

**Remaining:** **PARTIALLY IMPLEMENTED** immediate arbitrary-file-change detection, intentionally not added because it would require expensive/unreliable observation outside the app's accessible directories. **NEEDS DEVICE VALIDATION** allocate/delete a real file and verify subsequent reading, internal-volume units, min/expanded meter and large text.

### 8. Screen Time

**Already implemented:** optional Usage Access, API 28+ interactive/non-interactive event intervals clipped to local midnight (including DST day lengths), shutdown/startup terminators, up to seven days of observed history, unavailable days not invented as bars. No top apps/demo durations. The same user-granted Usage Access also serves the opt-in Focus Protection usage summary (`focus/FocusUsageAccess.kt`, which reuses `BuiltinWidgetData.usageAllowed`); revoking it affects both, and neither stores readings (see `docs/FOCUS_PROTECTION.md`).

**Original defect:** **BROKEN API 26–27**: queryUsageStats daily buckets can overlap the requested start boundary; summing totalTimeInForeground does not prove “today” and can include yesterday.

**Changed:** API 26–27 now reduces real foreground/background events, clips intervals to local midnight, carries an observed session across midnight and avoids double-counting late background events from the previous app. It is labeled **observed app foreground time**, never screen-on time. API 28+ remains observed screen-active time. Missing history is unavailable; observed off-time can be zero. Disclosure explains Android retention limits. Foreground midnight refresh is recomputed from the local zone, rescheduled on time/zone changes and canceled on Home stop; external hosts still use inexact native updates. Optional history art is explicitly hidden on no-data/revocation updates.

**Remaining:** **PARTIALLY IMPLEMENTED** coverage: Android may truncate event history; totals cannot be certified as the OEM Digital Wellbeing figure, and the API 26–27 proxy cannot measure physical screen-on time. **NEEDS DEVICE VALIDATION** Usage Access denial/revoke, empty/truncated history, cross-midnight use, reboot, DST, API 26–27 foreground event ordering and current Android interactive events.

## Per-widget capability assessment after source fixes

These classifications do not upgrade unrun tests to passing tests. “Not needed” is recorded as COMPLETE only where the widget uses no such permission/network feature.

| Assessment | Digital Clock | Analog Clock | Calendar | Weather |
| --- | --- | --- | --- | --- |
| Data correctness | COMPLETE: system time | COMPLETE: system hands | COMPLETE: actual next instance, corrected filtering | PARTIALLY IMPLEMENTED: debug real model data; release transport missing |
| Functionality | COMPLETE: time/date | COMPLETE: hands/date | COMPLETE: bounded next-event view | PARTIALLY IMPLEMENTED: release service unavailable |
| UI/visual quality | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Theme integration | COMPLETE: shared palette/glass | PARTIALLY IMPLEMENTED: fixed dual-tone dial/hands | COMPLETE: shared palette/glass | COMPLETE: shared palette/glass |
| Configuration/settings | COMPLETE: per-ID radius | COMPLETE: per-ID radius | COMPLETE: radius/access | PARTIALLY IMPLEMENTED: coords/retry/radius, no licensed transport |
| Resize | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Refresh/lifecycle | COMPLETE: native tick, broadcasts | COMPLETE: native hands, broadcasts | PARTIALLY IMPLEMENTED: foreground observer, external delay | PARTIALLY IMPLEMENTED: jobs/native refresh, platform delay |
| Permission/denial | COMPLETE: no permission | COMPLETE: no permission | COMPLETE: recheck/denied/settings/unavailable | COMPLETE: no location permission |
| Offline/failure | COMPLETE: local clock | COMPLETE: local clock | COMPLETE: empty/unavailable, no fake data | COMPLETE: explicit states and bounded cached readings in debug |
| Accessibility/font scale | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Battery/memory impact | NEEDS DEVICE VALIDATION: no polling | NEEDS DEVICE VALIDATION: no polling | NEEDS DEVICE VALIDATION: local IO/debounce | NEEDS DEVICE VALIDATION: bounded IO, system jobs |
| API 26–36 | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Automated coverage | PARTIALLY IMPLEMENTED: native inflation/render tests, unrun | PARTIALLY IMPLEMENTED: native inflation/render tests, unrun | PARTIALLY IMPLEMENTED: SQLite selection/denial tests, unrun | PARTIALLY IMPLEMENTED: parser/cache/render/job tests, unrun |

| Assessment | Music | Battery | Internal Storage | Screen Time |
| --- | --- | --- | --- | --- |
| Data correctness | COMPLETE: actual sessions/metadata | COMPLETE: validated sticky data | COMPLETE: StatFs bytes | PARTIALLY IMPLEMENTED: observed history, older API proxy |
| Functionality | COMPLETE: supported session controls | COMPLETE: level/status | COMPLETE: free/total/used fraction | PARTIALLY IMPLEMENTED: retention/API limitations |
| UI/visual quality | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Theme integration | COMPLETE: shared palette/glass | COMPLETE: shared palette/glass | COMPLETE: shared palette/glass | COMPLETE: shared palette/glass |
| Configuration/settings | COMPLETE: radius/access/player | COMPLETE: radius | COMPLETE: radius/storage settings | COMPLETE: radius/Usage Access |
| Resize | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Refresh/lifecycle | COMPLETE: callbacks/teardown | PARTIALLY IMPLEMENTED: external-host delay | PARTIALLY IMPLEMENTED: no arbitrary file watcher | PARTIALLY IMPLEMENTED: external-host midnight delay |
| Permission/denial | COMPLETE: recheck/cleanup/access UI | COMPLETE: no permission | COMPLETE: no storage permission | COMPLETE: AppOps recheck/denial/unavailable |
| Offline/failure | COMPLETE: no fake player/metadata | COMPLETE: unknown source state | COMPLETE: unavailable on failure | COMPLETE: unavailable distinct from zero |
| Accessibility/font scale | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION |
| Battery/memory impact | NEEDS DEVICE VALIDATION: callback/artwork bounds | NEEDS DEVICE VALIDATION: reuse receiver | NEEDS DEVICE VALIDATION: local read | NEEDS DEVICE VALIDATION: up to eight-day query |
| API 26–36 | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION | NEEDS DEVICE VALIDATION: especially 26–27 |
| Automated coverage | PARTIALLY IMPLEMENTED: existing pure session/control tests, no live-player test | PARTIALLY IMPLEMENTED: existing percent/status/inflation tests | PARTIALLY IMPLEMENTED: native render test, no real allocation test | PARTIALLY IMPLEMENTED: interval/API26–27 denial tests, unrun |

## Shared architecture, restore and remaining reliability gap

The existing AppWidgetHost/provider discovery/bind consent/provider configuration flow is retained. HomeLayout still persists the same widget ID/provider/page/order/row representation. WidgetSlotGeometry is unchanged, as are third-party RemoteViews coloring, host attachment, edit drag/reorder and undo placement architecture.

**Fixed source defects:**

1. WidgetHostController previously ignored minResizeHeight before API 29 although it exists throughout API 26–36. It now honors it on Oreo too; WidgetPlan's comment was corrected.
2. Remapping a cached host-view map key did not change the view's internal appWidgetId. The legacy remap helper now discards affected cached views so they can be recreated against the new IDs.
3. **BROKEN host-restore delivery:** the old code only handled ACTION_APPWIDGET_HOST_RESTORED in HomeActivity.onNewIntent. Android delivers this as a broadcast, and there was no matching receiver. The new non-exported WidgetHostRestoreReceiver validates host ID/arrays and remaps the existing DataStore atomically through LumaPrefs. The exported HOME activity no longer accepts restore mappings from arbitrary activity intents. Base and customized profile layouts are remapped in one edit; unknown/corrupt layouts are not lossy-decoded and rewritten. UI continues observing the existing preference flow. Bundled settings retain their provider restore path; Music/Battery now also mark restore completed.
4. The legacy ViewModel reconciliation helper now skips noncanonical layouts and uses compare-and-set writes rather than overwriting concurrent edits.
5. Shared WidgetGlassRenderer previously stretched a fixed 320x180 raster, including its rounded corners, to every aspect ratio. It now uses reported width/height, scales radius with bounded raster resolution (max 512 per side), includes material mode in its key and keeps a synchronized eight-entry LRU. Application low/trim-memory callbacks release the cache without recycling bitmaps a host may still reference. Providers still use the same renderer/theme tokens; no new engine or dependency was added.
6. Reapplied reading layouts now explicitly hide optional art, date tile, meter and source before repopulation. Permission/data loss cannot retain old charts/icons.

**MISSING automatic startup/orphan reconciliation orchestration:** source search shows `validWidgetIds`, `releaseOrphans` and `LauncherViewModel.reconcileWidgets` exist but are not called by HomeActivity. Normal add failure/cancel, explicit remove/undo timeout still use the existing conservative `releaseWidgetWhenUnreferenced` path. An orphan left by process death during placement/removal can therefore remain allocated, and missing-provider entries can remain as placeholders until manually removed. The earlier audit's blanket claim of automatic orphan cleanup was inaccurate.

**Reason not blindly enabled here:** `validWidgetIds()` returns an empty set on host lookup failure and uses provider lookup to determine validity; temporary package/restore unavailability is not proof that saved IDs should be destroyed. Safe startup cleanup also needs to coordinate in-flight placement, undo, every profile/base/future layout, and host restore delivery. Wiring the existing destructive helpers to onResume would risk deleting third-party bindings or restored IDs. This remains a release follow-up, not a passed feature; add an authoritative tri-state host snapshot and restore/transaction-safe orchestration with process-death tests before enabling cleanup. Unknown/corrupt stored layouts remain preserved for recovery.

## Tests added/updated (not executed here)

Under `app/src/test/java/com/lumaos/pro/launcher/`:

- `robolectric/BuiltinWidgetsRuntimeTest.kt`: existing five native layout inflation, per-ID restore/delete, interval tests; parser fixture now includes real response timestamp field.
- `robolectric/WidgetDataRegressionTest.kt`: observation-vs-fetch freshness, invalid/outdated response rejection, real-sample cache retention on failure, expired cache suppression, foreground overlap/midnight reducers, missing-vs-zero history, API 26/27 event path and AppOps revocation, actual SQLite selection/sort fixtures for Calendar canceled/hidden/ended/NULL-status events, empty/denied/all-day states.
- `robolectric/WidgetRenderingRegressionTest.kt`: actual Builtins RemoteViews render actions at compact/expanded sizes, aspect-aware bounded shared plate/cache, weather icon removal on reapply, job cancellation without configured locations, stale host-view cache invalidation, API 26/27 provider resize minimum.
- `core/prefs/WidgetRestorePrefsTest.kt`: real DataStore remap of base/profile IDs, row preservation across store reopening and byte-faithful preservation of unknown/damaged layouts.
- Existing widget picker/plan/geometry/resize tests, `robolectric/WidgetResizeRuntimeTest.kt`, layout codec/dedupe/reconcile tests and music/battery logic tests remain in place. Their historical results are not new results for this branch.
- APK verifier additionally requires the host-restore receiver component/class. It still checks all eight providers, metadata/native layouts, host, configuration and weather job in an **actual APK**, not just source XML.

Gaps: full settings result/cancel/grant lifecycle, live media rendering/controls, actual StatFs allocation changes, OEM AppWidgetHost restoration, API 36 execution and screenshot/accessibility assertions are not fully automated here.

## Verification performed in this workspace

| Command/check | Actual result |
| --- | --- |
| `git status --short`, current branch before editing | Clean working tree, `arena/be8f6be7-lumaospro`. No branch switch/push/merge. |
| `./build.sh test` | **BLOCKED**, exit 35 during JDK provisioning: `curl: (35) ... SSL_ERROR_SYSCALL ... api.adoptium.net:443`. Gradle and tests never started. |
| `./build.sh lint` | **BLOCKED**, same provisioning error; lint never started. |
| `./build.sh assembleDebug` | **BLOCKED**, same provisioning error; no APK produced. |
| `python3 toolchain/checks/verify_widget_apk.py app/build/outputs/apk/debug/app-debug.apk --aapt2 /home/user/.cache/lumaos-toolchain/android-sdk/build-tools/35.0.0/aapt2` | **BLOCKED**, FileNotFoundError for aapt2; APK also absent. Packaged manifest/resources/DEX could not be inspected. |
| XML parsing | **PASS (source only)**: 29 widget-related XML documents well-formed. Not AAPT compilation. |
| Source inventory/linkage | **PASS (source only)**: exactly eight provider metadata declarations, linked native layouts/shared config, non-exported restore receiver; requested permission set unchanged from HEAD. An initial scratch check assumed a permission count; corrected check compares the actual set against HEAD. |
| `python3 -m py_compile toolchain/checks/verify_widget_apk.py` | **PASS**, Python syntax only. |
| `git diff --check` | **PASS** at final review. |
| Physical device/emulator | **NOT RUN**. No device/emulator/toolchain available. |

Network access to build provisioning/dependency hosts is restricted in this environment; do not replace trusted toolchain artifacts with unrelated binaries or disable verification merely to get a green result. Rerun all requested commands in the project's provisioned Android environment, inspect that newly built APK, and fix any test/compiler/lint findings before release.

## Physical-device sign-off — all pending

Run against API 26–27 and recent Android including API 36, in Luma Home and an external host. No boxes below are marked passed.

- [ ] All eight appear in the actual picker and bind/configure/cancel correctly; include a third-party configurable widget.
- [ ] Minimum/expanded sizes, actual option dimensions, rotate, resize/drag/reposition/page changes, persistence of committed rows; canceled drags revert.
- [ ] Explicit remove/undo/final deletion; process death during add/configure/remove; reboot; backup/host ID restore across profiles; missing provider and unavailable host. Resolve automatic orphan reconciliation gap above.
- [ ] Clocks cross minute/day boundaries in 12/24-hour mode, changed locale/time zone and DST. Analog hands/dial remain proportional and readable at every supported height.
- [ ] Real Calendar timed/NULL-status/all-day/multi-day/recurring events, create/update/remove, hidden calendars, denial/permanent denial/revocation, empty and provider-failure cases.
- [ ] Real Weather debug request at known coordinates, source/model timestamp, changed coordinates, offline/stale/over-24h/network failure/retry/recovery, remove last configured instance, delayed jobs/Doze. Validate licensed production transport separately before release.
- [ ] Real Music players with/without artwork/duration/controls, switch players, pause/play/previous/next, no active session, access denial/revocation/reconnect; ensure old artwork does not open a previous player.
- [ ] Real Battery charge/discharge/full/plug/unplug; unknown readings; compare Android percent/status, no fake estimates.
- [ ] Internal Storage real file allocation/deletion reflected on subsequent refresh; correct volume, units and fraction, no broad storage prompt.
- [ ] Screen Time Usage Access denied/granted/revoked; missing vs zero; API26–27 app foreground intervals vs API28+ interactive time; cross-midnight/DST/reboot and truncated history.
- [ ] Light/dark/custom accent/material/radius changes while placed, external host, 1.0/1.3/2.0 font scale, TalkBack order/full ellipsized text/clock announcements and 48dp music controls; no clipping or illegible analog hands.
- [ ] Observe CPU, binder bitmap payload/memory, callback teardown, job cancellation and background execution/Doze. Confirm no new service or duplicate battery/media listener.

**Release gates still open:** Android build/tests/lint/APK verification; physical-device visual/behavior sign-off; licensed production Weather transport; safe automatic orphan/startup reconciliation. This change set is a hardening implementation, not a claim that those gates passed.


## Upstream integration and historical build records

The branch incorporates `main` through `42f2108`, including its 1.7.0 version bump, Control Centre visual refinements and test-stability fixes. The detailed hardening findings and pending release gates above remain in force.

The earlier upstream audit records these **historical**, debug-signed artifacts:

| Upstream-reported artifact | Upstream-reported SHA-256 |
| --- | --- |
| `artifacts/app-debug.apk` | `08c354d993bb9fc454a7dc72ada84d6cec8c131f032609738b45f03bcf90e9ef` |
| `artifacts/theme-lab/app-debug.apk` | `4a3cdc47ae5d226050acfc7f7f493b944c9aff14f6ebfa61bee38d09c0d8f713` |

That record reports an alternate Android 36 / Kotlin / D8 debug build, APK v2/v3 signature checks, packaged provider/configuration/job/host checks, and coordinate/screen-time smoke checks. These reports are preserved for provenance; those artifacts and checks have **not** been reproduced or verified against this merged branch. Their embedded versions are not independently verified here. Rebuild the combined 1.7.0 source and inspect its resulting APK before making current-build claims. Historical APK checks do not establish that the new host-restore receiver or subsequent widget/control changes were compiled or tested.

`main` also adds the protected `WRITE_SECURE_SETTINGS` manifest declaration. It is inherited unchanged here, not a newly granted capability or permission bypass; source permission-equality results earlier in this audit describe the pre-merge branch check, not the combined manifest versus its original base.
