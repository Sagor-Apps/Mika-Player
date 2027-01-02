package dev.sagor.mika.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.RectF
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sagor.mika.model.MorphismRole
import dev.sagor.mika.model.MorphismStyle
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.LocalMikaMorphismStyle
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide cache of native Android Paints with BlurMaskFilters keyed by rounded blur radius px.
 * Avoids allocating native Paint/BlurMaskFilter objects during scroll or recomposition.
 */
private object MorphismPaintCache {
    private val blurPaints = ConcurrentHashMap<Int, AndroidPaint>()
    private val reusableRect = ThreadLocal.withInitial { RectF() }

    fun getShadowPaint(blurPx: Float, argb: Int): AndroidPaint {
        val bucket = blurPx.toInt().coerceIn(2, 64)
        val paint = blurPaints.getOrPut(bucket) {
            AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
                maskFilter = BlurMaskFilter(bucket.toFloat(), BlurMaskFilter.Blur.NORMAL)
            }
        }
        paint.color = argb
        return paint
    }

    fun rect(): RectF = reusableRect.get() ?: RectF()
}

@Immutable
data class ResolvedMorphismSpec(
    val style: MorphismStyle,
    val role: MorphismRole,
    val fillBrush: Brush,
    val borderBrush: Brush?,
    val borderWidth: Dp,
    val outerShadowDark: Color = Color.Transparent,
    val outerShadowLight: Color = Color.Transparent,
    val outerShadowAlt: Color = Color.Transparent,
    val insetShadowDark: Color = Color.Transparent,
    val insetShadowLight: Color = Color.Transparent,
    val shadowShiftPx: Float = 0f,
    val shadowBlurPx: Float = 0f,
    val blurUnderlayRadius: Dp = 0.dp,
    val usesRealBlurUnderlay: Boolean = false
)

/**
 * Resolves and caches a [ResolvedMorphismSpec] for the given style, role, and theme colors.
 */
