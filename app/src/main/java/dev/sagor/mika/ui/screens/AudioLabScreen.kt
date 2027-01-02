package dev.sagor.mika.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sagor.mika.media.AudioLabEngine
import dev.sagor.mika.media.AudioLabResult
import dev.sagor.mika.model.Song
import dev.sagor.mika.ui.components.MikaClaySurface
import dev.sagor.mika.ui.components.MikaScreenHeader
import dev.sagor.mika.ui.components.MikaSearchBar
import dev.sagor.mika.ui.components.MikaSwitch
import dev.sagor.mika.ui.components.TrackArtwork
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.LocalMikaMiniPlayerBottomInset
import dev.sagor.mika.util.Formatters
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class AudioLabTool(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val isMultiTrack: Boolean = false
) {
    TRIM("Trim", "Cut out start or end", MikaIcons.StyleTune),
    SPLIT("Split", "Divide into two tracks", MikaIcons.SwapHorizontal),
    MERGE("Merge", "Join 2+ tracks together", MikaIcons.PlaylistAdd, isMultiTrack = true),
    RINGTONE("Ringtone", "Craft crisp 15-45s tone", MikaIcons.NotificationBell),
    ENHANCE("Enhance", "Gain, fades & normalize", MikaIcons.MagicPen),
    SPEED_PITCH("Speed & Pitch", "Nightcore / Slowed export", MikaIcons.Speedometer),
    REVERSE("Reverse", "Play track backwards", MikaIcons.Refresh),
    LOOP_EXTEND("Loop Extender", "Repeat 2x to 6x seamlessly", MikaIcons.Repeat),
    SILENCE_TRIM("Silence Trim", "Auto-remove dead air", MikaIcons.Clock),
    BASS_TREBLE("Bass & Treble", "Warm low or crisp high EQ", MikaIcons.Equalizer),
    CONVERT("Converter", "M4A, WAV, OGG or Copy", MikaIcons.AudioFile)
}

private enum class AudioLabStep {
    HUB,
    PICKER,
    EDITOR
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
    val secondary = LocalMikaColors.current.accentSecondary
    val mikaColors = LocalMikaColors.current
    val cornerDp = mikaColors.cornerRadiusDp.coerceIn(10, 24).dp
    val miniInset = LocalMikaMiniPlayerBottomInset.current

    var currentStep by remember { mutableStateOf(AudioLabStep.HUB) }
    var selectedTool by remember { mutableStateOf<AudioLabTool?>(null) }
    var activeSong by remember { mutableStateOf<Song?>(null) }
    val mergeQueue = remember { mutableStateListOf<Song>() }

    var searchQuery by remember { mutableStateOf("") }
    var outputName by remember { mutableStateOf("") }

