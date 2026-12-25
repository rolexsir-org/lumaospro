package com.lumaos.pro.launcher.vault.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultLockedException
import com.lumaos.pro.launcher.vault.core.VaultSession
import com.lumaos.pro.launcher.vault.platform.VaultLifecycleGuard
import com.lumaos.pro.launcher.vault.platform.VaultManager
import com.lumaos.pro.launcher.vault.platform.vault

/**
 * Base class for every Vault screen.
 *
 * It carries the rules that must never be forgotten on a single screen:
 *
 *  - `FLAG_SECURE`, so the OS excludes the window from screenshots, screen
 *    recording and the recent-apps thumbnail. Vault content never appears in the
 *    task switcher, even for a moment;
 *  - a session listener that closes the screen the instant the vault locks, so no
 *    decrypted pixels outlive the keys;
 *  - redirect to the lock screen when the activity is resumed while the vault is
 *    locked (process death, timeout, screen-off);
 *  - touch forwarding, so the idle timer measures real interaction;
 *  - a single background lane for storage work ([io]) that keeps disk and crypto
 *    off the main thread without a coroutine scope that outlives the activity;
 *  - [save], the same lane for work that a lock must not stop. Whatever exists only
 *    on a screen goes through it, at the latest from [onVaultLocking].
 */
abstract class VaultScreenActivity : Activity(), VaultLifecycleGuard.VaultScreen {

    protected val manager: VaultManager by lazy { vault() }
    protected val main: Handler = Handler(Looper.getMainLooper())

    private val sessionListener = object : VaultSession.Listener {
        override fun onLocking(reason: VaultSession.LockReason) {
            // Reads the views, so only on their thread. A restore locks from the lane,
            // and starts from a screen that has nothing to save.
            if (Looper.myLooper() == Looper.getMainLooper()) onVaultLocking()
        }

        override fun onLocked(reason: VaultSession.LockReason) {
            if (reason == VaultSession.LockReason.PROCESS_DEATH) return
            runOnUiThreadIfAlive { onVaultLocked() }
        }
    }

    /** Root container every screen fills. */
    protected lateinit var root: FrameLayout
        private set

    final override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set before the first frame: the window is secure for its whole life.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        root = FrameLayout(this)
        root.setBackgroundColor(VaultDesign.colorBackgroundTop)
        setContentView(root)
        applyEdgeToEdgeInsets()
        manager.session.addListener(sessionListener)
        val content = onCreateContent()
        root.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    /** Build the screen; called once, before the first frame. */
    protected abstract fun onCreateContent(): View

