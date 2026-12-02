package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EffectCategory
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.RgbColor
import com.example.network.WebSocketStatus
import com.example.ui.components.InteractiveHaloVisualizer
import com.example.ui.components.NeumorphicSurfaceCard
import com.example.ui.components.VerticalBrightnessSlider
import com.example.ui.components.neumorphicPressed
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraStatusYellow
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraWarmGold
import kotlin.math.roundToInt

// 10 Color Preset Swatches matching the Arduino Firmware v4.0:
private val signatureSwatches = listOf(
    RgbColor(255, 184, 108), // Nordic Amber
    RgbColor(245, 247, 255), // Pure White
    RgbColor(92, 225, 230),  // Polar Cyan
    RgbColor(255, 107, 107), // Sunset Coral
    RgbColor(168, 85, 247),  // Nebula Violet
    RgbColor(52, 211, 153),  // Emerald Mist
    RgbColor(251, 191, 36),  // Golden Hour
    RgbColor(59, 130, 246),  // Baltic Blue
    RgbColor(236, 72, 153),  // Neon Rose
    RgbColor(255, 147, 41)   // Candle Hearth
)

private val kelvinQuickPresets = listOf(2200, 3000, 4500, 6500)

@Composable
fun HaloDashboardScreen(
    lampState: LampState,
    activeHost: String,
    wsStatus: WebSocketStatus,
    pingLatencyMs: Long? = null,
    onPowerToggle: () -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onColorSelected: (RgbColor) -> Unit,
    onModeSelected: (LampMode) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onIntensityChange: (Int) -> Unit,
    onToggleDirection: () -> Unit,
    onToggleNightlight: () -> Unit,
    onKelvinSelected: (Int) -> Unit,
    onSimulateHardwareTouch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAccent by animateColorAsState(
        targetValue = if (lampState.power) lampState.color.toComposeColor() else AuroraWarmGold,
        animationSpec = tween(durationMillis = 250),
        label = "dashboard_accent"
    )
    var selectedCategory by remember { mutableStateOf(EffectCategory.ALL) }

    val filteredModes = remember(selectedCategory) {
        LampMode.entries.filter { mode ->
            mode != LampMode.OFF && (selectedCategory == EffectCategory.ALL || mode.category == selectedCategory)
        }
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
            // Header Bar: Brand + Dual Connectivity Subtitle + Live Sync Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "AURORA",
                        style = MaterialTheme.typography.titleLarge.copy(
                            letterSpacing = 5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = AuroraPureWhite
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val netLabel = if (lampState.staConnected) {
                        "STA: ${lampState.staSsid} (${lampState.staIp.ifBlank { activeHost }})"
                    } else {
                        "AP: ${lampState.apSsid} • ${activeHost.ifBlank { lampState.apIp }}"
                    }
                    Text(
                        text = netLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                        color = if (lampState.staConnected) AuroraStatusGreen else AuroraTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val isWsLive = wsStatus == WebSocketStatus.CONNECTED
                val latencyText = if (pingLatencyMs != null) "${pingLatencyMs}ms • " else ""
                Row(
                    modifier = Modifier
                        .neumorphicPressed(cornerRadius = 50.dp)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("ws_status_badge"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isWsLive) AuroraStatusGreen else AuroraStatusYellow)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = if (isWsLive) "${latencyText}LIVE WS" else "${latencyText}HTTP SYNC",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            letterSpacing = 1.4.sp
                        ),
                        color = if (isWsLive) AuroraTextPrimary else AuroraStatusYellow
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Inactivity Deep Sleep Banner when Lamp is Powered Off
            if (!lampState.power && lampState.autoSleepEnabled) {
                val countdown = lampState.autoSleepCountdownSec
                val timeStr = if (countdown > 0) {
                    val m = countdown / 60
                    val s = countdown % 60
                    String.format(java.util.Locale.US, "%02d:%02d", m, s)
                } else {
                    "${lampState.autoSleepMinutes}m"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .neumorphicPressed(cornerRadius = 14.dp, accentBorder = AuroraCyan)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("dashboard_auto_sleep_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(AuroraCyan)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (countdown > 0) "Deep Sleep in $timeStr" else "Auto-Sleep Armed (${lampState.autoSleepMinutes}m)",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 1.sp
                            ),
                            color = AuroraCyan
                        )
                    }

                    Text(
                        text = "Button wake (GPIO 7)",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                        color = AuroraTextMuted
                    )
                }
            }

            // Primary 3D-Style Halo Stage: Central Interactive Circle + Vertical Slider (0-255)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(306.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    InteractiveHaloVisualizer(
                        lampState = lampState,
                        onPowerToggle = onPowerToggle,
                        onColorSelected = onColorSelected,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                VerticalBrightnessSlider(
                    brightness = lampState.brightness,
                    accentColor = activeAccent,
                    isPoweredOn = lampState.power,
                    onBrightnessChange = onBrightnessChange,
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Quick Physical Function Pills (Nightlight, Orbit Direction, Next FX, Cycle Color)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickFunctionPill(
                    label = if (lampState.nightlight) "Nightlight ON" else "Nightlight",
                    icon = Icons.Default.Bedtime,
                    isActive = lampState.power && lampState.nightlight,
                    accentColor = AuroraWarmGold,
                    onClick = onToggleNightlight,
                    modifier = Modifier.testTag("nightlight_toggle_pill")
                )
                QuickFunctionPill(
                    label = if (lampState.reverse) "Orbit CCW" else "Orbit CW",
                    icon = if (lampState.reverse) Icons.Default.RotateLeft else Icons.Default.RotateRight,
                    isActive = lampState.reverse,
                    accentColor = AuroraCyan,
                    onClick = onToggleDirection,
                    modifier = Modifier.testTag("direction_toggle_pill")
                )
                QuickFunctionPill(
                    label = "Next Effect",
                    icon = Icons.Default.AutoAwesome,
                    isActive = false,
                    accentColor = activeAccent,
                    onClick = { onSimulateHardwareTouch("next_mode") },
                    modifier = Modifier.testTag("quick_next_effect_pill")
                )
                QuickFunctionPill(
                    label = "Preset Color",
                    icon = Icons.Default.ColorLens,
                    isActive = false,
                    accentColor = activeAccent,
                    onClick = { onSimulateHardwareTouch("next_color") },
                    modifier = Modifier.testTag("quick_next_color_pill")
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 20 Lighting Algorithms Header + Category Filter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIGHTING ALGORITHMS (20)",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.8.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = AuroraTextSecondary
                )
                Text(
                    text = lampState.mode.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = activeAccent,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Category Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EffectCategory.entries.forEach { category ->
                    val isCatSelected = selectedCategory == category
                    val count = if (category == EffectCategory.ALL) 20 else LampMode.entries.count {
                        it != LampMode.OFF && it.category == category
                    }
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .then(
                                if (isCatSelected) {
                                    Modifier.neumorphicPressed(cornerRadius = 12.dp, accentBorder = AuroraCyan)
                                } else {
                                    Modifier.neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                }
                            )
                            .clickable { selectedCategory = category }
                            .padding(horizontal = 12.dp)
                            .testTag("category_chip_${category.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${category.label} ($count)",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isCatSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isCatSelected) AuroraCyan else AuroraTextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 20 Effects Horizontal Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                filteredModes.forEach { mode ->
                    val isSelected = lampState.power && lampState.mode == mode

                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .then(
                                if (isSelected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 16.dp,
                                        elevation = 3.dp,
                                        accentGlow = activeAccent
                                    )
                                } else {
                                    Modifier.neumorphicPressed(cornerRadius = 16.dp)
                                }
                            )
                            .clickable { onModeSelected(mode) }
                            .padding(horizontal = 16.dp)
                            .testTag("mode_chip_${mode.apiValue}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when (mode.category) {
                                    EffectCategory.COSMIC -> Icons.Default.AutoAwesome
                                    else -> Icons.Default.Circle
                                },
                                contentDescription = null,
                                tint = if (isSelected) activeAccent else AuroraTextMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = mode.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 12.sp
                                ),
                                color = if (isSelected) AuroraPureWhite else AuroraTextSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Kinematics Card: Effect Speed (1-100%) + Chromatic Intensity (10-100%)
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                elevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "EFFECT SPEED",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }
                        Text(
                            text = "${lampState.speed}%",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = AuroraPureWhite
                            )
                        )
                    }

                    Slider(
                        value = lampState.speed.toFloat(),
                        onValueChange = { onSpeedChange(it.roundToInt()) },
                        valueRange = 1f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = AuroraPureWhite,
                            activeTrackColor = AuroraCyan,
                            inactiveTrackColor = Color(0xFF24242C)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = AuroraWarmGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "CHROMATIC INTENSITY",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }
                        Text(
                            text = "${lampState.intensity}%",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = AuroraWarmGold
                            )
                        )
                    }

                    Slider(
                        value = lampState.intensity.toFloat(),
                        onValueChange = { onIntensityChange(it.roundToInt()) },
                        valueRange = 10f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = AuroraPureWhite,
                            activeTrackColor = AuroraWarmGold,
                            inactiveTrackColor = Color(0xFF24242C)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("intensity_slider")
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Chromatic Palette Swatches (10 Firmware Presets + Quick Kelvin Row)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "COLOR PRESETS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 2.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = AuroraTextSecondary
                )
                Text(
                    text = "${lampState.color.toHexString()} • RGB(${lampState.color.r},${lampState.color.g},${lampState.color.b})",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AuroraTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                signatureSwatches.forEach { rgb ->
                    val swatchColor = rgb.toComposeColor()
                    val isSelected = lampState.color.r == rgb.r &&
                        lampState.color.g == rgb.g &&
                        lampState.color.b == rgb.b

                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .then(
                                if (isSelected) {
                                    Modifier.neumorphicPressed(
                                        cornerRadius = 23.dp,
                                        accentBorder = swatchColor
                                    )
                                } else {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 23.dp,
                                        elevation = 3.dp
                                    )
                                }
                            )
                            .clickable { onColorSelected(rgb) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 18.dp else 14.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = if (isSelected) 0.85f else 0.25f),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Quick Kelvin White Balance Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                kelvinQuickPresets.forEach { k ->
                    val kColor = RgbColor.fromKelvin(k).toComposeColor()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                            .clickable { onKelvinSelected(k) },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(kColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${k}K",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = AuroraTextSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Tactile Power Bar + Firmware Hardware Button Gestures
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .then(
                            if (lampState.power) {
                                Modifier.neumorphicPressed(
                                    cornerRadius = 20.dp,
                                    accentBorder = activeAccent
                                )
                            } else {
                                Modifier.neumorphicRaised(
                                    cornerRadius = 20.dp,
                                    elevation = 4.dp
                                )
                            }
                        )
                        .clickable { onPowerToggle() }
                        .padding(horizontal = 18.dp)
                        .testTag("bottom_power_switch"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PowerSettingsNew,
                                contentDescription = "Master Power Switch",
                                tint = if (lampState.power) activeAccent else AuroraTextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = if (lampState.power) "LAMP ACTIVE" else "STANDBY",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.8.sp
                                    ),
                                    color = AuroraPureWhite
                                )
                                Text(
                                    text = "${((lampState.brightness / 255f) * 100).roundToInt()}% • ${lampState.mode.displayName}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = AuroraTextSecondary
                                )
                            }
                        }

                        Text(
                            text = if (lampState.power) "ON" else "OFF",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (lampState.power) activeAccent else AuroraTextMuted
                        )
                    }
                }

                // Push Button Gesture Simulation (Cycles Modes like Double-Tap)
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .neumorphicRaised(cornerRadius = 20.dp, elevation = 4.dp)
                        .clickable { onSimulateHardwareTouch("next_mode") }
                        .testTag("simulate_ws_power_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.TouchApp,
                        contentDescription = "Simulate Button Gesture",
                        tint = AuroraCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickFunctionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isActive: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .then(
                if (isActive) {
                    Modifier.neumorphicPressed(cornerRadius = 15.dp, accentBorder = accentColor)
                } else {
                    Modifier.neumorphicRaised(cornerRadius = 15.dp, elevation = 3.dp)
                }
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) accentColor else AuroraTextSecondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = if (isActive) AuroraPureWhite else AuroraTextSecondary
            )
        }
    }
}
