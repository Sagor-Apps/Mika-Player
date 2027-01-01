package dev.sagor.mika

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.sagor.mika.model.AppSettings
import dev.sagor.mika.model.ThemeMode
import dev.sagor.mika.ui.components.MikaSearchBar
import dev.sagor.mika.ui.components.MikaVolumeBoostMath
import dev.sagor.mika.ui.screens.settings.sections.settingsThemeCategoryItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VolumeThemeAndSearchBarRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun volumeSliderMath_isStrictlyLinearAcrossFullRange() {
        assertEquals(0, MikaVolumeBoostMath.touchFractionToVolumePct(0f))
        assertEquals(50, MikaVolumeBoostMath.touchFractionToVolumePct(0.25f))
        assertEquals(100, MikaVolumeBoostMath.touchFractionToVolumePct(0.5f))
        assertEquals(150, MikaVolumeBoostMath.touchFractionToVolumePct(0.75f))
        assertEquals(200, MikaVolumeBoostMath.touchFractionToVolumePct(1f))

        assertEquals(0f, MikaVolumeBoostMath.volumePctToTrackFraction(0), 0.0001f)
        assertEquals(0.5f, MikaVolumeBoostMath.volumePctToTrackFraction(100), 0.0001f)
        assertEquals(1f, MikaVolumeBoostMath.volumePctToTrackFraction(200), 0.0001f)

        var prev = -1
        for (i in 0..200) {
            val pct = MikaVolumeBoostMath.touchFractionToVolumePct(i / 200f)
            assertTrue("Expected monotonic increase at step $i: $prev -> $pct", pct >= prev)
            prev = pct
        }
    }

    @Test
    fun themePage_showsSystemTopRowAndAmoledInSecondRow_andRoutesColorPickerToCustomColor() {
        var currentSettings by mutableStateOf(AppSettings(themeMode = ThemeMode.SYSTEM, usePitchBlack = false))
        var lightColorPickerOpened = false

        composeRule.setContent {
            MaterialTheme {
                val accent = MaterialTheme.colorScheme.primary
                LazyColumn {
                    settingsThemeCategoryItems(
                        settings = currentSettings,
                        accent = accent,
                        activeHighlightKey = null,
                        showCustomColorPicker = false,
                        onToggleCustomColorPicker = { lightColorPickerOpened = true },
                        onShowCustomColorPicker = { lightColorPickerOpened = true },
                        onSetThemeMode = { currentSettings = currentSettings.copy(themeMode = it) },
                        onSetAccentColor = {},
                        onSetCustomAccentColor = {},
                        onSetGradientStyle = {},
                        onSetGradientTargets = { _, _, _ -> },
                        onSetAutoColoring = {},
                        onSetPickColorsFromWallpaper = {},
                        onSetForceMiniPlayerTrackColors = {},
                        onSetUsePitchBlack = { currentSettings = currentSettings.copy(usePitchBlack = it) },
                        onOpenLightColorPicker = { lightColorPickerOpened = true },
                        onOpenDarkColorPicker = {},
                        onSetApplyColorOnApp = {},
                        onSetApplyColorOnPlayer = {},
                        onSetAppBackgroundWallpaper = {},
                        onSetAppBackgroundApplyTarget = {},
                        onSetAppBackgroundBlurEnabled = {},
                        onSetAppBackgroundBlurIntensity = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("theme_mode_SYSTEM").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_LIGHT").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_DARK").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_AMOLED").assertIsDisplayed()

        composeRule.onNodeWithTag("theme_mode_AMOLED").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, currentSettings.themeMode)
        assertTrue(currentSettings.usePitchBlack)

        composeRule.onNodeWithTag("theme_mode_DARK").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, currentSettings.themeMode)
        assertEquals(false, currentSettings.usePitchBlack)

        composeRule.onNodeWithTag("default_light_color_row")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertTrue(lightColorPickerOpened)
    }

    @Test
    fun mikaSearchBar_rendersAndAcceptsClear() {
        var query by mutableStateOf("jazz")
        composeRule.setContent {
            MaterialTheme {
                MikaSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Search",
                    inputTestTag = "test_search_input",
                    clearTestTag = "test_search_clear"
                )
            }
        }
        composeRule.onNodeWithTag("test_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("test_search_clear").performClick()
        assertEquals("", query)
    }
}
