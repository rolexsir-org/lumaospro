package com.lumaos.pro.launcher.robolectric

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.core.LumaApp
import com.lumaos.pro.launcher.widgets.WidgetGlassRenderer
import com.lumaos.pro.launcher.widgets.WidgetHostController
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgetKind
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgetSettings
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgets
import com.lumaos.pro.launcher.widgets.builtin.WeatherData
import com.lumaos.pro.launcher.widgets.builtin.WeatherPlace
import com.lumaos.pro.launcher.widgets.builtin.WeatherRefreshJob
import com.lumaos.pro.launcher.widgets.builtin.WeatherSample
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = LumaApp::class)
class WidgetRenderingRegressionTest {
    private val app get() = ApplicationProvider.getApplicationContext<LumaApp>()
    private val manager get() = AppWidgetManager.getInstance(app)

    private fun size(width: Int, height: Int) = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
    }

    private fun bind(id: Int, kind: BuiltinWidgetKind) {
        shadowOf(manager).addBoundWidget(id, AppWidgetProviderInfo().apply {
            provider = kind.component(app)
            initialLayout = kind.layout
        })
    }

    @Test fun sharedGlassUsesActualAspectRatioAndCachesMoreThanOneInstance() {
        val theme = app.core.themes.theme.value
        val compact = WidgetGlassRenderer.plateBitmap(app, theme, 20f, size(160, 100))
        val expanded = WidgetGlassRenderer.plateBitmap(app, theme, 20f, size(320, 300))
        assertEquals(160, compact.width)
        assertEquals(100, compact.height)
        assertEquals(320, expanded.width)
        assertEquals(300, expanded.height)
        assertSame(compact, WidgetGlassRenderer.plateBitmap(app, theme, 20f, size(160, 100)))
        val huge = WidgetGlassRenderer.plateBitmap(app, theme, 20f, size(2000, 1000))
        assertEquals(512, huge.width)
        assertEquals(256, huge.height)
    }

    @Test fun realBuiltinRenderActionsApplyAtMinimumAndExpandedSizes() {
        for ((index, kind) in BuiltinWidgetKind.entries.withIndex()) {
            val id = index + 1
            bind(id, kind)
            for ((width, height) in listOf(156 to 76, 320 to 280)) {
                manager.updateAppWidgetOptions(id, size(width, height))
                BuiltinWidgets.render(app, kind, intArrayOf(id))
                val view = shadowOf(manager).getViewFor(id)
                assertNotNull("$kind $width x $height", view)
                assertNotNull(view.findViewById<View>(R.id.builtin_widget_plate))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
                if (kind != BuiltinWidgetKind.CLOCK && kind != BuiltinWidgetKind.ANALOG) {
                    assertTrue(view.findViewById<TextView>(R.id.builtin_widget_value).text.isNotBlank())
                }
            }
        }
    }

    @Test fun expiredWeatherCannotRetainAnOldIconWhenRemoteViewsAreReapplied() {
        val id = 44
        val place = WeatherPlace(34.08, 74.79)
        bind(id, BuiltinWidgetKind.WEATHER)
        manager.updateAppWidgetOptions(id, size(320, 180))
        BuiltinWidgetSettings.save(app, id, 20, place)
        val now = System.currentTimeMillis()
        WeatherData.store(app, place, WeatherSample(20.0, 0, now, now))
        BuiltinWidgets.render(app, BuiltinWidgetKind.WEATHER, intArrayOf(id))
        assertEquals(View.VISIBLE, shadowOf(manager).getViewFor(id).findViewById<View>(R.id.builtin_widget_visual).visibility)
        WeatherData.store(app, place, WeatherSample(20.0, 0, now, now - 25 * 60 * 60_000L))
        BuiltinWidgets.render(app, BuiltinWidgetKind.WEATHER, intArrayOf(id))
        val view = shadowOf(manager).getViewFor(id)
        assertEquals(View.GONE, view.findViewById<View>(R.id.builtin_widget_visual).visibility)
        assertEquals(app.getString(R.string.widget_data_unavailable), view.findViewById<TextView>(R.id.builtin_widget_value).text.toString())
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.builtin_widget_source).visibility)
    }

    @Test fun removingAllConfiguredWeatherCancelsPendingNetworkWork() {
        val place = WeatherPlace(34.08, 74.79)
        WeatherData.clear(app)
        BuiltinWidgetSettings.save(app, 10, 20, place)
        WeatherRefreshJob.enqueue(app, intArrayOf(10), reconfigure = true)
        val scheduler = app.getSystemService(android.app.job.JobScheduler::class.java)
        assertTrue(scheduler.allPendingJobs.any { it.service.className == WeatherRefreshJob::class.java.name })
        WeatherRefreshJob.enqueue(app, intArrayOf(), reconfigure = true)
        assertFalse(scheduler.allPendingJobs.any { it.service.className == WeatherRefreshJob::class.java.name })
    }

    @Test fun restoredHostIdsNeverReuseAViewStillBoundToTheOldId() {
        val host = WidgetHostController(app)
        val old = AppWidgetHostView(app)
        val field = WidgetHostController::class.java.getDeclaredField("views").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val cache = field.get(host) as MutableMap<Int, AppWidgetHostView>
        cache[4] = old
        val mapping = host.remapRestoredIds(Intent().apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_OLD_IDS, intArrayOf(4))
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(9))
        })
        assertEquals(mapOf(4 to 9), mapping)
        assertFalse(cache.containsKey(4))
        assertFalse(cache.containsKey(9))
    }

    @Test
    @Config(sdk = [26, 27])
    fun providerResizeMinimumIsHonoredOnOreoToo() {
        val host = WidgetHostController(app)
        val info = AppWidgetProviderInfo().apply {
            minHeight = 200
            minResizeHeight = 300
            resizeMode = AppWidgetProviderInfo.RESIZE_VERTICAL
        }
        assertEquals(3, host.capabilities(info, rowHeightPx = 100).minRows)
    }
}
