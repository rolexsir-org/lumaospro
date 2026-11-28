package com.lumaos.pro.launcher.widgets.builtin

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.text.format.DateUtils
import com.lumaos.pro.launcher.R
import com.lumaos.pro.launcher.BuildConfig
import com.lumaos.pro.launcher.core.util.LumaLog
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Network work has a system-managed lifetime, not the app-widget broadcast deadline. */
class WeatherRefreshJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Main).launch {
            val retry = try {
                withContext(Dispatchers.IO) {
                    val app = applicationContext
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(BuiltinWidgetKind.WEATHER.component(app))
                    val places = ids.asSequence().mapNotNull { BuiltinWidgetSettings.place(app, it) }.distinct()
                    var failed = false
                    for (place in places) {
                        ensureActive()
                        if (WeatherData.isFresh(app, place)) continue
                        try {
                            val sample = WeatherData.fetch(place)
                            ensureActive()
                            WeatherData.store(app, place, sample)
                        } catch (e: java.io.IOException) {
                            failed = true
                            WeatherData.failed(app, place)
                            LumaLog.w("Weather widget request unavailable")
                        } catch (e: org.json.JSONException) {
                            failed = true
                            WeatherData.failed(app, place)
                            LumaLog.w("Weather widget response unavailable")
                        }
                    }
                    BuiltinWidgets.render(app, BuiltinWidgetKind.WEATHER, ids)
                    failed
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                LumaLog.e("Weather job could not update widgets", e)
                true
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 62481

        internal fun enqueue(context: Context, ids: IntArray, reconfigure: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            // The public transport is licensed for non-commercial testing only.
            // Do not silently ship it in a commercial/release build.
            if (!BuildConfig.DEBUG) { scheduler.cancel(JOB_ID); return }
            val places = ids.asSequence().mapNotNull { BuiltinWidgetSettings.place(context, it) }.toList()
            if (places.isEmpty()) { scheduler.cancel(JOB_ID); return }
            if (places.all { WeatherData.isFresh(context, it) }) {
                if (reconfigure) scheduler.cancel(JOB_ID)
                return
            }
            if (!reconfigure && scheduler.getPendingJob(JOB_ID) != null) return
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, WeatherRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(15 * DateUtils.MINUTE_IN_MILLIS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build())
        }

        internal fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
}

internal data class WeatherSample(val celsius: Double, val code: Int, val fetchedAt: Long, val observedAt: Long)

internal object WeatherData {
    private fun prefs(context: Context) = context.getSharedPreferences("widget_weather_cache", Context.MODE_PRIVATE)
    private fun key(place: WeatherPlace) = "${place.latitude},${place.longitude}"

    private fun sample(context: Context, place: WeatherPlace): WeatherSample? = runCatching {
        val data = JSONObject(prefs(context).getString(key(place), null) ?: return null)
        WeatherSample(data.getDouble("temperature"), data.getInt("code"), data.getLong("fetched"), data.getLong("observed"))
    }.getOrNull()

    fun clear(context: Context) { prefs(context).edit().clear().apply() }

    fun isFresh(context: Context, place: WeatherPlace) = sample(context, place)?.let {
        fresh(it, System.currentTimeMillis())
    } ?: false

    internal fun fresh(sample: WeatherSample, now: Long): Boolean =
        now - sample.fetchedAt in 0 until 30 * DateUtils.MINUTE_IN_MILLIS &&
            now - sample.observedAt in -5 * DateUtils.MINUTE_IN_MILLIS..60 * DateUtils.MINUTE_IN_MILLIS

    fun failed(context: Context, place: WeatherPlace) {
        val cache = prefs(context)
        cache.edit().apply {
            if (cache.all.size >= 64 && "${key(place)}.error" !in cache.all) clear()
            putLong("${key(place)}.error", System.currentTimeMillis())
        }.apply()
    }

    fun store(context: Context, place: WeatherPlace, sample: WeatherSample) {
        // Keep only a small cache. Nothing is uploaded except the coordinates in the forecast request.
        val prefs = prefs(context)
        prefs.edit().apply {
            if (prefs.all.size >= 32 && key(place) !in prefs.all) clear()
            remove("${key(place)}.error")
            putString(key(place), JSONObject().put("temperature", sample.celsius).put("code", sample.code)
                .put("fetched", sample.fetchedAt).put("observed", sample.observedAt).toString())
        }.apply()
    }

    fun fetch(place: WeatherPlace): WeatherSample {
        if (!BuildConfig.DEBUG) throw java.io.IOException("Licensed weather transport not configured")
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&current=temperature_2m,weather_code&temperature_unit=celsius&timeformat=unixtime")
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            if (connection.responseCode != 200) throw java.io.IOException("Forecast response error")
            val body = connection.inputStream.use { input ->
                val buffer = ByteArray(8_192)
                var length = 0
                while (length < buffer.size) {
                    val count = input.read(buffer, length, buffer.size - length)
                    if (count < 0) break
                    length += count
                }
                if (length == buffer.size) throw java.io.IOException("Forecast response too large")
                String(buffer, 0, length, Charsets.UTF_8)
            }
            return parse(body, System.currentTimeMillis())
        } finally {
            connection.disconnect()
        }
    }

    fun parse(body: String, now: Long): WeatherSample {
        val current = JSONObject(body).getJSONObject("current")
        val temperature = current.getDouble("temperature_2m")
        if (!temperature.isFinite()) throw org.json.JSONException("Invalid temperature")
        val code = current.getInt("weather_code")
        if (code !in setOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67,
                71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)) throw org.json.JSONException("Invalid weather code")
        val seconds = current.getLong("time")
        if (seconds <= 0 || seconds > Long.MAX_VALUE / 1000) throw org.json.JSONException("Invalid observation time")
        val observed = seconds * 1000
        if (now - observed !in -5 * DateUtils.MINUTE_IN_MILLIS..DateUtils.DAY_IN_MILLIS) {
            throw org.json.JSONException("Outdated observation")
        }
        return WeatherSample(temperature, code, now, observed)
    }