    /**
     * Android 15+ (API 35) enforces edge-to-edge for apps targeting SDK 35+:
     * `Window.setDecorFitsSystemWindows` and the bar colour setters are ignored
     * there, so every Vault screen draws behind the system bars. The Vault root
     * keeps its own distance from the bars, the display cutout and the keyboard,
     * and the bar icons switch to light because the Vault canvas is dark
     * (#0B0E14) - the theme's `windowLightStatusBar` only ever described the
     * opaque white bars of the pre-15 world.
     *
     * Below API 35 nothing is registered: those systems keep the fitted,
     * opaque-bar behaviour the Vault has always had, so its layout is unchanged.
     */
    private fun applyEdgeToEdgeInsets() {
        if (Build.VERSION.SDK_INT < 35) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val pad = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(pad.left, pad.top, pad.right, pad.bottom)
            insets
        }
    }

    /**
     * The vault locks as soon as this returns.
     *
     * A screen that holds something the vault does not have yet hands it to [save] here.
     */
    protected open fun onVaultLocking() {}

    /**
     * Called when the vault locks while this screen is showing.
     *
     * The lock screen is started **before** this one finishes, so there is always
     * an attached Vault screen. Finishing first would drop the presence count to
     * zero for a frame, which is exactly the hand-off race that used to re-lock
     * (or bounce to the launcher) at a moment the user had done nothing wrong.
     */
    protected open fun onVaultLocked() {
        openLockScreen()
        finish()
    }

    /**
     * Brings the vault door to the front, reusing the existing instance.
     *
     * `CLEAR_TOP | SINGLE_TOP` keeps one lock activity in the Vault stack instead
     * of stacking a new one per lock; the flag set is unchanged from the original
     * implementation, only the ordering around `finish()` is now correct.
     */
    protected fun openLockScreen() {
        runCatching {
            startActivity(
                Intent(this, VaultLockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    /**
     * Leaves Vault and returns to the launcher's home screen.
     *
     * Never `finishAffinity()`: Vault shares the launcher's task affinity, so that
     * finished the whole task and left the user on the system home screen - the
     * "the app closed itself" symptom. [HomeLaunch.intent] is the launcher's own
     * HOME intent, kept out of this package so Vault does not depend on the
     * launcher's classes (the dependency runs the other way: the launcher reads
     * hidden apps from the Vault).
     */
    protected fun returnToLauncher() {
        runCatching { HomeLaunch.start(this) }
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (requiresUnlockedVault() && !manager.session.isUnlocked) {
            // Never show a screen whose keys are gone. Start the lock screen first,
            // then leave, so the app is never briefly screen-less.
            openLockScreen()
            finish()
            return
        }
        manager.session.touch()
    }

    /** Lock screens and setup override this; every content screen keeps it true. */
    protected open fun requiresUnlockedVault(): Boolean = true

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) manager.session.touch()
        return super.dispatchTouchEvent(event)
    }

    override fun onDestroy() {
        manager.session.removeListener(sessionListener)
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Back
    // ------------------------------------------------------------------

    private var backAction: (() -> Unit)? = null
    private var backCallback: Any? = null

    /**
     * What the system's Back does while [action] is set. Null closes the screen as usual.
     *
     * Both ways are needed: Android 16 no longer calls [onBackPressed] for an app that
     * targets it, and nothing before Android 13 knows the callback.
     */
    protected fun interceptBack(action: (() -> Unit)?) {
        backAction = action
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback = Back33.replace(this, backCallback, action)
        }
    }

    @Deprecated("Only called before Android 16; see interceptBack().")
    override fun onBackPressed() {
        val action = backAction
        @Suppress("DEPRECATION")
        if (action != null) action() else super.onBackPressed()
    }

    /** On its own, so that older versions never load a class that names the callback. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Back33 {
        fun replace(activity: Activity, previous: Any?, action: (() -> Unit)?): Any? {
            val dispatcher = activity.onBackInvokedDispatcher
            if (previous is OnBackInvokedCallback) dispatcher.unregisterOnBackInvokedCallback(previous)
            if (action == null) return null
            val callback = OnBackInvokedCallback { action() }
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            return callback
        }
    }

    // ------------------------------------------------------------------
    // Import and export (Storage Access Framework)
    // ------------------------------------------------------------------

    final override var isWaitingForPicker = false
        private set

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        // Only pickers are asked for a result here. Set after the call, which throws when
        // there is none; startActivity() comes through here as well, with -1.
        if (requestCode >= 0) isWaitingForPicker = true
    }

    override fun onStart() {
        super.onStart()
        isWaitingForPicker = false
    }

    /**
     * Keeps access to a picked file after this screen is gone.
     *
     * The access that comes with the answer ends with the screen, and a lock closes the
     * screen while the work goes on.
     */
    protected fun keepAccess(uri: Uri, write: Boolean = false) {
        val mode = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        runCatching { contentResolver.takePersistableUriPermission(uri, mode) }
    }

    private fun releaseAccess(uri: Uri) {
        runCatching {
            contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private var pendingExportItem: VaultItem? = null

    /**
     * Explicit export: the user picks the destination, and Vault tells them what
     * that means. Nothing is ever exported without this call.
     */
    protected fun startExport(item: VaultItem) {
        pendingExportItem = item
        android.app.AlertDialog.Builder(this)
            .setTitle("Export a copy?")
            .setMessage(
                "The exported file will be an ordinary file outside the Vault: other apps, galleries " +
                    "and cloud sync can see it from that moment on. The copy inside the Vault stays encrypted."
            )
            .setPositiveButton("Choose location") { _, _ ->
                startActivityForResult(VaultActions.exportPicker(item.mimeType, item.name), VaultActions.BaseRequest.EXPORT)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Opens the system picker to import files; results are encrypted immediately. */
    protected fun startImport(multiple: Boolean = true) {
        runCatching { startActivityForResult(VaultActions.importPicker(multiple), VaultActions.BaseRequest.IMPORT) }
            .onFailure { Toast.makeText(this, "No file manager is available to import from", Toast.LENGTH_LONG).show() }
    }

    /** Called after an import finished, with the number of imported items. */
    protected open fun onImportFinished(count: Int) {}

    /** Called after an export finished. */
    protected open fun onExportFinished(item: VaultItem) {}

    @Deprecated("Platform activity result API; Vault avoids a lifecycle dependency for this.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            pendingExportItem = null
            return
        }
        when (requestCode) {
            VaultActions.BaseRequest.EXPORT -> {
                val item = pendingExportItem ?: return
                val uri = data?.data ?: return
                pendingExportItem = null
                io({ manager.exportTo(item, uri) }) { result ->
                    if (result.isSuccess) {
                        Toast.makeText(this, "Exported a copy of \"${item.name}\"", Toast.LENGTH_LONG).show()
                        onExportFinished(item)
                    } else {
                        Toast.makeText(this, "The export did not finish. The Vault copy is unchanged.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            VaultActions.BaseRequest.IMPORT -> {
                val uris = collectUris(data)
                if (uris.isNotEmpty()) importAll(uris)
            }
        }
    }

    /**
     * Imports a selection as one piece of work: a lock in the middle must not leave out
     * files that the user believes are inside.
     */
    private fun importAll(uris: List<Uri>) {
        // Android 10 and older keep 128 of these per app and then drop the oldest, which
        // is where the backup is written.
        val kept = uris.take(MAX_KEPT_IMPORTS)
        kept.forEach { keepAccess(it) }
        save(NOTHING_IMPORTED, {
            val added = uris.count { uri ->
                runCatching {
                    val described = checkNotNull(VaultActions.describe(this, uri))
                    manager.importUri(described.uri, described.name, described.mimeType)
                }.isSuccess
            }
            kept.forEach { releaseAccess(it) }
            when (val missing = uris.size - added) {
                0 -> Unit
                uris.size -> notice(NOTHING_IMPORTED)
                else -> notice("$missing of ${uris.size} files could not be added to the Vault. Keep the originals.")
            }
            added
        }) { result ->
            val added = result.getOrElse {
                kept.forEach { uri -> releaseAccess(uri) }
                notice(NOTHING_IMPORTED)
                0
            }
            if (added > 0) onImportFinished(added)
        }
    }

    private fun collectUris(data: Intent?): List<Uri> {
        if (data == null) return emptyList()
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it)?.uri }
        }
        return listOfNotNull(data.data)
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Runs [work] on the vault's single background lane and hands the result back
     * on the main thread, unless the activity is already gone.
     */
    protected fun <T> io(work: () -> T, then: (Result<T>) -> Unit) {
        manager.ioExecutor.execute {
            val result = runCatching(work)
            main.post { if (!isFinishing && !isDestroyed) then(result) }
        }
    }

    /**
     * [io] for work that must not be lost: once this returns, a lock no longer stops it.
     *
     * @param failure what to tell the user when it fails after this screen has closed.
     *   Until then [then] hears about it.
     */
    internal fun <T> save(failure: String, work: () -> T, then: (Result<T>) -> Unit) {
        fun deliver(result: Result<T>) {
            main.post {
                when {
                    !isFinishing && !isDestroyed -> then(result)
                    result.isFailure -> notice(failure)
                }
            }
        }
        try {
            manager.accept { deliver(runCatching(work)) }
        } catch (e: VaultLockedException) {
            deliver(Result.failure(e))
        }
    }

    /** Tells the user something whether or not this screen is still there. */
    protected fun notice(message: String) {
        main.post { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
    }

    /** Short, non-sensitive user feedback. Never used for anything private. */
    protected fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    protected fun runOnUiThreadIfAlive(action: () -> Unit) {
        if (isFinishing || isDestroyed) return
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
    }

    protected fun scrollColumn(): LinearLayout = VaultUi.column(this).apply {
        setPadding(
            VaultDesign.dp(this@VaultScreenActivity, VaultDesign.screenMarginHorizontal),
            VaultDesign.dp(this@VaultScreenActivity, VaultDesign.spaceXL),
            VaultDesign.dp(this@VaultScreenActivity, VaultDesign.screenMarginHorizontal),
            VaultDesign.dp(this@VaultScreenActivity, VaultDesign.spaceXXL)
        )
    }

    /** Standard screen chrome: back affordance, title and optional subtitle. */
    protected fun header(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null): LinearLayout =
        VaultUi.column(this).apply {
            setPadding(0, 0, 0, VaultDesign.dp(this@VaultScreenActivity, VaultDesign.spaceMD))
            val top = VaultUi.row(this@VaultScreenActivity)
            if (onBack != null) {
                top.addView(
                    VaultUi.text(
                        this@VaultScreenActivity,
                        "‹",
                        VaultDesign.typeTitleSp + 8f,
                        VaultDesign.colorTextSecondary,
                        VaultUi.Weight.REGULAR
                    ).apply {
                        isClickable = true
                        setPadding(
                            0,
                            0,
                            VaultDesign.dp(this@VaultScreenActivity, VaultDesign.spaceMD),
                            0
                        )
                        setOnClickListener { onBack() }
                    }
                )
            }
            top.addView(
                VaultUi.text(
                    this@VaultScreenActivity,
                    title,
                    VaultDesign.typeDisplayHeroSp - 12f,
                    VaultDesign.colorTextPrimary,
                    VaultUi.Weight.SEMIBOLD
                )
            )
            addView(top)
            if (!subtitle.isNullOrBlank()) {
                addView(VaultUi.caption(this@VaultScreenActivity, subtitle))
            }
        }

    private companion object {
        const val MAX_KEPT_IMPORTS = 100
        const val NOTHING_IMPORTED = "The import did not finish. Nothing was added to the Vault."
    }
}
