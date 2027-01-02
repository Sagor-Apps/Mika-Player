package dev.sagor.mika.fmradio

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Standard FM broadcast band configuration (87.5 MHz – 108.0 MHz, 100 kHz channel spacing).
 */
object FmBandConfig {
    const val MIN_FREQUENCY_KHZ = 87_500
    const val MAX_FREQUENCY_KHZ = 108_000
    const val STEP_KHZ = 100
    const val DEFAULT_FREQUENCY_KHZ = 98_500

    fun clamp(frequencyKhz: Int): Int {
        val clamped = frequencyKhz.coerceIn(MIN_FREQUENCY_KHZ, MAX_FREQUENCY_KHZ)
        val offset = clamped - MIN_FREQUENCY_KHZ
        val snappedOffset = ((offset + STEP_KHZ / 2) / STEP_KHZ) * STEP_KHZ
        return (MIN_FREQUENCY_KHZ + snappedOffset).coerceIn(MIN_FREQUENCY_KHZ, MAX_FREQUENCY_KHZ)
    }

    fun formatMhz(frequencyKhz: Int): String =
        String.format(Locale.US, "%.1f", frequencyKhz / 1000.0)
}

enum class FmBackendType(val displayName: String) {
    QUALCOMM_FM("Qualcomm FM Receiver"),
    SAMSUNG_SEM_FM("Samsung FM Service"),
    MEDIATEK_FM("MediaTek FM Tuner"),
    BROADCOM_FM("Broadcom FM Proxy"),
    AOSP_BROADCAST_RADIO("Android Broadcast Radio"),
    KERNEL_V4L2_NODE("Device FM Node"),
    NONE("Unavailable")
}

enum class FmUnsupportedReason {
    NO_HARDWARE_OR_API,
    API_ACCESS_DENIED,
    OEM_SDK_NOT_AVAILABLE,
    PROBE_FAILED
}

sealed interface FmCapabilityResult {
    data class Supported(
        val backend: FmBackendType,
        val details: String
    ) : FmCapabilityResult

    data class Unsupported(
        val reason: FmUnsupportedReason,
        val message: String
    ) : FmCapabilityResult

    val isSupported: Boolean
        get() = this is Supported
}

data class FmRdsInfo(
    val stationName: String? = null,
    val radioText: String? = null,
    val programType: String? = null
) {
    val hasContent: Boolean
        get() = !stationName.isNullOrBlank() || !radioText.isNullOrBlank() || !programType.isNullOrBlank()
}

@Serializable
data class FmPreset(
    val id: String,
    val frequencyKhz: Int,
    val label: String = "",
    val createdAtMs: Long = 0L
)

sealed interface FmCommandResult {
    data object Success : FmCommandResult
    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : FmCommandResult
}

data class FmRadioUiState(
    val isCheckingCapability: Boolean = true,
    val capability: FmCapabilityResult = FmCapabilityResult.Unsupported(
        reason = FmUnsupportedReason.NO_HARDWARE_OR_API,
        message = FmRadioCapabilityDetector.DEFAULT_UNSUPPORTED_MESSAGE
    ),
    val isPoweredOn: Boolean = false,
    val isMuted: Boolean = false,
    val isSeeking: Boolean = false,
    val isScanning: Boolean = false,
    val frequencyKhz: Int = FmBandConfig.DEFAULT_FREQUENCY_KHZ,
    val rdsInfo: FmRdsInfo? = null,
    val scannedFrequenciesKhz: List<Int> = emptyList(),
    val presets: List<FmPreset> = emptyList(),
    val isEarphoneConnected: Boolean = false,
    val earphoneHintDismissed: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val showAddPresetDialog: Boolean = false
) {
    val showEarphoneHint: Boolean
        get() = capability.isSupported && !isEarphoneConnected && !earphoneHintDismissed
}
