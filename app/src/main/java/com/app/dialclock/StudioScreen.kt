package com.app.dialclock

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import android.util.AtomicFile
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

private enum class StudioSize(val label: String, val short: String, val w: Int, val h: Int) {
    SMALL("Small 2×2", "2×2", 780, 780),
    MEDIUM("Medium 4×2", "4×2", 1080, 540),
    LARGE("Large 4×4", "4×4", 1080, 1080)
}

private enum class WorkspaceTab(val label: String, val icon: ImageVector) {
    DIAL("Dial", Icons.Rounded.GridView),
    STYLE("Style", Icons.Rounded.Palette),
    TYPE("Font", Icons.Rounded.TextFields),
    MOTION("Motion", Icons.Rounded.Timelapse),
    WIDGET("Widget", Icons.Rounded.Widgets)
}

private data class StudioDraft(
    val dialId: String,
    val size: StudioSize = StudioSize.MEDIUM,
    val backgroundLum: Float = 0.12f,
    val faceColor: Int? = null,
    val handsColor: Int? = null,
    val accentColor: Int? = null,
    val glass: Boolean = true,
    val glassOpacity: Float = 0.6f,
    val digitalShape: DigitalShape = DigitalShape.SQUIRCLE,
    val solidFace: Boolean = false,
    val font: String? = null,
    val weight: Float? = null,
    val digitalLayout: DigitalLayout = DigitalLayout.ONE_ROW,
    val showColon: Boolean = true,
    val digitalScale: Float = 1f,
    val hybridLayout: String? = null,
    val hybridAnalogScale: Float = 1f,
    val hybridDigitalScale: Float = 1f,
    val showDate: Boolean = true,
    val showSeconds: Boolean = true,
    val hour24: Boolean = true,
    val showWeather: Boolean = true,
    val showBattery: Boolean = true,
    val sweepSecond: Boolean = false,
    val dayNightAuto: Boolean = false,
    // v3.1.1: Dual Time locations ("" = local).
    val dualZone1: String = "",
    val dualZone2: String = "Europe/London",
    val aurora: Boolean = true,
    val auroraTop: Int? = null,
    val auroraMid: Int? = null,
    val auroraBase: Int? = null,
    val shape: CaseShape = CaseShape.AUTO,
    val responsive: Boolean = true,
    // TEST build: dial wallpaper (cropped square bitmap) + dim.
    val wallpaper: Bitmap? = null,
    val wallpaperDim: Float = 0.35f,
    val wallpaperVersion: Int = 0
) {
    fun toSettings(base: DialSettings): DialSettings = base.copy(
        faceColor = faceColor,
        handsColor = handsColor,
        accentColor = accentColor,
        fontFamily = font,
        fontWeight = weight,
        digitalLayout = digitalLayout,
        showColon = showColon,
        digitalScale = digitalScale,
        hybridLayout = hybridLayout,
        hybridAnalogScale = hybridAnalogScale,
        hybridDigitalScale = hybridDigitalScale,
        glass = glass,
        glassOpacity = glassOpacity,
        digitalShape = digitalShape,
        solidFace = solidFace,
        backgroundLum = backgroundLum,
        dateWindow = showDate,
        secondHand = showSeconds,
        hour24 = hour24,
        showWeather = showWeather,
        showBattery = showBattery,
        sweepSecond = sweepSecond,
        dayNightAuto = dayNightAuto,
        dualZone1 = dualZone1,
        dualZone2 = dualZone2,
        aurora = aurora,
        auroraTop = auroraTop,
        auroraMid = auroraMid,
        auroraBase = auroraBase,
        shape = shape,
        responsive = responsive,
        wallpaper = wallpaper,
        wallpaperDim = wallpaperDim
    )
}

private fun loadDraft(ctx: Context): StudioDraft {
    val s = DialPrefs.settings(ctx)
    return StudioDraft(
        dialId = DialPrefs.selectedId(ctx),
        backgroundLum = s.backgroundLum,
        faceColor = s.faceColor,
        handsColor = s.handsColor,
        accentColor = s.accentColor,
        glass = s.glass,
        glassOpacity = s.glassOpacity,
        digitalShape = s.digitalShape,
        solidFace = s.solidFace,
        font = DialPrefs.fontFor(ctx, DialPrefs.selectedId(ctx)),
        weight = s.fontWeight,
        digitalLayout = s.digitalLayout,
        showColon = s.showColon,
        digitalScale = s.digitalScale,
        hybridLayout = s.hybridLayout,
        hybridAnalogScale = s.hybridAnalogScale,
        hybridDigitalScale = s.hybridDigitalScale,
        showDate = s.dateWindow,
        showSeconds = s.secondHand,
        hour24 = s.hour24,
        showWeather = s.showWeather,
        showBattery = s.showBattery,
        sweepSecond = s.sweepSecond,
        dayNightAuto = s.dayNightAuto,
        dualZone1 = s.dualZone1,
        dualZone2 = s.dualZone2,
        aurora = s.aurora,
        auroraTop = s.auroraTop,
        auroraMid = s.auroraMid,
        auroraBase = s.auroraBase,
        shape = s.shape,
        responsive = s.responsive,
        wallpaper = DialPrefs.wallpaperFor(ctx, DialPrefs.selectedId(ctx)),
        wallpaperDim = DialPrefs.wallpaperDimFor(ctx, DialPrefs.selectedId(ctx))
    )
}

private fun persistWallpaper(ctx: Context, draft: StudioDraft) {
    val file = DialPrefs.wallpaperFile(ctx, draft.dialId)
    if (draft.wallpaper == null) {
        if (file.exists() && !file.delete()) error("Could not remove wallpaper")
        DialPrefs.clearWallpaper(ctx, draft.dialId)
        return
    }
    if (DialPrefs.wallpaperFor(ctx, draft.dialId) === draft.wallpaper) return
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val stream = atomic.startWrite()
    try {
        check(draft.wallpaper.compress(Bitmap.CompressFormat.JPEG, 88, stream))
        atomic.finishWrite(stream)
        DialPrefs.invalidateWallpaperCache(draft.dialId)
    } catch (e: Exception) {
        atomic.failWrite(stream)
        throw e
    }
}

