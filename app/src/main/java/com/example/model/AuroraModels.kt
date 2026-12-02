package com.example.model

import androidx.compose.ui.graphics.Color
import com.squareup.moshi.Json
import kotlin.math.ln

data class RgbColor(
    @Json(name = "r") val r: Int = 229,
    @Json(name = "g") val g: Int = 184,
    @Json(name = "b") val b: Int = 105
) {
    fun toComposeColor(): Color = Color(
        red = r.coerceIn(0, 255) / 255f,
        green = g.coerceIn(0, 255) / 255f,
        blue = b.coerceIn(0, 255) / 255f
    )

    fun toHexString(): String = String.format(
        "#%02X%02X%02X",
        r.coerceIn(0, 255),
        g.coerceIn(0, 255),
        b.coerceIn(0, 255)
    )

    companion object {
        /**
         * Converts color temperature in Kelvin (2000K to 6500K) to accurate RGB using Tanner Helland algorithm.
         */
        fun fromKelvin(kelvin: Int): RgbColor {
            val temp = kelvin.coerceIn(2000, 6500) / 100.0

            val red = if (temp <= 66) {
                255
            } else {
                val r = 329.698727446 * Math.pow(temp - 60, -0.1332047592)
                r.toInt().coerceIn(0, 255)
            }

            val green = if (temp <= 66) {
                val g = 99.4708025861 * ln(temp) - 161.1195681661
                g.toInt().coerceIn(0, 255)
            } else {
                val g = 288.1221695283 * Math.pow(temp - 60, -0.0755148492)
                g.toInt().coerceIn(0, 255)
            }

            val blue = if (temp >= 66) {
                255
            } else if (temp <= 19) {
                0
            } else {
                val b = 138.5177312231 * ln(temp - 10) - 305.0447927307
                b.toInt().coerceIn(0, 255)
            }

            return RgbColor(red, green, blue)
        }
    }
}

enum class EffectCategory(val label: String) {
    ALL("All"),
    AMBIENT("Ambient"),
    KINETIC("Kinetic"),
    COSMIC("Cosmic")
}

/**
 * 20 Lighting Algorithm Modes matching the Aurora ESP32-C3 Firmware v4.0:
 * Solid, Rainbow, Aurora, Breathe, Candle, Cycle, Wave, Comet, Sparkle, Ember,
 * Ocean, Sunset, Theater, Pulse, Plasma, Meteor, Fireworks, Bipolar, Pendulum, NeonScan
 */
enum class LampMode(
    val apiValue: String,
    val displayName: String,
    val category: EffectCategory
) {
    SOLID("Solid", "Solid", EffectCategory.AMBIENT),
    RAINBOW("Rainbow", "Rainbow", EffectCategory.KINETIC),
    AURORA("Aurora", "Aurora", EffectCategory.COSMIC),
    BREATHE("Breathe", "Breathe", EffectCategory.AMBIENT),
    CANDLE("Candle", "Candle", EffectCategory.AMBIENT),
    CYCLE("Cycle", "Cycle", EffectCategory.AMBIENT),
    WAVE("Wave", "Wave", EffectCategory.KINETIC),
    COMET("Comet", "Comet", EffectCategory.KINETIC),
    SPARKLE("Sparkle", "Sparkle", EffectCategory.COSMIC),
    EMBER("Ember", "Ember", EffectCategory.AMBIENT),
    OCEAN("Ocean", "Ocean", EffectCategory.AMBIENT),
    SUNSET("Sunset", "Sunset", EffectCategory.AMBIENT),
    THEATER("Theater", "Theater", EffectCategory.KINETIC),
    PULSE("Pulse", "Pulse", EffectCategory.KINETIC),
    PLASMA("Plasma", "Plasma", EffectCategory.COSMIC),
    METEOR("Meteor", "Meteor", EffectCategory.COSMIC),
    FIREWORKS("Fireworks", "Fireworks", EffectCategory.COSMIC),
    BIPOLAR("Bipolar", "Bipolar", EffectCategory.KINETIC),
    PENDULUM("Pendulum", "Pendulum", EffectCategory.KINETIC),
    NEON_SCAN("NeonScan", "Neon Scan", EffectCategory.COSMIC),
    OFF("Off", "Off", EffectCategory.AMBIENT);

    companion object {
        fun fromApiValue(value: String?): LampMode {
            val normalized = value?.trim().orEmpty()
            return entries.firstOrNull {
                it.apiValue.equals(normalized, ignoreCase = true) ||
                    it.displayName.equals(normalized, ignoreCase = true)
            } ?: SOLID
        }
    }
}

