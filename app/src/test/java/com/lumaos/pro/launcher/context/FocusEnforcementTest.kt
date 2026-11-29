package com.lumaos.pro.launcher.context

import com.lumaos.pro.launcher.core.model.ComponentKey
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The launcher-level launch pause (the only "pause" Focus Protection has):
 * [ContextEngine.isRestricted] decides, [FocusEnforcement.unlockActive] lifts
 * it for an emergency unlock, and [FocusSafety] is never paused.
 */
class FocusEnforcementTest {

    private val own = "com.lumaos.pro.launcher"
    private val game = ComponentKey("com.example.game", "com.example.game.Play")
    private val now = 1_700_000_000_000L

    @Test fun `selected app is paused only in an enabled Work or Study context`() {
        val selected = setOf(game)
        assertTrue(ContextEngine.isRestricted(ContextProfile.WORK, true, selected, game))
        assertTrue(ContextEngine.isRestricted(ContextProfile.STUDY, true, selected, game))
        assertFalse(ContextEngine.isRestricted(ContextProfile.WORK, false, selected, game))
        assertFalse(ContextEngine.isRestricted(ContextProfile.PERSONAL, true, selected, game))
        assertFalse(ContextEngine.isRestricted(ContextProfile.SLEEP, true, selected, game))
    }

    @Test fun `unselected apps are never paused`() {
        val mail = ComponentKey("com.example.mail", "com.example.mail.Main")
        assertFalse(ContextEngine.isRestricted(ContextProfile.WORK, true, setOf(game), mail))
    }

    @Test fun `shortcuts are paused by package`() {
        assertTrue(ContextEngine.isPackageRestricted(ContextProfile.WORK, true, setOf(game), "com.example.game"))
        assertFalse(ContextEngine.isPackageRestricted(ContextProfile.WORK, true, setOf(game), "com.example.other"))
    }

    @Test fun `unexpired unlock for the active profile is active`() {
        assertTrue(FocusEnforcement.unlockActive(ContextProfile.WORK, ContextProfile.WORK, now + 60_000L, now))
    }

    @Test fun `unlock ends at the exact deadline`() {
        assertFalse(FocusEnforcement.unlockActive(ContextProfile.WORK, ContextProfile.WORK, now, now))
    }

    @Test fun `an unlock never leaks into another context`() {
        assertFalse(FocusEnforcement.unlockActive(ContextProfile.STUDY, ContextProfile.WORK, now + 60_000L, now))
        assertFalse(FocusEnforcement.unlockActive(ContextProfile.WORK, null, now + 60_000L, now))
    }

    @Test fun `system and own packages are always protected`() {
        for (pkg in FocusSafety.PROTECTED_PACKAGES + own) {
            assertTrue("must never pause $pkg", FocusSafety.isProtected(pkg, own))
        }
        assertFalse(FocusSafety.isProtected("com.example.game", own))
    }
}
