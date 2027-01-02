package dev.sagor.mika

import dev.sagor.mika.fmradio.AospRadioProbeStatus
import dev.sagor.mika.fmradio.EarphoneConnectionObserver
import dev.sagor.mika.fmradio.EarphoneStateSource
import dev.sagor.mika.fmradio.FmBackendType
import dev.sagor.mika.fmradio.FmBandConfig
import dev.sagor.mika.fmradio.FmCapabilityResult
import dev.sagor.mika.fmradio.FmCommandResult
import dev.sagor.mika.fmradio.FmPreset
import dev.sagor.mika.fmradio.FmPresetStorage
import dev.sagor.mika.fmradio.FmRadioCapabilityDetector
import dev.sagor.mika.fmradio.FmRadioController
import dev.sagor.mika.fmradio.FmRadioViewModel
import dev.sagor.mika.fmradio.FmRdsInfo
import dev.sagor.mika.fmradio.FmSystemProbe
import dev.sagor.mika.fmradio.FmUnsupportedReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeFmSystemProbe(
    private val classes: Set<String> = emptySet(),
    private val features: Set<String> = emptySet(),
    private val packages: Set<String> = emptySet(),
    private val nodes: Set<String> = emptySet(),
    private val aospStatus: AospRadioProbeStatus = AospRadioProbeStatus.NOT_PRESENT,
    private val throwOnCheck: Boolean = false
) : FmSystemProbe {
    override fun hasSystemFeature(feature: String): Boolean {
        if (throwOnCheck) throw RuntimeException("probe failure")
        return feature in features
    }

    override fun isClassAvailable(className: String): Boolean {
        if (throwOnCheck) throw RuntimeException("probe failure")
        return className in classes
    }

    override fun isPackageInstalled(packageName: String): Boolean {
        if (throwOnCheck) throw RuntimeException("probe failure")
        return packageName in packages
    }

    override fun hasDeviceNode(path: String): Boolean {
        if (throwOnCheck) throw RuntimeException("probe failure")
        return path in nodes
    }

    override fun queryAospBroadcastRadio(): AospRadioProbeStatus {
        if (throwOnCheck) throw RuntimeException("probe failure")
        return aospStatus
    }
}

private class FakeEarphoneStateSource(initialConnected: Boolean) : EarphoneStateSource {
    private val flow = MutableStateFlow(initialConnected)
    override fun isWiredEarphoneConnected(): Boolean = flow.value
    override fun observeConnectionChanges(): Flow<Boolean> = flow
    fun emit(connected: Boolean) {
        flow.value = connected
    }
}

private class FakeFmPresetStorage : FmPresetStorage {
    private val store = MutableStateFlow<List<FmPreset>>(emptyList())
    override val presets: Flow<List<FmPreset>> = store.asStateFlow()

    override suspend fun savePreset(preset: FmPreset) {
        store.value = (store.value.filterNot { it.id == preset.id || it.frequencyKhz == preset.frequencyKhz } + preset)
            .sortedBy { it.frequencyKhz }
    }

    override suspend fun deletePreset(id: String) {
        store.value = store.value.filterNot { it.id == id }
    }
}

private class FakeFmRadioController : FmRadioController {
    private val _isPoweredOn = MutableStateFlow(false)
    private val _freq = MutableStateFlow(FmBandConfig.DEFAULT_FREQUENCY_KHZ)
    private val _rds = MutableStateFlow<FmRdsInfo?>(null)

    var lastMuted: Boolean? = null
    var seekUpTargetKhz = 101_100
    var seekDownTargetKhz = 92_300
    var scanResultsKhz: List<Int> = listOf(104_500, 88_900, 96_700, 88_900)
    var rdsOnTune: FmRdsInfo? = null
    var failNextPowerOn: String? = null

    override val isPoweredOn: StateFlow<Boolean> = _isPoweredOn.asStateFlow()
    override val currentFrequencyKhz: StateFlow<Int> = _freq.asStateFlow()
    override val rdsInfo: StateFlow<FmRdsInfo?> = _rds.asStateFlow()

    override suspend fun powerOn(initialFrequencyKhz: Int): FmCommandResult {
        failNextPowerOn?.let {
            failNextPowerOn = null
            return FmCommandResult.Error(it)
        }
        _freq.value = FmBandConfig.clamp(initialFrequencyKhz)
        _isPoweredOn.value = true
        _rds.value = rdsOnTune
        return FmCommandResult.Success
    }

    override suspend fun powerOff(): FmCommandResult {
        _isPoweredOn.value = false
        _rds.value = null
        return FmCommandResult.Success
    }

