package com.app.dialclock

import android.content.Context
import android.content.SharedPreferences

enum class DialKind { ANALOG, DIGITAL, WORD_EN, WORD_ES, WIDE, BIG_DIGITAL, DAY, MOON, FRENCH_OVAL, BIG_HOUR, SEMPER, DUAL, DIGITAL_STYLE, HYBRID, SLATS, KLOKERS, NOIR24, CHRONO, PLANET, NOTHING, BRAUN }
enum class Numerals { ARABIC, ROMAN, DOTS, FRENCH, KANJI, NONE }

/** One watch dial. Colors are ARGB ints. dateAt: 3 or 6 o'clock, 0 = no date window. */
data class Dial(
    val id: String,
    val name: String,
    val kind: DialKind,
    val face: Int,
    val hands: Int,
    val accent: Int,
    val numerals: Numerals,
    val dateAt: Int = 3,
    val squircle: Boolean = false,
    val hours24: Boolean = false,
    val glow: Boolean = false,
    val custom: Boolean = false,
    val aspect: Float = 1f,
    val style: String = ""  // DIGITAL_STYLE / HYBRID style id (dig01.., hyb01..); "" for the classic dials
)

object Dials {
    val BUILT_IN: List<Dial> = listOf(
        Dial("french", "Française", DialKind.ANALOG, 0xFFF2EAD8.toInt(), 0xFFB3261E.toInt(), 0xFFB3261E.toInt(), Numerals.FRENCH, 3),
        Dial("kanji", "Kanji", DialKind.ANALOG, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.KANJI, 6),
        Dial("h24", "24 Hour", DialKind.ANALOG, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.ARABIC, 3, hours24 = true),
        Dial("word_en", "Word · EN", DialKind.WORD_EN, 0xFF141414.toInt(), 0xFFF5F5F5.toInt(), 0xFFC9A86A.toInt(), Numerals.NONE, 0, squircle = true),
        Dial("word_es", "Word · ES", DialKind.WORD_ES, 0xFF141414.toInt(), 0xFFF5F5F5.toInt(), 0xFFC9A86A.toInt(), Numerals.NONE, 0, squircle = true),
        Dial("roman", "Roman", DialKind.ANALOG, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.ROMAN, 3),
        Dial("minimal", "Minimal", DialKind.ANALOG, 0xFFFAFAFA.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.DOTS, 3),
        Dial("neon", "Neon", DialKind.ANALOG, 0xFF0A0A12.toInt(), 0xFF00E5FF.toInt(), 0xFF00E5FF.toInt(), Numerals.ARABIC, 3, glow = true),
        Dial("moon", "Moon Phase", DialKind.MOON, 0xFF87A49C.toInt(), 0xFFFFFFFF.toInt(), 0xFFE53935.toInt(), Numerals.NONE, 0),
        Dial("frenchoval", "Française Oval", DialKind.FRENCH_OVAL, 0xFFF2EAD8.toInt(), 0xFFB3261E.toInt(), 0xFFB3261E.toInt(), Numerals.NONE, 0, squircle = true, aspect = 0.84f),
        Dial("bighour", "Big Hour", DialKind.BIG_HOUR, 0xFFFFFFFF.toInt(), 0xFF4A5560.toInt(), 0xFF4A5560.toInt(), Numerals.NONE, 0),
        Dial("semper", "Semper White", DialKind.SEMPER, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.NONE, 0, squircle = true, aspect = 0.84f),
        Dial("dual", "Dual Time", DialKind.DUAL, 0xFF101010.toInt(), 0xFFD4AF37.toInt(), 0xFFD4AF37.toInt(), Numerals.NONE, 0, squircle = true),
        Dial("wide", "Wide", DialKind.WIDE, 0xFF101010.toInt(), 0xFFFFFFFF.toInt(), 0xFFE53935.toInt(), Numerals.NONE, 0, squircle = true),
        Dial("bigdigital", "Big Digital", DialKind.BIG_DIGITAL, 0xFF101010.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Numerals.NONE, 0, squircle = true),
        Dial("day", "Day", DialKind.DAY, 0xFF101010.toInt(), 0xFFFFFFFF.toInt(), 0xFFC9A86A.toInt(), Numerals.NONE, 0, squircle = true),
        // Red slat wall clock: round, red rim, white face, rotating number rings
        // behind vertical red slats, digital time in a capsule window.
        Dial("slats", "Slats", DialKind.SLATS, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFD32F2F.toInt(), Numerals.NONE, 0, squircle = false),
        // Klokers KLOK-01 (v3.4, "Featured"): white slide-rule face, black
        // Arabic hours and 00/15/30/45 minute scale on discs that rotate
        // with the time, orange centre disc, fixed orange marker at 12.
        Dial("klokers", "Klokers", DialKind.KLOKERS, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFE8590C.toInt(), Numerals.ARABIC, 0),
        // Noir 24 (v3.9.9, "Featured"): dark hybrid from the photo — big
        // current hour over a 24-hour numeral strip, orange minute strip
        // below it, date line, weather on top, battery below. No hands:
        // the strips ARE the time.
        Dial("noir24", "Noir 24", DialKind.NOIR24, 0xFF141414.toInt(), 0xFFF5F5F5.toInt(), 0xFFE8590C.toInt(), Numerals.NONE, 0),
        // Chrono (v3.9.9, "Featured"): white chronograph from the photo —
        // Arabic hours, minute track, 30-minute counter at 12, 12-hour
        // counter at 6, date window at 3. The subdial hands follow the
        // real time; the centre seconds hand ticks every second.
        Dial("chrono", "Chrono", DialKind.CHRONO, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), Numerals.ARABIC, 3),
        // Planetarium (v3.9.9, "Featured"): deep-blue starry dial with
        // orbit rings and planets, month ring with a gold marker on the
        // current month, gold case. Planets sit where the photo has them.
        Dial("planet", "Planetarium", DialKind.PLANET, 0xFF0A1030.toInt(), 0xFFD4AF37.toInt(), 0xFFC9A86A.toInt(), Numerals.NONE, 0),
        // Nothing (v3.11, "Featured"): six round black dot-matrix faces
        // from his photo — striped time, temp + battery arcs, overlapping
        // circles, analog mini + date, time + date circle, concentric
        // rings. The widget swipes between the six faces.
        Dial("nothing", "Nothing", DialKind.NOTHING, 0xFF0A0A0A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF3D00.toInt(), Numerals.NONE, 0),
        // Braun (v3.11, "Featured"): the clean white wall clock from his
        // photo — big red hour numerals, small blue minute numerals 1-60
        // around the rim, BRAUN under 12, quarter labels (o'clock, 1/4 to,
        // 1/4 past, 1/2 past), red hour hand, blue minute hand. No second
        // hand, like the photo. Built for clean, visible text.
        Dial("braun", "Braun", DialKind.BRAUN, 0xFFFFFFFF.toInt(), 0xFF1E3A8A.toInt(), 0xFFD32F2F.toInt(), Numerals.ARABIC, 0),
    ) + DigitalDials.STYLES.map { s ->
        Dial(s.id, s.name, DialKind.DIGITAL_STYLE, s.bg, s.fg, s.accent, Numerals.NONE, 0, squircle = true, style = s.id)
    } + HybridDials.STYLES.map { s ->
        Dial(s.id, s.name, DialKind.HYBRID, s.bg, s.fg, s.accent, Numerals.NONE, 0, squircle = true, style = s.id)
    }

    fun byId(id: String, customs: List<Dial>): Dial? =
        (BUILT_IN + customs).firstOrNull { it.id == id }

    fun all(customs: List<Dial>): List<Dial> = BUILT_IN + customs
}

