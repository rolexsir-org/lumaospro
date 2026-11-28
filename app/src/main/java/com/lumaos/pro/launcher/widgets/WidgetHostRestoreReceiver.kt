package com.lumaos.pro.launcher.widgets

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgets
import kotlinx.coroutines.launch

/** Android sends host restoration as a broadcast, not a HOME activity intent. */
class WidgetHostRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AppWidgetManager.ACTION_APPWIDGET_HOST_RESTORED ||
            intent.getIntExtra(AppWidgetManager.EXTRA_HOST_ID, -1) != WidgetHostController.HOST_ID) return
        val old = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_OLD_IDS) ?: return
        val new = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?: return
        if (old.size != new.size || old.any { it <= 0 } || new.any { it <= 0 } ||
            old.toSet().size != old.size || new.toSet().size != new.size) return
        val app = context.applicationContext as? LumaApp ?: return
        val pending = goAsync()
        BuiltinWidgets.scope.launch {
            try {
                app.core.prefs.remapRestoredWidgetIds(old.zip(new).toMap())
            } catch (e: Exception) {
                LumaLog.e("Widget host restore could not be saved", e)
            } finally {
                pending?.finish()
            }
        }
    }
}
