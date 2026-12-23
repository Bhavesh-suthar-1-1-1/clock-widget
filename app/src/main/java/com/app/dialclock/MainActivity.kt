package com.app.dialclock

import android.Manifest
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings as SettingsGlyph
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ui.theme = DialPrefs.appTheme(this)
        BundledFonts.init(assets)
        UpdateCheck.cleanupCache(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Ui.Gold, onPrimary = Ui.AccentOn,
                    background = Ui.Bg, onBackground = Ui.TextHi,
                    surface = Ui.Surface, onSurface = Ui.TextHi
                )
            ) { DialApp(resumeTick) }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        DialWidgetProvider.refreshAllAsync(this)
        TickScheduler.scheduleNextMinute(this)
        WallpaperSense.sampleAsync(this)
    }
}

// ───────────────────────── gallery model ─────────────────────────

private enum class Tab(val label: String, val icon: ImageVector) {
    GALLERY("Gallery", Icons.Rounded.GridView),
    STUDIO("Studio", Icons.Rounded.Palette),
    SETTINGS("Settings", Icons.Rounded.SettingsGlyph)
}

private enum class GalleryFilter(val label: String) {
    ALL("All"),
    FEATURED("Featured"),
    ANALOG("Analog"),
    DIGITAL("Digital"),
    HYBRID("Hybrid"),
    WORD("Word"),
    SAVED("Saved")
}

private fun sectionsOf(dial: Dial): List<String> = when (dial.kind) {
    DialKind.SLATS, DialKind.KLOKERS, DialKind.NOIR24, DialKind.CHRONO, DialKind.PLANET, DialKind.NOTHING, DialKind.BRAUN -> listOf("Featured")
    DialKind.DIGITAL, DialKind.WIDE, DialKind.BIG_DIGITAL, DialKind.DAY -> listOf("Digital")
    DialKind.DIGITAL_STYLE -> if (dial.style == "flip01") listOf("Featured", "Digital") else listOf("Digital")
    DialKind.HYBRID -> listOf("Hybrid")
    DialKind.WORD_EN, DialKind.WORD_ES -> listOf("Word")
    else -> listOf("Analog")
}

private fun sectionOf(dial: Dial): String = sectionsOf(dial).first()

private fun appVersion(ctx: Context): String = try {
    @Suppress("DEPRECATION")
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
} catch (_: Exception) {
    ""
}

private fun isWidgetPlaced(ctx: Context): Boolean {
    val mgr = AppWidgetManager.getInstance(ctx)
    return mgr.getAppWidgetIds(ComponentName(ctx, DialWidgetProvider::class.java)).isNotEmpty()
}

// ───────────────────────── previews ─────────────────────────

@Composable
internal fun DialPreview(dial: Dial, sizeDp: Int, settings: DialSettings = DialSettings(), live: Boolean = false) {
    // v3.11: the Nothing dial's live preview swipes between its six
    // faces (drag left/right or tap a dot); picking a face sets the
    // widget's start face too.
    if (dial.kind == DialKind.NOTHING && live) {
        NothingLivePreview(dial, sizeDp, settings)
        return
    }
    var tick by remember { mutableStateOf(0) }
    val previewDensity = androidx.compose.ui.platform.LocalDensity.current.density
    val secondMotion = (settings.secondHand || dial.kind == DialKind.SLATS || dial.kind == DialKind.CHRONO) && DialRenderer.hasSecondMotion(dial, settings)
    val refreshMs = if (live && secondMotion) {
        1_000L
    } else {
        30_000L
    }
    val sweep = settings.sweepSecond && settings.secondHand && DialRenderer.hasLiveHands(dial)
    LaunchedEffect(dial.id, refreshMs, settings.secondHand, settings.hour24, live, sweep) {
        if (sweep && live) return@LaunchedEffect
        while (true) {
            delay(refreshMs)
            tick++
        }
    }

    LaunchedEffect(dial.id, sweep, live) {
        if (!sweep || !live) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            tick++
        }
    }


    var flipFrom by remember { mutableStateOf<Calendar?>(null) }
    var flipTo by remember { mutableStateOf<Calendar?>(null) }
    val flipAnim = remember { Animatable(1f) }
    LaunchedEffect(dial.id, live) {
        if (!live || dial.id != "flip01") return@LaunchedEffect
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
    val useRect = settings.responsive && (dial.kind == DialKind.DIGITAL_STYLE || dial.kind == DialKind.HYBRID)
    // v3.18: the bitmap renders off the UI thread (see AsyncPreview) —
    // the old synchronous remember() render blocked the UI thread on
    // every tick/frame, which is what made the app feel laggy.
    AsyncBitmapImage(
        render = {
            val w = (sizeDp * previewDensity).toInt().coerceIn(160, 1080)
            val h = if (useRect) (w * 0.72f).toInt().coerceAtLeast(120) else w
            val anim = if (dial.id == "flip01" && from != null && to != null && flipPhase < 1f) {
                DigitalDials.FlipAnim(from, to, flipPhase)
            } else null
            val t = if (anim != null && to != null) to else Calendar.getInstance()
            val renderSettings = settings
            if (useRect) {
                DialRenderer.renderRect(dial, w, h, t, renderSettings, anim)
            } else {
                DialRenderer.render(dial, w, t, renderSettings, anim)
            }
        },
        contentDescription = dial.name,
        modifier = Modifier.size(sizeDp.dp),
        keys = listOf(dial, tick, settings, flipPhase, flipFrom, flipTo, useRect, sizeDp, previewDensity, live)
    )
}

