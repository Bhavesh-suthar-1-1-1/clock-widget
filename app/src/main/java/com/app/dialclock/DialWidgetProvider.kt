package com.app.dialclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.RemoteViews
import java.util.Calendar
import kotlin.math.min
import kotlin.math.sqrt

object TickScheduler {
    const val ACTION_TICK = "com.app.dialclock.ACTION_TICK"

    fun scheduleNextMinute(ctx: Context) {
        val ids = AppWidgetManager.getInstance(ctx).getAppWidgetIds(
            ComponentName(ctx, DialWidgetProvider::class.java)
        )
        if (ids.isEmpty()) {
            cancel(ctx)
            return
        }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, DialWidgetProvider::class.java).apply { action = ACTION_TICK }
        val pi = PendingIntent.getBroadcast(
            ctx, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Next wall-clock minute boundary (+50ms buffer to avoid early-fire skips)
        val now = System.currentTimeMillis()
        val next = (now / 60_000L + 1) * 60_000L + 50L
        val triggerAt = SystemClock.elapsedRealtime() + (next - now)
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            }
        } catch (_: Exception) {
            try {
                am.set(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            } catch (_: Exception) {
            }
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, DialWidgetProvider::class.java).apply { action = ACTION_TICK }
        val pi = PendingIntent.getBroadcast(
            ctx, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
    }
}

class DialWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val appCtx = ctx.applicationContext
        Thread({
            try {
                updateAll(appCtx, mgr, ids)
                WallpaperSense.sampleAsync(appCtx)
            } finally {
                TickScheduler.scheduleNextMinute(appCtx)
                pending.finish()
            }
        }, "DialWidgetUpdate").start()
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) {
        val pending = goAsync()
        val appCtx = ctx.applicationContext
        Thread({
            try {
                // v3.11: a resize re-renders the Nothing faces at the new
                // size, so the flipper is set up again for this widget.
                if (DialPrefs.selectedId(appCtx) == "nothing") {
                    DialPrefs.setNothingSetup(appCtx, id, false)
                }
                updateAll(appCtx, mgr, intArrayOf(id))
            } finally {
                TickScheduler.scheduleNextMinute(appCtx)
                pending.finish()
            }
        }, "DialWidgetResize").start()
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            TickScheduler.ACTION_TICK,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val pending = goAsync()
                val appCtx = ctx.applicationContext
                Thread({
                    try {
                        val mgr = AppWidgetManager.getInstance(appCtx)
                        val ids = mgr.getAppWidgetIds(
                            ComponentName(appCtx, DialWidgetProvider::class.java)
                        )
                        updateAll(appCtx, mgr, ids)
                    } finally {
                        TickScheduler.scheduleNextMinute(appCtx)
                        pending.finish()
                    }
                }, "DialWidgetReceive").start()
            }
            else -> super.onReceive(ctx, intent)
        }
    }

    override fun onEnabled(ctx: Context) {
        BundledFonts.init(ctx.assets)
        TickScheduler.scheduleNextMinute(ctx)
        ensureTickService(ctx)
        WallpaperSense.sampleAsync(ctx)
    }

    override fun onDisabled(ctx: Context) {
        TickScheduler.cancel(ctx)
        SecondTickService.stop(ctx)
    }

    companion object {
        private const val MIN_WIDGET_PX = 480
        private const val HARD_MAX_WIDGET_PX = 1280

        /**
         * HD budget: the launcher allows a widget update about 6 bytes per
         * screen pixel (1.5 x screen pixels in ARGB_8888). One bitmap gets
         * ~70% of that, so a 4x4 widget renders at the phone's real
         * resolution instead of being stretched up from 480 px.
         */
        fun maxWidgetPx(ctx: Context): Int {
            val dm = ctx.resources.displayMetrics
            val screenPx = dm.widthPixels.toLong() * dm.heightPixels.toLong()
            val budgetPx = (screenPx * 1.05).toLong()
            val side = sqrt(budgetPx.toDouble()).toInt()
            return side.coerceIn(MIN_WIDGET_PX, HARD_MAX_WIDGET_PX)
        }

        /** Scale (w, h) down so the long side is at most [maxSide]. Used
         * for dials that must re-render in full every second. */
        fun limitPx(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
            val longSide = maxOf(w, h)
            if (longSide <= maxSide) return Pair(w, h)
            val k = maxSide.toFloat() / longSide
            return Pair((w * k).toInt().coerceAtLeast(120), (h * k).toInt().coerceAtLeast(120))
        }

        /**
         * Real pixel size of one widget box. Responsive ON: the box's real
         * width x height (max size when the launcher reports it, else min).
         * Responsive OFF: square (min dimension). Capped by maxWidgetPx() so the
         * RemoteViews bitmap memory limit is never exceeded.
         */
        fun widgetPx(ctx: Context, opts: Bundle, settings: DialSettings, density: Float): Pair<Int, Int> {
            val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
            var w: Int
            var h: Int
            if (settings.responsive) {
                val maxW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW)
                val maxH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH)
                w = (maxOf(minW, maxW) * density).toInt()
                h = (maxOf(minH, maxH) * density).toInt()
            } else {
                val px = (minOf(minW, minH) * density).toInt()
                w = px
                h = px
            }
            val maxPx = maxWidgetPx(ctx)
            val cap = maxPx.toFloat()
            val longSide = maxOf(w, h).coerceAtLeast(1)
            var scale = min(cap / longSide, 1f)
            val total = w.toLong() * h.toLong()
            if (total * scale * scale > cap * cap) {
                scale = min(scale, sqrt((cap * cap) / total.toFloat()))
            }
            w = (w * scale).toInt().coerceIn(120, maxPx)
            h = (h * scale).toInt().coerceIn(120, maxPx)
            return Pair(w, h)
        }

        /** v3.11: the Nothing dial's swipeable widget. The flipper is set
         * up once per widget (adapter + chosen start face); later ticks
         * only re-render the six faces, so a swipe is never snapped back
         * by a re-render. The start face is re-applied only when the
         * chosen face changes (picked in the app). */
        fun updateNothingWidgets(ctx: Context, mgr: AppWidgetManager, ids: IntArray, settings: DialSettings, density: Float) {
            val face = DialPrefs.nothingFace(ctx)
            for (id in ids) {
                try {
                    val opts = mgr.getAppWidgetOptions(id)
                    val (wPx, hPx) = widgetPx(ctx, opts, settings, density)
                    val sizePx = minOf(wPx, hPx)
                    val setup = DialPrefs.nothingSetup(ctx, id)
                    val applied = DialPrefs.nothingAppliedFace(ctx, id)
                    if (!setup || applied != face) {
                        val views = RemoteViews(ctx.packageName, R.layout.widget_nothing)
                        val svc = Intent(ctx, NothingWidgetService::class.java).apply {
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                            putExtra("size_px", sizePx)
                            data = Uri.parse("nothing://widget/$id/$sizePx")
                        }
                        views.setRemoteAdapter(R.id.nothing_flipper, svc)
                        views.setInt(R.id.nothing_flipper, "setDisplayedChild", face)
                        mgr.updateAppWidget(id, views)
                        DialPrefs.setNothingSetup(ctx, id, true)
                        DialPrefs.setNothingAppliedFace(ctx, id, face)
                    }
                    mgr.notifyAppWidgetViewDataChanged(id, R.id.nothing_flipper)
                } catch (_: Exception) {
                    // One bad widget must not abort the rest.
                }
            }
        }

        /** One RemoteViews holding a bitmap, tap opens the app (never changes the dial). */
        fun remoteViews(ctx: Context, bmp: Bitmap): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_preview)
            views.setImageViewBitmap(R.id.dial_image, bmp)
            val openIntent = Intent(ctx, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                ctx, 1003, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.dial_image, pi)
            return views
        }

        fun updateAll(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            BundledFonts.init(ctx.assets)
            if (ids.isEmpty()) {
                SecondTickService.stop(ctx)
                return
            }
            val customs = DialPrefs.customs(ctx)
            val dial = Dials.byId(DialPrefs.selectedId(ctx), customs) ?: Dials.BUILT_IN.first()
            val time = Calendar.getInstance()
            DialWeather.refreshIfStale(ctx)
            val settings = DialWeather.enrich(ctx, DialPrefs.settings(ctx))
            val density = ctx.resources.displayMetrics.density

            if (dial.id == "flip01" && SecondTickService.isFlipRunning()) {
                ensureTickService(ctx)
                return
            }
            if (dial.id == "flip01") {
                val curMin = time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE)
                val lastMin = DialPrefs.flipLastMin(ctx)
                val gap = (curMin - lastMin + 1440) % 1440
                DialPrefs.setFlipLastMin(ctx, curMin)
                if (lastMin != -1 && gap == 1) {
                    val oldTime = (time.clone() as Calendar).apply { add(Calendar.MINUTE, -1) }
                    if (SecondTickService.playFlip(ctx, oldTime, time)) {
                        return
                    }
                }
            }
            if (dial.id == "nothing") {
                updateNothingWidgets(ctx, mgr, ids, settings, density)
                ensureTickService(ctx)
                return
            }

            for (id in ids) {
                try {
                    if (DialPrefs.nothingSetup(ctx, id)) DialPrefs.setNothingSetup(ctx, id, false)
                    val opts = mgr.getAppWidgetOptions(id)
                    val (wPx, hPx) = widgetPx(ctx, opts, settings, density)
                    val bmp = if (settings.responsive) {
                        DialRenderer.renderRect(dial, wPx, hPx, time, settings)
                    } else {
                        DialRenderer.render(dial, minOf(wPx, hPx), time, settings)
                    }
                    mgr.updateAppWidget(id, remoteViews(ctx, bmp))
                } catch (_: Exception) {
                    // One bad widget must not abort the rest.
                }
            }
            ensureTickService(ctx)
        }

        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(
                ComponentName(ctx, DialWidgetProvider::class.java)
            )
            try {
                updateAll(ctx, mgr, ids)
            } catch (_: Exception) {
                // Never crash the caller (e.g. MainActivity.onResume).
            } finally {
                TickScheduler.scheduleNextMinute(ctx)
            }
        }

        /** Non-blocking refresh for UI callers so bitmap rendering never blocks the main thread. */
        private val refreshLock = Any()
        private var refreshRunning = false
        private var refreshPending = false

        fun refreshAllAsync(ctx: Context) {
            val appCtx = ctx.applicationContext
            synchronized(refreshLock) {
                refreshPending = true
                if (refreshRunning) return
                refreshRunning = true
            }
            Thread({
                while (true) {
                    synchronized(refreshLock) {
                        if (!refreshPending) {
                            refreshRunning = false
                            return@Thread
                        }
                        refreshPending = false
                    }
                    try {
                        refreshAll(appCtx)
                    } catch (e: Exception) {
                        Log.w("DialWidget", "Refresh failed", e)
                    }
                }
            }, "DialWidgetAsyncRefresh").start()
        }

        /** Start the tick service only when a Dial widget exists AND live second ticking is eligible. */
        fun ensureTickService(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(
                    ComponentName(ctx, DialWidgetProvider::class.java)
                )
                if (ids.isEmpty() || !SecondTickService.eligible(ctx)) {
                    if (!SecondTickService.isFlipRunning() && SecondTickService.isRunning) {
                        SecondTickService.stop(ctx)
                    }
                    return
                }
                SecondTickService.start(ctx)
            } catch (e: Exception) {
                Log.w("DialTick", "Could not start tick service", e)
            }
        }
    }
}
