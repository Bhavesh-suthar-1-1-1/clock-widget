package com.app.dialclock

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object DialRealism {

    /** The watch is drawn at this scale when the strap is on, so the strap can run off the widget edge. */
    const val BODY_SCALE = 0.78f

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

    // ---------------------------------------------------------------- hands

    /** Faceted horological hand (0 deg = 12 o'clock) with a counterweight tail, dual-facet bevel, and crisp shadow. */
    private fun drawTapered(
        c: Canvas, cx: Float, cy: Float, angleDeg: Double,
        length: Float, baseW: Float, tail: Float,
        color: Int, size: Int, lume: Boolean, glow: Boolean
    ) {
        val m = Matrix().apply { setRotate(angleDeg.toFloat(), cx, cy) }
        val tipW = baseW * 0.22f
        val shoulderY = cy - length * 0.08f
        val body = Path().apply {
            moveTo(cx - baseW * 0.36f, cy + tail)
            lineTo(cx - baseW * 0.54f, shoulderY)
            lineTo(cx - tipW / 2f, cy - length)
            lineTo(cx, cy - length * 1.02f)
            lineTo(cx + tipW / 2f, cy - length)
            lineTo(cx + baseW * 0.54f, shoulderY)
            lineTo(cx + baseW * 0.36f, cy + tail)
            close()
        }
        body.transform(m)

        // Directional drop shadow (light from top-left), or colored halo on Neon.
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            if (glow) {
                this.color = Color.argb(185, Color.red(color), Color.green(color), Color.blue(color))
                maskFilter = BlurMaskFilter(max(size / 38f, 2f), BlurMaskFilter.Blur.NORMAL)
            } else {
                this.color = Color.argb(95, 0, 0, 0)
                maskFilter = BlurMaskFilter(max(size / 220f, 1.2f), BlurMaskFilter.Blur.NORMAL)
            }
        }
        c.save()
        if (!glow) c.translate(size / 220f, size / 180f)
        c.drawPath(body, shadow)
        c.restore()

        // Base fill
        c.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = color })

        if (lume) {
            // Luminous Super-LumiNova channel along the outer blade
            fun widthAt(t: Float) = (baseW + (tipW - baseW) * t) * 0.42f
            val w0 = widthAt(0.28f)
            val w1 = widthAt(0.90f)
            val strip = Path().apply {
                moveTo(cx - w0 / 2f, cy - length * 0.28f)
                lineTo(cx - w1 / 2f, cy - length * 0.90f)
                lineTo(cx, cy - length * 0.93f)
                lineTo(cx + w1 / 2f, cy - length * 0.90f)
                lineTo(cx + w0 / 2f, cy - length * 0.28f)
                close()
            }
            strip.transform(m)
            c.drawPath(strip, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                this.color = 0xFFEAF6C4.toInt()
                setShadowLayer(max(size / 180f, 1f), 0f, 0f, Color.argb(90, 220, 255, 160))
            })
        } else {
            // Dual-facet Dauphine bevel: left facet catches light, right facet falls into subtle shade
            val leftFacet = Path().apply {
                moveTo(cx, cy + tail * 0.9f)
                lineTo(cx - baseW * 0.50f, shoulderY)
                lineTo(cx - tipW / 2f, cy - length)
                lineTo(cx, cy - length * 1.02f)
                close()
            }
            leftFacet.transform(m)
            val rightFacet = Path().apply {
                moveTo(cx, cy + tail * 0.9f)
                lineTo(cx, cy - length * 1.02f)
                lineTo(cx + tipW / 2f, cy - length)
                lineTo(cx + baseW * 0.50f, shoulderY)
                close()
            }
            rightFacet.transform(m)
            val lum = Color.luminance(color)
            c.drawPath(leftFacet, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                this.color = if (lum > 0.5f) lighten(color, 0.25f) else Color.argb(46, 255, 255, 255)
            })
            c.drawPath(rightFacet, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                this.color = if (lum > 0.5f) shade(color, 0.86f) else Color.argb(45, 0, 0, 0)
            })
            // Crisp center spine catchlight
            val ridge = Path().apply {
                moveTo(cx, cy + tail * 0.4f)
                lineTo(cx, cy - length * 0.99f)
            }
            ridge.transform(m)
            c.drawPath(ridge, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(size / 500f, 0.8f)
                this.color = Color.argb(75, 255, 255, 255)
            })
        }
    }

    /** Needle seconds hand with a ringed counterweight tail and subtle floating shadow. */
    private fun drawSecond(c: Canvas, cx: Float, cy: Float, angleDeg: Double, length: Float, size: Int, color: Int) {
        val rad = Math.toRadians(angleDeg)
        val dx = sin(rad).toFloat()
        val dy = -cos(rad).toFloat()
        val tail = length * 0.24f
        val line = Path().apply {
            moveTo(cx - dx * tail, cy - dy * tail)
            lineTo(cx + dx * length, cy + dy * length)
        }
        val sw = max(size / 250f, 1.2f)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sw
            this.color = Color.argb(85, 0, 0, 0)
            maskFilter = BlurMaskFilter(max(size / 240f, 1f), BlurMaskFilter.Blur.NORMAL)
        }
        c.save()
        c.translate(size / 180f, size / 150f)
        c.drawPath(line, shadow)
        c.drawCircle(cx - dx * tail * 0.78f, cy - dy * tail * 0.78f, size / 145f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                this.color = Color.argb(85, 0, 0, 0)
                maskFilter = BlurMaskFilter(max(size / 240f, 1f), BlurMaskFilter.Blur.NORMAL)
            })
        c.restore()

        c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            this.color = color
        })
        val cwX = cx - dx * tail * 0.78f
        val cwY = cy - dy * tail * 0.78f
        c.drawCircle(cwX, cwY, size / 145f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = color })
        c.drawCircle(cwX, cwY, size / 320f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = shade(color, 0.72f) })
    }

    /** Multi-stage machined centre pinion cap with metallic bezel and specular highlight. */
    private fun drawCenterCap(c: Canvas, cx: Float, cy: Float, size: Int, color: Int) {
        val r = max(size / 68f, 3f)
        c.drawCircle(cx + size / 260f, cy + size / 220f, r * 1.05f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = Color.argb(110, 0, 0, 0)
            maskFilter = BlurMaskFilter(max(size / 220f, 1f), BlurMaskFilter.Blur.NORMAL)
        })
        // Outer metallic collar
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                cx - r * 0.35f, cy - r * 0.35f, r * 1.4f,
                intArrayOf(lighten(color, 0.45f), color, shade(color, 0.55f)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
        })
        // Inner jewel/pinion dot
        c.drawCircle(cx, cy, r * 0.42f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = shade(color, 0.48f)
        })
        c.drawCircle(cx - r * 0.24f, cy - r * 0.24f, r * 0.22f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = Color.argb(150, 255, 255, 255)
        })
    }

    /** Hour + minute (+ optional second) hands and the centre cap, in one call. */
    fun drawHands(
        c: Canvas, cx: Float, cy: Float, r: Float, size: Int, time: Calendar,
        handColor: Int, secondColor: Int, showSecond: Boolean,
        hours24: Boolean = false, thin: Boolean = false,
        lume: Boolean = false, glow: Boolean = false, sweep: Boolean = false
    ) {
        val hour = time.get(Calendar.HOUR_OF_DAY)
        val min = time.get(Calendar.MINUTE)
        val sec = time.get(Calendar.SECOND)
        val secF = if (sweep) sec + time.get(Calendar.MILLISECOND) / 1000f else sec.toFloat()
        val hourAngle = if (hours24) (hour + min / 60.0) / 24.0 * 360.0
        else ((hour % 12) + min / 60.0) / 12.0 * 360.0
        val minAngle = (min + secF / 60.0) / 60.0 * 360.0
        val k = if (thin) 0.78f else 1f
        drawTapered(c, cx, cy, hourAngle, r * 0.53f, size / 48f * k, r * 0.14f, handColor, size, lume, glow)
        drawTapered(c, cx, cy, minAngle, r * 0.78f, size / 66f * k, r * 0.16f, handColor, size, lume, glow)
        if (showSecond) drawSecond(c, cx, cy, secF / 60.0 * 360.0, r * 0.84f, size, secondColor)
        drawCenterCap(c, cx, cy, size, secondColor)
    }

    // ---------------------------------------------------------------- dial grain

    /** Subtle sand-blasted / micro-enamel grain tile, built once. */
    private val grainTile: Bitmap by lazy {
        val n = 128
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(7L)
        for (y in 0 until n) for (x in 0 until n) {
            val v = rnd.nextInt(100)
            b.setPixel(x, y, when {
                v < 8 -> Color.argb(16, 255, 255, 255)
                v < 16 -> Color.argb(12, 0, 0, 0)
                else -> Color.TRANSPARENT
            })
        }
        b
    }

    fun drawGrain(c: Canvas, facePath: Path, size: Int) {
        c.save()
        c.clipPath(facePath)
        val k = max(1f, size / 600f)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(grainTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply { setScale(k, k) })
            }
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        c.restore()
    }

    // ---------------------------------------------------------------- strap

    fun strapColor(dial: Dial): Int = when {
        dial.kind == DialKind.KLOKERS -> 0xFF62656B.toInt()            // slate fabric NATO (Klokers original)
        dial.kind == DialKind.BIG_HOUR -> 0xFFEAECEF.toInt()           // matte FKM rubber
        dial.kind == DialKind.DIGITAL -> 0xFF53341A.toInt()            // espresso leather
        dial.kind == DialKind.CHRONO -> 0xFF5A371C.toInt()             // saddle brown leather
        dial.kind == DialKind.PLANET -> 0xFF1A2238.toInt()             // midnight alligator-tone leather
        Color.luminance(dial.face) < 0.2f -> 0xFF1E2026.toInt()        // obsidian leather
        else -> 0xFF8F572B.toInt()                                     // cognac leather
    }

    /** Tactile strap (leather with saddle stitching, or woven NATO for Klokers), fading at edges. */
    fun drawStrap(c: Canvas, size: Int, base: Int, aspect: Float = 1f) {
        val cx = size / 2f
        val w = size * 0.34f * BODY_SCALE * aspect * 0.97f
        val left = cx - w / 2f
        val right = cx + w / 2f
        val s = size.toFloat()

        // Cylindrical strap curvature shading + subtle bevel edges
        c.drawRect(left, 0f, right, s, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(
                left, 0f, right, 0f,
                intArrayOf(
                    shade(base, 0.58f),
                    shade(base, 0.85f),
                    lighten(base, 0.12f),
                    shade(base, 0.85f),
                    shade(base, 0.58f)
                ),
                floatArrayOf(0f, 0.16f, 0.5f, 0.84f, 1f), Shader.TileMode.CLAMP
            )
        })

        // Subtle horizontal grain / weave bands for tactile materiality
        val weavePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(16, 0, 0, 0)
            strokeWidth = max(size / 360f, 1f)
        }
        val step = max(size / 95f, 3f)
        var yy = 0f
        while (yy < s) {
            c.drawLine(left + w * 0.04f, yy, right - w * 0.04f, yy, weavePaint)
            yy += step
        }

        // Crisp recessed edge groove + saddle stitch
        val groove = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(size / 420f, 0.8f)
            color = shade(base, 0.45f)
        }
        val inset = w * 0.11f
        c.drawLine(left + inset, 0f, left + inset, s, groove)
        c.drawLine(right - inset, 0f, right - inset, s, groove)

        val stitch = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(size / 300f, 1.1f)
            strokeCap = Paint.Cap.ROUND
            color = lighten(base, 0.45f)
            pathEffect = DashPathEffect(floatArrayOf(size / 54f, size / 75f), 0f)
        }
        c.drawLine(left + inset, 0f, left + inset, s, stitch)
        c.drawLine(right - inset, 0f, right - inset, s, stitch)

        // Contact shadow from the watch case onto the strap (top and bottom springbar zone)
        val caseEdgeTop = s * (0.5f - 0.44f * BODY_SCALE)
        val caseEdgeBot = s * (0.5f + 0.44f * BODY_SCALE)
        val bandShadow = s * 0.055f
        c.drawRect(left, caseEdgeTop - bandShadow, right, caseEdgeTop + bandShadow * 0.4f, Paint().apply {
            shader = LinearGradient(
                0f, caseEdgeTop - bandShadow, 0f, caseEdgeTop + bandShadow * 0.4f,
                Color.TRANSPARENT, Color.argb(120, 0, 0, 0), Shader.TileMode.CLAMP
            )
        })
        c.drawRect(left, caseEdgeBot - bandShadow * 0.4f, right, caseEdgeBot + bandShadow, Paint().apply {
            shader = LinearGradient(
                0f, caseEdgeBot - bandShadow * 0.4f, 0f, caseEdgeBot + bandShadow,
                Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        })

        // Fade the strap out smoothly at the widget's top and bottom edges
        val fadeLen = s * 0.17f
        c.drawRect(left, 0f, right, fadeLen, Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            shader = LinearGradient(0f, 0f, 0f, fadeLen, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        })
        c.drawRect(left, s - fadeLen, right, s, Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            shader = LinearGradient(0f, s - fadeLen, 0f, s, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        })
    }
}