/** v3.11: the Nothing dial's live preview — all six faces, swipeable.
 * Drag left/right (or tap a dot) to change face; the pick is saved as
 * the widget's start face and the widget refreshes to it. */
@Composable
private fun NothingLivePreview(dial: Dial, sizeDp: Int, settings: DialSettings) {
    val ctx = LocalContext.current
    var face by remember { mutableStateOf(DialPrefs.nothingFace(ctx)) }
    val previewDensity = androidx.compose.ui.platform.LocalDensity.current.density
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(dial.id) {
        while (true) {
            delay(1_000L)
            tick++
        }
    }
    // v3.18: bitmap renders off the UI thread (see AsyncPreview).
    val bmpModifier = Modifier.fillMaxSize()
    var dragTotal by remember { mutableStateOf(0f) }
    fun pickFace(next: Int) {
        val f = ((next % 6) + 6) % 6
        if (f == face) return
        face = f
        DialPrefs.setNothingFace(ctx, f)
        DialWidgetProvider.refreshAllAsync(ctx)
    }
    Box(
        Modifier.size(sizeDp.dp)
            .pointerInput(dial.id) {
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragCancel = { dragTotal = 0f },
                    onDragEnd = { dragTotal = 0f }
                ) { _, dragAmount ->
                    dragTotal += dragAmount
                    if (dragTotal > 70f) {
                        pickFace(face - 1)
                        dragTotal = 0f
                    } else if (dragTotal < -70f) {
                        pickFace(face + 1)
                        dragTotal = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncBitmapImage(
            render = {
                val w = (sizeDp * previewDensity).toInt().coerceIn(160, 1080)
                DialRenderer.render(dial, w, Calendar.getInstance(), settings.copy(nothingFace = face))
            },
            contentDescription = "${dial.name} face ${face + 1}",
            modifier = bmpModifier,
            keys = listOf(dial, tick, face, settings, sizeDp)
        )
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (i in 0 until 6) {
                Box(
                    Modifier.size(if (i == face) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(if (i == face) Color.White else Color.White.copy(alpha = 0.45f))
                        .clickable { pickFace(i) }
                )
            }
        }
    }
}

@Composable
private fun DialCard(
    dial: Dial,
    active: Boolean,
    faved: Boolean,
    settings: DialSettings,
    modifier: Modifier,
    onPick: () -> Unit,
    onFav: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp))
            .selectable(selected = active, role = Role.RadioButton, onClick = onPick)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val previewSize = (maxWidth * .80f).value.toInt().coerceAtLeast(48)
            DialStage(
                modifier = Modifier.fillMaxSize(),
                tone = dial.id.hashCode(),
                selected = active
            ) {
                DialPreview(dial, previewSize, settings)
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp)
                        .size(44.dp).clip(CircleShape)
                        .background(Ui.Bg.copy(alpha = .87f))
                        .clickable(role = Role.Button) { onFav() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (faved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (faved) "Remove from saved" else "Save",
                        tint = if (faved) Ui.Gold else Ui.TextHi,
                        modifier = Modifier.size(19.dp)
                    )
                }
                if (active) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(10.dp)
                            .size(28.dp).clip(CircleShape).background(Ui.Gold),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Check, "Selected dial", tint = Ui.AccentOn, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
        Column(Modifier.padding(start = 5.dp, end = 5.dp, top = 9.dp, bottom = 4.dp)) {
            Text(
                dial.name, color = Ui.TextHi, fontSize = 16.sp,
                fontFamily = DialDisplayFont(), fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        active -> "Selected"
                        dial.kind == DialKind.DUAL -> "Two cities · 12-hour"
                        else -> sectionOf(dial)
                    },
                    color = if (active) Ui.Gold else Ui.TextMid,
                    fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1
                )
                if (onDelete != null) {
                    Text("Delete", color = Ui.Danger, fontSize = 12.sp,
                        modifier = Modifier.heightIn(min = 44.dp)
                            .clickable(role = Role.Button) { onDelete() }.padding(vertical = 12.dp))
                }
            }
        }
    }
}

