package com.lumaos.pro.launcher.focus

import com.lumaos.pro.launcher.context.ProfileSchedule
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A schedule window resolved to epoch millis in a concrete time zone. */
data class FocusWindow(val startMillis: Long, val endMillis: Long) {
    fun contains(now: Long): Boolean = now in startMillis until endMillis
}

/**
 * Local-time schedule arithmetic for [ProfileSchedule], shared by scheduled
 * sessions, custom-mode schedules and the bedtime reminder.
 *
 * Schedules are wall-clock (local) times. Each computation resolves them in
 * the zone passed in, so a time-zone change simply produces new instants on
 * the next evaluation; the boot/time-change receiver triggers that
 * re-evaluation. DST gaps resolve the way [java.time.ZonedDateTime] does
 * (a 02:30 start in a spring-forward gap becomes 03:30).
 */
object FocusSchedules {

    /** The window of [schedule] that contains [now], if any (overnight windows included). */
    fun windowContaining(schedule: ProfileSchedule, now: Long, zone: ZoneId): FocusWindow? {
        if (!schedule.enabled || schedule.start == schedule.end) return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (offset in -1L..0L) {
            val date = today.plusDays(offset)
            if (date.dayOfWeek !in schedule.days) continue
            val window = windowStartingOn(schedule, date.atTime(schedule.start), zone)
            if (window.contains(now)) return window
        }
        return null
    }

    /** The first window of [schedule] that starts strictly after [now]. */
    fun nextWindowAfter(schedule: ProfileSchedule, now: Long, zone: ZoneId): FocusWindow? {
        if (!schedule.enabled || schedule.start == schedule.end || schedule.days.isEmpty()) return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (offset in 0L..8L) {
            val date = today.plusDays(offset)
            if (date.dayOfWeek !in schedule.days) continue
            val window = windowStartingOn(schedule, date.atTime(schedule.start), zone)
            if (window.startMillis > now) return window
        }
        return null
    }

    private fun windowStartingOn(schedule: ProfileSchedule, start: LocalDateTime, zone: ZoneId): FocusWindow {
        val endDate = if (schedule.end > schedule.start) start.toLocalDate() else start.toLocalDate().plusDays(1)
        val end = endDate.atTime(schedule.end)
        return FocusWindow(
            start.atZone(zone).toInstant().toEpochMilli(),
            end.atZone(zone).toInstant().toEpochMilli()
        )
    }
}

/** Everything the planner needs, read from DataStore in one snapshot. */
data class FocusPlannerState(
    val session: ActiveFocusSession?,
    val configs: Map<FocusMode, FocusModeConfig>,
    val customModes: List<CustomFocusMode>,
    /** The Study/Work/Sleep context schedules (the existing per-profile schedules). */
    val builtInSchedules: Map<FocusMode, ProfileSchedule>,
    /** Schedule key ([FocusMode.name] or custom id) -> start of the last window already handled. */
    val scheduleMarkers: Map<String, Long>,
    val bedtimeRemindedFor: Long,
    val remindersEnabled: Boolean
) {
    fun config(mode: FocusMode): FocusModeConfig = configs[mode] ?: FocusModeConfig.defaults(mode)

    fun custom(id: String?): CustomFocusMode? = customModes.firstOrNull { it.id == id }

    /** Interval reminder length for the running session, in minutes (0 = off). */
    fun reminderMinutes(session: ActiveFocusSession): Int = when (session.mode) {
        FocusMode.CUSTOM -> custom(session.customId)?.reminderEveryMinutes ?: 0
        FocusMode.SLEEP -> 0
        else -> config(session.mode).reminderEveryMinutes
    }

    /** Every schedule that may start a tracked session, in priority order. */
    fun sessionSchedules(): List<ScheduledSource> = buildList {
        // Same priority as the context resolver: Sleep, then Work, then Study.
        for (mode in listOf(FocusMode.SLEEP, FocusMode.WORK, FocusMode.STUDY)) {
            val schedule = builtInSchedules[mode] ?: continue
            if (config(mode).sessionOnSchedule) add(ScheduledSource(mode.name, mode, null, mode.title, schedule))
        }
        customModes.forEach { add(ScheduledSource(it.id, FocusMode.CUSTOM, it.id, it.name, it.schedule)) }
    }
}

