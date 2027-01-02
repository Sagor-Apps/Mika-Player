package dev.sagor.mika.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sagor.mika.model.FullPlayerConfig
import dev.sagor.mika.model.FullVisualizerStyle
import dev.sagor.mika.model.VisualizerColorPalette
import dev.sagor.mika.playback.AudioSpectrumAnalyzer
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private data class VisualizerParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radius: Float,
    var life: Float,
    var maxLife: Float,
    var colorT: Float,
    var isReactive: Boolean
)

/**
 * Full-width audio visualizer rendered flush from the very bottom of the Full Player.
 * Supports Bars, Mirrored Bars, Waves, and Outline styles with Glow, Particles,
 * Reactive Particles, and Color Palettes.
 * Strictly mutually exclusive with the Bottom Utility Bar.
 */
@Composable
fun FullBottomVisualizer(
    songId: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    config: FullPlayerConfig,
    accentColor: Color,
    secondaryColor: Color,
    fgSecondary: Color,
    height: Dp = config.visualizerHeightDp.coerceIn(56, 180).dp,
    modifier: Modifier = Modifier
) {
    val style = config.fullVisualizerStyle
    if (style == FullVisualizerStyle.OFF) return

    val spectrumState = if (isPlaying) {
        AudioSpectrumAnalyzer.bandsFlow.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(FloatArray(AudioSpectrumAnalyzer.BAND_COUNT)) }
    }
    val latestSpeed by rememberUpdatedState(playbackSpeed)
    val latestConfig by rememberUpdatedState(config)
    val bandCount = AudioSpectrumAnalyzer.BAND_COUNT

    val paletteColors = remember(config.visualizerColorPalette, accentColor, secondaryColor) {
        resolveVisualizerPalette(config.visualizerColorPalette, accentColor, secondaryColor)
    }

    val barSeeds = remember(songId) {
        FloatArray(bandCount) { i ->
            val hash = ((songId * 37L) + (i * 19L)) xor (i.toLong() shl 2)
            0.20f + (abs(hash % 52) / 100f)
        }
    }

    val renderedBands = remember { FloatArray(bandCount) { 0.12f } }
    val smoothedBands = remember { FloatArray(bandCount) { 0.12f } }
    val peakHold = remember { FloatArray(bandCount) { 0.12f } }
    val peakVelocity = remember { FloatArray(bandCount) { 0f } }
    val particles = remember {
        ArrayList<VisualizerParticle>(96).apply {
            val rng = Random(42)
            repeat(32) {
                add(
                    VisualizerParticle(
                        x = rng.nextFloat(),
                        y = rng.nextFloat(),
                        vx = (rng.nextFloat() - 0.5f) * 0.045f,
                        vy = -(0.06f + rng.nextFloat() * 0.14f),
                        radius = 1.4f + rng.nextFloat() * 2.2f,
                        life = rng.nextFloat() * 1.8f,
                        maxLife = 1.5f + rng.nextFloat() * 1.8f,
                        colorT = rng.nextFloat(),
                        isReactive = false
                    )
                )
            }
        }
    }
    val frameTickState = remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }
    var bassEnergy by remember { mutableFloatStateOf(0f) }
    var smoothBass by remember { mutableFloatStateOf(0f) }
    var burstCooldown by remember { mutableFloatStateOf(0f) }
    val rng = remember { Random(System.currentTimeMillis()) }

    val wavePath = remember { Path() }
    val waveFillPath = remember { Path() }
    val wavePath2 = remember { Path() }
    val wavePath3 = remember { Path() }
    val outlinePath = remember { Path() }

    LaunchedEffect(isPlaying, songId) {
        var lastNanos = 0L
        while (isActive) {
            var maxIdleDelta = 0f
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f
                else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos

                val cfg = latestConfig
                val intensity = cfg.visualizerIntensity.coerceIn(0.4f, 1.8f)
                val raw = spectrumState.value
                val hasReal = isPlaying && raw.any { it > 0.012f }
                if (isPlaying) {
                    phase += dt * 4.0f * latestSpeed.coerceIn(0.4f, 2.2f)
                }

                var lowSum = 0f
                val lowEnd = (bandCount / 4).coerceAtLeast(3)
                for (i in 0 until bandCount) {
                    val target = when {
                        !isPlaying -> 0.09f + barSeeds[i] * 0.14f
                        hasReal -> {
                            val mirroredIdx = if (i < bandCount / 2) {
                                (bandCount / 2 - 1 - i) * 2
                            } else {
                                (i - bandCount / 2) * 2 + 1
                            }.coerceIn(0, bandCount - 1)
                            val neighborL = raw[(i - 1).coerceAtLeast(0)]
                            val neighborR = raw[(i + 1).coerceAtMost(bandCount - 1)]
                            val blended = raw[i] * 0.56f + raw[mirroredIdx] * 0.22f + (neighborL + neighborR) * 0.11f
                            val shaped = blended.coerceIn(0f, 1f).toDouble().pow(0.85).toFloat()
                            (0.07f + shaped * 0.93f * intensity).coerceIn(0.07f, 1.0f)
                        }
                        else -> 0.07f + sin(phase * 0.7f + i * 0.35f).toFloat() * 0.02f
                    }
                    if (i < lowEnd) lowSum += target

                    val cur = renderedBands[i]
                    val rate = if (target > cur) 42f else 15f
                    val alpha = 1f - exp(-rate * dt)
                    val nextVal = cur + (target - cur) * alpha
                    renderedBands[i] = nextVal

                    if (nextVal >= peakHold[i]) {
                        peakHold[i] = nextVal
                        peakVelocity[i] = 0f
                    } else {
                        peakVelocity[i] += dt * 1.15f
                        peakHold[i] = (peakHold[i] - peakVelocity[i] * dt).coerceAtLeast(nextVal)
                    }

                    if (!isPlaying) {
                        maxIdleDelta = max(maxIdleDelta, abs(target - nextVal))
                    }
                }

                // Spatial smoothing pass so waves & outlines stay silky-smooth
                for (i in 0 until bandCount) {
                    val l = renderedBands[(i - 1).coerceAtLeast(0)]
                    val c = renderedBands[i]
                    val r = renderedBands[(i + 1).coerceAtMost(bandCount - 1)]
                    smoothedBands[i] = l * 0.24f + c * 0.52f + r * 0.24f
                }

                val currentBass = (lowSum / lowEnd).coerceIn(0f, 1f)
                bassEnergy = currentBass
                val bassDelta = currentBass - smoothBass
                smoothBass += bassDelta * (1f - exp(-8f * dt))
                burstCooldown = (burstCooldown - dt).coerceAtLeast(0f)

                val energyBurst = isPlaying && hasReal && bassDelta > 0.12f && currentBass > 0.34f && burstCooldown <= 0f
                if (energyBurst && cfg.visualizerReactiveParticles && particles.size < 92) {
                    burstCooldown = 0.20f
                    val burstCount = (5 + (currentBass * 8f).toInt()).coerceIn(5, 13)
                    repeat(burstCount) {
                        particles.add(
                            VisualizerParticle(
                                x = 0.06f + rng.nextFloat() * 0.88f,
                                y = 0.78f + rng.nextFloat() * 0.22f,
                                vx = (rng.nextFloat() - 0.5f) * 0.28f,
                                vy = -(0.34f + rng.nextFloat() * 0.62f * intensity),
                                radius = 2.0f + rng.nextFloat() * 3.5f,
                                life = 0f,
                                maxLife = 0.60f + rng.nextFloat() * 0.55f,
                                colorT = rng.nextFloat(),
                                isReactive = true
                            )
                        )
                    }
                }

                // Update ambient & reactive particles
                val speedBoost = if (isPlaying) 1f + currentBass * 1.15f else 0.22f
                var pIdx = particles.lastIndex
                while (pIdx >= 0) {
                    val p = particles[pIdx]
                    p.x += p.vx * dt * speedBoost
                    p.y += p.vy * dt * (if (p.isReactive) 1f else speedBoost)
                    p.life += dt
                    if (p.isReactive) {
                        p.vy += dt * 0.45f
                        if (p.life >= p.maxLife || p.y < -0.18f || p.y > 1.18f) {
                            particles.removeAt(pIdx)
                        }
                    } else if (p.y < -0.08f || p.life >= p.maxLife) {
                        p.x = rng.nextFloat()
                        p.y = 1.02f + rng.nextFloat() * 0.14f
                        p.vx = (rng.nextFloat() - 0.5f) * 0.05f
                        p.vy = -(0.07f + rng.nextFloat() * 0.16f)
                        p.life = 0f
                        p.maxLife = 1.5f + rng.nextFloat() * 1.9f
                        p.colorT = rng.nextFloat()
                    }
                    pIdx--
                }

                frameTickState.intValue++
            }
            if (!isPlaying && maxIdleDelta < 0.002f) {
                break
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .testTag("full_bottom_visualizer"),
        contentAlignment = Alignment.BottomCenter
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            @Suppress("UNUSED_EXPRESSION")
            frameTickState.intValue

            val activeAlpha = if (isPlaying) 1f else 0.50f

            // Soft luminous floor wash when glow is enabled
            if (config.visualizerGlow) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.40f to samplePalette(paletteColors, 0.25f).copy(alpha = (0.04f + bassEnergy * 0.09f) * activeAlpha),
                        1f to samplePalette(paletteColors, 0.72f).copy(alpha = (0.16f + bassEnergy * 0.24f) * activeAlpha)
                    ),
                    size = Size(w, h)
                )
            }

            when (style) {
                FullVisualizerStyle.BARS -> {
                    val slotW = w / bandCount
                    val barW = (slotW * 0.64f).coerceIn(2.2.dp.toPx(), 10.dp.toPx())
                    val corner = CornerRadius(barW / 2f, barW / 2f)
                    val usableH = h * 0.88f
                    val baseLineY = h - 3.dp.toPx()

                    for (i in 0 until bandCount) {
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.48f)
                        val brightCol = lerp(col, Color.White, 0.28f)
                        val barH = (renderedBands[i] * usableH).coerceAtLeast(3.dp.toPx())
                        val x = i * slotW + (slotW - barW) / 2f
                        val topY = baseLineY - barH

                        if (config.visualizerGlow) {
                            drawRoundRect(
                                color = col.copy(alpha = 0.22f * activeAlpha),
                                topLeft = Offset(x - 1.8.dp.toPx(), topY - 2.5.dp.toPx()),
                                size = Size(barW + 3.6.dp.toPx(), barH + 5.dp.toPx()),
                                cornerRadius = CornerRadius(barW, barW)
                            )
                        }

                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to brightCol.copy(alpha = 0.98f * activeAlpha),
                                0.35f to col.copy(alpha = 0.92f * activeAlpha),
                                1f to col.copy(alpha = 0.28f * activeAlpha),
                                startY = topY,
                                endY = h
                            ),
                            topLeft = Offset(x, topY),
                            size = Size(barW, barH + 3.dp.toPx()),
                            cornerRadius = corner
                        )

                        // Smooth gravity-decay peak cap
                        val peakY = (baseLineY - peakHold[i] * usableH - 4.5.dp.toPx()).coerceIn(2.dp.toPx(), baseLineY - 4.dp.toPx())
                        drawRoundRect(
                            color = (if (isPlaying) brightCol else fgSecondary).copy(alpha = 0.90f * activeAlpha),
                            topLeft = Offset(x, peakY),
                            size = Size(barW, 2.4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }

                FullVisualizerStyle.MIRRORED_BARS -> {
                    val slotW = w / bandCount
                    val barW = (slotW * 0.62f).coerceIn(2.2.dp.toPx(), 9.dp.toPx())
                    val corner = CornerRadius(barW / 2f, barW / 2f)
                    val centerY = h * 0.56f
                    val maxUp = h * 0.43f
                    val maxDown = h * 0.34f

                    // Glowing horizon axis
                    drawLine(
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.32f * activeAlpha) }
                        ),
                        start = Offset(0f, centerY),
                        end = Offset(w, centerY),
                        strokeWidth = 1.2.dp.toPx()
                    )

                    for (i in 0 until bandCount) {
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.48f)
                        val brightCol = lerp(col, Color.White, 0.25f)
                        val upH = (renderedBands[i] * maxUp).coerceAtLeast(2.dp.toPx())
                        val downH = (renderedBands[i] * maxDown).coerceAtLeast(2.dp.toPx())
                        val x = i * slotW + (slotW - barW) / 2f

                        if (config.visualizerGlow) {
                            drawRoundRect(
                                color = col.copy(alpha = 0.22f * activeAlpha),
                                topLeft = Offset(x - 1.6.dp.toPx(), centerY - upH - 1.5.dp.toPx()),
                                size = Size(barW + 3.2.dp.toPx(), upH + downH + 3.dp.toPx()),
                                cornerRadius = corner
                            )
                        }
                        // Upper rising bar
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to brightCol.copy(alpha = 0.98f * activeAlpha),
                                1f to col.copy(alpha = 0.72f * activeAlpha),
                                startY = centerY - upH,
                                endY = centerY
                            ),
                            topLeft = Offset(x, centerY - upH),
                            size = Size(barW, upH),
                            cornerRadius = corner
                        )
                        // Lower mirrored reflection bar
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to col.copy(alpha = 0.54f * activeAlpha),
                                1f to col.copy(alpha = 0.14f * activeAlpha),
                                startY = centerY + 1.5.dp.toPx(),
                                endY = centerY + downH
                            ),
                            topLeft = Offset(x, centerY + 1.5.dp.toPx()),
                            size = Size(barW, downH),
                            cornerRadius = corner
                        )
                        // Crisp peak cap above upper bar
                        val peakY = (centerY - peakHold[i] * maxUp - 3.dp.toPx()).coerceAtLeast(1.5.dp.toPx())
                        drawRoundRect(
                            color = brightCol.copy(alpha = 0.80f * activeAlpha),
                            topLeft = Offset(x, peakY),
                            size = Size(barW, 1.8.dp.toPx()),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                        )
                    }
                }

                FullVisualizerStyle.WAVES -> {
                    val stepX = w / (bandCount - 1).coerceAtLeast(1)

                    // Helper to build silky cubic Bezier wave
                    fun buildWave(targetPath: Path, ampScale: Float, baseFrac: Float, freq: Float, speedMul: Float, reverse: Boolean, phaseOff: Float) {
                        targetPath.reset()
                        var prevX = 0f
                        var prevY = 0f
                        for (i in 0 until bandCount) {
                            val idx = if (reverse) (bandCount - 1 - i) else i
                            val x = i * stepX
                            val ripple = sin(phase * speedMul + i * freq + phaseOff).toFloat() * h * 0.045f
                            val y = (h - (smoothedBands[idx] * h * ampScale + h * baseFrac) + ripple)
                                .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                            if (i == 0) targetPath.moveTo(x, y)
                            else {
                                val cx = (prevX + x) * 0.5f
                                targetPath.cubicTo(cx, prevY, cx, y, x, y)
                            }
                            prevX = x
                            prevY = y
                        }
                    }

                    // Layer 3: Deep harmonic wave
                    buildWave(wavePath3, 0.56f, 0.16f, 0.38f, 0.65f, true, 1.4f)
                    wavePath3.lineTo(w, h); wavePath3.lineTo(0f, h); wavePath3.close()
                    drawPath(
                        path = wavePath3,
                        brush = Brush.horizontalGradient(
                            paletteColors.reversed().map { it.copy(alpha = 0.16f * activeAlpha) }
                        )
                    )

                    // Layer 2: Mid ribbon wave
                    buildWave(wavePath2, 0.68f, 0.12f, 0.34f, 0.90f, true, 0.4f)
                    wavePath2.lineTo(w, h); wavePath2.lineTo(0f, h); wavePath2.close()
                    drawPath(
                        path = wavePath2,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.24f * activeAlpha) }
                        )
                    )

                    // Layer 1: Primary foreground fluid wave
                    buildWave(wavePath, 0.80f, 0.08f, 0.30f, 1.15f, false, 0f)
                    waveFillPath.reset()
                    waveFillPath.addPath(wavePath)
                    waveFillPath.lineTo(w, h)
                    waveFillPath.lineTo(0f, h)
                    waveFillPath.close()

                    drawPath(
                        path = waveFillPath,
                        brush = Brush.verticalGradient(
                            0f to samplePalette(paletteColors, 0.35f).copy(alpha = 0.48f * activeAlpha),
                            0.55f to samplePalette(paletteColors, 0.72f).copy(alpha = 0.22f * activeAlpha),
                            1f to samplePalette(paletteColors, 0.50f).copy(alpha = 0.05f * activeAlpha)
                        )
                    )
                    if (config.visualizerGlow) {
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(
                                paletteColors.map { it.copy(alpha = 0.34f * activeAlpha) }
                            ),
                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = wavePath,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { lerp(it, Color.White, 0.22f).copy(alpha = 0.96f * activeAlpha) }
                        ),
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                FullVisualizerStyle.OUTLINE -> {
                    val stepX = w / (bandCount - 1).coerceAtLeast(1)
                    outlinePath.reset()
                    waveFillPath.reset()

                    // Subtle vertical equalizer hairlines under the contour
                    for (i in 0 until bandCount step 2) {
                        val x = i * stepX
                        val y = (h - (smoothedBands[i] * h * 0.84f + h * 0.08f))
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val lineCol = samplePalette(paletteColors, t)
                        drawLine(
                            color = lineCol.copy(alpha = 0.16f * activeAlpha),
                            start = Offset(x, y),
                            end = Offset(x, h),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    var prevX = 0f
                    var prevY = 0f
                    for (i in 0 until bandCount) {
                        val x = i * stepX
                        val y = (h - (smoothedBands[i] * h * 0.84f + h * 0.08f))
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        if (i == 0) {
                            outlinePath.moveTo(x, y)
                            waveFillPath.moveTo(x, y)
                        } else {
                            val cx = (prevX + x) * 0.5f
                            outlinePath.cubicTo(cx, prevY, cx, y, x, y)
                            waveFillPath.cubicTo(cx, prevY, cx, y, x, y)
                        }
                        prevX = x
                        prevY = y
                    }
                    waveFillPath.lineTo(w, h)
                    waveFillPath.lineTo(0f, h)
                    waveFillPath.close()

                    drawPath(
                        path = waveFillPath,
                        brush = Brush.verticalGradient(
                            0f to samplePalette(paletteColors, 0.42f).copy(alpha = 0.28f * activeAlpha),
                            0.72f to samplePalette(paletteColors, 0.65f).copy(alpha = 0.08f * activeAlpha),
                            1f to Color.Transparent
                        )
                    )
                    if (config.visualizerGlow) {
                        drawPath(
                            path = outlinePath,
                            brush = Brush.horizontalGradient(
                                paletteColors.map { it.copy(alpha = 0.38f * activeAlpha) }
                            ),
                            style = Stroke(width = 7.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = outlinePath,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { lerp(it, Color.White, 0.24f).copy(alpha = 0.98f * activeAlpha) }
                        ),
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    // Luminous crest nodes
                    for (i in 0 until bandCount step 2) {
                        val x = i * stepX
                        val y = (h - (smoothedBands[i] * h * 0.84f + h * 0.08f))
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val nodeColor = lerp(samplePalette(paletteColors, t), Color.White, 0.32f)
                        drawCircle(
                            color = nodeColor.copy(alpha = (0.55f + smoothedBands[i] * 0.45f) * activeAlpha),
                            radius = (1.8f + smoothedBands[i] * 1.4f).dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
                }

                FullVisualizerStyle.PULSE_ARC -> {
                    val cx = w / 2f
                    val cy = h * 0.96f
                    val baseR = minOf(w * 0.34f, h * 0.56f)
                    val maxLen = minOf(w * 0.14f, h * 0.42f)

                    // Subtle concentric ambient arc
                    drawArc(
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.22f * activeAlpha) }
                        ),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - baseR, cy - baseR),
                        size = Size(baseR * 2f, baseR * 2f),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Radial bars fanning across the semicircle
                    val spokeCount = bandCount.coerceAtMost(40)
                    for (i in 0 until spokeCount) {
                        val t = i.toFloat() / (spokeCount - 1).coerceAtLeast(1)
                        val angleRad = PI + t * PI
                        val amp = renderedBands[(i * bandCount) / spokeCount]
                        val innerR = baseR + 2.dp.toPx()
                        val outerR = innerR + (amp * maxLen).coerceAtLeast(3.dp.toPx())
                        val sx = cx + kotlin.math.cos(angleRad).toFloat() * innerR
                        val sy = cy + kotlin.math.sin(angleRad).toFloat() * innerR
                        val ex = cx + kotlin.math.cos(angleRad).toFloat() * outerR
                        val ey = cy + kotlin.math.sin(angleRad).toFloat() * outerR
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.45f)
                        val brightCol = lerp(col, Color.White, 0.28f)
                        if (config.visualizerGlow) {
                            drawLine(
                                color = col.copy(alpha = 0.28f * activeAlpha),
                                start = Offset(sx, sy),
                                end = Offset(ex, ey),
                                strokeWidth = 7.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            brush = Brush.linearGradient(
                                colors = listOf(col.copy(alpha = 0.65f * activeAlpha), brightCol.copy(alpha = 0.98f * activeAlpha)),
                                start = Offset(sx, sy),
                                end = Offset(ex, ey)
                            ),
                            start = Offset(sx, sy),
                            end = Offset(ex, ey),
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    // Inner bass pulse dome
                    val innerGlowR = baseR * (0.45f + bassEnergy * 0.24f)
                    drawArc(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                samplePalette(paletteColors, 0.5f).copy(alpha = (0.28f + bassEnergy * 0.22f) * activeAlpha),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = innerGlowR.coerceAtLeast(10f)
                        ),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(cx - innerGlowR, cy - innerGlowR),
                        size = Size(innerGlowR * 2f, innerGlowR * 2f)
                    )
                }

                FullVisualizerStyle.LED_BLOCKS -> {
                    val cols = bandCount.coerceIn(14, 32)
                    val slotW = w / cols
                    val blockW = (slotW * 0.72f).coerceIn(3.dp.toPx(), 14.dp.toPx())
                    val gapY = 3.dp.toPx()
                    val blockH = 5.dp.toPx()
                    val stepY = blockH + gapY
                    val usableH = (h - 6.dp.toPx()).coerceAtLeast(stepY)
                    val maxRows = (usableH / stepY).toInt().coerceIn(4, 16)
                    val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())

                    for (c in 0 until cols) {
                        val bandIdx = ((c.toFloat() / cols) * bandCount).toInt().coerceIn(0, bandCount - 1)
                        val t = c.toFloat() / (cols - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.45f)
                        val litRows = (renderedBands[bandIdx] * maxRows).toInt().coerceIn(0, maxRows)
                        val peakRow = (peakHold[bandIdx] * (maxRows - 1)).toInt().coerceIn(0, maxRows - 1)
                        val x = c * slotW + (slotW - blockW) / 2f

                        for (r in 0 until maxRows) {
                            val y = h - 3.dp.toPx() - (r + 1) * stepY + gapY
                            val isLit = r < litRows
                            val isPeak = r == peakRow && litRows > 0
                            if (!isLit && !isPeak) {
                                drawRoundRect(
                                    color = col.copy(alpha = 0.08f * activeAlpha),
                                    topLeft = Offset(x, y),
                                    size = Size(blockW, blockH),
                                    cornerRadius = corner
                                )
                            } else {
                                val rowFrac = r.toFloat() / (maxRows - 1).coerceAtLeast(1)
                                val cellColor = lerp(col, Color.White, if (isPeak) 0.45f else rowFrac * 0.28f)
                                if (config.visualizerGlow && (isPeak || r >= litRows - 2)) {
                                    drawRoundRect(
                                        color = cellColor.copy(alpha = 0.24f * activeAlpha),
                                        topLeft = Offset(x - 1.5.dp.toPx(), y - 1.dp.toPx()),
                                        size = Size(blockW + 3.dp.toPx(), blockH + 2.dp.toPx()),
                                        cornerRadius = corner
                                    )
                                }
                                drawRoundRect(
                                    color = cellColor.copy(alpha = (if (isPeak) 1f else 0.72f + rowFrac * 0.26f) * activeAlpha),
                                    topLeft = Offset(x, y),
                                    size = Size(blockW, blockH),
                                    cornerRadius = corner
                                )
                            }
                        }
                    }
                }

                FullVisualizerStyle.DOT_MATRIX -> {
                    val cols = bandCount.coerceIn(18, 36)
                    val slotW = w / cols
                    val rows = (h / 10.dp.toPx()).toInt().coerceIn(5, 14)
                    val rowStep = (h - 8.dp.toPx()) / rows.coerceAtLeast(1)
                    val maxDotR = (minOf(slotW, rowStep) * 0.36f).coerceIn(1.6.dp.toPx(), 4.2.dp.toPx())

                    for (c in 0 until cols) {
                        val bandIdx = ((c.toFloat() / cols) * bandCount).toInt().coerceIn(0, bandCount - 1)
                        val t = c.toFloat() / (cols - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.42f)
                        val level = renderedBands[bandIdx]
                        val x = c * slotW + slotW / 2f

                        for (r in 0 until rows) {
                            val rowT = r.toFloat() / (rows - 1).coerceAtLeast(1)
                            val y = h - 5.dp.toPx() - r * rowStep
                            val lit = (level - rowT * 0.90f).coerceIn(0f, 1f)
                            if (lit > 0.04f) {
                                val radius = maxDotR * (0.45f + lit * 0.65f)
                                val dotColor = lerp(col, Color.White, lit * 0.30f)
                                if (config.visualizerGlow && lit > 0.35f) {
                                    drawCircle(
                                        color = dotColor.copy(alpha = 0.22f * activeAlpha * lit),
                                        radius = radius * 1.9f,
                                        center = Offset(x, y)
                                    )
                                }
                                drawCircle(
                                    color = dotColor.copy(alpha = (0.35f + lit * 0.65f) * activeAlpha),
                                    radius = radius,
                                    center = Offset(x, y)
                                )
                            } else {
                                drawCircle(
                                    color = col.copy(alpha = 0.08f * activeAlpha),
                                    radius = maxDotR * 0.32f,
                                    center = Offset(x, y)
                                )
                            }
                        }
                    }
                }

                FullVisualizerStyle.DUAL_RIBBON -> {
                    val stepX = w / (bandCount - 1).coerceAtLeast(1)
                    val centerY = h * 0.56f
                    val ampH = h * 0.42f

                    // Upper ribbon path
                    wavePath.reset()
                    wavePath2.reset()
                    waveFillPath.reset()
                    var prevX = 0f
                    var prevTopY = centerY
                    var prevBotY = centerY
                    for (i in 0 until bandCount) {
                        val x = i * stepX
                        val wave = sin(phase * 1.4f + i * 0.42f).toFloat() * h * 0.05f
                        val spread = (smoothedBands[i] * ampH + 4.dp.toPx()).coerceIn(3.dp.toPx(), h * 0.46f)
                        val topY = (centerY - spread + wave).coerceIn(3.dp.toPx(), h - 4.dp.toPx())
                        val botY = (centerY + spread * 0.72f + wave * 0.5f).coerceIn(3.dp.toPx(), h - 2.dp.toPx())
                        if (i == 0) {
                            wavePath.moveTo(x, topY)
                            wavePath2.moveTo(x, botY)
                        } else {
                            val cxMid = (prevX + x) * 0.5f
                            wavePath.cubicTo(cxMid, prevTopY, cxMid, topY, x, topY)
                            wavePath2.cubicTo(cxMid, prevBotY, cxMid, botY, x, botY)
                        }
                        prevX = x
                        prevTopY = topY
                        prevBotY = botY
                    }

                    // Fill ribbon body between upper & lower curves
                    waveFillPath.addPath(wavePath)
                    for (i in bandCount - 1 downTo 0) {
                        val x = i * stepX
                        val wave = sin(phase * 1.4f + i * 0.42f).toFloat() * h * 0.05f
                        val spread = (smoothedBands[i] * ampH + 4.dp.toPx()).coerceIn(3.dp.toPx(), h * 0.46f)
                        val botY = (centerY + spread * 0.72f + wave * 0.5f).coerceIn(3.dp.toPx(), h - 2.dp.toPx())
                        waveFillPath.lineTo(x, botY)
                    }
                    waveFillPath.close()

                    drawPath(
                        path = waveFillPath,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.24f * activeAlpha) }
                        )
                    )
                    if (config.visualizerGlow) {
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(paletteColors.map { it.copy(alpha = 0.34f * activeAlpha) }),
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        drawPath(
                            path = wavePath2,
                            brush = Brush.horizontalGradient(paletteColors.reversed().map { it.copy(alpha = 0.28f * activeAlpha) }),
                            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = wavePath,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { lerp(it, Color.White, 0.26f).copy(alpha = 0.96f * activeAlpha) }
                        ),
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = wavePath2,
                        brush = Brush.horizontalGradient(
                            paletteColors.reversed().map { lerp(it, Color.White, 0.16f).copy(alpha = 0.86f * activeAlpha) }
                        ),
                        style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                FullVisualizerStyle.OFF -> Unit
            }

            // Ambient & reactive particles
            val drawAmbient = config.visualizerParticles
            val drawReactive = config.visualizerReactiveParticles
            if (drawAmbient || drawReactive) {
                particles.forEach { p ->
                    if (p.isReactive && !drawReactive) return@forEach
                    if (!p.isReactive && !drawAmbient) return@forEach
                    val lifeFraction = (p.life / p.maxLife).coerceIn(0f, 1f)
                    val fade = if (p.isReactive) {
                        (1f - lifeFraction) * 0.92f
                    } else {
                        sin(lifeFraction * PI).toFloat().coerceIn(0f, 1f) * 0.68f
                    }
                    val pColor = lerp(samplePalette(paletteColors, p.colorT), Color.White, if (p.isReactive) 0.28f else 0.14f)
                    val px = p.x.coerceIn(0f, 1f) * w
                    val py = p.y * h
                    val r = p.radius * dpScaleFactor(density) * (if (p.isReactive) (1f + bassEnergy * 0.48f) else 1f)
                    if (config.visualizerGlow) {
                        drawCircle(
                            color = pColor.copy(alpha = fade * 0.32f * activeAlpha),
                            radius = r * 2.2f,
                            center = Offset(px, py)
                        )
                    }
                    drawCircle(
                        color = pColor.copy(alpha = fade * activeAlpha),
                        radius = r,
                        center = Offset(px, py)
                    )
                }
            }
        }
    }
}

