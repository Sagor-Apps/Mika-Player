package dev.sagor.mika.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sagor.mika.model.CustomEqPreset
import dev.sagor.mika.model.EqBiquadMath
import dev.sagor.mika.model.EqChannelTarget
import dev.sagor.mika.model.EqFilterType
import dev.sagor.mika.model.EqPreset
import dev.sagor.mika.model.EqualizerState
import dev.sagor.mika.model.ParametricEqBand
import dev.sagor.mika.ui.components.MikaSleekSlider
import dev.sagor.mika.ui.components.MikaSwitch
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.LocalMikaMiniPlayerBottomInset
import dev.sagor.mika.ui.theme.mikaCornerRadius
import dev.sagor.mika.ui.theme.mikaRoundedShape
import dev.sagor.mika.util.Formatters
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val EQ_PREFS_NAME = "mika_parametric_eq"
private const val KEY_CUSTOM_PRESETS = "custom_presets_json"
private const val KEY_ACTIVE_BANDS = "active_bands_json"
private const val KEY_AUTO_PREAMP = "auto_preamp"
private const val KEY_MANUAL_PREAMP = "manual_preamp_db"
private const val KEY_LIMITER_ENABLED = "limiter_enabled"
private const val KEY_SELECTED_TEMPLATE = "selected_template_name"

