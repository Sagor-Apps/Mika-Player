package dev.sagor.mika.fmradio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.lang.reflect.Method

/**
 * Clean hardware-agnostic interface for controlling an FM radio receiver chip.
 * Device-specific OEM or AOSP backends can be swapped behind this interface without
 * modifying [FmRadioViewModel] or [FmRadioScreen].
 *
 * IMPORTANT: Live FM tuning, seeking, scanning, and RDS reception cannot be verified
 * inside a CI/emulator environment and require manual testing on a physical device
 * that exposes an accessible FM radio chip/API.
 */
interface FmRadioController {
    val isPoweredOn: StateFlow<Boolean>
    val currentFrequencyKhz: StateFlow<Int>
    val rdsInfo: StateFlow<FmRdsInfo?>

    suspend fun powerOn(initialFrequencyKhz: Int): FmCommandResult
    suspend fun powerOff(): FmCommandResult
    suspend fun tune(frequencyKhz: Int): FmCommandResult
    suspend fun seekUp(): FmCommandResult
    suspend fun seekDown(): FmCommandResult
    suspend fun scanBand(onFrequencyFound: (Int) -> Unit): FmCommandResult
    suspend fun setMuted(muted: Boolean): FmCommandResult
    fun release()
}

/**
 * Factory/manager wrapper that selects a real backend controller when supported
 * or [UnsupportedFmRadioController] otherwise. Never fabricates fake stations or audio.
 */
class HardwareFmRadioManager(
    context: Context,
    private val capability: FmCapabilityResult
) : FmRadioController {

    private val delegate: FmRadioController = when (capability) {
        is FmCapabilityResult.Supported -> ReflectiveOemFmController(
            context = context.applicationContext,
            backend = capability.backend
        )
        is FmCapabilityResult.Unsupported -> UnsupportedFmRadioController(capability.message)
    }

    override val isPoweredOn: StateFlow<Boolean> get() = delegate.isPoweredOn
    override val currentFrequencyKhz: StateFlow<Int> get() = delegate.currentFrequencyKhz
    override val rdsInfo: StateFlow<FmRdsInfo?> get() = delegate.rdsInfo

    override suspend fun powerOn(initialFrequencyKhz: Int): FmCommandResult =
        delegate.powerOn(initialFrequencyKhz)

    override suspend fun powerOff(): FmCommandResult = delegate.powerOff()
    override suspend fun tune(frequencyKhz: Int): FmCommandResult = delegate.tune(frequencyKhz)
    override suspend fun seekUp(): FmCommandResult = delegate.seekUp()
    override suspend fun seekDown(): FmCommandResult = delegate.seekDown()
    override suspend fun scanBand(onFrequencyFound: (Int) -> Unit): FmCommandResult =
        delegate.scanBand(onFrequencyFound)

    override suspend fun setMuted(muted: Boolean): FmCommandResult = delegate.setMuted(muted)
    override fun release() = delegate.release()
}

/**
 * Safe controller used on unsupported devices. Always returns clear error messages
 * rather than simulating playback or displaying broken hardware controls.
 */
class UnsupportedFmRadioController(
    private val reasonMessage: String = FmRadioCapabilityDetector.DEFAULT_UNSUPPORTED_MESSAGE
) : FmRadioController {
    private val _isPoweredOn = MutableStateFlow(false)
    private val _currentFrequencyKhz = MutableStateFlow(FmBandConfig.DEFAULT_FREQUENCY_KHZ)
    private val _rdsInfo = MutableStateFlow<FmRdsInfo?>(null)

    override val isPoweredOn: StateFlow<Boolean> = _isPoweredOn.asStateFlow()
    override val currentFrequencyKhz: StateFlow<Int> = _currentFrequencyKhz.asStateFlow()
    override val rdsInfo: StateFlow<FmRdsInfo?> = _rdsInfo.asStateFlow()

    override suspend fun powerOn(initialFrequencyKhz: Int): FmCommandResult =
        FmCommandResult.Error(reasonMessage)

    override suspend fun powerOff(): FmCommandResult {
        _isPoweredOn.value = false
        return FmCommandResult.Success
    }

    override suspend fun tune(frequencyKhz: Int): FmCommandResult =
        FmCommandResult.Error(reasonMessage)

    override suspend fun seekUp(): FmCommandResult = FmCommandResult.Error(reasonMessage)
    override suspend fun seekDown(): FmCommandResult = FmCommandResult.Error(reasonMessage)
    override suspend fun scanBand(onFrequencyFound: (Int) -> Unit): FmCommandResult =
        FmCommandResult.Error(reasonMessage)

    override suspend fun setMuted(muted: Boolean): FmCommandResult =
        FmCommandResult.Error(reasonMessage)

    override fun release() {
        _isPoweredOn.value = false
        _rdsInfo.value = null
    }
}

/**
 * Best-effort reflective adapter for OEM vendor FM receiver APIs.
 *
 * Manual physical-device verification is required because OEM signatures vary across
 * firmware releases and SELinux policies may reject third-party hardware calls.
 */
