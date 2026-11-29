package com.lumaos.pro.launcher.focus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lumaos.pro.launcher.context.ContextEngine
import com.lumaos.pro.launcher.core.prefs.LumaPrefs
import com.lumaos.pro.launcher.core.util.LumaLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Runs Focus Protection sessions: start, pause, resume, stop, scheduled
 * starts, reminders and completion.
 *
 * Supported platform pieces only:
 *  - state lives in LumaOS Pro's existing DataStore ([LumaPrefs]), as
 *    timestamps, so nothing has to keep running for a session to keep time;
 *  - one inexact [AlarmManager] alarm (the same mechanism the context
 *    schedule already uses) wakes [FocusAlarmReceiver] at the next moment
 *    something can become due: the planned end, the next reminder, the next
 *    bedtime reminder or the next scheduled session start. The boot and
 *    time/zone-change receiver re-arms it;
 *  - notifications only when the user turned reminders on and Android allows
 *    LumaOS Pro to post them.
 *
 * Inexact alarms may be delivered a few minutes late while the device idles.
 * That never changes the record - a completed session is recorded as ending
 * when its plan was reached - only when the "session complete" notice shows.
 *
 * There is no foreground service, no accessibility service and no
 * foreground-app detection. Starting a Study, Work or Sleep session switches
 * LumaOS Pro to that context (home layout, visible apps, optional launch
 * pause and DND), exactly like choosing the context by hand.
 */
object FocusSessionManager {

    const val ACTION_EVALUATE = "com.lumaos.pro.launcher.action.FOCUS_EVALUATE"
    const val ACTION_PAUSE = "com.lumaos.pro.launcher.action.FOCUS_PAUSE"
    const val ACTION_RESUME = "com.lumaos.pro.launcher.action.FOCUS_RESUME"
    const val ACTION_STOP = "com.lumaos.pro.launcher.action.FOCUS_STOP"
    private const val REQUEST_CODE = 7615

    /** Serializes evaluations and commands in this process; each DataStore edit is atomic on its own. */
    private val mutex = Mutex()

    /** Applies whatever is due now, then re-arms the single alarm. Idempotent. */
    suspend fun evaluate(context: Context, prefs: LumaPrefs) = mutex.withLock {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var actions: List<FocusAction> = emptyList()
        val before = prefs.editFocus { state, mutable ->
            actions = FocusPlanner.due(now, zone, state)
            FocusTransitions.apply(mutable, actions, now)
        }
        for (action in actions) {
            when (action) {
                is FocusAction.CompleteSession -> {
                    before.session?.let { restoreContextAfter(app, prefs, it) }
                    FocusNotifications.sessionComplete(app, prefs, action.record)
                }
                is FocusAction.IntervalReminder -> before.session?.let {
                    FocusNotifications.intervalReminder(app, prefs, it, action.index * before.reminderMinutes(it))
                }
                is FocusAction.BedtimeReminder -> FocusNotifications.bedtime(app, prefs, action.sleepStartMillis)
                is FocusAction.StartScheduled, is FocusAction.SkipScheduled -> Unit
            }
        }
        afterChange(app, prefs)
    }

    /**
     * Starts a manual session. Returns false when a session is already running
     * (the user must stop it first) or the custom mode no longer exists.
     */
    suspend fun startBuiltIn(context: Context, prefs: LumaPrefs, mode: FocusMode): Boolean {
        require(mode != FocusMode.CUSTOM)
        val config = prefs.focusModeConfigs.first()[mode] ?: FocusModeConfig.defaults(mode)
        val started = start(context, prefs, mode, mode.title, config.durationMinutes, null)
        if (started) {
            // Same path as choosing the context in the selector: the schedule
            // takes over again at its next boundary or when the session ends.
            val profile = mode.profile
            if (profile != null && prefs.activeContextProfile.first() != profile) {
                ContextEngine.switchManual(context.applicationContext, prefs, profile)
            }
        }
        return started
    }