    // Editor parameters
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(30_000L) }
    var splitMs by remember { mutableLongStateOf(15_000L) }
    var fadeInSec by remember { mutableFloatStateOf(0f) }
    var fadeOutSec by remember { mutableFloatStateOf(0f) }
    var gainDb by remember { mutableFloatStateOf(0f) }
    var normalizePeak by remember { mutableStateOf(true) }
    var speedFactor by remember { mutableFloatStateOf(1.25f) }
    var loopCount by remember { mutableIntStateOf(2) }
    var silenceDb by remember { mutableFloatStateOf(-38f) }
    var bassDb by remember { mutableFloatStateOf(4f) }
    var trebleDb by remember { mutableFloatStateOf(2f) }

    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<AudioLabResult>>(emptyList()) }

    val nonStreamSongs = remember(allSongs) {
        allSongs.filterNot { it.isLiveStream }
    }

    fun openTool(tool: AudioLabTool) {
        selectedTool = tool
        searchQuery = ""
        results = emptyList()
        statusError = null
        isProcessing = false
        progress = 0f
        if (tool == AudioLabTool.MERGE) {
            mergeQueue.clear()
            outputName = "merged_mix"
        } else {
            activeSong = null
        }
        currentStep = AudioLabStep.PICKER
    }

    fun goBackOneStep() {
        when (currentStep) {
            AudioLabStep.EDITOR -> {
                if (isProcessing) return
                results = emptyList()
                statusError = null
                currentStep = AudioLabStep.PICKER
            }
            AudioLabStep.PICKER -> {
                searchQuery = ""
                currentStep = AudioLabStep.HUB
            }
            AudioLabStep.HUB -> onBack()
        }
    }

    BackHandler(enabled = currentStep != AudioLabStep.HUB || true) {
        goBackOneStep()
    }

    LaunchedEffect(activeSong?.id, selectedTool) {
        val song = activeSong ?: return@LaunchedEffect
        val dur = song.durationMs.coerceAtLeast(1_500L)
        outputName = song.title.ifBlank { "audio_edit" }
        startMs = 0L
        endMs = if (selectedTool == AudioLabTool.RINGTONE) dur.coerceAtMost(30_000L) else dur
        splitMs = (dur / 2L).coerceAtLeast(500L)
        if (selectedTool == AudioLabTool.RINGTONE) {
            fadeInSec = 1f
            fadeOutSec = 2f
        }
        results = emptyList()
        statusError = null
    }

    val headerTitle = when (currentStep) {
        AudioLabStep.HUB -> "Audio Lab"
        AudioLabStep.PICKER -> selectedTool?.let { "Select Track · ${it.label}" } ?: "Select Track"
        AudioLabStep.EDITOR -> selectedTool?.label ?: "Audio Lab"
    }
    val headerSubtitle = when (currentStep) {
        AudioLabStep.HUB -> "${AudioLabTool.entries.size} studio tools for your library"
        AudioLabStep.PICKER -> if (selectedTool?.isMultiTrack == true) {
            "Pick 2 or more songs to merge (${mergeQueue.size} selected)"
        } else {
            "Choose which song you want to edit"
        }
        AudioLabStep.EDITOR -> activeSong?.title ?: if (selectedTool == AudioLabTool.MERGE) "${mergeQueue.size} tracks queued" else null
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            MikaScreenHeader(
                title = headerTitle,
                subtitle = headerSubtitle,
                navigationIcon = MikaIcons.ArrowLeft,
                navigationContentDescription = "Back",
                navigationTestTag = "audio_lab_back_button",
                onNavigationClick = ::goBackOneStep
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
            when (currentStep) {
                AudioLabStep.HUB -> {
                    AudioLabHubGrid(
                        cornerDp = cornerDp,
                        miniInset = miniInset,
                        accent = accent,
                        secondary = secondary,
                        onSelectTool = ::openTool
                    )
                }

                AudioLabStep.PICKER -> {
                    val tool = selectedTool ?: AudioLabTool.TRIM
                    val filtered = remember(nonStreamSongs, searchQuery) {
                        val q = searchQuery.trim().lowercase()
                        if (q.isEmpty()) nonStreamSongs
                        else nonStreamSongs.filter {
                            it.title.lowercase().contains(q) ||
                                it.artist.lowercase().contains(q) ||
                                it.album.lowercase().contains(q)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                            .fillMaxSize()
                            .padding(horizontal = 12.dp)
                    ) {
                        MikaSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = "Search songs to ${tool.label.lowercase()}…",
                            inputTestTag = "audio_lab_picker_search",
                            height = 46.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        )

                        if (tool.isMultiTrack && mergeQueue.isNotEmpty()) {
                            MikaClaySurface(
                                cornerRadius = 14.dp,
                                tintColor = accent,
                                tintStrength = 0.08f,
                                elevationDp = 4.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${mergeQueue.size} track${if (mergeQueue.size == 1) "" else "s"} selected",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Button(
                                        onClick = { currentStep = AudioLabStep.EDITOR },
                                        enabled = mergeQueue.size >= 2,
                                        modifier = Modifier.heightIn(min = 40.dp)
                                    ) {
                                        Text("Continue", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        if (filtered.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (searchQuery.isBlank()) "No local audio tracks found." else "No matching songs.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(bottom = 28.dp + miniInset),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filtered, key = { it.id }) { song ->
                                    val isChecked = tool.isMultiTrack && mergeQueue.any { it.id == song.id }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isChecked) {
                                            accent.copy(alpha = 0.14f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
                                        },
                                        border = BorderStroke(
                                            width = if (isChecked) 1.2.dp else 0.75.dp,
                                            color = if (isChecked) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                if (tool.isMultiTrack) {
                                                    val idx = mergeQueue.indexOfFirst { it.id == song.id }
                                                    if (idx >= 0) mergeQueue.removeAt(idx) else mergeQueue.add(song)
                                                } else if (tool == AudioLabTool.CONVERT) {
                                                    onOpenConverter(song)
                                                } else {
                                                    activeSong = song
                                                    currentStep = AudioLabStep.EDITOR
                                                }
                                            }
                                            .testTag("audio_lab_pick_song_${song.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            TrackArtwork(
                                                song = song,
                                                cornerRadius = 10.dp,
                                                bitmapSizePx = 112,
                                                modifier = Modifier.size(44.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = song.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = song.artist.ifBlank { "Unknown Artist" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = Formatters.formatDuration(song.durationMs),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (tool.isMultiTrack) {
                                                Checkbox(
                                                    checked = isChecked,
                                                    onCheckedChange = {
                                                        val idx = mergeQueue.indexOfFirst { it.id == song.id }
                                                        if (idx >= 0) mergeQueue.removeAt(idx) else mergeQueue.add(song)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AudioLabStep.EDITOR -> {
                    val tool = selectedTool ?: AudioLabTool.TRIM
                    val song = activeSong
                    val duration = (song?.durationMs ?: 30_000L).coerceAtLeast(1_500L)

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
                        if (!tool.isMultiTrack && song != null) {
                            item(key = "selected_song") {
                                SelectedTrackHeaderCard(
                                    song = song,
                                    cornerDp = cornerDp,
                                    onChangeSong = { currentStep = AudioLabStep.PICKER }
                                )
                            }
                        }

                        item(key = "tool_panel") {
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
                                    when (tool) {
                                        AudioLabTool.TRIM -> {
                                            val safeStart = startMs.coerceIn(0L, duration - 500L)
                                            val safeEnd = endMs.coerceIn(safeStart + 500L, duration)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Start: ${Formatters.formatDuration(safeStart)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                                Text("Clip: ${Formatters.formatDuration(safeEnd - safeStart)}", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.ExtraBold)
                                                Text("End: ${Formatters.formatDuration(safeEnd)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                            }
                                            RangeSlider(
                                                value = (safeStart.toFloat() / duration)..(safeEnd.toFloat() / duration),
                                                onValueChange = { r ->
                                                    startMs = (r.start * duration).roundToLong().coerceIn(0L, duration - 500L)
                                                    endMs = (r.endInclusive * duration).roundToLong().coerceIn(startMs + 500L, duration)
                                                }
                                            )
                                        }

                                        AudioLabTool.SPLIT -> {
                                            val safeSplit = splitMs.coerceIn(500L, duration - 500L)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Part 1: ${Formatters.formatDuration(safeSplit)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                                Text("Part 2: ${Formatters.formatDuration(duration - safeSplit)}", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
                                            }
                                            Slider(
                                                value = safeSplit.toFloat() / duration,
                                                onValueChange = { splitMs = (it * duration).roundToLong().coerceIn(500L, duration - 500L) }
                                            )
                                        }

                                        AudioLabTool.MERGE -> {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Queue (${mergeQueue.size} tracks)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                FilledTonalButton(onClick = { currentStep = AudioLabStep.PICKER }) {
                                                    Text("Edit Tracks")
                                                }
                                            }
                                            mergeQueue.forEachIndexed { idx, t ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text("${idx + 1}.", fontWeight = FontWeight.ExtraBold, color = accent)
                                                    Text(t.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(Formatters.formatDuration(t.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }

                                        AudioLabTool.RINGTONE -> {
                                            val safeStart = startMs.coerceIn(0L, duration - 500L)
                                            val safeEnd = endMs.coerceIn(safeStart + 500L, duration)
                                            Text("Quick Length", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                listOf(15, 30, 45).forEach { sec ->
                                                    FilterChip(
                                                        selected = abs((safeEnd - safeStart) - sec * 1000L) < 800L,
                                                        onClick = { endMs = (safeStart + sec * 1000L).coerceAtMost(duration) },
                                                        label = { Text("${sec}s") }
                                                    )
                                                }
                                            }
                                            RangeSlider(
                                                value = (safeStart.toFloat() / duration)..(safeEnd.toFloat() / duration),
                                                onValueChange = { r ->
                                                    startMs = (r.start * duration).roundToLong().coerceIn(0L, duration - 500L)
                                                    endMs = (r.endInclusive * duration).roundToLong().coerceIn(startMs + 500L, duration)
                                                }
                                            )
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("Peak Normalize", fontWeight = FontWeight.SemiBold)
                                                MikaSwitch(checked = normalizePeak, onCheckedChange = { normalizePeak = it })
                                            }
                                        }

                                        AudioLabTool.ENHANCE -> {
                                            Text("Fade In: ${String.format(Locale.US, "%.1fs", fadeInSec)}", fontWeight = FontWeight.Bold)
                                            Slider(value = fadeInSec, onValueChange = { fadeInSec = it }, valueRange = 0f..8f)
                                            Text("Fade Out: ${String.format(Locale.US, "%.1fs", fadeOutSec)}", fontWeight = FontWeight.Bold)
                                            Slider(value = fadeOutSec, onValueChange = { fadeOutSec = it }, valueRange = 0f..8f)
                                            val sign = if (gainDb >= 0f) "+" else ""
                                            Text("Gain: $sign${String.format(Locale.US, "%.1f dB", gainDb)}", fontWeight = FontWeight.Bold)
                                            Slider(value = gainDb, onValueChange = { gainDb = it }, valueRange = -12f..12f)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("Peak Normalize (-0.5 dB)", fontWeight = FontWeight.SemiBold)
                                                MikaSwitch(checked = normalizePeak, onCheckedChange = { normalizePeak = it })
                                            }
                                        }

                                        AudioLabTool.SPEED_PITCH -> {
                                            Text("Speed & Pitch Factor: ${String.format(Locale.US, "%.2fx", speedFactor)}", fontWeight = FontWeight.Bold)
                                            Text(
                                                "Alters tempo and voice pitch together (like tape / Nightcore / Slowed+Reverb).",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                listOf(0.80f to "Slowed", 0.90f to "Chill", 1.25f to "Fast", 1.40f to "Nightcore").forEach { (v, lbl) ->
                                                    FilterChip(
                                                        selected = abs(speedFactor - v) < 0.03f,
                                                        onClick = { speedFactor = v },
                                                        label = { Text(lbl) }
                                                    )
                                                }
                                            }
                                            Slider(value = speedFactor, onValueChange = { speedFactor = it }, valueRange = 0.6f..2.0f)
                                        }

                                        AudioLabTool.REVERSE -> {
                                            Text(
                                                "Decodes the entire track and reverses every sample cleanly into a new WAV file.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        AudioLabTool.LOOP_EXTEND -> {
                                            Text("Repeat Count: ${loopCount}x", fontWeight = FontWeight.Bold)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                listOf(2, 3, 4, 6).forEach { cnt ->
                                                    FilterChip(
                                                        selected = loopCount == cnt,
                                                        onClick = { loopCount = cnt },
                                                        label = { Text("${cnt}x") }
                                                    )
                                                }
                                            }
                                            Text(
                                                "Estimated output: ${Formatters.formatDuration(duration * loopCount)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = accent
                                            )
                                        }

                                        AudioLabTool.SILENCE_TRIM -> {
                                            Text("Silence Threshold: ${silenceDb.toInt()} dB", fontWeight = FontWeight.Bold)
                                            Text(
                                                "Automatically detects and trims quiet leading and trailing silence.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Slider(value = silenceDb, onValueChange = { silenceDb = it }, valueRange = -54f..-20f)
                                        }

                                        AudioLabTool.BASS_TREBLE -> {
                                            val bSign = if (bassDb >= 0f) "+" else ""
                                            Text("Bass Shelf (~320 Hz): $bSign${String.format(Locale.US, "%.1f dB", bassDb)}", fontWeight = FontWeight.Bold)
                                            Slider(value = bassDb, onValueChange = { bassDb = it }, valueRange = -10f..10f)
                                            val tSign = if (trebleDb >= 0f) "+" else ""
                                            Text("Treble Air: $tSign${String.format(Locale.US, "%.1f dB", trebleDb)}", fontWeight = FontWeight.Bold)
                                            Slider(value = trebleDb, onValueChange = { trebleDb = it }, valueRange = -10f..10f)
                                        }

                                        AudioLabTool.CONVERT -> Unit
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
                                            if (isProcessing) return@Button
                                            val isMerge = tool == AudioLabTool.MERGE
                                            if (isMerge && mergeQueue.size < 2) return@Button
                                            if (!isMerge && song == null) return@Button
                                            isProcessing = true
                                            progress = 0f
                                            statusError = null
                                            results = emptyList()
                                            scope.launch {
                                                val res: Result<List<AudioLabResult>> = when (tool) {
                                                    AudioLabTool.TRIM -> AudioLabEngine.trimAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, startMs, endMs, false
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.SPLIT -> AudioLabEngine.splitAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, splitMs, duration
                                                    ) { progress = it }.map { listOf(it.first, it.second) }
                                                    AudioLabTool.MERGE -> AudioLabEngine.mergeAudios(
                                                        context, mergeQueue.map { Uri.parse(it.contentUri) }, outputName.ifBlank { "merged_mix" }
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.RINGTONE -> AudioLabEngine.enhanceAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, startMs, endMs,
                                                        (fadeInSec * 1000f).roundToLong(), (fadeOutSec * 1000f).roundToLong(),
                                                        0f, normalizePeak, true
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.ENHANCE -> AudioLabEngine.enhanceAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, 0L, duration,
                                                        (fadeInSec * 1000f).roundToLong(), (fadeOutSec * 1000f).roundToLong(),
                                                        gainDb, normalizePeak, false
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.SPEED_PITCH -> AudioLabEngine.speedPitchAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, speedFactor
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.REVERSE -> AudioLabEngine.reverseAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.LOOP_EXTEND -> AudioLabEngine.loopExtendAudio(
                                                        context, Uri.parse(song!!.contentUri), outputName, loopCount
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.SILENCE_TRIM -> AudioLabEngine.trimSilence(
                                                        context, Uri.parse(song!!.contentUri), outputName, silenceDb
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.BASS_TREBLE -> AudioLabEngine.bassTrebleTilt(
                                                        context, Uri.parse(song!!.contentUri), outputName, bassDb, trebleDb
                                                    ) { progress = it }.map { listOf(it) }
                                                    AudioLabTool.CONVERT -> Result.success(emptyList())
                                                }
                                                res.onSuccess { out ->
                                                    results = out
                                                    if (tool != AudioLabTool.RINGTONE) onRescanLibrary()
                                                }.onFailure { err ->
                                                    statusError = err.message ?: "${tool.label} failed"
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = !isProcessing && (if (tool == AudioLabTool.MERGE) mergeQueue.size >= 2 else song != null),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("audio_lab_execute_btn")
                                    ) {
                                        Text(
                                            text = if (tool == AudioLabTool.RINGTONE) "Create Ringtone" else "Run ${tool.label}",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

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
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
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
                                                        ) { Text("Share") }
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
                                                            ) { Text("Set Default") }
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
}

@Composable
private fun AudioLabHubGrid(
    cornerDp: Dp,
    miniInset: Dp,
    accent: Color,
    secondary: Color,
    onSelectTool: (AudioLabTool) -> Unit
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
        item(key = "hub_banner") {
            MikaClaySurface(
                cornerRadius = cornerDp,
                tintColor = accent,
                tintStrength = 0.08f,
                elevationDp = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = MikaIcons.MagicPen,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pick a Studio Tool",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Tap any tool below to browse and choose which track to edit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(AudioLabTool.entries.chunked(2)) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEachIndexed { idx, tool ->
                    val tint = if ((tool.ordinal + idx) % 2 == 0) accent else secondary
                    MikaClaySurface(
                        cornerRadius = cornerDp,
                        tintColor = tint,
                        tintStrength = 0.07f,
                        elevationDp = 6.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(cornerDp))
                            .clickable { onSelectTool(tool) }
                            .testTag("audio_lab_tool_${tool.name.lowercase()}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(tint.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = tool.icon,
                                    contentDescription = tool.label,
                                    tint = tint,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tool.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tool.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SelectedTrackHeaderCard(
    song: Song,
    cornerDp: Dp,
    onChangeSong: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    MikaClaySurface(
        cornerRadius = cornerDp,
        tintColor = accent,
        tintStrength = 0.06f,
        elevationDp = 5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerDp))
            .clickable(onClick = onChangeSong)
            .testTag("audio_lab_pick_track_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TrackArtwork(
                song = song,
                cornerRadius = 10.dp,
                bitmapSizePx = 128,
                modifier = Modifier.size(48.dp)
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
            TextButton(onClick = onChangeSong) {
                Text("Change", fontWeight = FontWeight.Bold)
            }
        }
    }
}
