package com.app.dialclock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * HybridDials.kt — 7 original hybrid clock widgets.
 *
 * A hybrid combines a small analog face + big digital time + date/day chips
 * in ONE widget. Each of the 7 differs in size (square / wide / tall),
 * shape (squircle / round / wide rect), colours, and which element pulses.
 *
 * Animation note: home-screen widgets cannot do smooth 60fps animation —
 * a widget is a static picture the app re-draws. So the "pulse" here steps
 * once per second (the accent chip / dot / ring alternates between full and
 * dim alpha on each second tick, driven by the same 1-second tick as the
 * live second hand). The mini analog's second hand ticks every second too.
 */
object HybridDials {

    enum class Layout { SQUARE, WIDE, TALL }
    enum class Shape { SQUIRCLE, ROUND, WIDE_RECT }
    enum class Pulse { CHIP, DOT, RING }

    data class HybridStyle(
        val id: String,
        val name: String,
        val layout: Layout,
        val shape: Shape,
        val bg: Int,
        val bg2: Int? = null,   // second colour for a gradient background
        val fg: Int,
        val accent: Int,
        val pulse: Pulse,
        val analogScale: Float = 1f,  // size of the mini analog, relative
        val digitalScale: Float = 1f  // size of the big digital time, relative
    )

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    // v3.8: only one hybrid clock is kept — "Hybrid Square" (hyb01). The
    // other 6 styles were removed at Bhavesh's word ("remove all hybrid
    // clocks but keep one hybrid clock"). The Studio customises this one
    // instead: its layout, sizes, font and colours are all changeable.
    val STYLES: List<HybridStyle> = listOf(
        HybridStyle("hyb01", "Hybrid Square", Layout.SQUARE, Shape.SQUIRCLE, bg = BLACK, fg = WHITE, accent = 0xFFE53935.toInt(), pulse = Pulse.CHIP, analogScale = 1f, digitalScale = 1f)
    )

    fun byId(id: String): HybridStyle? = STYLES.firstOrNull { it.id == id }

    /** Custom overrides: palette accent / face / hands, resolved onto a
     * copy so the built-in styles themselves never change. The text
     * colours then go through the same contrast check as the digitals:
     * the panel is translucent over the wallpaper, so the digital time
     * must be readable on the panel the eye actually sees. A gradient
     * background reads as the mean of its two stops. */
    fun resolved(s: HybridStyle, opts: DialSettings, time: Calendar? = null): HybridStyle {
        val rawBg = opts.faceColor ?: s.bg
        val bg = if (time != null && opts.dayNightAuto && DialRenderer.dayNightNight(time, opts) == true) {
            if (DialRenderer.luminance(rawBg) > 0.5f) 0xFF1C1C1E.toInt() else rawBg
        } else rawBg
        val l1 = DialRenderer.luminance(bg)
        val l2 = s.bg2?.let { DialRenderer.luminance(it) } ?: l1
        val faceLum = (l1 + l2) / 2f
        val alpha = DialRenderer.faceAlpha(opts)
        // v3.8: the Studio can rearrange this one hybrid (its layout is
        // the "position" + "look") and resize the two zones.
        val layout = opts.hybridLayout?.let { name ->
            try { Layout.valueOf(name) } catch (e: Exception) { s.layout }
        } ?: s.layout
        return s.copy(
            bg = bg,
            fg = DialRenderer.readableTextOn(opts.handsColor ?: s.fg, faceLum, alpha, opts.backgroundLum),
            accent = DialRenderer.readableTextOn(opts.accentColor ?: s.accent, faceLum, alpha, opts.backgroundLum),
            layout = layout,
            analogScale = (s.analogScale * opts.hybridAnalogScale).coerceIn(0.5f, 1.6f),
            digitalScale = (s.digitalScale * opts.hybridDigitalScale).coerceIn(0.5f, 1.6f)
        )
    }

    /** The digital time's typeface: the Studio font at the Studio weight
     * (bold by design when nothing is picked). */
    private fun digitalTypeface(opts: DialSettings): Typeface {
        val family = opts.fontFamily ?: "sans-serif"
        val weight = opts.fontWeight ?: 0.8f
        return DialRenderer.weightedTypeface(family, weight, false)
    }

