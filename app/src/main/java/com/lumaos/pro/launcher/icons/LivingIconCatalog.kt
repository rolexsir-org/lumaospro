package com.lumaos.pro.launcher.icons

import com.lumaos.pro.launcher.core.model.ComponentKey
import java.util.Locale
import kotlin.math.max

/** Category grouping matching `assets/living_icons/manifest.json`. */
enum class LivingIconCategory(val storageKey: String) {
    CORE("core"),
    POPULAR("popular")
}

/**
 * Canonical catalog of the 30 bundled LumaOS Pro Living Icons.
 *
 * Each asset is a 1024x1024 sRGB WebP with transparent margins outside its
 * optical-glass silhouette: colours at quality 90, transparency lossless. As PNG the
 * same 30 images took 28 MB instead of 2. [visibleLeft], [visibleTop], [visibleRight] and
 * [visibleBottom] record the measured silhouette bounds on the 1024x1024 canvas
 * so [IconRenderer] aligns every Living Icon to the exact same visual footprint
 * as standard icons without clipping corners or adding flat background plates.
 */
enum class LivingIconId(
    val storageKey: String,
    val displayName: String,
    val category: LivingIconCategory,
    val filename: String,
    val sha256: String,
    val visibleLeft: Int,
    val visibleTop: Int,
    val visibleRight: Int,
    val visibleBottom: Int
) {
    PHONE("phone", "Phone", LivingIconCategory.CORE, "phone.webp", "be4725962d0580596c618dbce73ae979177432e60100df9a7a317bbef5da4e1e", 104, 101, 919, 923),
    MESSAGES("messages", "Messages", LivingIconCategory.CORE, "messages.webp", "abfc37d480eb7670edb387051f2da029eb7bc40c9cdac9cc9529b36db5ac0750", 104, 101, 919, 923),
    CAMERA("camera", "Camera", LivingIconCategory.CORE, "camera.webp", "3fee904d5c51bd7e528bdeeabe6840ad39f28075b95e53dad538063bd42140cd", 104, 101, 920, 923),
    PHOTOS("photos", "Photos / Gallery", LivingIconCategory.CORE, "photos.webp", "e840d1c4487ec5637caae7e406ce80471ede17c81b81b2e479c9e2fe0ef31954", 104, 101, 920, 923),
    BROWSER("browser", "Browser", LivingIconCategory.CORE, "browser.webp", "5ae6cd3b2195323c6674b8a1d49a306c2a94e092e7bf1a61a9813109298f0c85", 101, 101, 922, 923),
    SETTINGS("settings", "Settings", LivingIconCategory.CORE, "settings.webp", "65b8c370fa98e7c46207e41e8f529a9acf70395ecb600b41e84055d521bac414", 101, 102, 923, 922),
    MUSIC("music", "Music", LivingIconCategory.CORE, "music.webp", "d7662402335f26d012f4bb65989f2793e87fa15a0ed7aec6e40dfdfc6afaadb2", 104, 101, 920, 923),
    CALENDAR("calendar", "Calendar", LivingIconCategory.CORE, "calendar.webp", "e1f9b2a3ecf4e92e27bc99418accaeaa8a49e9c3a83fc5ffc71f6d26f0b7ee03", 104, 101, 920, 923),
    CLOCK("clock", "Clock", LivingIconCategory.CORE, "clock.webp", "b0567a8273ff9bae83d37f4d3eccd4c49919b8ef2f8a1af8a5259f0250e53ef6", 101, 102, 923, 921),
    FILES("files", "Files", LivingIconCategory.CORE, "files.webp", "6a85eec349a3d33faa0113085f0cc6827d823a68adb78835dc3a001b3862e3a6", 104, 101, 920, 923),
    CALCULATOR("calculator", "Calculator", LivingIconCategory.CORE, "calculator.webp", "0b8df4887892ba07990a054938daf5d349619bca1bd87b52c399b92df56bdd72", 104, 101, 920, 923),
    CONTACTS("contacts", "Contacts", LivingIconCategory.CORE, "contacts.webp", "c42120bd91d5d00ab7216afdcee5f77d91204f708771491faa2b9876ceeba2d1", 104, 101, 919, 923),
    MAPS("maps", "Maps", LivingIconCategory.CORE, "maps.webp", "15ab071002e2a768bea6210140d703869449d3d8a9dd5b49f0a56024f66ca66e", 104, 101, 919, 923),
    WEATHER("weather", "Weather", LivingIconCategory.CORE, "weather.webp", "eaa0f762b69909b5825d56ecefc276d7361b4b605e69bcf8a62c2f1927db7dd3", 104, 101, 920, 923),
    RECORDER("recorder", "Recorder", LivingIconCategory.CORE, "recorder.webp", "a33953d7dbc781bfea88ab7ccbf902cfdbba2984d8275e7b50f126616e6cc272", 104, 101, 920, 923),
    NOTES("notes", "Notes", LivingIconCategory.CORE, "notes.webp", "d9d15e76f5c1896ea84586434a30285c23bef549d9ef3e690f61569d19eec591", 104, 101, 920, 923),
    MAIL("mail", "Mail", LivingIconCategory.CORE, "mail.webp", "6d0b9e556596e284693e19449dba952b4c8757232af1fed00f85efce630a3193", 104, 101, 920, 923),
    DOWNLOADS("downloads", "Downloads", LivingIconCategory.CORE, "downloads.webp", "df4952ebcb9bdf99747482d5c6ef005f20fc3eb40ca90354e1f4b0d476a86223", 104, 101, 920, 923),
    APP_STORE("app_store", "App Store / Play Store", LivingIconCategory.CORE, "app_store.webp", "0492820062bbbf93f2dc08a2c326c02610fab4dc01ff8a98b257d747bc47ed81", 104, 101, 920, 923),
    BATTERY("battery", "Battery", LivingIconCategory.CORE, "battery.webp", "a0e8bc066d9d798ee99d0ead5280d10037dd2dcfee719a378a3eb45b75ecb0b0", 104, 101, 920, 923),
    WHATSAPP("whatsapp", "WhatsApp", LivingIconCategory.POPULAR, "whatsapp.webp", "449dafe57c6c08923a6c56828c7918359bd0867bbdee843da6dd7d287d534d2e", 108, 101, 915, 923),
    INSTAGRAM("instagram", "Instagram", LivingIconCategory.POPULAR, "instagram.webp", "49fc74b7ccb7f6ca534a2ee014be8a7143cd29bf7a6b9feab5d06f02cdd1bcc2", 104, 101, 919, 923),
    YOUTUBE("youtube", "YouTube", LivingIconCategory.POPULAR, "youtube.webp", "356c4f9838740a0d7c994467f186d147220a9ce55c4e60478bc0d86d48829db0", 104, 101, 919, 923),
    SPOTIFY("spotify", "Spotify", LivingIconCategory.POPULAR, "spotify.webp", "8faf203999eee66fc890f4c952e8c72e8f379d6131f9436ef54d60bdcd1dce0f", 104, 101, 920, 923),
    TELEGRAM("telegram", "Telegram", LivingIconCategory.POPULAR, "telegram.webp", "ca6ecec10e29967858be68b2ae467e995804806ab70a1294bc8d1223f80c7adb", 104, 101, 920, 923),
    DISCORD("discord", "Discord", LivingIconCategory.POPULAR, "discord.webp", "8742ef3fffd35ab2063ec22c30ed5042cd93e9a879ce8c93dd60616057f3d39d", 104, 101, 920, 923),
    GMAIL("gmail", "Gmail", LivingIconCategory.POPULAR, "gmail.webp", "9e973780ebd318b1e10add7af5f61ea3035ef42144736ebf0ce56ad4bec0a4fa", 101, 102, 923, 922),
    GOOGLE_DRIVE("google_drive", "Google Drive", LivingIconCategory.POPULAR, "google_drive.webp", "66da651e5a6ed61b721846f10c01728375ad930cc97f32e02f64656b67cf2335", 104, 101, 920, 923),
    GOOGLE_CHROME("google_chrome", "Google Chrome", LivingIconCategory.POPULAR, "google_chrome.webp", "b1c2b58e1512392c307889bd14f7b8198cb49a87d4c5645f0699f6198e119694", 101, 106, 923, 918),
    GOOGLE_PHOTOS("google_photos", "Google Photos", LivingIconCategory.POPULAR, "google_photos.webp", "2a710a3211e6785612615ef6f38f1318082906cf35cd24a56853a4cba7fa1649", 104, 101, 919, 923);

    val assetPath: String get() = "$ASSET_DIRECTORY/$filename"

    /** Longest visible silhouette dimension normalized to [0..1] of the 1024px canvas. */
    val visibleSpanFraction: Float
        get() = max(visibleRight - visibleLeft, visibleBottom - visibleTop) / MASTER_CANVAS_PX

    /** Optical horizontal center normalized to [0..1] of the 1024px canvas. */
    val centerXFraction: Float
        get() = ((visibleLeft + visibleRight) * 0.5f) / MASTER_CANVAS_PX

    /** Optical vertical center normalized to [0..1] of the 1024px canvas. */
    val centerYFraction: Float
        get() = ((visibleTop + visibleBottom) * 0.5f) / MASTER_CANVAS_PX

    companion object {
        const val ASSET_DIRECTORY = "living_icons"
        const val MANIFEST_ASSET_PATH = "$ASSET_DIRECTORY/manifest.json"
        const val MASTER_CANVAS_PX = 1024f

        private val byStorageKey: Map<String, LivingIconId> =
            entries.associateBy { it.storageKey }

        fun fromStorageKey(raw: String?): LivingIconId? =
            raw?.trim()?.lowercase(Locale.ROOT)?.let(byStorageKey::get)

        fun byCategory(category: LivingIconCategory): List<LivingIconId> =
            entries.filter { it.category == category }
    }
}