private fun dpScaleFactor(density: Float): Float = (density / 2.6f).coerceIn(0.65f, 1.35f)

private fun resolveVisualizerPalette(
    palette: VisualizerColorPalette,
    accent: Color,
    secondary: Color
): List<Color> = when (palette) {
    VisualizerColorPalette.THEME_ACCENT -> listOf(accent, lerp(accent, secondary, 0.5f), secondary)
    VisualizerColorPalette.NEON_AURORA -> listOf(Color(0xFF00F5D4), Color(0xFF00BBF9), Color(0xFF9B5DE5), Color(0xFFF15BB5))
    VisualizerColorPalette.SUNSET_FIRE -> listOf(Color(0xFFFF4D6D), Color(0xFFFF8C42), Color(0xFFFFD166))
    VisualizerColorPalette.OCEAN_CYBER -> listOf(Color(0xFF00B4D8), Color(0xFF48CAE4), Color(0xFF72EFDD), Color(0xFF4361EE))
    VisualizerColorPalette.RAINBOW -> listOf(
        Color(0xFFFF4D6D),
        Color(0xFFFF9F1C),
        Color(0xFFFFE66D),
        Color(0xFF2EC4B6),
        Color(0xFF3A86FF),
        Color(0xFF9B5DE5)
    )
}

private fun samplePalette(colors: List<Color>, t: Float): Color {
    if (colors.isEmpty()) return Color.White
    if (colors.size == 1) return colors[0]
    val clamped = t.coerceIn(0f, 1f)
    val scaled = clamped * (colors.size - 1)
    val idx = scaled.toInt().coerceIn(0, colors.lastIndex - 1)
    val frac = scaled - idx
    return lerp(colors[idx], colors[idx + 1], frac)
}
