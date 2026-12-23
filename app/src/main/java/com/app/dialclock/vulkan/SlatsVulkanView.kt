package com.app.dialclock.vulkan

import android.content.Context
import android.graphics.PixelFormat
import android.util.AttributeSet
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.app.dialclock.DialPrefs
import com.app.dialclock.SlatsDial
import java.util.Calendar

/**
 * Slats preview rendered by Vulkan on a translucent SurfaceView.
 *
 * All native engine calls (create, setSurface, uploadAtlas, render, destroy)
 * are owned by the render thread or guarded by [handleLock] so surface
 * destruction can never race with an in-flight native call.
 */
class SlatsVulkanView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {

    var onError: (() -> Unit)? = null

    private val handleLock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var surfaceW: Int = 0

    @Volatile
    private var surfaceH: Int = 0

    @Volatile
    private var running: Boolean = false

    private var renderThread: Thread? = null
    @Volatile
    private var errorReported: Boolean = false
    private val hour24: Boolean = DialPrefs.settings(context).hour24

    init {
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderMediaOverlay(true)
        holder.addCallback(this)
    }

    private fun fail() {
        if (errorReported) return
        errorReported = true
        try {
            val diag = SlatsVulkanNative.nativeDrainDiagnostics()
            if (diag.isNotBlank()) Log.w("SlatsVulkan", diag)
        } catch (_: Throwable) {
        }
        running = false
        post { onError?.invoke() }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        stopRender()
        errorReported = false
        val engine = SlatsVulkanNative.nativeCreate(context.assets)
        if (engine == 0L) {
            fail()
            return
        }
        synchronized(handleLock) {
            handle = engine
        }
        startRender()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceW = width
        surfaceH = height
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopRender()
    }

    override fun onDetachedFromWindow() {
        stopRender()
        super.onDetachedFromWindow()
    }

    private fun startRender() {
        if (running) return
        running = true
        renderThread = Thread({
            var ownedHandle = 0L
            try {
                var failures = 0
                while (running) {
                    val h = handle
                    ownedHandle = h
                    val w = surfaceW
                    val ht = surfaceH
                    if (h == 0L || w <= 0 || ht <= 0) {
                        sleepQuietly(50)
                        continue
                    }
                    if (!SlatsVulkanNative.nativeSetSurface(h, holder.surface, w, ht)) {
                        if (++failures >= 3) {
                            fail()
                            return@Thread
                        }
                        sleepQuietly(100)
                        continue
                    }
                    if (!SlatsVulkanNative.nativeUploadAtlas(h, SlatsAtlas.bitmap())) {
                        if (++failures >= 3) {
                            fail()
                            return@Thread
                        }
                        sleepQuietly(100)
                        continue
                    }
                    failures = 0
                    while (running && handle == h && surfaceW == w && surfaceH == ht) {
                        val now = System.currentTimeMillis()
                        val cal = Calendar.getInstance().apply { timeInMillis = now }
                        val (hourAngle, minuteAngle) = SlatsDial.spinAngles(now)
                        val hour = if (hour24) {
                            cal.get(Calendar.HOUR_OF_DAY)
                        } else {
                            val v = cal.get(Calendar.HOUR)
                            if (v == 0) 12 else v
                        }
                        val minute = cal.get(Calendar.MINUTE)
                        SlatsVulkanNative.nativeSetParams(
                            h, hourAngle, minuteAngle,
                            hour.toFloat(), minute.toFloat(),
                            w.toFloat() / ht.toFloat(), w.toFloat(), ht.toFloat()
                        )
                        when (SlatsVulkanNative.nativeRender(h)) {
                            0 -> failures = 0
                            1 -> break
                            else -> {
                                if (++failures >= 5) {
                                    fail()
                                    return@Thread
                                }
                            }
                        }
                        sleepQuietly(33)
                    }
                }
            } finally {
                destroyHandleLocked(ownedHandle)
            }
        }, "SlatsVulkanRender").also { it.start() }
    }

    // Destroys exactly the handle passed in — never whatever happens to be
    // current. The field is cleared only if it still holds this handle, so a
    // late-exiting old render thread can never destroy a newer engine.
    private fun destroyHandleLocked(h: Long) {
        synchronized(handleLock) {
            if (handle == h) handle = 0L
            if (h != 0L) {
                try {
                    SlatsVulkanNative.nativeDestroySurface(h)
                } catch (_: Throwable) {
                }
                try {
                    SlatsVulkanNative.nativeDestroy(h)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun stopRender() {
        running = false
        val thread = renderThread
        renderThread = null
        if (thread != null && Thread.currentThread() != thread) {
            try {
                thread.join(6000)
            } catch (_: InterruptedException) {
            }
            if (!thread.isAlive) {
                // The thread's finally already destroyed its own handle;
                // this only covers a handle left behind if the thread never ran.
                destroyHandleLocked(handle)
            }
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }
}
