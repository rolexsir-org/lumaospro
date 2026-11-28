package com.lumaos.pro.launcher.robolectric

import android.Manifest
import android.app.Application
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Process
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.test.core.app.ApplicationProvider
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.widgets.builtin.BuiltinWidgetData
import com.lumaos.pro.launcher.widgets.builtin.ForegroundTime
import com.lumaos.pro.launcher.widgets.builtin.ScreenTime
import com.lumaos.pro.launcher.widgets.builtin.WeatherData
import com.lumaos.pro.launcher.widgets.builtin.WeatherPlace
import com.lumaos.pro.launcher.widgets.builtin.WeatherSample
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WidgetDataRegressionTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun forecastUsesObservationAgeRatherThanDownloadAge() {
        val now = 1_700_000_000_000L
        val old = WeatherSample(11.0, 3, now, now - 2 * 60 * 60_000L)
        assertFalse(WeatherData.fresh(old, now))
        assertTrue(WeatherData.fresh(old.copy(observedAt = now - 15 * 60_000), now))
        assertFalse(WeatherData.fresh(old.copy(observedAt = now, fetchedAt = now + 1), now))
        assertFalse(WeatherData.fresh(old.copy(observedAt = now + 6 * 60_000), now))
    }

    @Test fun forecastRejectsMissingInvalidAndOutdatedObservations() {
        val now = 1_700_000_000_000L
        for (current in listOf(
            """{"temperature_2m":10,"weather_code":3}""",
            """{"temperature_2m":null,"weather_code":3,"time":1700000000}""",
            """{"temperature_2m":10,"weather_code":999,"time":1700000000}""",
            """{"temperature_2m":10,"weather_code":3,"time":1699800000}""",
            """{"temperature_2m":10,"weather_code":3,"time":1700010000}"""
        )) {
            assertThrows(org.json.JSONException::class.java) { WeatherData.parse("""{"current":$current}""", now) }
        }
    }

    @Test fun weatherCacheDoesNotConfuseNoDataStaleAndFailedUpdates() {
        val place = WeatherPlace(34.08, 74.79)
        WeatherData.clear(app)
        assertEquals(app.getString(R.string.widget_weather_configure), WeatherData.reading(app, null).value)
        assertNull(WeatherData.reading(app, place).weatherCode)
        val now = System.currentTimeMillis()
        WeatherData.store(app, place, WeatherSample(12.5, 3, now, now - 2 * 60 * 60_000L))
        assertFalse(WeatherData.isFresh(app, place))
        assertEquals(3, WeatherData.reading(app, place).weatherCode)
        // Failure must not erase the last real observation or fabricate a new one.
        WeatherData.failed(app, place)
        assertEquals(3, WeatherData.reading(app, place).weatherCode)
        WeatherData.store(app, place, WeatherSample(12.5, 3, now, now - 25 * 60 * 60_000L))
        assertNull(WeatherData.reading(app, place).weatherCode)
    }

    @Test fun foregroundIntervalsClipMidnightAndDoNotDoubleCountPlayerChanges() {
        val timer = ForegroundTime(100, 300)
        assertNull(timer.total())
        timer.record(70, "one", true)
        timer.record(140, "two", true)
        timer.record(150, "one", false) // Late background from the previous app.
        timer.record(200, "two", false)
        timer.record(220, "three", true)
        timer.record(400, "three", false) // Following day cannot close this interval.
        assertEquals(180L, timer.total())
    }

    @Test fun screenOffIsZeroButMissingHistoryIsUnavailableAndShutdownEndsSession() {
        assertNull(ScreenTime(100, 300).total())
        val off = ScreenTime(100, 300)
        off.record(50, false)
        assertEquals(0L, off.total())
        val reboot = ScreenTime(100, 300)
        reboot.record(80, true)
        reboot.record(150, false)
        reboot.record(180, false)
        assertEquals(50L, reboot.total())
    }

    @Test
    @Config(sdk = [26, 27])
    fun api26And27ReadClippedForegroundEventsAndRespectRevocation() {
        val ops = app.getSystemService(AppOpsManager::class.java)
        val shadowOps = shadowOf(ops)
        shadowOps.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        val now = System.currentTimeMillis()
        val start = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        // A session that ends at midnight contributes zero, even though the
        // platform's daily UsageStats bucket may contain many hours before it.
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        usage.addEvent("one", start - 60_000L, UsageEvents.Event.MOVE_TO_FOREGROUND)
        usage.addEvent("one", start, UsageEvents.Event.MOVE_TO_BACKGROUND)
        assertTrue(now >= start)
        val reading = BuiltinWidgetData.usage(app)
        assertEquals(app.getString(R.string.widget_usage_duration, 0L, 0L), reading.value)
        assertEquals(app.getString(R.string.widget_usage_app_today), reading.detail)
        shadowOps.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_IGNORED)
        assertEquals(app.getString(R.string.widget_usage_permission), BuiltinWidgetData.usage(app).value)
    }

    private fun calendar(): WidgetCalendarFixtureProvider {
        val provider = WidgetCalendarFixtureProvider()
        provider.attachInfo(app, ProviderInfo().apply { authority = "com.android.calendar" })
        ShadowContentResolver.registerProviderInternal("com.android.calendar", provider)
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        return provider
    }

    @Test fun calendarOrdersRealVisibleEventsAndExcludesCanceledAndFinishedEntries() {
        val provider = calendar()
        val now = System.currentTimeMillis()
        provider.event("Canceled", now + 1_000, now + 2_000, status = Events.STATUS_CANCELED)
        provider.event("Hidden", now + 2_000, now + 3_000, visible = 0)
        provider.event("Finished", now - 3_000, now - 1_000)
        provider.event("Later", now + 30_000, now + 60_000)
        provider.event("Next real event", now + 10_000, now + 20_000, status = null)
        assertEquals("Next real event", BuiltinWidgetData.calendar(app).value)
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        assertEquals(app.getString(R.string.widget_calendar_permission), BuiltinWidgetData.calendar(app).value)
    }

    @Test fun calendarHasAnHonestEmptyStateAndFormatsAllDayAsUtcDate() {
        val previous = TimeZone.getDefault()
        try {
            // UTC date markers must not shift to the previous date west of UTC.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val provider = calendar()
            assertEquals(app.getString(R.string.widget_no_events), BuiltinWidgetData.calendar(app).value)
            val date = LocalDate.now()
            val begin = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            provider.event("All-day event", begin, begin + 86_400_000L, allDay = 1)
            val reading = BuiltinWidgetData.calendar(app)
            assertEquals("All-day event", reading.value)
            assertTrue(reading.detail.contains("All day"))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}

/** A real SQLite selection/sort fixture, not a cursor that ignores the query. */
class WidgetCalendarFixtureProvider : ContentProvider() {
    private lateinit var db: SQLiteDatabase
    override fun onCreate(): Boolean {
        db = SQLiteDatabase.create(null)
        db.execSQL("CREATE TABLE instances (${Instances.TITLE} TEXT, ${Instances.BEGIN} INTEGER, ${Instances.END} INTEGER, " +
            "${Instances.ALL_DAY} INTEGER, ${Instances.VISIBLE} INTEGER, ${Instances.STATUS} INTEGER)")
        return true
    }

    fun event(title: String, begin: Long, end: Long, allDay: Int = 0, visible: Int = 1, status: Int? = Events.STATUS_CONFIRMED) {
        db.insertOrThrow("instances", null, ContentValues().apply {
            put(Instances.TITLE, title); put(Instances.BEGIN, begin); put(Instances.END, end)
            put(Instances.ALL_DAY, allDay); put(Instances.VISIBLE, visible)
            if (status == null) putNull(Instances.STATUS) else put(Instances.STATUS, status)
        })
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val (start, end) = uri.pathSegments.takeLast(2).map(String::toLong)
        return db.query("instances", projection, "($selection) AND ${Instances.BEGIN} <= ? AND ${Instances.END} >= ?",
            (selectionArgs?.toList().orEmpty() + listOf(end.toString(), start.toString())).toTypedArray(), null, null, sortOrder)
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun shutdown() { db.close(); super.shutdown() }
}
