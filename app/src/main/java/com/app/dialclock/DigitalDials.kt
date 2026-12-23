package com.app.dialclock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.min

/**
 * DigitalDials.kt — 19 digital clock styles — 10 in the gallery, all 19 in the Studio.
 *
 * Every style is drawn here in code (system font families + Canvas effects).
 * Nothing is copied from any other widget app: the fonts are Android's own
 * families and the pixel / dot / segment digits are drawn from the grids
 * below, which were made for this app.
 *
 * A style is: font family + weight + effect + colours + texture.
 * All 19 differ in that combination — no two are alike.
 */
object DigitalDials {

    enum class Effect {
        FILL, OUTLINE, GLOW, GRADIENT, PIXEL, DOTS, SEGMENT, STRIPES,
        WAVY, GEOMETRIC, BLOCK, DUAL_TONE, RAINBOW, SHADOW, FLIP
    }

    enum class Texture { SOLID, GRADIENT_BG, GRAIN, FROSTED, NEON }

    data class DigitalStyle(
        val id: String,
        val name: String,
        val family: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val effect: Effect,
        val fg: Int,
        val bg: Int,
        val accent: Int,
        val texture: Texture = Texture.SOLID,
        val showDate: Boolean = false,
        /** v3.2: false = hidden from the main gallery. The design is still a
         *  full dial — it stays in the Studio's Digital list, so it can be
         *  picked there and applied to the widget. */
        val featured: Boolean = true
    )

