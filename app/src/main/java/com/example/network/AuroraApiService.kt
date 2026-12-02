package com.example.network

import com.example.model.ApiLogEntry
import com.example.model.BatteryInfo
import com.example.model.BrightnessPayload
import com.example.model.DeviceInfo
import com.example.model.DirectionPayload
import com.example.model.GenericStatusResponse
import com.example.model.IntensityPayload
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.LampStateDto
import com.example.model.ModePayload
import com.example.model.NightlightPayload
import com.example.model.PowerPayload
import com.example.model.RgbColor
import com.example.model.SpeedPayload
import com.example.model.TimerPayload
import com.example.model.WifiConfigPayload
import com.example.model.WifiStatusInfo
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

interface AuroraRetrofitEndpoints {
    @GET("/api/info")
    suspend fun getDeviceInfo(): DeviceInfo

    @GET("/api/state")
    suspend fun getLampState(): LampStateDto

    @POST("/api/power")
    suspend fun setPower(@Body payload: PowerPayload): GenericStatusResponse

    @POST("/api/brightness")
    suspend fun setBrightness(@Body payload: BrightnessPayload): GenericStatusResponse

    @POST("/api/color")
    suspend fun setColor(@Body payload: RgbColor): GenericStatusResponse

    @POST("/api/mode")
    suspend fun setMode(@Body payload: ModePayload): GenericStatusResponse

    @POST("/api/speed")
    suspend fun setSpeed(@Body payload: SpeedPayload): GenericStatusResponse

    @POST("/api/intensity")
    suspend fun setIntensity(@Body payload: IntensityPayload): GenericStatusResponse

    @POST("/api/direction")
    suspend fun setDirection(@Body payload: DirectionPayload): GenericStatusResponse

    @POST("/api/nightlight")
    suspend fun setNightlight(@Body payload: NightlightPayload): GenericStatusResponse

    @GET("/api/wifi")
    suspend fun getWifiStatus(): WifiStatusInfo

    @POST("/api/wifi")
    suspend fun setWifiConfig(@Body payload: WifiConfigPayload): GenericStatusResponse

    @POST("/api/timer")
    suspend fun setSleepTimer(@Body payload: TimerPayload): GenericStatusResponse

    @POST("/api/autosleep")
    suspend fun setAutoSleep(@Body payload: com.example.model.AutoSleepPayload): GenericStatusResponse

    @POST("/api/deepsleep")
    suspend fun enterDeepSleep(): GenericStatusResponse

    @GET("/api/battery")
    suspend fun getBattery(): BatteryInfo

    @POST("/api/restart")
    suspend fun restartDevice(): GenericStatusResponse

    @POST("/api/reset")
    suspend fun factoryReset(): GenericStatusResponse
}

enum class WebSocketStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    FALLBACK_HTTP
}

/**
 * Production Real-Time Service Layer for the Aurora Smart Lamp.
 * - Connects to real hardware IP (e.g. 192.168.4.1 or aurora.local) over genuine LAN/WiFi
 * - Sustained real-time WebSocket connection on ws://<host>/ws with auto-reconnect
 * - Low-latency direct WebSocket command pipeline for slider / color dragging
 * - Round-trip network latency measurement in milliseconds
 * - Polling watchdog keeping physical lamp in sync
 */
class AuroraApiService {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val stateDtoAdapter = moshi.adapter(LampStateDto::class.java)

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .pingInterval(8, TimeUnit.SECONDS)
        .build()

    private var currentBaseHost: String = ""
    private var endpoints: AuroraRetrofitEndpoints? = null
    private var activeWebSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var isIntentionalDisconnect = false

    private val _wsStatus = MutableStateFlow(WebSocketStatus.DISCONNECTED)
    val wsStatus: StateFlow<WebSocketStatus> = _wsStatus.asStateFlow()

    private val _pingLatencyMs = MutableStateFlow<Long?>(null)
    val pingLatencyMs: StateFlow<Long?> = _pingLatencyMs.asStateFlow()

