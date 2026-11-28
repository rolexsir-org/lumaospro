package com.lumaos.pro.launcher.controls

import com.lumaos.pro.launcher.context.ContextEngine
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.FocusEnforcement
import com.lumaos.pro.launcher.context.FocusSafety
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.notifications.NotificationCardModel
import com.lumaos.pro.launcher.notifications.NotificationPolicy

/** A projection of ONE DataStore transaction, not another mode manager or store. */
data class ShadeModeState(
    val profile: ContextProfile = ContextProfile.PERSONAL,
    val profileSince: Long? = null,
    val focusEnabled: Boolean = false,
    val focusSince: Long? = null,
    val unlockProfile: ContextProfile? = null,
    val unlockUntil: Long = 0,
    val unlockMinutes: Int = 5,
    val manualUntil: Long? = null,
    val dndRequested: Boolean = false,
    val pinned: List<ComponentKey> = emptyList(),
    val hidden: Set<ComponentKey> = emptySet(),
    val restricted: Set<ComponentKey> = emptySet(),
    val notificationPriority: Set<String> = emptySet()
)

enum class ShadeControlSection { CONNECTIVITY, SYSTEM, LEVELS, MEDIA }
enum class ShadeTool { TIMER, ALARMS, NONE }
enum class ShadeShortcut { VAULT, FOCUS_PROTECTION, CUSTOMIZE, WALLPAPER }

data class ShadeModePresentation(
    val state: ShadeModeState,
    val focusSupported: Boolean,
    val focusActive: Boolean,
    val paused: Boolean,
    val elapsedMillis: Long?,
    val sections: List<ShadeControlSection>,
    val systemPriority: List<TileId>,
    val tool: ShadeTool,
    val shortcuts: List<ShadeShortcut>,
    val apps: List<ComponentKey>
)

/** Pure, deterministic presentation policy. Never writes a radio, volume, DND or permission. */
object ShadeModePolicy {
    fun resolve(state: ShadeModeState, now: Long, ownPackage: String): ShadeModePresentation {
        val focus = ContextEngine.focusActive(state.profile, state.focusEnabled)
        val paused = focus && FocusEnforcement.unlockActive(state.profile, state.unlockProfile, state.unlockUntil, now)
        val since = if (focus) {
            val a = state.profileSince
            val b = state.focusSince
            if (a == null || b == null) null else maxOf(a, b)
        } else state.profileSince
        // Legacy installs and a wall clock moved backwards do not get invented session times.
        val elapsed = since?.takeIf { it > 0 && it <= now }?.let { now - it }
        val sections = when (state.profile) {
            ContextProfile.WORK, ContextProfile.STUDY -> listOf(ShadeControlSection.CONNECTIVITY,
                ShadeControlSection.SYSTEM, ShadeControlSection.LEVELS, ShadeControlSection.MEDIA)
            ContextProfile.SLEEP -> listOf(ShadeControlSection.CONNECTIVITY, ShadeControlSection.LEVELS,
                ShadeControlSection.SYSTEM, ShadeControlSection.MEDIA)
            ContextProfile.PERSONAL -> listOf(ShadeControlSection.CONNECTIVITY, ShadeControlSection.MEDIA,
                ShadeControlSection.LEVELS, ShadeControlSection.SYSTEM)
        }
        val priorities = when (state.profile) {
            ContextProfile.WORK -> listOf(TileId.FOCUS, TileId.LOCATION, TileId.ROTATION_LOCK)
            ContextProfile.STUDY -> listOf(TileId.FOCUS, TileId.ROTATION_LOCK, TileId.TORCH)
            ContextProfile.SLEEP -> listOf(TileId.FOCUS, TileId.POWER_SAVE, TileId.ROTATION_LOCK)
            ContextProfile.PERSONAL -> emptyList()
        }
        val first = if (state.profile in ContextEngine.FOCUS_PROFILES) ShadeShortcut.FOCUS_PROTECTION else ShadeShortcut.VAULT
        val shortcuts = listOf(first) + ShadeShortcut.entries.filter { it != first }
        val apps = state.pinned.distinct().filter { key ->
            key !in state.hidden && (!focus || paused || key !in state.restricted ||
                FocusSafety.isProtected(key.packageName, ownPackage))
        }.take(3)
        return ShadeModePresentation(state, state.profile in ContextEngine.FOCUS_PROFILES, focus, paused, elapsed,
            sections, priorities, when (state.profile) {
                ContextProfile.STUDY -> ShadeTool.TIMER
                ContextProfile.SLEEP -> ShadeTool.ALARMS
                else -> ShadeTool.NONE
            }, shortcuts, apps)
    }

    /** Preserve the five connectivity controls and the exact available control set, without duplicates. */
    fun tiles(available: List<TileId>, presentation: ShadeModePresentation): List<TileId> {
        val connectivity = available.filter { it in CONNECTIVITY }
        val system = available.filter { it !in CONNECTIVITY }.distinct()
        return connectivity.distinct() + presentation.systemPriority.filter { it in system } +
            system.filter { it !in presentation.systemPriority }
    }

    /** Presentation only: emergency/ongoing first, explicit exceptions next. No card is muted/dismissed. */
    fun notifications(cards: List<NotificationCardModel>, state: ShadeModeState): List<NotificationCardModel> =
        cards.sortedWith(compareByDescending<NotificationCardModel> {
            it.category in setOf("call", "alarm", "emergency")
        }.thenByDescending { it.ongoing }
            .thenByDescending { it.packageName in state.notificationPriority }
            .thenByDescending { state.profile == ContextProfile.WORK && it.conversation }
            .thenByDescending { it.postedAtMillis })
            .take(NotificationPolicy.MAX_CARDS)

    private val CONNECTIVITY = setOf(TileId.WIFI, TileId.MOBILE_DATA, TileId.BLUETOOTH, TileId.AIRPLANE, TileId.HOTSPOT)
}
