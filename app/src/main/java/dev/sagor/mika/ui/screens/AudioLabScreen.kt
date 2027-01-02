package dev.sagor.mika.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sagor.mika.media.AudioLabEngine
import dev.sagor.mika.media.AudioLabResult
import dev.sagor.mika.model.Song
import dev.sagor.mika.ui.components.MikaClaySurface
import dev.sagor.mika.ui.components.MikaScreenHeader
import dev.sagor.mika.ui.components.MikaSearchBar
import dev.sagor.mika.ui.components.TrackArtwork
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.LocalMikaMiniPlayerBottomInset
import dev.sagor.mika.util.Formatters
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

enum class AudioLabTool(val label: String, val icon: ImageVector) {
    TRIM_SPLIT("Trim & Split", MikaIcons.StyleTune),
    MERGE("Merge", MikaIcons.PlaylistAdd),
    RINGTONE("Ringtone", MikaIcons.NotificationBell),
    ENHANCE("Enhance", MikaIcons.MagicPen),
    CONVERT("Convert", MikaIcons.SwapHorizontal)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioLabScreen(
    allSongs: List<Song>,
    currentSong: Song?,
    onBack: () -> Unit,
    onOpenConverter: (Song) -> Unit,
    onRescanLibrary: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary
    val mikaColors = LocalMikaColors.current
    val cornerDp = mikaColors.cornerRadiusDp.coerceIn(10, 26).dp
    val miniInset = LocalMikaMiniPlayerBottomInset.current

    var selectedTool by remember { mutableStateOf(AudioLabTool.TRIM_SPLIT) }
    var activeSong by remember { mutableStateOf(currentSong?.takeUnless { it.isLiveStream } ?: allSongs.firstOrNull()) }
    var showSinglePicker by remember { mutableStateOf(false) }
    var showMergePicker by remember { mutableStateOf(false) }

    val mergeQueue = remember { mutableStateListOf<Song>() }
    var outputName by remember { mutableStateOf(activeSong?.title.orEmpty()) }
    var isSplitMode by remember { mutableStateOf(false) }

    var startMs by remember { mutableStateOf(0L) }
    var endMs by remember { mutableStateOf((activeSong?.durationMs ?: 30_000L).coerceAtLeast(1_000L)) }
    var splitMs by remember { mutableStateOf(((activeSong?.durationMs ?: 30_000L) / 2L).coerceAtLeast(1_000L)) }

    var fadeInSec by remember { mutableFloatStateOf(0f) }
    var fadeOutSec by remember { mutableFloatStateOf(0f) }
    var gainDb by remember { mutableFloatStateOf(0f) }
    var normalizePeak by remember { mutableStateOf(true) }

    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<AudioLabResult>>(emptyList()) }

    LaunchedEffect(activeSong?.id) {
        val song = activeSong ?: return@LaunchedEffect
        val dur = song.durationMs.coerceAtLeast(1_000L)
        outputName = song.title.ifBlank { "audio_edit" }
        startMs = 0L
        endMs = if (selectedTool == AudioLabTool.RINGTONE) dur.coerceAtMost(30_000L) else dur
        splitMs = (dur / 2L).coerceAtLeast(500L)
        results = emptyList()
        statusError = null
    }

    if (showSinglePicker) {
        AudioLabSongPickerDialog(
            title = "Choose Audio Track",
            songs = allSongs,
            onDismiss = { showSinglePicker = false },
            onSelect = { song ->
                activeSong = song
                showSinglePicker = false
            }
        )
    }

