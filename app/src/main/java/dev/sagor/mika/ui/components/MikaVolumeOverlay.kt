package dev.sagor.mika.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import kotlin.math.roundToInt

object MikaVolumeBoostMath {
    const val MAX_BOOST_PREAMP_DB = 12f

    fun volumePctToSystemVolume(volumePct: Int, maxSystemVol: Int): Int {
        if (maxSystemVol <= 0) return 0
        val base = volumePct.coerceIn(0, 100)
        return ((base / 100f) * maxSystemVol).roundToInt().coerceIn(0, maxSystemVol)
    }

    fun volumePctToBoostPreAmpDb(volumePct: Int): Float {
        val clamped = volumePct.coerceIn(0, 200)
        return if (clamped <= 100) 0f else ((clamped - 100) / 100f) * MAX_BOOST_PREAMP_DB
    }

    fun computeVolumePct(
        systemVol: Int,
        maxSystemVol: Int,
        loudnessEnabled: Boolean,
        preAmpDb: Float
    ): Int {
        val base = if (maxSystemVol <= 0) {
            100
        } else {
            ((systemVol.toFloat() / maxSystemVol) * 100f).roundToInt().coerceIn(0, 100)
        }
        val boost = if (base >= 99 && loudnessEnabled && preAmpDb > 0.05f) {
            ((preAmpDb / MAX_BOOST_PREAMP_DB) * 100f).roundToInt().coerceIn(0, 100)
        } else {
            0
        }
        return (base + boost).coerceIn(0, 200)
    }

    /** Maps a normalized bottom-to-top track fraction (0f..1f) linearly to 0..200%. */
    fun touchFractionToVolumePct(fraction: Float): Int {
        return (fraction.coerceIn(0f, 1f) * 200f).roundToInt().coerceIn(0, 200)
    }

    /** Maps a 0..200% volume value linearly to a bottom-to-top track fraction (0f..1f). */
    fun volumePctToTrackFraction(volumePct: Int): Float {
        return (volumePct.coerceIn(0, 200) / 200f).coerceIn(0f, 1f)
    }
}

/**
 * Custom in-app volume overlay supporting 0%..200% (0..100% system volume + 101..200% LoudnessEnhancer boost).
 * Uses a single continuous linear 0..200% vertical track (0% bottom, 100% midpoint, 200% top) so drag
 * gestures track linearly 1:1 with no sudden jumps.
 */