private fun LazyListScope.dialRows(
    section: String,
    dials: List<Dial>,
    selected: String,
    favs: Set<String>,
    settings: DialSettings,
    onPick: (Dial) -> Unit,
    onFav: (Dial) -> Unit,
    onDelete: (Dial) -> Unit
) {
    for (row in dials.chunked(2)) {
        item(key = "$section:${row.joinToString(",") { it.id }}") {
            val ctx = LocalContext.current
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (dial in row) {
                    // A thumbnail must not inherit the selected dial's saved photograph.
                    val previewSettings = if (dial.id == selected) settings else settings.copy(
                        fontFamily = DialPrefs.fontFor(ctx, dial.id),
                        wallpaper = null,
                        wallpaperDim = DialPrefs.wallpaperDimFor(ctx, dial.id)
                    )
                    DialCard(
                        dial = dial, active = selected == dial.id, faved = dial.id in favs,
                        settings = previewSettings, modifier = Modifier.weight(1f),
                        onPick = { onPick(dial) }, onFav = { onFav(dial) },
                        onDelete = if (dial.custom) ({ onDelete(dial) }) else null
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GalleryScreen(
    ordered: List<Dial>,
    selected: String,
    favs: Set<String>,
    settings: DialSettings,
    needsPermission: Boolean,
    resumeTick: Int,
    onPick: (Dial) -> Unit,
    onFav: (Dial) -> Unit,
    onDelete: (Dial) -> Unit,
    onOpenStudio: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val ctx = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val active = ordered.firstOrNull { it.id == selected }
    val widgetPlaced = remember(resumeTick, selected) { isWidgetPlaced(ctx) }
    val manager = AppWidgetManager.getInstance(ctx)
    val canPin = manager.isRequestPinAppWidgetSupported
    val filtered = remember(ordered, filter, query, favs) {
        ordered.filter { dial ->
            val category = when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.SAVED -> dial.id in favs
                else -> filter.label in sectionsOf(dial)
            }
            category && (query.isBlank() || dial.name.contains(query.trim(), ignoreCase = true))
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("dial", color = Ui.TextHi, fontSize = 43.sp, fontFamily = DialDisplayFont(),
                        fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
                    Text(".", color = Ui.Gold, fontSize = 43.sp, fontFamily = DialDisplayFont(), fontWeight = FontWeight.Bold)
                }
                Text("Clock gallery", color = Ui.TextMid, fontSize = 13.sp)
            }
            if (!widgetPlaced && canPin) {
                PillButton("Add widget", icon = Icons.Rounded.Add, filled = true, onClick = {
                    try {
                        if (!manager.requestPinAppWidget(ComponentName(ctx, DialWidgetProvider::class.java), null, null)) {
                            Toast.makeText(ctx, "Add Dial from your launcher’s widget menu", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(ctx, "Use your launcher’s widget menu", Toast.LENGTH_LONG).show()
                    }
                })
            }
        }
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = TextStyle(color = Ui.TextHi, fontSize = 15.sp),
            cursorBrush = SolidColor(Ui.Gold),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                        .background(Ui.Surface).heightIn(min = 52.dp).padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, "Search dials", tint = Ui.TextMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Find a dial", color = Ui.TextLow, fontSize = 15.sp)
                        inner()
                    }
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, "Clear search", tint = Ui.TextMid)
                    }
                }
            }
        )
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (f in GalleryFilter.entries) ChipPill(f.label, filter == f) { filter = f }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (active != null && query.isBlank() && filter == GalleryFilter.ALL) {
                item("active") {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
                            .background(Ui.Surface).padding(12.dp)
                    ) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val previewSize = (maxWidth * .53f).value.toInt().coerceIn(80, 200)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape)
                                            .background(if (widgetPlaced) Ui.Good else Ui.Gold))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (widgetPlaced) "Current widget" else "Selected dial",
                                            color = Ui.TextMid, fontSize = 12.sp, maxLines = 2)
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Text(active.name, color = Ui.TextHi, fontSize = 26.sp,
                                        fontFamily = DialDisplayFont(), fontWeight = FontWeight.Bold,
                                        lineHeight = 28.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(6.dp))
                                    Text(sectionOf(active), color = Ui.TextMid, fontSize = 13.sp)
                                }
                                DialStage(Modifier.size(previewSize.dp), active.id.hashCode(), true) {
                                    DialPreview(active, (previewSize * .90f).toInt(), settings, live = true)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        PillButton("Customize in Studio", icon = Icons.Rounded.Palette, onClick = onOpenStudio,
                            modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            if (needsPermission && widgetPlaced && query.isBlank() && filter == GalleryFilter.ALL) {
                item("permission") {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Ui.Warn))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Improve background ticking", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Review battery and alarm permissions.", color = Ui.TextMid, fontSize = 12.sp)
                        }
                        PillButton("Fix", onClick = onOpenSettings, filled = false)
                    }
                }
            }
            if (filtered.isEmpty()) {
                item("empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (filter == GalleryFilter.SAVED) Icons.Rounded.FavoriteBorder else Icons.Rounded.Search,
                            null, tint = Ui.TextMid, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(if (query.isNotBlank()) "No matching dials" else if (filter == GalleryFilter.SAVED) "No saved dials" else "No dials in this collection",
                            color = Ui.TextHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (query.isNotBlank()) "Try another name or collection." else "Tap a heart to save a dial.",
                            color = Ui.TextMid, fontSize = 13.sp)
                    }
                }
            } else if (filter == GalleryFilter.ALL && query.isBlank()) {
                for (section in listOf("Featured", "Analog", "Digital", "Hybrid", "Word")) {
                    val group = filtered.filter { sectionOf(it) == section }
                    if (group.isEmpty()) continue
                    item("heading:$section") { SectionLabel(section, group.size.toString()) }
                    dialRows(section, group, selected, favs, settings, onPick, onFav, onDelete)
                }
            } else {
                item("results") { SectionLabel(if (query.isBlank()) filter.label else "Search results", filtered.size.toString()) }
                dialRows("results", filtered, selected, favs, settings, onPick, onFav, onDelete)
            }
            if (!widgetPlaced && !canPin) {
                item("pin-tip") { Text("Long-press your home screen → Widgets → Dial.", color = Ui.TextMid, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun BottomNav(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(32.dp)).background(Ui.NavBg).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for (t in Tab.entries) {
            val on = t == current
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(27.dp))
                    .background(if (on) Ui.Gold else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(t) })
                    .heightIn(min = 54.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(t.icon, null, tint = if (on) Ui.AccentOn else Ui.TextMid, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(3.dp))
                Text(t.label, color = if (on) Ui.AccentOn else Ui.TextMid, fontSize = 12.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

// ───────────────────────── app root ─────────────────────────

@Composable
private fun DialApp(resumeTick: Int) {
    val ctx = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    var tab by rememberSaveable { mutableStateOf(Tab.GALLERY) }
    val tabState = rememberSaveableStateHolder()
    val selected = remember(refresh, resumeTick) { DialPrefs.selectedId(ctx) }
    val ordered = remember(refresh, resumeTick) { DialPrefs.ordered(ctx) }
    val favs = remember(refresh, resumeTick) { DialPrefs.favorites(ctx) }
    val settings = remember(refresh, resumeTick) { DialWeather.enrich(ctx, DialPrefs.settings(ctx)) }

    LaunchedEffect(Unit) {
        DialWeather.refreshIfStale(ctx)
    }

    val updateScope = rememberCoroutineScope()
    LaunchedEffect(refresh, resumeTick) { Ui.theme = DialPrefs.appTheme(ctx) }

    BackHandler(enabled = tab != Tab.GALLERY) {
        tab = Tab.GALLERY
        refresh++
    }

    var update by remember { mutableStateOf<UpdateCheck.Release?>(null) }
    var updateProgress by remember { mutableStateOf(-1) }
    var updateError by remember { mutableStateOf(false) }
    var updateJob by remember { mutableStateOf<Job?>(null) }
    // Updates (v3.15): notifications + beta toggles live in Settings.
    var updateNotifOn by remember {
        mutableStateOf(DialPrefs.getSetting(ctx, DialPrefs.KEY_UPDATE_NOTIF, false))
    }
    var betaUpdates by remember {
        mutableStateOf(DialPrefs.getSetting(ctx, DialPrefs.KEY_UPDATE_BETA, false))
    }
    var checking by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            updateNotifOn = true
            DialPrefs.setSetting(ctx, DialPrefs.KEY_UPDATE_NOTIF, true)
            UpdateNotifier.setEnabled(ctx, true)
        }
    }

    fun onUpdateNotif(on: Boolean) {
        if (!on) {
            updateNotifOn = false
            DialPrefs.setSetting(ctx, DialPrefs.KEY_UPDATE_NOTIF, false)
            UpdateNotifier.setEnabled(ctx, false)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            updateNotifOn = true
            DialPrefs.setSetting(ctx, DialPrefs.KEY_UPDATE_NOTIF, true)
            UpdateNotifier.setEnabled(ctx, true)
        }
    }

    fun checkForUpdates() {
        if (checking) return
        checking = true
        updateScope.launch {
            val rel = UpdateCheck.check(
                ctx,
                DialPrefs.getSetting(ctx, DialPrefs.KEY_UPDATE_BETA, false)
            )
            checking = false
            if (rel != null) update = rel
            else Toast.makeText(ctx, "No update found. If offline, try again later.", Toast.LENGTH_LONG).show()
        }
    }

    var pendingDelete by remember { mutableStateOf<Dial?>(null) }
    LaunchedEffect(Unit) {
        val rel = UpdateCheck.check(
            ctx,
            DialPrefs.getSetting(ctx, DialPrefs.KEY_UPDATE_BETA, false)
        )
        if (rel != null && DialPrefs.hiddenUpdateVersion(ctx) != rel.version) update = rel
    }

    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryOk = remember(refresh, resumeTick) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val exactOk = remember(refresh, resumeTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
    }

    AppBackdrop {
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                Tab.GALLERY -> tabState.SaveableStateProvider(Tab.GALLERY.name) { GalleryScreen(
                    ordered = ordered,
                    selected = selected,
                    favs = favs,
                    settings = settings,
                    needsPermission = !batteryOk || !exactOk,
                    resumeTick = resumeTick,
                    onPick = { dial ->
                        if (selected != dial.id) {
                            DialPrefs.select(ctx, dial.id)
                            DialWidgetProvider.refreshAllAsync(ctx)
                            refresh++
                        }
                    },
                    onFav = { dial ->
                        DialPrefs.toggleFav(ctx, dial.id)
                        refresh++
                    },
                    onDelete = { dial -> pendingDelete = dial },
                    onOpenStudio = { tab = Tab.STUDIO },
                    onOpenSettings = { tab = Tab.SETTINGS }
                ) }
                Tab.STUDIO -> Box(Modifier.fillMaxSize()) {
                    StudioScreen(onBack = {
                        tab = Tab.GALLERY
                        refresh++
                    })
                }
                Tab.SETTINGS -> tabState.SaveableStateProvider(Tab.SETTINGS.name) { SettingsScreen(
                    settings = settings,
                    appTheme = Ui.theme,
                    batteryOk = batteryOk,
                    exactOk = exactOk,
                    updateNotifOn = updateNotifOn,
                    onUpdateNotif = ::onUpdateNotif,
                    betaUpdates = betaUpdates,
                    onBetaUpdates = {
                        betaUpdates = it
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_UPDATE_BETA, it)
                    },
                    checking = checking,
                    onCheckForUpdates = ::checkForUpdates,
                    onChanged = {
                        DialWidgetProvider.refreshAllAsync(ctx)
                        refresh++
                    }
                ) }
            }

            }
            // Studio is full-screen: no app bottom nav (back arrow exits),
            // so Apply sits at the very bottom with room to scroll clear.
            if (tab != Tab.STUDIO) {
                BottomNav(
                    current = tab,
                    onSelect = { if (tab != it) { tab = it; refresh++ } },
                    modifier = Modifier
                )
            }

            }
            if (update != null) {
                val release = update!!
                UpdateDialog(
                    release = release,
                    progress = updateProgress,
                    error = updateError,
                    onHide = {
                        DialPrefs.hideUpdate(ctx, release.version)
                        update = null
                    },
                    onUpdate = {
                        updateError = false
                        updateProgress = 0
                        updateJob?.cancel()
                        updateJob = updateScope.launch {
                            val file = UpdateCheck.download(ctx, release.apkUrl) { p -> updateProgress = p }
                            if (file != null) {
                                updateProgress = -1
                                if (UpdateCheck.install(ctx, file)) {
                                    update = null
                                } else {
                                    updateError = true
                                }
                            } else {
                                updateProgress = -1
                                updateError = true
                            }
                        }
                    },
                    onDismiss = {
                        updateJob?.cancel()
                        updateJob = null
                        updateProgress = -1
                        update = null
                    }
                )
            }
            pendingDelete?.let { target ->
                Dialog(onDismissRequest = { pendingDelete = null }) {
                    Box(
                        Modifier.fillMaxWidth()
                            .glassPanel(24.dp, fallbackBg = Ui.SurfaceHi)
                            .padding(24.dp)
                    ) {
                        Column {
                            Text("Delete \"${target.name}\"?", color = Ui.TextHi, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text("This removes the custom dial.", color = Ui.TextMid, fontSize = 13.sp)
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                PillButton("Cancel", onClick = { pendingDelete = null }, filled = false)
                                Spacer(Modifier.width(10.dp))
                                PillButton("Delete", onClick = {
                                    DialPrefs.deleteCustom(ctx, target.id)
                                    DialWidgetProvider.refreshAllAsync(ctx)
                                    refresh++
                                    pendingDelete = null
                                }, filled = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateDialog(
    release: UpdateCheck.Release,
    progress: Int,
    error: Boolean,
    onHide: () -> Unit,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier.fillMaxWidth()
                .glassPanel(28.dp, fallbackBg = Ui.SurfaceHi)
                .padding(24.dp)
        ) {
            Column {
                Text("Update available", color = Ui.TextHi, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Version ${release.version}", color = Ui.Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                for (note in release.notes) {
                    Row {
                        Text("• ", color = Ui.TextMid, fontSize = 13.sp)
                        Text(note, color = Ui.TextHi, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (progress >= 0) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Ui.Gold,
                        trackColor = Ui.Hairline
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Downloading… $progress%", color = Ui.TextMid, fontSize = 12.sp)
                }
                if (error) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Couldn't complete the update — check your connection, or allow installing apps from this source, then try again.",
                        color = Ui.Danger, fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    PillButton("Hide", onClick = onHide, filled = false)
                    Spacer(Modifier.width(10.dp))
                    PillButton(
                        if (progress >= 0) "Downloading…" else "Update",
                        onClick = onUpdate,
                        enabled = progress < 0
                    )
                }
            }
        }
    }
}

// ───────────────────────── settings ─────────────────────────

@Composable
private fun SettingsScreen(
    settings: DialSettings,
    appTheme: AppTheme,
    batteryOk: Boolean,
    exactOk: Boolean,
    updateNotifOn: Boolean,
    onUpdateNotif: (Boolean) -> Unit,
    betaUpdates: Boolean,
    onBetaUpdates: (Boolean) -> Unit,
    checking: Boolean,
    onCheckForUpdates: () -> Unit,
    onChanged: () -> Unit
) {
    val ctx = LocalContext.current
    var weatherLoc by remember { mutableStateOf(DialWeather.locationLabel(ctx)) }
    val useDeviceLocation: () -> Unit = {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val loc = try {
            lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        } catch (_: SecurityException) {
            null
        }
        if (loc != null) {
            DialWeather.setLocation(ctx, loc.latitude, loc.longitude, true)
            DialWeather.refreshIfStale(ctx, force = true)
            weatherLoc = DialWeather.locationLabel(ctx)
            onChanged()
        } else {
            Toast.makeText(ctx, "No recent location available. Turn on location and try again.", Toast.LENGTH_LONG).show()
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) useDeviceLocation()
    }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 16.dp, bottom = 20.dp)
    ) {
        ScreenTitle("Settings", "Preferences for your app and widgets.")

        Spacer(Modifier.height(12.dp))
        SettingsGroup("Appearance", "Choose an interface theme", initiallyExpanded = true) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    AppTheme.entries.forEachIndexed { i, t ->
                        if (i > 0) HairlineDivider()
                        val previewPalette = Ui.paletteFor(t)
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = appTheme == t, role = Role.RadioButton) {
                                    DialPrefs.setAppTheme(ctx, t)
                                    Ui.theme = t
                                    onChanged()
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(previewPalette.bg)
                                    .border(1.dp, previewPalette.accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(previewPalette.accent))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.label, color = Ui.TextHi, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(t.blurb, color = Ui.TextMid, fontSize = 11.5.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier.size(20.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, if (appTheme == t) Ui.Gold else Ui.TextLow, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (appTheme == t) Box(Modifier.size(10.dp).clip(CircleShape).background(Ui.Gold))
                            }
                        }
                    }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Watch finish", "Crystal, shadow, strap and dial details", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    ToggleRow("Sapphire crystal shine", "Subtle AR dome glint on watch faces", settings.glass) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_GLASS, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Case drop shadow", "Soft depth shadow onto your wallpaper", settings.shadow) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_SHADOW, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Watch strap", "Stitched leather / NATO strap above and below", settings.strap) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_STRAP, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Date aperture", "Show the date window on analog & chrono dials", settings.dateWindow) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_DATEWIN, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Minute track", "Precision tick ring around analog dials", settings.minuteTrack) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_TICKS, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Brand mark", "Show the small dial signature", settings.brand) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_BRAND, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Responsive widget layout", "Fill resized launcher bounds (off = square watch)", settings.responsive) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_RESPONSIVE, it); onChanged()
                    }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Case shape", "Choose the watch silhouette", initiallyExpanded = false) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CaseShape.values().forEach { s ->
                    ChipPill(s.label, settings.shape == s) { DialPrefs.setShape(ctx, s); onChanged() }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Time & motion", "Time format and second hand", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    ToggleRow("24-hour time", "Digital dials show 21:47 instead of 09:47 PM", settings.hour24) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_HOUR24, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow(
                        "Live second hand",
                        "Ticks every second on analog, chrono & slats widgets",
                        settings.secondHand
                    ) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_SECOND, it)
                        if (it && !batteryOk) {
                            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${ctx.packageName}")
                            }
                            try { ctx.startActivity(i) } catch (_: Exception) {
                                Toast.makeText(ctx, "Open this permission in system settings.", Toast.LENGTH_LONG).show()
                            }
                        }
                        onChanged()
                    }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Weather & battery", "Complications and location", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    ToggleRow("Weather line", "Temperature & condition on digital and Noir 24", settings.showWeather) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_SHOW_WEATHER, it); onChanged()
                    }
                    HairlineDivider()
                    ToggleRow("Battery %", "Current battery level under digital clocks", settings.showBattery) {
                        DialPrefs.setSetting(ctx, DialPrefs.KEY_SHOW_BATTERY, it); onChanged()
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SurfaceCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = Ui.Gold, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Location: $weatherLoc", color = Ui.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Weather by Open-Meteo. Refreshes after 30 minutes; old readings expire.",
                        color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Use my location", onClick = {
                            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                                useDeviceLocation()
                            } else {
                                locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        })
                        if (DialWeather.isDeviceLocation(ctx)) {
                            PillButton("Vadodara", filled = false, onClick = {
                                DialWeather.resetToVadodara(ctx)
                                DialWeather.refreshIfStale(ctx, force = true)
                                weatherLoc = DialWeather.locationLabel(ctx)
                                onChanged()
                            })
                        }
                    }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Background ticking", "Battery and alarm permissions", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape)
                                .background(if (batteryOk && exactOk) Ui.Good else Ui.Warn)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (batteryOk && exactOk) "Unrestricted battery and exact alarms are active."
                            else "These permissions improve background ticking reliability.",
                            color = Ui.TextMid, fontSize = 13.sp, lineHeight = 18.sp
                        )
                    }
                    if (!batteryOk) {
                        Spacer(Modifier.height(12.dp))
                        PillButton(
                            "Allow unrestricted battery",
                            onClick = {
                                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${ctx.packageName}")
                                }
                                try { ctx.startActivity(i) } catch (_: Exception) {
                                Toast.makeText(ctx, "Open this permission in system settings.", Toast.LENGTH_LONG).show()
                            }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!exactOk) {
                        Spacer(Modifier.height(8.dp))
                        PillButton(
                            "Allow exact alarms",
                            onClick = {
                                val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.parse("package:${ctx.packageName}")
                                }
                                try { ctx.startActivity(i) } catch (_: Exception) {
                                Toast.makeText(ctx, "Open this permission in system settings.", Toast.LENGTH_LONG).show()
                            }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("Updates", "Version and release preferences", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Column {
                    Text(
                        "Dial ${appVersion(ctx)}",
                        color = Ui.TextHi, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(12.dp))
                    PillButton(
                        if (checking) "Checking…" else "Check for updates",
                        onClick = onCheckForUpdates,
                        enabled = !checking,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    ToggleRow(
                        "Update notifications",
                        "Get told when a new version is out",
                        updateNotifOn,
                        onUpdateNotif
                    )
                    HairlineDivider()
                    ToggleRow(
                        "Beta updates",
                        "Get new versions early, before they're stable",
                        betaUpdates,
                        onBetaUpdates
                    )
                }
            }

        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup("About Dial", "Developer and community", initiallyExpanded = false) {
            SurfaceCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Column {
                    Text("Dial ${appVersion(ctx)}", color = Ui.TextHi, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tapping the home-screen widget opens Dial. Your chosen dial stays locked until you change it.",
                        color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    PillButton(
                        "Join our Telegram group",
                        onClick = {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/bhaveshapps"))
                            )
                        },
                        filled = false
                    )
                    Spacer(Modifier.height(12.dp))
                    PillButton(
                        "Email the developer",
                        onClick = {
                            ctx.startActivity(
                                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:nsutharbhavesh@gmail.com"))
                            )
                        },
                        filled = false
                    )
                    Spacer(Modifier.height(12.dp))
                    PillButton(
                        "GitHub",
                        onClick = {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Bhavesh-suthar-1-1-1"))
                            )
                        },
                        filled = false
                    )
                }
            }
        }
    }
}

/** Compact preference categories. All existing controls remain available on expansion. */
@Composable
private fun SettingsGroup(
    title: String,
    description: String,
    initiallyExpanded: Boolean,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(Ui.Surface)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(9.dp).clip(CircleShape)
                .background(if (expanded) Ui.Gold else Ui.TextLow))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Ui.TextHi, fontSize = 18.sp,
                    fontFamily = DialDisplayFont(), fontWeight = FontWeight.Bold)
                Text(description, color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Spacer(Modifier.width(10.dp))
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = Ui.Gold)
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                HairlineDivider()
                content()
            }
        }
    }
}