private fun applyDraft(ctx: Context, draft: StudioDraft) {
    persistWallpaper(ctx, draft)
    DialPrefs.prefs(ctx).edit()
        .putLong(DialPrefs.KEY_STUDIO_FACE, DialPrefs.colorToStore(draft.faceColor))
        .putLong(DialPrefs.KEY_STUDIO_HANDS, DialPrefs.colorToStore(draft.handsColor))
        .putLong(DialPrefs.KEY_STUDIO_ACCENT, DialPrefs.colorToStore(draft.accentColor))
        .putString(DialPrefs.KEY_STUDIO_FONT, draft.font ?: "")
        .putFloat(DialPrefs.KEY_STUDIO_WEIGHT, draft.weight ?: -1f)
        .putString(DialPrefs.KEY_DIGITAL_LAYOUT, draft.digitalLayout.name)
        .putBoolean(DialPrefs.KEY_SHOW_COLON, draft.showColon)
        .putFloat(DialPrefs.KEY_DIGITAL_SCALE, draft.digitalScale)
        .putString(DialPrefs.KEY_HYB_LAYOUT, draft.hybridLayout ?: "")
        .putFloat(DialPrefs.KEY_HYB_ANALOG_SCALE, draft.hybridAnalogScale)
        .putFloat(DialPrefs.KEY_HYB_DIGITAL_SCALE, draft.hybridDigitalScale)
        .putFloat(DialPrefs.KEY_STUDIO_OPACITY, draft.glassOpacity)
        .putString(DialPrefs.KEY_DIGITAL_SHAPE, draft.digitalShape.name)
        .putFloat(DialPrefs.KEY_BG_LUM, draft.backgroundLum)
        .putBoolean(DialPrefs.KEY_SOLID_FACE, draft.solidFace)
        .putBoolean(DialPrefs.KEY_AURORA, draft.aurora)
        .putLong(DialPrefs.KEY_AURORA_TOP, DialPrefs.colorToStore(draft.auroraTop))
        .putLong(DialPrefs.KEY_AURORA_MID, DialPrefs.colorToStore(draft.auroraMid))
        .putLong(DialPrefs.KEY_AURORA_BASE, DialPrefs.colorToStore(draft.auroraBase))
        .apply()
    DialPrefs.setFontFor(ctx, draft.dialId, draft.font)
    DialPrefs.setWallpaperDim(ctx, draft.dialId, draft.wallpaperDim)
    DialPrefs.select(ctx, draft.dialId)
    DialPrefs.setShape(ctx, draft.shape)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_GLASS, draft.glass)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_DATEWIN, draft.showDate)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_SECOND, draft.showSeconds)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_HOUR24, draft.hour24)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_RESPONSIVE, draft.responsive)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_SHOW_WEATHER, draft.showWeather)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_SHOW_BATTERY, draft.showBattery)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_SWEEP, draft.sweepSecond)
    DialPrefs.setSetting(ctx, DialPrefs.KEY_DAY_NIGHT_AUTO, draft.dayNightAuto)
    DialPrefs.prefs(ctx).edit()
        .putString(DialPrefs.KEY_DUAL_ZONE_1, draft.dualZone1)
        .putString(DialPrefs.KEY_DUAL_ZONE_2, draft.dualZone2)
        .apply()
    DialPrefs.setSetting(ctx, DialPrefs.KEY_AURORA, draft.aurora)
    DialWidgetProvider.refreshAllAsync(ctx)
}

private fun resetDraft(draft: StudioDraft): StudioDraft = draft.copy(
    faceColor = null, handsColor = null, accentColor = null,
    font = null, weight = null,
    digitalLayout = DigitalLayout.ONE_ROW, showColon = true,
    digitalScale = 1f, hybridLayout = null,
    hybridAnalogScale = 1f, hybridDigitalScale = 1f,
    glass = true, glassOpacity = 0.6f,
    digitalShape = DigitalShape.SQUIRCLE, solidFace = false,
    showDate = true, showSeconds = true, hour24 = true,
    showWeather = true, showBattery = true,
    sweepSecond = false, dayNightAuto = false,
    dualZone1 = "", dualZone2 = "Europe/London",
    aurora = true, auroraTop = null, auroraMid = null, auroraBase = null,
    shape = CaseShape.AUTO, responsive = true, wallpaper = null, wallpaperDim = 0.35f
)

private fun hasPlacedWidget(ctx: Context): Boolean {
    val mgr = AppWidgetManager.getInstance(ctx)
    return mgr.getAppWidgetIds(ComponentName(ctx, DialWidgetProvider::class.java)).isNotEmpty()
}

// ---------- accurate per-dial capabilities (zero dead controls) ----------

private fun canFaceColor(dial: Dial): Boolean =
    dial.kind != DialKind.SLATS && dial.kind != DialKind.DIGITAL

private fun canHandsColor(dial: Dial): Boolean =
    dial.kind != DialKind.SLATS && dial.kind != DialKind.DIGITAL

private fun canAccentColor(dial: Dial): Boolean =
    dial.kind != DialKind.KLOKERS && dial.kind != DialKind.BIG_DIGITAL && dial.kind != DialKind.DIGITAL

private fun canGlass(dial: Dial): Boolean = dial.kind != DialKind.SLATS

private fun canGlassOpacity(dial: Dial): Boolean =
    (dial.kind == DialKind.DIGITAL_STYLE && dial.style != "flip01") || dial.kind == DialKind.HYBRID

private fun canFont(dial: Dial): Boolean = true // TEST build: typeface picker for every dial

private fun canDigitalLayout(dial: Dial): Boolean = dial.kind == DialKind.DIGITAL_STYLE
private fun canHybridLayout(dial: Dial): Boolean = dial.kind == DialKind.HYBRID

private fun canDate(dial: Dial): Boolean = when (dial.kind) {
    DialKind.ANALOG -> dial.dateAt != 0
    DialKind.CHRONO -> true
    DialKind.DIGITAL_STYLE -> DigitalDials.byId(dial.style)?.showDate == true
    DialKind.HYBRID -> true
    else -> false
}

private fun canSeconds(dial: Dial): Boolean =
    DialRenderer.hasLiveHands(dial) || dial.kind == DialKind.HYBRID || dial.kind == DialKind.CHRONO ||
        dial.kind == DialKind.NOIR24 || dial.kind == DialKind.KLOKERS ||
        (dial.kind == DialKind.DIGITAL_STYLE && dial.style != "flip01")

private fun canAurora(dial: Dial): Boolean = dial.kind == DialKind.NOIR24

private fun canWeather(dial: Dial): Boolean =
    dial.kind == DialKind.DIGITAL_STYLE || dial.kind == DialKind.NOIR24 || dial.kind == DialKind.BIG_HOUR

private fun canBattery(dial: Dial): Boolean =
    dial.kind == DialKind.DIGITAL_STYLE || dial.kind == DialKind.NOIR24

private fun canSweep(dial: Dial, draft: StudioDraft): Boolean =
    (DialRenderer.hasLiveHands(dial) || dial.kind == DialKind.CHRONO || dial.kind == DialKind.KLOKERS) && draft.showSeconds

private fun canDayNight(dial: Dial): Boolean = when (dial.kind) {
    DialKind.ANALOG, DialKind.MOON, DialKind.FRENCH_OVAL, DialKind.SEMPER,
    DialKind.KLOKERS, DialKind.DIGITAL_STYLE, DialKind.HYBRID -> true
    else -> false
}

private fun canHourFormat(dial: Dial): Boolean = when (dial.kind) {
    DialKind.DIGITAL_STYLE, DialKind.HYBRID, DialKind.SLATS,
    DialKind.DIGITAL, DialKind.BIG_DIGITAL, DialKind.WIDE, DialKind.NOIR24, DialKind.BIG_HOUR -> true
    else -> false
}

private fun canShape(dial: Dial): Boolean =
    dial.kind == DialKind.ANALOG || dial.kind == DialKind.MOON

// ---------- dial lists per type chip ----------

private enum class StudioType(val label: String) {
    FEATURED("Featured"), DIGITAL("Digital"), ANALOG("Analog"), HYBRID("Hybrid"), CLASSY("Classy")
}

private fun dialsForType(type: StudioType, customs: List<Dial>): List<Dial> = when (type) {
    StudioType.FEATURED -> listOf("slats", "klokers", "noir24", "chrono", "planet", "nothing", "braun", "flip01")
        .mapNotNull { Dials.byId(it, customs) }
    StudioType.DIGITAL -> DigitalDials.STYLES.mapNotNull { s -> Dials.byId(s.id, customs) } +
        listOfNotNull(Dials.byId("word_en", customs), Dials.byId("word_es", customs), Dials.byId("digital", customs))
    StudioType.ANALOG -> listOf("kanji", "h24", "minimal", "neon", "moon", "bighour", "dual")
        .mapNotNull { Dials.byId(it, customs) } + customs
    StudioType.HYBRID -> HybridDials.STYLES.mapNotNull { s -> Dials.byId(s.id, customs) }
    StudioType.CLASSY -> listOf("day", "wide", "bigdigital", "semper", "french", "frenchoval", "roman")
        .mapNotNull { Dials.byId(it, customs) }
}

