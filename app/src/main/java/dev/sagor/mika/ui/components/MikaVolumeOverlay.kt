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
    var isDragging by remember { androidx.compose.runtime.mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(MikaVolumeBoostMath.volumePctToTrackFraction(clamped)) }
    val targetFraction = MikaVolumeBoostMath.volumePctToTrackFraction(clamped)
    val animatedFill by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "volume_fill_fraction"
    )
    val displayFraction = if (isDragging) dragFraction else animatedFill
    val displayPct = if (isDragging) MikaVolumeBoostMath.touchFractionToVolumePct(dragFraction) else clamped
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
                .width(70.dp)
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
                            text = "+${boostDb.roundToInt()}dB",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.3.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = boostColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // Single continuous linear vertical slider track (0% bottom, 100% midpoint, 200% top)
                var trackHeightPx by remember { mutableFloatStateOf(1f) }
                val latestOnChange by rememberUpdatedState(onVolumePctChange)
                val latestOnInteract by rememberUpdatedState(onInteract)

                val trackVisualHeightDp = 188.dp
                val thumbSizeDp = 16.dp
                val usableTravelDp = (trackVisualHeightDp - thumbSizeDp).value
                val density = androidx.compose.ui.platform.LocalDensity.current
                val halfThumbPx = with(density) { (thumbSizeDp / 2f).toPx() }

                fun updateFromY(y: Float) {
                    val usablePx = (trackHeightPx - halfThumbPx * 2f).coerceAtLeast(1f)
                    val rawFrac = 1f - ((y - halfThumbPx) / usablePx).coerceIn(0f, 1f)
                    val newPct = MikaVolumeBoostMath.touchFractionToVolumePct(rawFrac)
                    val snappedFrac = MikaVolumeBoostMath.volumePctToTrackFraction(newPct)
                    dragFraction = snappedFrac
                    val milestone = when (newPct) {
                        0 -> 0
                        in 99..101 -> 100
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

                val baseFillFraction = displayFraction.coerceIn(0f, 0.5f) * 2f
                val boostFillFraction = ((displayFraction - 0.5f).coerceIn(0f, 0.5f)) * 2f

                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(trackVisualHeightDp)
                        .onSizeChanged { trackHeightPx = it.height.toFloat() }
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                isDragging = false
                                updateFromY(offset.y)
                            }
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { start ->
                                    isDragging = true
                                    updateFromY(start.y)
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                                onVerticalDrag = { change, _ ->
                                    change.consume()
                                    updateFromY(change.position.y)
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
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    )
                    // Lower half: 0%..100% fills bottom half smoothly in accent gradient
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .fillMaxHeight((baseFillFraction * 0.5f).coerceIn(0f, 0.5f))
                            .clip(RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp, topStart = if (boostFillFraction > 0.01f) 0.dp else 6.dp, topEnd = if (boostFillFraction > 0.01f) 0.dp else 6.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(accent, accent.copy(alpha = 0.72f))
                                )
                            )
                    )
                    // Upper half: 100%..200% continues upward from midpoint in boost gradient
                    if (boostFillFraction > 0.005f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = trackVisualHeightDp / 2f)
                                .width(12.dp)
                                .fillMaxHeight((boostFillFraction * 0.5f).coerceIn(0f, 0.5f))
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(boostColor, Color(0xFFFFB020))
                                    )
                                )
                        )
                    }
                    // Subtle 100% midpoint marker divider
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .width(24.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(
                                if (displayPct >= 100) Color.White.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
                            )
                    )
                    // Thumb dot aligned 1:1 with the linear 0..200% value
                    val thumbBottomPadding = (displayFraction.coerceIn(0f, 1f) * usableTravelDp).dp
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