    // ---- entry points ----------------------------------------------------
    /** Draw inside the square watch face (gallery previews + square widget). */
    fun draw(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings) {
        val s = byId(dial.style)?.let { resolved(it, opts, time) } ?: return
        val cx = size / 2f
        val cy = size / 2f
        val rect = RectF(cx - faceR, cy - faceR, cx + faceR, cy + faceR)
        c.save()
        c.clipPath(android.graphics.Path().apply {
            addRoundRect(rect, faceR * 0.30f, faceR * 0.30f, android.graphics.Path.Direction.CW)
        })
        drawInto(c, rect, s, time, opts, size, faceR * 0.30f)
        c.restore()
    }

    /** Draw across a full rectangle (responsive wide/tall widget). */
    fun drawRect(c: Canvas, w: Int, h: Int, time: Calendar, opts: DialSettings, style: HybridStyle) {
        val pad = min(w, h) * 0.04f
        val rect = RectF(pad, pad, w - pad, h - pad)
        c.save()
        c.clipPath(android.graphics.Path().apply {
            addRoundRect(rect, cornerFor(style, rect), cornerFor(style, rect), android.graphics.Path.Direction.CW)
        })
        drawInto(c, rect, resolved(style, opts, time), time, opts, min(w, h), cornerFor(style, rect))
        c.restore()
    }

    private fun cornerFor(s: HybridStyle, rect: RectF): Float = when (s.shape) {
        Shape.SQUIRCLE -> min(rect.width(), rect.height()) * 0.14f
        Shape.ROUND -> min(rect.width(), rect.height()) * 0.30f
        Shape.WIDE_RECT -> min(rect.width(), rect.height()) * 0.06f
    }

