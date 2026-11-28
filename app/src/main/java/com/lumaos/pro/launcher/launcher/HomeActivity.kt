package com.lumaos.pro.launcher.launcher

import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.speech.RecognizerIntent
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.context.ContextEngine
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.VoiceCommand
import com.lumaos.pro.launcher.context.VoiceCommandParser
import com.lumaos.pro.launcher.controls.DndCoordination
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.core.apps.AppEntry
import com.lumaos.pro.launcher.core.apps.AppMatcher
import com.lumaos.pro.launcher.core.apps.DrawerSort
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.core.prefs.GestureKind
import com.lumaos.pro.launcher.core.util.OnboardingEligibility
import com.lumaos.pro.launcher.core.util.RoleHelper
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.effects.EffectsDecision
import com.lumaos.pro.launcher.effects.EffectsPolicy
import com.lumaos.pro.launcher.effects.EffectsPreference
import com.lumaos.pro.launcher.effects.EffectsSignals
import com.lumaos.pro.launcher.icons.IconRenderSpec
import com.lumaos.pro.launcher.icons.LivingIconOverride
import com.lumaos.pro.launcher.intelligence.Profile
import com.lumaos.pro.launcher.intelligence.Profiles
import com.lumaos.pro.launcher.launcher.home.AmbientBackdropView
import com.lumaos.pro.launcher.launcher.home.ChronoDialView
import com.lumaos.pro.launcher.launcher.home.AppLaunchPortalView
import com.lumaos.pro.launcher.launcher.home.DesktopLayout
import com.lumaos.pro.launcher.launcher.home.DrawerAdapter
import com.lumaos.pro.launcher.launcher.home.DrawerController
import com.lumaos.pro.launcher.launcher.home.DrawerRowStyle
import com.lumaos.pro.launcher.launcher.home.EditModeController
import com.lumaos.pro.launcher.launcher.home.EditModeDesign
import com.lumaos.pro.launcher.launcher.home.FocusRestrictionView
import com.lumaos.pro.launcher.launcher.home.FolderOverlay
import com.lumaos.pro.launcher.launcher.home.FolderStyle
import com.lumaos.pro.launcher.launcher.home.HomeGridAdapter
import com.lumaos.pro.launcher.launcher.home.HomePagePagerAdapter
import com.lumaos.pro.launcher.launcher.home.LivingIconPickerSheet
import com.lumaos.pro.launcher.launcher.home.LumaDepthStack
import com.lumaos.pro.launcher.launcher.home.LumaShade
import com.lumaos.pro.launcher.ui.ThemedUiIcons
import com.lumaos.pro.launcher.ui.theme.IconStyle
import com.lumaos.pro.launcher.launcher.home.MenuEntry
import com.lumaos.pro.launcher.launcher.home.PlacementGuideView
import com.lumaos.pro.launcher.launcher.home.ReadoutSources
import com.lumaos.pro.launcher.launcher.home.LumaMenu
import com.lumaos.pro.launcher.launcher.home.ThemedDrawables
import com.lumaos.pro.launcher.launcher.home.WallpaperArtView
import com.lumaos.pro.launcher.launcher.home.Typefaces
import com.lumaos.pro.launcher.launcher.model.Chronometer
import com.lumaos.pro.launcher.launcher.model.ClockStyle
import com.lumaos.pro.launcher.launcher.model.DockStyle
import com.lumaos.pro.launcher.launcher.model.DrawerAction
import com.lumaos.pro.launcher.launcher.model.DrawerFilter
import com.lumaos.pro.launcher.launcher.model.DrawerPresentation
import com.lumaos.pro.launcher.launcher.model.DrawerRow
import com.lumaos.pro.launcher.launcher.model.GestureAction
import com.lumaos.pro.launcher.launcher.model.GridRules
import com.lumaos.pro.launcher.launcher.model.HomeGridSpec
import com.lumaos.pro.launcher.launcher.model.HomeItem
import com.lumaos.pro.launcher.launcher.model.HomeLayout
import com.lumaos.pro.launcher.launcher.model.HomePreset
import com.lumaos.pro.launcher.launcher.model.SmartKind
import com.lumaos.pro.launcher.motion.LumaHaptics
import com.lumaos.pro.launcher.motion.LumaSpring
import com.lumaos.pro.launcher.motion.MotionPolicy
import com.lumaos.pro.launcher.motion.MotionTokens
import com.lumaos.pro.launcher.motion.SpringAnimator
import com.lumaos.pro.launcher.onboarding.OnboardingActivity
import com.lumaos.pro.launcher.settings.SettingsActivity
import com.lumaos.pro.launcher.ui.glass.GlassViews
import com.lumaos.pro.launcher.ui.theme.LumaTokens
import com.lumaos.pro.launcher.ui.theme.LumaComponents
import com.lumaos.pro.launcher.ui.theme.LumaTypeScale
import com.lumaos.pro.launcher.ui.theme.Backdrop
import com.lumaos.pro.launcher.ui.theme.ColorMath
import com.lumaos.pro.launcher.ui.theme.GlassPalette
import com.lumaos.pro.launcher.ui.theme.GlassRole
import com.lumaos.pro.launcher.ui.theme.IconShapes
import com.lumaos.pro.launcher.ui.theme.RadiusRole
import com.lumaos.pro.launcher.ui.theme.ResolvedTheme
import com.lumaos.pro.launcher.ui.theme.ThemeColors
import com.lumaos.pro.launcher.ui.theme.ThemeId
import com.lumaos.pro.launcher.ui.theme.TypeStyle
import com.lumaos.pro.launcher.ui.theme.ThemeEngine
import com.lumaos.pro.launcher.ui.theme.ThemeEnvironment
import com.lumaos.pro.launcher.ui.theme.ThemeSettings
import com.lumaos.pro.launcher.widgets.InsertionPlan
import com.lumaos.pro.launcher.widgets.WidgetCapabilities
import com.lumaos.pro.launcher.widgets.WidgetHostController
import com.lumaos.pro.launcher.widgets.WidgetPicker
import com.lumaos.pro.launcher.widgets.WidgetPlan
import com.lumaos.pro.launcher.widgets.WidgetSlotGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * LumaOS Pro's home screen.
 *
 * Deliberately a View hierarchy rather than Compose. This screen is created and
 * drawn on every return to the desktop, on the weakest hardware LumaOS Pro targets;
 * a static XML tree with RecyclerViews binds in one pass and has no runtime
 * composition to schedule. Compose is used for Settings and the Studio, where
 * the flexibility pays and the cost is paid once.
 *
 * Responsibilities are split: [DrawerController] (drawer sheet, search,
 * categories), [EditModeController] (drag-and-drop editing), [FolderOverlay]
 * (folders), [WidgetHostController] (AppWidgetHost) and [ReadoutSources]
 * (battery/alarm/focus). This class wires them together, applies the theme,
 * composes depth (the desktop receding behind drawer, folders and edit mode),
 * routes gestures and launches apps.
 *
 * The home layout derives from [LauncherViewModel] and DataStore. A small
 * instance-state record also keeps an in-flight widget bind/configuration
 * associated with its id if Android recreates this activity.
 */