private object ParametricEqStorage {
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(EQ_PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCustomPresets(context: Context): List<CustomEqPreset> {
        val raw = prefs(context).getString(KEY_CUSTOM_PRESETS, null) ?: return emptyList()
        return EqBiquadMath.decodePresetListJson(raw)
    }

    fun saveCustomPresets(context: Context, list: List<CustomEqPreset>) {
        prefs(context).edit().putString(KEY_CUSTOM_PRESETS, EqBiquadMath.encodePresetListJson(list)).apply()
    }

    fun loadActiveState(context: Context, fallback: EqualizerState): Triple<List<ParametricEqBand>, Boolean, Pair<Float, Boolean>> {
        val p = prefs(context)
        val rawBands = p.getString(KEY_ACTIVE_BANDS, null)
        val loadedBands = rawBands?.let {
            EqBiquadMath.decodePresetJson(it)?.bands
        }?.takeIf { it.isNotEmpty() }
        val bands = if (loadedBands != null) {
            EqBiquadMath.resampleToTenBands(loadedBands)
        } else {
            EqBiquadMath.defaultBandsFromEqualizer(fallback)
        }
        val autoPreamp = p.getBoolean(KEY_AUTO_PREAMP, true)
        val manualPreamp = p.getFloat(KEY_MANUAL_PREAMP, 0f).coerceIn(-15f, 12f)
        val limiter = p.getBoolean(KEY_LIMITER_ENABLED, true)
        return Triple(bands, autoPreamp, manualPreamp to limiter)
    }

    fun saveActiveState(
        context: Context,
        bands: List<ParametricEqBand>,
        autoPreamp: Boolean,
        manualPreamp: Float,
        limiterEnabled: Boolean,
        selectedTemplateName: String?
    ) {
        val snapshot = CustomEqPreset(
            name = selectedTemplateName ?: "Active",
            bands = bands,
            preampDb = manualPreamp,
            autoPreamp = autoPreamp,
            limiterEnabled = limiterEnabled
        )
        prefs(context).edit()
            .putString(KEY_ACTIVE_BANDS, EqBiquadMath.encodePresetJson(snapshot))
            .putBoolean(KEY_AUTO_PREAMP, autoPreamp)
            .putFloat(KEY_MANUAL_PREAMP, manualPreamp)
            .putBoolean(KEY_LIMITER_ENABLED, limiterEnabled)
            .putString(KEY_SELECTED_TEMPLATE, selectedTemplateName)
            .apply()
    }

    fun loadSelectedTemplateName(context: Context): String? =
        prefs(context).getString(KEY_SELECTED_TEMPLATE, null)
}

/**
 * Unified Namida-style Parametric Equalizer Studio.
 * Combines the interactive multi-band biquad frequency-response curve, filter-type selector,
 * per-band Frequency/Gain/Q & L/R/All channel controls, Preamp with Auto & Limiter,
 * extended presets/templates, Save/Import/Export JSON, and hardware Bass Boost/Virtualizer dials
 * into a single cohesive equalizer workspace.
 */
@Composable
fun EqualizerStudioTab(
    equalizerState: EqualizerState,
    eqCurveMode: Boolean,
    onToggleCurveMode: () -> Unit,
    accent: Color,
    secondary: Color,
    onEqToggle: (Boolean) -> Unit,
    onEqSelectPreset: (EqPreset) -> Unit,
    onEqBandChange: (Int, Int) -> Unit,
    onEqBassBoostChange: (Int) -> Unit,
    onEqVirtualizerChange: (Int) -> Unit,
    onEqReset: () -> Unit
) {
    val context = LocalContext.current
    val mikaColors = LocalMikaColors.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val miniInset = LocalMikaMiniPlayerBottomInset.current
    val haptics = LocalHapticFeedback.current
    val cornerRadius = mikaCornerRadius()
    val cardShape = mikaRoundedShape()
    val studioTemplates = remember { EqBiquadMath.studioTemplates() }

    val initialState = remember {
        ParametricEqStorage.loadActiveState(context, equalizerState)
    }
    var bands by remember { mutableStateOf(initialState.first) }
    var selectedBandIndex by remember { mutableIntStateOf(0) }
    var draggingBandIndex by remember { mutableIntStateOf(-1) }
    var autoPreamp by remember { mutableStateOf(initialState.second) }
    var manualPreampDb by remember { mutableFloatStateOf(initialState.third.first) }
    var limiterEnabled by remember { mutableStateOf(initialState.third.second) }
    var customPresets by remember { mutableStateOf(ParametricEqStorage.loadCustomPresets(context)) }
    var selectedTemplateName by remember { mutableStateOf(ParametricEqStorage.loadSelectedTemplateName(context)) }
    var isSlotB by remember { mutableStateOf(false) }
    var slotABands by remember { mutableStateOf(initialState.first) }
    var slotBBands by remember {
        mutableStateOf(
            EqBiquadMath.defaultBandsFromEqualizer(
                equalizerState.copy(bandLevelsMb = List(equalizerState.bandLevelsMb.size) { 0 })
            )
        )
    }

    var showSaveDialog by remember { mutableStateOf(false) }
    var showTemplatesDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            kotlinx.coroutines.delay(2400L)
            feedbackMessage = null
        }
    }

    val safeSelectedIdx = selectedBandIndex.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
    val selectedBand = bands.getOrNull(safeSelectedIdx)
    val effectivePreampDb = remember(bands, autoPreamp, manualPreampDb) {
        if (autoPreamp) EqBiquadMath.computeAutoPreampDb(bands) else manualPreampDb
    }

    fun syncBandsToHardwareAndPrefs(
        nextBands: List<ParametricEqBand>,
        nextAutoPreamp: Boolean = autoPreamp,
        nextManualPreamp: Float = manualPreampDb,
        nextLimiter: Boolean = limiterEnabled,
        templateName: String? = selectedTemplateName,
        pushHardware: Boolean = true
    ) {
        val cleaned = nextBands.mapIndexed { idx, b -> b.copy(id = idx).sanitized() }
        bands = cleaned
        autoPreamp = nextAutoPreamp
        manualPreampDb = nextManualPreamp.coerceIn(-15f, 12f)
        limiterEnabled = nextLimiter
        selectedTemplateName = templateName
        ParametricEqStorage.saveActiveState(
            context = context,
            bands = cleaned,
            autoPreamp = nextAutoPreamp,
            manualPreamp = manualPreampDb,
            limiterEnabled = nextLimiter,
            selectedTemplateName = templateName
        )
        if (pushHardware) {
            val appliedPreamp = if (nextAutoPreamp) EqBiquadMath.computeAutoPreampDb(cleaned) else manualPreampDb
            val targetLevels = EqBiquadMath.bandsToHardwareLevelsMb(
                bands = cleaned,
                hardwareFreqsHz = equalizerState.bandFrequenciesHz,
                minMb = equalizerState.minBandLevelMb,
                maxMb = equalizerState.maxBandLevelMb,
                preampDb = appliedPreamp
            )
            targetLevels.forEachIndexed { idx, mb ->
                onEqBandChange(idx, mb)
            }
        }
    }

    fun applyPresetObject(preset: CustomEqPreset) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        selectedBandIndex = 0
        if (!equalizerState.enabled) onEqToggle(true)
        syncBandsToHardwareAndPrefs(
            nextBands = preset.bands,
            nextAutoPreamp = preset.autoPreamp,
            nextManualPreamp = preset.preampDb,
            nextLimiter = preset.limiterEnabled,
            templateName = preset.name,
            pushHardware = true
        )
        feedbackMessage = "Applied \"${preset.name}\""
    }

    fun applyLegacyEqPreset(preset: EqPreset) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onEqSelectPreset(preset)
        val gains10 = when (preset) {
            EqPreset.NORMAL -> listOf(1.5f, 1.0f, 0.5f, 0f, 0f, 0f, 0.5f, 1.0f, 1.5f, 2.0f)
            EqPreset.CLASSICAL -> listOf(3.5f, 3.0f, 2.0f, 1.0f, -0.5f, -1.0f, 0.5f, 2.0f, 3.0f, 4.0f)
            EqPreset.DANCE -> listOf(5.5f, 5.0f, 3.0f, 1.5f, 0f, 0f, 1.0f, 2.5f, 3.5f, 4.5f)
            EqPreset.FLAT -> List(10) { 0f }
            EqPreset.HIP_HOP -> listOf(6.0f, 5.5f, 4.0f, 2.0f, 0f, -0.5f, 0.5f, 1.5f, 2.5f, 3.0f)
            EqPreset.JAZZ -> listOf(3.0f, 2.5f, 1.5f, 0.5f, -1.0f, -1.5f, 0.5f, 2.0f, 3.0f, 3.5f)
            EqPreset.POP -> listOf(-1.0f, -0.5f, 1.5f, 3.0f, 4.5f, 4.0f, 2.5f, 1.0f, -0.5f, -1.0f)
            EqPreset.ROCK -> listOf(4.5f, 4.0f, 2.5f, 1.0f, -1.0f, -1.5f, 1.0f, 2.5f, 4.0f, 5.0f)
            EqPreset.CUSTOM -> bands.map { it.gainDb }
        }
        val mapped = EqBiquadMath.TEN_BAND_FREQUENCIES_HZ.mapIndexed { idx, hz ->
            val type = when (idx) {
                0 -> EqFilterType.LOW_SHELF
                EqBiquadMath.TEN_BAND_FREQUENCIES_HZ.lastIndex -> EqFilterType.HIGH_SHELF
                else -> EqFilterType.PEAK
            }
            ParametricEqBand(
                id = idx,
                freqHz = hz,
                gainDb = gains10.getOrElse(idx) { 0f },
                q = if (type == EqFilterType.PEAK) 1.4f else 0.71f,
                filterType = type,
                channel = EqChannelTarget.ALL
            )
        }
        selectedBandIndex = 0
        syncBandsToHardwareAndPrefs(
            nextBands = mapped,
            templateName = null,
            pushHardware = false
        )
    }

    val deckColor = if (mikaColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val consoleBorder = if (equalizerState.enabled) {
        accent.copy(alpha = if (mikaColors.isDark) 0.36f else 0.28f)
    } else {
        mikaColors.glassBorder.copy(alpha = 0.72f)
    }
    val statusColor by animateColorAsState(
        targetValue = if (equalizerState.enabled) accent else onSurfaceVariant,
        animationSpec = tween(220),
        label = "eq_studio_status_color"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (equalizerState.enabled) 1f else 0.62f,
        animationSpec = tween(220),
        label = "eq_studio_bypass_alpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .padding(bottom = 28.dp + miniInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Unified Namida-style Equalizer Card
        Surface(
            shape = cardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                alpha = if (mikaColors.isDark) 0.86f else 0.96f
            ),
            border = BorderStroke(1.dp, consoleBorder),
            tonalElevation = if (mikaColors.isDark) 2.dp else 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sound_control_unified_eq_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header: Status + Reset + Enable Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                                .size(40.dp)
                                .clip(RoundedCornerShape((cornerRadius * 0.85f).coerceAtLeast(8.dp)))
                                .background(statusColor.copy(alpha = if (equalizerState.enabled) 0.18f else 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = MikaIcons.Equalizer,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "10-Band EQ",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = statusColor.copy(alpha = if (equalizerState.enabled) 0.16f else 0.1f)
                                ) {
                                    Text(
                                        text = if (equalizerState.enabled) "LIVE" else "OFF",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 9.sp,
                                            letterSpacing = 0.5.sp
                                        ),
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = selectedTemplateName
                                    ?: if (equalizerState.enabled) {
                                        "${equalizerState.preset.label} · 31Hz–16kHz"
                                    } else {
                                        "Bypassed flat passthrough"
                                    },
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // A/B compare toggle
                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isSlotB) {
                                    slotBBands = bands
                                    isSlotB = false
                                    syncBandsToHardwareAndPrefs(slotABands, templateName = "Slot A")
                                    feedbackMessage = "Switched to Curve A"
                                } else {
                                    slotABands = bands
                                    isSlotB = true
                                    syncBandsToHardwareAndPrefs(slotBBands, templateName = "Slot B")
                                    feedbackMessage = "Switched to Curve B"
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = if (isSlotB) secondary.copy(alpha = 0.2f) else accent.copy(alpha = 0.14f),
                            border = BorderStroke(
                                1.dp,
                                if (isSlotB) secondary.copy(alpha = 0.55f) else accent.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("sound_control_eq_ab_button")
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isSlotB) "B" else "A",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (isSlotB) secondary else accent
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEqReset()
                                val flat = EqBiquadMath.defaultBandsFromEqualizer(
                                    equalizerState.copy(bandLevelsMb = List(equalizerState.bandLevelsMb.size) { 0 })
                                )
                                selectedBandIndex = 0
                                syncBandsToHardwareAndPrefs(
                                    nextBands = flat,
                                    nextAutoPreamp = true,
                                    nextManualPreamp = 0f,
                                    nextLimiter = true,
                                    templateName = null,
                                    pushHardware = false
                                )
                                feedbackMessage = "Equalizer reset to flat"
                            },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, mikaColors.glassBorder),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("sound_control_eq_reset_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = MikaIcons.Refresh,
                                    contentDescription = "Reset equalizer",
                                    tint = onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Reset",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = onSurface
                                )
                            }
                        }
                        MikaSwitch(
                            checked = equalizerState.enabled,
                            onCheckedChange = onEqToggle,
                            modifier = Modifier.testTag("sound_control_eq_switch")
                        )
                    }
                }

                // Inline feedback pill
                if (feedbackMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accent.copy(alpha = 0.14f),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                // Interactive 10-Band Response Curve Graph + Live dB & Frequency Labels
                Surface(
                    shape = RoundedCornerShape((cornerRadius * 0.9f).coerceAtLeast(12.dp)),
                    color = deckColor,
                    border = BorderStroke(1.dp, mikaColors.glassBorder.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(contentAlpha)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val badge = if (selectedBand != null) {
                                "${EqBiquadMath.formatBandFrequencyShort(selectedBand.freqHz)} Hz · ${formatSignedDb(selectedBand.gainDb)} dB · ${selectedBand.filterType.shortLabel}"
                            } else {
                                "DRAG CURVE NODES"
                            }
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (equalizerState.enabled) accent else onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Preamp ${formatSignedDb(effectivePreampDb)} dB",
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Subtle dB scale labels along left edge
                            Column(
                                modifier = Modifier
                                    .height(216.dp)
                                    .padding(vertical = 12.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.End
                            ) {
                                listOf("+15", "0", "-15").forEach { dbLbl ->
                                    Text(
                                        text = dbLbl,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = if (dbLbl == "0") FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = onSurfaceVariant.copy(alpha = if (dbLbl == "0") 0.85f else 0.55f)
                                    )
                                }
                            }

                            ParametricEqCurveCanvas(
                                bands = bands,
                                selectedBandIndex = safeSelectedIdx,
                                draggingBandIndex = draggingBandIndex,
                                preampDb = effectivePreampDb,
                                enabled = equalizerState.enabled,
                                accent = accent,
                                secondary = secondary,
                                onSelectBand = { selectedBandIndex = it },
                                onDragStateChange = { draggingBandIndex = it },
                                onBandMove = { idx, newFreq, newGain ->
                                    if (idx !in bands.indices) return@ParametricEqCurveCanvas
                                    val updated = bands.toMutableList()
                                    val prev = updated[idx]
                                    if (newGain == 0f && prev.gainDb != 0f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    updated[idx] = prev.copy(freqHz = newFreq, gainDb = newGain)
                                    syncBandsToHardwareAndPrefs(
                                        nextBands = updated,
                                        templateName = null,
                                        pushHardware = true
                                    )
                                },
                                onBandResetGain = { idx ->
                                    if (idx !in bands.indices) return@ParametricEqCurveCanvas
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val updated = bands.toMutableList()
                                    updated[idx] = updated[idx].copy(gainDb = 0f)
                                    selectedBandIndex = idx
                                    syncBandsToHardwareAndPrefs(
                                        nextBands = updated,
                                        templateName = null,
                                        pushHardware = true
                                    )
                                    feedbackMessage = "${EqBiquadMath.formatBandFrequencyShort(updated[idx].freqHz)} Hz reset to 0 dB"
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(216.dp)
                                    .testTag("sound_control_eq_preview")
                            )
                        }

                        HorizontalDivider(
                            color = mikaColors.glassBorder.copy(alpha = 0.4f),
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )

                        // 10-column live dB + frequency label strip (31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("sound_control_frequency_bands"),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            bands.forEachIndexed { idx, band ->
                                val isSelected = idx == safeSelectedIdx
                                val gainVal = band.gainDb
                                val gainText = formatSignedDb(gainVal)
                                val freqText = EqBiquadMath.formatBandFrequencyShort(band.freqHz)
                                val colColor by animateColorAsState(
                                    targetValue = if (isSelected) accent.copy(alpha = 0.18f) else Color.Transparent,
                                    animationSpec = tween(160),
                                    label = "eq_band_col_bg_$idx"
                                )
                                Surface(
                                    onClick = {
                                        selectedBandIndex = idx
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = colColor,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .heightIn(min = 48.dp)
                                        .testTag("eq_band_label_$idx")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = gainText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.5.sp,
                                                fontWeight = if (isSelected || abs(gainVal) > 0.1f) FontWeight.ExtraBold else FontWeight.Medium
                                            ),
                                            color = when {
                                                !equalizerState.enabled -> onSurfaceVariant.copy(alpha = 0.55f)
                                                isSelected -> accent
                                                gainVal > 0.1f -> accent.copy(alpha = 0.9f)
                                                gainVal < -0.1f -> secondary.copy(alpha = 0.9f)
                                                else -> onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Text(
                                            text = freqText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                            ),
                                            color = if (isSelected) onSurface else onSurfaceVariant.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Preset Options directly below the graph & band strip
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sound_control_eq_preset_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(EqPreset.entries, key = { "legacy_${it.name}" }) { preset ->
                        val selected = selectedTemplateName == null && equalizerState.preset == preset
                        PresetPillChip(
                            label = preset.label,
                            selected = selected,
                            accent = accent,
                            onClick = { applyLegacyEqPreset(preset) },
                            testTag = "sound_control_eq_preset_${preset.name.lowercase()}"
                        )
                    }
                    items(studioTemplates, key = { "studio_${it.name}" }) { tmpl ->
                        val selected = selectedTemplateName == tmpl.name
                        PresetPillChip(
                            label = tmpl.name,
                            selected = selected,
                            accent = accent,
                            onClick = { applyPresetObject(tmpl) },
                            testTag = "sound_control_eq_studio_${tmpl.name.lowercase().replace(' ', '_')}"
                        )
                    }
                    items(customPresets, key = { "custom_${it.name}" }) { preset ->
                        val selected = selectedTemplateName == preset.name
                        PresetPillChip(
                            label = "★ ${preset.name}",
                            selected = selected,
                            accent = secondary,
                            onClick = { applyPresetObject(preset) },
                            testTag = "sound_control_eq_custom_${preset.name.lowercase().replace(' ', '_')}"
                        )
                    }
                }

                // Selected Band Parameter Editor (Filter Type, Channel, Freq, Gain, Q)
                if (selectedBand != null) {
                    Surface(
                        shape = RoundedCornerShape((cornerRadius * 0.85f).coerceAtLeast(10.dp)),
                        color = deckColor.copy(alpha = if (mikaColors.isDark) 0.72f else 0.92f),
                        border = BorderStroke(1.dp, mikaColors.glassBorder.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(contentAlpha)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Filter Type Selector
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                EqFilterType.entries.forEach { ft ->
                                    val active = selectedBand.filterType == ft
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                val updated = bands.toMutableList()
                                                updated[safeSelectedIdx] = selectedBand.copy(filterType = ft)
                                                syncBandsToHardwareAndPrefs(updated, templateName = null)
                                            }
                                            .testTag("eq_filter_${ft.name.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (active) accent.copy(alpha = 0.20f) else Color.Transparent,
                                            border = BorderStroke(
                                                width = if (active) 1.dp else 0.8.dp,
                                                color = if (active) accent.copy(alpha = 0.60f) else mikaColors.glassBorder.copy(alpha = 0.55f)
                                            )
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .heightIn(min = 30.dp)
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = ft.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = if (active) accent else onSurface.copy(alpha = 0.84f),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Channel Target (All / Left / Right)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Channel",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    EqChannelTarget.entries.forEach { ch ->
                                        val active = selectedBand.channel == ch
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    val updated = bands.toMutableList()
                                                    updated[safeSelectedIdx] = selectedBand.copy(channel = ch)
                                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                                }
                                                .testTag("eq_channel_${ch.name.lowercase()}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (active) secondary.copy(alpha = 0.20f) else Color.Transparent,
                                                border = BorderStroke(
                                                    width = if (active) 1.dp else 0.8.dp,
                                                    color = if (active) secondary.copy(alpha = 0.60f) else mikaColors.glassBorder.copy(alpha = 0.55f)
                                                )
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .heightIn(min = 30.dp)
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = ch.label,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                                        ),
                                                        color = if (active) secondary else onSurface.copy(alpha = 0.84f),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Frequency Slider (log scale 20Hz..20kHz)
                            CompactEqParamRow(
                                label = "Freq",
                                valueText = Formatters.formatFrequencyHz(selectedBand.freqHz.roundToInt()),
                                value = EqBiquadMath.freqToNorm(selectedBand.freqHz),
                                valueRange = 0f..1f,
                                accent = accent,
                                secondary = secondary,
                                onValueChange = { norm ->
                                    val updated = bands.toMutableList()
                                    updated[safeSelectedIdx] = selectedBand.copy(freqHz = EqBiquadMath.normToFreq(norm))
                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                }
                            )

                            // Gain Slider (-15..+15 dB)
                            CompactEqParamRow(
                                label = "Gain",
                                valueText = "${formatSignedDb(selectedBand.gainDb)} dB",
                                value = selectedBand.gainDb,
                                valueRange = EqBiquadMath.MIN_GAIN_DB..EqBiquadMath.MAX_GAIN_DB,
                                accent = accent,
                                secondary = secondary,
                                onReset = {
                                    val updated = bands.toMutableList()
                                    updated[safeSelectedIdx] = selectedBand.copy(gainDb = 0f)
                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                },
                                onValueChange = { g ->
                                    val snapped = if (abs(g) < 0.2f) 0f else (g * 2f).roundToInt() / 2f
                                    val updated = bands.toMutableList()
                                    updated[safeSelectedIdx] = selectedBand.copy(gainDb = snapped)
                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                }
                            )

                            // Q Factor Slider (0.25..10.0)
                            CompactEqParamRow(
                                label = "Q",
                                valueText = String.format(Locale.US, "%.2f", selectedBand.q),
                                value = selectedBand.q,
                                valueRange = EqBiquadMath.MIN_Q..EqBiquadMath.MAX_Q,
                                accent = accent,
                                secondary = secondary,
                                onReset = {
                                    val updated = bands.toMutableList()
                                    updated[safeSelectedIdx] = selectedBand.copy(q = 1.0f)
                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                },
                                onValueChange = { q ->
                                    val updated = bands.toMutableList()
                                    updated[safeSelectedIdx] = selectedBand.copy(q = q.coerceIn(EqBiquadMath.MIN_Q, EqBiquadMath.MAX_Q))
                                    syncBandsToHardwareAndPrefs(updated, templateName = null)
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(color = mikaColors.glassBorder.copy(alpha = 0.55f))

                // Preamp Row with Auto & Limiter Toggles
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(contentAlpha),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Preamp",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = onSurface
                            )
                            Text(
                                text = "${formatSignedDb(effectivePreampDb)} dB · ${if (autoPreamp) "Auto anti-clip" else "Manual gain"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (effectivePreampDb < -0.1f) secondary else onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterToggleChip(
                                label = "Auto",
                                active = autoPreamp,
                                accent = accent,
                                onClick = {
                                    syncBandsToHardwareAndPrefs(
                                        nextBands = bands,
                                        nextAutoPreamp = !autoPreamp
                                    )
                                },
                                testTag = "eq_auto_preamp_toggle"
                            )
                            FilterToggleChip(
                                label = "Limiter",
                                active = limiterEnabled,
                                accent = secondary,
                                onClick = {
                                    syncBandsToHardwareAndPrefs(
                                        nextBands = bands,
                                        nextLimiter = !limiterEnabled
                                    )
                                },
                                testTag = "eq_limiter_toggle"
                            )
                        }
                    }
                    if (!autoPreamp) {
                        MikaSleekSlider(
                            value = manualPreampDb,
                            onValueChange = {
                                val snapped = if (abs(it) < 0.25f) 0f else (it * 2f).roundToInt() / 2f
                                syncBandsToHardwareAndPrefs(
                                    nextBands = bands,
                                    nextAutoPreamp = false,
                                    nextManualPreamp = snapped
                                )
                            },
                            valueRange = -15f..12f,
                            accentColor = accent,
                            secondaryColor = secondary,
                            trackHeight = 3.dp,
                            thumbRadius = 6.dp
                        )
                    }
                }

                HorizontalDivider(color = mikaColors.glassBorder.copy(alpha = 0.45f))

                // Action Bar: Save as Preset | Templates | Import | Export
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EqActionMiniButton(
                        icon = MikaIcons.Save,
                        label = "Save",
                        accent = accent,
                        onClick = { showSaveDialog = true },
                        modifier = Modifier.weight(1f).testTag("eq_save_preset_button")
                    )
                    EqActionMiniButton(
                        icon = MikaIcons.Layers,
                        label = "Templates",
                        accent = accent,
                        onClick = { showTemplatesDialog = true },
                        modifier = Modifier.weight(1f).testTag("eq_templates_button")
                    )
                    EqActionMiniButton(
                        icon = MikaIcons.ArrowDown,
                        label = "Import",
                        accent = secondary,
                        onClick = { showImportDialog = true },
                        modifier = Modifier.weight(1f).testTag("eq_import_button")
                    )
                    EqActionMiniButton(
                        icon = MikaIcons.Share,
                        label = "Export",
                        accent = secondary,
                        onClick = {
                            val exportObj = CustomEqPreset(
                                name = selectedTemplateName ?: "Mika Custom EQ",
                                bands = bands,
                                preampDb = manualPreampDb,
                                autoPreamp = autoPreamp,
                                limiterEnabled = limiterEnabled
                            )
                            val json = EqBiquadMath.encodePresetJson(exportObj)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Mika EQ Preset", json))
                            feedbackMessage = "Preset JSON copied to clipboard"
                        },
                        modifier = Modifier.weight(1f).testTag("eq_export_button")
                    )
                }
            }
        }

        // Side-by-Side Rotary Hardware Knobs (Bass Boost & Virtualizer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(contentAlpha),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RotaryHardwareKnobCard(
                title = "Bass Boost",
                subtitle = "Low-end punch",
                value = equalizerState.bassBoostStrength,
                enabled = equalizerState.enabled,
                accent = accent,
                secondary = secondary,
                icon = MikaIcons.Sound,
                onValueChange = onEqBassBoostChange,
                onReset = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onEqBassBoostChange(0)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("sound_control_bass_knob")
            )
            RotaryHardwareKnobCard(
                title = "Virtualizer",
                subtitle = "3D soundstage",
                value = equalizerState.virtualizerStrength,
                enabled = equalizerState.enabled,
                accent = secondary,
                secondary = accent,
                icon = MikaIcons.Radar,
                onValueChange = onEqVirtualizerChange,
                onReset = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onEqVirtualizerChange(0)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("sound_control_virtualizer_knob")
            )
        }
    }

    // Save as Preset Dialog
    if (showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save EQ Preset", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it.take(28) },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = presetName.trim().ifBlank { "Custom ${customPresets.size + 1}" }
                        val saved = CustomEqPreset(
                            name = trimmed,
                            bands = bands,
                            preampDb = manualPreampDb,
                            autoPreamp = autoPreamp,
                            limiterEnabled = limiterEnabled
                        )
                        val nextList = customPresets.filterNot { it.name.equals(trimmed, ignoreCase = true) } + saved
                        customPresets = nextList
                        ParametricEqStorage.saveCustomPresets(context, nextList)
                        selectedTemplateName = trimmed
                        showSaveDialog = false
                        feedbackMessage = "Saved \"$trimmed\""
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Templates Dialog
    if (showTemplatesDialog) {
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text("EQ Templates", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    studioTemplates.forEach { tmpl ->
                        Surface(
                            onClick = {
                                applyPresetObject(tmpl)
                                showTemplatesDialog = false
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (selectedTemplateName == tmpl.name) accent else mikaColors.glassBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = tmpl.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = onSurface
                                    )
                                    Text(
                                        text = tmpl.bands.joinToString(" · ") { "${it.filterType.shortLabel} ${formatSignedDb(it.gainDb)}" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = MikaIcons.Check,
                                    contentDescription = null,
                                    tint = if (selectedTemplateName == tmpl.name) accent else Color.Transparent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (customPresets.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            text = "Saved Presets",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        customPresets.forEach { preset ->
                            Surface(
                                onClick = {
                                    applyPresetObject(preset)
                                    showTemplatesDialog = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = onSurface
                                    )
                                    Surface(
                                        onClick = {
                                            val updated = customPresets.filterNot { it.name == preset.name }
                                            customPresets = updated
                                            ParametricEqStorage.saveCustomPresets(context, updated)
                                        },
                                        shape = CircleShape,
                                        color = Color.Transparent,
                                        modifier = Modifier.minimumInteractiveComponentSize().size(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = MikaIcons.Trash,
                                                contentDescription = "Delete preset",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatesDialog = false }) { Text("Close") }
            }
        )
    }

    // Import Preset JSON Dialog
    if (showImportDialog) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val initialClip = remember {
            clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        }
        var rawJson by remember { mutableStateOf(initialClip) }
        var importError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import EQ JSON", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rawJson,
                        onValueChange = {
                            rawJson = it
                            importError = null
                        },
                        label = { Text("Paste preset JSON") },
                        minLines = 4,
                        maxLines = 8,
                        isError = importError != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (importError != null) {
                        Text(
                            text = importError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val decoded = EqBiquadMath.decodePresetJson(rawJson)
                        if (decoded == null) {
                            importError = "Invalid EQ preset JSON"
                        } else {
                            val nextList = customPresets.filterNot { it.name.equals(decoded.name, ignoreCase = true) } + decoded
                            customPresets = nextList
                            ParametricEqStorage.saveCustomPresets(context, nextList)
                            applyPresetObject(decoded)
                            showImportDialog = false
                        }
                    }
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ParametricEqCurveCanvas(
    bands: List<ParametricEqBand>,
    selectedBandIndex: Int,
    draggingBandIndex: Int,
    preampDb: Float,
    enabled: Boolean,
    accent: Color,
    secondary: Color,
    onSelectBand: (Int) -> Unit,
    onDragStateChange: (Int) -> Unit,
    onBandMove: (Int, Float, Float) -> Unit,
    onBandResetGain: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val mikaColors = LocalMikaColors.current
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (mikaColors.isDark) 0.08f else 0.14f)
    val zeroLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (mikaColors.isDark) 0.28f else 0.36f)
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f)
    val activeAccent = if (enabled) accent else inactiveColor
    val activeSecondary = if (enabled) secondary else inactiveColor

    val latestBands by rememberUpdatedState(bands)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnSelect by rememberUpdatedState(onSelectBand)
    val latestOnDragState by rememberUpdatedState(onDragStateChange)
    val latestOnMove by rememberUpdatedState(onBandMove)
    val latestOnResetGain by rememberUpdatedState(onBandResetGain)
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var activeDragIdx by remember { mutableIntStateOf(-1) }

    val minDb = -15f
    val maxDb = 15f
    val dbSpan = maxDb - minDb

    val density = androidx.compose.ui.platform.LocalDensity.current
    val padPx = remember(density) { with(density) { 16.dp.toPx() } }

    fun nearestBandIndex(pos: Offset): Int {
        val drawW = (canvasSize.width - padPx * 2f).coerceAtLeast(1f)
        val drawH = (canvasSize.height - padPx * 2f).coerceAtLeast(1f)
        return latestBands.indices.minByOrNull { idx ->
            val b = latestBands[idx]
            val bx = padPx + EqBiquadMath.freqToNorm(b.freqHz) * drawW
            val by = padPx + (1f - ((b.gainDb - minDb) / dbSpan).coerceIn(0f, 1f)) * drawH
            hypot(pos.x - bx, pos.y - by)
        } ?: -1
    }

    fun applyBandDrag(idx: Int, pos: Offset) {
        if (!latestEnabled || idx !in latestBands.indices || canvasSize.width <= 0f || canvasSize.height <= 0f) return
        val drawW = (canvasSize.width - padPx * 2f).coerceAtLeast(1f)
        val drawH = (canvasSize.height - padPx * 2f).coerceAtLeast(1f)
        val normX = ((pos.x - padPx) / drawW).coerceIn(0f, 1f)
        val normY = 1f - ((pos.y - padPx) / drawH).coerceIn(0f, 1f)
        val newFreq = EqBiquadMath.normToFreq(normX)
        val rawGain = minDb + normY * dbSpan
        val snappedGain = if (abs(rawGain) < 0.65f) 0f else (rawGain * 2f).roundToInt() / 2f
        latestOnMove(idx, newFreq, snappedGain.coerceIn(minDb, maxDb))
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        if (!latestEnabled || latestBands.isEmpty()) return@detectTapGestures
                        val idx = nearestBandIndex(pos)
                        if (idx >= 0) {
                            latestOnSelect(idx)
                            applyBandDrag(idx, pos)
                        }
                    },
                    onDoubleTap = { pos ->
                        if (!latestEnabled || latestBands.isEmpty()) return@detectTapGestures
                        val idx = nearestBandIndex(pos)
                        if (idx >= 0) {
                            latestOnResetGain(idx)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        if (!latestEnabled || latestBands.isEmpty()) return@detectDragGestures
                        val idx = nearestBandIndex(start)
                        activeDragIdx = idx
                        if (idx >= 0) {
                            latestOnSelect(idx)
                            latestOnDragState(idx)
                            applyBandDrag(idx, start)
                        }
                    },
                    onDrag = { change, _ ->
                        if (activeDragIdx >= 0) {
                            change.consume()
                            applyBandDrag(activeDragIdx, change.position)
                        }
                    },
                    onDragEnd = {
                        activeDragIdx = -1
                        latestOnDragState(-1)
                    },
                    onDragCancel = {
                        activeDragIdx = -1
                        latestOnDragState(-1)
                    }
                )
            }
            .semantics {
                contentDescription = "Interactive parametric equalizer response curve"
            }
    ) {
        val pad = 16.dp.toPx()
        val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
        val drawH = (size.height - pad * 2f).coerceAtLeast(1f)
        val zeroY = pad + (1f - ((0f - minDb) / dbSpan)) * drawH

        // Horizontal dB lines
        listOf(-15f, -10f, -5f, 5f, 10f, 15f).forEach { db ->
            val y = pad + (1f - ((db - minDb) / dbSpan)) * drawH
            drawLine(gridColor, Offset(pad, y), Offset(size.width - pad, y), strokeWidth = 1.dp.toPx())
        }
        // Vertical lines at canonical 10-band frequencies (31Hz..16kHz)
        EqBiquadMath.TEN_BAND_FREQUENCIES_HZ.forEach { hz ->
            val x = pad + EqBiquadMath.freqToNorm(hz) * drawW
            drawLine(gridColor, Offset(x, pad), Offset(x, size.height - pad), strokeWidth = 1.dp.toPx())
        }
        // Highlight vertical guide for the selected / dragged band
        bands.getOrNull(selectedBandIndex)?.let { sel ->
            val sx = pad + EqBiquadMath.freqToNorm(sel.freqHz) * drawW
            drawLine(
                color = activeAccent.copy(alpha = if (draggingBandIndex >= 0) 0.55f else 0.25f),
                start = Offset(sx, pad),
                end = Offset(sx, size.height - pad),
                strokeWidth = 1.2.dp.toPx()
            )
        }
        // Dashed 0 dB center line
        drawLine(
            color = zeroLineColor,
            start = Offset(pad, zeroY),
            end = Offset(size.width - pad, zeroY),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )

        if (bands.isEmpty()) return@Canvas

        // Build exact band control points sorted by horizontal frequency position so the
        // monotone cubic Hermite spline passes strictly through every band dot without drift.
        val points = bands.mapIndexed { idx, band ->
            val x = pad + EqBiquadMath.freqToNorm(band.freqHz) * drawW
            val y = pad + (1f - ((band.gainDb - minDb) / dbSpan).coerceIn(0f, 1f)) * drawH
            Triple(idx, Offset(x, y), band)
        }.sortedWith(compareBy({ it.second.x }, { it.first }))

        val bottomY = size.height - pad

        // Subtle vertical fader tracks for each band (filled lower stem up to the dot)
        points.forEach { (origIdx, pt, band) ->
            val isSelected = origIdx == selectedBandIndex
            val stemColor = when (band.channel) {
                EqChannelTarget.LEFT -> activeAccent
                EqChannelTarget.RIGHT -> activeSecondary
                EqChannelTarget.ALL -> lerpColor(activeAccent, activeSecondary, origIdx.toFloat() / bands.lastIndex.coerceAtLeast(1))
            }
            drawLine(
                color = (if (mikaColors.isDark) Color.White else Color.Black).copy(alpha = if (mikaColors.isDark) 0.16f else 0.18f),
                start = Offset(pt.x, pad),
                end = Offset(pt.x, bottomY),
                strokeWidth = if (isSelected) 2.2.dp.toPx() else 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = stemColor.copy(alpha = if (enabled) (if (isSelected) 0.92f else 0.68f) else 0.35f),
                start = Offset(pt.x, pt.y),
                end = Offset(pt.x, bottomY),
                strokeWidth = if (isSelected) 2.4.dp.toPx() else 1.7.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Fritsch-Carlson monotone cubic Hermite spline through exact band dots
        val curvePath = Path()
        val firstPt = points.first().second
        val lastPt = points.last().second
        curvePath.moveTo(pad, firstPt.y)
        if (firstPt.x > pad) {
            curvePath.lineTo(firstPt.x, firstPt.y)
        }
        val n = points.size
        if (n >= 2) {
            val xs = FloatArray(n) { points[it].second.x }
            val ys = FloatArray(n) { points[it].second.y }
            val dxs = FloatArray(n - 1) { (xs[it + 1] - xs[it]).coerceAtLeast(0.001f) }
            val dys = FloatArray(n - 1) { ys[it + 1] - ys[it] }
            val ms = FloatArray(n - 1) { dys[it] / dxs[it] }
            val tangents = FloatArray(n)
            tangents[0] = ms[0]
            tangents[n - 1] = ms[n - 2]
            for (i in 1 until n - 1) {
                val mPrev = ms[i - 1]
                val mNext = ms[i]
                if (mPrev * mNext <= 0f) {
                    tangents[i] = 0f
                } else {
                    val w1 = 2f * dxs[i] + dxs[i - 1]
                    val w2 = dxs[i] + 2f * dxs[i - 1]
                    tangents[i] = (w1 + w2) / (w1 / mPrev + w2 / mNext)
                }
            }
            for (i in 0 until n - 1) {
                val x0 = xs[i]
                val y0 = ys[i]
                val x1 = xs[i + 1]
                val y1 = ys[i + 1]
                val dx = x1 - x0
                if (dx <= 0.5f) {
                    curvePath.lineTo(x1, y1)
                } else {
                    val c1x = x0 + dx / 3f
                    val c1y = (y0 + tangents[i] * dx / 3f).coerceIn(pad, bottomY)
                    val c2x = x1 - dx / 3f
                    val c2y = (y1 - tangents[i + 1] * dx / 3f).coerceIn(pad, bottomY)
                    curvePath.cubicTo(c1x, c1y, c2x, c2y, x1, y1)
                }
            }
        }
        val rightEdge = pad + drawW
        if (lastPt.x < rightEdge) {
            curvePath.lineTo(rightEdge, lastPt.y)
        }

        val fillPath = Path().apply {
            addPath(curvePath)
            lineTo(rightEdge, bottomY)
            lineTo(pad, bottomY)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                listOf(
                    activeAccent.copy(alpha = if (enabled) 0.30f else 0.09f),
                    activeSecondary.copy(alpha = if (enabled) 0.12f else 0.03f),
                    Color.Transparent
                ),
                startY = pad,
                endY = bottomY
            )
        )
        drawPath(
            path = curvePath,
            brush = Brush.horizontalGradient(listOf(activeAccent, activeSecondary)),
            style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
        )

        // Draggable parametric band nodes seated strictly on the curve
        points.forEach { (idx, pt, band) ->
            val isSelected = idx == selectedBandIndex
            val isDragging = idx == draggingBandIndex
            val nodeColor = when (band.channel) {
                EqChannelTarget.LEFT -> activeAccent
                EqChannelTarget.RIGHT -> activeSecondary
                EqChannelTarget.ALL -> lerpColor(activeAccent, activeSecondary, idx.toFloat() / bands.lastIndex.coerceAtLeast(1))
            }
            if (isSelected || isDragging) {
                drawCircle(
                    color = nodeColor.copy(alpha = if (isDragging) 0.36f else 0.24f),
                    radius = if (isDragging) 16.dp.toPx() else 12.dp.toPx(),
                    center = pt
                )
            }
            drawCircle(
                color = if (mikaColors.isDark) Color(0xFF0E131B) else Color.White,
                radius = if (isSelected) 7.5.dp.toPx() else 6.0.dp.toPx(),
                center = pt
            )
            drawCircle(
                color = nodeColor,
                radius = if (isSelected) 5.2.dp.toPx() else 4.2.dp.toPx(),
                center = pt
            )
        }
    }
}

@Composable
private fun CompactEqParamRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    secondary: Color,
    onValueChange: (Float) -> Unit,
    onReset: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(34.dp)
        )
        Box(modifier = Modifier.weight(1f)) {
            MikaSleekSlider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = onValueChange,
                valueRange = valueRange,
                accentColor = accent,
                secondaryColor = secondary,
                trackHeight = 3.dp,
                thumbRadius = 6.dp
            )
        }
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (onReset != null) accent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .width(56.dp)
                .then(
                    if (onReset != null) Modifier.clickable { onReset() } else Modifier
                )
        )
    }
}