@Composable
fun rememberMorphismSpec(
    style: MorphismStyle = LocalMikaMorphismStyle.current,
    role: MorphismRole = MorphismRole.LargeSurface,
    tintColor: Color? = null,
    tintStrength: Float = 0.09f,
    elevationDp: Dp = 7.dp,
    frostedAlpha: Float = 1f,
    borderWidthOverride: Dp? = null
): ResolvedMorphismSpec {
    val mikaColors = LocalMikaColors.current
    val scheme = MaterialTheme.colorScheme
    val isDark = mikaColors.isDark
    val usePitchBlack = mikaColors.usePitchBlack
    val bgColor = scheme.background
    val cardColor = scheme.surfaceContainerLow
    val elevatedColor = scheme.surfaceContainerHigh
    val glassBase = mikaColors.glassSurface
    val accent = tintColor ?: scheme.primary
    val secondary = mikaColors.accentSecondary
    val outline = scheme.outlineVariant
    val density = LocalDensity.current

    return remember(
        style,
        role,
        isDark,
        usePitchBlack,
        bgColor,
        cardColor,
        elevatedColor,
        glassBase,
        accent,
        secondary,
        outline,
        tintStrength,
        elevationDp,
        frostedAlpha,
        borderWidthOverride,
        density.density
    ) {
        val elevPx = with(density) { elevationDp.toPx() }.coerceAtLeast(2f)
        val isLarge = role == MorphismRole.LargeSurface
        val canRealBlur = isLarge && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val safeTint = tintStrength.coerceIn(0f, 0.36f)
        val alphaMul = frostedAlpha.coerceIn(0.2f, 1f)

        when (style) {
            MorphismStyle.SOFT_FROSTED_GLASS -> {
                val fill = if (isDark) {
                    val baseA = if (isLarge) (if (usePitchBlack) 0.72f else 0.66f) else 0.56f
                    Brush.linearGradient(
                        colors = listOf(
                            lerp(glassBase, Color.White, 0.14f).copy(alpha = (baseA + 0.08f) * alphaMul),
                            lerp(glassBase, accent, safeTint).copy(alpha = baseA * alphaMul),
                            lerp(cardColor, accent, safeTint * 0.6f).copy(alpha = (baseA + 0.06f) * alphaMul)
                        ),
                        start = Offset.Zero,
                        end = Offset(900f, 900f)
                    )
                } else {
                    val baseA = if (isLarge) 0.80f else 0.72f
                    Brush.linearGradient(
                        colors = listOf(
                            lerp(glassBase, Color.White, 0.72f).copy(alpha = (baseA + 0.10f).coerceAtMost(0.95f) * alphaMul),
                            lerp(glassBase, accent, safeTint).copy(alpha = baseA * alphaMul),
                            lerp(elevatedColor, accent, safeTint * 0.7f).copy(alpha = (baseA - 0.04f) * alphaMul)
                        ),
                        start = Offset.Zero,
                        end = Offset(900f, 900f)
                    )
                }
                val border = Brush.linearGradient(
                    colors = if (isDark) listOf(
                        Color.White.copy(alpha = 0.28f),
                        accent.copy(alpha = 0.18f),
                        Color.White.copy(alpha = 0.07f)
                    ) else listOf(
                        Color.White.copy(alpha = 0.96f),
                        accent.copy(alpha = 0.22f),
                        outline.copy(alpha = 0.65f)
                    ),
                    start = Offset.Zero,
                    end = Offset(760f, 760f)
                )
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = fill,
                    borderBrush = border,
                    borderWidth = borderWidthOverride ?: if (isLarge) 1.dp else 0.75.dp,
                    outerShadowDark = if (isLarge) Color.Black.copy(alpha = if (isDark) 0.30f else 0.09f) else Color.Transparent,
                    shadowShiftPx = if (isLarge) elevPx * 0.55f else 0f,
                    shadowBlurPx = if (isLarge) elevPx * 1.15f else 0f,
                    blurUnderlayRadius = if (canRealBlur) 14.dp else 0.dp,
                    usesRealBlurUnderlay = canRealBlur
                )
            }

            MorphismStyle.ACRYLIC_FROSTED -> {
                val fill = if (isDark) {
                    val baseA = if (isLarge) (if (usePitchBlack) 0.88f else 0.84f) else 0.74f
                    Brush.linearGradient(
                        colors = listOf(
                            lerp(elevatedColor, Color.White, 0.16f).copy(alpha = (baseA + 0.06f).coerceAtMost(0.96f) * alphaMul),
                            lerp(glassBase, accent, safeTint * 1.15f).copy(alpha = baseA * alphaMul),
                            lerp(cardColor, Color.White, 0.04f).copy(alpha = baseA * alphaMul)
                        ),
                        start = Offset.Zero,
                        end = Offset(860f, 860f)
                    )
                } else {
                    val baseA = if (isLarge) 0.92f else 0.84f
                    Brush.linearGradient(
                        colors = listOf(
                            lerp(Color.White, accent, 0.04f).copy(alpha = (baseA + 0.04f).coerceAtMost(0.98f) * alphaMul),
                            lerp(elevatedColor, accent, safeTint * 0.85f).copy(alpha = baseA * alphaMul),
                            lerp(cardColor, Color.White, 0.35f).copy(alpha = baseA * alphaMul)
                        ),
                        start = Offset.Zero,
                        end = Offset(860f, 860f)
                    )
                }
                val border = Brush.linearGradient(
                    colors = if (isDark) listOf(
                        Color.White.copy(alpha = 0.38f),
                        Color.White.copy(alpha = 0.14f),
                        accent.copy(alpha = 0.24f)
                    ) else listOf(
                        Color.White.copy(alpha = 1f),
                        Color.White.copy(alpha = 0.65f),
                        outline.copy(alpha = 0.75f)
                    )
                )
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = fill,
                    borderBrush = border,
                    borderWidth = borderWidthOverride ?: if (isLarge) 1.25.dp else 0.85.dp,
                    outerShadowDark = if (isLarge) Color.Black.copy(alpha = if (isDark) 0.38f else 0.12f) else Color.Transparent,
                    shadowShiftPx = if (isLarge) elevPx * 0.65f else 0f,
                    shadowBlurPx = if (isLarge) elevPx * 1.45f else 0f,
                    blurUnderlayRadius = if (canRealBlur) 26.dp else 0.dp,
                    usesRealBlurUnderlay = canRealBlur
                )
            }

            MorphismStyle.NEUMORPHISM -> {
                // Monochrome surface matching background with opposite raised light/dark shadows.
                val monoBase = if (isDark) {
                    if (usePitchBlack) Color(0xFF14161B) else lerp(bgColor, Color.White, 0.035f)
                } else {
                    lerp(bgColor, Color(0xFFECEFF4), 0.55f)
                }
                val topLight = lerp(monoBase, Color.White, if (isDark) 0.045f else 0.35f)
                val botDark = lerp(monoBase, Color.Black, if (isDark) 0.12f else 0.04f)
                val fill = Brush.linearGradient(listOf(topLight, botDark))
                val lightSh = if (isDark) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.92f)
                val darkSh = if (isDark) Color.Black.copy(alpha = 0.58f) else Color(0xFF9AA5B8).copy(alpha = 0.42f)
                val subtleRim = if (isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.45f)
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = fill,
                    borderBrush = Brush.linearGradient(listOf(subtleRim, Color.Transparent)),
                    borderWidth = borderWidthOverride ?: 0.5.dp,
                    outerShadowDark = darkSh,
                    outerShadowLight = lightSh,
                    shadowShiftPx = if (isLarge) elevPx * 0.65f else elevPx * 0.32f,
                    shadowBlurPx = if (isLarge) elevPx * 1.25f else elevPx * 0.65f
                )
            }

            MorphismStyle.SOFT_CLAY -> {
                // Vivid saturated puffy clay surface with thick soft 3D shadow.
                val baseFill = if (isDark) {
                    lerp(elevatedColor, accent, (safeTint * 1.85f + 0.10f).coerceIn(0.10f, 0.36f))
                } else {
                    lerp(Color.White, accent, (safeTint * 1.6f + 0.10f).coerceIn(0.10f, 0.28f))
                }
                val topLeft = lerp(baseFill, Color.White, if (isDark) 0.08f else 0.38f)
                val botRight = lerp(baseFill, Color.Black, if (isDark) 0.12f else 0.06f)
                val border = Brush.linearGradient(
                    listOf(
                        if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.92f),
                        accent.copy(alpha = if (isDark) 0.22f else 0.16f),
                        if (isDark) Color.Black.copy(alpha = 0.28f) else accent.copy(alpha = 0.18f)
                    )
                )
                val shadowTint = lerp(Color.Black, accent, if (isDark) 0.22f else 0.30f)
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(topLeft, botRight)),
                    borderBrush = border,
                    borderWidth = borderWidthOverride ?: 1.dp,
                    outerShadowDark = shadowTint.copy(alpha = if (isDark) 0.44f else 0.22f),
                    outerShadowLight = if (isDark) Color.White.copy(alpha = 0.065f) else Color.White.copy(alpha = 0.80f),
                    shadowShiftPx = if (isLarge) elevPx * 0.92f else elevPx * 0.42f,
                    shadowBlurPx = if (isLarge) elevPx * 1.70f else elevPx * 0.85f
                )
            }

            MorphismStyle.FLAT_MINIMAL -> {
                val solid = if (isDark) cardColor else elevatedColor
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(solid, solid)),
                    borderBrush = null,
                    borderWidth = 0.dp
                )
            }

            MorphismStyle.MATERIAL_SOFT_SHADOW -> {
                val solid = if (isDark) {
                    if (usePitchBlack) Color(0xFF16181E) else elevatedColor
                } else {
                    Color.White
                }
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(solid, solid)),
                    borderBrush = null,
                    borderWidth = 0.dp,
                    outerShadowDark = Color.Black.copy(alpha = if (isDark) 0.38f else 0.13f),
                    shadowShiftPx = if (isLarge) elevPx * 0.62f else elevPx * 0.28f,
                    shadowBlurPx = if (isLarge) elevPx * 1.35f else elevPx * 0.65f
                )
            }

            MorphismStyle.GRADIENT_GLASS -> {
                val baseA = if (isLarge) (if (isDark) 0.72f else 0.84f) else (if (isDark) 0.62f else 0.76f)
                val fill = Brush.linearGradient(
                    colors = listOf(
                        lerp(glassBase, accent, (safeTint + 0.14f).coerceAtMost(0.38f)).copy(alpha = baseA * alphaMul),
                        lerp(glassBase, lerp(accent, secondary, 0.5f), safeTint * 0.9f).copy(alpha = (baseA - 0.05f) * alphaMul),
                        lerp(cardColor, secondary, (safeTint + 0.16f).coerceAtMost(0.40f)).copy(alpha = (baseA + 0.04f).coerceAtMost(0.95f) * alphaMul)
                    ),
                    start = Offset.Zero,
                    end = Offset(920f, 920f)
                )
                val border = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isDark) 0.45f else 0.48f),
                        Color.White.copy(alpha = if (isDark) 0.22f else 0.78f),
                        secondary.copy(alpha = if (isDark) 0.42f else 0.45f)
                    )
                )
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = fill,
                    borderBrush = border,
                    borderWidth = borderWidthOverride ?: if (isLarge) 1.15.dp else 0.85.dp,
                    outerShadowDark = if (isLarge) lerp(Color.Black, accent, 0.22f).copy(alpha = if (isDark) 0.30f else 0.12f) else Color.Transparent,
                    shadowShiftPx = if (isLarge) elevPx * 0.52f else 0f,
                    shadowBlurPx = if (isLarge) elevPx * 1.15f else 0f,
                    blurUnderlayRadius = if (canRealBlur) 16.dp else 0.dp,
                    usesRealBlurUnderlay = canRealBlur
                )
            }

            MorphismStyle.OUTLINE_BORDERED -> {
                val fillCol = if (isDark) Color.White.copy(alpha = 0.025f) else Color.Black.copy(alpha = 0.015f)
                val strokeCol = if (isDark) {
                    lerp(outline, accent, 0.16f).copy(alpha = 0.55f)
                } else {
                    lerp(outline, accent, 0.18f).copy(alpha = 0.72f)
                }
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(fillCol, fillCol)),
                    borderBrush = Brush.linearGradient(listOf(strokeCol, strokeCol)),
                    borderWidth = borderWidthOverride ?: 1.dp
                )
            }

            MorphismStyle.PRESSED_INSET -> {
                // Inverse of Neumorphism: shadows rendered inward inside the rounded clip.
                val monoBase = if (isDark) {
                    if (usePitchBlack) Color(0xFF0E1014) else lerp(bgColor, Color.Black, 0.18f)
                } else {
                    lerp(bgColor, Color(0xFFDCE2EC), 0.52f)
                }
                val topInner = lerp(monoBase, Color.Black, if (isDark) 0.10f else 0.03f)
                val botInner = lerp(monoBase, Color.White, if (isDark) 0.03f else 0.20f)
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(topInner, botInner)),
                    borderBrush = Brush.linearGradient(
                        listOf(
                            if (isDark) Color.Black.copy(alpha = 0.35f) else Color(0xFF8C97AB).copy(alpha = 0.32f),
                            if (isDark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.85f)
                        )
                    ),
                    borderWidth = borderWidthOverride ?: 0.75.dp,
                    insetShadowDark = if (isDark) Color.Black.copy(alpha = 0.65f) else Color(0xFF8D98AC).copy(alpha = 0.44f),
                    insetShadowLight = if (isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.90f),
                    shadowShiftPx = if (isLarge) elevPx * 0.55f else elevPx * 0.30f,
                    shadowBlurPx = if (isLarge) elevPx * 0.95f else elevPx * 0.50f
                )
            }

            MorphismStyle.DUAL_TONE_CLAY -> {
                // Soft Clay variant with a two-color gradient outer shadow (accent + secondary).
                val baseFill = if (isDark) {
                    lerp(elevatedColor, lerp(accent, secondary, 0.4f), (safeTint * 1.9f + 0.10f).coerceIn(0.10f, 0.36f))
                } else {
                    lerp(Color.White, lerp(accent, secondary, 0.4f), (safeTint * 1.55f + 0.09f).coerceIn(0.09f, 0.26f))
                }
                val topLeft = lerp(baseFill, accent, if (isDark) 0.12f else 0.10f)
                val botRight = lerp(baseFill, secondary, if (isDark) 0.16f else 0.12f)
                val border = Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = if (isDark) 0.38f else 0.34f),
                        Color.White.copy(alpha = if (isDark) 0.16f else 0.88f),
                        secondary.copy(alpha = if (isDark) 0.38f else 0.34f)
                    )
                )
                ResolvedMorphismSpec(
                    style = style,
                    role = role,
                    fillBrush = Brush.linearGradient(listOf(topLeft, botRight)),
                    borderBrush = border,
                    borderWidth = borderWidthOverride ?: 1.1.dp,
                    outerShadowDark = accent.copy(alpha = if (isDark) 0.38f else 0.22f),
                    outerShadowAlt = secondary.copy(alpha = if (isDark) 0.36f else 0.22f),
                    outerShadowLight = if (isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.78f),
                    shadowShiftPx = if (isLarge) elevPx * 0.88f else elevPx * 0.38f,
                    shadowBlurPx = if (isLarge) elevPx * 1.65f else elevPx * 0.82f
                )
            }
        }
    }
}

