package com.app.dialclock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AppTheme(val key: String, val label: String, val blurb: String) {
    CLASSIC("classic", "Electric", "Ink black, acid lime and violet."),
    LIQUID_GLASS("liquid_glass", "Liquid Glass", "Refractive frosted panels, icy cyan accent."),
    MATERIAL3("material3", "Material You", "Tonal charcoal surfaces, soft lavender accent.");

    companion object {
        fun fromKey(key: String?): AppTheme =
            entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

internal data class Palette(
    val bg: Color,
    val surface: Color,
    val surfaceHi: Color,
    val hairline: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentOn: Color,
    val textHi: Color,
    val textMid: Color,
    val textLow: Color,
    val good: Color,
    val warn: Color,
    val danger: Color,
    val glowWarm: Color,
    val glowCool: Color,
    val cornerCard: Dp,
    val navBg: Color,
    val stageTop: Color,
    val stageBottom: Color,
    val glowExtra: Color? = null
)

// Keep the legacy preference key "classic": existing installs upgrade in place.
private val ClassicPalette = Palette(
    bg = Color(0xFF121116),
    surface = Color(0xFF211F28),
    surfaceHi = Color(0xFF302C39),
    hairline = Color(0xFF413C4B),
    accent = Color(0xFFD6FA66),
    accentSoft = Color(0xFFD6FA66).copy(alpha = 0.14f),
    accentOn = Color(0xFF202810),
    textHi = Color(0xFFF9F6FF),
    textMid = Color(0xFFC4BFCF),
    textLow = Color(0xFFA8A2B6),
    good = Color(0xFF9EE6AF),
    warn = Color(0xFFFFBE82),
    danger = Color(0xFFFF8D9F),
    glowWarm = Color(0xFF392846).copy(alpha = 0.32f),
    glowCool = Color(0xFF1E263E).copy(alpha = 0.32f),
    cornerCard = 26.dp,
    navBg = Color(0xFF24212B),
    stageTop = Color(0xFF393149),
    stageBottom = Color(0xFF22202B)
)

private val LiquidGlassPalette = Palette(
    bg = Color(0xFF080D14),
    surface = Color.White.copy(alpha = 0.10f),
    surfaceHi = Color.White.copy(alpha = 0.15f),
    hairline = Color.White.copy(alpha = 0.22f),
    accent = Color(0xFF8BE0FF),
    accentSoft = Color(0xFF8BE0FF).copy(alpha = 0.18f),
    accentOn = Color(0xFF05202C),
    textHi = Color(0xFFF3F8FC),
    textMid = Color(0xFFBAC8D4),
    textLow = Color(0xFF9DB0C2),
    good = Color(0xFF6FE3A5),
    warn = Color(0xFFFFC46B),
    danger = Color(0xFFFF8A7A),
    glowWarm = Color(0xFF2B6B8C).copy(alpha = 0.80f),
    glowCool = Color(0xFF47378A).copy(alpha = 0.80f),
    cornerCard = 24.dp,
    navBg = Color.White.copy(alpha = 0.09f),
    stageTop = Color.White.copy(alpha = 0.13f),
    stageBottom = Color.White.copy(alpha = 0.05f),
    glowExtra = Color(0xFF7FD4FF).copy(alpha = 0.52f)
)

private val Material3Palette = Palette(
    bg = Color(0xFF121116),
    surface = Color(0xFF1E1C24),
    surfaceHi = Color(0xFF282531),
    hairline = Color.White.copy(alpha = 0.095f),
    accent = Color(0xFFD0BCFF),
    accentSoft = Color(0xFFD0BCFF).copy(alpha = 0.16f),
    accentOn = Color(0xFF381E72),
    textHi = Color(0xFFE9E3EE),
    textMid = Color(0xFFC8C2CF),
    textLow = Color(0xFFA39DAE),
    good = Color(0xFF6FD598),
    warn = Color(0xFFFFB874),
    danger = Color(0xFFFFB4AB),
    glowWarm = Color(0xFF2E2442).copy(alpha = 0.72f),
    glowCool = Color(0xFF1A2842).copy(alpha = 0.72f),
    cornerCard = 18.dp,
    navBg = Color(0xFF201E27).copy(alpha = 0.96f),
    stageTop = Color(0xFF292633),
    stageBottom = Color(0xFF1C1A22)
)

object Ui {
    var theme by mutableStateOf(AppTheme.CLASSIC)

    private val palette: Palette
        get() = paletteFor(theme)

    internal fun paletteFor(theme: AppTheme): Palette = when (theme) {
        AppTheme.CLASSIC -> ClassicPalette
        AppTheme.LIQUID_GLASS -> LiquidGlassPalette
        AppTheme.MATERIAL3 -> Material3Palette
    }

    val Bg: Color get() = palette.bg
    val Surface: Color get() = palette.surface
    val SurfaceHi: Color get() = palette.surfaceHi
    val Hairline: Color get() = palette.hairline
    val Gold: Color get() = palette.accent
    val GoldSoft: Color get() = palette.accentSoft
    val AccentOn: Color get() = palette.accentOn
    val TextHi: Color get() = palette.textHi
    val TextMid: Color get() = palette.textMid
    val TextLow: Color get() = palette.textLow
    val Good: Color get() = palette.good
    val Warn: Color get() = palette.warn
    val Danger: Color get() = palette.danger
    val GlowWarm: Color get() = palette.glowWarm
    val GlowCool: Color get() = palette.glowCool
    val GlowExtra: Color? get() = palette.glowExtra
    val CornerCard: Dp get() = palette.cornerCard
    val NavBg: Color get() = palette.navBg
    val StageTop: Color get() = palette.stageTop
    val StageBottom: Color get() = palette.stageBottom
}

@Composable
fun AppBackdrop(content: @Composable BoxScope.() -> Unit) {
    GlassAppBackdrop(content)
}

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    corner: Dp = Ui.CornerCard,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var m = if (Ui.theme == AppTheme.CLASSIC) {
        modifier.clip(RoundedCornerShape(corner))
            .background(if (selected) Ui.GoldSoft else Ui.Surface)
            .then(if (selected) Modifier.border(1.5.dp, Ui.Gold, RoundedCornerShape(corner)) else Modifier)
    } else modifier.glassPanel(corner, selected)
    if (onClick != null) m = m.clickable { onClick() }
    Box(m.padding(padding)) { content() }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val shape = RoundedCornerShape(50)
    val fg = if (!enabled) Ui.TextLow else if (filled) Ui.AccentOn else Ui.TextHi
    val base = if (filled) {
        modifier.clip(shape)
            .background(if (!enabled) Color.White.copy(alpha = 0.06f) else Ui.Gold)
    } else {
        modifier.clip(shape).background(Ui.SurfaceHi)
    }
    Row(
        base
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ChipPill(
    label: String,
    selected: Boolean,
    fontFamily: FontFamily = FontFamily.Default,
    onClick: () -> Unit
) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Ui.Gold else Ui.SurfaceHi)
            .heightIn(min = 44.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            label,
            color = if (selected) Ui.AccentOn else Ui.TextHi,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = fontFamily,
            maxLines = 1
        )
    }
}

