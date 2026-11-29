package com.lumaos.pro.launcher.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.context.ComponentKeySetCodec
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.FocusEnforcement
import com.lumaos.pro.launcher.context.ManualOverride
import com.lumaos.pro.launcher.context.ProfileSchedule
import com.lumaos.pro.launcher.controls.ShadeModeState
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.focus.ActiveFocusSession
import com.lumaos.pro.launcher.focus.CustomFocusMode
import com.lumaos.pro.launcher.focus.FocusCodec
import com.lumaos.pro.launcher.focus.FocusMode
import com.lumaos.pro.launcher.focus.FocusModeConfig
import com.lumaos.pro.launcher.focus.FocusMutableState
import com.lumaos.pro.launcher.focus.FocusPlannerState
import com.lumaos.pro.launcher.focus.FocusSessionRecord
import com.lumaos.pro.launcher.intelligence.ProfileId
import com.lumaos.pro.launcher.launcher.model.HomeLayoutCodec
import com.lumaos.pro.launcher.launcher.model.HomeLayoutOps
import com.lumaos.pro.launcher.launcher.model.GestureAction
import com.lumaos.pro.launcher.ui.ThemeMode
import com.lumaos.pro.launcher.ui.theme.Backdrop
import com.lumaos.pro.launcher.ui.theme.DarkWindow
import com.lumaos.pro.launcher.ui.theme.ExperienceProfile
import com.lumaos.pro.launcher.ui.theme.IconShape
import com.lumaos.pro.launcher.ui.theme.IconStyle
import com.lumaos.pro.launcher.ui.theme.LumaTokens
import com.lumaos.pro.launcher.ui.theme.ThemeId
import com.lumaos.pro.launcher.ui.theme.ThemePresets
import com.lumaos.pro.launcher.ui.theme.ThemeSettings
import com.lumaos.pro.launcher.ui.theme.ThemeSwitching
import com.lumaos.pro.launcher.ui.theme.TypeStyle
import com.lumaos.pro.launcher.core.apps.DrawerSort
import com.lumaos.pro.launcher.effects.EffectsPreference
import com.lumaos.pro.launcher.icons.LivingIconOverride
import com.lumaos.pro.launcher.icons.LivingIconOverridesCodec
import com.lumaos.pro.launcher.launcher.model.DockStyle
import com.lumaos.pro.launcher.launcher.model.DrawerPresentation
import com.lumaos.pro.launcher.launcher.model.HomePreset
import com.lumaos.pro.launcher.motion.MotionPreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * Recovery for a preferences file DataStore can no longer parse (interrupted
 * write, storage fault). Reads already degraded to defaults via `catch`, but
 * without a corruption handler every `edit` keeps throwing
 * CorruptionException — settings could never persist again and unguarded
 * write call sites could crash. The handler is only invoked on an actually
 * unparseable file (never on a healthy one), so no readable user data is
 * ever discarded by it; the alternative is a permanently read-only launcher.
 * Internal so the recovery test exercises exactly this handler.
 */
internal val lumaosPrefsCorruptionHandler = ReplaceFileCorruptionHandler {
    LumaLog.e("Preferences file was corrupt and has been reset to defaults", it)
    emptyPreferences()
}

private val Context.lumaosDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lumaos_settings",
    corruptionHandler = lumaosPrefsCorruptionHandler
)

/**
 * All LumaOS Pro settings, persisted locally with DataStore Preferences.
 *
 * DataStore is used rather than SharedPreferences because every read is a Flow:
 * the home screen and settings screens observe changes and stay consistent
 * without manual listeners or stale caches.
 *
 * Every read is wrapped with [catch] so that a corrupted preferences file
 * degrades to defaults instead of crashing the launcher at startup - a
 * launcher that will not start is an unrecoverable failure for the user.
 */