/**
 * Shared global Morphism modifier.
 * Automatically adapts to Light/Dark mode and respects [MorphismRole]: blur-based styles NEVER
 * run a blur pass on [MorphismRole.ListItem] for smooth scrolling in long lists.
 */
@Composable
fun Modifier.morphism(
    style: MorphismStyle = LocalMikaMorphismStyle.current,
    role: MorphismRole = MorphismRole.LargeSurface,
    cornerRadius: Dp = 18.dp,
    tintColor: Color? = null,
    tintStrength: Float = 0.09f,
    elevationDp: Dp = 7.dp,
    frostedAlpha: Float = 1f,
    borderWidthOverride: Dp? = null
): Modifier {
    val spec = rememberMorphismSpec(
        style = style,
        role = role,
        tintColor = tintColor,
        tintStrength = tintStrength,
        elevationDp = elevationDp,
        frostedAlpha = frostedAlpha,
        borderWidthOverride = borderWidthOverride
    )
    return this.applyMorphismSpec(spec = spec, cornerRadius = cornerRadius)
}

/**
 * Applies a pre-resolved [ResolvedMorphismSpec] with cached shadow Paints and zero per-frame allocations.
 */
fun Modifier.applyMorphismSpec(
    spec: ResolvedMorphismSpec,
    cornerRadius: Dp
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val hasOuter = spec.shadowShiftPx > 0f && (
        spec.outerShadowDark.alpha > 0.005f ||
            spec.outerShadowLight.alpha > 0.005f ||
            spec.outerShadowAlt.alpha > 0.005f
        )
    val hasInset = spec.shadowShiftPx > 0f && (
        spec.insetShadowDark.alpha > 0.005f ||
            spec.insetShadowLight.alpha > 0.005f
        )

    var m = this
    if (hasOuter) {
        m = m.drawBehind {
            val r = cornerRadius.toPx().coerceAtLeast(0f)
            val shift = spec.shadowShiftPx
            val blur = spec.shadowBlurPx.coerceAtLeast(2f)
            val rect = MorphismPaintCache.rect()

            if (spec.outerShadowLight.alpha > 0.005f) {
                val p = MorphismPaintCache.getShadowPaint(blur * 0.85f, spec.outerShadowLight.toArgb())
                drawIntoCanvas { canvas ->
                    rect.set(-shift * 0.58f, -shift * 0.58f, size.width - shift * 0.58f, size.height - shift * 0.58f)
                    canvas.nativeCanvas.drawRoundRect(rect, r, r, p)
                }
            }
            if (spec.outerShadowAlt.alpha > 0.005f) {
                // Dual-tone clay: split bottom-left accent glow + bottom-right secondary glow.
                val pLeft = MorphismPaintCache.getShadowPaint(blur, spec.outerShadowDark.toArgb())
                val pRight = MorphismPaintCache.getShadowPaint(blur, spec.outerShadowAlt.toArgb())
                drawIntoCanvas { canvas ->
                    rect.set(-shift * 0.35f, shift * 0.62f, size.width * 0.62f, size.height + shift * 0.72f)
                    canvas.nativeCanvas.drawRoundRect(rect, r, r, pLeft)
                    rect.set(size.width * 0.38f, shift * 0.62f, size.width + shift * 0.35f, size.height + shift * 0.72f)
                    canvas.nativeCanvas.drawRoundRect(rect, r, r, pRight)
                }
            } else if (spec.outerShadowDark.alpha > 0.005f) {
                val dx = when (spec.style) {
                    MorphismStyle.MATERIAL_SOFT_SHADOW -> 0f
                    MorphismStyle.SOFT_FROSTED_GLASS,
                    MorphismStyle.ACRYLIC_FROSTED,
                    MorphismStyle.GRADIENT_GLASS -> 0f
                    else -> shift * 0.62f
                }
                val dy = shift * 0.82f
                val p = MorphismPaintCache.getShadowPaint(blur, spec.outerShadowDark.toArgb())
                drawIntoCanvas { canvas ->
                    rect.set(dx, dy, size.width + dx, size.height + dy)
                    canvas.nativeCanvas.drawRoundRect(rect, r, r, p)
                }
            }
        }
    }

    m = m
        .clip(shape)
        .background(spec.fillBrush, shape)

    if (hasInset) {
        m = m.drawWithContent {
            drawContent()
            drawInsetShadows(
                cornerRadiusPx = cornerRadius.toPx().coerceAtLeast(0f),
                shift = spec.shadowShiftPx,
                blur = spec.shadowBlurPx,
                darkColor = spec.insetShadowDark,
                lightColor = spec.insetShadowLight
            )
        }
    }

    if (spec.borderBrush != null && spec.borderWidth > 0.dp) {
        m = m.border(BorderStroke(spec.borderWidth, spec.borderBrush), shape)
    }

    return m
}

