package dev.sagor.mika.ui.components

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sagor.mika.media.AudioOutputFormat
import dev.sagor.mika.media.ConversionResult
import dev.sagor.mika.media.MediaConverterEngine
import dev.sagor.mika.media.MediaConverterTarget
import dev.sagor.mika.media.SourceAudioInfo
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface MediaConverterUiState {
    data object Ready : MediaConverterUiState
    data class Converting(val progress: Float) : MediaConverterUiState
    data class Success(val result: ConversionResult) : MediaConverterUiState
    data class Error(val message: String) : MediaConverterUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaConverterSheet(
    target: MediaConverterTarget,
    onDismiss: () -> Unit,
    onConversionCompleted: (ConversionResult) -> Unit,
    onPlayConverted: (ConversionResult) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var sourceInfo by remember(target.contentUri) { mutableStateOf<SourceAudioInfo?>(null) }
    var isInspecting by remember(target.contentUri) { mutableStateOf(true) }
    var inspectError by remember(target.contentUri) { mutableStateOf<String?>(null) }

    val availableFormats = remember(target.isVideo, sourceInfo?.mimeType) {
        MediaConverterEngine.availableOutputFormats(
            isVideo = target.isVideo,
            sourceMime = sourceInfo?.mimeType
        )
    }

    var selectedFormat by remember(target.contentUri) {
        mutableStateOf(AudioOutputFormat.M4A_AAC)
    }
    var selectedBitrateKbps by remember(target.contentUri) {
        mutableIntStateOf(192)
    }
    var outputBaseName by remember(target.contentUri) {
        val defaultName = if (target.isVideo) "${target.title}_audio" else target.title
        mutableStateOf(MediaConverterEngine.sanitizeOutputBaseName(defaultName))
    }
    var uiState by remember(target.contentUri) {
        mutableStateOf<MediaConverterUiState>(MediaConverterUiState.Ready)
    }
    var progressValue by remember(target.contentUri) { mutableFloatStateOf(0f) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(target.contentUri) {
        isInspecting = true
        inspectError = null
        val info = MediaConverterEngine.inspectAudioTrack(context, target.contentUri)
        sourceInfo = info
        isInspecting = false
        if (info == null) {
            inspectError = "Could not detect an audio track in this file."
        } else {
            val formats = MediaConverterEngine.availableOutputFormats(
                isVideo = target.isVideo,
                sourceMime = info.mimeType
            )
            if (target.isVideo && AudioOutputFormat.ORIGINAL_COPY in formats) {
                selectedFormat = AudioOutputFormat.ORIGINAL_COPY
            } else if (selectedFormat !in formats) {
                selectedFormat = formats.firstOrNull() ?: AudioOutputFormat.M4A_AAC
            }
        }
    }

    val cancelConversion = {
        activeJob?.cancel()
        activeJob = null
        progressValue = 0f
        uiState = MediaConverterUiState.Ready
    }

    val startConversion = {
        if (activeJob == null) {
            val chosenFormat = selectedFormat
            val chosenBitrate = selectedBitrateKbps
            val chosenName = outputBaseName
            progressValue = 0f
            uiState = MediaConverterUiState.Converting(0f)
            activeJob = scope.launch {
                try {
                    val result = MediaConverterEngine.convert(
                        context = context,
                        target = target,
                        format = chosenFormat,
                        bitrateKbps = chosenBitrate,
                        outputBaseName = chosenName,
                        onProgress = { pct ->
                            progressValue = pct
                            uiState = MediaConverterUiState.Converting(pct)
                        }
                    )
                    uiState = MediaConverterUiState.Success(result)
                    onConversionCompleted(result)
                } catch (_: CancellationException) {
                    uiState = MediaConverterUiState.Ready
                    progressValue = 0f
                } catch (t: Throwable) {
                    uiState = MediaConverterUiState.Error(
                        t.message?.takeIf { it.isNotBlank() }
                            ?: "Conversion failed. Please try another format."
                    )
                } finally {
                    activeJob = null
                }
            }
        }
    }

    val shareConverted: (ConversionResult) -> Unit = { result ->
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = result.format.mimeType
            putExtra(Intent.EXTRA_STREAM, result.outputUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share ${result.displayName}"))
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (uiState is MediaConverterUiState.Converting) {
                cancelConversion()
            }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("media_converter_sheet")
    ) {
        MediaConverterSheetContent(
            target = target,
            sourceInfo = sourceInfo,
            isInspecting = isInspecting,
            inspectError = inspectError,
            availableFormats = availableFormats,
            selectedFormat = selectedFormat,
            selectedBitrateKbps = selectedBitrateKbps,
            outputBaseName = outputBaseName,
            uiState = uiState,
            onSelectFormat = { selectedFormat = it },
            onSelectBitrate = { selectedBitrateKbps = it },
            onOutputBaseNameChange = { outputBaseName = it },
            onStartConvert = startConversion,
            onCancelConvert = cancelConversion,
            onRetry = {
                uiState = MediaConverterUiState.Ready
                startConversion()
            },
            onPlayConverted = { result ->
                onPlayConverted(result)
                onDismiss()
            },
            onShareConverted = shareConverted,
            onDismiss = {
                if (uiState is MediaConverterUiState.Converting) {
                    cancelConversion()
                }
                onDismiss()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaConverterSheetContent(
    target: MediaConverterTarget,
    sourceInfo: SourceAudioInfo?,
    isInspecting: Boolean,
    inspectError: String?,
    availableFormats: List<AudioOutputFormat>,
    selectedFormat: AudioOutputFormat,
    selectedBitrateKbps: Int,
    outputBaseName: String,
    uiState: MediaConverterUiState,
    onSelectFormat: (AudioOutputFormat) -> Unit,
    onSelectBitrate: (Int) -> Unit,
    onOutputBaseNameChange: (String) -> Unit,
    onStartConvert: () -> Unit,
    onCancelConvert: () -> Unit,
    onRetry: () -> Unit,
    onPlayConverted: (ConversionResult) -> Unit,
    onShareConverted: (ConversionResult) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mikaColors = LocalMikaColors.current
    val accent = MaterialTheme.colorScheme.primary
    val durationMs = target.durationMs.takeIf { it > 0L }
        ?: ((sourceInfo?.durationUs ?: 0L) / 1000L)
    val estimatedBytes = remember(durationMs, selectedFormat, selectedBitrateKbps, sourceInfo) {
        MediaConverterEngine.estimateOutputSizeBytes(
            durationMs = durationMs,
            format = selectedFormat,
            bitrateKbps = selectedBitrateKbps,
            sampleRate = sourceInfo?.sampleRate ?: 44_100,
            channelCount = sourceInfo?.channelCount ?: 2,
            sourceBitrateBps = sourceInfo?.bitRate ?: 192_000
        )
    }
    val previewFileName = remember(outputBaseName, selectedFormat) {
        MediaConverterEngine.buildOutputFileName(outputBaseName, selectedFormat)
    }
    val isBusy = uiState is MediaConverterUiState.Converting

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (target.isVideo) MikaIcons.AudioSquare else MikaIcons.SwapHorizontal,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = if (target.isVideo) "Extract Audio" else "Convert Audio Format",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("converter_sheet_title")
                    )
                    Text(
                        text = "Saved to ${MediaConverterEngine.CONVERTED_RELATIVE_PATH}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("converter_close_button")
            ) {
                Icon(
                    imageVector = MikaIcons.Close,
                    contentDescription = "Close converter",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Source summary card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = mikaColors.surfaceCard,
            border = BorderStroke(1.dp, mikaColors.glassBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (target.isVideo) MikaIcons.VideoPlay else MikaIcons.MusicNote,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = target.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        add(MediaConverterEngine.formatCodecLabel(sourceInfo?.mimeType ?: target.sourceMimeType))
                        if (durationMs > 0L) add(Formatters.formatDuration(durationMs))
                        if (sourceInfo != null) {
                            add("${sourceInfo.sampleRate / 1000} kHz")
                            add(if (sourceInfo.channelCount == 1) "Mono" else "Stereo")
                        } else if (target.sizeBytes > 0L) {
                            add(Formatters.formatFileSize(target.sizeBytes))
                        }
                    }
                    Text(
                        text = if (isInspecting) "Reading audio track…" else metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isInspecting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (inspectError != null && uiState is MediaConverterUiState.Ready) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = MikaIcons.WarningCircle,
                        contentDescription = "Audio track error",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = inspectError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        when (uiState) {
            is MediaConverterUiState.Ready -> {
                Text(
                    text = "Output Format",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableFormats.forEach { format ->
                        ConverterFormatOptionCard(
                            format = format,
                            selected = format == selectedFormat,
                            accent = accent,
                            onClick = { onSelectFormat(format) }
                        )
                    }
                }

                AnimatedVisibility(visible = selectedFormat.supportsBitrate) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Quality (Bitrate)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MediaConverterEngine.SUPPORTED_BITRATES_KBPS.forEach { kbps ->
                                val isSelected = kbps == selectedBitrateKbps
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { onSelectBitrate(kbps) },
                                    label = {
                                        Text(
                                            text = "$kbps kbps",
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accent.copy(alpha = 0.18f),
                                        selectedLabelColor = accent
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("converter_bitrate_$kbps")
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = outputBaseName,
                    onValueChange = onOutputBaseNameChange,
                    label = { Text("Output file name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = {
                        Icon(
                            imageVector = MikaIcons.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    supportingText = {
                        val sizePart = if (estimatedBytes > 0L) {
                            " · Est. ${Formatters.formatFileSize(estimatedBytes)}"
                        } else {
                            ""
                        }
                        Text(
                            text = "$previewFileName$sizePart",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("converter_preview_filename")
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("converter_filename_input")
                )

                Button(
                    onClick = onStartConvert,
                    enabled = !isInspecting && inspectError == null,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("converter_start_button")
                ) {
                    Icon(
                        imageVector = if (target.isVideo) MikaIcons.AudioSquare else MikaIcons.SwapHorizontal,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (target.isVideo) "Extract to ${selectedFormat.shortLabel}" else "Convert to ${selectedFormat.shortLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            is MediaConverterUiState.Converting -> {
                val pct = (uiState.progress * 100f).toInt().coerceIn(0, 100)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = mikaColors.surfaceCard,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("converter_progress_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (target.isVideo) "Extracting audio…" else "Converting to ${selectedFormat.shortLabel}…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                modifier = Modifier.testTag("converter_progress_percent")
                            )
                        }
                        LinearProgressIndicator(
                            progress = { uiState.progress.coerceIn(0f, 1f) },
                            color = accent,
                            trackColor = accent.copy(alpha = 0.16f),
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                        )
                        Text(
                            text = previewFileName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCancelConvert,
                    enabled = isBusy,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("converter_cancel_button")
                ) {
                    Icon(
                        imageVector = MikaIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(text = "Cancel", fontWeight = FontWeight.SemiBold)
                }
            }

            is MediaConverterUiState.Success -> {
                val res = uiState.result
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = accent.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("converter_success_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = MikaIcons.TickCircle,
                                contentDescription = "Conversion completed",
                                tint = accent,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Saved successfully",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        HorizontalDivider(color = accent.copy(alpha = 0.18f))
                        Text(
                            text = res.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${res.relativeLocation} · ${res.format.label} · ${Formatters.formatFileSize(res.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onPlayConverted(res) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("converter_play_button")
                    ) {
                        Icon(
                            imageVector = MikaIcons.PlayLinear,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(text = "Play", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onShareConverted(res) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("converter_share_button")
                    ) {
                        Icon(
                            imageVector = MikaIcons.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(text = "Share", fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("converter_done_button")
                ) {
                    Text(text = "Done", fontWeight = FontWeight.SemiBold)
                }
            }

            is MediaConverterUiState.Error -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("converter_error_card")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = MikaIcons.WarningCircle,
                            contentDescription = "Conversion failed",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = uiState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onRetry,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("converter_retry_button")
                    ) {
                        Text(text = "Retry", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("converter_error_close_button")
                    ) {
                        Text(text = "Close", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConverterFormatOptionCard(
    format: AudioOutputFormat,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val mikaColors = LocalMikaColors.current
    val icon: ImageVector = when (format) {
        AudioOutputFormat.ORIGINAL_COPY -> MikaIcons.SparkleBroken
        AudioOutputFormat.M4A_AAC -> MikaIcons.FileFormatBroken
        AudioOutputFormat.WAV_PCM -> MikaIcons.WaveSineBroken
        AudioOutputFormat.OPUS_OGG -> MikaIcons.AudioFile
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else mikaColors.surfaceCard,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else mikaColors.glassBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("converter_format_${format.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) accent.copy(alpha = 0.18f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = format.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = format.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = MikaIcons.TickCircle,
                    contentDescription = "Selected format",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
