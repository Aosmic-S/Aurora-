package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AuroraPreferencesRepository
import com.example.model.ApiLogEntry
import com.example.model.BatteryInfo
import com.example.model.DEFAULT_SCENES
import com.example.model.DeviceInfo
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.LightingScene
import com.example.model.RgbColor
import com.example.model.SoundSyncState
import com.example.model.SunriseAlarm
import com.example.network.AuroraApiService
import com.example.network.LocalEsp32FirmwareServer
import com.example.network.WebSocketStatus
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

enum class AuroraTab {
    HALO_DASHBOARD,
    SCENES,
    SETTINGS
}

data class AuroraUiState(
    val isInitialized: Boolean = false,
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val deviceIpInput: String = "192.168.4.1",
    val activeHost: String = "",
    val recentHosts: List<String> = listOf("192.168.4.1", "aurora.local", "127.0.0.1:18080"),
    val connectionError: String? = null,
    val statusToastMessage: String? = null,
    val activeTab: AuroraTab = AuroraTab.HALO_DASHBOARD,
    val lampState: LampState = LampState(),
    val batteryInfo: BatteryInfo = BatteryInfo(),
    val deviceInfo: DeviceInfo? = null,
    val isCheckingFirmware: Boolean = false,
    val isPollingBattery: Boolean = false,
    val wsStatus: WebSocketStatus = WebSocketStatus.DISCONNECTED,
    val pingLatencyMs: Long? = null,
    val scenes: List<LightingScene> = DEFAULT_SCENES,
    val currentKelvin: Int = 2800,
    val soundSync: SoundSyncState = SoundSyncState(),
    val sunriseAlarm: SunriseAlarm = SunriseAlarm()
)

