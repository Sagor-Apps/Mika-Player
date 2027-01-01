package dev.sagor.mika.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Shared compact toggle switch used across Mika Player with a tactile "squash & stretch"
 * animation on every state change while preserving an accessible 48dp touch target.
 */
@Composable
fun MikaSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null
) {
    val effectiveInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val isPressed by effectiveInteraction.collectIsPressedAsState()

    val squashScaleX = remember { Animatable(1f) }
    val squashScaleY = remember { Animatable(1f) }
    val firstComposition = remember { androidx.compose.runtime.mutableStateOf(true) }

    LaunchedEffect(checked) {
        if (firstComposition.value) {
            firstComposition.value = false
            return@LaunchedEffect
        }
        launch {
            squashScaleX.snapTo(1.22f)
            squashScaleX.animateTo(
                1f,
                spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium)
            )
        }
        launch {
            squashScaleY.snapTo(0.76f)
            squashScaleY.animateTo(
                1f,
                spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    val pressScaleX by animateFloatAsState(
        targetValue = if (isPressed) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "mika_switch_press_x"
    )
    val pressScaleY by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "mika_switch_press_y"
    )

    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
            !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            checked -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        },
        animationSpec = tween(180),
        label = "mika_switch_track"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            checked -> Color.Transparent
            !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        },
        animationSpec = tween(180),
        label = "mika_switch_border"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked -> MaterialTheme.colorScheme.onPrimary
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "mika_switch_thumb"
    )

    val thumbOffsetX by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "mika_switch_offset"
    )
    val thumbWidth by animateDpAsState(
        targetValue = when {
            isPressed -> 24.dp
            checked -> 20.dp
            else -> 16.dp
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "mika_switch_thumb_w"
    )
    val thumbHeight by animateDpAsState(
        targetValue = when {
            isPressed -> 18.dp
            checked -> 20.dp
            else -> 16.dp
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "mika_switch_thumb_h"
    )

    val toggleModifier = if (onCheckedChange != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = effectiveInteraction,
                indication = null,
                onValueChange = onCheckedChange
            )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(toggleModifier)
            .alpha(if (enabled) 1f else 0.6f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(46.dp)
                .height(26.dp)
                .graphicsLayer {
                    scaleX = squashScaleX.value * pressScaleX
                    scaleY = squashScaleY.value * pressScaleY
                }
                .clip(CircleShape)
                .background(trackColor)
                .border(1.2.dp, borderColor, CircleShape)
                .padding(horizontal = 3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffsetX + (20.dp - thumbWidth) / 2f)
                    .size(width = thumbWidth, height = thumbHeight)
                    .clip(CircleShape)
                    .background(thumbColor),
                contentAlignment = Alignment.Center
            ) {
                thumbContent?.invoke()
            }
        }
    }
}

