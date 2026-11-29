package com.lumaos.pro.launcher.focus

import com.lumaos.pro.launcher.context.ProfileSchedule
import com.lumaos.pro.launcher.core.model.ComponentKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Session lifecycle: start, pause, resume, complete, early end, codecs and progress. */
class FocusSessionTest {

    private val t0 = 1_700_000_000_000L
    private val min = 60_000L

    private fun session(planned: Long = 50 * min) =
        FocusSessions.start(FocusMode.STUDY, "Study", SessionOrigin.MANUAL, t0, planned)

    @Test fun `a started session counts focused time from its start`() {
        val s = session()
        assertEquals(0L, s.focusedMillis(t0))
        assertEquals(10 * min, s.focusedMillis(t0 + 10 * min))
        assertEquals(40 * min, s.remainingMillis(t0 + 10 * min))
        assertFalse(s.isComplete(t0 + 10 * min))
    }

    @Test fun `paused time never counts and resume continues where it left off`() {
        val paused = session().pause(t0 + 10 * min)
        assertTrue(paused.isPaused)
        // An hour on a break changes nothing.
        assertEquals(10 * min, paused.focusedMillis(t0 + 70 * min))
        assertFalse(paused.isComplete(t0 + 500 * min))
        assertNull(paused.plannedEndAt(t0 + 70 * min))

        val resumed = paused.resume(t0 + 70 * min)
        assertFalse(resumed.isPaused)
        assertEquals(60 * min, resumed.pausedTotalMillis)
        assertEquals(15 * min, resumed.focusedMillis(t0 + 75 * min))
        assertEquals(t0 + 110 * min, resumed.plannedEndAt(t0 + 75 * min))
    }

    @Test fun `pause and resume are idempotent`() {
        val paused = session().pause(t0 + min)
        assertEquals(paused, paused.pause(t0 + 5 * min))
        val running = session()
        assertEquals(running, running.resume(t0 + 5 * min))
    }

    @Test fun `a session that reached its plan completes at the planned moment`() {
        val s = session(planned = 25 * min)
        // A late alarm (Doze) runs 9 minutes after the plan was reached.
        val record = FocusSessions.finish(s, t0 + 34 * min)
        assertTrue(record.completed)
        assertEquals(25 * min, record.focusedMillis)
        assertEquals(t0 + 25 * min, record.endedAt)
    }

    @Test fun `completion includes paused time in the end moment`() {
        val s = session(planned = 25 * min).pause(t0 + 10 * min).resume(t0 + 20 * min)
        val record = FocusSessions.finish(s, t0 + 40 * min)
        assertTrue(record.completed)
        assertEquals(t0 + 35 * min, record.endedAt)
    }

    @Test fun `ending early records focused time and is not completed`() {
        val record = FocusSessions.finish(session(), t0 + 20 * min)
        assertFalse(record.completed)
        assertEquals(20 * min, record.focusedMillis)
        assertEquals(t0 + 20 * min, record.endedAt)
    }

    @Test fun `ending while paused ends at the pause`() {
        val record = FocusSessions.finish(session().pause(t0 + 5 * min), t0 + 30 * min)
        assertFalse(record.completed)
        assertEquals(5 * min, record.focusedMillis)
        assertEquals(t0 + 5 * min, record.endedAt)
    }

    @Test fun `a clock moved backwards never produces negative time`() {
        val s = session()
        assertEquals(0L, s.focusedMillis(t0 - 10 * min))
        assertEquals(50 * min, s.remainingMillis(t0 - 10 * min))
    }

    @Test fun `history is newest first and bounded`() {
        var history = emptyList<FocusSessionRecord>()
        repeat(FocusSessions.HISTORY_LIMIT + 5) { i ->
            history = FocusSessions.appendHistory(history, FocusSessions.finish(session(planned = 600 * min), t0 + i * min))
        }
        assertEquals(FocusSessions.HISTORY_LIMIT, history.size)
        assertEquals(t0 + (FocusSessions.HISTORY_LIMIT + 4) * min, history.first().endedAt)
    }

    @Test fun `session codec round-trips every field, including a paused custom session`() {
        val s = FocusSessions.start(FocusMode.CUSTOM, "Deep; work|1", SessionOrigin.SCHEDULED, t0, 30 * min, "c_ab12")
            .pause(t0 + 3 * min).copy(remindersSent = 2)
        assertEquals(s, FocusCodec.decodeSession(FocusCodec.encodeSession(s)))
        assertNull(FocusCodec.encodeSession(null))
    }

    @Test fun `built-in sessions never carry a custom id`() {
        val s = FocusSessions.start(FocusMode.WORK, "Work", SessionOrigin.MANUAL, t0, 30 * min, "c_x")
        assertNull(s.customId)
    }

    @Test fun `corrupt session data decodes to no session instead of crashing`() {
        listOf("", "garbage", "STUDY;;Study;MANUAL;notanumber;1;1;1;1", "NOPE;;x;MANUAL;1;1;-1;0;0", "STUDY;;Study;MANUAL;0;100;-1;0;0")
            .forEach { assertNull(it, FocusCodec.decodeSession(it)) }
    }

    @Test fun `history codec skips a corrupt entry and keeps the rest`() {
        val good = FocusSessions.finish(session(), t0 + 50 * min)
        val raw = FocusCodec.encodeHistory(listOf(good)) + "\nbroken;line"
        assertEquals(listOf(good), FocusCodec.decodeHistory(raw))
    }