data class LampStateDto(
    @Json(name = "power") val power: Boolean = true,
    @Json(name = "brightness") val brightness: Int = 204,
    @Json(name = "color") val color: RgbColor = RgbColor(229, 184, 105),
    @Json(name = "mode") val mode: String = "Solid",
    @Json(name = "speed") val speed: Int = 50,
    @Json(name = "intensity") val intensity: Int = 85,
    @Json(name = "reverse") val reverse: Boolean = false,
    @Json(name = "nightlight") val nightlight: Boolean = false,
    @Json(name = "sleepTimerMinutes") val sleepTimerMinutes: Int = 0,
    @Json(name = "autoSleepEnabled") val autoSleepEnabled: Boolean = true,
    @Json(name = "autoSleepMinutes") val autoSleepMinutes: Int = 5,
    @Json(name = "autoSleepCountdownSec") val autoSleepCountdownSec: Int = -1,
    @Json(name = "wifiMode") val wifiMode: String = "AP+STA",
    @Json(name = "staSsid") val staSsid: String = "iAosmic",
    @Json(name = "staConnected") val staConnected: Boolean = false,
    @Json(name = "staIp") val staIp: String = "",
    @Json(name = "apSsid") val apSsid: String = "Aurora-Setup",
    @Json(name = "apIp") val apIp: String = "192.168.4.1",
    @Json(name = "rssi") val rssi: Int = 0
)

data class LampState(
    val power: Boolean = true,
    val brightness: Int = 204, // 0 - 255
    val color: RgbColor = RgbColor(229, 184, 105),
    val mode: LampMode = LampMode.SOLID,
    val speed: Int = 50, // 1 - 100
    val intensity: Int = 85, // 10 - 100
    val reverse: Boolean = false,
    val nightlight: Boolean = false,
    val sleepTimerMinutes: Int = 0,
    val autoSleepEnabled: Boolean = true,
    val autoSleepMinutes: Int = 5,
    val autoSleepCountdownSec: Int = -1,
    val wifiMode: String = "AP+STA",
    val staSsid: String = "iAosmic",
    val staConnected: Boolean = false,
    val staIp: String = "",
    val apSsid: String = "Aurora-Setup",
    val apIp: String = "192.168.4.1",
    val rssi: Int = 0
) {
    fun toDto(): LampStateDto = LampStateDto(
        power = power,
        brightness = brightness.coerceIn(0, 255),
        color = color,
        mode = if (!power) "Off" else mode.apiValue,
        speed = speed.coerceIn(1, 100),
        intensity = intensity.coerceIn(10, 100),
        reverse = reverse,
        nightlight = nightlight,
        sleepTimerMinutes = sleepTimerMinutes,
        autoSleepEnabled = autoSleepEnabled,
        autoSleepMinutes = autoSleepMinutes.coerceIn(1, 120),
        autoSleepCountdownSec = autoSleepCountdownSec,
        wifiMode = wifiMode,
        staSsid = staSsid,
        staConnected = staConnected,
        staIp = staIp,
        apSsid = apSsid,
        apIp = apIp,
        rssi = rssi
    )

    companion object {
        fun fromDto(dto: LampStateDto): LampState {
            val resolvedMode = LampMode.fromApiValue(dto.mode)
            val resolvedPower = if (resolvedMode == LampMode.OFF) false else dto.power
            return LampState(
                power = resolvedPower,
                brightness = dto.brightness.coerceIn(0, 255),
                color = dto.color,
                mode = if (!resolvedPower && resolvedMode == LampMode.OFF) LampMode.OFF else resolvedMode,
                speed = dto.speed.coerceIn(1, 100),
                intensity = dto.intensity.coerceIn(10, 100),
                reverse = dto.reverse,
                nightlight = dto.nightlight,
                sleepTimerMinutes = dto.sleepTimerMinutes,
                autoSleepEnabled = dto.autoSleepEnabled,
                autoSleepMinutes = dto.autoSleepMinutes.coerceIn(1, 120),
                autoSleepCountdownSec = dto.autoSleepCountdownSec,
                wifiMode = dto.wifiMode,
                staSsid = dto.staSsid,
                staConnected = dto.staConnected,
                staIp = dto.staIp,
                apSsid = dto.apSsid,
                apIp = dto.apIp,
                rssi = dto.rssi
            )
        }
    }
}

