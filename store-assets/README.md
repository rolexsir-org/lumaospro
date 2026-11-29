# LumaOS Pro Google Play listing artwork

- `lumaos-pro-play-icon-512.png` — 512 × 512 px listing icon, opaque square canvas.
- `lumaos-pro-feature-graphic-1024x500.png` — 1024 × 500 px feature graphic.
- The adjacent SVGs are editable source artwork; PNGs are raster exports.

These are brand assets, not screenshots of the running application. Capture real
screenshots from verified devices before creating the Play listing. Review the
artwork in Play Console's listing preview before submission. The new name and
artwork have not been trademark-, domain-, or Play-availability-cleared.

## Draft listing text (for publisher review — not submitted)

**Short description (≤ 80 chars):**
A glass-styled home screen with contexts, focus sessions and a private Vault.

**Long description (draft):**

LumaOS Pro is a home-screen launcher with a premium glass design, Living Icons,
themes and gestures. Your setup, settings and history stay on your device.

• Contexts — Work, Study, Personal and Sleep each get their own home screen,
  visible apps and optional Do Not Disturb, switched by you or on a schedule.
• Focus Protection — timed Study, Work, Sleep and custom sessions with pause and
  resume, schedules, optional break and bedtime reminders, and on-device
  progress and history. In Work and Study you can choose apps that show a pause
  screen when opened from LumaOS Pro. LumaOS Pro does not monitor or block apps
  opened any other way, and it uses no accessibility service.
• Optional usage summary — with Android's Usage Access, see how long the apps
  you plan around were open today. Off unless you turn it on.
• Widgets — clocks, calendar, weather, storage, screen time, music and battery.
• LumaOS Vault — encrypted private notes, files, photos and recordings.
• Control Centre — LumaOS Pro's own shade with notifications and quick controls.

No account, no ads, no analytics SDK.

## Play Console actions before submission (not done here)

- Accessibility: the app no longer declares an `AccessibilityService`. Remove
  any accessibility API declaration/justification from App content, and confirm
  the uploaded build's manifest has no `BIND_ACCESSIBILITY_SERVICE`.
- Sensitive permissions: `PACKAGE_USAGE_STATS` (Screen Time widget and the
  optional Focus usage summary; both explained in-app before Usage Access is
  opened) and the notification-listener binding (Music widget and shade) remain.
  No exact-alarm, overlay or device-admin permission is requested.
- Data safety: Focus Protection data (mode settings, custom modes, sessions and
  history) is stored on the device only and is not collected or shared; usage
  readings for the summary are processed on-device for display and not stored.
  Review the full form against `PRIVACY_POLICY_DRAFT.md`.
- Listing: use the draft above or equivalent; do not describe Focus Protection
  as blocking, locking or detecting apps system-wide.
- Publish the privacy policy at a stable URL after filling its placeholders.
