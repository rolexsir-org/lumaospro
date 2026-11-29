package com.lumaos.pro.launcher.context

/**
 * Focus Protection's launch-pause rules.
 *
 * The launch pause is launcher-level only: when the active Study or Work
 * context has Focus Protection on, a tap on a selected app *inside LumaOS
 * Pro* (home, drawer, dock, search, shortcuts, widgets) shows the native
 * pause screen instead of opening the app ([ContextEngine.isRestricted]).
 * Apps opened any other way - notifications, Recents, other apps, another
 * launcher - are not observed and not affected. LumaOS Pro has no
 * accessibility service and does not read which app is in the foreground.
 *
 * Pure JVM logic: no Android imports, covered by unit tests.
 */
object FocusEnforcement {

    /**
     * True while an emergency unlock covers the active context. The unlock is
     * tied to the profile it was granted in, so switching contexts never
     * leaks an unlock from Work into Study (or vice versa), and expiry is a
     * strict wall-clock deadline.
     */
    fun unlockActive(
        active: ContextProfile,
        unlockProfile: ContextProfile?,
        unlockUntilMillis: Long,
        nowMillis: Long
    ): Boolean = unlockProfile == active && nowMillis < unlockUntilMillis
}

/**
 * Packages Focus Protection must never pause, no matter what the selection
 * contains. Pausing any of these would trap the user (Settings, permission
 * screens), break uninstalling a selected app (package installer), or
 * interfere with calling and system UI.
 */
object FocusSafety {
    val PROTECTED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    fun isProtected(packageName: String, ownPackage: String): Boolean =
        packageName == ownPackage || packageName in PROTECTED_PACKAGES
}