private fun DrawScope.drawInsetShadows(
    cornerRadiusPx: Float,
    shift: Float,
    blur: Float,
    darkColor: Color,
    lightColor: Color
) {
    val clipShape = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(0f, 0f, size.width, size.height),
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )
        )
    }
    clipPath(clipShape) {
        val strokeW = (blur * 0.65f + shift * 0.8f).coerceAtLeast(3f)
        if (darkColor.alpha > 0.005f) {
            val frame = Path().apply {
                addRect(Rect(-strokeW * 2f, -strokeW * 2f, size.width + strokeW * 2f, size.height + strokeW * 2f))
                val inner = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = shift * 0.65f,
                            top = shift * 0.72f,
                            right = size.width + strokeW,
                            bottom = size.height + strokeW,
                            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                        )
                    )
                }
                op(this, inner, PathOperation.Difference)
            }
            drawPath(path = frame, color = darkColor.copy(alpha = darkColor.alpha * 0.42f))
            // Softer feathered inner top-left rim
            drawRoundRect(
                color = darkColor.copy(alpha = darkColor.alpha * 0.28f),
                topLeft = Offset(0f, 0f),
                size = Size(size.width, (shift * 1.1f).coerceAtMost(size.height * 0.4f)),
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )
        }
        if (lightColor.alpha > 0.005f) {
            val bottomHighlightH = (shift * 0.75f).coerceAtMost(size.height * 0.3f)
            drawRoundRect(
                color = lightColor.copy(alpha = lightColor.alpha * 0.34f),
                topLeft = Offset(0f, size.height - bottomHighlightH),
                size = Size(size.width, bottomHighlightH),
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )
        }
    }
}

