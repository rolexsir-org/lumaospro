package com.lumaos.pro.launcher.focus

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.core.prefs.LumaPrefs
import com.lumaos.pro.launcher.settings.SettingsActivity
import com.lumaos.pro.launcher.ui.theme.ColorMath
import kotlinx.coroutines.flow.first
import java.text.DateFormat
import java.util.Date

/**
 * Focus Protection's own notifications: a quiet ongoing timer while a
 * session runs, interval reminders, bedtime reminders and a completion
 * notice. All of them are opt-in (Settings > Focus Protection > Reminders)
 * and all of them respect Android's notification permission: when it is
 * denied nothing is posted and every Focus Protection feature still works
 * in-app. LumaOS Pro never reads other apps' notifications for this.
 */
object FocusNotifications {
    private const val CHANNEL_TIMER = "focus_timer"
    private const val CHANNEL_REMINDERS = "focus_reminders"
    private const val ID_ONGOING = 4200
    private const val ID_REMINDER = 4201
    private const val ID_BEDTIME = 4202
    private const val ID_COMPLETE = 4203

    /** True when Android lets LumaOS Pro post notifications right now. */
    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager.areNotificationsEnabled()
    }

    private suspend fun manager(context: Context, prefs: LumaPrefs): NotificationManager? {
        if (!prefs.focusRemindersEnabled.first() || !allowed(context)) return null
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_TIMER, context.getString(R.string.focus_channel_timer), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, context.getString(R.string.focus_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
        )
        return manager
    }

    private fun builder(context: Context, channel: String): Notification.Builder {
        val open = PendingIntent.getActivity(
            context, ID_ONGOING,
            Intent(context, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_FOCUS_PROTECTION, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val accent = (context.applicationContext as? LumaApp)?.core?.themes?.theme?.value?.colors?.accent
            ?.let(ColorMath::opaque)
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .apply { if (accent != null) setColor(accent) }
    }

    private fun action(context: Context, action: String, label: Int, code: Int): Notification.Action {
        val pending = PendingIntent.getBroadcast(
            context, code,
            Intent(context, FocusAlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Action.Builder(null, context.getString(label), pending).build()
    }

    /** Shows, updates or removes the ongoing timer to match [session]. */
    suspend fun updateOngoing(context: Context, prefs: LumaPrefs, session: ActiveFocusSession?, now: Long) {
        val manager = manager(context, prefs)
        if (manager == null || session == null) {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID_ONGOING)
            return
        }
        try {
            val b = builder(context, CHANNEL_TIMER)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setContentTitle(context.getString(R.string.focus_notify_ongoing_title, session.label))
            if (session.isPaused) {
                b.setContentText(context.getString(R.string.focus_notify_paused, minutesText(session.remainingMillis(now))))
                    .addAction(action(context, FocusSessionManager.ACTION_RESUME, R.string.focus_resume, 1))
            } else {
                b.setContentText(context.getString(R.string.focus_notify_running))
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(session.plannedEndAt(now) ?: now)
                    .setShowWhen(true)
                if (session.mode != FocusMode.SLEEP) {
                    b.addAction(action(context, FocusSessionManager.ACTION_PAUSE, R.string.focus_pause, 2))
                }
            }
            b.addAction(action(context, FocusSessionManager.ACTION_STOP, R.string.focus_end, 3))
            manager.notify(ID_ONGOING, b.build())
        } catch (_: SecurityException) {
            // The permission can be revoked between the check and the post.
        }
    }

    suspend fun intervalReminder(context: Context, prefs: LumaPrefs, session: ActiveFocusSession, focusedMinutes: Int) {
        val manager = manager(context, prefs) ?: return
        val title = when (session.mode) {
            FocusMode.STUDY -> context.getString(R.string.focus_notify_break_title)
            FocusMode.WORK -> context.getString(R.string.focus_notify_checkin_title)
            else -> session.label
        }
        post(manager, ID_REMINDER, builder(context, CHANNEL_REMINDERS)
            .setAutoCancel(true)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.focus_notify_interval_body, focusedMinutes, session.label))
            .build())
    }

    suspend fun bedtime(context: Context, prefs: LumaPrefs, sleepStartMillis: Long) {
        val manager = manager(context, prefs) ?: return
        val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sleepStartMillis))
        post(manager, ID_BEDTIME, builder(context, CHANNEL_REMINDERS)
            .setAutoCancel(true)
            .setContentTitle(context.getString(R.string.focus_notify_bedtime_title))
            .setContentText(context.getString(R.string.focus_notify_bedtime_body, at))
            .build())
    }

    suspend fun sessionComplete(context: Context, prefs: LumaPrefs, record: FocusSessionRecord) {
        val manager = manager(context, prefs) ?: return
        if (!record.completed) return
        post(manager, ID_COMPLETE, builder(context, CHANNEL_REMINDERS)
            .setAutoCancel(true)
            .setContentTitle(context.getString(R.string.focus_notify_complete_title, record.label))
            .setContentText(context.getString(R.string.focus_notify_complete_body, minutesText(record.focusedMillis)))
            .build())
    }

    private fun post(manager: NotificationManager, id: Int, notification: Notification) {
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Revoked between checks: drop silently, the in-app state is unchanged.
        }
    }

    /** Removes every Focus Protection notification (reminders turned off). */
    fun cancelAll(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.let { m ->
            listOf(ID_ONGOING, ID_REMINDER, ID_BEDTIME, ID_COMPLETE).forEach(m::cancel)
        }
    }

    private fun minutesText(millis: Long): String = FocusFormat.duration(millis)
}