@Composable
fun MikaVolumeOverlay(
    visible: Boolean,
    volumePct: Int, // 0..200
    onVolumePctChange: (Int) -> Unit,
    onInteract: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clamped = volumePct.coerceIn(0, 200)
    val isBoosted = clamped > 100
    val isMuted = clamped == 0
    val accent = MaterialTheme.colorScheme.primary
    val boostColor = Color(0xFFFF7A2F)
    val muteColor = MaterialTheme.colorScheme.onSurfaceVariant
    val targetColor = when {
        isBoosted -> boostColor
        isMuted -> muteColor
        else -> accent
    }
    val activeColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "volume_active_color"
    )
    // Two-stage visual math:
    // Stage 1 (0..100%): bar fills 0f..1f in accent color.
    // Stage 2 (101..200%): bar resets from bottom and fills 0f..1f in boost orange gradient.
    var isDragging by remember { androidx.compose.runtime.mutableStateOf(false) }
    var dragPct by remember { mutableIntStateOf(clamped) }
    val displayPct = if (isDragging) dragPct else clamped
    val stageIsBoost = displayPct > 100
    val targetStageFill = if (stageIsBoost) {
        ((displayPct - 100) / 100f).coerceIn(0f, 1f)
    } else {
        (displayPct / 100f).coerceIn(0f, 1f)
    }
    val animatedStageFill by animateFloatAsState(
        targetValue = targetStageFill,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "volume_stage_fill"
    )
    val displayFill = if (isDragging) targetStageFill else animatedStageFill

    val haptics = LocalHapticFeedback.current
    var lastNonZeroVolume by remember { mutableIntStateOf(if (clamped > 0) clamped else 60) }
    var lastHapticMilestone by remember { mutableIntStateOf(-1) }
    if (clamped > 0) {
        lastNonZeroVolume = clamped
    }

    val cornerDp = LocalMikaColors.current.cornerRadiusDp.coerceIn(18, 32).dp

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            initialOffsetX = { it / 2 }
        ),
        exit = fadeOut() + slideOutHorizontally(
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            targetOffsetX = { it / 2 }
        ),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(cornerDp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            border = BorderStroke(
                width = if (displayPct > 100) 1.5.dp else 1.dp,
                color = activeColor.copy(alpha = if (displayPct > 100) 0.65f else 0.30f)
            ),
            tonalElevation = 10.dp,
            shadowElevation = 14.dp,
            modifier = Modifier
                .width(72.dp)
                .testTag("mika_volume_overlay")
        ) {
            Column(
                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = activeColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "$displayPct%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = activeColor,
                        maxLines = 1,
                        modifier = Modifier
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("mika_volume_overlay_pct")
                    )
                }

                // Clear stage indicator badge so user knows whether 0-100 or 100-200 boost stage is active
                AnimatedVisibility(
                    visible = displayPct > 100,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = boostColor.copy(alpha = 0.18f),
                        border = BorderStroke(0.75.dp, boostColor.copy(alpha = 0.45f))
                    ) {
                        val boostDb = MikaVolumeBoostMath.volumePctToBoostPreAmpDb(displayPct)
                        Text(
                            text = "BOOST +${boostDb.roundToInt()}dB",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.2.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = boostColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                // Two-stage vertical slider track (1:1 linear drag response without jumps or middle divider)
                var trackHeightPx by remember { mutableFloatStateOf(1f) }
                val latestOnChange by rememberUpdatedState(onVolumePctChange)
                val latestOnInteract by rememberUpdatedState(onInteract)

                val trackVisualHeightDp = 188.dp
                val thumbSizeDp = 16.dp
                val usableTravelDp = (trackVisualHeightDp - thumbSizeDp).value
                val density = androidx.compose.ui.platform.LocalDensity.current
                val halfThumbPx = with(density) { (thumbSizeDp / 2f).toPx() }

                // Latch drag starting value so vertical drag delta moves smoothly and never jumps
                val latestClamped by rememberUpdatedState(clamped)
                var dragAccumStartPct by remember { mutableIntStateOf(clamped) }
                var dragStartY by remember { mutableFloatStateOf(0f) }

                fun updateFromTapY(y: Float) {
                    val usablePx = (trackHeightPx - halfThumbPx * 2f).coerceAtLeast(1f)
                    val frac = 1f - ((y - halfThumbPx) / usablePx).coerceIn(0f, 1f)
                    val newPct = if (latestClamped > 100) {
                        (100 + (frac * 100f).roundToInt()).coerceIn(100, 200)
                    } else {
                        (frac * 100f).roundToInt().coerceIn(0, 100)
                    }
                    dragPct = newPct
                    latestOnInteract()
                    latestOnChange(newPct)
                }

                fun updateFromDragDelta(currentY: Float) {
                    val usablePx = (trackHeightPx - halfThumbPx * 2f).coerceAtLeast(1f)
                    // Moving finger up by one full track height increases volume by 100% (one full stage)
                    val deltaFrac = (dragStartY - currentY) / usablePx
                    val newPct = (dragAccumStartPct + (deltaFrac * 100f).roundToInt()).coerceIn(0, 200)
                    if (newPct != dragPct) {
                        dragPct = newPct
                        val milestone = when (newPct) {
                            0 -> 0
                            100 -> 100
                            200 -> 200
                            else -> -1
                        }
                        if (milestone != -1 && milestone != lastHapticMilestone) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        lastHapticMilestone = milestone
                        latestOnInteract()
                        latestOnChange(newPct)
                    }
                }

                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(trackVisualHeightDp)
                        .onSizeChanged { trackHeightPx = it.height.toFloat() }
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                isDragging = false
                                updateFromTapY(offset.y)
                            }
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { start ->
                                    isDragging = true
                                    dragAccumStartPct = latestClamped
                                    dragStartY = start.y
                                    dragPct = latestClamped
                                    latestOnInteract()
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                                onVerticalDrag = { change, _ ->
                                    change.consume()
                                    updateFromDragDelta(change.position.y)
                                }
                            )
                        }
                        .testTag("mika_volume_overlay_track"),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    // Recessed track capsule
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                if (stageIsBoost) boostColor.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                            )
                    )
                    // Single active-stage fill (Stage 1: 0..100% accent; Stage 2: 100..200% boost orange)
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .fillMaxHeight(displayFill.coerceIn(0f, 1f))
                            .clip(CircleShape)
                            .background(
                                if (stageIsBoost) {
                                    Brush.verticalGradient(listOf(boostColor, Color(0xFFFFB020)))
                                } else {
                                    Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.72f)))
                                }
                            )
                    )
                    // Thumb dot aligned 1:1 with active stage fill
                    val thumbBottomPadding = (displayFill.coerceIn(0f, 1f) * usableTravelDp).dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = thumbBottomPadding)
                            .size(thumbSizeDp)
                            .shadow(3.dp, CircleShape)
                            .clip(CircleShape)
                            .background(Color.White)
                            .padding(3.dp)
                            .clip(CircleShape)
                            .background(activeColor)
                    )
                }

                // Interactive Mute / Unmute Button (48.dp touch target)
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onInteract()
                        if (isMuted) {
                            onVolumePctChange(lastNonZeroVolume.coerceIn(10, 200))
                        } else {
                            onVolumePctChange(0)
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mika_volume_overlay_mute_button")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = activeColor.copy(alpha = 0.14f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isMuted) MikaIcons.VolumeMute else MikaIcons.VolumeHigh,
                                contentDescription = if (isMuted) "Unmute volume" else "Mute volume",
                                tint = activeColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