/** Per-app user customization over the default verified Living Icon mapping. */
sealed interface LivingIconOverride {
    /** Always use the installed application's own native Android icon. */
    data object UseSystem : LivingIconOverride

    /** Explicitly assign a specific bundled [LivingIconId] to this app component. */
    data class UseLiving(val icon: LivingIconId) : LivingIconOverride

    val storageValue: String
        get() = when (this) {
            UseSystem -> SYSTEM_TOKEN
            is UseLiving -> icon.storageKey
        }

    companion object {
        const val SYSTEM_TOKEN = "system"

        fun fromStorageValue(raw: String?): LivingIconOverride? {
            val cleaned = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            if (cleaned == SYSTEM_TOKEN) return UseSystem
            return LivingIconId.fromStorageKey(cleaned)?.let(::UseLiving)
        }
    }
}

/**
 * Deterministic, upgrade-safe string codec for per-component icon overrides.
 *
 * Format: `0:com.pkg/com.pkg.Main=phone|0:com.other/com.other.Main=system`
 * Malformed entries or unrecognized future tokens are skipped rather than
 * failing preferences deserialization.
 */
object LivingIconOverridesCodec {

    fun encode(overrides: Map<ComponentKey, LivingIconOverride>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries
            .sortedBy { it.key.serialize() }
            .joinToString("|") { (key, value) -> "${key.serialize()}=${value.storageValue}" }
    }

