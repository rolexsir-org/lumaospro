package com.lumaos.pro.launcher.controls

import android.content.Context
import android.graphics.drawable.Drawable
import android.content.res.ColorStateList
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.launcher.home.ThemedDrawables
import com.lumaos.pro.launcher.launcher.home.Typefaces
import com.lumaos.pro.launcher.motion.LumaHaptics
import com.lumaos.pro.launcher.motion.LumaSpring
import com.lumaos.pro.launcher.motion.MotionPolicy
import com.lumaos.pro.launcher.ui.ThemedUiIcons
import com.lumaos.pro.launcher.ui.glass.GlassViews
import com.lumaos.pro.launcher.ui.theme.ColorMath
import com.lumaos.pro.launcher.ui.theme.GlassColors
import com.lumaos.pro.launcher.ui.theme.GlassPalette
import com.lumaos.pro.launcher.ui.theme.GlassRole
import com.lumaos.pro.launcher.ui.theme.LumaTokens
import com.lumaos.pro.launcher.ui.theme.ResolvedTheme
import com.lumaos.pro.launcher.widgets.music.MusicCommand

/** What the controls section needs from its host. The host owns state and navigation. */
interface QuickControlsHost {
    fun theme(): ResolvedTheme
    fun glassPalette(): GlassPalette
    fun density(): Float
    fun motion(): MotionPolicy
    /** Width available to the panel in dp; drives the tile column count. */
    fun availableWidthDp(): Int
    /** Artwork for the session Android reports, or null. */
    fun mediaArtwork(): Drawable?
    /** True while Android's notification-access grant is in force. */
    fun mediaAccessGranted(): Boolean
    fun onTileTap(id: TileId)
    fun onTileLongPress(id: TileId)
    fun onBrightnessChanged(fraction: Float, commit: Boolean)
    fun onVolumeChanged(fraction: Float, commit: Boolean)
    fun onStreamVolumeChanged(stream: AudioStream, fraction: Float, commit: Boolean)
    fun onToggleSoundMode()
    fun onOpenSoundSettings()
    fun onOpenDisplaySettings()
    fun onOpenAudioOutput()
    fun onMediaCommand(command: MusicCommand)
    fun onMediaSeek(positionMs: Long, sessionId: Long?)
    fun onNeedsWriteSettings()
    fun onNeedsNotificationPolicy()
    fun onNeedsNotificationAccess()
}

/**
 * The Quick Controls section of the LumaOS Pro shade: connectivity tiles,
 * brightness, volume and real media transport.
 *
 * Built in code so every surface, radius, colour and typeface comes from the
 * active Luma Glass material - one design system, not a parallel one for this
 * panel. Geometry is token-driven ([LumaTokens.quickTileHeight], `spaceXS`,
 * `cardPadding`) and the column count comes from
 * [QuickControlsPolicy.tileColumnsFor], so the panel adapts to narrow phones and
 * to wide screens without a second layout.
 *
 * Honesty rules enforced here:
 *  - a tile whose state Android will not report renders neutral with a "system"
 *    marker, never as off;
 *  - a tile that needs a grant shows the device's real state and routes the tap to
 *    the Android screen that grants it;
 *  - a slider Android refuses to let us write stays visible but is not
 *    interactive, with a one-line explanation, so nothing looks operable that is
 *    not;
 *  - media shows only what a real session reports, and a real empty state
 *    otherwise.
 */