    fun reading(context: Context, place: WeatherPlace?): WidgetReading {
        if (!BuildConfig.DEBUG) return WidgetReading(context.getString(R.string.widget_weather_release_unavailable))
        if (place == null) return WidgetReading(context.getString(R.string.widget_weather_configure))
        val now = System.currentTimeMillis()
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
        val online = runCatching {
            connectivity?.let { it.getNetworkCapabilities(it.activeNetwork) }
                ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(false)
        val error = prefs(context).getLong("${key(place)}.error", 0L) > 0L
        val state = when {
            !online -> R.string.widget_weather_offline
            error -> R.string.widget_weather_error
            else -> R.string.widget_weather_waiting
        }
        val data = sample(context, place)
            ?: return WidgetReading(context.getString(state))
        val age = now - data.observedAt
        if (age !in -5 * DateUtils.MINUTE_IN_MILLIS..DateUtils.DAY_IN_MILLIS) {
            return WidgetReading(context.getString(R.string.widget_data_unavailable))
        }
        val condition = when (data.code) {
            0 -> R.string.widget_weather_clear
            in 1..3 -> R.string.widget_weather_cloud
            45, 48 -> R.string.widget_weather_fog
            in 51..67, in 80..82 -> R.string.widget_weather_rain
            in 71..77, 85, 86 -> R.string.widget_weather_snow
            in 95..99 -> R.string.widget_weather_storm
            else -> R.string.widget_weather_unknown_condition
        }
        val updated = DateUtils.getRelativeTimeSpanString(data.observedAt, now, DateUtils.MINUTE_IN_MILLIS)
        val status = when {
            !online -> context.getString(if (fresh(data, now)) R.string.widget_weather_offline else R.string.widget_weather_stale_offline)
            error -> context.getString(if (fresh(data, now)) R.string.widget_weather_error else R.string.widget_weather_stale_error)
            !fresh(data, now) -> context.getString(R.string.widget_weather_stale)
            else -> context.getString(condition)
        }
        return WidgetReading(context.getString(R.string.widget_weather_temperature, data.celsius),
            context.getString(R.string.widget_weather_detail, status, updated), weatherCode = data.code)
    }
}