    override suspend fun tune(frequencyKhz: Int): FmCommandResult {
        _freq.value = FmBandConfig.clamp(frequencyKhz)
        _rds.value = rdsOnTune
        return FmCommandResult.Success
    }

    override suspend fun seekUp(): FmCommandResult {
        _freq.value = FmBandConfig.clamp(seekUpTargetKhz)
        return FmCommandResult.Success
    }

    override suspend fun seekDown(): FmCommandResult {
        _freq.value = FmBandConfig.clamp(seekDownTargetKhz)
        return FmCommandResult.Success
    }

    override suspend fun scanBand(onFrequencyFound: (Int) -> Unit): FmCommandResult {
        scanResultsKhz.forEach(onFrequencyFound)
        return FmCommandResult.Success
    }

    override suspend fun setMuted(muted: Boolean): FmCommandResult {
        lastMuted = muted
        return FmCommandResult.Success
    }

    override fun release() {
        _isPoweredOn.value = false
        _rds.value = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FmRadioUnitTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `band config clamps snaps and formats frequencies`() {
        assertEquals(FmBandConfig.MIN_FREQUENCY_KHZ, FmBandConfig.clamp(80_000))
        assertEquals(FmBandConfig.MAX_FREQUENCY_KHZ, FmBandConfig.clamp(112_000))
        assertEquals(98_600, FmBandConfig.clamp(98_560))
        assertEquals("98.5", FmBandConfig.formatMhz(98_500))
        assertEquals("108.0", FmBandConfig.formatMhz(108_000))
    }

    @Test
    fun `capability detector identifies OEM classes`() {
        val qcom = FmRadioCapabilityDetector(
            FakeFmSystemProbe(classes = setOf(FmRadioCapabilityDetector.CLASS_QUALCOMM_FM))
        ).detect()
        assertEquals(FmCapabilityResult.Supported::class, qcom::class)
        assertEquals(FmBackendType.QUALCOMM_FM, (qcom as FmCapabilityResult.Supported).backend)

        val samsung = FmRadioCapabilityDetector(
            FakeFmSystemProbe(classes = setOf(FmRadioCapabilityDetector.CLASS_SAMSUNG_FM))
        ).detect()
        assertEquals(FmBackendType.SAMSUNG_SEM_FM, (samsung as FmCapabilityResult.Supported).backend)

        val mtk = FmRadioCapabilityDetector(
            FakeFmSystemProbe(classes = setOf(FmRadioCapabilityDetector.CLASS_MEDIATEK_FM))
        ).detect()
        assertEquals(FmBackendType.MEDIATEK_FM, (mtk as FmCapabilityResult.Supported).backend)

        val brcm = FmRadioCapabilityDetector(
            FakeFmSystemProbe(classes = setOf(FmRadioCapabilityDetector.CLASS_BROADCOM_FM))
        ).detect()
        assertEquals(FmBackendType.BROADCOM_FM, (brcm as FmCapabilityResult.Supported).backend)
    }

    @Test
    fun `capability detector handles AOSP available and denied`() {
        val available = FmRadioCapabilityDetector(
            FakeFmSystemProbe(aospStatus = AospRadioProbeStatus.AVAILABLE)
        ).detect()
        assertTrue(available is FmCapabilityResult.Supported)
        assertEquals(FmBackendType.AOSP_BROADCAST_RADIO, (available as FmCapabilityResult.Supported).backend)

        val denied = FmRadioCapabilityDetector(
            FakeFmSystemProbe(aospStatus = AospRadioProbeStatus.ACCESS_DENIED)
        ).detect()
        assertTrue(denied is FmCapabilityResult.Unsupported)
        assertEquals(FmUnsupportedReason.API_ACCESS_DENIED, (denied as FmCapabilityResult.Unsupported).reason)
    }

    @Test
    fun `capability detector handles kernel nodes OEM restricted unsupported and failure`() {
        val kernelOk = FmRadioCapabilityDetector(
            FakeFmSystemProbe(nodes = setOf("/dev/radio0"), packages = setOf("com.miui.fm"))
        ).detect()
        assertTrue(kernelOk is FmCapabilityResult.Supported)
        assertEquals(FmBackendType.KERNEL_V4L2_NODE, (kernelOk as FmCapabilityResult.Supported).backend)

        val restricted = FmRadioCapabilityDetector(
            FakeFmSystemProbe(nodes = setOf("/dev/radio0"))
        ).detect()
        assertEquals(FmUnsupportedReason.OEM_SDK_NOT_AVAILABLE, (restricted as FmCapabilityResult.Unsupported).reason)

        val none = FmRadioCapabilityDetector(FakeFmSystemProbe()).detect()
        assertEquals(FmUnsupportedReason.NO_HARDWARE_OR_API, (none as FmCapabilityResult.Unsupported).reason)

        val failed = FmRadioCapabilityDetector(FakeFmSystemProbe(throwOnCheck = true)).detect()
        assertEquals(FmUnsupportedReason.PROBE_FAILED, (failed as FmCapabilityResult.Unsupported).reason)
    }

    @Test
    fun `earphone observer reflects initial state and deduplicates updates`() = runTest {
        val source = FakeEarphoneStateSource(initialConnected = false)
        val observer = EarphoneConnectionObserver(source)
        assertFalse(observer.currentState())

        source.emit(true)
        assertTrue(observer.currentState())

        val collected = observer.observe().take(1).toList()
        assertEquals(listOf(true), collected)
    }

    @Test
    fun `view model handles unsupported capability safely`() = runTest {
        val vm = FmRadioViewModel(
            capabilityDetector = FmRadioCapabilityDetector(FakeFmSystemProbe()),
            controllerFactory = { FakeFmRadioController() },
            presetStorage = FakeFmPresetStorage(),
            earphoneObserver = EarphoneConnectionObserver(FakeEarphoneStateSource(false))
        )
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isCheckingCapability)
        assertFalse(vm.uiState.value.capability.isSupported)
        assertFalse(vm.uiState.value.showEarphoneHint)
    }