class HomeActivity : ComponentActivity(), DrawerController.Host, EditModeController.Host, FolderOverlay.Host,
    LumaShade.Host {

    private val core by lazy { (application as LumaApp).core }
    private val viewModel by lazy { ViewModelProvider(this)[LauncherViewModel::class.java] }

    private val voiceCommandLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val transcript = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (transcript != null) handleVoiceCommand(transcript)
        }
    }

    private val widgetBindLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingWidget ?: return@registerForActivityResult
        if (result.resultCode == RESULT_OK) continueWidgetAdd(pending) else {
            releaseWidgetWhenUnreferenced(pending.appWidgetId)
            pendingWidget = null
        }
    }

    private lateinit var iconLoader: IconLoader
    private lateinit var widgets: WidgetHostController
    private lateinit var readouts: ReadoutSources

    private lateinit var homeRoot: FrameLayout
    private lateinit var wallpaperArt: WallpaperArtView
    private lateinit var backdrop: AmbientBackdropView
    private lateinit var desktop: DesktopLayout
    private lateinit var homeHeader: LinearLayout
    private lateinit var clusterRow: LinearLayout
    private lateinit var clockColumn: LinearLayout
    private lateinit var headerActions: LinearLayout
    private lateinit var dial: ChronoDialView
    private lateinit var homeClock: TextClock
    private lateinit var homeDate: TextClock
    private lateinit var homeContext: TextView
    /** Horizontal snapped pager; its active child is a bounded vertical home grid. */
    private lateinit var homePager: RecyclerView
    private lateinit var homeGrid: RecyclerView
    private lateinit var pageIndicator: LinearLayout
    private lateinit var homePagesAdapter: HomePagePagerAdapter
    private val homePagerSnap = PagerSnapHelper()
    private lateinit var guide: PlacementGuideView
    private lateinit var homeEmpty: TextView
    private lateinit var searchPill: LinearLayout
    private lateinit var dockSurface: FrameLayout
    private lateinit var dockRow: RecyclerView
    // Contextual editing chrome (see EditModeController / EditModeDesign).
    // Neither of these reserves layout space: the capsule shares the search row
    // and the remove target floats over the clock band while a drag is in flight.
    private lateinit var editScrim: View
    private lateinit var editActionBar: LinearLayout
    private lateinit var editRemoveTarget: ImageView
    private lateinit var drawerContainer: FrameLayout
    private lateinit var drawerSheet: LinearLayout
    private lateinit var drawerGrid: RecyclerView
    private lateinit var searchField: EditText

    private lateinit var homeAdapter: HomeGridAdapter
    private lateinit var dockAdapter: HomeGridAdapter
    private lateinit var drawerAdapter: DrawerAdapter

    private lateinit var drawer: DrawerController
    private lateinit var edit: EditModeController
    private lateinit var folders: FolderOverlay
    private var widgetPicker: WidgetPicker? = null

    /**
     * The pull-down panel: Quick Controls above, the device's real notifications
     * below. Built lazily on first open, observing the platform only while it is
     * up, and torn down in onDestroy.
     */
    private var shade: LumaShade? = null
    private var livingIconPicker: LivingIconPickerSheet? = null
    /** Native Focus Protection screen, shown instead of a restricted launch. */
    private var focusRestriction: FocusRestrictionView? = null
    /** Synchronous lifecycle guards; the durable decision remains LumaPrefs.onboardingDone. */
    private var onboardingCheckInFlight = false
    private var onboardingLaunchInFlight = false

    private val onboardingLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // Do not immediately retry an incomplete/cancelled flow here. The next
        // genuine Home resume may offer it again; the completion flag is durable.
        onboardingLaunchInFlight = false
    }

    private lateinit var gestureDetector: GestureDetector
    private lateinit var scaleDetector: ScaleGestureDetector

    // --- live state -------------------------------------------------------
    private var theme: ResolvedTheme = ThemeEngine.resolve(ThemeSettings(), ThemeEnvironment(true, 0))
    private var appliedTheme: ResolvedTheme? = null
    private var effects: EffectsDecision = EffectsPolicy.decide(
        EffectsPreference.AUTO,
        EffectsSignals(com.lumaos.pro.launcher.intelligence.DeviceTier.MEDIUM, com.lumaos.pro.launcher.intelligence.ProfileId.BALANCED, Build.VERSION.SDK_INT)
    )
    private var glassPalette: GlassPalette = GlassViews.palette(theme, effects)
    private var motion: MotionPolicy = MotionPolicy.DEFAULT
    private var profile: Profile = Profiles.BALANCED
    private var appearance = Appearance()
    private var gestureActions: Map<GestureKind, GestureAction> = emptyMap()
    private var homeCellConfig = CellConfig(LumaTokens.iconAppInt, true, 1f, ColorMath.WHITE, true)
    private var dockCellConfig = homeCellConfig.copy(showLabels = false)
    private var drawerCellConfig = CellConfig(LumaTokens.iconAppInt, true, 1f, ColorMath.WHITE, false)
    private var folderCellConfig = drawerCellConfig
    private var widgetsEnabled = true
    private var cellHeightPx = 0
    private var gridColumns = 4
    private var drawerColumns = 4

    /** Window insets are stored once and re-used by every margin calculation. */
    private var safeInsets: Insets = Insets.NONE
    private var editBackdropBlurred = false

    private var drawerProgress = 0f
    private var folderProgress = 0f
    private var editProgress = 0f
    private var modalProgress = 0f
    private var launchProgress = 0f
    private var settleProgress = 1f
    private var parallaxX = 0f
    private val parallaxSpring = SpringAnimator(0f, valueThreshold = 0.002f) { p ->
        parallaxX = p
        applyDepth()
    }
    private lateinit var launchPortal: AppLaunchPortalView
    private var lastBlurRadius = -1f
    private var hardwareLayersPromoted = false
    private var screenInteractive = true
    private var systemGuardsRegistered = false
    private val wallpaperRefreshDebounced = Runnable {
        core.themeManager.refreshFromSystemWallpaper()
        core.themes.refresh()
    }
    private val powerAndWallpaperReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    parallaxSpring.cancel()
                    if (::launchPortal.isInitialized) launchPortal.cancelImmediately()
                    backdrop.setEffects(false, effects.ambientFps, effects.atmosphereDetail)
                    if (Build.VERSION.SDK_INT >= 31 && lastBlurRadius != 0f) {
                        lastBlurRadius = 0f
                        desktop.setRenderEffect(null)
                    }
                    setHardwareTransitionLayers(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    backdrop.setEffects(effects.ambientMotion, effects.ambientFps, effects.atmosphereDetail)
                    applyDepth()
                }
                Intent.ACTION_WALLPAPER_CHANGED -> {
                    undoHandler.removeCallbacks(wallpaperRefreshDebounced)
                    undoHandler.postDelayed(
                        wallpaperRefreshDebounced,
                        LumaTokens.wallpaperChangeDebounceMs
                    )
                }
            }
        }
    }
    private var returningFromApp = false
    private var startupMeasured = false
    private var appsLoadedOnce = false
    private var pendingWidget: WidgetHostController.Pending? = null
    private var widgetPlacementCommitInFlight = false
    private var pendingReconfigureWidgetId: Int? = null
    private var pendingWidgetRemoval: PendingWidgetRemoval? = null
    private val undoHandler = Handler(Looper.getMainLooper())
    private var undoBar: LinearLayout? = null
    private var themeAnimator: SpringAnimator? = null
    /** True while colour roles are interpolating; cells are re-bound once at the end. */
    private var themeAnimating = false

    private val density by lazy { resources.displayMetrics.densityDpi }

    /** Appearance inputs from preferences. */
    private data class Appearance(
        val iconSizeDp: Int = LumaTokens.iconAppInt,
        val showLabels: Boolean = true,
        val textScale: Float = 1f,
        val gridColumns: Int = 4,
        val gridRows: Int = 4,
        val drawerColumns: Int = 4,
        val drawerPresentation: DrawerPresentation = DrawerPresentation.LIST,
        val preset: HomePreset = HomePreset.DEFAULT,
        val dockStyle: DockStyle? = null,
        val iconPack: String? = null,
        val livingIcons: Boolean = true,
        val livingOverrides: Map<ComponentKey, LivingIconOverride> = emptyMap(),
        val explicitTint: Boolean = false
    ) {
        val effectiveDock: DockStyle get() = dockStyle ?: preset.dock
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onboardingLaunchInFlight = savedInstanceState?.getBoolean(STATE_ONBOARDING_LAUNCH_IN_FLIGHT) == true
        savedInstanceState?.getInt(STATE_ACTIVE_PAGE_INDEX, -1)?.takeIf { it >= 0 }?.let {
            viewModel.setActivePage(it)
        }
        core.themes.onConfiguration(resources.configuration)
        // The launcher has always drawn edge to edge behind translucent bars,
        // and Android 15+ enforces that for targetSdk 35+. enableEdgeToEdge()
        // replaces the hand-rolled decorFits call with the versioned platform
        // implementation. The navigation style is explicitly transparent: the
        // home screen draws its own content (and its own contrast) behind the
        // gesture pill / three-button bar, so the default auto scrim must never
        // be applied here. Bar icon colours stay content-driven - they are
        // recomputed from what is actually behind the bars in applyChromeInsets
        // and onDrawerProgress.
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_home)
        bindViews()

        iconLoader = IconLoader(core.appRepository, core.iconCache, core.iconPacks, resources, core.livingIcons)
        iconLoader.onIconReady = ::onIconReady
        widgets = WidgetHostController(this)
        restorePendingWidgets(savedInstanceState)
        readouts = ReadoutSources(this)

        setupAdapters()
        setupControllers()
        setupGestures()
        setupInsets()
        registerPowerAndWallpaperGuards()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // As the home screen, back must not finish the activity: doing
                // so would leave the device with no home at all.
                when {
                    focusRestriction?.isShowing == true -> hideFocusRestriction()
                    // The panel is the topmost surface while it is up, so it is the
                    // first thing Back must close - including mid-drag.
                    shade?.canDragClose() == true -> shade?.dismiss()
                    livingIconPicker?.isShowing == true -> livingIconPicker?.dismiss()
                    widgetPicker?.isShowing == true -> widgetPicker?.dismiss()
                    folders.isOpen -> folders.close()
                    drawer.isOpen || drawer.isAnimating || drawer.progress > 0f -> drawer.close()
                    edit.isActive -> edit.exit()
                }
            }
        })

        theme = core.themes.theme.value
        effects = core.effects.decision.value
        motion = core.effects.motion.value
        applyTheme(theme, animate = false)
        observeState()
    }

    @Suppress("DEPRECATION")
    private fun restorePendingWidgets(state: Bundle?) {
        val info = state?.getParcelable<AppWidgetProviderInfo>(STATE_PENDING_WIDGET_INFO)
        val id = state?.getInt(STATE_PENDING_WIDGET_ID, -1) ?: -1
        if (info != null && id >= 0) pendingWidget = WidgetHostController.Pending(id, info)
        pendingReconfigureWidgetId = state?.getInt(STATE_RECONFIGURE_WIDGET_ID, -1)?.takeIf { it >= 0 }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_ONBOARDING_LAUNCH_IN_FLIGHT, onboardingLaunchInFlight)
        outState.putInt(STATE_ACTIVE_PAGE_INDEX, viewModel.activePageIndex.value)
        pendingWidget?.let {
            outState.putInt(STATE_PENDING_WIDGET_ID, it.appWidgetId)
            outState.putParcelable(STATE_PENDING_WIDGET_INFO, it.info)
        }
        pendingReconfigureWidgetId?.let { outState.putInt(STATE_RECONFIGURE_WIDGET_ID, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        core.cancelBackgroundCacheRelease()
        core.appRepository.registerCallback(packageCallback)
        widgets.startListening()
        com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgets.startObserving(applicationContext)
        readouts.start()
    }

    override fun onStop() {
        // Leaving for Settings, Studio, Wallpaper or another app ends editing.
        // Coming back to a desktop that is still dimmed with a lifted capsule
        // would be a stale state, and no edit flag is persisted.
        if (::edit.isInitialized && edit.isActive) edit.exitImmediately()
        // Leaving the desktop with the panel up would keep its receivers, its
        // media-session callbacks and its keyboard alive in the background.
        shade?.dismissImmediately()
        core.appRepository.unregisterCallback(packageCallback)
        widgets.stopListening()
        com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgets.stopObserving(applicationContext)
        readouts.stop()
        setHardwareTransitionLayers(false)
        core.scheduleBackgroundCacheRelease()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgets.refreshAll(applicationContext) }
        // Refresh on every return to the desktop: an app installed while away
        // must appear without waiting for a broadcast round-trip.
        viewModel.refreshApps()
        core.themes.refresh()
        core.themeManager.refreshFromSystemWallpaper()
        core.effects.refresh()
        readouts.refresh()
        if (shade?.isOpen == true) shade?.controls?.refresh()
        maybeLaunchOnboarding()
        if (returningFromApp) {
            returningFromApp = false
            playReturnSettle()
        }
    }

    override fun onDestroy() {
        undoHandler.removeCallbacks(widgetRemovalTimeout)
        undoHandler.removeCallbacks(wallpaperRefreshDebounced)
        undoHandler.removeCallbacks(packageRefreshCoalesced)
        if (systemGuardsRegistered) {
            runCatching { unregisterReceiver(powerAndWallpaperReceiver) }
            systemGuardsRegistered = false
        }
        // The pending layout write may still be in progress. Retaining an id is
        // safer than deleting a widget that a saved layout still references.
        pendingWidgetRemoval = null
        livingIconPicker?.dismissImmediately()
        livingIconPicker = null
        widgetPicker?.shutdown()
        shade?.shutdown()
        shade = null
        iconLoader.shutdown()
        widgets.clearViews()
        super.onDestroy()
    }

    private fun registerPowerAndWallpaperGuards() {
        if (systemGuardsRegistered) return
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_WALLPAPER_CHANGED)
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                powerAndWallpaperReceiver,
                filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            systemGuardsRegistered = true
        }
    }

    private fun setHardwareTransitionLayers(active: Boolean) {
        if (hardwareLayersPromoted == active) return
        hardwareLayersPromoted = active
        val layerType = if (active) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
        desktop.setLayerType(layerType, null)
        drawerSheet.setLayerType(layerType, null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Host restore is a system broadcast handled by WidgetHostRestoreReceiver,
        // never an untrusted Intent to this exported HOME activity.
        // Pressing Home on the home screen returns to a clean desktop on page 1.
        when {
            shade?.canDragClose() == true -> shade?.dismiss()
            livingIconPicker?.isShowing == true -> livingIconPicker?.dismiss()
            widgetPicker?.isShowing == true -> widgetPicker?.dismiss()
            folders.isOpen -> folders.close()
            drawer.isOpen || drawer.isAnimating || drawer.progress > 0f -> drawer.close()
            edit.isActive -> edit.exit()
            else -> {
                if (::homePagesAdapter.isInitialized && viewModel.activePageIndex.value != 0) {
                    homePager.smoothScrollToPosition(0)
                    onHomePageSelected(0)
                }
                homeGrid.smoothScrollToPosition(0)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_CONFIGURE_WIDGET -> {
                val pending = pendingWidget ?: return
                if (resultCode == RESULT_OK) finishWidgetAdd(pending) else {
                    releaseWidgetWhenUnreferenced(pending.appWidgetId)
                    pendingWidget = null
                }
            }
            // Re-configuring an already placed widget never changes its id or
            // placement; just refresh its reported size when the provider accepts.
            REQUEST_RECONFIGURE_WIDGET -> {
                val id = pendingReconfigureWidgetId
                pendingReconfigureWidgetId = null
                if (resultCode == RESULT_OK && id != null) {
                    val item = homeAdapter.items.filterIsInstance<HomeItem.Widget>()
                        .firstOrNull { it.appWidgetId == id }
                    item?.let { reportWidgetSize(it.appWidgetId, it.rows) }
                }
            }
        }
    }

    private fun maybeLaunchOnboarding() {
        // onResume can be re-entered while DataStore is being read (including
        // while another activity is launching). Reserve synchronously so two
        // lifecycle callbacks cannot both observe onboarding_done=false.
        if (onboardingCheckInFlight || onboardingLaunchInFlight || isFinishing || isDestroyed) return
        onboardingCheckInFlight = true
        lifecycleScope.launch {
            try {
                try {
                    viewModel.prefs.initializeDefaultExperienceIfUnconfigured()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LumaLog.e("Could not initialize the default experience", e)
                }
                val isDefaultHome = RoleHelper.isDefaultLauncher(this@HomeActivity)
                val onboardingDone = viewModel.prefs.isOnboardingDoneOnce()
                val isUpgrade = isUpgradeInstall()
                if (OnboardingEligibility.shouldOfferTour(onboardingDone, isDefaultHome, isUpgrade)) {
                    onboardingLaunchInFlight = true
                    onboardingLauncher.launch(Intent(this@HomeActivity, OnboardingActivity::class.java))
                    return@launch
                }
                if (isUpgrade && !onboardingDone) {
                    LumaLog.i("Existing install updated; first-run walkthrough is available from Settings only")
                }
                // The role is always checked independently. Being onboarded is
                // not evidence that Android currently selects LumaOS Pro for Home.
                if (OnboardingEligibility.shouldMarkDoneImplicitly(onboardingDone, isDefaultHome, isUpgrade)) {
                    viewModel.prefs.setOnboardingDone(true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onboardingLaunchInFlight = false
                LumaLog.e("Could not check onboarding and Home-role state", e)
            } finally {
                onboardingCheckInFlight = false
            }
        }
    }

    /**
     * Whether this package was replaced after it was installed. A fresh install
     * reports equal timestamps; an update moves [android.content.pm.PackageInfo.lastUpdateTime].
     * Unknown values (0) count as "not an upgrade" so a device that cannot
     * report timestamps still gets the tour once.
     */
    private fun isUpgradeInstall(): Boolean = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        OnboardingEligibility.isUpgrade(info.firstInstallTime, info.lastUpdateTime)
    } catch (e: Exception) {
        LumaLog.w("Could not read install timestamps; treating launch as first run")
        false
    }

    // ------------------------------------------------------------------- setup

    private fun bindViews() {
        homeRoot = findViewById(R.id.home_root)
        wallpaperArt = findViewById(R.id.wallpaper_art)
        backdrop = findViewById(R.id.backdrop)
        wallpaperArt.onUnavailable = {
            // Restore the theme's own backdrop rather than showing an empty panel.
            if (theme.backdrop == Backdrop.LUMA) {
                wallpaperArt.visibility = View.GONE
                backdrop.setFallbackSolid(true)
            }
        }
        desktop = findViewById(R.id.desktop)
        homeHeader = findViewById(R.id.home_header)
        clusterRow = findViewById(R.id.cluster_row)
        clockColumn = findViewById(R.id.clock_column)
        headerActions = findViewById(R.id.header_actions)
        dial = findViewById(R.id.home_dial)
        homeClock = findViewById(R.id.home_clock)
        homeDate = findViewById(R.id.home_date)
        homeContext = findViewById(R.id.home_context)
        homePager = findViewById(R.id.home_grid)
        homePager.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        homePager.overScrollMode = View.OVER_SCROLL_NEVER
        pageIndicator = findViewById(R.id.home_page_indicator)
        guide = findViewById(R.id.placement_guide)
        homeEmpty = findViewById(R.id.home_empty)
        searchPill = findViewById(R.id.home_search_pill)
        dockSurface = findViewById(R.id.dock_surface)
        dockRow = findViewById(R.id.dock_row)
        editScrim = findViewById(R.id.edit_scrim)
        editActionBar = findViewById(R.id.edit_action_bar)
        editRemoveTarget = findViewById(R.id.edit_remove_target)
        drawerContainer = findViewById(R.id.drawer_container)
        drawerSheet = findViewById(R.id.drawer_sheet)
        drawerGrid = findViewById(R.id.drawer_grid)
        searchField = findViewById(R.id.search_field)

        homePagerSnap.attachToRecyclerView(homePager)
        homePager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val manager = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val snapped = homePagerSnap.findSnapView(manager) ?: return
                val position = manager.getPosition(snapped)
                if (position != RecyclerView.NO_POSITION && position != viewModel.activePageIndex.value) onHomePageSelected(position)
            }
        })
        dockRow.layoutManager = GridLayoutManager(this, gridColumns)
        dockRow.itemAnimator = LumaSpring.ItemAnimator { motion }
        drawerGrid.layoutManager = createDrawerLayoutManager()
        drawerGrid.setHasFixedSize(true)
        drawerGrid.setItemViewCacheSize(LumaTokens.drawerItemViewCacheSize)
        drawerGrid.recycledViewPool.setMaxRecycledViews(0, LumaTokens.drawerRecycledPoolMax)
        drawerGrid.itemAnimator = null
        drawerGrid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refreshResponsiveIcons() }
    }

    private fun createDrawerLayoutManager(): RecyclerView.LayoutManager {
        val spans = drawerColumns
        return GridLayoutManager(this, spans).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if (::drawerAdapter.isInitialized && drawerAdapter.isFullSpan(position)) spanCount else 1
            }
        }
    }

    private fun setupAdapters() {
        val gridListener = object : HomeGridAdapter.Listener {
            override fun onItemClick(item: HomeItem, position: Int, view: View) = onHomeItemClick(item, position, view, isDock = false)

            /**
             * A long press lifts the item and hands the gesture to the drag
             * handler in the same event. No menu is shown here: the menu is the
             * *release* action for a hold that never moved (EditModeController
             * reports it), so one gesture can never be handled twice.
             */
            override fun onItemLongClick(item: HomeItem, position: Int, view: View): Boolean =
                edit.beginItemDrag(position, view)
            override fun onWidgetRemove(item: HomeItem.Widget, position: Int, view: View) {
                removeWidgetWithUndo(item)
            }
            override fun onWidgetResizeOptions(item: HomeItem.Widget, position: Int, view: View) {
                // The ordinary long-press is reserved for dragging in edit mode.
                showHomeMenu(item, position, view, isDock = false)
            }
            override fun onWidgetResize(item: HomeItem.Widget, rows: Int, commit: Boolean) {
                if (commit) {
                    val caps = widgets.infoFor(item.appWidgetId)?.let { widgets.capabilities(it, cellHeightPx) }
                    val safeRows = caps?.let { WidgetPlan.clampRows(rows, it) } ?: rows
                    viewModel.resizeWidget(
                        item.appWidgetId, safeRows, homeGridSpec(),
                        minRows = caps?.minRows ?: HomeLayout.MIN_WIDGET_ROWS,
                        maxRows = caps?.maxRows ?: HomeLayout.MAX_WIDGET_ROWS
                    )
                    reportWidgetSize(item.appWidgetId, safeRows)
                }
            }
        }
        val createHomeAdapter: (Int) -> HomeGridAdapter = { pageIndex ->
            HomeGridAdapter(
                config = { homeCellConfig },
                iconLoader = iconLoader,
                density = density,
                folderStyle = ::folderStyle,
                labelFor = viewModel::labelFor,
                smartMembers = { viewModel.smartMembers(it) },
                widgetHost = object : HomeGridAdapter.WidgetViews {
                    override fun viewFor(item: HomeItem.Widget): View? {
                        // Hosted widget views have one parent; off-screen pages
                        // bind them only after their page becomes active.
                        if (pageIndex != viewModel.activePageIndex.value) return null
                        return widgets.viewFor(this@HomeActivity, item.appWidgetId)
                            ?.also { reportWidgetSize(item.appWidgetId, item.rows) }
                    }
                    override fun rowHeightPx(): Int = cellHeightPx
                    override fun gutterPx(): Int = homeGutterPx()
                    override fun editOutline() = ThemedDrawables.surface(
                        ColorMath.withAlpha(theme.colors.accent, 0.08f), theme.corner(18f) * resources.displayMetrics.density,
                        theme.colors.accent, dp(1)
                    )
                    override fun handle() = ThemedDrawables.surface(theme.colors.accent, dp(12).toFloat())
                    override fun frame() = widgetFrameDrawable()
                    override fun frameRadiusPx() = theme.corner(LumaComponents.of(theme).shapes.widgetDp) * resources.displayMetrics.density
                    override fun capabilitiesFor(item: HomeItem.Widget): WidgetCapabilities? =
                        widgets.infoFor(item.appWidgetId)?.let { widgets.capabilities(it, cellHeightPx) }
                    override fun showMissingWidgetPlaceholder(): Boolean = pageIndex == viewModel.activePageIndex.value
                },
                listener = gridListener
            )
        }
        homeGrid = createHomePageGrid()
        homeAdapter = createHomeAdapter(0)
        homePagesAdapter = HomePagePagerAdapter(
            initialGrid = homeGrid,
            initialAdapter = homeAdapter,
            createGrid = ::createHomePageGrid,
            createAdapter = createHomeAdapter,
            onGridBound = ::onHomeGridBound
        )
        homePager.setItemViewCacheSize(HomeLayout.MAX_PAGES - 1)
        homePager.adapter = homePagesAdapter

        dockAdapter = HomeGridAdapter(
            config = { dockCellConfig },
            iconLoader = iconLoader,
            density = density,
            folderStyle = ::folderStyle,
            labelFor = viewModel::labelFor,
            smartMembers = { viewModel.smartMembers(it) },
            widgetHost = null,
            listener = object : HomeGridAdapter.Listener {
                override fun onItemClick(item: HomeItem, position: Int, view: View) =
                    onHomeItemClick(item, position, view, isDock = true)

                /** Same contract as the grid: hold to pick up, release to keep it still for actions. */
                override fun onItemLongClick(item: HomeItem, position: Int, view: View): Boolean =
                    edit.beginDockDrag(position, view)
            }
        )
        dockRow.adapter = dockAdapter

        drawerAdapter = DrawerAdapter(
            cellConfig = { drawerCellConfig },
            presentation = { DrawerPresentation.GRID },
            rowStyle = ::drawerRowStyle,
            iconLoader = iconLoader,
            density = density,
            shortcutIcon = ::shortcutIcon,
            onClick = ::onDrawerRowClick,
            onLongClick = ::onDrawerRowLongClick
        )
        drawerGrid.adapter = drawerAdapter
    }

    private fun createHomePageGrid(): RecyclerView {
        val pageGrid = RecyclerView(this)
        pageGrid.layoutManager = object : GridLayoutManager(this, gridColumns) {
            override fun canScrollVertically(): Boolean {
                val items = (pageGrid.adapter as? HomeGridAdapter)?.items ?: return false
                val grid = homeGridSpec()
                val configuredRows = appearance.gridRows.coerceAtLeast(1)
                val measuredRows = cellHeightPx * configuredRows + dp(8) * configuredRows +
                    pageGrid.paddingTop + pageGrid.paddingBottom
                // Keep pre-overhaul oversized layouts and unusually short
                // viewports reachable; ordinary validated pages fit without scrolling.
                return grid.cellsUsed(items) > grid.pageCellCapacity ||
                    (pageGrid.height > 0 && measuredRows > pageGrid.height)
            }
        }.apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if ((pageGrid.adapter as? HomeGridAdapter)?.isWidget(position) == true) spanCount else 1
            }
        }
        pageGrid.isNestedScrollingEnabled = false
        pageGrid.isVerticalScrollBarEnabled = false
        pageGrid.overScrollMode = View.OVER_SCROLL_NEVER
        pageGrid.clipChildren = false
        pageGrid.clipToPadding = false
        val margin = currentScreenMarginPx()
        pageGrid.setPadding(margin, dp(4), margin, dp(4))
        pageGrid.itemAnimator = LumaSpring.ItemAnimator { motion }
        pageGrid.addItemDecoration(object : RecyclerView.ItemDecoration() {
            private val gutterPx = homeGutterPx()
            override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                outRect.set(gutterPx, gutterPx, gutterPx, gutterPx)
            }
        })
        pageGrid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refreshResponsiveIcons()
            if (::homeGrid.isInitialized && pageGrid === homeGrid) updateHomeCellSizing()
            if (::homeGrid.isInitialized && pageGrid === homeGrid && ::edit.isInitialized && edit.isActive) {
                edit.updateGuideMetrics()
            }
        }
        pageGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (::homeGrid.isInitialized && pageGrid === homeGrid && ::edit.isInitialized && edit.isActive) {
                    edit.updateGuideMetrics()
                }
            }
        })
        return pageGrid
    }

    private fun onHomeGridBound(pageIndex: Int, grid: RecyclerView, adapter: HomeGridAdapter) {
        if (pageIndex != viewModel.activePageIndex.value) return
        homeGrid = grid
        homeAdapter = adapter
        if (::edit.isInitialized && edit.isActive) edit.attachGrid(grid, adapter)
    }

    private fun onHomePageSelected(pageIndex: Int) {
        if (pageIndex !in 0 until homePagesAdapter.itemCount) return
        val previous = viewModel.activePageIndex.value
        val grid = homePagesAdapter.gridAt(pageIndex) ?: return
        val adapter = homePagesAdapter.adapterAt(pageIndex) ?: return
        homeGrid = grid
        homeAdapter = adapter
        viewModel.setActivePage(pageIndex)
        if (previous != pageIndex) {
            homePagesAdapter.adapterAt(previous)?.let { old -> old.notifyItemRangeChanged(0, old.itemCount) }
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        if (::edit.isInitialized && edit.isActive) edit.attachGrid(grid, adapter)
        updateHomeCellSizing()
        updatePageIndicator(homePagesAdapter.itemCount, pageIndex)
    }

    private fun setupControllers() {
        drawer = DrawerController(
            context = this,
            container = drawerContainer,
            sheet = drawerSheet,
            scrim = findViewById(R.id.drawer_scrim),
            grid = drawerGrid,
            searchField = searchField,
            clearButton = findViewById(R.id.search_clear),
            emptyView = findViewById(R.id.empty_view),
            title = findViewById(R.id.drawer_title),
            subtitle = findViewById(R.id.drawer_subtitle),
            handle = findViewById(R.id.drawer_handle),
            host = this
        )
        edit = EditModeController(
            context = this,
            grid = homeGrid,
            adapter = homeAdapter,
            dockRow = dockRow,
            dockAdapter = dockAdapter,
            guide = guide,
            actionBar = editActionBar,
            removeTarget = editRemoveTarget,
            host = this
        )
        folders = FolderOverlay(this, homeRoot, iconLoader, density, this)
        launchPortal = AppLaunchPortalView(this).apply {
            onLaunchProgress = { p ->
                launchProgress = p
                applyDepth()
            }
        }
        val dScale = resources.displayMetrics.density
        LumaDepthStack.bindLayerElevation(wallpaperArt, LumaTokens.depthWallpaper, dScale)
        LumaDepthStack.bindLayerElevation(backdrop, LumaTokens.depthWallpaper, dScale)
        LumaDepthStack.bindLayerElevation(desktop, LumaTokens.depthHome, dScale)
        LumaDepthStack.bindLayerElevation(drawerContainer, LumaTokens.depthDrawer, dScale)
        LumaDepthStack.bindLayerElevation(launchPortal, LumaTokens.depthLaunchPortal, dScale)
        homeRoot.addView(
            launchPortal,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // Elevation, not add order, decides the stack: depthControlCenter keeps the
        // panel above the drawer and below the widget picker and the launch portal.
        shade = LumaShade(this, homeRoot, lifecycleScope, this)

        findViewById<View>(R.id.drawer_close).setOnClickListener { drawer.close() }
        findViewById<View>(R.id.drawer_options).setOnClickListener { showDrawerOptions(it) }
        findViewById<View>(R.id.home_search).setOnClickListener { drawer.open(focusSearch = true) }
        findViewById<View>(R.id.home_settings).setOnClickListener { openSettings() }
        searchPill.setOnClickListener { drawer.open(focusSearch = true) }
        findViewById<View>(R.id.search_pill_voice).setOnClickListener { launchVoiceCommand() }
        findViewById<View>(R.id.search_pill_settings).setOnClickListener { openSettings() }
        homeEmpty.setOnClickListener { drawer.open(focusSearch = false) }
        homeContext.setOnClickListener { showContextMenu(homeClock) }
        // The clock is the single focal point. Long-press actions keep context
        // selection and settings reachable without header controls or chips.
        homeClock.setOnLongClickListener { showContextMenu(homeClock); true }
        homeDate.setOnLongClickListener { openSettings(); true }
        searchPill.setOnLongClickListener { openSettings(); true }
        homeClock.contentDescription = getString(R.string.home_clock_description) + ". " +
            getString(R.string.home_clock_long_press_hint)
        homeDate.contentDescription = getString(R.string.home_date_long_press_hint)
    }

    /**
     * System bars and cutouts: content is inset by hand because the window
     * draws edge to edge behind translucent bars.
     */
    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(homeRoot) { _, insets ->
            safeInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            applyChromeInsets()
            drawerSheet.setPadding(safeInsets.left, 0, safeInsets.right, 0)
            findViewById<View>(R.id.drawer_top_pad).layoutParams =
                findViewById<View>(R.id.drawer_top_pad).layoutParams.apply { height = safeInsets.top }
            findViewById<View>(R.id.drawer_bottom_pad).layoutParams =
                findViewById<View>(R.id.drawer_bottom_pad).layoutParams.apply { height = safeInsets.bottom }
            bottomInset = safeInsets.bottom
            shade?.onInsetsChanged()
            insets
        }
        ViewCompat.requestApplyInsets(homeRoot)
        updateSideBySide()
    }

    /**
     * Single source of truth for the home composition's insets.
     *
     * Editing deliberately does not appear here. Nothing is reserved for chrome:
     * the action capsule lives inside the search row, the remove target floats
     * over the clock band, and the workspace keeps one resting geometry, so
     * starting or ending an editing session never moves a single icon.
     */
    private fun applyChromeInsets() {
        if (!::desktop.isInitialized) return
        val safe = safeInsets
        val marginPx = currentScreenMarginPx()

        desktop.setPadding(safe.left, safe.top + dp(2), safe.right, safe.bottom + dp(2))

        // Grid and drop zones share one content box, so a dashed slot sits
        // exactly on its cell.
        val grids = (if (::homePagesAdapter.isInitialized) homePagesAdapter.visibleGrids() else emptyList()) +
            if (::homeGrid.isInitialized) listOf(homeGrid) else emptyList()
        grids.distinct().forEach { grid ->
            if (grid.paddingLeft != marginPx || grid.paddingRight != marginPx) {
                grid.setPadding(marginPx, grid.paddingTop, marginPx, grid.paddingBottom)
            }
        }
        setHorizontalMargins(guide, marginPx)
        setHorizontalMargins(dockSurface, marginPx)

        // The remove target floats under the status bar, over the clock band it
        // shares with the drop zone that arms removal.
        (editRemoveTarget.layoutParams as FrameLayout.LayoutParams).apply {
            val topMarginWanted = safe.top + dp(EditModeDesign.removeTargetTopMarginDp.toInt())
            if (topMargin != topMarginWanted) {
                topMargin = topMarginWanted
                editRemoveTarget.layoutParams = this
            }
        }
    }

    private fun setHorizontalMargins(view: View, marginPx: Int) {
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (lp.marginStart == marginPx && lp.marginEnd == marginPx) return
        lp.marginStart = marginPx
        lp.marginEnd = marginPx
        view.layoutParams = lp
    }

    /**
     * One margin for the whole composition, at rest and while editing. Keeping
     * it constant is what stops the grid, the dock and the drop zones from
     * reflowing the moment a session starts.
     */
    private fun currentScreenMarginPx(): Int = dp(LumaTokens.screenMarginHorizontal.roundToInt())

    /**
     * One side of the home grid's gutter, exactly as the item decoration applies
     * it. Widget slot height, the size reported to a provider and the drop-zone
     * pitch all derive from this, so none of them can drift from the cells the
     * RecyclerView really lays out.
     */
    private fun homeGutterPx(): Int = dp(WidgetSlotGeometry.GUTTER_DP.roundToInt())

    /** One row of the home grid as laid out: the cell plus its decoration on both sides. */
    private fun homeRowPitchPx(): Int = WidgetSlotGeometry.pitchPx(cellHeightPx, homeGutterPx())

    private var bottomInset = 0

    private fun updateSideBySide() {
        val cfg = resources.configuration
        desktop.sideBySide = GridRules.useSideBySide(cfg.screenWidthDp, cfg.screenHeightDp)
        homeHeader.gravity = if (desktop.sideBySide) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
    }

    // --------------------------------------------------------------- gestures

    /**
     * Which overlay owns the current touch stream.
     *
     * [SHADE] is a pull that opens the panel; [SHADE_CLOSE] is a drag on the
     * panel's scrim that closes it. They are separate because the first is claimed
     * against the drawer's own gestures and the second only exists while the panel
     * is up, where nothing else may interpret the stream at all.
     */
    private enum class DragMode { NONE, DRAWER, SEARCH_PULL, SHADE, SHADE_CLOSE }

    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var downOnScrollableGrid = false
    private var shadeDownOnScrim = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private var pinchScale = 1f

    private fun setupGestures() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val from = e1 ?: return false
                val dx = e2.x - from.x
                val dy = e2.y - from.y
                val threshold = dp(SWIPE_MIN_DISTANCE_DP)
                if (abs(dy) > threshold && abs(dy) > abs(dx)) {
                    if (dy < 0) {
                        // Swipe up is handled by the finger-tracked drawer when
                        // bound to it; any other binding fires here.
                        if (swipeUpAction() !is GestureAction.OpenDrawer) performGesture(GestureKind.SWIPE_UP)
                    } else if (!homeGrid.canScrollVertically(-1) || !downOnScrollableGrid) {
                        if (swipeDownAction() !is GestureAction.OpenSearch) performGesture(GestureKind.SWIPE_DOWN)
                    }
                    return true
                }
                if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.5f) {
                    val direction = if (dx < 0) -1 else 1
                    val target = viewModel.activePageIndex.value + direction
                    if (target !in 0 until homePagesAdapter.itemCount) {
                        val gesture = if (direction < 0) GestureKind.SWIPE_LEFT else GestureKind.SWIPE_RIGHT
                        if (gestureActions[gesture] != null && gestureActions[gesture] != GestureAction.None) {
                            performGesture(gesture)
                            return true
                        }
                    }
                    // In-range swipes belong to the horizontal snapped pager.
                    return false
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                // Ignored over an icon: the first tap has already launched it.
                if (isOverItem(e.rawX, e.rawY)) return false
                performGesture(GestureKind.DOUBLE_TAP)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (isOverItem(e.rawX, e.rawY)) return
                LumaHaptics.longPress(desktop)
                performGesture(GestureKind.LONG_PRESS)
            }
        })
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchScale = 1f
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                pinchScale *= detector.scaleFactor
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                if (pinchScale < 0.78f) performGesture(GestureKind.PINCH_IN)
            }
        })
    }

    private fun swipeUpAction(): GestureAction = gestureActions[GestureKind.SWIPE_UP] ?: GestureKind.SWIPE_UP.default
    private fun swipeDownAction(): GestureAction = gestureActions[GestureKind.SWIPE_DOWN] ?: GestureKind.SWIPE_DOWN.default

    private fun overlayBlocksGestures(): Boolean =
        folders.isOpen || widgetPicker?.isShowing == true || edit.isActive || shade?.canDragClose() == true

    /**
     * Events are seen at the activity level so a swipe anywhere is recognised
     * while children still receive taps. A vertical drag that should move the
     * drawer is claimed after the touch slop; children then get CANCEL.
     * Catching the drawer mid-spring immediately stops the spring and hands
     * 1:1 finger tracking back without any jump.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        shade?.let { panel ->
            // While the panel is up it owns the stream: nothing underneath may
            // interpret a drag, and only a drag that began on the scrim can close
            // it, so the notification list keeps every scroll it is entitled to.
            if (panel.canDragClose()) {
                if (trackShadeDrag(ev, panel)) return true
                return super.dispatchTouchEvent(ev)
            }
        }
        if (overlayBlocksGestures()) {
            // While editing, a tap on empty workspace (not on an icon, a page dot
            // or the action capsule) leaves the session — the conventional
            // Android "tap outside to dismiss", with no Done hunting required.
            if (::edit.isInitialized && edit.isActive) trackEditDismissTap(ev)
            return super.dispatchTouchEvent(ev)
        }
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                lastY = ev.rawY
                dragMode = DragMode.NONE
                downOnScrollableGrid = isInside(homeGrid, ev.rawX, ev.rawY) &&
                    (homeGrid.canScrollVertically(1) || homeGrid.canScrollVertically(-1))
                if (drawer.isAnimating && drawer.progress > 0.04f && drawer.progress < 0.96f) {
                    dragMode = DragMode.DRAWER
                    drawer.startTracking()
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DragMode.NONE && ev.pointerCount == 1) {
                    val dy = ev.rawY - downY
                    val dx = ev.rawX - downX
                    if (abs(dy) > touchSlop * 1.5f && abs(dy) > abs(dx) * 1.3f) {
                        val opening = !drawer.isOpen && dy < 0 && swipeUpAction() is GestureAction.OpenDrawer &&
                            !(downOnScrollableGrid && homeGrid.canScrollVertically(1))
                        val closing = drawer.isOpen && dy > 0 && drawer.canDragClose()
                        val searchPull = !drawer.isOpen && dy > 0 && swipeDownAction() is GestureAction.OpenSearch &&
                            !(downOnScrollableGrid && homeGrid.canScrollVertically(-1))
                        // The panel is pulled down exactly where search would be, so
                        // the user's own binding decides which of the two it is; they
                        // can never both be armed for one swipe-down. The 1:1 drag is
                        // claimed only inside the band under the status bar: a
                        // swipe-down from anywhere else still opens the panel through
                        // the fling action, but never competes with an icon drag or a
                        // page swipe in the middle of the screen.
                        val shadePull = !drawer.isOpen && dy > 0 && shade != null &&
                            swipeDownAction() is GestureAction.OpenQuickControls &&
                            LumaShade.isShadePullZone(
                                downY = downY,
                                topInsetPx = safeInsets.top,
                                density = resources.displayMetrics.density,
                                dragSlopPx = touchSlop
                            ) &&
                            !(downOnScrollableGrid && homeGrid.canScrollVertically(-1))
                        if (opening || closing || searchPull || shadePull) {
                            dragMode = when {
                                shadePull -> DragMode.SHADE
                                searchPull -> DragMode.SEARCH_PULL
                                else -> DragMode.DRAWER
                            }
                            lastY = ev.rawY
                            if (dragMode == DragMode.SHADE) shade?.startTracking() else drawer.startTracking()
                            if (closing) drawer.hideKeyboard()
                            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancel)
                            cancel.recycle()
                        }
                    } else if (!drawer.isOpen && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.4f && homeRoot.width > 0) {
                        val normalized = (dx / homeRoot.width.toFloat()).coerceIn(-0.35f, 0.35f)
                        parallaxSpring.track(normalized)
                    }
                }
                if (dragMode == DragMode.DRAWER) {
                    drawer.trackBy(ev.rawY - lastY)
                    lastY = ev.rawY
                    return true
                }
                if (dragMode == DragMode.SEARCH_PULL) {
                    drawer.trackBy(-(ev.rawY - lastY))
                    lastY = ev.rawY
                    return true
                }
                if (dragMode == DragMode.SHADE) {
                    shade?.trackBy(ev.rawY - lastY)
                    lastY = ev.rawY
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (abs(parallaxX) > 0.002f) {
                    tracker.computeCurrentVelocity(1000)
                    val vx = if (homeRoot.width > 0) tracker.xVelocity / homeRoot.width else 0f
                    parallaxSpring.setVelocity(vx * 0.25f)
                    parallaxSpring.animateTo(0f, MotionTokens.LUMA, motion)
                }
                if (dragMode == DragMode.DRAWER) {
                    tracker.computeCurrentVelocity(1000)
                    drawer.release(tracker.yVelocity)
                    dragMode = DragMode.NONE
                    recycleTracker()
                    return true
                }
                if (dragMode == DragMode.SEARCH_PULL) {
                    tracker.computeCurrentVelocity(1000)
                    drawer.release(-tracker.yVelocity, focusSearchWhenOpened = true)
                    dragMode = DragMode.NONE
                    recycleTracker()
                    return true
                }
                if (dragMode == DragMode.SHADE) {
                    tracker.computeCurrentVelocity(1000)
                    shade?.release(tracker.yVelocity)
                    dragMode = DragMode.NONE
                    recycleTracker()
                    return true
                }
                recycleTracker()
            }
        }
        if (!drawer.isOpen) {
            gestureDetector.onTouchEvent(ev)
            scaleDetector.onTouchEvent(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * Drag-to-close for the panel, claimed only after the touch slop and only for
     * a drag that started on the scrim and moves upwards - the direction that
     * closes a panel hanging from the top edge. Children are cancelled the moment
     * the panel takes over, so no view keeps a stream the panel is now drawing.
     *
     * @return true when this event was consumed by the panel.
     */
    private fun trackShadeDrag(ev: MotionEvent, shade: LumaShade): Boolean {
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                lastY = ev.rawY
                dragMode = DragMode.NONE
                shadeDownOnScrim = shade.ownsDismissDrag(ev.rawX, ev.rawY)
            }
            MotionEvent.ACTION_MOVE -> if (shadeDownOnScrim && ev.pointerCount == 1) {
                if (dragMode != DragMode.SHADE_CLOSE && ev.rawY - downY < -touchSlop * 1.5f) {
                    dragMode = DragMode.SHADE_CLOSE
                    lastY = ev.rawY
                    shade.startTracking()
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                if (dragMode == DragMode.SHADE_CLOSE) {
                    shade.trackBy(ev.rawY - lastY)
                    lastY = ev.rawY
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasClosing = dragMode == DragMode.SHADE_CLOSE
                if (wasClosing) {
                    tracker.computeCurrentVelocity(1000)
                    shade.release(tracker.yVelocity)
                }
                dragMode = DragMode.NONE
                shadeDownOnScrim = false
                recycleTracker()
                if (wasClosing) return true
            }
        }
        return false
    }

    private fun recycleTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun isInside(view: View, rawX: Float, rawY: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawY >= loc[1] && rawX <= loc[0] + view.width && rawY <= loc[1] + view.height
    }

    /** True when the point is over an actual cell or control rather than empty space. */
    private fun isOverItem(rawX: Float, rawY: Float): Boolean {
        for (control in arrayOf(headerActions, homeEmpty, searchPill, homeContext, dial, pageIndicator)) {
            if (isInside(control, rawX, rawY)) return true
        }
        // The contextual capsule only exists while editing; it is not a control
        // before that, so it must not be treated as an "item" either.
        if (::editActionBar.isInitialized && isInside(editActionBar, rawX, rawY)) return true
        for (recycler in arrayOf(homeGrid, dockRow)) {
            if (!isInside(recycler, rawX, rawY)) continue
            val loc = IntArray(2)
            recycler.getLocationOnScreen(loc)
            if (recycler.findChildViewUnder(rawX - loc[0], rawY - loc[1]) != null) return true
        }
        return false
    }

    private var editTapDownX = 0f
    private var editTapDownY = 0f
    private var editTapTime = 0L

    /**
     * One tap, on empty workspace, while editing, with no item in the air.
     *
     * Deliberately narrow: a tap on an icon, the capsule or a page control is
     * left to that control, and a drag never reaches here because the drag
     * handler owns the touch stream.
     */
    private fun trackEditDismissTap(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                editTapDownX = ev.rawX
                editTapDownY = ev.rawY
                editTapTime = android.os.SystemClock.uptimeMillis()
            }
            MotionEvent.ACTION_UP -> {
                val moved = abs(ev.rawX - editTapDownX) > touchSlop || abs(ev.rawY - editTapDownY) > touchSlop
                val quick = android.os.SystemClock.uptimeMillis() - editTapTime <
                    ViewConfiguration.getLongPressTimeout().toLong()
                if (!moved && quick && !edit.dragInProgress && !isOverItem(ev.rawX, ev.rawY)) edit.exit()
            }
        }
    }

    private fun performGesture(kind: GestureKind) {
        when (val action = gestureActions[kind] ?: kind.default) {
            GestureAction.None -> Unit
            GestureAction.OpenDrawer -> drawer.open(focusSearch = false)
            GestureAction.OpenSearch -> drawer.open(focusSearch = true)
            GestureAction.OpenQuickControls -> shade?.open()
            GestureAction.OpenSettings -> openSettings()
            GestureAction.OpenWallpaperPicker -> openWallpaperPicker()
            GestureAction.EnterEditMode -> edit.enter()
            GestureAction.OpenStudio -> openStudio()
            GestureAction.NextContextProfile -> cycleContextProfile()
            GestureAction.VoiceCommand -> launchVoiceCommand()
            is GestureAction.OpenApp -> action.key?.let { launchApp(it, null) }
        }
    }

    // ------------------------------------------------------------ observation

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch {
                    viewModel.isLoading.collect { loading ->
                        if (!loading && !viewModel.appRefreshFailed.value && !appsLoadedOnce) {
                            appsLoadedOnce = true
                            val apps = viewModel.apps.value
                            if (apps.isNotEmpty() && profile.preloadIcons) {
                                iconLoader.preload(apps.map { it.key }, density, maxCount = profile.maxCachedIcons)
                            }
                            // Empty/cold launches are real starts too; measuring
                            // only non-empty app lists hid the slowest edge case.
                            measureStartupWhenDrawn()
                        }
                    }
                }

                launch {
                    combine(
                        combine(viewModel.drawer, viewModel.isLoading, viewModel.query) { out, loading, q ->
                            Triple(out, loading, q)
                        },
                        viewModel.appRefreshFailed
                    ) { state, refreshFailed -> state to refreshFailed }
                        .collect { (state, refreshFailed) ->
                            drawer.submit(state.first, drawerAdapter, state.second, state.third, refreshFailed)
                        }
                }

                launch { viewModel.prefs.widgetsEnabled.collect { widgetsEnabled = it } }

                launch {
                    combine(viewModel.activeContextProfile, readouts.state) { p, r -> p to r }.collect { (p, r) ->
                        dial.snapshot = r
                        // Reuse the existing foreground battery receiver; no extra poll/service.
                        com.lumaos.pro.launcher.widgets.battery.BatteryWidgetProvider.refresh(applicationContext)
                        homeContext.text = Chronometer.readoutLine(
                            r, p.title, System.currentTimeMillis(), DateFormat.is24HourFormat(this@HomeActivity),
                            theme.typography.readoutCaps
                        )
                        homeContext.contentDescription = getString(R.string.home_context_description, homeContext.text)
                    }
                }

                launch {
                    var previous: ContextProfile? = null
                    viewModel.activeContextProfile.collect { contextProfile ->
                        if (previous != null && previous != contextProfile) {
                            playReturnSettle()
                            // Stale transient UI must not leak across contexts:
                            // the drawer, folders, edit mode and any restriction
                            // screen belong to the context that opened them.
                            if (::drawer.isInitialized && (drawer.isOpen || drawer.isAnimating || drawer.progress > 0f)) drawer.closeInstantly()
                            if (::folders.isInitialized && folders.isOpen) folders.closeImmediately()
                            if (::edit.isInitialized && edit.isActive) edit.exitImmediately()
                            hideFocusRestriction()
                            viewModel.setQuery("")
                            viewModel.setFilter(DrawerFilter.All)
                        }
                        previous = contextProfile
                    }
                }

                launch {
                    viewModel.layout.collect { layout -> bindLayout(layout) }
                }
                launch {
                    viewModel.activePageIndex.collect { bindLayout(viewModel.layout.value) }
                }

                launch {
                    viewModel.historyVersion.collect {
                        // Smart folders show live members.
                        forEachHomeAdapter { adapter ->
                            adapter.items.forEachIndexed { i, item ->
                                if (item is HomeItem.SmartFolder) adapter.notifyItemChanged(i)
                            }
                        }
                    }
                }

                launch { core.intelligence.state.collect { state -> profile = state.profile } }

                launch {
                    core.themes.theme.collect { t ->
                        val animate = appliedTheme != null &&
                            (appliedTheme?.id != t.id || appliedTheme?.colors != t.colors) &&
                            motion.enabled && !motion.reduced
                        theme = t
                        applyTheme(t, animate)
                        com.lumaos.pro.launcher.widgets.battery.BatteryWidgetProvider.refresh(applicationContext)
                    }
                }

                launch {
                    core.themes.activeWallpaper.collect {
                        if (appliedTheme != null) {
                            renderWallpaper(theme)
                        }
                    }
                }

                launch {
                    core.themeManager.palette.collect {
                        if (appliedTheme != null && !themeAnimating) {
                            applyTheme(theme, animate = false)
                        }
                    }
                }

                launch {
                    core.effects.decision.collect { d ->
                        val changed = d != effects
                        effects = d
                        if (changed) {
                            applyTheme(theme, animate = false)
                            applyDepth()
                        }
                    }
                }

                launch {
                    core.effects.motion.collect { policy ->
                        motion = policy
                        if (policy.reduced) {
                            themeAnimator?.cancel()
                            themeAnimator = null
                            themeAnimating = false
                            settleProgress = 1f
                            finishTheme(theme)
                            applyDepth()
                        }
                    }
                }

                launch {
                    val flows: List<Flow<Any?>> = listOf(
                        viewModel.prefs.iconSizeDp, viewModel.prefs.showLabels, viewModel.prefs.textScale,
                        viewModel.prefs.gridColumns, viewModel.prefs.gridRows, viewModel.prefs.drawerColumns,
                        viewModel.prefs.drawerPresentation, viewModel.prefs.homePreset,
                        viewModel.prefs.dockStyleOverride, viewModel.prefs.iconPack,
                        viewModel.prefs.livingIconsEnabled, viewModel.prefs.livingIconOverrides,
                        viewModel.prefs.themeSettings
                    )
                    combine(flows) { v ->
                        @Suppress("UNCHECKED_CAST")
                        Appearance(
                            iconSizeDp = v[0] as Int, showLabels = v[1] as Boolean, textScale = v[2] as Float,
                            gridColumns = v[3] as Int, gridRows = v[4] as Int, drawerColumns = v[5] as Int,
                            drawerPresentation = v[6] as DrawerPresentation,
                            preset = v[7] as HomePreset, dockStyle = v[8] as DockStyle?, iconPack = v[9] as String?,
                            livingIcons = v[10] as Boolean,
                            livingOverrides = v[11] as Map<ComponentKey, LivingIconOverride>,
                            explicitTint = (v[12] as com.lumaos.pro.launcher.ui.theme.ThemeSettings).iconStyle == IconStyle.TINTED
                        )
                    }.distinctUntilChanged().collect { a ->
                        appearance = a
                        applyAppearance()
                    }
                }

                for (kind in GestureKind.entries) {
                    launch { viewModel.prefs.gesture(kind).collect { action -> gestureActions = gestureActions + (kind to action) } }
                }

                // A host id absent from a saved layout may be an in-flight bind,
                // an undo, or a layout write not yet committed. Do not sweep it
                // speculatively; only explicit cancel/removal releases an id.
            }
        }
    }

    /**
     * Page dots.
     *
     * The row is shown for the same condition at rest and while editing - more
     * than one page - so entering a session never adds or removes height in the
     * desktop column. Page management (add / remove) lives in the Layout menu
     * instead of two extra buttons in this row.
     */
    private fun updatePageIndicator(pageCount: Int, pageIndex: Int) {
        if (!::pageIndicator.isInitialized) return
        pageIndicator.removeAllViews()
        pageIndicator.visibility = if (pageCount > 1) View.VISIBLE else View.GONE
        if (pageIndicator.visibility != View.VISIBLE) return
        for (index in 0 until pageCount) {
            val selected = index == pageIndex
            val dot = View(this).apply {
                contentDescription = getString(R.string.home_page_indicator_desc, index + 1, pageCount)
                isFocusable = true
                isClickable = true
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(if (selected) theme.colors.accent else theme.colors.onSurface and 0x55FFFFFF)
                }
                setOnClickListener { navigateToPage(index) }
            }
            pageIndicator.addView(dot, LinearLayout.LayoutParams(
                if (selected) dp(20) else dp(8), dp(8)
            ).apply { marginStart = dp(5); marginEnd = dp(5) })
            dot.minimumWidth = dp(48)
            dot.minimumHeight = dp(34)
            dot.setPadding(dp(14), dp(13), dp(14), dp(13))
        }
    }

    private fun currentPagerPage(): Int {
        val manager = homePager.layoutManager as? LinearLayoutManager ?: return viewModel.activePageIndex.value
        val snapped = homePagerSnap.findSnapView(manager)
        return if (snapped != null) manager.getPosition(snapped)
        else manager.findFirstVisibleItemPosition().coerceAtLeast(0)
    }

    private fun navigateToPage(index: Int) {
        val count = homePagesAdapter.itemCount
        if (count <= 0) return
        val target = index.coerceIn(0, count - 1)
        if (target == currentPagerPage()) return
        homePager.smoothScrollToPosition(target)
    }

    private fun bindLayout(layout: com.lumaos.pro.launcher.launcher.model.HomeLayout) {
        val pageIndex = viewModel.activePageIndex.value.coerceIn(0, (layout.pageCount - 1).coerceAtLeast(0))
        // Zen shows widgets only; everything else lives in the drawer.
        val pages = if (appearance.preset.showGrid) layout.pages
        else layout.pages.map { page -> page.filterIsInstance<HomeItem.Widget>() }
        homePagesAdapter.submitPages(pages)
        if (pageIndex != currentPagerPage()) homePager.post { homePager.scrollToPosition(pageIndex) }
        homePagesAdapter.gridAt(pageIndex)?.let { grid ->
            homePagesAdapter.adapterAt(pageIndex)?.let { adapter -> onHomeGridBound(pageIndex, grid, adapter) }
        }
        val shown = pages.getOrElse(pageIndex) { emptyList() }
        homeEmpty.visibility = if (shown.isEmpty() && appearance.preset.showGrid) View.VISIBLE else View.GONE
        updatePageIndicator(layout.pageCount, pageIndex)
        val dockItems = layout.dock
        val span = dockItems.size.coerceIn(1, gridColumns.coerceAtLeast(dockItems.size.coerceAtLeast(1)))
        (dockRow.layoutManager as GridLayoutManager).spanCount = span
        dockSurface.visibility = if (dockItems.isEmpty()) View.GONE else View.VISIBLE
        dockAdapter.submit(dockItems)
    }

    // ------------------------------------------------------------- theming

    /**
     * Applies the theme to every home surface. Theme changes animate: all
     * colour roles interpolate together on a gentle spring while the backdrop
     * cross-fades, then type and icons switch once at the end.
     */
    private fun applyTheme(target: ResolvedTheme, animate: Boolean) {
        val from = appliedTheme
        // Cross-fade on the incoming identity's clock, but never animate the
        // backdrop when system or launcher reduced-motion is active.
        val shouldAnimate = animate && motion.enabled && !motion.reduced
        backdrop.setTheme(target, if (shouldAnimate) target.motionProfile.themeChangeMs.toLong() else 0L)
        backdrop.setEffects(effects.ambientMotion, effects.ambientFps, effects.atmosphereDetail)
        updateWallpaperFlag(target)
        if (shouldAnimate && from != null) {
            themeAnimator?.cancel()
            themeAnimating = true
            val animator = SpringAnimator(0f) { t ->
                // Re-binding every cell on every animation frame would cost more
                // than the cross-fade is worth; cells wait for the final frame.
                applyColors(target.copy(colors = ThemeColors.lerp(from.colors, target.colors, t.coerceIn(0f, 1f))))
            }
            themeAnimator = animator
            animator.animateTo(1f, MotionTokens.LUMA, motion) {
                themeAnimating = false
                finishTheme(target)
            }
        } else {
            themeAnimating = false
            finishTheme(target)
        }
    }

    private fun bindThemedControls(themeId: ThemeId) {
        fun bind(viewId: Int, drawableId: Int) {
            findViewById<android.widget.ImageView>(viewId)?.let { ThemedUiIcons.bind(it, drawableId, themeId) }
        }
        bind(R.id.search_pill_icon, R.drawable.ic_rx_search)
        bind(R.id.search_pill_voice, R.drawable.ic_rx_voice)
        bind(R.id.edit_remove_target, R.drawable.ic_rx_remove)
        bind(R.id.drawer_options, R.drawable.ic_rx_more)
        bind(R.id.drawer_close, R.drawable.ic_rx_close)
        bind(R.id.search_clear, R.drawable.ic_rx_close)
    }

    private fun finishTheme(target: ResolvedTheme) {
        appliedTheme = target
        // These controls are inflated from XML, rather than from the glyph catalog.
        bindThemedControls(target.id)
        ThemedUiIcons.refresh(window.decorView, target.id)
        applyColors(target)
        applyTypography(target)
        updateIconSpec()
        if (::edit.isInitialized) edit.applyTheme()
        if (::folders.isInitialized) folders.applyTheme()
        shade?.applyTheme()
        refreshAll()
    }

    /**
     * Applies every colour role to the home composition.
     *
     * All values come from the resolved theme's semantic palette: text, glyphs,
     * surfaces, borders, status colours, disabled states and overlays. Nothing
     * here is a hard-coded colour, so a theme switch (or a custom accent) updates
     * the whole screen coherently and legibly.
     */
    private fun applyColors(t: ResolvedTheme) {
        val c = t.colors
        val s = t.semantics
        val d = resources.displayMetrics.density
        val comps = LumaComponents.of(t)
        val shapes = comps.shapes
        val artwork = t.backdrop.usesArtwork
        val darkText = !ColorMath.isDark(ColorMath.opaque(c.homeForeground))
        glassPalette = GlassViews.palette(t, effects)
        val glass = glassPalette

        renderWallpaper(t)

        // One wallpaper veil; the theme engine chooses its tint from the
        // measured wallpaper/text relationship, not from a decorative gradient.
        findViewById<View>(R.id.glass_scrim).background = GlassViews.scrim(t)

        // System bars follow what is immediately behind them.
        val behindBars = when {
            drawerProgress > 0.5f -> c.surface0
            artwork -> if (darkText) ColorMath.WHITE else ColorMath.BLACK
            else -> c.background
        }
        val lightBars = !ColorMath.isDark(ColorMath.opaque(behindBars))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }

        // One refined clock/date focal point. Shadows are deliberately small:
        // the legibility comes from the wallpaper veil, not letter halos.
        homeClock.setTextColor(c.homeForeground)
        homeClock.setShadowLayer(if (artwork) 4f else 0f, 0f, 1f, c.homeShadow)
        // Date line: 14sp at 80% white — readable on any wallpaper, still quiet.
        homeDate.setTextColor(
            if (artwork) ColorMath.withAlpha(c.homeForeground, EditModeDesign.dateAlpha) else c.homeMuted
        )
        homeDate.setShadowLayer(if (artwork) 3f else 0f, 0f, 1f, c.homeShadow)

        // The empty-state hint is the one floating pill on the desktop: fully
        // rounded, 14sp at 85%, lifted on its own soft shadow.
        val emptySpec = glass[GlassRole.OVERLAY]
        GlassViews.apply(
            homeEmpty, emptySpec, d, ripple = true,
            radiusOverrideDp = EditModeDesign.pillRadiusDp
        )
        homeEmpty.elevation = dp(EditModeDesign.hintElevationDp.toInt()).toFloat()
        homeEmpty.setTextColor(ColorMath.withAlpha(emptySpec.rest.content, EditModeDesign.hintTextAlpha))
        homeEmpty.compoundDrawableTintList = ColorStateList.valueOf(emptySpec.rest.content)

        // Compatibility controls remain bound to their actions but are no longer
        // part of the visual hierarchy. Search and settings have clear primary
        // entry points below and on the clock/date long-press.
        val actionTint = ColorStateList.valueOf(c.homeForeground)
        listOf(R.id.home_search, R.id.home_settings).forEach { id ->
            findViewById<ImageButton>(id).imageTintList = actionTint
        }
        homeContext.background = null
        homeContext.setTextColor(c.homeMuted)
        homeContext.compoundDrawableTintList = null

        // Compatibility chronometer: hidden, but its colours stay coherent for
        // any external code that still queries the view.
        dial.ringColor = ColorMath.withAlpha(c.homeForeground, 0.38f)
        dial.progressColor = if (artwork) c.homeForeground else c.accent
        dial.batteryColor = if (artwork) c.homeMuted else c.secondary
        dial.markerColor = c.homeForeground

        // The single primary search entry: one translucent surface, one fine
        // edge, one focus ring, one bounded ripple.
        val searchSpec = glass[GlassRole.SEARCH]
        GlassViews.apply(searchPill, searchSpec, d, ripple = true)
        val searchColors = searchSpec.rest
        findViewById<ImageView>(R.id.search_pill_icon).imageTintList = ColorStateList.valueOf(searchColors.muted)
        findViewById<TextView>(R.id.search_pill_text).setTextColor(searchColors.muted)
        findViewById<ImageButton>(R.id.search_pill_voice).imageTintList = ColorStateList.valueOf(searchColors.content)
        findViewById<ImageButton>(R.id.search_pill_settings).imageTintList = ColorStateList.valueOf(searchColors.content)

        applyDockStyle(t)
        drawer.applyTheme(t, glass)
        val sheetColors = glass[GlassRole.SHEET].rest
        val drawerContent = sheetColors.content
        val drawerMuted = sheetColors.muted
        findViewById<ImageButton>(R.id.drawer_options).imageTintList = ColorStateList.valueOf(drawerContent)
        findViewById<ImageButton>(R.id.drawer_close).imageTintList = ColorStateList.valueOf(drawerContent)

        val cellCorner = t.iconTileRadiusDp * d
        // Press feedback follows the active theme's motion character (0.96 Signature, 0.94 Atmosphere, 0.98 Monolith).
        val pressScale = if (motion.enabled && !motion.reduced) t.motionProfile.pressScale else 1f
        val pressMs = t.motionProfile.pressMs
        homeCellConfig = homeCellConfig.copy(
            labelColor = c.homeForeground, labelShadow = t.usesBlur, labelShadowColor = c.homeShadow,
            rippleColor = c.ripple, cornerPx = cellCorner,
            placeholderFill = ColorMath.withAlpha(c.homeForeground, 0.10f),
            placeholderText = ColorMath.withAlpha(c.homeForeground, 0.85f),
            pressScale = pressScale, pressMs = pressMs,
            labelAlpha = LumaTokens.typeAppLabelAlpha,
            iconShape = t.iconShape
        )
        dockCellConfig = dockCellConfig.copy(
            showLabels = false,
            labelColor = if (appearance.effectiveDock == DockStyle.MINIMAL) c.homeForeground else glass[GlassRole.DOCK].rest.content,
            labelShadow = false, labelShadowColor = c.homeShadow,
            rippleColor = c.ripple, cornerPx = cellCorner,
            placeholderFill = if (appearance.effectiveDock == DockStyle.MINIMAL) ColorMath.withAlpha(c.homeForeground, 0.10f) else s.disabledSurface,
            placeholderText = if (appearance.effectiveDock == DockStyle.MINIMAL) c.homeForeground else glass[GlassRole.DOCK].rest.content,
            pressScale = pressScale, pressMs = pressMs, iconShape = t.iconShape
        )
        drawerCellConfig = drawerCellConfig.copy(
            labelColor = drawerContent, labelShadow = false, rippleColor = c.ripple, cornerPx = cellCorner,
            placeholderFill = s.disabledSurface, placeholderText = drawerMuted,
            pressScale = pressScale, pressMs = pressMs,
            labelAlpha = LumaTokens.typeAppLabelAlpha,
            iconShape = t.iconShape
        )
        val folderColors = glass[GlassRole.FOLDER].rest
        folderCellConfig = drawerCellConfig.copy(
            labelColor = folderColors.content,
            placeholderFill = s.disabledSurface,
            placeholderText = folderColors.muted,
            labelAlpha = LumaTokens.typeAppLabelAlpha
        )
        // Keep readout geometry stable during the colour cross-fade; replace its
        // material once with typography and icons at the committed theme frame.
        if (!themeAnimating) styleHomeContext(t)
        undoBar?.let { styleUndoBar(it, t) }
        if (::homeAdapter.isInitialized && !themeAnimating) {
            forEachHomeAdapter { adapter ->
                adapter.notifyItemRangeChanged(0, adapter.itemCount)
                adapter.refreshWidgetFrames()
            }
            dockAdapter.notifyItemRangeChanged(0, dockAdapter.itemCount)
            drawerAdapter.notifyItemRangeChanged(0, drawerAdapter.itemCount)
        }
    }

    /**
     * Styles the ambient context/telemetry readout below the date according to
     * Design System v3.2:
     * - Signature: clean unframed tracked readout
     * - Atmosphere: soft translucent glass pill chip
     * - Monolith: 1dp horizontal architectural rule with signal-amber leading tick
     */
    private fun styleHomeContext(t: ResolvedTheme) {
        val c = t.colors
        val d = resources.displayMetrics.density
        when (t.id) {
            ThemeId.ATMOSPHERE -> {
                val chipSpec = glassPalette[GlassRole.SETTINGS_CONTROL].copy(radiusDp = LumaTokens.radiusFull)
                homeContext.background = GlassViews.drawable(chipSpec, d, ripple = false)
                homeContext.setPadding(dp(12), dp(5), dp(12), dp(5))
                homeContext.setTextColor(chipSpec.rest.content)
            }
            ThemeId.LUMA_GLASS -> {
                // A compact instrument readout, rather than Atmosphere's softer
                // floating capsule. Its small corners echo the search and tiles.
                val chipSpec = glassPalette[GlassRole.SETTINGS_CONTROL]
                homeContext.background = GlassViews.drawable(chipSpec, d, ripple = false)
                homeContext.setPadding(dp(10), dp(5), dp(10), dp(5))
                homeContext.setTextColor(chipSpec.rest.content)
            }
            ThemeId.LUMA_MONO -> {
                homeContext.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(ColorMath.opaque(c.surface1))
                    setStroke(dp(1).coerceAtLeast(1), ColorMath.opaque(c.outline))
                    cornerRadius = t.radius(RadiusRole.EXTRA_SMALL) * d
                }
                homeContext.setPadding(dp(10), dp(5), dp(10), dp(5))
                homeContext.setTextColor(c.homeForeground)
            }
            ThemeId.MONOLITH -> {
                val ruleHeight = dp(1).coerceAtLeast(1)
                val tickWidth = dp(20)
                val ruleColor = ColorMath.opaque(c.outline)
                val accentColor = ColorMath.opaque(c.accent)
                homeContext.background = object : android.graphics.drawable.Drawable() {
                    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    override fun draw(canvas: android.graphics.Canvas) {
                        val b = bounds
                        if (b.isEmpty) return
                        paint.color = ruleColor
                        canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), (b.top + ruleHeight).toFloat(), paint)
                        paint.color = accentColor
                        canvas.drawRect(b.left.toFloat(), b.top.toFloat(), (b.left + tickWidth).coerceAtMost(b.right).toFloat(), (b.top + ruleHeight).toFloat(), paint)
                    }
                    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
                    @Deprecated("Deprecated in Java")
                    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
                }
                homeContext.setPadding(0, dp(8), 0, 0)
                homeContext.setTextColor(c.homeMuted)
            }
            else -> {
                homeContext.background = null
                homeContext.setPadding(0, dp(2), 0, 0)
                homeContext.setTextColor(c.homeMuted)
            }
        }
    }

    /**
     * Shows the selected Wallpaper Studio artwork (or bundled theme wallpaper)
     * when `Backdrop.LUMA` is active, or hides the layer and lets the system
     * wallpaper / atmosphere show through.
     *
     * If an artwork asset cannot be decoded, the home screen restores the theme's
     * own backdrop instead of leaving an empty black surface.
     */
    private fun renderWallpaper(t: ResolvedTheme) {
        val selectedEntry = core.themes.activeWallpaper.value
        val themeArt = t.lumaArt
        val crossfadeMs = if (motion.enabled && !motion.reduced) t.motionProfile.themeChangeMs.toLong() else 0L
        when {
            t.backdrop == Backdrop.LUMA && selectedEntry != null -> {
                wallpaperArt.visibility = View.VISIBLE
                backdrop.setFallbackSolid(false)
                wallpaperArt.showEntry(
                    entry = selectedEntry,
                    fallback = t.backdropFallbackColor,
                    crossfadeMs = crossfadeMs
                )
            }
            t.backdrop == Backdrop.LUMA && themeArt != null -> {
                wallpaperArt.visibility = View.VISIBLE
                backdrop.setFallbackSolid(false)
                wallpaperArt.show(
                    artwork = themeArt,
                    fallback = t.backdropFallbackColor,
                    crossfadeMs = crossfadeMs
                )
            }
            else -> {
                wallpaperArt.clear()
                wallpaperArt.visibility = View.GONE
                // THEME paints its own solid; WALLPAPER must stay transparent so the
                // system wallpaper is visible behind the scrims.
                backdrop.setFallbackSolid(false)
            }
        }
    }

    private fun applyTypography(t: ResolvedTheme) {
        val style = t.typography
        val isMonolith = t.id == ThemeId.MONOLITH || style == TypeStyle.MONOGRAPH
        homeClock.typeface = Typefaces.clock(t)
        homeClock.letterSpacing = style.clockTracking
        homeDate.typeface = if (isMonolith) Typefaces.readout(style) else Typefaces.body(style)
        homeDate.letterSpacing = style.readoutTracking
        homeDate.isAllCaps = style.readoutCaps
        homeDate.textSize = when (t.id) {
            ThemeId.MONOLITH -> 10.5f
            ThemeId.SIGNATURE -> 11.5f
            ThemeId.ATMOSPHERE -> 13.5f
            else -> EditModeDesign.dateSp
        }
        val datePattern = when {
            isMonolith -> "EEE · dd MMM · yyyy"
            style.readoutCaps -> "EEE · MMM d"
            else -> "EEEE, MMMM d"
        }
        homeDate.format12Hour = datePattern
        homeDate.format24Hour = datePattern
        homeContext.typeface = Typefaces.readout(style)
        homeContext.letterSpacing = if (isMonolith) 0.16f else style.readoutTracking * 0.5f
        homeContext.isAllCaps = style.readoutCaps
        homeContext.textSize = when (t.id) {
            ThemeId.MONOLITH -> 10.5f
            ThemeId.ATMOSPHERE -> 11.5f
            else -> LumaTokens.typeMicroSp
        }
        homeEmpty.typeface = Typefaces.body(style)
        homeEmpty.textSize = EditModeDesign.hintTextSp
        findViewById<TextView>(R.id.search_pill_text).apply {
            typeface = if (isMonolith) Typefaces.readout(style) else Typefaces.body(style)
            isAllCaps = isMonolith
            letterSpacing = if (isMonolith) 0.10f else 0f
            textSize = if (isMonolith) 12f else LumaTokens.typeBodySp
        }
        drawer.setSearchTypeface(Typefaces.body(style))
        // App labels follow the theme's authored voice, size (10.5 / 11 / 9 sp), and tracking.
        val label = Typefaces.label(style)
        val labelSize = t.appLabelSp
        val tracking = style.labelTracking
        homeCellConfig = homeCellConfig.copy(
            typeface = label,
            labelTracking = tracking,
            labelSizeSp = labelSize,
            labelAlpha = LumaTokens.typeAppLabelAlpha,
            labelAllCaps = isMonolith
        )
        dockCellConfig = dockCellConfig.copy(
            showLabels = false,
            typeface = label,
            labelTracking = tracking,
            labelSizeSp = labelSize,
            labelAllCaps = isMonolith
        )
        drawerCellConfig = drawerCellConfig.copy(
            typeface = label,
            labelTracking = tracking,
            labelSizeSp = labelSize,
            labelAlpha = LumaTokens.typeAppLabelAlpha,
            labelAllCaps = isMonolith
        )
        val folderColors = glassPalette[GlassRole.FOLDER].rest
        folderCellConfig = drawerCellConfig.copy(
            labelColor = folderColors.content,
            placeholderFill = folderCellConfig.placeholderFill,
            placeholderText = folderColors.muted,
            labelAlpha = LumaTokens.typeAppLabelAlpha
        )
        styleHomeContext(t)
        applyPreset(appearance.preset)
    }

    private fun applyDockStyle(t: ResolvedTheme) {
        val c = t.colors
        val s = t.semantics
        val d = resources.displayMetrics.density
        val spec = glassPalette[GlassRole.DOCK]
        val lp = dockSurface.layoutParams as ViewGroup.MarginLayoutParams
        val marginPx = currentScreenMarginPx()
        lp.height = dp(LumaTokens.dockHeight.roundToInt())
        when (appearance.effectiveDock) {
            DockStyle.MINIMAL -> {
                lp.marginStart = marginPx
                lp.marginEnd = marginPx
                dockSurface.background = null
                dockSurface.elevation = 0f
                dockSurface.clipToOutline = false
                dockSurface.outlineProvider = null
            }
            DockStyle.BEZEL -> {
                // Edge-anchored architectural bar (Monolith / Grid): 0 horizontal margin,
                // 1dp top border in stroke-1, solid surface-1 plate, zero float.
                lp.marginStart = 0
                lp.marginEnd = 0
                val topBorderPx = dp(1).coerceAtLeast(1)
                val fillColor = if (!t.usesBlur) ColorMath.opaque(c.surface1) else s.dockSurface
                val borderColor = if (!t.usesBlur) ColorMath.opaque(c.outline) else s.dockBorder
                dockSurface.background = object : android.graphics.drawable.Drawable() {
                    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    override fun draw(canvas: android.graphics.Canvas) {
                        val b = bounds
                        if (b.isEmpty) return
                        paint.color = fillColor
                        canvas.drawRect(b, paint)
                        paint.color = borderColor
                        canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), (b.top + topBorderPx).toFloat(), paint)
                    }
                    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
                    @Deprecated("Deprecated in Java")
                    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
                }
                dockSurface.elevation = 0f
                dockSurface.clipToOutline = false
                dockSurface.outlineProvider = null
            }
            DockStyle.FLOAT -> {
                lp.marginStart = marginPx
                lp.marginEnd = marginPx
                GlassViews.apply(
                    view = dockSurface,
                    spec = spec,
                    density = d,
                    ripple = false,
                    depth = LumaTokens.depthHome
                )
            }
        }
        dockSurface.layoutParams = lp
        dockSurface.contentDescription = null
        dockCellConfig = dockCellConfig.copy(
            showLabels = false,
            labelColor = if (appearance.effectiveDock == DockStyle.MINIMAL) c.homeForeground else spec.rest.content,
            labelShadow = false,
            placeholderFill = if (appearance.effectiveDock == DockStyle.MINIMAL) ColorMath.withAlpha(c.homeForeground, 0.10f) else s.disabledSurface,
            placeholderText = if (appearance.effectiveDock == DockStyle.MINIMAL) c.homeForeground else spec.rest.content
        )
    }

    /** Hides the system wallpaper when LumaOS Pro paints its own backdrop (saves GPU and power). */
    private fun updateWallpaperFlag(t: ResolvedTheme) {
        if (t.backdrop == Backdrop.WALLPAPER) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
    }

    /**
     * The shared widget container: one glass role, one border radius, so
     * third-party widgets read as part of the home composition. Provider content
     * is clipped to the frame but never recoloured.
     */
    private fun widgetFrameDrawable() = GlassViews.drawable(
        glassPalette[GlassRole.WIDGET],
        resources.displayMetrics.density,
        ripple = false
    )

    private fun folderStyle(): FolderStyle {
        val folder = glassPalette[GlassRole.FOLDER].rest
        return FolderStyle(
            plate = folder.fillTop,
            rim = folder.edgeTop,
            outline = IconShapes.outline(theme.iconShape),
            smartMarker = folder.focusRing
        )
    }

    private fun drawerRowStyle(): DrawerRowStyle {
        val colors = glassPalette[GlassRole.SHEET].rest
        val style = theme.typography
        return DrawerRowStyle(
            headerColor = ColorMath.withAlpha(colors.content, LumaTokens.typeSectionHeaderAlpha),
            headerTypeface = Typefaces.readout(style),
            headerCaps = style.readoutCaps,
            headerTracking = style.readoutTracking,
            titleColor = colors.content,
            titleTypeface = Typefaces.body(style),
            subtitleColor = colors.muted,
            subtitleTypeface = Typefaces.body(style),
            iconTint = colors.content,
            rippleColor = colors.ripple,
            cornerPx = theme.radius(RadiusRole.SMALL) * resources.displayMetrics.density
        )
    }

    // ---------------------------------------------------------- appearance

    private fun applyAppearance() {
        val a = appearance
        val widthDp = resources.configuration.screenWidthDp
        val cols = GridRules.effectiveColumns(a.gridColumns, if (desktop.sideBySide) (widthDp * 0.6f).toInt() else widthDp)
        if (cols != gridColumns) {
            gridColumns = cols
            if (::homePagesAdapter.isInitialized) homePagesAdapter.visibleGrids().forEach { grid ->
                (grid.layoutManager as? GridLayoutManager)?.spanCount = cols
            }
        }
        drawerColumns = GridRules.effectiveColumns(a.drawerColumns, widthDp)
        (drawerGrid.layoutManager as GridLayoutManager).spanCount = drawerColumns
        homeCellConfig = homeCellConfig.copy(showLabels = a.showLabels, textScale = a.textScale)
        // Floating dock never shows text labels (Apple-precision Phase 2 B2).
        dockCellConfig = dockCellConfig.copy(showLabels = false, textScale = a.textScale, cellHeightPx = null)
        drawerCellConfig = drawerCellConfig.copy(showLabels = true, textScale = a.textScale)
        folderCellConfig = drawerCellConfig.copy(
            labelColor = glassPalette[GlassRole.FOLDER].rest.content,
            placeholderFill = folderCellConfig.placeholderFill,
            placeholderText = glassPalette[GlassRole.FOLDER].rest.muted
        )
        applyPreset(a.preset)
        applyDockStyle(theme)
        updateIconSpec()
        refreshResponsiveIcons()
        updateHomeCellSizing()
        bindLayout(viewModel.layout.value)
        refreshAll()
    }

    /** Spatial arrangement for the chosen composition preset & active v3.2 theme. */
    private fun applyPreset(preset: HomePreset) {
        // Every HomePreset carries a clock; ClockStyle has no clock-less member.
        // Kept as a named value so the intent stays readable if one is added.
        val showClock = true
        homeHeader.visibility = if (showClock) View.VISIBLE else View.GONE
        homeClock.visibility = if (showClock) View.VISIBLE else View.GONE
        homeDate.visibility = if (showClock && preset.showDate) View.VISIBLE else View.GONE

        val showDial = showClock && preset.clock == ClockStyle.DIAL && theme.id != ThemeId.MONOLITH
        dial.visibility = if (showDial) View.VISIBLE else View.GONE
        headerActions.visibility = View.GONE
        homeContext.visibility = if (showClock && preset.showContextLine) View.VISIBLE else View.GONE

        // The spatial preset takes precedence over identity: Compact must fit
        // narrow screens even when the identity has an oversized display clock.
        val clockSp = if (preset.clock == ClockStyle.COMPACT) theme.clockSp * 0.82f else theme.clockSp

        // Signature centers the editorial clock; Atmosphere, Monolith, Horizon, and Grid align left.
        val centered = when (theme.id) {
            ThemeId.SIGNATURE -> preset.clock == ClockStyle.HERO
            ThemeId.ATMOSPHERE, ThemeId.MONOLITH -> false
            else -> preset.clock == ClockStyle.HERO
        }
        val horizGravity = if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START
        val textGravity = if (centered) Gravity.CENTER else (Gravity.START or Gravity.CENTER_VERTICAL)

        homeHeader.gravity = horizGravity
        clusterRow.gravity = if (centered) Gravity.CENTER else (Gravity.START or Gravity.CENTER_VERTICAL)
        clockColumn.gravity = horizGravity
        homeClock.gravity = textGravity
        homeDate.gravity = textGravity
        homeContext.gravity = textGravity

        val topPad = when (theme.id) {
            ThemeId.SIGNATURE -> dp(18)
            ThemeId.ATMOSPHERE -> dp(6)
            ThemeId.MONOLITH -> dp(2)
            else -> dp(12)
        }
        homeHeader.setPadding(homeHeader.paddingLeft, topPad, homeHeader.paddingRight, homeHeader.paddingBottom)

        homeClock.setAutoSizeTextTypeUniformWithConfiguration(
            (clockSp * 0.55f).roundToInt(), clockSp.roundToInt(), 1, TypedValue.COMPLEX_UNIT_SP
        )
        findViewById<ImageButton>(R.id.search_pill_settings).visibility = View.GONE
        val gridVisibility = if (preset.showGrid) View.VISIBLE else View.GONE
        homePager.visibility = gridVisibility
        findViewById<View>(R.id.home_grid_frame).visibility = gridVisibility
        homeContext.requestLayout()
    }

    private fun updateIconSpec() {
        if (!::iconLoader.isInitialized) return
        val sizePx = dp(appearance.iconSizeDp)
        core.livingIcons.updateConfiguration(appearance.livingIcons, appearance.livingOverrides)
        val changed = iconLoader.updateSpec(
            IconRenderSpec.from(
                theme = theme,
                sizePx = sizePx,
                depth = effects.iconDepth,
                iconPack = appearance.iconPack,
                livingIcons = appearance.livingIcons,
                livingOverridesHash = appearance.livingOverrides.hashCode(),
                explicitTint = appearance.explicitTint
            )
        )
        if (changed) refreshAll()
    }

    /**
     * Keeps the requested icon size when it fits, and scales down at narrow
     * widths so high column counts do not clip icons inside their cells.
     */
    private fun iconSizeForGrid(preferredPx: Int, grid: RecyclerView, columns: Int, insetsPx: Int): Int =
        responsiveIconSizePx(preferredPx, grid.width, insetsPx, columns, dp(8), dp(24))

    private fun forEachHomeAdapter(action: (HomeGridAdapter) -> Unit) {
        if (::homePagesAdapter.isInitialized) homePagesAdapter.forEachAdapter(action)
        else if (::homeAdapter.isInitialized) action(homeAdapter)
    }

    private fun refreshResponsiveIcons() {
        if (!::homeAdapter.isInitialized) return
        val requested = dp(appearance.iconSizeDp)
        val horizontalHomeSize = iconSizeForGrid(requested, homeGrid, gridColumns, homeGrid.paddingLeft + homeGrid.paddingRight)
        val rows = appearance.gridRows.coerceAtLeast(1)
        val rowBudget = if (homeGrid.height > 0) {
            (homeGrid.height - homeGrid.paddingTop - homeGrid.paddingBottom - dp(8) * rows) / rows
        } else Int.MAX_VALUE
        val labelHeight = if (homeCellConfig.showLabels) {
            (AppEntryAdapter.BASE_LABEL_SP * homeCellConfig.textScale * 2f * resources.displayMetrics.density).toInt()
        } else 0
        val homeSize = minOf(horizontalHomeSize, (rowBudget - dp(25) - labelHeight).coerceAtLeast(dp(24)))
        val dockSize = iconSizeForGrid(requested, dockRow, LumaTokens.dockIconCount, 0)
        if (homeCellConfig.iconSizePx != homeSize || dockCellConfig.iconSizePx != dockSize) {
            homeCellConfig = homeCellConfig.copy(iconSizePx = homeSize)
            dockCellConfig = dockCellConfig.copy(iconSizePx = dockSize, showLabels = false)
            forEachHomeAdapter { it.notifyItemRangeChanged(0, it.itemCount) }
            dockAdapter.notifyItemRangeChanged(0, dockAdapter.itemCount)
        }
        val drawerSize = iconSizeForGrid(requested, drawerGrid, drawerColumns, drawerGrid.paddingLeft + drawerGrid.paddingRight)
        val folderSize = requested.coerceAtMost(dp(LumaTokens.iconAppInt))
        if (drawerCellConfig.iconSizePx != drawerSize || folderCellConfig.iconSizePx != folderSize) {
            drawerCellConfig = drawerCellConfig.copy(iconSizePx = drawerSize)
            folderCellConfig = drawerCellConfig.copy(
                iconSizePx = folderSize,
                placeholderFill = folderCellConfig.placeholderFill,
                labelColor = glassPalette[GlassRole.FOLDER].rest.content,
                placeholderText = glassPalette[GlassRole.FOLDER].rest.muted
            )
            drawerAdapter.notifyItemRangeChanged(0, drawerAdapter.itemCount)
        }
    }

    /** Fits the configured home rows to each page's bounded viewport. */
    private fun updateHomeCellSizing() {
        if (homeGrid.height <= 0) return
        val labelHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, AppEntryAdapter.BASE_LABEL_SP * homeCellConfig.textScale * 2f, resources.displayMetrics
        ).toInt()
        val minimum = homeCellConfig.iconSizePx + dp(25) + if (homeCellConfig.showLabels) labelHeight else 0
        val rows = appearance.gridRows.coerceAtLeast(1)
        val availableRowsHeight = (homeGrid.height - homeGrid.paddingTop - homeGrid.paddingBottom - dp(8) * rows)
            .coerceAtLeast(0)
        val target = homeCellHeightPx(availableRowsHeight, rows, minimum, homeCellMaximumPx(minimum))
        if (cellHeightPx != target) {
            cellHeightPx = target
            homeCellConfig = homeCellConfig.copy(cellHeightPx = target)
            forEachHomeAdapter { it.notifyItemRangeChanged(0, it.itemCount) }
            if (::edit.isInitialized && edit.isActive) edit.updateGuideMetrics()
        }
    }

    private fun refreshAll() {
        if (!::homeAdapter.isInitialized) return
        forEachHomeAdapter { it.notifyItemRangeChanged(0, it.itemCount) }
        dockAdapter.notifyItemRangeChanged(0, dockAdapter.itemCount)
        drawerAdapter.notifyItemRangeChanged(0, drawerAdapter.itemCount)
        if (::folders.isInitialized && folders.isOpen) folders.refreshAll()
    }

    private fun onIconReady(key: ComponentKey) {
        forEachHomeAdapter { adapter ->
            adapter.positionsFor(key).forEach { adapter.notifyItemChanged(it) }
        }
        dockAdapter.positionsFor(key).forEach { dockAdapter.notifyItemChanged(it) }
        folders.refreshIcon(key)
        // The drawer shares the same themed loader and cache, so its rows
        // refresh from the same callback without a second pipeline.
        if (::drawerAdapter.isInitialized) {
            drawerAdapter.currentList.forEachIndexed { i, row ->
                if (row is DrawerRow.App && row.entry.key == key) drawerAdapter.notifyItemChanged(i)
            }
        }
    }

    /**
     * Anchors the startup measurement to the first frame that actually shows
     * apps, not just the first frame of an empty layout.
     */
    private fun measureStartupWhenDrawn() {
        if (startupMeasured) return
        startupMeasured = true
        homeGrid.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                homeGrid.viewTreeObserver.removeOnPreDrawListener(this)
                core.intelligence.onHomeFirstFrame()
                return true
            }
        })
    }

    // ------------------------------------------------------------- depth

    /**
     * Spatial depth: the desktop recedes (scale, fade and - on capable devices
     * with blur enabled - a real-time blur) behind the drawer, folders and edit
     * mode. All three progress values combine, so overlapping transitions
     * never fight.
     */
    private fun applyDepth() {
        val allow = effects.depthTransforms && !motion.reduced
        val inMotion = dragMode != DragMode.NONE ||
            drawer.isAnimating ||
            parallaxSpring.isRunning ||
            (::launchPortal.isInitialized && launchPortal.isRunning) ||
            (drawerProgress > 0.01f && drawerProgress < 0.99f) ||
            (folderProgress > 0.01f && folderProgress < 0.99f) ||
            (modalProgress > 0.01f && modalProgress < 0.99f)

        setHardwareTransitionLayers(inMotion && screenInteractive)

        val frame = LumaDepthStack.solve(
            LumaDepthStack.Inputs(
                drawerProgress = drawerProgress,
                folderProgress = folderProgress,
                editProgress = editProgress,
                modalProgress = modalProgress,
                launchProgress = launchProgress,
                settleProgress = settleProgress,
                parallaxX = parallaxX,
                density = resources.displayMetrics.density,
                allowDepthTransforms = allow,
                allowBlur = screenInteractive && effects.blur && theme.usesBlur,
                inMotion = inMotion
            )
        )

        wallpaperArt.scaleX = frame.wallpaperScale
        wallpaperArt.scaleY = frame.wallpaperScale
        wallpaperArt.translationX = frame.wallpaperTranslationX
        wallpaperArt.translationY = frame.wallpaperTranslationY
        backdrop.scaleX = frame.wallpaperScale
        backdrop.scaleY = frame.wallpaperScale
        backdrop.translationX = frame.wallpaperTranslationX
        backdrop.translationY = frame.wallpaperTranslationY

        desktop.pivotX = desktop.width / 2f
        desktop.pivotY = if (editProgress > 0f) desktop.height * 0.42f else desktop.height / 2f
        desktop.scaleX = frame.desktopScale
        desktop.scaleY = frame.desktopScale
        desktop.translationX = frame.desktopTranslationX
        desktop.translationY = frame.desktopTranslationY
        desktop.alpha = frame.desktopAlpha

        drawerContainer.pivotX = drawerContainer.width / 2f
        drawerContainer.pivotY = drawerContainer.height / 2f
        drawerContainer.scaleX = frame.drawerScale
        drawerContainer.scaleY = frame.drawerScale
        drawerContainer.alpha = frame.drawerAlpha

        if (Build.VERSION.SDK_INT >= 31) {
            val stepped = frame.desktopBlurRadiusPx
            if (stepped != lastBlurRadius) {
                lastBlurRadius = stepped
                desktop.setRenderEffect(if (stepped >= 1f) RenderEffect.createBlurEffect(stepped, stepped, Shader.TileMode.CLAMP) else null)
            }
        }
        desktop.visibility = if (drawerProgress >= 0.999f && !effects.translucency) View.INVISIBLE else View.VISIBLE
    }

    /** Coming back from an app: morphs app portal back into its icon and settles desktop forward. */
    private fun playReturnSettle() {
        if (::launchPortal.isInitialized && launchPortal.lastLaunchedKey != null) {
            val targetIcon = findIconViewForKey(launchPortal.lastLaunchedKey)
            // playReturn deliberately takes no radius/border/snappy: playLaunch
            // already stored them (portalSnappy drives the return spring), so the
            // way back matches the way out without restating them here.
            launchPortal.playReturn(
                root = homeRoot,
                resolvedTargetView = targetIcon,
                fillColor = theme.colors.surface1,
                motion = motion
            )
        }
        if (!effects.depthTransforms || !motion.enabled || motion.reduced) return
        val spring = if (!theme.usesBlur) MotionTokens.SNAPPY else MotionTokens.LUMA
        SpringAnimator(0.4f) { p ->
            settleProgress = p.coerceIn(0f, 1.1f)
            applyDepth()
        }.animateTo(1f, spring, motion)
    }

    private fun findIconViewForKey(key: ComponentKey?): View? {
        if (key == null) return null
        dockAdapter.positionsFor(key).firstOrNull()?.let { pos ->
            dockRow.findViewHolderForAdapterPosition(pos)?.itemView?.let { v ->
                return v.findViewById(R.id.app_icon) ?: v
            }
        }
        homeAdapter.positionsFor(key).firstOrNull()?.let { pos ->
            homeGrid.findViewHolderForAdapterPosition(pos)?.itemView?.let { v ->
                return v.findViewById(R.id.app_icon) ?: v
            }
        }
        return null
    }

    // ------------------------------------------------------ DrawerController.Host

    override fun theme(): ResolvedTheme = theme
    override fun motion(): MotionPolicy = motion

    override fun onDrawerProgress(progress: Float) {
        drawerProgress = progress
        applyDepth()
        val c = theme.colors
        val behind = when {
            progress > 0.5f -> c.surface0
            theme.backdrop.usesArtwork -> if (ColorMath.isDark(ColorMath.opaque(c.homeForeground))) ColorMath.WHITE else ColorMath.BLACK
            else -> c.background
        }
        val lightBars = !ColorMath.isDark(ColorMath.opaque(behind))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (isAppearanceLightStatusBars != lightBars) {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }

    override fun onDrawerOpened() {
        if (core.shortcuts.hasAccess()) viewModel.loadShortcuts()
        drawerSheet.announceForAccessibility(theme.displayName)
    }

    override fun onDrawerClosed() = Unit
    override fun retryApps() = viewModel.refreshApps()
    override fun onQueryChanged(query: String) = viewModel.setQuery(query)
    override fun onFilterSelected(filter: DrawerFilter) = viewModel.setFilter(filter)

    override fun launchFirst(rows: List<DrawerRow>): Boolean {
        val first = rows.firstOrNull { it is DrawerRow.App || it is DrawerRow.Shortcut } ?: return false
        onDrawerRowClick(first, null)
        return true
    }

    /** Menu entries are built from the current model, never a stale search. */
    internal fun drawerOptions(query: String, current: DrawerSort, output: com.lumaos.pro.launcher.launcher.model.DrawerModel.Output): List<MenuEntry> {
        val entries = mutableListOf(
            MenuEntry(DrawerSort.ALPHABETICAL.ordinal, getString(R.string.sort_alpha), if (current == DrawerSort.ALPHABETICAL) R.drawable.ic_rx_done else null),
            MenuEntry(DrawerSort.MOST_USED.ordinal, getString(R.string.sort_usage), if (current == DrawerSort.MOST_USED) R.drawable.ic_rx_done else null),
            MenuEntry(DrawerSort.NEWEST.ordinal, getString(R.string.sort_newest), if (current == DrawerSort.NEWEST) R.drawable.ic_rx_done else null),
            MenuEntry(100, getString(R.string.drawer_voice_option), R.drawable.ic_rx_voice, group = 1)
        )
        val actions = if (query.isNotEmpty() && output.query == query) {
            output.rows.filterIsInstance<DrawerRow.Action>()
        } else emptyList()
        actions.forEach { action ->
            val (id, label, icon) = when (action.action) {
                DrawerAction.WEB_SEARCH -> Triple(101, getString(R.string.search_web_for, query), R.drawable.ic_rx_web)
                DrawerAction.PLAY_STORE -> Triple(102, getString(R.string.search_store_for, query), R.drawable.ic_rx_store)
            }
            entries += MenuEntry(id, label, icon, group = 2)
        }
        return entries
    }

    private fun showDrawerOptions(anchor: View) {
        val query = searchField.text.toString().trim()
        val entries = drawerOptions(query, viewModel.drawerSort.value, viewModel.drawer.value)
        drawer.hideKeyboard()
        menu().show(anchor, getString(R.string.drawer_options_description), entries) { entry ->
            when (entry.id) {
                in 0 until DrawerSort.entries.size -> viewModel.setSort(DrawerSort.entries[entry.id])
                100 -> launchVoiceCommand()
                101 -> onDrawerRowClick(DrawerRow.Action(DrawerAction.WEB_SEARCH, query), anchor)
                102 -> onDrawerRowClick(DrawerRow.Action(DrawerAction.PLAY_STORE, query), anchor)
            }
        }
    }

    // ---------------------------------------------------------- LumaShade.Host

    override fun topInsetPx(): Int = safeInsets.top
    override fun bottomInsetPx(): Int = safeInsets.bottom
    override fun leftInsetPx(): Int = safeInsets.left
    override fun rightInsetPx(): Int = safeInsets.right

    /**
     * The width the panel's tile grid really has, in dp: the window minus the
     * panel's own screen margin and inner padding. The column count derives from
     * this, so a narrow phone and a wide screen each get a grid that fits instead
     * of clipped tiles.
     */
    override fun availableWidthDp(): Int {
        val d = resources.displayMetrics.density
        if (d <= 0f) return 1
        val chrome = 2 * dp(LumaTokens.screenMarginHorizontal.roundToInt()) +
            2 * dp(LumaTokens.spaceSM.roundToInt())
        val widthPx = if (homeRoot.width > 0) homeRoot.width else resources.displayMetrics.widthPixels
        val available = widthPx - safeInsets.left - safeInsets.right - chrome
        return (minOf(available, dp(520) - 2 * dp(LumaTokens.spaceSM.roundToInt())) / d).toInt().coerceAtLeast(1)
    }

    override fun onDepthProgress(progress: Float) {
        modalProgress = progress
        applyDepth()
    }

    override fun onOpenSettings() {
        shade?.dismiss()
        openSettings()
    }

    override fun onOpenStudio() {
        shade?.dismissImmediately()
        openStudio()
    }

    override fun onOpenVault() {
        shade?.dismissImmediately()
        runCatching { startActivity(com.lumaos.pro.launcher.vault.ui.VaultLockActivity.intent(this)) }
            .onFailure { toast(getString(R.string.vault_unavailable)) }
    }

    override fun onOpenFocusProtection() {
        shade?.dismissImmediately()
        runCatching {
            startActivity(Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_FOCUS_PROTECTION, true))
        }.onFailure { toast(getString(R.string.screen_unavailable)) }
    }

    override fun modeState() = viewModel.shadeModeState

    override suspend fun onSelectMode(profile: ContextProfile?) {
        if (profile == null) ContextEngine.resumeSchedule(this, viewModel.prefs)
        else ContextEngine.switchManual(this, viewModel.prefs, profile)
    }

    override suspend fun onSetFocus(profile: ContextProfile, expected: Boolean, enabled: Boolean): Boolean =
        viewModel.prefs.setShadeFocusEnabled(profile, expected, enabled)

    override suspend fun onPauseFocus(profile: ContextProfile, expectedUnlockUntil: Long, pause: Boolean): Boolean =
        viewModel.prefs.setShadeFocusPause(profile, expectedUnlockUntil, pause)

    override fun onOpenContextApp(key: ComponentKey) {
        lifecycleScope.launch {
            try {
                val fresh = viewModel.shadeModeState.first()
                val policy = com.lumaos.pro.launcher.controls.ShadeModePolicy.resolve(fresh, System.currentTimeMillis(), packageName)
                if (key !in policy.apps) {
                    toast(getString(R.string.shade_mode_changed_retry))
                    return@launch
                }
                shade?.dismissImmediately()
                launchApp(key, null) // Existing launch/focus enforcement path, never a bypass.
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast(getString(R.string.screen_unavailable))
            }
        }
    }

    override fun contextAppLabel(key: ComponentKey): String? = viewModel.apps.value.firstOrNull { it.key == key }?.label

    override fun onOpenWallpaperStudio() {
        shade?.dismissImmediately()
        runCatching {
            startActivity(Intent(this, com.lumaos.pro.launcher.wallpaper.WallpaperActivity::class.java)
                .putExtra(com.lumaos.pro.launcher.wallpaper.WallpaperActivity.EXTRA_TARGET_CONTEXT,
                    viewModel.activeContextProfile.value.name))
        }.onFailure { toast(getString(R.string.screen_unavailable)) }
    }

    override fun showMessage(message: String) = toast(message)

    /**
     * Labels and icons come from the launcher's own LauncherApps enumeration,
     * which is exempt from Android 11+ package-visibility filtering: the app that
     * posted a notification has no reason to be visible to this launcher, and its
     * real name and icon are the honest thing to show. Null falls back to what the
     * card read out of the notification itself.
     */
    override fun appLabel(packageName: String): String? = core.appRepository.labelForPackage(packageName)

    override fun appIcon(packageName: String): android.graphics.drawable.Drawable? =
        core.appRepository.iconForPackage(packageName, density)

    override fun onNotificationLaunched() {
        // The posting app is coming forward through its own PendingIntent. The
        // panel must be gone before it arrives; the return settle still plays.
        shade?.dismissImmediately()
        returningFromApp = true
    }

    /**
     * A Focus change made by hand, through the panel.
     *
     * The context-profile automation keeps its own bookkeeping about the
     * interruption filter so it can put the device back when a profile ends. Once
     * the user moves that filter themselves the bookkeeping is stale: still owning
     * it would let a profile silently overwrite a choice the user just made.
     * [DndCoordination] decides what changes, and only the two preference keys the
     * automation already reads are written.
     */
    override fun onDndChangedByUser(previousFilter: Int, newFilter: Int) {
        val controls = shade?.controls ?: return
        val policyAccess = controls.hasNotificationPolicyAccess()
        lifecycleScope.launch {
            try {
                val prefs = viewModel.prefs
                val managed = prefs.contextDndManaged.first()
                val decision = DndCoordination.afterUserChange(
                    managed = managed,
                    previousFilter = previousFilter,
                    newFilter = newFilter,
                    filterAll = NotificationManager.INTERRUPTION_FILTER_ALL,
                    policyAccessGranted = policyAccess
                )
                if (decision.managed != managed) prefs.setContextDndManaged(decision.managed)
                decision.restoreFilter?.let { prefs.setContextDndRestoreFilter(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                LumaLog.e("Focus ownership could not be reconciled", failure)
            }
        }
    }

    // --------------------------------------------------- EditModeController.Host

    override fun glassPalette(): GlassPalette = glassPalette
    override fun depthAllowed(): Boolean = effects.depthTransforms

    /**
     * Edit mode touches the *wallpaper*, never the launcher's own content:
     * a 55% black veil plus a slight defocus pushes a bright or busy wallpaper
     * back while the clock, the apps and the dock stay fully crisp. The veil
     * peaks a busy pattern at ~16% effective opacity.
     */
    override fun onEditProgress(progress: Float) {
        editProgress = progress
        applyDepth()
        editScrim.alpha = progress.coerceIn(0f, 1f)
        wallpaperArt.alpha = 1f - (1f - EditModeDesign.wallpaperAlphaInEdit) * progress.coerceIn(0f, 1f)
        applyEditBackdropBlur(progress > 0.01f)
    }

    /** Slight wallpaper defocus while editing (API 31+), so glass edges read cleanly. */
    private fun applyEditBackdropBlur(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        val wanted = enabled && effects.blur
        if (wanted == editBackdropBlurred) return
        editBackdropBlurred = wanted
        if (wanted) {
            val radius = dp(EditModeDesign.wallpaperBlurDp.toInt()).toFloat()
            wallpaperArt.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        } else {
            wallpaperArt.setRenderEffect(null)
        }
    }

    /**
     * [EditModeController.Host]: editing started or ended.
     *
     * The contextual capsule and the search pill share one slot, so this is a
     * cross-fade inside an existing row — nothing is reserved, nothing moves. The
     * page indicator is re-rendered only because its dots must stop being
     * drop targets; its height and visibility rule are the same as at rest.
     */
    override fun onEditStateChanged(active: Boolean) {
        if (!::searchPill.isInitialized) return
        LumaSpring.cancel(searchPill, LumaSpring.Property.ALPHA)
        if (active) {
            searchPill.isClickable = false
            LumaSpring.animate(searchPill, LumaSpring.Property.ALPHA, 0f) {
                if (::edit.isInitialized && edit.isActive) searchPill.visibility = View.INVISIBLE
            }
        } else {
            searchPill.visibility = View.VISIBLE
            searchPill.isClickable = true
            LumaSpring.animate(searchPill, LumaSpring.Property.ALPHA, 1f)
        }
        if (::homePagesAdapter.isInitialized) {
            updatePageIndicator(homePagesAdapter.itemCount, viewModel.activePageIndex.value)
        }
    }

    override fun commitOrder(arranged: List<HomeItem>) = viewModel.reorderHome(arranged, homeGridSpec())

    override fun commitDockOrder(fromDisplay: Int, toDisplay: Int) =
        viewModel.moveDockItem(fromDisplay, toDisplay)

    /** Secondary actions for a held item: the contextual menu, never the long press itself. */
    override fun onItemMenu(item: HomeItem, position: Int, anchor: View, inDock: Boolean) {
        showHomeMenu(item, position, anchor, isDock = inDock)
    }

    override fun dropOnto(source: HomeItem, target: HomeItem) {
        val page = homeAdapter.items
        val s = page.indexOfFirst { HomeGridIdentity.of(it) == HomeGridIdentity.of(source) }
        val t = page.indexOfFirst { HomeGridIdentity.of(it) == HomeGridIdentity.of(target) }
        val display = viewModel.layout.value.page(viewModel.activePageIndex.value)
        val ds = display.indexOfFirst { HomeGridIdentity.of(it) == HomeGridIdentity.of(source) }
        val dt = display.indexOfFirst { HomeGridIdentity.of(it) == HomeGridIdentity.of(target) }
        if (s >= 0 && t >= 0 && ds >= 0 && dt >= 0) viewModel.dropOnto(ds, dt)
    }

    override fun remove(item: HomeItem) {
        if (item is HomeItem.Widget) {
            removeWidgetWithUndo(item)
            return
        }
        val display = viewModel.layout.value.page(viewModel.activePageIndex.value)
        val index = display.indexOfFirst { HomeGridIdentity.of(it) == HomeGridIdentity.of(item) }
        if (index >= 0) viewModel.removeFromHome(index)
    }

    /** The contextual capsule: five features plus Done, all icon-only. */
    override fun onEditAction(action: EditModeController.Action, anchor: View) {
        when (action) {
            EditModeController.Action.WIDGETS -> showWidgetPicker()
            EditModeController.Action.LAYOUT -> showLayoutMenu(anchor)
            EditModeController.Action.STUDIO -> openStudio()
            EditModeController.Action.WALLPAPER -> openWallpaperPicker()
            EditModeController.Action.SETTINGS -> openSettings()
            EditModeController.Action.DONE -> edit.exit()
        }
    }

    override fun gridColumns(): Int = gridColumns
    override fun gridRows(): Int = appearance.gridRows
    override fun cellHeight(): Int = cellHeightPx
    override fun rowPitchPx(): Int = homeRowPitchPx()

    // -------------------------------------------------------- FolderOverlay.Host

    override fun translucency(): Boolean = effects.translucency
    override fun folderCellConfig(): CellConfig = folderCellConfig

    override fun onFolderDepth(progress: Float) {
        folderProgress = progress
        applyDepth()
    }

    override fun launchFromFolder(entry: AppEntry, view: View) {
        launchApp(entry.key, view)
        folders.close()
    }

    override fun showFolderMemberMenu(entry: AppEntry, anchor: View, folderId: String?) {
        val entries = ArrayList<MenuEntry>()
        if (folderId != null) entries += MenuEntry(M_REMOVE_FROM_FOLDER, getString(R.string.action_remove_from_folder_short), R.drawable.ic_rx_remove)
        entries += MenuEntry(M_CHOOSE_ICON, getString(R.string.action_choose_icon), R.drawable.ic_rx_spark, group = 1)
        entries += MenuEntry(M_INFO, getString(R.string.action_app_info), R.drawable.ic_rx_info, group = 1)
        entries += MenuEntry(M_UNINSTALL, getString(R.string.action_uninstall), R.drawable.ic_rx_uninstall, destructive = true, group = 1)
        menu().show(anchor, entry.label, entries) { e ->
            when (e.id) {
                M_REMOVE_FROM_FOLDER -> folderId?.let {
                    viewModel.removeFromFolder(it, entry.key)
                    folders.close()
                }
                M_CHOOSE_ICON -> openLivingIconPicker(entry.key, entry.label)
                M_INFO -> appInfo(entry.key)
                M_UNINSTALL -> uninstall(entry.key)
            }
        }
    }

    override fun renameFolder(folderId: String, name: String) = viewModel.renameFolderById(folderId, name)

    // ------------------------------------------------------------- launching

    private fun launchApp(key: ComponentKey, source: View?) {
        if (viewModel.isRestricted(key)) {
            showFocusRestriction(viewModel.labelFor(key)) { launchApp(key, null) }
            return
        }
        val iconSource = source?.findViewById<View>(R.id.app_icon) ?: source
        val options = if (motion.enabled && !motion.reduced && iconSource != null && iconSource.width > 0) {
            ActivityOptions.makeScaleUpAnimation(iconSource, 0, 0, iconSource.width, iconSource.height).toBundle()
        } else null
        val bounds = iconSource?.let { v -> Rect().also { r -> v.getGlobalVisibleRect(r) } }
        if (core.appRepository.launch(key, bounds, options)) {
            LumaHaptics.tap(iconSource ?: desktop)
            if (::launchPortal.isInitialized) {
                val portalBorder = if (theme.id == ThemeId.MONOLITH) theme.colors.accent else theme.colors.outline
                launchPortal.playLaunch(
                    root = homeRoot,
                    key = key,
                    sourceView = iconSource,
                    icon = iconLoader.get(key, density),
                    fillColor = theme.colors.surface1,
                    motion = motion,
                    startRadiusDp = theme.iconTileRadiusDp,
                    borderColor = portalBorder,
                    snappy = !theme.usesBlur
                )
            }
            viewModel.recordLaunch(key)
            returningFromApp = true
        } else {
            // The app vanished between the list update and the tap.
            toast(getString(R.string.toast_app_unavailable))
            viewModel.refreshApps()
        }
    }

    private fun onHomeItemClick(item: HomeItem, position: Int, view: View, isDock: Boolean) {
        if (edit.isActive && !isDock) {
            showHomeMenu(item, position, view, isDock = false)
            return
        }
        when (item) {
            is HomeItem.App -> launchApp(item.key, view)
            is HomeItem.Folder -> folders.open(item.name, item.id, item.children.mapNotNull(viewModel::entryFor), smart = false, anchor = view)
            is HomeItem.SmartFolder -> folders.open(
                item.name, item.id, viewModel.smartMembers(item.kind).mapNotNull(viewModel::entryFor), smart = true, anchor = view
            )
            is HomeItem.Widget -> Unit
        }
    }

    private fun onDrawerRowClick(row: DrawerRow, view: View?) {
        when (row) {
            is DrawerRow.App -> {
                launchApp(row.entry.key, view)
                drawer.close()
            }
            is DrawerRow.Shortcut -> {
                val sc = viewModel.shortcutFor(row.ref)
                val bounds = view?.let { v -> Rect().also { r -> v.getGlobalVisibleRect(r) } }
                if (sc != null && viewModel.isPackageRestricted(sc.packageName)) {
                    showFocusRestriction(sc.label) {
                        if (!core.shortcuts.launch(sc, bounds, null)) toast(getString(R.string.toast_shortcut_unavailable))
                    }
                    drawer.close()
                    return
                }
                if (sc == null || !core.shortcuts.launch(sc, bounds, null)) toast(getString(R.string.toast_shortcut_unavailable))
                drawer.close()
            }
            is DrawerRow.Action -> {
                val intent = when (row.action) {
                    DrawerAction.WEB_SEARCH -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, row.query)
                    DrawerAction.PLAY_STORE -> Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(row.query)))
                }
                runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { toast(getString(R.string.toast_no_handler)) }
                drawer.close()
            }
            is DrawerRow.Header, is DrawerRow.Empty -> Unit
        }
    }

    private fun onDrawerRowLongClick(row: DrawerRow, anchor: View) {
        val entry = (row as? DrawerRow.App)?.entry ?: return
        showAppMenu(entry.key, entry.label, anchor, context = MenuContext.DRAWER, position = -1)
    }

    private fun shortcutIcon(row: DrawerRow.Shortcut): android.graphics.drawable.Drawable? {
        val sc = viewModel.shortcutFor(row.ref) ?: return null
        return core.shortcuts.icon(sc, density)
    }

    // ----------------------------------------------------------------- menus

    private enum class MenuContext { HOME, DOCK, DRAWER }

    private fun menu() = LumaMenu(this, theme, effects, motion)

    private fun addPageMoveOptions(entries: MutableList<MenuEntry>, currentPage: Int) {
        viewModel.layout.value.pages.indices.filter { it != currentPage }.forEach { page ->
            entries += MenuEntry(
                M_MOVE_TO_PAGE_BASE + page,
                getString(R.string.home_move_to_page, page + 1),
                R.drawable.ic_rx_move,
                group = 1
            )
        }
    }

    private fun moveItemToPage(position: Int, pageIndex: Int) {
        viewModel.moveHomeItemToPage(position, pageIndex, homeGridSpec()) { moved ->
            if (!moved) toast(getString(R.string.toast_home_page_no_space))
        }
    }

    private fun showHomeMenu(item: HomeItem, position: Int, anchor: View, isDock: Boolean) {
        when (item) {
            is HomeItem.App -> showAppMenu(item.key, viewModel.labelFor(item.key), anchor,
                if (isDock) MenuContext.DOCK else MenuContext.HOME, position)
            is HomeItem.Folder, is HomeItem.SmartFolder -> {
                val name = (item as? HomeItem.Folder)?.name ?: (item as HomeItem.SmartFolder).name
                val entries = ArrayList<MenuEntry>()
                entries += MenuEntry(M_OPEN, getString(R.string.action_open_folder), R.drawable.ic_rx_folder)
                if (!isDock) entries += MenuEntry(M_EDIT_HOME, getString(R.string.action_edit_home), R.drawable.ic_rx_move)
                if (isDock) entries += MenuEntry(M_TO_HOME, getString(R.string.action_move_to_home), R.drawable.ic_rx_home_add)
                else {
                    if (viewModel.hasDockSpace()) entries += MenuEntry(M_TO_DOCK, getString(R.string.action_move_to_dock), R.drawable.ic_rx_dock)
                    addPageMoveOptions(entries, viewModel.activePageIndex.value)
                }
                entries += MenuEntry(M_REMOVE, getString(R.string.action_remove_folder), R.drawable.ic_rx_remove, destructive = true, group = 1)
                menu().show(anchor, name, entries) { e ->
                    when (e.id) {
                        M_OPEN -> onHomeItemClick(item, position, anchor, isDock = false)
                        M_EDIT_HOME -> edit.enter()
                        M_TO_DOCK -> viewModel.moveHomeToDock(position)
                        M_TO_HOME -> viewModel.moveDockToHome(position)
                        in M_MOVE_TO_PAGE_BASE until M_SHORTCUT_BASE -> moveItemToPage(position, e.id - M_MOVE_TO_PAGE_BASE)
                        M_REMOVE -> if (isDock) viewModel.removeFromDock(position) else viewModel.removeFromHome(position)
                    }
                }
            }
            is HomeItem.Widget -> {
                val info = widgets.infoFor(item.appWidgetId)
                val caps = info?.let { widgets.capabilities(it, cellHeightPx) }
                val entries = ArrayList<MenuEntry>()
                // Only providers that declare vertical resize get height options,
                // and only inside their own min/max row range.
                if (caps == null || caps.resizableVertical) {
                    val minRows = caps?.minRows ?: HomeLayout.MIN_WIDGET_ROWS
                    val maxRows = caps?.maxRows ?: HomeLayout.MAX_WIDGET_ROWS
                    for (rows in minRows..maxRows) {
                        entries += MenuEntry(M_RESIZE_BASE + rows,
                            resources.getQuantityString(R.plurals.widget_rows, rows, rows),
                            if (rows == item.rows) R.drawable.ic_rx_done else R.drawable.ic_rx_resize)
                    }
                }
                if (caps?.reconfigurable == true) {
                    entries += MenuEntry(M_CONFIGURE, getString(R.string.action_configure_widget), R.drawable.ic_rx_settings, group = 0)
                }
                addPageMoveOptions(entries, viewModel.activePageIndex.value)
                if (!edit.isActive) entries += MenuEntry(M_EDIT_HOME, getString(R.string.action_edit_home), R.drawable.ic_rx_move, group = 1)
                entries += MenuEntry(M_REMOVE, getString(R.string.action_remove_widget), R.drawable.ic_rx_remove, destructive = true, group = 1)
                val label = info?.loadLabel(packageManager) ?: getString(R.string.widget_generic)
                menu().show(anchor, label, entries) { e ->
                    when {
                        e.id in (M_RESIZE_BASE + 1)..(M_RESIZE_BASE + 4) -> {
                            val rows = e.id - M_RESIZE_BASE
                            val safeRows = caps?.let { WidgetPlan.clampRows(rows, it) } ?: rows
                            viewModel.resizeWidget(
                                item.appWidgetId, safeRows, homeGridSpec(),
                                minRows = caps?.minRows ?: HomeLayout.MIN_WIDGET_ROWS,
                                maxRows = caps?.maxRows ?: HomeLayout.MAX_WIDGET_ROWS
                            )
                            reportWidgetSize(item.appWidgetId, safeRows)
                        }
                        e.id == M_CONFIGURE -> {
                            pendingReconfigureWidgetId = item.appWidgetId
                            if (!widgets.startReconfiguration(this, item.appWidgetId, REQUEST_RECONFIGURE_WIDGET)) {
                                pendingReconfigureWidgetId = null
                                toast(getString(R.string.toast_widget_failed))
                            }
                        }
                        e.id == M_EDIT_HOME -> edit.enter()
                        e.id in M_MOVE_TO_PAGE_BASE until M_SHORTCUT_BASE -> moveItemToPage(position, e.id - M_MOVE_TO_PAGE_BASE)
                        e.id == M_REMOVE -> remove(item)
                    }
                }
            }
        }
    }

    /** App menu: the app's own shortcuts (when Android allows), then LumaOS Pro actions. */
    private fun showAppMenu(key: ComponentKey, label: String, anchor: View, context: MenuContext, position: Int) {
        val entries = ArrayList<MenuEntry>()
        // ShortcutRepository currently queries only the personal Android profile;
        // never attach those shortcuts to a work-profile drawer copy of the app.
        val shortcuts = if ((context != MenuContext.DRAWER || key.userSerial == 0L) && core.shortcuts.hasAccess()) {
            core.shortcuts.shortcutsFor(key.packageName)
        } else emptyList()
        shortcuts.forEachIndexed { i, sc ->
            entries += MenuEntry(M_SHORTCUT_BASE + i, sc.label, icon = core.shortcuts.icon(sc, density), group = 0)
        }
        when (context) {
            MenuContext.DRAWER -> {
                // The layout model keeps each app in one location. Don't offer
                // ignored duplicates or a dock action when the dock has no space.
                if (viewModel.canAddToHome(key)) {
                    entries += MenuEntry(M_ADD_HOME, getString(R.string.action_add_to_home), R.drawable.ic_rx_home_add, group = 1)
                }
                if (viewModel.canAddToDock(key)) {
                    entries += MenuEntry(M_ADD_DOCK, getString(R.string.action_add_to_dock), R.drawable.ic_rx_dock, group = 1)
                }
            }
            MenuContext.HOME -> {
                if (!edit.isActive) entries += MenuEntry(M_EDIT_HOME, getString(R.string.action_edit_home), R.drawable.ic_rx_move, group = 1)
                if (viewModel.hasDockSpace()) {
                    entries += MenuEntry(M_TO_DOCK, getString(R.string.action_move_to_dock), R.drawable.ic_rx_dock, group = 1)
                }
                addPageMoveOptions(entries, viewModel.activePageIndex.value)
                entries += MenuEntry(M_REMOVE, getString(R.string.action_remove_from_home), R.drawable.ic_rx_remove, group = 1)
            }
            MenuContext.DOCK -> {
                entries += MenuEntry(M_TO_HOME, getString(R.string.action_move_to_home), R.drawable.ic_rx_home_add, group = 1)
                entries += MenuEntry(M_REMOVE, getString(R.string.action_remove_from_dock), R.drawable.ic_rx_remove, group = 1)
            }
        }
        if (context == MenuContext.DRAWER) {
            val pinned = viewModel.isPinned(key)
            entries += MenuEntry(
                if (pinned) M_UNPIN else M_PIN,
                getString(if (pinned) R.string.action_unpin_app else R.string.action_pin_app),
                R.drawable.ic_rx_pin,
                group = 2
            )
        }
        entries += MenuEntry(M_CHOOSE_ICON, getString(R.string.action_choose_icon), R.drawable.ic_rx_spark, group = 2)
        // Hiding is a Vault owned operation now. The launcher no longer writes the
        // hidden list itself, so this entry routes into the Vault instead of
        // pretending it can change the list from here. Always offered: hiding it
        // while the Vault is locked would remove the entry at the one moment the
        // user is most likely to look for it.
        entries += MenuEntry(M_HIDE, getString(R.string.action_hide_app), R.drawable.ic_rx_hide, group = 2)
        entries += MenuEntry(M_INFO, getString(R.string.action_app_info), R.drawable.ic_rx_info, group = 2)
        entries += MenuEntry(M_UNINSTALL, getString(R.string.action_uninstall), R.drawable.ic_rx_uninstall, destructive = true, group = 2)

        menu().show(anchor, label, entries) { e ->
            when {
                e.id >= M_SHORTCUT_BASE -> shortcuts.getOrNull(e.id - M_SHORTCUT_BASE)?.let { sc ->
                    if (viewModel.isPackageRestricted(sc.packageName)) {
                        showFocusRestriction(sc.label) {
                            if (!core.shortcuts.launch(sc, Rect().also { anchor.getGlobalVisibleRect(it) }, null)) {
                                toast(getString(R.string.toast_shortcut_unavailable))
                            }
                        }
                        if (drawer.isOpen) drawer.close()
                        return@let
                    }
                    val bounds = Rect().also { anchor.getGlobalVisibleRect(it) }
                    if (!core.shortcuts.launch(sc, bounds, null)) toast(getString(R.string.toast_shortcut_unavailable))
                    else if (drawer.isOpen) drawer.close()
                }
                e.id == M_ADD_HOME -> viewModel.addToHome(key, homeGridSpec()) { added ->
                    toast(getString(if (added) R.string.toast_added_to_home else R.string.toast_home_page_no_space))
                }
                e.id == M_ADD_DOCK -> { viewModel.addToDock(key); toast(getString(R.string.toast_added_to_dock)) }
                e.id == M_EDIT_HOME -> edit.enter()
                e.id == M_TO_DOCK -> viewModel.moveHomeToDock(position)
                e.id == M_TO_HOME -> viewModel.moveDockToHome(position)
                e.id in M_MOVE_TO_PAGE_BASE until M_SHORTCUT_BASE -> moveItemToPage(position, e.id - M_MOVE_TO_PAGE_BASE)
                e.id == M_REMOVE -> if (context == MenuContext.DOCK) viewModel.removeFromDock(position) else viewModel.removeFromHome(position)
                e.id == M_PIN -> viewModel.setAppPinned(key, true)
                e.id == M_UNPIN -> viewModel.setAppPinned(key, false)
                e.id == M_CHOOSE_ICON -> openLivingIconPicker(key, label)
                e.id == M_HIDE -> openHiddenAppsInVault()
                e.id == M_INFO -> appInfo(key)
                e.id == M_UNINSTALL -> uninstall(key)
            }
        }
    }

    private fun openLivingIconPicker(key: ComponentKey, label: String) {
        livingIconPicker?.dismissImmediately()
        val sheet = LivingIconPickerSheet(
            context = this,
            root = homeRoot,
            theme = theme,
            effects = effects,
            motion = motion,
            bottomInset = safeInsets.bottom,
            livingIcons = core.livingIcons,
            iconLoader = iconLoader,
            systemIconProvider = { k, d -> core.appRepository.iconFor(k, d) },
            onDepthProgress = { progress ->
                modalProgress = progress
                applyDepth()
            }
        )
        livingIconPicker = sheet
        sheet.show(
            key = key,
            appLabel = label,
            currentOverride = appearance.livingOverrides[key]
                ?: if (key.userSerial != 0L) appearance.livingOverrides[key.copy(userSerial = 0L)] else null
        ) { selected ->
            lifecycleScope.launch {
                viewModel.prefs.setLivingIconOverride(key, selected)
                iconLoader.invalidate(key)
                onIconReady(key)
                toast(getString(R.string.toast_icon_updated, label))
            }
        }
    }

    /**
     * Opens the Vault's Hidden Apps section.
     *
     * Deliberately not a silent hide: the selection belongs to the Vault, is stored
     * encrypted there, and is only editable after authenticating. Promising a hide
     * from the drawer menu and doing it behind the user's back would be both a
     * second entry point and a way to change a locked vault's state.
     */
    private fun openHiddenAppsInVault() {
        val target = if (viewModel.isVaultUnlocked()) {
            // Already authenticated: go straight to the section, with no second PIN.
            Intent(this, com.lumaos.pro.launcher.vault.ui.VaultHiddenAppsActivity::class.java)
        } else {
            com.lumaos.pro.launcher.vault.ui.VaultLockActivity.intent(
                this,
                com.lumaos.pro.launcher.vault.ui.VaultLockActivity.DESTINATION_HIDDEN_APPS
            )
        }
        runCatching { startActivity(target) }
            .onFailure { toast(getString(R.string.vault_unavailable)) }
    }

    private fun showLayoutMenu(anchor: View) {
        val current = appearance.preset
        val entries = ArrayList<MenuEntry>()
        HomePreset.entries.forEach { p ->
            entries += MenuEntry(M_PRESET_BASE + p.ordinal, p.displayName,
                if (p == current) R.drawable.ic_rx_done else R.drawable.ic_rx_layout, group = 0)
        }
        entries += MenuEntry(M_SMART_BASE + SmartKind.FREQUENT.ordinal, getString(R.string.smart_add_frequent), R.drawable.ic_rx_spark, group = 1)
        entries += MenuEntry(M_SMART_BASE + SmartKind.RECENT.ordinal, getString(R.string.smart_add_recent), R.drawable.ic_rx_spark, group = 1)
        entries += MenuEntry(M_SMART_BASE + SmartKind.NEW_APPS.ordinal, getString(R.string.smart_add_new), R.drawable.ic_rx_spark, group = 1)
        // Page management lives here rather than in the dot row: the row keeps
        // its resting height, so a session never re-flows the workspace.
        entries += MenuEntry(M_PAGE_ADD, getString(R.string.home_add_page), R.drawable.ic_rx_home_add, group = 2)
        if (viewModel.layout.value.pageCount > 1) {
            entries += MenuEntry(M_PAGE_REMOVE, getString(R.string.home_remove_page), R.drawable.ic_rx_remove, group = 2)
        }
        menu().show(anchor, getString(R.string.edit_layout), entries) { e ->
            when {
                e.id == M_PAGE_ADD -> {
                    if (viewModel.layout.value.pageCount >= HomeLayout.MAX_PAGES) {
                        toast(getString(R.string.home_page_limit, HomeLayout.MAX_PAGES))
                    } else viewModel.addPage { added ->
                        if (!added) toast(getString(R.string.home_page_limit, HomeLayout.MAX_PAGES))
                    }
                }
                e.id == M_PAGE_REMOVE -> viewModel.removePage(viewModel.activePageIndex.value) { removed ->
                    if (!removed) toast(getString(R.string.home_page_remove_empty))
                }
                e.id >= M_SMART_BASE -> {
                    val kind = SmartKind.entries[e.id - M_SMART_BASE]
                    val name = when (kind) {
                        SmartKind.FREQUENT -> getString(R.string.smart_frequent)
                        SmartKind.RECENT -> getString(R.string.smart_recent)
                        SmartKind.NEW_APPS -> getString(R.string.smart_new)
                    }
                    viewModel.addSmartFolder(kind, name)
                }
                e.id >= M_PRESET_BASE -> lifecycleScope.launch {
                    viewModel.prefs.setHomePreset(HomePreset.entries[e.id - M_PRESET_BASE])
                }
            }
        }
    }

    private fun showContextMenu(anchor: View) {
        val active = viewModel.activeContextProfile.value
        val entries = ContextProfile.entries.map { p ->
            MenuEntry(p.ordinal, p.title, if (p == active) R.drawable.ic_rx_done else null)
        }
        menu().show(anchor, getString(R.string.context_menu_title), entries) { e ->
            lifecycleScope.launch {
                ContextEngine.switchManual(this@HomeActivity, viewModel.prefs, ContextProfile.entries[e.id])
            }
        }
    }

    private fun cycleContextProfile() {
        val all = ContextProfile.entries
        val next = all[(viewModel.activeContextProfile.value.ordinal + 1) % all.size]
        lifecycleScope.launch { ContextEngine.switchManual(this@HomeActivity, viewModel.prefs, next) }
        toast(getString(R.string.toast_context_switched, next.title))
    }

    // --------------------------------------------------- focus restriction

    private fun showFocusRestriction(appLabel: String, onUnlocked: (() -> Unit)? = null) {
        val overlay = focusRestriction ?: FocusRestrictionView(this).also {
            focusRestriction = it
            homeRoot.addView(
                it,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        lifecycleScope.launch {
            val minutes = viewModel.prefs.focusUnlockMinutes().first()
            overlay.show(
                theme = theme,
                appLabel = appLabel,
                contextTitle = viewModel.activeContextProfile.value.title,
                onDismiss = { hideFocusRestriction() },
                onManage = { hideFocusRestriction(); openSettings() },
                onUnlock = { grantFocusUnlock { onUnlocked?.invoke() } },
                unlockLabel = getString(R.string.focus_unlock_button, minutes)
            )
        }
    }

    /** Emergency temporary unlock: lifts both launcher gates until its deadline. */
    private fun grantFocusUnlock(after: () -> Unit) {
        lifecycleScope.launch {
            val prefs = viewModel.prefs
            val minutes = prefs.focusUnlockMinutes().first()
            val until = System.currentTimeMillis() + minutes * 60_000L
            prefs.setFocusUnlock(viewModel.activeContextProfile.value, until)
            viewModel.awaitUnlockVisible(until)
            hideFocusRestriction()
            toast(getString(R.string.focus_unlock_granted, minutes))
            after()
        }
    }

    private fun hideFocusRestriction() {
        focusRestriction?.hide()
    }

    // --------------------------------------------------------------- widgets

    private fun showWidgetPicker() {
        if (!widgetsEnabled) {
            toast(getString(R.string.toast_widgets_disabled))
            return
        }
        // Theme, motion and insets may have changed while Settings was open.
        widgetPicker?.dismiss()
        widgetPicker?.shutdown()
        val picker = WidgetPicker(
            this, homeRoot, theme, effects, motion, bottomInset,
            onDepthProgress = { p ->
                modalProgress = p
                applyDepth()
            },
            capabilities = { info -> widgets.capabilities(info, cellHeightPx) }
        ).also { widgetPicker = it }
        picker.show(
            state = widgets.providersState(),
            onPick = ::beginWidgetAdd,
            onRetry = ::showWidgetPicker
        )
    }

    private fun homeGridSpec() = HomeGridSpec(
        columns = gridColumns.coerceAtLeast(1),
        rows = appearance.gridRows
    )

    private fun beginWidgetAdd(info: AppWidgetProviderInfo) {
        if (pendingWidget != null || widgetPlacementCommitInFlight) {
            toast(getString(R.string.toast_widget_add_in_progress))
            return
        }
        val (pending, consent) = try {
            widgets.begin(info)
        } catch (e: RuntimeException) {
            LumaLog.e("Widget add could not start", e)
            toast(getString(R.string.toast_widget_failed))
            return
        }
        pendingWidget = pending
        if (consent != null) {
            try {
                widgetBindLauncher.launch(consent)
            } catch (e: RuntimeException) {
                LumaLog.e("Widget consent could not start", e)
                releaseWidgetWhenUnreferenced(pending.appWidgetId)
                pendingWidget = null
                toast(getString(R.string.toast_widget_failed))
            }
        } else continueWidgetAdd(pending)
    }

    private fun continueWidgetAdd(pending: WidgetHostController.Pending) {
        if (pendingWidget?.appWidgetId != pending.appWidgetId) return
        if (widgets.needsConfiguration(pending)) {
            if (!widgets.startConfiguration(this, pending, REQUEST_CONFIGURE_WIDGET)) {
                releaseWidgetWhenUnreferenced(pending.appWidgetId)
                pendingWidget = null
                toast(getString(R.string.toast_widget_failed))
            }
        } else finishWidgetAdd(pending)
    }

    private fun finishWidgetAdd(pending: WidgetHostController.Pending) {
        if (widgetPlacementCommitInFlight || pendingWidget?.appWidgetId != pending.appWidgetId) return
        pendingWidget = null
        widgetPlacementCommitInFlight = true
        val widget = HomeItem.Widget(
            pending.appWidgetId,
            pending.info.provider.flattenToString(),
            widgets.capabilities(pending.info, cellHeightPx).initialRows
        )
        val layout = viewModel.layout.value
        val active = viewModel.activePageIndex.value
        val grid = homeGridSpec()
        when (WidgetPlan.planInsertion(layout, active, widget, grid)) {
            is InsertionPlan.AtIndex -> commitWidgetPlacement(widget, active, grid, createPage = false)
            InsertionPlan.AlreadyPresent -> {
                widgetPlacementCommitInFlight = false
                // A repeated callback must not release the id already in use.
                toast(getString(R.string.toast_widget_already_added))
            }
            InsertionPlan.NoSpace -> chooseWidgetPlacement(widget, grid)
        }
    }

    private fun chooseWidgetPlacement(widget: HomeItem.Widget, grid: HomeGridSpec) {
        val layout = viewModel.layout.value
        val active = viewModel.activePageIndex.value
        val destinations = layout.pages.indices.filter { index ->
            index != active && WidgetPlan.planInsertion(layout, index, widget, grid) is InsertionPlan.AtIndex
        }
        val canCreatePage = layout.pageCount < HomeLayout.MAX_PAGES &&
            WidgetPlan.planInsertion(layout, layout.pageCount, widget, grid) is InsertionPlan.AtIndex
        if (destinations.isEmpty() && !canCreatePage) {
            widgetPlacementCommitInFlight = false
            releaseWidgetWhenUnreferenced(widget.appWidgetId)
            toast(getString(R.string.toast_widget_no_space))
            return
        }
        val choices = destinations.map { it to getString(R.string.home_page_indicator_desc, it + 1, layout.pageCount) } +
            if (canCreatePage) listOf(layout.pageCount to getString(R.string.widget_new_page)) else emptyList()
        AlertDialog.Builder(this)
            .setTitle(R.string.widget_choose_placement)
            .setItems(choices.map { it.second }.toTypedArray()) { dialog, which ->
                val page = choices[which].first
                val newPage = page == layout.pageCount
                commitWidgetPlacement(widget, page, grid, createPage = newPage)
            }
            .setOnCancelListener {
                widgetPlacementCommitInFlight = false
                releaseWidgetWhenUnreferenced(widget.appWidgetId)
            }
            .show()
    }

    private fun commitWidgetPlacement(widget: HomeItem.Widget, pageIndex: Int, grid: HomeGridSpec, createPage: Boolean) {
        viewModel.addWidget(
            widget = widget,
            position = 0,
            pageIndex = pageIndex,
            grid = grid,
            createPageIfMissing = createPage
        ) { saved ->
            widgetPlacementCommitInFlight = false
            if (saved) {
                viewModel.setActivePage(pageIndex)
                reportWidgetSize(widget.appWidgetId, widget.rows)
                toast(getString(R.string.toast_widget_added))
            } else {
                releaseWidgetWhenUnreferenced(widget.appWidgetId)
                toast(getString(R.string.toast_widget_failed))
            }
        }
    }

    /**
     * Tells a provider the size its RemoteViews are really drawn in.
     *
     * Both numbers come from [WidgetSlotGeometry], and both walk the same two
     * steps the layout does: the height starts at the item height for [rows] grid
     * pitches and the width at the grid's content width, then each loses the
     * padding of `item_widget.xml`'s root and of the glass frame inside it. What
     * is left is the box a provider's RemoteViews are drawn in. Reporting the
     * theoretical cell height instead (the previous behaviour) told providers they
     * had roughly 16dp more room per row than that box gave them, never reported a
     * width at all, and providers that laid out for the reported height had their
     * content clipped.
     */
    private fun reportWidgetSize(appWidgetId: Int, rows: Int) {
        val d = resources.displayMetrics.density
        // The real padding from the real layout, so a token change cannot leave
        // this reporting a box the provider is not drawn in.
        val pad = resources.getDimensionPixelSize(R.dimen.luma_space_xs)
        val itemWidthPx = homeGrid.width - homeGrid.paddingLeft - homeGrid.paddingRight
        val itemHeightPx = WidgetSlotGeometry.itemHeightPx(rows, cellHeightPx, homeGutterPx())
        val frameWidthPx = WidgetSlotGeometry.contentBoxPx(itemWidthPx, pad)
        val frameHeightPx = WidgetSlotGeometry.contentBoxPx(itemHeightPx, pad)
        val w = WidgetSlotGeometry.reportedWidthDp(WidgetSlotGeometry.contentBoxPx(frameWidthPx, pad), d)
        val h = WidgetSlotGeometry.reportedHeightDp(WidgetSlotGeometry.contentBoxPx(frameHeightPx, pad), d)
        if (WidgetSlotGeometry.isReportable(w, h)) widgets.reportSize(appWidgetId, w, h)
    }

    /** A removed widget kept alive (host id included) until the undo window closes. */
    private data class PendingWidgetRemoval(val widget: HomeItem.Widget, val pageIndex: Int, val position: Int)
    private val widgetRemovalsInFlight = HashSet<Int>()

    private val widgetRemovalTimeout = Runnable {
        pendingWidgetRemoval?.let { releaseWidgetWhenUnreferenced(it.widget.appWidgetId) }
        pendingWidgetRemoval = null
        hideUndoBar()
    }

    private fun releaseWidgetWhenUnreferenced(id: Int) {
        lifecycleScope.launch {
            try {
                // A failed or incomplete write is not proof of removal. Check
                // in-memory placement and every profile before releasing an id.
                if (!viewModel.mayReferenceWidgetId(id)) widgets.delete(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LumaLog.e("Could not verify widget removal", e)
            }
        }
    }

    /**
     * Removes a widget from the layout but keeps its host id until the undo
     * window closes, so Undo restores the exact same bound widget rather than
     * allocating a new id. If the process dies before removal is verified,
     * retaining an unreferenced id is safer than deleting a saved placement.
     */
    private fun removeWidgetWithUndo(item: HomeItem.Widget) {
        if (!widgetRemovalsInFlight.add(item.appWidgetId)) return
        val pageIndex = viewModel.activePageIndex.value
        val position = viewModel.layout.value.page(pageIndex).indexOfFirst {
            it is HomeItem.Widget && it.appWidgetId == item.appWidgetId
        }
        viewModel.removeWidget(item.appWidgetId) { removed ->
            widgetRemovalsInFlight.remove(item.appWidgetId)
            if (!removed) {
                toast(getString(R.string.toast_widget_failed))
                return@removeWidget
            }
            // A second removal finalises the first one; only one undo slot is offered.
            pendingWidgetRemoval?.let { releaseWidgetWhenUnreferenced(it.widget.appWidgetId) }
            pendingWidgetRemoval = PendingWidgetRemoval(item, pageIndex, position.coerceAtLeast(0))
            undoHandler.removeCallbacks(widgetRemovalTimeout)
            undoHandler.postDelayed(widgetRemovalTimeout, WIDGET_UNDO_WINDOW_MS)
            showUndoBar()
        }
    }

    private fun undoWidgetRemoval() {
        val pending = pendingWidgetRemoval ?: return
        undoHandler.removeCallbacks(widgetRemovalTimeout)
        pendingWidgetRemoval = null
        hideUndoBar()
        viewModel.addWidget(
            widget = pending.widget,
            position = pending.position,
            pageIndex = pending.pageIndex,
            grid = homeGridSpec()
        ) { saved ->
            if (saved) {
                reportWidgetSize(pending.widget.appWidgetId, pending.widget.rows)
            } else {
                // Keep the same id and offer Undo again rather than claiming
                // success or deleting a binding after a failed layout write.
                if (pendingWidgetRemoval == null && !isFinishing && !isDestroyed) {
                    pendingWidgetRemoval = pending
                    undoHandler.postDelayed(widgetRemovalTimeout, WIDGET_UNDO_WINDOW_MS)
                    showUndoBar()
                }
                toast(getString(R.string.toast_widget_failed))
            }
        }
    }

    private fun showUndoBar() {
        val bar = undoBar ?: buildUndoBar().also { undoBar = it }
        styleUndoBar(bar, theme)
        if (bar.parent == null) {
            homeRoot.addView(
                bar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    bottomMargin = bottomInset + dp(96)
                    marginStart = dp(20)
                    marginEnd = dp(20)
                }
            )
        }
        bar.alpha = 0f
        bar.translationY = dp(12).toFloat()
        if (motion.enabled && !motion.reduced) {
            SpringAnimator(0f) { p ->
                bar.alpha = p
                bar.translationY = (1f - p) * dp(12)
            }.animateTo(1f, MotionTokens.LUMA, motion)
        } else {
            bar.alpha = 1f
            bar.translationY = 0f
        }
        bar.announceForAccessibility(getString(R.string.widget_removed_announcement))
    }

    private fun hideUndoBar() {
        val bar = undoBar ?: return
        val done = {
            (bar.parent as? ViewGroup)?.removeView(bar)
        }
        if (motion.enabled && !motion.reduced) {
            SpringAnimator(1f) { p -> bar.alpha = p }.animateTo(0f, MotionTokens.LUMA, motion) { done() }
        } else done()
    }

    private fun buildUndoBar(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(8), dp(10))
            isClickable = true
            addView(TextView(this@HomeActivity).apply {
                text = getString(R.string.widget_removed_message)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTypeScale.bodyMediumSp)
            })
            addView(TextView(this@HomeActivity).apply {
                text = getString(R.string.widget_undo)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTypeScale.labelLargeSp)
                setPadding(dp(14), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                contentDescription = getString(R.string.widget_undo_description)
                setOnClickListener { undoWidgetRemoval() }
            })
        }.also { styleUndoBar(it, theme) }
    }

    private fun styleUndoBar(bar: LinearLayout, t: ResolvedTheme) {
        val spec = glassPalette[GlassRole.MENU]
        val colors = spec.rest
        val density = resources.displayMetrics.density
        GlassViews.apply(bar, spec, density, ripple = false)
        (bar.getChildAt(0) as? TextView)?.apply {
            setTextColor(colors.content)
            typeface = Typefaces.body(t.typography)
        }
        (bar.getChildAt(1) as? TextView)?.apply {
            setTextColor(colors.focusRing)
            typeface = Typefaces.label(t.typography)
            background = GlassViews.drawable(glassPalette[GlassRole.SETTINGS_CONTROL], density, ripple = true)
        }
    }

    // ---------------------------------------------------------- navigation

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun openStudio() = startActivity(
        Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, SettingsActivity.TAB_STUDIO)
    )

    private fun openWallpaperPicker() {
        startActivity(Intent(this, com.lumaos.pro.launcher.wallpaper.WallpaperActivity::class.java))
    }

    private fun appInfo(key: ComponentKey) {
        runCatching { startActivity(core.appRepository.appDetailsIntent(key)) }
            .onFailure { LumaLog.w("App details unavailable for ${key.packageName}") }
    }

    private fun uninstall(key: ComponentKey) {
        runCatching { startActivity(core.appRepository.uninstallIntent(key)) }
            .onFailure { LumaLog.w("Uninstall unavailable for ${key.packageName}") }
    }

    /** Speech is delegated to Android's selected recognition service; LumaOS Pro records nothing. */
    private fun launchVoiceCommand() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_command_prompt))
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            voiceCommandLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.voice_command_unavailable))
        } catch (_: SecurityException) {
            toast(getString(R.string.voice_command_unavailable))
        }
    }

    private fun handleVoiceCommand(transcript: String) {
        when (val command = VoiceCommandParser.parse(transcript)) {
            is VoiceCommand.SwitchProfile -> lifecycleScope.launch {
                ContextEngine.switchManual(this@HomeActivity, viewModel.prefs, command.profile)
                drawer.close()
            }
            is VoiceCommand.OpenApp -> {
                val matches = AppMatcher.filter(viewModel.apps.value, command.query)
                val entry = matches.firstOrNull { it.label.equals(command.query, ignoreCase = true) } ?: matches.firstOrNull()
                if (entry == null) toast(getString(R.string.voice_command_app_not_found))
                else {
                    launchApp(entry.key, null)
                    drawer.close()
                }
            }
            VoiceCommand.Unrecognized -> toast(getString(R.string.voice_command_unrecognized))
        }
    }

    // -------------------------------------------------------- package changes

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) = refresh(packageName, removed = false)
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refresh(packageName, removed = true)
        override fun onPackageChanged(packageName: String, user: UserHandle) = refresh(packageName, removed = false)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach { refresh(it, removed = false) }
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach { refresh(it, removed = !replacing) }

        private fun refresh(packageName: String, removed: Boolean) {
            runOnUiThread {
                core.iconPacks.invalidate(packageName)
                iconLoader.invalidatePackage(packageName)
                drawerAdapter.currentList.forEachIndexed { index, row ->
                    if (row is DrawerRow.App && row.entry.key.packageName == packageName) {
                        drawerAdapter.notifyItemChanged(index)
                    }
                }
                if (appearance.iconPack == packageName) {
                    if (removed) {
                        lifecycleScope.launch { viewModel.prefs.setIconPack(null) }
                    } else {
                        iconLoader.updateSpec(
                            IconRenderSpec.from(
                                theme = theme,
                                sizePx = dp(appearance.iconSizeDp),
                                depth = effects.iconDepth,
                                iconPack = null
                            )
                        )
                        updateIconSpec()
                    }
                }
                viewModel.refreshApps()
                schedulePackageRefresh()
            }
        }
    }

    /**
     * One trailing home-screen rebuild per package burst.
     *
     * `onPackagesAvailable` / `onPackagesUnavailable` deliver a batch as one
     * callback per package, and each used to call [refreshAll] directly -
     * rebinding every home cell, dock slot and drawer row. A work-profile sync
     * or a batch of app updates therefore rebuilt the entire grid once per
     * package, on the main thread, while the user was looking at it.
     *
     * Only the full rebuild is coalesced: the per-package icon invalidation in
     * [packageCallback] stays immediate because it is keyed by package name and
     * must not be dropped. App re-enumeration is already coalesced by
     * `LauncherViewModel`'s [com.lumaos.pro.launcher.core.util.RefreshCoalescer].
     */
    private val packageRefreshCoalesced = Runnable { refreshAll() }

    private fun schedulePackageRefresh() {
        undoHandler.removeCallbacks(packageRefreshCoalesced)
        undoHandler.post(packageRefreshCoalesced)
    }

    // ----------------------------------------------------------------- helpers

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val STATE_PENDING_WIDGET_ID = "pending_widget_id"
        private const val STATE_PENDING_WIDGET_INFO = "pending_widget_info"
        private const val STATE_RECONFIGURE_WIDGET_ID = "reconfigure_widget_id"
        private const val STATE_ONBOARDING_LAUNCH_IN_FLIGHT = "onboarding_launch_in_flight"
        private const val STATE_ACTIVE_PAGE_INDEX = "active_page_index"

        private const val SWIPE_MIN_DISTANCE_DP = 60

        /** Cross-fade between the search pill and the edit action capsule. */
        private const val EDIT_SLOT_FADE_MS = 140L
        private const val REQUEST_CONFIGURE_WIDGET = 4101
        private const val REQUEST_RECONFIGURE_WIDGET = 4102
        private const val WIDGET_UNDO_WINDOW_MS = 6000L

        private const val M_ADD_HOME = 1
        private const val M_ADD_DOCK = 2
        private const val M_INFO = 3
        private const val M_UNINSTALL = 4
        private const val M_REMOVE = 5
        private const val M_HIDE = 6
        private const val M_EDIT_HOME = 7
        private const val M_TO_DOCK = 8
        private const val M_TO_HOME = 9
        private const val M_OPEN = 10
        private const val M_REMOVE_FROM_FOLDER = 11
        private const val M_PIN = 12
        private const val M_UNPIN = 13
        private const val M_CHOOSE_ICON = 14
        private const val M_RESIZE_BASE = 100
        private const val M_CONFIGURE = 150
        private const val M_PRESET_BASE = 200
        private const val M_SMART_BASE = 300
        private const val M_MOVE_TO_PAGE_BASE = 400
        private const val M_PAGE_ADD = 500
        private const val M_PAGE_REMOVE = 501
        private const val M_SHORTCUT_BASE = 1000
    }
}