    // ---- core layout ------------------------------------------------------
    private fun drawInto(c: Canvas, rect: RectF, s: HybridStyle, time: Calendar, opts: DialSettings, size: Int, corner: Float) {
        // Background: the style's own colours at glass opacity, so the
        // wallpaper faintly shows through the widget bitmap — frosted glass.
        // With Solid face on, the panel is fully opaque instead. The
        // analog disc, digital time and date chip are drawn opaque on
        // top, in contrast-checked colours, so they stay readable.
        val alpha = DialRenderer.faceAlpha(opts)
        if (s.bg2 != null) {
            c.drawRect(rect, Paint().apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    DialRenderer.glassColor(s.bg, alpha), DialRenderer.glassColor(s.bg2, alpha), Shader.TileMode.CLAMP
                )
            })
        } else {
            c.drawRect(rect, Paint().apply { color = DialRenderer.glassColor(s.bg, alpha) })
        }
        // Frosted finish: faint speckle, top light, bright rim.
        DialRenderer.drawGlassFinish(c, rect, corner, s.id.hashCode().toLong())

        val sec = time.get(Calendar.SECOND)
        // Pulse steps once per second: full alpha on even seconds, dim on odd.
        val pulseAlpha = if (sec % 2 == 0) 255 else 150

        val hour24 = opts.hour24
        val hh = if (hour24) "%02d".format(time.get(Calendar.HOUR_OF_DAY))
        else { val v = time.get(Calendar.HOUR); "%02d".format(if (v == 0) 12 else v) }
        val mm = "%02d".format(time.get(Calendar.MINUTE))
        val digital = "$hh:$mm"
        val dayNum = time.get(Calendar.DAY_OF_MONTH).toString()
        val dayName = SimpleDateFormat("EEE", Locale.ENGLISH).format(time.time).uppercase(Locale.ENGLISH)

        when (s.layout) {
            Layout.SQUARE -> {
                // Two zones that never touch: analog left, digital right, chip under the digital.
                val gap = rect.width() * 0.04f
                val azLeft = rect.left + gap
                val azRight = rect.left + rect.width() * 0.44f
                val dzLeft = rect.left + rect.width() * 0.48f
                val dzRight = rect.right - gap
                val azCx = (azLeft + azRight) / 2f
                val dzCx = (dzLeft + dzRight) / 2f
                val cy = rect.centerY()
                // Biggest disc that fits the analog zone (the pulse ring adds 4% around it).
                val maxAr = min((azRight - azLeft) / 2f, rect.height() * 0.42f) * 0.95f
                val ar = min(maxAr * s.analogScale, maxAr)
                drawMiniAnalog(c, azCx, cy, ar, size, time, opts, s, pulseAlpha)
                val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = s.fg
                    textSize = rect.height() * 0.22f * s.digitalScale
                    typeface = digitalTypeface(opts)
                    textAlign = Paint.Align.CENTER
                }
                var ts = rect.height() * 0.22f * s.digitalScale
                while (dp.measureText(digital) > (dzRight - dzLeft) * 0.96f && ts > rect.height() * 0.09f) {
                    ts *= 0.92f
                    dp.textSize = ts
                }
                val dy = cy - rect.height() * 0.02f
                c.drawText(digital, dzCx, dy - (dp.fontMetrics.ascent + dp.fontMetrics.descent) / 2f, dp)
                if (opts.dateWindow) drawDateChip(c, dzCx, dy + rect.height() * 0.20f, rect.height() * 0.12f, dayNum, dayName, s, pulseAlpha, (dzRight - dzLeft) * 0.96f, opts.fontFamily ?: "sans-serif")
            }
            Layout.WIDE -> {
                // Two zones that never touch: big digital left, mini analog right,
                // date chip under the analog inside the right zone.
                val gap = rect.width() * 0.03f
                val dzLeft = rect.left + gap
                val dzRight = rect.left + rect.width() * 0.56f
                val azLeft = rect.left + rect.width() * 0.60f
                val azRight = rect.right - gap
                val dzCx = (dzLeft + dzRight) / 2f
                val azCx = (azLeft + azRight) / 2f
                val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = s.fg
                    textSize = rect.height() * 0.40f * s.digitalScale
                    typeface = digitalTypeface(opts)
                    textAlign = Paint.Align.CENTER
                }
                var ts = rect.height() * 0.40f * s.digitalScale
                while (dp.measureText(digital) > (dzRight - dzLeft) * 0.96f && ts > rect.height() * 0.14f) {
                    ts *= 0.92f
                    dp.textSize = ts
                }
                val dy = rect.centerY() - rect.height() * 0.02f
                c.drawText(digital, dzCx, dy - (dp.fontMetrics.ascent + dp.fontMetrics.descent) / 2f, dp)
                // Chip sits at the bottom of the right zone; the analog takes the space above it.
                val chipH = rect.height() * 0.13f
                val chipCy = rect.bottom - chipH / 2f - rect.height() * 0.03f
                val analogTop = rect.top + rect.height() * 0.04f
                val analogBottom = chipCy - chipH / 2f - rect.height() * 0.04f
                val maxAr = min((azRight - azLeft) / 2f, (analogBottom - analogTop) / 2f) * 0.95f
                val ar = min(maxAr * s.analogScale, maxAr)
                val ay = (analogTop + analogBottom) / 2f
                drawMiniAnalog(c, azCx, ay, ar, size, time, opts, s, pulseAlpha)
                if (opts.dateWindow) drawDateChip(c, azCx, chipCy, chipH, dayNum, dayName, s, pulseAlpha, (azRight - azLeft) * 0.98f, opts.fontFamily ?: "sans-serif")
            }
            Layout.TALL -> {
                // Digital on top, mini analog in the middle, date chip at the bottom.
                val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = s.fg
                    textSize = rect.width() * 0.34f * s.digitalScale
                    typeface = digitalTypeface(opts)
                    textAlign = Paint.Align.CENTER
                }
                var ts = rect.width() * 0.34f * s.digitalScale
                while (dp.measureText(digital) > rect.width() * 0.86f && ts > rect.width() * 0.12f) {
                    ts *= 0.92f
                    dp.textSize = ts
                }
                val dy = rect.top + rect.height() * 0.20f
                c.drawText(digital, rect.centerX(), dy - (dp.fontMetrics.ascent + dp.fontMetrics.descent) / 2f, dp)
                val maxAr = min(rect.width() * 0.36f, rect.height() * 0.22f)
                val ar = min(min(rect.width(), rect.height()) * 0.17f * s.analogScale, maxAr)
                drawMiniAnalog(c, rect.centerX(), rect.centerY() + rect.height() * 0.08f, ar, size, time, opts, s, pulseAlpha)
                if (opts.dateWindow) drawDateChip(c, rect.centerX(), rect.bottom - rect.height() * 0.10f, rect.height() * 0.075f, dayNum, dayName, s, pulseAlpha, maxW = rect.width() * 0.90f, family = opts.fontFamily ?: "sans-serif")
            }
        }
    }

    /** Red date chip with the day number in accent and the weekday beside it. */
    private fun drawDateChip(c: Canvas, cx: Float, cy: Float, h: Float, dayNum: String, dayName: String, s: HybridStyle, pulseAlpha: Int, maxW: Float = Float.MAX_VALUE, family: String = "sans-serif") {
        val chipAlpha = if (s.pulse == Pulse.CHIP) pulseAlpha else 255
        val text = "$dayNum  $dayName"
        // Chip text must contrast with the chip colour (the accent): dark text on light chips.
        val textColor = if (Color.luminance(s.accent) > 0.5f) BLACK else WHITE
        val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = textColor
            textSize = h * 0.58f
            // v3.9.2: chip follows the Studio font like the digital time does.
            // v3.9.4: bundled keys resolve from the asset cache.
            typeface = DialRenderer.boldTypeface(family)
            textAlign = Paint.Align.CENTER
        }
        var ts = h * 0.58f
        while (tp.measureText(text) + h * 0.9f > maxW && ts > h * 0.30f) {
            ts *= 0.92f
            tp.textSize = ts
        }
        val w = tp.measureText(text) + h * 0.9f
        val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(chipAlpha, Color.red(s.accent), Color.green(s.accent), Color.blue(s.accent))
        }
        c.drawRoundRect(rect, h * 0.5f, h * 0.5f, bg)
        c.drawText(text, cx, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f, tp)
    }

    /** Small analog face with recessed dial dish, luminous chapter ticks, and faceted hands. */
    private fun drawMiniAnalog(c: Canvas, cx: Float, cy: Float, r: Float, size: Int, time: Calendar, opts: DialSettings, s: HybridStyle, pulseAlpha: Int) {
        val lightText = DialRenderer.luminance(s.fg) > 0.35f
        val discBase = if (lightText) Color.argb(255, 22, 24, 30) else Color.argb(255, 240, 240, 242)
        val discEdge = if (lightText) Color.argb(255, 11, 12, 16) else Color.argb(255, 212, 214, 218)
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = android.graphics.RadialGradient(
                cx - r * 0.25f, cy - r * 0.25f, r * 1.25f,
                intArrayOf(discBase, discEdge),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        })
        // Fine metallic bezel collar around the subdial
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (lightText) Color.argb(70, 255, 255, 255) else Color.argb(65, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = max(r * 0.032f, 1.2f)
        })
        if (s.pulse == Pulse.RING) {
            val ring = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(pulseAlpha, Color.red(s.accent), Color.green(s.accent), Color.blue(s.accent))
                style = Paint.Style.STROKE
                strokeWidth = r * 0.07f
            }
            c.drawCircle(cx, cy, r * 1.05f, ring)
        }
        // 12 precision ticks (major quarters thicker)
        val minorTick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(175, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg))
            strokeWidth = max(r * 0.032f, 1.2f)
            strokeCap = Paint.Cap.ROUND
        }
        val majorTick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = s.fg
            strokeWidth = max(r * 0.052f, 1.8f)
            strokeCap = Paint.Cap.ROUND
        }
        for (m in 0 until 12) {
            val a = Math.toRadians(m * 30.0 - 90.0)
            val long = m % 3 == 0
            val r1 = r * if (long) 0.74f else 0.83f
            c.drawLine(
                (cx + r1 * cos(a)).toFloat(), (cy + r1 * sin(a)).toFloat(),
                (cx + r * 0.92f * cos(a)).toFloat(), (cy + r * 0.92f * sin(a)).toFloat(),
                if (long) majorTick else minorTick
            )
        }
        val secondCol = DialRenderer.readableTextOn(s.accent, DialRenderer.luminance(discBase), DialRenderer.faceAlpha(opts), opts.backgroundLum)
        DialRealism.drawHands(
            c, cx, cy, r, size, time,
            handColor = s.fg,
            secondColor = secondCol,
            showSecond = opts.secondHand,
            hours24 = false, thin = true, lume = false, glow = false,
            sweep = opts.sweepSecond
        )
        if (s.pulse == Pulse.DOT) {
            c.drawCircle(cx, cy, r * 0.10f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(pulseAlpha, Color.red(s.accent), Color.green(s.accent), Color.blue(s.accent))
            })
        }
    }

    fun renderBitmap(w: Int, h: Int, time: Calendar, opts: DialSettings, style: HybridStyle): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawRect(c, w, h, time, opts, style)
        return bmp
    }
}
