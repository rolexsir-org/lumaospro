package com.lumaos.pro.launcher.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Navigation rules for the first-run walkthrough. Pure JVM: no Android, no
 * Compose, no DataStore, so the ordering and skip semantics can be verified
 * anywhere.
 *
 * The scenarios map to the requested test matrix: fresh install (the flow
 * starts at Welcome and ends at Complete), skipping optional tutorial steps
 * (every tutorial step can jump to the Home-role question and nothing else),
 * and replay (same steps, different mode).
 */
class OnboardingFlowTest {

    @Test
    fun `the walkthrough has exactly six steps in the requested order`() {
        assertEquals(
            listOf(
                OnboardingStep.WELCOME,
                OnboardingStep.GESTURES,
                OnboardingStep.PERSONALIZE,
                OnboardingStep.FOCUS_PROTECTION,
                OnboardingStep.HOME_ROLE,
                OnboardingStep.COMPLETE
            ),
            OnboardingFlow.steps
        )
        assertEquals(6, OnboardingFlow.totalSteps)
    }

    @Test
    fun `a fresh install starts on the welcome step`() {
        val state = OnboardingFlow.initial(OnboardingMode.FIRST_RUN)
        assertEquals(OnboardingStep.WELCOME, state.step)
        assertEquals(OnboardingMode.FIRST_RUN, state.mode)
        assertTrue(OnboardingFlow.isFirstStep(state.step))
        assertFalse(OnboardingFlow.isLastStep(state.step))
    }

    @Test
    fun `next visits every step once and then stops`() {
        var state = OnboardingFlow.initial(OnboardingMode.FIRST_RUN)
        val visited = mutableListOf(state.step)
        while (true) {
            val next = OnboardingFlow.next(state) ?: break
            state = next
            visited += state.step
        }
        assertEquals(OnboardingFlow.steps, visited)
        assertTrue(OnboardingFlow.isLastStep(state.step))
        // Complete is terminal: the caller finishes instead of navigating on.
        assertNull(OnboardingFlow.next(state))
    }

    @Test
    fun `back walks the same steps in reverse and stops at the start`() {
        var state = OnboardingState(OnboardingStep.COMPLETE, OnboardingMode.FIRST_RUN)
        val visited = mutableListOf(state.step)
        while (true) {
            val previous = OnboardingFlow.previous(state) ?: break
            state = previous
            visited += state.step
        }
        assertEquals(OnboardingFlow.steps.reversed(), visited)
        assertNull(OnboardingFlow.previous(state))
    }

    @Test
    fun `only the tutorial steps between welcome and the home role are optional`() {
        assertEquals(
            listOf(
                OnboardingStep.GESTURES,
                OnboardingStep.PERSONALIZE,
                OnboardingStep.FOCUS_PROTECTION
            ),
            OnboardingFlow.steps.filter { it.optionalTutorial }
        )
        // Skippable is slightly wider than optional: the welcome screen may also
        // jump ahead, but it is not an "optional tutorial step".
        OnboardingFlow.steps.forEachIndexed { index, step ->
            assertEquals(
                index < OnboardingFlow.steps.indexOf(OnboardingStep.HOME_ROLE),
                OnboardingFlow.canSkipTour(step)
            )
        }
    }

    @Test
    fun `skipping the tour leaves every tutorial step for the home role question`() {
        val tutorial = OnboardingFlow.steps.filter { it.optionalTutorial }
        assertTrue(tutorial.isNotEmpty())
        tutorial.forEach { step ->
            val skipped = OnboardingFlow.skipTour(OnboardingState(step, OnboardingMode.FIRST_RUN))
            assertEquals(
                "skipping from $step must still ask about the Home role",
                OnboardingStep.HOME_ROLE,
                skipped.step
            )
            assertEquals(OnboardingMode.FIRST_RUN, skipped.mode)
        }
    }

    @Test
    fun `the welcome screen can also leave the tour for the home role question`() {
        // The welcome screen says "Skip the rest of the tour"; it must not be a
        // dead button, and it must still not bypass the Home-role decision.
        val skipped = OnboardingFlow.skipTour(OnboardingState(OnboardingStep.WELCOME, OnboardingMode.FIRST_RUN))
        assertEquals(OnboardingStep.HOME_ROLE, skipped.step)
        assertTrue(OnboardingFlow.canSkipTour(OnboardingStep.WELCOME))
    }

    @Test
    fun `skipping at or after the home role changes nothing`() {
        listOf(OnboardingStep.HOME_ROLE, OnboardingStep.COMPLETE).forEach { step ->
            val state = OnboardingState(step, OnboardingMode.FIRST_RUN)
            assertEquals(state, OnboardingFlow.skipTour(state))
            assertFalse(OnboardingFlow.canSkipTour(step))
        }
    }

    @Test
    fun `the focus protection step continues straight to the home role step`() {
        // There is no permission step any more: Focus Protection asks for
        // nothing during onboarding, and the next stop is the Home role.
        val afterFocus = OnboardingFlow.next(
            OnboardingState(OnboardingStep.FOCUS_PROTECTION, OnboardingMode.FIRST_RUN)
        )
        assertEquals(OnboardingStep.HOME_ROLE, afterFocus?.step)
    }

    @Test
    fun `no onboarding step is an accessibility step`() {
        assertTrue(OnboardingStep.entries.none { it.name.contains("ACCESSIBILITY") })
    }

    @Test
    fun `step numbers are one based and cover the whole flow`() {
        assertEquals(1, OnboardingFlow.stepNumber(OnboardingStep.WELCOME))
        assertEquals(4, OnboardingFlow.stepNumber(OnboardingStep.FOCUS_PROTECTION))
        assertEquals(5, OnboardingFlow.stepNumber(OnboardingStep.HOME_ROLE))
        assertEquals(6, OnboardingFlow.stepNumber(OnboardingStep.COMPLETE))
    }

    @Test
    fun `replay uses the same steps and is a distinct mode`() {
        val replay = OnboardingFlow.initial(OnboardingMode.REPLAY)
        assertEquals(OnboardingMode.REPLAY, replay.mode)
        assertEquals(OnboardingFlow.steps, listOf(replay.step) + generateSequence(replay) { OnboardingFlow.next(it) }
            .drop(1)
            .map { it.step }
            .toList())
        assertEquals(
            OnboardingStep.HOME_ROLE,
            OnboardingFlow.skipTour(OnboardingState(OnboardingStep.PERSONALIZE, OnboardingMode.REPLAY)).step
        )
    }

    @Test
    fun `mode parsing accepts the two known values and ignores anything else`() {
        assertEquals(OnboardingMode.FIRST_RUN, OnboardingMode.fromExtra("FIRST_RUN"))
        assertEquals(OnboardingMode.FIRST_RUN, OnboardingMode.fromExtra("first_run"))
        assertEquals(OnboardingMode.REPLAY, OnboardingMode.fromExtra("REPLAY"))
        assertEquals(OnboardingMode.REPLAY, OnboardingMode.fromExtra("Replay"))
        assertNull(OnboardingMode.fromExtra(null))
        assertNull(OnboardingMode.fromExtra(""))
        assertNull(OnboardingMode.fromExtra("SOMETHING_ELSE"))
    }

    @Test
    fun `an absent mode extra falls back to first run`() {
        // This is exactly what the activity does with the intent extra.
        val mode = OnboardingMode.fromExtra(null) ?: OnboardingMode.FIRST_RUN
        assertEquals(OnboardingMode.FIRST_RUN, mode)
    }
}