@Composable
private fun FilterToggleChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String
) {
    val mikaColors = LocalMikaColors.current
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (active) accent.copy(alpha = 0.18f) else Color.Transparent,
            border = BorderStroke(
                width = if (active) 1.dp else 0.8.dp,
                color = if (active) accent.copy(alpha = 0.58f) else mikaColors.glassBorder.copy(alpha = 0.55f)
            )
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (active) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun PresetPillChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String
) {
    val mikaColors = LocalMikaColors.current
    val chipBg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.20f) else Color.Transparent,
        animationSpec = tween(180),
        label = "eq_preset_bg_$label"
    )
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = chipBg,
            border = BorderStroke(
                width = if (selected) 1.dp else 0.8.dp,
                color = if (selected) accent.copy(alpha = 0.58f) else mikaColors.glassBorder.copy(alpha = 0.55f)
            )
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (selected) {
                    Icon(
                        imageVector = MikaIcons.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun EqActionMiniButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mikaColors = LocalMikaColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, mikaColors.glassBorder.copy(alpha = 0.65f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RotaryHardwareKnobCard(
    title: String,
    subtitle: String,
    value: Int,
    enabled: Boolean,
    accent: Color,
    secondary: Color,
    icon: ImageVector,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mikaColors = LocalMikaColors.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val deckColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (mikaColors.isDark) 0.82f else 0.94f
    )
    val dialSurface = if (mikaColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val trackColor = onSurface.copy(alpha = if (mikaColors.isDark) 0.14f else 0.1f)
    val percent = (value / 10).coerceIn(0, 100)
    val animatedFrac by animateFloatAsState(
        targetValue = (value / 1000f).coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "rotary_knob_$title"
    )
    val latestValue by rememberUpdatedState(value)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnReset by rememberUpdatedState(onReset)

    Surface(
        shape = mikaRoundedShape(),
        color = deckColor,
        border = BorderStroke(
            1.dp,
            if (enabled && value > 0) accent.copy(alpha = 0.35f) else mikaColors.glassBorder.copy(alpha = 0.72f)
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) accent else onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(100.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { if (latestEnabled) latestOnReset() },
                            onTap = {
                                if (!latestEnabled) return@detectTapGestures
                                val next = (latestValue + 100).takeIf { it <= 1000 } ?: 0
                                latestOnChange(next)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            if (!latestEnabled) return@detectDragGestures
                            change.consume()
                            val delta = (-dragAmount.y + dragAmount.x) * 4.5f
                            val next = (latestValue + delta).roundToInt().coerceIn(0, 1000)
                            latestOnChange(next)
                        }
                    }
                    .semantics {
                        contentDescription = "$title knob at $percent percent. Drag to adjust or double-tap to reset."
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val outerRadius = size.minDimension / 2f - 6.dp.toPx()
                    val startAngle = 135f
                    val sweepTotal = 270f
                    val ticks = 18
                    for (i in 0..ticks) {
                        val frac = i.toFloat() / ticks
                        val rad = ((startAngle + frac * sweepTotal) * PI / 180.0)
                        val isLit = enabled && frac <= animatedFrac + 0.01f
                        val innerTick = outerRadius - 3.dp.toPx()
                        val outerTick = outerRadius + 3.dp.toPx()
                        drawLine(
                            color = if (isLit) lerpColor(accent, secondary, frac) else trackColor,
                            start = Offset(
                                center.x + (cos(rad) * innerTick).toFloat(),
                                center.y + (sin(rad) * innerTick).toFloat()
                            ),
                            end = Offset(
                                center.x + (cos(rad) * outerTick).toFloat(),
                                center.y + (sin(rad) * outerTick).toFloat()
                            ),
                            strokeWidth = if (i % 6 == 0) 2.2.dp.toPx() else 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    val arcRadius = outerRadius - 9.dp.toPx()
                    val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                    val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                    drawArc(
                        color = trackColor,
                        startAngle = startAngle,
                        sweepAngle = sweepTotal,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    if (animatedFrac > 0.005f) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = if (enabled) listOf(accent, secondary, accent) else listOf(trackColor, trackColor)
                            ),
                            startAngle = startAngle,
                            sweepAngle = sweepTotal * animatedFrac,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    val capRadius = arcRadius - 8.dp.toPx()
                    drawCircle(color = dialSurface, radius = capRadius, center = center)
                    drawCircle(
                        color = if (enabled && value > 0) accent.copy(alpha = 0.5f) else trackColor,
                        radius = capRadius,
                        center = center,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                    val indicatorRad = ((startAngle + animatedFrac * sweepTotal) * PI / 180.0)
                    val dotDist = capRadius - 6.dp.toPx()
                    drawCircle(
                        color = if (enabled) accent else onSurfaceVariant.copy(alpha = 0.45f),
                        radius = 3.dp.toPx(),
                        center = Offset(
                            center.x + (cos(indicatorRad) * dotDist).toFloat(),
                            center.y + (sin(indicatorRad) * dotDist).toFloat()
                        )
                    )
                }
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (enabled && value > 0) accent else onSurface
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatSignedDb(db: Float): String {
    return when {
        abs(db) < 0.05f -> "0"
        db > 0f -> if (abs(db - db.roundToInt()) < 0.05f) "+${db.roundToInt()}" else String.format(Locale.US, "+%.1f", db)
        else -> if (abs(db - db.roundToInt()) < 0.05f) "${db.roundToInt()}" else String.format(Locale.US, "%.1f", db)
    }
}

private fun lerpColor(start: Color, end: Color, fraction: Float): Color {
    val t = fraction.coerceIn(0f, 1f)
    return Color(
        red = start.red + (end.red - start.red) * t,
        green = start.green + (end.green - start.green) * t,
        blue = start.blue + (end.blue - start.blue) * t,
        alpha = start.alpha + (end.alpha - start.alpha) * t
    )
}