    fun decode(raw: String?): Map<ComponentKey, LivingIconOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<ComponentKey, LivingIconOverride>()
        for (token in raw.split('|')) {
            val eq = token.lastIndexOf('=')
            if (eq <= 0 || eq >= token.lastIndex) continue
            val key = ComponentKey.parse(token.substring(0, eq).trim()) ?: continue
            val override = LivingIconOverride.fromStorageValue(token.substring(eq + 1)) ?: continue
            result[key] = override
        }
        return result
    }
}

/**
 * Verified package and activity-component resolver for LumaOS Pro Living Icons.
 *
 * Design invariants:
 *  - Uses only verified Android application IDs and explicit component rules for
 *    multi-launcher system packages (e.g., combined Contacts/Dialer or Files/Downloads).
 *  - Never guesses from localized display labels, so unrelated apps never receive
 *    a random or mismatched Living Icon.
 *  - Keeps generic `photos`, `browser` and `mail` distinct from `google_photos`,
 *    `google_chrome` and `gmail`.
 */
object LivingIconResolver {

    private val CONTACTS_DIALER_SHARED_PACKAGES = setOf(
        "com.android.contacts",
        "com.samsung.android.contacts"
    )

    private val DOCUMENTS_UI_PACKAGES = setOf(
        "com.android.documentsui",
        "com.google.android.documentsui"
    )

