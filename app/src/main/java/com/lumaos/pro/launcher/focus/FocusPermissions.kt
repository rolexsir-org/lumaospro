package com.lumaos.pro.launcher.focus

/**
 * Pure decisions for Focus Protection's two optional permissions. Android
 * checks happen at the edges ([FocusNotifications.allowed],
 * [FocusUsageAccess.granted]); everything about what to show and what to
 * switch on or off follows from those two booleans and the user's own
 * opt-ins, so it is decided here and unit-tested without a device.
 *
 * Rules:
 * - Nothing is ever switched **on** without the user asking for it.
 * - A refused or revoked permission switches the matching extra **off**;
 *   sessions, schedules, timers and history keep working without it.
 */
object FocusPermissions {

    /** What the reminders row tells the user. */
    enum class ReminderStatus {
        /** Reminders are on and Android allows posting. */
        ON,
        /** Off, and on Android 13+ turning them on will show Android's permission prompt. */
        OFF_WILL_ASK,
        /** Off, and notifications are blocked for the app; only system settings can change that. */
        OFF_BLOCKED,
        /** Off; turning on needs nothing further. */
        OFF
    }

    /** What the usage summary area shows. */
    enum class UsageStatus {
        /** The user has not switched the summary on. Nothing is read. */
        OFF,
        /** Switched on, but Usage Access is not granted (refused or revoked). Nothing is read. */
        NEEDS_ACCESS,
        /** On and granted, but the selected mode plans around no apps. Nothing is read. */
        NO_APPS,
        /** On and granted, but Android returned no usage data. */
        UNAVAILABLE,
        /** On, granted and read for display. */
        READY
    }

    /** Settings to change after re-reading permissions; null fields mean "leave as is". */
    data class Reconcile(
        val remindersEnabled: Boolean? = null,
        val usageSummaryEnabled: Boolean? = null,
        val cancelNotifications: Boolean = false
    )

    fun reminderStatus(remindersOn: Boolean, notificationsAllowed: Boolean, sdkInt: Int): ReminderStatus = when {
        remindersOn && notificationsAllowed -> ReminderStatus.ON
        notificationsAllowed -> ReminderStatus.OFF
        sdkInt >= 33 -> ReminderStatus.OFF_WILL_ASK
        else -> ReminderStatus.OFF_BLOCKED
    }

    /** Whether the "open notification settings" shortcut should be offered. */
    fun offerNotificationSettings(remindersOn: Boolean, notificationsAllowed: Boolean): Boolean =
        !remindersOn && !notificationsAllowed

    /**
     * Reminders after the user turned them on and Android answered: on only
     * when the prompt was granted **and** notifications are actually allowed
     * (app-level notifications can still be off below Android 13).
     */
    fun remindersAfterRequest(granted: Boolean, allowedNow: Boolean): Boolean = granted && allowedNow

    /**
     * Turning the usage summary on: true means switch it on now; false means
     * explain Usage Access first (the user then chooses whether to open
     * Android Settings). Nothing opens Settings without that explanation.
     */
    fun usageCanEnableDirectly(usageGranted: Boolean): Boolean = usageGranted

    fun usageStatus(usageOn: Boolean, usageGranted: Boolean, hasPlannedApps: Boolean, data: Map<String, Long>?): UsageStatus = when {
        !usageOn -> UsageStatus.OFF
        !usageGranted -> UsageStatus.NEEDS_ACCESS
        !hasPlannedApps -> UsageStatus.NO_APPS
        data == null -> UsageStatus.UNAVAILABLE
        else -> UsageStatus.READY
    }

    /** Whether usage history may be read at all right now. */
    fun mayReadUsage(usageOn: Boolean, usageGranted: Boolean, hasPlannedApps: Boolean): Boolean =
        usageOn && usageGranted && hasPlannedApps

    /**
     * After returning to Settings (permissions may have changed in system settings):
     * - the summary is switched on only if the user asked for it on the
     *   explanation screen *and* Usage Access is now granted;
     * - reminders are switched off (and posted notifications removed) when
     *   notifications are no longer allowed.
     */
    fun reconcile(
        remindersOn: Boolean,
        usageOn: Boolean,
        usageRequested: Boolean,
        notificationsAllowed: Boolean,
        usageGranted: Boolean
    ): Reconcile {
        val enableUsage = usageRequested && usageGranted && !usageOn
        val disableReminders = remindersOn && !notificationsAllowed
        return Reconcile(
            remindersEnabled = if (disableReminders) false else null,
            usageSummaryEnabled = if (enableUsage) true else null,
            cancelNotifications = disableReminders
        )
    }
}
