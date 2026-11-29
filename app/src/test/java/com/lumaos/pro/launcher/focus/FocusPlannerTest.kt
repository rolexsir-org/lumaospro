package com.lumaos.pro.launcher.focus

import com.lumaos.pro.launcher.context.ProfileSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Alarm planning: what is due now, when to wake next, and idempotence
 * against duplicated or late alarms, across schedules and time zones.
 */
class FocusPlannerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val min = 60_000L
    private val everyDay = DayOfWeek.entries.toSet()

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0, z: ZoneId = zone) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(z).toInstant().toEpochMilli()

    private fun window(start: Int, end: Int, enabled: Boolean = true, days: Set<DayOfWeek> = everyDay) =
        ProfileSchedule(enabled, LocalTime.of(start, 0), LocalTime.of(end, 0), days)

    private fun state(
        session: ActiveFocusSession? = null,
        configs: Map<FocusMode, FocusModeConfig> = emptyMap(),
        custom: List<CustomFocusMode> = emptyList(),
        schedules: Map<FocusMode, ProfileSchedule> = emptyMap(),
        markers: Map<String, Long> = emptyMap(),
        bedtimeRemindedFor: Long = 0L,
        reminders: Boolean = true
    ) = FocusPlannerState(session, configs, custom, schedules, markers, bedtimeRemindedFor, reminders)

    private fun mutable(session: ActiveFocusSession? = null) = FocusMutableState(session, emptyList(), emptyMap(), 0L)

    // ---- session completion -------------------------------------------------

    @Test fun `nothing is due and nothing is armed with no session or schedules`() {
        val now = at(2026, 11, 29, 10)
        assertTrue(FocusPlanner.due(now, zone, state()).isEmpty())
        assertNull(FocusPlanner.nextWakeAt(now, zone, state()))
    }

    @Test fun `the alarm is armed for the planned end and completes the session there`() {
        val start = at(2026, 11, 29, 10)
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 50 * min)
        assertEquals(start + 50 * min, FocusPlanner.nextWakeAt(start + 5 * min, zone, state(s)))

        val actions = FocusPlanner.due(start + 50 * min, zone, state(s))
        val complete = actions.single() as FocusAction.CompleteSession
        assertTrue(complete.record.completed)

        val after = FocusTransitions.apply(mutable(s), actions, start + 50 * min)
        assertNull(after.session)
        assertEquals(listOf(complete.record), after.history)
    }

    @Test fun `a paused session arms nothing for its end and never completes`() {
        val start = at(2026, 11, 29, 10)
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 25 * min).pause(start + 5 * min)
        assertNull(FocusPlanner.nextWakeAt(start + 60 * min, zone, state(s)))
        assertTrue(FocusPlanner.due(start + 600 * min, zone, state(s)).isEmpty())
    }

    @Test fun `a duplicated alarm after completion does nothing`() {
        val start = at(2026, 11, 29, 10)
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 25 * min)
        val first = FocusTransitions.apply(mutable(s), FocusPlanner.due(start + 25 * min, zone, state(s)), start + 25 * min)
        val again = FocusPlanner.due(start + 26 * min, zone, state(first.session))
        assertTrue(again.isEmpty())
    }

    // ---- reminders -----------------------------------------------------------

    @Test fun `study break reminders fire once per interval of focused time`() {
        val start = at(2026, 11, 29, 10)
        val configs = mapOf(FocusMode.STUDY to FocusModeConfig(durationMinutes = 90, reminderEveryMinutes = 25))
        var s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 90 * min)
        assertEquals(start + 25 * min, FocusPlanner.nextWakeAt(start, zone, state(s, configs)))

        val due = FocusPlanner.due(start + 25 * min, zone, state(s, configs))
        assertEquals(listOf(FocusAction.IntervalReminder(1)), due)
        s = FocusTransitions.apply(mutable(s), due, start + 25 * min).session!!
        // A late duplicate of the same alarm does not repeat the reminder.
        assertTrue(FocusPlanner.due(start + 27 * min, zone, state(s, configs)).isEmpty())
        assertEquals(start + 50 * min, FocusPlanner.nextWakeAt(start + 27 * min, zone, state(s, configs)))
    }

    @Test fun `reminders follow focused time, so a break pushes them back`() {
        val start = at(2026, 11, 29, 10)
        val configs = mapOf(FocusMode.WORK to FocusModeConfig(durationMinutes = 120, reminderEveryMinutes = 30))
        val s = FocusSessions.start(FocusMode.WORK, "Work", SessionOrigin.MANUAL, start, 120 * min)
            .pause(start + 10 * min).resume(start + 40 * min)
        assertEquals(start + 60 * min, FocusPlanner.nextWakeAt(start + 41 * min, zone, state(s, configs)))
    }

    @Test fun `reminders are neither due nor armed when the user turned them off`() {
        val start = at(2026, 11, 29, 10)
        val configs = mapOf(FocusMode.STUDY to FocusModeConfig(durationMinutes = 90, reminderEveryMinutes = 25))
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 90 * min)
        val off = state(s, configs, reminders = false)
        assertTrue(FocusPlanner.due(start + 30 * min, zone, off).isEmpty())
        // Only the planned end remains (it records the session even without notifications).
        assertEquals(start + 90 * min, FocusPlanner.nextWakeAt(start, zone, off))
    }

    @Test fun `a reminder that would coincide with the end is not armed separately`() {
        val start = at(2026, 11, 29, 10)
        val configs = mapOf(FocusMode.STUDY to FocusModeConfig(durationMinutes = 50, reminderEveryMinutes = 50))
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 50 * min)
        assertEquals(start + 50 * min, FocusPlanner.nextWakeAt(start, zone, state(s, configs)))
        val due = FocusPlanner.due(start + 50 * min, zone, state(s, configs))
        assertEquals(1, due.size)
        assertTrue(due.single() is FocusAction.CompleteSession)
    }

    // ---- bedtime ---------------------------------------------------------------

    @Test fun `bedtime reminder fires once before the Sleep schedule`() {
        val configs = mapOf(FocusMode.SLEEP to FocusModeConfig(durationMinutes = 480, bedtimeReminderMinutes = 30))
        val schedules = mapOf(FocusMode.SLEEP to window(23, 7))
        val evening = at(2026, 11, 29, 20)
        assertEquals(at(2026, 11, 29, 22, 30), FocusPlanner.nextWakeAt(evening, zone, state(configs = configs, schedules = schedules)))

        val reminderTime = at(2026, 11, 29, 22, 30)
        val due = FocusPlanner.due(reminderTime, zone, state(configs = configs, schedules = schedules))
        assertEquals(listOf(FocusAction.BedtimeReminder(at(2026, 11, 29, 23))), due)

        val reminded = state(configs = configs, schedules = schedules, bedtimeRemindedFor = at(2026, 11, 29, 23))
        assertTrue(FocusPlanner.due(reminderTime + 5 * min, zone, reminded).isEmpty())
        // The next one is tomorrow's.
        assertEquals(at(2026, 11, 30, 22, 30), FocusPlanner.nextWakeAt(reminderTime + 5 * min, zone, reminded))
    }

    @Test fun `no bedtime reminder without an enabled Sleep schedule`() {
        val configs = mapOf(FocusMode.SLEEP to FocusModeConfig(durationMinutes = 480, bedtimeReminderMinutes = 30))
        val disabled = state(configs = configs, schedules = mapOf(FocusMode.SLEEP to window(23, 7, enabled = false)))
        val now = at(2026, 11, 29, 22, 45)
        assertTrue(FocusPlanner.due(now, zone, disabled).isEmpty())
        assertNull(FocusPlanner.nextWakeAt(now, zone, disabled))
    }

    // ---- scheduled sessions -------------------------------------------------

    @Test fun `a Work schedule starts a tracked session until the window ends, once`() {
        val configs = mapOf(FocusMode.WORK to FocusModeConfig(durationMinutes = 90, sessionOnSchedule = true))
        val schedules = mapOf(FocusMode.WORK to window(9, 17))
        val before = at(2026, 11, 30, 8)
        assertEquals(at(2026, 11, 30, 9), FocusPlanner.nextWakeAt(before, zone, state(configs = configs, schedules = schedules)))

        val nine = at(2026, 11, 30, 9)
        val due = FocusPlanner.due(nine, zone, state(configs = configs, schedules = schedules))
        val start = due.single() as FocusAction.StartScheduled
        assertEquals(FocusMode.WORK, start.source.mode)

        val after = FocusTransitions.apply(mutable(), due, nine)
        val s = after.session!!
        assertEquals(SessionOrigin.SCHEDULED, s.origin)
        assertEquals(8 * 60 * min, s.plannedMillis)
        assertEquals(nine, after.scheduleMarkers["WORK"])

        // The user ends it early: the same window must not start again.
        val stopped = FocusTransitions.stop(after, at(2026, 11, 30, 11))
        val again = FocusPlanner.due(at(2026, 11, 30, 11, 1), zone,
            state(configs = configs, schedules = schedules, markers = stopped.scheduleMarkers))
        assertTrue(again.isEmpty())
    }

    @Test fun `schedules only start sessions when the mode opted in`() {
        val schedules = mapOf(FocusMode.WORK to window(9, 17))
        assertTrue(FocusPlanner.due(at(2026, 11, 30, 10), zone, state(schedules = schedules)).isEmpty())
        assertNull(FocusPlanner.nextWakeAt(at(2026, 11, 30, 8), zone, state(schedules = schedules)))
    }

    @Test fun `starting after boot mid-window plans only the remainder`() {
        val configs = mapOf(FocusMode.SLEEP to FocusModeConfig(durationMinutes = 480, sessionOnSchedule = true))
        val schedules = mapOf(FocusMode.SLEEP to window(23, 7))
        val boot = at(2026, 11, 30, 2)
        val due = FocusPlanner.due(boot, zone, state(configs = configs, schedules = schedules))
        val start = due.single() as FocusAction.StartScheduled
        assertEquals(at(2026, 11, 29, 23), start.window.startMillis)
        val s = FocusTransitions.apply(mutable(), due, boot).session!!
        assertEquals(5 * 60 * min, s.plannedMillis)
    }

    @Test fun `a window that opens during another session is skipped, not queued`() {
        val configs = mapOf(FocusMode.WORK to FocusModeConfig(durationMinutes = 90, sessionOnSchedule = true))
        val schedules = mapOf(FocusMode.WORK to window(9, 17))
        val manual = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, at(2026, 11, 30, 8, 30), 60 * min)
        val due = FocusPlanner.due(at(2026, 11, 30, 9), zone, state(manual, configs, schedules = schedules))
        assertEquals(listOf(FocusAction.SkipScheduled("WORK", at(2026, 11, 30, 9))), due)
        val after = FocusTransitions.apply(mutable(manual), due, at(2026, 11, 30, 9))
        assertEquals(manual, after.session)
    }

    @Test fun `a custom schedule starts a custom session with its own name`() {
        val mode = CustomFocusMode(id = "c_read", name = "Reading", schedule = window(21, 22))
        val due = FocusPlanner.due(at(2026, 11, 30, 21), zone, state(custom = listOf(mode)))
        val s = FocusTransitions.apply(mutable(), due, at(2026, 11, 30, 21)).session!!
        assertEquals(FocusMode.CUSTOM, s.mode)
        assertEquals("c_read", s.customId)
        assertEquals("Reading", s.label)
        assertEquals(60 * min, s.plannedMillis)
    }

    @Test fun `a session completing at a window start hands over to the scheduled session`() {
        val configs = mapOf(FocusMode.WORK to FocusModeConfig(durationMinutes = 90, sessionOnSchedule = true))
        val schedules = mapOf(FocusMode.WORK to window(9, 17))
        val manual = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, at(2026, 11, 30, 8), 60 * min)
        val nine = at(2026, 11, 30, 9)
        val due = FocusPlanner.due(nine, zone, state(manual, configs, schedules = schedules))
        assertTrue(due[0] is FocusAction.CompleteSession)
        assertTrue(due[1] is FocusAction.StartScheduled)
        val after = FocusTransitions.apply(mutable(manual), due, nine)
        assertEquals(FocusMode.WORK, after.session!!.mode)
        assertEquals(1, after.history.size)
    }

    @Test fun `schedule days are respected`() {
        val mode = CustomFocusMode(id = "c_gym", name = "Gym", schedule = window(18, 19, days = setOf(DayOfWeek.MONDAY)))
        // 2026-11-29 is a Sunday; the next window is Monday 18:00.
        assertTrue(FocusPlanner.due(at(2026, 11, 29, 18, 30), zone, state(custom = listOf(mode))).isEmpty())
        assertEquals(at(2026, 11, 30, 18), FocusPlanner.nextWakeAt(at(2026, 11, 29, 18, 30), zone, state(custom = listOf(mode))))
    }

    // ---- time zones ------------------------------------------------------------

    @Test fun `schedules are local wall-clock times re-resolved in a new time zone`() {
        val mode = CustomFocusMode(id = "c_x", name = "X", schedule = window(9, 10))
        val now = at(2026, 11, 30, 3, z = ZoneId.of("UTC"))
        val inKolkata = FocusPlanner.nextWakeAt(now, ZoneId.of("Asia/Kolkata"), state(custom = listOf(mode)))
        val inLondon = FocusPlanner.nextWakeAt(now, ZoneId.of("Europe/London"), state(custom = listOf(mode)))
        assertEquals(at(2026, 11, 30, 9, z = ZoneId.of("Asia/Kolkata")), inKolkata)
        assertEquals(at(2026, 11, 30, 9, z = ZoneId.of("Europe/London")), inLondon)
    }

    @Test fun `a session timer is absolute and does not move with the time zone`() {
        val start = at(2026, 11, 29, 10)
        val s = FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, start, 50 * min)
        val a = FocusPlanner.nextWakeAt(start + min, ZoneId.of("Asia/Kolkata"), state(s))
        val b = FocusPlanner.nextWakeAt(start + min, ZoneId.of("America/New_York"), state(s))
        assertEquals(a, b)
    }

    @Test fun `a DST gap start still produces a window`() {
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08 02:00-03:00 does not exist in New York.
        val schedule = ProfileSchedule(true, LocalTime.of(2, 30), LocalTime.of(4, 0), everyDay)
        val w = FocusSchedules.nextWindowAfter(schedule, at(2026, 3, 8, 0, z = ny), ny)
        assertNotNull(w)
        assertTrue(w!!.endMillis > w.startMillis)
    }

    @Test fun `overnight windows are found from both sides of midnight`() {
        val schedule = window(22, 6)
        assertNotNull(FocusSchedules.windowContaining(schedule, at(2026, 11, 29, 23), zone))
        assertNotNull(FocusSchedules.windowContaining(schedule, at(2026, 11, 30, 5), zone))
        assertNull(FocusSchedules.windowContaining(schedule, at(2026, 11, 30, 12), zone))
    }

    // ---- manual commands -------------------------------------------------------

    @Test fun `manual start never replaces a running session`() {
        val start = at(2026, 11, 29, 10)
        val running = FocusTransitions.startManual(mutable(), FocusMode.WORK, "Work", 90 * min, start)
        assertNotNull(running.session)
        val again = FocusTransitions.startManual(running, FocusMode.STUDY, "Study", 25 * min, start + min)
        assertEquals(running, again)
    }

    @Test fun `pause, resume and stop through transitions record the session`() {
        val start = at(2026, 11, 29, 10)
        var m = FocusTransitions.startManual(mutable(), FocusMode.STUDY, "Study", 50 * min, start)
        m = FocusTransitions.pause(m, start + 10 * min)
        m = FocusTransitions.resume(m, start + 20 * min)
        m = FocusTransitions.stop(m, start + 30 * min)
        assertNull(m.session)
        assertEquals(20 * min, m.history.single().focusedMillis)
        // Stop with nothing running is a no-op.
        assertEquals(m, FocusTransitions.stop(m, start + 40 * min))
    }
}
