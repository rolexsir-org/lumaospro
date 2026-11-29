package com.lumaos.pro.launcher.core.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lumaos.pro.launcher.backup.BackupCodec
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.ProfileSchedule
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.focus.CustomFocusMode
import com.lumaos.pro.launcher.focus.FocusMode
import com.lumaos.pro.launcher.focus.FocusModeConfig
import com.lumaos.pro.launcher.focus.FocusPlanner
import com.lumaos.pro.launcher.focus.FocusTransitions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId

/**
 * Focus Protection persistence against a real DataStore file. A second
 * [LumaPrefs] over the same file is what a process death or reboot produces,
 * so "relaunched" here is the process-death recovery case.
 */
class FocusSessionPrefsTest {

    private val t0 = 1_700_000_000_000L
    private val min = 60_000L

    @Test
    fun `defaults are off, empty and per-mode`() = withDir { dir ->
        withStore(dir) { prefs ->
            assertNull(prefs.focusSession.first())
            assertTrue(prefs.focusHistory.first().isEmpty())
            assertTrue(prefs.focusCustomModes.first().isEmpty())
            assertFalse(prefs.focusRemindersEnabled.first())
            assertFalse(prefs.focusUsageSummaryEnabled.first())
            assertEquals(FocusModeConfig.defaults(FocusMode.WORK), prefs.focusModeConfigs.first()[FocusMode.WORK])
        }
    }

    @Test
    fun `mode settings persist across a relaunch`() = withDir { dir ->
        val sleep = FocusModeConfig(durationMinutes = 420, bedtimeReminderMinutes = 30, sessionOnSchedule = true)
        withStore(dir) { it.setFocusModeConfig(FocusMode.SLEEP, sleep) }
        withStore(dir) { relaunched ->
            assertEquals(sleep, relaunched.focusModeConfigs.first()[FocusMode.SLEEP])
            assertEquals(FocusModeConfig.defaults(FocusMode.STUDY), relaunched.focusModeConfigs.first()[FocusMode.STUDY])
        }
    }