data class LightingScene(
    val id: String,
    val name: String,
    val description: String,
    val lampState: LampState,
    val iconCategory: String, // "nature", "focus", "cozy", "night", "party", "cosmic"
    val isCustom: Boolean = false
)

val DEFAULT_SCENES = listOf(
    LightingScene(
        id = "nordic_amber",
        name = "Nordic Amber",
        description = "Warm 2200K Scandinavian ambient sanctuary",
        lampState = LampState(power = true, brightness = 190, color = RgbColor(255, 184, 108), mode = LampMode.SOLID, speed = 50),
        iconCategory = "cozy"
    ),
    LightingScene(
        id = "aurora_borealis",
        name = "Aurora Borealis",
        description = "Ethereal arctic ribbons in cyan and violet",
        lampState = LampState(power = true, brightness = 240, color = RgbColor(92, 225, 230), mode = LampMode.AURORA, speed = 80),
        iconCategory = "nature"
    ),
    LightingScene(
        id = "plasma_nebula",
        name = "Plasma Nebula",
        description = "Harmonic dual-wave cosmic interference",
        lampState = LampState(power = true, brightness = 235, color = RgbColor(168, 85, 247), mode = LampMode.PLASMA, speed = 68, intensity = 95),
        iconCategory = "cosmic"
    ),
    LightingScene(
        id = "meteor_shower",
        name = "Meteor Shower",
        description = "Orbiting shooting stars with trailing decay",
        lampState = LampState(power = true, brightness = 225, color = RgbColor(92, 225, 230), mode = LampMode.METEOR, speed = 78, intensity = 90),
        iconCategory = "cosmic"
    ),
    LightingScene(
        id = "deep_focus",
        name = "Deep Focus",
        description = "Crisp 5500K daylight reading luminance",
        lampState = LampState(power = true, brightness = 255, color = RgbColor(245, 247, 255), mode = LampMode.SOLID, speed = 50),
        iconCategory = "focus"
    ),
    LightingScene(
        id = "candlelight",
        name = "Candlelight",
        description = "Organic flame flicker for intimate evenings",
        lampState = LampState(power = true, brightness = 150, color = RgbColor(255, 140, 60), mode = LampMode.CANDLE, speed = 40),
        iconCategory = "cozy"
    ),
    LightingScene(
        id = "sunset_glow",
        name = "Sunset Horizon",
        description = "Warm gradient of dusk coral and golden amber",
        lampState = LampState(power = true, brightness = 210, color = RgbColor(255, 107, 107), mode = LampMode.SUNSET, speed = 65),
        iconCategory = "nature"
    ),
    LightingScene(
        id = "ocean_breeze",
        name = "Ocean Swell",
        description = "Calming azure and deep marine tidal currents",
        lampState = LampState(power = true, brightness = 180, color = RgbColor(59, 130, 246), mode = LampMode.OCEAN, speed = 50),
        iconCategory = "nature"
    ),
    LightingScene(
        id = "neon_cyber",
        name = "Cyberpunk Scan",
        description = "Dual opposing laser sweep around the halo",
        lampState = LampState(power = true, brightness = 245, color = RgbColor(236, 72, 153), mode = LampMode.NEON_SCAN, speed = 82),
        iconCategory = "party"
    ),
    LightingScene(
        id = "late_night_ember",
        name = "Night Embers",
        description = "Low-stimulus warm coals protecting sleep cycles",
        lampState = LampState(power = true, brightness = 60, color = RgbColor(255, 60, 20), mode = LampMode.EMBER, speed = 25),
        iconCategory = "night"
    ),
    LightingScene(
        id = "bipolar_orbit",
        name = "Bipolar Orbit",
        description = "Complementary twin arcs intersecting in harmony",
        lampState = LampState(power = true, brightness = 220, color = RgbColor(52, 211, 153), mode = LampMode.BIPOLAR, speed = 60),
        iconCategory = "party"
    ),
    LightingScene(
        id = "party_pulse",
        name = "Dynamic Pulse",
        description = "Rhythmic cardiac heartbeat color modulation",
        lampState = LampState(power = true, brightness = 255, color = RgbColor(168, 85, 247), mode = LampMode.PULSE, speed = 90),
        iconCategory = "party"
    )
)

