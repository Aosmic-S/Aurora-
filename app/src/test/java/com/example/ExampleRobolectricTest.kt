package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.model.AutoSleepPayload
import com.example.model.BatteryInfo
import com.example.model.DeviceInfo
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.LampStateDto
import com.example.model.RgbColor
import com.example.model.WifiConfigPayload
import com.example.model.WifiStatusInfo
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AuroraTheme
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun onboardingScreenRendersCorrectly() {
        var enteredIp by mutableStateOf("192.168.4.1")
        var connectClickedHost: String? = null

        composeTestRule.setContent {
            AuroraTheme {
                OnboardingScreen(
                    ipInput = enteredIp,
                    recentHosts = listOf("192.168.4.1", "aurora.local"),
                    isConnecting = false,
                    errorMessage = null,
                    onIpChanged = { enteredIp = it },
                    onConnectClicked = { connectClickedHost = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("device_ip_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("connect_lamp_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("connect_lamp_button").performClick()
        assertEquals(null, connectClickedHost)
    }

    @Test
    fun settingsScreenRendersAutoSleepAndDualWifiCards() {
        var autoSleepEnabledState by mutableStateOf(true)
        var autoSleepMinutesState by mutableStateOf(5)
        var configuredSsid = ""
        var configuredPass = ""

        composeTestRule.setContent {
            AuroraTheme {
                SettingsScreen(
                    activeHost = "192.168.4.1",
                    batteryInfo = BatteryInfo(percent = 100, voltage = 4.2f, status = "Good (Direct Bus)"),
                    deviceInfo = DeviceInfo(device = "Aurora Smart Lamp", chip = "ESP32-C3"),
                    sleepTimerMinutes = 0,
                    wifiStatus = WifiStatusInfo(
                        wifiMode = "AP+STA",
                        apSsid = "Aurora-Setup",
                        apIp = "192.168.4.1",
                        staSsid = "iAosmic",
                        staConnected = true,
                        staIp = "192.168.1.148",
                        rssi = -52
                    ),
                    autoSleepEnabled = autoSleepEnabledState,
                    autoSleepMinutes = autoSleepMinutesState,
                    autoSleepCountdownSec = 300,
                    isLampPowerOn = false,
                    isCheckingFirmware = false,
                    isPollingBattery = false,
                    onSetSleepTimer = {},
                    onSetAutoSleep = { en, min ->
                        autoSleepEnabledState = en
                        autoSleepMinutesState = min
                    },
                    onTriggerDeepSleep = {},
                    onRefreshBattery = {},
                    onCheckFirmware = {},
                    onConfigureWifi = { ssid, pass ->
                        configuredSsid = ssid
                        configuredPass = pass
                    },
                    onRestartLamp = {},
                    onFactoryResetLamp = {},
                    onForgetDevice = {}
                )
            }
        }

        // Verify Dual Wi-Fi Card
        composeTestRule.onNodeWithTag("dual_wifi_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_wifi_config_button").performScrollTo().performClick()
        assertEquals("iAosmic", configuredSsid)
        assertEquals("AosmicSTDU", configuredPass)

        // Scroll to Auto-Sleep Card and verify its controls
        composeTestRule.onNodeWithTag("auto_sleep_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_sleep_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_sleep_5m_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_sleep_10m_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sleep_now_button").assertExists()

        // Interact with 10m chip
        composeTestRule.onNodeWithTag("auto_sleep_10m_chip").performClick()
        assertEquals(10, autoSleepMinutesState)

        // Toggle auto-sleep
        composeTestRule.onNodeWithTag("auto_sleep_toggle").performClick()
        assertFalse(autoSleepEnabledState)
    }

    @Test
    fun modelsAndTwentyLightingEffectsSerialization() {
        val moshi = Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
        val autoSleepAdapter = moshi.adapter(AutoSleepPayload::class.java)
        val wifiAdapter = moshi.adapter(WifiConfigPayload::class.java)

        val json = autoSleepAdapter.toJson(AutoSleepPayload(enabled = true, minutes = 5))
        assertTrue(json.contains("\"enabled\":true"))
        assertTrue(json.contains("\"minutes\":5"))

        val wifiJson = wifiAdapter.toJson(WifiConfigPayload(ssid = "iAosmic", password = "AosmicSTDU"))
        assertTrue(wifiJson.contains("\"ssid\":\"iAosmic\""))
        assertTrue(wifiJson.contains("\"password\":\"AosmicSTDU\""))

        // Verify 20 lighting effects + OFF = 21 total entries
        assertEquals(20, LampMode.entries.count { it != LampMode.OFF })
        assertEquals(LampMode.PLASMA, LampMode.fromApiValue("Plasma"))
        assertEquals(LampMode.NEON_SCAN, LampMode.fromApiValue("NeonScan"))

        // Test LampState and DTO mapping including Dual Wi-Fi and new kinematics fields
        val dto = LampStateDto(
            power = false,
            brightness = 150,
            color = RgbColor(255, 120, 0),
            mode = "Breathe",
            speed = 40,
            intensity = 90,
            reverse = true,
            nightlight = true,
            sleepTimerMinutes = 0,
            autoSleepEnabled = true,
            autoSleepMinutes = 5,
            autoSleepCountdownSec = 300,
            wifiMode = "AP+STA",
            staSsid = "iAosmic",
            staConnected = true,
            staIp = "192.168.1.148",
            apSsid = "Aurora-Setup",
            apIp = "192.168.4.1",
            rssi = -51
        )
        val domainState = LampState.fromDto(dto)
        assertFalse(domainState.power)
        assertEquals(LampMode.BREATHE, domainState.mode)
        assertEquals(90, domainState.intensity)
        assertTrue(domainState.reverse)
        assertTrue(domainState.nightlight)
        assertEquals("iAosmic", domainState.staSsid)
        assertTrue(domainState.staConnected)
        assertEquals(300, domainState.autoSleepCountdownSec)
    }
}