class ReflectiveOemFmController(
    private val context: Context,
    private val backend: FmBackendType
) : FmRadioController {

    private val _isPoweredOn = MutableStateFlow(false)
    private val _currentFrequencyKhz = MutableStateFlow(FmBandConfig.DEFAULT_FREQUENCY_KHZ)
    private val _rdsInfo = MutableStateFlow<FmRdsInfo?>(null)

    override val isPoweredOn: StateFlow<Boolean> = _isPoweredOn.asStateFlow()
    override val currentFrequencyKhz: StateFlow<Int> = _currentFrequencyKhz.asStateFlow()
    override val rdsInfo: StateFlow<FmRdsInfo?> = _rdsInfo.asStateFlow()

    private var nativeHandle: Any? = null

    override suspend fun powerOn(initialFrequencyKhz: Int): FmCommandResult = withContext(Dispatchers.IO) {
        val safeFreq = FmBandConfig.clamp(initialFrequencyKhz)
        try {
            val handle = ensureHandle()
                ?: return@withContext FmCommandResult.Error(
                    "Unable to initialize ${backend.displayName} on this device."
                )
            val enableMethod = findMethod(handle, listOf("enable", "on", "powerOn", "open"))
            if (enableMethod != null) {
                invokeBestEffort(handle, enableMethod, listOf(context))
            }
            _isPoweredOn.value = true
            _currentFrequencyKhz.value = safeFreq
            tuneInternal(handle, safeFreq)
            refreshRds(handle)
            FmCommandResult.Success
        } catch (se: SecurityException) {
            _isPoweredOn.value = false
            FmCommandResult.Error(
                FmRadioCapabilityDetector.ACCESS_DENIED_MESSAGE,
                se
            )
        } catch (t: Throwable) {
            _isPoweredOn.value = false
            FmCommandResult.Error(
                "Could not start ${backend.displayName}: ${t.cause?.message ?: t.message ?: "hardware rejected access"}.",
                t
            )
        }
    }

    override suspend fun powerOff(): FmCommandResult = withContext(Dispatchers.IO) {
        try {
            nativeHandle?.let { handle ->
                val disableMethod = findMethod(handle, listOf("disable", "off", "powerOff", "close"))
                if (disableMethod != null) {
                    invokeBestEffort(handle, disableMethod)
                }
            }
            _isPoweredOn.value = false
            _rdsInfo.value = null
            FmCommandResult.Success
        } catch (t: Throwable) {
            _isPoweredOn.value = false
            _rdsInfo.value = null
            FmCommandResult.Error("Failed to power off FM receiver cleanly.", t)
        }
    }

    override suspend fun tune(frequencyKhz: Int): FmCommandResult = withContext(Dispatchers.IO) {
        val safeFreq = FmBandConfig.clamp(frequencyKhz)
        val handle = nativeHandle
            ?: return@withContext FmCommandResult.Error("Turn on FM Radio to tune the hardware receiver.")
        try {
            tuneInternal(handle, safeFreq)
            _currentFrequencyKhz.value = safeFreq
            refreshRds(handle)
            FmCommandResult.Success
        } catch (t: Throwable) {
            FmCommandResult.Error("Unable to tune to ${FmBandConfig.formatMhz(safeFreq)} MHz.", t)
        }
    }

    override suspend fun seekUp(): FmCommandResult = performSeek(up = true)
    override suspend fun seekDown(): FmCommandResult = performSeek(up = false)

    private suspend fun performSeek(up: Boolean): FmCommandResult = withContext(Dispatchers.IO) {
        val handle = nativeHandle
            ?: return@withContext FmCommandResult.Error("Turn on FM Radio before seeking stations.")
        try {
            val names = if (up) listOf("seekUp", "searchUp") else listOf("seekDown", "searchDown")
            val method = findMethod(handle, names)
                ?: return@withContext FmCommandResult.Error("Hardware seek is not exposed on ${backend.displayName}.")
            val result = invokeBestEffort(handle, method)
            val freq = extractFrequencyKhz(result)
            if (freq != null) {
                _currentFrequencyKhz.value = FmBandConfig.clamp(freq)
            }
            refreshRds(handle)
            FmCommandResult.Success
        } catch (t: Throwable) {
            FmCommandResult.Error("Seek failed on ${backend.displayName}.", t)
        }
    }

    override suspend fun scanBand(onFrequencyFound: (Int) -> Unit): FmCommandResult = withContext(Dispatchers.IO) {
        val handle = nativeHandle
            ?: return@withContext FmCommandResult.Error("Turn on FM Radio before scanning.")
        try {
            val method = findMethod(handle, listOf("scan", "searchAll", "autoScan"))
                ?: return@withContext FmCommandResult.Error("Hardware auto-scan is not exposed on ${backend.displayName}.")
            val result = invokeBestEffort(handle, method)
            when (result) {
                is IntArray -> result.map { normalizeToKhz(it) }.distinct().sorted().forEach(onFrequencyFound)
                is LongArray -> result.map { normalizeToKhz(it.toInt()) }.distinct().sorted().forEach(onFrequencyFound)
                is Iterable<*> -> result.mapNotNull { (it as? Number)?.toInt() }
                    .map { normalizeToKhz(it) }
                    .distinct()
                    .sorted()
                    .forEach(onFrequencyFound)
            }
            FmCommandResult.Success
        } catch (t: Throwable) {
            FmCommandResult.Error("Auto-scan failed on ${backend.displayName}.", t)
        }
    }

    override suspend fun setMuted(muted: Boolean): FmCommandResult = withContext(Dispatchers.IO) {
        val handle = nativeHandle
            ?: return@withContext FmCommandResult.Error("Turn on FM Radio to change mute state.")
        try {
            val names = if (muted) listOf("mute", "setMute") else listOf("unMute", "unmute", "setMute")
            val method = findMethod(handle, names)
                ?: return@withContext FmCommandResult.Error("Mute control is not exposed on ${backend.displayName}.")
            if (method.parameterTypes.size == 1 && method.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                method.invoke(handle, muted)
            } else {
                invokeBestEffort(handle, method)
            }
            FmCommandResult.Success
        } catch (t: Throwable) {
            FmCommandResult.Error("Could not update mute state.", t)
        }
    }

    override fun release() {
        runCatching {
            nativeHandle?.let { handle ->
                findMethod(handle, listOf("release", "close", "disable"))?.let { m ->
                    invokeBestEffort(handle, m)
                }
            }
        }
        nativeHandle = null
        _isPoweredOn.value = false
        _rdsInfo.value = null
    }

    private fun ensureHandle(): Any? {
        nativeHandle?.let { return it }
        val className = when (backend) {
            FmBackendType.QUALCOMM_FM -> FmRadioCapabilityDetector.CLASS_QUALCOMM_FM
            FmBackendType.SAMSUNG_SEM_FM -> FmRadioCapabilityDetector.CLASS_SAMSUNG_FM
            FmBackendType.MEDIATEK_FM -> FmRadioCapabilityDetector.CLASS_MEDIATEK_FM
            FmBackendType.BROADCOM_FM -> FmRadioCapabilityDetector.CLASS_BROADCOM_FM
            FmBackendType.AOSP_BROADCAST_RADIO -> {
                return context.getSystemService("broadcastradio").also { nativeHandle = it }
            }
            FmBackendType.KERNEL_V4L2_NODE,
            FmBackendType.NONE -> return null
        }
        val clazz = Class.forName(className)
        val created = runCatching { clazz.getConstructor(Context::class.java).newInstance(context) }
            .getOrElse { clazz.getDeclaredConstructor().newInstance() }
        nativeHandle = created
        return created
    }

    private fun tuneInternal(handle: Any, frequencyKhz: Int) {
        val method = findMethod(handle, listOf("setStation", "tune", "tuneStation"))
            ?: throw UnsupportedOperationException("No tune method on ${backend.displayName}")
        val paramType = method.parameterTypes.firstOrNull()
        val value: Any = when (paramType) {
            Long::class.javaPrimitiveType, Long::class.java -> frequencyKhz.toLong()
            Float::class.javaPrimitiveType, Float::class.java -> frequencyKhz / 1000f
            Double::class.javaPrimitiveType, Double::class.java -> frequencyKhz / 1000.0
            else -> frequencyKhz
        }
        if (method.parameterTypes.size == 1) {
            method.invoke(handle, value)
        } else {
            throw UnsupportedOperationException("Unsupported tune signature on ${backend.displayName}")
        }
    }

    private fun refreshRds(handle: Any) {
        val ps = runCatching {
            val m = findMethod(handle, listOf("getStationName", "getPs", "getRdsPs"))
            (m?.invoke(handle) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        val rt = runCatching {
            val m = findMethod(handle, listOf("getRadioText", "getRt", "getRdsRt"))
            (m?.invoke(handle) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        val info = FmRdsInfo(stationName = ps, radioText = rt)
        _rdsInfo.value = info.takeIf { it.hasContent }
    }

    private fun findMethod(target: Any, names: List<String>): Method? {
        val methods = target.javaClass.methods
        for (name in names) {
            methods.firstOrNull { it.name == name }?.let { return it }
        }
        return null
    }

    private fun invokeBestEffort(target: Any, method: Method, candidates: List<Any> = emptyList()): Any? {
        return when (method.parameterTypes.size) {
            0 -> method.invoke(target)
            1 -> {
                val p = method.parameterTypes[0]
                val arg = candidates.firstOrNull { p.isInstance(it) }
                if (arg != null) method.invoke(target, arg) else method.invoke(target, null)
            }
            else -> throw UnsupportedOperationException("Method ${method.name} requires ${method.parameterTypes.size} args")
        }
    }

    private fun extractFrequencyKhz(raw: Any?): Int? {
        return when (raw) {
            is Number -> normalizeToKhz(raw.toInt())
            else -> null
        }
    }

    private fun normalizeToKhz(value: Int): Int = when {
        value in 87..108 -> value * 1000
        value in 875..1080 -> value * 100
        else -> FmBandConfig.clamp(value)
    }
}
