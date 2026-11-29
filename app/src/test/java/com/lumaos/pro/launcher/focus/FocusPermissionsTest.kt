package com.lumaos.pro.launcher.focus

import com.lumaos.pro.launcher.focus.FocusPermissions.ReminderStatus
import com.lumaos.pro.launcher.focus.FocusPermissions.UsageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Optional permissions: notification denial, Usage Access refused, revoked
 * or returning no data. Nothing is enabled without the user, and a missing
 * permission only switches its own extra off.
 */
class FocusPermissionsTest {

    // ---- notifications ------------------------------------------------------

    @Test fun `denying the notification prompt leaves reminders off`() {
        assertFalse(FocusPermissions.remindersAfterRequest(granted = false, allowedNow = false))
    }

    @Test fun `a granted prompt with app notifications still off leaves reminders off`() {
        assertFalse(FocusPermissions.remindersAfterRequest(granted = true, allowedNow = false))
        assertTrue(FocusPermissions.remindersAfterRequest(granted = true, allowedNow = true))
    }

    @Test fun `notifications revoked in system settings switch reminders off and clear posted notices`() {
        val r = FocusPermissions.reconcile(remindersOn = true, usageOn = false, usageRequested = false, notificationsAllowed = false, usageGranted = false)
        assertEquals(false, r.remindersEnabled)
        assertTrue(r.cancelNotifications)
        assertNull(r.usageSummaryEnabled)
    }

    @Test fun `granting notifications in system settings never switches reminders on by itself`() {
        val r = FocusPermissions.reconcile(remindersOn = false, usageOn = false, usageRequested = false, notificationsAllowed = true, usageGranted = false)
        assertNull(r.remindersEnabled)
        assertFalse(r.cancelNotifications)
    }

    @Test fun `reminder row reflects what will happen`() {
        assertEquals(ReminderStatus.ON, FocusPermissions.reminderStatus(true, true, 34))
        assertEquals(ReminderStatus.OFF, FocusPermissions.reminderStatus(false, true, 34))
        assertEquals(ReminderStatus.OFF_WILL_ASK, FocusPermissions.reminderStatus(false, false, 33))
        assertEquals(ReminderStatus.OFF_BLOCKED, FocusPermissions.reminderStatus(false, false, 31))
        // A stale "on" with notifications blocked is never shown as on.
        assertEquals(ReminderStatus.OFF_WILL_ASK, FocusPermissions.reminderStatus(true, false, 34))
    }

    @Test fun `the notification settings shortcut appears only when blocked and off`() {
        assertTrue(FocusPermissions.offerNotificationSettings(remindersOn = false, notificationsAllowed = false))
        assertFalse(FocusPermissions.offerNotificationSettings(remindersOn = false, notificationsAllowed = true))
        assertFalse(FocusPermissions.offerNotificationSettings(remindersOn = true, notificationsAllowed = true))
    }

    // ---- usage access ---------------------------------------------------------

    @Test fun `turning the summary on without Usage Access explains first instead of enabling`() {
        assertFalse(FocusPermissions.usageCanEnableDirectly(usageGranted = false))
        assertTrue(FocusPermissions.usageCanEnableDirectly(usageGranted = true))
    }

    @Test fun `returning after granting Usage Access enables the summary only when the user asked`() {
        val asked = FocusPermissions.reconcile(false, usageOn = false, usageRequested = true, notificationsAllowed = true, usageGranted = true)
        assertEquals(true, asked.usageSummaryEnabled)
        val notAsked = FocusPermissions.reconcile(false, usageOn = false, usageRequested = false, notificationsAllowed = true, usageGranted = true)
        assertNull(notAsked.usageSummaryEnabled)
    }

    @Test fun `returning after refusing Usage Access leaves the summary off`() {
        val r = FocusPermissions.reconcile(false, usageOn = false, usageRequested = true, notificationsAllowed = true, usageGranted = false)
        assertNull(r.usageSummaryEnabled)
    }

    @Test fun `revoked Usage Access stops reading and asks again, keeping the user's choice visible`() {
        assertFalse(FocusPermissions.mayReadUsage(usageOn = true, usageGranted = false, hasPlannedApps = true))
        assertEquals(UsageStatus.NEEDS_ACCESS, FocusPermissions.usageStatus(true, false, true, null))
    }

    @Test fun `usage history is read only when on, granted and there is something to summarise`() {
        assertTrue(FocusPermissions.mayReadUsage(true, true, true))
        assertFalse(FocusPermissions.mayReadUsage(false, true, true))
        assertFalse(FocusPermissions.mayReadUsage(true, true, false))
    }

    @Test fun `usage unavailable from Android is reported, not shown as zero`() {
        assertEquals(UsageStatus.UNAVAILABLE, FocusPermissions.usageStatus(true, true, true, null))
        assertEquals(UsageStatus.READY, FocusPermissions.usageStatus(true, true, true, emptyMap()))
        assertEquals(UsageStatus.NO_APPS, FocusPermissions.usageStatus(true, true, false, null))
        assertEquals(UsageStatus.OFF, FocusPermissions.usageStatus(false, true, true, mapOf("a" to 1L)))
    }

    @Test fun `sessions do not depend on either permission`() {
        // The planner has no permission input at all: completion is planned
        // with reminders off and no Usage Access.
        val now = 1_700_000_000_000L
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, now, 25 * 60_000L)
        val state = FocusPlannerState(s, emptyMap(), emptyList(), emptyMap(), emptyMap(), 0L, false)
        assertEquals(now + 25 * 60_000L, FocusPlanner.nextWakeAt(now, java.time.ZoneId.of("UTC"), state))
    }
}
