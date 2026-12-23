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
import android.graphics.Typeface
import android.os.Build
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Draws every dial onto a Bitmap. One renderer is shared by the widget and the in-app previews. */
object DialRenderer {

    // TEST build: font chosen for the dial being rendered (per-dial picker).
    // Set at every render entry; paint()/chosenTypeface() read it so the
    // chosen typeface reaches numerals and text on every dial kind.
    @Volatile var currentFont: String? = null
    fun chosenTypeface(fallback: Typeface): Typeface =
        currentFont?.let { boldTypeface(it) } ?: fallback

    /**
     * v3.5: slimmer body on every dial — the face grew (0.385 -> 0.405) and
     * the case shrank (0.455 -> 0.44), so the bezel band is now 0.035
     * instead of 0.07. Every site that used the old fractions reads these.
     */
    private const val FACE_R_FRAC = 0.405f
    private const val CASE_R_FRAC = 0.44f

    /** Full render, hands included — what the widget and the previews use.
     * [flip] animates the Flip Clock (v3.9.3): null = the static look. */
    fun render(dial: Dial, sizePx: Int, time: Calendar, opts: DialSettings = DialSettings(), flip: DigitalDials.FlipAnim? = null): Bitmap =
        renderInternal(dial, sizePx, time, opts, includeHands = true, flip = flip)

    /**
     * Face only: everything EXCEPT the hands (strap, case, face, numerals,
     * date, glass, grain). The live second-hand service caches this bitmap
     * and draws only the hands on top once per second — a full re-render
     * every second would re-randomise the grain and flicker.
     */
    fun renderFace(dial: Dial, sizePx: Int, time: Calendar, opts: DialSettings = DialSettings()): Bitmap =
        renderInternal(dial, sizePx, time, opts, includeHands = false)

    /**
     * Draw the hour/minute/second hands onto a face bitmap (same transforms
     * as render(), so the hands land exactly on the face).
     */
    fun drawHandsOnto(bmp: Bitmap, dial: Dial, time: Calendar, opts: DialSettings = DialSettings()) {
        val d = dial.withShape(opts.shape).let { it.copy(face = opts.faceColor ?: it.face, hands = opts.handsColor ?: it.hands, accent = opts.accentColor ?: it.accent) }
            .let { applyDayNight(it, time, opts) }
        val size = bmp.width
        val mid = size / 2f
        val c = Canvas(bmp)
        if (opts.strap) {
            c.save()
            c.scale(DialRealism.BODY_SCALE, DialRealism.BODY_SCALE, mid, mid)
        }
        c.save()
        c.scale(d.aspect, 1f, mid, mid)
        drawMainHands(c, d, size, size * FACE_R_FRAC, time, opts)
        c.restore()
        if (opts.strap) c.restore()
    }

    /** Dials whose main hands can live-tick once per second. */
    fun hasLiveHands(dial: Dial): Boolean = when (dial.kind) {
        DialKind.ANALOG, DialKind.MOON, DialKind.FRENCH_OVAL, DialKind.SEMPER, DialKind.CHRONO -> true
        else -> false
    }

    /**
     * Auto day & night (v3.9.5): null = Auto is off — the dial keeps its
     * own colours. True = night phase (dark faces), false = day phase
     * (light faces). The Studio's Day/Night preview buttons override the
     * live phase without persisting anything.
     */
    fun dayNightNight(time: Calendar, opts: DialSettings): Boolean? {
        opts.dayNightPreview?.let { return it == "NIGHT" }
        if (!opts.dayNightAuto) return null
        val h = time.get(Calendar.HOUR_OF_DAY)
        return h >= 19 || h < 6
    }

    /** Apply the auto day/night mapping to a dial's effective colours.
     * Only the kinds whose face is a plain colour get it: Slats draws its
     * own look, the word / classic-digital layouts paint fixed colours,
     * and digital styles go through their own resolved() path. The face
     * flips light↔dark by phase; the hands and accent are then re-checked
     * for contrast against the new face, so they stay readable — a
     * colour that already contrasts is kept, so the dial's own look
     * survives whenever it already fits the phase. */
    private fun applyDayNight(d: Dial, time: Calendar, opts: DialSettings): Dial {
        val night = dayNightNight(time, opts) ?: return d
        if (d.kind != DialKind.ANALOG && d.kind != DialKind.MOON &&
            d.kind != DialKind.FRENCH_OVAL && d.kind != DialKind.SEMPER &&
            d.kind != DialKind.KLOKERS
        ) return d
        val face = if (night) {
            if (luminance(d.face) > 0.5f) 0xFF1C1C1E.toInt() else d.face
        } else {
            if (luminance(d.face) < 0.5f) 0xFFFFFFFF.toInt() else d.face
        }
        val faceLum = luminance(face)
        return d.copy(
            face = face,
            hands = readableTextOn(d.hands, faceLum, 1f, faceLum),
            accent = readableTextOn(d.accent, faceLum, 1f, faceLum)
        )
    }

    /**
     * Dials that move once per second: the live second hands, plus Slats —
     * its number rings turn with the time (minute ring 6° per minute, so
     * 0.1° per second), so a full re-render each second is the only way
     * the rings visibly drift in real time — plus Hybrids, whose accent
     * chip pulses and whose mini-analog face has a live second hand once
     * per second (HybridDials.draw). The Studio preview already re-renders
     * hybrids every second; leaving them out here meant the widget only
     * ever updated once a minute while the preview ticked — the v2.8 bug.
     * Plus digital styles when seconds are on: they draw a ":SS" suffix
     * (DigitalDials.drawTime), so the widget must re-render every second
     * to move it. Classic digitals (Seiko Gold, Big Digital, Wide) draw
     * an opaque LCD with no seconds — they stay minute-only, same in
     * preview and widget, so no lie there.
     */
    fun hasSecondMotion(dial: Dial, opts: DialSettings = DialSettings()): Boolean =
        hasLiveHands(dial) || needsFullSecondRender(dial, opts)

    /** Dials whose seconds cannot be drawn by the cached-face trick and
     * need a full re-render every second: Slats (rings), Klokers (rings),
     * Hybrids (pulse + mini-analog second hand), digital styles with seconds on (":SS"
     * suffix). Analog kinds use the cached face + drawHandsOnto path. */
    fun needsFullSecondRender(dial: Dial, opts: DialSettings = DialSettings()): Boolean =
        dial.kind == DialKind.SLATS ||
        (dial.kind == DialKind.KLOKERS && opts.secondHand) ||
        (dial.kind == DialKind.HYBRID && opts.secondHand) ||
        (dial.kind == DialKind.NOIR24 && opts.secondHand) ||
        (dial.kind == DialKind.NOTHING && opts.secondHand) ||
        (dial.kind == DialKind.DIGITAL_STYLE && opts.secondHand && dial.style != "flip01")

    /** Face alpha actually drawn: a solid face is fully opaque, so the
     * preview colours ARE the widget colours on any wallpaper. */
    fun faceAlpha(opts: DialSettings): Float = if (opts.solidFace) 1f else opts.glassOpacity

    /** WCAG relative luminance of an sRGB colour, 0..1. */
    fun luminance(color: Int): Float {
        fun lin(c: Int): Float {
            val v = c / 255f
            return if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }
        return 0.2126f * lin(Color.red(color)) + 0.7152f * lin(Color.green(color)) +
            0.0722f * lin(Color.blue(color))
    }

    /** Contrast ratio between two luminances (WCAG), 1..21. */
    fun contrastRatio(l1: Float, l2: Float): Float {
        val (hi, lo) = if (l1 > l2) l1 to l2 else l2 to l1
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /** Typeface at a Studio weight (0 = Thin, 1 = Bold). weight01 maps to
     * a 100..900 font weight on API 28+; below that, bold kicks in past 0.6.
     * Pass italic through so slanted styles keep their slant.
     *
     * v3.9.2: resolved BY NAME with Typeface.Builder. The old code did
     * Typeface.create(family, NORMAL) then create(base, weight, italic) —
     * that weight overload drops the family name, so every named variant
     * (sans-serif-light / thin / medium / black) collapsed to generic
     * sans-serif and the first six Studio fonts all looked identical.
     * Builder keeps the family and picks the closest weight inside it,
     * so the slider still moves within a generic family (sans-serif
     * Thin..Black) while a named family keeps its own weight. */
    fun weightedTypeface(family: String, weight01: Float, italic: Boolean): Typeface {
        val w = (100 + weight01.coerceIn(0f, 1f) * 800).toInt().coerceIn(100, 900)
        // v3.9.4: a bundled font key ("bundled:bebas" ...) resolves from the
        // asset cache. Typeface.create(base, weight, italic) (API 28+) moves
        // a variable font along its wght axis for real; a static face
        // (Bebas, Pacifico) has one weight, so the slider leaves it alone.
        // Below API 28 the weight collapses to a BOLD/NORMAL style, which
        // for a single-weight face is the same face either way.
        BundledFonts.typeface(family)?.let { base ->
            return try {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    Typeface.create(base, w, italic)
                } else {
                    val style = when {
                        italic && w >= 600 -> Typeface.BOLD_ITALIC
                        italic -> Typeface.ITALIC
                        w >= 600 -> Typeface.BOLD
                        else -> Typeface.NORMAL
                    }
                    Typeface.create(base, style)
                }
            } catch (_: Exception) {
                base
            }
        }
        return try {
            val base = Typeface.create(family, Typeface.NORMAL)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                Typeface.create(base, w, italic)
            } else {
                val style = when {
                    italic && w >= 600 -> Typeface.BOLD_ITALIC
                    italic -> Typeface.ITALIC
                    w >= 600 -> Typeface.BOLD
                    else -> Typeface.NORMAL
                }
                Typeface.create(family, style)
            }
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
    }