@Composable
fun TagLabel(text: String, color: Color = Ui.Gold) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(0.75.dp, color.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text, color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Text(title, color = Ui.TextHi, fontSize = 38.sp, fontFamily = DialDisplayFont(), fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp)
    if (subtitle != null) {
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = Ui.TextMid, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
fun SectionLabel(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            color = Ui.TextHi, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = DialDisplayFont(),
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Text(trailing, color = Ui.TextMid, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
fun ToggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ui.TextHi, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(14.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ui.AccentOn,
                checkedTrackColor = Ui.Gold,
                uncheckedThumbColor = Ui.TextMid,
                uncheckedTrackColor = Color.White.copy(alpha = 0.10f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
fun RadioRow(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ui.TextHi, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = Ui.TextMid, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(14.dp))
        Box(
            Modifier.size(22.dp)
                .clip(CircleShape)
                .border(2.dp, if (selected) Ui.Gold else Ui.TextLow, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(Modifier.size(11.dp).clip(CircleShape).background(Ui.Gold))
            }
        }
    }
}

@Composable
fun HairlineDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ui.Hairline.copy(alpha = 0.55f)))
}

@Composable
fun SwatchDot(color: Color, selected: Boolean, label: String = "Color swatch", onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(36.dp)
                .clip(CircleShape)
                .background(color)
                .border(if (selected) 2.5.dp else 1.dp, if (selected) Ui.Gold else Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                val lum = (0.299f * color.red + 0.587f * color.green + 0.114f * color.blue)
                Icon(
                    Icons.Rounded.Check, contentDescription = null,
                    tint = if (lum > 0.55f) Color.Black else Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/** Use an existing bundled font, without changing any watch-face font preferences. */
@Composable
internal fun DialDisplayFont(): FontFamily = remember {
    BundledFonts.typeface("bundled:outfit")?.let { FontFamily(it) } ?: FontFamily.Default
}

/** A low-cost, responsive stage behind the real rendered clock, not a mock clock.
 * The fine ring echoes a dial's radial geometry and stays behind interactive content.
 */
@Composable
internal fun DialStage(
    modifier: Modifier = Modifier,
    tone: Int = 0,
    selected: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val tint = when ((tone % 4 + 4) % 4) {
        0 -> Color(0xFF9576F2)
        1 -> Color(0xFFEF927A)
        2 -> Color(0xFF74BCB3)
        else -> Color(0xFFD3B773)
    }
    val stageColor = lerp(Ui.StageTop, if (selected) Ui.Gold else tint, if (selected) .18f else .15f)
    val strokeColor = if (selected) Ui.Gold else Ui.TextHi
    Box(
        modifier.clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(stageColor, Ui.StageBottom))),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * .39f
            drawCircle(strokeColor.copy(alpha = .13f), r, style = Stroke(1.dp.toPx()))
            drawCircle(strokeColor.copy(alpha = .07f), r * 1.15f, style = Stroke(1.dp.toPx()))
            drawCircle(strokeColor.copy(alpha = .32f), 2.dp.toPx(),
                center = Offset(center.x + r, center.y))
        }
        content()
    }
}
