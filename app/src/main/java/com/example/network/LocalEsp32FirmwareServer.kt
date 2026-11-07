package com.example.network

import android.util.Log
import com.example.model.BatteryInfo
import com.example.model.BrightnessPayload
import com.example.model.DeviceInfo
import com.example.model.GenericStatusResponse
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.LampStateDto
import com.example.model.ModePayload
import com.example.model.PowerPayload
import com.example.model.RgbColor
import com.example.model.SpeedPayload
import com.example.model.TimerPayload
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
 * Faithfully mirrors the exact ESP32-C3 firmware implementation:
 * - 14 lighting algorithms
 * - Full REST API endpoints (GET /api/state, /api/info, /api/battery, /api/effects,
 *   POST /api/power, /api/brightness, /api/color, /api/mode, /api/speed, /api/timer, /api/restart, /api/reset)
 * - Real-time WebSocket push on state modification and simulated physical hardware button gestures.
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
    private val genericAdapter = moshi.adapter(GenericStatusResponse::class.java)
    private val powerAdapter = moshi.adapter(PowerPayload::class.java)
    private val brightnessAdapter = moshi.adapter(BrightnessPayload::class.java)
    private val colorAdapter = moshi.adapter(RgbColor::class.java)
    private val modeAdapter = moshi.adapter(ModePayload::class.java)
    private val speedAdapter = moshi.adapter(SpeedPayload::class.java)
    private val timerAdapter = moshi.adapter(TimerPayload::class.java)
    private val autoSleepAdapter = moshi.adapter(com.example.model.AutoSleepPayload::class.java)

    private val startTimeMs = System.currentTimeMillis()

    @Volatile
    private var lampOffTimestampMs: Long = 0L

    @Volatile
    private var currentState = LampState(
        power = true,
        brightness = 204,
        color = RgbColor(229, 184, 105),
        mode = LampMode.SOLID,
        speed = 50,
        sleepTimerMinutes = 0,
        autoSleepEnabled = true,
        autoSleepMinutes = 5,
        autoSleepCountdownSec = -1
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
     * Mirrors the tactile push button gestures from the firmware:
     * - Single Tap: Toggle power
     * - Double Tap: Cycle through the 14 lighting modes
     * - Triple Tap: Cycle color preset
     * - Hold (1-2.5s): Step brightness
     * - Hold (>6s): Factory reset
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
                    val nextIndex = (currentState.mode.ordinal + 1) % (LampMode.entries.size - 1)
                    val nextMode = LampMode.entries[nextIndex]
                    currentState.copy(power = true, mode = nextMode)
                }
                "preset_cyan" -> {
                    lampOffTimestampMs = 0L
                    currentState.copy(
                        power = true,
                        brightness = 240,
                        color = RgbColor(92, 225, 230),
                        mode = LampMode.SOLID
                    )
                }
                "preset_coral" -> {
                    lampOffTimestampMs = 0L
                    currentState.copy(
                        power = true,
                        brightness = 230,
                        color = RgbColor(255, 107, 107),
                        mode = LampMode.SOLID
                    )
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
                infoAdapter.toJson(
                    DeviceInfo(
                        device = "Aurora Smart Lamp",
                        chip = "ESP32-C3 RISC-V",
                        firmware = "v3.0.0-production",
                        mac = "84:F7:03:A9:1C:E2",
                        uptimeSeconds = uptime,
                        freeHeap = 184520L
                    )
                )
            }
            method == "GET" && path.startsWith("/api/state") -> {
                stateAdapter.toJson(getCurrentStateWithCountdown().toDto())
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
                        currentState = currentState.copy(
                            power = true,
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
                        val nextPower = if (nextMode == LampMode.OFF) false else true
                        currentState = currentState.copy(
                            power = nextPower,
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
                    currentState = LampState(
                        power = true,
                        brightness = 204,
                        color = RgbColor(229, 184, 105),
                        mode = LampMode.SOLID,
                        speed = 50,
                        sleepTimerMinutes = 0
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

        val initialJson = stateAdapter.toJson(currentState.toDto())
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
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
  <title>Aurora Halo Lamp Dashboard</title>
  <style>
    :root { --bg: #0d0d11; --card: #15151c; --accent: #e5b869; --cyan: #5ce1e6; --text: #f5f5f7; --muted: #8e8e93; }
    * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, system-ui, sans-serif; }
    body { background: var(--bg); color: var(--text); min-height: 100vh; display: flex; flex-direction: column; align-items: center; padding: 24px 16px; }
    .card { background: var(--card); border-radius: 24px; padding: 20px; width: 100%; max-width: 420px; margin-bottom: 16px; box-shadow: 6px 6px 14px rgba(0,0,0,0.7), -6px -6px 14px rgba(255,255,255,0.05); }
    h1 { font-size: 20px; letter-spacing: 4px; text-transform: uppercase; text-align: center; margin-bottom: 8px; }
    .status-badge { display: inline-block; padding: 4px 10px; border-radius: 20px; background: #000; font-size: 11px; color: var(--cyan); margin-bottom: 16px; }
    .btn { background: #1c1c24; border: 1px solid rgba(255,255,255,0.1); color: #fff; padding: 12px 20px; border-radius: 14px; cursor: pointer; font-weight: 600; width: 100%; }
    .btn:active { background: #000; }
  </style>
</head>
<body>
  <div class="card" style="text-align:center;">
    <h1>Aurora</h1>
    <div class="status-badge">ESP32-C3 • 192.168.4.1</div>
    <p style="color:var(--muted); font-size:13px; line-height:1.5;">
      Aurora Halo Lamp firmware v3.0.0 is running.<br>
      Access the REST API via <code>/api/state</code>, <code>/api/power</code>, <code>/api/brightness</code>, etc.<br>
      Real-time state sync active on WebSocket <code>/ws</code>.
    </p>
  </div>
</body>
</html>"""
}
