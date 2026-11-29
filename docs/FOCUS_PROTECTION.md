# Focus Protection (no accessibility service)

Focus Protection is LumaOS Pro's focus system: **Study, Work, Sleep and Custom
modes** with session timers, schedules, optional reminders, persistent
progress and history, plus the launcher-only **launch pause** for chosen apps.

It uses **no `AccessibilityService`**, no overlay, no device admin, no hidden
API and no background monitoring. It does not detect which app is in the
foreground, and it does not intercept or block other apps system-wide. This
document is the source of truth for that design; it replaces the former
`ACCESSIBILITY_DISCLOSURE.md` and `FOCUS_ENFORCEMENT.md`.

## 1. What each part does, honestly

| Part | What it does | What it does not do |
|---|---|---|
| **Sessions** (all modes) | A timer with start, pause, resume, end early and completion. Focused time excludes pauses. Finished sessions go into history. | Watch what you do during the session. |
| **Schedules** | Built-in modes reuse the existing context schedules (Study/Work/Sleep). A mode with "Start a session on schedule" starts a tracked session when its window opens and plans it to the window end. Custom modes have their own schedule. | Force anything on or off outside LumaOS Pro. |
| **Reminders** (optional, off by default) | Ongoing timer notice with Pause/Resume/End, break or check-in reminders every N focused minutes, a bedtime reminder before the Sleep schedule, and a completion notice. | Post anything when notifications are refused or off. |
| **Progress** | Today's focused time, completed sessions in the last 7 days, day streak, recent history (latest 60 sessions). | Upload or share anything. |
| **Usage summary** (optional, off by default) | With Usage Access granted, shows today's foreground time for the apps a mode plans around, read on demand while the Focus Protection screen is open. | Store the readings, run in the background, or block anything. |
| **Launch pause** (Work/Study) | Apps chosen per context show a pause screen when opened **from LumaOS Pro** (home, drawer, dock, search, folders), with emergency unlock. | Affect apps opened from notifications, Recents, other apps or another launcher. |

Mode behaviour:

- **Study** — configurable length (default 50 min), optional break reminders,
  progress and streak, and the existing in-launcher reduced distractions
  (Study context layout and launch pause).
- **Work** — custom schedule via the Work context schedule, optional session on
  schedule, check-in reminders, persistent progress.
- **Sleep** — scheduled on/off through the Sleep context schedule, optional
  bedtime reminder N minutes before, sleep sessions in history. No claim of
  controlling the device.
- **Custom** (up to 4) — user name, length, schedule, optional reminders, and a
  list of apps used **only** for planning and the optional usage summary.
  Custom modes never switch the launcher context and never pause app launches.

Starting a built-in session manually switches the launcher to that context
(manual override). Ending it resumes the schedule only if the override is still
the one the session set. A running session always wins over a scheduled one:
a window that opens during another session is skipped for that window, never
queued. `focusEnabled` (launch pause) is never changed by sessions.

## 2. Architecture

```
Settings ▸ Advanced ▸ Focus Protection (settings/FocusProtectionSection.kt)
        │  reuses SettingsScreen primitives, LumaGlassDialog, LumaTokens
        ▼
SettingsViewModel (focus API) ──► FocusSessionManager (focus/) ──► LumaPrefs (DataStore)
        │                              │   editFocus{}: one atomic edit per step
        │                              ├─► FocusPlanner.due / nextWakeAt  (pure)
        │                              ├─► FocusTransitions               (pure)
        │                              ├─► FocusNotifications (opt-in, permission-gated)
        │                              └─► AlarmManager: one inexact alarm, code 7615
        │
        ├─► FocusPermissions (pure decisions for both optional permissions)
        └─► FocusUsageAccess ─► UsageStatsManager.queryEvents (on demand only)
```

- **One store.** All state lives in the existing `LumaPrefs` DataStore. No new
  database, repository or preference file.
- **Timestamps, not timers.** A session stores its start, accumulated pause
  time, pause start and planned length. Elapsed and remaining time are derived
  from the wall clock, so process death, app updates and reboots lose nothing
  and need no service.
- **Idempotent evaluation.** `FocusSessionManager.evaluate` computes what is
  due (`FocusPlanner.due`), applies it in a single DataStore transaction
  (`LumaPrefs.editFocus` — completion and history append cannot be split by a
  crash), posts notices if allowed, then re-arms one alarm at
  `FocusPlanner.nextWakeAt`. Persisted markers (reminders sent, bedtime
  reminded-for, per-schedule window markers) make duplicate or late alarms
  harmless. A session completed late is recorded at its planned end moment.
- **When evaluation runs:** the alarm; any session command; app start and any
  change to planner inputs (LumaCore collector); boot, `TIME_SET` and
  `TIMEZONE_CHANGED` (existing `ContextBootReceiver`); and every time Settings
  resumes.
- **Time zones.** Session timing is absolute (epoch millis). Schedules are
  local wall-clock times, re-resolved in the current zone at every evaluation;
  DST gaps are handled.

## 3. Why AlarmManager and not WorkManager

The task brief allows WorkManager. It is not used because:

