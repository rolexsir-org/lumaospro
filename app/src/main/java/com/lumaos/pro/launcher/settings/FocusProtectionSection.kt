package com.lumaos.pro.launcher.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.ProfileSchedule
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.focus.ActiveFocusSession
import com.lumaos.pro.launcher.focus.CustomFocusMode
import com.lumaos.pro.launcher.focus.FocusFormat
import com.lumaos.pro.launcher.focus.FocusMode
import com.lumaos.pro.launcher.focus.FocusPermissions
import com.lumaos.pro.launcher.focus.FocusModeConfig
import com.lumaos.pro.launcher.focus.FocusProgress
import com.lumaos.pro.launcher.focus.FocusSessionRecord
import com.lumaos.pro.launcher.focus.SessionOrigin
import com.lumaos.pro.launcher.ui.glass.LumaGlassDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

/**
 * Settings > Advanced > Focus Protection.
 *
 * Three clearly separate things, labelled as such:
 *  1. Session - a timer the user starts (or a schedule starts), with pause,
 *     resume, end, progress and history. Study, Work and Sleep sessions also
 *     switch LumaOS Pro to that context.
 *  2. Scheduling - the existing context schedules (edited in Contexts below)
 *     can start tracked sessions; custom modes carry their own schedule.
 *  3. Usage summary - optional, after-the-fact totals from Android's usage
 *     history, only with Usage Access.
 *
 * Nothing here claims to block or monitor other apps.
 */