@OptIn(FlowPreview::class)
class AuroraViewModel(
    application: Application,
    private val apiService: AuroraApiService,
    private val preferencesRepository: AuroraPreferencesRepository
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        apiService = AuroraApiService(),
        preferencesRepository = AuroraPreferencesRepository(application)
    )

    private val _uiState = MutableStateFlow(AuroraUiState())
    val uiState: StateFlow<AuroraUiState> = _uiState.asStateFlow()

    val apiLogs: StateFlow<List<ApiLogEntry>> = apiService.apiLogs

    private var soundSyncJob: Job? = null
    private var backgroundPollingJob: Job? = null

    private val brightnessDebounceFlow = MutableSharedFlow<Int>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val colorDebounceFlow = MutableSharedFlow<RgbColor>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val speedDebounceFlow = MutableSharedFlow<Int>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    init {
        LocalEsp32FirmwareServer.ensureStarted()

        viewModelScope.launch {
            apiService.wsStatus.collect { status ->
                _uiState.update { it.copy(wsStatus = status) }
            }
        }

        viewModelScope.launch {
            apiService.pingLatencyMs.collect { latency ->
                _uiState.update { it.copy(pingLatencyMs = latency) }
            }
        }

        viewModelScope.launch {
            apiService.wsIncomingState.collect { liveState ->
                _uiState.update { current ->
                    current.copy(lampState = liveState)
                }
            }
        }

        viewModelScope.launch {
            preferencesRepository.recentHostsFlow.collect { hosts ->
                val combined = (listOf("192.168.4.1", "aurora.local") + hosts).distinct()
                _uiState.update { it.copy(recentHosts = combined) }
            }
        }

        viewModelScope.launch {
            brightnessDebounceFlow
                .debounce(100L)
                .distinctUntilChanged()
                .collect { targetBrightness ->
                    apiService.setBrightness(targetBrightness)
                }
        }

        viewModelScope.launch {
            colorDebounceFlow
                .debounce(80L)
                .distinctUntilChanged()
                .collect { targetColor ->
                    apiService.setColor(targetColor)
                }
        }

        viewModelScope.launch {
            speedDebounceFlow
                .debounce(100L)
                .distinctUntilChanged()
                .collect { targetSpeed ->
                    apiService.setSpeed(targetSpeed)
                }
        }

        viewModelScope.launch {
            val savedIp = preferencesRepository.savedDeviceIpFlow.firstOrNull()
            val targetIp = if (!savedIp.isNullOrBlank()) savedIp else "192.168.4.1"
            _uiState.update { it.copy(deviceIpInput = targetIp, isInitialized = true) }
            connectToDevice(targetIp, isAutoRestore = true)
        }

        startRealTimeWatchdog()
    }

    private fun startRealTimeWatchdog() {
        backgroundPollingJob?.cancel()
        backgroundPollingJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(1000)
                tickCount++
                // Live countdown ticking when lamp is off and auto-sleep is armed
                _uiState.update { current ->
                    val st = current.lampState
                    if (!st.power && st.autoSleepEnabled && st.autoSleepCountdownSec > 0) {
                        current.copy(lampState = st.copy(autoSleepCountdownSec = st.autoSleepCountdownSec - 1))
                    } else {
                        current
                    }
                }
                // Periodic telemetry synchronization
                if (tickCount % 3 == 0 && _uiState.value.isConnected) {
                    apiService.fetchState().onSuccess { freshState ->
                        _uiState.update { it.copy(lampState = freshState) }
                    }
                }
            }
        }
    }

    fun updateIpInput(newIp: String) {
        _uiState.update { it.copy(deviceIpInput = newIp, connectionError = null) }
    }

    fun selectTab(tab: AuroraTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == AuroraTab.SETTINGS && _uiState.value.isConnected) {
            refreshBattery()
        }
    }

    fun dismissToast() {
        _uiState.update { it.copy(statusToastMessage = null) }
    }

    fun connectToDevice(
        ipOverride: String? = null,
        isAutoRestore: Boolean = false
    ) {
        val rawTarget = (ipOverride ?: _uiState.value.deviceIpInput).trim()
        if (rawTarget.isBlank()) {
            _uiState.update {
                it.copy(
                    connectionError = "Enter 192.168.4.1 or aurora.local",
                    statusToastMessage = "Target IP address cannot be empty"
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConnecting = true,
                    deviceIpInput = rawTarget,
                    connectionError = null
                )
            }

            val pingResult = apiService.pingDeviceInfo(rawTarget)
            pingResult.fold(
                onSuccess = { info ->
                    val normalizedHost = apiService.configureEndpoint(rawTarget)
                    preferencesRepository.saveDeviceIp(rawTarget)

                    val initialState = apiService.fetchState().getOrDefault(LampState())
                    val initialBattery = apiService.fetchBattery().getOrDefault(BatteryInfo())

                    apiService.connectWebSocket(rawTarget)

                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isConnected = true,
                            activeHost = normalizedHost,
                            deviceInfo = info,
                            lampState = initialState,
                            batteryInfo = initialBattery,
                            connectionError = null,
                            statusToastMessage = if (isAutoRestore) {
                                "Synced with ${info.device}"
                            } else {
                                "Connected to ${info.device} (${info.firmware})"
                            }
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isConnected = false,
                            connectionError = "Unreachable at '$rawTarget' (${error.localizedMessage ?: "Timeout"}). Make sure you are connected to the 'Aurora-Setup' Wi-Fi.",
                            statusToastMessage = "Could not reach lamp at $rawTarget"
                        )
                    }
                }
            )
        }
    }

    fun togglePower() {
        val current = _uiState.value.lampState
        val nextPower = !current.power
        val nextMode = if (!nextPower) LampMode.OFF else if (current.mode == LampMode.OFF) LampMode.SOLID else current.mode
        val nextCountdown = if (!nextPower && current.autoSleepEnabled) current.autoSleepMinutes * 60 else -1
        val updated = current.copy(
            power = nextPower,
            mode = nextMode,
            autoSleepCountdownSec = nextCountdown
        )

        _uiState.update { it.copy(lampState = updated) }
        apiService.sendDirectWebSocketState(updated)

        viewModelScope.launch {
            apiService.setPower(nextPower)
        }
    }

    fun updateBrightness(newBrightness: Int) {
        val clamped = newBrightness.coerceIn(0, 255)
        val updated = _uiState.value.lampState.copy(
            brightness = clamped,
            power = if (clamped > 0) true else _uiState.value.lampState.power
        )
        _uiState.update { it.copy(lampState = updated) }

        // Low-latency direct WebSocket frame
        apiService.sendDirectWebSocketState(updated)
        brightnessDebounceFlow.tryEmit(clamped)
    }

    fun updateColor(newColor: RgbColor) {
        val updated = _uiState.value.lampState.copy(
            power = true,
            color = newColor,
            mode = LampMode.SOLID
        )
        _uiState.update { it.copy(lampState = updated) }

        // Low-latency direct WebSocket frame
        apiService.sendDirectWebSocketState(updated)
        colorDebounceFlow.tryEmit(newColor)
    }

    fun selectMode(mode: LampMode) {
        val nextPower = mode != LampMode.OFF
        val updated = _uiState.value.lampState.copy(
            power = nextPower,
            mode = mode
        )
        _uiState.update { it.copy(lampState = updated) }

        apiService.sendDirectWebSocketState(updated)
        viewModelScope.launch {
            apiService.setMode(mode)
        }
    }

    fun updateSpeed(newSpeed: Int) {
        val clamped = newSpeed.coerceIn(1, 100)
        val updated = _uiState.value.lampState.copy(speed = clamped)
        _uiState.update { it.copy(lampState = updated) }

        apiService.sendDirectWebSocketState(updated)
        speedDebounceFlow.tryEmit(clamped)
    }

    fun setKelvinTemperature(kelvin: Int) {
        val rgb = RgbColor.fromKelvin(kelvin)
        _uiState.update { it.copy(currentKelvin = kelvin) }
        updateColor(rgb)
    }

    fun applyScene(scene: LightingScene) {
        val targetState = scene.lampState
        _uiState.update {
            it.copy(
                lampState = targetState,
                statusToastMessage = "Activated Scene: ${scene.name}"
            )
        }

        apiService.sendDirectWebSocketState(targetState)
        viewModelScope.launch {
            apiService.setPower(targetState.power)
            apiService.setBrightness(targetState.brightness)
            apiService.setColor(targetState.color)
            apiService.setMode(targetState.mode)
            apiService.setSpeed(targetState.speed)
        }
    }

    fun saveCurrentAsScene(name: String, description: String, iconCategory: String) {
        val current = _uiState.value.lampState
        val newScene = LightingScene(
            id = "custom_${System.currentTimeMillis()}",
            name = name.ifBlank { "My Scene" },
            description = description.ifBlank { "Custom preset (${current.mode.displayName})" },
            lampState = current,
            iconCategory = iconCategory,
            isCustom = true
        )
        _uiState.update {
            it.copy(
                scenes = listOf(newScene) + it.scenes,
                statusToastMessage = "Saved custom scene: ${newScene.name}"
            )
        }
    }

    fun deleteCustomScene(sceneId: String) {
        _uiState.update {
            it.copy(scenes = it.scenes.filterNot { s -> s.id == sceneId })
        }
    }

    fun toggleSoundSync(enabled: Boolean) {
        _uiState.update {
            it.copy(
                soundSync = it.soundSync.copy(
                    isEnabled = enabled,
                    isListening = enabled
                ),
                statusToastMessage = if (enabled) "Sound-reactive halo sync active" else "Sound sync paused"
            )
        }

        soundSyncJob?.cancel()
        if (enabled) {
            soundSyncJob = viewModelScope.launch {
                var tick = 0
                while (isActive) {
                    delay(70)
                    tick++
                    // Rhythmic audio waveform modulation
                    val beat = ((sin(tick * 0.35) + 1.0) * 0.5).toFloat()
                    val simulatedDb = 35f + (beat * 45f)
                    _uiState.update {
                        it.copy(soundSync = it.soundSync.copy(currentDecibels = simulatedDb))
                    }

                    // Dynamically modulate lamp brightness in real time
                    val baseBri = 80
                    val reactiveBri = (baseBri + (beat * 175)).toInt().coerceIn(40, 255)
                    val syncedState = _uiState.value.lampState.copy(
                        power = true,
                        brightness = reactiveBri
                    )
                    apiService.sendDirectWebSocketState(syncedState)
                }
            }
        }
    }

    fun setSleepTimer(minutes: Int) {
        _uiState.update { state ->
            state.copy(
                lampState = state.lampState.copy(sleepTimerMinutes = minutes),
                statusToastMessage = if (minutes > 0) "Sleep timer set for $minutes minutes" else "Sleep timer disabled"
            )
        }
        viewModelScope.launch {
            apiService.setSleepTimer(minutes)
        }
    }

    fun setAutoSleep(enabled: Boolean, minutes: Int) {
        val clampedMins = minutes.coerceIn(1, 120)
        _uiState.update { state ->
            val updatedState = state.lampState.copy(
                autoSleepEnabled = enabled,
                autoSleepMinutes = clampedMins,
                autoSleepCountdownSec = if (enabled && !state.lampState.power) clampedMins * 60 else -1
            )
            state.copy(
                lampState = updatedState,
                statusToastMessage = if (enabled) "Auto-sleep set: $clampedMins min after turning off" else "Auto-sleep disabled"
            )
        }
        viewModelScope.launch {
            apiService.setAutoSleep(enabled, clampedMins)
        }
    }

    fun triggerDeepSleepNow() {
        _uiState.update { state ->
            state.copy(
                lampState = state.lampState.copy(
                    power = false,
                    mode = LampMode.OFF,
                    autoSleepCountdownSec = 0
                ),
                statusToastMessage = "ESP32-C3 entering Deep Sleep. Press physical button to wake."
            )
        }
        viewModelScope.launch {
            apiService.triggerDeepSleep()
        }
    }

    fun refreshBattery() {
        viewModelScope.launch {
            _uiState.update { it.copy(isPollingBattery = true) }
            apiService.fetchBattery().onSuccess { battery ->
                _uiState.update {
                    it.copy(batteryInfo = battery, isPollingBattery = false)
                }
            }.onFailure {
                _uiState.update { it.copy(isPollingBattery = false) }
            }
        }
    }

    fun checkFirmwareVersion() {
        val target = _uiState.value.deviceIpInput.ifBlank { "192.168.4.1" }
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingFirmware = true) }
            apiService.pingDeviceInfo(target).onSuccess { info ->
                _uiState.update {
                    it.copy(
                        deviceInfo = info,
                        isCheckingFirmware = false,
                        statusToastMessage = "Firmware: ${info.firmware} • ${info.chip}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCheckingFirmware = false,
                        statusToastMessage = "Firmware check failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun restartLamp() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusToastMessage = "Restarting lamp...") }
            apiService.restartLamp()
        }
    }

    fun factoryResetLamp() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusToastMessage = "Factory reset applied") }
            apiService.factoryReset()
            val freshState = apiService.fetchState().getOrDefault(LampState())
            _uiState.update { it.copy(lampState = freshState) }
        }
    }

    fun forgetDevice() {
        viewModelScope.launch {
            apiService.disconnectWebSocket()
            preferencesRepository.clearSavedDeviceIp()
            _uiState.update {
                it.copy(
                    isConnected = false,
                    activeHost = "",
                    activeTab = AuroraTab.HALO_DASHBOARD,
                    statusToastMessage = "Device forgotten"
                )
            }
        }
    }

    fun simulateHardwareEvent(eventType: String) {
        LocalEsp32FirmwareServer.triggerHardwareTouchAction(eventType)
    }

    fun clearLogs() {
        apiService.clearLogs()
    }

    override fun onCleared() {
        super.onCleared()
        soundSyncJob?.cancel()
        backgroundPollingJob?.cancel()
        apiService.disconnectWebSocket()
    }
}
