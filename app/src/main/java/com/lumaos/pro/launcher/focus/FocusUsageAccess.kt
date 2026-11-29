package com.lumaos.pro.launcher.focus

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgetData

/**
 * Reads Android's usage history for the optional Focus Protection usage
 * summary. Called only from Settings while the summary is on and Usage Access
 * is granted; never from a receiver, alarm or background job.
 */
object FocusUsageAccess {

    /** Same check the usage widget uses; Usage Access is granted by the user in Android Settings. */
    fun granted(context: Context): Boolean = BuiltinWidgetData.usageAllowed(context)

    /**
     * Foreground time per package in [packages] between [start] and [end],
     * or null when Usage Access is not granted or Android returns no data.
     */
    fun foregroundMillis(context: Context, packages: Set<String>, start: Long, end: Long): Map<String, Long>? {
        if (packages.isEmpty() || !granted(context)) return null
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val raw = try {
            manager.queryEvents(start, end)
        } catch (_: SecurityException) {
            return null
        } ?: return null
        val resumed = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_RESUMED else @Suppress("DEPRECATION") UsageEvents.Event.MOVE_TO_FOREGROUND
        val paused = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_PAUSED else @Suppress("DEPRECATION") UsageEvents.Event.MOVE_TO_BACKGROUND
        val events = ArrayList<FocusUsage.Event>()
        val event = UsageEvents.Event()
        while (raw.hasNextEvent() && raw.getNextEvent(event)) {
            val pkg = event.packageName ?: continue
            if (pkg !in packages) continue
            when (event.eventType) {
                resumed -> events += FocusUsage.Event(pkg, event.timeStamp, true)
                paused -> events += FocusUsage.Event(pkg, event.timeStamp, false)
            }
        }
        return FocusUsage.foregroundMillis(events, packages, start, end)
    }
}
