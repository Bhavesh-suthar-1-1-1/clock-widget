package com.app.dialclock

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * SlatsDial.kt — featured lacquered slat clock.
 *
 * High-craft Canvas render: multi-layered lacquered rim with chamfered edge,
 * recessed porcelain dial dish, precision rotating hour & minute discs behind
 * 3D cylindrical vertical slats, and a beveled capsule time window.
 */
object SlatsDial {

    fun spinAngles(timeMillis: Long): Pair<Float, Float> {
        val s = timeMillis / 1000.0
        return Pair(
            ((s * 0.5) % 360.0).toFloat(),
            ((s * 6.0) % 360.0).toFloat()
        )
    }

    private val RED = 0xFFD32F2F.toInt()
    private val WHITE = 0xFFFFFFFF.toInt()
    private val INK = 0xFF141418.toInt()

    private fun shade(color: Int, f: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) * f).toInt().coerceIn(0, 255),
        (Color.green(color) * f).toInt().coerceIn(0, 255),
        (Color.blue(color) * f).toInt().coerceIn(0, 255)
    )

    private fun lighten(color: Int, f: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255),
        (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255),
        (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255)
    )

    fun render(sizePx: Int, time: Calendar, opts: DialSettings, accent: Int = RED): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val rimR = sizePx * 0.46f
        val faceR = sizePx * 0.395f

        if (opts.shadow) drawShadow(c, cx, cy, rimR, sizePx)
        drawRim(c, cx, cy, rimR, faceR, accent, sizePx)

        // Porcelain dial dish (skipped when faceColor==0: wallpaper pass).
        if (opts.faceColor != 0) c.drawCircle(cx, cy, faceR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                cx - faceR * 0.25f, cy - faceR * 0.30f, faceR * 1.38f,
                intArrayOf(WHITE, 0xFFF7F4F2.toInt(), 0xFFE2DDD9.toInt()),
                floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP
            )
        })

        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, faceR, Path.Direction.CW) })
        drawBezelTicks(c, cx, cy, faceR)
        drawRings(c, cx, cy, faceR, time)
        drawSlats(c, cx, cy, faceR, accent)
        drawFaceDepth(c, cx, cy, faceR)
        c.restore()

        drawCapsule(c, cx, cy, faceR, time, opts, accent)
        return bmp
    }

    private fun drawShadow(c: Canvas, cx: Float, cy: Float, rimR: Float, sizePx: Int) {
        val wide = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(88, 0, 0, 0)
            maskFilter = BlurMaskFilter(max(sizePx / 32f, 2f), BlurMaskFilter.Blur.NORMAL)
        }
        c.save()
        c.translate(sizePx * 0.012f, sizePx * 0.026f)
        c.drawCircle(cx, cy, rimR, wide)
        c.restore()

        val tight = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(95, 0, 0, 0)
            maskFilter = BlurMaskFilter(max(sizePx / 110f, 1f), BlurMaskFilter.Blur.NORMAL)
        }
        c.save()
        c.translate(0f, sizePx * 0.006f)
        c.drawCircle(cx, cy, rimR, tight)
        c.restore()
    }

    /** Multi-stop lacquered rim with chamfer highlight and recessed inner bezel wall. */
    private fun drawRim(c: Canvas, cx: Float, cy: Float, rimR: Float, faceR: Float, accent: Int, sizePx: Int) {
        val bright = lighten(accent, 0.42f)
        val light = lighten(accent, 0.22f)
        val dark = shade(accent, 0.56f)
        val deep = shade(accent, 0.38f)

        c.drawCircle(cx, cy, rimR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = SweepGradient(
                cx, cy,
                intArrayOf(light, accent, dark, deep, accent, bright, light),
                floatArrayOf(0f, 0.18f, 0.42f, 0.58f, 0.78f, 0.90f, 1f)
            )
        })

        // Outer polished bevel
        c.drawCircle(cx, cy, rimR - sizePx / 420f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = shade(accent, 0.48f)
            style = Paint.Style.STROKE
            strokeWidth = max(sizePx / 220f, 1f)
        })
        // Specular arc top-left
        val specRect = RectF(cx - rimR * 0.95f, cy - rimR * 0.95f, cx + rimR * 0.95f, cy + rimR * 0.95f)
        c.drawArc(specRect, 192f, 108f, false, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(95, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = max(sizePx / 150f, 1.2f)
            strokeCap = Paint.Cap.ROUND
        })
        // Recessed bezel step where the rim drops to the dial
        c.drawCircle(cx, cy, faceR + sizePx / 210f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(170, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = max(sizePx / 180f, 1.2f)
        })
    }

    private fun drawBezelTicks(c: Canvas, cx: Float, cy: Float, faceR: Float) {
        val thin = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(72, 0, 0, 0)
            strokeWidth = max(faceR * 0.006f, 0.8f)
            strokeCap = Paint.Cap.ROUND
        }
        val thick = Paint(thin).apply {
            color = Color.argb(135, 0, 0, 0)
            strokeWidth = max(faceR * 0.013f, 1.2f)
        }
        for (i in 0 until 60) {
            val big = i % 5 == 0
            val rad = Math.toRadians((i * 6.0) - 90.0)
            val r1 = faceR * 0.975f
            val r2 = faceR * (if (big) 0.920f else 0.945f)
            c.drawLine(
                (cx + r1 * cos(rad)).toFloat(), (cy + r1 * sin(rad)).toFloat(),
                (cx + r2 * cos(rad)).toFloat(), (cy + r2 * sin(rad)).toFloat(),
                if (big) thick else thin
            )
        }
    }

    private fun drawRings(c: Canvas, cx: Float, cy: Float, faceR: Float, time: Calendar) {
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(72, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = max(faceR * 0.007f, 0.9f)
        }
        c.drawCircle(cx, cy, faceR * 0.885f, ringPaint)
        c.drawCircle(cx, cy, faceR * 0.655f, ringPaint)
        c.drawCircle(cx, cy, faceR * 0.415f, ringPaint)

        val (hourAngle, minuteAngle) = spinAngles(time.timeInMillis)

        val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = INK
            textSize = faceR * 0.138f
            typeface = DialRenderer.chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
            textAlign = Paint.Align.CENTER
        }
        drawNumberRing(c, cx, cy, faceR * 0.77f, hourAngle, hourPaint) { i ->
            if (i == 0) "12" else i.toString()
        }

        val minPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = INK
            textSize = faceR * 0.106f
            typeface = DialRenderer.chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
            textAlign = Paint.Align.CENTER
        }
        drawNumberRing(c, cx, cy, faceR * 0.535f, minuteAngle, minPaint) { i ->
            val m = (i + 1) * 5
            "%02d".format(m)
        }
    }

    private fun drawNumberRing(
        c: Canvas, cx: Float, cy: Float, r: Float, baseAngle: Float,
        paint: Paint, label: (Int) -> String
    ) {
        for (i in 0 until 12) {
            val angle = i * 30f + baseAngle
            val rad = Math.toRadians((angle - 90f).toDouble())
            val x = (cx + r * cos(rad)).toFloat()
            val y = (cy + r * sin(rad)).toFloat()
            c.save()
            c.translate(x, y)
            c.rotate(angle)
            c.drawText(label(i), 0f, paint.textSize * 0.35f, paint)
            c.restore()
        }
    }

    private fun drawSlats(c: Canvas, cx: Float, cy: Float, faceR: Float, accent: Int) {
        val slatCount = 30
        val pitch = (2f * faceR) / slatCount
        val barW = pitch * 0.45f
        val spec = lighten(accent, 0.42f)
        val light = lighten(accent, 0.18f)
        val dark = shade(accent, 0.58f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(56, 0, 0, 0) }
        val slatPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        for (i in 0 until slatCount) {
            val x = cx - faceR + i * pitch + (pitch - barW) / 2f
            // Crisp cast shadow to the right onto the recessed number rings
            c.drawRoundRect(
                RectF(x + barW * 0.50f, cy - faceR, x + barW * 1.72f, cy + faceR),
                barW / 2f, barW / 2f, shadowPaint
            )
            slatPaint.shader = LinearGradient(
                x, 0f, x + barW, 0f,
                intArrayOf(light, spec, accent, dark),
                floatArrayOf(0f, 0.24f, 0.52f, 1f), Shader.TileMode.CLAMP
            )
            c.drawRoundRect(
                RectF(x, cy - faceR, x + barW, cy + faceR),
                barW / 2f, barW / 2f, slatPaint
            )
        }
    }

    private fun drawFaceDepth(c: Canvas, cx: Float, cy: Float, faceR: Float) {
        // Soft sapphire glass reflection
        c.drawRect(cx - faceR, cy - faceR, cx + faceR, cy + faceR, Paint().apply {
            shader = LinearGradient(
                cx - faceR * 0.65f, cy - faceR, cx + faceR * 0.25f, cy + faceR * 0.25f,
                intArrayOf(Color.argb(75, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        })
        // Deep inner rehaut vignette
        c.drawCircle(cx, cy, faceR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = faceR * 0.11f
            shader = RadialGradient(
                cx, cy, faceR * 1.04f,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(85, 0, 0, 0)),
                floatArrayOf(0f, 0.88f, 1f), Shader.TileMode.CLAMP
            )
        })
    }

    private fun drawCapsule(
        c: Canvas, cx: Float, cy: Float, faceR: Float, time: Calendar,
        opts: DialSettings, accent: Int
    ) {
        val h = faceR * 0.40f
        val rect = RectF(cx - faceR * 0.10f, cy - h / 2f, cx + faceR * 0.95f, cy + h / 2f)

        // Elevated shadow under the floating capsule
        c.save()
        c.translate(0f, h * 0.12f)
        c.drawRoundRect(rect, h / 2f, h / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(125, 0, 0, 0)
            maskFilter = BlurMaskFilter(max(h * 0.18f, 1.5f), BlurMaskFilter.Blur.NORMAL)
        })
        c.restore()

        // Porcelain capsule face
        c.drawRoundRect(rect, h / 2f, h / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom,
                intArrayOf(WHITE, 0xFFF5F2F0.toInt(), 0xFFEAE5E2.toInt()),
                floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP
            )
        })
        // Outer accent bezel + subtle inner highlight
        c.drawRoundRect(rect, h / 2f, h / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = max(faceR * 0.026f, 1.5f)
        })
        val innerEdge = RectF(rect.left + faceR * 0.018f, rect.top + faceR * 0.018f,
            rect.right - faceR * 0.018f, rect.bottom - faceR * 0.018f)
        c.drawRoundRect(innerEdge, (h / 2f) * 0.9f, (h / 2f) * 0.9f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(90, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = max(faceR * 0.008f, 0.8f)
        })

        val hour = if (opts.hour24) time.get(Calendar.HOUR_OF_DAY)
        else { val v = time.get(Calendar.HOUR); if (v == 0) 12 else v }
        val hh = "%02d".format(hour)
        val mm = "%02d".format(time.get(Calendar.MINUTE))
        val ss = "%02d".format(time.get(Calendar.SECOND))

        var ts = h * 0.60f
        val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = INK
            typeface = DialRenderer.chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
            textAlign = Paint.Align.LEFT
        }
        val secPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = shade(INK, 1.4f)
            typeface = DialRenderer.chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
            textAlign = Paint.Align.LEFT
        }
        fun layout() {
            digitPaint.textSize = ts
            secPaint.textSize = ts * 0.54f
        }
        fun groupWidth(): Float = digitPaint.measureText(hh) +
            digitPaint.measureText(mm) + ts * 0.42f +
            ts * 0.30f + secPaint.measureText(ss)
        layout()
        while (groupWidth() > rect.width() * 0.80f && ts > h * 0.2f) {
            ts *= 0.92f
            layout()
        }
        val total = groupWidth()
        var x = rect.centerX() - total / 2f
        val baseY = cy - (digitPaint.fontMetrics.ascent + digitPaint.fontMetrics.descent) / 2f
        c.drawText(hh, x, baseY, digitPaint)
        x += digitPaint.measureText(hh)
        val dotR = ts * 0.065f
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = accent }
        c.drawCircle(x + ts * 0.21f, cy - ts * 0.15f, dotR, dotPaint)
        c.drawCircle(x + ts * 0.21f, cy + ts * 0.15f, dotR, dotPaint)
        x += ts * 0.42f
        c.drawText(mm, x, baseY, digitPaint)
        x += digitPaint.measureText(mm)

        val secDotR = ts * 0.036f
        c.drawCircle(x + ts * 0.15f, cy - ts * 0.082f, secDotR, dotPaint)
        c.drawCircle(x + ts * 0.15f, cy + ts * 0.082f, secDotR, dotPaint)
        x += ts * 0.30f
        c.drawText(ss, x, baseY, secPaint)

        if (!opts.hour24) {
            val ap = if (time.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM"
            val tag = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = accent
                textSize = h * 0.17f
                typeface = DialRenderer.chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
                textAlign = Paint.Align.RIGHT
            }
            c.drawText(ap, rect.right - h * 0.42f, rect.top + h * 0.26f, tag)
        }
    }
}
