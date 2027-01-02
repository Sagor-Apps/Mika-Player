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

private data class BeatRing(
    var centerX: Float,
    var radius: Float,
    var maxRadius: Float,
    var alpha: Float,
    var colorT: Float
)

/**
 * Full-width audio visualizer rendered flush from the very bottom of the Full Player.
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
            0.22f + (abs(hash % 50) / 100f)
        }
    }

    val renderedBands = remember { FloatArray(bandCount) { 0.12f } }
    val peakHold = remember { FloatArray(bandCount) { 0.12f } }
    val particles = remember {
        ArrayList<VisualizerParticle>(96).apply {
            val rng = Random(42)
            repeat(28) {
                add(
                    VisualizerParticle(
                        x = rng.nextFloat(),
                        y = rng.nextFloat(),
                        vx = (rng.nextFloat() - 0.5f) * 0.04f,
                        vy = -(0.06f + rng.nextFloat() * 0.12f),
                        radius = 1.4f + rng.nextFloat() * 2.2f,
                        life = rng.nextFloat() * 1.8f,
                        maxLife = 1.4f + rng.nextFloat() * 1.6f,
                        colorT = rng.nextFloat(),
                        isReactive = false
                    )
                )
            }
        }
    }
    val beatRings = remember { ArrayList<BeatRing>(12) }
    val frameTickState = remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }
    var bassEnergy by remember { mutableFloatStateOf(0f) }
    var smoothBass by remember { mutableFloatStateOf(0f) }
    var beatCooldown by remember { mutableFloatStateOf(0f) }
    var edgePulse by remember { mutableFloatStateOf(0f) }
    val rng = remember { Random(System.currentTimeMillis()) }

    val wavePath = remember { Path() }
    val waveFillPath = remember { Path() }
    val wavePath2 = remember { Path() }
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
                    phase += dt * 4.4f * latestSpeed.coerceIn(0.4f, 2.2f)
                }

                var lowSum = 0f
                val lowEnd = (bandCount / 4).coerceAtLeast(3)
                for (i in 0 until bandCount) {
                    val target = when {
                        !isPlaying -> 0.08f + barSeeds[i] * 0.12f
                        hasReal -> {
                            val mirroredIdx = if (i < bandCount / 2) {
                                (bandCount / 2 - 1 - i) * 2
                            } else {
                                (i - bandCount / 2) * 2 + 1
                            }.coerceIn(0, bandCount - 1)
                            val realVal = raw[i] * 0.70f + raw[mirroredIdx] * 0.30f
                            (0.08f + realVal * 0.92f * intensity).coerceIn(0.08f, 1.0f)
                        }
                        else -> 0.08f + sin(phase + i * 0.35f).toFloat() * 0.025f
                    }
                    if (i < lowEnd) lowSum += target

                    val cur = renderedBands[i]
                    val rate = if (target > cur) 38f else 18f
                    val alpha = 1f - exp(-rate * dt)
                    val nextVal = cur + (target - cur) * alpha
                    renderedBands[i] = nextVal

                    if (nextVal > peakHold[i]) {
                        peakHold[i] = nextVal
                    } else {
                        peakHold[i] = (peakHold[i] - dt * 0.42f).coerceAtLeast(nextVal)
                    }

                    if (!isPlaying) {
                        maxIdleDelta = max(maxIdleDelta, abs(target - nextVal))
                    }
                }

                val currentBass = (lowSum / lowEnd).coerceIn(0f, 1f)
                bassEnergy = currentBass
                val bassDelta = currentBass - smoothBass
                smoothBass += bassDelta * (1f - exp(-9f * dt))
                beatCooldown = (beatCooldown - dt).coerceAtLeast(0f)
                edgePulse = max(edgePulse - dt * 2.2f, currentBass * if (isPlaying) 1f else 0.25f)

                val beatTriggered = isPlaying && hasReal && bassDelta > 0.13f && currentBass > 0.36f && beatCooldown <= 0f
                if (beatTriggered) {
                    beatCooldown = 0.22f
                    edgePulse = 1f

                    if (cfg.visualizerBeatRings && beatRings.size < 10) {
                        beatRings.add(
                            BeatRing(
                                centerX = 0.22f + rng.nextFloat() * 0.56f,
                                radius = 0.03f,
                                maxRadius = 0.26f + currentBass * 0.22f,
                                alpha = 0.72f,
                                colorT = rng.nextFloat()
                            )
                        )
                    }

                    if (cfg.visualizerReactiveParticles && particles.size < 92) {
                        val burstCount = (4 + (currentBass * 8f).toInt()).coerceIn(4, 12)
                        repeat(burstCount) {
                            particles.add(
                                VisualizerParticle(
                                    x = 0.08f + rng.nextFloat() * 0.84f,
                                    y = 0.78f + rng.nextFloat() * 0.22f,
                                    vx = (rng.nextFloat() - 0.5f) * 0.26f,
                                    vy = -(0.32f + rng.nextFloat() * 0.58f * intensity),
                                    radius = 2.0f + rng.nextFloat() * 3.4f,
                                    life = 0f,
                                    maxLife = 0.55f + rng.nextFloat() * 0.55f,
                                    colorT = rng.nextFloat(),
                                    isReactive = true
                                )
                            )
                        }
                    }
                }

                // Update beat rings
                var rIdx = beatRings.lastIndex
                while (rIdx >= 0) {
                    val ring = beatRings[rIdx]
                    ring.radius += dt * 0.62f
                    ring.alpha = (1f - (ring.radius / ring.maxRadius)).coerceIn(0f, 1f) * 0.7f
                    if (ring.radius >= ring.maxRadius || ring.alpha <= 0.01f) {
                        beatRings.removeAt(rIdx)
                    }
                    rIdx--
                }

                // Update particles
                val speedBoost = if (isPlaying) 1f + currentBass * 1.1f else 0.25f
                var pIdx = particles.lastIndex
                while (pIdx >= 0) {
                    val p = particles[pIdx]
                    p.x += p.vx * dt * speedBoost
                    p.y += p.vy * dt * (if (p.isReactive) 1f else speedBoost)
                    p.life += dt
                    if (p.isReactive) {
                        p.vy += dt * 0.48f // subtle gravity on beat bursts
                        if (p.life >= p.maxLife || p.y < -0.15f || p.y > 1.15f) {
                            particles.removeAt(pIdx)
                        }
                    } else {
                        if (p.y < -0.08f || p.life >= p.maxLife) {
                            p.x = rng.nextFloat()
                            p.y = 1.02f + rng.nextFloat() * 0.12f
                            p.vx = (rng.nextFloat() - 0.5f) * 0.05f
                            p.vy = -(0.07f + rng.nextFloat() * 0.15f)
                            p.life = 0f
                            p.maxLife = 1.4f + rng.nextFloat() * 1.8f
                            p.colorT = rng.nextFloat()
                        }
                    }
                    pIdx--
                }

                frameTickState.intValue++
            }
            if (!isPlaying && maxIdleDelta < 0.002f && beatRings.isEmpty()) {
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

            val activeAlpha = if (isPlaying) 1f else 0.48f

            // Ambient bottom edge glow / side edge lights
            if (config.visualizerEdgeLights) {
                val leftColor = samplePalette(paletteColors, 0.08f)
                val rightColor = samplePalette(paletteColors, 0.92f)
                val pulseA = (0.14f + edgePulse * 0.36f) * activeAlpha
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to leftColor.copy(alpha = pulseA),
                        0.28f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to rightColor.copy(alpha = pulseA)
                    ),
                    size = Size(w, h)
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to samplePalette(paletteColors, 0.5f).copy(alpha = pulseA * 0.9f)
                    ),
                    size = Size(w, h)
                )
            }

            // Soft bottom floor glow
            if (config.visualizerGlow) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to samplePalette(paletteColors, 0.35f).copy(alpha = (0.05f + bassEnergy * 0.08f) * activeAlpha),
                        1f to samplePalette(paletteColors, 0.65f).copy(alpha = (0.14f + bassEnergy * 0.22f) * activeAlpha)
                    ),
                    size = Size(w, h)
                )
            }

            // Expanding beat rings
            if (config.visualizerBeatRings && beatRings.isNotEmpty()) {
                val ringAnchorY = h * 0.72f
                beatRings.forEach { ring ->
                    val ringColor = samplePalette(paletteColors, ring.colorT)
                    val radiusPx = ring.radius * w.coerceAtMost(h * 3.2f)
                    drawCircle(
                        color = ringColor.copy(alpha = ring.alpha * activeAlpha),
                        radius = radiusPx,
                        center = Offset(ring.centerX * w, ringAnchorY),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    if (config.visualizerGlow) {
                        drawCircle(
                            color = ringColor.copy(alpha = ring.alpha * 0.32f * activeAlpha),
                            radius = radiusPx,
                            center = Offset(ring.centerX * w, ringAnchorY),
                            style = Stroke(width = 6.dp.toPx())
                        )
                    }
                }
            }

            // Primary full visualizer geometry
            when (style) {
                FullVisualizerStyle.BARS -> {
                    val slotW = w / bandCount
                    val barW = (slotW * 0.62f).coerceIn(2.dp.toPx(), 10.dp.toPx())
                    val corner = CornerRadius(barW / 2f, barW / 2f)
                    val usableH = h * 0.90f
                    for (i in 0 until bandCount) {
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.45f)
                        val barH = (renderedBands[i] * usableH).coerceAtLeast(3.dp.toPx())
                        val x = i * slotW + (slotW - barW) / 2f
                        val topY = h - barH

                        if (config.visualizerGlow) {
                            drawRoundRect(
                                color = col.copy(alpha = 0.24f * activeAlpha),
                                topLeft = Offset(x - 1.5.dp.toPx(), topY - 2.dp.toPx()),
                                size = Size(barW + 3.dp.toPx(), barH + 2.dp.toPx()),
                                cornerRadius = corner
                            )
                        }

                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to col.copy(alpha = 0.98f * activeAlpha),
                                0.72f to col.copy(alpha = 0.76f * activeAlpha),
                                1f to col.copy(alpha = 0.34f * activeAlpha),
                                startY = topY,
                                endY = h
                            ),
                            topLeft = Offset(x, topY),
                            size = Size(barW, barH),
                            cornerRadius = corner
                        )

                        // Floating peak cap
                        val peakY = (h - peakHold[i] * usableH - 4.dp.toPx()).coerceIn(2.dp.toPx(), h - 4.dp.toPx())
                        drawRoundRect(
                            color = (if (isPlaying) col else fgSecondary).copy(alpha = 0.85f * activeAlpha),
                            topLeft = Offset(x, peakY),
                            size = Size(barW, 2.2.dp.toPx()),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                        )
                    }
                }

                FullVisualizerStyle.MIRRORED_BARS -> {
                    val slotW = w / bandCount
                    val barW = (slotW * 0.60f).coerceIn(2.dp.toPx(), 9.dp.toPx())
                    val corner = CornerRadius(barW / 2f, barW / 2f)
                    val centerY = h * 0.56f
                    val halfMax = h * 0.41f

                    // Subtle center horizon line
                    drawLine(
                        color = samplePalette(paletteColors, 0.5f).copy(alpha = 0.22f * activeAlpha),
                        start = Offset(0f, centerY),
                        end = Offset(w, centerY),
                        strokeWidth = 1.dp.toPx()
                    )

                    for (i in 0 until bandCount) {
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val col = if (isPlaying) samplePalette(paletteColors, t) else fgSecondary.copy(alpha = 0.45f)
                        val upH = (renderedBands[i] * halfMax).coerceAtLeast(2.dp.toPx())
                        val downH = (renderedBands[i] * halfMax * 0.72f).coerceAtLeast(2.dp.toPx())
                        val x = i * slotW + (slotW - barW) / 2f

                        if (config.visualizerGlow) {
                            drawRoundRect(
                                color = col.copy(alpha = 0.22f * activeAlpha),
                                topLeft = Offset(x - 1.5.dp.toPx(), centerY - upH - 1.dp.toPx()),
                                size = Size(barW + 3.dp.toPx(), upH + downH + 2.dp.toPx()),
                                cornerRadius = corner
                            )
                        }
                        // Upper bar
                        drawRoundRect(
                            color = col.copy(alpha = 0.94f * activeAlpha),
                            topLeft = Offset(x, centerY - upH),
                            size = Size(barW, upH),
                            cornerRadius = corner
                        )
                        // Mirrored lower reflection bar
                        drawRoundRect(
                            color = col.copy(alpha = 0.42f * activeAlpha),
                            topLeft = Offset(x, centerY + 1.5.dp.toPx()),
                            size = Size(barW, downH),
                            cornerRadius = corner
                        )
                    }
                }

                FullVisualizerStyle.WAVES -> {
                    val stepX = w / (bandCount - 1).coerceAtLeast(1)
                    val baseBrush = Brush.horizontalGradient(
                        paletteColors.map { it.copy(alpha = 0.92f * activeAlpha) }
                    )
                    val fillBrush = Brush.verticalGradient(
                        0f to samplePalette(paletteColors, 0.35f).copy(alpha = 0.46f * activeAlpha),
                        0.6f to samplePalette(paletteColors, 0.72f).copy(alpha = 0.24f * activeAlpha),
                        1f to samplePalette(paletteColors, 0.5f).copy(alpha = 0.06f * activeAlpha)
                    )

                    // Background harmonic wave
                    wavePath2.reset()
                    for (i in 0 until bandCount) {
                        val x = i * stepX
                        val revIdx = (bandCount - 1 - i).coerceIn(0, bandCount - 1)
                        val waveOffset = sin(phase * 0.9f + i * 0.42f).toFloat() * h * 0.06f
                        val y = (h - (renderedBands[revIdx] * h * 0.62f + h * 0.14f) + waveOffset)
                            .coerceIn(6.dp.toPx(), h - 2.dp.toPx())
                        if (i == 0) wavePath2.moveTo(x, y)
                        else {
                            val prevX = (i - 1) * stepX
                            val prevRev = (bandCount - i).coerceIn(0, bandCount - 1)
                            val prevOff = sin(phase * 0.9f + (i - 1) * 0.42f).toFloat() * h * 0.06f
                            val prevY = (h - (renderedBands[prevRev] * h * 0.62f + h * 0.14f) + prevOff)
                                .coerceIn(6.dp.toPx(), h - 2.dp.toPx())
                            wavePath2.cubicTo(
                                (prevX + x) * 0.5f, prevY,
                                (prevX + x) * 0.5f, y,
                                x, y
                            )
                        }
                    }
                    wavePath2.lineTo(w, h)
                    wavePath2.lineTo(0f, h)
                    wavePath2.close()
                    drawPath(
                        path = wavePath2,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.22f * activeAlpha) }
                        )
                    )

                    // Primary fluid wave
                    wavePath.reset()
                    waveFillPath.reset()
                    var prevX = 0f
                    var prevY = 0f
                    for (i in 0 until bandCount) {
                        val x = i * stepX
                        val ripple = sin(phase + i * 0.34f).toFloat() * h * 0.04f
                        val y = (h - (renderedBands[i] * h * 0.78f + h * 0.10f) + ripple)
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        if (i == 0) {
                            wavePath.moveTo(x, y)
                            waveFillPath.moveTo(x, y)
                        } else {
                            val cx = (prevX + x) * 0.5f
                            wavePath.cubicTo(cx, prevY, cx, y, x, y)
                            waveFillPath.cubicTo(cx, prevY, cx, y, x, y)
                        }
                        prevX = x
                        prevY = y
                    }
                    waveFillPath.lineTo(w, h)
                    waveFillPath.lineTo(0f, h)
                    waveFillPath.close()

                    drawPath(path = waveFillPath, brush = fillBrush)
                    if (config.visualizerGlow) {
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(
                                paletteColors.map { it.copy(alpha = 0.30f * activeAlpha) }
                            ),
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = wavePath,
                        brush = baseBrush,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                FullVisualizerStyle.OUTLINE -> {
                    val stepX = w / (bandCount - 1).coerceAtLeast(1)
                    outlinePath.reset()
                    waveFillPath.reset()
                    for (i in 0 until bandCount) {
                        val x = i * stepX
                        val y = (h - (renderedBands[i] * h * 0.84f + h * 0.08f))
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        if (i == 0) {
                            outlinePath.moveTo(x, y)
                            waveFillPath.moveTo(x, y)
                        } else {
                            outlinePath.lineTo(x, y)
                            waveFillPath.lineTo(x, y)
                        }
                    }
                    waveFillPath.lineTo(w, h)
                    waveFillPath.lineTo(0f, h)
                    waveFillPath.close()

                    drawPath(
                        path = waveFillPath,
                        brush = Brush.verticalGradient(
                            0f to samplePalette(paletteColors, 0.4f).copy(alpha = 0.22f * activeAlpha),
                            1f to Color.Transparent
                        )
                    )
                    if (config.visualizerGlow) {
                        drawPath(
                            path = outlinePath,
                            brush = Brush.horizontalGradient(
                                paletteColors.map { it.copy(alpha = 0.36f * activeAlpha) }
                            ),
                            style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = outlinePath,
                        brush = Brush.horizontalGradient(
                            paletteColors.map { it.copy(alpha = 0.98f * activeAlpha) }
                        ),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    // Subtle luminous vertex nodes along peaks
                    for (i in 0 until bandCount step 2) {
                        val x = i * stepX
                        val y = (h - (renderedBands[i] * h * 0.84f + h * 0.08f))
                            .coerceIn(4.dp.toPx(), h - 2.dp.toPx())
                        val t = i.toFloat() / (bandCount - 1).coerceAtLeast(1)
                        val nodeColor = samplePalette(paletteColors, t)
                        drawCircle(
                            color = nodeColor.copy(alpha = (0.55f + renderedBands[i] * 0.45f) * activeAlpha),
                            radius = 2.2.dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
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
                        sin(lifeFraction * PI).toFloat().coerceIn(0f, 1f) * 0.65f
                    }
                    val pColor = samplePalette(paletteColors, p.colorT)
                    val px = p.x.coerceIn(0f, 1f) * w
                    val py = p.y * h
                    val r = p.radius * dpScaleFactor(density) * (if (p.isReactive) (1f + bassEnergy * 0.45f) else 1f)
                    if (config.visualizerGlow) {
                        drawCircle(
                            color = pColor.copy(alpha = fade * 0.30f * activeAlpha),
                            radius = r * 2.1f,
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