data class SunriseAlarm(
    val isEnabled: Boolean = false,
    val hour: Int = 7,
    val minute: Int = 0,
    val durationMinutes: Int = 15
)

data class SoundSyncState(
    val isEnabled: Boolean = false,
    val sensitivity: Float = 0.75f,
    val currentDecibels: Float = 0f,
    val isListening: Boolean = false
)

data class WifiStatusInfo(
    @Json(name = "wifiMode") val wifiMode: String = "AP+STA",
    @Json(name = "apSsid") val apSsid: String = "Aurora-Setup",
    @Json(name = "apIp") val apIp: String = "192.168.4.1",
    @Json(name = "staSsid") val staSsid: String = "iAosmic",
    @Json(name = "staConnected") val staConnected: Boolean = false,
    @Json(name = "staIp") val staIp: String = "",
    @Json(name = "rssi") val rssi: Int = 0
)

data class PowerPayload(@Json(name = "on") val on: Boolean)
data class BrightnessPayload(@Json(name = "value") val value: Int)
data class ModePayload(@Json(name = "mode") val mode: String)
data class SpeedPayload(@Json(name = "speed") val speed: Int)
data class IntensityPayload(@Json(name = "intensity") val intensity: Int)
data class DirectionPayload(@Json(name = "reverse") val reverse: Boolean)
data class NightlightPayload(@Json(name = "enabled") val enabled: Boolean)
data class TimerPayload(@Json(name = "minutes") val minutes: Int)
data class AutoSleepPayload(
    @Json(name = "enabled") val enabled: Boolean,
    @Json(name = "minutes") val minutes: Int
)
data class WifiConfigPayload(
    @Json(name = "ssid") val ssid: String,
    @Json(name = "password") val password: String
)

data class GenericStatusResponse(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "rebooting") val rebooting: Boolean? = null,
    @Json(name = "reset") val reset: Boolean? = null,
    @Json(name = "error") val error: String? = null
)

data class BatteryInfo(
    @Json(name = "voltage") val voltage: Float = 4.20f,
    @Json(name = "percent") val percent: Int = 100,
    @Json(name = "status") val status: String? = "Good (Direct Bus)"
)

data class DeviceInfo(
    @Json(name = "device") val device: String = "Aurora Smart Lamp",
    @Json(name = "chip") val chip: String = "ESP32-C3 RISC-V",
    @Json(name = "firmware") val firmware: String = "v4.0.0-production",
    @Json(name = "mac") val mac: String = "84:F7:03:A9:1C:E2",
    @Json(name = "uptimeSeconds") val uptimeSeconds: Long = 14820L,
    @Json(name = "freeHeap") val freeHeap: Long = 184520L,
    @Json(name = "wifiMode") val wifiMode: String = "AP+STA",
    @Json(name = "staSsid") val staSsid: String = "iAosmic",
    @Json(name = "staConnected") val staConnected: Boolean = false,
    @Json(name = "staIp") val staIp: String = "",
    @Json(name = "apSsid") val apSsid: String = "Aurora-Setup",
    @Json(name = "apIp") val apIp: String = "192.168.4.1",
    @Json(name = "rssi") val rssi: Int = 0
)

data class ApiLogEntry(
    val id: Long = System.nanoTime(),
    val timestamp: String,
    val direction: String, // "HTTP ->", "<- HTTP", "WS <="
    val endpoint: String,
    val payload: String,
    val isError: Boolean = false
)