/** A schedule that can start a session: a built-in mode with "session on schedule", or a custom mode. */
data class ScheduledSource(
    val key: String,
    val mode: FocusMode,
    val customId: String?,
    val label: String,
    val schedule: ProfileSchedule
)

/** Something the alarm receiver must do now. */
sealed interface FocusAction {
    /** The running session reached its plan. */
    data class CompleteSession(val record: FocusSessionRecord) : FocusAction

    /** Study break / Work check-in reminder number [index]. */
    data class IntervalReminder(val index: Int) : FocusAction

    /** Bedtime reminder for the Sleep window starting at [sleepStartMillis]. */
    data class BedtimeReminder(val sleepStartMillis: Long) : FocusAction

    /** A schedule window is open and no session is running: start a session until the window ends. */
    data class StartScheduled(val source: ScheduledSource, val window: FocusWindow) : FocusAction

    /**
     * A schedule window opened while another session was already running. It
     * is marked as handled so it does not start the moment that session ends.
     */
    data class SkipScheduled(val key: String, val windowStart: Long) : FocusAction
}

/**
 * Pure decision logic for Focus Protection's single alarm.
 *
 * [due] answers "what must happen now"; [nextWakeAt] answers "when is the
 * next moment something could become due". The manager applies the actions,
 * persists the result, then arms one inexact alarm for [nextWakeAt]. Every
 * action is idempotent against its persisted marker (session cleared,
 * remindersSent, bedtimeRemindedFor, scheduleMarkers), so a duplicated or
 * late alarm can never repeat a notification or restart a session.
 */
object FocusPlanner {

    private const val MINUTE = 60_000L

    fun due(now: Long, zone: ZoneId, state: FocusPlannerState): List<FocusAction> {
        val actions = mutableListOf<FocusAction>()
        val session = state.session
        if (session != null) {
            if (session.isComplete(now)) {
                actions += FocusAction.CompleteSession(FocusSessions.finish(session, now))
            } else if (state.remindersEnabled && !session.isPaused) {
                val every = state.reminderMinutes(session)
                if (every > 0) {
                    val index = (session.focusedMillis(now) / (every * MINUTE)).toInt()
                    if (index >= 1 && index > session.remindersSent) actions += FocusAction.IntervalReminder(index)
                }
            }
        }
        bedtimeDue(now, zone, state)?.let { actions += it }
        // Only one session runs at a time; a running session always wins over a schedule.
        val sessionWillBeFree = session == null || actions.any { it is FocusAction.CompleteSession }
        var started = false
        for (source in state.sessionSchedules()) {
            val window = FocusSchedules.windowContaining(source.schedule, now, zone) ?: continue
            if (state.scheduleMarkers[source.key] == window.startMillis) continue
            actions += if (sessionWillBeFree && !started &&
                window.endMillis - now > ActiveFocusSession.COMPLETION_TOLERANCE_MILLIS
            ) {
                started = true
                FocusAction.StartScheduled(source, window)
            } else {
                FocusAction.SkipScheduled(source.key, window.startMillis)
            }
        }
        return actions
    }

    fun nextWakeAt(now: Long, zone: ZoneId, state: FocusPlannerState): Long? {
        val candidates = mutableListOf<Long>()
        val session = state.session
        if (session != null && !session.isPaused) {
            val end = session.plannedEndAt(now)
            if (end != null) candidates += end
            val every = state.reminderMinutes(session)
            if (state.remindersEnabled && every > 0) {
                val step = every * MINUTE
                val focused = session.focusedMillis(now)
                val nextIndex = maxOf(focused / step + 1, session.remindersSent.toLong() + 1)
                val at = now + (nextIndex * step - focused)
                if (end == null || at < end) candidates += at
            }
        }
        nextBedtimeReminderAt(now, zone, state)?.let { candidates += it }
        for (source in state.sessionSchedules()) {
            FocusSchedules.nextWindowAfter(source.schedule, now, zone)?.let { candidates += it.startMillis }
        }
        return candidates.filter { it > now }.minOrNull()
    }

