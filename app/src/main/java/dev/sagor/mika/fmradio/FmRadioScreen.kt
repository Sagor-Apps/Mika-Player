package dev.sagor.mika.fmradio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sagor.mika.model.MorphismRole
import dev.sagor.mika.ui.components.MikaMorphismSurface
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.icons.RadioBrokenIcons
import dev.sagor.mika.ui.theme.LocalMikaHeadingFontFamily
import dev.sagor.mika.ui.theme.mikaCornerRadius
import dev.sagor.mika.ui.theme.mikaScaledIcon
import kotlin.math.roundToInt

/**
 * Fully isolated Hardware FM Radio screen.
 * Never shares UI, state, or storage with the existing internet radio feature.
 */
@Composable
fun FmRadioScreen(
    viewModel: FmRadioViewModel,
    bottomClearanceDp: Int = 24,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)

    FmRadioScreenContent(
        state = state,
        bottomClearanceDp = bottomClearanceDp,
        onBack = onBack,
        onRecheckCapability = viewModel::refreshCapability,
        onTogglePower = viewModel::togglePower,
        onTuneTo = viewModel::tuneTo,
        onStepFrequency = viewModel::stepFrequency,
        onSeekUp = viewModel::seekUp,
        onSeekDown = viewModel::seekDown,
        onScanBand = viewModel::scanBand,
        onToggleMute = viewModel::toggleMute,
        onDismissEarphoneHint = viewModel::dismissEarphoneHint,
        onOpenSavePreset = viewModel::openAddPresetDialog,
        onDismissSavePreset = viewModel::dismissAddPresetDialog,
        onSavePreset = viewModel::savePreset,
        onDeletePreset = viewModel::deletePreset,
        onSelectPreset = viewModel::tuneToPreset,
        onClearFeedback = viewModel::clearFeedback
    )
}

