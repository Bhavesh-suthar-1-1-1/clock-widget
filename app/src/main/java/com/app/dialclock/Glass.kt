package com.app.dialclock

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

val BackdropGlowWarmCenter = Offset(120f, 80f)
const val BackdropGlowWarmRadius = 900f
val BackdropGlowCoolCenter = Offset(1000f, 1900f)
const val BackdropGlowCoolRadius = 1100f
val BackdropGlowGlassCenter = Offset(540f, -120f)
const val BackdropGlowGlassRadius = 760f

object GlassState {
    const val SCALE = 0.5f

    var bitmap by mutableStateOf<Bitmap?>(null)
        private set

    private var builtKey: String? = null
    private val rebuildMutex = Mutex()

    internal suspend fun rebuild(size: IntSize, palette: Palette) {
        if (size.width <= 0 || size.height <= 0) return
        val key = "${size.width}x${size.height}:${palette.bg.value}"
        if (key == builtKey && bitmap != null) return
        rebuildMutex.withLock {
            if (key == builtKey && bitmap != null) return
            val bmp = withContext(Dispatchers.Default) { buildBitmap(size, palette) }
            bitmap = bmp
            builtKey = key
        }
    }

    private fun buildBitmap(size: IntSize, palette: Palette): Bitmap {
        val w = (size.width * SCALE).toInt().coerceAtLeast(2)
        val h = (size.height * SCALE).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(palette.bg.toArgb())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        fun glow(center: Offset, radius: Float, color: Color) {
            val g = RadialGradient(
                center.x * SCALE, center.y * SCALE, radius * SCALE,
                intArrayOf(color.toArgb(), Color.Transparent.toArgb()),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            paint.shader = g
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        glow(BackdropGlowWarmCenter, BackdropGlowWarmRadius, palette.glowWarm)
        glow(BackdropGlowCoolCenter, BackdropGlowCoolRadius, palette.glowCool)
        palette.glowExtra?.let { glow(BackdropGlowGlassCenter, BackdropGlowGlassRadius, it) }
        return boxBlur(bmp, radius = 6, passes = 2)
    }
}

private fun boxBlur(src: Bitmap, radius: Int, passes: Int): Bitmap {
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val tmp = IntArray(w * h)
    repeat(passes) {
        blurPass(pixels, tmp, w, h, radius, horizontal = true)
        blurPass(tmp, pixels, w, h, radius, horizontal = false)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    if (out !== src && !src.isRecycled) src.recycle()
    return out
}

private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val div = 2 * r + 1
    if (horizontal) {
        for (y in 0 until h) {
            var a = 0; var rr = 0; var g = 0; var b = 0
            val row = y * w
            for (x in -r..r) {
                val p = src[row + x.coerceIn(0, w - 1)]
                a += p ushr 24; rr += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (((a + div / 2) / div) shl 24) or (((rr + div / 2) / div) shl 16) or (((g + div / 2) / div) shl 8) or ((b + div / 2) / div)
                val xOut = (x - r).coerceIn(0, w - 1)
                val xIn = (x + r + 1).coerceIn(0, w - 1)
                val pOut = src[row + xOut]; val pIn = src[row + xIn]
                a += (pIn ushr 24) - (pOut ushr 24)
                rr += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                g += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                b += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    } else {
        for (x in 0 until w) {
            var a = 0; var rr = 0; var g = 0; var b = 0
            for (y in -r..r) {
                val p = src[y.coerceIn(0, h - 1) * w + x]
                a += p ushr 24; rr += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (((a + div / 2) / div) shl 24) or (((rr + div / 2) / div) shl 16) or (((g + div / 2) / div) shl 8) or ((b + div / 2) / div)
                val yOut = (y - r).coerceIn(0, h - 1)
                val yIn = (y + r + 1).coerceIn(0, h - 1)
                val pOut = src[yOut * w + x]; val pIn = src[yIn * w + x]
                a += (pIn ushr 24) - (pOut ushr 24)
                rr += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                g += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                b += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }
}

private const val LIQUID_GLSL = """
    uniform shader uBackdrop;
    uniform vec2 uResolution;
    uniform vec2 uOffset;
    uniform float uBitmapScale;
    uniform float uRadius;
    uniform float uRefract;
    uniform float uTint;
    uniform vec4 uTintColor;

    float sdRoundBox(vec2 p, vec2 b, float r) {
        vec2 q = abs(p) - b + r;
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }

    half4 main(vec2 fragCoord) {
        vec2 halfRes = uResolution * 0.5;
        float sd = sdRoundBox(fragCoord - halfRes, halfRes, uRadius);
        float edgeDist = -sd;

        float rim = 1.0 - smoothstep(0.0, 90.0, edgeDist);
        vec2 toCentre = fragCoord - halfRes;
        float distC = length(toCentre);
        vec2 dir = toCentre / max(distC, 0.001);
        float centreFade = smoothstep(0.0, 50.0, distC);
        vec2 disp = dir * rim * centreFade * uRefract;

        vec2 base = (fragCoord + uOffset + disp) * uBitmapScale;
        vec2 fringe = dir * 1.6 * uBitmapScale;
        half4 sR = uBackdrop.eval(base + fringe);
        half4 sG = uBackdrop.eval(base);
        half4 sB = uBackdrop.eval(base - fringe);
        half4 bg = half4(sR.r, sG.g, sB.b, 1.0);

        half4 t1 = uBackdrop.eval(base + vec2(2.5, 1.5));
        half4 t2 = uBackdrop.eval(base - vec2(2.5, 1.5));
        bg = (bg + (t1 + t2) * 0.5) * 0.5;

        half4 col = mix(bg, half4(uTintColor.rgb, 1.0), uTint);

        float rimLight = 1.0 - smoothstep(0.0, 2.5, edgeDist);
        float topSheen = (1.0 - smoothstep(0.0, 30.0, fragCoord.y)) * 0.10;
        float leftSheen = (1.0 - smoothstep(0.0, 30.0, fragCoord.x)) * 0.05;
        float botShade = (1.0 - smoothstep(0.0, 34.0, uResolution.y - fragCoord.y)) * 0.07;
        col.rgb += half3(rimLight * 0.42 + topSheen + leftSheen);
        col.rgb -= half3(botShade);
        return col;
    }
"""

@Composable
private fun rememberLiquidShader(): RuntimeShader? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return remember {
        try {
            RuntimeShader(LIQUID_GLSL)
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun Modifier.glassPanel(
    corner: Dp,
    selected: Boolean = false,
    overlay: Color = Color.Transparent,
    fallbackBg: Color = Ui.Surface,
    fallbackBorder: Color = if (selected) Ui.Gold else Ui.Hairline,
    fallbackBorderWidth: Dp = if (selected) 1.5.dp else 1.dp
): Modifier {
    val shape = RoundedCornerShape(corner)
    if (Ui.theme != AppTheme.LIQUID_GLASS) {
        return clip(shape)
            .background(fallbackBg)
            .border(BorderStroke(fallbackBorderWidth, fallbackBorder), shape)
    }

    val shader = rememberLiquidShader()
    val bitmap = GlassState.bitmap
    val bitmapShader = remember(bitmap) {
        bitmap?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    }
    if (shader == null || bitmap == null || bitmapShader == null) {
        return clip(shape)
            .background(fallbackBg)
            .border(BorderStroke(fallbackBorderWidth, fallbackBorder), shape)
    }

    var offset by remember { mutableStateOf(Offset.Zero) }
    val shaderBrush = remember(shader) { ShaderBrush(shader) }
    return clip(shape)
        .onGloballyPositioned { offset = it.positionInRoot() }
        .drawWithContent {
            val radiusPx = corner.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            shader.setFloatUniform("uResolution", size.width, size.height)
            shader.setFloatUniform("uOffset", offset.x, offset.y)
            shader.setFloatUniform("uBitmapScale", GlassState.SCALE)
            shader.setFloatUniform("uRadius", radiusPx)
            shader.setFloatUniform("uRefract", 12f)
            shader.setFloatUniform("uTint", 0.10f)
            shader.setFloatUniform("uTintColor", 0.94f, 0.97f, 1.0f, 1.0f)
            shader.setInputShader("uBackdrop", bitmapShader)
            try {
                drawRect(brush = shaderBrush, size = size)
            } catch (_: Exception) {
                drawRect(color = fallbackBg, size = size)
            }
            if (overlay.alpha > 0f) drawRect(color = overlay, size = size)
            drawContent()
        }
        .border(BorderStroke(fallbackBorderWidth, if (selected) Ui.Gold else Ui.Hairline), shape)
}

@Composable
fun GlassAppBackdrop(content: @Composable BoxScope.() -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val theme = Ui.theme
    val glowExtra = Ui.GlowExtra
    LaunchedEffect(size, theme) {
        if (theme == AppTheme.LIQUID_GLASS && size.width > 0) {
            GlassState.rebuild(size, Ui.paletteFor(theme))
        }
    }
    Box(
        Modifier.fillMaxSize()
            .background(Ui.Bg)
            .background(
                Brush.radialGradient(
                    colors = listOf(Ui.GlowWarm, Color.Transparent),
                    center = BackdropGlowWarmCenter,
                    radius = BackdropGlowWarmRadius
                )
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(Ui.GlowCool, Color.Transparent),
                    center = BackdropGlowCoolCenter,
                    radius = BackdropGlowCoolRadius
                )
            )
            .then(
                if (glowExtra != null) Modifier.background(
                    Brush.radialGradient(
                        colors = listOf(glowExtra, Color.Transparent),
                        center = BackdropGlowGlassCenter,
                        radius = BackdropGlowGlassRadius
                    )
                ) else Modifier
            )
            .onSizeChanged { size = it }
    ) { content() }
}