    /**
     * Explicit verified package-to-asset table covering:
     *  - the 10 popular apps in `manifest.json`
     *  - the 20 core system/utility apps across AOSP, Google/Pixel, Samsung One UI,
     *    Xiaomi/MIUI, OnePlus/ColorOS, LineageOS, Motorola, Nothing, Sony, and ASUS.
     */
    val VERIFIED_PACKAGE_MAP: Map<String, LivingIconId> = mapOf(
        // --- Popular third-party & Google branded apps (10) ---
        "com.whatsapp" to LivingIconId.WHATSAPP,
        "com.instagram.android" to LivingIconId.INSTAGRAM,
        "com.google.android.youtube" to LivingIconId.YOUTUBE,
        "com.spotify.music" to LivingIconId.SPOTIFY,
        "org.telegram.messenger" to LivingIconId.TELEGRAM,
        "org.telegram.messenger.web" to LivingIconId.TELEGRAM,
        "com.discord" to LivingIconId.DISCORD,
        "com.google.android.gm" to LivingIconId.GMAIL,
        "com.google.android.gm.lite" to LivingIconId.GMAIL,
        "com.google.android.apps.docs" to LivingIconId.GOOGLE_DRIVE,
        "com.android.chrome" to LivingIconId.GOOGLE_CHROME,
        "com.google.android.apps.photos" to LivingIconId.GOOGLE_PHOTOS,

        // --- Core: Phone ---
        "com.google.android.dialer" to LivingIconId.PHONE,
        "com.android.dialer" to LivingIconId.PHONE,
        "com.samsung.android.dialer" to LivingIconId.PHONE,
        "com.oneplus.dialer" to LivingIconId.PHONE,
        "com.asus.dialer" to LivingIconId.PHONE,

        // --- Core: Messages ---
        "com.google.android.apps.messaging" to LivingIconId.MESSAGES,
        "com.android.messaging" to LivingIconId.MESSAGES,
        "com.android.mms" to LivingIconId.MESSAGES,
        "com.samsung.android.messaging" to LivingIconId.MESSAGES,
        "com.oneplus.mms" to LivingIconId.MESSAGES,

        // --- Core: Camera ---
        "com.google.android.GoogleCamera" to LivingIconId.CAMERA,
        "com.android.camera" to LivingIconId.CAMERA,
        "com.android.camera2" to LivingIconId.CAMERA,
        "org.lineageos.aperture" to LivingIconId.CAMERA,
        "org.lineageos.snap" to LivingIconId.CAMERA,
        "com.sec.android.app.camera" to LivingIconId.CAMERA,
        "com.oneplus.camera" to LivingIconId.CAMERA,
        "com.oplus.camera" to LivingIconId.CAMERA,
        "com.motorola.camera2" to LivingIconId.CAMERA,
        "com.motorola.camera3" to LivingIconId.CAMERA,
        "com.nothing.camera" to LivingIconId.CAMERA,
        "com.sonyericsson.android.camera" to LivingIconId.CAMERA,

        // --- Core: Photos / Gallery (distinct from Google Photos) ---
        "com.android.gallery3d" to LivingIconId.PHOTOS,
        "com.google.android.apps.photosgo" to LivingIconId.PHOTOS,
        "com.sec.android.gallery3d" to LivingIconId.PHOTOS,
        "com.miui.gallery" to LivingIconId.PHOTOS,
        "com.oneplus.gallery" to LivingIconId.PHOTOS,
        "com.coloros.gallery3d" to LivingIconId.PHOTOS,
        "org.lineageos.glimpse" to LivingIconId.PHOTOS,
        "com.motorola.MotGallery2" to LivingIconId.PHOTOS,
        "com.sonyericsson.album" to LivingIconId.PHOTOS,

        // --- Core: Browser (distinct from Google Chrome) ---
        "com.android.browser" to LivingIconId.BROWSER,
        "org.lineageos.jelly" to LivingIconId.BROWSER,
        "com.sec.android.app.sbrowser" to LivingIconId.BROWSER,
        "com.mi.globalbrowser" to LivingIconId.BROWSER,
        "com.heytap.browser" to LivingIconId.BROWSER,

        // --- Core: Settings ---
        "com.android.settings" to LivingIconId.SETTINGS,

        // --- Core: Music (distinct from Spotify) ---
        "com.android.music" to LivingIconId.MUSIC,
        "org.lineageos.eleven" to LivingIconId.MUSIC,
        "org.lineageos.twelve" to LivingIconId.MUSIC,
        "com.sec.android.app.music" to LivingIconId.MUSIC,
        "com.miui.player" to LivingIconId.MUSIC,
        "com.sonyericsson.music" to LivingIconId.MUSIC,

        // --- Core: Calendar ---
        "com.google.android.calendar" to LivingIconId.CALENDAR,
        "com.android.calendar" to LivingIconId.CALENDAR,
        "org.lineageos.etar" to LivingIconId.CALENDAR,
        "com.samsung.android.calendar" to LivingIconId.CALENDAR,
        "com.oneplus.calendar" to LivingIconId.CALENDAR,
        "com.coloros.calendar" to LivingIconId.CALENDAR,

        // --- Core: Clock ---
        "com.google.android.deskclock" to LivingIconId.CLOCK,
        "com.android.deskclock" to LivingIconId.CLOCK,
        "com.sec.android.app.clockpackage" to LivingIconId.CLOCK,
        "com.oneplus.deskclock" to LivingIconId.CLOCK,
        "com.coloros.alarmclock" to LivingIconId.CLOCK,

        // --- Core: Files ---
        "com.google.android.apps.nbu.files" to LivingIconId.FILES,
        "com.google.android.documentsui" to LivingIconId.FILES,
        "com.android.documentsui" to LivingIconId.FILES,
        "com.sec.android.app.myfiles" to LivingIconId.FILES,
        "com.mi.android.globalFileexplorer" to LivingIconId.FILES,
        "com.android.fileexplorer" to LivingIconId.FILES,
        "com.oneplus.filemanager" to LivingIconId.FILES,
        "com.coloros.filemanager" to LivingIconId.FILES,

        // --- Core: Calculator ---
        "com.google.android.calculator" to LivingIconId.CALCULATOR,
        "com.android.calculator2" to LivingIconId.CALCULATOR,
        "com.sec.android.app.popupcalculator" to LivingIconId.CALCULATOR,
        "com.miui.calculator" to LivingIconId.CALCULATOR,
        "com.oneplus.calculator" to LivingIconId.CALCULATOR,
        "com.coloros.calculator" to LivingIconId.CALCULATOR,

        // --- Core: Contacts ---
        "com.google.android.contacts" to LivingIconId.CONTACTS,
        "com.android.contacts" to LivingIconId.CONTACTS,
        "com.samsung.android.app.contacts" to LivingIconId.CONTACTS,
        "com.samsung.android.contacts" to LivingIconId.CONTACTS,
        "com.oneplus.contacts" to LivingIconId.CONTACTS,

        // --- Core: Maps ---
        "com.google.android.apps.maps" to LivingIconId.MAPS,
        "com.google.android.apps.mapslite" to LivingIconId.MAPS,

        // --- Core: Weather ---
        "com.google.android.apps.weather" to LivingIconId.WEATHER,
        "com.sec.android.daemonapp" to LivingIconId.WEATHER,
        "com.miui.weather2" to LivingIconId.WEATHER,
        "net.oneplus.weather" to LivingIconId.WEATHER,
        "com.coloros.weather2" to LivingIconId.WEATHER,
        "com.nothing.weather" to LivingIconId.WEATHER,

        // --- Core: Recorder ---
        "com.google.android.apps.recorder" to LivingIconId.RECORDER,
        "com.android.soundrecorder" to LivingIconId.RECORDER,
        "org.lineageos.recorder" to LivingIconId.RECORDER,
        "com.sec.android.app.voicenote" to LivingIconId.RECORDER,
        "com.oneplus.soundrecorder" to LivingIconId.RECORDER,
        "com.coloros.soundrecorder" to LivingIconId.RECORDER,
        "com.nothing.soundrecorder" to LivingIconId.RECORDER,

        // --- Core: Notes ---
        "com.google.android.keep" to LivingIconId.NOTES,
        "com.samsung.android.app.notes" to LivingIconId.NOTES,
        "com.miui.notes" to LivingIconId.NOTES,
        "com.oneplus.note" to LivingIconId.NOTES,
        "com.coloros.note" to LivingIconId.NOTES,

        // --- Core: Mail (distinct from Gmail) ---
        "com.android.email" to LivingIconId.MAIL,
        "com.google.android.email" to LivingIconId.MAIL,
        "com.samsung.android.email.provider" to LivingIconId.MAIL,

        // --- Core: Downloads ---
        "com.android.providers.downloads.ui" to LivingIconId.DOWNLOADS,

        // --- Core: App Store / Play Store ---
        "com.android.vending" to LivingIconId.APP_STORE,

        // --- Core: Battery ---
        "com.miui.powerkeeper" to LivingIconId.BATTERY,
        "com.coloros.oppoguardelf" to LivingIconId.BATTERY
    )