@Composable
internal fun FmRadioScreenContent(
    state: FmRadioUiState,
    bottomClearanceDp: Int = 24,
    onBack: () -> Unit,
    onRecheckCapability: () -> Unit,
    onTogglePower: () -> Unit,
    onTuneTo: (Int) -> Unit,
    onStepFrequency: (Int) -> Unit,
    onSeekUp: () -> Unit,
    onSeekDown: () -> Unit,
    onScanBand: () -> Unit,
    onToggleMute: () -> Unit,
    onDismissEarphoneHint: () -> Unit,
    onOpenSavePreset: () -> Unit,
    onDismissSavePreset: () -> Unit,
    onSavePreset: (Int, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onSelectPreset: (FmPreset) -> Unit,
    onClearFeedback: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val cornerDp = mikaCornerRadius()
    val headingFont = LocalMikaHeadingFontFamily.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("fm_radio_screen")
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("fm_radio_back_button")
            ) {
                Icon(
                    imageVector = MikaIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(mikaScaledIcon(22.dp))
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FM Radio",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = headingFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (state.capability.isSupported) "Hardware tuner" else "Hardware check",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRecheckCapability,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("fm_radio_refresh_button")
            ) {
                Icon(
                    imageVector = MikaIcons.Refresh,
                    contentDescription = "Re-check FM hardware",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(mikaScaledIcon(20.dp))
                )
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = bottomClearanceDp.dp + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when {
                    state.isCheckingCapability -> {
                        item(key = "fm_checking") {
                            MikaMorphismSurface(
                                role = MorphismRole.LargeSurface,
                                cornerRadius = cornerDp,
                                tintColor = accent,
                                tintStrength = 0.08f,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                    Text(
                                        text = "Checking for hardware FM radio support...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    state.capability is FmCapabilityResult.Unsupported -> {
                        item(key = "fm_unsupported") {
                            FmUnsupportedCard(
                                message = state.capability.message,
                                cornerDp = cornerDp,
                                onRecheck = onRecheckCapability
                            )
                        }
                    }

                    state.capability is FmCapabilityResult.Supported -> {
                        // Dismissible, non-blocking earphone advisory hint
                        item(key = "fm_earphone_hint") {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = state.showEarphoneHint,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                MikaMorphismSurface(
                                    role = MorphismRole.LargeSurface,
                                    cornerRadius = cornerDp.coerceAtMost(18.dp),
                                    tintColor = accent,
                                    tintStrength = 0.12f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("fm_earphone_hint_banner")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(accent.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = MikaIcons.Headphone,
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Tip: Connect wired earphones",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Wired earphones act as an antenna for better reception. You can still tune and scan without them.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = onDismissEarphoneHint,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("fm_dismiss_earphone_hint")
                                        ) {
                                            Icon(
                                                imageVector = MikaIcons.Close,
                                                contentDescription = "Dismiss earphone tip",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Frequency readout & analog dial card
                        item(key = "fm_tuner_card") {
                            FmTunerCard(
                                state = state,
                                backendName = state.capability.backend.displayName,
                                cornerDp = cornerDp,
                                onTuneTo = onTuneTo,
                                onStepFrequency = onStepFrequency
                            )
                        }

                        // Primary controls card
                        item(key = "fm_controls_card") {
                            FmControlsCard(
                                state = state,
                                cornerDp = cornerDp,
                                onTogglePower = onTogglePower,
                                onSeekDown = onSeekDown,
                                onSeekUp = onSeekUp,
                                onScanBand = onScanBand,
                                onToggleMute = onToggleMute,
                                onOpenSavePreset = onOpenSavePreset
                            )
                        }

                        // Status / error feedback banner
                        if (!state.errorMessage.isNullOrBlank() || !state.statusMessage.isNullOrBlank()) {
                            item(key = "fm_feedback") {
                                val isError = !state.errorMessage.isNullOrBlank()
                                val feedbackText = state.errorMessage ?: state.statusMessage.orEmpty()
                                val tint = if (isError) MaterialTheme.colorScheme.error else accent
                                MikaMorphismSurface(
                                    role = MorphismRole.LargeSurface,
                                    cornerRadius = 14.dp,
                                    tintColor = tint,
                                    tintStrength = 0.14f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag(if (isError) "fm_error_banner" else "fm_status_banner")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isError) MikaIcons.WarningCircle else MikaIcons.InfoCircle,
                                            contentDescription = null,
                                            tint = tint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = feedbackText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = onClearFeedback,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = MikaIcons.Close,
                                                contentDescription = "Dismiss message",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Scanned stations strip (only when hardware reports stations)
                        if (state.scannedFrequenciesKhz.isNotEmpty()) {
                            item(key = "fm_scanned_strip") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Detected Stations",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        state.scannedFrequenciesKhz.forEach { freqKhz ->
                                            val isCurrent = freqKhz == state.frequencyKhz
                                            Surface(
                                                onClick = { onTuneTo(freqKhz) },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isCurrent) accent else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${FmBandConfig.formatMhz(freqKhz)} MHz",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isCurrent) {
                                                            if (accent.luminance() > 0.56f) Color(0xFF14171F) else Color.White
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Presets section header
                        item(key = "fm_presets_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Saved Presets",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                TextButton(
                                    onClick = onOpenSavePreset,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("fm_add_preset_button")
                                ) {
                                    Icon(
                                        imageVector = MikaIcons.BookmarkAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save Current", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (state.presets.isEmpty()) {
                            item(key = "fm_presets_empty") {
                                MikaMorphismSurface(
                                    role = MorphismRole.ListItem,
                                    cornerRadius = cornerDp.coerceAtMost(18.dp),
                                    tintStrength = 0.05f,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "No presets saved yet",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Save your favorite FM frequencies for one-tap tuning.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        } else {
                            items(state.presets, key = { it.id }) { preset ->
                                FmPresetRow(
                                    preset = preset,
                                    isActive = preset.frequencyKhz == state.frequencyKhz,
                                    cornerDp = cornerDp.coerceAtMost(18.dp),
                                    onTune = { onSelectPreset(preset) },
                                    onDelete = { onDeletePreset(preset.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showAddPresetDialog) {
        FmSavePresetDialog(
            frequencyKhz = state.frequencyKhz,
            onDismiss = onDismissSavePreset,
            onSave = { label -> onSavePreset(state.frequencyKhz, label) }
        )
    }
}

@Composable
private fun FmUnsupportedCard(
    message: String,
    cornerDp: androidx.compose.ui.unit.Dp,
    onRecheck: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    MikaMorphismSurface(
        role = MorphismRole.LargeSurface,
        cornerRadius = cornerDp,
        tintColor = accent,
        tintStrength = 0.08f,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("fm_unsupported_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = RadioBrokenIcons.Radio,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                text = "Hardware FM Radio Unavailable",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Many phones either omit an FM tuner chip or restrict apps from using it. You can still stream live stations anytime using Internet Radio from the menu.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = onRecheck,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fm_recheck_button")
            ) {
                Icon(
                    imageVector = MikaIcons.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Check Again", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FmTunerCard(
    state: FmRadioUiState,
    backendName: String,
    cornerDp: androidx.compose.ui.unit.Dp,
    onTuneTo: (Int) -> Unit,
    onStepFrequency: (Int) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant

    MikaMorphismSurface(
        role = MorphismRole.LargeSurface,
        cornerRadius = cornerDp,
        tintColor = if (state.isPoweredOn) accent else null,
        tintStrength = if (state.isPoweredOn) 0.14f else 0.06f,
        elevationDp = if (state.isPoweredOn) 9.dp else 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (state.isPoweredOn) accent.copy(alpha = 0.18f) else onSurface.copy(alpha = 0.08f)
                ) {
                    Text(
                        text = when {
                            state.isScanning -> "SCANNING"
                            state.isSeeking -> "SEEKING"
                            state.isPoweredOn && state.isMuted -> "ON • MUTED"
                            state.isPoweredOn -> "ON"
                            else -> "OFF"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = if (state.isPoweredOn) accent else onVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = backendName,
                    style = MaterialTheme.typography.labelSmall,
                    color = onVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = FmBandConfig.formatMhz(state.frequencyKhz),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 54.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1).sp
                    ),
                    color = if (state.isPoweredOn) accent else onSurface,
                    modifier = Modifier.testTag("fm_frequency_readout")
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "MHz",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = onVariant,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // RDS info shown ONLY when hardware supplies it
            val rds = state.rdsInfo
            if (rds != null && rds.hasContent) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.testTag("fm_rds_info")
                ) {
                    if (!rds.stationName.isNullOrBlank()) {
                        Text(
                            text = rds.stationName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!rds.radioText.isNullOrBlank()) {
                        Text(
                            text = rds.radioText,
                            style = MaterialTheme.typography.bodySmall,
                            color = onVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Visual FM band scale
            val fraction = (state.frequencyKhz - FmBandConfig.MIN_FREQUENCY_KHZ).toFloat() /
                (FmBandConfig.MAX_FREQUENCY_KHZ - FmBandConfig.MIN_FREQUENCY_KHZ).toFloat()
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                val tickCount = 41
                for (i in 0 until tickCount) {
                    val x = size.width * (i.toFloat() / (tickCount - 1))
                    val isMajor = i % 5 == 0
                    val tickH = if (isMajor) size.height * 0.65f else size.height * 0.34f
                    drawLine(
                        color = onVariant.copy(alpha = if (isMajor) 0.55f else 0.25f),
                        start = Offset(x, size.height - tickH),
                        end = Offset(x, size.height),
                        strokeWidth = if (isMajor) 2.2f else 1.3f,
                        cap = StrokeCap.Round
                    )
                }
                val needleX = size.width * fraction.coerceIn(0f, 1f)
                drawLine(
                    color = accent,
                    start = Offset(needleX, 0f),
                    end = Offset(needleX, size.height),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round
                )
            }

            // Frequency slider + fine step buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { onStepFrequency(-FmBandConfig.STEP_KHZ) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("fm_step_down")
                ) {
                    Icon(
                        imageVector = MikaIcons.ArrowLeft,
                        contentDescription = "Step down 0.1 MHz",
                        tint = onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Slider(
                    value = state.frequencyKhz.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw - FmBandConfig.MIN_FREQUENCY_KHZ) / FmBandConfig.STEP_KHZ)
                            .roundToInt() * FmBandConfig.STEP_KHZ + FmBandConfig.MIN_FREQUENCY_KHZ
                        onTuneTo(snapped)
                    },
                    valueRange = FmBandConfig.MIN_FREQUENCY_KHZ.toFloat()..FmBandConfig.MAX_FREQUENCY_KHZ.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fm_frequency_slider")
                )
                IconButton(
                    onClick = { onStepFrequency(FmBandConfig.STEP_KHZ) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("fm_step_up")
                ) {
                    Icon(
                        imageVector = MikaIcons.ArrowRight,
                        contentDescription = "Step up 0.1 MHz",
                        tint = onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "87.5", style = MaterialTheme.typography.labelSmall, color = onVariant)
                Text(text = "98.0", style = MaterialTheme.typography.labelSmall, color = onVariant)
                Text(text = "108.0", style = MaterialTheme.typography.labelSmall, color = onVariant)
            }
        }
    }
}

@Composable
private fun FmControlsCard(
    state: FmRadioUiState,
    cornerDp: androidx.compose.ui.unit.Dp,
    onTogglePower: () -> Unit,
    onSeekDown: () -> Unit,
    onSeekUp: () -> Unit,
    onScanBand: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenSavePreset: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = if (accent.luminance() > 0.56f) Color(0xFF14171F) else Color.White

    MikaMorphismSurface(
        role = MorphismRole.LargeSurface,
        cornerRadius = cornerDp,
        tintStrength = 0.07f,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                FilledTonalButton(
                    onClick = onSeekDown,
                    enabled = !state.isSeeking && !state.isScanning,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("fm_seek_down")
                ) {
                    Icon(MikaIcons.ArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Seek", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = onTogglePower,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isPoweredOn) accent else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (state.isPoweredOn) onAccent else MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(68.dp)
                        .testTag("fm_power_button")
                ) {
                    Icon(
                        imageVector = if (state.isPoweredOn) MikaIcons.Stop else MikaIcons.PlayLinear,
                        contentDescription = if (state.isPoweredOn) "Turn off FM radio" else "Turn on FM radio",
                        modifier = Modifier.size(28.dp)
                    )
                }

                FilledTonalButton(
                    onClick = onSeekUp,
                    enabled = !state.isSeeking && !state.isScanning,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("fm_seek_up")
                ) {
                    Text("Seek", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Icon(MikaIcons.ArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onScanBand,
                    enabled = !state.isScanning && !state.isSeeking,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fm_scan_button")
                ) {
                    if (state.isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(MikaIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Scan", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onToggleMute,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fm_mute_button")
                ) {
                    Icon(
                        imageVector = if (state.isMuted) MikaIcons.VolumeMute else MikaIcons.VolumeHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isMuted) "Unmute" else "Mute", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenSavePreset,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fm_save_preset_button")
                ) {
                    Icon(MikaIcons.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Preset", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FmPresetRow(
    preset: FmPreset,
    isActive: Boolean,
    cornerDp: androidx.compose.ui.unit.Dp,
    onTune: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    MikaMorphismSurface(
        role = MorphismRole.ListItem,
        cornerRadius = cornerDp,
        tintColor = if (isActive) accent else null,
        tintStrength = if (isActive) 0.14f else 0.06f,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerDp))
            .clickable(onClick = onTune)
            .testTag("fm_preset_row_${preset.frequencyKhz}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isActive) accent else accent.copy(alpha = 0.14f)
            ) {
                Text(
                    text = FmBandConfig.formatMhz(preset.frequencyKhz),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (isActive) {
                        if (accent.luminance() > 0.56f) Color(0xFF14171F) else Color.White
                    } else accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preset.label.ifBlank { "${FmBandConfig.formatMhz(preset.frequencyKhz)} MHz" },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${FmBandConfig.formatMhz(preset.frequencyKhz)} MHz",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("fm_preset_delete_${preset.frequencyKhz}")
            ) {
                Icon(
                    imageVector = MikaIcons.Trash,
                    contentDescription = "Delete preset",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FmSavePresetDialog(
    frequencyKhz: Int,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var label by remember(frequencyKhz) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Save ${FmBandConfig.formatMhz(frequencyKhz)} MHz",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Label (optional)") },
                placeholder = { Text("e.g. City News FM") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fm_preset_label_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(label) },
                modifier = Modifier.testTag("fm_preset_save_confirm")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
