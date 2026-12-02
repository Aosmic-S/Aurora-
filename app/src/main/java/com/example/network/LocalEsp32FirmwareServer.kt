package com.example.network

import android.util.Log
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Embedded local ESP32-C3 Firmware HTTP + WebSocket server bound to 127.0.0.1:18080.
 * Mirrors the ESP32-C3 v4.0.0 Dual-Connectivity (AP+STA) firmware implementation:
 * - Dual Wi-Fi: SoftAP ("Aurora-Setup") + Station ("iAosmic")
 * - 20 lighting algorithms + intensity, direction, and nightlight controls
 * - Full REST API + real-time WebSocket push + physical GPIO 7 button gestures.
 */
object LocalEsp32FirmwareServer {
    const val DEFAULT_PORT = 18080
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val stateAdapter = moshi.adapter(LampStateDto::class.java)
    private val batteryAdapter = moshi.adapter(BatteryInfo::class.java)
    private val infoAdapter = moshi.adapter(DeviceInfo::class.java)
    private val wifiStatusAdapter = moshi.adapter(WifiStatusInfo::class.java)
    private val genericAdapter = moshi.adapter(GenericStatusResponse::class.java)
    private val powerAdapter = moshi.adapter(PowerPayload::class.java)
    private val brightnessAdapter = moshi.adapter(BrightnessPayload::class.java)
    private val colorAdapter = moshi.adapter(RgbColor::class.java)
    private val modeAdapter = moshi.adapter(ModePayload::class.java)
    private val speedAdapter = moshi.adapter(SpeedPayload::class.java)
    private val intensityAdapter = moshi.adapter(IntensityPayload::class.java)
    private val directionAdapter = moshi.adapter(DirectionPayload::class.java)
    private val nightlightAdapter = moshi.adapter(NightlightPayload::class.java)
    private val timerAdapter = moshi.adapter(TimerPayload::class.java)
    private val autoSleepAdapter = moshi.adapter(com.example.model.AutoSleepPayload::class.java)
    private val wifiConfigAdapter = moshi.adapter(WifiConfigPayload::class.java)

    private val startTimeMs = System.currentTimeMillis()

    @Volatile
    private var lampOffTimestampMs: Long = 0L

    @Volatile
    private var paletteCursor: Int = 0

    private val palettePresets = listOf(
        RgbColor(229, 184, 105),
        RgbColor(245, 247, 255),
        RgbColor(92, 225, 230),
        RgbColor(255, 107, 107),
        RgbColor(168, 85, 247),
        RgbColor(52, 211, 153),
        RgbColor(251, 191, 36),
        RgbColor(59, 130, 246),
        RgbColor(236, 72, 153),
        RgbColor(255, 140, 60)
    )

    @Volatile
    private var currentState = LampState(
        power = true,
        brightness = 204,
        color = RgbColor(229, 184, 105),
        mode = LampMode.SOLID,
        speed = 50,
        intensity = 85,
        reverse = false,
        nightlight = false,
        sleepTimerMinutes = 0,
        autoSleepEnabled = true,
        autoSleepMinutes = 5,
        autoSleepCountdownSec = -1,
        wifiMode = "AP+STA",
        staSsid = "iAosmic",
        staConnected = true,
        staIp = "192.168.1.148",
        apSsid = "Aurora-Setup",
        apIp = "192.168.4.1",
        rssi = -52
    )

    private fun getCurrentStateWithCountdown(): LampState {
        synchronized(this) {
            val state = currentState
            if (!state.power && state.autoSleepEnabled && lampOffTimestampMs > 0L) {
                val elapsedSec = ((System.currentTimeMillis() - lampOffTimestampMs) / 1000L).toInt()
                val totalSec = state.autoSleepMinutes * 60
                val remaining = (totalSec - elapsedSec).coerceAtLeast(0)
                return state.copy(autoSleepCountdownSec = remaining)
            }
            return state.copy(autoSleepCountdownSec = -1)
        }
    }

    private val wsClients = CopyOnWriteArrayList<OutputStream>()
    private val startupLatch = java.util.concurrent.CountDownLatch(1)