    // ---- colour helpers -------------------------------------------------
    private fun shade(color: Int, f: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) * f).toInt().coerceIn(0, 255),
        (Color.green(color) * f).toInt().coerceIn(0, 255),
        (Color.blue(color) * f).toInt().coerceIn(0, 255)
    )

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val CHARCOAL = 0xFF1C1C1E.toInt()
    private const val GOLD = 0xFFD4AF37.toInt()
    private const val ORANGE = 0xFFFF7A00.toInt()
    private const val CYAN = 0xFF00E5FF.toInt()

    // v3.8: only one digital clock is kept — "Black" (dig12). The other
    // 18 styles were removed at Bhavesh's word ("remove all digital clocks
    // but keep 1 digital clock"). The Studio customises this one instead.
    // v3.9.3: the Flip Clock (flip01) joins it — the old HTC Sense flip
    // clock from his screenshot: two white tiles, bold black digits, a
    // split line across each tile. Purely additive; dig12 is untouched.
    val STYLES: List<DigitalStyle> = listOf(
        DigitalStyle("dig12", "Black", "sans-serif-black", effect = Effect.FILL, fg = WHITE, bg = BLACK, accent = WHITE, showDate = true),
        DigitalStyle("flip01", "Flip Clock", "sans-serif-black", effect = Effect.FLIP, fg = BLACK, bg = WHITE, accent = BLACK, showDate = true)
    )

    fun byId(id: String): DigitalStyle? = STYLES.firstOrNull { it.id == id }

    /** Styles shown in the main gallery (the rest live in the Studio). */
    val FEATURED_IDS: Set<String> = STYLES.filter { it.featured }.map { it.id }.toSet()

    /** Custom overrides: palette accent / face / hands and the chosen
     * numeral typeface, resolved onto a copy so the built-in styles
     * themselves never change. The text colours are then run through
     * the contrast check: the face is translucent over the wallpaper,
     * so the text must be readable on the face the eye actually sees
     * (face colour at its opacity, over the Studio's background
     * luminance) — not just on the designed face. A style's own colours
     * survive whenever they already contrast; a saved override that
     * would be invisible is flipped to white or near-black instead. */
    fun resolved(s: DigitalStyle, opts: DialSettings, time: Calendar): DigitalStyle {
        // Auto day & night (v3.9.5): flip the style's own background
        // between light and dark by phase. The text colours are
        // re-checked for contrast against the flipped face below, so
        // digits stay readable in both phases. An explicit Studio face
        // colour still wins.
        val base = if (opts.faceColor == null) {
            when (DialRenderer.dayNightNight(time, opts)) {
                true -> if (DialRenderer.luminance(s.bg) > 0.5f) s.copy(bg = 0xFF1C1C1E.toInt()) else s
                false -> if (DialRenderer.luminance(s.bg) < 0.5f) s.copy(bg = 0xFFFFFFFF.toInt()) else s
                null -> s
            }
        } else s
        val bg = opts.faceColor ?: base.bg
        val alpha = DialRenderer.faceAlpha(opts)
        val faceLum = DialRenderer.luminance(bg)
        return base.copy(
            bg = bg,
            fg = DialRenderer.readableTextOn(opts.handsColor ?: base.fg, faceLum, alpha, opts.backgroundLum),
            accent = DialRenderer.readableTextOn(opts.accentColor ?: base.accent, faceLum, alpha, opts.backgroundLum),
            family = opts.fontFamily ?: base.family
        )
    }

    // ---- time text ------------------------------------------------------
    private fun hourStr(time: Calendar, hour24: Boolean): String {
        val h = if (hour24) time.get(Calendar.HOUR_OF_DAY)
        else { val v = time.get(Calendar.HOUR); if (v == 0) 12 else v }
        return "%02d".format(h)
    }

    private fun timeText(time: Calendar, hour24: Boolean, showColon: Boolean = true): String =
        "${hourStr(time, hour24)}${if (showColon) ":" else " "}%02d".format(time.get(Calendar.MINUTE))

    /** The style's typeface at the Studio weight. No weight picked yet =
     * the style's own weight (bold styles stay bold, light ones stay light). */
    private fun typefaceOf(s: DigitalStyle, opts: DialSettings): Typeface {
        val weight = opts.fontWeight ?: if (s.bold) 0.8f else 0.45f
        return DialRenderer.weightedTypeface(s.family, weight, s.italic)
    }

    // ---- 5x7 pixel font (digits only; ':' is two dots) -------------------
    // Each digit is 7 rows of 5 cells, '#' = on.
    private val PIXEL_FONT: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to arrayOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '3' to arrayOf("11111", "00010", "00100", "00010", "00001", "10001", "01110"),
        '4' to arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100")
    )

    // ---- seven-segment map (same layout as the classic Seiko LCD) --------
    private val SEG: Map<Char, BooleanArray> = mapOf(
        '0' to booleanArrayOf(true, true, true, true, true, true, false),
        '1' to booleanArrayOf(false, true, true, false, false, false, false),
        '2' to booleanArrayOf(true, true, false, true, true, false, true),
        '3' to booleanArrayOf(true, true, true, true, false, false, true),
        '4' to booleanArrayOf(false, true, true, false, false, true, true),
        '5' to booleanArrayOf(true, false, true, true, false, true, true),
        '6' to booleanArrayOf(true, false, true, true, true, true, true),
        '7' to booleanArrayOf(true, true, true, false, false, false, false),
        '8' to booleanArrayOf(true, true, true, true, true, true, true),
        '9' to booleanArrayOf(true, true, true, true, false, true, true)
    )

    // ---- flip clock (v3.9.3) --------------------------------------------
    /**
     * One flip animation: the clock goes from [oldTime] to [newTime].
     * [phase] is the EASED progress, 0..1 — the caller eases it (fast
     * start, soft landing); drawFlip uses it raw. Only digits that
     * differ between the two times animate; the rest stay put.
     */
    data class FlipAnim(val oldTime: Calendar, val newTime: Calendar, val phase: Float)

    /** Ease-out cubic: fast start, soft landing — the flap's motion. */
    fun easeOutCubic(t: Float): Float {
        val u = (1f - t.coerceIn(0f, 1f))
        return 1f - u * u * u
    }

    // ---- entry points ----------------------------------------------------
    /** Draw inside the square watch face (gallery previews + square widget). */
    fun draw(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings, flip: FlipAnim? = null) {
        val s = byId(dial.style)?.let { resolved(it, opts, time) } ?: return
        val cx = size / 2f
        val cy = size / 2f
        val rect = RectF(cx - faceR, cy - faceR, cx + faceR, cy + faceR)
        c.save()
        c.clipPath(shapePath(rect, opts.digitalShape, faceR * 0.30f))
        drawInto(c, rect, s, time, opts, faceR * 0.30f, flip)
        c.restore()
    }

    /** Draw across a full rectangle (responsive wide/tall widget). */
    fun drawRect(c: Canvas, w: Int, h: Int, time: Calendar, opts: DialSettings, style: DigitalStyle, flip: FlipAnim? = null) {
        val pad = min(w, h) * 0.04f
        val rect = RectF(pad, pad, w - pad, h - pad)
        c.save()
        c.clipPath(shapePath(rect, opts.digitalShape, min(w, h) * 0.12f))
        drawInto(c, rect, resolved(style, opts, time), time, opts, min(w, h) * 0.12f, flip)
        c.restore()
    }

    // ---- v3.16: digital container shapes (WidgetVerse-style) ------------
    /**
     * The clip outline for a digital clock. SQUIRCLE is the shipped look
     * (the old round-rect clip, same corner radius), so the default
     * renders exactly as before. The wavy shapes are polar outlines —
     * radius varies around the circle — which read as Cookie / Flower /
     * Clover / Sunny / Pebble on a square face and as a wavy ellipse
     * on a wide/tall one.
     */
    fun shapePath(rect: RectF, shape: DigitalShape, corner: Float): Path {
        val p = Path()
        when (shape) {
            DigitalShape.SQUIRCLE -> p.addRoundRect(rect, corner, corner, Path.Direction.CW)
            DigitalShape.ROUNDED -> p.addRoundRect(rect, corner * 0.45f, corner * 0.45f, Path.Direction.CW)
            DigitalShape.CIRCLE -> p.addOval(rect, Path.Direction.CW)
            DigitalShape.DIAMOND -> {
                p.moveTo(rect.centerX(), rect.top)
                p.lineTo(rect.right, rect.centerY())
                p.lineTo(rect.centerX(), rect.bottom)
                p.lineTo(rect.left, rect.centerY())
                p.close()
            }
            DigitalShape.HEART -> heartPath(p, rect)
            DigitalShape.COOKIE -> wavyPath(p, rect, bumps = 6, amp = 0.045f)
            DigitalShape.FLOWER -> wavyPath(p, rect, bumps = 8, amp = 0.075f)
            DigitalShape.CLOVER -> wavyPath(p, rect, bumps = 4, amp = 0.09f)
            DigitalShape.SUNNY -> wavyPath(p, rect, bumps = 12, amp = 0.05f)
            DigitalShape.PEBBLE -> wavyPath(p, rect, bumps = 3, amp = 0.07f)
        }
        return p
    }

    private fun wavyPath(p: Path, rect: RectF, bumps: Int, amp: Float) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val rx = rect.width() / 2f
        val ry = rect.height() / 2f
        val steps = 72
        for (i in 0..steps) {
            val th = (i.toFloat() / steps) * 2f * Math.PI.toFloat()
            val w = 1f + amp * kotlin.math.cos(bumps * th)
            val x = cx + rx * w * kotlin.math.cos(th)
            val y = cy + ry * w * kotlin.math.sin(th)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun heartPath(p: Path, rect: RectF) {
        val x = rect.left
        val y = rect.top
        val w = rect.width()
        val h = rect.height()
        p.moveTo(x + w * 0.5f, y + h * 0.92f)
        p.cubicTo(x + w * 0.08f, y + h * 0.55f, x + w * 0.02f, y + h * 0.28f, x + w * 0.18f, y + h * 0.10f)
        p.cubicTo(x + w * 0.32f, y - h * 0.04f, x + w * 0.46f, y + h * 0.10f, x + w * 0.5f, y + h * 0.22f)
        p.cubicTo(x + w * 0.54f, y + h * 0.10f, x + w * 0.68f, y - h * 0.04f, x + w * 0.82f, y + h * 0.10f)
        p.cubicTo(x + w * 0.98f, y + h * 0.28f, x + w * 0.92f, y + h * 0.55f, x + w * 0.5f, y + h * 0.92f)
        p.close()
    }

    // ---- weather + battery line (v3.9.5) -------------------------------
    /** Which info parts a layout shows. The layout-specific ones
     * (TIME_BATTERY, TIME_WEATHER, STACKED_ALL) still respect the
     * user's weather/battery toggles — turning one off leaves that
     * layout's line empty rather than forcing it on. */
    private fun infoParts(opts: DialSettings): List<String> {
        val parts = mutableListOf<String>()
        when (opts.digitalLayout) {
            DigitalLayout.TIME_BATTERY -> {
                if (opts.showBattery) opts.batteryPct?.let { parts.add("$it%") }
            }
            DigitalLayout.TIME_WEATHER -> {
                if (opts.showWeather) opts.weatherLine?.let { parts.add(it) }
            }
            DigitalLayout.STACKED_ALL -> {
                if (opts.showBattery) opts.batteryPct?.let { parts.add("$it%") }
            }
            else -> {
                if (opts.showWeather) opts.weatherLine?.let { parts.add(it) }
                if (opts.showBattery) opts.batteryPct?.let { parts.add("$it%") }
            }
        }
        return parts
    }

    /** v3.16: does this layout show a date line under the time?
     * TIME_BATTERY and TIME_WEATHER show only their one line;
     * DATE_RING carries the date on the ring instead. */
    private fun layoutShowsDate(s: DigitalStyle, opts: DialSettings): Boolean =
        s.showDate && opts.dateWindow && opts.digitalLayout != DigitalLayout.TIME_BATTERY
            && opts.digitalLayout != DigitalLayout.TIME_WEATHER
            && opts.digitalLayout != DigitalLayout.DATE_RING

    /** One line under the date: "25° Clear • 78%". Only the parts that
     * are on and have data are shown; with neither, nothing is drawn —
     * the dial looks exactly as before. The caller passes the baseline,
     * below the date so the two lines never overlap. */
    private fun drawInfoLine(c: Canvas, rect: RectF, s: DigitalStyle, opts: DialSettings, y: Float, parts: List<String> = infoParts(opts)) {
        if (parts.isEmpty()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(170, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg))
            textSize = rect.height() * 0.052f
            typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.10f
        }
        c.drawText(parts.joinToString("  •  "), rect.centerX(), y, p)
    }

    /** v3.16 DATE_RING layout: a ring around the time with the date on
     * it and a day-of-month progress arc in the accent colour. */
    private fun drawDateRing(c: Canvas, rect: RectF, s: DigitalStyle, time: Calendar, opts: DialSettings) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val r = min(rect.width(), rect.height()) * 0.46f
        val faint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(70, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg))
            style = Paint.Style.STROKE
            strokeWidth = rect.height() * 0.018f
        }
        c.drawCircle(cx, cy, r, faint)
        val daysInMonth = time.getActualMaximum(Calendar.DAY_OF_MONTH)
        val sweep = 360f * time.get(Calendar.DAY_OF_MONTH) / daysInMonth
        val arc = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = s.accent
            style = Paint.Style.STROKE
            strokeWidth = rect.height() * 0.022f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, sweep, false, arc)
        val date = SimpleDateFormat("d MMM", Locale.ENGLISH)
            .format(time.time).uppercase(Locale.ENGLISH)
        val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = s.fg
            textSize = rect.height() * 0.062f
            typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.14f
        }
        c.drawText(date, cx, cy - r * 0.78f, dp)
    }

    // ---- core layout ------------------------------------------------------
    private fun drawInto(c: Canvas, rect: RectF, s: DigitalStyle, time: Calendar, opts: DialSettings, corner: Float, flip: FlipAnim? = null) {
        // Flip Clock: no frosted panel — the tiles float on the wallpaper
        // like the HTC screenshot. Face colour still recolours the tiles
        // and hands colour the digits, through resolved().
        if (s.effect == Effect.FLIP) {
            drawFlip(c, rect, s, time, opts, flip)
            return
        }
        drawBackground(c, rect, s, corner, opts)
        val text = timeText(time, opts.hour24, opts.showColon)
        val cx = rect.centerX()
        val layout = opts.digitalLayout
        val stackedAll = layout == DigitalLayout.STACKED_ALL
        val ring = layout == DigitalLayout.DATE_RING
        // Date line takes room below the time; shift the time up a little then.
        // The date only shows when the style draws one AND the user wants dates
        // AND this layout carries a date line (see layoutShowsDate).
        // STACKED_ALL stacks three rows, so the time sits higher still.
        val showDate = layoutShowsDate(s, opts)
        val cy = rect.centerY() - when {
            stackedAll -> rect.height() * 0.16f
            showDate -> rect.height() * 0.055f
            else -> 0f
        }
        if (ring) drawDateRing(c, rect, s, time, opts)
        // The ring eats the sides, so the time shrinks a little in that layout.
        drawTime(c, rect, cx, cy, text, s, time, opts, if (ring) 0.78f else 0.88f)
        if (showDate) {
            val date = SimpleDateFormat("EEE d MMM", Locale.ENGLISH)
                .format(time.time).uppercase(Locale.ENGLISH)
            val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(190, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg))
                textSize = rect.height() * 0.062f
                // v3.9.2: date follows the Studio font like the time does.
                typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.14f
            }
            c.drawText(date, cx, rect.centerY() + rect.height() * (if (stackedAll) 0.14f else 0.30f), dp)
        }
        drawInfoLine(c, rect, s, opts, rect.centerY() + rect.height() * when {
            stackedAll -> 0.30f
            showDate -> 0.40f
            else -> 0.30f
        })
    }

    // ---- flip clock (v3.9.3) --------------------------------------------
    /**
     * The HTC Sense flip clock from his screenshot: two tiles (HH, MM),
     * bold digits, a split line across each tile, floating on the
     * wallpaper with no panel. Date line below, Studio font, like the
     * other digital dials. Time size scales the tiles.
     *
     * Animation: only digits that changed move. A changing digit's top
     * half squashes away (old digit, phase 0→0.5, darkening as it falls)
     * while the bottom half still shows the old digit; past the midpoint
     * the top half shows the new digit and the bottom half expands in
     * (new digit, phase 0.5→1). The bottom switch starts at 0.45 so the
     * tile is never blank at the midpoint. Phase is eased by the caller
     * (fast start, soft landing); this function uses it raw.
     */
    private fun drawFlip(c: Canvas, rect: RectF, s: DigitalStyle, time: Calendar, opts: DialSettings, flip: FlipAnim?) {
        val oldTime = flip?.oldTime ?: time
        val newTime = flip?.newTime ?: time
        val phase = flip?.phase?.coerceIn(0f, 1f) ?: 1f
        val hhOld = hourStr(oldTime, opts.hour24)
        val mmOld = "%02d".format(oldTime.get(Calendar.MINUTE))
        val hhNew = hourStr(newTime, opts.hour24)
        val mmNew = "%02d".format(newTime.get(Calendar.MINUTE))

        val showDate = layoutShowsDate(s, opts)
        val sidePad = rect.width() * 0.035f
        val gap = rect.width() * 0.035f
        val tileW = (rect.width() - 2 * sidePad - gap) / 2f
        val availH = rect.height() * (if (showDate) 0.52f else 0.62f)
        val tileH = (min(tileW * 0.78f, availH) * opts.digitalScale).coerceIn(rect.height() * 0.20f, availH)
        val tileTop = rect.centerY() - tileH / 2f - if (showDate) rect.height() * 0.06f else 0f
        val corner = tileH * 0.09f

        // Digit size: two bold digits fill the tile width.
        val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = s.fg
            textAlign = Paint.Align.CENTER
            typeface = typefaceOf(s, opts)
        }
        var ts = tileH * 0.68f
        digitPaint.textSize = ts
        while (digitPaint.measureText("88") > tileW * 0.86f && ts > tileH * 0.30f) {
            ts *= 0.92f
            digitPaint.textSize = ts
        }

        val leftX = rect.left + sidePad
        val rightX = leftX + tileW + gap
        drawFlipTile(c, RectF(leftX, tileTop, leftX + tileW, tileTop + tileH), hhOld, hhNew, phase, digitPaint, s.bg, corner)
        drawFlipTile(c, RectF(rightX, tileTop, rightX + tileW, tileTop + tileH), mmOld, mmNew, phase, digitPaint, s.bg, corner)

        // AM / PM for 12-hour mode, small, top-right.
        if (!opts.hour24) {
            val ampm = if (newTime.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM"
            val ap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(200, Color.red(s.accent), Color.green(s.accent), Color.blue(s.accent))
                textSize = rect.height() * 0.075f
                typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
                textAlign = Paint.Align.RIGHT
            }
            c.drawText(ampm, rect.right - sidePad, rect.top + rect.height() * 0.09f, ap)
        }

        if (showDate) {
            val date = SimpleDateFormat("EEE d MMM", Locale.ENGLISH)
                .format(newTime.time).uppercase(Locale.ENGLISH)
            val dp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(190, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg))
                textSize = rect.height() * 0.062f
                // v3.9.2: date follows the Studio font like the time does.
                typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.14f
            }
            c.drawText(date, rect.centerX(), rect.centerY() + rect.height() * 0.30f, dp)
        }
        drawInfoLine(c, rect, s, opts, rect.centerY() + rect.height() * (if (showDate) 0.40f else 0.30f))
    }

    /** One tile (two digits) with the tactile split-flap look and metallic side hinge pins. */
    private fun drawFlipTile(c: Canvas, tile: RectF, oldDigits: String, newDigits: String, phase: Float, digitPaint: Paint, tileColor: Int, corner: Float) {
        val lum = DialRenderer.luminance(tileColor)
        val darkTile = lum < 0.35f
        // Stacked card edge + soft drop shadow under the tile.
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(115, 0, 0, 0) }
        c.drawRoundRect(
            RectF(tile.left, tile.top + tile.height() * 0.045f, tile.right, tile.bottom + tile.height() * 0.045f),
            corner, corner, shadow
        )
        // Subtle second flap card peeking beneath
        c.drawRoundRect(
            RectF(tile.left + tile.width() * 0.02f, tile.top + tile.height() * 0.02f,
                tile.right - tile.width() * 0.02f, tile.bottom + tile.height() * 0.022f),
            corner, corner, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = shade(tileColor, 0.70f) }
        )
        // Tile body: top lit, bottom shaded.
        val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(
                tile.left, tile.top, tile.left, tile.bottom,
                intArrayOf(
                    if (darkTile) Color.rgb(
                        (Color.red(tileColor) + 18).coerceAtMost(255),
                        (Color.green(tileColor) + 18).coerceAtMost(255),
                        (Color.blue(tileColor) + 22).coerceAtMost(255)
                    ) else shade(tileColor, 1.04f),
                    tileColor,
                    shade(tileColor, 0.78f)
                ),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRoundRect(tile, corner, corner, body)

        // Subtle crisp rim border around the card
        c.drawRoundRect(tile, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (darkTile) Color.argb(60, 255, 255, 255) else Color.argb(45, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = maxOf(tile.height() * 0.010f, 1.2f)
        })

        val midY = tile.centerY()
        for (j in 0..1) {
            val cellLeft = tile.left + j * tile.width() / 2f
            val cellRight = cellLeft + tile.width() / 2f
            val cx = (cellLeft + cellRight) / 2f
            drawFlipDigit(c, cellLeft, cellRight, tile.top, tile.bottom, midY,
                oldDigits.getOrElse(j) { ' ' }, newDigits.getOrElse(j) { ' ' }, phase, digitPaint, cx)
        }

        // Top light, bottom shade — the depth in the photo. Clipped to the tile so the split line stays straight.
        c.save()
        c.clipPath(android.graphics.Path().apply {
            addRoundRect(tile, corner, corner, android.graphics.Path.Direction.CW)
        })
        val topLight = Paint().apply {
            shader = LinearGradient(
                tile.left, tile.top, tile.left, midY,
                intArrayOf(Color.argb(32, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(tile.left, tile.top, tile.right, midY, topLight)
        val botShade = Paint().apply {
            shader = LinearGradient(
                tile.left, midY, tile.left, tile.bottom,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(36, 0, 0, 0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(tile.left, midY, tile.right, tile.bottom, botShade)
        c.restore()

        // Split line across the tile + metallic side hinge pins
        val line = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(145, 0, 0, 0)
            strokeWidth = maxOf(tile.height() * 0.011f, 1.6f)
        }
        c.drawLine(tile.left + corner * 0.2f, midY, tile.right - corner * 0.2f, midY, line)
        val hi = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(80, 255, 255, 255)
            strokeWidth = maxOf(tile.height() * 0.006f, 1f)
        }
        c.drawLine(tile.left + corner * 0.2f, midY + line.strokeWidth, tile.right - corner * 0.2f, midY + line.strokeWidth, hi)

        val hingeW = tile.width() * 0.045f
        val hingeH = tile.height() * 0.11f
        val hingePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (darkTile) Color.argb(200, 120, 125, 135) else Color.argb(210, 60, 64, 72)
        }
        c.drawRoundRect(RectF(tile.left - hingeW * 0.2f, midY - hingeH / 2f, tile.left + hingeW, midY + hingeH / 2f), hingeW * 0.3f, hingeW * 0.3f, hingePaint)
        c.drawRoundRect(RectF(tile.right - hingeW, midY - hingeH / 2f, tile.right + hingeW * 0.2f, midY + hingeH / 2f), hingeW * 0.3f, hingeW * 0.3f, hingePaint)
    }

    /** One digit inside a tile, split at midY. Only animates when the
     * digit actually changed; otherwise it is drawn plain. */
    private fun drawFlipDigit(c: Canvas, left: Float, right: Float, top: Float, bottom: Float, midY: Float, oldCh: Char, newCh: Char, phase: Float, p: Paint, cx: Float) {
        // Baseline that centres the digit on the split line.
        val baseY = midY - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f
        if (oldCh == newCh || phase >= 1f) {
            c.drawText(newCh.toString(), cx, baseY, p)
            return
        }
        if (phase <= 0f) {
            c.drawText(oldCh.toString(), cx, baseY, p)
            return
        }
        // Top half: old digit squashes away (0→0.5), then the new digit.
        c.save()
        c.clipRect(left, top, right, midY)
        if (phase < 0.5f) {
            val sy = 1f - phase * 2f
            c.save()
            c.translate(0f, midY)
            c.scale(1f, sy)
            c.translate(0f, -midY)
            c.drawText(oldCh.toString(), cx, baseY, p)
            c.restore()
            // The falling flap goes dark.
            c.drawRect(left, top, right, midY,
                Paint().apply { color = Color.argb((phase * 2f * 110f).toInt(), 0, 0, 0) })
        } else {
            c.drawText(newCh.toString(), cx, baseY, p)
        }
        c.restore()
        // Bottom half: old digit until 0.45, then the new digit expands in.
        c.save()
        c.clipRect(left, midY, right, bottom)
        if (phase < 0.45f) {
            c.drawText(oldCh.toString(), cx, baseY, p)
        } else {
            val sy = ((phase - 0.45f) / 0.55f).coerceIn(0f, 1f)
            c.save()
            c.translate(0f, midY)
            c.scale(1f, sy)
            c.translate(0f, -midY)
            c.drawText(newCh.toString(), cx, baseY, p)
            c.restore()
            val fade = ((1f - sy) * 90f).toInt()
            if (fade > 0) {
                c.drawRect(left, midY, right, bottom,
                    Paint().apply { color = Color.argb(fade, 0, 0, 0) })
            }
        }
        c.restore()
    }

    // Frosted-glass background: the style's own colour at ~60% opacity, so
    // the home-screen wallpaper faintly shows through the widget bitmap.
    // With Solid face on, the face is fully opaque instead — the preview
    // colours are then the widget colours on any wallpaper.
    // The time text is drawn opaque on top, in a contrast-checked colour,
    // so it stays readable on the face the eye actually sees.
    private fun drawBackground(c: Canvas, rect: RectF, s: DigitalStyle, corner: Float, opts: DialSettings) {
        val glass = DialRenderer.glassColor(s.bg, DialRenderer.faceAlpha(opts))
        when (s.texture) {
            Texture.SOLID -> c.drawRect(rect, Paint().apply { color = glass })
            Texture.GRADIENT_BG -> c.drawRect(rect, Paint().apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    glass, shade(glass, 0.55f), Shader.TileMode.CLAMP
                )
            })
            Texture.GRAIN -> {
                c.drawRect(rect, Paint().apply { color = glass })
                val rnd = java.util.Random(s.id.hashCode().toLong())
                val dot = Paint().apply { color = Color.argb(26, 255, 255, 255) }
                val dot2 = Paint().apply { color = Color.argb(20, 0, 0, 0) }
                val n = (rect.width() * rect.height() / 260f).toInt().coerceIn(120, 700)
                repeat(n) {
                    val x = rect.left + rnd.nextFloat() * rect.width()
                    val y = rect.top + rnd.nextFloat() * rect.height()
                    val r = rect.width() * 0.0035f
                    c.drawCircle(x, y, r, if (rnd.nextBoolean()) dot else dot2)
                }
            }
            Texture.FROSTED -> {
                c.drawRect(rect, Paint().apply { color = glass })
                c.drawRect(rect, Paint().apply { color = Color.argb(70, 255, 255, 255) })
                c.save()
                c.rotate(-28f, rect.centerX(), rect.centerY())
                c.drawRect(
                    rect.left - rect.width() * 0.2f, rect.top + rect.height() * 0.15f,
                    rect.right + rect.width() * 0.2f, rect.top + rect.height() * 0.45f,
                    Paint().apply {
                        shader = LinearGradient(
                            0f, rect.top + rect.height() * 0.15f, 0f, rect.top + rect.height() * 0.45f,
                            intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(60, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                        )
                    }
                )
                c.restore()
            }
            Texture.NEON -> {
                c.drawRect(rect, Paint().apply { color = glass })
                val glow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = s.accent
                    style = Paint.Style.STROKE
                    strokeWidth = rect.height() * 0.02f
                    setShadowLayer(rect.height() * 0.10f, 0f, 0f, s.accent)
                }
                c.drawRoundRect(
                    RectF(rect.left + rect.height() * 0.04f, rect.top + rect.height() * 0.04f,
                        rect.right - rect.height() * 0.04f, rect.bottom - rect.height() * 0.04f),
                    rect.height() * 0.10f, rect.height() * 0.10f, glow
                )
            }
        }
        // Frosted finish: faint speckle, top light, bright rim.
        DialRenderer.drawGlassFinish(c, rect, corner, s.id.hashCode().toLong())
    }

    // ---- time drawing -----------------------------------------------------
    private fun basePaint(s: DigitalStyle, textSize: Float, opts: DialSettings): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = s.fg
            this.textSize = textSize
            typeface = typefaceOf(s, opts)
            textAlign = Paint.Align.CENTER
        }

    /** Baseline y that centres text of size ts on cy. */
    private fun baseline(p: Paint, cy: Float): Float =
        cy - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f

    private fun drawTime(c: Canvas, rect: RectF, cx: Float, cy: Float, text: String, s: DigitalStyle, time: Calendar, opts: DialSettings, maxWFrac: Float = 0.88f) {
        // Stacked layout returns where the minutes line sits, so the
        // seconds suffix and AM/PM can hang off it instead of the centre.
        val stackedInfo: StackedInfo? = when (s.effect) {
            Effect.PIXEL, Effect.DOTS, Effect.SEGMENT, Effect.BLOCK -> {
                drawCustomDigits(c, rect, cx, cy, text, s)
                null
            }
            else -> drawTextTime(c, rect, cx, cy, text, s, opts, maxWFrac)
        }
        // Small live seconds suffix (":SS") when the user wants a ticking
        // digital. Drawn right after the time at ~40% size, in the same
        // (contrast-checked) text colour — this is the visible tick on
        // the widget, driven by the second-tick service. Skipped when
        // there is no room for it.
        var secondsW = 0f
        if (opts.secondHand) {
            val ss = ":%02d".format(time.get(Calendar.SECOND))
            val sp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = s.fg
                textSize = rect.height() * 0.16f
                // v3.9.2: seconds suffix follows the Studio font.
                typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
                textAlign = Paint.Align.LEFT
            }
            if (stackedInfo != null) {
                val sx = cx + stackedInfo.mmWidth / 2f + rect.width() * 0.02f
                if (sx + sp.measureText(ss) < rect.right - rect.width() * 0.02f) {
                    c.drawText(ss, sx, stackedInfo.mmBaseline, sp)
                    secondsW = sp.measureText(ss) + rect.width() * 0.02f
                }
            } else {
                val tw = timeWidthEstimate(rect, text, s, opts, maxWFrac)
                val sx = cx + tw / 2f + rect.width() * 0.02f
                if (sx + sp.measureText(ss) < rect.right - rect.width() * 0.02f) {
                    c.drawText(ss, sx, baseline(sp, cy), sp)
                    secondsW = sp.measureText(ss) + rect.width() * 0.02f
                }
            }
        }
        // Small AM / PM marker for 12-hour mode (drawn after the time, top-right).
        if (!opts.hour24) {
            val ampm = if (time.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM"
            val ap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(200, Color.red(s.accent), Color.green(s.accent), Color.blue(s.accent))
                textSize = rect.height() * 0.075f
                // v3.9.2: AM/PM follows the Studio font.
                typeface = DialRenderer.boldTypeface(opts.fontFamily ?: "sans-serif")
                textAlign = Paint.Align.LEFT
            }
            if (stackedInfo != null) {
                val ax = cx + stackedInfo.mmWidth / 2f + rect.width() * 0.02f + secondsW
                if (ax + ap.measureText(ampm) < rect.right - rect.width() * 0.03f) {
                    c.drawText(ampm, ax, stackedInfo.mmBaseline, ap)
                }
            } else {
                val tw = timeWidthEstimate(rect, text, s, opts, maxWFrac)
                val ax = cx + tw / 2f + rect.width() * 0.02f + secondsW
                if (ax + ap.measureText(ampm) < rect.right - rect.width() * 0.03f) {
                    c.drawText(ampm, ax, cy - rect.height() * 0.10f, ap)
                }
            }
        }
    }

    /** Rough width of the drawn time, used to place the AM/PM marker. */
    private fun timeWidthEstimate(rect: RectF, text: String, s: DigitalStyle, opts: DialSettings, maxWFrac: Float = 0.88f): Float {
        return when (s.effect) {
            Effect.PIXEL, Effect.DOTS, Effect.SEGMENT, Effect.BLOCK -> {
                val cellH = rect.height() * 0.52f
                val cellW = cellH * 0.72f
                val gap = cellW * 0.18f
                cellW * 4 + cellW * 0.5f + gap * 4
            }
            else -> {
                var ts = rect.height() * 0.42f * opts.digitalScale
                val maxW = rect.width() * maxWFrac
                var p = basePaint(s, ts, opts)
                applyEffect(p, s, ts, rect)
                while (p.measureText(text) > maxW && ts > rect.height() * 0.10f) {
                    ts *= 0.92f
                    p = basePaint(s, ts, opts)
                    applyEffect(p, s, ts, rect)
                }
                p.measureText(text)
            }
        }
    }

    /** Where the minutes line sits in a stacked layout — the seconds
     * suffix and AM/PM hang off it. */
    private data class StackedInfo(val mmWidth: Float, val mmBaseline: Float)

    /** Hours over minutes, like the stacked clock in the reference
     * screenshots. Plain lines — the fancy per-effect paths are one-row
     * only, and the kept style (Black, FILL) draws plain anyway. */
    private fun drawStackedTime(c: Canvas, rect: RectF, cx: Float, cy: Float, text: String, s: DigitalStyle, opts: DialSettings): StackedInfo {
        val parts = text.split(':', ' ').filter { it.isNotEmpty() }
        val hh = parts.getOrElse(0) { "--" }
        val mm = parts.getOrElse(1) { "--" }
        val showDate = s.showDate && opts.dateWindow
        val maxTsByH = if (showDate) rect.height() * 0.32f else rect.height() * 0.40f
        var ts = minOf(rect.height() * 0.30f * opts.digitalScale, maxTsByH)
        val maxW = rect.width() * 0.80f
        var p = basePaint(s, ts, opts)
        applyEffect(p, s, ts, rect)
        while (maxOf(p.measureText(hh), p.measureText(mm)) > maxW && ts > rect.height() * 0.10f) {
            ts *= 0.92f
            p = basePaint(s, ts, opts)
            applyEffect(p, s, ts, rect)
        }
        val lineH = ts * 1.08f
        val hhCy = cy - lineH / 2f
        val mmCy = cy + lineH / 2f
        c.drawText(hh, cx, baseline(p, hhCy), p)
        c.drawText(mm, cx, baseline(p, mmCy), p)
        return StackedInfo(p.measureText(mm), baseline(p, mmCy))
    }

    private fun drawTextTime(c: Canvas, rect: RectF, cx: Float, cy: Float, text: String, s: DigitalStyle, opts: DialSettings, maxWFrac: Float = 0.88f): StackedInfo? {
        if (opts.digitalLayout == DigitalLayout.STACKED) {
            return drawStackedTime(c, rect, cx, cy, text, s, opts)
        }
        // Shrink until the whole time fits the face width (never clip).
        var ts = rect.height() * 0.42f * opts.digitalScale
        val maxW = rect.width() * maxWFrac
        var p = basePaint(s, ts, opts)
        applyEffect(p, s, ts, rect)
        while (p.measureText(text) > maxW && ts > rect.height() * 0.10f) {
            ts *= 0.92f
            p = basePaint(s, ts, opts)
            applyEffect(p, s, ts, rect)
        }
        when (s.effect) {
            Effect.WAVY -> {
                val w = p.measureText(text)
                val path = Path().apply {
                    val x0 = cx - w / 2f
                    val amp = ts * 0.09f
                    val seg = w / 6f
                    moveTo(x0, cy)
                    var x = x0
                    var up = true
                    while (x < cx + w / 2f) {
                        quadTo(x + seg / 2f, cy + if (up) -amp else amp, x + seg, cy)
                        x += seg
                        up = !up
                    }
                }
                c.drawTextOnPath(text, path, 0f, 0f, p)
            }
            Effect.SHADOW -> {
                val sh = Paint(p).apply { color = Color.argb(120, 0, 0, 0); shader = null; setShadowLayer(0f, 0f, 0f, 0) }
                c.drawText(text, cx + ts * 0.06f, baseline(p, cy) + ts * 0.08f, sh)
                c.drawText(text, cx, baseline(p, cy), p)
            }
            Effect.DUAL_TONE -> {
                val hh = text.substring(0, 2)
                val rest = text.substring(2)
                val wHh = p.measureText(hh)
                val wRest = p.measureText(rest)
                val total = wHh + wRest
                var x = cx - total / 2f
                val y = baseline(p, cy)
                val pHh = Paint(p).apply { textAlign = Paint.Align.LEFT }
                c.drawText(hh, x, y, pHh)
                x += wHh
                val pRest = Paint(p).apply { textAlign = Paint.Align.LEFT; color = s.accent; shader = null }
                c.drawText(rest, x, y, pRest)
            }
            Effect.RAINBOW -> {
                val palette = intArrayOf(
                    0xFFE53935.toInt(), 0xFFFF7A00.toInt(), 0xFFFFD600.toInt(),
                    0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt()
                )
                var total = 0f
                for (ch in text) total += p.measureText(ch.toString())
                var x = cx - total / 2f
                val y = baseline(p, cy)
                text.forEachIndexed { i, ch ->
                    val pc = Paint(p).apply {
                        textAlign = Paint.Align.LEFT
                        color = if (ch == ':') s.fg else palette[i % palette.size]
                        shader = null
                    }
                    c.drawText(ch.toString(), x, y, pc)
                    x += p.measureText(ch.toString())
                }
            }
            Effect.GEOMETRIC -> {
                c.drawText(text, cx, baseline(p, cy), p)
                // Three accent dots floating over the digits — the "orbit" look.
                val dot = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = s.accent }
                val w = p.measureText(text)
                c.drawCircle(cx - w * 0.30f, cy - ts * 0.42f, ts * 0.085f, dot)
                c.drawCircle(cx + w * 0.08f, cy + ts * 0.42f, ts * 0.085f, dot)
                c.drawCircle(cx + w * 0.38f, cy - ts * 0.30f, ts * 0.085f, dot)
            }
            else -> c.drawText(text, cx, baseline(p, cy), p)
        }
        return null
    }

    /** Per-effect paint setup (outline / glow / gradient / stripes). */
    private fun applyEffect(p: Paint, s: DigitalStyle, ts: Float, rect: RectF) {
        when (s.effect) {
            Effect.OUTLINE -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = ts * 0.055f
                p.strokeJoin = Paint.Join.ROUND
            }
            Effect.GLOW -> p.setShadowLayer(ts * 0.35f, 0f, 0f, s.fg)
            Effect.GRADIENT -> {
                p.shader = LinearGradient(
                    0f, rect.centerY() - ts * 0.5f, 0f, rect.centerY() + ts * 0.5f,
                    s.fg, s.accent, Shader.TileMode.CLAMP
                )
            }
            Effect.STRIPES -> {
                val stripeH = ts / 5f
                p.shader = LinearGradient(
                    0f, 0f, 0f, stripeH,
                    intArrayOf(s.fg, s.fg, Color.TRANSPARENT, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.45f, 0.55f, 1f), Shader.TileMode.REPEAT
                )
            }
            else -> {}
        }
    }

    // ---- custom-drawn digits (pixel / dots / seven-seg / block) ----------
    private fun drawCustomDigits(c: Canvas, rect: RectF, cx: Float, cy: Float, text: String, s: DigitalStyle) {
        val cellH = rect.height() * 0.52f
        val cellW = cellH * 0.72f
        val gap = cellW * 0.18f
        val colonW = cellW * 0.5f
        val total = cellW * 4 + colonW + gap * 4
        var scale = 1f
        val maxW = rect.width() * 0.88f
        if (total > maxW) scale = maxW / total
        val cw = cellW * scale
        val ch = cellH * scale
        val gp = gap * scale
        val colW = colonW * scale
        val top = cy - ch / 2f
        var x = cx - (cw * 4 + colW + gp * 4) / 2f
        val on = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = s.fg }
        val off = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(22, Color.red(s.fg), Color.green(s.fg), Color.blue(s.fg)) }
        for (ch2 in text) {
            when (ch2) {
                ':' -> {
                    drawColon(c, x, top, colW, ch, s, on)
                    x += colW + gp
                }
                else -> {
                    when (s.effect) {
                        Effect.PIXEL -> drawPixelDigit(c, ch2, x, top, cw, ch, on, off)
                        Effect.DOTS -> drawDotDigit(c, ch2, x, top, cw, ch, on, off)
                        Effect.SEGMENT -> drawSegDigit(c, ch2, x, top, cw, ch, on, off)
                        Effect.BLOCK -> drawBlockDigit(c, ch2, x, top, cw, ch, on, off)
                        else -> {}
                    }
                    x += cw + gp
                }
            }
        }
    }

    private fun drawColon(c: Canvas, x: Float, top: Float, w: Float, h: Float, s: DigitalStyle, on: Paint) {
        val r = w * 0.22f
        val cx = x + w / 2f
        c.drawCircle(cx, top + h * 0.32f, r, on)
        c.drawCircle(cx, top + h * 0.68f, r, on)
    }

    private fun drawPixelDigit(c: Canvas, d: Char, left: Float, top: Float, w: Float, h: Float, on: Paint, off: Paint) {
        val grid = PIXEL_FONT[d] ?: return
        val cw = w / 5f
        val ch = h / 7f
        for (row in 0 until 7) for (col in 0 until 5) {
            val lit = grid[row][col] == '1'
            if (!lit) continue
            c.drawRect(RectF(left + col * cw + cw * 0.06f, top + row * ch + ch * 0.06f,
                left + (col + 1) * cw - cw * 0.06f, top + (row + 1) * ch - ch * 0.06f), on)
        }
    }

    private fun drawDotDigit(c: Canvas, d: Char, left: Float, top: Float, w: Float, h: Float, on: Paint, off: Paint) {
        val grid = PIXEL_FONT[d] ?: return
        val cw = w / 5f
        val ch = h / 7f
        for (row in 0 until 7) for (col in 0 until 5) {
            if (grid[row][col] != '1') continue
            c.drawCircle(left + col * cw + cw / 2f, top + row * ch + ch / 2f, min(cw, ch) * 0.42f, on)
        }
    }

    private fun drawSegDigit(c: Canvas, d: Char, left: Float, top: Float, w: Float, h: Float, on: Paint, off: Paint) {
        val t = w * 0.20f
        val segs = SEG[d] ?: return
        fun hSeg(x: Float, y: Float, lit: Boolean) {
            c.drawRect(RectF(x, y, x + w, y + t), if (lit) on else off)
        }
        fun vSeg(x: Float, y: Float, lit: Boolean) {
            c.drawRect(RectF(x, y, x + t, y + h / 2), if (lit) on else off)
        }
        hSeg(left, top, segs[0])
        vSeg(left + w - t, top, segs[1])
        vSeg(left + w - t, top + h / 2, segs[2])
        hSeg(left, top + h - t, segs[3])
        vSeg(left, top + h / 2, segs[4])
        vSeg(left, top, segs[5])
        hSeg(left, top + h / 2 - t / 2, segs[6])
    }

    private fun drawBlockDigit(c: Canvas, d: Char, left: Float, top: Float, w: Float, h: Float, on: Paint, off: Paint) {
        // Chunky square-corner segments with a visible gap between them.
        val t = w * 0.24f
        val g = t * 0.16f
        val segs = SEG[d] ?: return
        fun hSeg(x: Float, y: Float, lit: Boolean) {
            if (!lit) return
            c.drawRect(RectF(x + g, y + g, x + w - g, y + t - g), on)
        }
        fun vSeg(x: Float, y: Float, lit: Boolean) {
            if (!lit) return
            c.drawRect(RectF(x + g, y + g, x + t - g, y + h / 2 - g), on)
        }
        hSeg(left, top, segs[0])
        vSeg(left + w - t, top, segs[1])
        vSeg(left + w - t, top + h / 2, segs[2])
        hSeg(left, top + h - t, segs[3])
        vSeg(left, top + h / 2, segs[4])
        vSeg(left, top, segs[5])
        hSeg(left, top + h / 2 - t / 2, segs[6])
    }

    // ---- small bitmap helper (used by renderRect) ------------------------
    fun renderBitmap(w: Int, h: Int, time: Calendar, opts: DialSettings, style: DigitalStyle): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawRect(c, w, h, time, opts, style)
        return bmp
    }
}