class LumaPrefs(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val GRID_ROWS = intPreferencesKey("grid_rows")
        val DRAWER_COLUMNS = intPreferencesKey("drawer_columns")
        val ICON_SIZE_DP = intPreferencesKey("icon_size_dp")
        val SHOW_LABELS = booleanPreferencesKey("show_labels")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val PROFILE_OVERRIDE = stringPreferencesKey("profile_override")
        val AUTO_OPTIMIZE = booleanPreferencesKey("auto_optimize")
        val HOME_LAYOUT = stringPreferencesKey("home_layout")
        val ACTIVE_CONTEXT_PROFILE = stringPreferencesKey("active_context_profile")
        val CONTEXT_NOTIFICATIONS_ENABLED = booleanPreferencesKey("context_notifications_enabled")
        val CONTEXT_NOTIFICATION_PROFILES = stringPreferencesKey("context_notification_profiles")
        val CONTEXT_DND_PROFILES = stringPreferencesKey("context_dnd_profiles")
        val CONTEXT_MANUAL_PROFILE = stringPreferencesKey("context_manual_profile")
        val CONTEXT_MANUAL_UNTIL = longPreferencesKey("context_manual_until")
        val FOCUS_UNLOCK_UNTIL = longPreferencesKey("focus_unlock_until")
        val FOCUS_UNLOCK_PROFILE = stringPreferencesKey("focus_unlock_profile")
        val FOCUS_UNLOCK_MINUTES = intPreferencesKey("focus_unlock_minutes")

        // Focus Protection sessions. The running session, its history and the
        // schedule/reminder markers are device-local activity data (never in
        // LumaOS Pro's backup export); mode settings and custom modes are
        // ordinary settings and are exported (see BackupCodec).
        val FOCUS_ACTIVE_SESSION = stringPreferencesKey("focus_active_session")
        val FOCUS_SESSION_HISTORY = stringPreferencesKey("focus_session_history")
        val FOCUS_SCHEDULE_MARKERS = stringPreferencesKey("focus_schedule_markers")
        val FOCUS_BEDTIME_REMINDED_FOR = longPreferencesKey("focus_bedtime_reminded_for")
        val FOCUS_CUSTOM_MODES = stringPreferencesKey("focus_custom_modes")
        val FOCUS_REMINDERS_ENABLED = booleanPreferencesKey("focus_reminders_enabled")
        val FOCUS_USAGE_SUMMARY_ENABLED = booleanPreferencesKey("focus_usage_summary_enabled")

        /**
         * Keys of the removed accessibility-service consent record (1.6.x and
         * earlier). Never read; deleted once by [removeLegacyFocusAccessConsent].
         */
        val LEGACY_FOCUS_ACCESS_CONSENT_KEYS: List<Preferences.Key<*>> = listOf(
            stringPreferencesKey("focus_access_consent_state"),
            intPreferencesKey("focus_access_consent_version"),
            longPreferencesKey("focus_access_consent_at")
        )
        val DND_MANAGED = booleanPreferencesKey("context_dnd_managed")
        val DND_RESTORE_FILTER = intPreferencesKey("context_dnd_restore_filter")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val WIDGETS_ENABLED = booleanPreferencesKey("widgets_enabled")
        val LAYOUT_SEEDED = booleanPreferencesKey("layout_seeded")
        val LAST_ACTION_AT = stringPreferencesKey("last_action_at")
        val EXPERIENCE_PROFILE = stringPreferencesKey("experience_profile")

        // Theme engine (0.2)
        val THEME_ID = stringPreferencesKey("theme_id")
        val THEME_SWITCHING = stringPreferencesKey("theme_switching")
        val THEME_LIGHT_ID = stringPreferencesKey("theme_light_id")
        val THEME_DARK_ID = stringPreferencesKey("theme_dark_id")
        val THEME_DARK_WINDOW = stringPreferencesKey("theme_dark_window")
        val ACCENT_OVERRIDE = intPreferencesKey("accent_override")
        val BACKGROUND_OVERRIDE = intPreferencesKey("background_override")
        val TYPOGRAPHY = stringPreferencesKey("typography")
        val ICON_SHAPE = stringPreferencesKey("icon_shape")
        val ICON_STYLE = stringPreferencesKey("icon_style")
        val ICON_PACK = stringPreferencesKey("icon_pack")
        val LIVING_ICONS_ENABLED = booleanPreferencesKey("living_icons_enabled")
        val LIVING_ICON_OVERRIDES = stringPreferencesKey("living_icon_overrides")
        val BACKDROP = stringPreferencesKey("backdrop")
        val DYNAMIC_WALLPAPER_COLORS = booleanPreferencesKey("dynamic_wallpaper_colors")
        val ACTIVE_WALLPAPER_ID = stringPreferencesKey("active_wallpaper_id")
        val ACTIVE_WALLPAPER_SYSTEM_ID = intPreferencesKey("active_wallpaper_system_id")
        val CACHED_WALLPAPER_SEEDS = stringPreferencesKey("cached_wallpaper_seeds")
        val CACHED_LUMA_PALETTE = stringPreferencesKey("cached_luma_palette")
        val NOTIFICATION_PROMPT_SHOWN = booleanPreferencesKey("notification_prompt_shown")
        val WALLPAPER_FAVORITES = stringSetPreferencesKey("wallpaper_favorites")
        val EFFECTS_PREF = stringPreferencesKey("effects_pref")
        val MOTION_PREF = stringPreferencesKey("motion_pref")
        val HOME_PRESET = stringPreferencesKey("home_preset")
        val DOCK_STYLE = stringPreferencesKey("dock_style")
        val DRAWER_SORT = stringPreferencesKey("drawer_sort")
        val DRAWER_PRESENTATION = stringPreferencesKey("drawer_presentation")
        val DRAWER_CATEGORIES = booleanPreferencesKey("drawer_categories")
        val SUGGESTIONS_ENABLED = booleanPreferencesKey("suggestions_enabled")
    }

    // --- Appearance -------------------------------------------------------

    val themeMode: Flow<ThemeMode> = read(Keys.THEME_MODE) { ThemeMode.SYSTEM.storageKey }
        .map { ThemeMode.fromStorageKey(it) }

    /**
     * Compatibility entry point used by the original settings screen. Keep the
     * 0.2 resolver in the same transaction: writing only theme_mode would leave
     * an explicit theme_id in force and make this visible control appear dead.
     */
    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { p ->
            p[Keys.THEME_MODE] = mode.storageKey
            when (mode) {
                ThemeMode.SYSTEM -> p[Keys.THEME_SWITCHING] = ThemeSwitching.SYSTEM.storageKey
                ThemeMode.LIGHT, ThemeMode.DARK -> {
                    val pairKey = if (mode == ThemeMode.LIGHT) Keys.THEME_LIGHT_ID else Keys.THEME_DARK_ID
                    val fallback = if (mode == ThemeMode.LIGHT) ThemePresets.DEFAULT_LIGHT else ThemePresets.DEFAULT_DARK
                    val id = ThemeId.fromStorageKey(p[pairKey]) ?: fallback
                    p[Keys.THEME_ID] = id.storageKey
                    p[Keys.THEME_SWITCHING] = ThemeSwitching.FIXED.storageKey
                }
            }
        }
    }

    val gridColumns: Flow<Int> = read(Keys.GRID_COLUMNS) { DEFAULT_GRID_COLUMNS }
    suspend fun setGridColumns(value: Int) = write(Keys.GRID_COLUMNS, value.coerceIn(3, 7))

    val gridRows: Flow<Int> = read(Keys.GRID_ROWS) { DEFAULT_GRID_ROWS }
    suspend fun setGridRows(value: Int) = write(Keys.GRID_ROWS, value.coerceIn(3, 8))

    val drawerColumns: Flow<Int> = read(Keys.DRAWER_COLUMNS) { DEFAULT_DRAWER_COLUMNS }
    suspend fun setDrawerColumns(value: Int) = write(Keys.DRAWER_COLUMNS, value.coerceIn(3, 7))

    val iconSizeDp: Flow<Int> = read(Keys.ICON_SIZE_DP) { DEFAULT_ICON_SIZE_DP }
    suspend fun setIconSizeDp(value: Int) = write(Keys.ICON_SIZE_DP, value.coerceIn(36, 72))

    val showLabels: Flow<Boolean> = read(Keys.SHOW_LABELS) { true }
    suspend fun setShowLabels(value: Boolean) = write(Keys.SHOW_LABELS, value)

    /**
     * Accessibility text scale, 1.0 = normal. Applied to launcher labels only;
     * it cannot change system font size (that is a Settings secure value).
     */
    val textScale: Flow<Float> = read(Keys.TEXT_SCALE) { 1.0f }
    suspend fun setTextScale(value: Float) = write(Keys.TEXT_SCALE, value.coerceIn(0.85f, 1.6f))

    // --- Theme engine -------------------------------------------------------

    /**
     * The full appearance configuration, read in one pass over the snapshot.
     *
     * Users of 0.1 had only a light/dark/system switch. Explicit legacy light
     * and dark choices keep their familiar presets; new installs follow the
     * system and use the Signature (dark) / Zen (light) pair as the dark and
     * light anchors of the single Luma Glass identity. Preset storage keys stay
     * stable, so nothing is rewritten on upgrade.
     */
    val themeSettings: Flow<ThemeSettings> = dataStore.data
        .catch { e ->
            if (e is IOException) {
                LumaLog.e("Preferences read failed, falling back to defaults", e)
                emit(emptyPreferences())
            } else throw e
        }
        .map { p -> themeSettingsFrom(p) }

    private fun themeSettingsFrom(p: Preferences): ThemeSettings {
        val legacy = p[Keys.THEME_MODE]?.let { ThemeMode.fromStorageKey(it) }
        val explicitId = ThemeId.fromStorageKey(p[Keys.THEME_ID])
        val switching = ThemeSwitching.fromStorageKey(p[Keys.THEME_SWITCHING]) ?: when {
            explicitId != null -> ThemeSwitching.FIXED
            legacy == ThemeMode.LIGHT || legacy == ThemeMode.DARK -> ThemeSwitching.FIXED
            else -> ThemeSwitching.SYSTEM
        }
        val themeId = explicitId ?: when (legacy) {
            ThemeMode.LIGHT -> ThemeId.PORCELAIN
            ThemeMode.DARK -> ThemeId.SIGNATURE
            else -> ThemeId.SIGNATURE
        }
        val profileThemes = ContextProfile.entries.mapNotNull { profile ->
            ThemeId.fromStorageKey(p[profileThemeKey(profile)])?.let { profile to it }
        }.toMap()
        return ThemeSettings(
            themeId = themeId,
            switching = switching,
            lightThemeId = ThemeId.fromStorageKey(p[Keys.THEME_LIGHT_ID]) ?: ThemePresets.DEFAULT_LIGHT,
            darkThemeId = ThemeId.fromStorageKey(p[Keys.THEME_DARK_ID]) ?: ThemePresets.DEFAULT_DARK,
            darkWindow = DarkWindow.decode(p[Keys.THEME_DARK_WINDOW]),
            accentOverride = p[Keys.ACCENT_OVERRIDE],
            backgroundOverride = p[Keys.BACKGROUND_OVERRIDE],
            typography = TypeStyle.fromStorageKey(p[Keys.TYPOGRAPHY]),
            iconShape = IconShape.fromStorageKey(p[Keys.ICON_SHAPE]),
            iconStyle = IconStyle.fromStorageKey(p[Keys.ICON_STYLE]),
            // Missing legacy values keep the existing wallpaper default. An explicit
            // "theme default" needs its own stored value so it survives a reload.
            backdrop = when (val raw = p[Keys.BACKDROP]) {
                BACKDROP_THEME_DEFAULT -> null
                else -> Backdrop.fromStorageKey(raw) ?: Backdrop.WALLPAPER
            },
            profileThemes = profileThemes,
            dynamicWallpaperColors = p[Keys.DYNAMIC_WALLPAPER_COLORS] ?: false
        )
    }

    /**
     * Writes a complete [ThemeSettings] atomically (Studio "Apply"). The legacy
     * light/dark key is kept in step so 0.1-era readers stay coherent.
     */
    suspend fun applyThemeSettings(settings: ThemeSettings) {
        dataStore.edit { p -> putThemeSettings(p, settings) }
    }

    /** Wallpaper Studio changes only the explicitly selected appearance field. */
    suspend fun showSystemWallpaperOnHome() = write(Keys.BACKDROP, Backdrop.WALLPAPER.storageKey)

    suspend fun setWallpaperAccent(color: Int) = write(Keys.ACCENT_OVERRIDE, color)

    suspend fun setDynamicWallpaperColors(enabled: Boolean) {
        dataStore.edit { p -> putOrRemove(p, Keys.DYNAMIC_WALLPAPER_COLORS, true.takeIf { enabled }) }
    }

    /** Active Wallpaper Studio entry ID (`art:...` or `photo:...`), or null when following system/theme default. */
    val activeWallpaperId: Flow<String?> = readNullable(Keys.ACTIVE_WALLPAPER_ID)

    /** Platform `WallpaperManager.getWallpaperId(FLAG_SYSTEM)` recorded when Luma applied [activeWallpaperId]. */
    val activeWallpaperSystemId: Flow<Int?> = readNullable(Keys.ACTIVE_WALLPAPER_SYSTEM_ID)

    /** Cached optical [com.lumaos.pro.launcher.ui.theme.WallpaperSeeds] string for instant cold-start palette resolution. */
    val cachedWallpaperSeedsRaw: Flow<String?> = readNullable(Keys.CACHED_WALLPAPER_SEEDS)

    suspend fun setCachedWallpaperSeedsRaw(encoded: String?) {
        dataStore.edit { p -> putOrRemove(p, Keys.CACHED_WALLPAPER_SEEDS, encoded?.takeIf { it.isNotBlank() }) }
    }

    /** Cached [com.lumaos.pro.launcher.ui.theme.LumaWallpaperPalette] string for zero-flash cold starts. */
    val cachedLumaPaletteRaw: Flow<String?> = readNullable(Keys.CACHED_LUMA_PALETTE)

    suspend fun setCachedLumaPaletteRaw(encoded: String?) {
        dataStore.edit { p -> putOrRemove(p, Keys.CACHED_LUMA_PALETTE, encoded?.takeIf { it.isNotBlank() }) }
    }

    /** Tracks whether the single optional notification-access bottom sheet has been shown once. */
    val notificationPromptShown: Flow<Boolean> = read(Keys.NOTIFICATION_PROMPT_SHOWN) { false }

    suspend fun isNotificationPromptShownOnce(): Boolean = notificationPromptShown.first()

    suspend fun setNotificationPromptShown(shown: Boolean) = write(Keys.NOTIFICATION_PROMPT_SHOWN, shown)

    /**
     * Records an applied Wallpaper Studio selection and optionally switches the
     * Home backdrop and dynamic wallpaper theming in one atomic transaction.
     */
    suspend fun recordAppliedWallpaper(
        wallpaperId: String?,
        systemWallpaperId: Int? = null,
        backdrop: Backdrop? = null,
        enableDynamicColors: Boolean? = null
    ) {
        dataStore.edit { p ->
            putOrRemove(p, Keys.ACTIVE_WALLPAPER_ID, wallpaperId?.takeIf { it.isNotBlank() })
            putOrRemove(p, Keys.ACTIVE_WALLPAPER_SYSTEM_ID, systemWallpaperId)
            if (backdrop != null) {
                p[Keys.BACKDROP] = backdrop.storageKey
            }
            if (enableDynamicColors != null) {
                putOrRemove(p, Keys.DYNAMIC_WALLPAPER_COLORS, true.takeIf { enableDynamicColors })
                if (enableDynamicColors) {
                    p.remove(Keys.ACCENT_OVERRIDE)
                    p.remove(Keys.BACKGROUND_OVERRIDE)
                }
            }
        }
    }

    suspend fun clearActiveWallpaperIfMatches(wallpaperId: String) {
        dataStore.edit { p ->
            if (p[Keys.ACTIVE_WALLPAPER_ID] == wallpaperId) {
                p.remove(Keys.ACTIVE_WALLPAPER_ID)
                p.remove(Keys.ACTIVE_WALLPAPER_SYSTEM_ID)
            }
        }
    }

    val wallpaperFavorites: Flow<Set<String>> = read(Keys.WALLPAPER_FAVORITES) { emptySet() }
        .map { it.toSet() }

    /** Atomic set edit; concurrent favorite changes cannot overwrite each other. */
    suspend fun setWallpaperFavorite(id: String, favorite: Boolean) {
        require(id.length in 1..160)
        dataStore.edit { p ->
            val next = p[Keys.WALLPAPER_FAVORITES].orEmpty().toMutableSet()
            if (favorite) next.add(id) else next.remove(id)
            p[Keys.WALLPAPER_FAVORITES] = next
        }
    }

    private fun putThemeSettings(p: MutablePreferences, settings: ThemeSettings) {
        p[Keys.THEME_ID] = settings.themeId.storageKey
        p[Keys.THEME_SWITCHING] = settings.switching.storageKey
        p[Keys.THEME_LIGHT_ID] = settings.lightThemeId.storageKey
        p[Keys.THEME_DARK_ID] = settings.darkThemeId.storageKey
        p[Keys.THEME_DARK_WINDOW] = settings.darkWindow.encode()
        putOrRemove(p, Keys.ACCENT_OVERRIDE, settings.accentOverride)
        putOrRemove(p, Keys.BACKGROUND_OVERRIDE, settings.backgroundOverride)
        putOrRemove(p, Keys.TYPOGRAPHY, settings.typography?.storageKey)
        putOrRemove(p, Keys.ICON_SHAPE, settings.iconShape?.storageKey)
        putOrRemove(p, Keys.ICON_STYLE, settings.iconStyle?.storageKey)
        p[Keys.BACKDROP] = settings.backdrop?.storageKey ?: BACKDROP_THEME_DEFAULT
        putOrRemove(p, Keys.DYNAMIC_WALLPAPER_COLORS, true.takeIf { settings.dynamicWallpaperColors })
        for (profile in ContextProfile.entries) {
            putOrRemove(p, profileThemeKey(profile), settings.profileThemes[profile]?.storageKey)
        }
        p[Keys.THEME_MODE] = when (settings.switching) {
            ThemeSwitching.SYSTEM, ThemeSwitching.SCHEDULE -> ThemeMode.SYSTEM.storageKey
            // Any light preset (Ivory, Zen, ...) maps to the legacy LIGHT value,
            // not only the historic porcelain key.
            ThemeSwitching.FIXED -> if (!ThemePresets.of(settings.themeId).dark) ThemeMode.LIGHT.storageKey
            else ThemeMode.DARK.storageKey
        }
    }

    /**
     * Commits the whole Studio draft as one DataStore transaction. A colour-only
     * edit must not reset a manually chosen row count. Changing the layout preset
     * still adopts its documented default rows, just like setHomePreset().
     */
    suspend fun applyStudioSettings(
        theme: ThemeSettings,
        iconPack: String?,
        homePreset: HomePreset,
        dockStyle: DockStyle?,
        effects: EffectsPreference,
        motion: MotionPreference,
        livingIconsEnabled: Boolean? = null
    ) {
        dataStore.edit { p ->
            val previousPreset = HomePreset.fromStorageKey(p[Keys.HOME_PRESET])
            putThemeSettings(p, theme)
            putOrRemove(p, Keys.ICON_PACK, iconPack?.takeIf { it.isNotBlank() })
            if (livingIconsEnabled != null) {
                p[Keys.LIVING_ICONS_ENABLED] = livingIconsEnabled
            }
            if (previousPreset != homePreset) {
                p[Keys.HOME_PRESET] = homePreset.storageKey
                p[Keys.GRID_ROWS] = homePreset.defaultRows
            }
            putOrRemove(p, Keys.DOCK_STYLE, dockStyle?.storageKey)
            p[Keys.EFFECTS_PREF] = effects.storageKey
            p[Keys.MOTION_PREF] = motion.storageKey
        }
    }

    /** Apply a coordinated look without replacing saved rows, layouts or widgets. */
    suspend fun applyExperienceProfile(profile: ExperienceProfile) {
        dataStore.edit { p -> putExperienceProfile(p, profile) }
    }

    /**
     * Applies the complete v3.2 launcher effects package for [themeId] in one
     * atomic DataStore transaction: composition preset, dock style, backdrop,
     * blur/effects tier, motion identity, icon treatment, and Living Icons mode.
     */
    suspend fun applyThemePackage(themeId: ThemeId) {
        val pkg = com.lumaos.pro.launcher.ui.theme.ThemeLauncherPackage.forTheme(themeId)
        dataStore.edit { p ->
            val currentTheme = themeSettingsFrom(p)
            putThemeSettings(p, pkg.toThemeSettings(currentTheme))
            p[Keys.HOME_PRESET] = pkg.preset.storageKey
            p[Keys.GRID_ROWS] = pkg.preset.defaultRows
            p[Keys.DOCK_STYLE] = pkg.dockStyle.storageKey
            p[Keys.EFFECTS_PREF] = pkg.effects.storageKey
            p[Keys.MOTION_PREF] = pkg.motion.storageKey
            p[Keys.LIVING_ICONS_ENABLED] = pkg.livingIcons
        }
    }

    /**
     * Seed Liquid only on a genuinely unconfigured installation. Onboarding can
     * be recreated or shown after a restore, so it must not reapply defaults over
     * an existing appearance merely because it was opened again.
     */
    suspend fun initializeDefaultExperienceIfUnconfigured() {
        dataStore.edit { p ->
            val appearanceKeys = listOf(
                Keys.EXPERIENCE_PROFILE, Keys.THEME_MODE, Keys.THEME_ID, Keys.THEME_SWITCHING,
                Keys.THEME_LIGHT_ID, Keys.THEME_DARK_ID, Keys.THEME_DARK_WINDOW,
                Keys.ACCENT_OVERRIDE, Keys.BACKGROUND_OVERRIDE, Keys.TYPOGRAPHY,
                Keys.ICON_SHAPE, Keys.ICON_STYLE, Keys.ICON_PACK,
                Keys.LIVING_ICONS_ENABLED, Keys.LIVING_ICON_OVERRIDES, Keys.BACKDROP,
                Keys.DYNAMIC_WALLPAPER_COLORS, Keys.ACTIVE_WALLPAPER_ID,
                Keys.HOME_PRESET, Keys.DOCK_STYLE, Keys.EFFECTS_PREF, Keys.MOTION_PREF,
                Keys.GRID_COLUMNS, Keys.GRID_ROWS, Keys.DRAWER_COLUMNS, Keys.ICON_SIZE_DP,
                Keys.SHOW_LABELS, Keys.TEXT_SCALE, Keys.HOME_LAYOUT, Keys.LAYOUT_SEEDED
            )
            val configured = appearanceKeys.any { it in p.asMap() } ||
                ContextProfile.entries.any { p[profileThemeKey(it)] != null }
            if (!configured) putExperienceProfile(p, ExperienceProfile.DEFAULT)
        }
    }

    private fun putExperienceProfile(p: MutablePreferences, profile: ExperienceProfile) {
        putThemeSettings(p, profile.themeSettings(themeSettingsFrom(p)))
        p[Keys.HOME_PRESET] = profile.preset.storageKey
        // Only seed a row count when the user has never chosen one.
        if (p[Keys.GRID_ROWS] == null) p[Keys.GRID_ROWS] = profile.preset.defaultRows
        p[Keys.DOCK_STYLE] = profile.dock.storageKey
        p[Keys.EFFECTS_PREF] = profile.effects.storageKey
        p[Keys.MOTION_PREF] = profile.motion.storageKey
        p[Keys.EXPERIENCE_PROFILE] = profile.storageKey
    }

    suspend fun setProfileTheme(profile: ContextProfile, id: ThemeId?) {
        dataStore.edit { p -> putOrRemove(p, profileThemeKey(profile), id?.storageKey) }
    }

    /** Installed icon pack package, or null for the apps' own icons. */
    val iconPack: Flow<String?> = readNullable(Keys.ICON_PACK)
    suspend fun setIconPack(packageName: String?) {
        dataStore.edit { p -> putOrRemove(p, Keys.ICON_PACK, packageName?.takeIf { it.isNotBlank() }) }
    }

    /** Whether bundled LumaOS Pro Living Icons are enabled across launcher surfaces. */
    val livingIconsEnabled: Flow<Boolean> = read(Keys.LIVING_ICONS_ENABLED) { true }
    suspend fun setLivingIconsEnabled(enabled: Boolean) = write(Keys.LIVING_ICONS_ENABLED, enabled)

    /** Per-component user overrides (custom Living Icon assignment or forced system icon). */
    val livingIconOverrides: Flow<Map<ComponentKey, LivingIconOverride>> =
        readNullable(Keys.LIVING_ICON_OVERRIDES).map { LivingIconOverridesCodec.decode(it) }

    suspend fun setLivingIconOverride(key: ComponentKey, override: LivingIconOverride?) {
        dataStore.edit { p ->
            val updated = LivingIconOverridesCodec.decode(p[Keys.LIVING_ICON_OVERRIDES]).toMutableMap()
            if (override == null) updated.remove(key) else updated[key] = override
            val encoded = LivingIconOverridesCodec.encode(updated)
            putOrRemove(p, Keys.LIVING_ICON_OVERRIDES, encoded.takeIf { it.isNotEmpty() })
        }
    }

    suspend fun clearLivingIconOverrides() {
        dataStore.edit { p -> p.remove(Keys.LIVING_ICON_OVERRIDES) }
    }

    val effectsPreference: Flow<EffectsPreference> = readNullable(Keys.EFFECTS_PREF)
        .map { EffectsPreference.fromStorageKey(it) }
    suspend fun setEffectsPreference(value: EffectsPreference) = write(Keys.EFFECTS_PREF, value.storageKey)

    val motionPreference: Flow<MotionPreference> = readNullable(Keys.MOTION_PREF)
        .map { MotionPreference.fromStorageKey(it) }
    suspend fun setMotionPreference(value: MotionPreference) = write(Keys.MOTION_PREF, value.storageKey)

    // --- Home composition --------------------------------------------------

    val homePreset: Flow<HomePreset> = readNullable(Keys.HOME_PRESET).map { HomePreset.fromStorageKey(it) }

    /** Selecting a preset also adopts its row count; rows stay adjustable afterwards. */
    suspend fun setHomePreset(preset: HomePreset) {
        dataStore.edit { p ->
            p[Keys.HOME_PRESET] = preset.storageKey
            p[Keys.GRID_ROWS] = preset.defaultRows
            p.remove(Keys.DOCK_STYLE)
        }
    }

    /** Null means "use the preset's dock style". */
    val dockStyleOverride: Flow<DockStyle?> = readNullable(Keys.DOCK_STYLE).map { DockStyle.fromStorageKey(it) }
    suspend fun setDockStyle(style: DockStyle?) {
        dataStore.edit { p -> putOrRemove(p, Keys.DOCK_STYLE, style?.storageKey) }
    }

    // --- Drawer & privacy ----------------------------------------------------

    val drawerSort: Flow<DrawerSort> = readNullable(Keys.DRAWER_SORT).map { DrawerSort.fromStorageKey(it) }
    suspend fun setDrawerSort(value: DrawerSort) = write(Keys.DRAWER_SORT, value.storageKey)

    /** List is the efficient default; the original grid remains fully supported. */
    val drawerPresentation: Flow<DrawerPresentation> = readNullable(Keys.DRAWER_PRESENTATION)
        .map { DrawerPresentation.fromStorageKey(it) ?: DrawerPresentation.LIST }
    suspend fun setDrawerPresentation(value: DrawerPresentation) =
        write(Keys.DRAWER_PRESENTATION, value.storageKey)

    val drawerCategoriesEnabled: Flow<Boolean> = read(Keys.DRAWER_CATEGORIES) { true }
    suspend fun setDrawerCategoriesEnabled(value: Boolean) = write(Keys.DRAWER_CATEGORIES, value)

    /**
     * Whether LumaOS Pro learns from launches made through it (frequent/recent
     * rows, suggestions, smart folders). History never leaves the device.
     */
    val suggestionsEnabled: Flow<Boolean> = read(Keys.SUGGESTIONS_ENABLED) { true }
    suspend fun setSuggestionsEnabled(value: Boolean) = write(Keys.SUGGESTIONS_ENABLED, value)

    // --- Backup -----------------------------------------------------------

    /** Every stored value keyed by preference name (the backup codec filters it). */
    suspend fun snapshotForBackup(): Map<String, Any> =
        dataStore.data.first().asMap().mapKeys { it.key.name }

    /**
     * Restores [values] (already validated by BackupCodec): known keys absent
     * from the backup are cleared so the result matches the backup exactly,
     * while device-local state (DND bookkeeping, optimizer timestamps) is kept.
     */
    suspend fun restoreFromBackup(values: Map<String, Any>, isRestorable: (String) -> Boolean) {
        dataStore.edit { p ->
            // Restoring a policy is not evidence of a running session on this device.
            p.remove(longPreferencesKey("context_active_since"))
            ContextProfile.entries.forEach { profile ->
                p.remove(longPreferencesKey("focus_session_since_${profile.name.lowercase()}"))
            }
            for (key in p.asMap().keys.toList()) {
                if (!isRestorable(key.name) || key.name in values) continue
                // A private photo selection is device-local and intentionally excluded
                // from backups; keep it unless the backup explicitly restores a bundled art ID.
                // The shared selection and every per-context override get the same
                // treatment: without the second clause a context's own photo
                // wallpaper would be silently wiped by any restore.
                if (key == Keys.ACTIVE_WALLPAPER_ID && (p[Keys.ACTIVE_WALLPAPER_ID]?.startsWith("photo:") == true)) {
                    continue
                }
                if (key.name.startsWith("context_wallpaper_") &&
                    p[stringPreferencesKey(key.name)]?.startsWith("photo:") == true
                ) {
                    continue
                }
                p.remove(key)
            }
            for ((name, value) in values) {
                when (value) {
                    is String -> p[stringPreferencesKey(name)] = value
                    is Int -> p[intPreferencesKey(name)] = value
                    is Long -> p[longPreferencesKey(name)] = value
                    is Boolean -> p[booleanPreferencesKey(name)] = value
                    is Float -> p[floatPreferencesKey(name)] = value
                }
            }
        }
    }

    private fun <T> putOrRemove(p: MutablePreferences, key: Preferences.Key<T>, value: T?) {
        if (value == null) p.remove(key) else p[key] = value
    }

    private fun profileThemeKey(profile: ContextProfile) =
        stringPreferencesKey("profile_theme_${profile.name.lowercase()}")

    // --- Performance ------------------------------------------------------

    /** Null means "choose automatically from device capability". */
    val profileOverride: Flow<ProfileId?> = readNullable(Keys.PROFILE_OVERRIDE)
        .map { raw -> raw?.let { runCatching { ProfileId.valueOf(it) }.getOrNull() } }

    suspend fun setProfileOverride(id: ProfileId?) {
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.PROFILE_OVERRIDE)
            else prefs[Keys.PROFILE_OVERRIDE] = id.name
        }
    }

    val autoOptimize: Flow<Boolean> = read(Keys.AUTO_OPTIMIZE) { true }
    suspend fun setAutoOptimize(value: Boolean) = write(Keys.AUTO_OPTIMIZE, value)

    // --- Layout & gestures ------------------------------------------------

    val homeLayoutRaw: Flow<String?> = readNullable(Keys.HOME_LAYOUT)
    suspend fun setHomeLayoutRaw(value: String) = write(Keys.HOME_LAYOUT, value)

    /** Existing layout remains the fallback for profiles not customized yet. */
    fun homeLayoutRaw(profile: ContextProfile): Flow<String?> = readNullable(profileLayoutKey(profile))
        .map { saved -> saved ?: homeLayoutRaw.first() }

    suspend fun setHomeLayoutRaw(profile: ContextProfile, value: String) =
        write(profileLayoutKey(profile), value)

    /**
     * Raw, single-snapshot read for layout safety checks; IO errors propagate.
     * Order is the base layout, known profiles in enum order, then future keys.
     */
    suspend fun allHomeLayoutsRaw(): List<String?> {
        val stored = dataStore.data.first()
        val known = listOf(Keys.HOME_LAYOUT) + ContextProfile.entries.map(::profileLayoutKey)
        val names = known.mapTo(HashSet()) { it.name }
        // A future or damaged profile key must not be overlooked on downgrade.
        // A non-string value is represented as an uncertain (blank) layout.
        val extra = stored.asMap().filterKeys { it.name.startsWith("home_layout_") && it.name !in names }
            .values.map { it as? String ?: "" }
        return known.map { stored[it] } + extra
    }

    /** Restore all stored layouts atomically, preserving unknown/corrupt records byte-for-byte. */
    suspend fun remapRestoredWidgetIds(mapping: Map<Int, Int>) {
        if (mapping.isEmpty() || mapping.any { it.key <= 0 || it.value <= 0 }) return
        dataStore.edit { values ->
            val keys = listOf(Keys.HOME_LAYOUT) + ContextProfile.entries.map(::profileLayoutKey)
            for (key in keys) {
                val raw = values[key] ?: continue
                if (!HomeLayoutCodec.canSafelyRewrite(raw)) {
                    LumaLog.w("Widget restore skipped: a saved layout needs recovery")
                    continue
                }
                val current = HomeLayoutCodec.decode(raw)
                val restored = HomeLayoutOps.remapWidgetIds(current, mapping)
                if (restored != current) values[key] = HomeLayoutCodec.encode(restored)
            }
        }
    }

    /**
     * Compare the effective layout inside the same transaction that writes it.
     * A null profile addresses the legacy/base layout; a profile compares its
     * own value or its base fallback. Used only for automatic maintenance.
     */
    suspend fun setHomeLayoutRawIfUnchanged(profile: ContextProfile?, expected: String?, value: String): Boolean {
        var written = false
        dataStore.edit { p ->
            val key = profile?.let(::profileLayoutKey) ?: Keys.HOME_LAYOUT
            val current = if (profile == null) p[key] else p[key] ?: p[Keys.HOME_LAYOUT]
            if (current == expected) {
                p[key] = value
                written = true
            }
        }
        return written
    }

    val activeContextProfile: Flow<ContextProfile> =
        read(Keys.ACTIVE_CONTEXT_PROFILE) { ContextProfile.PERSONAL.name }
            .map { ContextProfile.parse(it) ?: ContextProfile.PERSONAL }

    suspend fun setActiveContextProfile(profile: ContextProfile) {
        dataStore.edit { values ->
            val previous = ContextProfile.parse(values[Keys.ACTIVE_CONTEXT_PROFILE])
            if (previous != profile) values[longPreferencesKey("context_active_since")] = System.currentTimeMillis()
            values[Keys.ACTIVE_CONTEXT_PROFILE] = profile.name
        }
    }

    /** Notifications here mean LumaOS Pro's opt-in context-change alerts, not control of other apps. */
    val contextNotificationsEnabled: Flow<Boolean> = read(Keys.CONTEXT_NOTIFICATIONS_ENABLED) { false }
    suspend fun setContextNotificationsEnabled(enabled: Boolean) = write(Keys.CONTEXT_NOTIFICATIONS_ENABLED, enabled)

    val contextNotificationProfiles: Flow<Set<ContextProfile>> = profileSet(Keys.CONTEXT_NOTIFICATION_PROFILES)
    suspend fun setContextNotificationEnabled(profile: ContextProfile, enabled: Boolean) =
        editProfileSet(Keys.CONTEXT_NOTIFICATION_PROFILES, profile, enabled)

    val contextDndProfiles: Flow<Set<ContextProfile>> = profileSet(Keys.CONTEXT_DND_PROFILES)
    suspend fun setContextDndEnabled(profile: ContextProfile, enabled: Boolean) =
        editProfileSet(Keys.CONTEXT_DND_PROFILES, profile, enabled)

    val contextDndManaged: Flow<Boolean> = read(Keys.DND_MANAGED) { false }
    suspend fun setContextDndManaged(value: Boolean) = write(Keys.DND_MANAGED, value)
    val contextDndRestoreFilter: Flow<Int> = read(Keys.DND_RESTORE_FILTER) { android.app.NotificationManager.INTERRUPTION_FILTER_ALL }
    suspend fun setContextDndRestoreFilter(value: Int) = write(Keys.DND_RESTORE_FILTER, value)

    private fun profileSet(key: Preferences.Key<String>): Flow<Set<ContextProfile>> =
        read(key) { "" }.map { raw -> raw.split(',').mapNotNull { ContextProfile.parse(it) }.toSet() }

    private suspend fun editProfileSet(key: Preferences.Key<String>, profile: ContextProfile, enabled: Boolean) {
        dataStore.edit { values ->
            val profiles = values[key].orEmpty().split(',').mapNotNull { ContextProfile.parse(it) }.toMutableSet()
            if (enabled) profiles.add(profile) else profiles.remove(profile)
            values[key] = profiles.map { it.name }.sorted().joinToString(",")
        }
    }

    fun profileSchedule(profile: ContextProfile): Flow<ProfileSchedule> =
        readNullable(scheduleKey(profile)).map { ProfileSchedule.decode(it, ProfileSchedule.defaults(profile)) }

    val profileSchedules: Flow<Map<ContextProfile, ProfileSchedule>> = kotlinx.coroutines.flow.combine(
        ContextProfile.entries.map { profileSchedule(it) }
    ) { schedules ->
        ContextProfile.entries.mapIndexed { index, profile -> profile to schedules[index] }.toMap()
    }

    suspend fun setProfileSchedule(profile: ContextProfile, schedule: ProfileSchedule) =
        write(scheduleKey(profile), ProfileSchedule.encode(schedule))

    /**
     * The pre-Vault hidden-app list, exactly as stored.
     *
     * Read-only, and read only by the one-time migration into the Vault: hiding is
     * owned by the Vault now, so nothing writes this key any more. It is kept (and
     * never cleared) so an interrupted or failed import can be retried, and so a
     * downgrade to an older build still finds the user's selection.
     */
    fun hiddenAppsRaw(profile: ContextProfile): Flow<String> = read(hiddenAppsKey(profile)) { "" }


    /** Explicit favourites for the vertical/grid drawer, independent per context. */
    fun pinnedApps(profile: ContextProfile): Flow<List<ComponentKey>> =
        readNullable(pinnedAppsKey(profile)).map { raw ->
            raw.orEmpty().split('|').mapNotNullTo(mutableListOf()) { ComponentKey.parse(it) }.distinct()
        }

    suspend fun setAppPinned(profile: ContextProfile, key: ComponentKey, pinned: Boolean) {
        dataStore.edit { prefs ->
            val prefKey = pinnedAppsKey(profile)
            val current = prefs[prefKey].orEmpty().split('|')
                .mapNotNullTo(mutableListOf()) { ComponentKey.parse(it) }.distinct().toMutableList()
            current.remove(key)
            if (pinned) current.add(key)
            putOrRemove(prefs, prefKey, current.takeIf { it.isNotEmpty() }?.joinToString("|") { it.serialize() })
        }
    }

    private fun profileLayoutKey(profile: ContextProfile) = stringPreferencesKey("home_layout_${profile.name.lowercase()}")
    private fun scheduleKey(profile: ContextProfile) = stringPreferencesKey("schedule_${profile.name.lowercase()}")
    private fun hiddenAppsKey(profile: ContextProfile) = stringPreferencesKey("hidden_apps_${profile.name.lowercase()}")
    private fun pinnedAppsKey(profile: ContextProfile) = stringPreferencesKey("pinned_apps_${profile.name.lowercase()}")
    private fun lastPageKey(profile: ContextProfile) = intPreferencesKey("last_page_${profile.name.lowercase()}")
    private fun drawerHiddenKey(profile: ContextProfile) = stringPreferencesKey("drawer_hidden_${profile.name.lowercase()}")
    private fun focusEnabledKey(profile: ContextProfile) = booleanPreferencesKey("focus_enabled_${profile.name.lowercase()}")
    private fun focusRestrictedKey(profile: ContextProfile) = stringPreferencesKey("focus_restricted_${profile.name.lowercase()}")
    // context_wallpaper_*, not wallpaper_*: the shared favorites set lives at
    // wallpaper_favorites, and a wallpaper_ backup prefix would wrongly mark
    // that device-local set as restorable and wipe it on every restore.
    private fun wallpaperKey(profile: ContextProfile) = stringPreferencesKey("context_wallpaper_${profile.name.lowercase()}")
    private fun wallpaperSysIdKey(profile: ContextProfile) = intPreferencesKey("context_wallpaper_sysid_${profile.name.lowercase()}")
    private fun backdropKey(profile: ContextProfile) = stringPreferencesKey("backdrop_${profile.name.lowercase()}")

    // --- Context engine: independent per-context environments ----------------

    /**
     * A manual choice stands until the next scheduled transition. Null while
     * the schedule (or the lack of one) is in charge. Device-local transient
     * state: intentionally excluded from backups.
     */
    val manualOverride: Flow<ManualOverride?> = dataStore.data
        .catch { e ->
            if (e is IOException) {
                LumaLog.e("Preferences read failed, falling back to defaults", e)
                emit(emptyPreferences())
            } else throw e
        }
        .map { p ->
            val profile = p[Keys.CONTEXT_MANUAL_PROFILE]?.let { ContextProfile.parse(it) } ?: return@map null
            val until = p[Keys.CONTEXT_MANUAL_UNTIL] ?: return@map null
            ManualOverride(profile, until)
        }

    suspend fun setManualOverride(profile: ContextProfile, untilMillis: Long) {
        dataStore.edit { p ->
            p[Keys.CONTEXT_MANUAL_PROFILE] = profile.name
            p[Keys.CONTEXT_MANUAL_UNTIL] = untilMillis
        }
    }

    suspend fun clearManualOverride() {
        dataStore.edit { p ->
            p.remove(Keys.CONTEXT_MANUAL_PROFILE)
            p.remove(Keys.CONTEXT_MANUAL_UNTIL)
        }
    }

    /** Last visible home page per context, restored on every switch. */
    fun lastPage(profile: ContextProfile): Flow<Int> = read(lastPageKey(profile)) { 0 }
    suspend fun setLastPage(profile: ContextProfile, index: Int) =
        write(lastPageKey(profile), index.coerceAtLeast(0))

    /**
     * Apps hidden from [profile]'s home screen and drawer. Install state and
     * data are untouched: entries stay in the saved layout and reappear when
     * unhidden or when switching to a context that shows them.
     */
    fun drawerHidden(profile: ContextProfile): Flow<Set<ComponentKey>> =
        readNullable(drawerHiddenKey(profile)).map { ComponentKeySetCodec.decode(it) }

    suspend fun setDrawerHidden(profile: ContextProfile, keys: Set<ComponentKey>) {
        dataStore.edit { p ->
            putOrRemove(p, drawerHiddenKey(profile), ComponentKeySetCodec.encode(keys).takeIf { keys.isNotEmpty() })
        }
    }

    suspend fun setAppVisible(profile: ContextProfile, key: ComponentKey, visible: Boolean) {
        dataStore.edit { p ->
            val prefKey = drawerHiddenKey(profile)
            val current = ComponentKeySetCodec.decode(p[prefKey]).toMutableSet()
            if (visible) current.remove(key) else current.add(key)
            putOrRemove(p, prefKey, ComponentKeySetCodec.encode(current).takeIf { current.isNotEmpty() })
        }
    }

    /** Whether [profile] runs Focus Protection while active (Work and Study only). */
    fun focusEnabled(profile: ContextProfile): Flow<Boolean> = read(focusEnabledKey(profile)) { false }
    suspend fun setFocusEnabled(profile: ContextProfile, enabled: Boolean) {
        dataStore.edit { values -> writeFocusEnabled(values, profile, enabled) }
    }

    private fun writeFocusEnabled(values: MutablePreferences, profile: ContextProfile, enabled: Boolean) {
        val key = focusEnabledKey(profile)
        val since = longPreferencesKey("focus_session_since_${profile.name.lowercase()}")
        if (enabled && values[key] != true) values[since] = System.currentTimeMillis()
        if (!enabled) values.remove(since)
        values[key] = enabled
    }

    /** Compare-and-set protects an open shade's action from a concurrent mode/settings change. */
    suspend fun setShadeFocusEnabled(profile: ContextProfile, expected: Boolean, enabled: Boolean): Boolean {
        var applied = false
        dataStore.edit { values ->
            val active = ContextProfile.parse(values[Keys.ACTIVE_CONTEXT_PROFILE]) ?: ContextProfile.PERSONAL
            if (active == profile && profile in com.lumaos.pro.launcher.context.ContextEngine.FOCUS_PROFILES &&
                (values[focusEnabledKey(profile)] ?: false) == expected) {
                writeFocusEnabled(values, profile, enabled)
                values.remove(Keys.FOCUS_UNLOCK_PROFILE)
                values.remove(Keys.FOCUS_UNLOCK_UNTIL)
                applied = true
            }
        }
        return applied
    }

    suspend fun setShadeFocusPause(profile: ContextProfile, expectedUnlockUntil: Long, pause: Boolean): Boolean {
        var applied = false
        dataStore.edit { values ->
            val active = ContextProfile.parse(values[Keys.ACTIVE_CONTEXT_PROFILE]) ?: ContextProfile.PERSONAL
            if (active == profile && profile in com.lumaos.pro.launcher.context.ContextEngine.FOCUS_PROFILES &&
                values[focusEnabledKey(profile)] == true &&
                (values[Keys.FOCUS_UNLOCK_UNTIL] ?: 0L) == expectedUnlockUntil) {
                if (pause) {
                    values[Keys.FOCUS_UNLOCK_PROFILE] = profile.name
                    values[Keys.FOCUS_UNLOCK_UNTIL] = System.currentTimeMillis() +
                        (values[Keys.FOCUS_UNLOCK_MINUTES] ?: 5).coerceIn(1, 60) * 60_000L
                } else {
                    values.remove(Keys.FOCUS_UNLOCK_PROFILE)
                    values.remove(Keys.FOCUS_UNLOCK_UNTIL)
                }
                applied = true
            }
        }
        return applied
    }

    private fun shadePriorityKey(profile: ContextProfile) = stringPreferencesKey("shade_priority_${profile.name.lowercase()}")

    fun shadePriorityApps(profile: ContextProfile): Flow<Set<ComponentKey>> =
        readNullable(shadePriorityKey(profile)).map { ComponentKeySetCodec.decode(it) }

    suspend fun setShadePriorityApp(profile: ContextProfile, key: ComponentKey, enabled: Boolean) {
        dataStore.edit { values ->
            val priority = ComponentKeySetCodec.decode(values[shadePriorityKey(profile)]).toMutableSet()
            // Notification identity is a package, not an individual launch activity.
            priority.removeAll { it.packageName == key.packageName }
            if (enabled) priority.add(key)
            values[shadePriorityKey(profile)] = ComponentKeySetCodec.encode(priority)
        }
    }

    suspend fun clearShadePriorityApps(profile: ContextProfile) = write(shadePriorityKey(profile), "")

    /** Atomic source projection: a new profile can never borrow the old profile's restrictions/pins. */
    val shadeModeState: Flow<ShadeModeState> = dataStore.data.map { values ->
        val profile = ContextProfile.parse(values[Keys.ACTIVE_CONTEXT_PROFILE]) ?: ContextProfile.PERSONAL
        ShadeModeState(
            profile = profile,
            profileSince = values[longPreferencesKey("context_active_since")]
                .takeIf { ContextProfile.parse(values[Keys.ACTIVE_CONTEXT_PROFILE]) != null },
            focusEnabled = values[focusEnabledKey(profile)] ?: false,
            focusSince = values[longPreferencesKey("focus_session_since_${profile.name.lowercase()}")],
            unlockProfile = ContextProfile.parse(values[Keys.FOCUS_UNLOCK_PROFILE]),
            unlockUntil = values[Keys.FOCUS_UNLOCK_UNTIL] ?: 0L,
            unlockMinutes = (values[Keys.FOCUS_UNLOCK_MINUTES] ?: 5).coerceIn(1, 60),
            manualUntil = values[Keys.CONTEXT_MANUAL_UNTIL].takeIf { values[Keys.CONTEXT_MANUAL_PROFILE] == profile.name },
            dndRequested = profile.name in values[Keys.CONTEXT_DND_PROFILES].orEmpty().split(','),
            pinned = values[pinnedAppsKey(profile)].orEmpty().split('|').mapNotNull { ComponentKey.parse(it) }.distinct(),
            hidden = ComponentKeySetCodec.decode(values[drawerHiddenKey(profile)]),
            restricted = ComponentKeySetCodec.decode(values[focusRestrictedKey(profile)]),
            notificationPriority = ComponentKeySetCodec.decode(values[shadePriorityKey(profile)]).mapTo(HashSet()) { it.packageName }
        )
    }

    /** Apps intercepted by the restriction screen while [profile]'s focus session runs. */
    fun focusRestricted(profile: ContextProfile): Flow<Set<ComponentKey>> =
        readNullable(focusRestrictedKey(profile)).map { ComponentKeySetCodec.decode(it) }

    suspend fun setFocusRestricted(profile: ContextProfile, keys: Set<ComponentKey>) {
        dataStore.edit { p ->
            putOrRemove(p, focusRestrictedKey(profile), ComponentKeySetCodec.encode(keys).takeIf { keys.isNotEmpty() })
        }
    }

    suspend fun setAppRestricted(profile: ContextProfile, key: ComponentKey, restricted: Boolean) {
        dataStore.edit { p ->
            val prefKey = focusRestrictedKey(profile)
            val current = ComponentKeySetCodec.decode(p[prefKey]).toMutableSet()
            if (restricted) current.add(key) else current.remove(key)
            putOrRemove(p, prefKey, ComponentKeySetCodec.encode(current).takeIf { current.isNotEmpty() })
        }
    }

    /**
     * Emergency unlock: epoch millis until which the session may run
     * unrestricted, and the profile it was granted in. Zero/absent means no
     * unlock. Transient device-local state (never backed up): it cannot
     * survive longer than its own deadline, and [FocusEnforcement] only
     * honors it while the granting profile is still active.
     */
    fun focusUnlockUntil(): Flow<Long> = read(Keys.FOCUS_UNLOCK_UNTIL) { 0L }
    fun focusUnlockProfile(): Flow<ContextProfile?> =
        readNullable(Keys.FOCUS_UNLOCK_PROFILE).map { ContextProfile.parse(it) }

    suspend fun setFocusUnlock(profile: ContextProfile, untilMillis: Long) {
        dataStore.edit { p ->
            p[Keys.FOCUS_UNLOCK_PROFILE] = profile.name
            p[Keys.FOCUS_UNLOCK_UNTIL] = untilMillis
        }
    }

    suspend fun clearFocusUnlock() {
        dataStore.edit { p ->
            p.remove(Keys.FOCUS_UNLOCK_PROFILE)
            p.remove(Keys.FOCUS_UNLOCK_UNTIL)
        }
    }

    /** Emergency unlock length in minutes, user-configurable, default 5. */
    fun focusUnlockMinutes(): Flow<Int> = read(Keys.FOCUS_UNLOCK_MINUTES) { 5 }
    suspend fun setFocusUnlockMinutes(minutes: Int) =
        write(Keys.FOCUS_UNLOCK_MINUTES, minutes.coerceIn(1, 60))

    /**
     * Deletes the consent record of the removed accessibility service. LumaOS
     * Pro no longer has an accessibility service, so the record means nothing;
     * removing it keeps no trace of a grant flow that no longer exists.
     * Idempotent and cheap: a no-op edit once the keys are gone.
     */
    suspend fun removeLegacyFocusAccessConsent() {
        dataStore.edit { p -> Keys.LEGACY_FOCUS_ACCESS_CONSENT_KEYS.forEach { p.remove(it) } }
    }

    // --- Focus Protection sessions ------------------------------------------

    private fun focusModeConfigKey(mode: FocusMode) = stringPreferencesKey("focus_mode_config_${mode.name.lowercase()}")

    private fun Preferences.focusPlannerState(): FocusPlannerState {
        val configs = FocusMode.BUILT_IN.associateWith { FocusModeConfig.decode(this[focusModeConfigKey(it)], it) }
        val schedules = FocusMode.BUILT_IN.associateWith { mode ->
            val profile = mode.profile!!
            ProfileSchedule.decode(this[scheduleKey(profile)], ProfileSchedule.defaults(profile))
        }
        return FocusPlannerState(
            session = FocusCodec.decodeSession(this[Keys.FOCUS_ACTIVE_SESSION]),
            configs = configs,
            customModes = FocusCodec.decodeCustomModes(this[Keys.FOCUS_CUSTOM_MODES]),
            builtInSchedules = schedules,
            scheduleMarkers = FocusCodec.decodeLongMap(this[Keys.FOCUS_SCHEDULE_MARKERS]),
            bedtimeRemindedFor = this[Keys.FOCUS_BEDTIME_REMINDED_FOR] ?: 0L,
            remindersEnabled = this[Keys.FOCUS_REMINDERS_ENABLED] ?: false
        )
    }

    private val focusData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) {
            LumaLog.e("Preferences read failed, falling back to defaults", e)
            emit(emptyPreferences())
        } else throw e
    }

    /** One consistent snapshot of everything Focus Protection schedules from. */
    val focusPlannerState: Flow<FocusPlannerState> = focusData.map { it.focusPlannerState() }

    val focusSession: Flow<ActiveFocusSession?> =
        readNullable(Keys.FOCUS_ACTIVE_SESSION).map { FocusCodec.decodeSession(it) }

    val focusHistory: Flow<List<FocusSessionRecord>> =
        readNullable(Keys.FOCUS_SESSION_HISTORY).map { FocusCodec.decodeHistory(it) }

    val focusCustomModes: Flow<List<CustomFocusMode>> =
        readNullable(Keys.FOCUS_CUSTOM_MODES).map { FocusCodec.decodeCustomModes(it) }

    val focusModeConfigs: Flow<Map<FocusMode, FocusModeConfig>> =
        focusData.map { p -> FocusMode.BUILT_IN.associateWith { FocusModeConfig.decode(p[focusModeConfigKey(it)], it) } }

    suspend fun setFocusModeConfig(mode: FocusMode, config: FocusModeConfig) {
        require(mode != FocusMode.CUSTOM) { "Custom modes keep their settings on CustomFocusMode" }
        write(focusModeConfigKey(mode), FocusModeConfig.encode(FocusModeConfig.decode(FocusModeConfig.encode(config), mode)))
    }

    /** Opt-in session reminders and completion notices (requires notification permission on API 33+). */
    val focusRemindersEnabled: Flow<Boolean> = read(Keys.FOCUS_REMINDERS_ENABLED) { false }
    suspend fun setFocusRemindersEnabled(enabled: Boolean) = write(Keys.FOCUS_REMINDERS_ENABLED, enabled)

    /** Opt-in usage summary (requires the user to grant Usage Access in Android Settings). */
    val focusUsageSummaryEnabled: Flow<Boolean> = read(Keys.FOCUS_USAGE_SUMMARY_ENABLED) { false }
    suspend fun setFocusUsageSummaryEnabled(enabled: Boolean) = write(Keys.FOCUS_USAGE_SUMMARY_ENABLED, enabled)

    /**
     * Applies [transform] to Focus Protection's mutable state inside one
     * DataStore transaction, so a session that completes is cleared and
     * appended to history in a single write: a crash between the two can
     * never lose or duplicate a record. Returns the planner state the
     * transform was given (before the change).
     */
    suspend fun editFocus(transform: (FocusPlannerState, FocusMutableState) -> FocusMutableState): FocusPlannerState {
        lateinit var before: FocusPlannerState
        dataStore.edit { p ->
            before = p.focusPlannerState()
            val current = FocusMutableState(
                session = before.session,
                history = FocusCodec.decodeHistory(p[Keys.FOCUS_SESSION_HISTORY]),
                scheduleMarkers = before.scheduleMarkers,
                bedtimeRemindedFor = before.bedtimeRemindedFor
            )
            val next = transform(before, current)
            if (next == current) return@edit
            putOrRemove(p, Keys.FOCUS_ACTIVE_SESSION, FocusCodec.encodeSession(next.session))
            putOrRemove(p, Keys.FOCUS_SESSION_HISTORY, FocusCodec.encodeHistory(next.history).takeIf { next.history.isNotEmpty() })
            // Markers only matter for schedules that still exist.
            val liveKeys = FocusMode.BUILT_IN.map { it.name }.toSet() + before.customModes.map { it.id }
            val markers = next.scheduleMarkers.filterKeys { it in liveKeys }
            putOrRemove(p, Keys.FOCUS_SCHEDULE_MARKERS, FocusCodec.encodeLongMap(markers).takeIf { markers.isNotEmpty() })
            putOrRemove(p, Keys.FOCUS_BEDTIME_REMINDED_FOR, next.bedtimeRemindedFor.takeIf { it > 0L })
        }
        return before
    }

    /** Insert or replace [mode] (matched by id); at most [CustomFocusMode.MAX_MODES]. Returns false when full. */
    suspend fun upsertCustomFocusMode(mode: CustomFocusMode): Boolean {
        var applied = false
        dataStore.edit { p ->
            val modes = FocusCodec.decodeCustomModes(p[Keys.FOCUS_CUSTOM_MODES]).toMutableList()
            val index = modes.indexOfFirst { it.id == mode.id }
            when {
                index >= 0 -> { modes[index] = mode; applied = true }
                modes.size < CustomFocusMode.MAX_MODES -> { modes += mode; applied = true }
            }
            if (applied) p[Keys.FOCUS_CUSTOM_MODES] = FocusCodec.encodeCustomModes(modes)
        }
        return applied
    }

    /** Deletes a custom mode. A running session of that mode keeps running under its saved label. */
    suspend fun deleteCustomFocusMode(id: String) {
        dataStore.edit { p ->
            val modes = FocusCodec.decodeCustomModes(p[Keys.FOCUS_CUSTOM_MODES]).filterNot { it.id == id }
            putOrRemove(p, Keys.FOCUS_CUSTOM_MODES, FocusCodec.encodeCustomModes(modes).takeIf { modes.isNotEmpty() })
        }
    }

    /** Deletes the on-device session history. Settings, modes and a running session are untouched. */
    suspend fun clearFocusHistory() {
        dataStore.edit { p -> p.remove(Keys.FOCUS_SESSION_HISTORY) }
    }

    /**
     * Drops uninstalled apps from [profile]'s visibility, restriction and pin
     * sets after a successful scan. Called with the same install set as the
     * layout prune, so all per-context state stays consistent.
     */
    suspend fun retainContextKeys(profile: ContextProfile, installed: Set<ComponentKey>) {
        dataStore.edit { p ->
            val hiddenKey = drawerHiddenKey(profile)
            val keptHidden = ComponentKeySetCodec.decode(p[hiddenKey]).filterTo(LinkedHashSet()) { it in installed }
            putOrRemove(p, hiddenKey, ComponentKeySetCodec.encode(keptHidden).takeIf { keptHidden.isNotEmpty() })
            val restrictedKey = focusRestrictedKey(profile)
            val keptRestricted = ComponentKeySetCodec.decode(p[restrictedKey]).filterTo(LinkedHashSet()) { it in installed }
            putOrRemove(p, restrictedKey, ComponentKeySetCodec.encode(keptRestricted).takeIf { keptRestricted.isNotEmpty() })
            val pinKey = pinnedAppsKey(profile)
            val keptPinned = p[pinKey].orEmpty().split('|')
                .mapNotNull { ComponentKey.parse(it) }.filter { it in installed }.distinct()
            putOrRemove(p, pinKey, keptPinned.takeIf { it.isNotEmpty() }?.joinToString("|") { it.serialize() })
        }
    }

    /**
     * Per-context Luma home wallpaper override. Null follows the shared
     * selection; an empty string explicitly uses the system wallpaper even when
     * a shared Studio entry exists; otherwise a Studio entry id
     * (`art:...`/`photo:...`) rendered in-app. Device wallpapers (HOME/BOTH)
     * are global to Android and always tracked by the shared record instead:
     * recording a per-context device id could never restore on switch, since
     * nothing re-applies the system image, and the external-change detector
     * would silently wipe it on the first mismatch.
     */
    fun wallpaperFor(profile: ContextProfile): Flow<String?> = readNullable(wallpaperKey(profile))

    fun wallpaperSysIdFor(profile: ContextProfile): Flow<Int?> = readNullable(wallpaperSysIdKey(profile))

    suspend fun recordAppliedWallpaperFor(
        profile: ContextProfile,
        wallpaperId: String?,
        systemWallpaperId: Int?,
        backdrop: Backdrop?
    ) {
        dataStore.edit { p ->
            putOrRemove(p, wallpaperKey(profile), wallpaperId)
            putOrRemove(p, wallpaperSysIdKey(profile), systemWallpaperId)
            if (backdrop != null) {
                p[backdropKey(profile)] = backdrop.storageKey
            }
        }
    }

    suspend fun clearWallpaperForIfMatches(profile: ContextProfile, wallpaperId: String) {
        dataStore.edit { p ->
            if (p[wallpaperKey(profile)] == wallpaperId) {
                p.remove(wallpaperKey(profile))
                p.remove(wallpaperSysIdKey(profile))
            }
        }
    }

    /** "Use for all contexts": every context follows the shared selection again. */
    suspend fun clearWallpaperOverrides() {
        dataStore.edit { p ->
            for (profile in ContextProfile.entries) {
                p.remove(wallpaperKey(profile))
                p.remove(wallpaperSysIdKey(profile))
                p.remove(backdropKey(profile))
            }
        }
    }

    /**
     * Drops one context's wallpaper-id override while keeping its backdrop
     * choice. Used after a device-target apply: the system image is global, so
     * the context follows the shared record (which now describes that image)
     * instead of holding a device id that could never restore.
     */
    suspend fun clearWallpaperIdFor(profile: ContextProfile) {
        dataStore.edit { p ->
            p.remove(wallpaperKey(profile))
            p.remove(wallpaperSysIdKey(profile))
        }
    }

    suspend fun clearActiveWallpaperEverywhere(wallpaperId: String) {
        dataStore.edit { p ->
            if (p[Keys.ACTIVE_WALLPAPER_ID] == wallpaperId) {
                p.remove(Keys.ACTIVE_WALLPAPER_ID)
                p.remove(Keys.ACTIVE_WALLPAPER_SYSTEM_ID)
            }
            for (profile in ContextProfile.entries) {
                if (p[wallpaperKey(profile)] == wallpaperId) {
                    p.remove(wallpaperKey(profile))
                    p.remove(wallpaperSysIdKey(profile))
                }
            }
        }
    }

    /** Per-context home backdrop override; null follows the shared backdrop. */
    fun backdropFor(profile: ContextProfile): Flow<Backdrop?> =
        readNullable(backdropKey(profile)).map { Backdrop.fromStorageKey(it) }

    suspend fun setBackdropFor(profile: ContextProfile, backdrop: Backdrop?) {
        dataStore.edit { p -> putOrRemove(p, backdropKey(profile), backdrop?.storageKey) }
    }

    /** Controls adding widgets; existing placed widgets are never removed by this setting. */
    val widgetsEnabled: Flow<Boolean> = read(Keys.WIDGETS_ENABLED) { true }
    suspend fun setWidgetsEnabled(value: Boolean) = write(Keys.WIDGETS_ENABLED, value)

    /** Selected first-class experience (PURE, LIQUID, MIDNIGHT). New installs default to LIQUID. */
    val experienceProfile: Flow<ExperienceProfile> = readNullable(Keys.EXPERIENCE_PROFILE)
        .map { ExperienceProfile.fromStorageKey(it) ?: ExperienceProfile.DEFAULT }
    suspend fun setExperienceProfile(profile: ExperienceProfile) =
        write(Keys.EXPERIENCE_PROFILE, profile.storageKey)

    val onboardingDone: Flow<Boolean> = read(Keys.ONBOARDING_DONE) { false }
    suspend fun setOnboardingDone(value: Boolean) = write(Keys.ONBOARDING_DONE, value)

    /** True once the first-run dock has been populated. */
    val layoutSeeded: Flow<Boolean> = read(Keys.LAYOUT_SEEDED) { false }
    suspend fun setLayoutSeeded(value: Boolean) = write(Keys.LAYOUT_SEEDED, value)

    fun gesture(kind: GestureKind): Flow<GestureAction> =
        read(kind.key) { kind.default.storageKey }.map { GestureAction.parse(it) }

    suspend fun setGesture(kind: GestureKind, action: GestureAction) =
        write(kind.key, action.storageKey)

    // --- Optimizer bookkeeping -------------------------------------------

    /**
     * Per-action last-run timestamps, stored as one "id=millis" map in a single
     * preference so that adding an action never needs a migration.
     */
    val lastActionAt: Flow<Map<String, Long>> = read(Keys.LAST_ACTION_AT) { "" }
        .map { raw -> parseTimestampMap(raw) }

    suspend fun markActionRan(actionId: String, atMillis: Long) {
        dataStore.edit { prefs ->
            val current = parseTimestampMap(prefs[Keys.LAST_ACTION_AT]).toMutableMap()
            current[actionId] = atMillis
            prefs[Keys.LAST_ACTION_AT] = current.entries.joinToString(",") { "${it.key}=${it.value}" }
        }
    }

    /** Clears optimizer bookkeeping only. Never touches layout or settings. */
    suspend fun clearActionHistory() {
        dataStore.edit { prefs -> prefs.remove(Keys.LAST_ACTION_AT) }
    }

    // --- Internals --------------------------------------------------------

    private fun <T> read(key: Preferences.Key<T>, default: () -> T): Flow<T> =
        dataStore.data
            .catch { e ->
                if (e is IOException) {
                    LumaLog.e("Preferences read failed, falling back to defaults", e)
                    emit(emptyPreferences())
                } else throw e
            }
            .map { prefs -> prefs[key] ?: default() }

    private suspend fun <T> write(key: Preferences.Key<T>, value: T) {
        dataStore.edit { prefs -> prefs[key] = value }
    }

    /**
     * Variant of [read] for preferences that are legitimately absent.
     *
     * A separate function rather than a nullable default on [read]: with
     * generics, "no value" and "value of null" collapse into the same call, and
     * the distinction is worth keeping explicit at the call site.
     */
    private fun <T> readNullable(key: Preferences.Key<T>): Flow<T?> =
        dataStore.data
            .catch { e ->
                if (e is IOException) {
                    LumaLog.e("Preferences read failed, falling back to defaults", e)
                    emit(emptyPreferences())
                } else throw e
            }
            .map { prefs -> prefs[key] }

    internal fun parseTimestampMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(",").mapNotNull { entry ->
            val eq = entry.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val millis = entry.substring(eq + 1).toLongOrNull() ?: return@mapNotNull null
            entry.substring(0, eq) to millis
        }.toMap()
    }

    /** One-shot read used during startup where a Flow is inconvenient. */
    suspend fun isOnboardingDoneOnce(): Boolean = onboardingDone.first()

    companion object {
        private const val BACKDROP_THEME_DEFAULT = "theme_default"

        const val DEFAULT_GRID_COLUMNS = LumaTokens.gridColumnsNarrow
        const val DEFAULT_GRID_ROWS = 5
        const val DEFAULT_DRAWER_COLUMNS = LumaTokens.gridColumnsNarrow
        const val DEFAULT_ICON_SIZE_DP = LumaTokens.iconAppInt

        fun create(context: Context): LumaPrefs = LumaPrefs(context.lumaosDataStore)
    }
}

/** The gestures LumaOS Pro can bind. Defaults match conventional launcher behaviour. */
enum class GestureKind(
    val key: Preferences.Key<String>,
    val default: GestureAction
) {
    SWIPE_UP(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_swipe_up"),
        GestureAction.OpenDrawer
    ),
    SWIPE_DOWN(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_swipe_down"),
        GestureAction.OpenSearch
    ),
    DOUBLE_TAP(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_double_tap"),
        GestureAction.None
    ),
    /**
     * Long-press on empty space opens edit mode, as on most launchers; Settings
     * remains one tap away inside edit mode. (Before 0.2 this defaulted to
     * Settings; a value the user explicitly saved is still honoured.)
     */
    LONG_PRESS(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_long_press"),
        GestureAction.EnterEditMode
    ),
    SWIPE_LEFT(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_swipe_left"),
        GestureAction.None
    ),
    SWIPE_RIGHT(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_swipe_right"),
        GestureAction.None
    ),
    /** Two-finger pinch inwards on the desktop. */
    PINCH_IN(
        androidx.datastore.preferences.core.stringPreferencesKey("gesture_pinch_in"),
        GestureAction.EnterEditMode
    ),
}
