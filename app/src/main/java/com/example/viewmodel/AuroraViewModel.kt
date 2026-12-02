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
import com.example.model.WifiStatusInfo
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
    val wifiStatus: WifiStatusInfo = WifiStatusInfo(),
    val isSavingWifi: Boolean = false,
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

    private val intensityDebounceFlow = MutableSharedFlow<Int>(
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
                    current.copy(
                        lampState = liveState,
                        wifiStatus = WifiStatusInfo(
                            wifiMode = liveState.wifiMode,
                            apSsid = liveState.apSsid,
                            apIp = liveState.apIp,
                            staSsid = liveState.staSsid,
                            staConnected = liveState.staConnected,
                            staIp = liveState.staIp,
                            rssi = liveState.rssi
                        )
                    )
                }
            }
        }

        viewModelScope.launch {
            preferencesRepository.recentHostsFlow.collect { hosts ->
                val combined = (listOf("192.168.4.1", "aurora.local", "127.0.0.1:18080") + hosts).distinct()
                _uiState.update { it.copy(recentHosts = combined) }
            }
        }

        viewModelScope.launch {
            brightnessDebounceFlow
                .debounce(90L)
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
                .debounce(90L)
                .distinctUntilChanged()
                .collect { targetSpeed ->
                    apiService.setSpeed(targetSpeed)
                }
        }

        viewModelScope.launch {
            intensityDebounceFlow
                .debounce(90L)
                .distinctUntilChanged()
                .collect { targetIntensity ->
                    apiService.setIntensity(targetIntensity)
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
                        _uiState.update {
                            it.copy(
                                lampState = freshState,
                                wifiStatus = WifiStatusInfo(
                                    wifiMode = freshState.wifiMode,
                                    apSsid = freshState.apSsid,
                                    apIp = freshState.apIp,
                                    staSsid = freshState.staSsid,
                                    staConnected = freshState.staConnected,
                                    staIp = freshState.staIp,
                                    rssi = freshState.rssi
                                )
                            )
                        }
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
            refreshWifiStatus()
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
                    connectionError = "Enter 192.168.4.1, aurora.local, or lamp STA IP",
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
                    val initialWifi = apiService.fetchWifiStatus().getOrDefault(
                        WifiStatusInfo(
                            wifiMode = info.wifiMode,
                            apSsid = info.apSsid,
                            apIp = info.apIp,
                            staSsid = info.staSsid,
                            staConnected = info.staConnected,
                            staIp = info.staIp,
                            rssi = info.rssi
                        )
                    )

                    apiService.connectWebSocket(rawTarget)

                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isConnected = true,
                            activeHost = normalizedHost,
                            deviceInfo = info,
                            lampState = initialState,
                            batteryInfo = initialBattery,
                            wifiStatus = initialWifi,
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
                            connectionError = "Unreachable at '$rawTarget' (${error.localizedMessage ?: "Timeout"}). Connect to 'Aurora-Setup' AP or 'iAosmic' Wi-Fi.",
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

        apiService.sendDirectWebSocketState(updated)
        brightnessDebounceFlow.tryEmit(clamped)
    }

    fun updateColor(newColor: RgbColor) {
        val updated = _uiState.value.lampState.copy(
            power = true,
            nightlight = false,
            color = newColor,
            mode = LampMode.SOLID
        )
        _uiState.update { it.copy(lampState = updated) }

        apiService.sendDirectWebSocketState(updated)
        colorDebounceFlow.tryEmit(newColor)
    }

    fun selectMode(mode: LampMode) {
        val nextPower = mode != LampMode.OFF
        val updated = _uiState.value.lampState.copy(
            power = nextPower,
            nightlight = false,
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

    fun updateIntensity(newIntensity: Int) {
        val clamped = newIntensity.coerceIn(10, 100)
        val updated = _uiState.value.lampState.copy(intensity = clamped)
        _uiState.update { it.copy(lampState = updated) }

        apiService.sendDirectWebSocketState(updated)
        intensityDebounceFlow.tryEmit(clamped)
    }

    fun toggleDirection() {
        val nextReverse = !_uiState.value.lampState.reverse
        val updated = _uiState.value.lampState.copy(reverse = nextReverse)
        _uiState.update {
            it.copy(
                lampState = updated,
                statusToastMessage = if (nextReverse) "Halo orbit: Counter-Clockwise" else "Halo orbit: Clockwise"
            )
        }

        apiService.sendDirectWebSocketState(updated)
        viewModelScope.launch {
            apiService.setDirection(nextReverse)
        }
    }

    fun toggleNightlight() {
        val nextNight = !_uiState.value.lampState.nightlight
        val updated = if (nextNight) {
            _uiState.value.lampState.copy(
                power = true,
                nightlight = true,
                brightness = 64,
                color = RgbColor(255, 147, 41),
                mode = LampMode.BREATHE,
                speed = 25
            )
        } else {
            _uiState.value.lampState.copy(
                power = true,
                nightlight = false,
                brightness = 204,
                color = RgbColor(229, 184, 105),
                mode = LampMode.SOLID
            )
        }

        _uiState.update {
            it.copy(
                lampState = updated,
                statusToastMessage = if (nextNight) "2200K Nightlight mode enabled" else "Restored standard luminance"
            )
        }

        apiService.sendDirectWebSocketState(updated)
        viewModelScope.launch {
            apiService.setNightlight(nextNight)
        }
    }

    fun setKelvinTemperature(kelvin: Int) {
        val rgb = RgbColor.fromKelvin(kelvin)
        _uiState.update { it.copy(currentKelvin = kelvin) }
        updateColor(rgb)
    }

    fun applyScene(scene: LightingScene) {
        val targetState = scene.lampState.copy(
            wifiMode = _uiState.value.lampState.wifiMode,
            staSsid = _uiState.value.lampState.staSsid,
            staConnected = _uiState.value.lampState.staConnected,
            staIp = _uiState.value.lampState.staIp,
            apSsid = _uiState.value.lampState.apSsid,
            apIp = _uiState.value.lampState.apIp,
            rssi = _uiState.value.lampState.rssi
        )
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
            apiService.setIntensity(targetState.intensity)
            apiService.setDirection(targetState.reverse)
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
            it.copy(
                scenes = it.scenes.filterNot { s -> s.id == sceneId },
                statusToastMessage = "Removed custom scene"
            )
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
                    val sens = _uiState.value.soundSync.sensitivity.coerceIn(0.2f, 1.0f)
                    val beat = ((sin(tick * 0.35) + 1.0) * 0.5).toFloat()
                    val reactiveSpan = (beat * sens * 210f).toInt()
                    val simulatedDb = 32f + (beat * sens * 58f)
                    _uiState.update {
                        it.copy(soundSync = it.soundSync.copy(currentDecibels = simulatedDb))
                    }

                    val reactiveBri = (45 + reactiveSpan).coerceIn(30, 255)
                    val syncedState = _uiState.value.lampState.copy(
                        power = true,
                        brightness = reactiveBri
                    )
                    apiService.sendDirectWebSocketState(syncedState)
                }
            }
        }
    }

    fun updateSoundSyncSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.2f, 1.0f)
        _uiState.update {
            it.copy(soundSync = it.soundSync.copy(sensitivity = clamped))
        }
    }

    fun toggleSunriseAlarm(enabled: Boolean) {
        _uiState.update {
            val updated = it.sunriseAlarm.copy(isEnabled = enabled)
            it.copy(
                sunriseAlarm = updated,
                statusToastMessage = if (enabled) {
                    String.format(java.util.Locale.US, "Sunrise wake scheduled for %02d:%02d", updated.hour, updated.minute)
                } else {
                    "Sunrise wake alarm disabled"
                }
            )
        }
    }

    fun updateSunriseAlarmConfig(hour: Int, minute: Int, durationMinutes: Int) {
        _uiState.update {
            it.copy(
                sunriseAlarm = it.sunriseAlarm.copy(
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    durationMinutes = durationMinutes.coerceIn(5, 60)
                )
            )
        }
    }

    fun previewSunriseSimulation() {
        val dawnState = _uiState.value.lampState.copy(
            power = true,
            nightlight = false,
            mode = LampMode.SUNSET,
            color = RgbColor(255, 160, 75),
            brightness = 230,
            speed = 42,
            intensity = 90
        )
        _uiState.update {
            it.copy(
                lampState = dawnState,
                statusToastMessage = "Previewing Sunrise Horizon simulation"
            )
        }
        apiService.sendDirectWebSocketState(dawnState)
        viewModelScope.launch {
            apiService.setPower(true)
            apiService.setMode(LampMode.SUNSET)
            apiService.setBrightness(230)
            apiService.setSpeed(42)
        }
    }

    fun configureWifi(ssid: String, password: String) {
        val trimmedSsid = ssid.trim()
        if (trimmedSsid.isBlank()) {
            _uiState.update { it.copy(statusToastMessage = "STA SSID cannot be empty") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingWifi = true) }
            apiService.configureWifi(trimmedSsid, password).onSuccess {
                delay(400)
                val freshWifi = apiService.fetchWifiStatus().getOrNull()
                val freshState = apiService.fetchState().getOrNull()
                _uiState.update { current ->
                    current.copy(
                        isSavingWifi = false,
                        wifiStatus = freshWifi ?: current.wifiStatus.copy(staSsid = trimmedSsid),
                        lampState = freshState ?: current.lampState.copy(staSsid = trimmedSsid),
                        statusToastMessage = "Updated STA network: $trimmedSsid (AP Aurora-Setup stays active)"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingWifi = false,
                        statusToastMessage = "Wi-Fi update failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun refreshWifiStatus() {
        viewModelScope.launch {
            apiService.fetchWifiStatus().onSuccess { wifi ->
                _uiState.update { current ->
                    current.copy(
                        wifiStatus = wifi,
                        lampState = current.lampState.copy(
                            wifiMode = wifi.wifiMode,
                            apSsid = wifi.apSsid,
                            apIp = wifi.apIp,
                            staSsid = wifi.staSsid,
                            staConnected = wifi.staConnected,
                            staIp = wifi.staIp,
                            rssi = wifi.rssi
                        )
                    )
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
        val label = when (eventType) {
            "power" -> "Gesture 1x Tap: Toggle Power"
            "next_mode" -> "Gesture 2x Tap: Next Effect"
            "next_color" -> "Gesture 3x Tap: Next Color Preset"
            "nightlight" -> "Gesture 4x Tap: Nightlight Toggle"
            "toggle_timer" -> "Gesture 5x Tap: 30m Sleep Timer"
            "step_brightness" -> "Gesture Hold: Step Brightness"
            else -> "Hardware button triggered"
        }
        _uiState.update { it.copy(statusToastMessage = label) }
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
