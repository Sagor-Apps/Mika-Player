package dev.sagor.mika.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
enum class EqFilterType(val label: String, val shortLabel: String) {
    PEAK("Peak", "PK"),
    LOW_SHELF("Low shelf", "LS"),
    HIGH_SHELF("High shelf", "HS"),
    LOW_PASS("Low pass", "LP"),
    HIGH_PASS("High pass", "HP")
}

@Serializable
enum class EqChannelTarget(val label: String) {
    ALL("All"),
    LEFT("Left"),
    RIGHT("Right")
}

@Serializable
@Immutable
data class ParametricEqBand(
    val id: Int,
    val freqHz: Float,
    val gainDb: Float,
    val q: Float = 1.0f,
    val filterType: EqFilterType = EqFilterType.PEAK,
    val channel: EqChannelTarget = EqChannelTarget.ALL
) {
    fun sanitized(): ParametricEqBand = copy(
        freqHz = (if (freqHz.isFinite()) freqHz else 1000f).coerceIn(EqBiquadMath.MIN_FREQ_HZ, EqBiquadMath.MAX_FREQ_HZ),
        gainDb = (if (gainDb.isFinite()) gainDb else 0f).coerceIn(EqBiquadMath.MIN_GAIN_DB, EqBiquadMath.MAX_GAIN_DB),
        q = (if (q.isFinite()) q else 1.0f).coerceIn(EqBiquadMath.MIN_Q, EqBiquadMath.MAX_Q)
    )
}

@Serializable
@Immutable
data class CustomEqPreset(
    val name: String,
    val bands: List<ParametricEqBand>,
    val preampDb: Float = 0f,
    val autoPreamp: Boolean = true,
    val limiterEnabled: Boolean = true
)

/**
 * Pure Kotlin RBJ biquad parametric EQ math engine, studio templates, and JSON import/export.
 */
object EqBiquadMath {
    const val MIN_FREQ_HZ = 20f
    const val MAX_FREQ_HZ = 20_000f
    const val MIN_GAIN_DB = -15f
    const val MAX_GAIN_DB = 15f
    const val MIN_Q = 0.25f
    const val MAX_Q = 10f
    private const val SAMPLE_RATE_HZ = 48_000.0

