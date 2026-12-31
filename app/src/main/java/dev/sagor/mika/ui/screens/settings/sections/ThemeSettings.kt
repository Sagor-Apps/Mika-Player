package dev.sagor.mika.ui.screens.settings.sections

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sagor.mika.model.AccentPalette
import dev.sagor.mika.model.AppBackgroundWallpaper
import dev.sagor.mika.model.AppSettings
import dev.sagor.mika.model.GradientStyle
import dev.sagor.mika.model.ThemeMode
import dev.sagor.mika.ui.components.AppWallpaperBackground
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.screens.CompactSlimSlider
import dev.sagor.mika.ui.screens.settings.AccentColorPickerCard
import dev.sagor.mika.ui.screens.settings.ColorSwatchSettingRow
import dev.sagor.mika.ui.screens.settings.ExtrasSwitchRow
import dev.sagor.mika.ui.screens.settings.HighlightableSectionWrapper
import dev.sagor.mika.ui.screens.settings.SettingsHighlightableRow
import dev.sagor.mika.ui.screens.settings.SettingsSectionCard
import dev.sagor.mika.ui.screens.settings.SettingsSwitchRow
import dev.sagor.mika.ui.screens.settings.components.SettingsDropdownOption
import dev.sagor.mika.ui.screens.settings.components.SettingsDropdownRow
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.mikaScaledIcon