    /**
     * Resolves the [LivingIconId] for [key], honoring per-component [overrides]
     * first and [livingIconsEnabled] second. Returns `null` when the app should
     * render its native Android icon (or user-selected external icon pack).
     */
    fun resolve(
        key: ComponentKey,
        livingIconsEnabled: Boolean = true,
        overrides: Map<ComponentKey, LivingIconOverride> = emptyMap()
    ): LivingIconId? {
        // Check exact profile key first, then user-0 template key so personal
        // overrides can also cover mirrored work-profile components unless overridden.
        val exactOverride = overrides[key]
            ?: if (key.userSerial != 0L) overrides[key.copy(userSerial = 0L)] else null
        when (exactOverride) {
            LivingIconOverride.UseSystem -> return null
            is LivingIconOverride.UseLiving -> return exactOverride.icon
            null -> {}
        }
        if (!livingIconsEnabled) return null
        return resolveDefault(key.packageName, key.className)
    }

    /** Resolves the verified default Living Icon for a component without user overrides. */
    fun resolveDefault(packageName: String, className: String = ""): LivingIconId? {
        if (packageName.isBlank()) return null
        val simpleClass = className.substringAfterLast('.').lowercase(Locale.ROOT)

        if (packageName in CONTACTS_DIALER_SHARED_PACKAGES && simpleClass.isNotEmpty()) {
            if ("dialtacts" in simpleClass || "dialer" in simpleClass) {
                return LivingIconId.PHONE
            }
            return LivingIconId.CONTACTS
        }

        if (packageName in DOCUMENTS_UI_PACKAGES && simpleClass.isNotEmpty()) {
            if ("download" in simpleClass) {
                return LivingIconId.DOWNLOADS
            }
            return LivingIconId.FILES
        }

        if (packageName == "com.android.settings" && simpleClass.isNotEmpty()) {
            if ("powerusage" in simpleClass || "battery" in simpleClass || "fuelgauge" in simpleClass) {
                return LivingIconId.BATTERY
            }
            return LivingIconId.SETTINGS
        }

        return VERIFIED_PACKAGE_MAP[packageName]
    }

    /** Package-level lookup for surfaces such as WidgetPicker app headers. */
    fun resolvePackage(
        packageName: String,
        livingIconsEnabled: Boolean = true
    ): LivingIconId? {
        if (!livingIconsEnabled || packageName.isBlank()) return null
        return VERIFIED_PACKAGE_MAP[packageName]
    }
}
