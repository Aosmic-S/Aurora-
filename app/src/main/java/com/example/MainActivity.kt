package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.neumorphicPressed
import com.example.ui.components.neumorphicRaised
import com.example.ui.screens.HaloDashboardScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ScenesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AuroraBackground
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraSurfaceElevated
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraTheme
import com.example.ui.theme.AuroraWarmGold
import com.example.viewmodel.AuroraTab
import com.example.viewmodel.AuroraViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AuroraApp()
        }
    }
}

@Composable
fun AuroraApp(
    viewModel: AuroraViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val apiLogs by viewModel.apiLogs.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val dynamicAccent = if (uiState.lampState.power) {
        uiState.lampState.color.toComposeColor()
    } else {
        AuroraWarmGold
    }

    LaunchedEffect(uiState.statusToastMessage) {
        val message = uiState.statusToastMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissToast()
        }
    }

    AuroraTheme(accentColor = dynamicAccent) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = AuroraBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        modifier = Modifier
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                            .neumorphicRaised(cornerRadius = 16.dp, elevation = 4.dp),
                        containerColor = AuroraSurfaceElevated,
                        contentColor = AuroraPureWhite,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            text = data.visuals.message,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            bottomBar = {
                if (uiState.isConnected) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 440.dp)
                                .neumorphicPressed(cornerRadius = 28.dp)
                                .padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Tab 1: Halo
                            val isHaloSelected = uiState.activeTab == AuroraTab.HALO_DASHBOARD
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .then(
                                        if (isHaloSelected) {
                                            Modifier.neumorphicRaised(
                                                cornerRadius = 20.dp,
                                                elevation = 3.dp,
                                                accentGlow = dynamicAccent
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { viewModel.selectTab(AuroraTab.HALO_DASHBOARD) }
                                    .testTag("nav_tab_halo"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isHaloSelected) Icons.Filled.Lightbulb else Icons.Outlined.Lightbulb,
                                        contentDescription = "Halo",
                                        tint = if (isHaloSelected) dynamicAccent else AuroraTextMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Halo",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isHaloSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp
                                        ),
                                        color = if (isHaloSelected) AuroraPureWhite else AuroraTextSecondary
                                    )
                                }
                            }

                            // Tab 2: Scenes
                            val isScenesSelected = uiState.activeTab == AuroraTab.SCENES
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .then(
                                        if (isScenesSelected) {
                                            Modifier.neumorphicRaised(
                                                cornerRadius = 20.dp,
                                                elevation = 3.dp,
                                                accentGlow = dynamicAccent
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { viewModel.selectTab(AuroraTab.SCENES) }
                                    .testTag("nav_tab_scenes"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isScenesSelected) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome,
                                        contentDescription = "Scenes",
                                        tint = if (isScenesSelected) dynamicAccent else AuroraTextMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Scenes",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isScenesSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp
                                        ),
                                        color = if (isScenesSelected) AuroraPureWhite else AuroraTextSecondary
                                    )
                                }
                            }

                            // Tab 3: Settings
                            val isSettingsSelected = uiState.activeTab == AuroraTab.SETTINGS
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .then(
                                        if (isSettingsSelected) {
                                            Modifier.neumorphicRaised(
                                                cornerRadius = 20.dp,
                                                elevation = 3.dp,
                                                accentGlow = dynamicAccent
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { viewModel.selectTab(AuroraTab.SETTINGS) }
                                    .testTag("nav_tab_settings"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isSettingsSelected) Icons.Filled.Settings else Icons.Outlined.Settings,
                                        contentDescription = "Settings",
                                        tint = if (isSettingsSelected) dynamicAccent else AuroraTextMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Settings",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSettingsSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp
                                        ),
                                        color = if (isSettingsSelected) AuroraPureWhite else AuroraTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AuroraBackground)
                    .padding(innerPadding)
            ) {
                if (!uiState.isConnected) {
                    OnboardingScreen(
                        ipInput = uiState.deviceIpInput,
                        recentHosts = uiState.recentHosts,
                        isConnecting = uiState.isConnecting,
                        errorMessage = uiState.connectionError,
                        onIpChanged = viewModel::updateIpInput,
                        onConnectClicked = { overrideHost ->
                            viewModel.connectToDevice(overrideHost)
                        }
                    )
                } else {
                    if (uiState.activeTab != AuroraTab.HALO_DASHBOARD) {
                        BackHandler {
                            viewModel.selectTab(AuroraTab.HALO_DASHBOARD)
                        }
                    }

                    AnimatedContent(
                        targetState = uiState.activeTab,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "aurora_tab_transition"
                    ) { currentTab ->
                        when (currentTab) {
                            AuroraTab.HALO_DASHBOARD -> {
                                HaloDashboardScreen(
                                    lampState = uiState.lampState,
                                    activeHost = uiState.activeHost,
                                    wsStatus = uiState.wsStatus,
                                    pingLatencyMs = uiState.pingLatencyMs,
                                    onPowerToggle = viewModel::togglePower,
                                    onBrightnessChange = viewModel::updateBrightness,
                                    onColorSelected = viewModel::updateColor,
                                    onModeSelected = viewModel::selectMode,
                                    onSpeedChange = viewModel::updateSpeed,
                                    onIntensityChange = viewModel::updateIntensity,
                                    onToggleDirection = viewModel::toggleDirection,
                                    onToggleNightlight = viewModel::toggleNightlight,
                                    onKelvinSelected = viewModel::setKelvinTemperature,
                                    onSimulateHardwareTouch = viewModel::simulateHardwareEvent
                                )
                            }
                            AuroraTab.SCENES -> {
                                ScenesScreen(
                                    currentLampState = uiState.lampState,
                                    scenes = uiState.scenes,
                                    currentKelvin = uiState.currentKelvin,
                                    soundSync = uiState.soundSync,
                                    sunriseAlarm = uiState.sunriseAlarm,
                                    onApplyScene = viewModel::applyScene,
                                    onSaveCustomScene = viewModel::saveCurrentAsScene,
                                    onDeleteCustomScene = viewModel::deleteCustomScene,
                                    onKelvinChange = viewModel::setKelvinTemperature,
                                    onToggleSoundSync = viewModel::toggleSoundSync,
                                    onSoundSensitivityChange = viewModel::updateSoundSyncSensitivity,
                                    onToggleSunriseAlarm = viewModel::toggleSunriseAlarm,
                                    onUpdateSunriseConfig = viewModel::updateSunriseAlarmConfig,
                                    onPreviewSunrise = viewModel::previewSunriseSimulation
                                )
                            }
                            AuroraTab.SETTINGS -> {
                                SettingsScreen(
                                    activeHost = uiState.activeHost,
                                    batteryInfo = uiState.batteryInfo,
                                    deviceInfo = uiState.deviceInfo,
                                    sleepTimerMinutes = uiState.lampState.sleepTimerMinutes,
                                    wifiStatus = uiState.wifiStatus,
                                    isSavingWifi = uiState.isSavingWifi,
                                    apiLogs = apiLogs,
                                    autoSleepEnabled = uiState.lampState.autoSleepEnabled,
                                    autoSleepMinutes = uiState.lampState.autoSleepMinutes,
                                    autoSleepCountdownSec = uiState.lampState.autoSleepCountdownSec,
                                    isLampPowerOn = uiState.lampState.power,
                                    isCheckingFirmware = uiState.isCheckingFirmware,
                                    isPollingBattery = uiState.isPollingBattery,
                                    onSetSleepTimer = viewModel::setSleepTimer,
                                    onSetAutoSleep = viewModel::setAutoSleep,
                                    onTriggerDeepSleep = viewModel::triggerDeepSleepNow,
                                    onRefreshBattery = viewModel::refreshBattery,
                                    onCheckFirmware = viewModel::checkFirmwareVersion,
                                    onConfigureWifi = viewModel::configureWifi,
                                    onSwitchHost = { targetHost -> viewModel.connectToDevice(targetHost) },
                                    onSimulateGesture = viewModel::simulateHardwareEvent,
                                    onClearLogs = viewModel::clearLogs,
                                    onRestartLamp = viewModel::restartLamp,
                                    onFactoryResetLamp = viewModel::factoryResetLamp,
                                    onForgetDevice = viewModel::forgetDevice
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