/** Digital time arrangement: one row ("05:16") or stacked hours over minutes.
 * v3.16 (WidgetVerse layouts): TIME_BATTERY / TIME_WEATHER show only
 * that one line under the time; STACKED_ALL stacks time over date over
 * battery; DATE_RING draws the date on a ring around the time. */
enum class DigitalLayout { ONE_ROW, STACKED, TIME_BATTERY, TIME_WEATHER, STACKED_ALL, DATE_RING }

/** v3.16: container shape for digital clocks only (his word 30 Nov 2026 —
 * analog dials keep their own shape, digital clocks may change shape).
 * SQUIRCLE is the look digital dials shipped with, so it is the default. */
enum class DigitalShape(val label: String) {
    SQUIRCLE("Squircle"),
    ROUNDED("Rounded"),
    CIRCLE("Circle"),
    DIAMOND("Diamond"),
    HEART("Heart"),
    COOKIE("Cookie"),
    FLOWER("Flower"),
    CLOVER("Clover"),
    SUNNY("Sunny"),
    PEBBLE("Pebble")
}

/** Render options the user can switch on/off in Settings. Defaults = the look v1.3 shipped with. */
data class DialSettings(
    val glass: Boolean = true,
    val shadow: Boolean = true,
    val secondHand: Boolean = true,
    val dateWindow: Boolean = true,
    val hour24: Boolean = true,
    val brand: Boolean = true,
    val minuteTrack: Boolean = true,
    val strap: Boolean = true,
    val shape: CaseShape = CaseShape.AUTO,
    val responsive: Boolean = true,
    // Custom overrides (null = keep the dial's own designed colours).
    // Persisted in the same "dial_prefs" file; the widget
    // provider reads them here, so Apply in Studio changes the real widget.
    val faceColor: Int? = null,
    val handsColor: Int? = null,
    val accentColor: Int? = null,
    val fontFamily: String? = null,
    val glassOpacity: Float = 0.6f,
    // Solid face: when on, the digital/hybrid face is drawn fully
    // opaque, so the preview colours ARE the widget colours on any
    // wallpaper. Off (default) keeps the frosted-glass look.
    val solidFace: Boolean = false,
    // Representative luminance (0..1) of the wallpaper the widget sits
    // on, as picked in the Studio (default dark = his flower photo).
    // The renderer blends the translucent face over this to decide the
    // text colour — it is what makes preview and widget agree.
    val backgroundLum: Float = 0.12f,
    // v3.8 Studio customisation for the kept digital + hybrid.
    // fontWeight null = the style's own weight (bold styles stay bold).
    val fontWeight: Float? = null, // 0..1, Thin -> Bold
    val digitalLayout: DigitalLayout = DigitalLayout.ONE_ROW,
    // v3.16: digital container shape (analog dials ignore it).
    val digitalShape: DigitalShape = DigitalShape.SQUIRCLE,
    val showColon: Boolean = true,
    val digitalScale: Float = 1f, // digital text size multiplier, 0.7..1.3
    // Hybrid: null layout = the style's own arrangement; scales multiply
    // the style's own analog/digital sizes.
    val hybridLayout: String? = null, // "SQUARE" / "WIDE" / "TALL"
    val hybridAnalogScale: Float = 1f,
    val hybridDigitalScale: Float = 1f,
    // v3.9.5: weather line + battery % under the time on digital dials
    // (Studio toggles; defaults on, matching the approved prototype).
    val showWeather: Boolean = true,
    val showBattery: Boolean = true,
    // v3.9.5: sweep second hand — the second hand glides instead of
    // ticking once a second. Off = the current tick behaviour.
    val sweepSecond: Boolean = false,
    // v3.9.5: auto day & night — light faces by day (6 AM–7 PM), dark
    // by night (7 PM–6 AM). Off = the dial's own colours, always.
    val dayNightAuto: Boolean = false,
    // v3.9.12: Aurora light on Noir 24 — Good Lock-style gradient
    // blobs inside the face, drifting slowly with the time. On by
    // default; the three colours are the user's own mix (null =
    // Lagoon, the preview default).
    val aurora: Boolean = true,
    val auroraTop: Int? = null,
    val auroraMid: Int? = null,
    val auroraBase: Int? = null,
    // v3.1.1: Dual Time — the two locations shown in the same watch.
    // "" = the phone's own time zone. Both clocks always read in
    // 12-hour format with AM/PM, whatever the global hour24 setting.
    val dualZone1: String = "",
    val dualZone2: String = "Europe/London",
    // v3.11: Nothing dial — which of the six faces to render (0..5).
    // Transient, never persisted: the widget provider reads the
    // persisted face from DialPrefs and passes it here per render.
    val nothingFace: Int = 0,
    // Transient, never persisted: the Studio's Day/Night preview
    // buttons ("DAY" / "NIGHT") — null = the live phase.
    val dayNightPreview: String? = null,
    // Transient, filled in by the caller before a render: the cached
    // weather line ("25° Clear", null = no reading yet) and the live
    // battery percentage (null = could not be read).
    val weatherLine: String? = null,
    val batteryPct: Int? = null,
    // TEST build: picture inside the dial face (already cropped square),
    // drawn behind every dial element; dim 0..0.85 darkens it for readability.
    val wallpaper: android.graphics.Bitmap? = null,
    val wallpaperDim: Float = 0.35f,
    // Internal: mask pass for wallpaper compositing — render only dial
    // elements on transparency (no case/strap/shadow/grain/glass/aurora),
    // so transparent pixels inside the face = picture shows there.
    val wallpaperMask: Boolean = false
)

