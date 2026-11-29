package com.lumaos.pro.launcher.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.core.util.RoleHelper
import com.lumaos.pro.launcher.settings.studio.StudioRoot
import com.lumaos.pro.launcher.ui.glass.LumaGlassDialog
import com.lumaos.pro.launcher.ui.glass.LumaGlassTopBar

/**
 * LumaOS Pro settings and diagnostics.
 *
 * Compose is the right tool here: these screens are state-driven, change rarely,
 * and are opened deliberately by the user, so the flexibility is worth more than
 * the marginal cost of the runtime. The hot path - the home screen and drawer -
 * stays on Views.
 */
class SettingsActivity : ComponentActivity() {

    private val viewModel by lazy { ViewModelProvider(this)[SettingsViewModel::class.java] }

    /**
     * Result of the Home role request. The system grants or refuses the role in
     * its own dialog; LumaOS Pro only re-reads the outcome afterwards. A refusal is
     * not an error - LumaOS Pro continues to work as an ordinary app.
     */
    private var roleRequestInFlight = false

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        roleRequestInFlight = false
        // The result code is not authoritative; SettingsViewModel resolves the
        // current HOME target and checks role ownership again.
        viewModel.refreshRoleStatus()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        lifecycleScope.launch { viewModel.prefs.setContextNotificationsEnabled(granted) }
    }

    /** Focus Protection reminders: requested only when the user turns reminders on. */
    private val focusReminderPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> viewModel.onFocusRemindersPermission(granted) }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::exportBackup) }

    private var pendingImportUri by mutableStateOf<android.net.Uri?>(null)

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingImportUri = uri
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // enableEdgeToEdge() owns the window chrome on every supported API
        // level, including the Android 15+ edge-to-edge enforcement for
        // targetSdk 35+. The Window.setStatusBarColor() call that used to sit
        // here is deprecated as of API 35 and is a no-op there, so it is gone.
        enableEdgeToEdge()

        val themes = (application as LumaApp).core.themes
        val themeManager = (application as LumaApp).core.themeManager
        setContent {
            // The same resolved theme and adaptive wallpaper palette the home screen draws with.
            val theme by themes.theme.collectAsState()
            val palette by themeManager.palette.collectAsState()
            val textScale by viewModel.prefs.textScale.collectAsState(1.0f)

            LumaOSTheme(theme = theme, textScale = textScale, palette = palette) {
                // Keep the status-bar icons legible against our own background.
                DisposableEffect(theme.isDark) {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !theme.isDark
                        isAppearanceLightNavigationBars = !theme.isDark
                    }
                    onDispose { }
                }

                val initialTab = if (intent.getStringExtra(EXTRA_TAB) == TAB_STUDIO) 1 else 0
                var tab by rememberSaveable { mutableIntStateOf(initialTab) }
                val tabs = listOf(
                    stringResource(R.string.title_settings_tab),
                    stringResource(R.string.tab_studio),
                    stringResource(R.string.dash_title)
                )
                val compactTabs = LocalConfiguration.current.screenWidthDp < 400

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    // safeDrawing adds the IME to the default system-bars +
                    // cutout insets so list content is never trapped behind the
                    // keyboard (pre-Android-15 windows do not resize under
                    // edge-to-edge); with a top bar present the body top is the
                    // bar's measured height, so nothing is inset twice.
                    contentWindowInsets = WindowInsets.safeDrawing,
                    topBar = {
                        // Header below the status bar and any display cutout.
                        // Scaffold offsets the body by this column's measured
                        // height, so the inset is applied exactly once here.
                        Column(
                            Modifier.windowInsetsPadding(
                                WindowInsets.statusBars.union(WindowInsets.displayCutout)
                            )
                        ) {
                            LumaGlassTopBar(
                                theme = theme,
                                title = "LumaOS Pro",
                                subtitle = tabs[tab],
                                modifier = Modifier.padding(
                                    horizontal = com.lumaos.pro.launcher.ui.theme.LumaTokens.Compose.screenMarginHorizontal,
                                    vertical = com.lumaos.pro.launcher.ui.theme.LumaTokens.Compose.spaceXS
                                )
                            )
                            PrimaryTabRow(
                                selectedTabIndex = tab,
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                tabs.forEachIndexed { index, title ->
                                    Tab(
                                        selected = tab == index,
                                        onClick = { tab = index },
                                        modifier = Modifier.semantics {
                                            contentDescription = title
                                            this.selected = tab == index
                                        },
                                        text = {
                                            Text(
                                                title,
                                                // One line always: "Diagnostics" must never wrap
                                                // and grow the header on narrow/large-font devices.
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                fontSize = if (compactTabs) 14.sp else MaterialTheme.typography.titleMedium.fontSize,
                                                fontWeight = if (tab == index) androidx.compose.ui.text.font.FontWeight.SemiBold
                                                else androidx.compose.ui.text.font.FontWeight.Normal
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Box {
                            when (tab) {
                                0 -> SettingsRoot(
                                    viewModel = viewModel,
                                    onRequestHomeRole = ::requestHomeRole,
                                    onOpenHomeSettings = {
                                        RoleHelper.openHomeSettings(this@SettingsActivity)
                                    },
                                    onRequestNotifications = ::requestContextNotifications,
                                    onRequestFocusReminders = ::requestFocusReminders,
                                    onExportBackup = {
                                        exportBackupLauncher.launch("lumaos-backup.json")
                                    },
                                    onImportBackup = {
                                        importBackupLauncher.launch(
                                            arrayOf("application/json", "text/plain", "application/octet-stream")
                                        )
                                    },
                                    onOpenStudio = { tab = 1 },
                                    openFocusProtection = intent.getBooleanExtra(EXTRA_FOCUS_PROTECTION, false),
                                    onOpenWallpaper = { startActivity(android.content.Intent(this@SettingsActivity, com.lumaos.pro.launcher.wallpaper.WallpaperActivity::class.java)) },
                                    onOpenOnboarding = {
                                        startActivity(
                                            com.lumaos.pro.launcher.onboarding.OnboardingActivity
                                                .replayIntent(this@SettingsActivity)
                                        )
                                    }
                                )
                                1 -> StudioRoot(viewModel = viewModel)
                                else -> DashboardRoot(viewModel = viewModel)
                            }
                            pendingImportUri?.let { uri ->
                                LumaGlassDialog(
                                    theme = theme,
                                    title = stringResource(R.string.backup_confirm_title),
                                    message = stringResource(R.string.backup_confirm_generic),
                                    confirmLabel = stringResource(R.string.backup_confirm_restore),
                                    dismissLabel = stringResource(android.R.string.cancel),
                                    onDismiss = { pendingImportUri = null },
                                    onConfirm = {
                                        pendingImportUri = null
                                        viewModel.importBackup(uri)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Also releases the one-shot guard for OEM Home-settings fallback,
        // which does not provide an Activity Result callback.
        roleRequestInFlight = false
        (application as LumaApp).core.themes.refresh()
        // The system emits nothing when the default launcher changes, so the
        // role is re-resolved every time this screen appears.
        viewModel.refreshRoleStatus()
        viewModel.refreshHistory()
        viewModel.refreshContextDnd()
        viewModel.refreshIconPacks()
        viewModel.refreshFocusPermissions()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            lifecycleScope.launch { viewModel.prefs.setContextNotificationsEnabled(false) }
        }
    }

    private fun requestContextNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            lifecycleScope.launch { viewModel.prefs.setContextNotificationsEnabled(true) }
        }
    }

    private fun requestFocusReminders() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            focusReminderPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // No runtime permission below API 33; app-level notifications may still be off.
            viewModel.onFocusRemindersPermission(true)
        }
    }

    private fun requestHomeRole() {
        if (roleRequestInFlight || isFinishing || isDestroyed) return
        if (RoleHelper.isDefaultLauncher(this)) {
            viewModel.refreshRoleStatus()
            return
        }
        roleRequestInFlight = true
        val intent = RoleHelper.homeRoleRequestIntent(this)
        if (intent != null) {
            runCatching { roleLauncher.launch(intent) }
                .onFailure {
                    roleRequestInFlight = false
                    RoleHelper.openHomeSettings(this)
                }
        } else {
            // Legacy Android/OEM path; onResume rechecks status and releases
            // the guard, but no request is automatically retried.
            RoleHelper.openHomeSettings(this)
        }
    }

    companion object {
        /** Optional tab to open; the home screen's edit mode passes [TAB_STUDIO]. */
        const val EXTRA_TAB = "com.lumaos.pro.launcher.extra.SETTINGS_TAB"
        const val TAB_STUDIO = "studio"
        const val EXTRA_FOCUS_PROTECTION = "com.lumaos.pro.launcher.extra.FOCUS_PROTECTION"
    }
}