    private fun bedtimeEnabled(state: FocusPlannerState): Int {
        if (!state.remindersEnabled) return 0
        return state.config(FocusMode.SLEEP).bedtimeReminderMinutes
    }

    private fun bedtimeDue(now: Long, zone: ZoneId, state: FocusPlannerState): FocusAction? {
        val lead = bedtimeEnabled(state)
        if (lead <= 0) return null
        val next = FocusSchedules.nextWindowAfter(state.builtInSchedules[FocusMode.SLEEP] ?: return null, now, zone) ?: return null
        if (now < next.startMillis - lead * MINUTE) return null
        if (state.bedtimeRemindedFor == next.startMillis) return null
        return FocusAction.BedtimeReminder(next.startMillis)
    }

    private fun nextBedtimeReminderAt(now: Long, zone: ZoneId, state: FocusPlannerState): Long? {
        val lead = bedtimeEnabled(state)
        if (lead <= 0) return null
        var from = now
        // At most two lookups: the upcoming bedtime may already be inside its
        // reminder lead (and reminded), in which case the one after is next.
        repeat(2) {
            val window = FocusSchedules.nextWindowAfter(state.builtInSchedules[FocusMode.SLEEP] ?: return null, from, zone) ?: return null
            val at = window.startMillis - lead * MINUTE
            if (at > now) return at
            from = window.startMillis
        }
        return null
    }
}

/** The part of Focus Protection that sessions and alarms change. */
data class FocusMutableState(
    val session: ActiveFocusSession?,
    val history: List<FocusSessionRecord>,
    val scheduleMarkers: Map<String, Long>,
    val bedtimeRemindedFor: Long
)

/** Pure state transitions for every Focus Protection command and alarm action. */
object FocusTransitions {

    /** Applies the planner's [actions] in order. */
    fun apply(state: FocusMutableState, actions: List<FocusAction>, now: Long): FocusMutableState =
        actions.fold(state) { current, action ->
            when (action) {
                is FocusAction.CompleteSession -> current.copy(
                    session = null,
                    history = FocusSessions.appendHistory(current.history, action.record)
                )
                is FocusAction.IntervalReminder ->
                    current.copy(session = current.session?.copy(remindersSent = action.index))
                is FocusAction.BedtimeReminder -> current.copy(bedtimeRemindedFor = action.sleepStartMillis)
                is FocusAction.StartScheduled -> current.copy(
                    session = current.session ?: FocusSessions.start(
                        mode = action.source.mode,
                        label = action.source.label,
                        origin = SessionOrigin.SCHEDULED,
                        now = now,
                        plannedMillis = action.window.endMillis - now,
                        customId = action.source.customId
                    ),
                    scheduleMarkers = current.scheduleMarkers + (action.source.key to action.window.startMillis)
                )
                is FocusAction.SkipScheduled ->
                    current.copy(scheduleMarkers = current.scheduleMarkers + (action.key to action.windowStart))
            }
        }

    /** Manual start. A running session is never replaced: stop it first. */
    fun startManual(
        state: FocusMutableState,
        mode: FocusMode,
        label: String,
        plannedMillis: Long,
        now: Long,
        customId: String? = null
    ): FocusMutableState {
        if (state.session != null) return state
        return state.copy(session = FocusSessions.start(mode, label, SessionOrigin.MANUAL, now, plannedMillis, customId))
    }

    fun pause(state: FocusMutableState, now: Long): FocusMutableState =
        state.copy(session = state.session?.pause(now))

    fun resume(state: FocusMutableState, now: Long): FocusMutableState =
        state.copy(session = state.session?.resume(now))

    /** Ends the running session now and records it (completed if it reached its plan). */
    fun stop(state: FocusMutableState, now: Long): FocusMutableState {
        val session = state.session ?: return state
        return state.copy(session = null, history = FocusSessions.appendHistory(state.history, FocusSessions.finish(session, now)))
    }
}