1. Only one future moment matters at a time (the earliest of session end,
   next reminder, bedtime reminder or schedule start), and it is recomputed
   from persisted state on every evaluation. A periodic or chained worker would
   add a scheduler, a database and minimum intervals without adding
   reliability.
2. The repository already uses exactly this pattern for context schedules
   (`ContextScheduleManager`), with the same boot and time-change receiver.
3. `androidx.work` is not a current dependency, and the build environment used
   for this change could not reach Maven to add and verify one.

The alarm is **inexact** (`setAndAllowWhileIdle`). No `SCHEDULE_EXACT_ALARM` or
`USE_EXACT_ALARM` permission is declared. Doze may deliver it late; that delays
only the *notice*, never the record (completion is timestamped at the planned
end). No foreground service is used.

## 4. Permissions

| Permission | Status | Used for |
|---|---|---|
| `BIND_ACCESSIBILITY_SERVICE` (service binding) | **Removed** with the service | — |
| `POST_NOTIFICATIONS` | Retained (already declared) | Optional reminders. Requested only when the user turns reminders on (Android 13+). Refusal leaves reminders off; sessions still run. Revocation turns reminders off and removes posted notices on next resume. |
| `PACKAGE_USAGE_STATS` | Retained (already declared for the Screen Time widget) | Optional usage summary. Explained in-app first; Settings opens only after the user chooses to. Enabled only if the user asked and granted. Revocation shows "Usage Access needed" and stops all reads. |
| `RECEIVE_BOOT_COMPLETED` | Retained (already declared) | Re-arming after reboot. |

No permission was added. The `uses-permission` set is identical to the
pre-migration manifest. The new `.focus.FocusAlarmReceiver` is
`exported="false"`.

## 5. Privacy

- Stored locally: mode settings, custom modes, the running session, up to 60
  history records, schedule markers and the two opt-in switches.
- In-app backup (`BackupCodec`) carries `focus_mode_config_*` and
  `focus_custom_modes` only. The running session, history, markers and the
  permission-dependent opt-ins are device-local.
- Usage readings are held in memory for display only.
- Nothing reads screen content, messages, notification content or keystrokes.
- On upgrade, `LumaPrefs.removeLegacyFocusAccessConsent()` deletes the three
  keys of the removed accessibility consent record.

## 6. Removed accessibility components

- `context/FocusAccessibilityService.kt`, `res/xml/focus_accessibility_config.xml`
  and the `<service>` declaration with `BIND_ACCESSIBILITY_SERVICE`.
- `context/FocusAccess.kt` (read `ENABLED_ACCESSIBILITY_SERVICES`).
- `context/FocusAccessConsent.kt`, `core/prefs/PrefsFocusAccessConsentStore.kt`.
- `context/FocusAccessDisclosureActivity.kt`, `FocusAccessDisclosureScreen.kt`
  and the activity declaration.
- `focus/FocusRestrictionActivity.kt` (started only by the service) and its
  declaration.
- The service-only parts of `FocusEnforcement` and `FocusInterventionGate`.
- The onboarding accessibility step, the Settings "Accessibility access" rows
  and every `focus_service_*`, `focus_access_*` and
  `onboarding_accessibility_*` string.
- Tests for those components.

Kept: `FocusSafety` (protected packages for the launch pause), emergency unlock,
the launcher's own launch pause (`ContextEngine.isRestricted` →
`HomeActivity` `FocusRestrictionView`), and view-level screen-reader support
(for example `View.sendAccessibilityEvent` in `FocusRestrictionView`), which is
ordinary TalkBack support and not an accessibility service.

## 7. Verification

- Source: `NoAccessibilityServiceTest` fails if any main source references
  `android.accessibilityservice`, the accessibility settings action,
  `ENABLED_ACCESSIBILITY_SERVICES`, `onAccessibilityEvent`,
  `performGlobalAction`, or if focus code references overlays, device policy or
  running-task APIs; it also checks the manifest and `res/xml`.
- Merged manifest: check the build output for `accessibility` (see §8).

## 8. Manual checks before release (device required)

Not performed as part of this change; no physical device was used.

- [ ] `aapt2 dump xmltree --file AndroidManifest.xml app-release.apk` (or the
      AAB's `base/manifest`) shows no `accessibility` string.
- [ ] Android Settings ▸ Accessibility lists no LumaOS service after upgrade.
- [ ] Start, pause, resume and end a Study session; force-stop the app
      mid-session and reopen: the timer is correct.
- [ ] Reboot during a session: it completes at the planned time (notice may be
      late under Doze) and appears once in history.
- [ ] Change the time zone with a Custom schedule set: the next start follows
      local time.
- [ ] Turn reminders on and refuse the Android 13 prompt: reminders stay off,
      sessions still work. Revoke notifications in Settings with reminders on:
      reminders turn off on return.
- [ ] Usage summary: the explanation shows before Settings opens; refusing
      leaves it off; revoking shows "Usage Access needed".
- [ ] Launch pause still pauses chosen apps opened from LumaOS Pro and still
      offers emergency unlock.
