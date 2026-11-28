package com.lumaos.pro.launcher.controls

import android.app.AppOpsManager
import android.app.NotificationManager
import android.os.Process
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.lumaos.pro.launcher.widgets.music.MusicCommand
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ControlDenialTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `write settings denial cannot claim brightness or rotation changed`() {
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS, Process.myUid(), context.packageName, AppOpsManager.MODE_ERRORED)
        val devices = DeviceControls(context)
        assertFalse(Settings.System.canWrite(context))
        assertFalse(devices.applyBrightness(0.5f))
        assertFalse(devices.applyRotationLock(true))
    }

    @Test fun `notification access denial exposes no session art seek or transport`() {
        shadowOf(context.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(ComponentNames.listener(context), false)
        val source = MediaSessionSource(context)
        try {
            source.start { }
            assertFalse(source.hasAccess())
            assertNull(source.snapshot())
            assertNull(source.artwork())
            assertFalse(source.command(MusicCommand.PLAY))
            assertFalse(source.command(MusicCommand.PAUSE))
            assertFalse(source.seekTo(1_000L, 1L))
        } finally {
            source.stop()
        }
        source.refresh() // Late destruction/refresh after close must not bind again.
        assertNull(source.snapshot())
    }

    @Test fun `hotspot route uses wireless settings not the unrelated internet panel`() {
        val intent = DeviceControls(context).hotspotIntent()
        assertEquals(Settings.ACTION_WIRELESS_SETTINGS, intent.action)
    }
}
