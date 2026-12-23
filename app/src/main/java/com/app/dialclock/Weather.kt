package com.app.dialclock

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Weather under the clock (v3.9.5) — Open-Meteo, free, no API key.
 *
 * The widget is a bitmap: the time must never wait on the network, so
 * the weather is fetched on a background thread, cached in prefs, and
 * the renderer only ever reads the cache. If the fetch fails or there
 * is no fresh reading, the line is hidden — a stale temperature is
 * never shown as current. Refresh is throttled to once per 30 min.
 *
 * Default location is Vadodara; "Use my location" (Settings) stores
 * the device's last known coordinates instead.
 */
object DialWeather {
    private const val PREFS = "dial_weather"
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_DEVICE_LOC = "device_loc"
    private const val KEY_TEMP = "temp_c"
    private const val KEY_CODE = "code"
    private const val KEY_AT = "fetched_at"

    private const val DEFAULT_LAT = 22.3072
    private const val DEFAULT_LON = 73.1812
    private const val STALE_MS = 30 * 60 * 1000L
    private const val MAX_CACHE_AGE_MS = 6 * 60 * 60 * 1000L

    private val inFlight = AtomicBoolean(false)

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun location(ctx: Context): Pair<Double, Double> {
        val p = prefs(ctx)
        if (!p.contains(KEY_LAT)) return DEFAULT_LAT to DEFAULT_LON
        return p.getFloat(KEY_LAT, DEFAULT_LAT.toFloat()).toDouble() to
            p.getFloat(KEY_LON, DEFAULT_LON.toFloat()).toDouble()
    }

    fun isDeviceLocation(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_DEVICE_LOC, false)

    fun locationLabel(ctx: Context): String =
        if (isDeviceLocation(ctx)) "Your location" else "Vadodara"

    fun setLocation(ctx: Context, lat: Double, lon: Double, device: Boolean) {
        prefs(ctx).edit()
            .putFloat(KEY_LAT, lat.toFloat())
            .putFloat(KEY_LON, lon.toFloat())
            .putBoolean(KEY_DEVICE_LOC, device)
            .remove(KEY_TEMP)
            .remove(KEY_CODE)
            .remove(KEY_AT)
            .apply()
    }

    fun resetToVadodara(ctx: Context) {
        prefs(ctx).edit()
            .putFloat(KEY_LAT, DEFAULT_LAT.toFloat())
            .putFloat(KEY_LON, DEFAULT_LON.toFloat())
            .putBoolean(KEY_DEVICE_LOC, false)
            .remove(KEY_TEMP)
            .remove(KEY_CODE)
            .remove(KEY_AT)
            .apply()
    }

    /** Short condition word for a WMO weather code. */
    fun condition(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75 -> "Snow"
        77 -> "Snow grains"
        80, 81, 82 -> "Rain showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Storm + hail"
        else -> ""
    }

    /** The cached line ("25° Clear"), or null when there is no fresh reading. */
    fun cachedLine(ctx: Context): String? {
        val p = prefs(ctx)
        if (!p.contains(KEY_TEMP)) return null
        val at = p.getLong(KEY_AT, 0L)
        if (at <= 0L || System.currentTimeMillis() - at > MAX_CACHE_AGE_MS) return null
        val temp = p.getFloat(KEY_TEMP, 0f)
        val cond = condition(p.getInt(KEY_CODE, 0))
        return if (cond.isEmpty()) "${temp.roundToInt()}°" else "${temp.roundToInt()}° $cond"
    }

    /** The line the renderer should draw, enriched onto the settings. */
    fun enrich(ctx: Context, settings: DialSettings): DialSettings =
        settings.copy(
            weatherLine = cachedLine(ctx),
            batteryPct = DialBattery.pct(ctx)
        )

    /** Fetch in the background when the reading is older than 30 min
     * (or [force] is true). On success the widget re-renders with the
     * new line; on failure nothing changes — the old line (or no line)
     * stays. Never throws, never runs on the calling thread. */
    fun refreshIfStale(ctx: Context, force: Boolean = false) {
        val p = prefs(ctx)
        val at = p.getLong(KEY_AT, 0L)
        if (!force && System.currentTimeMillis() - at < STALE_MS && p.contains(KEY_TEMP)) return
        if (!inFlight.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        Thread({
            var conn: HttpURLConnection? = null
            try {
                val (lat, lon) = location(appCtx)
                val url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code&timezone=auto",
                    lat, lon
                )
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@Thread
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val (temp, code) = parse(json) ?: return@Thread
                prefs(appCtx).edit()
                    .putFloat(KEY_TEMP, temp)
                    .putInt(KEY_CODE, code)
                    .putLong(KEY_AT, System.currentTimeMillis())
                    .apply()
                DialWidgetProvider.refreshAll(appCtx)
            } catch (_: Exception) {
                // Offline or fetch failed: keep the last reading (or none).
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
                inFlight.set(false)
            }
        }, "DialWeatherFetch").start()
    }

    /** Pull temperature_2m and weather_code out of the "current" object. */
    private fun parse(json: String): Pair<Float, Int>? {
        return try {
            val root = JSONObject(json)
            val cur = root.optJSONObject("current") ?: return null
            if (!cur.has("temperature_2m") || !cur.has("weather_code")) return null
            val temp = cur.getDouble("temperature_2m").toFloat()
            val code = cur.getInt("weather_code")
            if (temp.isNaN() || temp.isInfinite()) null else (temp to code)
        } catch (_: Exception) {
            null
        }
    }
}

/** Battery % with no permission: BatteryManager first, the sticky
 * battery intent as fallback. Null when it cannot be read. */
object DialBattery {
    fun pct(ctx: Context): Int? {
        return try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (v in 0..100) v else fallback(ctx)
        } catch (_: Exception) {
            fallback(ctx)
        }
    }

    private fun fallback(ctx: Context): Int? {
        return try {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return null
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) null else (level * 100 / scale).coerceIn(0, 100)
        } catch (_: Exception) {
            null
        }
    }
}