/**
 * High-level surface container driven by the global [MorphismStyle].
 * For blur-based styles on [MorphismRole.LargeSurface], applies an isolated frosted underlay blur
 * behind content so text and icons always remain razor-sharp.
 */
@Composable
fun MikaMorphismSurface(
    modifier: Modifier = Modifier,
    style: MorphismStyle = LocalMikaMorphismStyle.current,
    role: MorphismRole = MorphismRole.LargeSurface,
    cornerRadius: Dp = 18.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    tintColor: Color? = null,
    tintStrength: Float = 0.09f,
    elevationDp: Dp = 7.dp,
    frostedAlpha: Float = 1f,
    borderWidth: Dp? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val spec = rememberMorphismSpec(
        style = style,
        role = role,
        tintColor = tintColor,
        tintStrength = tintStrength,
        elevationDp = elevationDp,
        frostedAlpha = frostedAlpha,
        borderWidthOverride = borderWidth
    )
    Box(
        modifier = modifier.applyMorphismSpec(spec = spec, cornerRadius = cornerRadius)
    ) {
        if (spec.usesRealBlurUnderlay && spec.blurUnderlayRadius > 0.dp) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(shape)
                    .blur(spec.blurUnderlayRadius)
                    .background(spec.fillBrush)
            )
        }
        content()
    }
}