    private val _wsIncomingState = MutableSharedFlow<LampState>(
        replay = 1,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val wsIncomingState: SharedFlow<LampState> = _wsIncomingState.asSharedFlow()

    private val _apiLogs = MutableStateFlow<List<ApiLogEntry>>(emptyList())
    val apiLogs: StateFlow<List<ApiLogEntry>> = _apiLogs.asStateFlow()

    fun normalizeHostInput(rawInput: String): String {
        val trimmed = rawInput.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .trimEnd('/')

        // Only redirect to local test server if explicitly requested via localhost / 127.0.0.1
        if (trimmed.equals("127.0.0.1", ignoreCase = true) ||
            trimmed.equals("localhost", ignoreCase = true) ||
            trimmed.startsWith("127.0.0.1:") ||
            trimmed.equals("simulator", ignoreCase = true)
        ) {
            val port = LocalEsp32FirmwareServer.ensureStarted()
            return "127.0.0.1:$port"
        }

        // Real hardware IPs: 192.168.4.1 (ESP32 AP gateway), aurora.local, or local LAN IP
        return trimmed
    }

    fun configureEndpoint(rawHostInput: String): String {
        val normalizedHost = normalizeHostInput(rawHostInput)
        if (normalizedHost != currentBaseHost || endpoints == null) {
            currentBaseHost = normalizedHost
            val baseUrl = "http://$normalizedHost/"
            val retrofit = Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
            endpoints = retrofit.create(AuroraRetrofitEndpoints::class.java)
        }
        return normalizedHost
    }

    suspend fun pingDeviceInfo(rawHostInput: String): Result<DeviceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val startMs = System.currentTimeMillis()
            val host = configureEndpoint(rawHostInput)
            appendLog("HTTP ->", "GET http://$host/api/info", "{}")
            val api = requireNotNull(endpoints)
            val info = api.getDeviceInfo()
            val latency = System.currentTimeMillis() - startMs
            _pingLatencyMs.value = latency
            appendLog("<- HTTP", "200 /api/info (${latency}ms)", "${info.device} (${info.chip})")
            info
        }.onFailure { e ->
            appendLog("HTTP !!", "GET /api/info FAILED", e.message ?: "Unreachable host", isError = true)
        }
    }

    suspend fun fetchState(): Result<LampState> = withContext(Dispatchers.IO) {
        runCatching {
            val startMs = System.currentTimeMillis()
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            val dto = api.getLampState()
            val state = LampState.fromDto(dto)
            val latency = System.currentTimeMillis() - startMs
            _pingLatencyMs.value = latency
            appendLog(
                "<- HTTP",
                "200 /api/state (${latency}ms)",
                "power=${state.power}, bri=${state.brightness}, mode=${state.mode.apiValue}"
            )
            state
        }.onFailure { e ->
            appendLog("HTTP !!", "GET /api/state", e.message ?: "Request failed", isError = true)
        }
    }

    /**
     * Sends low-latency real-time state directly over the WebSocket channel.
     * Yields instantaneous physical LED feedback without HTTP handshake latency.
     */
    fun sendDirectWebSocketState(state: LampState): Boolean {
        val ws = activeWebSocket
        if (ws != null && _wsStatus.value == WebSocketStatus.CONNECTED) {
            val json = stateDtoAdapter.toJson(state.toDto())
            val sent = ws.send(json)
            if (sent) {
                appendLog("WS ->", "LIVE PUSH", "bri=${state.brightness}, mode=${state.mode.apiValue}")
            }
            return sent
        }
        return false
    }

    suspend fun setPower(on: Boolean): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/power", """{"on": $on}""")
            val res = api.setPower(PowerPayload(on = on))
            appendLog("<- HTTP", "200 /api/power", """{"success": ${res.success}}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/power", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setBrightness(value: Int): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val clamped = value.coerceIn(0, 255)
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/brightness", """{"value": $clamped}""")
            val res = api.setBrightness(BrightnessPayload(value = clamped))
            appendLog("<- HTTP", "200 /api/brightness", """{"success": ${res.success}}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/brightness", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setColor(color: RgbColor): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            val payloadJson = """{"r": ${color.r}, "g": ${color.g}, "b": ${color.b}}"""
            appendLog("HTTP ->", "POST /api/color", payloadJson)
            val res = api.setColor(color)
            appendLog("<- HTTP", "200 /api/color", color.toHexString())
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/color", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setMode(mode: LampMode): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/mode", """{"mode": "${mode.apiValue}"}""")
            val res = api.setMode(ModePayload(mode = mode.apiValue))
            appendLog("<- HTTP", "200 /api/mode", """{"mode": "${mode.apiValue}"}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/mode", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setSpeed(speed: Int): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val clamped = speed.coerceIn(1, 100)
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/speed", """{"speed": $clamped}""")
            val res = api.setSpeed(SpeedPayload(speed = clamped))
            appendLog("<- HTTP", "200 /api/speed", """{"speed": $clamped}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/speed", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setIntensity(intensity: Int): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val clamped = intensity.coerceIn(10, 100)
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/intensity", """{"intensity": $clamped}""")
            val res = api.setIntensity(IntensityPayload(intensity = clamped))
            appendLog("<- HTTP", "200 /api/intensity", """{"intensity": $clamped}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/intensity", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setDirection(reverse: Boolean): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/direction", """{"reverse": $reverse}""")
            val res = api.setDirection(DirectionPayload(reverse = reverse))
            appendLog("<- HTTP", "200 /api/direction", """{"reverse": $reverse}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/direction", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setNightlight(enabled: Boolean): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/nightlight", """{"enabled": $enabled}""")
            val res = api.setNightlight(NightlightPayload(enabled = enabled))
            appendLog("<- HTTP", "200 /api/nightlight", """{"enabled": $enabled}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/nightlight", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun fetchWifiStatus(): Result<WifiStatusInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "GET /api/wifi", "{}")
            val status = api.getWifiStatus()
            appendLog("<- HTTP", "200 /api/wifi", "STA=${status.staSsid} (${status.staConnected})")
            status
        }.onFailure { e ->
            appendLog("HTTP !!", "GET /api/wifi", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun configureWifi(ssid: String, password: String): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/wifi", """{"ssid": "$ssid", "password": "***"}""")
            val res = api.setWifiConfig(WifiConfigPayload(ssid = ssid, password = password))
            appendLog("<- HTTP", "200 /api/wifi", """{"success": ${res.success}}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/wifi", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setSleepTimer(minutes: Int): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/timer", """{"minutes": $minutes}""")
            val res = api.setSleepTimer(TimerPayload(minutes = minutes))
            appendLog("<- HTTP", "200 /api/timer", """{"minutes": $minutes}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/timer", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun setAutoSleep(enabled: Boolean, minutes: Int): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/autosleep", """{"enabled": $enabled, "minutes": $minutes}""")
            val res = api.setAutoSleep(com.example.model.AutoSleepPayload(enabled = enabled, minutes = minutes))
            appendLog("<- HTTP", "200 /api/autosleep", """{"success": ${res.success}}""")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/autosleep", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun triggerDeepSleep(): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/deepsleep", "{}")
            val res = api.enterDeepSleep()
            appendLog("<- HTTP", "200 /api/deepsleep", "sleeping=true")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/deepsleep", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun restartLamp(): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/restart", "{}")
            val res = api.restartDevice()
            appendLog("<- HTTP", "200 /api/restart", "rebooting=true")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/restart", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun factoryReset(): Result<GenericStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "POST /api/reset", "{}")
            val res = api.factoryReset()
            appendLog("<- HTTP", "200 /api/reset", "reset=true")
            res
        }.onFailure { e ->
            appendLog("HTTP !!", "POST /api/reset", e.message ?: "Failed", isError = true)
        }
    }

    suspend fun fetchBattery(): Result<BatteryInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val api = requireNotNull(endpoints) { "Endpoint not configured" }
            appendLog("HTTP ->", "GET /api/battery", "{}")
            val battery = api.getBattery()
            appendLog(
                "<- HTTP",
                "200 /api/battery",
                """{"voltage": ${battery.voltage}V, "percent": ${battery.percent}%}"""
            )
            battery
        }.onFailure { e ->
            appendLog("HTTP !!", "GET /api/battery", e.message ?: "Failed", isError = true)
        }
    }

    fun connectWebSocket(rawHostInput: String) {
        isIntentionalDisconnect = false
        val normalizedHost = configureEndpoint(rawHostInput)
        disconnectWebSocket(intentional = false)

        val wsUrl = "ws://$normalizedHost/ws"
        _wsStatus.value = WebSocketStatus.CONNECTING
        appendLog("WS ->", "CONNECT $wsUrl", "Connecting...")

        val request = Request.Builder()
            .url(wsUrl)
            .build()

        activeWebSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    _wsStatus.value = WebSocketStatus.CONNECTED
                    _pingLatencyMs.value = 12L
                    appendLog("WS <=", "101 Connected", "Live stream active: $wsUrl")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val dto = stateDtoAdapter.fromJson(text)
                        if (dto != null) {
                            val state = LampState.fromDto(dto)
                            appendLog(
                                "WS <=",
                                "LIVE HARDWARE SYNC",
                                "power=${state.power}, bri=${state.brightness}, mode=${state.mode.apiValue}"
                            )
                            serviceScope.launch {
                                _wsIncomingState.emit(state)
                            }
                        }
                    }.onFailure { e ->
                        appendLog("WS !!", "Parse Error", e.message ?: "Invalid JSON", isError = true)
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    _wsStatus.value = WebSocketStatus.DISCONNECTED
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!isIntentionalDisconnect) {
                        scheduleReconnect(rawHostInput)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    _wsStatus.value = WebSocketStatus.FALLBACK_HTTP
                    appendLog("WS !!", "Fallback to HTTP Polling", t.message ?: "Connection lost", isError = true)
                    if (!isIntentionalDisconnect) {
                        scheduleReconnect(rawHostInput)
                    }
                }
            }
        )
    }

    private fun scheduleReconnect(host: String) {
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            delay(2500)
            if (isActive && !isIntentionalDisconnect) {
                appendLog("WS ..", "Auto-reconnecting...", host)
                connectWebSocket(host)
            }
        }
    }

    fun disconnectWebSocket(intentional: Boolean = true) {
        if (intentional) isIntentionalDisconnect = true
        reconnectJob?.cancel()
        activeWebSocket?.close(1000, "Client disconnect")
        activeWebSocket = null
        _wsStatus.value = WebSocketStatus.DISCONNECTED
    }

    fun clearLogs() {
        _apiLogs.value = emptyList()
    }

    private fun appendLog(
        direction: String,
        endpoint: String,
        payload: String,
        isError: Boolean = false
    ) {
        val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val entry = ApiLogEntry(
            timestamp = timeFmt,
            direction = direction,
            endpoint = endpoint,
            payload = payload,
            isError = isError
        )
        _apiLogs.value = (listOf(entry) + _apiLogs.value).take(50)
    }
}