// v3.9.12 Aurora presets (ARGB). Lagoon is the default mix — teal
// top, aqua middle, pink base, as in the approved preview.
val AURORA_LAGOON = Triple(0xFF14B8A6.toInt(), 0xFF22D3EE.toInt(), 0xFFEC4899.toInt())
val AURORA_ULTRAVIOLET = Triple(0xFF8B5CF6.toInt(), 0xFFA78BFA.toInt(), 0xFF3B82F6.toInt())
val AURORA_EMBER = Triple(0xFFF97316.toInt(), 0xFFF59E0B.toInt(), 0xFFEC4899.toInt())

/** v3.1.1: locations offered for the two Dual Time clocks.
 * "" = the phone's own time zone ("Local"). */
val DUAL_ZONE_OPTIONS: List<Pair<String, String>> = listOf(
    "" to "Local",
    "Asia/Kolkata" to "Mumbai",
    "Asia/Dubai" to "Dubai",
    "Asia/Singapore" to "Singapore",
    "Asia/Tokyo" to "Tokyo",
    "Europe/London" to "London",
    "Europe/Paris" to "Paris",
    "America/New_York" to "New York",
    "America/Los_Angeles" to "Los Angeles",
    "Australia/Sydney" to "Sydney"
)

/** Short city label for a Dual Time zone id ("" = Local). */
fun dualZoneLabel(zoneId: String): String =
    DUAL_ZONE_OPTIONS.firstOrNull { it.first == zoneId }?.second
        ?: zoneId.substringAfterLast('/').replace('_', ' ').ifEmpty { "Local" }