@Composable
internal fun FocusProtectionSection(viewModel: SettingsViewModel, onRequestReminders: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme by (context.applicationContext as LumaApp).core.themes.theme.collectAsState()
    val session by viewModel.prefs.focusSession.collectAsState(null)
    val history by viewModel.prefs.focusHistory.collectAsState(emptyList())
    val configs by viewModel.prefs.focusModeConfigs.collectAsState(emptyMap())
    val customModes by viewModel.prefs.focusCustomModes.collectAsState(emptyList())
    val remindersOn by viewModel.prefs.focusRemindersEnabled.collectAsState(false)
    val usageOn by viewModel.prefs.focusUsageSummaryEnabled.collectAsState(false)
    val permissions by viewModel.focusPermissions.collectAsState()
    val usage by viewModel.focusUsage.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val schedules by viewModel.prefs.profileSchedules.collectAsState(emptyMap())

    // Selected mode key: a built-in FocusMode name or a custom id.
    var selected by rememberSaveable { mutableStateOf(FocusMode.STUDY.name) }
    val selectedCustom = customModes.firstOrNull { it.id == selected }
    val selectedBuiltIn = FocusMode.parse(selected)?.takeIf { it != FocusMode.CUSTOM }
    if (selectedCustom == null && selectedBuiltIn == null) selected = FocusMode.STUDY.name

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session) {
        var evaluated = false
        while (true) {
            now = System.currentTimeMillis()
            val running = session
            if (running != null && running.isComplete(now) && !evaluated) {
                evaluated = true
                viewModel.evaluateFocus()
            }
            delay(if (running != null && !running.isPaused) 1_000L else 30_000L)
        }
    }

    var usageExplain by remember { mutableStateOf(false) }
    var nameDialogFor by remember { mutableStateOf<String?>(null) } // "" = new mode
    var appsDialogFor by remember { mutableStateOf<String?>(null) }
    var deleteFor by remember { mutableStateOf<String?>(null) }
    var confirmEnd by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }

    // Planned apps for the selected mode: Study/Work use the context's pause
    // list, custom modes their own list. Used only for the usage summary.
    val studyApps by viewModel.prefs.focusRestricted(ContextProfile.STUDY).collectAsState(emptySet())
    val workApps by viewModel.prefs.focusRestricted(ContextProfile.WORK).collectAsState(emptySet())
    val plannedApps = when {
        selectedCustom != null -> selectedCustom.apps
        selectedBuiltIn == FocusMode.STUDY -> studyApps
        selectedBuiltIn == FocusMode.WORK -> workApps
        else -> emptySet()
    }
    val plannedPackages = plannedApps.mapTo(LinkedHashSet()) { it.packageName }
    LaunchedEffect(usageOn, permissions.usageAccessGranted, plannedPackages) {
        if (FocusPermissions.mayReadUsage(usageOn, permissions.usageAccessGranted, plannedPackages.isNotEmpty())) viewModel.refreshFocusUsage(plannedPackages)
    }

    Column {
        SectionLabel(stringResource(R.string.focus_section_title))
        Text(
            stringResource(R.string.focus_section_summary),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)
        )

        // ---- 1. Session -------------------------------------------------
        CleanDivider()
        SubLabel(stringResource(R.string.focus_group_session))
        val running = session
        if (running != null) {
            ActiveSessionCard(running, now)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (running.mode != FocusMode.SLEEP) {
                    CompactPill(
                        label = stringResource(if (running.isPaused) R.string.focus_resume else R.string.focus_pause),
                        onClick = { if (running.isPaused) viewModel.resumeFocus() else viewModel.pauseFocus() },
                        modifier = Modifier.weight(1f)
                    )
                }
                CompactPill(
                    label = stringResource(R.string.focus_end),
                    onClick = { confirmEnd = true },
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Text(
                stringResource(R.string.focus_no_session),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Mode chips: Study, Work, Sleep, custom modes, "+".
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FocusMode.BUILT_IN.forEach { mode -> ModeChip(mode.title, selected == mode.name) { selected = mode.name } }
            customModes.forEach { mode -> ModeChip(mode.name, selected == mode.id) { selected = mode.id } }
            if (customModes.size < CustomFocusMode.MAX_MODES) {
                ModeChip("+ " + stringResource(R.string.focus_custom_new), false) { nameDialogFor = "" }
            }
        }
        CleanDivider()

        if (selectedBuiltIn != null) {
            val config = configs[selectedBuiltIn] ?: FocusModeConfig.defaults(selectedBuiltIn)
            BuiltInModeSettings(
                mode = selectedBuiltIn,
                config = config,
                schedule = selectedBuiltIn.profile?.let { schedules[it] },
                remindersOn = remindersOn,
                canStart = running == null,
                onStart = { viewModel.startFocus(selectedBuiltIn) },
                onChange = { viewModel.setFocusModeConfig(selectedBuiltIn, it) }
            )
        } else if (selectedCustom != null) {
            CustomModeSettings(
                mode = selectedCustom,
                remindersOn = remindersOn,
                canStart = running == null,
                onStart = { viewModel.startCustomFocus(selectedCustom.id) },
                onChange = { viewModel.saveCustomFocusMode(it) },
                onRename = { nameDialogFor = selectedCustom.id },
                onPickApps = { viewModel.refreshInstalledApps(); appsDialogFor = selectedCustom.id },
                onDelete = { deleteFor = selectedCustom.id }
            )
        }

        // ---- 2. Reminders -----------------------------------------------
        CleanDivider()
        SubLabel(stringResource(R.string.focus_group_reminders))
        CompactSwitchRow(
            title = stringResource(R.string.focus_reminders_title),
            subtitle = stringResource(
                when (FocusPermissions.reminderStatus(remindersOn, permissions.notificationsAllowed, Build.VERSION.SDK_INT)) {
                    FocusPermissions.ReminderStatus.ON -> R.string.focus_reminders_on
                    FocusPermissions.ReminderStatus.OFF_WILL_ASK -> R.string.focus_reminders_needs_permission
                    FocusPermissions.ReminderStatus.OFF_BLOCKED -> R.string.focus_reminders_off
                    FocusPermissions.ReminderStatus.OFF -> R.string.focus_reminders_off
                }
            ),
            checked = remindersOn,
            onCheckedChange = { if (it) onRequestReminders() else viewModel.disableFocusReminders() }
        )
        if (FocusPermissions.offerNotificationSettings(remindersOn, permissions.notificationsAllowed)) {
            CleanRow(
                title = stringResource(R.string.focus_open_notification_settings),
                subtitle = stringResource(R.string.focus_notifications_blocked),
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }.onFailure { Toast.makeText(context, R.string.notification_settings_unavailable, Toast.LENGTH_LONG).show() }
                }
            )
        }

        // ---- 3. Progress and history -------------------------------------
        CleanDivider()
        SubLabel(stringResource(R.string.focus_group_progress))
        val progress = FocusProgress.compute(history, session, now, ZoneId.systemDefault())
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat(stringResource(R.string.focus_stat_today), FocusFormat.duration(progress.todayFocusedMillis), Modifier.weight(1f))
            Stat(stringResource(R.string.focus_stat_week), progress.completedLast7Days.toString(), Modifier.weight(1f))
            Stat(stringResource(R.string.focus_stat_streak), stringResource(R.string.focus_stat_days, progress.streakDays), Modifier.weight(1f))
        }
        if (history.isEmpty()) {
            Text(
                stringResource(R.string.focus_history_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        } else {
            history.take(5).forEach { HistoryRow(it) }
            CleanRow(
                title = stringResource(R.string.focus_history_clear),
                subtitle = stringResource(R.string.focus_history_clear_subtitle, history.size),
                onClick = { confirmClearHistory = true }
            )
        }

        // ---- 4. Optional usage summary ----------------------------------
        CleanDivider()
        SubLabel(stringResource(R.string.focus_group_usage))
        CompactSwitchRow(
            title = stringResource(R.string.focus_usage_title),
            subtitle = stringResource(
                when {
                    !usageOn -> R.string.focus_usage_off
                    permissions.usageAccessGranted -> R.string.focus_usage_on
                    else -> R.string.focus_usage_access_off
                }
            ),
            checked = usageOn,
            onCheckedChange = { enable ->
                when {
                    !enable -> viewModel.setFocusUsageSummaryEnabled(false)
                    FocusPermissions.usageCanEnableDirectly(permissions.usageAccessGranted) -> viewModel.setFocusUsageSummaryEnabled(true)
                    else -> usageExplain = true
                }
            }
        )
        when (FocusPermissions.usageStatus(usageOn, permissions.usageAccessGranted, plannedPackages.isNotEmpty(), usage)) {
            FocusPermissions.UsageStatus.OFF -> Unit
            FocusPermissions.UsageStatus.NEEDS_ACCESS -> CleanRow(
                title = stringResource(R.string.focus_usage_grant),
                subtitle = stringResource(R.string.focus_usage_grant_subtitle),
                onClick = { usageExplain = true }
            )
            FocusPermissions.UsageStatus.NO_APPS -> Note(stringResource(R.string.focus_usage_no_apps))
            FocusPermissions.UsageStatus.UNAVAILABLE -> Note(stringResource(R.string.focus_usage_unavailable))
            FocusPermissions.UsageStatus.READY -> {
                val labels = installedApps.associate { it.key.packageName to it.label }
                Note(stringResource(R.string.focus_usage_today_header))
                plannedPackages.forEach { pkg ->
                    CleanRow(
                        title = labels[pkg] ?: pkg,
                        value = FocusFormat.duration(usage?.get(pkg) ?: 0L)
                    )
                }
            }
        }

        Note(stringResource(R.string.focus_honesty_note))
    }

    // ---- Dialogs ----------------------------------------------------------
    if (usageExplain) {
        LumaGlassDialog(
            theme = theme,
            title = stringResource(R.string.focus_usage_explain_title),
            message = stringResource(R.string.focus_usage_explain_body),
            confirmLabel = stringResource(R.string.focus_usage_explain_open),
            dismissLabel = stringResource(R.string.focus_not_now),
            onDismiss = { usageExplain = false },
            onConfirm = {
                usageExplain = false
                viewModel.markUsageSummaryRequested()
                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    .onFailure { Toast.makeText(context, R.string.screen_unavailable, Toast.LENGTH_LONG).show() }
            }
        )
    }
    if (confirmEnd && session != null) {
        LumaGlassDialog(
            theme = theme,
            title = stringResource(R.string.focus_end_confirm_title),
            message = stringResource(R.string.focus_end_confirm_body),
            confirmLabel = stringResource(R.string.focus_end),
            dismissLabel = stringResource(R.string.focus_keep_going),
            onDismiss = { confirmEnd = false },
            onConfirm = { confirmEnd = false; viewModel.stopFocus() }
        )
    }
    if (confirmClearHistory) {
        LumaGlassDialog(
            theme = theme,
            title = stringResource(R.string.focus_history_clear),
            message = stringResource(R.string.focus_history_clear_body),
            confirmLabel = stringResource(R.string.focus_history_clear_confirm),
            dismissLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onDismiss = { confirmClearHistory = false },
            onConfirm = { confirmClearHistory = false; viewModel.clearFocusHistory() }
        )
    }
    deleteFor?.let { id ->
        val mode = customModes.firstOrNull { it.id == id }
        LumaGlassDialog(
            theme = theme,
            title = stringResource(R.string.focus_custom_delete_title, mode?.name ?: ""),
            message = stringResource(R.string.focus_custom_delete_body),
            confirmLabel = stringResource(R.string.focus_custom_delete),
            dismissLabel = stringResource(android.R.string.cancel),
            destructive = true,
            onDismiss = { deleteFor = null },
            onConfirm = {
                deleteFor = null
                viewModel.deleteCustomFocusMode(id)
                selected = FocusMode.STUDY.name
            }
        )
    }
    nameDialogFor?.let { id ->
        val existing = customModes.firstOrNull { it.id == id }
        NameDialog(
            initial = existing?.name ?: "",
            onDismiss = { nameDialogFor = null },
            onSave = { name ->
                nameDialogFor = null
                if (existing != null) {
                    viewModel.saveCustomFocusMode(existing.copy(name = CustomFocusMode.cleanName(name, existing.name)))
                } else {
                    scope.launch { viewModel.createCustomFocusMode(name)?.let { selected = it } }
                }
            }
        )
    }
    appsDialogFor?.let { id ->
        val mode = customModes.firstOrNull { it.id == id }
        if (mode == null) {
            appsDialogFor = null
        } else {
            ContextAppPickerDialog(
                title = stringResource(R.string.focus_custom_apps_title, mode.name),
                subtitle = stringResource(R.string.focus_custom_apps_subtitle),
                apps = installedApps,
                checked = { it in mode.apps },
                onToggle = { key, on ->
                    val current = customModes.firstOrNull { it.id == id } ?: return@ContextAppPickerDialog
                    viewModel.saveCustomFocusMode(current.copy(apps = if (on) current.apps + key else current.apps - key))
                },
                primaryLabel = stringResource(R.string.shade_clear_all),
                onPrimary = { viewModel.saveCustomFocusMode(mode.copy(apps = emptySet())) },
                onSuggest = null,
                onDismiss = { appsDialogFor = null }
            )
        }
    }
}