    @Test
    fun `a running session survives process death with its exact timing`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.editFocus { _, m -> FocusTransitions.startManual(m, FocusMode.STUDY, "Study", 50 * min, t0) }
            prefs.editFocus { _, m -> FocusTransitions.pause(m, t0 + 10 * min) }
        }
        withStore(dir) { relaunched ->
            val s = relaunched.focusSession.first()!!
            assertTrue(s.isPaused)
            assertEquals(10 * min, s.focusedMillis(t0 + 90 * min))
            relaunched.editFocus { _, m -> FocusTransitions.resume(m, t0 + 20 * min) }
        }
        withStore(dir) { again ->
            val s = again.focusSession.first()!!
            assertFalse(s.isPaused)
            assertEquals(15 * min, s.focusedMillis(t0 + 25 * min))
        }
    }

    @Test
    fun `completion after process death clears the session and records it in one write`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.editFocus { _, m -> FocusTransitions.startManual(m, FocusMode.WORK, "Work", 25 * min, t0) }
        }
        // The process died; the alarm (or Settings, or boot) evaluates later.
        withStore(dir) { relaunched ->
            val now = t0 + 40 * min
            relaunched.editFocus { state, m -> FocusTransitions.apply(m, FocusPlanner.due(now, ZoneId.of("UTC"), state), now) }
            assertNull(relaunched.focusSession.first())
            val record = relaunched.focusHistory.first().single()
            assertTrue(record.completed)
            assertEquals(t0 + 25 * min, record.endedAt)
        }
        withStore(dir) { again ->
            // Evaluating again changes nothing: no duplicate record.
            again.editFocus { state, m -> FocusTransitions.apply(m, FocusPlanner.due(t0 + 41 * min, ZoneId.of("UTC"), state), t0 + 41 * min) }
            assertEquals(1, again.focusHistory.first().size)
        }
    }

    @Test
    fun `custom modes are created, updated, persisted and deleted`() = withDir { dir ->
        val mode = CustomFocusMode(id = "c_read", name = "Reading")
        withStore(dir) { prefs ->
            assertTrue(prefs.upsertCustomFocusMode(mode))
            val updated = mode.copy(
                durationMinutes = 40,
                schedule = ProfileSchedule(true, LocalTime.of(21, 0), LocalTime.of(22, 0), setOf(DayOfWeek.SUNDAY)),
                apps = setOf(ComponentKey("com.example.books", "com.example.books.Main"))
            )
            assertTrue(prefs.upsertCustomFocusMode(updated))
        }
        withStore(dir) { relaunched ->
            val stored = relaunched.focusCustomModes.first().single()
            assertEquals("Reading", stored.name)
            assertEquals(40, stored.durationMinutes)
            assertTrue(stored.schedule.enabled)
            assertEquals(1, stored.apps.size)
            relaunched.deleteCustomFocusMode("c_read")
            assertTrue(relaunched.focusCustomModes.first().isEmpty())
        }
    }

    @Test
    fun `custom modes are capped`() = withDir { dir ->
        withStore(dir) { prefs ->
            repeat(CustomFocusMode.MAX_MODES) { assertTrue(prefs.upsertCustomFocusMode(CustomFocusMode(id = "c_$it", name = "M$it"))) }
            assertFalse(prefs.upsertCustomFocusMode(CustomFocusMode(id = "c_extra", name = "Extra")))
            assertEquals(CustomFocusMode.MAX_MODES, prefs.focusCustomModes.first().size)
        }
    }

    @Test
    fun `schedule edits flow into the planner snapshot`() = withDir { dir ->
        withStore(dir) { prefs ->
            val work = ProfileSchedule(true, LocalTime.of(9, 0), LocalTime.of(17, 0), DayOfWeek.entries.toSet())
            prefs.setProfileSchedule(ContextProfile.WORK, work)
            prefs.setFocusModeConfig(FocusMode.WORK, FocusModeConfig(durationMinutes = 60, sessionOnSchedule = true))
            val state = prefs.focusPlannerState.first()
            assertEquals(work, state.builtInSchedules[FocusMode.WORK])
            assertTrue(state.sessionSchedules().any { it.mode == FocusMode.WORK })

            prefs.setProfileSchedule(ContextProfile.WORK, work.copy(start = LocalTime.of(10, 0)))
            assertEquals(LocalTime.of(10, 0), prefs.focusPlannerState.first().builtInSchedules[FocusMode.WORK]!!.start)
        }
    }

    @Test
    fun `markers for deleted custom modes are dropped`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.editFocus { _, m -> m.copy(scheduleMarkers = mapOf("c_gone" to 5L, "WORK" to 7L)) }
            assertEquals(mapOf("WORK" to 7L), prefs.focusPlannerState.first().scheduleMarkers)
        }
    }

    @Test
    fun `clearing history keeps modes and the running session`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.upsertCustomFocusMode(CustomFocusMode(id = "c_1", name = "One"))
            prefs.editFocus { _, m -> FocusTransitions.stop(FocusTransitions.startManual(m, FocusMode.STUDY, "Study", 25 * min, t0), t0 + min) }
            prefs.editFocus { _, m -> FocusTransitions.startManual(m, FocusMode.WORK, "Work", 25 * min, t0 + 2 * min) }
            assertEquals(1, prefs.focusHistory.first().size)
            prefs.clearFocusHistory()
            assertTrue(prefs.focusHistory.first().isEmpty())
            assertNotNull(prefs.focusSession.first())
            assertEquals(1, prefs.focusCustomModes.first().size)
        }
    }

    @Test
    fun `optional extras persist only when switched on and can be switched off`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.setFocusRemindersEnabled(true)
            prefs.setFocusUsageSummaryEnabled(true)
        }
        withStore(dir) { relaunched ->
            assertTrue(relaunched.focusRemindersEnabled.first())
            assertTrue(relaunched.focusUsageSummaryEnabled.first())
            relaunched.setFocusRemindersEnabled(false)
            relaunched.setFocusUsageSummaryEnabled(false)
            assertFalse(relaunched.focusRemindersEnabled.first())
            assertFalse(relaunched.focusUsageSummaryEnabled.first())
        }
    }

    @Test
    fun `the removed accessibility consent record is deleted on upgrade`() = withDir { dir ->
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "legacy.preferences_pb") }
            store.edit { p ->
                p[stringPreferencesKey("focus_access_consent_state")] = "GRANTED"
                p[intPreferencesKey("focus_access_consent_version")] = 1
                p[longPreferencesKey("focus_access_consent_at")] = t0
                p[stringPreferencesKey("theme_id")] = "midnight"
            }
            val prefs = LumaPrefs(store)
            prefs.removeLegacyFocusAccessConsent()
            val keys = store.data.first().asMap().keys.map { it.name }.toSet()
            assertEquals(setOf("theme_id"), keys)
            prefs.removeLegacyFocusAccessConsent() // idempotent
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test
    fun `backup carries mode settings but never live session data or permission opt-ins`() {
        assertNotNull(BackupCodec.expectedType("focus_custom_modes"))
        assertNotNull(BackupCodec.expectedType("focus_mode_config_study"))
        listOf(
            "focus_active_session", "focus_session_history", "focus_schedule_markers",
            "focus_bedtime_reminded_for", "focus_reminders_enabled", "focus_usage_summary_enabled",
            "focus_access_consent_state", "focus_access_consent_version", "focus_access_consent_at"
        ).forEach { assertNull(it, BackupCodec.expectedType(it)) }
    }
}