object DialPrefs {
    private const val NAME = "dial_prefs"
    private const val KEY_SELECTED = "selected_dial"
    private const val KEY_USES = "uses_"
    private const val KEY_FAVS = "favs"
    private const val KEY_CUSTOMS = "customs"
    private const val KEY_TAP = "tap_action" // "open" or "next"
    const val KEY_GLASS = "glass"
    const val KEY_SHADOW = "shadow"
    const val KEY_SECOND = "second_hand"
    const val KEY_DATEWIN = "date_window"
    const val KEY_HOUR24 = "hour24"
    const val KEY_BRAND = "brand"
    const val KEY_TICKS = "minute_track"
    const val KEY_STRAP = "strap"
    private const val KEY_SHAPE = "case_shape"
    const val KEY_RESPONSIVE = "responsive"
    // v3.9: app UI theme — "classic" | "liquid_glass" | "material3".
    // UI only; the widget dials are untouched by it.
    const val KEY_APP_THEME = "app_theme"
    const val KEY_TORCH = "torch_on"
    private const val KEY_HIDDEN_UPDATE = "hidden_update"
    // v3.15: in-app updates (Atmo-style).
    const val KEY_UPDATE_NOTIF = "update_notif_on" // Boolean, default false
    const val KEY_UPDATE_BETA = "update_beta"      // Boolean, default false
    // Custom overrides (Studio writes these keys).
    // v3.2: stored as Long (ARGB in the low 32 bits, NONE_COLOR = no override).
    // The old Int keys used -1 for "none", but -1 is also opaque white, so a
    // white face/text colour picked in the Studio was silently dropped on Apply.
    const val NONE_COLOR = -1L
    const val KEY_STUDIO_FACE = "studio_face_v2"
    const val KEY_STUDIO_HANDS = "studio_hands_v2"
    const val KEY_STUDIO_ACCENT = "studio_accent_v2"
    const val KEY_STUDIO_FONT = "studio_font"       // family string, "" = none
    const val KEY_STUDIO_OPACITY = "studio_opacity" // Float 0..1 (v3.16: was 0.3..1)
    // v3.16: digital container shape (DigitalShape name, default SQUIRCLE).
    const val KEY_DIGITAL_SHAPE = "digital_shape"
    const val KEY_SOLID_FACE = "solid_face"         // Boolean
    const val KEY_BG_LUM = "bg_lum"                 // Float 0..1, wallpaper luminance
    const val KEY_WALLPAPER = "studio_wallpaper"    // StudioWallpaper name
    // v3.8 Studio customisation (kept digital + hybrid).
    const val KEY_STUDIO_WEIGHT = "studio_weight"   // Float 0..1, -1 = style's own
    const val KEY_DIGITAL_LAYOUT = "digital_layout" // "ONE_ROW" / "STACKED"
    const val KEY_SHOW_COLON = "show_colon"         // Boolean
    const val KEY_DIGITAL_SCALE = "digital_scale"   // Float 0.7..1.3
    const val KEY_HYB_LAYOUT = "hyb_layout"         // "" = style's own, else SQUARE/WIDE/TALL
    const val KEY_HYB_ANALOG_SCALE = "hyb_analog_scale"   // Float 0.7..1.3
    const val KEY_HYB_DIGITAL_SCALE = "hyb_digital_scale" // Float 0.7..1.3
    // v3.9.3 Flip Clock: minute-of-day (0..1439) the widget last rendered,
    // so the provider can tell a 1-minute rollover (animate the flip)
    // from a first draw / big jump (render static, never a wrong time).
    const val KEY_FLIP_LAST_MIN = "flip_last_min"
    // v3.9.5: weather + battery lines, sweep, auto day & night.
    const val KEY_SHOW_WEATHER = "show_weather"   // Boolean, default true
    const val KEY_SHOW_BATTERY = "show_battery"   // Boolean, default true
    const val KEY_SWEEP = "sweep_second"          // Boolean, default false
    const val KEY_DAY_NIGHT_AUTO = "day_night_auto" // Boolean, default false
    // v3.9.12: Aurora light on Noir 24.
    const val KEY_AURORA = "aurora"         // Boolean, default true
    const val KEY_AURORA_TOP = "aurora_top" // Long colour, NONE = Lagoon
    const val KEY_AURORA_MID = "aurora_mid"
    const val KEY_AURORA_BASE = "aurora_base"
    // v3.1.1: Dual Time locations (IANA zone ids, "" = local).
    const val KEY_DUAL_ZONE_1 = "dual_zone_1"
    const val KEY_DUAL_ZONE_2 = "dual_zone_2"
    // v3.11: Nothing dial — the face the widget shows (0..5). The
    // widget only re-applies the start face when this changes, so a
    // swipe on the widget is never snapped back by a re-render.
    const val KEY_NOTHING_FACE = "nothing_face" // Int, default 0
    private const val KEY_NOTHING_APPLIED_PREFIX = "nothing_applied_"
    private const val KEY_NOTHING_SETUP_PREFIX = "nothing_setup_"