@Composable
private fun ActiveSessionCard(session: ActiveFocusSession, now: Long) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                session.label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(
                    when {
                        session.isPaused -> R.string.focus_state_paused
                        session.origin == SessionOrigin.SCHEDULED -> R.string.focus_state_scheduled
                        else -> R.string.focus_state_running
                    }
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            FocusFormat.clock(session.remainingMillis(now)),
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Light),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 4.dp)
        )
        LinearProgressIndicator(
            progress = { session.progress(now) },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Text(
            stringResource(
                R.string.focus_session_detail,
                FocusFormat.duration(session.focusedMillis(now)),
                FocusFormat.duration(session.plannedMillis)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
        if (session.mode.profile != null) {
            Text(
                stringResource(R.string.focus_session_context, session.mode.profile.title),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BuiltInModeSettings(
    mode: FocusMode,
    config: FocusModeConfig,
    schedule: ProfileSchedule?,
    remindersOn: Boolean,
    canStart: Boolean,
    onStart: () -> Unit,
    onChange: (FocusModeConfig) -> Unit
) {
    Text(
        stringResource(
            when (mode) {
                FocusMode.STUDY -> R.string.focus_mode_study_summary
                FocusMode.WORK -> R.string.focus_mode_work_summary
                else -> R.string.focus_mode_sleep_summary
            }
        ),
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
    if (canStart) {
        CleanRow(
            title = stringResource(R.string.focus_start, mode.title),
            subtitle = stringResource(R.string.focus_start_subtitle, FocusFormat.duration(config.durationMinutes * 60_000L)),
            onClick = onStart
        )
        CleanDivider()
    }
    val durations = when (mode) {
        FocusMode.SLEEP -> listOf(360, 420, 480, 540, 600)
        else -> listOf(25, 45, 50, 60, 90, 120)
    }
    DurationChoice(stringResource(R.string.focus_duration), config.durationMinutes, durations) { onChange(config.copy(durationMinutes = it)) }
    if (mode != FocusMode.SLEEP) {
        CleanDivider()
        ChoiceRowCompact(
            label = stringResource(if (mode == FocusMode.STUDY) R.string.focus_break_reminder else R.string.focus_checkin_reminder),
            selected = minutesOrOff(config.reminderEveryMinutes),
            options = listOf(0, 25, 30, 45, 60, 90).map { (it as Any) to minutesOrOff(it) },
            onSelected = { onChange(config.copy(reminderEveryMinutes = it as Int)) }
        )
    }
    CleanDivider()
    val scheduleText = schedule?.takeIf { it.enabled }?.let { scheduleSummary(it) }
    CompactSwitchRow(
        title = stringResource(R.string.focus_session_on_schedule, mode.title),
        subtitle = scheduleText?.let { stringResource(R.string.focus_session_on_schedule_on, it) }
            ?: stringResource(R.string.focus_session_on_schedule_none, mode.title),
        checked = config.sessionOnSchedule,
        onCheckedChange = { onChange(config.copy(sessionOnSchedule = it)) }
    )
    if (mode == FocusMode.SLEEP) {
        CleanDivider()
        ChoiceRowCompact(
            label = stringResource(R.string.focus_bedtime_reminder),
            selected = minutesOrOff(config.bedtimeReminderMinutes),
            options = listOf(0, 15, 30, 60).map { (it as Any) to minutesOrOff(it) },
            onSelected = { onChange(config.copy(bedtimeReminderMinutes = it as Int)) }
        )
        if (config.bedtimeReminderMinutes > 0 && scheduleText == null) {
            Note(stringResource(R.string.focus_bedtime_needs_schedule))
        }
    }
    if (!remindersOn && (config.reminderEveryMinutes > 0 || config.bedtimeReminderMinutes > 0)) {
        Note(stringResource(R.string.focus_reminders_off_note))
    }
}

@Composable
private fun CustomModeSettings(
    mode: CustomFocusMode,
    remindersOn: Boolean,
    canStart: Boolean,
    onStart: () -> Unit,
    onChange: (CustomFocusMode) -> Unit,
    onRename: () -> Unit,
    onPickApps: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    Note(stringResource(R.string.focus_mode_custom_summary))
    if (canStart) {
        CleanRow(
            title = stringResource(R.string.focus_start, mode.name),
            subtitle = stringResource(R.string.focus_start_subtitle, FocusFormat.duration(mode.durationMinutes * 60_000L)),
            onClick = onStart
        )
        CleanDivider()
    }
    CleanRow(title = stringResource(R.string.focus_custom_name), value = mode.name, onClick = onRename)
    CleanDivider()
    DurationChoice(stringResource(R.string.focus_duration), mode.durationMinutes, listOf(15, 25, 30, 45, 60, 90, 120)) {
        onChange(mode.copy(durationMinutes = it))
    }
    CleanDivider()
    ChoiceRowCompact(
        label = stringResource(R.string.focus_interval_reminder),
        selected = minutesOrOff(mode.reminderEveryMinutes),
        options = listOf(0, 15, 25, 30, 45, 60).map { (it as Any) to minutesOrOff(it) },
        onSelected = { onChange(mode.copy(reminderEveryMinutes = it as Int)) }
    )
    CleanDivider()
    CleanRow(
        title = stringResource(R.string.focus_custom_apps),
        subtitle = if (mode.apps.isEmpty()) stringResource(R.string.focus_custom_apps_none)
        else stringResource(R.string.focus_custom_apps_count, mode.apps.size),
        onClick = onPickApps
    )
    CleanDivider()
    val schedule = mode.schedule
    CompactSwitchRow(
        title = stringResource(R.string.focus_custom_schedule),
        subtitle = if (schedule.enabled) scheduleSummary(schedule) else stringResource(R.string.focus_custom_schedule_off),
        checked = schedule.enabled,
        onCheckedChange = { onChange(mode.copy(schedule = schedule.copy(enabled = it))) }
    )
    if (schedule.enabled) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactPill(label = "From ${schedule.start}", onClick = {
                android.app.TimePickerDialog(context, { _, h, m -> onChange(mode.copy(schedule = schedule.copy(start = LocalTime.of(h, m)))) },
                    schedule.start.hour, schedule.start.minute, true).show()
            }, modifier = Modifier.weight(1f))
            CompactPill(label = "Until ${schedule.end}", onClick = {
                android.app.TimePickerDialog(context, { _, h, m -> onChange(mode.copy(schedule = schedule.copy(end = LocalTime.of(h, m)))) },
                    schedule.end.hour, schedule.end.minute, true).show()
            }, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val labels = listOf("M", "T", "W", "T", "F", "S", "S")
            DayOfWeek.entries.forEachIndexed { index, day ->
                val on = day in schedule.days
                Box(
                    Modifier.weight(1f).height(36.dp).clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable {
                            val days = if (on) schedule.days - day else schedule.days + day
                            onChange(mode.copy(schedule = schedule.copy(days = days)))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(labels[index], style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    CleanDivider()
    CleanRow(title = stringResource(R.string.focus_custom_delete), onClick = onDelete)
    if (!remindersOn && mode.reminderEveryMinutes > 0) Note(stringResource(R.string.focus_reminders_off_note))
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.focus_custom_name), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(CustomFocusMode.MAX_NAME_LENGTH) },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.focus_custom_name_hint)) }
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactPill(stringResource(android.R.string.cancel), onDismiss, Modifier.weight(1f))
                    CompactPill(stringResource(R.string.focus_save), { onSave(text) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DurationChoice(label: String, current: Int, options: List<Int>, onSelected: (Int) -> Unit) {
    val all = (options + current).distinct().sorted()
    ChoiceRowCompact(
        label = label,
        selected = FocusFormat.duration(current * 60_000L),
        options = all.map { (it as Any) to FocusFormat.duration(it * 60_000L) },
        onSelected = { onSelected(it as Int) }
    )
}

@Composable
private fun HistoryRow(record: FocusSessionRecord) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.startedAt))
    CleanRow(
        title = record.label,
        subtitle = stringResource(
            if (record.completed) R.string.focus_history_completed else R.string.focus_history_ended_early,
            date
        ),
        value = FocusFormat.duration(record.focusedMillis)
    )
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(36.dp).clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun SubLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

private fun minutesOrOff(minutes: Int): String = if (minutes <= 0) "Off" else "$minutes min"

private fun scheduleSummary(schedule: ProfileSchedule): String {
    val days = when (schedule.days.size) {
        7 -> "Every day"
        0 -> "No days"
        else -> DayOfWeek.entries.filter { it in schedule.days }.joinToString(" ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    }
    return "${schedule.start}–${schedule.end} · $days"
}
