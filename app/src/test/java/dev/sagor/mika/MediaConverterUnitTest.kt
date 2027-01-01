package dev.sagor.mika

import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.sagor.mika.media.AudioOutputFormat
import dev.sagor.mika.media.ConversionResult
import dev.sagor.mika.media.MediaConverterEngine
import dev.sagor.mika.media.MediaConverterTarget
import dev.sagor.mika.media.SourceAudioInfo
import dev.sagor.mika.model.AppSettings
import dev.sagor.mika.ui.components.MediaConverterSheetContent
import dev.sagor.mika.ui.components.MediaConverterUiState
import dev.sagor.mika.ui.theme.MikaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaConverterUnitTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun sanitizeOutputBaseName_stripsUnsafeCharsAndTraversal() {
        assertEquals(
            "My_Song_2027",
            MediaConverterEngine.sanitizeOutputBaseName("  ../My:Song*2027  ")
        )
        assertEquals(
            "converted_audio",
            MediaConverterEngine.sanitizeOutputBaseName("   ...  ///  ")
        )
    }

    @Test
    fun buildOutputFileName_handlesDuplicatesAndExtension() {
        assertEquals(
            "Track.m4a",
            MediaConverterEngine.buildOutputFileName("Track", AudioOutputFormat.M4A_AAC, 0)
        )
        assertEquals(
            "Track (2).wav",
            MediaConverterEngine.buildOutputFileName("Track", AudioOutputFormat.WAV_PCM, 2)
        )
    }

    @Test
    fun availableOutputFormats_respectsVideoCopyAndOpusSupport() {
        val videoAacApi34 = MediaConverterEngine.availableOutputFormats(
            isVideo = true,
            sourceMime = "audio/mp4a-latm",
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            hasOpusEncoder = true
        )
        assertEquals(
            listOf(
                AudioOutputFormat.ORIGINAL_COPY,
                AudioOutputFormat.M4A_AAC,
                AudioOutputFormat.WAV_PCM,
                AudioOutputFormat.OPUS_OGG
            ),
            videoAacApi34
        )

        val audioApi28 = MediaConverterEngine.availableOutputFormats(
            isVideo = false,
            sourceMime = "audio/mpeg",
            apiLevel = Build.VERSION_CODES.P,
            hasOpusEncoder = true
        )
        assertEquals(
            listOf(
                AudioOutputFormat.M4A_AAC,
                AudioOutputFormat.WAV_PCM
            ),
            audioApi28
        )
        assertFalse(MediaConverterEngine.isDirectCopyCompatibleMime("audio/mpeg"))
        assertTrue(MediaConverterEngine.isDirectCopyCompatibleMime("audio/mp4a-latm"))
    }

    @Test
    fun buildWavHeader_writesValidRiffWaveLittleEndianHeader() {
        val pcmSize = 176_400L // 1 sec of 44.1kHz stereo 16-bit PCM
        val header = MediaConverterEngine.buildWavHeader(
            pcmDataSize = pcmSize,
            sampleRate = 44_100,
            channelCount = 2,
            bitsPerSample = 16
        )
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header, 0, 4))
        assertEquals("WAVE", String(header, 8, 4))
        assertEquals("fmt ", String(header, 12, 4))
        assertEquals("data", String(header, 36, 4))

        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals((pcmSize + 36L).toInt(), buf.getInt(4))
        assertEquals(16, buf.getInt(16))
        assertEquals(1.toShort(), buf.getShort(20)) // PCM
        assertEquals(2.toShort(), buf.getShort(22)) // stereo
        assertEquals(44_100, buf.getInt(24))
        assertEquals(176_400, buf.getInt(28)) // byteRate
        assertEquals(4.toShort(), buf.getShort(32)) // blockAlign
        assertEquals(16.toShort(), buf.getShort(34)) // bitsPerSample
        assertEquals(pcmSize.toInt(), buf.getInt(40))
    }

    @Test
    fun estimateOutputSizeBytes_scalesWithFormatAndDuration() {
        val wavBytes = MediaConverterEngine.estimateOutputSizeBytes(
            durationMs = 10_000L,
            format = AudioOutputFormat.WAV_PCM,
            bitrateKbps = 192,
            sampleRate = 44_100,
            channelCount = 2
        )
        val aac128 = MediaConverterEngine.estimateOutputSizeBytes(
            durationMs = 10_000L,
            format = AudioOutputFormat.M4A_AAC,
            bitrateKbps = 128
        )
        val aac320 = MediaConverterEngine.estimateOutputSizeBytes(
            durationMs = 10_000L,
            format = AudioOutputFormat.M4A_AAC,
            bitrateKbps = 320
        )
        assertTrue(wavBytes > aac320)
        assertTrue(aac320 > aac128)
        assertEquals(0L, MediaConverterEngine.estimateOutputSizeBytes(0L, AudioOutputFormat.M4A_AAC, 192))
    }

    @Test
    fun pcmHelpers_remapChannelsAndResampleProperly() {
        // 2 frames of mono PCM16: [1000, -1000]
        val mono = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1000).putShort(-1000).array()
        val stereo = MediaConverterEngine.remapChannelsPcm16(mono, srcChannels = 1, dstChannels = 2)
        assertEquals(8, stereo.size)
        val stereoBuf = ByteBuffer.wrap(stereo).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1000.toShort(), stereoBuf.getShort(0))
        assertEquals(1000.toShort(), stereoBuf.getShort(2))
        assertEquals((-1000).toShort(), stereoBuf.getShort(4))
        assertEquals((-1000).toShort(), stereoBuf.getShort(6))

        // Resample 100 mono frames from 24kHz to 48kHz -> 200 frames
        val src = ByteArray(100 * 2)
        val resampled = MediaConverterEngine.resamplePcm16Linear(src, channels = 1, srcRate = 24_000, dstRate = 48_000)
        assertEquals(200 * 2, resampled.size)
    }

    @Test
    fun mediaConverterSheetContent_selectsFormatBitrateAndShowsSuccessState() {
        var selectedFormat = AudioOutputFormat.M4A_AAC
        var selectedBitrate = 192
        var started = false

        val target = MediaConverterTarget(
            contentUri = "content://media/external/video/media/42",
            title = "Live Concert",
            subtitle = "Downloads",
            durationMs = 120_000L,
            sourceMimeType = "video/mp4",
            sizeBytes = 24_000_000L,
            isVideo = true
        )
        val sourceInfo = SourceAudioInfo(
            trackIndex = 1,
            mimeType = "audio/mp4a-latm",
            sampleRate = 48_000,
            channelCount = 2,
            durationUs = 120_000_000L,
            bitRate = 192_000
        )

        composeTestRule.setContent {
            MikaTheme(settings = AppSettings()) {
                MediaConverterSheetContent(
                    target = target,
                    sourceInfo = sourceInfo,
                    isInspecting = false,
                    inspectError = null,
                    availableFormats = listOf(
                        AudioOutputFormat.ORIGINAL_COPY,
                        AudioOutputFormat.M4A_AAC,
                        AudioOutputFormat.WAV_PCM
                    ),
                    selectedFormat = AudioOutputFormat.M4A_AAC,
                    selectedBitrateKbps = 192,
                    outputBaseName = "Live Concert_audio",
                    uiState = MediaConverterUiState.Ready,
                    onSelectFormat = { selectedFormat = it },
                    onSelectBitrate = { selectedBitrate = it },
                    onOutputBaseNameChange = {},
                    onStartConvert = { started = true },
                    onCancelConvert = {},
                    onRetry = {},
                    onPlayConverted = {},
                    onShareConverted = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Extract Audio").assertIsDisplayed()
        composeTestRule.onNodeWithTag("converter_format_wav_pcm").performScrollTo().performClick()
        assertEquals(AudioOutputFormat.WAV_PCM, selectedFormat)
        composeTestRule.onNodeWithTag("converter_bitrate_320").performScrollTo().performClick()
        assertEquals(320, selectedBitrate)
        composeTestRule.onNodeWithTag("converter_start_button").performScrollTo().performClick()
        assertTrue(started)
    }

    @Test
    fun mediaConverterSheetContent_successStateShowsPlayAndShareActions() {
        var played = false
        val result = ConversionResult(
            outputUri = Uri.parse("content://media/external/audio/media/99"),
            displayName = "Demo.m4a",
            relativeLocation = MediaConverterEngine.CONVERTED_RELATIVE_PATH,
            format = AudioOutputFormat.M4A_AAC,
            sizeBytes = 2_048_000L
        )
        val target = MediaConverterTarget(
            contentUri = "content://media/external/audio/media/1",
            title = "Demo",
            subtitle = "Artist",
            durationMs = 60_000L,
            sourceMimeType = "audio/mpeg",
            sizeBytes = 1_500_000L,
            isVideo = false
        )

        composeTestRule.setContent {
            MikaTheme(settings = AppSettings()) {
                MediaConverterSheetContent(
                    target = target,
                    sourceInfo = null,
                    isInspecting = false,
                    inspectError = null,
                    availableFormats = listOf(AudioOutputFormat.M4A_AAC, AudioOutputFormat.WAV_PCM),
                    selectedFormat = AudioOutputFormat.M4A_AAC,
                    selectedBitrateKbps = 192,
                    outputBaseName = "Demo",
                    uiState = MediaConverterUiState.Success(result),
                    onSelectFormat = {},
                    onSelectBitrate = {},
                    onOutputBaseNameChange = {},
                    onStartConvert = {},
                    onCancelConvert = {},
                    onRetry = {},
                    onPlayConverted = { played = true },
                    onShareConverted = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("converter_success_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("converter_play_button").performClick()
        assertTrue(played)
    }
}