private fun typeOf(dial: Dial): StudioType = when {
    dial.kind in listOf(DialKind.SLATS, DialKind.KLOKERS, DialKind.NOIR24, DialKind.CHRONO, DialKind.PLANET, DialKind.NOTHING, DialKind.BRAUN) ||
        dial.id == "flip01" -> StudioType.FEATURED
    dial.kind == DialKind.HYBRID -> StudioType.HYBRID
    dial.kind == DialKind.DIGITAL_STYLE || dial.kind == DialKind.DIGITAL ||
        dial.kind == DialKind.WORD_EN || dial.kind == DialKind.WORD_ES -> StudioType.DIGITAL
    dial.id in listOf("day", "wide", "bigdigital", "semper", "french", "frenchoval", "roman") -> StudioType.CLASSY
    else -> StudioType.ANALOG
}

private data class StudioPreset(val name: String, val dialId: String)

private val STUDIO_PRESETS = listOf(
    StudioPreset("Chrono", "chrono"),
    StudioPreset("Noir 24", "noir24"),
    StudioPreset("Klokers", "klokers"),
    StudioPreset("Slats", "slats"),
    StudioPreset("Midnight", "dig12"),
    StudioPreset("Minimal", "minimal")
)

private val SWATCHES = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Black" to 0xFF111111.toInt(),
    "Warm white" to 0xFFF5EFE6.toInt(),
    "Cool white" to 0xFFF0F4FF.toInt(),
    "Sand" to 0xFFE6D3A3.toInt(),
    "Red" to 0xFFD32F2F.toInt(),
    "Gold" to 0xFFC9A227.toInt(),
    "Orange" to 0xFFFF7A00.toInt(),
    "Pink" to 0xFFFF7BAC.toInt(),
    "Green" to 0xFF39FF6A.toInt(),
    "Cyan" to 0xFF00E5FF.toInt(),
    "Blue" to 0xFF1E88E5.toInt(),
    "Purple" to 0xFF7C4DFF.toInt()
)

/** System faces in the Typeface picker ("Dial's own" = the style's own
 * face). The bundled faces live in BundledFonts.GROUPS, grouped the
 * WidgetVerse way (Clean / Bold & display / Serif / Handwritten /
 * Mono & retro). */
private val SYSTEM_FONTS = listOf(
    "Dial's own" to null,
    "Sans" to "sans-serif",
    "Sans Condensed" to "sans-serif-condensed",
    "Serif" to "serif",
    "Mono" to "monospace",
    "Cursive" to "cursive",
    "Casual" to "casual"
)

@Composable
private fun chipFontFamily(family: String?): FontFamily {
    if (family == null) return FontFamily.Default
    BundledFonts.typeface(family)?.let { return FontFamily(it) }
    return when (family) {
        "sans-serif" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "monospace" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> FontFamily.Default
    }
}

/** One group in the Typeface picker: a small group label over a
 * horizontally scrolling row of font chips, each rendered in its own face. */
@Composable
private fun FontGroup(
    label: String,
    fonts: List<Pair<String, String?>>,
    selected: String?,
    onPick: (String?) -> Unit
) {
    Column {
        Text(label, color = Ui.TextMid, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for ((fontLabel, family) in fonts) {
                ChipPill(fontLabel, selected == family, fontFamily = chipFontFamily(family)) {
                    onPick(family)
                }
            }
        }
    }
}

@Composable
private fun CompactTickBadge(draft: StudioDraft, dial: Dial, settings: DialSettings) {
    val ctx = LocalContext.current
    // v3.18: the badge refreshes its own status every 5s now — it used
    // to ride the preview tick, which for a live dial meant re-checking
    // battery/service state 60 times a second.
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(dial.id) {
        while (true) {
            delay(5_000L)
            refresh++
        }
    }
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryOk = remember(refresh) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    val serviceAlive = remember(refresh) { SecondTickService.isRunning }
    val motion = DialRenderer.hasSecondMotion(dial, settings)
    val running = motion && draft.showSeconds && batteryOk && serviceAlive
    val label = when {
        !motion || !draft.showSeconds -> "Minute sync"
        !batteryOk -> "Battery restricted"
        !hasPlacedWidget(ctx) -> "Preview only"
        !serviceAlive -> "Tick stopped"
        else -> "Live 1s tick"
    }
    val dotColor = when {
        running -> Ui.Good
        motion && draft.showSeconds -> Ui.Warn
        else -> Ui.TextLow
    }
    val onFix: (() -> Unit)? = when {
        !motion || !draft.showSeconds -> null
        !batteryOk -> {
            {
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                }
                ctx.startActivity(i)
            }
        }
        !serviceAlive && hasPlacedWidget(ctx) -> { { DialWidgetProvider.ensureTickService(ctx) } }
        else -> null
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Ui.Hairline, RoundedCornerShape(50))
            .then(if (onFix != null) Modifier.clickable(role = Role.Button) { onFix() } else Modifier)
            .heightIn(min = 44.dp)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(
            if (onFix != null) "$label · Fix" else label,
            color = if (onFix != null) Ui.Warn else Ui.TextMid,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** v3.18: the Studio preview lives in its own composable so the live
 * re-renders never recompose the whole Studio screen. It owns the tick
 * and flip state, and the bitmap itself renders off the UI thread (see
 * AsyncPreview) — the old shape re-rendered the full-size bitmap on
 * the main thread inside a remember() keyed on a screen-wide tick,
 * which is what made Studio stutter whenever a live dial was open. */
@Composable
private fun StudioPreviewImage(
    dial: Dial,
    settings: DialSettings,
    draft: StudioDraft,
    modifier: Modifier = Modifier
) {
    var tick by remember { mutableStateOf(0) }
    val motion = (settings.secondHand || dial.kind == DialKind.SLATS || dial.kind == DialKind.CHRONO) && DialRenderer.hasSecondMotion(dial, settings)
    val sweepPreview = settings.sweepSecond && settings.secondHand && DialRenderer.hasLiveHands(dial)
    LaunchedEffect(dial.id, motion, sweepPreview, draft.showSeconds, draft.hour24) {
        if (sweepPreview) return@LaunchedEffect
        while (true) {
            delay(if (motion) 1_000L else 30_000L)
            tick++
        }
    }
    LaunchedEffect(dial.id, sweepPreview) {
        if (!sweepPreview) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            tick++
        }
    }

    var flipFrom by remember { mutableStateOf<Calendar?>(null) }
    var flipTo by remember { mutableStateOf<Calendar?>(null) }
    val flipAnim = remember { Animatable(1f) }
    LaunchedEffect(dial.id) {
        if (dial.id != "flip01") return@LaunchedEffect
        var lastMin = -1
        var lastCal: Calendar? = null
        while (true) {
            delay(250)
            val now = Calendar.getInstance()
            val m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            if (lastMin == -1) {
                lastMin = m
                lastCal = now
            } else if (m != lastMin) {
                flipFrom = lastCal?.clone() as Calendar?
                flipTo = now.clone() as Calendar
                lastMin = m
                lastCal = now
                flipAnim.snapTo(0f)
                flipAnim.animateTo(1f, tween(450, easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f)))
            } else {
                lastCal = now
            }
        }
    }
    val flipPhase = flipAnim.value
    val from = flipFrom
    val to = flipTo
    AsyncBitmapImage(
        render = {
            val time = Calendar.getInstance()
            val renderSettings = settings
            if (dial.id == "flip01" && from != null && to != null && flipPhase < 1f) {
                val flip = DigitalDials.FlipAnim(from, to, flipPhase)
                if (settings.responsive) {
                    DialRenderer.renderRect(dial, draft.size.w, draft.size.h, to, settings, flip)
                } else {
                    DialRenderer.render(dial, minOf(draft.size.w, draft.size.h), to, settings, flip)
                }
            } else if (settings.responsive) {
                DialRenderer.renderRect(dial, draft.size.w, draft.size.h, time, renderSettings)
            } else {
                DialRenderer.render(dial, minOf(draft.size.w, draft.size.h), time, renderSettings)
            }
        },
        contentDescription = dial.name,
        modifier = modifier,
        keys = listOf(dial, tick, settings, flipPhase, flipFrom, flipTo, draft.size)
    )
}

