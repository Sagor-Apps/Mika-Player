package dev.sagor.mika.fmradio

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Standalone ViewModel for the isolated Hardware FM Radio screen.
 * Has zero dependency on or shared state with the internet radio feature.
 */
class FmRadioViewModel(
    private val capabilityDetector: FmRadioCapabilityDetector,
    private val controllerFactory: (FmCapabilityResult) -> FmRadioController,
    private val presetStorage: FmPresetStorage,
    private val earphoneObserver: EarphoneConnectionObserver,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private var controller: FmRadioController? = null

    private val _uiState = MutableStateFlow(FmRadioUiState())
    val uiState: StateFlow<FmRadioUiState> = _uiState.asStateFlow()

    private var previousEarphoneState: Boolean? = null

    init {
        observeEarphones()
        observePresets()
        refreshCapability()
    }

    private fun observeEarphones() {
        val initial = earphoneObserver.currentState()
        previousEarphoneState = initial
        _uiState.update { it.copy(isEarphoneConnected = initial) }

        viewModelScope.launch {
            earphoneObserver.observe().collect { connected ->
                val wasConnected = previousEarphoneState
                previousEarphoneState = connected
                _uiState.update { state ->
                    // If the user unplugs earphones after having them connected,
                    // re-surface the gentle non-blocking advisory banner.
                    val resetDismissal = wasConnected == true && !connected
                    state.copy(
                        isEarphoneConnected = connected,
                        earphoneHintDismissed = if (resetDismissal) false else state.earphoneHintDismissed
                    )
                }
            }
        }
    }

    private fun observePresets() {
        viewModelScope.launch {
            presetStorage.presets.collect { saved ->
                _uiState.update { it.copy(presets = saved) }
            }
        }
    }

    fun refreshCapability() {
        _uiState.update { it.copy(isCheckingCapability = true, errorMessage = null) }
        val result = capabilityDetector.detect()
        controller?.release()
        val newController = controllerFactory(result)
        controller = newController

        viewModelScope.launch {
            newController.rdsInfo.collect { rds ->
                _uiState.update { it.copy(rdsInfo = rds) }
            }
        }
        viewModelScope.launch {
            newController.currentFrequencyKhz.collect { freq ->
                if (_uiState.value.isPoweredOn || _uiState.value.isSeeking) {
                    _uiState.update { it.copy(frequencyKhz = FmBandConfig.clamp(freq)) }
                }
            }
        }
        viewModelScope.launch {
            newController.isPoweredOn.collect { on ->
                _uiState.update { it.copy(isPoweredOn = on) }
            }
        }

        _uiState.update {
            it.copy(
                isCheckingCapability = false,
                capability = result,
                isPoweredOn = false,
                isMuted = false,
                isSeeking = false,
                isScanning = false,
                rdsInfo = null,
                errorMessage = null
            )
        }
    }

    fun togglePower() {
        if (_uiState.value.isPoweredOn) powerOff() else powerOn()
    }

    fun powerOn() {
        val activeController = controller ?: return
        val targetFreq = _uiState.value.frequencyKhz
        viewModelScope.launch {
            when (val result = activeController.powerOn(targetFreq)) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isPoweredOn = true,
                            errorMessage = null,
                            statusMessage = "Tuned to ${FmBandConfig.formatMhz(targetFreq)} MHz"
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update {
                        it.copy(isPoweredOn = false, errorMessage = result.message, statusMessage = null)
                    }
                }
            }
        }
    }

    fun powerOff() {
        val activeController = controller ?: return
        viewModelScope.launch {
            when (val result = activeController.powerOff()) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isPoweredOn = false,
                            isSeeking = false,
                            isScanning = false,
                            rdsInfo = null,
                            statusMessage = "FM Radio turned off",
                            errorMessage = null
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update {
                        it.copy(isPoweredOn = false, errorMessage = result.message)
                    }
                }
            }
        }
    }

    fun tuneTo(frequencyKhz: Int) {
        val clamped = FmBandConfig.clamp(frequencyKhz)
        _uiState.update { it.copy(frequencyKhz = clamped, errorMessage = null) }
        val activeController = controller ?: return
        if (!_uiState.value.isPoweredOn) return
        viewModelScope.launch {
            when (val result = activeController.tune(clamped)) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            frequencyKhz = clamped,
                            statusMessage = "Tuned to ${FmBandConfig.formatMhz(clamped)} MHz",
                            errorMessage = null
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
            }
        }
    }

    fun stepFrequency(deltaKhz: Int) {
        tuneTo(_uiState.value.frequencyKhz + deltaKhz)
    }

    fun seekUp() = performSeek(up = true)
    fun seekDown() = performSeek(up = false)

    private fun performSeek(up: Boolean) {
        val activeController = controller ?: return
        if (_uiState.value.isSeeking || _uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSeeking = true, errorMessage = null, statusMessage = if (up) "Seeking up..." else "Seeking down...") }
            val result = if (up) activeController.seekUp() else activeController.seekDown()
            when (result) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSeeking = false,
                            statusMessage = "Found ${FmBandConfig.formatMhz(it.frequencyKhz)} MHz",
                            errorMessage = null
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update {
                        it.copy(isSeeking = false, errorMessage = result.message, statusMessage = null)
                    }
                }
            }
        }
    }

    fun scanBand() {
        val activeController = controller ?: return
        if (_uiState.value.isScanning || _uiState.value.isSeeking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    scannedFrequenciesKhz = emptyList(),
                    errorMessage = null,
                    statusMessage = "Scanning FM band..."
                )
            }
            val found = mutableListOf<Int>()
            val result = activeController.scanBand { freq ->
                val clamped = FmBandConfig.clamp(freq)
                if (clamped !in found) {
                    found.add(clamped)
                    found.sort()
                    _uiState.update { it.copy(scannedFrequenciesKhz = found.toList()) }
                }
            }
            when (result) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            statusMessage = if (found.isEmpty()) {
                                "Scan complete — no stations reported by hardware."
                            } else {
                                "Scan complete — ${found.size} station${if (found.size == 1) "" else "s"} found."
                            },
                            errorMessage = null
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update {
                        it.copy(isScanning = false, errorMessage = result.message, statusMessage = null)
                    }
                }
            }
        }
    }

    fun toggleMute() {
        val activeController = controller ?: return
        val nextMuted = !_uiState.value.isMuted
        viewModelScope.launch {
            when (val result = activeController.setMuted(nextMuted)) {
                is FmCommandResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isMuted = nextMuted,
                            statusMessage = if (nextMuted) "FM audio muted" else "FM audio unmuted",
                            errorMessage = null
                        )
                    }
                }
                is FmCommandResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
            }
        }
    }

    fun openAddPresetDialog() {
        _uiState.update { it.copy(showAddPresetDialog = true) }
    }

    fun dismissAddPresetDialog() {
        _uiState.update { it.copy(showAddPresetDialog = false) }
    }

    fun savePreset(frequencyKhz: Int, label: String) {
        val clamped = FmBandConfig.clamp(frequencyKhz)
        val cleanLabel = label.trim()
        val preset = FmPreset(
            id = UUID.randomUUID().toString(),
            frequencyKhz = clamped,
            label = cleanLabel,
            createdAtMs = clockMs()
        )
        viewModelScope.launch {
            presetStorage.savePreset(preset)
            _uiState.update {
                it.copy(
                    showAddPresetDialog = false,
                    statusMessage = "Saved ${FmBandConfig.formatMhz(clamped)} MHz preset"
                )
            }
        }
    }

    fun deletePreset(id: String) {
        viewModelScope.launch {
            presetStorage.deletePreset(id)
        }
    }

    fun tuneToPreset(preset: FmPreset) {
        tuneTo(preset.frequencyKhz)
    }

    fun dismissEarphoneHint() {
        _uiState.update { it.copy(earphoneHintDismissed = true) }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        controller?.release()
        controller = null
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            return FmRadioViewModel(
                capabilityDetector = FmRadioCapabilityDetector(appCtx),
                controllerFactory = { cap -> HardwareFmRadioManager(appCtx, cap) },
                presetStorage = DataStoreFmPresetStore(appCtx),
                earphoneObserver = EarphoneConnectionObserver(appCtx)
            ) as T
        }
    }
}
