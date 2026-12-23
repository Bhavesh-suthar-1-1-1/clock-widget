package com.app.dialclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * SecondTickService — the live second hand on analog widgets, and the
 * live-turning rings on the Slats clock.
 *
 * Renders off the main thread on a dedicated HandlerThread so 1 Hz / 4 Hz
 * widget updates never cause UI jank or ANRs.
 */
class SecondTickService : Service() {

    companion object {
        private const val CHANNEL_ID = "dial_live_seconds"
        private const val NOTIF_ID = 2001

        /** v3.9.5 sweep second hand: 4 renders per second on the widget. */
        const val SWEEP_INTERVAL_MS = 250L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, SecondTickService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, SecondTickService::class.java))
        }

        /** True when the live tick is allowed to run right now. */
        fun eligible(ctx: Context): Boolean {
            val settings = DialPrefs.settings(ctx)
            val dial0 = Dials.byId(DialPrefs.selectedId(ctx), DialPrefs.customs(ctx))
            if (!settings.secondHand && dial0?.kind != DialKind.CHRONO) return false
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) return false
            val dial = Dials.byId(DialPrefs.selectedId(ctx), DialPrefs.customs(ctx)) ?: return false
            return DialRenderer.hasSecondMotion(dial, settings)
        }

        // ---- Flip Clock animation (v3.9.3) -------------------------------
        @Volatile
        var flipRunning: Boolean = false
            private set

        fun isFlipRunning(): Boolean = flipRunning

        @Volatile
        private var flipRequest: Pair<Calendar, Calendar>? = null

        fun playFlip(ctx: Context, oldTime: Calendar, newTime: Calendar): Boolean {
            if (flipRunning) return false
            flipRunning = true
            flipRequest = Pair(oldTime.clone() as Calendar, newTime.clone() as Calendar)
            return try {
                start(ctx)
                true
            } catch (_: Exception) {
                flipRunning = false
                flipRequest = null
                false
            }
        }
    }

    private lateinit var renderThread: HandlerThread
    private lateinit var handler: Handler
    @Volatile private var screenOn = true
    private var lastMinute = -1
    private val faceCache = mutableMapOf<String, Bitmap>()
    private var flipStep: Runnable? = null

    private val tick = object : Runnable {
        override fun run() {
            try {
                doTick()
            } catch (_: Exception) {
                // One bad tick must never kill the schedule.
            } finally {
                scheduleNext()
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    handler.removeCallbacks(tick)
                    flipStep?.let { handler.removeCallbacks(it) }
                    flipStep = null
                    flipRunning = false
                    if (!eligible(this@SecondTickService)) stopSelf()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    handler.removeCallbacks(tick)
                    handler.post(tick)
                }
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED -> {
                    handler.post {
                        clearFaceCache()
                        lastMinute = -1
                        handler.removeCallbacks(tick)
                        handler.post(tick)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        renderThread = HandlerThread("DialTickRender").apply { start() }
        handler = Handler(renderThread.looper)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        screenOn = pm.isInteractive
        BundledFonts.init(assets)
        isRunning = true
        createChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification())
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        flipRequest?.let { (old, new) ->
            flipRequest = null
            handler.post { runFlip(old, new) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        flipStep?.let { handler.removeCallbacks(it) }
        flipStep = null
        flipRunning = false
        handler.removeCallbacks(tick)
        handler.post { clearFaceCache() }
        renderThread.quitSafely()
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun clearFaceCache() {
        faceCache.values.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        faceCache.clear()
    }

    private fun scheduleNext() {
        if (!screenOn) return
        val isEligible = eligible(this)
        val delay = when {
            isEligible && sweepActive() -> SWEEP_INTERVAL_MS
            isEligible -> {
                1000L - (System.currentTimeMillis() % 1000L) + 50L
            }
            else -> {
                60_000L - (System.currentTimeMillis() % 60_000L) + 50L
            }
        }
        handler.postDelayed(tick, delay.coerceIn(50L, 60_050L))
    }

    private fun sweepActive(): Boolean {
        val s = DialPrefs.settings(this)
        if (!s.sweepSecond || !s.secondHand) return false
        val dial = Dials.byId(DialPrefs.selectedId(this), DialPrefs.customs(this)) ?: return false
        return DialRenderer.hasLiveHands(dial)
    }

    // ---- Flip Clock frame sequence (v3.9.3) --------------------------
    private fun runFlip(oldTime: Calendar, newTime: Calendar) {
        if (!screenOn) {
            pushFlipFrame(newTime, newTime, 1f)
            flipRunning = false
            if (!eligible(this)) stopSelf()
            return
        }
        var i = 1
        val step = object : Runnable {
            override fun run() {
                if (!screenOn) {
                    flipRunning = false
                    flipStep = null
                    if (!eligible(this@SecondTickService)) stopSelf()
                    return
                }
                try {
                    val t = i / 10f
                    pushFlipFrame(oldTime, newTime, DigitalDials.easeOutCubic(t))
                } catch (_: Exception) {
                }
                if (i < 10) {
                    i++
                    handler.postDelayed(this, 40L)
                } else {
                    flipRunning = false
                    flipStep = null
                    if (!eligible(this@SecondTickService)) stopSelf()
                }
            }
        }
        flipStep = step
        handler.post(step)
    }

    /** One flip frame pushed to every Dial widget. */
    private fun pushFlipFrame(oldTime: Calendar, newTime: Calendar, phase: Float) {
        val mgr = AppWidgetManager.getInstance(this)
        val ids = mgr.getAppWidgetIds(ComponentName(this, DialWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val settings = DialWeather.enrich(this, DialPrefs.settings(this))
        val dial = Dials.byId(DialPrefs.selectedId(this), DialPrefs.customs(this)) ?: return
        if (dial.id != "flip01") return
        val density = resources.displayMetrics.density
        val flip = DigitalDials.FlipAnim(oldTime, newTime, phase)
        for (id in ids) {
            try {
                val opts = mgr.getAppWidgetOptions(id)
                val (wPx, hPx) = DialWidgetProvider.widgetPx(this, opts, settings, density)
                val bmp = if (settings.responsive) {
                    DialRenderer.renderRect(dial, wPx, hPx, newTime, settings, flip)
                } else {
                    DialRenderer.render(dial, minOf(wPx, hPx), newTime, settings, flip)
                }
                mgr.updateAppWidget(id, DialWidgetProvider.remoteViews(this, bmp))
            } catch (_: Exception) {
            }
        }
    }

    private fun doTick() {
        if (!screenOn) return
        if (flipRunning) return
        val mgr = AppWidgetManager.getInstance(this)
        val ids = mgr.getAppWidgetIds(ComponentName(this, DialWidgetProvider::class.java))
        if (ids.isEmpty()) {
            stopSelf()
            return
        }
        if (!eligible(this)) {
            stopSelf()
            return
        }
        val time = Calendar.getInstance()
        val settings = DialWeather.enrich(this, DialPrefs.settings(this))
        val dial = Dials.byId(DialPrefs.selectedId(this), DialPrefs.customs(this)) ?: return
        val density = resources.displayMetrics.density
        val minute = time.get(Calendar.MINUTE)
        if (minute != lastMinute) {
            clearFaceCache()
            lastMinute = minute
        }
        val keySettings = if (settings.showBattery) settings else settings.copy(batteryPct = null)
        for (id in ids) {
            val opts = mgr.getAppWidgetOptions(id)
            val (wPx, hPx) = DialWidgetProvider.widgetPx(this, opts, settings, density)
            // v3.11: the Nothing dial's faces live in the flipper — the
            // tick only re-renders them, it never rebuilds the widget.
            if (dial.id == "nothing") {
                try {
                    mgr.notifyAppWidgetViewDataChanged(id, R.id.nothing_flipper)
                } catch (_: Exception) {
                }
                continue
            }
            if (DialRenderer.needsFullSecondRender(dial, settings)) {
                val renderSettings = settings
                val (lw, lh) = DialWidgetProvider.limitPx(wPx, hPx, 800)
                val bmp = if (settings.responsive) {
                    DialRenderer.renderRect(dial, lw, lh, time, renderSettings)
                } else {
                    DialRenderer.render(dial, minOf(lw, lh), time, renderSettings)
                }
                try {
                    mgr.updateAppWidget(id, DialWidgetProvider.remoteViews(this, bmp))
                } catch (_: Exception) {
                }
                continue
            }
            val side = minOf(wPx, hPx)
            val key = "${dial.id}|${keySettings.hashCode()}|${side}x$minute"
            var face = faceCache[key]
            if (face == null || face.isRecycled) {
                if (faceCache.size > 8) clearFaceCache()
                face = DialRenderer.renderFace(dial, side, time, settings)
                faceCache[key] = face
            }
            val frame = face.copy(Bitmap.Config.ARGB_8888, true) ?: continue
            DialRenderer.drawHandsOnto(frame, dial, time, settings)
            val bmp = if (settings.responsive && wPx != hPx) {
                val full = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
                Canvas(full).drawBitmap(frame, (wPx - side) / 2f, (hPx - side) / 2f, null)
                frame.recycle()
                full
            } else {
                frame
            }
            val views = DialWidgetProvider.remoteViews(this, bmp)
            try {
                mgr.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "Dial widget updates", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Keeps the Dial widgets showing the current time"
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 2002, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_clock)
            .setContentTitle("Dial")
            .setContentText("Dial widget updates")
            .setContentIntent(open)
            .setOngoing(true)
            .setSound(null)
            .build()
    }
}