    if (showMergePicker) {
        AudioLabSongPickerDialog(
            title = "Add Track to Merge",
            songs = allSongs,
            onDismiss = { showMergePicker = false },
            onSelect = { song ->
                mergeQueue.add(song)
                showMergePicker = false
            }
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            MikaScreenHeader(
                title = "Audio Lab",
                subtitle = "Trim, split, merge, ringtone & convert",
                navigationIcon = MikaIcons.ArrowLeft,
                navigationContentDescription = "Back",
                navigationTestTag = "audio_lab_back_button",
                onNavigationClick = onBack
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("audio_lab_screen"),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 8.dp,
                    bottom = 32.dp + miniInset
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Tool Selector Strip
                item(key = "tools_strip") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioLabTool.entries.forEach { tool ->
                            val selected = selectedTool == tool
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedTool = tool
                                    statusError = null
                                    results = emptyList()
                                    val dur = activeSong?.durationMs?.coerceAtLeast(1_000L) ?: 30_000L
                                    if (tool == AudioLabTool.RINGTONE) {
                                        startMs = 0L
                                        endMs = dur.coerceAtMost(30_000L)
                                        fadeInSec = 1f
                                        fadeOutSec = 2f
                                    } else if (tool == AudioLabTool.TRIM_SPLIT) {
                                        startMs = 0L
                                        endMs = dur
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = tool.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tool.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent.copy(alpha = 0.18f),
                                    selectedLabelColor = accent,
                                    selectedLeadingIconColor = accent
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("audio_lab_tool_${tool.name.lowercase()}")
                            )
                        }
                    }
                }

                // Track picker (for single-track tools)
                if (selectedTool != AudioLabTool.MERGE) {
                    item(key = "source_song") {
                        SelectedTrackCard(
                            song = activeSong,
                            cornerDp = cornerDp,
                            onPick = { showSinglePicker = true }
                        )
                    }
                }

                // Active tool controls
                when (selectedTool) {
                    AudioLabTool.TRIM_SPLIT -> {
                        item(key = "trim_split_controls") {
                            val song = activeSong
                            val duration = (song?.durationMs ?: 30_000L).coerceAtLeast(1_500L)
                            MikaClaySurface(
                                cornerRadius = cornerDp,
                                tintColor = accent,
                                tintStrength = 0.06f,
                                elevationDp = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = !isSplitMode,
                                            onClick = { isSplitMode = false },
                                            label = { Text("Trim Range") },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("audio_lab_mode_trim")
                                        )
                                        FilterChip(
                                            selected = isSplitMode,
                                            onClick = { isSplitMode = true },
                                            label = { Text("Split in Two") },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("audio_lab_mode_split")
                                        )
                                    }

                                    if (!isSplitMode) {
                                        val safeStart = startMs.coerceIn(0L, duration - 500L)
                                        val safeEnd = endMs.coerceIn(safeStart + 500L, duration)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Start: ${Formatters.formatDuration(safeStart)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                            Text("Clip: ${Formatters.formatDuration(safeEnd - safeStart)}", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.ExtraBold)
                                            Text("End: ${Formatters.formatDuration(safeEnd)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                        RangeSlider(
                                            value = (safeStart.toFloat() / duration.toFloat())..(safeEnd.toFloat() / duration.toFloat()),
                                            onValueChange = { range ->
                                                startMs = (range.start * duration).roundToLong().coerceIn(0L, duration - 500L)
                                                endMs = (range.endInclusive * duration).roundToLong().coerceIn(startMs + 500L, duration)
                                            },
                                            modifier = Modifier.testTag("audio_lab_trim_slider")
                                        )
                                    } else {
                                        val safeSplit = splitMs.coerceIn(500L, duration - 500L)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Part 1: ${Formatters.formatDuration(safeSplit)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                            Text("Part 2: ${Formatters.formatDuration(duration - safeSplit)}", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
                                        }
                                        Slider(
                                            value = safeSplit.toFloat() / duration.toFloat(),
                                            onValueChange = { frac ->
                                                splitMs = (frac * duration).roundToLong().coerceIn(500L, duration - 500L)
                                            },
                                            modifier = Modifier.testTag("audio_lab_split_slider")
                                        )
                                    }

                                    OutlinedTextField(
                                        value = outputName,
                                        onValueChange = { outputName = it },
                                        label = { Text("Output file name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Button(
                                        onClick = {
                                            if (song == null || isProcessing) return@Button
                                            isProcessing = true
                                            progress = 0f
                                            statusError = null
                                            results = emptyList()
                                            scope.launch {
                                                if (!isSplitMode) {
                                                    AudioLabEngine.trimAudio(
                                                        context = context,
                                                        sourceUri = Uri.parse(song.contentUri),
                                                        outputTitle = outputName,
                                                        startMs = startMs,
                                                        endMs = endMs,
                                                        isRingtone = false,
                                                        onProgress = { progress = it }
                                                    ).onSuccess { res ->
                                                        results = listOf(res)
                                                        onRescanLibrary()
                                                    }.onFailure { err ->
                                                        statusError = err.message ?: "Trim failed"
                                                    }
                                                } else {
                                                    AudioLabEngine.splitAudio(
                                                        context = context,
                                                        sourceUri = Uri.parse(song.contentUri),
                                                        outputTitle = outputName,
                                                        splitMs = splitMs,
                                                        totalDurationMs = duration,
                                                        onProgress = { progress = it }
                                                    ).onSuccess { (p1, p2) ->
                                                        results = listOf(p1, p2)
                                                        onRescanLibrary()
                                                    }.onFailure { err ->
                                                        statusError = err.message ?: "Split failed"
                                                    }
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = song != null && !isProcessing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_execute_trim_split")
                                    ) {
                                        Text(
                                            text = if (isSplitMode) "Split into 2 Files" else "Save Trimmed Audio",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AudioLabTool.MERGE -> {
                        item(key = "merge_controls") {
                            MikaClaySurface(
                                cornerRadius = cornerDp,
                                tintColor = mikaColors.accentSecondary,
                                tintStrength = 0.06f,
                                elevationDp = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Tracks to Merge (${mergeQueue.size})",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        FilledTonalButton(
                                            onClick = { showMergePicker = true },
                                            modifier = Modifier.testTag("audio_lab_add_merge_track")
                                        ) {
                                            Icon(MikaIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Add Track")
                                        }
                                    }

                                    if (mergeQueue.isEmpty()) {
                                        Text(
                                            text = "Add at least 2 tracks from your library. They will be seamlessly decoded and joined in order.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        mergeQueue.forEachIndexed { idx, track ->
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}.",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = accent
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("${track.artist.ifBlank { "Unknown" }} · ${Formatters.formatDuration(track.durationMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            if (idx > 0) {
                                                                val item = mergeQueue.removeAt(idx)
                                                                mergeQueue.add(idx - 1, item)
                                                            }
                                                        },
                                                        enabled = idx > 0
                                                    ) {
                                                        Icon(MikaIcons.ArrowUp, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                                                    }
                                                    IconButton(
                                                        onClick = { mergeQueue.removeAt(idx) }
                                                    ) {
                                                        Icon(MikaIcons.Close, contentDescription = "Remove track", modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = outputName,
                                        onValueChange = { outputName = it },
                                        label = { Text("Merged file name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Button(
                                        onClick = {
                                            if (mergeQueue.size < 2 || isProcessing) return@Button
                                            isProcessing = true
                                            progress = 0f
                                            statusError = null
                                            results = emptyList()
                                            val uris = mergeQueue.map { Uri.parse(it.contentUri) }
                                            scope.launch {
                                                AudioLabEngine.mergeAudios(
                                                    context = context,
                                                    sourceUris = uris,
                                                    outputTitle = outputName.ifBlank { "merged_mix" },
                                                    onProgress = { progress = it }
                                                ).onSuccess { res ->
                                                    results = listOf(res)
                                                    onRescanLibrary()
                                                }.onFailure { err ->
                                                    statusError = err.message ?: "Merge failed"
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = mergeQueue.size >= 2 && !isProcessing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_execute_merge")
                                    ) {
                                        Text("Merge ${mergeQueue.size} Tracks", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    AudioLabTool.RINGTONE -> {
                        item(key = "ringtone_controls") {
                            val song = activeSong
                            val duration = (song?.durationMs ?: 30_000L).coerceAtLeast(1_500L)
                            val safeStart = startMs.coerceIn(0L, duration - 500L)
                            val safeEnd = endMs.coerceIn(safeStart + 500L, duration)
                            MikaClaySurface(
                                cornerRadius = cornerDp,
                                tintColor = MaterialTheme.colorScheme.tertiary,
                                tintStrength = 0.06f,
                                elevationDp = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Quick Length", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(15, 30, 45).forEach { sec ->
                                            FilterChip(
                                                selected = kotlin.math.abs((safeEnd - safeStart) - sec * 1000L) < 800L,
                                                onClick = {
                                                    endMs = (safeStart + sec * 1000L).coerceAtMost(duration)
                                                },
                                                label = { Text("${sec}s") },
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Start: ${Formatters.formatDuration(safeStart)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text("Ringtone: ${Formatters.formatDuration(safeEnd - safeStart)}", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.ExtraBold)
                                        Text("End: ${Formatters.formatDuration(safeEnd)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    }
                                    RangeSlider(
                                        value = (safeStart.toFloat() / duration.toFloat())..(safeEnd.toFloat() / duration.toFloat()),
                                        onValueChange = { range ->
                                            startMs = (range.start * duration).roundToLong().coerceIn(0L, duration - 500L)
                                            endMs = (range.endInclusive * duration).roundToLong().coerceIn(startMs + 500L, duration)
                                        }
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("Peak Normalize", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text("Make ringtone crisp & loud", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Switch(checked = normalizePeak, onCheckedChange = { normalizePeak = it })
                                    }
                                    OutlinedTextField(
                                        value = outputName,
                                        onValueChange = { outputName = it },
                                        label = { Text("Ringtone name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = {
                                            if (song == null || isProcessing) return@Button
                                            isProcessing = true
                                            progress = 0f
                                            statusError = null
                                            results = emptyList()
                                            scope.launch {
                                                AudioLabEngine.enhanceAudio(
                                                    context = context,
                                                    sourceUri = Uri.parse(song.contentUri),
                                                    outputTitle = outputName,
                                                    startMs = startMs,
                                                    endMs = endMs,
                                                    fadeInMs = (fadeInSec * 1000f).roundToLong(),
                                                    fadeOutMs = (fadeOutSec * 1000f).roundToLong(),
                                                    gainDb = 0f,
                                                    normalize = normalizePeak,
                                                    isRingtone = true,
                                                    onProgress = { progress = it }
                                                ).onSuccess { res ->
                                                    results = listOf(res)
                                                }.onFailure { err ->
                                                    statusError = err.message ?: "Ringtone creation failed"
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = song != null && !isProcessing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_create_ringtone")
                                    ) {
                                        Text("Create Ringtone", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    AudioLabTool.ENHANCE -> {
                        item(key = "enhance_controls") {
                            val song = activeSong
                            val duration = (song?.durationMs ?: 30_000L).coerceAtLeast(1_500L)
                            MikaClaySurface(
                                cornerRadius = cornerDp,
                                tintColor = accent,
                                tintStrength = 0.06f,
                                elevationDp = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Fade In: ${String.format("%.1f", fadeInSec)}s", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Slider(value = fadeInSec, onValueChange = { fadeInSec = it }, valueRange = 0f..8f)

                                    Text("Fade Out: ${String.format("%.1f", fadeOutSec)}s", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Slider(value = fadeOutSec, onValueChange = { fadeOutSec = it }, valueRange = 0f..8f)

                                    val sign = if (gainDb >= 0f) "+" else ""
                                    Text("Volume Gain: $sign${String.format("%.1f", gainDb)} dB", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Slider(value = gainDb, onValueChange = { gainDb = it }, valueRange = -12f..12f)

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("Peak Normalize (-0.5 dB)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text("Balances quiet recordings without clipping", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Switch(checked = normalizePeak, onCheckedChange = { normalizePeak = it })
                                    }

                                    OutlinedTextField(
                                        value = outputName,
                                        onValueChange = { outputName = it },
                                        label = { Text("Enhanced file name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Button(
                                        onClick = {
                                            if (song == null || isProcessing) return@Button
                                            isProcessing = true
                                            progress = 0f
                                            statusError = null
                                            results = emptyList()
                                            scope.launch {
                                                AudioLabEngine.enhanceAudio(
                                                    context = context,
                                                    sourceUri = Uri.parse(song.contentUri),
                                                    outputTitle = outputName,
                                                    startMs = 0L,
                                                    endMs = duration,
                                                    fadeInMs = (fadeInSec * 1000f).roundToLong(),
                                                    fadeOutMs = (fadeOutSec * 1000f).roundToLong(),
                                                    gainDb = gainDb,
                                                    normalize = normalizePeak,
                                                    isRingtone = false,
                                                    onProgress = { progress = it }
                                                ).onSuccess { res ->
                                                    results = listOf(res)
                                                    onRescanLibrary()
                                                }.onFailure { err ->
                                                    statusError = err.message ?: "Enhancement failed"
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = song != null && !isProcessing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_execute_enhance")
                                    ) {
                                        Text("Export Enhanced WAV", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    AudioLabTool.CONVERT -> {
                        item(key = "convert_controls") {
                            val song = activeSong
                            MikaClaySurface(
                                cornerRadius = cornerDp,
                                tintColor = mikaColors.accentSecondary,
                                tintStrength = 0.08f,
                                elevationDp = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Format Converter",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "Convert the selected track to M4A (AAC), WAV (PCM 16-bit), OGG (Opus), or lossless Copy with custom bitrate.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = { if (song != null) onOpenConverter(song) },
                                        enabled = song != null,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_open_converter")
                                    ) {
                                        Text("Open Format Converter", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Live progress
                if (isProcessing) {
                    item(key = "progress") {
                        MikaClaySurface(
                            cornerRadius = cornerDp,
                            tintColor = accent,
                            tintStrength = 0.08f,
                            elevationDp = 5.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Processing audio…", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.ExtraBold)
                                }
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                }

                // Error banner
                if (!statusError.isNullOrBlank()) {
                    item(key = "error") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = statusError.orEmpty(),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                // Exported results
                if (results.isNotEmpty()) {
                    item(key = "results") {
                        MikaClaySurface(
                            cornerRadius = cornerDp,
                            tintColor = accent,
                            tintStrength = 0.12f,
                            elevationDp = 8.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("audio_lab_result_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(MikaIcons.TickCircle, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                    Text("Saved Successfully", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
                                }
                                results.forEach { item ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(item.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                text = "${Formatters.formatDuration(item.durationMs)} · ${Formatters.formatFileSize(item.sizeBytes)} · ${if (item.isRingtone) "Ringtones/Mika" else "Music/Mika Audio Lab"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val share = Intent(Intent.ACTION_SEND).apply {
                                                            type = item.mimeType
                                                            putExtra(Intent.EXTRA_STREAM, item.uri)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        runCatching { context.startActivity(Intent.createChooser(share, "Share audio")) }
                                                    }
                                                ) {
                                                    Text("Share")
                                                }
                                                if (item.isRingtone) {
                                                    Button(
                                                        onClick = {
                                                            if (!AudioLabEngine.canWriteSystemSettings(context)) {
                                                                Toast.makeText(context, "Allow Modify System Settings to apply ringtone", Toast.LENGTH_LONG).show()
                                                                AudioLabEngine.openWriteSettingsScreen(context)
                                                            } else {
                                                                val ok = AudioLabEngine.setAsDefaultRingtone(context, item.uri)
                                                                Toast.makeText(
                                                                    context,
                                                                    if (ok) "Default ringtone updated!" else "Could not update ringtone",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        }
                                                    ) {
                                                        Text("Set Default")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedTrackCard(
    song: Song?,
    cornerDp: androidx.compose.ui.unit.Dp,
    onPick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    MikaClaySurface(
        cornerRadius = cornerDp,
        tintColor = accent,
        tintStrength = 0.06f,
        elevationDp = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerDp))
            .clickable(onClick = onPick)
            .testTag("audio_lab_pick_track_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (song != null) {
                TrackArtwork(
                    song = song,
                    cornerRadius = 10.dp,
                    bitmapSizePx = 128,
                    modifier = Modifier.size(50.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${song.artist.ifBlank { "Unknown Artist" }} · ${Formatters.formatDuration(song.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Icon(MikaIcons.AudioFile, contentDescription = null, tint = accent, modifier = Modifier.size(36.dp))
                Text("Tap to select an audio track", modifier = Modifier.weight(1f))
            }
            TextButton(onClick = onPick) {
                Text("Change", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AudioLabSongPickerDialog(
    title: String,
    songs: List<Song>,
    onDismiss: () -> Unit,
    onSelect: (Song) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(songs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) songs.take(80)
        else songs.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }.take(80)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MikaSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Search songs…",
                    inputTestTag = "audio_lab_picker_search",
                    height = 44.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.id }) { song ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(song) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TrackArtwork(
                                    song = song,
                                    cornerRadius = 8.dp,
                                    bitmapSizePx = 96,
                                    modifier = Modifier.size(38.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(song.artist.ifBlank { "Unknown Artist" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(Formatters.formatDuration(song.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