    suspend fun startCustom(context: Context, prefs: LumaPrefs, id: String): Boolean {
        val mode = prefs.focusCustomModes.first().firstOrNull { it.id == id } ?: return false
        return start(context, prefs, FocusMode.CUSTOM, mode.name, mode.durationMinutes, mode.id)
    }

    private suspend fun start(
        context: Context,
        prefs: LumaPrefs,
        mode: FocusMode,
        label: String,
        minutes: Int,
        customId: String?
    ): Boolean = mutex.withLock {
        val now = System.currentTimeMillis()
        val before = prefs.editFocus { _, mutable ->
            FocusTransitions.startManual(mutable, mode, label, minutes * 60_000L, now, customId)
        }
        afterChange(context.applicationContext, prefs)
        before.session == null
    }

    suspend fun pause(context: Context, prefs: LumaPrefs) = command(context, prefs) { s, now -> FocusTransitions.pause(s, now) }

    suspend fun resume(context: Context, prefs: LumaPrefs) = command(context, prefs) { s, now -> FocusTransitions.resume(s, now) }

    /** Ends the running session now; it is recorded (as completed if it already reached its plan). */
    suspend fun stop(context: Context, prefs: LumaPrefs) {
        val app = context.applicationContext
        val before = command(app, prefs) { s, now -> FocusTransitions.stop(s, now) }
        before.session?.let { restoreContextAfter(app, prefs, it) }
    }

    private suspend fun command(
        context: Context,
        prefs: LumaPrefs,
        transform: (FocusMutableState, Long) -> FocusMutableState
    ): FocusPlannerState = mutex.withLock {
        val now = System.currentTimeMillis()
        val before = prefs.editFocus { _, mutable -> transform(mutable, now) }
        afterChange(context.applicationContext, prefs)
        before
    }

    /**
     * A manual Study/Work/Sleep session switched the launcher context; when it
     * ends, hand control back to the schedule - but only if the user has not
     * picked another context in the meantime.
     */
    private suspend fun restoreContextAfter(context: Context, prefs: LumaPrefs, session: ActiveFocusSession) {
        val profile = session.mode.profile ?: return
        if (session.origin != SessionOrigin.MANUAL) return
        val override = prefs.manualOverride.first() ?: return
        if (override.profile == profile) ContextEngine.resumeSchedule(context, prefs)
    }

    private suspend fun afterChange(context: Context, prefs: LumaPrefs) {
        val state = prefs.focusPlannerState.first()
        val now = System.currentTimeMillis()
        armAlarm(context, FocusPlanner.nextWakeAt(now, ZoneId.systemDefault(), state))
        FocusNotifications.updateOngoing(context, prefs, state.session, now)
    }

    private fun armAlarm(context: Context, atMillis: Long?) {
        val intent = Intent(context, FocusAlarmReceiver::class.java).setAction(ACTION_EVALUATE)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        if (atMillis == null) {
            alarm.cancel(pending)
            return
        }
        // Inexact and idle-friendly, like the context schedule alarm; no
        // SCHEDULE_EXACT_ALARM permission is needed or requested.
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
    }

    /** Boot / time-change / app-start entry point. */
    fun evaluateAsync(context: Context, prefs: LumaPrefs, pending: BroadcastReceiver.PendingResult? = null) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                evaluate(context, prefs)
            } catch (e: Exception) {
                LumaLog.e("Focus Protection evaluation failed", e)
            } finally {
                pending?.finish()
            }
        }
    }
}

/**
 * Focus Protection's alarm and notification-action receiver. Unexported:
 * only LumaOS Pro's own PendingIntents reach it.
 */
class FocusAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext
        val prefs = LumaPrefs.create(app)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent?.action) {
                    FocusSessionManager.ACTION_PAUSE -> FocusSessionManager.pause(app, prefs)
                    FocusSessionManager.ACTION_RESUME -> FocusSessionManager.resume(app, prefs)
                    FocusSessionManager.ACTION_STOP -> FocusSessionManager.stop(app, prefs)
                    else -> FocusSessionManager.evaluate(app, prefs)
                }
            } catch (e: Exception) {
                LumaLog.e("Focus Protection alarm failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
