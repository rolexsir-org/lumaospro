package com.lumaos.pro.launcher.widgets.battery

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.widget.RemoteViews
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.widgets.WidgetGlassPalette
import com.lumaos.pro.launcher.widgets.WidgetGlassRenderer
import com.lumaos.pro.launcher.widgets.WidgetLabArt
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgetSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Date

/** Real sticky battery reading, with no extra permission or persistent service. */
class BatteryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        observeTheme(context.applicationContext)
        refresh(context.applicationContext)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        refresh(context.applicationContext)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        BuiltinWidgetSettings.restore(context, oldWidgetIds, newWidgetIds)
        for (id in newWidgetIds) AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, android.os.Bundle().apply {
            putBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED, true)
        })
        observeTheme(context.applicationContext)
        refresh(context.applicationContext)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = BuiltinWidgetSettings.delete(context, appWidgetIds)

    override fun onDisabled(context: Context) { themeJob?.cancel(); themeJob = null }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var themeJob: Job? = null

        private fun observeTheme(context: Context) {
            if (themeJob != null) return
            val themes = (context as LumaApp).core.themes
            themeJob = scope.launch { themes.theme.collect { refresh(context) } }
        }

        /** Also called on real battery changes while Luma Home is started. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, BatteryWidgetProvider::class.java)) }
                .onFailure { LumaLog.w("Battery widget lookup failed") }.getOrDefault(intArrayOf())
            if (ids.isEmpty()) return
            val battery = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
                .onFailure { LumaLog.w("Battery reading unavailable") }.getOrNull()
            val level = BatteryLogic.percent(battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
                battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1)
            val status = BatteryLogic.status(battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1)
            val theme = (app as LumaApp).core.themes.theme.value
            val palette = WidgetGlassPalette.fromTheme(theme)
            ids.forEach { id ->
                val views = RemoteViews(app.packageName, R.layout.widget_luma_battery)
                runCatching { WidgetGlassRenderer.plateBitmap(app, theme, BuiltinWidgetSettings.radius(app, id), manager.getAppWidgetOptions(id)) }
                    .onSuccess { views.setImageViewBitmap(R.id.battery_glass_plate, it) }
                    .onFailure {
                        views.setImageViewResource(
                            R.id.battery_glass_plate,
                            if (theme.isDark) R.drawable.bg_music_glass_dark else R.drawable.bg_music_glass_light
                        )
                    }
                views.setOnClickPendingIntent(R.id.battery_widget_root, android.app.PendingIntent.getActivity(app, id,
                    com.lumaos.pro.launcher.widgets.builtin.WidgetSettingsActivity.intent(app, id),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE))
                views.setImageViewBitmap(R.id.battery_icon, WidgetLabArt.battery(level, palette))
                views.setTextColor(R.id.battery_level, palette.primaryText)
                views.setTextColor(R.id.battery_status, palette.mutedText)
                views.setTextColor(R.id.battery_updated, palette.mutedText)
                views.setTextViewText(R.id.battery_level, level?.let { app.getString(R.string.battery_percent, it) } ?: app.getString(R.string.battery_unknown))
                val statusText = when (status) {
                    BatteryStatus.CHARGING -> R.string.battery_status_charging
                    BatteryStatus.FULL -> R.string.battery_status_full
                    BatteryStatus.NOT_CHARGING -> R.string.battery_status_not_charging
                    BatteryStatus.UNKNOWN -> R.string.battery_status_unknown
                }
                views.setTextViewText(R.id.battery_status, app.getString(statusText))
                val time = android.text.format.DateFormat.getTimeFormat(app).format(Date())
                views.setTextViewText(R.id.battery_updated, app.getString(R.string.battery_updated, time))

                runCatching { manager.updateAppWidget(id, views) }
                    .onFailure { LumaLog.w("Battery widget update failed") }
            }
        }
    }
}