internal fun LazyListScope.settingsThemeCategoryItems(
    settings: AppSettings,
    accent: Color,
    activeHighlightKey: String?,
    showCustomColorPicker: Boolean,
    onToggleCustomColorPicker: () -> Unit,
    onShowCustomColorPicker: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentColor: (String) -> Unit,
    onSetCustomAccentColor: (Long) -> Unit,
    onSetGradientStyle: (GradientStyle) -> Unit,
    onSetGradientTargets: (Boolean, Boolean, Boolean) -> Unit,
    onSetAutoColoring: (Boolean) -> Unit,
    onSetPickColorsFromWallpaper: (Boolean) -> Unit,
    onSetForceMiniPlayerTrackColors: (Boolean) -> Unit,
    onSetUsePitchBlack: (Boolean) -> Unit,
    onOpenLightColorPicker: () -> Unit,
    onOpenDarkColorPicker: () -> Unit,
    onSetApplyColorOnApp: (Boolean) -> Unit,
    onSetApplyColorOnPlayer: (Boolean) -> Unit,
    onSetAppBackgroundWallpaper: (AppBackgroundWallpaper) -> Unit,
    onSetAppBackgroundApplyTarget: (dev.sagor.mika.model.BackgroundApplyTarget) -> Unit,
    onSetAppBackgroundBlurEnabled: (Boolean) -> Unit,
    onSetAppBackgroundBlurIntensity: (Float) -> Unit,
    onSetAppBackgroundAnimated: (Boolean) -> Unit = {},
    onSetAppBackgroundAnimationSpeed: (Float) -> Unit = {},
    onOpenBackgrounds: () -> Unit = {}
) {
    item {
        val isAmoledActive = settings.themeMode == ThemeMode.DARK && settings.usePitchBlack
        val activeModeLabel = when {
            isAmoledActive -> "AMOLED"
            settings.themeMode == ThemeMode.DARK -> "Dark"
            settings.themeMode == ThemeMode.LIGHT -> "Light"
            else -> "System"
        }
        val lightCustomColor = if (settings.customAccentArgb != 0L) Color(settings.customAccentArgb.toInt()) else MaterialTheme.colorScheme.primary
        val darkCustomColor = if (settings.customDarkAccentArgb != 0L) Color(settings.customDarkAccentArgb.toInt()) else LocalMikaColors.current.accentSecondary

        SettingsSectionCard(
            title = "Theme & Colors",
            highlighted = activeHighlightKey == "theme_colors"
        ) {
            // Compact live theme preview strip
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = when {
                    isAmoledActive -> Color.Black
                    settings.themeMode == ThemeMode.DARK -> Color(0xFF14171F)
                    settings.themeMode == ThemeMode.LIGHT -> Color(0xFFF6F7FB)
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = accent.copy(alpha = if (isAmoledActive) 0.45f else 0.25f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(accent, LocalMikaColors.current.accentSecondary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    isAmoledActive -> MikaIcons.Moon
                                    settings.themeMode == ThemeMode.LIGHT -> MikaIcons.Sun
                                    settings.themeMode == ThemeMode.DARK -> MikaIcons.Moon
                                    else -> MikaIcons.SystemTheme
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(mikaScaledIcon(19.dp))
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$activeModeLabel Theme",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = when {
                                    settings.themeMode == ThemeMode.LIGHT -> Color(0xFF14171F)
                                    settings.themeMode == ThemeMode.DARK -> Color(0xFFF4F6FA)
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isAmoledActive) "Pure black surfaces · OLED friendly" else "Live palette across player & library",
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    settings.themeMode == ThemeMode.LIGHT -> Color(0xFF5A6270)
                                    settings.themeMode == ThemeMode.DARK -> Color(0xFFA0A8B8)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(lightCustomColor)
                                .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                        )
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(darkCustomColor)
                                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                    }
                }
            }

            SettingsHighlightableRow(highlighted = activeHighlightKey == "theme_mode" || activeHighlightKey == "pitch_black") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    // Row 1: System sits alone on its own full-width row
                    val isSystemSelected = settings.themeMode == ThemeMode.SYSTEM
                    Surface(
                        onClick = { onSetThemeMode(ThemeMode.SYSTEM) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSystemSelected) {
                            accent.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                        },
                        border = BorderStroke(
                            width = if (isSystemSelected) 1.6.dp else 1.dp,
                            color = if (isSystemSelected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("theme_mode_SYSTEM")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (isSystemSelected) accent else MaterialTheme.colorScheme.surface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = MikaIcons.SystemTheme,
                                        contentDescription = "System Default",
                                        tint = if (isSystemSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(mikaScaledIcon(19.dp))
                                    )
                                }
                                Column {
                                    Text(
                                        text = "System",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSystemSelected) accent else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Follow device light & dark schedule",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSystemSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = MikaIcons.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Row 2: Light / Dark / Amoled sit together cleanly below
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        data class ModeTileSpec(
                            val label: String,
                            val icon: androidx.compose.ui.graphics.vector.ImageVector,
                            val selected: Boolean,
                            val testTag: String,
                            val swatchBg: Color,
                            val swatchRing: Color,
                            val onClick: () -> Unit
                        )
                        val modeTiles = listOf(
                            ModeTileSpec(
                                label = "Light",
                                icon = MikaIcons.Sun,
                                selected = settings.themeMode == ThemeMode.LIGHT,
                                testTag = "theme_mode_LIGHT",
                                swatchBg = Color(0xFFF6F7FB),
                                swatchRing = Color(0xFFD0D5E0),
                                onClick = { onSetThemeMode(ThemeMode.LIGHT) }
                            ),
                            ModeTileSpec(
                                label = "Dark",
                                icon = MikaIcons.Moon,
                                selected = settings.themeMode == ThemeMode.DARK && !settings.usePitchBlack,
                                testTag = "theme_mode_DARK",
                                swatchBg = Color(0xFF1A1E29),
                                swatchRing = Color(0xFF394154),
                                onClick = {
                                    onSetUsePitchBlack(false)
                                    onSetThemeMode(ThemeMode.DARK)
                                }
                            ),
                            ModeTileSpec(
                                label = "Amoled",
                                icon = MikaIcons.Moon,
                                selected = settings.themeMode == ThemeMode.DARK && settings.usePitchBlack,
                                testTag = "theme_mode_AMOLED",
                                swatchBg = Color(0xFF000000),
                                swatchRing = Color(0xFF2B2F3A),
                                onClick = {
                                    onSetUsePitchBlack(true)
                                    onSetThemeMode(ThemeMode.DARK)
                                }
                            )
                        )
                        modeTiles.forEach { tile ->
                            Surface(
                                onClick = tile.onClick,
                                shape = RoundedCornerShape(16.dp),
                                color = if (tile.selected) {
                                    accent.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                                },
                                border = BorderStroke(
                                    width = if (tile.selected) 1.6.dp else 1.dp,
                                    color = if (tile.selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(tile.testTag)
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (tile.selected) accent else tile.swatchBg)
                                            .border(
                                                width = if (tile.selected) 2.dp else 1.dp,
                                                color = if (tile.selected) accent.copy(alpha = 0.35f) else tile.swatchRing,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = tile.icon,
                                            contentDescription = tile.label,
                                            tint = when {
                                                tile.selected -> MaterialTheme.colorScheme.onPrimary
                                                tile.label == "Light" -> Color(0xFF374151)
                                                else -> Color(0xFFE5E7EB)
                                            },
                                            modifier = Modifier.size(mikaScaledIcon(18.dp))
                                        )
                                    }
                                    Text(
                                        text = tile.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (tile.selected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (tile.selected) accent else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Accent Color — refined preset swatches only (Color Picker moved to Custom Color)
            SettingsHighlightableRow(highlighted = activeHighlightKey == "accent_color") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Accent Color",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (settings.autoColoring) {
                                    "Preset fallback when paused or untagged"
                                } else {
                                    "Choose a curated signature palette"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("accent_color_row")
                ) {
                    items(AccentPalette.options, key = { it.id }) { option ->
                        val selected = settings.accentColorId == option.id
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(62.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSetAccentColor(option.id) }
                                .padding(vertical = 4.dp)
                                .testTag("accent_${option.id}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) option.color.copy(alpha = 0.16f)
                                        else Color.Transparent
                                    )
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) option.color
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        shape = CircleShape
                                    )
                                    .padding(if (selected) 4.dp else 3.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(if (selected) 36.dp else 38.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    option.color,
                                                    option.color.copy(alpha = 0.82f)
                                                )
                                            )
                                        )
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = MikaIcons.Check,
                                            contentDescription = option.name,
                                            tint = if (option.color.luminance() > 0.56f) {
                                                Color(0xFF14171F)
                                            } else {
                                                Color.White
                                            },
                                            modifier = Modifier.size(mikaScaledIcon(19.dp))
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = option.name.substringBefore(" "),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) option.color else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Promoted Custom Color section — Color Picker works ONLY for these Custom Color swatches
            SettingsHighlightableRow(
                highlighted = activeHighlightKey == "default_light_color" || activeHighlightKey == "default_dark_color"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Custom Color",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Fine-tune separate Light & Dark colors",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            onClick = onToggleCustomColorPicker,
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                            modifier = Modifier.testTag("toggle_custom_color_picker")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = MikaIcons.Palette,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Color Picker",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = onOpenLightColorPicker,
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                            border = BorderStroke(
                                width = if (settings.themeMode == ThemeMode.LIGHT) 1.5.dp else 1.dp,
                                color = if (settings.themeMode == ThemeMode.LIGHT) lightCustomColor
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("default_light_color_row")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(lightCustomColor)
                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = MikaIcons.Sun,
                                        contentDescription = "Custom Color Light",
                                        tint = if (lightCustomColor.luminance() > 0.56f) Color(0xFF14171F) else Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Custom Color",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Light Mode",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = onOpenDarkColorPicker,
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                            border = BorderStroke(
                                width = if (settings.themeMode == ThemeMode.DARK) 1.5.dp else 1.dp,
                                color = if (settings.themeMode == ThemeMode.DARK) darkCustomColor
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("default_dark_color_row")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(darkCustomColor)
                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = MikaIcons.Moon,
                                        contentDescription = "Custom Color Dark",
                                        tint = if (darkCustomColor.luminance() > 0.56f) Color(0xFF14171F) else Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Custom Color",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Dark Mode",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    item {
        SettingsSectionCard(
            title = "Gradients",
            highlighted = activeHighlightKey == "gradients"
        ) {
            SettingsHighlightableRow(highlighted = activeHighlightKey == "gradient_style") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsDropdownRow(
                        title = "Gradient Style",
                        selectedValue = settings.gradientStyle,
                        options = GradientStyle.entries.map { style ->
                            SettingsDropdownOption(
                                value = style,
                                label = style.label,
                                testTag = "gradient_style_${style.name.lowercase()}"
                            )
                        },
                        onSelect = onSetGradientStyle,
                        leadingIcon = MikaIcons.Brush,
                        rowTestTag = "gradient_style_dropdown",
                        popupTestTag = "gradient_style_popup"
                    )
                    Text(
                        text = when (settings.gradientStyle) {
                            GradientStyle.NONE -> "Flat crisp M3 surfaces without gradient overlays."
                            GradientStyle.SUBTLE_LINEAR -> "Smooth diagonal sheen tuned from your accent hue."
                            GradientStyle.AURORA_DUAL -> "Rich multi-point ambient blend reacting to artwork & theme."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SettingsHighlightableRow(highlighted = activeHighlightKey == "gradient_mini_player") {
                SettingsSwitchRow(
                    title = "Gradient on Mini-Player",
                    checked = settings.applyGradientToMiniPlayer,
                    onCheckedChange = {
                        onSetGradientTargets(
                            it,
                            settings.applyGradientToFullPlayer,
                            settings.applyGradientToSurfaces
                        )
                    }
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "gradient_full_player") {
                SettingsSwitchRow(
                    title = "Gradient on Full-Screen Player",
                    checked = settings.applyGradientToFullPlayer,
                    onCheckedChange = {
                        onSetGradientTargets(
                            settings.applyGradientToMiniPlayer,
                            it,
                            settings.applyGradientToSurfaces
                        )
                    }
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "gradient_library_cards") {
                SettingsSwitchRow(
                    title = "Gradient on Library Cards",
                    checked = settings.applyGradientToSurfaces,
                    onCheckedChange = {
                        onSetGradientTargets(
                            settings.applyGradientToMiniPlayer,
                            settings.applyGradientToFullPlayer,
                            it
                        )
                    }
                )
            }
        }
    }

    item {
        HighlightableSectionWrapper(highlighted = activeHighlightKey == "color_extras") {
            ColorAndThemeExtrasCard(
                settings = settings,
                activeHighlightKey = activeHighlightKey,
                onToggleAutoColoring = onSetAutoColoring,
                onTogglePickColorsFromWallpaper = onSetPickColorsFromWallpaper,
                onToggleForceMiniPlayerTrackColors = onSetForceMiniPlayerTrackColors,
                onToggleUsePitchBlack = onSetUsePitchBlack,
                onOpenLightColorPicker = onOpenLightColorPicker,
                onOpenDarkColorPicker = onOpenDarkColorPicker,
                onToggleApplyColorOnApp = onSetApplyColorOnApp,
                onToggleApplyColorOnPlayer = onSetApplyColorOnPlayer
            )
        }
    }

    item {
        SettingsSectionCard(
            title = "App Background & Wallpaper",
            highlighted = activeHighlightKey == "app_wallpaper"
        ) {
            Text(
                text = "One shared code-drawn background in your theme colors — apply it to the app, full player, or both.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                onClick = onOpenBackgrounds,
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_backgrounds_grid_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = MikaIcons.GridView,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(mikaScaledIcon(18.dp))
                        )
                        Text(
                            text = "Browse All Backgrounds",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = accent
                        )
                    }
                    Icon(
                        imageVector = MikaIcons.ArrowRight,
                        contentDescription = "Open Backgrounds page",
                        tint = accent,
                        modifier = Modifier.size(mikaScaledIcon(18.dp))
                    )
                }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_wallpaper_row")
            ) {
                items(AppBackgroundWallpaper.entries, key = { it.name }) { option ->
                    val selected = settings.appBackgroundWallpaper == option
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .width(84.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSetAppBackgroundWallpaper(option) }
                            .padding(2.dp)
                            .testTag("app_wallpaper_${option.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 76.dp, height = 104.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(12.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (option == AppBackgroundWallpaper.NONE) {
                                Text(
                                    text = "Off",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                AppWallpaperBackground(
                                    wallpaper = option,
                                    blurEnabled = settings.appBackgroundBlurEnabled,
                                    blurIntensity = settings.appBackgroundBlurIntensity,
                                    isPreview = true,
                                    modifier = Modifier.fillMaxWidth().height(104.dp)
                                )
                            }
                        }
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (settings.appBackgroundWallpaper != AppBackgroundWallpaper.NONE) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Text(
                    text = "Apply background to",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_wallpaper_target_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    dev.sagor.mika.model.BackgroundApplyTarget.entries.forEach { target ->
                        val isSelected = settings.appBackgroundApplyTarget == target
                        Surface(
                            onClick = { onSetAppBackgroundApplyTarget(target) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("app_wallpaper_target_${target.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = target.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                SettingsSwitchRow(
                    title = "Blur background",
                    checked = settings.appBackgroundBlurEnabled,
                    onCheckedChange = onSetAppBackgroundBlurEnabled
                )
                AnimatedVisibility(visible = settings.appBackgroundBlurEnabled) {
                    val showBlurDialog = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    dev.sagor.mika.ui.components.MikaSliderSettingRow(
                        title = "Blur intensity",
                        valueText = "${(settings.appBackgroundBlurIntensity * 100).toInt()}%",
                        icon = MikaIcons.Brush,
                        accentColor = accent,
                        onClick = { showBlurDialog.value = true },
                        modifier = Modifier.testTag("app_wallpaper_blur_row")
                    )
                    if (showBlurDialog.value) {
                        dev.sagor.mika.ui.components.MikaSliderSettingDialog(
                            title = "Blur intensity",
                            subtitle = "Softness applied to wallpaper background",
                            value = settings.appBackgroundBlurIntensity,
                            valueRange = 0f..1f,
                            defaultValue = 0.35f,
                            formatValue = { "${(it * 100).toInt()}%" },
                            presets = listOf(
                                dev.sagor.mika.ui.components.SliderPresetOption("Subtle", 0.2f),
                                dev.sagor.mika.ui.components.SliderPresetOption("Medium", 0.5f),
                                dev.sagor.mika.ui.components.SliderPresetOption("Heavy", 0.85f)
                            ),
                            icon = MikaIcons.Brush,
                            accentColor = accent,
                            onConfirm = onSetAppBackgroundBlurIntensity,
                            onDismiss = { showBlurDialog.value = false },
                            testTagPrefix = "app_wallpaper_blur_dialog"
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                SettingsSwitchRow(
                    title = "Animated background",
                    checked = settings.appBackgroundAnimated,
                    onCheckedChange = onSetAppBackgroundAnimated
                )
                AnimatedVisibility(visible = settings.appBackgroundAnimated) {
                    val showSpeedDialog = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    dev.sagor.mika.ui.components.MikaSliderSettingRow(
                        title = "Animation speed",
                        valueText = String.format(java.util.Locale.US, "%.1fx", settings.appBackgroundAnimationSpeed),
                        icon = MikaIcons.MagicPen,
                        accentColor = accent,
                        onClick = { showSpeedDialog.value = true },
                        modifier = Modifier.testTag("app_wallpaper_speed_row")
                    )
                    if (showSpeedDialog.value) {
                        dev.sagor.mika.ui.components.MikaSliderSettingDialog(
                            title = "Animation speed",
                            subtitle = "Speed of ambient wallpaper motion and glow",
                            value = settings.appBackgroundAnimationSpeed,
                            valueRange = 0.3f..2.5f,
                            defaultValue = 1.0f,
                            formatValue = { String.format(java.util.Locale.US, "%.1fx", it) },
                            presets = listOf(
                                dev.sagor.mika.ui.components.SliderPresetOption("Calm", 0.5f),
                                dev.sagor.mika.ui.components.SliderPresetOption("Normal", 1.0f),
                                dev.sagor.mika.ui.components.SliderPresetOption("Lively", 1.8f)
                            ),
                            icon = MikaIcons.MagicPen,
                            accentColor = accent,
                            onConfirm = onSetAppBackgroundAnimationSpeed,
                            onDismiss = { showSpeedDialog.value = false },
                            testTagPrefix = "app_wallpaper_speed_dialog"
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorAndThemeExtrasCard(
    settings: AppSettings,
    activeHighlightKey: String? = null,
    onToggleAutoColoring: (Boolean) -> Unit,
    onTogglePickColorsFromWallpaper: (Boolean) -> Unit,
    onToggleForceMiniPlayerTrackColors: (Boolean) -> Unit,
    onToggleUsePitchBlack: (Boolean) -> Unit,
    onOpenLightColorPicker: () -> Unit,
    onOpenDarkColorPicker: () -> Unit,
    onToggleApplyColorOnApp: (Boolean) -> Unit = {},
    onToggleApplyColorOnPlayer: (Boolean) -> Unit = {}
) {
    val lightColor = if (settings.customAccentArgb != 0L) Color(settings.customAccentArgb.toInt()) else MaterialTheme.colorScheme.primary
    val darkColor = if (settings.customDarkAccentArgb != 0L) Color(settings.customDarkAccentArgb.toInt()) else LocalMikaColors.current.accentSecondary

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            SettingsHighlightableRow(highlighted = activeHighlightKey == "auto_coloring") {
                ExtrasSwitchRow(
                    icon = MikaIcons.Palette,
                    title = "Auto Coloring",
                    subtitle = "Derive harmonic player shades from track artwork",
                    checked = settings.autoColoring,
                    onCheckedChange = onToggleAutoColoring,
                    testTag = "auto_coloring_switch"
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "apply_color_app") {
                ExtrasSwitchRow(
                    icon = MikaIcons.Brush,
                    title = "Apply Theme Color to App",
                    subtitle = "Tint navigation bars, buttons, and cards across screens",
                    checked = settings.applyColorOnApp,
                    onCheckedChange = onToggleApplyColorOnApp,
                    testTag = "apply_color_app_switch"
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "apply_color_player") {
                ExtrasSwitchRow(
                    icon = MikaIcons.Disc,
                    title = "Apply Theme Color to Player",
                    subtitle = "Tint Full Player, Mini-Player, and artwork glow",
                    checked = settings.applyColorOnPlayer,
                    onCheckedChange = onToggleApplyColorOnPlayer,
                    testTag = "apply_color_player_switch"
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "wallpaper_colors") {
                ExtrasSwitchRow(
                    icon = MikaIcons.SystemTheme,
                    title = "Pick Colors from Device Wallpaper",
                    subtitle = null,
                    checked = settings.pickColorsFromWallpaper,
                    onCheckedChange = onTogglePickColorsFromWallpaper,
                    testTag = "wallpaper_colors_switch"
                )
            }
            SettingsHighlightableRow(highlighted = activeHighlightKey == "force_miniplayer_colors") {
                ExtrasSwitchRow(
                    icon = MikaIcons.Disc,
                    title = "Force miniplayer to follow track colors",
                    subtitle = "Overrides Auto Coloring, Wallpaper & Custom Color",
                    checked = settings.forceMiniPlayerTrackColors,
                    onCheckedChange = onToggleForceMiniPlayerTrackColors,
                    testTag = "force_miniplayer_colors_switch"
                )
            }
        }
    }
}
