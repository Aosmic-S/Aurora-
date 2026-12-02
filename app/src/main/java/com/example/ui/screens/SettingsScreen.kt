package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ApiLogEntry
import com.example.model.BatteryInfo
import com.example.model.DeviceInfo
import com.example.model.WifiStatusInfo
import com.example.ui.components.FirmwareCodeViewerSheet
import com.example.ui.components.NeumorphicSurfaceCard
import com.example.ui.components.neumorphicPressed
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.AuroraBackground
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraStatusRed
import com.example.ui.theme.AuroraStatusYellow
import com.example.ui.theme.AuroraSurfaceElevated
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraWarmGold

private fun formatCountdown(seconds: Int): String {
    if (seconds <= 0) return "00:00"
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    activeHost: String,
    batteryInfo: BatteryInfo,
    deviceInfo: DeviceInfo?,
    sleepTimerMinutes: Int,
    wifiStatus: WifiStatusInfo = WifiStatusInfo(),
    isSavingWifi: Boolean = false,
    apiLogs: List<ApiLogEntry> = emptyList(),
    autoSleepEnabled: Boolean = true,
    autoSleepMinutes: Int = 5,
    autoSleepCountdownSec: Int = -1,
    isLampPowerOn: Boolean = true,
    isCheckingFirmware: Boolean,
    isPollingBattery: Boolean,
    onSetSleepTimer: (Int) -> Unit,
    onSetAutoSleep: (Boolean, Int) -> Unit,
    onTriggerDeepSleep: () -> Unit,
    onRefreshBattery: () -> Unit,
    onCheckFirmware: () -> Unit,
    onConfigureWifi: (String, String) -> Unit = { _, _ -> },
    onSwitchHost: (String) -> Unit = {},
    onSimulateGesture: (String) -> Unit = {},
    onClearLogs: () -> Unit = {},
    onRestartLamp: () -> Unit,
    onFactoryResetLamp: () -> Unit,
    onForgetDevice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showFirmwareSheet by remember { mutableStateOf(false) }

    var staSsidInput by remember { mutableStateOf(wifiStatus.staSsid.ifBlank { "iAosmic" }) }
    var staPassInput by remember { mutableStateOf("AosmicSTDU") }
    var showPassword by remember { mutableStateOf(false) }
    var showLogsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(wifiStatus.staSsid) {
        if (wifiStatus.staSsid.isNotBlank()) {
            staSsidInput = wifiStatus.staSsid
        }
    }

    val batteryColor = AuroraStatusGreen
    val animatedBatteryColor by animateColorAsState(
        targetValue = batteryColor,
        animationSpec = tween(durationMillis = 250),
        label = "battery_color"
    )

    if (showFirmwareSheet) {
        FirmwareCodeViewerSheet(
            onDismissRequest = { showFirmwareSheet = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
        ) {
            Text(
                text = "SETTINGS",
                style = MaterialTheme.typography.titleLarge.copy(
                    letterSpacing = 5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AuroraPureWhite
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "ESP32-C3 Firmware ${deviceInfo?.firmware ?: "v4.0.0"} • ${activeHost.ifBlank { "192.168.4.1" }}",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                color = AuroraTextMuted
            )

            Spacer(modifier = Modifier.height(24.dp))

            // 1. Dual Wi-Fi Connectivity Card (STA + SoftAP)
            NeumorphicSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dual_wifi_card"),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Wifi,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "DUAL WI-FI (AP + STA)",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .neumorphicPressed(
                                    cornerRadius = 50.dp,
                                    accentBorder = if (wifiStatus.staConnected) AuroraStatusGreen else AuroraStatusYellow
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (wifiStatus.staConnected) AuroraStatusGreen else AuroraStatusYellow)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (wifiStatus.staConnected) {
                                    "STA ONLINE ${if (wifiStatus.rssi != 0) "(${wifiStatus.rssi} dBm)" else ""}"
                                } else {
                                    "AP+STA CONNECTING"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (wifiStatus.staConnected) AuroraStatusGreen else AuroraStatusYellow
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Telemetry summary for both interfaces
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicPressed(cornerRadius = 16.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalStatRow("Mode", wifiStatus.wifiMode)
                        MinimalStatRow("SoftAP Network", "${wifiStatus.apSsid} (${wifiStatus.apIp})")
                        MinimalStatRow(
                            "Station (STA)",
                            "${wifiStatus.staSsid} • ${wifiStatus.staIp.ifBlank { "Assigning…" }}"
                        )
                        MinimalStatRow("mDNS Host", "http://aurora.local")
                    }

                    if (wifiStatus.staConnected && wifiStatus.staIp.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                    .clickable { onSwitchHost(wifiStatus.staIp) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Switch to ${wifiStatus.staIp}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = AuroraStatusGreen
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                    .clickable { onSwitchHost("aurora.local") },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Use aurora.local",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = AuroraCyan
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "STATION (STA) CREDENTIALS",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 1.5.sp),
                        color = AuroraTextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    // SSID Input
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicPressed(cornerRadius = 14.dp)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Router,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (staSsidInput.isEmpty()) {
                                    Text("Wi-Fi SSID (e.g. iAosmic)", style = MaterialTheme.typography.bodyMedium, color = AuroraTextMuted)
                                }
                                BasicTextField(
                                    value = staSsidInput,
                                    onValueChange = { staSsidInput = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = AuroraPureWhite),
                                    cursorBrush = SolidColor(AuroraCyan),
                                    modifier = Modifier.fillMaxWidth().testTag("wifi_ssid_input")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Password Input
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicPressed(cornerRadius = 14.dp)
                            .padding(start = 14.dp, end = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (staPassInput.isEmpty()) {
                                    Text("Wi-Fi Password", style = MaterialTheme.typography.bodyMedium, color = AuroraTextMuted)
                                }
                                BasicTextField(
                                    value = staPassInput,
                                    onValueChange = { staPassInput = it },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = AuroraPureWhite),
                                    cursorBrush = SolidColor(AuroraCyan),
                                    modifier = Modifier.fillMaxWidth().testTag("wifi_password_input")
                                )
                            }
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility",
                                    tint = AuroraTextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicRaised(cornerRadius = 14.dp, elevation = 3.dp, accentGlow = AuroraCyan)
                            .clickable(enabled = !isSavingWifi) {
                                onConfigureWifi(staSsidInput, staPassInput)
                            }
                            .testTag("save_wifi_config_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSavingWifi) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AuroraCyan
                            )
                        } else {
                            Text(
                                text = "Apply & Connect STA Wi-Fi",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                ),
                                color = AuroraPureWhite
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 2. Physical Button Gesture Studio Card (GPIO 7)
            NeumorphicSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gesture_studio_card"),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = AuroraWarmGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "GPIO 7 GESTURE STUDIO",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                            color = AuroraTextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Emulate physical tactile switch gestures or preview each hardware shortcut.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = AuroraTextMuted
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "power" to "1x Tap • Power",
                            "next_mode" to "2x Tap • Next FX",
                            "next_color" to "3x Tap • Color",
                            "nightlight" to "4x Tap • 2200K",
                            "toggle_timer" to "5x Tap • 30m Timer",
                            "step_brightness" to "Hold • Step Bri"
                        ).forEach { (action, label) ->
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                    .clickable { onSimulateGesture(action) }
                                    .padding(horizontal = 12.dp)
                                    .testTag("gesture_btn_$action"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = AuroraPureWhite
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. ESP32-C3 Production Firmware Code Card (.ino)
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Code,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "FIRMWARE SOURCE (.INO)",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        Text(
                            text = "2,354 Lines",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = AuroraCyan,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "v4.0 production firmware for ESP32-C3 featuring simultaneous AP+STA Wi-Fi (iAosmic + Aurora-Setup), 20 math lighting algorithms, PROGMEM console, REST/WS API, and GPIO 7 gesture & deep-sleep engine.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = AuroraTextMuted
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .neumorphicRaised(cornerRadius = 14.dp, elevation = 3.dp, accentGlow = AuroraCyan)
                                .clickable { showFirmwareSheet = true }
                                .testTag("open_firmware_viewer_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DeveloperBoard,
                                    contentDescription = null,
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "View Code",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    ),
                                    color = AuroraPureWhite
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .neumorphicRaised(cornerRadius = 14.dp, elevation = 3.dp)
                                .clickable {
                                    val code = runCatching {
                                        context.assets.open("Aurora_Halo_Lamp.ino").bufferedReader().use { it.readText() }
                                    }.getOrNull()
                                    if (!code.isNullOrBlank()) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clip = ClipData.newPlainText("Aurora_Halo_Lamp.ino", code)
                                        clipboard.setPrimaryClip(clip)
                                        Toast.makeText(context, "Full Arduino .ino code copied to clipboard!", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .testTag("quick_copy_firmware_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    tint = AuroraTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Copy .ino",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    ),
                                    color = AuroraPureWhite
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4. Sleep Timer Controls (Off, 15m, 30m, 60m) - POST /api/timer
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SLEEP TIMER",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        Text(
                            text = if (sleepTimerMinutes > 0) "$sleepTimerMinutes min" else "Inactive",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (sleepTimerMinutes > 0) AuroraCyan else AuroraTextMuted,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0, 15, 30, 60).forEach { mins ->
                            val isSelected = sleepTimerMinutes == mins
                            val label = if (mins == 0) "Off" else "${mins}m"

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .then(
                                        if (isSelected) {
                                            Modifier.neumorphicRaised(
                                                cornerRadius = 14.dp,
                                                elevation = 3.dp,
                                                accentGlow = AuroraCyan
                                            )
                                        } else {
                                            Modifier.neumorphicPressed(cornerRadius = 14.dp)
                                        }
                                    )
                                    .clickable { onSetSleepTimer(mins) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 12.sp
                                    ),
                                    color = if (isSelected) AuroraPureWhite else AuroraTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 5. Auto-Sleep Deep Power Saving Card (Inactivity Sleep Mode)
            NeumorphicSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auto_sleep_card"),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (autoSleepEnabled) AuroraCyan else AuroraTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "AUTO-SLEEP POWER SAVING",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        val isCountingDown = !isLampPowerOn && autoSleepEnabled && autoSleepCountdownSec >= 0
                        Row(
                            modifier = Modifier
                                .neumorphicPressed(
                                    cornerRadius = 50.dp,
                                    accentBorder = if (isCountingDown) AuroraCyan else if (autoSleepEnabled) AuroraStatusGreen else null
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCountingDown) AuroraCyan
                                        else if (autoSleepEnabled) AuroraStatusGreen
                                        else AuroraTextMuted
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (!autoSleepEnabled) "Disabled"
                                       else if (isCountingDown) "Sleep in ${formatCountdown(autoSleepCountdownSec)}"
                                       else "${autoSleepMinutes}m Armed",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isCountingDown) AuroraCyan
                                        else if (autoSleepEnabled) AuroraTextPrimary
                                        else AuroraTextMuted
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Automatically switches the ESP32-C3 to ultra-low-power Deep Sleep after the lamp is turned off for ${autoSleepMinutes} minutes. Wake instantly via physical button (GPIO 7).",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        ),
                        color = AuroraTextMuted
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Sleep when Lamp Off",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            ),
                            color = AuroraPureWhite
                        )

                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(32.dp)
                                .neumorphicPressed(cornerRadius = 16.dp)
                                .clickable {
                                    onSetAutoSleep(!autoSleepEnabled, autoSleepMinutes)
                                }
                                .padding(3.dp)
                                .testTag("auto_sleep_toggle"),
                            contentAlignment = if (autoSleepEnabled) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .neumorphicRaised(
                                        cornerRadius = 13.dp,
                                        elevation = 3.dp,
                                        accentGlow = if (autoSleepEnabled) AuroraCyan else null
                                    )
                                    .background(
                                        if (autoSleepEnabled) AuroraCyan else AuroraSurfaceElevated,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (autoSleepEnabled) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = AuroraBackground,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (autoSleepEnabled) {
                        Spacer(modifier = Modifier.height(18.dp))

                        Text(
                            text = "INACTIVITY DURATION DELAY",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 1.5.sp
                            ),
                            color = AuroraTextSecondary
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 3, 5, 10, 15, 30).forEach { mins ->
                                val isSelected = autoSleepMinutes == mins
                                val label = if (mins == 5) "5m • Dflt" else "${mins}m"

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .then(
                                            if (isSelected) {
                                                Modifier.neumorphicRaised(
                                                    cornerRadius = 12.dp,
                                                    elevation = 3.dp,
                                                    accentGlow = AuroraCyan
                                                )
                                            } else {
                                                Modifier.neumorphicPressed(cornerRadius = 12.dp)
                                            }
                                        )
                                        .clickable { onSetAutoSleep(true, mins) }
                                        .testTag("auto_sleep_${mins}m_chip"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = if (mins == 5) 10.sp else 12.sp
                                        ),
                                        color = if (isSelected) AuroraPureWhite else AuroraTextSecondary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        if (!isLampPowerOn && autoSleepCountdownSec >= 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = 14.dp, accentBorder = AuroraCyan)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "LAMP OFF • COUNTDOWN ACTIVE",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            letterSpacing = 1.sp
                                        ),
                                        color = AuroraCyan
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Entering Deep Sleep in ${formatCountdown(autoSleepCountdownSec)}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        ),
                                        color = AuroraPureWhite
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .neumorphicRaised(cornerRadius = 10.dp, elevation = 2.dp)
                                        .clickable { onTriggerDeepSleep() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("sleep_now_button"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bedtime,
                                        contentDescription = null,
                                        tint = AuroraWarmGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Sleep Now",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        ),
                                        color = AuroraWarmGold
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = 14.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "WAKE BEHAVIOR",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            letterSpacing = 1.sp
                                        ),
                                        color = AuroraTextSecondary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Physical Button (GPIO 7) wakes ESP32-C3",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 11.sp
                                        ),
                                        color = AuroraTextPrimary
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .neumorphicRaised(cornerRadius = 10.dp, elevation = 2.dp)
                                        .clickable { onTriggerDeepSleep() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("sleep_now_button"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bedtime,
                                        contentDescription = null,
                                        tint = AuroraCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Sleep Now",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        ),
                                        color = AuroraPureWhite
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 6. Battery Telemetry Card
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = "Battery",
                                tint = animatedBatteryColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "BATTERY STATUS",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .neumorphicPressed(cornerRadius = 50.dp, accentBorder = animatedBatteryColor)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                .testTag("battery_status_badge"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(animatedBatteryColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "RAW V_BAT",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = animatedBatteryColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = "${batteryInfo.percent}%",
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AuroraPureWhite,
                            modifier = Modifier.testTag("battery_percent_text")
                        )

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = String.format(java.util.Locale.US, "%.2f V", batteryInfo.voltage),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = animatedBatteryColor
                            )
                            Text(
                                text = batteryInfo.status ?: "Direct Bus (No ADC)",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                color = AuroraTextMuted
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .neumorphicRaised(cornerRadius = 14.dp, elevation = 2.dp)
                            .clickable(enabled = !isPollingBattery) { onRefreshBattery() }
                            .testTag("poll_battery_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = AuroraPureWhite,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Poll /api/battery",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp
                                ),
                                color = AuroraPureWhite
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 7. Live Telemetry & REST/WS Traffic Console Card
            NeumorphicSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("api_console_card"),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLogsExpanded = !showLogsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Terminal,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "API & WS CONSOLE (${apiLogs.size})",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }
                        Text(
                            text = if (showLogsExpanded) "Hide" else "Inspect",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = AuroraCyan
                            )
                        )
                    }

                    AnimatedVisibility(visible = showLogsExpanded) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = 16.dp)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (apiLogs.isEmpty()) {
                                    Text(
                                        text = "No packets logged yet.",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        ),
                                        color = AuroraTextMuted
                                    )
                                } else {
                                    apiLogs.take(12).forEach { entry ->
                                        Text(
                                            text = "${entry.timestamp} [${entry.direction}] ${entry.endpoint} • ${entry.payload}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            ),
                                            color = if (entry.isError) AuroraStatusRed else AuroraTextSecondary,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                    .clickable { onClearLogs() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Clear Logs",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = AuroraTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 8. Firmware Diagnostics & Actions
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "SYSTEM & REST API",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                            color = AuroraTextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicPressed(cornerRadius = 18.dp)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MinimalStatRow("Device", deviceInfo?.device ?: "Aurora Smart Lamp")
                        MinimalStatRow("Core MCU", deviceInfo?.chip ?: "ESP32-C3 RISC-V")
                        MinimalStatRow("Firmware Build", deviceInfo?.firmware ?: "v4.0.0-production")
                        MinimalStatRow("Ring LEDs", "12x WS2812B (GPIO 6)")
                        MinimalStatRow("Status Indicator", "1x WS2812B (GPIO 4)")
                        MinimalStatRow("Button Input", "Active-Low (GPIO 7)")
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .neumorphicRaised(cornerRadius = 16.dp, elevation = 3.dp, accentGlow = AuroraCyan)
                            .clickable(enabled = !isCheckingFirmware) { onCheckFirmware() }
                            .testTag("check_firmware_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isCheckingFirmware) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = AuroraCyan
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "PINGING /api/info…",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = AuroraPureWhite
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdateAlt,
                                    contentDescription = null,
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Check Firmware Version",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = AuroraPureWhite
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .neumorphicRaised(cornerRadius = 16.dp, elevation = 3.dp)
                                .clickable { onRestartLamp() },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = null,
                                    tint = AuroraWarmGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Restart Lamp",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    ),
                                    color = AuroraPureWhite
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .neumorphicRaised(cornerRadius = 16.dp, elevation = 3.dp)
                                .clickable { onFactoryResetLamp() },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = AuroraStatusRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Factory Reset",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    ),
                                    color = AuroraStatusRed
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicRaised(cornerRadius = 16.dp, elevation = 2.dp)
                            .clickable { onForgetDevice() }
                            .testTag("forget_device_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Forget Device IP",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            ),
                            color = AuroraTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
            color = AuroraTextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            ),
            color = AuroraPureWhite
        )
    }
}