    /** All render settings in one read, for the widget and the previews. */
    fun settings(ctx: Context): DialSettings {
        val p = prefs(ctx)
        return DialSettings(
            glass = p.getBoolean(KEY_GLASS, true),
            shadow = p.getBoolean(KEY_SHADOW, true),
            secondHand = p.getBoolean(KEY_SECOND, true),
            dateWindow = p.getBoolean(KEY_DATEWIN, true),
            hour24 = p.getBoolean(KEY_HOUR24, true),
            brand = p.getBoolean(KEY_BRAND, true),
            minuteTrack = p.getBoolean(KEY_TICKS, true),
            strap = p.getBoolean(KEY_STRAP, true),
            shape = try { CaseShape.valueOf(p.getString(KEY_SHAPE, "AUTO") ?: "AUTO") }
                    catch (e: Exception) { CaseShape.AUTO },
            responsive = p.getBoolean(KEY_RESPONSIVE, true),
            faceColor = readColor(p, KEY_STUDIO_FACE),
            handsColor = readColor(p, KEY_STUDIO_HANDS),
            accentColor = readColor(p, KEY_STUDIO_ACCENT),
            fontFamily = fontFor(ctx, selectedId(ctx)),
            glassOpacity = p.getFloat(KEY_STUDIO_OPACITY, 0.6f).coerceIn(0f, 1f),
            solidFace = p.getBoolean(KEY_SOLID_FACE, false),
            backgroundLum = p.getFloat(KEY_BG_LUM, 0.12f).coerceIn(0f, 1f),
            fontWeight = p.getFloat(KEY_STUDIO_WEIGHT, -1f).takeIf { it >= 0f }?.coerceIn(0f, 1f),
            digitalLayout = try { DigitalLayout.valueOf(p.getString(KEY_DIGITAL_LAYOUT, "ONE_ROW") ?: "ONE_ROW") }
                    catch (e: Exception) { DigitalLayout.ONE_ROW },
            digitalShape = try { DigitalShape.valueOf(p.getString(KEY_DIGITAL_SHAPE, "SQUIRCLE") ?: "SQUIRCLE") }
                    catch (e: Exception) { DigitalShape.SQUIRCLE },
            showColon = p.getBoolean(KEY_SHOW_COLON, true),
            digitalScale = p.getFloat(KEY_DIGITAL_SCALE, 1f).coerceIn(0.7f, 1.3f),
            hybridLayout = p.getString(KEY_HYB_LAYOUT, "")?.takeIf { it.isNotEmpty() },
            hybridAnalogScale = p.getFloat(KEY_HYB_ANALOG_SCALE, 1f).coerceIn(0.7f, 1.3f),
            hybridDigitalScale = p.getFloat(KEY_HYB_DIGITAL_SCALE, 1f).coerceIn(0.7f, 1.3f),
            showWeather = p.getBoolean(KEY_SHOW_WEATHER, true),
            showBattery = p.getBoolean(KEY_SHOW_BATTERY, true),
            sweepSecond = p.getBoolean(KEY_SWEEP, false),
            dayNightAuto = p.getBoolean(KEY_DAY_NIGHT_AUTO, false),
            aurora = p.getBoolean(KEY_AURORA, true),
            auroraTop = readColor(p, KEY_AURORA_TOP),
            auroraMid = readColor(p, KEY_AURORA_MID),
            auroraBase = readColor(p, KEY_AURORA_BASE),
            dualZone1 = p.getString(KEY_DUAL_ZONE_1, "") ?: "",
            dualZone2 = p.getString(KEY_DUAL_ZONE_2, "Europe/London") ?: "Europe/London",
            nothingFace = nothingFace(ctx),
            wallpaper = wallpaperFor(ctx, selectedId(ctx)),
            wallpaperDim = wallpaperDimFor(ctx, selectedId(ctx))
        )
    }

