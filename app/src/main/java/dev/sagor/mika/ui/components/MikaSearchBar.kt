package dev.sagor.mika.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.mikaScaledIcon

/**
 * Shared polished pill-shaped search bar used across Search, Radio, Settings, and sheets.
 * Features an animated focus border, tinted leading icon badge, smooth clear button, and
 * consistent Material 3 surface depth.
 */
@Composable
fun MikaSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    inputTestTag: String = "search_input",
    clearTestTag: String? = null,
    height: Dp = 50.dp,
    focusRequester: FocusRequester? = null,
    onSubmit: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val isActive = isFocused || query.isNotEmpty()
    val accent = MaterialTheme.colorScheme.primary
    val secondaryAccent = LocalMikaColors.current.accentSecondary

    val containerColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bar_container"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) 1.6.dp else if (query.isNotEmpty()) 1.25.dp else 1.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bar_border_w"
    )
    val borderBrush = remember(isFocused, query.isNotEmpty(), accent, secondaryAccent) {
        when {
            isFocused -> Brush.horizontalGradient(
                listOf(accent.copy(alpha = 0.92f), secondaryAccent.copy(alpha = 0.82f))
            )
            query.isNotEmpty() -> Brush.horizontalGradient(
                listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.35f))
            )
            else -> null
        }
    }
    val restingBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
    val iconBadgeColor by animateColorAsState(
        targetValue = if (isActive) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bar_icon_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isActive) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bar_icon_tint"
    )

    MikaMorphismSurface(
        role = dev.sagor.mika.model.MorphismRole.LargeSurface,
        cornerRadius = height / 2,
        shape = RoundedCornerShape(height / 2),
        tintColor = if (isActive) accent else null,
        tintStrength = if (isFocused) 0.14f else if (query.isNotEmpty()) 0.10f else 0.05f,
        elevationDp = if (isFocused) 8.dp else 5.dp,
        borderWidth = if (isFocused) borderWidth else null,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(iconBadgeColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = MikaIcons.Search,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(mikaScaledIcon(18.dp))
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { onSubmit?.invoke() }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .onFocusChanged { isFocused = it.isFocused }
                        .testTag(inputTestTag)
                )
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn() + scaleIn(initialScale = 0.7f),
                exit = fadeOut() + scaleOut(targetScale = 0.7f)
            ) {
                IconButton(
                    onClick = {
                        if (onClear != null) onClear() else onQueryChange("")
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .then(if (clearTestTag != null) Modifier.testTag(clearTestTag) else Modifier)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = MikaIcons.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}