    /** Fixed bold draw for a stored Studio font family (date lines, AM/PM,
     * seconds suffix, hybrid date chip). Bundled keys come from the asset
     * cache — variable faces at weight 700, static faces at their own
     * weight; anything else goes through Typeface.create, so a dial saved
     * with a removed system family (e.g. "sans-serif-light") still renders
     * with that family instead of crashing or silently changing. */
    fun boldTypeface(family: String): Typeface {
        BundledFonts.typeface(family)?.let { base ->
            return try {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    Typeface.create(base, 700, false)
                } else {
                    Typeface.create(base, Typeface.BOLD)
                }
            } catch (_: Exception) {
                base
            }
        }
        return Typeface.create(family, Typeface.BOLD)
    }

    /**
     * Text colour guaranteed readable on a translucent face. The face is
     * drawn at [alpha] over a background of luminance [bgLum] (the
     * wallpaper the widget sits on, as picked in the Studio — default
     * dark), so the face the eye actually sees has luminance
     * alpha*faceLum + (1-alpha)*bgLum. If the style's own [designed]
     * text colour already contrasts >= 3:1 with that (large-text AA),
     * it is kept — the style's look survives. Otherwise white or
     * near-black is returned, whichever contrasts better. A saved
     * colour override that would be invisible (black digits on a black
     * face) can no longer happen, on any wallpaper.
     */
    fun readableTextOn(designed: Int, faceLum: Float, alpha: Float, bgLum: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        val seen = a * faceLum.coerceIn(0f, 1f) + (1f - a) * bgLum.coerceIn(0f, 1f)
        if (contrastRatio(luminance(designed), seen) >= 3f) return designed
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF111111.toInt()
        return if (contrastRatio(luminance(white), seen) >= contrastRatio(luminance(black), seen)) white else black
    }

    /**
     * Rectangular render for responsive widgets. Analog kinds draw the square
     * watch centred (never stretched); digital and hybrid kinds lay out
     * across the full rectangle. Long side is capped at 720px.
     * [flip] animates the Flip Clock (v3.9.3): null = the static look.
     */
    fun renderRect(dial: Dial, widthPx: Int, heightPx: Int, time: Calendar, opts: DialSettings = DialSettings(), flip: DigitalDials.FlipAnim? = null): Bitmap =
        renderRectInternal(dial, widthPx, heightPx, time, opts, includeHands = true, flip = flip)

    /** Rectangular face without hands (live-tick cache for wide/tall widgets). */
    fun renderRectFace(dial: Dial, widthPx: Int, heightPx: Int, time: Calendar, opts: DialSettings = DialSettings()): Bitmap =
        renderRectInternal(dial, widthPx, heightPx, time, opts, includeHands = false)

    private fun renderRectInternal(dial: Dial, widthPx: Int, heightPx: Int, time: Calendar, opts: DialSettings, includeHands: Boolean, flip: DigitalDials.FlipAnim? = null): Bitmap {
        val w = widthPx.coerceAtLeast(120)
        val h = heightPx.coerceAtLeast(120)
        val d = dial.withShape(opts.shape).let { it.copy(face = opts.faceColor ?: it.face, hands = opts.handsColor ?: it.hands, accent = opts.accentColor ?: it.accent) }
        return when (d.kind) {
            DialKind.DIGITAL_STYLE -> {
                val style = DigitalDials.byId(d.style) ?: return renderInternal(d, min(w, h), time, opts, includeHands, flip)
                currentFont = opts.fontFamily
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                DigitalDials.drawRect(Canvas(bmp), w, h, time, opts, style, flip)
                opts.wallpaper?.let { wp ->
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    DigitalDials.drawRect(Canvas(b), w, h, time,
                        opts.copy(wallpaper = null, faceColor = 0, solidFace = false, glassOpacity = 0f, glass = false, wallpaperMask = true, dayNightAuto = false, dayNightPreview = null, aurora = false), style, flip)
                    compositeWallpaper(bmp, b, wp, opts.wallpaperDim) { _, _ -> true }
                    b.recycle()
                }
                bmp
            }
            DialKind.HYBRID -> {
                val style = HybridDials.byId(d.style) ?: return renderInternal(d, min(w, h), time, opts, includeHands)
                currentFont = opts.fontFamily
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                HybridDials.drawRect(Canvas(bmp), w, h, time, opts, style)
                opts.wallpaper?.let { wp ->
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    HybridDials.drawRect(Canvas(b), w, h, time,
                        opts.copy(wallpaper = null, faceColor = 0, solidFace = false, glassOpacity = 0f, glass = false, wallpaperMask = true, dayNightAuto = false, dayNightPreview = null, aurora = false), style)
                    compositeWallpaper(bmp, b, wp, opts.wallpaperDim) { _, _ -> true }
                    b.recycle()
                }
                bmp
            }
            else -> {
                // Square watch, centred on a transparent rectangle.
                val side = min(w, h)
                val sq = renderInternal(d, side, time, opts, includeHands, flip)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawBitmap(sq, (w - side) / 2f, (h - side) / 2f, null)
                bmp
            }
        }
    }

    private fun renderInternal(dial: Dial, sizePx: Int, time: Calendar, opts: DialSettings, includeHands: Boolean, flip: DigitalDials.FlipAnim? = null): Bitmap {
        currentFont = opts.fontFamily
        val wp = opts.wallpaper
        if (wp != null) {
            // Two-pass composite: A = dial as designed, B = same dial with a
            // fully transparent face. Pixels transparent in B inside the face
            // are face background -> show the picture there (dimmed); every
            // other pixel keeps A, so hands/numbers/text stay exactly as drawn.
            val a = renderInternalRaw(dial, sizePx, time, opts.copy(wallpaper = null), includeHands, flip)
            val b = renderInternalRaw(dial, sizePx, time,
                opts.copy(wallpaper = null, faceColor = 0, solidFace = false, glassOpacity = 0f, glass = false, wallpaperMask = true, dayNightAuto = false, dayNightPreview = null, aurora = false),
                includeHands, flip)
            val d = dial.withShape(opts.shape)
            val faceR = sizePx * FACE_R_FRAC
            val path = facePath(d, sizePx, faceR)
            val m = android.graphics.Matrix()
            val mid = sizePx / 2f
            if (opts.strap) m.postScale(DialRealism.BODY_SCALE, DialRealism.BODY_SCALE, mid, mid)
            m.postScale(d.aspect, 1f, mid, mid)
            path.transform(m)
            val region = android.graphics.Region()
            region.setPath(path, android.graphics.Region(0, 0, sizePx, sizePx))
            compositeWallpaper(a, b, wp, opts.wallpaperDim) { x, y -> region.contains(x, y) }
            b.recycle()
            return a
        }
        return renderInternalRaw(dial, sizePx, time, opts, includeHands, flip)
    }

    /** Replace face-background pixels of [a] (transparent in [b], inside
     * [inside]) with the cropped picture, darkened by [dim]. */
    fun compositeWallpaper(a: Bitmap, b: Bitmap, wp: Bitmap, dim: Float, inside: (Int, Int) -> Boolean) {
        val w = a.width; val h = a.height
        val scaled = if (wp.width == w && wp.height == h) wp
            else Bitmap.createScaledBitmap(wp, w, h, true)
        val pa = IntArray(w * h); a.getPixels(pa, 0, w, 0, 0, w, h)
        val pb = IntArray(w * h); b.getPixels(pb, 0, w, 0, 0, w, h)
        val pw = IntArray(w * h); scaled.getPixels(pw, 0, w, 0, 0, w, h)
        val keep = 1f - dim.coerceIn(0f, 0.85f)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                if (Color.alpha(pb[i]) < 110 && inside(x, y)) {
                    val c = pw[i]
                    pa[i] = Color.rgb((Color.red(c) * keep).toInt(), (Color.green(c) * keep).toInt(), (Color.blue(c) * keep).toInt())
                }
            }
        }
        a.setPixels(pa, 0, w, 0, 0, w, h)
        if (scaled !== wp) scaled.recycle()
    }

    private fun renderInternalRaw(dial: Dial, sizePx: Int, time: Calendar, opts: DialSettings, includeHands: Boolean, flip: DigitalDials.FlipAnim? = null): Bitmap {
        val d = dial.withShape(opts.shape).let { it.copy(face = opts.faceColor ?: it.face, hands = opts.handsColor ?: it.hands, accent = opts.accentColor ?: it.accent) }
            .let { if (opts.wallpaperMask) it else applyDayNight(it, time, opts) }
        // The slat wall clock is not a watch: no strap, case, grain or glass
        // — it draws its own red rim, face, rings, slats and capsule window.
        if (d.kind == DialKind.SLATS) return SlatsDial.render(sizePx, time, opts, d.accent)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val mid = sizePx / 2f
        if (opts.strap) {
            if (!opts.wallpaperMask) DialRealism.drawStrap(c, sizePx, DialRealism.strapColor(d), d.aspect)
            c.save()
            c.scale(DialRealism.BODY_SCALE, DialRealism.BODY_SCALE, mid, mid)
        }
        c.save()
        c.scale(d.aspect, 1f, mid, mid)          // oval cases: squeeze the watch sideways
        if (opts.shadow && !opts.wallpaperMask) drawDropShadow(c, d, sizePx)
        // Mask pass: NO case — the opaque metal case disc behind the face
        // made every face pixel opaque, so the picture never composited
        // on any square-rendered (analog/featured) dial.
        if (!opts.wallpaperMask) drawCase(c, d, sizePx)
        val faceR = sizePx * FACE_R_FRAC
        when (d.kind) {
            DialKind.ANALOG -> drawAnalog(c, d, sizePx, faceR, time, opts, includeHands)
            DialKind.DIGITAL -> drawDigital(c, d, sizePx, faceR, time, opts)
            DialKind.WORD_EN -> drawWord(c, d, sizePx, faceR, time, EN_GRID, ::wordsEn, opts)
            DialKind.WORD_ES -> drawWord(c, d, sizePx, faceR, time, ES_GRID, ::wordsEs, opts)
            DialKind.WIDE -> drawWide(c, d, sizePx, faceR, time, opts)
            DialKind.BIG_DIGITAL -> drawBigDigital(c, d, sizePx, faceR, time, opts)
            DialKind.DAY -> drawDay(c, d, sizePx, faceR, time, opts)
            DialKind.MOON -> drawMoon(c, d, sizePx, faceR, time, opts, includeHands)
            DialKind.FRENCH_OVAL -> drawFrenchOval(c, d, sizePx, faceR, time, opts, includeHands)
            DialKind.BIG_HOUR -> drawBigHour(c, d, sizePx, faceR, time, opts)
            DialKind.SEMPER -> drawSemper(c, d, sizePx, faceR, time, opts, includeHands)
            DialKind.DUAL -> drawDual(c, d, sizePx, faceR, time, opts)
            DialKind.DIGITAL_STYLE -> DigitalDials.draw(c, d, sizePx, faceR, time, opts, flip)
            DialKind.HYBRID -> HybridDials.draw(c, d, sizePx, faceR, time, opts)
            DialKind.SLATS -> {} // handled by the early return above
            DialKind.KLOKERS -> drawKlokers(c, d, sizePx, faceR, time, opts)
            DialKind.NOIR24 -> drawNoir24(c, d, sizePx, faceR, time, opts)
            DialKind.CHRONO -> drawChrono(c, d, sizePx, faceR, time, opts, includeHands)
            DialKind.PLANET -> drawPlanet(c, d, sizePx, faceR, time, opts)
            DialKind.NOTHING -> drawNothing(c, d, sizePx, faceR, time, opts)
            DialKind.BRAUN -> drawBraun(c, d, sizePx, faceR, time, opts)
        }
        if (!opts.wallpaperMask) {
            drawInnerShadow(c, d, sizePx, faceR)
            DialRealism.drawGrain(c, facePath(d, sizePx, faceR), sizePx)
        }
        if (opts.glass && !opts.wallpaperMask) {
            drawGlass(c, d, sizePx, faceR)
            drawCaseGlass(c, d, sizePx)
        }
        c.restore()
        if (opts.strap) c.restore()
        return bmp
    }

    /**
     * The main hands for the four hand-drawing dials, in one place so the
     * full render and the live-tick service draw exactly the same hands.
     */
    private fun drawMainHands(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings) {
        val cx = size / 2f
        val cy = size / 2f
        when (dial.kind) {
            DialKind.ANALOG -> {
                val thin = dial.numerals == Numerals.DOTS || dial.numerals == Numerals.KANJI
                DialRealism.drawHands(
                    c, cx, cy, r, size, time,
                    handColor = dial.hands,
                    secondColor = if (dial.accent == dial.hands) 0xFFC62828.toInt() else dial.accent,
                    showSecond = opts.secondHand,
                    hours24 = dial.hours24, thin = thin,
                    lume = !dial.glow && Color.luminance(dial.face) < 0.3f,
                    glow = dial.glow, sweep = opts.sweepSecond
                )
            }
            DialKind.MOON -> DialRealism.drawHands(c, cx, cy, r, size, time, dial.hands, dial.accent, opts.secondHand, sweep = opts.sweepSecond)
            DialKind.FRENCH_OVAL -> DialRealism.drawHands(c, cx, cy, r, size, time, dial.hands, dial.accent, opts.secondHand, sweep = opts.sweepSecond)
            DialKind.SEMPER -> DialRealism.drawHands(c, cx, cy, r, size, time, dial.hands, dial.accent, opts.secondHand, sweep = opts.sweepSecond)
            DialKind.CHRONO -> DialRealism.drawHands(
                c, cx, cy, r, size, time,
                handColor = dial.hands,
                secondColor = if (dial.accent == dial.hands) 0xFFC62828.toInt() else dial.accent,
                showSecond = true,
                hours24 = false, thin = false,
                lume = luminance(dial.face) < 0.38f, glow = false, sweep = opts.sweepSecond
            )
            else -> {}
        }
    }

    /** 12-hour hour (1..12) for the 12h format setting. */
    private fun hour12(time: Calendar): Int {
        val h = time.get(Calendar.HOUR)
        return if (h == 0) 12 else h
    }

    private fun hourString(time: Calendar, hour24: Boolean): String =
        if (hour24) "%02d".format(time.get(Calendar.HOUR_OF_DAY)) else "%02d".format(hour12(time))

    // ---------- depth: drop shadow under the watch ----------

    private fun drawDropShadow(c: Canvas, dial: Dial, size: Int) {
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(85, 0, 0, 0)
            maskFilter = BlurMaskFilter(kotlin.math.max(size / 36f, 2f), BlurMaskFilter.Blur.NORMAL)
        }
        c.save()
        c.translate(size * 0.012f, size * 0.024f)
        if (dial.squircle) {
            c.drawRoundRect(RectF(size * 0.06f, size * 0.06f, size * 0.94f, size * 0.94f), size * 0.10f, size * 0.10f, shadow)
        } else {
            c.drawCircle(size / 2f, size / 2f, size * CASE_R_FRAC, shadow)
        }
        c.restore()
    }

    // ---------- depth: dial sits below the bezel ----------

    private fun facePath(dial: Dial, size: Int, faceR: Float): Path {
        val cx = size / 2f
        val cy = size / 2f
        return Path().apply {
            when {
                dial.kind == DialKind.DIGITAL ->
                    addRoundRect(RectF(cx - faceR * 0.78f, cy - faceR * 0.72f, cx + faceR * 0.78f, cy + faceR * 0.72f), faceR * 0.16f, faceR * 0.16f, Path.Direction.CW)
                dial.squircle ->
                    addRoundRect(RectF(cx - faceR, cy - faceR, cx + faceR, cy + faceR), faceR * 0.30f, faceR * 0.30f, Path.Direction.CW)
                else -> addCircle(cx, cy, faceR, Path.Direction.CW)
            }
        }
    }

    private fun drawInnerShadow(c: Canvas, dial: Dial, size: Int, faceR: Float) {
        val cx = size / 2f
        val cy = size / 2f
        c.save()
        c.clipPath(facePath(dial, size, faceR))
        val grad = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                cx, cy, faceR,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(92, 0, 0, 0)),
                floatArrayOf(0f, 0.84f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), grad)
        c.restore()
    }

    // ---------- sapphire crystal: AR dome + subtle edge glint ----------

    private fun drawGlass(c: Canvas, dial: Dial, size: Int, faceR: Float) {
        val cx = size / 2f
        val cy = size / 2f
        c.save()
        c.clipPath(facePath(dial, size, faceR))
        // Subtle sapphire AR dome highlight, top-left
        val dome = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                size * 0.30f, size * 0.22f, size * 0.58f,
                intArrayOf(Color.argb(32, 240, 248, 255), Color.argb(0, 240, 248, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), dome)
        // Delicate diagonal crystal sheen (kept subtle so dark dials stay rich)
        c.save()
        c.rotate(-30f, cx, cy)
        val streak = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(
                0f, size * 0.16f, 0f, size * 0.44f,
                intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(28, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(-size * 0.2f, size * 0.16f, size * 1.2f, size * 0.44f, streak)
        c.restore()
        // Crisp sapphire bevel catchlight inside top-left rim
        if (!dial.squircle && dial.kind != DialKind.DIGITAL) {
            val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(95, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 240f, 1f)
                strokeCap = Paint.Cap.ROUND
            }
            val arcRect = RectF(cx - faceR * 0.945f, cy - faceR * 0.945f, cx + faceR * 0.945f, cy + faceR * 0.945f)
            c.drawArc(arcRect, 204f, 82f, false, rim)
        }
        c.restore()
    }

    // ---------- frosted-glass widget panel (digital + hybrid only) ----------

    /**
     * Glass base colour: a style's own background colour at ~60% opacity.
     * The widget bitmap is drawn over the home-screen wallpaper, so the
     * wallpaper faintly shows through — a frosted-glass look. Keeping each
     * style's own colour (instead of forcing black) preserves its designed
     * contrast: dark text stays on a light frosted panel, light text on dark.
     */
    fun glassColor(color: Int): Int = glassColor(color, 0.6f)

    /** Same frosted-glass alpha at a caller-chosen opacity (glass slider). */
    fun glassColor(color: Int, opacity: Float): Int = Color.argb(
        (Color.alpha(color) * opacity.coerceIn(0.05f, 1f)).toInt().coerceIn(0, 255),
        Color.red(color), Color.green(color), Color.blue(color)
    )

    /**
     * Frosted finish drawn on top of the translucent panel, behind the dial
     * content: faint speckle (seeded, so the pattern is identical on every
     * re-render), a soft light falling from the top edge, and a thin bright
     * rim just inside the panel edge.
     */
    fun drawGlassFinish(c: Canvas, rect: RectF, corner: Float, seed: Long) {
        val rnd = java.util.Random(seed)
        val dotW = Paint().apply { color = Color.argb(16, 255, 255, 255) }
        val dotB = Paint().apply { color = Color.argb(14, 0, 0, 0) }
        val n = (rect.width() * rect.height() / 900f).toInt().coerceIn(60, 320)
        repeat(n) {
            val x = rect.left + rnd.nextFloat() * rect.width()
            val y = rect.top + rnd.nextFloat() * rect.height()
            c.drawCircle(x, y, rect.width() * 0.0028f, if (rnd.nextBoolean()) dotW else dotB)
        }
        // Soft light from the top edge, fading down.
        val topGlow = Paint().apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.16f,
                intArrayOf(Color.argb(44, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(rect, topGlow)
        // Thin bright rim just inside the panel edge.
        val rimW = maxOf(rect.height() * 0.008f, 1.5f)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(70, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = rimW
        }
        val inset = rimW / 2f
        val r = maxOf(corner - inset, 0f)
        c.drawRoundRect(
            RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset),
            r, r, rim
        )
    }

    // ---------- glass over the whole watch: sheen across case + face ----------

    private fun drawCaseGlass(c: Canvas, dial: Dial, size: Int) {
        val cx = size / 2f
        val cy = size / 2f
        c.save()
        if (dial.squircle) {
            c.clipPath(Path().apply {
                addRoundRect(RectF(size * 0.06f, size * 0.06f, size * 0.94f, size * 0.94f), size * 0.10f, size * 0.10f, Path.Direction.CW)
            })
        } else {
            c.clipPath(Path().apply { addCircle(cx, cy, size * CASE_R_FRAC, Path.Direction.CW) })
        }
        // Diagonal sheen across the whole watch
        c.save()
        c.rotate(-28f, cx, cy)
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(
                0f, size * 0.10f, 0f, size * 0.42f,
                intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(26, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(-size * 0.2f, size * 0.10f, size * 1.2f, size * 0.42f, sheen)
        c.restore()
        // Top-left dome light over the case
        val dome = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                size * 0.30f, size * 0.22f, size * 0.55f,
                intArrayOf(Color.argb(28, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), dome)
        c.restore()
    }

    // ---------- watch body: chamfered metal case, brushed bezel, fluted crown ----------

    private fun drawCase(c: Canvas, dial: Dial, size: Int) {
        val cx = size / 2f
        val cy = size / 2f
        val caseR = size * CASE_R_FRAC
        val gold = dial.kind == DialKind.DIGITAL || dial.kind == DialKind.DUAL || dial.kind == DialKind.PLANET
        val orange = dial.kind == DialKind.BIG_HOUR
        val dark = dial.kind == DialKind.WORD_EN || dial.kind == DialKind.WORD_ES ||
            dial.kind == DialKind.WIDE || dial.kind == DialKind.BIG_DIGITAL || dial.kind == DialKind.DAY ||
            dial.kind == DialKind.DIGITAL_STYLE || dial.kind == DialKind.HYBRID || dial.kind == DialKind.NOIR24
        val colors = when {
            gold -> intArrayOf(0xFFFFF0B8.toInt(), 0xFFD4AF37.toInt(), 0xFF8C6B14.toInt(), 0xFFF3D56E.toInt(), 0xFF7A5D12.toInt())
            orange -> intArrayOf(0xFFFFD188.toInt(), 0xFFF57C00.toInt(), 0xFFB84500.toInt(), 0xFFFFB04C.toInt(), 0xFFCC4D00.toInt())
            dark -> intArrayOf(0xFF474A52.toInt(), 0xFF1F2127.toInt(), 0xFF0A0B0E.toInt(), 0xFF2D3038.toInt(), 0xFF0E0F13.toInt())
            else -> intArrayOf(0xFFF7F8FA.toInt(), 0xFFB8BDC4.toInt(), 0xFF6B7078.toInt(), 0xFFE6E8EC.toInt(), 0xFF5D6169.toInt())
        }
        val stops = floatArrayOf(0f, 0.25f, 0.52f, 0.78f, 1f)
        val metal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = if (dial.squircle) {
                LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colors, stops, Shader.TileMode.CLAMP)
            } else {
                android.graphics.SweepGradient(
                    cx, cy,
                    intArrayOf(colors[1], colors[2], colors[4], colors[3], colors[0], colors[1]),
                    floatArrayOf(0f, 0.20f, 0.42f, 0.65f, 0.84f, 1f)
                )
            }
        }
        val brushLight = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(18, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 700f, 0.6f)
        }
        val brushDark = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(16, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 700f, 0.6f)
        }
        val faceR = size * FACE_R_FRAC
        if (dial.squircle) {
            val caseRect = RectF(size * 0.06f, size * 0.06f, size * 0.94f, size * 0.94f)
            c.drawRoundRect(caseRect, size * 0.10f, size * 0.10f, metal)
            var binset = size * 0.06f
            var bi = 0
            while (binset < size * 0.095f) {
                val corner = maxOf(size * 0.10f - (binset - size * 0.06f), size * 0.02f)
                c.drawRoundRect(RectF(binset, binset, size - binset, size - binset), corner, corner, if (bi % 2 == 0) brushLight else brushDark)
                binset += size / 160f
                bi++
            }
            val edge = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(115, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 220f, 1f)
            }
            val edgeRect = RectF(size * 0.072f, size * 0.072f, size * 0.928f, size * 0.928f)
            c.drawRoundRect(edgeRect, size * 0.088f, size * 0.088f, edge)
        } else {
            c.drawCircle(cx, cy, caseR, metal)
            // Outer polished chamfer outline
            c.drawCircle(cx, cy, caseR - size / 500f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(95, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 360f, 0.9f)
            })
            var rr = faceR + size / 320f
            var bi = 0
            while (rr < caseR) {
                c.drawCircle(cx, cy, rr, if (bi % 2 == 0) brushLight else brushDark)
                rr += kotlin.math.max(size / 260f, 1f)
                bi++
            }
            // Polished chamfer catchlight arc, top-left
            val shine = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(145, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 140f, 1.2f)
                strokeCap = Paint.Cap.ROUND
            }
            val arcRect = RectF(cx - caseR * 0.962f, cy - caseR * 0.962f, cx + caseR * 0.962f, cy + caseR * 0.962f)
            c.drawArc(arcRect, 195f, 110f, false, shine)
            // Recessed rehaut step into dial
            val bezel = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(135, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 240f, 1.1f)
            }
            c.drawCircle(cx, cy, faceR + size / 220f, bezel)
        }

        // Fluted / knurled crown on the right (at 3 o'clock)
        val cLeft = size * (if (dial.squircle) 0.94f else 0.935f)
        val cRight = size * 0.985f
        val cHalfH = size * 0.036f
        val crownRect = RectF(cLeft, cy - cHalfH, cRight, cy + cHalfH)
        val cTop = if (gold) 0xFFFFE599.toInt() else if (dark) 0xFF565A64.toInt() else 0xFFE8EAEE.toInt()
        val cMid = if (gold) 0xFFC59B27.toInt() else if (dark) 0xFF282B32.toInt() else 0xFF9AA0A8.toInt()
        val cBot = if (gold) 0xFF70530E.toInt() else if (dark) 0xFF101115.toInt() else 0xFF50545C.toInt()
        c.drawRoundRect(crownRect, size * 0.011f, size * 0.011f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(cLeft, crownRect.top, cLeft, crownRect.bottom, intArrayOf(cTop, cMid, cBot), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
        })
        // Knurling ridges on the crown
        val knurl = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(110, 0, 0, 0)
            strokeWidth = kotlin.math.max(size / 420f, 0.8f)
        }
        for (k in -2..2) {
            val ky = cy + k * (cHalfH * 0.34f)
            c.drawLine(cLeft + size * 0.006f, ky, cRight - size * 0.006f, ky, knurl)
        }
    }

    // ---------- shared helpers ----------

    private fun shadeColor(color: Int, f: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) * f).toInt().coerceIn(0, 255),
        (Color.green(color) * f).toInt().coerceIn(0, 255),
        (Color.blue(color) * f).toInt().coerceIn(0, 255)
    )

    private fun lightenColor(color: Int, f: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255),
        (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255),
        (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255)
    )

    /** Paints a subtle radial dial finish (sunburst sheen on dark/colored dials, warm enamel on light dials).
     * v3.16: [alpha] fades the face itself (the Studio's Background
     * opacity) — hands, ticks and case stay opaque on top of it. */
    private fun dialSurfacePaint(cx: Float, cy: Float, r: Float, faceColor: Int, alpha: Float = 1f): Paint {
        val lum = luminance(faceColor)
        val centerCol = if (lum < 0.25f) lightenColor(faceColor, 0.08f) else lightenColor(faceColor, 0.25f)
        val edgeCol = if (lum < 0.25f) shadeColor(faceColor, 0.72f) else shadeColor(faceColor, 0.93f)
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                cx - r * 0.22f, cy - r * 0.24f, r * 1.32f,
                intArrayOf(centerCol, faceColor, edgeCol),
                floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP
            )
            this.alpha = (255f * alpha.coerceIn(0f, 1f)).toInt()
        }
    }

    private fun paint(color: Int, size: Float = 0f, bold: Boolean = false): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            if (size > 0f) textSize = size
            typeface = currentFont?.let { if (bold) boldTypeface(it) else weightedTypeface(it, 0.45f, false) } ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }

    private fun point(cx: Float, cy: Float, r: Float, deg: Double): Pair<Float, Float> {
        val rad = Math.toRadians(deg - 90.0)
        return Pair((cx + r * cos(rad)).toFloat(), (cy + r * sin(rad)).toFloat())
    }

    // ---------- raised indices: light edge top-left, shadow bottom-right ----------
    // On glowing dials (Neon) the glow already gives depth, so the text is drawn plain.

    private fun drawRaisedText(c: Canvas, text: String, x: Float, y: Float, p: Paint, size: Int, glow: Boolean) {
        if (glow) {
            c.drawText(text, x, y, p)
            return
        }
        val dx = size / 600f
        val dy = size / 600f
        val light = Paint(p).apply { color = Color.argb(40, 255, 255, 255) }
        val dark = Paint(p).apply { color = Color.argb(70, 0, 0, 0) }
        c.drawText(text, x - dx, y - dy, light)
        c.drawText(text, x + dx, y + dy, dark)
        c.drawText(text, x, y, p)
    }

    private fun drawHand(c: Canvas, cx: Float, cy: Float, angleDeg: Double, len: Float, width: Float, color: Int, glow: Boolean = false, size: Int = 0) {
        val (x, y) = point(cx, cy, len, angleDeg)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            if (glow) setShadowLayer(size / 50f, 0f, 0f, color)
        }
        c.drawLine(cx, cy, x, y, p)
    }

    // ---------- analog ----------

    private val ROMAN = arrayOf("XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI")
    private val KANJI = arrayOf("子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥")
    private val FRENCH = arrayOf("DOUZE", "UNE", "DEUX", "TROIS", "QUATRE", "CINQ", "SIX", "SEPT", "HUIT", "NEUF", "DIX", "ONZE")

    /**
     * Klokers KLOK-01 (v3.4, "Featured"; v3.5 details): the slide-rule
     * watch from the photo — white face, black Arabic hours on a disc that
     * turns so the current hour sits under the fixed orange marker at 12,
     * a 00/05/10…/55 minute scale on a second disc that turns the same
     * way, an inner SECOND ring with fine ticks and a vertical SECOND
     * label, an orange centre disc, and an orange straight line on the
     * second ring that turns with the seconds (v3.11: the crossed
     * lines — the X — are gone, the second is one straight line). No hands, no date window — the
     * discs ARE the time. The numerals are printed on the discs, so each
     * one is drawn rotated tangentially, exactly like the photo.
     *
     * The orange is a fixed constant, NOT dial.accent: a saved Studio
     * accent override (black, on his phone) was recolouring the disc,
     * cross, marker and 30°/HOUR black, so the v3.4 widget came out
     * with a black centre. The orange is the watch's identity — it
     * stays orange. Face/hands still honour the Studio overrides.
     */
    private fun drawKlokers(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val orange = 0xFFE8590C.toInt()
        val isDark = luminance(dial.face) < 0.38f
        val ink = dial.hands
        val inkRgb = Color.argb(165, Color.red(ink), Color.green(ink), Color.blue(ink))
        val ringColor = if (isDark) Color.argb(95, 255, 255, 255) else Color.argb(75, 0, 0, 0)
        val stepShadow = if (isDark) Color.argb(110, 0, 0, 0) else Color.argb(38, 0, 0, 0)

        // Porcelain / matte-lacquer face with subtle dish gradient
        c.drawCircle(cx, cy, r, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = ringColor
            style = Paint.Style.STROKE
            strokeWidth = size / 200f
        }
        c.drawCircle(cx, cy, r, rim)

        val minute = time.get(Calendar.MINUTE)
        val second = time.get(Calendar.SECOND)
        val secF = if (opts.sweepSecond && opts.secondHand) second + time.get(Calendar.MILLISECOND) / 1000f else second.toFloat()
        val hourAngle = ((time.get(Calendar.HOUR) % 12) + minute / 60f) * 30f
        val minuteAngle = if (opts.secondHand) (minute + secF / 60f) * 6f else minute * 6f

        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        // Subtle recessed step between the rotating hour disc and minute disc
        c.drawCircle(cx, cy, r * 0.685f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = stepShadow
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 220f, 1f)
        })

        // Hour disc: Arabic numerals, each rotated tangentially.
        val hourPaint = paint(ink, r * 0.16f, bold = true)
        c.save()
        c.rotate(-hourAngle, cx, cy)
        for (i in 0 until 12) {
            val v = if (i == 0) 12 else i
            c.save()
            c.rotate(i * 30f, cx, cy)
            drawRaisedText(c, v.toString(), cx, cy - r * 0.805f + hourPaint.textSize * 0.35f, hourPaint, size, false)
            c.restore()
        }
        c.restore()

        // Minute disc: precision ticks + 00..55 labels.
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = inkRgb
            strokeWidth = kotlin.math.max(size / 240f, 1f)
            strokeCap = Paint.Cap.ROUND
        }
        val minPaint = paint(ink, r * 0.072f, bold = true)
        c.save()
        c.rotate(-minuteAngle, cx, cy)
        for (m in 0 until 60) {
            val long = m % 5 == 0
            val (x1, y1) = point(cx, cy, r * (if (long) 0.60f else 0.63f), m * 6.0)
            val (x2, y2) = point(cx, cy, r * 0.66f, m * 6.0)
            c.drawLine(x1, y1, x2, y2, tickPaint)
        }
        for (m in 0 until 60 step 5) {
            c.save()
            c.rotate(m * 6f, cx, cy)
            drawRaisedText(c, "%02d".format(m), cx, cy - r * 0.56f + minPaint.textSize * 0.35f, minPaint, size, false)
            c.restore()
        }
        c.restore()

        // Inner SECOND ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = ringColor
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 300f, 0.9f)
        }
        c.drawCircle(cx, cy, r * 0.38f, ringPaint)
        c.drawCircle(cx, cy, r * 0.30f, ringPaint)
        val secTickPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(135, Color.red(ink), Color.green(ink), Color.blue(ink))
            strokeWidth = kotlin.math.max(size / 320f, 0.8f)
            strokeCap = Paint.Cap.ROUND
        }
        for (s in 0 until 60) {
            val long = s % 5 == 0
            val (x1, y1) = point(cx, cy, r * (if (long) 0.30f else 0.32f), s * 6.0)
            val (x2, y2) = point(cx, cy, r * 0.38f, s * 6.0)
            c.drawLine(x1, y1, x2, y2, secTickPaint)
        }
        val secondPaint = paint(inkRgb, r * 0.045f, bold = true)
        c.save()
        c.rotate(-90f, cx - r * 0.27f, cy)
        drawRaisedText(c, "SECOND", cx - r * 0.27f, cy + secondPaint.textSize * 0.35f, secondPaint, size, false)
        c.restore()
        if (opts.secondHand) {
            // v3.11: one straight radial line across the SECOND ring,
            // ending in a pointed arrow tip at the current second.
            // The crossed lines (X) are gone — he asked for a
            // straight line with a point.
            val secPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = orange
                strokeWidth = kotlin.math.max(size / 155f, 1.3f)
                strokeCap = Paint.Cap.ROUND
            }
            val (x1, y1) = point(cx, cy, r * 0.30f, secF * 6.0)
            val (x2, y2) = point(cx, cy, r * 0.40f, secF * 6.0)
            c.drawLine(x1, y1, x2, y2, secPaint)
            val (tx, ty) = point(cx, cy, r * 0.42f, secF * 6.0)
            val (bx1, by1) = point(cx, cy, r * 0.35f, secF * 6.0 - 3f)
            val (bx2, by2) = point(cx, cy, r * 0.35f, secF * 6.0 + 3f)
            c.drawPath(Path().apply {
                moveTo(tx, ty)
                lineTo(bx1, by1)
                lineTo(bx2, by2)
                close()
            }, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = orange
                style = Paint.Style.FILL
            })
        }

        if (opts.brand) {
            val brandPaint = paint(ink, r * 0.095f, bold = true)
            drawRaisedText(c, "klokers", cx, cy - r * 0.26f + brandPaint.textSize * 0.35f, brandPaint, size, false)
            val smallPaint = paint(Color.argb(200, Color.red(ink), Color.green(ink), Color.blue(ink)), r * 0.048f)
            drawRaisedText(c, "SWISS MADE", cx - r * 0.70f, cy - r * 0.14f + smallPaint.textSize * 0.35f, smallPaint, size, false)
            val sidePaint = paint(orange, r * 0.05f, bold = true)
            c.save()
            c.rotate(-90f, cx + r * 0.70f, cy + r * 0.20f)
            drawRaisedText(c, "30°/HOUR", cx + r * 0.70f, cy + r * 0.20f + sidePaint.textSize * 0.35f, sidePaint, size, false)
            c.restore()
            val triPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = orange }
            val tri = Path().apply {
                moveTo(cx + r * 0.82f, cy - r * 0.025f)
                lineTo(cx + r * 0.82f, cy + r * 0.025f)
                lineTo(cx + r * 0.77f, cy)
                close()
            }
            c.drawPath(tri, triPaint)
        }

        // Fixed orange marker at 12
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = orange
            strokeWidth = kotlin.math.max(size / 100f, 1.8f)
            strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(cx, cy - r * 0.99f, cx, cy - r * 0.72f, markPaint)

        // Matte orange centre disc with recessed ring
        val discRing = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = orange
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 155f, 1.3f)
        }
        c.drawCircle(cx, cy, r * 0.175f, discRing)
        c.drawCircle(cx, cy, r * 0.145f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(
                cx - r * 0.04f, cy - r * 0.04f, r * 0.20f,
                intArrayOf(lightenColor(orange, 0.12f), orange, shadeColor(orange, 0.84f)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
        })

        c.restore()
    }

    // ---------- dot-matrix digits (Nothing dial) ----------

    /** 5x7 dot font, rows top to bottom, '1' = a dot. */
    private val DOT_DIGITS: Array<Array<String>> = arrayOf(
        arrayOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"), // 0
        arrayOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"), // 1
        arrayOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"), // 2
        arrayOf("11111", "00010", "00100", "00010", "00001", "10001", "01110"), // 3
        arrayOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"), // 4
        arrayOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"), // 5
        arrayOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"), // 6
        arrayOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"), // 7
        arrayOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"), // 8
        arrayOf("01110", "10001", "10001", "01111", "00001", "00010", "01100")  // 9
    )

    private val MONTHS_SHORT = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val DAYS_SHORT = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

    /** One dot-matrix digit. (x, y) = top-left of the 5x7 cell, pitch = dot spacing. */
    private fun drawDotDigit(c: Canvas, digit: Int, x: Float, y: Float, pitch: Float, color: Int) {
        if (digit !in 0..9) return
        val dotR = pitch * 0.32f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = color }
        val rows = DOT_DIGITS[digit]
        for (row in 0 until 7) {
            for (col in 0 until 5) {
                if (rows[row][col] == '1') {
                    c.drawCircle(x + col * pitch, y + row * pitch, dotR, p)
                }
            }
        }
    }

    /** Dot-matrix digits (anything else is skipped). Returns the width drawn. */
    private fun drawDotText(c: Canvas, text: String, x: Float, y: Float, pitch: Float, color: Int): Float {
        var cx = x
        for (ch in text) {
            if (ch in '0'..'9') {
                drawDotDigit(c, ch - '0', cx, y, pitch, color)
                cx += 6 * pitch
            } else if (ch == ' ') {
                cx += 6 * pitch
            }
        }
        return cx - x
    }

    /** A ring gauge: grey track + coloured progress arc (270° sweep, gap at top-right). */
    private fun drawGaugeArc(c: Canvas, x: Float, y: Float, rad: Float, frac: Float, color: Int, width: Float) {
        val rect = RectF(x - rad, y - rad, x + rad, y + rad)
        val track = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = Color.argb(70, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
        }
        c.drawArc(rect, 135f, 270f, false, track)
        val prog = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
        }
        c.drawArc(rect, 135f, 270f * frac.coerceIn(0f, 1f), false, prog)
    }

    /**
     * Nothing (v3.11, "Featured"): six round black dot-matrix faces from
     * his photo, picked by opts.nothingFace (0..5) — the widget swipes
     * between them, the app preview swipes too. The orange is a fixed
     * constant, like the Klokers orange: it is the watch's identity.
     * Every number is real — time, date, temperature from the weather
     * line, battery %. The photo's KCAL/STEPS rings have no data source
     * in the app, so they show the battery instead, labelled BATTERY —
     * no fake numbers.
     */
    private fun drawNothing(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val orange = 0xFFFF3D00.toInt()
        val white = 0xFFFFFFFF.toInt()
        val grey = 0xFF9E9E9E.toInt()
        val lightBlue = 0xFF7FB3D5.toInt()

        c.drawCircle(cx, cy, r, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        val hour24 = opts.hour24
        val hour = if (hour24) time.get(Calendar.HOUR_OF_DAY) else {
            val h = time.get(Calendar.HOUR)
            if (h == 0) 12 else h
        }
        val minute = time.get(Calendar.MINUTE)
        val second = time.get(Calendar.SECOND)
        val hourStr = "%02d".format(hour)
        val minStr = "%02d".format(minute)
        val secStr = "%02d".format(second)
        val tempC: Int? = opts.weatherLine?.let { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val battery = opts.batteryPct
        val month = MONTHS_SHORT[time.get(Calendar.MONTH)]
        val day = time.get(Calendar.DAY_OF_MONTH)
        val dow = DAYS_SHORT[time.get(Calendar.DAY_OF_WEEK) - 1]
        val face = opts.nothingFace.coerceIn(0, 5)

        when (face) {
            0 -> {
                // Striped bands + dot-matrix time in the black centre band.
                // Three grey bands above and below the black band, darker
                // toward the centre, like the photo.
                val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
                val bandH = (r - r * 0.22f) / 3f
                val topGreys = intArrayOf(0xFF8A8A8A.toInt(), 0xFF6E6E6E.toInt(), 0xFF4A4A4A.toInt())
                for (i in 0 until 3) {
                    bandPaint.color = topGreys[i]
                    val top = cy - r + i * bandH
                    c.drawRect(cx - r, top, cx + r, top + bandH, bandPaint)
                    bandPaint.color = topGreys[2 - i]
                    val bTop = cy + r * 0.22f + i * bandH
                    c.drawRect(cx - r, bTop, cx + r, bTop + bandH, bandPaint)
                }
                bandPaint.color = 0xFF000000.toInt()
                c.drawRect(cx - r, cy - r * 0.22f, cx + r, cy + r * 0.22f, bandPaint)
                val p = r * 0.045f
                val timeW = 28 * p
                val x0 = cx - timeW / 2f
                val y0 = cy - 3.5f * p
                drawDotText(c, hourStr, x0, y0, p, orange)
                drawDotText(c, minStr, x0 + 16 * p, y0, p, white)
                drawDotText(c, secStr, x0 + timeW + 0.06f * r, y0 + 2 * p, p * 0.55f, white)
            }
            1 -> {
                // Big dot-matrix time + temp arc (top-left) + battery arc (bottom-left).
                val p = r * 0.055f
                val timeW = 28 * p
                val x0 = cx - timeW / 2f
                val y0 = cy - 3.5f * p
                drawDotText(c, hourStr, x0, y0, p, orange)
                drawDotText(c, minStr, x0 + 16 * p, y0, p, white)
                val arcR = r * 0.19f
                val arcW = kotlin.math.max(size / 130f, 2f)
                drawGaugeArc(c, cx - r * 0.55f, cy - r * 0.45f, arcR, (tempC ?: 0) / 40f, lightBlue, arcW)
                drawGaugeArc(c, cx - r * 0.55f, cy + r * 0.45f, arcR, (battery ?: 0) / 100f, orange, arcW)
                val numPaint = paint(white, r * 0.085f, bold = true)
                val labPaint = paint(grey, r * 0.045f)
                val tempTxt = tempC?.toString() ?: "--"
                drawRaisedText(c, tempTxt, cx - r * 0.55f, cy - r * 0.45f + numPaint.textSize * 0.35f, numPaint, size, false)
                drawRaisedText(c, "°C", cx - r * 0.55f, cy - r * 0.45f + r * 0.14f, labPaint, size, false)
                val batTxt = battery?.toString() ?: "--"
                drawRaisedText(c, batTxt, cx - r * 0.55f, cy + r * 0.45f + numPaint.textSize * 0.35f, numPaint, size, false)
                drawRaisedText(c, "BATTERY", cx - r * 0.55f, cy + r * 0.45f + r * 0.14f, labPaint, size, false)
            }
            2 -> {
                // Date on top, big hour, small minute, three overlapping circles on the right.
                val datePaint = paint(white, r * 0.085f)
                drawRaisedText(c, "$month $day", cx - r * 0.10f, cy - r * 0.62f + datePaint.textSize * 0.35f, datePaint, size, false)
                val hourPaint = paint(white, r * 0.42f, bold = true)
                drawRaisedText(c, hour.toString(), cx - r * 0.30f, cy + r * 0.05f + hourPaint.textSize * 0.35f, hourPaint, size, false)
                val minPaint = paint(grey, r * 0.16f, bold = true)
                drawRaisedText(c, minStr, cx - r * 0.30f, cy + r * 0.45f + minPaint.textSize * 0.35f, minPaint, size, false)
                c.drawCircle(cx + r * 0.52f, cy - r * 0.42f, r * 0.22f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = orange })
                c.drawCircle(cx + r * 0.55f, cy + r * 0.05f, r * 0.24f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = white })
                c.drawCircle(cx + r * 0.50f, cy + r * 0.48f, r * 0.18f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = 0xFF6E6E6E.toInt() })
            }
            3 -> {
                // Two white circles (mini analog + date) and an orange figure-8 with battery.
                val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = white }
                c.drawCircle(cx - r * 0.48f, cy - r * 0.38f, r * 0.24f, whitePaint)
                c.drawCircle(cx - r * 0.48f, cy + r * 0.38f, r * 0.24f, whitePaint)
                // Mini analog: 4 ticks + hour/minute hands.
                val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = 0xFF111111.toInt()
                    strokeWidth = kotlin.math.max(size / 300f, 1f)
                    strokeCap = Paint.Cap.ROUND
                }
                for (a in 0 until 4) {
                    val (x1, y1) = point(cx - r * 0.48f, cy - r * 0.38f, r * 0.20f, a * 90.0)
                    val (x2, y2) = point(cx - r * 0.48f, cy - r * 0.38f, r * 0.23f, a * 90.0)
                    c.drawLine(x1, y1, x2, y2, tickPaint)
                }
                val hourAngle = ((time.get(Calendar.HOUR) % 12) + minute / 60f) * 30f
                val minAngle = minute * 6f
                drawHand(c, cx - r * 0.48f, cy - r * 0.38f, hourAngle.toDouble(), r * 0.12f, kotlin.math.max(size / 220f, 1.5f), 0xFF111111.toInt())
                drawHand(c, cx - r * 0.48f, cy - r * 0.38f, minAngle.toDouble(), r * 0.18f, kotlin.math.max(size / 260f, 1.2f), 0xFF111111.toInt())
                c.drawCircle(cx - r * 0.48f, cy - r * 0.38f, r * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = orange })
                // Date circle.
                val dowPaint = paint(0xFF111111.toInt(), r * 0.09f, bold = true)
                drawRaisedText(c, dow, cx - r * 0.48f, cy + r * 0.34f + dowPaint.textSize * 0.35f, dowPaint, size, false)
                val dayPaint = paint(0xFF111111.toInt(), r * 0.14f, bold = true)
                drawRaisedText(c, day.toString(), cx - r * 0.48f, cy + r * 0.48f + dayPaint.textSize * 0.35f, dayPaint, size, false)
                // Orange figure-8: two stacked rings.
                val eightPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = orange
                    style = Paint.Style.STROKE
                    strokeWidth = kotlin.math.max(size / 90f, 2.5f)
                }
                c.drawCircle(cx + r * 0.48f, cy - r * 0.28f, r * 0.16f, eightPaint)
                c.drawCircle(cx + r * 0.48f, cy + r * 0.06f, r * 0.16f, eightPaint)
                // Battery beside the 8.
                val batPaint = paint(orange, r * 0.13f, bold = true)
                drawRaisedText(c, "${battery ?: "--"}%", cx + r * 0.80f, cy - r * 0.08f + batPaint.textSize * 0.35f, batPaint, size, false)
                val batLab = paint(grey, r * 0.045f)
                drawRaisedText(c, "BATTERY", cx + r * 0.80f, cy + r * 0.08f + batLab.textSize * 0.35f, batLab, size, false)
            }
            4 -> {
                // Dot-matrix time + battery arc (top-right) + white date circle (bottom-right).
                val p = r * 0.05f
                val timeW = 28 * p
                val x0 = cx - r * 0.05f - timeW / 2f
                val y0 = cy - r * 0.12f - 3.5f * p
                drawDotText(c, hourStr, x0, y0, p, white)
                drawDotText(c, minStr, x0 + 16 * p, y0, p, white)
                drawGaugeArc(c, cx + r * 0.58f, cy - r * 0.50f, r * 0.16f, (battery ?: 0) / 100f, orange, kotlin.math.max(size / 130f, 2f))
                val batPaint = paint(white, r * 0.075f, bold = true)
                drawRaisedText(c, "${battery ?: "--"}", cx + r * 0.58f, cy - r * 0.50f + batPaint.textSize * 0.35f, batPaint, size, false)
                val batLab = paint(grey, r * 0.04f)
                drawRaisedText(c, "BATTERY", cx + r * 0.58f, cy - r * 0.50f + r * 0.12f, batLab, size, false)
                c.drawCircle(cx + r * 0.52f, cy + r * 0.45f, r * 0.24f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = white })
                val dowPaint = paint(0xFF111111.toInt(), r * 0.09f, bold = true)
                drawRaisedText(c, dow, cx + r * 0.52f, cy + r * 0.41f + dowPaint.textSize * 0.35f, dowPaint, size, false)
                val dayPaint = paint(0xFF111111.toInt(), r * 0.14f, bold = true)
                drawRaisedText(c, day.toString(), cx + r * 0.52f, cy + r * 0.55f + dayPaint.textSize * 0.35f, dayPaint, size, false)
            }
            else -> {
                // Concentric rings + hour (top-left) and seconds (bottom-right) in dots.
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = Color.argb(120, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = kotlin.math.max(size / 400f, 0.8f)
                }
                for (rad in floatArrayOf(0.30f, 0.45f, 0.60f, 0.75f)) {
                    c.drawCircle(cx - r * 0.05f, cy, r * rad, ringPaint)
                }
                drawDotText(c, hourStr, cx - r * 0.62f, cy - r * 0.55f, r * 0.055f, white)
                drawDotText(c, secStr, cx + r * 0.35f, cy + r * 0.35f, r * 0.045f, white)
            }
        }
        c.restore()
    }

    /**
     * Braun (v3.11, "Featured"): the clean white wall clock from his
     * photo — big red hour numerals, small blue minute numerals 1-60
     * around the rim, BRAUN under 12, quarter labels (o'clock, 1/4 to,
     * 1/4 past, 1/2 past) around a thin inner circle, red hour hand,
     * blue minute hand, blue centre dot. No second hand, like the photo.
     * The red and blue are fixed constants — the dial's identity.
     */
    private fun drawBraun(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val red = 0xFFD32F2F.toInt()
        val blue = 0xFF1E3A8A.toInt()
        val ink = 0xFF1A1A1A.toInt()
        val grey = 0xFF6B7280.toInt()

        c.drawCircle(cx, cy, r, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        // Minute numerals 1..60, small blue around the rim (5s bolder).
        val minPaint = paint(blue, r * 0.052f)
        val minBoldPaint = paint(blue, r * 0.064f, bold = true)
        for (m in 1..60) {
            val (x, y) = point(cx, cy, r * 0.88f, m * 6.0)
            val p = if (m % 5 == 0) minBoldPaint else minPaint
            drawRaisedText(c, m.toString(), x, y + p.textSize * 0.35f, p, size, false)
        }
        // Hour numerals 1..12, big red.
        val hourPaint = paint(red, r * 0.17f, bold = true)
        for (h in 1..12) {
            val (x, y) = point(cx, cy, r * 0.70f, h * 30.0)
            drawRaisedText(c, h.toString(), x, y + hourPaint.textSize * 0.35f, hourPaint, size, false)
        }
        // BRAUN under 12.
        val brandPaint = paint(ink, r * 0.075f, bold = true)
        drawRaisedText(c, "BRAUN", cx, cy - r * 0.42f + brandPaint.textSize * 0.35f, brandPaint, size, false)
        // Thin inner circle with arrowheads at the quarters.
        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(110, 30, 58, 138)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 320f, 0.9f)
        }
        c.drawCircle(cx, cy, r * 0.30f, circlePaint)
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = blue }
        for (a in 0 until 4) {
            val deg = a * 90.0
            val (tx, ty) = point(cx, cy, r * 0.30f, deg)
            val rad = Math.toRadians(deg)
            val dx = kotlin.math.sin(rad).toFloat()
            val dy = -kotlin.math.cos(rad).toFloat()
            val px = -dy
            val py = dx
            val s = r * 0.03f
            val tri = Path().apply {
                moveTo(tx + dx * s, ty + dy * s)
                lineTo(tx - dx * s * 0.4f + px * s * 0.7f, ty - dy * s * 0.4f + py * s * 0.7f)
                lineTo(tx - dx * s * 0.4f - px * s * 0.7f, ty - dy * s * 0.4f - py * s * 0.7f)
                close()
            }
            c.drawPath(tri, arrowPaint)
        }
        // Quarter labels.
        val labelPaint = paint(grey, r * 0.055f)
        drawRaisedText(c, "o'clock", cx, cy - r * 0.17f + labelPaint.textSize * 0.35f, labelPaint, size, false)
        drawRaisedText(c, "1/4 to", cx - r * 0.48f, cy + labelPaint.textSize * 0.35f, labelPaint, size, false)
        drawRaisedText(c, "1/4 past", cx + r * 0.48f, cy + labelPaint.textSize * 0.35f, labelPaint, size, false)
        drawRaisedText(c, "1/2 past", cx, cy + r * 0.42f + labelPaint.textSize * 0.35f, labelPaint, size, false)
        // Hands: red hour, blue minute.
        val minute = time.get(Calendar.MINUTE)
        val hourAngle = ((time.get(Calendar.HOUR) % 12) + minute / 60f) * 30f
        val minuteAngle = minute * 6f
        taperedHand(c, cx, cy, hourAngle.toDouble(), r * 0.52f, size / 28f, size / 90f, red)
        taperedHand(c, cx, cy, minuteAngle.toDouble(), r * 0.78f, size / 36f, size / 110f, blue)
        c.drawCircle(cx, cy, r * 0.05f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = blue })
        c.restore()
    }

    /** Tapered hand: a filled path, wide at the base, narrow at the tip. */
    private fun taperedHand(c: Canvas, cx: Float, cy: Float, angleDeg: Double, len: Float, baseW: Float, tipW: Float, color: Int) {
        val rad = Math.toRadians(angleDeg - 90.0)
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val px = -dy
        val py = dx
        val tipX = cx + dx * len
        val tipY = cy + dy * len
        val path = Path().apply {
            moveTo(cx + px * baseW, cy + py * baseW)
            lineTo(tipX + px * tipW, tipY + py * tipW)
            lineTo(tipX - px * tipW, tipY - py * tipW)
            lineTo(cx - px * baseW, cy - py * baseW)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = color })
    }

    private fun drawAurora(c: Canvas, cx: Float, cy: Float, r: Float, time: Calendar, opts: DialSettings) {
        val top = opts.auroraTop ?: AURORA_LAGOON.first
        val mid = opts.auroraMid ?: AURORA_LAGOON.second
        val base = opts.auroraBase ?: AURORA_LAGOON.third
        val t = time.get(Calendar.MINUTE) + time.get(Calendar.SECOND) / 60f
        val blob = { fx: Float, fy: Float, color: Int, rad: Float, phase: Float ->
            val dx = sin(t * 0.05f + phase) * r * 0.05f
            val dy = cos(t * 0.04f + phase) * r * 0.05f
            val bx = cx + fx * r + dx
            val by = cy + fy * r + dy
            val radius = rad * r
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                shader = RadialGradient(
                    bx, by, radius,
                    intArrayOf(Color.argb(150, Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            }
            c.drawCircle(bx, by, radius, paint)
        }
        blob(0f, -0.52f, top, 0.62f, 0f)
        blob(-0.48f, 0.05f, mid, 0.58f, 2.1f)
        blob(0.48f, 0.02f, mid, 0.58f, 4.2f)
        blob(-0.30f, 0.55f, base, 0.60f, 1.2f)
        blob(0.32f, 0.55f, base, 0.60f, 3.3f)
    }

    private fun drawNoir24(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val accent = dial.accent
        val isDark = luminance(dial.face) < 0.4f
        val subInk = if (isDark) 255 else 20

        // Face with deep subtle vignette
        c.drawCircle(cx, cy, r, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(65, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = size / 200f
        }
        c.drawCircle(cx, cy, r, rim)

        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        if (opts.aurora) drawAurora(c, cx, cy, r, time, opts)

        // Minute track around the edge.
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(115, subInk, subInk, subInk)
            strokeWidth = kotlin.math.max(size / 320f, 0.9f)
            strokeCap = Paint.Cap.ROUND
        }
        for (m in 0 until 60) {
            val long = m % 5 == 0
            val (x1, y1) = point(cx, cy, r * (if (long) 0.90f else 0.93f), m * 6.0)
            val (x2, y2) = point(cx, cy, r * 0.97f, m * 6.0)
            c.drawLine(x1, y1, x2, y2, tickPaint)
        }

        // Accent minute marker on the edge track at the current minute
        val minuteAngle = time.get(Calendar.MINUTE) * 6.0
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = accent
            strokeWidth = kotlin.math.max(size / 125f, 1.5f)
            strokeCap = Paint.Cap.ROUND
        }
        val (mkx1, mky1) = point(cx, cy, r * 0.885f, minuteAngle)
        val (mkx2, mky2) = point(cx, cy, r * 0.98f, minuteAngle)
        c.drawLine(mkx1, mky1, mkx2, mky2, markerPaint)

        // Weather on top
        if (opts.showWeather) {
            opts.weatherLine?.let { line ->
                val temp = line.substringBefore(" ")
                val top = cy - r * 0.80f
                val cloud = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(220, subInk, subInk, subInk) }
                val cw = r * 0.115f
                val ccx = cx - r * 0.20f
                c.drawCircle(ccx - cw * 0.45f, top + cw * 0.28f, cw * 0.42f, cloud)
                c.drawCircle(ccx, top, cw * 0.55f, cloud)
                c.drawCircle(ccx + cw * 0.5f, top + cw * 0.3f, cw * 0.4f, cloud)
                c.drawRoundRect(RectF(ccx - cw * 0.85f, top, ccx + cw * 0.9f, top + cw * 0.62f), cw * 0.3f, cw * 0.3f, cloud)
                val wPaint = paint(Color.argb(225, subInk, subInk, subInk), r * 0.085f, bold = true)
                drawRaisedText(c, temp, cx + r * 0.17f, top + cw * 0.45f + wPaint.textSize * 0.35f, wPaint, size, false)
            }
        }

        // Subtle focus glow behind the centre numerals
        c.drawRoundRect(
            RectF(cx - r * 0.21f, cy - r * 0.36f, cx + r * 0.21f, cy + r * 0.37f),
            r * 0.12f, r * 0.12f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = if (isDark) Color.argb(26, 255, 255, 255) else Color.argb(18, 0, 0, 0)
            }
        )

        // Hour strip: 24h or 12h with smooth flank fade
        val hourPaint = paint(dial.hands, r * 0.31f, bold = true)
        val hy = cy - r * 0.16f
        if (opts.hour24) {
            val hour24 = time.get(Calendar.HOUR_OF_DAY)
            for (i in -2..2) {
                val h = (hour24 + i + 24) % 24
                val x = cx + i * r * 0.36f
                if (i == 0) drawRaisedText(c, "%02d".format(h), x, hy + hourPaint.textSize * 0.35f, hourPaint, size, false)
                else {
                    val a = if (kotlin.math.abs(i) == 1) 155 else 75
                    val flank = paint(Color.argb(a, Color.red(dial.hands), Color.green(dial.hands), Color.blue(dial.hands)), r * 0.125f)
                    drawRaisedText(c, "%02d".format(h), x, hy + flank.textSize * 0.35f, flank, size, false)
                }
            }
        } else {
            val h12raw = time.get(Calendar.HOUR) % 12
            val hour12 = if (h12raw == 0) 12 else h12raw
            for (i in -2..2) {
                val h = ((hour12 - 1 + i + 120) % 12) + 1
                val x = cx + i * r * 0.36f
                if (i == 0) drawRaisedText(c, "%02d".format(h), x, hy + hourPaint.textSize * 0.35f, hourPaint, size, false)
                else {
                    val a = if (kotlin.math.abs(i) == 1) 155 else 75
                    val flank = paint(Color.argb(a, Color.red(dial.hands), Color.green(dial.hands), Color.blue(dial.hands)), r * 0.125f)
                    drawRaisedText(c, "%02d".format(h), x, hy + flank.textSize * 0.35f, flank, size, false)
                }
            }
            val ampm = if (time.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
            val apPaint = paint(Color.argb(185, subInk, subInk, subInk), r * 0.06f, bold = true)
            drawRaisedText(c, ampm, cx, cy - r * 0.42f + apPaint.textSize * 0.35f, apPaint, size, false)
        }

        // Minute strip with smooth flank fade
        val minute = time.get(Calendar.MINUTE)
        val minPaint = paint(accent, r * 0.27f, bold = true)
        val my = cy + r * 0.20f
        for (i in -3..3) {
            val m = (minute + i + 60) % 60
            val x = cx + i * r * 0.235f
            if (i == 0) drawRaisedText(c, "%02d".format(m), x, my + minPaint.textSize * 0.35f, minPaint, size, false)
            else {
                val a = when (kotlin.math.abs(i)) { 1 -> 185; 2 -> 115; else -> 55 }
                val flank = paint(Color.argb(a, Color.red(accent), Color.green(accent), Color.blue(accent)), r * 0.10f)
                drawRaisedText(c, "%02d".format(m), x, my + flank.textSize * 0.35f, flank, size, false)
            }
        }

        // Date line — auto-fit to the circle chord at y = 0.52r so long dates never clip
        val dateText = java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.ENGLISH).format(time.time)
        var dSize = r * 0.085f
        val datePaint = paint(Color.argb(205, subInk, subInk, subInk), dSize)
        val maxDateW = r * 1.48f
        while (datePaint.measureText(dateText) > maxDateW && dSize > r * 0.045f) {
            dSize *= 0.92f
            datePaint.textSize = dSize
        }
        drawRaisedText(c, dateText, cx, cy + r * 0.52f + datePaint.textSize * 0.35f, datePaint, size, false)

        if (opts.showBattery) {
            opts.batteryPct?.let { pct ->
                val bPaint = paint(Color.argb(175, subInk, subInk, subInk), r * 0.07f)
                drawRaisedText(c, "Battery $pct%", cx, cy + r * 0.68f + bPaint.textSize * 0.35f, bPaint, size, false)
            }
        }
        if (opts.secondHand) {
            val sPaint = paint(Color.argb(170, subInk, subInk, subInk), r * 0.06f, bold = true)
            drawRaisedText(c, "%02ds".format(time.get(Calendar.SECOND)), cx, cy + r * 0.80f + sPaint.textSize * 0.35f, sPaint, size, false)
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = accent
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 340f, 1.2f)
                strokeCap = Paint.Cap.ROUND
            }
            val arcRect = RectF(cx - r * 0.982f, cy - r * 0.982f, cx + r * 0.982f, cy + r * 0.982f)
            c.drawArc(arcRect, -90f, time.get(Calendar.SECOND) * 6f, false, arcPaint)
        }

        c.restore()
    }

    /**
     * Chrono (v3.9.9, "Featured"): the white chronograph from the photo —
     * black Arabic hours (12, 3 and 6 give way to the subdials and the
     * date window), minute track with 05..60 numerals, a 30-minute
     * counter at 12 and a 12-hour counter at 6 whose hands follow the
     * real time, a date window at 3, tapered black hands and a thin
     * centre seconds hand. Draws its own hands here (like Klokers), so
     * it needs a full re-render every second — see needsFullSecondRender.
     */
    private fun drawChrono(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings(), includeHands: Boolean = true) {
        val cx = size / 2f
        val cy = size / 2f
        val ink = dial.hands
        val accent = dial.accent
        val isDark = luminance(dial.face) < 0.38f

        // Enamel / sunburst face
        c.drawCircle(cx, cy, r, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (isDark) Color.argb(80, 255, 255, 255) else Color.argb(70, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = size / 200f
        }
        c.drawCircle(cx, cy, r, rim)

        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        // Precision railroad outer minute track
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(175, Color.red(ink), Color.green(ink), Color.blue(ink))
            strokeWidth = kotlin.math.max(size / 310f, 0.9f)
            strokeCap = Paint.Cap.ROUND
        }
        val majorTickPaint = Paint(tickPaint).apply {
            strokeWidth = kotlin.math.max(size / 210f, 1.2f)
        }
        for (m in 0 until 60) {
            val long = m % 5 == 0
            val (x1, y1) = point(cx, cy, r * (if (long) 0.895f else 0.930f), m * 6.0)
            val (x2, y2) = point(cx, cy, r * 0.97f, m * 6.0)
            c.drawLine(x1, y1, x2, y2, if (long) majorTickPaint else tickPaint)
        }
        val minNumPaint = paint(ink, r * 0.062f, bold = true)
        for (m in 0 until 60 step 5) {
            c.save()
            c.rotate(m * 6f, cx, cy)
            drawRaisedText(c, if (m == 0) "60" else "%02d".format(m), cx, cy - r * 0.842f + minNumPaint.textSize * 0.35f, minNumPaint, size, false)
            c.restore()
        }

        // Hour numerals — 12, 6, and (if dateWindow) 3 give way to subdials & date aperture
        val hourPaint = paint(ink, r * 0.132f, bold = true)
        for (h in 1..12) {
            if (h == 6 || h == 12) continue
            if (h == 3 && opts.dateWindow && dial.dateAt == 3) continue
            val (x, y) = point(cx, cy, r * 0.70f, h * 30.0)
            drawRaisedText(c, h.toString(), x, y + hourPaint.textSize * 0.35f, hourPaint, size, false)
        }

        // Recessed concentric guilloché subdial
        val subBg = if (isDark) lightenColor(dial.face, 0.08f) else shadeColor(dial.face, 0.94f)
        val subEdge = if (isDark) shadeColor(dial.face, 0.5f) else shadeColor(dial.face, 0.86f)
        fun subdial(scx: Float, scy: Float, sr: Float, labels: List<Pair<Double, String>>, handDeg: Double) {
            c.drawCircle(scx, scy, sr, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                shader = RadialGradient(scx, scy, sr, intArrayOf(subBg, subEdge), floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP)
            })
            // Concentric snail-turn micro-grooves
            val groove = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = if (isDark) Color.argb(18, 255, 255, 255) else Color.argb(18, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 520f, 0.6f)
            }
            var gr = sr * 0.35f
            while (gr < sr * 0.92f) {
                c.drawCircle(scx, scy, gr, groove)
                gr += sr * 0.10f
            }
            // Beveled rim
            c.drawCircle(scx, scy, sr, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(110, Color.red(ink), Color.green(ink), Color.blue(ink))
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 360f, 0.9f)
            })
            val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(150, Color.red(ink), Color.green(ink), Color.blue(ink))
                strokeWidth = kotlin.math.max(size / 380f, 0.8f)
                strokeCap = Paint.Cap.ROUND
            }
            for (t in 0 until 30) {
                val long = t % 5 == 0
                val (x1, y1) = point(scx, scy, sr * (if (long) 0.78f else 0.84f), t * 12.0)
                val (x2, y2) = point(scx, scy, sr * 0.93f, t * 12.0)
                c.drawLine(x1, y1, x2, y2, tp)
            }
            val lp = paint(ink, sr * 0.28f, bold = true)
            for ((deg, txt) in labels) {
                val (x, y) = point(scx, scy, sr * 0.59f, deg)
                drawRaisedText(c, txt, x, y + lp.textSize * 0.35f, lp, size, false)
            }
            // Counterweighted subdial hand
            val (hx, hy) = point(scx, scy, sr * 0.74f, handDeg)
            val (tx, ty) = point(scx, scy, sr * 0.20f, handDeg + 180.0)
            c.drawLine(tx, ty, hx, hy, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = accent
                strokeWidth = kotlin.math.max(size / 250f, 1.1f)
                strokeCap = Paint.Cap.ROUND
            })
            c.drawCircle(scx, scy, size / 145f, paint(accent))
        }

        val minute = time.get(Calendar.MINUTE)
        subdial(cx, cy - r * 0.52f, r * 0.24f,
            listOf(0.0 to "30", 60.0 to "5", 120.0 to "10", 180.0 to "15", 240.0 to "20", 300.0 to "25"),
            (minute % 30) * 12.0)
        val hour12 = time.get(Calendar.HOUR) % 12
        subdial(cx, cy + r * 0.52f, r * 0.24f,
            listOf(0.0 to "12", 60.0 to "2", 120.0 to "4", 180.0 to "6", 240.0 to "8", 300.0 to "10"),
            hour12 * 30.0)

        // Beveled date window at 3
        if (opts.dateWindow && dial.dateAt == 3) {
            val dw = r * 0.175f
            val dh = r * 0.145f
            val dx = cx + r * 0.68f
            val rect = RectF(dx - dw / 2f, cy - dh / 2f, dx + dw / 2f, cy + dh / 2f)
            c.drawRoundRect(rect, size / 180f, size / 180f, paint(0xFFFFFFFF.toInt()))
            c.drawRoundRect(rect, size / 180f, size / 180f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(140, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 360f, 1f)
            })
            val dPaint = paint(0xFF111111.toInt(), r * 0.105f, bold = true)
            c.drawText("%02d".format(time.get(Calendar.DAY_OF_MONTH)), dx, cy + dPaint.textSize * 0.35f, dPaint)
        }

        if (opts.brand) {
            val bPaint = paint(ink, r * 0.055f, bold = true).apply { letterSpacing = 0.08f }
            drawRaisedText(c, "CHRONOSCOPE", cx - r * 0.34f, cy - r * 0.10f + bPaint.textSize * 0.35f, bPaint, size, false)
        }

        if (includeHands) {
            DialRealism.drawHands(
                c, cx, cy, r, size, time,
                handColor = ink,
                secondColor = if (accent == ink) 0xFFC62828.toInt() else accent,
                showSecond = true, // Chrono centre seconds always run
                hours24 = false, thin = false,
                lume = isDark, glow = false, sweep = opts.sweepSecond
            )
        }

        c.restore()
    }

    /** One planet on the Planetarium: angle°, orbit radius, colour, dot radius. */
    private data class PlanetDot(val deg: Double, val orbit: Float, val color: Int, val dot: Float)

    /**
     * Planetarium (v3.9.9, "Featured"): the deep-blue starry dial from
     * the photo — concentric orbit rings, planets fixed where the photo
     * has them, a gold sun at the centre, a month ring with a gold
     * marker on the current month, and thin gold hands. No numerals, no
     * date window. The planets do not move: their true positions need
     * astronomy, and a fake orbit would be a lie on a watch.
     */
    private fun drawPlanet(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val gold = dial.hands
        val zodiacGold = dial.accent

        // Deep cosmic starry aventurine face
        val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(cx, cy, r,
                intArrayOf(lightenColor(dial.face, 0.10f), dial.face, shadeColor(dial.face, 0.65f)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawCircle(cx, cy, r, facePaint)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(90, 212, 175, 55)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 220f, 1f)
        }
        c.drawCircle(cx, cy, r, rim)

        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })

        // Stars: deterministic positions
        fun frac(x: Double): Double = x - kotlin.math.floor(x)
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        for (i in 1..125) {
            val a1 = frac(kotlin.math.sin(i * 12.9898) * 43758.5453)
            val a2 = frac(kotlin.math.sin(i * 78.233) * 12543.1234)
            val a3 = frac(kotlin.math.sin(i * 39.346) * 9876.5432)
            val (sx, sy) = point(cx, cy, kotlin.math.sqrt(a2).toFloat() * r * 0.92f, a1 * 360.0)
            starPaint.color = Color.argb((95 + a3 * 160).toInt(), 255, 255, 255)
            c.drawCircle(sx, sy, size / (520f - (a3 * 250f).toFloat()), starPaint)
        }

        // Orbit rings
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(80, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 650f, 0.7f)
        }
        for (k in 1..5) c.drawCircle(cx, cy, r * (0.155f * k), ringPaint)

        // 3D shaded planets with spherical specular highlight (+ Saturn ring on planet 4)
        val planets = listOf(
            PlanetDot(305.0, 0.775f, 0xFF9FC3E8.toInt(), 0.032f),
            PlanetDot(195.0, 0.62f, 0xFF9FB2C8.toInt(), 0.025f),
            PlanetDot(215.0, 0.465f, 0xFFD94A38.toInt(), 0.027f),
            PlanetDot(40.0, 0.62f, 0xFFE8C874.toInt(), 0.035f),
            PlanetDot(155.0, 0.775f, 0xFFE29382.toInt(), 0.023f),
            PlanetDot(100.0, 0.31f, 0xFFC5D0DF.toInt(), 0.021f)
        )
        planets.forEachIndexed { idx, p ->
            val (px, py) = point(cx, cy, p.orbit * r, p.deg)
            val pr = p.dot * r
            c.drawCircle(px, py, pr, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                shader = RadialGradient(
                    px - pr * 0.35f, py - pr * 0.35f, pr * 1.45f,
                    intArrayOf(lightenColor(p.color, 0.48f), p.color, shadeColor(p.color, 0.38f)),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
            })
            if (idx == 3) {
                // Saturn ring tilt
                c.save()
                c.translate(px, py)
                c.rotate(-25f)
                c.drawOval(RectF(-pr * 1.85f, -pr * 0.52f, pr * 1.85f, pr * 0.52f), Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    color = Color.argb(175, 240, 210, 140)
                    style = Paint.Style.STROKE
                    strokeWidth = kotlin.math.max(pr * 0.22f, 1f)
                })
                c.restore()
            }
        }

        // Zodiac, Month, and Degree rings (spaced cleanly so the outer month pointer never overlaps degree numerals)
        val zodiac = arrayOf("CAPRICORN", "AQUARIUS", "PISCES", "ARIES", "TAURUS", "GEMINI",
            "CANCER", "LEO", "VIRGO", "LIBRA", "SCORPIO", "SAGITTARIUS")
        val zPaint = paint(Color.argb(215, Color.red(zodiacGold), Color.green(zodiacGold), Color.blue(zodiacGold)), r * 0.028f, bold = true)
        for (i in zodiac.indices) {
            c.save()
            c.rotate(i * 30f, cx, cy)
            drawRaisedText(c, zodiac[i], cx, cy - r * 0.825f + zPaint.textSize * 0.35f, zPaint, size, false)
            c.restore()
        }

        val months = arrayOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
            "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")
        val mPaint = paint(Color.argb(225, 255, 255, 255), r * 0.040f, bold = true)
        for (i in months.indices) {
            c.save()
            c.rotate(i * 30f, cx, cy)
            drawRaisedText(c, months[i], cx, cy - r * 0.880f + mPaint.textSize * 0.35f, mPaint, size, false)
            c.restore()
        }

        val dPaint = paint(Color.argb(180, 255, 255, 255), r * 0.027f)
        for (i in 0 until 12) {
            c.save()
            c.rotate(i * 30f, cx, cy)
            drawRaisedText(c, "${i * 30}", cx, cy - r * 0.935f + dPaint.textSize * 0.35f, dPaint, size, false)
            c.restore()
        }

        // Bezel-edge gold current-month pointer (sits cleanly at 0.962r..0.992r outside the degree ring)
        val monthAngle = time.get(Calendar.MONTH) * 30.0
        val (mx, my) = point(cx, cy, r * 0.992f, monthAngle)
        val rad = Math.toRadians(monthAngle - 90.0)
        val ox = cos(rad).toFloat()
        val oy = sin(rad).toFloat()
        val s = size / 95f
        val tri = Path().apply {
            moveTo(mx - ox * s * 0.95f, my - oy * s * 0.95f)
            lineTo(mx - oy * s * 0.65f, my + ox * s * 0.65f)
            lineTo(mx + oy * s * 0.65f, my - ox * s * 0.65f)
            close()
        }
        c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = gold })

        // Gold hands + glowing sun at centre
        val hourAngle = ((time.get(Calendar.HOUR) % 12) + time.get(Calendar.MINUTE) / 60f) * 30f
        val minAngle = (time.get(Calendar.MINUTE) + time.get(Calendar.SECOND) / 60f) * 6f
        taperedHand(c, cx, cy, hourAngle.toDouble(), r * 0.50f, r * 0.024f, r * 0.006f, gold)
        taperedHand(c, cx, cy, minAngle.toDouble(), r * 0.74f, r * 0.019f, r * 0.005f, gold)

        // Sun corona + golden sun sphere
        c.drawCircle(cx, cy, r * 0.11f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(cx, cy, r * 0.11f,
                intArrayOf(Color.argb(120, Color.red(gold), Color.green(gold), Color.blue(gold)), Color.TRANSPARENT),
                floatArrayOf(0.3f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(cx, cy, r * 0.056f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(cx - r * 0.018f, cy - r * 0.018f, r * 0.08f,
                intArrayOf(lightenColor(gold, 0.5f), gold, shadeColor(gold, 0.7f)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(cx, cy, r * 0.076f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = gold
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 480f, 0.8f)
        })

        c.restore()
    }

    private fun drawAnalog(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings(), includeHands: Boolean = true) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        val isDark = luminance(dial.face) < 0.35f

        // Enamel / sunburst dial dish
        val facePaint = dialSurfacePaint(cx, cy, r, dial.face, 1f)
        if (dial.squircle) {
            c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, facePaint)
        } else {
            c.drawCircle(cx, cy, r, facePaint)
        }
        // Thin rim + subtle inner chapter hairline
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (isDark) Color.argb(80, 255, 255, 255) else Color.argb(65, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = size / 200f
        }
        if (dial.squircle) c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, rim)
        else c.drawCircle(cx, cy, r, rim)

        if (!dial.squircle) {
            c.drawCircle(cx, cy, r * 0.87f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(38, Color.red(dial.hands), Color.green(dial.hands), Color.blue(dial.hands))
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 420f, 0.8f)
            })
        }

        // Faint guilloche rings on the 24h dial
        if (dial.hours24) {
            c.save()
            if (dial.squircle) {
                c.clipPath(Path().apply { addRoundRect(faceRect, r * 0.30f, r * 0.30f, Path.Direction.CW) })
            } else {
                c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
            }
            val g = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = if (isDark) Color.argb(24, 255, 255, 255) else Color.argb(24, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 400f, 0.8f)
            }
            var rr = r * 0.15f
            while (rr < r * 0.9f) {
                c.drawCircle(cx, cy, rr, g)
                rr += r * 0.07f
            }
            c.restore()
        }

        // Minute track with thicker 5-min markers & accented 12 o'clock baton
        if (opts.minuteTrack) {
            val baseCol = if (dial.numerals == Numerals.FRENCH) dial.accent else dial.hands
            val tick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(145, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
                strokeWidth = kotlin.math.max(size / 260f, 0.9f)
                strokeCap = Paint.Cap.ROUND
            }
            val majorTick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = baseCol
                strokeWidth = kotlin.math.max(size / 170f, 1.4f)
                strokeCap = Paint.Cap.ROUND
            }
            for (m in 0 until 60) {
                val long = m % 5 == 0
                val (x1, y1) = point(cx, cy, r * (if (long) 0.875f else 0.92f), m * 6.0)
                val (x2, y2) = point(cx, cy, r * 0.96f, m * 6.0)
                c.drawLine(x1, y1, x2, y2, if (long) majorTick else tick)
            }
        }

        // Numerals / words / metallic indices
        val numR = r * 0.72f
        val serifFace = dial.numerals == Numerals.ROMAN || dial.numerals == Numerals.FRENCH
        val numPaint = paint(dial.hands, r * 0.132f, bold = true).apply {
            if (serifFace) typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            if (dial.glow) setShadowLayer(size / 42f, 0f, 0f, dial.hands)
        }
        val smallPaint = paint(dial.hands, r * 0.084f, bold = true).apply {
            if (serifFace) typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            if (dial.glow) setShadowLayer(size / 42f, 0f, 0f, dial.hands)
        }
        when (dial.numerals) {
            Numerals.ARABIC -> {
                val count = if (dial.hours24) 24 else 12
                val p = paint(dial.hands, r * (if (dial.hours24) 0.098f else 0.132f), bold = true).apply {
                    if (dial.glow) setShadowLayer(size / 42f, 0f, 0f, dial.hands)
                }
                for (i in 0 until count) {
                    val v = if (dial.hours24) (if (i == 0) 24 else i) else if (i == 0) 12 else i
                    val (x, y) = point(cx, cy, numR, i * (360.0 / count))
                    drawRaisedText(c, v.toString(), x, y + p.textSize * 0.35f, p, size, dial.glow)
                }
            }
            Numerals.ROMAN -> for (i in 0 until 12) {
                val (x, y) = point(cx, cy, numR, i * 30.0)
                drawRaisedText(c, ROMAN[i], x, y + numPaint.textSize * 0.35f, numPaint, size, dial.glow)
            }
            Numerals.KANJI -> for (i in 0 until 12) {
                val (x, y) = point(cx, cy, numR, i * 30.0)
                drawRaisedText(c, KANJI[i], x, y + numPaint.textSize * 0.35f, numPaint, size, dial.glow)
            }
            Numerals.FRENCH -> {
                for (i in 0 until 12) {
                    val (x, y) = point(cx, cy, r * 0.80f, i * 30.0)
                    drawRaisedText(c, FRENCH[i], x, y + smallPaint.textSize * 0.35f, smallPaint, size, dial.glow)
                }
                val mp = paint(dial.accent, r * 0.075f, bold = true)
                for (m in 1..12) {
                    if (dial.dateAt != 0 && opts.dateWindow && m == dial.dateAt) continue
                    val v = if (m == 12) "60" else "%02d".format(m * 5)
                    val (x, y) = point(cx, cy, r * 0.56f, m * 30.0)
                    drawRaisedText(c, v, x, y + mp.textSize * 0.35f, mp, size, dial.glow)
                }
            }
            Numerals.DOTS -> {
                // Applied 3D metallic baton & dot indices
                for (i in 0 until 12) {
                    val (x, y) = point(cx, cy, numR, i * 30.0)
                    val isQuarter = i % 3 == 0
                    val dotR = if (isQuarter) size / 85f else size / 115f
                    c.drawCircle(x + size / 420f, y + size / 380f, dotR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                        color = Color.argb(80, 0, 0, 0)
                    })
                    c.drawCircle(x, y, dotR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                        shader = RadialGradient(
                            x - dotR * 0.35f, y - dotR * 0.35f, dotR * 1.4f,
                            intArrayOf(lightenColor(dial.hands, 0.38f), dial.hands, shadeColor(dial.hands, 0.7f)),
                            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                        )
                    })
                }
            }
            Numerals.NONE -> {}
        }

        if (opts.brand) {
            val brand = paint(dial.accent, r * 0.088f, bold = true).apply { letterSpacing = 0.16f }
            c.drawText("DIAL", cx, cy - r * 0.32f, brand)
        }

        // Beveled date aperture
        if (dial.dateAt != 0 && opts.dateWindow) {
            val day = time.get(Calendar.DAY_OF_MONTH).toString()
            val w = r * 0.30f
            val h = r * 0.21f
            val rect = if (dial.dateAt == 6) {
                RectF(cx - w / 2, cy + r * 0.46f - h / 2, cx + w / 2, cy + r * 0.46f + h / 2)
            } else {
                RectF(cx + r * 0.46f - w / 2, cy - h / 2, cx + r * 0.46f + w / 2, cy + h / 2)
            }
            c.drawRoundRect(rect, h * 0.2f, h * 0.2f, paint(Color.WHITE))
            val border = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(145, 0, 0, 0)
                style = Paint.Style.STROKE
                strokeWidth = kotlin.math.max(size / 360f, 1f)
            }
            c.drawRoundRect(rect, h * 0.2f, h * 0.2f, border)
            val topShade = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(80, 0, 0, 0)
                strokeWidth = kotlin.math.max(size / 420f, 0.9f)
                strokeCap = Paint.Cap.ROUND
            }
            c.drawLine(rect.left + h * 0.22f, rect.top + size / 440f, rect.right - h * 0.22f, rect.top + size / 440f, topShade)
            val dp = paint(0xFF141418.toInt(), h * 0.62f, bold = true)
            c.drawText(day, rect.centerX(), rect.centerY() + dp.textSize * 0.35f, dp)
        }

        if (includeHands) drawMainHands(c, dial, size, r, time, opts)
    }

    // ---------- digital (chamfered seven-segment LCD) ----------

    private val SEG = mapOf(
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

    private fun drawSegDigit(c: Canvas, d: Char, left: Float, top: Float, w: Float, h: Float, on: Paint, off: Paint) {
        val t = w * 0.19f
        val gap = t * 0.18f
        val segs = SEG[d] ?: return
        fun hSeg(x0: Float, y0: Float, x1: Float, lit: Boolean) {
            val mid = y0 + t / 2f
            val p = Path().apply {
                moveTo(x0 + gap, mid)
                lineTo(x0 + gap + t * 0.55f, y0)
                lineTo(x1 - gap - t * 0.55f, y0)
                lineTo(x1 - gap, mid)
                lineTo(x1 - gap - t * 0.55f, y0 + t)
                lineTo(x0 + gap + t * 0.55f, y0 + t)
                close()
            }
            c.drawPath(p, if (lit) on else off)
        }
        fun vSeg(x0: Float, y0: Float, y1: Float, lit: Boolean) {
            val mid = x0 + t / 2f
            val p = Path().apply {
                moveTo(mid, y0 + gap)
                lineTo(x0 + t, y0 + gap + t * 0.55f)
                lineTo(x0 + t, y1 - gap - t * 0.55f)
                lineTo(mid, y1 - gap)
                lineTo(x0, y1 - gap - t * 0.55f)
                lineTo(x0, y0 + gap + t * 0.55f)
                close()
            }
            c.drawPath(p, if (lit) on else off)
        }
        val midY = top + h / 2f
        hSeg(left, top, left + w, segs[0]) // a
        vSeg(left + w - t, top + t * 0.35f, midY, segs[1]) // b
        vSeg(left + w - t, midY, top + h - t * 0.35f, segs[2]) // c
        hSeg(left, top + h - t, left + w, segs[3]) // d
        vSeg(left, midY, top + h - t * 0.35f, segs[4]) // e
        vSeg(left, top + t * 0.35f, midY, segs[5]) // f
        hSeg(left, midY - t / 2f, left + w, segs[6]) // g
    }

    private fun drawDigital(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val r = faceR
        val inner = RectF(cx - r * 0.78f, cy - r * 0.72f, cx + r * 0.78f, cy + r * 0.72f)
        c.drawRoundRect(inner, r * 0.16f, r * 0.16f, paint(0xFF422817.toInt()))
        if (opts.brand) {
            val brand = paint(0xFFDDC99E.toInt(), r * 0.105f, bold = true).apply { letterSpacing = 0.16f }
            c.drawText("DIAL", cx, inner.top + r * 0.22f, brand)
        }
        val lcd = RectF(inner.left + r * 0.10f, inner.top + r * 0.34f, inner.right - r * 0.10f, inner.bottom - r * 0.14f)
        c.drawRoundRect(lcd, r * 0.08f, r * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = LinearGradient(lcd.left, lcd.top, lcd.left, lcd.bottom,
                intArrayOf(0xFFC2B180.toInt(), 0xFFD4C598.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(lcd, r * 0.08f, r * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(120, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 320f, 1f)
        })
        val hh = hourString(time, opts.hour24)
        val mm = "%02d".format(time.get(Calendar.MINUTE))
        val on = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = 0xFF161816.toInt() }
        val off = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(26, 0, 0, 0) }
        val dw = lcd.width() * 0.17f
        val dh = lcd.height() * 0.70f
        val gap = lcd.width() * 0.048f
        val total = dw * 4 + gap * 3
        var x = lcd.centerX() - total / 2
        val y = lcd.centerY() - dh / 2
        for (ch in (hh + mm)) {
            drawSegDigit(c, ch, x, y, dw, dh, on, off)
            x += dw + gap
        }
        val colonX = lcd.centerX()
        val dotR = dw * 0.09f
        c.drawCircle(colonX, lcd.centerY() - dh * 0.21f, dotR, on)
        c.drawCircle(colonX, lcd.centerY() + dh * 0.21f, dotR, on)
    }

    // ---------- word clocks ----------

    private data class WordPos(val row: Int, val col: Int, val len: Int)

    private val EN_GRID = listOf(
        "ITLISASTIME",
        "ACQUARTERDC",
        "TWENTYFIVE.",
        "HALFSTENFTO",
        "PASTERUNINE",
        "ONESIXTHREE",
        "FOURFIVETWO",
        "EIGHTELEVEN",
        "SEVENTWELVE",
        "TENSEOCLOCK"
    )
    private val EN_WORDS = mapOf(
        "IT" to WordPos(0, 0, 2), "IS" to WordPos(0, 3, 2),
        "A" to WordPos(1, 0, 1), "QUARTER" to WordPos(1, 2, 7),
        "TWENTY" to WordPos(2, 0, 6), "FIVE_M" to WordPos(2, 6, 4),
        "HALF" to WordPos(3, 0, 4), "TEN_M" to WordPos(3, 5, 3), "TO" to WordPos(3, 9, 2),
        "PAST" to WordPos(4, 0, 4), "NINE" to WordPos(4, 7, 4),
        "ONE" to WordPos(5, 0, 3), "SIX" to WordPos(5, 3, 3), "THREE" to WordPos(5, 6, 5),
        "FOUR" to WordPos(6, 0, 4), "FIVE_H" to WordPos(6, 4, 4), "TWO" to WordPos(6, 8, 3),
        "EIGHT" to WordPos(7, 0, 5), "ELEVEN" to WordPos(7, 5, 6),
        "SEVEN" to WordPos(8, 0, 5), "TWELVE" to WordPos(8, 5, 6),
        "TEN_H" to WordPos(9, 0, 3), "OCLOCK" to WordPos(9, 5, 6)
    )
    private val EN_HOURS = arrayOf(
        "TWELVE", "ONE", "TWO", "THREE", "FOUR", "FIVE_H", "SIX",
        "SEVEN", "EIGHT", "NINE", "TEN_H", "ELEVEN"
    )

    private fun wordsEn(time: Calendar): Set<Pair<Int, Int>> {
        val lit = mutableSetOf<Pair<Int, Int>>()
        fun add(name: String) {
            val w = EN_WORDS[name] ?: return
            for (i in 0 until w.len) lit.add(Pair(w.row, w.col + i))
        }
        val h12 = time.get(Calendar.HOUR) % 12
        val m = time.get(Calendar.MINUTE)
        val step = m / 5
        add("IT"); add("IS")
        var hour = h12
        when (step) {
            0 -> { add(EN_HOURS[hour]); add("OCLOCK") }
            1 -> { add("FIVE_M"); add("PAST"); add(EN_HOURS[hour]) }
            2 -> { add("TEN_M"); add("PAST"); add(EN_HOURS[hour]) }
            3 -> { add("A"); add("QUARTER"); add("PAST"); add(EN_HOURS[hour]) }
            4 -> { add("TWENTY"); add("PAST"); add(EN_HOURS[hour]) }
            5 -> { add("TWENTY"); add("FIVE_M"); add("PAST"); add(EN_HOURS[hour]) }
            6 -> { add("HALF"); add("PAST"); add(EN_HOURS[hour]) }
            else -> {
                hour = (hour + 1) % 12
                when (step) {
                    7 -> { add("TWENTY"); add("FIVE_M"); add("TO"); add(EN_HOURS[hour]) }
                    8 -> { add("TWENTY"); add("TO"); add(EN_HOURS[hour]) }
                    9 -> { add("A"); add("QUARTER"); add("TO"); add(EN_HOURS[hour]) }
                    10 -> { add("TEN_M"); add("TO"); add(EN_HOURS[hour]) }
                    11 -> { add("FIVE_M"); add("TO"); add(EN_HOURS[hour]) }
                }
            }
        }
        return lit
    }

    private val ES_GRID = listOf(
        "ESLASON.....",
        "UNA.........",
        "DOS.TRES....",
        "CUATRO......",
        "CINCOSEIS...",
        "SIETEOCHO...",
        "NUEVEDIEZ...",
        "ONCEDOCE....",
        "YVEINTICINCO",
        "MENOSCUARTO.",
        "QUINCEMEDIA."
    )
    private val ES_WORDS = mapOf(
        "ES" to WordPos(0, 0, 2), "LA" to WordPos(0, 2, 2),
        "SON" to WordPos(0, 4, 3), "LAS" to WordPos(0, 2, 3),
        "UNA" to WordPos(1, 0, 3),
        "DOS" to WordPos(2, 0, 3), "TRES" to WordPos(2, 4, 4),
        "CUATRO" to WordPos(3, 0, 6),
        "CINCO" to WordPos(4, 0, 5), "SEIS" to WordPos(4, 5, 4),
        "SIETE" to WordPos(5, 0, 5), "OCHO" to WordPos(5, 5, 4),
        "NUEVE" to WordPos(6, 0, 5), "DIEZ" to WordPos(6, 5, 4),
        "ONCE" to WordPos(7, 0, 4), "DOCE" to WordPos(7, 4, 4),
        "Y" to WordPos(8, 0, 1), "VEINTE" to WordPos(8, 1, 6), "VEINTICINCO" to WordPos(8, 1, 11),
        "MENOS" to WordPos(9, 0, 5), "CUARTO" to WordPos(9, 5, 6),
        "QUINCE" to WordPos(10, 0, 6), "MEDIA" to WordPos(10, 6, 5)
    )
    private val ES_HOURS = arrayOf(
        "DOCE", "UNA", "DOS", "TRES", "CUATRO", "CINCO", "SEIS",
        "SIETE", "OCHO", "NUEVE", "DIEZ", "ONCE"
    )

    private fun wordsEs(time: Calendar): Set<Pair<Int, Int>> {
        val lit = mutableSetOf<Pair<Int, Int>>()
        fun add(name: String) {
            val w = ES_WORDS[name] ?: return
            for (i in 0 until w.len) lit.add(Pair(w.row, w.col + i))
        }
        val h12 = time.get(Calendar.HOUR) % 12
        val m = time.get(Calendar.MINUTE)
        val step = m / 5
        var hour = h12
        if (step == 0) {
            if (hour == 1) { add("ES"); add("LA") } else { add("SON"); add("LAS") }
            add(ES_HOURS[hour])
            return lit
        }
        if (hour == 1) { add("ES"); add("LA") } else { add("SON"); add("LAS") }
        when (step) {
            1 -> { add(ES_HOURS[hour]); add("Y"); add("CINCO") }
            2 -> { add(ES_HOURS[hour]); add("Y"); add("DIEZ") }
            3 -> { add(ES_HOURS[hour]); add("Y"); add("CUARTO") }
            4 -> { add(ES_HOURS[hour]); add("Y"); add("VEINTE") }
            5 -> { add(ES_HOURS[hour]); add("Y"); add("VEINTICINCO") }
            6 -> { add(ES_HOURS[hour]); add("Y"); add("MEDIA") }
            else -> {
                hour = (hour + 1) % 12
                // rebuild the hour phrase for the next hour
                lit.clear()
                if (hour == 1) { add("ES"); add("LA") } else { add("SON"); add("LAS") }
                when (step) {
                    7 -> { add(ES_HOURS[hour]); add("MENOS"); add("VEINTICINCO") }
                    8 -> { add(ES_HOURS[hour]); add("MENOS"); add("VEINTE") }
                    9 -> { add(ES_HOURS[hour]); add("MENOS"); add("CUARTO") }
                    10 -> { add(ES_HOURS[hour]); add("MENOS"); add("DIEZ") }
                    11 -> { add(ES_HOURS[hour]); add("MENOS"); add("CINCO") }
                }
            }
        }
        return lit
    }

    private fun drawWord(
        c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar,
        grid: List<String>, words: (Calendar) -> Set<Pair<Int, Int>>,
        opts: DialSettings = DialSettings()
    ) {
        val cx = size / 2f
        val cy = size / 2f
        val r = faceR
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val isDark = luminance(dial.face) < 0.4f
        val subRgb = if (isDark) 255 else 20
        c.drawRoundRect(rect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val lit = words(time)
        val rows = grid.size
        val cols = grid[0].length
        val gridTop = cy - r * 0.94f
        val gridHeight = r * 1.46f
        val cell = min(gridHeight / rows, (r * 1.84f) / cols)
        val litPaint = paint(dial.hands, cell * 0.62f, bold = true).apply {
            setShadowLayer(cell * 0.42f, 0f, 0f, dial.accent)
        }
        val dimPaint = paint(Color.argb(62, subRgb, subRgb, subRgb), cell * 0.62f, bold = true)
        val left = cx - (cols * cell) / 2
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val ch = grid[row][col]
                if (ch == '.') continue
                val x = left + col * cell + cell / 2
                val y = gridTop + row * cell + cell / 2
                c.drawText(
                    ch.toString(), x, y + litPaint.textSize * 0.35f,
                    if (lit.contains(Pair(row, col))) litPaint else dimPaint
                )
            }
        }
        val divY = cy + r * 0.60f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(72, subRgb, subRgb, subRgb)
            strokeWidth = kotlin.math.max(size / 500f, 0.8f)
        }
        c.drawLine(cx - r * 0.78f, divY, cx + r * 0.78f, divY, divPaint)
        val hour = time.get(Calendar.HOUR_OF_DAY)
        val period = when (hour) {
            in 5..11 -> "MORNING"
            in 12..16 -> "AFTERNOON"
            in 17..20 -> "EVENING"
            else -> "NIGHT"
        }
        val periodPaint = paint(dial.hands, r * 0.13f, bold = true).apply {
            setShadowLayer(r * 0.05f, 0f, 0f, dial.accent)
            letterSpacing = 0.28f
        }
        c.drawText(period, cx, cy + r * 0.76f, periodPaint)
        val dateText = java.text.SimpleDateFormat("EEE dd MMM", java.util.Locale.ENGLISH)
            .format(time.time).uppercase(java.util.Locale.ENGLISH)
        val datePaint = paint(Color.argb(165, subRgb, subRgb, subRgb), r * 0.085f, bold = true).apply {
            letterSpacing = 0.18f
        }
        c.drawText(dateText, cx, cy + r * 0.92f, datePaint)
    }

    // ---------- wide digital + big digital + day ----------

    private fun drawWide(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val r = faceR
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val isDark = luminance(dial.face) < 0.4f
        val subRgb = if (isDark) 255 else 20
        c.drawRoundRect(rect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val tick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(155, subRgb, subRgb, subRgb)
            strokeWidth = kotlin.math.max(size / 300f, 0.9f)
            strokeCap = Paint.Cap.ROUND
        }
        for (m in 0 until 60) {
            val x = cx - r * 0.65f + (m / 59f) * r * 1.30f
            val long = m % 5 == 0
            c.drawLine(x, rect.top + r * 0.06f, x, rect.top + r * (if (long) 0.16f else 0.11f), tick)
        }
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.hands
            textSize = r * 0.52f
            typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            textAlign = Paint.Align.CENTER
        }
        val hh = hourString(time, opts.hour24)
        val mm = "%02d".format(time.get(Calendar.MINUTE))
        c.drawText(hh, cx - r * 0.45f, cy - r * 0.02f + numPaint.textSize * 0.35f, numPaint)
        c.drawText(mm, cx + r * 0.45f, cy - r * 0.02f + numPaint.textSize * 0.35f, numPaint)
        // Centre mini analog subdial
        val mcx = cx
        val mcy = cy + r * 0.45f
        val mr = r * 0.24f
        c.drawCircle(mcx, mcy, mr, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(72, subRgb, subRgb, subRgb)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 380f, 0.9f)
        })
        val hour = time.get(Calendar.HOUR_OF_DAY)
        val min = time.get(Calendar.MINUTE)
        drawHand(c, mcx, mcy, ((hour % 12) + min / 60.0) / 12.0 * 360.0, mr * 0.56f, size / 110f, dial.hands)
        drawHand(c, mcx, mcy, min / 60.0 * 360.0, mr * 0.80f, size / 135f, dial.hands)
        c.drawCircle(mcx, mcy, size / 130f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = dial.accent })
    }

    private fun drawBigDigital(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val r = faceR
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val isDark = luminance(dial.face) < 0.4f
        val subRgb = if (isDark) 255 else 20
        c.drawRoundRect(rect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.hands
            textSize = r * 0.62f
            typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            textAlign = Paint.Align.CENTER
        }
        val text = "${hourString(time, opts.hour24)}:%02d".format(time.get(Calendar.MINUTE))
        c.drawText(text, cx, cy - r * 0.02f + numPaint.textSize * 0.18f, numPaint)
        val dateText = (java.text.SimpleDateFormat("EEEE, dd MMM", java.util.Locale.ENGLISH)
            .format(time.time).uppercase(java.util.Locale.ENGLISH) +
            if (!opts.hour24) " · " + if (time.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM" else "")
        val datePaint = paint(Color.argb(175, subRgb, subRgb, subRgb), r * 0.10f, bold = true).apply {
            letterSpacing = 0.20f
        }
        c.drawText(dateText, cx, cy + r * 0.52f, datePaint)
    }

    private fun drawDay(c: Canvas, dial: Dial, size: Int, faceR: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val r = faceR
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawRoundRect(rect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val dayName = java.text.SimpleDateFormat("EEEE", java.util.Locale.ENGLISH)
            .format(time.time).uppercase(java.util.Locale.ENGLISH)
        val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.hands
            textSize = r * 0.42f
            typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.NORMAL))
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.22f
        }
        var ts = r * 0.42f
        while (dayPaint.measureText(dayName) > r * 1.72f && ts > r * 0.16f) {
            ts *= 0.92f
            dayPaint.textSize = ts
        }
        c.drawText(dayName, cx, cy - r * 0.02f + dayPaint.textSize * 0.18f, dayPaint)
        val dateText = java.text.SimpleDateFormat("dd MMMM yyyy", java.util.Locale.ENGLISH)
            .format(time.time).uppercase(java.util.Locale.ENGLISH)
        val datePaint = paint(dial.accent, r * 0.10f, bold = true).apply {
            letterSpacing = 0.20f
        }
        c.drawText(dateText, cx, cy + r * 0.52f, datePaint)
    }

    // ---------- the five photo dials (each keeps its own shape from its photo) ----------

    /** Real moon phase from the date: 0 = new moon, 0.5 = full moon. */
    private fun moonPhase(time: Calendar): Double {
        val synodic = 29.530588853
        val newMoon = 947182440000L // 2000-01-06 18:14 UTC
        val days = (time.timeInMillis - newMoon) / 86400000.0
        val p = (days % synodic) / synodic
        return if (p < 0) p + 1 else p
    }

    /** Curved brand text: top line arched over, bottom line smiling under. */
    private fun drawCurvedBrand(c: Canvas, cx: Float, cy: Float, r: Float, top: String, bottom: String, p: Paint) {
        val arcR = r * 0.40f
        val sweep = 130f
        val arcLen = arcR * (sweep * Math.PI / 180f).toFloat()
        val topArc = Path().apply {
            addArc(RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR), 205f, sweep)
        }
        c.drawTextOnPath(top, topArc, (arcLen - p.measureText(top)) / 2, 0f, p)
        val botArc = Path().apply {
            addArc(RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR), 155f, -sweep)
        }
        c.drawTextOnPath(bottom, botArc, (arcLen - p.measureText(bottom)) / 2, 0f, p)
    }

    private fun drawMoonShadow(c: Canvas, cx: Float, cy: Float, R: Float, phase: Double) {
        val night = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = 0xFF12224A.toInt() }
        val waxing = phase < 0.5
        val k = cos(2 * Math.PI * phase).toFloat()      // 1 = new, -1 = full
        val disc = RectF(cx - R, cy - R, cx + R, cy + R)
        // unlit half: left side when waxing, right side when waning
        val dark = Path().apply {
            addArc(disc, if (waxing) 90f else -90f, 180f)
            close()
        }
        val rx = (R * kotlin.math.abs(k)).coerceAtLeast(0.5f)
        val ell = Path().apply {
            addOval(RectF(cx - rx, cy - R, cx + rx, cy + R), Path.Direction.CW)
        }
        // crescent: terminator bulges into the lit side; gibbous: it cuts into the dark side
        dark.op(ell, if (k > 0) Path.Op.UNION else Path.Op.DIFFERENCE)
        c.drawPath(dark, night)
    }

    private fun drawMoon(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings(), includeHands: Boolean = true) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        val ink = dial.hands
        val isDark = luminance(dial.face) < 0.45f
        val facePaint = dialSurfacePaint(cx, cy, r, dial.face, 1f)
        if (dial.squircle) c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, facePaint)
        else c.drawCircle(cx, cy, r, facePaint)

        // Faint guilloche rings + night sky hemisphere, clipped to the face
        c.save()
        if (dial.squircle) c.clipPath(Path().apply { addRoundRect(faceRect, r * 0.30f, r * 0.30f, Path.Direction.CW) })
        else c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
        val g = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = if (isDark) Color.argb(28, 255, 255, 255) else Color.argb(22, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 500f, 0.7f)
        }
        var rr = r * 0.18f
        while (rr < r * 0.92f) {
            c.drawCircle(cx, cy, rr, g)
            rr += r * 0.055f
        }
        val nightCx = cx - r * 0.30f
        val nightCy = cy + r * 0.08f
        c.drawCircle(nightCx, nightCy, r * 0.52f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(nightCx, nightCy, r * 0.52f,
                intArrayOf(0xFF1A2E62.toInt(), 0xFF0E1A3B.toInt()), floatArrayOf(0.4f, 1f), Shader.TileMode.CLAMP)
        })
        c.restore()

        // 3D lunar disc with subtle lunar glow, shaded craters, and spherical terminator
        val moonR = r * 0.30f
        val moonCx = cx - r * 0.30f
        val moonCy = cy + r * 0.08f
        c.drawCircle(moonCx, moonCy, moonR * 1.18f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(moonCx, moonCy, moonR * 1.18f,
                intArrayOf(Color.argb(75, 220, 236, 230), Color.TRANSPARENT), floatArrayOf(0.75f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(moonCx, moonCy, moonR, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(moonCx - moonR * 0.30f, moonCy - moonR * 0.30f, moonR * 1.4f,
                intArrayOf(0xFFF0F5F3.toInt(), 0xFFD4E0DC.toInt(), 0xFFB0C0BB.toInt()),
                floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        })
        val crater = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.argb(65, 85, 110, 102) }
        c.drawCircle(moonCx - moonR * 0.30f, moonCy - moonR * 0.25f, moonR * 0.16f, crater)
        c.drawCircle(moonCx + moonR * 0.35f, moonCy + moonR * 0.10f, moonR * 0.12f, crater)
        c.drawCircle(moonCx + moonR * 0.05f, moonCy + moonR * 0.40f, moonR * 0.10f, crater)
        val phase = moonPhase(time)
        c.save()
        c.clipPath(Path().apply { addCircle(moonCx, moonCy, moonR, Path.Direction.CW) })
        drawMoonShadow(c, moonCx, moonCy, moonR, phase)
        c.restore()

        if (opts.minuteTrack) {
            val tick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(170, Color.red(ink), Color.green(ink), Color.blue(ink))
                strokeWidth = kotlin.math.max(size / 260f, 0.9f)
                strokeCap = Paint.Cap.ROUND
            }
            for (m in 0 until 60) {
                val long = m % 5 == 0
                val (x1, y1) = point(cx, cy, r * (if (long) 0.86f else 0.91f), m * 6.0)
                val (x2, y2) = point(cx, cy, r * 0.95f, m * 6.0)
                c.drawLine(x1, y1, x2, y2, tick)
            }
        }
        val numPaint = paint(ink, r * 0.11f, bold = true)
        for (i in 0 until 6) {
            val v = if (i == 0) 12 else i * 2
            val (x, y) = point(cx, cy, r * 0.74f, i * 60.0)
            drawRaisedText(c, v.toString(), x, y + numPaint.textSize * 0.35f, numPaint, size, false)
        }
        if (opts.brand) {
            val label = paint(Color.argb(200, Color.red(ink), Color.green(ink), Color.blue(ink)), r * 0.07f, bold = true).apply { letterSpacing = 0.18f }
            c.drawText("DAY & NIGHT", cx, cy - r * 0.52f, label)
        }
        if (includeHands) drawMainHands(c, dial, size, r, time, opts)
    }

    private fun drawFrenchOval(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings(), includeHands: Boolean = true) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val track = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.accent
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 300f, 0.9f)
        }
        c.drawRoundRect(RectF(cx - r * 0.86f, cy - r * 0.86f, cx + r * 0.86f, cy + r * 0.86f), r * 0.26f, r * 0.26f, track)
        c.save()
        c.clipPath(Path().apply { addRoundRect(faceRect, r * 0.30f, r * 0.30f, Path.Direction.CW) })
        val wordPaint = paint(dial.accent, r * 0.085f, bold = true).apply {
            typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD))
            letterSpacing = 0.08f
        }
        val words = arrayOf("DOUZE", "UNE", "DEUX", "TROIS", "QUATRE", "CINQ", "SIX", "SEPT", "HUIT", "NEUF", "DIX", "ONZE")
        for (i in 0 until 12) {
            val (x, y) = point(cx, cy, r * 0.88f, i * 30.0)
            val deg = i * 30f
            val rot = if (deg > 90f && deg < 270f) deg - 180f else deg
            c.save()
            c.translate(x, y)
            c.rotate(rot)
            c.drawText(words[i], 0f, wordPaint.textSize * 0.35f, wordPaint)
            c.restore()
        }
        c.restore()
        val mp = paint(dial.accent, r * 0.07f, bold = true)
        for (m in 1..12) {
            val v = if (m == 12) "60" else "%02d".format(m * 5)
            val (x, y) = point(cx, cy, r * 0.62f, m * 30.0)
            c.drawText(v, x, y + mp.textSize * 0.35f, mp)
        }
        if (opts.brand) {
            val brand = paint(dial.accent, r * 0.075f, bold = true).apply { letterSpacing = 0.10f }
            drawCurvedBrand(c, cx, cy, r, "SEMPER &", "ADHUC", brand)
            val sub = paint(dial.accent, r * 0.055f, bold = true).apply { letterSpacing = 0.16f }
            c.drawText("ATELIER FRANÇAIS", cx, cy + r * 0.78f, sub)
        }
        if (includeHands) drawMainHands(c, dial, size, r, time, opts)
    }

    private fun drawBigHour(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        val facePaint = dialSurfacePaint(cx, cy, r, dial.face, 1f)
        if (dial.squircle) c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, facePaint)
        else c.drawCircle(cx, cy, r, facePaint)
        val isDark = luminance(dial.face) < 0.4f
        val subRgb = if (isDark) 255 else 20
        val hh = hourString(time, opts.hour24)
        val mm = "%02d".format(time.get(Calendar.MINUTE))
        val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.hands
            textSize = r * 0.74f
            typeface = chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
            textAlign = Paint.Align.CENTER
        }
        val minPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = dial.accent
            textSize = r * 0.40f
            typeface = chosenTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL))
            textAlign = Paint.Align.CENTER
        }
        c.drawText(hh, cx - r * 0.30f, cy + hourPaint.textSize * 0.25f, hourPaint)
        c.drawText(mm, cx + r * 0.45f, cy + r * 0.16f, minPaint)

        // Cloud + optional cached temp, divider, day + date
        val subAlpha = Color.argb(175, subRgb, subRgb, subRgb)
        val cloud = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = subAlpha
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 260f, 1f)
            strokeCap = Paint.Cap.ROUND
        }
        val ccx = cx - r * 0.40f
        val ccy = cy + r * 0.65f
        val cr = r * 0.085f
        c.drawCircle(ccx - cr * 0.5f, ccy, cr * 0.55f, cloud)
        c.drawCircle(ccx + cr * 0.4f, ccy - cr * 0.2f, cr * 0.7f, cloud)
        c.drawLine(ccx - cr, ccy + cr * 0.5f, ccx + cr, ccy + cr * 0.5f, cloud)
        if (opts.showWeather) {
            opts.weatherLine?.let { line ->
                val temp = line.substringBefore(" ")
                val wp = paint(subAlpha, r * 0.085f, bold = true)
                c.drawText(temp, ccx + r * 0.17f, ccy + wp.textSize * 0.35f, wp)
            }
        }
        val div = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(110, subRgb, subRgb, subRgb)
            strokeWidth = kotlin.math.max(size / 300f, 0.9f)
        }
        c.drawLine(cx - r * 0.06f, cy + r * 0.55f, cx - r * 0.06f, cy + r * 0.77f, div)
        val dayText = java.text.SimpleDateFormat("EEE d", java.util.Locale.ENGLISH).format(time.time).uppercase(java.util.Locale.ENGLISH)
        val dayPaint = paint(subAlpha, r * 0.11f, bold = true).apply { letterSpacing = 0.10f }
        c.drawText(dayText, cx + r * 0.24f, cy + r * 0.70f, dayPaint)
    }

    private fun drawSemper(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings(), includeHands: Boolean = true) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val numPaint = paint(dial.hands, r * 0.13f, bold = false).apply {
            typeface = chosenTypeface(Typeface.create(Typeface.SERIF, Typeface.NORMAL))
        }
        for (i in 0 until 12) {
            val v = if (i == 0) 12 else i
            val (x, y) = point(cx, cy, r * 0.78f, i * 30.0)
            drawRaisedText(c, v.toString(), x, y + numPaint.textSize * 0.35f, numPaint, size, false)
        }
        if (opts.minuteTrack) {
            val tick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.argb(180, Color.red(dial.hands), Color.green(dial.hands), Color.blue(dial.hands))
                strokeWidth = kotlin.math.max(size / 300f, 0.9f)
                strokeCap = Paint.Cap.ROUND
            }
            for (m in 0 until 60) {
                val long = m % 5 == 0
                val (x1, y1) = point(cx, cy, r * (if (long) 0.62f else 0.66f), m * 6.0)
                val (x2, y2) = point(cx, cy, r * 0.70f, m * 6.0)
                c.drawLine(x1, y1, x2, y2, tick)
            }
        }
        val mp = paint(dial.hands, r * 0.065f, bold = true)
        for (m in 0 until 12) {
            val v = "%02d".format(m * 5)
            val (x, y) = point(cx, cy, r * 0.54f, m * 30.0)
            c.drawText(v, x, y + mp.textSize * 0.35f, mp)
        }
        if (opts.brand) {
            val brand = paint(dial.hands, r * 0.075f, bold = true).apply { letterSpacing = 0.10f }
            drawCurvedBrand(c, cx, cy, r, "SEMPER &", "ADHUC", brand)
            val sub = paint(dial.hands, r * 0.05f, bold = true).apply { letterSpacing = 0.16f }
            c.drawText("ATELIER FRANÇAIS", cx, cy + r * 0.92f, sub)
        }
        if (includeHands) drawMainHands(c, dial, size, r, time, opts)
    }

    /** One Dual Time subdial: a complete little clock (hour + minute
     * hands) for one location. */
    private fun drawDualSubdial(c: Canvas, cx: Float, cy: Float, sr: Float, size: Int, gold: Int, handColor: Int, cal: Calendar) {
        c.drawCircle(cx, cy, sr, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            shader = RadialGradient(cx, cy, sr,
                intArrayOf(Color.argb(30, 255, 255, 255), Color.argb(12, 0, 0, 0)),
                floatArrayOf(0.4f, 1f), Shader.TileMode.CLAMP)
        })
        val ring = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(170, Color.red(gold), Color.green(gold), Color.blue(gold))
            style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(size / 340f, 1f)
        }
        c.drawCircle(cx, cy, sr, ring)
        val tick = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(190, Color.red(gold), Color.green(gold), Color.blue(gold))
            strokeWidth = kotlin.math.max(size / 290f, 0.9f)
            strokeCap = Paint.Cap.ROUND
        }
        for (m in 0 until 12) {
            val quarter = m % 3 == 0
            val (x1, y1) = point(cx, cy, sr * if (quarter) 0.76f else 0.82f, m * 30.0)
            val (x2, y2) = point(cx, cy, sr * 0.94f, m * 30.0)
            c.drawLine(x1, y1, x2, y2, tick)
        }
        val minute = cal.get(Calendar.MINUTE)
        val hour12 = cal.get(Calendar.HOUR) // 0..11, already 12-hour
        val hourAngle = ((hour12 % 12) + minute / 60.0) / 12.0 * 360.0
        val minuteAngle = (minute + cal.get(Calendar.SECOND) / 60.0) / 60.0 * 360.0
        // Minute hand long and slim in gold, hour hand shorter and
        // thicker in the dial's hand colour — readable at widget size.
        drawHand(c, cx, cy, minuteAngle, sr * 0.82f, size / 210f, gold)
        drawHand(c, cx, cy, hourAngle, sr * 0.56f, size / 130f, handColor)
        c.drawCircle(cx, cy, size / 165f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = gold })
    }

    /** Dual Time (v3.1.1): TWO locations in the same watch — two
     * complete subdial clocks side by side, each labelled with its
     * city and its time in 12-hour format with AM/PM. Locations come
     * from Studio (opts.dualZone1/2, "" = local); defaults are Local
     * and London. Always 12-hour here, whatever the global setting. */
    private fun drawDual(c: Canvas, dial: Dial, size: Int, r: Float, time: Calendar, opts: DialSettings = DialSettings()) {
        val cx = size / 2f
        val cy = size / 2f
        val faceRect = RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawRoundRect(faceRect, r * 0.30f, r * 0.30f, dialSurfacePaint(cx, cy, r, dial.face, 1f))
        val dot = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = dial.accent }
        for (m in 0 until 60) {
            val (x, y) = point(cx, cy, r * 0.90f, m * 6.0)
            c.drawCircle(x, y, if (m % 5 == 0) size / 160f else size / 240f, dot)
        }
        val brand = paint(dial.hands, r * 0.085f, bold = true).apply { letterSpacing = 0.18f }
        c.drawText("DUAL TIME", cx, cy - r * 0.66f, brand)
        val sub = paint(Color.argb(175, Color.red(dial.hands), Color.green(dial.hands), Color.blue(dial.hands)), r * 0.052f, bold = true).apply { letterSpacing = 0.22f }
        c.drawText("TWO CITIES · 12 HOUR", cx, cy - r * 0.52f, sub)

        fun zoned(zoneId: String): Calendar {
            val cal = Calendar.getInstance(
                if (zoneId.isEmpty()) TimeZone.getDefault()
                else TimeZone.getTimeZone(zoneId)
            )
            cal.timeInMillis = time.timeInMillis
            return cal
        }
        fun time12(cal: Calendar): String {
            val h = cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }
            val m = cal.get(Calendar.MINUTE)
            val ampm = if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
            return "%d:%02d %s".format(h, m, ampm)
        }

        val zones = listOf(opts.dualZone1, opts.dualZone2)
        val subR = r * 0.30f
        val subCy = cy + r * 0.02f
        zones.forEachIndexed { i, zoneId ->
            val subCx = cx + if (i == 0) -r * 0.40f else r * 0.40f
            val cal = zoned(zoneId)
            drawDualSubdial(c, subCx, subCy, subR, size, dial.accent, dial.hands, cal)
            val city = paint(dial.hands, r * 0.072f, bold = true).apply { letterSpacing = 0.10f }
            c.drawText(dualZoneLabel(zoneId).uppercase(), subCx, subCy + subR + r * 0.16f, city)
            val digital = paint(dial.accent, r * 0.098f, bold = true)
            c.drawText(time12(cal), subCx, subCy + subR + r * 0.32f, digital)
        }
        // Slim divider between the two cities.
        val divider = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(70, Color.red(dial.accent), Color.green(dial.accent), Color.blue(dial.accent))
            strokeWidth = kotlin.math.max(size / 420f, 0.8f)
            strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(cx, subCy - subR, cx, subCy + subR + r * 0.30f, divider)
    }
}
