package com.lumaos.pro.launcher.controls

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.launcher.home.Typefaces
import com.lumaos.pro.launcher.ui.glass.GlassViews
import com.lumaos.pro.launcher.ui.theme.GlassPalette
import com.lumaos.pro.launcher.ui.theme.GlassRole
import com.lumaos.pro.launcher.ui.theme.LumaTokens
import com.lumaos.pro.launcher.ui.theme.ResolvedTheme

/** One adaptive section in the existing shade. It owns no state, timers or platform listeners. */
class ShadeContextView(context: Context, private val actions: Actions) : LinearLayout(context) {
    interface Actions {
        fun changeMode()
        fun toggleFocus()
        fun pauseFocus()
        fun openTool()
        fun openApp(key: ComponentKey)
        fun label(key: ComponentKey): String?
    }
    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = (value * density).toInt()
    private val title = text(LumaTokens.typeHeadingSp).apply { id = R.id.shade_mode_title }
    private val summary = text(LumaTokens.typeCaptionSp)
    private val details = text(LumaTokens.typeMicroSp)
    private val change = action(R.string.shade_mode_change) { actions.changeMode() }
    private val focus = action(R.string.shade_session_start) { actions.toggleFocus() }
    private val pause = action(R.string.shade_session_pause) { actions.pauseFocus() }
    private val tool = action(R.string.shade_study_timer) { actions.openTool() }
    private val apps = LinearLayout(context).apply { orientation = VERTICAL }
    private var appKeys: List<ComponentKey> = emptyList()
    private var themed: Pair<ResolvedTheme, GlassPalette>? = null
    private var rendered: List<Any?>? = null

    init {
        orientation = VERTICAL
        setPadding(dp(LumaTokens.spaceMD), dp(LumaTokens.spaceSM), dp(LumaTokens.spaceMD), 0)
        addView(title); addView(summary); addView(details)
        // Vertical wrapping stays usable with large font scales and narrow screens.
        addView(actionRow(change, tool))
        addView(actionRow(focus, pause))
        addView(apps)
        focus.id = R.id.shade_focus_toggle
        pause.id = R.id.shade_focus_pause
    }

    private fun actionRow(first: View, second: View): LinearLayout = LinearLayout(context).apply {
        val vertical = resources.configuration.fontScale > 1.3f
        orientation = if (vertical) VERTICAL else HORIZONTAL
        listOf(first, second).forEach { view ->
            addView(view, LayoutParams(if (vertical) ViewGroup.LayoutParams.MATCH_PARENT else 0,
                ViewGroup.LayoutParams.WRAP_CONTENT, if (vertical) 0f else 1f).apply {
                if (childCount > 0 && !vertical) marginStart = dp(LumaTokens.spaceXS)
                topMargin = dp(LumaTokens.spaceXXS)
            })
        }
    }