    private val LOG_MIN = log10(MIN_FREQ_HZ.toDouble())
    private val LOG_MAX = log10(MAX_FREQ_HZ.toDouble())
    private val LOG_SPAN = LOG_MAX - LOG_MIN

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun freqToNorm(freqHz: Float): Float {
        val clamped = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ).toDouble()
        return ((log10(clamped) - LOG_MIN) / LOG_SPAN).toFloat().coerceIn(0f, 1f)
    }

    fun normToFreq(norm: Float): Float {
        val clamped = norm.coerceIn(0f, 1f).toDouble()
        return 10.0.pow(LOG_MIN + clamped * LOG_SPAN).toFloat().coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
    }

    /**
     * Evaluates |H(e^jw)| in dB using RBJ Audio EQ Cookbook biquad coefficients.
     */
    fun bandMagnitudeDb(
        band: ParametricEqBand,
        evalFreqHz: Float,
        sampleRateHz: Double = SAMPLE_RATE_HZ
    ): Float {
        val fc = band.freqHz.coerceIn(MIN_FREQ_HZ, (sampleRateHz * 0.48).toFloat()).toDouble()
        val f = evalFreqHz.coerceIn(MIN_FREQ_HZ, (sampleRateHz * 0.49).toFloat()).toDouble()
        val gainDb = band.gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB).toDouble()
        val q = band.q.coerceIn(MIN_Q, MAX_Q).toDouble()

        val w0 = 2.0 * PI * fc / sampleRateHz
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)
        val a = 10.0.pow(gainDb / 40.0)

        var b0 = 1.0
        var b1 = 0.0
        var b2 = 0.0
        var a0 = 1.0
        var a1 = 0.0
        var a2 = 0.0

        when (band.filterType) {
            EqFilterType.PEAK -> {
                if (kotlin.math.abs(gainDb) < 0.01) return 0f
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
            EqFilterType.LOW_SHELF -> {
                if (kotlin.math.abs(gainDb) < 0.01) return 0f
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            EqFilterType.HIGH_SHELF -> {
                if (kotlin.math.abs(gainDb) < 0.01) return 0f
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            EqFilterType.LOW_PASS -> {
                b0 = (1.0 - cosW0) / 2.0
                b1 = 1.0 - cosW0
                b2 = (1.0 - cosW0) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha
            }
            EqFilterType.HIGH_PASS -> {
                b0 = (1.0 + cosW0) / 2.0
                b1 = -(1.0 + cosW0)
                b2 = (1.0 + cosW0) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha
            }
        }

        val w = 2.0 * PI * f / sampleRateHz
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        val numRe = (b0 + b1 * cosW + b2 * cos2W) / a0
        val numIm = (-b1 * sinW - b2 * sin2W) / a0
        val denRe = 1.0 + (a1 * cosW + a2 * cos2W) / a0
        val denIm = (-a1 * sinW - a2 * sin2W) / a0

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = max(1e-18, denRe * denRe + denIm * denIm)
        val mag = sqrt(max(1e-18, numMagSq / denMagSq))
        return (20.0 * log10(mag)).toFloat().coerceIn(-36f, 24f)
    }

    fun combinedResponseDb(
        bands: List<ParametricEqBand>,
        evalFreqHz: Float,
        preampDb: Float = 0f,
        channel: EqChannelTarget = EqChannelTarget.ALL
    ): Float {
        var total = preampDb
        for (band in bands) {
            val applies = channel == EqChannelTarget.ALL ||
                band.channel == EqChannelTarget.ALL ||
                band.channel == channel
            if (applies) {
                total += bandMagnitudeDb(band, evalFreqHz)
            }
        }
        return total.coerceIn(-24f, 24f)
    }

    fun computeAutoPreampDb(bands: List<ParametricEqBand>): Float {
        var maxPeak = 0f
        val steps = 64
        for (i in 0..steps) {
            val freq = normToFreq(i.toFloat() / steps)
            val dbL = combinedResponseDb(bands, freq, 0f, EqChannelTarget.LEFT)
            val dbR = combinedResponseDb(bands, freq, 0f, EqChannelTarget.RIGHT)
            maxPeak = max(maxPeak, max(dbL, dbR))
        }
        return if (maxPeak <= 0.05f) 0f else (-maxPeak).coerceIn(-15f, 0f)
    }

    fun bandsToHardwareLevelsMb(
        bands: List<ParametricEqBand>,
        hardwareFreqsHz: List<Int>,
        minMb: Int,
        maxMb: Int,
        preampDb: Float = 0f
    ): List<Int> {
        return hardwareFreqsHz.map { hz ->
            val db = combinedResponseDb(bands, hz.toFloat(), preampDb, EqChannelTarget.ALL)
            (db * 100f).roundToInt().coerceIn(minMb, maxMb)
        }
    }

    val TEN_BAND_FREQUENCIES_HZ: List<Float> = listOf(
        31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    )

    fun formatBandFrequencyShort(freqHz: Float): String {
        val hz = freqHz.roundToInt()
        return if (hz >= 1000) {
            val k = hz / 1000f
            if (kotlin.math.abs(k - k.roundToInt()) < 0.05f) "${k.roundToInt()}k"
            else String.format(java.util.Locale.US, "%.1fk", k)
        } else {
            hz.toString()
        }
    }

    /**
     * Resamples an existing list of bands (e.g. legacy 5-band prefs) onto the canonical
     * 10-band octave centers (31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz).
     */
    fun resampleToTenBands(source: List<ParametricEqBand>): List<ParametricEqBand> {
        if (source.size == TEN_BAND_FREQUENCIES_HZ.size) {
            return source.mapIndexed { idx, band -> band.copy(id = idx).sanitized() }
        }
        return TEN_BAND_FREQUENCIES_HZ.mapIndexed { idx, hz ->
            val gain = if (source.isEmpty()) 0f
            else combinedResponseDb(source, hz, 0f, EqChannelTarget.ALL).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
            val type = when (idx) {
                0 -> EqFilterType.LOW_SHELF
                TEN_BAND_FREQUENCIES_HZ.lastIndex -> EqFilterType.HIGH_SHELF
                else -> EqFilterType.PEAK
            }
            ParametricEqBand(
                id = idx,
                freqHz = hz,
                gainDb = (gain * 2f).roundToInt() / 2f,
                q = if (type == EqFilterType.PEAK) 1.4f else 0.71f,
                filterType = type,
                channel = EqChannelTarget.ALL
            )
        }
    }

    fun defaultBandsFromEqualizer(eq: EqualizerState): List<ParametricEqBand> {
        val hwFreqs = eq.bandFrequenciesHz
        val hwLevels = eq.bandLevelsMb
        return TEN_BAND_FREQUENCIES_HZ.mapIndexed { idx, hz ->
            val gain = when {
                hwLevels.isEmpty() -> 0f
                hwFreqs.size == hwLevels.size && hwFreqs.isNotEmpty() -> {
                    val nearestIdx = hwFreqs.indices.minByOrNull { i ->
                        kotlin.math.abs(log10(hwFreqs[i].coerceAtLeast(20).toDouble()) - log10(hz.toDouble()))
                    } ?: 0
                    (hwLevels[nearestIdx] / 100f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
                }
                else -> {
                    val mapped = ((idx.toFloat() / TEN_BAND_FREQUENCIES_HZ.lastIndex) * hwLevels.lastIndex)
                        .roundToInt().coerceIn(0, hwLevels.lastIndex)
                    (hwLevels[mapped] / 100f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
                }
            }
            val type = when (idx) {
                0 -> EqFilterType.LOW_SHELF
                TEN_BAND_FREQUENCIES_HZ.lastIndex -> EqFilterType.HIGH_SHELF
                else -> EqFilterType.PEAK
            }
            ParametricEqBand(
                id = idx,
                freqHz = hz,
                gainDb = (gain * 2f).roundToInt() / 2f,
                q = if (type == EqFilterType.PEAK) 1.4f else 0.71f,
                filterType = type,
                channel = EqChannelTarget.ALL
            )
        }
    }

    private fun tenBandTemplate(name: String, gains: List<Float>): CustomEqPreset {
        val bands = TEN_BAND_FREQUENCIES_HZ.mapIndexed { idx, hz ->
            val type = when (idx) {
                0 -> EqFilterType.LOW_SHELF
                TEN_BAND_FREQUENCIES_HZ.lastIndex -> EqFilterType.HIGH_SHELF
                else -> EqFilterType.PEAK
            }
            ParametricEqBand(
                id = idx,
                freqHz = hz,
                gainDb = gains.getOrElse(idx) { 0f }.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB),
                q = if (type == EqFilterType.PEAK) 1.4f else 0.71f,
                filterType = type,
                channel = EqChannelTarget.ALL
            )
        }
        return CustomEqPreset(name = name, bands = bands)
    }

    fun studioTemplates(): List<CustomEqPreset> = listOf(
        tenBandTemplate("Bass Punch", listOf(6.0f, 5.5f, 3.5f, 1.0f, -1.5f, -1.0f, 0.5f, 1.5f, 2.0f, 2.0f)),
        tenBandTemplate("Vocal Air", listOf(-2.5f, -2.0f, -1.0f, 0.0f, 1.5f, 2.5f, 3.5f, 3.0f, 3.5f, 4.0f)),
        tenBandTemplate("Warm Vinyl", listOf(3.0f, 3.5f, 2.5f, 2.0f, 1.0f, -0.5f, -1.0f, -2.0f, -3.0f, -3.5f)),
        tenBandTemplate("Bright Studio", listOf(1.0f, 1.0f, 0.0f, -1.0f, -0.5f, 0.5f, 2.0f, 3.0f, 4.0f, 4.5f)),
        tenBandTemplate("Acoustic", listOf(1.5f, 2.0f, 1.5f, 1.0f, 0.0f, -0.5f, 1.0f, 2.5f, 3.0f, 2.5f)),
        tenBandTemplate("Late Night", listOf(3.5f, 3.0f, 1.5f, 0.5f, -1.0f, -2.0f, -2.5f, -2.5f, -2.0f, -1.5f)),
        tenBandTemplate("Electronic", listOf(6.5f, 5.5f, 3.0f, 1.0f, -2.0f, -2.0f, 1.0f, 2.5f, 4.0f, 4.5f)),
        tenBandTemplate("Podcast Voice", listOf(-6.0f, -4.0f, -2.0f, -1.0f, 1.0f, 3.0f, 3.5f, 2.0f, 0.0f, -1.5f)),
        tenBandTemplate("Sub Cut", listOf(-10.0f, -6.0f, -2.0f, 0.0f, 0.5f, 1.5f, 2.0f, 2.0f, 1.5f, 1.5f)),
        tenBandTemplate("Flat Studio", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
    )

    fun encodePresetJson(preset: CustomEqPreset): String = jsonCodec.encodeToString(preset)

    fun decodePresetJson(raw: String): CustomEqPreset? = runCatching {
        val parsed = jsonCodec.decodeFromString<CustomEqPreset>(raw.trim())
        if (parsed.bands.isEmpty()) null
        else parsed.copy(
            name = parsed.name.trim().ifBlank { "Imported EQ" }.take(32),
            bands = parsed.bands.mapIndexed { idx, b -> b.copy(id = idx).sanitized() },
            preampDb = parsed.preampDb.coerceIn(-15f, 12f)
        )
    }.getOrNull()

    fun encodePresetListJson(presets: List<CustomEqPreset>): String = jsonCodec.encodeToString(presets)

    fun decodePresetListJson(raw: String): List<CustomEqPreset> = runCatching {
        jsonCodec.decodeFromString<List<CustomEqPreset>>(raw).map { p ->
            p.copy(
                name = p.name.trim().ifBlank { "Custom EQ" }.take(32),
                bands = p.bands.mapIndexed { idx, b -> b.copy(id = idx).sanitized() },
                preampDb = p.preampDb.coerceIn(-15f, 12f)
            )
        }
    }.getOrDefault(emptyList())
}