    private fun readColor(p: SharedPreferences, key: String): Int? = try {
        p.getLong(key, NONE_COLOR).takeIf { it != NONE_COLOR }?.toInt()
    } catch (e: ClassCastException) { null }

    fun colorToStore(color: Int?): Long = color?.let { it.toLong() and 0xFFFFFFFFL } ?: NONE_COLOR

    fun setSetting(ctx: Context, key: String, value: Boolean) {
        prefs(ctx).edit().putBoolean(key, value).apply()
    }

    /** v3.9: the app UI theme. Default Classic — an existing install
     * looks exactly as it does today until the user picks another. */
    fun appTheme(ctx: Context): AppTheme =
        AppTheme.fromKey(prefs(ctx).getString(KEY_APP_THEME, AppTheme.CLASSIC.key))

    fun setAppTheme(ctx: Context, theme: AppTheme) {
        prefs(ctx).edit().putString(KEY_APP_THEME, theme.key).apply()
    }

    /** Version the user hid the update popup for — it must not re-show for that version. */
    fun hiddenUpdateVersion(ctx: Context): String =
        prefs(ctx).getString(KEY_HIDDEN_UPDATE, "") ?: ""

    fun hideUpdate(ctx: Context, version: String) {
        prefs(ctx).edit().putString(KEY_HIDDEN_UPDATE, version).apply()
    }

    fun setShape(ctx: Context, shape: CaseShape) {
        prefs(ctx).edit().putString(KEY_SHAPE, shape.name).apply()
    }

    /** Flip Clock: last minute-of-day rendered on the widget (-1 = none yet). */
    fun flipLastMin(ctx: Context): Int = prefs(ctx).getInt(KEY_FLIP_LAST_MIN, -1)

    fun setFlipLastMin(ctx: Context, minOfDay: Int) {
        prefs(ctx).edit().putInt(KEY_FLIP_LAST_MIN, minOfDay).apply()
    }