class QuickControlsView(
    context: Context,
    private val host: QuickControlsHost
) : LinearLayout(context) {

    private val density = host.density()
    private fun dp(value: Float): Int = (value * density).toInt()

    private val connectivityGroup = LinearLayout(context)
    private val tileGrid = LinearLayout(context)
    private var connectivityExpand: TextView? = null
    private val brightnessRow = SliderRow(context, host, R.string.qc_brightness, R.drawable.ic_rx_brightness, bright = true)
    private val volumeRow = SliderRow(context, host, R.string.qc_volume, R.drawable.ic_rx_volume, bright = false)
    private val mediaCard = LinearLayout(context)
    private val audioDetails = LinearLayout(context)
    private val audioToggle = TextView(context)
    private val ringRow = AudioLevelRow(context, AudioStream.RING, R.string.qc_ring_volume)
    private val notificationRow = AudioLevelRow(context, AudioStream.NOTIFICATION, R.string.qc_notification_volume)
    private val alarmRow = AudioLevelRow(context, AudioStream.ALARM, R.string.qc_alarm_volume)
    private val soundModeButton = TextView(context)
    private val displayButton = TextView(context)
    private val soundSettingsButton = TextView(context)
    private val tiles = LinkedHashMap<TileId, TileView>()

    private var renderedTiles: List<TileId> = emptyList()
    private var renderedColumns = 0
    private var snapshot: QuickControlsSnapshot = QuickControlsSnapshot.EMPTY
    private var connectivityExpanded = false
    private var mediaExpanded = false
    private var seeking = false
    private var progressUpdate: Runnable? = null
    private val sectionLabels = mutableListOf<TextView>()
    private val connectivityLabel = sectionLabel(R.string.qc_connectivity)
    private val levelsLabel = sectionLabel(R.string.qc_levels)
    private val systemLabel = sectionLabel(R.string.qc_system_controls)
    private val levelsRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private var mode = ShadeModePolicy.resolve(ShadeModeState(), System.currentTimeMillis(), context.packageName)

    fun applyMode(presentation: ShadeModePresentation, torchCapable: Boolean) {
        if (mode == presentation) return
        val layoutChanged = mode.sections != presentation.sections || mode.systemPriority != presentation.systemPriority
        mode = presentation
        if (layoutChanged) {
            applySectionOrder()
            update(snapshot, torchCapable)
        }
    }

    private fun orderedTiles(state: QuickControlsSnapshot, torchCapable: Boolean) =
        ShadeModePolicy.tiles(QuickControlsPolicy.tilesFor(state, torchCapable), mode)

    private fun applySectionOrder() {
        val sections = mapOf(
            ShadeControlSection.CONNECTIVITY to listOf(connectivityLabel, connectivityGroup),
            ShadeControlSection.MEDIA to listOf(mediaCard),
            ShadeControlSection.LEVELS to listOf(levelsLabel, levelsRow, audioToggle, audioDetails, displayButton),
            ShadeControlSection.SYSTEM to listOf(systemLabel, tileGrid)
        )
        mode.sections.flatMap { sections.getValue(it) }.forEachIndexed { index, view ->
            if (indexOfChild(view) != index) {
                val params = view.layoutParams
                removeView(view)
                addView(view, index, params)
            }
        }
    }

    init {
        orientation = VERTICAL
        connectivityGroup.orientation = VERTICAL
        connectivityGroup.setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        addView(connectivityLabel)
        addView(connectivityGroup, rowParams(LumaTokens.spaceXXS))
        addView(mediaCard, rowParams(LumaTokens.spaceSM))
        addView(levelsLabel, rowParams(LumaTokens.spaceMD))
        val levels = levelsRow
        levels.addView(brightnessRow, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        levels.addView(volumeRow, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(LumaTokens.spaceXS)
        })
        addView(levels, rowParams(LumaTokens.spaceXXS))
        audioToggle.apply {
            setText(R.string.qc_audio_more)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(LumaTokens.minTouchTarget)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val expand = audioDetails.visibility != View.VISIBLE
                audioDetails.visibility = if (expand) View.VISIBLE else View.GONE
                setText(if (expand) R.string.qc_audio_less else R.string.qc_audio_more)
                LumaHaptics.tap(this)
            }
        }
        addView(audioToggle, rowParams(LumaTokens.spaceXXS))
        audioDetails.orientation = VERTICAL
        audioDetails.visibility = View.GONE
        audioDetails.addView(ringRow)
        audioDetails.addView(notificationRow)
        audioDetails.addView(alarmRow)
        audioDetails.addView(TextView(context).apply {
            setText(R.string.qc_notification_volume_linked)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            tag = "audio-note"
        })
        soundModeButton.apply {
            minHeight = dp(LumaTokens.minTouchTarget)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { host.onToggleSoundMode() }
        }
        audioDetails.addView(soundModeButton)
        soundSettingsButton.apply {
            setText(R.string.qc_open_sound_settings)
            minHeight = dp(LumaTokens.minTouchTarget)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { host.onOpenSoundSettings() }
        }
        audioDetails.addView(soundSettingsButton)
        addView(audioDetails)
        displayButton.apply {
            setText(R.string.qc_display_settings)
            minHeight = dp(LumaTokens.minTouchTarget)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { host.onOpenDisplaySettings() }
        }
        addView(displayButton)
        addView(systemLabel, rowParams(LumaTokens.spaceMD))
        addView(tileGrid, rowParams(LumaTokens.spaceXXS))
    }

    private fun sectionLabel(res: Int): TextView = TextView(context).apply {
        setText(res)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
        includeFontPadding = false
        setPadding(dp(LumaTokens.spaceXXS), 0, 0, 0)
        sectionLabels.add(this)
    }

    private fun rowParams(top: Float) =
        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(top)
        }

    /** Rebuilds tiles and re-applies the material. Called on open and on theme change. */
    fun rebuild(state: QuickControlsSnapshot, torchCapable: Boolean) {
        snapshot = state
        buildTiles(orderedTiles(state, torchCapable))
        applyMaterial()
        bind(state)
    }

    /** Rebuild only when the device's available controls or column count change. */
    fun update(state: QuickControlsSnapshot, torchCapable: Boolean) {
        val ids = orderedTiles(state, torchCapable)
        val columns = QuickControlsPolicy.tileColumnsFor(host.availableWidthDp()).coerceAtLeast(1)
        if (ids != renderedTiles || columns != renderedColumns) rebuild(state, torchCapable)
        else bind(state)
    }

    /** Updates values only; the view tree stays, so nothing re-measures mid-gesture. */
    fun bind(state: QuickControlsSnapshot) {
        snapshot = state
        tiles.forEach { (id, view) -> view.bind(tileState(id, state)) }
        brightnessRow.bind(state.brightness) { host.onNeedsWriteSettings() }
        volumeRow.bind(state.volume) { host.onOpenSoundSettings() }
        ringRow.bind(state.ringVolume)
        notificationRow.bind(state.notificationVolume)
        alarmRow.bind(state.alarmVolume)
        soundModeButton.text = context.getString(R.string.qc_sound_mode_settings, context.getString(when (state.ringerMode) {
            RingerMode.NORMAL -> R.string.qc_sound_mode_normal
            RingerMode.VIBRATE -> R.string.qc_sound_mode_vibrate
            RingerMode.SILENT -> R.string.qc_sound_mode_silent
            null -> R.string.qc_value_unknown
        }))
        if (!seeking) bindMedia(state)
    }

    private fun tileState(id: TileId, state: QuickControlsSnapshot): SwitchState = when (id) {
        TileId.WIFI -> state.wifi
        TileId.MOBILE_DATA -> state.mobileData
        TileId.BLUETOOTH -> state.bluetooth
        TileId.AIRPLANE -> state.airplane
        TileId.HOTSPOT -> state.hotspot
        TileId.TORCH -> state.torch
        TileId.ROTATION_LOCK -> state.rotationLock
        TileId.FOCUS -> state.focus
        TileId.POWER_SAVE -> state.powerSave
        TileId.LOCATION -> state.location
        TileId.NFC -> state.nfc
        // Casting and the camera are destinations, not switches: they never claim
        // an on/off state they cannot know.
        TileId.CAST, TileId.CAMERA -> SwitchState(on = null, capability = Capability.SYSTEM_ROUTE)
    }

    private fun buildTiles(ids: List<TileId>) {
        val columns = QuickControlsPolicy.tileColumnsFor(host.availableWidthDp()).coerceAtLeast(1)
        if (ids == renderedTiles && renderedColumns == columns && tileGrid.childCount > 0) return
        renderedTiles = ids
        renderedColumns = columns
        tiles.clear()
        connectivityGroup.removeAllViews()
        tileGrid.removeAllViews()
        // Two compact rows give all four radios equal space, even on phones.
        val primaryRadios = listOf(TileId.WIFI, TileId.MOBILE_DATA, TileId.BLUETOOTH, TileId.AIRPLANE)
        ids.filter { it in primaryRadios }.chunked(2).forEachIndexed { rowIndex, group ->
            val radioRow = LinearLayout(context).apply { orientation = HORIZONTAL }
            connectivityGroup.addView(radioRow, LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { if (rowIndex > 0) topMargin = dp(LumaTokens.spaceXXS) })
            group.forEachIndexed { index, id ->
                val tile = TileView(context, host, id, compact = true)
                tiles[id] = tile
                radioRow.addView(tile, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(LumaTokens.spaceXXS)
                })
            }
        }
        val extra = LinearLayout(context).apply {
            orientation = HORIZONTAL
            visibility = if (connectivityExpanded) View.VISIBLE else View.GONE
        }
        ids.filter { it == TileId.HOTSPOT }.forEach { id ->
            val tile = TileView(context, host, id, compact = true)
            tiles[id] = tile
            extra.addView(tile, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            extra.addView(View(context), LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(LumaTokens.spaceXXS)
            })
        }
        connectivityGroup.addView(extra, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(LumaTokens.spaceXXS)
        })
        val expand = TextView(context).apply {
            setText(if (connectivityExpanded) R.string.qc_connectivity_less else R.string.qc_connectivity_more)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            setTextColor(host.glassPalette()[GlassRole.SECONDARY].rest.muted)
            typeface = Typefaces.label(host.theme().typography)
            gravity = Gravity.CENTER
            minHeight = dp(LumaTokens.minTouchTarget)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                connectivityExpanded = !connectivityExpanded
                extra.visibility = if (connectivityExpanded) View.VISIBLE else View.GONE
                setText(if (connectivityExpanded) R.string.qc_connectivity_less else R.string.qc_connectivity_more)
                LumaHaptics.tap(this)
            }
        }
        connectivityExpand = expand
        connectivityGroup.addView(expand, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val remaining = ids.filter { it !in primaryRadios && it != TileId.HOTSPOT }
        var row: LinearLayout? = null
        remaining.forEachIndexed { index, id ->
            if (index % columns == 0) {
                val nextRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                tileGrid.addView(
                    nextRow,
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (index > 0) topMargin = dp(LumaTokens.spaceXS)
                    }
                )
                row = nextRow
            }
            val tile = TileView(context, host, id)
            tiles[id] = tile
            row?.addView(
                tile,
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index % columns != 0) marginStart = dp(LumaTokens.spaceXS)
                }
            )
        }
        // A partial last row keeps the column rhythm instead of stretching tiles.
        val remainder = remaining.size % columns
        if (remainder != 0) {
            repeat(columns - remainder) {
                row?.addView(
                    View(context),
                    LayoutParams(0, dp(LumaTokens.quickTileHeight), 1f).apply {
                        marginStart = dp(LumaTokens.spaceXS)
                    }
                )
            }
        }
    }

    private fun applyMaterial() {
        val theme = host.theme()
        val palette = host.glassPalette()
        GlassViews.apply(connectivityGroup, palette[GlassRole.SECONDARY], density, ripple = false,
            radiusOverrideDp = theme.radius(com.lumaos.pro.launcher.ui.theme.RadiusRole.EXTRA_LARGE), wallpaperUnderlay = false)
        connectivityExpand?.let {
            it.setTextColor(palette[GlassRole.SECONDARY].rest.muted)
            it.typeface = Typefaces.label(theme.typography)
        }
        sectionLabels.forEach {
            it.setTextColor(palette[GlassRole.PRIMARY].rest.muted)
            it.typeface = Typefaces.label(theme.typography)
        }
        tiles.values.forEach { it.applyMaterial(theme, palette) }
        brightnessRow.applyMaterial(theme, palette)
        volumeRow.applyMaterial(theme, palette)
        GlassViews.apply(audioDetails, palette[GlassRole.SECONDARY], density, ripple = false, wallpaperUnderlay = false)
        audioDetails.setPadding(dp(LumaTokens.spaceSM), dp(LumaTokens.spaceXXS), dp(LumaTokens.spaceSM), dp(LumaTokens.spaceXXS))
        ringRow.applyMaterial(theme, palette)
        notificationRow.applyMaterial(theme, palette)
        alarmRow.applyMaterial(theme, palette)
        listOf(audioToggle, soundModeButton, soundSettingsButton, displayButton).forEach {
            it.setTextColor(palette[GlassRole.SECONDARY].rest.content)
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
            it.typeface = Typefaces.label(theme.typography)
        }
        audioDetails.findViewWithTag<TextView>("audio-note")?.setTextColor(palette[GlassRole.SECONDARY].rest.muted)
        mediaCard.orientation = VERTICAL
        mediaCard.setPadding(
            dp(LumaTokens.cardPadding), dp(LumaTokens.spaceSM),
            dp(LumaTokens.cardPadding), dp(LumaTokens.spaceSM)
        )
        GlassViews.apply(mediaCard, palette[GlassRole.SECONDARY], density, ripple = false, depth = LumaTokens.depthShade, wallpaperUnderlay = false)
    }

    private fun bindMedia(state: QuickControlsSnapshot) {
        stopProgressUpdates()
        val theme = host.theme()
        val palette = host.glassPalette()
        val colors = palette[GlassRole.SECONDARY].rest
        mediaCard.removeAllViews()
        mediaCard.contentDescription = null // No stale track title after access revocation/session removal.

        val media = state.media.takeIf { host.mediaAccessGranted() }
        if (media == null) {
            val accessGranted = host.mediaAccessGranted()
            val message = TextView(context).apply {
                setText(if (accessGranted) R.string.qc_media_empty else R.string.qc_media_needs_access)
                setTextColor(colors.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
                typeface = Typefaces.body(theme.typography)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(LumaTokens.minTouchTarget * 0.75f)
                setPadding(dp(LumaTokens.spaceXXS), dp(LumaTokens.spaceXXS), dp(LumaTokens.spaceXXS), dp(LumaTokens.spaceXXS))
                if (!accessGranted) {
                    isClickable = true
                    isFocusable = true
                    background = ThemedDrawables.ripple(colors.ripple, null, LumaTokens.radiusSmall * density)
                    contentDescription = context.getString(R.string.qc_media_needs_access)
                    setOnClickListener { host.onNeedsNotificationAccess() }
                }
            }
            mediaCard.addView(message, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val art = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            background = ThemedDrawables.surface(
                ColorMath.withAlpha(colors.content, 0.10f), LumaTokens.radiusSmall * density
            )
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        host.mediaArtwork()?.let { art.setImageDrawable(it) }
        row.addView(art, LayoutParams(dp(ARTWORK_DP), dp(ARTWORK_DP)))

        val textColumn = LinearLayout(context).apply { orientation = VERTICAL }
        (media.appLabel ?: media.packageName)?.takeIf { it.isNotBlank() }?.let { appName ->
            textColumn.addView(TextView(context).apply {
                text = appName
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
                setTextColor(colors.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
                typeface = Typefaces.label(theme.typography)
            })
        }
        textColumn.addView(TextView(context).apply {
            text = media.title ?: context.getString(R.string.qc_media_unknown_title)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(colors.content)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeBodySp)
            typeface = Typefaces.title(theme.typography)
        })
        textColumn.addView(TextView(context).apply {
            text = media.artist.orEmpty()
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            visibility = if (media.artist.isNullOrBlank()) View.GONE else View.VISIBLE
            setTextColor(colors.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
            typeface = Typefaces.body(theme.typography)
        })
        if (media.remotePlayback == true) {
            textColumn.addView(TextView(context).apply {
                setText(R.string.qc_media_remote_playback)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
                setTextColor(colors.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
                typeface = Typefaces.label(theme.typography)
            })
        }
        row.addView(
            textColumn,
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(LumaTokens.spaceSM)
                marginEnd = dp(LumaTokens.spaceXS)
            }
        )

        row.addView(mediaButton(R.drawable.ic_music_previous, R.string.qc_media_previous, media.canSkipPrevious, colors) {
            host.onMediaCommand(MusicCommand.PREVIOUS)
        })
        row.addView(
            mediaButton(
                if (media.playing) R.drawable.ic_music_pause else R.drawable.ic_music_play,
                if (media.playing) R.string.qc_media_pause else R.string.qc_media_play,
                media.canPlayPause, colors
            ) {
                host.onMediaCommand(if (media.playing) MusicCommand.PAUSE else MusicCommand.PLAY)
            }
        )
        row.addView(mediaButton(R.drawable.ic_music_next, R.string.qc_media_next, media.canSkipNext, colors) {
            host.onMediaCommand(MusicCommand.NEXT)
        })

        mediaCard.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        mediaCard.contentDescription = context.getString(
            R.string.qc_media_description, media.title.orEmpty(), media.artist.orEmpty()
        )
        mediaCard.addView(TextView(context).apply {
            setText(when (media.remotePlayback) {
                true -> R.string.qc_output_remote
                false -> R.string.qc_output_local
                null -> R.string.qc_output_unknown
            })
            setTextColor(colors.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
            typeface = Typefaces.label(theme.typography)
            minHeight = dp(LumaTokens.minTouchTarget)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true; isFocusable = true
            setOnClickListener { host.onOpenAudioOutput() }
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (MediaProgress.position(media, SystemClock.elapsedRealtime()) == null) return
        val details = TextView(context).apply {
            setText(if (mediaExpanded) R.string.qc_media_collapse else R.string.qc_media_expand)
            setTextColor(colors.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            typeface = Typefaces.label(theme.typography)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(LumaTokens.minTouchTarget)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                mediaExpanded = !mediaExpanded
                LumaHaptics.tap(this)
                bindMedia(snapshot)
            }
        }
        mediaCard.addView(details)
        if (mediaExpanded) {
            val bar: ProgressBar = if (media.canSeek && media.sessionId != null) {
                SeekBar(context).apply {
                    contentDescription = context.getString(R.string.qc_media_seek)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onStartTrackingTouch(seekBar: SeekBar) {
                            seeking = true
                            seekBar.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                            if (fromUser && !seeking) {
                                val duration = media.durationMs ?: return
                                host.onMediaSeek((duration.toDouble() * progress / 1000).toLong(), media.sessionId)
                            }
                        }
                        override fun onStopTrackingTouch(seekBar: SeekBar) {
                            seekBar.parent?.requestDisallowInterceptTouchEvent(false)
                            seeking = false
                            val duration = media.durationMs ?: return
                            host.onMediaSeek((duration.toDouble() * seekBar.progress / 1000).toLong(), media.sessionId)
                            bindMedia(snapshot)
                        }
                    })
                }
            } else ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            bar.max = 1000
            bar.progressTintList = ColorStateList.valueOf(colors.content)
            bar.progressBackgroundTintList = ColorStateList.valueOf(ColorMath.withAlpha(colors.content, 0.18f))
            mediaCard.addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                if (bar is SeekBar) dp(LumaTokens.minTouchTarget) else dp(6f)))
            val time = TextView(context).apply {
                setTextColor(colors.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
                typeface = Typefaces.label(theme.typography)
                setPadding(0, dp(LumaTokens.spaceXXS), 0, 0)
            }
            mediaCard.addView(time)
            val update = object : Runnable {
                override fun run() {
                    val pos = MediaProgress.position(media, SystemClock.elapsedRealtime()) ?: return
                    val duration = media.durationMs ?: return
                    if (!seeking) bar.progress = (pos.toDouble() / duration * 1000).toInt().coerceIn(0, 1000)
                    val elapsedText = DateUtils.formatElapsedTime(pos / 1000)
                    val totalText = DateUtils.formatElapsedTime(duration / 1000)
                    time.text = context.getString(R.string.qc_media_progress, elapsedText, totalText)
                    if (isShown && media.playing && media.playbackSpeed == 1f && media.positionUpdatedAtMs > 0L && pos < duration) {
                        postDelayed(this, 1000L)
                    }
                }
            }
            progressUpdate = update
            update.run()
        }
    }

    private fun stopProgressUpdates() {
        progressUpdate?.let { removeCallbacks(it) }
        progressUpdate = null
    }

    fun onShadeClosed() { stopProgressUpdates(); seeking = false }

    override fun onDetachedFromWindow() {
        stopProgressUpdates()
        seeking = false
        super.onDetachedFromWindow()
    }

    private fun mediaButton(
        iconRes: Int,
        descriptionRes: Int,
        enabled: Boolean,
        colors: GlassColors,
        onClick: () -> Unit
    ): ImageButton = ImageButton(context).apply {
        setImageDrawable(tinted(iconRes, colors.content))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(LumaTokens.spaceSM), dp(LumaTokens.spaceSM), dp(LumaTokens.spaceSM), dp(LumaTokens.spaceSM))
        contentDescription = context.getString(descriptionRes)
        background = ThemedDrawables.ripple(colors.ripple, null, LumaTokens.radiusFull * density)
        isEnabled = enabled
        isClickable = enabled
        isFocusable = enabled
        alpha = if (enabled) 1f else DISABLED_ALPHA
        setOnClickListener {
            LumaHaptics.tap(this)
            onClick()
        }
    }

    private fun tinted(res: Int, color: Int): Drawable? =
        ThemedUiIcons.drawable(context, res, host.theme().id)?.also { it.setTint(color) }

    /**
     * One glass tile: glyph, label, truthful state.
     *
     * A [FrameLayout] so the "on" accent fill can sit between the Luma Glass
     * background (which keeps its wallpaper adaptation) and the content, instead
     * of replacing the material with a flat colour.
     */
    inner class TileView(
        context: Context,
        private val host: QuickControlsHost,
        private val id: TileId,
        private val compact: Boolean = false
    ) : FrameLayout(context) {

        private val activeFill = View(context)
        private val content = LinearLayout(context)
        private val icon = ImageView(context)
        private val label = TextView(context)
        private val secondary = TextView(context)
        private val marker = ImageView(context)
        private var state: SwitchState = SwitchState.UNKNOWN
        private var radiusPx = 0f

        init {
            minimumHeight = dp(LumaTokens.quickTileHeight)
            isClickable = true
            isFocusable = true

            content.orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            content.gravity = Gravity.CENTER_VERTICAL or (if (compact) Gravity.START else Gravity.CENTER_HORIZONTAL)
            content.setPadding(dp(LumaTokens.spaceXS), dp(LumaTokens.spaceXS),
                dp(LumaTokens.spaceXS), dp(LumaTokens.spaceXS))
            content.minimumHeight = dp(LumaTokens.quickTileHeight)
            content.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO

            icon.layoutParams = LinearLayout.LayoutParams(dp(BADGE_DP), dp(BADGE_DP))
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            val badgeInset = dp((BADGE_DP - LumaTokens.iconAction) / 2f)
            icon.setPadding(badgeInset, badgeInset, badgeInset, badgeInset)
            icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            content.addView(icon)

            label.maxLines = 1
            label.ellipsize = android.text.TextUtils.TruncateAt.END
            label.includeFontPadding = false
            marker.scaleType = ImageView.ScaleType.FIT_CENTER
            marker.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            marker.visibility = View.GONE
            if (compact) {
                val textColumn = LinearLayout(context).apply { orientation = VERTICAL }
                label.gravity = Gravity.START
                textColumn.addView(label, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                secondary.maxLines = 1
                secondary.ellipsize = android.text.TextUtils.TruncateAt.END
                secondary.includeFontPadding = false
                textColumn.addView(secondary)
                content.addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(LumaTokens.spaceXS)
                    marginEnd = dp(LumaTokens.spaceXXS)
                })
                content.addView(marker, LinearLayout.LayoutParams(dp(MARKER_DP), dp(MARKER_DP)))
            } else {
                label.gravity = Gravity.CENTER
                content.addView(label, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(LumaTokens.spaceXXS) })
                content.addView(marker, LinearLayout.LayoutParams(dp(MARKER_DP), dp(MARKER_DP)).apply {
                    topMargin = dp(2f)
                })
            }

            // This is decoration, not content. MATCH_PARENT under WRAP_CONTENT
            // can consume the entire AT_MOST height during FrameLayout's first pass.
            activeFill.layoutParams = LayoutParams(0, 0)
            activeFill.alpha = 0f
            activeFill.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(activeFill)
            addView(content, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            activeFill.layout(0, 0, right - left, bottom - top)
        }

        fun applyMaterial(theme: ResolvedTheme, palette: GlassPalette) {
            val spec = palette[GlassRole.SETTINGS_CONTROL]
            // The theme's authored LARGE corner, so tiles match every other card.
            val radiusDp = theme.radius(com.lumaos.pro.launcher.ui.theme.RadiusRole.LARGE)
            radiusPx = radiusDp * density
            GlassViews.apply(this, spec, density, ripple = true, radiusOverrideDp = radiusDp, wallpaperUnderlay = false)
            label.text = context.getString(labelRes(id))
            label.typeface = Typefaces.label(theme.typography)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) LumaTokens.typeCaptionSp else LumaTokens.typeMicroSp)
            secondary.typeface = Typefaces.body(theme.typography)
            secondary.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            bind(state)
        }

        fun bind(next: SwitchState) {
            state = next
            val theme = host.theme()
            val spec = host.glassPalette()[GlassRole.SETTINGS_CONTROL]
            val colors = spec.rest
            val active = next.on == true
            val unavailable = next.capability == Capability.UNAVAILABLE

            // The material's own selected state stays responsible for the subtle
            // tint; the accent fill is what makes "on" unmistakable.
            isSelected = active
            activeFill.background = ThemedDrawables.surface(ColorMath.opaque(theme.colors.accent), radiusPx)
            val targetAlpha = if (active) 1f else 0f
            if (activeFill.alpha != targetAlpha) {
                LumaSpring.animate(activeFill, LumaSpring.Property.ALPHA, targetAlpha, motion = host.motion())
            }

            val contentColor = if (active) theme.colors.onAccent else colors.content
            icon.setImageDrawable(tinted(iconRes(id), contentColor))
            icon.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(
                    if (active) ColorMath.withAlpha(ColorMath.opaque(theme.colors.onAccent), 0.16f)
                    else ColorMath.withAlpha(ColorMath.opaque(colors.content), if (theme.isDark) 0.09f else 0.06f)
                )
            }
            icon.alpha = if (unavailable) DISABLED_ALPHA else 1f
            label.setTextColor(contentColor)
            if (compact) {
                val detailText = next.detail ?: context.getString(when {
                    unavailable -> R.string.qc_state_unavailable
                    next.on == true -> R.string.qc_state_on
                    next.on == false -> R.string.qc_state_off
                    else -> R.string.qc_state_system_managed
                })
                secondary.text = detailText
                secondary.visibility = if (detailText.isBlank()) View.GONE else View.VISIBLE
                secondary.setTextColor(ColorMath.withAlpha(contentColor, 0.75f))
            }
            label.alpha = when {
                unavailable -> DISABLED_ALPHA
                next.on == null -> LumaTokens.typeMicroAlpha + 0.2f
                else -> 1f
            }

            val markerRes = when (next.capability) {
                Capability.SYSTEM_ROUTE -> R.drawable.ic_rx_chevron_right
                Capability.NEEDS_GRANT -> R.drawable.ic_rx_lock
                Capability.UNAVAILABLE -> R.drawable.ic_rx_info
                Capability.DIRECT -> null
            }
            if (markerRes == null) {
                marker.visibility = View.GONE
            } else {
                marker.visibility = View.VISIBLE
                marker.setImageDrawable(tinted(markerRes, ColorMath.withAlpha(contentColor, 0.75f)))
            }

            contentDescription = describe(next)
            setOnClickListener {
                LumaHaptics.tap(this)
                host.onTileTap(id)
            }
            // Long press goes straight to the system page behind the tile, the way
            // Android's own Quick Settings does: a second, intentional route.
            setOnLongClickListener {
                LumaHaptics.longPress(this)
                host.onTileLongPress(id)
                true
            }
        }

        private fun describe(next: SwitchState): String {
            val name = context.getString(labelRes(id))
            val stateText = when {
                next.capability == Capability.UNAVAILABLE -> context.getString(R.string.qc_state_unavailable)
                next.on == null -> context.getString(R.string.qc_state_system_managed)
                next.on == true -> context.getString(R.string.qc_state_on)
                else -> context.getString(R.string.qc_state_off)
            }
            val route = when (next.capability) {
                Capability.SYSTEM_ROUTE -> context.getString(R.string.qc_state_opens_system)
                Capability.NEEDS_GRANT -> context.getString(R.string.qc_state_needs_grant)
                Capability.DIRECT, Capability.UNAVAILABLE -> null
            }
            return listOfNotNull(name, stateText, next.detail, route).joinToString(", ")
        }
    }

    /** Expanded sound controls use the same device snapshot and slider interaction. */
    inner class AudioLevelRow(context: Context, private val stream: AudioStream, labelRes: Int) : LinearLayout(context) {
        private val label = TextView(context)
        private val slider = GlassSlider(context)
        private val value = TextView(context)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(LumaTokens.minTouchTarget)
            label.setText(labelRes)
            label.maxLines = 1
            label.ellipsize = android.text.TextUtils.TruncateAt.END
            addView(label, LayoutParams(dp(94f), ViewGroup.LayoutParams.WRAP_CONTENT))
            slider.contentDescription = context.getString(labelRes)
            addView(slider, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            value.gravity = Gravity.END
            value.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(value, LayoutParams(dp(44f), ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun applyMaterial(theme: ResolvedTheme, palette: GlassPalette) {
            val colors = palette[GlassRole.SECONDARY].rest
            label.setTextColor(colors.content)
            value.setTextColor(colors.content)
            label.typeface = Typefaces.label(theme.typography)
            value.typeface = Typefaces.label(theme.typography)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            val material = GlassSlider.material(colors.content, theme.colors.accent, theme.isDark)
            slider.setMaterial(material.track, material.fill, material.rim, material.thumb, material.thumbRim)
        }

        fun bind(state: SliderState) {
            slider.interactive = state.capability == Capability.DIRECT && state.max > state.min
            slider.setValueSilently(state.fraction)
            value.text = if (state.max > state.min) context.getString(R.string.qc_value_percent, (slider.value() * 100).toInt())
                else context.getString(R.string.qc_value_unknown)
            slider.onValueChanged = if (slider.interactive) { fraction, _ ->
                value.text = context.getString(R.string.qc_value_percent, (fraction * 100).toInt())
                host.onStreamVolumeChanged(stream, fraction, false)
            } else null
            slider.onCommit = if (slider.interactive) { fraction -> host.onStreamVolumeChanged(stream, fraction, true) } else null
            slider.setOnClickListener(if (slider.interactive) null else View.OnClickListener { host.onOpenSoundSettings() })
        }
    }

    /** Icon + glass slider on one row, with a caption for a restricted state. */
    inner class SliderRow(
        context: Context,
        private val host: QuickControlsHost,
        private val labelRes: Int,
        private val iconRes: Int,
        private val bright: Boolean
    ) : LinearLayout(context) {

        private val icon = ImageView(context)
        val slider = GlassSlider(context, vertical = false)
        private val caption = TextView(context)
        private val value = TextView(context)

        init {
            orientation = VERTICAL
            icon.layoutParams = LinearLayout.LayoutParams(dp(LumaTokens.iconInline + 2f), dp(LumaTokens.iconInline + 2f))
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO

            val titleRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(24f)
            }
            titleRow.addView(icon)
            val title = TextView(context).apply {
                setText(labelRes)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeCaptionSp)
                includeFontPadding = false
            }
            titleRow.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(LumaTokens.spaceXS)
            })
            value.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            value.includeFontPadding = false
            value.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            titleRow.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(titleRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34f)).apply {
                topMargin = dp(LumaTokens.spaceXXS)
            })
            // Keep the label tied to the same palette as the rest of this module.
            title.tag = "level-title"

            caption.visibility = View.GONE
            caption.maxLines = 2
            caption.includeFontPadding = false
            addView(caption, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
            })
        }

        fun applyMaterial(theme: ResolvedTheme, palette: GlassPalette) {
            val spec = palette[GlassRole.SECONDARY]
            GlassViews.apply(this, spec, density, ripple = false, depth = LumaTokens.depthShade, wallpaperUnderlay = false)
            setPadding(dp(LumaTokens.spaceSM), dp(LumaTokens.spaceXS), dp(LumaTokens.spaceSM), dp(LumaTokens.spaceXS))
            icon.setImageDrawable(tinted(iconRes, spec.rest.content))
            findViewWithTag<TextView>("level-title")?.apply {
                setTextColor(spec.rest.content)
                typeface = Typefaces.label(theme.typography)
            }
            slider.contentDescription = context.getString(labelRes)
            val material = GlassSlider.material(spec.rest.content, theme.colors.accent, theme.isDark)
            slider.setMaterial(material.track, ColorMath.withAlpha(theme.colors.accent, 0.85f), material.rim, material.thumb, material.thumbRim)
            value.setTextColor(spec.rest.content)
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            value.typeface = Typefaces.label(theme.typography)
            caption.setTextColor(spec.rest.muted)
            caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, LumaTokens.typeMicroSp)
            caption.typeface = Typefaces.label(theme.typography)
            caption.setPadding(0, dp(LumaTokens.spaceXXS), 0, 0)
        }

        /**
         * @param onRestricted invoked when the user drags or taps a slider Android
         *        will not let LumaOS Pro write; the host opens the real grant screen.
         */
        fun bind(state: SliderState, onRestricted: (() -> Unit)?) {
            val writable = state.capability == Capability.DIRECT && state.max > state.min
            slider.interactive = writable
            if (writable) {
                slider.setOnClickListener(null)
                slider.onValueChanged = { fraction, _ -> emit(fraction, commit = false) }
                slider.onCommit = { fraction -> emit(fraction, commit = true) }
            } else {
                slider.onValueChanged = null
                slider.onCommit = null
                slider.setOnClickListener { onRestricted?.invoke() }
            }
            slider.setValueSilently(state.fraction)
            if (state.max > state.min) showValue(slider.value())
            else value.setText(R.string.qc_value_unknown)

            val captionText = when {
                state.capability == Capability.NEEDS_GRANT -> context.getString(
                    if (bright) R.string.qc_brightness_needs_grant else R.string.qc_slider_needs_grant
                )
                state.max <= state.min -> context.getString(R.string.qc_state_unavailable)
                state.capability == Capability.SYSTEM_ROUTE -> context.getString(R.string.qc_volume_managed)
                state.automatic -> context.getString(R.string.qc_brightness_automatic)
                else -> null
            }
            caption.visibility = if (captionText == null) View.GONE else View.VISIBLE
            captionText?.let { caption.text = it }
        }

        private fun showValue(fraction: Float) {
            value.text = context.getString(R.string.qc_value_percent, (fraction * 100).toInt())
        }

        private fun emit(fraction: Float, commit: Boolean) {
            showValue(fraction)
            if (bright) host.onBrightnessChanged(fraction, commit) else host.onVolumeChanged(fraction, commit)
        }
    }

    companion object {
        private const val ARTWORK_DP = 44f
        private const val MARKER_DP = 12f
        private const val BADGE_DP = 36f
        private const val DISABLED_ALPHA = 0.4f

        fun labelRes(id: TileId): Int = when (id) {
            TileId.WIFI -> R.string.qc_tile_wifi
            TileId.MOBILE_DATA -> R.string.qc_tile_mobile_data
            TileId.BLUETOOTH -> R.string.qc_tile_bluetooth
            TileId.AIRPLANE -> R.string.qc_tile_airplane
            TileId.HOTSPOT -> R.string.qc_tile_hotspot
            TileId.TORCH -> R.string.qc_tile_torch
            TileId.ROTATION_LOCK -> R.string.qc_tile_rotation
            TileId.FOCUS -> R.string.qc_tile_focus
            TileId.CAST -> R.string.qc_tile_cast
            TileId.CAMERA -> R.string.qc_tile_camera
            TileId.POWER_SAVE -> R.string.qc_tile_power_save
            TileId.LOCATION -> R.string.qc_tile_location
            TileId.NFC -> R.string.qc_tile_nfc
        }

        fun iconRes(id: TileId): Int = when (id) {
            TileId.WIFI -> R.drawable.ic_rx_wifi
            TileId.MOBILE_DATA -> R.drawable.ic_rx_mobile_data
            TileId.BLUETOOTH -> R.drawable.ic_rx_bluetooth
            TileId.AIRPLANE -> R.drawable.ic_rx_airplane
            TileId.HOTSPOT -> R.drawable.ic_rx_hotspot
            TileId.TORCH -> R.drawable.ic_rx_torch
            TileId.ROTATION_LOCK -> R.drawable.ic_rx_rotation
            TileId.FOCUS -> R.drawable.ic_rx_focus
            TileId.CAST -> R.drawable.ic_rx_cast
            TileId.CAMERA -> R.drawable.ic_rx_camera
            TileId.POWER_SAVE -> R.drawable.ic_rx_battery_save
            TileId.LOCATION -> R.drawable.ic_rx_location
            TileId.NFC -> R.drawable.ic_rx_nfc
        }
    }
}
