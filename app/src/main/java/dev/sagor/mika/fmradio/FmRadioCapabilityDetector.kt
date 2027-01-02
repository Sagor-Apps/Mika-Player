package dev.sagor.mika.fmradio

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/**
 * Abstraction over Android/OEM system checks so [FmRadioCapabilityDetector]
 * can be thoroughly unit-tested without real FM hardware.
 */
interface FmSystemProbe {
    fun hasSystemFeature(feature: String): Boolean
    fun isClassAvailable(className: String): Boolean
    fun isPackageInstalled(packageName: String): Boolean
    fun hasDeviceNode(path: String): Boolean
    fun queryAospBroadcastRadio(): AospRadioProbeStatus
}

enum class AospRadioProbeStatus {
    AVAILABLE,
    ACCESS_DENIED,
    NOT_PRESENT
}

/**
 * Real Android device probe for hardware FM radio availability.
 *
 * NOTE: Android has no universal public API for third-party FM chip access.
 * This detector probes known OEM libraries, AOSP `RadioManager`, system features,
 * and kernel device nodes defensively. Actual FM chip access on a detected backend
 * must still be verified on a physical device.
 */
class AndroidFmSystemProbe(
    context: Context
) : FmSystemProbe {

    private val appContext = context.applicationContext

    override fun hasSystemFeature(feature: String): Boolean = runCatching {
        appContext.packageManager.hasSystemFeature(feature)
    }.getOrDefault(false)

    override fun isClassAvailable(className: String): Boolean = runCatching {
        Class.forName(className, false, appContext.classLoader)
        true
    }.getOrDefault(false)

    override fun isPackageInstalled(packageName: String): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

    override fun hasDeviceNode(path: String): Boolean = runCatching {
        File(path).exists()
    }.getOrDefault(false)

    override fun queryAospBroadcastRadio(): AospRadioProbeStatus {
        return try {
            val managerClass = Class.forName("android.hardware.radio.RadioManager")
            val service = appContext.getSystemService("broadcastradio")
                ?: return AospRadioProbeStatus.NOT_PRESENT
            val modules = mutableListOf<Any>()
            val listMethod = managerClass.methods.firstOrNull {
                it.name == "listModules" && it.parameterTypes.size == 1
            } ?: return AospRadioProbeStatus.NOT_PRESENT
            val status = listMethod.invoke(service, modules) as? Int
            when {
                status == 0 && modules.isNotEmpty() -> AospRadioProbeStatus.AVAILABLE
                else -> AospRadioProbeStatus.NOT_PRESENT
            }
        } catch (_: SecurityException) {
            AospRadioProbeStatus.ACCESS_DENIED
        } catch (t: Throwable) {
            val cause = t.cause
            if (cause is SecurityException) {
                AospRadioProbeStatus.ACCESS_DENIED
            } else {
                AospRadioProbeStatus.NOT_PRESENT
            }
        }
    }
}

/**
 * Checks whether the current device exposes a usable hardware FM radio API/backend.
 * Always runs before exposing any hardware FM controls in the UI.
 */