    private fun text(size: Float) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        includeFontPadding = false
    }

    private fun action(label: Int, run: () -> Unit) = text(LumaTokens.typeCaptionSp).apply {
        setText(label)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(LumaTokens.minTouchTarget)
        isClickable = true; isFocusable = true
        setPadding(dp(LumaTokens.spaceSM), 0, dp(LumaTokens.spaceSM), 0)
        setOnClickListener { run() }
    }

    fun unavailable() {
        rendered = null
        title.setText(R.string.shade_mode_unavailable)
        summary.text = ""; details.text = ""
        listOf(change, focus, pause, tool).forEach { it.isEnabled = false; it.visibility = View.GONE }
        apps.removeAllViews(); appKeys = emptyList()
    }

    fun render(mode: ShadeModePresentation, device: QuickControlsSnapshot, busy: Boolean, now: Long) {
        val key = listOf(mode.state, mode.paused, mode.elapsedMillis?.div(60_000), busy,
            device.focusFilter, device.hasNotificationPolicyAccess, device.nextAlarmAtMillis, now / 60_000)
        if (rendered == key) return
        rendered = key
        val state = mode.state
        title.text = state.profile.title + if (mode.focusActive) context.getString(
            if (mode.paused) R.string.shade_mode_focus_paused else R.string.shade_mode_focus_active) else ""
        val duration = mode.elapsedMillis?.let { context.getString(R.string.shade_session_elapsed, it / 60_000) }
            ?: if (mode.focusActive) context.getString(R.string.shade_session_unknown) else null
        val selection = state.manualUntil?.takeIf { it > now }?.let {
            if (it == Long.MAX_VALUE) context.getString(R.string.shade_mode_manual)
            else context.getString(R.string.shade_mode_manual_until,
                android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it)))
        } ?: context.getString(R.string.shade_mode_automatic)
        summary.text = listOfNotNull(duration, selection).joinToString(" · ")
        val dnd = when (device.focusFilter) {
            FocusFilter.ALL -> R.string.shade_dnd_off
            FocusFilter.PRIORITY -> R.string.shade_dnd_priority
            FocusFilter.ALARMS_ONLY -> R.string.shade_dnd_alarms
            FocusFilter.TOTAL_SILENCE -> R.string.shade_dnd_silent
            FocusFilter.UNKNOWN -> R.string.shade_dnd_unknown
        }
        val info = mutableListOf(context.getString(dnd))
        if (state.dndRequested && !device.hasNotificationPolicyAccess) info += context.getString(R.string.shade_dnd_access_needed)
        if (mode.focusActive) info += context.getString(R.string.shade_restricted_selected, state.restricted.size)
        if (mode.paused) info += context.getString(R.string.shade_pause_until,
            android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(state.unlockUntil)))
        if (state.profile == com.lumaos.pro.launcher.context.ContextProfile.SLEEP) {
            info += device.nextAlarmAtMillis?.takeIf { it > now }?.let {
                context.getString(R.string.shade_next_alarm, android.text.format.DateUtils.formatDateTime(context, it,
                    android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME))
            } ?: context.getString(R.string.shade_no_alarm)
        }
        info += context.getString(if (state.notificationPriority.isEmpty()) R.string.shade_notifications_all
            else R.string.shade_notifications_priority)
        details.text = info.joinToString("\n")
        listOf(change, focus, pause, tool).forEach { it.isEnabled = !busy }
        change.visibility = View.VISIBLE
        focus.visibility = if (mode.focusSupported) View.VISIBLE else View.GONE
        focus.setText(if (mode.focusActive) R.string.shade_session_end else R.string.shade_session_start)
        pause.visibility = if (mode.focusActive) View.VISIBLE else View.GONE
        pause.text = if (mode.paused) context.getString(R.string.shade_session_resume)
            else context.getString(R.string.shade_session_pause_minutes, state.unlockMinutes)
        tool.visibility = if (mode.tool == ShadeTool.NONE) View.GONE else View.VISIBLE
        tool.setText(if (mode.tool == ShadeTool.ALARMS) R.string.shade_sleep_alarms else R.string.shade_study_timer)
        if (appKeys != mode.apps) {
            appKeys = mode.apps
            themed = null
            apps.removeAllViews()
            appKeys.forEach { key ->
                val label = actions.label(key) ?: return@forEach // No invented app/tool names.
                apps.addView(action(R.string.shade_shortcuts) { actions.openApp(key) }.apply { text = label })
            }
        }
    }

    fun applyTheme(theme: ResolvedTheme, palette: GlassPalette) {
        if (themed == (theme to palette)) return
        themed = theme to palette
        val colors = palette[GlassRole.PRIMARY].rest
        title.typeface = Typefaces.title(theme.typography)
        title.setTextColor(colors.content)
        listOf(summary, details).forEach {
            it.typeface = Typefaces.body(theme.typography); it.setTextColor(colors.muted)
        }
        val buttons = listOf(change, focus, pause, tool) + (0 until apps.childCount).map { apps.getChildAt(it) as TextView }
        buttons.forEach {
            it.setTextColor(palette[GlassRole.SECONDARY].rest.content)
            it.typeface = Typefaces.label(theme.typography)
            GlassViews.apply(it, palette[GlassRole.SECONDARY], density, ripple = true, wallpaperUnderlay = false)
        }
    }
}