@Composable
fun StudioScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val base = remember { DialPrefs.settings(ctx) }
    val customs = remember { DialPrefs.customs(ctx) }
    val initialDraft = remember { loadDraft(ctx) }
    var draft by remember { mutableStateOf(initialDraft) }
    var lastAppliedDraft by remember { mutableStateOf(initialDraft) }
    // Changing the preview size should not mark widget preferences as dirty.
    val applied = lastAppliedDraft.copy(size = draft.size) == draft
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val exit: () -> Unit = {
        if (!saving) {
            if (applied) onBack() else confirmDiscard = true
        }
    }
    BackHandler { exit() }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your widget will keep its previously applied design.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onBack() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } }
        )
    }
    // Swipeable workspace: horizontal pager between Dial/Style/Font/
    // Motion/Widget; tab rail taps animate to the page, indicator
    // follows the swipe. Each page keeps its own vertical scroll.
    val pagerState = rememberPagerState(pageCount = { WorkspaceTab.values().size })
    val activeTab = WorkspaceTab.values()[pagerState.targetPage]
    val pageScrolls = remember { List(WorkspaceTab.values().size) { androidx.compose.foundation.ScrollState(0) } }
    val pagerScope = rememberCoroutineScope()

    val scope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val picked = withContext(Dispatchers.IO) { dominantColor(ctx, uri) }
                if (picked != null) {
                    draft = draft.copy(handsColor = picked)
                }
            }
        }
    }
    val dial = Dials.byId(draft.dialId, customs) ?: Dials.BUILT_IN.first()
    var type by remember { mutableStateOf(typeOf(dial)) }

    var dayNightPreview by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(dial.id) { dayNightPreview = null }
    val settings = DialWeather.enrich(ctx, draft.toSettings(base))
        .copy(dayNightPreview = dayNightPreview)

    var wallpaperReading by remember { mutableStateOf<WallpaperSense.Reading?>(null) }
    LaunchedEffect(Unit) {
        try {
            WallpaperSense.sampleAsync(ctx) { reading ->
                wallpaperReading = reading
                val wasApplied = lastAppliedDraft.copy(size = draft.size) == draft
                draft = draft.copy(backgroundLum = reading.lum)
                if (wasApplied) lastAppliedDraft = draft
            }
        } catch (e: Exception) {
            android.util.Log.w("Studio", "Wallpaper sampling failed", e)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    val screenH = maxHeight
    // Big preview at rest (~44% of screen); swipe controls up and it
    // smoothly shrinks to ~29%, scroll back down and it grows back.
    // Read the CURRENT pager page's scroll inside derivedStateOf.
    // (Bug: capturing controlsScroll once watched page 0 forever, so
    // scrolling Style/Font/etc. never shrank the preview.)
    // Proportional: fully big at top, fully shrunk after ~240px scroll.
    val shrinkFrac by remember {
        derivedStateOf {
            (pageScrolls[pagerState.currentPage].value / 240f).coerceIn(0f, 1f)
        }
    }
    val previewH by animateDpAsState(
        targetValue = (screenH * (0.36f - 0.12f * shrinkFrac)).coerceIn(88.dp, 300.dp),
        animationSpec = tween(180), label = "previewH"
    )
    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 8.dp)
    ) {
        // Top Atelier header
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = exit,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Ui.SurfaceHi)
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back to Gallery", tint = Ui.TextHi, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Studio", color = Ui.TextHi, fontSize = 31.sp, fontFamily = DialDisplayFont(),
                    fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                Text(dial.name, color = Ui.TextMid, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(
                onClick = { draft = resetDraft(draft) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Ui.SurfaceHi)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset customisation", tint = Ui.TextMid, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(12.dp))

        // Live Watch-Bench Preview Stage
        Box(
            Modifier.fillMaxWidth()
                .height(previewH)
                .clip(RoundedCornerShape(32.dp))
                .background(previewBgColor(draft.backgroundLum))
        ) {
            // A quiet grid helps judge the widget's placement without changing
            // the sampled wallpaper background or the actual rendered dial.
            val guideColor = if (draft.backgroundLum > .52f) Color.Black else Color.White
            Canvas(Modifier.fillMaxSize()) {
                val step = 20.dp.toPx()
                var x = step
                while (x < size.width) {
                    var y = step
                    while (y < size.height) {
                        drawCircle(guideColor.copy(alpha = .15f), .8.dp.toPx(), Offset(x, y))
                        y += step
                    }
                    x += step
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = .09f), Color.Transparent),
                        center = center, radius = size.minDimension * .68f
                    )
                )
            }
            StudioPreviewImage(
                dial = dial,
                settings = settings,
                draft = draft,
                modifier = Modifier.fillMaxSize().padding(10.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        // Compact bench toolbar: Preview size pills + Live tick status badge
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (sz in StudioSize.values()) {
                    val on = draft.size == sz
                    ChipPill(sz.short, on) { draft = draft.copy(size = sz) }
                }
            }
            CompactTickBadge(draft, dial, settings)
        }

        if (draft.dayNightAuto && canDayNight(dial)) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipPill("Live phase", dayNightPreview == null) { dayNightPreview = null }
                ChipPill("Day", dayNightPreview == "DAY") { dayNightPreview = "DAY" }
                ChipPill("Night", dayNightPreview == "NIGHT") { dayNightPreview = "NIGHT" }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Modular Workspace Tool Rail (replaces clunky accordions)
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Ui.Surface)
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (t in WorkspaceTab.values()) {
                val on = activeTab == t
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(21.dp))
                        .background(if (on) Ui.Gold else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab) { pagerScope.launch { pagerState.animateScrollToPage(t.ordinal) } }
                        .heightIn(min = 54.dp)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(t.icon, contentDescription = null, tint = if (on) Ui.AccentOn else Ui.TextMid, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(t.label, color = if (on) Ui.AccentOn else Ui.TextMid, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Active workspace tool pane — swipe horizontally between tabs.
        // Inner horizontal rows/sliders consume their own gestures first
        // (nested scrolling), vertical scroll stays per page.
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
            beyondViewportPageCount = 0
        ) { page ->
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(pageScrolls[page])
                .padding(end = 2.dp)
        ) {
            when (WorkspaceTab.values()[page]) {
                WorkspaceTab.DIAL -> {
                    DesignTab(
                        dial = dial,
                        type = type,
                        customs = customs,
                        draft = draft,
                        onType = { t ->
                            val first = dialsForType(t, customs).firstOrNull()
                            if (first != null) {
                                type = t
                                draft = draft.copy(
                                dialId = first.id,
                                font = DialPrefs.fontFor(ctx, first.id),
                                wallpaper = DialPrefs.wallpaperFor(ctx, first.id),
                                wallpaperDim = DialPrefs.wallpaperDimFor(ctx, first.id),
                                wallpaperVersion = draft.wallpaperVersion + 1
                                )
                            }
                        },
                        onDial = { d -> draft = draft.copy(
                            dialId = d.id,
                            font = DialPrefs.fontFor(ctx, d.id),
                            wallpaper = DialPrefs.wallpaperFor(ctx, d.id),
                            wallpaperDim = DialPrefs.wallpaperDimFor(ctx, d.id),
                            wallpaperVersion = draft.wallpaperVersion + 1
                        ) },
                    )
                    if (dial.kind == DialKind.DUAL) {
                        Spacer(Modifier.height(18.dp))
                        SectionLabel("Dual Time locations")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                Text(
                                    "Two cities in the same watch, both in 12-hour format with AM/PM.",
                                    color = Ui.TextMid, fontSize = 12.5.sp, lineHeight = 17.sp
                                )
                                Spacer(Modifier.height(14.dp))
                                Text("First clock — ${dualZoneLabel(draft.dualZone1)}", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for ((zoneId, label) in DUAL_ZONE_OPTIONS) {
                                        ChipPill(label, draft.dualZone1 == zoneId) {
                                            draft = draft.copy(dualZone1 = zoneId)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                Text("Second clock — ${dualZoneLabel(draft.dualZone2)}", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for ((zoneId, label) in DUAL_ZONE_OPTIONS) {
                                        ChipPill(label, draft.dualZone2 == zoneId) {
                                            draft = draft.copy(dualZone2 = zoneId)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                WorkspaceTab.STYLE -> {
                    DialWallpaperSection(
                        dial = dial,
                        draft = draft,
                        onDraft = { draft = it }
                    )
                    Spacer(Modifier.height(20.dp))
                    val hasFace = canFaceColor(dial)
                    val hasHands = canHandsColor(dial)
                    val hasAccent = canAccentColor(dial)
                    val hasAnyColor = hasFace || hasHands || hasAccent
                    if (hasAnyColor) {
                        SectionLabel("Colours")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                var first = true
                                if (hasFace) {
                                    ColorRow("Face", draft.faceColor) { draft = draft.copy(faceColor = it) }
                                    first = false
                                }
                                if (hasHands) {
                                    if (!first) { Spacer(Modifier.height(16.dp)); HairlineDivider(); Spacer(Modifier.height(16.dp)) }
                                    ColorRow(
                                        if (canFont(dial)) "Hands & digits" else "Hands & indices",
                                        draft.handsColor,
                                        showPhotoPick = true,
                                        onPhotoPick = { photoPicker.launch("image/*") }
                                    ) { draft = draft.copy(handsColor = it) }
                                    first = false
                                }
                                if (hasAccent) {
                                    if (!first) { Spacer(Modifier.height(16.dp)); HairlineDivider(); Spacer(Modifier.height(16.dp)) }
                                    ColorRow(
                                        if (dial.kind == DialKind.SLATS) "Slat & rim colour" else "Accent",
                                        draft.accentColor
                                    ) { draft = draft.copy(accentColor = it) }
                                }
                            }
                        }
                    }

                    if (canAurora(dial)) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("Aurora light")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                ToggleRow("Aurora light", "Ambient colour glow inside Noir 24", draft.aurora) {
                                    draft = draft.copy(aurora = it)
                                }
                                if (draft.aurora) {
                                    Spacer(Modifier.height(14.dp))
                                    ColorRow("Top", draft.auroraTop) { draft = draft.copy(auroraTop = it) }
                                    Spacer(Modifier.height(14.dp))
                                    ColorRow("Middle", draft.auroraMid) { draft = draft.copy(auroraMid = it) }
                                    Spacer(Modifier.height(14.dp))
                                    ColorRow("Base", draft.auroraBase) { draft = draft.copy(auroraBase = it) }
                                    Spacer(Modifier.height(14.dp))
                                    Text("Presets", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val top = draft.auroraTop ?: AURORA_LAGOON.first
                                        val mid = draft.auroraMid ?: AURORA_LAGOON.second
                                        val baseC = draft.auroraBase ?: AURORA_LAGOON.third
                                        ChipPill("Lagoon", top == AURORA_LAGOON.first && mid == AURORA_LAGOON.second && baseC == AURORA_LAGOON.third) {
                                            draft = draft.copy(auroraTop = AURORA_LAGOON.first, auroraMid = AURORA_LAGOON.second, auroraBase = AURORA_LAGOON.third)
                                        }
                                        ChipPill("Ultraviolet", top == AURORA_ULTRAVIOLET.first && mid == AURORA_ULTRAVIOLET.second && baseC == AURORA_ULTRAVIOLET.third) {
                                            draft = draft.copy(auroraTop = AURORA_ULTRAVIOLET.first, auroraMid = AURORA_ULTRAVIOLET.second, auroraBase = AURORA_ULTRAVIOLET.third)
                                        }
                                        ChipPill("Ember", top == AURORA_EMBER.first && mid == AURORA_EMBER.second && baseC == AURORA_EMBER.third) {
                                            draft = draft.copy(auroraTop = AURORA_EMBER.first, auroraMid = AURORA_EMBER.second, auroraBase = AURORA_EMBER.third)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (canGlassOpacity(dial)) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("Panel backdrop")
                        val styleSel: String = when {
                            draft.solidFace -> "Solid"
                            draft.glassOpacity < 0.5f -> "Translucent"
                            draft.faceColor == null && draft.handsColor == null && draft.accentColor == null -> "Adaptive"
                            else -> "Glass"
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ChipPill("Adaptive", styleSel == "Adaptive") {
                                draft = draft.copy(solidFace = false, glassOpacity = 0.6f, faceColor = null, handsColor = null, accentColor = null)
                            }
                            ChipPill("Glass", styleSel == "Glass") {
                                draft = draft.copy(solidFace = false, glassOpacity = 0.6f)
                            }
                            ChipPill("Translucent", styleSel == "Translucent") {
                                draft = draft.copy(solidFace = false, glassOpacity = 0.35f)
                            }
                            ChipPill("Solid", styleSel == "Solid") {
                                draft = draft.copy(solidFace = true, glassOpacity = 1f)
                            }
                        }
                    }

                    if (canGlass(dial)) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("Crystal & opacity")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                ToggleRow("Sapphire crystal", "Subtle dome reflection over the face", draft.glass) {
                                    draft = draft.copy(glass = it)
                                }
                                if (canGlassOpacity(dial)) {
                                    HairlineDivider()
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        "Glass opacity — ${(draft.glassOpacity * 100).toInt()}%",
                                        color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                                    )
                                    Slider(
                                        value = draft.glassOpacity,
                                        onValueChange = { draft = draft.copy(glassOpacity = it, solidFace = false) },
                                        valueRange = 0f..1f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Ui.Gold,
                                            activeTrackColor = Ui.Gold,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (canShape(dial)) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("Case shape")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (sh in CaseShape.values()) {
                                ChipPill(sh.label, draft.shape == sh) { draft = draft.copy(shape = sh) }
                            }
                        }
                    }
                }

                WorkspaceTab.TYPE -> {
                    val showFont = canFont(dial)
                    val showDate = canDate(dial)
                    val showHourFormat = canHourFormat(dial)
                    val showLayout = canDigitalLayout(dial)
                    if (!(showFont || showDate || showHourFormat || showLayout)) {
                        InfoNote("Pick a typeface — it applies to this dial's text and numbers.")
                    }
                    if (showFont) {
                        SectionLabel("Typeface")
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            FontGroup("System", SYSTEM_FONTS, draft.font) { draft = draft.copy(font = it) }
                            for ((group, fonts) in BundledFonts.GROUPS) {
                                FontGroup(group, fonts, draft.font) { draft = draft.copy(font = it) }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        SectionLabel("Weight")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Stroke weight — ${((draft.weight ?: 0.8f) * 100).toInt()}%",
                                        color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ChipPill("Dial's own", draft.weight == null) { draft = draft.copy(weight = null) }
                                }
                                Slider(
                                    value = draft.weight ?: 0.8f,
                                    onValueChange = { draft = draft.copy(weight = it) },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Ui.Gold,
                                        activeTrackColor = Ui.Gold,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                                    )
                                )
                            }
                        }
                    }
                    if (showDate || showHourFormat || (showLayout && dial.style != "flip01")) {
                        Spacer(Modifier.height(18.dp))
                        SectionLabel("Readouts")
                        SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                            Column(Modifier.padding(horizontal = 6.dp)) {
                                var first = true
                                if (showDate) {
                                    ToggleRow("Date", "Display day & date on this dial", draft.showDate) {
                                        draft = draft.copy(showDate = it)
                                    }
                                    first = false
                                }
                                if (showHourFormat) {
                                    if (!first) HairlineDivider()
                                    ToggleRow("24-hour time", "On: 21:47 · Off: 09:47 PM", draft.hour24) {
                                        draft = draft.copy(hour24 = it)
                                    }
                                    first = false
                                }
                                if (showLayout && dial.style != "flip01") {
                                    if (!first) HairlineDivider()
                                    ToggleRow("Show colon", "Separator dots between hours & minutes", draft.showColon) {
                                        draft = draft.copy(showColon = it)
                                    }
                                }
                            }
                        }
                    }
                    if (showLayout) {
                        Spacer(Modifier.height(18.dp))
                        SectionLabel("Layout")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ChipPill("Time + date", draft.digitalLayout == DigitalLayout.ONE_ROW) {
                                draft = draft.copy(digitalLayout = DigitalLayout.ONE_ROW)
                            }
                            ChipPill("Hours over minutes", draft.digitalLayout == DigitalLayout.STACKED) {
                                draft = draft.copy(digitalLayout = DigitalLayout.STACKED)
                            }
                            ChipPill("Time + battery", draft.digitalLayout == DigitalLayout.TIME_BATTERY) {
                                draft = draft.copy(digitalLayout = DigitalLayout.TIME_BATTERY)
                            }
                            ChipPill("Time + weather", draft.digitalLayout == DigitalLayout.TIME_WEATHER) {
                                draft = draft.copy(digitalLayout = DigitalLayout.TIME_WEATHER)
                            }
                            ChipPill("Time over date over battery", draft.digitalLayout == DigitalLayout.STACKED_ALL) {
                                draft = draft.copy(digitalLayout = DigitalLayout.STACKED_ALL)
                            }
                            ChipPill("Date ring", draft.digitalLayout == DigitalLayout.DATE_RING) {
                                draft = draft.copy(digitalLayout = DigitalLayout.DATE_RING)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        SectionLabel("Shape")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (sh in DigitalShape.values()) {
                                ChipPill(sh.label, draft.digitalShape == sh) {
                                    draft = draft.copy(digitalShape = sh)
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        SectionLabel("Time scale")
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                Text(
                                    "Size — ${(draft.digitalScale * 100).toInt()}%",
                                    color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                                )
                                Slider(
                                    value = draft.digitalScale,
                                    onValueChange = { draft = draft.copy(digitalScale = it) },
                                    valueRange = 0.7f..1.3f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Ui.Gold,
                                        activeTrackColor = Ui.Gold,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                                    )
                                )
                            }
                        }
                    }
                }

                WorkspaceTab.MOTION -> {
                    val showSeconds = canSeconds(dial)
                    val showSweep = canSweep(dial, draft)
                    val showDayNight = canDayNight(dial)
                    if (!(showSeconds || showSweep || showDayNight)) {
                        InfoNote("This dial updates once per minute with no motion overrides.")
                    } else {
                        SectionLabel("Movement & lighting")
                        SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                            Column(Modifier.padding(horizontal = 6.dp)) {
                                var first = true
                                if (showSeconds) {
                                    ToggleRow("Live seconds", "1 Hz live second tick on widget & bench", draft.showSeconds) {
                                        draft = draft.copy(showSeconds = it)
                                    }
                                    first = false
                                }
                                if (showSweep) {
                                    if (!first) HairlineDivider()
                                    Spacer(Modifier.height(10.dp))
                                    Text("Second hand movement", color = Ui.TextHi, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Mechanical sweep glides smoothly; quartz tick steps once a second.",
                                        color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ChipPill("Quartz tick", !draft.sweepSecond) { draft = draft.copy(sweepSecond = false) }
                                        ChipPill("Mechanical sweep", draft.sweepSecond) { draft = draft.copy(sweepSecond = true) }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    first = false
                                }
                                if (showDayNight) {
                                    if (!first) HairlineDivider()
                                    ToggleRow(
                                        "Auto day & night",
                                        "Light face 6 AM–7 PM, dark face overnight. Preview with buttons above.",
                                        draft.dayNightAuto
                                    ) { draft = draft.copy(dayNightAuto = it) }
                                }
                            }
                        }
                    }
                }

                WorkspaceTab.WIDGET -> {
                    val hasW = canWeather(dial)
                    val hasB = canBattery(dial)
                    if (hasW || hasB) {
                        SectionLabel("Complications")
                        SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                            Column(Modifier.padding(horizontal = 6.dp)) {
                                if (hasW) {
                                    ToggleRow("Weather", "Live temperature & condition readout", draft.showWeather) {
                                        draft = draft.copy(showWeather = it)
                                    }
                                }
                                if (hasW && hasB) HairlineDivider()
                                if (hasB) {
                                    ToggleRow("Battery %", "Battery percentage below the dial", draft.showBattery) {
                                        draft = draft.copy(showBattery = it)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    if (canHybridLayout(dial)) {
                        SectionLabel("Hybrid zone layout")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ChipPill("Auto", draft.hybridLayout == null) { draft = draft.copy(hybridLayout = null) }
                            ChipPill("Analog left", draft.hybridLayout == "SQUARE") { draft = draft.copy(hybridLayout = "SQUARE") }
                            ChipPill("Analog right", draft.hybridLayout == "WIDE") { draft = draft.copy(hybridLayout = "WIDE") }
                            ChipPill("Analog below", draft.hybridLayout == "TALL") { draft = draft.copy(hybridLayout = "TALL") }
                        }
                        Spacer(Modifier.height(14.dp))
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Column {
                                Text("Analog dial size — ${(draft.hybridAnalogScale * 100).toInt()}%", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = draft.hybridAnalogScale,
                                    onValueChange = { draft = draft.copy(hybridAnalogScale = it) },
                                    valueRange = 0.7f..1.3f,
                                    colors = SliderDefaults.colors(thumbColor = Ui.Gold, activeTrackColor = Ui.Gold, inactiveTrackColor = Color.White.copy(alpha = 0.15f))
                                )
                                Text("Digital time size — ${(draft.hybridDigitalScale * 100).toInt()}%", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = draft.hybridDigitalScale,
                                    onValueChange = { draft = draft.copy(hybridDigitalScale = it) },
                                    valueRange = 0.7f..1.3f,
                                    colors = SliderDefaults.colors(thumbColor = Ui.Gold, activeTrackColor = Ui.Gold, inactiveTrackColor = Color.White.copy(alpha = 0.15f))
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    SectionLabel("Home-screen fit")
                    SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                        Column(Modifier.padding(horizontal = 6.dp)) {
                            ToggleRow(
                                "Responsive sizing",
                                "Widget adapts to its placed launcher frame. Off keeps a square watch.",
                                draft.responsive
                            ) { draft = draft.copy(responsive = it) }
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Wallpaper contrast")
                    SurfaceCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                        Text(wallpaperStatusText(wallpaperReading), color = Ui.TextMid, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }

                    var widgetPlaced by remember { mutableStateOf(true) }
                    LaunchedEffect(applied) {
                        if (applied) widgetPlaced = hasPlacedWidget(ctx)
                    }
                    if (applied && !widgetPlaced) {
                        Spacer(Modifier.height(18.dp))
                        val pinSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            AppWidgetManager.getInstance(ctx).isRequestPinAppWidgetSupported
                        if (pinSupported) {
                            PillButton(
                                "Add Dial widget to home screen",
                                onClick = {
                                    AppWidgetManager.getInstance(ctx).requestPinAppWidget(
                                        ComponentName(ctx, DialWidgetProvider::class.java), null, null
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Bottom padding inside the scroll: the last section can
            // scroll fully clear above the pinned Apply button.
            Spacer(Modifier.height(24.dp))
        }
        }

        Spacer(Modifier.height(6.dp))
        HairlineDivider()
        Spacer(Modifier.height(8.dp))
        // Apply pinned at the very bottom — thumb reach, always visible.
        PillButton(
            if (saving) "Applying…" else if (applied) "All changes saved" else "Apply to widget",
            icon = Icons.Rounded.Check,
            onClick = {
                val pending = draft
                saving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { applyDraft(ctx.applicationContext, pending) }
                        lastAppliedDraft = pending
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Couldn't save the design. Please try again.", Toast.LENGTH_LONG).show()
                    } finally {
                        saving = false
                    }
                }
            },
            enabled = !saving && !applied,
            filled = !applied,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        )
    }
    }
}

@Composable
private fun DesignTab(
    dial: Dial,
    type: StudioType,
    customs: List<Dial>,
    draft: StudioDraft,
    onType: (StudioType) -> Unit,
    onDial: (Dial) -> Unit
) {
    SectionLabel("Collection")
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (t in StudioType.entries) {
            ChipPill(t.label, type == t) { if (type != t) onType(t) }
        }
    }
    Spacer(Modifier.height(18.dp))
    val designs = remember(type, customs, dial) { (dialsForType(type, customs) + dial).distinctBy { it.id } }
    SectionLabel("Choose a design", designs.size.toString())
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(designs, key = { it.id }) { item ->
            val selected = item.id == dial.id
            Column(
                Modifier.width(124.dp).clip(RoundedCornerShape(24.dp))
                    .selectable(selected = selected, role = Role.RadioButton) { if (!selected) onDial(item) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                DialStage(Modifier.fillMaxWidth().aspectRatio(1f), item.id.hashCode(), selected) {
                    DialPreview(item, 98, DialSettings(secondHand = false), live = false)
                    if (selected) {
                        Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp)
                            .clip(CircleShape).background(Ui.Gold), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, "Selected", tint = Ui.AccentOn, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Text(item.name, color = if (selected) Ui.Gold else Ui.TextHi,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, bottom = 5.dp))
            }
        }
    }

}

@Composable
private fun InfoNote(text: String) {
    SurfaceCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Text(text, color = Ui.TextMid, fontSize = 13.5.sp, lineHeight = 19.sp)
    }
}

private fun wallpaperStatusText(reading: WallpaperSense.Reading?): String = when {
    reading == null -> "Checking your home-screen wallpaper luminance…"
    reading.readable -> "Detected ${WallpaperSense.brightnessWord(reading.lum)} wallpaper — translucent dials automatically adjust contrast."
    else -> "Couldn't read live wallpaper directly; using last calibrated luminance."
}

private fun previewBgColor(lum: Float): Color {
    val g = lum.coerceIn(0f, 1f).toDouble().pow(1.0 / 2.2).toFloat()
    return Color(g, g, g)
}

@Composable
private fun ColorRow(
    label: String,
    current: Int?,
    showPhotoPick: Boolean = false,
    onPhotoPick: (() -> Unit)? = null,
    onChange: (Int?) -> Unit
) {
    var wheelOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ui.TextHi, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (current != null) {
            Box(
                Modifier.size(16.dp).clip(CircleShape)
                    .background(Color(current))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            if (wheelOpen) "Close wheel" else "Wheel",
            color = Ui.Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { wheelOpen = !wheelOpen }
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChipPill("Default", current == null) { onChange(null); wheelOpen = false }
        for ((_, argb) in SWATCHES) {
            SwatchDot(Color(argb), current == argb) { onChange(argb) }
        }
    }
    if (wheelOpen) {
        Spacer(Modifier.height(14.dp))
        ColourWheel(current = current, onPick = onChange)
        if (showPhotoPick && onPhotoPick != null) {
            Spacer(Modifier.height(10.dp))
            PillButton("Pick from photo", onClick = onPhotoPick, filled = false)
        }
    }
}

/** Full HSV color wheel: angle = hue, radius = saturation (center = white), slider = brightness. */
@Composable
private fun ColourWheel(current: Int?, onPick: (Int) -> Unit) {
    val startHsv = FloatArray(3)
    if (current != null) android.graphics.Color.colorToHSV(current, startHsv)
    var hue by remember { mutableStateOf(if (current != null) startHsv[0] else 0f) }
    var sat by remember { mutableStateOf(if (current != null) startHsv[1] else 0.85f) }
    var value by remember { mutableStateOf(if (current != null) startHsv[2] else 1f) }
    LaunchedEffect(current) {
        if (current != null) {
            val cur = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
            if (cur != current) {
                val h = FloatArray(3)
                android.graphics.Color.colorToHSV(current, h)
                if (h[1] > 0.04f && h[2] > 0.04f) hue = h[0]
                sat = h[1]
                value = h[2]
            }
        }
    }
    val picked = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))

    val latestValue by androidx.compose.runtime.rememberUpdatedState(value)
    val latestOnPick by androidx.compose.runtime.rememberUpdatedState(onPick)

    fun updateFromPoint(px: Float, py: Float, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val maxR = minOf(cx, cy).coerceAtLeast(1f)
        val dx = px - cx
        val dy = py - cy
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (angle < 0f) angle += 360f
        hue = angle
        sat = (hypot(dx, dy) / maxR).coerceIn(0f, 1f)
        latestOnPick(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, latestValue)))
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(
            Modifier.size(144.dp)
                .pointerInput("tap") {
                    detectTapGestures { offset ->
                        updateFromPoint(offset.x, offset.y, size.width.toFloat(), size.height.toFloat())
                    }
                }
                .pointerInput("drag") {
                    detectDragGestures(
                        onDragStart = { offset ->
                            updateFromPoint(offset.x, offset.y, size.width.toFloat(), size.height.toFloat())
                        },
                        onDrag = { change, _ ->
                            updateFromPoint(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                        }
                    )
                }
        ) {
            val r = size.minDimension / 2f
            val rainbow = listOf(
                Color.Red, Color.Yellow, Color.Green, Color.Cyan,
                Color.Blue, Color.Magenta, Color.Red
            )
            drawCircle(brush = Brush.sweepGradient(rainbow, center = center), radius = r, center = center)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.Transparent),
                    center = center,
                    radius = r
                ),
                radius = r,
                center = center
            )
            val rad = Math.toRadians(hue.toDouble())
            val tx = center.x + cos(rad).toFloat() * sat * r
            val ty = center.y + sin(rad).toFloat() * sat * r
            drawCircle(color = picked, radius = 8.dp.toPx(), center = Offset(tx, ty))
            drawCircle(color = Color.White, radius = 8.dp.toPx(), center = Offset(tx, ty), style = Stroke(width = 2.dp.toPx()))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp)
                        .clip(CircleShape)
                        .background(picked)
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text("Brightness ${(value * 100).toInt()}%", color = Ui.TextMid, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            Slider(
                value = value,
                onValueChange = {
                    value = it
                    onPick(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
                },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = Ui.Gold,
                    activeTrackColor = Ui.Gold,
                    inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                )
            )
        }
    }
}

private fun dominantColor(ctx: Context, uri: Uri): Int? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / sample > 256) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        if (bmp !== small) bmp.recycle()
        try {
            val buckets = mutableMapOf<Int, MutableList<Int>>()
            val hsv = FloatArray(3)
            for (y in 0 until 24) for (x in 0 until 24) {
                val px = small.getPixel(x, y)
                android.graphics.Color.colorToHSV(px, hsv)
                if (hsv[1] < 0.35f) continue
                val b = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                buckets.getOrPut(b) { mutableListOf() }.add(px)
            }
            val best = buckets.values.maxByOrNull { it.size } ?: return null
            var r = 0L
            var g = 0L
            var b = 0L
            for (px in best) {
                r += android.graphics.Color.red(px)
                g += android.graphics.Color.green(px)
                b += android.graphics.Color.blue(px)
            }
            val n = best.size
            android.graphics.Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        } finally {
            small.recycle()
        }
    } catch (_: Exception) {
        null
    }
}

// ---------- TEST build: dial wallpaper (built-ins + own photo + crop) ----------

private val BUILTIN_WALLPAPERS = listOf(
    "Submarine" to "wallpapers/submarine.jpg",
    "Purple lemon" to "wallpapers/purple_lemon.jpg",
    "Space road" to "wallpapers/space_road.jpg",
    "Orange" to "wallpapers/orange_figure.jpg"
)

@Composable
private fun DialWallpaperSection(dial: Dial, draft: StudioDraft, onDraft: (StudioDraft) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeSampled(ctx, uri, 1600) }
                if (bmp != null) cropSource = bmp
                else Toast.makeText(ctx, "Could not read this image.", Toast.LENGTH_SHORT).show()
            }
        }
    }
    SectionLabel("Dial wallpaper")
    SurfaceCard(Modifier.fillMaxWidth()) {
        Column {
            Text(
                "Picture inside this dial, behind the hands and numbers. Drag and pinch to choose the area that shows.",
                color = Ui.TextMid, fontSize = 12.5.sp, lineHeight = 17.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for ((label, asset) in BUILTIN_WALLPAPERS) {
                    var thumb by remember(asset) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(asset) {
                        thumb = withContext(Dispatchers.IO) {
                            try {
                                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                                ctx.assets.open(asset).use { BitmapFactory.decodeStream(it, null, options) }
                            } catch (_: Exception) { null }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(72.dp).clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, Ui.Hairline, CircleShape)
                                .clickable {
                                    scope.launch {
                                        val full = withContext(Dispatchers.IO) {
                                            try { ctx.assets.open(asset).use { BitmapFactory.decodeStream(it) } }
                                            catch (_: Exception) { null }
                                        }
                                        if (full != null) cropSource = full
                                    }
                                }
                        ) {
                            thumb?.let { bitmap ->
                                Image(bitmap = bitmap.asImageBitmap(), contentDescription = label,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(label, color = Ui.TextMid, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipPill("Choose your photo", false) { photoPicker.launch("image/*") }
                if (draft.wallpaper != null) {
                    ChipPill("Remove wallpaper", false) {
                        onDraft(draft.copy(wallpaper = null, wallpaperVersion = draft.wallpaperVersion + 1))
                    }
                }
            }
            if (draft.wallpaper != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "Brightness — ${((1f - draft.wallpaperDim) * 100).toInt()}%",
                    color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                Slider(
                    value = 1f - draft.wallpaperDim,
                    onValueChange = { onDraft(draft.copy(wallpaperDim = (1f - it).coerceIn(0f, 0.85f))) },
                    valueRange = 0.15f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Ui.Gold, activeTrackColor = Ui.Gold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                    )
                )
                Text(
                    "Lower brightness keeps the time clearer.",
                    color = Ui.TextMid, fontSize = 12.sp
                )
            }
        }
    }
    cropSource?.let { src ->
        WallpaperCropDialog(
            source = src,
            onDismiss = { cropSource = null },
            onSave = { cropped ->
                cropSource = null
                onDraft(draft.copy(wallpaper = cropped, wallpaperVersion = draft.wallpaperVersion + 1))
            }
        )
    }
}

private fun decodeSampled(ctx: Context, uri: Uri, maxSide: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
} catch (_: Exception) { null }

/** Crop screen: the circle is the dial face. Drag to move the picture,
 * pinch to zoom; Save writes exactly the square the renderer draws. */
@Composable
private fun WallpaperCropDialog(source: Bitmap, onDismiss: () -> Unit, onSave: (Bitmap) -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxPx by remember { mutableStateOf(1f) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF141416)).padding(18.dp)
        ) {
            Text("Choose the visible area", color = Ui.TextHi, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Drag to move · pinch to zoom. The circle is your dial.", color = Ui.TextMid, fontSize = 12.5.sp)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(18.dp)).background(Color.Black)
                    .onSizeChanged { boxPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(source) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            val baseScale = maxOf(boxPx / source.width, boxPx / source.height)
                            val maxX = ((source.width * baseScale * scale - boxPx) / 2f).coerceAtLeast(0f)
                            val maxY = ((source.height * baseScale * scale - boxPx) / 2f).coerceAtLeast(0f)
                            offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX),
                                (offset.y + pan.y).coerceIn(-maxY, maxY))
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = source.asImageBitmap(), contentDescription = "Wallpaper crop",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer(
                        scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y
                    )
                )
                Box(
                    Modifier.fillMaxSize().clip(CircleShape)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipPill("Cancel", false) { onDismiss() }
                ChipPill("Use this area", true) {
                    onSave(cropToSquare(source, scale, offset, boxPx))
                }
            }
        }
    }
}

/** Reproduce the square crop view as a 720x720 bitmap for the renderer. */
private fun cropToSquare(source: Bitmap, userScale: Float, offset: Offset, boxWidthPx: Float): Bitmap {
    val out = 720
    val result = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    // The crop viewport is a measured square, not an assumed aspect ratio.
    val boxH = boxWidthPx
    val baseScale = maxOf(boxWidthPx / source.width, boxH / source.height)
    val total = baseScale * userScale
    val drawW = source.width * total
    val drawH = source.height * total
    val left = (boxWidthPx - drawW) / 2f + offset.x
    val top = (boxH - drawH) / 2f + offset.y
    // Map preview box -> output square (centre square of the box).
    val side = minOf(boxWidthPx, boxH)
    val k = out / side
    val dst = android.graphics.RectF(
        (left - (boxWidthPx - side) / 2f) * k,
        (top - (boxH - side) / 2f) * k,
        (left - (boxWidthPx - side) / 2f + drawW) * k,
        (top - (boxH - side) / 2f + drawH) * k
    )
    canvas.drawBitmap(source, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    return result
}