class FmRadioCapabilityDetector(
    private val probe: FmSystemProbe
) {
    constructor(context: Context) : this(AndroidFmSystemProbe(context))

    fun detect(): FmCapabilityResult {
        return try {
            // 1. Check known OEM vendor FM receiver classes first.
            if (probe.isClassAvailable(CLASS_QUALCOMM_FM)) {
                return FmCapabilityResult.Supported(
                    backend = FmBackendType.QUALCOMM_FM,
                    details = "Qualcomm FM receiver API detected."
                )
            }
            if (probe.isClassAvailable(CLASS_SAMSUNG_FM)) {
                return FmCapabilityResult.Supported(
                    backend = FmBackendType.SAMSUNG_SEM_FM,
                    details = "Samsung FM player API detected."
                )
            }
            if (probe.isClassAvailable(CLASS_MEDIATEK_FM)) {
                return FmCapabilityResult.Supported(
                    backend = FmBackendType.MEDIATEK_FM,
                    details = "MediaTek FM native API detected."
                )
            }
            if (probe.isClassAvailable(CLASS_BROADCOM_FM)) {
                return FmCapabilityResult.Supported(
                    backend = FmBackendType.BROADCOM_FM,
                    details = "Broadcom FM proxy API detected."
                )
            }

            // 2. Check AOSP Broadcast Radio service (API available mainly on system/auto builds).
            when (probe.queryAospBroadcastRadio()) {
                AospRadioProbeStatus.AVAILABLE -> {
                    return FmCapabilityResult.Supported(
                        backend = FmBackendType.AOSP_BROADCAST_RADIO,
                        details = "Android Broadcast Radio hardware module detected."
                    )
                }
                AospRadioProbeStatus.ACCESS_DENIED -> {
                    return FmCapabilityResult.Unsupported(
                        reason = FmUnsupportedReason.API_ACCESS_DENIED,
                        message = ACCESS_DENIED_MESSAGE
                    )
                }
                AospRadioProbeStatus.NOT_PRESENT -> Unit
            }

            // 3. Check kernel FM device node paired with a known OEM FM app or broadcast radio feature.
            val hasDeviceNode = DEVICE_NODES.any { probe.hasDeviceNode(it) }
            val hasOemPackage = KNOWN_OEM_FM_PACKAGES.any { probe.isPackageInstalled(it) }
            val hasFeature = probe.hasSystemFeature(FEATURE_BROADCAST_RADIO)

            when {
                hasDeviceNode && (hasOemPackage || hasFeature) -> {
                    FmCapabilityResult.Supported(
                        backend = FmBackendType.KERNEL_V4L2_NODE,
                        details = "FM radio hardware node detected with system FM support."
                    )
                }
                hasDeviceNode || hasOemPackage || hasFeature -> {
                    FmCapabilityResult.Unsupported(
                        reason = FmUnsupportedReason.OEM_SDK_NOT_AVAILABLE,
                        message = OEM_RESTRICTED_MESSAGE
                    )
                }
                else -> {
                    FmCapabilityResult.Unsupported(
                        reason = FmUnsupportedReason.NO_HARDWARE_OR_API,
                        message = DEFAULT_UNSUPPORTED_MESSAGE
                    )
                }
            }
        } catch (_: Throwable) {
            FmCapabilityResult.Unsupported(
                reason = FmUnsupportedReason.PROBE_FAILED,
                message = DEFAULT_UNSUPPORTED_MESSAGE
            )
        }
    }

    companion object {
        const val DEFAULT_UNSUPPORTED_MESSAGE =
            "Your device doesn't support hardware FM radio, or this feature isn't accessible on it."
        const val ACCESS_DENIED_MESSAGE =
            "FM radio hardware was found, but Android restricts third-party apps from accessing it on this device."
        const val OEM_RESTRICTED_MESSAGE =
            "This device may include an FM chip, but your manufacturer doesn't expose a usable FM radio interface to this app."

        const val FEATURE_BROADCAST_RADIO = "android.hardware.broadcastradio"
        const val CLASS_QUALCOMM_FM = "qcom.fmradio.FmReceiver"
        const val CLASS_SAMSUNG_FM = "com.samsung.android.media.fmradio.SemFmPlayer"
        const val CLASS_MEDIATEK_FM = "com.mediatek.fmradio.FmRadioNative"
        const val CLASS_BROADCOM_FM = "com.broadcom.fm.receiver.FmProxy"

        val DEVICE_NODES = listOf("/dev/radio0", "/dev/fm")

        val KNOWN_OEM_FM_PACKAGES = listOf(
            "com.sec.android.app.fm",
            "com.miui.fm",
            "com.caf.fmradio",
            "com.mediatek.fmradio",
            "com.sonyericsson.fmradio",
            "com.motorola.fmradio"
        )
    }
}
