package com.lumaos.pro.launcher.core.prefs

import com.lumaos.pro.launcher.backup.BackupCodec
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.controls.ShadeModePolicy
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ShadeModePrefsTest {
    private val work = ComponentKey("work.mail", "work.mail.Main")
    private val study = ComponentKey("study.notes", "study.notes.Main")

    @Test fun `all transitions project each context policy atomically`() = withDir { dir ->
        withStore(dir) { prefs ->
            ContextProfile.entries.forEach { profile ->
                val key = if (profile == ContextProfile.WORK) work else study
                prefs.setAppPinned(profile, key, true)
                prefs.setAppRestricted(profile, key, true)
                prefs.setShadePriorityApp(profile, key, true)
                prefs.setFocusEnabled(profile, true)
            }
            for (from in ContextProfile.entries) for (to in ContextProfile.entries) {
                prefs.setActiveContextProfile(from)
                prefs.setActiveContextProfile(to)
                val state = prefs.shadeModeState.first()
                val expected = if (to == ContextProfile.WORK) work else study
                assertEquals(to, state.profile)
                assertEquals(listOf(expected), state.pinned)
                assertEquals(setOf(expected), state.restricted)
                assertEquals(setOf(expected.packageName), state.notificationPriority)
                assertNotNull(state.profileSince)
            }
        }
    }

    @Test fun `focus actions reject stale profile or stale state and pause honors configured length`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.setActiveContextProfile(ContextProfile.WORK)
            assertFalse(prefs.setShadeFocusEnabled(ContextProfile.STUDY, false, true))
            assertTrue(prefs.setShadeFocusEnabled(ContextProfile.WORK, false, true))
            assertFalse(prefs.setShadeFocusEnabled(ContextProfile.WORK, false, true))
            prefs.setFocusUnlockMinutes(7)
            val before = System.currentTimeMillis()
            assertTrue(prefs.setShadeFocusPause(ContextProfile.WORK, 0L, true))
            val paused = prefs.shadeModeState.first()
            assertEquals(ContextProfile.WORK, paused.unlockProfile)
            assertTrue(paused.unlockUntil >= before + 7 * 60_000L)
            assertTrue(ShadeModePolicy.resolve(paused, before, "launcher").paused)
            assertFalse(prefs.setShadeFocusPause(ContextProfile.WORK, 0L, false))
            prefs.setActiveContextProfile(ContextProfile.STUDY)
            assertFalse(prefs.setShadeFocusPause(ContextProfile.WORK, paused.unlockUntil, false))
            assertFalse(ShadeModePolicy.resolve(prefs.shadeModeState.first(), before, "launcher").paused)
            prefs.setActiveContextProfile(ContextProfile.WORK)
            assertTrue(prefs.setShadeFocusPause(ContextProfile.WORK, paused.unlockUntil, false))
            assertEquals(0L, prefs.shadeModeState.first().unlockUntil)
            assertTrue(prefs.setShadeFocusEnabled(ContextProfile.WORK, true, false))
            assertNull(prefs.shadeModeState.first().focusSince)
        }
    }

    @Test fun `unsupported context rejects focus and unknown restored context safely falls back`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.setActiveContextProfile(ContextProfile.SLEEP)
            assertFalse(prefs.setShadeFocusEnabled(ContextProfile.SLEEP, false, true))
            assertFalse(prefs.setShadeFocusPause(ContextProfile.SLEEP, 0L, true))
            prefs.restoreFromBackup(mapOf("active_context_profile" to "UNKNOWN_FUTURE_MODE")) {
                BackupCodec.expectedType(it) != null
            }
            assertEquals(ContextProfile.PERSONAL, prefs.shadeModeState.first().profile)
        }
    }

    @Test fun `session priority and pause survive reopening but session clocks never travel in backups`() = withDir { dir ->
        var since: Long? = null
        var deadline = 0L
        withStore(dir) { prefs ->
            prefs.setActiveContextProfile(ContextProfile.WORK)
            prefs.setShadeFocusEnabled(ContextProfile.WORK, false, true)
            prefs.setShadeFocusPause(ContextProfile.WORK, 0L, true)
            prefs.setShadePriorityApp(ContextProfile.WORK, work, true)
            since = prefs.shadeModeState.first().profileSince
            deadline = prefs.shadeModeState.first().unlockUntil
        }
        withStore(dir) { prefs ->
            val restored = prefs.shadeModeState.first()
            assertEquals(since, restored.profileSince)
            assertEquals(deadline, restored.unlockUntil)
            assertEquals(setOf(work.packageName), restored.notificationPriority)
            assertTrue(restored.focusEnabled)
            prefs.setActiveContextProfile(ContextProfile.WORK)
            assertEquals(since, prefs.shadeModeState.first().profileSince)
            assertNull(BackupCodec.expectedType("context_active_since"))
            assertNull(BackupCodec.expectedType("focus_session_since_work"))
            assertEquals(BackupCodec.ValueType.STRING, BackupCodec.expectedType("shade_priority_work"))
            prefs.restoreFromBackup(mapOf("active_context_profile" to "STUDY")) { BackupCodec.expectedType(it) != null }
            assertNull(prefs.shadeModeState.first().profileSince)
            assertNull(prefs.shadeModeState.first().focusSince)
        }
    }

    @Test fun `priority is package wide reversible and independent per context`() = withDir { dir ->
        withStore(dir) { prefs ->
            val sibling = work.copy(className = "work.mail.Other")
            prefs.setShadePriorityApp(ContextProfile.WORK, work, true)
            prefs.setShadePriorityApp(ContextProfile.WORK, sibling, true)
            assertEquals(setOf(sibling), prefs.shadePriorityApps(ContextProfile.WORK).first())
            assertTrue(prefs.shadePriorityApps(ContextProfile.STUDY).first().isEmpty())
            prefs.setShadePriorityApp(ContextProfile.WORK, work, false)
            assertTrue(prefs.shadePriorityApps(ContextProfile.WORK).first().isEmpty())
            prefs.setShadePriorityApp(ContextProfile.STUDY, study, true)
            prefs.clearShadePriorityApps(ContextProfile.STUDY)
            assertTrue(prefs.shadePriorityApps(ContextProfile.STUDY).first().isEmpty())
        }
    }
}