    @Test fun `custom modes round-trip with name, duration, schedule and apps`() {
        val mode = CustomFocusMode(
            id = "c_1",
            name = "Reading; quiet",
            durationMinutes = 45,
            schedule = ProfileSchedule(true, LocalTime.of(21, 0), LocalTime.of(22, 30), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            apps = setOf(ComponentKey("com.example.books", "com.example.books.Main")),
            reminderEveryMinutes = 15
        )
        assertEquals(listOf(mode), FocusCodec.decodeCustomModes(FocusCodec.encodeCustomModes(listOf(mode))))
    }

    @Test fun `custom modes are bounded, unique and require the custom id prefix`() {
        val modes = (1..6).map { CustomFocusMode(id = "c_$it", name = "M$it") } + CustomFocusMode(id = "c_1", name = "dup")
        val decoded = FocusCodec.decodeCustomModes(FocusCodec.encodeCustomModes(modes))
        assertEquals(CustomFocusMode.MAX_MODES, decoded.size)
        assertEquals(decoded.map { it.id }.distinct(), decoded.map { it.id })
        assertTrue(FocusCodec.decodeCustomModes(FocusCodec.encodeCustomModes(listOf(CustomFocusMode(id = "STUDY", name = "x")))).isEmpty())
    }

    @Test fun `custom names are trimmed, bounded and never blank`() {
        assertEquals("Deep work", CustomFocusMode.cleanName("  Deep    work ", "Custom"))
        assertEquals("Custom", CustomFocusMode.cleanName("   ", "Custom"))
        assertEquals(CustomFocusMode.MAX_NAME_LENGTH, CustomFocusMode.cleanName("x".repeat(80), "Custom").length)
    }

    @Test fun `mode config falls back to defaults and clamps values`() {
        assertEquals(FocusModeConfig.defaults(FocusMode.STUDY), FocusModeConfig.decode(null, FocusMode.STUDY))
        assertEquals(FocusModeConfig.defaults(FocusMode.WORK), FocusModeConfig.decode("1|2", FocusMode.WORK))
        val clamped = FocusModeConfig.decode("1|999|999|1", FocusMode.SLEEP)
        assertEquals(FocusModeConfig.MIN_DURATION, clamped.durationMinutes)
        assertEquals(240, clamped.reminderEveryMinutes)
        assertEquals(180, clamped.bedtimeReminderMinutes)
        assertTrue(clamped.sessionOnSchedule)
        val config = FocusModeConfig(90, 30, 0, true)
        assertEquals(config, FocusModeConfig.decode(FocusModeConfig.encode(config), FocusMode.WORK))
    }

    @Test fun `modes are distinct behaviour, not labels`() {
        assertEquals(50, FocusModeConfig.defaults(FocusMode.STUDY).durationMinutes)
        assertEquals(90, FocusModeConfig.defaults(FocusMode.WORK).durationMinutes)
        assertEquals(480, FocusModeConfig.defaults(FocusMode.SLEEP).durationMinutes)
        assertNull(FocusMode.CUSTOM.profile)
        assertNotNull(FocusMode.STUDY.profile)
    }

    @Test fun `progress counts today, the last seven days and a live streak`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.of(2026, 11, 29)
        fun at(date: LocalDate, h: Int) = date.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
        fun done(date: LocalDate, minutes: Long, completed: Boolean = true) = FocusSessionRecord(
            FocusMode.STUDY, "Study", SessionOrigin.MANUAL, at(date, 9), at(date, 9) + minutes * min,
            minutes * min, minutes * min, completed
        )
        val history = listOf(
            done(today, 25),
            done(today.minusDays(1), 50),
            done(today.minusDays(2), 50),
            done(today.minusDays(4), 50), // gap on day 3 breaks the streak
            done(today.minusDays(10), 50),
            done(today, 10, completed = false)
        )
        val now = at(today, 18)
        val active = FocusSessions.start(FocusMode.WORK, "Work", SessionOrigin.MANUAL, now - 15 * min, 60 * min)
        val progress = FocusProgress.compute(history, active, now, zone)
        assertEquals((25 + 10 + 15) * min, progress.todayFocusedMillis)
        assertEquals(4, progress.completedLast7Days)
        assertEquals(3, progress.streakDays)
        assertEquals(5, progress.totalCompleted)
    }

    @Test fun `a streak survives until a whole day is missed`() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 11, 29)
        fun rec(date: LocalDate) = date.atTime(8, 0).atZone(zone).toInstant().toEpochMilli().let {
            FocusSessionRecord(FocusMode.WORK, "Work", SessionOrigin.MANUAL, it, it + min, min, min, true)
        }
        val now = today.atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
        // Nothing yet today, but yesterday and the day before were done.
        assertEquals(2, FocusProgress.compute(listOf(rec(today.minusDays(1)), rec(today.minusDays(2))), null, now, zone).streakDays)
        assertEquals(0, FocusProgress.compute(listOf(rec(today.minusDays(2))), null, now, zone).streakDays)
    }

    @Test fun `durations and countdowns format compactly`() {
        assertEquals("0 min", FocusFormat.duration(0))
        assertEquals("25 min", FocusFormat.duration(25 * min))
        assertEquals("2 h", FocusFormat.duration(120 * min))
        assertEquals("1 h 30 min", FocusFormat.duration(90 * min))
        assertEquals("49:59", FocusFormat.clock(50 * min - 1_000L))
        assertEquals("1:00:00", FocusFormat.clock(60 * min))
        assertEquals("00:00", FocusFormat.clock(-5))
    }

    @Test fun `long map codec survives keys with separators`() {
        val map = mapOf("STUDY" to 1L, "c_a=b,c" to 2L)
        assertEquals(map, FocusCodec.decodeLongMap(FocusCodec.encodeLongMap(map)))
        assertEquals(mapOf("A" to 3L), FocusCodec.decodeLongMap("A=3,broken,=4,B=x"))
    }
}
