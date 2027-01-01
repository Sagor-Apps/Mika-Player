package dev.sagor.mika

import dev.sagor.mika.model.AppSettings
import dev.sagor.mika.model.EqBiquadMath
import dev.sagor.mika.model.EqFilterType
import dev.sagor.mika.model.EqualizerState
import dev.sagor.mika.model.ParametricEqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MikaSixteenItemFixesUnitTest {

    @Test
    fun tenBandFrequenciesMatchCanonicalSpec() {
        val expectedHz = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        assertEquals(expectedHz, EqBiquadMath.TEN_BAND_FREQUENCIES_HZ)

        val expectedLabels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        val actualLabels = EqBiquadMath.TEN_BAND_FREQUENCIES_HZ.map {
            EqBiquadMath.formatBandFrequencyShort(it)
        }
        assertEquals(expectedLabels, actualLabels)
    }

    @Test
    fun studioTemplatesAndDefaultBandsUseTenBands() {
        val templates = EqBiquadMath.studioTemplates()
        assertTrue(templates.isNotEmpty())
        templates.forEach { preset ->
            assertEquals("Preset ${preset.name} must have 10 bands", 10, preset.bands.size)
            assertEquals(EqFilterType.LOW_SHELF, preset.bands.first().filterType)
            assertEquals(EqFilterType.HIGH_SHELF, preset.bands.last().filterType)
        }

        val defaults = EqBiquadMath.defaultBandsFromEqualizer(
            EqualizerState(
                bandFrequenciesHz = listOf(60, 230, 910, 3600, 14000),
                bandLevelsMb = listOf(300, 0, -200, 100, 400)
            )
        )
        assertEquals(10, defaults.size)
        assertEquals(31f, defaults.first().freqHz, 0.01f)
        assertEquals(16000f, defaults.last().freqHz, 0.01f)
    }

    @Test
    fun legacyFiveBandPresetResamplesCleanlyToTenBands() {
        val legacy = listOf(
            ParametricEqBand(0, 60f, 6f, 0.71f, EqFilterType.LOW_SHELF),
            ParametricEqBand(1, 230f, 2f, 1.2f, EqFilterType.PEAK),
            ParametricEqBand(2, 910f, 0f, 1.2f, EqFilterType.PEAK),
            ParametricEqBand(3, 3600f, -2f, 1.2f, EqFilterType.PEAK),
            ParametricEqBand(4, 14000f, 3f, 0.71f, EqFilterType.HIGH_SHELF)
        )
        val resampled = EqBiquadMath.resampleToTenBands(legacy)
        assertEquals(10, resampled.size)
        assertEquals(EqBiquadMath.TEN_BAND_FREQUENCIES_HZ, resampled.map { it.freqHz })
        assertTrue("Sub-bass gain should stay boosted", resampled[0].gainDb > 0f)
    }

    @Test
    fun appSettingsDefaultsEnableBlurBackgroundAndStartOnboardingIncomplete() {
        val defaults = AppSettings()
        assertTrue(defaults.videoBlurBackgroundEnabled)
        assertFalse(defaults.hasCompletedOnboarding)
    }
}