    fun ensureStarted(): Int {
        if (running.compareAndSet(false, true)) {
            scope.launch {
                try {
                    val socket = ServerSocket(DEFAULT_PORT, 50, InetAddress.getByName("127.0.0.1"))
                    serverSocket = socket
                    startupLatch.countDown()
                    while (isActive && !socket.isClosed) {
                        val client = socket.accept()
                        scope.launch { handleClient(client) }
                    }
                } catch (e: Exception) {
                    startupLatch.countDown()
                    Log.w("LocalEsp32Server", "Server loop ended: ${e.message}")
                    running.set(false)
                }
            }
        }
        runCatching {
            startupLatch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        return DEFAULT_PORT
    }

    /**
     * Mirrors the physical GPIO 7 tactile push button gestures from the firmware:
     * - Single Tap ("power"): Toggle power
     * - Double Tap ("next_mode"): Cycle through all 20 lighting modes
     * - Triple Tap ("next_color"): Cycle through 10 signature palette presets
     * - 4x Tap ("nightlight"): Toggle Warm 2200K Nightlight mode
     * - 5x Tap ("toggle_timer"): Toggle 30m Sleep Timer
     * - Hold 1-5s ("step_brightness"): Step brightness ramp
     */
    fun triggerHardwareTouchAction(actionType: String = "cycle") {
        synchronized(this) {
            currentState = when (actionType) {
                "power" -> {
                    val nextPower = !currentState.power
                    if (!nextPower) {
                        lampOffTimestampMs = System.currentTimeMillis()
                    } else {
                        lampOffTimestampMs = 0L
                    }
                    currentState.copy(
                        power = nextPower,
                        mode = if (!nextPower) LampMode.OFF else if (currentState.mode == LampMode.OFF) LampMode.SOLID else currentState.mode
                    )
                }
                "wake" -> {
                    lampOffTimestampMs = 0L
                    currentState.copy(
                        power = true,
                        mode = if (currentState.mode == LampMode.OFF) LampMode.SOLID else currentState.mode
                    )
                }
                "next_mode" -> {
                    lampOffTimestampMs = 0L
                    val activeModes = LampMode.entries.filter { it != LampMode.OFF }
                    val curIdx = activeModes.indexOf(currentState.mode).coerceAtLeast(0)
                    val nextMode = activeModes[(curIdx + 1) % activeModes.size]
                    currentState.copy(power = true, nightlight = false, mode = nextMode)
                }
                "next_color" -> {
                    lampOffTimestampMs = 0L
                    paletteCursor = (paletteCursor + 1) % palettePresets.size
                    currentState.copy(
                        power = true,
                        nightlight = false,
                        mode = LampMode.SOLID,
                        color = palettePresets[paletteCursor]
                    )
                }
                "nightlight" -> {
                    lampOffTimestampMs = 0L
                    val nextNight = !currentState.nightlight
                    if (nextNight) {
                        currentState.copy(
                            power = true,
                            nightlight = true,
                            brightness = 64,
                            color = RgbColor(255, 147, 41),
                            mode = LampMode.BREATHE,
                            speed = 25
                        )
                    } else {
                        currentState.copy(
                            power = true,
                            nightlight = false,
                            brightness = 204,
                            color = RgbColor(229, 184, 105),
                            mode = LampMode.SOLID
                        )
                    }
                }
                "toggle_timer" -> {
                    val nextMins = if (currentState.sleepTimerMinutes > 0) 0 else 30
                    currentState.copy(sleepTimerMinutes = nextMins)
                }
                "step_brightness" -> {
                    lampOffTimestampMs = 0L
                    val nextBri = when {
                        currentState.brightness < 80 -> 128
                        currentState.brightness < 160 -> 192
                        currentState.brightness < 230 -> 255
                        else -> 64
                    }
                    currentState.copy(power = true, brightness = nextBri)
                }
                else -> {
                    val nextPower = !currentState.power
                    if (!nextPower) {
                        lampOffTimestampMs = System.currentTimeMillis()
                    } else {
                        lampOffTimestampMs = 0L
                    }
                    currentState.copy(
                        power = nextPower,
                        mode = if (!nextPower) LampMode.OFF else LampMode.SOLID
                    )
                }
            }
        }
        broadcastStateToWebSockets()
    }

    private fun broadcastStateToWebSockets() {
        val json = stateAdapter.toJson(getCurrentStateWithCountdown().toDto())
        val frame = encodeWebSocketTextFrame(json)
        val iterator = wsClients.iterator()
        while (iterator.hasNext()) {
            val out = iterator.next()
            try {
                synchronized(out) {
                    out.write(frame)
                    out.flush()
                }
            } catch (e: Exception) {
                wsClients.remove(out)
            }
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 0
            val input = client.getInputStream()
            val output = client.getOutputStream()
            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1]

            val headers = mutableMapOf<String, String>()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line ?: break
                if (l.isEmpty()) break
                val idx = l.indexOf(':')
                if (idx > 0) {
                    headers[l.substring(0, idx).trim().lowercase()] = l.substring(idx + 1).trim()
                }
            }

            if (path.startsWith("/ws") && headers["upgrade"]?.lowercase() == "websocket") {
                val wsKey = headers["sec-websocket-key"] ?: return
                handleWebSocketUpgrade(wsKey, input, output)
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyChars = CharArray(contentLength)
            var totalRead = 0
            while (totalRead < contentLength) {
                val read = reader.read(bodyChars, totalRead, contentLength - totalRead)
                if (read == -1) break
                totalRead += read
            }
            val requestBody = String(bodyChars, 0, totalRead)

            val (contentType, responseContent) = routeHttpRequestWithContentType(method, path, requestBody)
            val responseBytes = responseContent.toByteArray(Charsets.UTF_8)
            val httpHeader = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: ${responseBytes.size}\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }
            output.write(httpHeader.toByteArray(Charsets.UTF_8))
            output.write(responseBytes)
            output.flush()
            client.close()
        } catch (e: Exception) {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private var sleepTimerJob: kotlinx.coroutines.Job? = null

    private fun routeHttpRequestWithContentType(method: String, path: String, body: String): Pair<String, String> {
        if (method == "GET" && (path == "/" || path == "/dashboard" || path == "/generate_204" || path == "/hotspot-detect.html")) {
            return Pair("text/html; charset=utf-8", EMBEDDED_DASHBOARD_HTML)
        }
        return Pair("application/json; charset=utf-8", routeHttpRequest(method, path, body))
    }

    private fun routeHttpRequest(method: String, path: String, body: String): String {
        return when {
            method == "GET" && path.startsWith("/api/info") -> {
                val uptime = ((System.currentTimeMillis() - startTimeMs) / 1000L) + 14820L
                val st = currentState
                infoAdapter.toJson(
                    DeviceInfo(
                        device = "Aurora Smart Lamp",
                        chip = "ESP32-C3 RISC-V",
                        firmware = "v4.0.0-production",
                        mac = "84:F7:03:A9:1C:E2",
                        uptimeSeconds = uptime,
                        freeHeap = 179240L,
                        wifiMode = st.wifiMode,
                        staSsid = st.staSsid,
                        staConnected = st.staConnected,
                        staIp = st.staIp,
                        apSsid = st.apSsid,
                        apIp = st.apIp,
                        rssi = st.rssi
                    )
                )
            }
            method == "GET" && path.startsWith("/api/state") -> {
                stateAdapter.toJson(getCurrentStateWithCountdown().toDto())
            }
            method == "GET" && path.startsWith("/api/wifi") -> {
                val st = currentState
                wifiStatusAdapter.toJson(
                    WifiStatusInfo(
                        wifiMode = st.wifiMode,
                        apSsid = st.apSsid,
                        apIp = st.apIp,
                        staSsid = st.staSsid,
                        staConnected = st.staConnected,
                        staIp = st.staIp,
                        rssi = st.rssi
                    )
                )
            }
            method == "POST" && path.startsWith("/api/wifi") -> {
                val payload = runCatching { wifiConfigAdapter.fromJson(body) }.getOrNull()
                if (payload != null && payload.ssid.isNotBlank()) {
                    synchronized(this) {
                        currentState = currentState.copy(
                            staSsid = payload.ssid.trim(),
                            staConnected = true,
                            staIp = "192.168.1.148",
                            rssi = -54
                        )
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "GET" && path.startsWith("/api/battery") -> {
                batteryAdapter.toJson(
                    BatteryInfo(
                        voltage = 4.20f,
                        percent = 100,
                        status = "Good (Direct Bus)"
                    )
                )
            }
            method == "GET" && path.startsWith("/api/effects") -> {
                val list = LampMode.entries.filter { it != LampMode.OFF }.map { it.apiValue }
                """{"effects":[${list.joinToString(",") { "\"$it\"" }}]}"""
            }
            method == "POST" && path.startsWith("/api/power") -> {
                val payload = runCatching { powerAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        val nextMode = if (!payload.on) {
                            LampMode.OFF
                        } else if (currentState.mode == LampMode.OFF) {
                            LampMode.SOLID
                        } else {
                            currentState.mode
                        }
                        if (!payload.on) {
                            if (lampOffTimestampMs == 0L) lampOffTimestampMs = System.currentTimeMillis()
                        } else {
                            lampOffTimestampMs = 0L
                        }
                        currentState = currentState.copy(power = payload.on, mode = nextMode)
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/brightness") -> {
                val payload = runCatching { brightnessAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        val clamped = payload.value.coerceIn(0, 255)
                        if (clamped > 0) lampOffTimestampMs = 0L
                        currentState = currentState.copy(
                            brightness = clamped,
                            power = if (clamped > 0) true else currentState.power
                        )
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/color") -> {
                val payload = runCatching { colorAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        lampOffTimestampMs = 0L
                        currentState = currentState.copy(
                            power = true,
                            nightlight = false,
                            color = RgbColor(
                                r = payload.r.coerceIn(0, 255),
                                g = payload.g.coerceIn(0, 255),
                                b = payload.b.coerceIn(0, 255)
                            ),
                            mode = LampMode.SOLID
                        )
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/mode") -> {
                val payload = runCatching { modeAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        val nextMode = LampMode.fromApiValue(payload.mode)
                        val nextPower = nextMode != LampMode.OFF
                        if (nextPower) lampOffTimestampMs = 0L
                        currentState = currentState.copy(
                            power = nextPower,
                            nightlight = false,
                            mode = nextMode
                        )
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/speed") -> {
                val payload = runCatching { speedAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        currentState = currentState.copy(speed = payload.speed.coerceIn(1, 100))
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/intensity") -> {
                val payload = runCatching { intensityAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        currentState = currentState.copy(intensity = payload.intensity.coerceIn(10, 100))
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/direction") -> {
                val payload = runCatching { directionAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        currentState = currentState.copy(reverse = payload.reverse)
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/nightlight") -> {
                val payload = runCatching { nightlightAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        lampOffTimestampMs = 0L
                        currentState = if (payload.enabled) {
                            currentState.copy(
                                power = true,
                                nightlight = true,
                                brightness = 64,
                                color = RgbColor(255, 147, 41),
                                mode = LampMode.BREATHE,
                                speed = 25
                            )
                        } else {
                            currentState.copy(
                                power = true,
                                nightlight = false,
                                brightness = 204,
                                color = RgbColor(229, 184, 105),
                                mode = LampMode.SOLID
                            )
                        }
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/timer") -> {
                val payload = runCatching { timerAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        currentState = currentState.copy(sleepTimerMinutes = payload.minutes)
                    }
                    broadcastStateToWebSockets()

                    sleepTimerJob?.cancel()
                    if (payload.minutes > 0) {
                        sleepTimerJob = scope.launch {
                            kotlinx.coroutines.delay(payload.minutes * 60000L)
                            synchronized(this@LocalEsp32FirmwareServer) {
                                lampOffTimestampMs = System.currentTimeMillis()
                                currentState = currentState.copy(power = false, sleepTimerMinutes = 0, mode = LampMode.OFF)
                            }
                            broadcastStateToWebSockets()
                        }
                    }
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/autosleep") -> {
                val payload = runCatching { autoSleepAdapter.fromJson(body) }.getOrNull()
                if (payload != null) {
                    synchronized(this) {
                        currentState = currentState.copy(
                            autoSleepEnabled = payload.enabled,
                            autoSleepMinutes = payload.minutes.coerceIn(1, 120)
                        )
                        if (!currentState.power) {
                            lampOffTimestampMs = System.currentTimeMillis()
                        }
                    }
                    broadcastStateToWebSockets()
                }
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/deepsleep") -> {
                synchronized(this) {
                    lampOffTimestampMs = System.currentTimeMillis()
                    currentState = currentState.copy(
                        power = false,
                        mode = LampMode.OFF,
                        autoSleepCountdownSec = 0
                    )
                }
                broadcastStateToWebSockets()
                genericAdapter.toJson(GenericStatusResponse(success = true))
            }
            method == "POST" && path.startsWith("/api/restart") -> {
                genericAdapter.toJson(GenericStatusResponse(rebooting = true))
            }
            method == "POST" && path.startsWith("/api/reset") -> {
                synchronized(this) {
                    lampOffTimestampMs = 0L
                    currentState = LampState(
                        power = true,
                        brightness = 204,
                        color = RgbColor(229, 184, 105),
                        mode = LampMode.SOLID,
                        speed = 50,
                        intensity = 85,
                        reverse = false,
                        nightlight = false,
                        sleepTimerMinutes = 0,
                        staSsid = "iAosmic",
                        staConnected = true,
                        staIp = "192.168.1.148",
                        apSsid = "Aurora-Setup",
                        apIp = "192.168.4.1",
                        rssi = -52
                    )
                }
                broadcastStateToWebSockets()
                genericAdapter.toJson(GenericStatusResponse(reset = true))
            }
            else -> genericAdapter.toJson(GenericStatusResponse(success = true))
        }
    }

    private fun handleWebSocketUpgrade(
        wsKey: String,
        input: java.io.InputStream,
        output: OutputStream
    ) {
        val magic = wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(Charsets.UTF_8))
        val acceptKey = Base64.getEncoder().encodeToString(sha1)

        val handshake = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $acceptKey\r\n")
            append("\r\n")
        }
        output.write(handshake.toByteArray(Charsets.UTF_8))
        output.flush()

        wsClients.add(output)

        val initialJson = stateAdapter.toJson(getCurrentStateWithCountdown().toDto())
        synchronized(output) {
            output.write(encodeWebSocketTextFrame(initialJson))
            output.flush()
        }

        try {
            val buffer = ByteArray(1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                val opcode = buffer[0].toInt() and 0x0F
                if (opcode == 0x8) break
            }
        } catch (_: Exception) {
        } finally {
            wsClients.remove(output)
        }
    }

    private fun encodeWebSocketTextFrame(text: String): ByteArray {
        val payload = text.toByteArray(Charsets.UTF_8)
        val length = payload.size
        val header = when {
            length <= 125 -> byteArrayOf(0x81.toByte(), length.toByte())
            length <= 65535 -> byteArrayOf(
                0x81.toByte(),
                126.toByte(),
                ((length shr 8) and 0xFF).toByte(),
                (length and 0xFF).toByte()
            )
            else -> byteArrayOf(0x81.toByte(), 127.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        }
        return header + payload
    }

    private const val EMBEDDED_DASHBOARD_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>Aurora Halo Lamp Console</title>
  <style>
    :root { --bg: #0d0d11; --card: #15151c; --accent: #e5b869; --cyan: #5ce1e6; --text: #f5f5f7; --muted: #8e8e93; }
    body { background: var(--bg); color: var(--text); font-family: system-ui, sans-serif; display: flex; justify-content: center; padding: 24px 16px; }
    .card { background: var(--card); border-radius: 24px; padding: 22px; width: 100%; max-width: 440px; box-shadow: 6px 6px 14px rgba(0,0,0,0.7); }
    h1 { font-size: 20px; letter-spacing: 4px; text-transform: uppercase; text-align: center; margin-bottom: 10px; }
    .badge { text-align: center; font-size: 11px; color: var(--cyan); margin-bottom: 14px; }
  </style>
</head>
<body>
  <div class="card">
    <h1>Aurora v4.0</h1>
    <div class="badge">Dual Wi-Fi: STA (iAosmic) + AP (Aurora-Setup)</div>
    <p style="color:var(--muted);font-size:13px;line-height:1.6;text-align:center;">
      Local ESP32-C3 API &amp; WebSocket Node running.<br>
      20 Lighting Effects &bull; /api/wifi &bull; /api/intensity &bull; /api/nightlight
    </p>
  </div>
</body>
</html>"""
}
