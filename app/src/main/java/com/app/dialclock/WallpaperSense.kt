package com.app.dialclock

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Auto wallpaper detection (v3.0) — replaces the Studio's manual
 * wallpaper swatch picker.
 *
 * On Android 8.1+ (API 27+), WallpaperManager.getWallpaperColors()
 * gives the system wallpaper's primary/secondary colors without requiring
 * READ_MEDIA_IMAGES / READ_EXTERNAL_STORAGE. On API 26 (or when colors
 * are unavailable), falls back to WallpaperManager.drawable when readable.
 */
object WallpaperSense {

    private const val TAG = "WallpaperSense"
    private const val DEFAULT_LUM = 0.12f // dark, v2.9 Leaves default
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inFlight = AtomicBoolean(false)

    data class Reading(
        val lum: Float,
        val readable: Boolean,
        val preview: Bitmap? = null
    )

    /** Brightness word for the Studio status line. */
    fun brightnessWord(lum: Float): String = when {
        lum < 0.25f -> "dark"
        lum < 0.6f -> "medium"
        else -> "light"
    }

    /** Last cached luminance, or the dark default if nothing was ever read. */
    fun cachedLum(ctx: Context): Float =
        DialPrefs.prefs(ctx).getFloat(DialPrefs.KEY_BG_LUM, DEFAULT_LUM).coerceIn(0f, 1f)

    /** Synchronous sampling — call OFF the main thread. Never throws. */
    fun sample(ctx: Context): Reading {
        return try {
            val wm = WallpaperManager.getInstance(ctx)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val colors: WallpaperColors? = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                if (colors != null) {
                    val primary = colors.primaryColor.toArgb()
                    val secondary = colors.secondaryColor?.toArgb()
                    val avgLum = if (secondary != null) {
                        ((DialRenderer.luminance(primary) + DialRenderer.luminance(secondary)) * 0.5f)
                    } else {
                        DialRenderer.luminance(primary)
                    }
                    return Reading(avgLum.coerceIn(0f, 1f), readable = true, preview = null)
                }
            }
            val drawable = wm.drawable
            val bmp = (drawable as? BitmapDrawable)?.bitmap
            if (bmp == null || bmp.isRecycled || bmp.width < 4 || bmp.height < 4) {
                Reading(cachedLum(ctx), readable = false, preview = null)
            } else {
                val soft = if (bmp.config == Bitmap.Config.HARDWARE) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                        ?: return Reading(cachedLum(ctx), readable = false, preview = null)
                } else {
                    bmp
                }
                val small = Bitmap.createScaledBitmap(soft, 64, 36, true)
                if (soft !== bmp) soft.recycle()
                var total = 0.0
                val pixels = IntArray(64 * 36)
                small.getPixels(pixels, 0, 64, 0, 0, 64, 36)
                for (px in pixels) total += DialRenderer.luminance(px)
                val lum = (total / pixels.size).toFloat().coerceIn(0f, 1f)
                if (small !== soft && small !== bmp) small.recycle()
                Reading(lum, readable = true, preview = null)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to read wallpaper drawable", e)
            Reading(cachedLum(ctx), readable = false, preview = null)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read wallpaper", e)
            Reading(cachedLum(ctx), readable = false, preview = null)
        }
    }

    /** Sample off the main thread, cache the result, and call [onDone]
     *  on the main thread. If the luminance changed, the widget is
     *  re-rendered with it — otherwise nothing happens. */
    fun sampleAsync(ctx: Context, onDone: ((Reading) -> Unit)? = null) {
        val appCtx = ctx.applicationContext
        if (!inFlight.compareAndSet(false, true)) {
            if (onDone != null) {
                mainHandler.post {
                    try {
                        onDone(Reading(cachedLum(appCtx), readable = true, preview = null))
                    } catch (_: Exception) {
                    }
                }
            }
            return
        }
        Thread({
            try {
                val reading = sample(appCtx)
                val stored = cachedLum(appCtx)
                val changed = kotlin.math.abs(reading.lum - stored) > 0.01f
                if (reading.readable || changed) {
                    DialPrefs.prefs(appCtx).edit()
                        .putFloat(DialPrefs.KEY_BG_LUM, reading.lum)
                        .apply()
                }
                mainHandler.post {
                    if (changed) DialWidgetProvider.refreshAllAsync(appCtx)
                    try {
                        onDone?.invoke(reading)
                    } catch (e: Exception) {
                        Log.w(TAG, "WallpaperSense callback failed", e)
                    }
                }
            } finally {
                inFlight.set(false)
            }
        }, "WallpaperSenseSample").start()
    }
}
