package com.lumaos.pro.launcher.controls

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.widgets.music.MusicCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors

/**
 * Owns the Quick Controls reading/writing lifecycle for as long as the shade is
 * open, and nothing longer.
 *
 * Readings happen on one daemon thread and are published on the main thread with
 * a generation check, so a burst of platform events (a Wi-Fi change plus a battery
 * tick plus a media callback) produces one consistent snapshot instead of several
 * partial ones, and a slow binder call can never block a drag. Writes are
 * throttled during a slider drag and always committed on release.
 *
 * Everything is started by [start] and torn down by [stop]. A lightweight volume
 * read while open catches hardware-key changes that lack a public volume broadcast;
 * no polling or observation continues while the shade is closed.
 */
class QuickControlsController(context: Context) {

    private val appContext = context.applicationContext
    private val devices = DeviceControls(context)
    private val media = MediaSessionSource(context)
    private val main = Handler(Looper.getMainLooper())

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "luma-quick-controls").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow(QuickControlsSnapshot.EMPTY)
    val state: StateFlow<QuickControlsSnapshot> = _state

    @Volatile
    private var generation = 0

    @Volatile
    private var running = false

    /** True while this device has a usable flash unit; decides whether the tile exists. */
    @Volatile
    var torchCapable: Boolean = false
        private set

    private var lastBrightnessWrite = 0L
    private val lastVolumeWrites = mutableMapOf<AudioStream, Long>()

    private val refreshPass = Runnable {
        if (!running) return@Runnable
        val stamp = ++generation
        worker.execute {
            val snapshot = read()
            // Only the newest pass may publish; an older result would undo a newer
            // state the user has already seen.
            if (stamp == generation) main.post {
                if (running && stamp == generation) _state.value = snapshot
            }
        }
    }

    // Android exposes no public, reliable stream-volume-changed broadcast. Read
    // only the audio streams while visible; don't re-read all radios or media art.
    private val volumePoll = object : Runnable {
        override fun run() {
            if (!running) return
            val stamp = generation
            worker.execute {
                val volume = devices.volumeState()
                val ring = devices.volumeState(AudioStream.RING)
                val notification = devices.volumeState(AudioStream.NOTIFICATION)
                val alarm = devices.volumeState(AudioStream.ALARM)
                val mode = devices.ringerMode()
                val writeAccess = devices.canWriteSystemSettings()
                val policyAccess = devices.hasNotificationPolicyAccess()
                val mediaAccess = media.hasAccess()
                main.post {
                    if (running && stamp == generation) {
                        val previous = _state.value
                        _state.value = previous.copy(volume = volume, ringVolume = ring,
                            notificationVolume = notification, alarmVolume = alarm, ringerMode = mode,
                            media = previous.media.takeIf { mediaAccess })
                        if (!mediaAccess && previous.media != null) media.refresh()
                        if (previous.canWriteSystemSettings != writeAccess ||
                            previous.hasNotificationPolicyAccess != policyAccess) coalesce()
                    }
                }
            }
            main.postDelayed(this, VOLUME_POLL_MS)
        }
    }

    private fun read(): QuickControlsSnapshot {
        val capable = runCatching { devices.torchCapable() }.getOrElse {
            LumaLog.w("Torch capability could not be read")
            false
        }
        torchCapable = capable
        val session = runCatching { media.snapshot() }.getOrElse {
            LumaLog.w("The media session could not be read")
            null
        }
        return devices.snapshot(session, mediaActive = true)
    }

    fun start() {
        if (running) return
        running = true
        devices.startObserving { coalesce() }
        media.start { coalesce() }
        coalesce()
        main.postDelayed(volumePoll, VOLUME_POLL_MS)
    }

    fun stop() {
        if (!running) return
        running = false
        devices.stopObserving()
        media.stop()
        main.removeCallbacks(refreshPass)
        main.removeCallbacks(volumePoll)
        // Invalidates any read already in flight: its generation no longer matches.
        generation++
    }

    /** Releases the worker thread. Called when the host activity is destroyed. */
    fun shutdown() {
        stop()
        worker.shutdown()
    }

    /** Asks for one fresh snapshot, coalesced with any other pending request. */
    fun refresh() {
        if (running) {
            // Notification access may have changed while Android settings was open.
            // Rebind sessions as well as re-reading device values on resume.
            media.refresh()
            coalesce()
        }
    }

    private fun coalesce() {
        if (!running) return
        main.removeCallbacks(refreshPass)
        main.postDelayed(refreshPass, COALESCE_MS)
    }

    // ── Actions ────────────────────────────────────────────────────────────

    /** Performs a tile's real action and re-reads the device afterwards. */
    fun onTileTap(id: TileId): TileTapOutcome {
        // Read *before* the write: the context-profile automation needs to know
        // what the filter was in order to decide whether it still owns it.
        val filterBefore = if (id == TileId.FOCUS) devices.currentInterruptionFilter() else 0
        val outcome = runCatching { devices.onTileTap(id) }.getOrElse {
            LumaLog.e("A Quick Controls tile action failed", it)
            TileTapOutcome.Unavailable(com.lumaos.pro.launcher.R.string.qc_action_failed)
        }
        if (id == TileId.FOCUS && outcome is TileTapOutcome.Toggled) {
            onDndChangedByUser?.invoke(filterBefore, devices.currentInterruptionFilter())
        }
        coalesce()
        return outcome
    }

    /** The system page behind a tile; used by long press and by restricted taps. */
    fun systemRouteFor(id: TileId): Intent? = when (id) {
        TileId.WIFI -> devices.wifiPanelIntent()
        TileId.MOBILE_DATA -> devices.mobileDataIntent()
        TileId.BLUETOOTH -> devices.bluetoothIntent()
        TileId.AIRPLANE -> devices.airplaneIntent()
        TileId.HOTSPOT -> devices.hotspotIntent()
        TileId.CAST -> devices.castIntent()
        TileId.CAMERA -> devices.cameraIntent()
        TileId.POWER_SAVE -> devices.powerSaveIntent()
        TileId.LOCATION -> devices.locationIntent()
        TileId.NFC -> devices.nfcIntent()
        TileId.TORCH -> null
        TileId.ROTATION_LOCK -> if (devices.canWriteSystemSettings()) devices.displayFallbackIntent() else devices.writeSettingsGrantIntent()
        TileId.FOCUS -> if (devices.hasNotificationPolicyAccess()) soundSettingsIntent() else devices.notificationPolicyIntent()
    }

    /**
     * Brightness from the slider.
     *
     * @return false when Android refused the write; the caller must then restore
     *         the device's real value rather than keep the dragged one.
     */
    fun applyBrightness(fraction: Float, commit: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        if (!commit && now - lastBrightnessWrite < WRITE_THROTTLE_MS) return true
        lastBrightnessWrite = now
        val written = devices.applyBrightness(fraction)
        if (!written) LumaLog.w("Brightness was not applied")
        if (commit) coalesce()
        return written
    }

    fun applyVolume(fraction: Float, commit: Boolean, stream: AudioStream = AudioStream.MEDIA): Boolean {
        val now = SystemClock.uptimeMillis()
        val lastWrite = lastVolumeWrites[stream] ?: 0L
        if (!commit && now - lastWrite < WRITE_THROTTLE_MS) return true
        lastVolumeWrites[stream] = now
        val written = devices.applyVolume(fraction, stream)
        if (commit) coalesce()
        return written
    }

    /**
     * Installed by the host, which owns preferences: reports a user-driven Focus
     * change (previous filter, new filter) so the existing context-profile DND
     * automation can stop claiming ownership of a filter the user chose.
     */
    var onDndChangedByUser: ((previousFilter: Int, newFilter: Int) -> Unit)? = null

    fun mediaCommand(command: MusicCommand): Boolean {
        val ok = media.command(command)
        if (!ok) LumaLog.w("The player refused a transport command")
        coalesce()
        return ok
    }

    fun seekMedia(positionMs: Long, expectedSessionId: Long?): Boolean {
        val sent = media.seekTo(positionMs, expectedSessionId)
        coalesce()
        return sent
    }

    fun mediaArtwork(): Drawable? {
        val bitmap = runCatching { media.artwork() }.getOrNull() ?: return null
        return android.graphics.drawable.BitmapDrawable(appContext.resources, bitmap)
    }

    fun hasNotificationAccess(): Boolean = media.hasAccess()

    fun canWriteSystemSettings(): Boolean = devices.canWriteSystemSettings()

    fun hasNotificationPolicyAccess(): Boolean = devices.hasNotificationPolicyAccess()

    fun writeSettingsIntent(): Intent = devices.writeSettingsGrantIntent()

    fun notificationPolicyIntent(): Intent = devices.notificationPolicyIntent()
    fun cycleRingerMode(): TileTapOutcome {
        val before = devices.currentInterruptionFilter()
        val result = devices.cycleRingerMode()
        val after = devices.currentInterruptionFilter()
        if (before != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN &&
            after != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN && before != after) {
            onDndChangedByUser?.invoke(before, after)
        }
        coalesce()
        return result
    }

    /** Public Android volume UI; device/output selection remains OEM/system owned. */
    fun audioOutputIntent(): Intent = if (android.os.Build.VERSION.SDK_INT >= 29)
        Intent(android.provider.Settings.Panel.ACTION_VOLUME)
    else Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)

    fun soundSettingsIntent(): Intent = Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
    fun displaySettingsIntent(): Intent = devices.displayFallbackIntent()

    /** Android's interruption-filter constants, for the Focus tile's detail line. */
    object Filters {
        const val ALL = android.app.NotificationManager.INTERRUPTION_FILTER_ALL
        const val PRIORITY = android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
    }

    companion object {
        /** Enough to merge a burst of broadcasts, short enough to feel immediate. */
        private const val COALESCE_MS = 90L
        private const val VOLUME_POLL_MS = 2_000L

        /** Slider writes during a drag; the release always writes. */
        private const val WRITE_THROTTLE_MS = 70L
    }
}