    /** v3.11 Nothing dial: the face the widget starts on (0..5). */
    fun nothingFace(ctx: Context): Int = prefs(ctx).getInt(KEY_NOTHING_FACE, 0).coerceIn(0, 5)

    fun setNothingFace(ctx: Context, face: Int) {
        prefs(ctx).edit().putInt(KEY_NOTHING_FACE, face.coerceIn(0, 5)).apply()
    }

    /** The face already applied to one widget id (so re-renders don't snap a swipe back). */
    fun nothingAppliedFace(ctx: Context, widgetId: Int): Int =
        prefs(ctx).getInt(KEY_NOTHING_APPLIED_PREFIX + widgetId, -1)

    fun setNothingAppliedFace(ctx: Context, widgetId: Int, face: Int) {
        prefs(ctx).edit().putInt(KEY_NOTHING_APPLIED_PREFIX + widgetId, face).apply()
    }

    /** Whether one widget id already has its flipper set up (adapter + start face). */
    fun nothingSetup(ctx: Context, widgetId: Int): Boolean =
        prefs(ctx).getBoolean(KEY_NOTHING_SETUP_PREFIX + widgetId, false)

    fun setNothingSetup(ctx: Context, widgetId: Int, done: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_NOTHING_SETUP_PREFIX + widgetId, done).apply()
    }

    fun getSetting(ctx: Context, key: String, def: Boolean): Boolean =
        prefs(ctx).getBoolean(key, def)


    // ---- TEST build: per-dial font + dial wallpaper ----
    fun fontFor(ctx: Context, dialId: String): String? {
        val p = prefs(ctx)
        if (p.contains("font_" + dialId)) return p.getString("font_" + dialId, "")?.takeIf { it.isNotEmpty() }
        return p.getString(KEY_STUDIO_FONT, "")?.takeIf { it.isNotEmpty() }
    }
    fun setFontFor(ctx: Context, dialId: String, family: String?) {
        prefs(ctx).edit().putString("font_" + dialId, family ?: "").apply()
    }
    fun wallpaperFile(ctx: Context, dialId: String): java.io.File =
        java.io.File(java.io.File(ctx.filesDir, "dial_wallpapers"), dialId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")
    // Keep a small access-ordered cache; previous bitmaps may still be drawn.
    private val wpCache = LinkedHashMap<String, Pair<Long, android.graphics.Bitmap>>(8, 0.75f, true)
    fun invalidateWallpaperCache(dialId: String) {
        synchronized(wpCache) { wpCache.remove(dialId) }
    }
    fun wallpaperFor(ctx: Context, dialId: String): android.graphics.Bitmap? {
        val f = wallpaperFile(ctx, dialId)
        if (!f.exists()) return null
        val stamp = f.lastModified() * 31 + f.length()
        synchronized(wpCache) {
            wpCache[dialId]?.let { if (it.first == stamp) return it.second }
            val bmp = try { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } catch (_: Exception) { null } ?: return null
            wpCache[dialId] = stamp to bmp
            while (wpCache.size > 6) wpCache.remove(wpCache.keys.first())
            return bmp
        }
    }
    fun wallpaperDimFor(ctx: Context, dialId: String): Float =
        prefs(ctx).getFloat("wp_dim_" + dialId, 0.35f).coerceIn(0f, 0.85f)
    fun setWallpaperDim(ctx: Context, dialId: String, dim: Float) {
        prefs(ctx).edit().putFloat("wp_dim_" + dialId, dim.coerceIn(0f, 0.85f)).apply()
    }
    fun clearWallpaper(ctx: Context, dialId: String) {
        try { wallpaperFile(ctx, dialId).delete() } catch (_: Exception) {}
        synchronized(wpCache) { wpCache.remove(dialId) }
    }

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun selectedId(ctx: Context): String {
        val id = prefs(ctx).getString(KEY_SELECTED, "french") ?: "french"
        // v3.8: all digital styles but dig12 and all hybrids but hyb01
        // were removed, and the classic Seiko Gold digital with them. A
        // phone that had one of those selected opens on the kept digital
        // instead. Customs are checked first, so a custom dial whose id
        // happens to start with "dig" is never redirected.
        if (Dials.byId(id, customs(ctx)) != null) return id
        return when {
            id == "digital" || id.startsWith("dig") -> "dig12"
            id.startsWith("hyb") -> "hyb01"
            id.startsWith("photo_") -> "french" // v3.9.6: photo dials are gone
            id == "million" -> "dual" // v3.1.1: A Million Times removed
            else -> "french"
        }
    }

    fun select(ctx: Context, id: String) {
        val p = prefs(ctx)
        val nextUses = p.getInt(KEY_USES + id, 0) + 1
        p.edit()
            .putString(KEY_SELECTED, id)
            .putInt(KEY_USES + id, nextUses)
            .apply()
    }

    fun uses(ctx: Context, id: String): Int = prefs(ctx).getInt(KEY_USES + id, 0)

    fun favorites(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_FAVS, emptySet())?.toSet() ?: emptySet()

    fun isFav(ctx: Context, id: String): Boolean =
        prefs(ctx).getStringSet(KEY_FAVS, emptySet())?.contains(id) == true

    fun toggleFav(ctx: Context, id: String) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_FAVS, emptySet()) ?: emptySet()).toMutableSet()
        if (set.contains(id)) set.remove(id) else set.add(id)
        p.edit().putStringSet(KEY_FAVS, set).apply()
    }

    /** Custom dials stored as lines:
     *  id|name|kind|face|hands|accent|numerals|dateAt|squircle|hours24|glow|aspect|style
     *  Old 8-field lines (v2.7 and earlier) still parse — the five newer
     *  fields default, so nothing saved before is lost. A 14th field
     *  (v3.9.5, photo file name) is ignored now that photo dials are gone
     *  in v3.9.6 — see the PHOTO check below. */
    fun customs(ctx: Context): List<Dial> {
        val raw = prefs(ctx).getString(KEY_CUSTOMS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 8) return@mapNotNull null
            // v3.9.6: photo dials are gone — drop the saved dial and take
            // its photo file with it, so nothing photo is left behind.
            if (p[2] == "PHOTO") {
                p.getOrNull(13)?.takeIf { it.isNotEmpty() }?.let {
                    try { java.io.File(java.io.File(ctx.filesDir, "photo_dials"), it).delete() } catch (_: Exception) {}
                }
                return@mapNotNull null
            }
            try {
                Dial(
                    id = p[0], name = p[1],
                    kind = DialKind.valueOf(p[2]),
                    face = p[3].toInt(), hands = p[4].toInt(), accent = p[5].toInt(),
                    numerals = Numerals.valueOf(p[6]), dateAt = p[7].toInt(),
                    squircle = p.getOrNull(8)?.toBooleanStrictOrNull() ?: false,
                    hours24 = p.getOrNull(9)?.toBooleanStrictOrNull() ?: false,
                    glow = p.getOrNull(10)?.toBooleanStrictOrNull() ?: false,
                    aspect = p.getOrNull(11)?.toFloatOrNull() ?: 1f,
                    style = p.getOrNull(12) ?: "",
                    custom = true
                )
            } catch (e: Exception) {
                null
            }
        }
    }

    /** One custom dial as a 13-field line. `custom` is not stored — the
     *  parser always sets it, since only customs come from this file. */
    private fun cleanField(s: String): String = s.replace("|", "/").replace("\n", " ").replace("\r", "")

    private fun Dial.toLine(): String = listOf(
        cleanField(id), cleanField(name), kind.name, face.toString(), hands.toString(), accent.toString(),
        numerals.name, dateAt.toString(), squircle.toString(), hours24.toString(),
        glow.toString(), aspect.toString(), cleanField(style)
    ).joinToString("|")

    fun addCustom(ctx: Context, d: Dial) {
        val list = customs(ctx).toMutableList()
        list.removeAll { it.id == d.id }
        list.add(d)
        val raw = list.joinToString("\n") { it.toLine() }
        prefs(ctx).edit().putString(KEY_CUSTOMS, raw).apply()
    }

    fun deleteCustom(ctx: Context, id: String) {
        val list = customs(ctx).filter { it.id != id }
        val raw = list.joinToString("\n") { it.toLine() }
        prefs(ctx).edit().putString(KEY_CUSTOMS, raw).apply()
        if (selectedId(ctx) == id) select(ctx, "french")
    }

    /** Gallery order: most used first, then the rest in built-in order. */
    fun ordered(ctx: Context): List<Dial> {
        val all = Dials.all(customs(ctx))
        return all.sortedByDescending { uses(ctx, it.id) }
    }
}