    @Test
    fun `view model power tune seek scan mute RDS and earphone hint transitions`() = runTest {
        val fakeController = FakeFmRadioController().apply {
            rdsOnTune = FmRdsInfo(stationName = "Mika FM", radioText = "Local Broadcast")
        }
        val fakeEarphones = FakeEarphoneStateSource(initialConnected = false)
        val fakePresets = FakeFmPresetStorage()

        val vm = FmRadioViewModel(
            capabilityDetector = FmRadioCapabilityDetector(
                FakeFmSystemProbe(classes = setOf(FmRadioCapabilityDetector.CLASS_QUALCOMM_FM))
            ),
            controllerFactory = { fakeController },
            presetStorage = fakePresets,
            earphoneObserver = EarphoneConnectionObserver(fakeEarphones),
            clockMs = { 123456L }
        )
        advanceUntilIdle()

        // Earphones disconnected: advisory hint visible, controls still usable
        assertTrue(vm.uiState.value.showEarphoneHint)
        vm.powerOn()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isPoweredOn)
        assertNotNull(vm.uiState.value.rdsInfo)
        assertEquals("Mika FM", vm.uiState.value.rdsInfo?.stationName)

        // Dismiss hint, plug in earphones, unplug -> hint re-appears
        vm.dismissEarphoneHint()
        assertFalse(vm.uiState.value.showEarphoneHint)
        fakeEarphones.emit(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isEarphoneConnected)
        fakeEarphones.emit(false)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showEarphoneHint)

        // Tune & step clamping
        vm.tuneTo(95_000)
        advanceUntilIdle()
        assertEquals(95_000, vm.uiState.value.frequencyKhz)
        vm.stepFrequency(100)
        advanceUntilIdle()
        assertEquals(95_100, vm.uiState.value.frequencyKhz)

        // Seek up / down
        vm.seekUp()
        advanceUntilIdle()
        assertEquals(101_100, vm.uiState.value.frequencyKhz)

        vm.seekDown()
        advanceUntilIdle()
        assertEquals(92_300, vm.uiState.value.frequencyKhz)

        // Auto-scan sorts and deduplicates
        vm.scanBand()
        advanceUntilIdle()
        assertEquals(listOf(88_900, 96_700, 104_500), vm.uiState.value.scannedFrequenciesKhz)

        // Mute toggle
        vm.toggleMute()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isMuted)
        assertEquals(true, fakeController.lastMuted)

        // Save, tune, and delete preset
        vm.savePreset(104_500, "Jazz")
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.presets.size)
        val saved = vm.uiState.value.presets.first()
        assertEquals("Jazz", saved.label)

        vm.tuneToPreset(saved)
        advanceUntilIdle()
        assertEquals(104_500, vm.uiState.value.frequencyKhz)

        vm.deletePreset(saved.id)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.presets.isEmpty())

        // Power off clears RDS
        vm.powerOff()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isPoweredOn)
        assertNull(vm.uiState.value.rdsInfo)
    }
}
