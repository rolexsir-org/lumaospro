package com.lumaos.pro.launcher.controls

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.launcher.home.LumaShade
import com.lumaos.pro.launcher.motion.MotionPolicy
import com.lumaos.pro.launcher.ui.theme.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ShadeLifecycleTest {
    @Test fun `open mode transitions close and recreation own exactly one collector`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = FrameLayout(context)
        val modes = MutableStateFlow(ShadeModeState(ContextProfile.WORK))
        val theme = ThemeEngine.resolve(ThemeSettings(), ThemeEnvironment(true, 720))
        var collectors = 0
        var focusActions = 0
        val host = object : LumaShade.Host {
            override fun theme() = theme
            override fun glassPalette() = GlassMaterials.palette(theme, GlassCapabilities.DEFAULT)
            override fun motion() = MotionPolicy.DEFAULT
            override fun topInsetPx() = 0
            override fun bottomInsetPx() = 0
            override fun leftInsetPx() = 0
            override fun rightInsetPx() = 0
            override fun availableWidthDp() = 320
            override fun onDepthProgress(progress: Float) = Unit
            override fun onOpenSettings() = Unit
            override fun onOpenStudio() = Unit
            override fun onOpenVault() = Unit
            override fun onOpenFocusProtection() = Unit
            override fun onOpenWallpaperStudio() = Unit
            override fun modeState() = modes.onStart { collectors++ }.onCompletion { collectors-- }
            override suspend fun onSelectMode(profile: ContextProfile?) = Unit
            override suspend fun onSetFocus(profile: ContextProfile, expected: Boolean, enabled: Boolean): Boolean {
                focusActions++
                return false
            }
            override suspend fun onPauseFocus(profile: ContextProfile, expectedUnlockUntil: Long, pause: Boolean) = false
            override fun onOpenContextApp(key: ComponentKey) = Unit
            override fun contextAppLabel(key: ComponentKey): String? = null
            override fun showMessage(message: String) = Unit
            override fun appLabel(packageName: String): String? = null
            override fun appIcon(packageName: String): Drawable? = null
            override fun onNotificationLaunched() = Unit
            override fun onDndChangedByUser(previousFilter: Int, newFilter: Int) = Unit
        }
        var shade = LumaShade(context, root, backgroundScope, host)
        try {
            shade.open(); shade.open()
            runCurrent()
            assertEquals(1, collectors)
            val title = root.findViewById<TextView>(R.id.shade_mode_title)
            assertEquals("Work", title.text.toString())
            val focus = root.findViewById<TextView>(R.id.shade_focus_toggle)
            focus.performClick(); focus.performClick()
            runCurrent()
            assertEquals("Rapid taps must coalesce while the first write is queued", 1, focusActions)
            for (profile in ContextProfile.entries) {
                modes.value = ShadeModeState(profile, focusEnabled = true)
                runCurrent()
                assertTrue(title.text.toString().startsWith(profile.title))
                assertEquals(1, collectors)
            }
            shade.dismissImmediately()
            runCurrent()
            assertEquals(0, collectors)
            modes.value = ShadeModeState(ContextProfile.STUDY)
            runCurrent()
            assertTrue("Closed view must not observe", title.text.toString().startsWith("Sleep"))
            shade.open()
            runCurrent()
            assertEquals("Study", title.text.toString())
            assertEquals(1, collectors)
            shade.shutdown()
            runCurrent()
            assertEquals(0, collectors)
            assertEquals(0, root.childCount)
            // Recreated views start from the same authoritative flow, not a saved UI mode.
            shade = LumaShade(context, root, backgroundScope, host)
            shade.open()
            runCurrent()
            assertEquals("Study", root.findViewById<TextView>(R.id.shade_mode_title).text.toString())
            assertEquals(1, collectors)
        } finally {
            shade.shutdown()
            runCurrent()
        }
        assertEquals(0, collectors)
    }
}
