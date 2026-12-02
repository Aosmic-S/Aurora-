package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LampState
import com.example.model.LightingScene
import com.example.model.SoundSyncState
import com.example.model.SunriseAlarm
import com.example.ui.components.NeumorphicSurfaceCard
import com.example.ui.components.neumorphicPressed
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraSurfaceElevated
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraWarmGold
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private val sceneCategories = listOf(
    "all" to "All",
    "cozy" to "Cozy",
    "nature" to "Nature",
    "cosmic" to "Cosmic",
    "focus" to "Focus",
    "night" to "Night",
    "party" to "Party",
    "custom" to "Custom"
)

@Composable
fun ScenesScreen(
    currentLampState: LampState,
    scenes: List<LightingScene>,
    currentKelvin: Int,
    soundSync: SoundSyncState,
    sunriseAlarm: SunriseAlarm,
    onApplyScene: (LightingScene) -> Unit,
    onSaveCustomScene: (String, String, String) -> Unit,
    onDeleteCustomScene: (String) -> Unit,
    onKelvinChange: (Int) -> Unit,
    onToggleSoundSync: (Boolean) -> Unit,
    onSoundSensitivityChange: (Float) -> Unit,
    onToggleSunriseAlarm: (Boolean) -> Unit,
    onUpdateSunriseConfig: (Int, Int, Int) -> Unit,
    onPreviewSunrise: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var newSceneName by remember { mutableStateOf("") }
    var newSceneDesc by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("all") }

    val filteredScenes = remember(scenes, selectedCategory) {
        if (selectedCategory == "all") scenes
        else scenes.filter { it.iconCategory.equals(selectedCategory, ignoreCase = true) }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = {
                Text(
                    text = "Save Current Ambient Scene",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = AuroraPureWhite
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Current State: ${currentLampState.mode.displayName} • ${((currentLampState.brightness / 255f) * 100).roundToInt()}% brightness",
                        style = MaterialTheme.typography.bodySmall,
                        color = AuroraTextSecondary
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicPressed(cornerRadius = 14.dp)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (newSceneName.isEmpty()) {
                            Text("Scene Name (e.g. Midnight Reading)", style = MaterialTheme.typography.bodyMedium, color = AuroraTextMuted)
                        }
                        BasicTextField(
                            value = newSceneName,
                            onValueChange = { newSceneName = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = AuroraPureWhite),
                            cursorBrush = SolidColor(AuroraCyan),
                            modifier = Modifier.fillMaxWidth().testTag("custom_scene_name_input")
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .neumorphicPressed(cornerRadius = 14.dp)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (newSceneDesc.isEmpty()) {
                            Text("Description (Optional)", style = MaterialTheme.typography.bodyMedium, color = AuroraTextMuted)
                        }
                        BasicTextField(
                            value = newSceneDesc,
                            onValueChange = { newSceneDesc = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = AuroraPureWhite),
                            cursorBrush = SolidColor(AuroraCyan),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCustomScene(newSceneName, newSceneDesc, "custom")
                        showSaveDialog = false
                        newSceneName = ""
                        newSceneDesc = ""
                    },
                    modifier = Modifier.testTag("save_scene_confirm_btn")
                ) {
                    Text("Save Scene", color = AuroraCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = AuroraTextMuted)
                }
            },
            containerColor = AuroraSurfaceElevated,
            shape = RoundedCornerShape(24.dp)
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AMBIENCE & SCENES",
                        style = MaterialTheme.typography.titleLarge.copy(
                            letterSpacing = 4.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = AuroraPureWhite
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Curated Lighting Environments (${scenes.size})",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                        color = AuroraTextMuted
                    )
                }

                Box(
                    modifier = Modifier
                        .neumorphicRaised(cornerRadius = 20.dp, elevation = 3.dp, accentGlow = AuroraCyan)
                        .clickable { showSaveDialog = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("add_custom_scene_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Save Scene",
                            tint = AuroraCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Save State",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = AuroraPureWhite
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 1. Color Temperature (CCT Kelvin) Card
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Thermostat,
                                contentDescription = null,
                                tint = AuroraWarmGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "WHITE TEMPERATURE",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                                color = AuroraTextSecondary
                            )
                        }

                        Text(
                            text = "${currentKelvin}K",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = AuroraWarmGold
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Kelvin Gradient Track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color(0xFFFF9329),
                                        Color(0xFFFFD199),
                                        Color(0xFFFFF2E6),
                                        Color(0xFFE8F2FF),
                                        Color(0xFFCCE2FF)
                                    )
                                )
                            )
                    )

                    Slider(
                        value = currentKelvin.toFloat(),
                        onValueChange = { onKelvinChange(it.roundToInt()) },
                        valueRange = 2000f..6500f,
                        colors = SliderDefaults.colors(
                            thumbColor = AuroraPureWhite,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("2000K Candle", style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = AuroraTextMuted)
                        Text("4000K Neutral", style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = AuroraTextMuted)
                        Text("6500K Daylight", style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = AuroraTextMuted)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 2. Sound-Reactive "Audio Halo" Mode Card
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "SOUND-REACTIVE HALO",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 1.8.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = AuroraPureWhite
                                )
                                Text(
                                    text = "Dynamic beat & rhythm sync",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = AuroraTextSecondary
                                )
                            }
                        }

                        Switch(
                            checked = soundSync.isEnabled,
                            onCheckedChange = { onToggleSoundSync(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AuroraPureWhite,
                                checkedTrackColor = AuroraCyan,
                                uncheckedTrackColor = Color(0xFF24242C),
                                uncheckedThumbColor = AuroraTextMuted
                            ),
                            modifier = Modifier.testTag("sound_sync_toggle")
                        )
                    }

                    if (soundSync.isEnabled) {
                        Spacer(modifier = Modifier.height(14.dp))
                        // Spectrum Visualizer Canvas
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .neumorphicPressed(cornerRadius = 12.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            val bars = 12
                            val spacing = size.width / bars
                            val barWidth = spacing * 0.56f
                            val energy = ((soundSync.currentDecibels - 28f) / 60f).coerceIn(0.15f, 1f)
                            for (b in 0 until bars) {
                                val wave = abs(sin(b * 0.65f + soundSync.currentDecibels * 0.14f))
                                val h = (size.height * (0.2f + 0.8f * energy * wave)).coerceIn(4f, size.height)
                                val x = b * spacing + (spacing - barWidth) / 2f
                                drawRoundRect(
                                    color = if (b % 2 == 0) AuroraCyan else AuroraWarmGold,
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barWidth, h),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(AuroraStatusGreen)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Gain Sensitivity (${(soundSync.sensitivity * 100).roundToInt()}%)",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = AuroraTextPrimary
                                )
                            }
                            Text(
                                text = "${soundSync.currentDecibels.roundToInt()} dB",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = AuroraCyan
                                )
                            )
                        }

                        Slider(
                            value = soundSync.sensitivity,
                            onValueChange = { onSoundSensitivityChange(it) },
                            valueRange = 0.2f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = AuroraPureWhite,
                                activeTrackColor = AuroraCyan,
                                inactiveTrackColor = Color(0xFF24242C)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Sunrise Wake Simulation Card
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                elevation = 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.WbSunny,
                                contentDescription = null,
                                tint = AuroraWarmGold,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "SUNRISE WAKE HORIZON",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 1.8.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = AuroraPureWhite
                                )
                                Text(
                                    text = String.format(
                                        java.util.Locale.US,
                                        "%02d:%02d • %dm gradual warm fade",
                                        sunriseAlarm.hour,
                                        sunriseAlarm.minute,
                                        sunriseAlarm.durationMinutes
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = AuroraTextSecondary
                                )
                            }
                        }

                        Switch(
                            checked = sunriseAlarm.isEnabled,
                            onCheckedChange = { onToggleSunriseAlarm(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AuroraPureWhite,
                                checkedTrackColor = AuroraWarmGold,
                                uncheckedTrackColor = Color(0xFF24242C),
                                uncheckedThumbColor = AuroraTextMuted
                            ),
                            modifier = Modifier.testTag("sunrise_alarm_toggle")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(6 to 30, 7 to 0, 7 to 30, 8 to 0).forEach { (h, m) ->
                            val isSelected = sunriseAlarm.hour == h && sunriseAlarm.minute == m
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .then(
                                        if (isSelected) {
                                            Modifier.neumorphicPressed(cornerRadius = 12.dp, accentBorder = AuroraWarmGold)
                                        } else {
                                            Modifier.neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                        }
                                    )
                                    .clickable {
                                        onUpdateSunriseConfig(h, m, sunriseAlarm.durationMinutes)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = String.format(java.util.Locale.US, "%02d:%02d", h, m),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 11.sp
                                    ),
                                    color = if (isSelected) AuroraWarmGold else AuroraTextSecondary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 15, 30).forEach { dur ->
                                val isDur = sunriseAlarm.durationMinutes == dur
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .then(
                                            if (isDur) {
                                                Modifier.neumorphicPressed(cornerRadius = 10.dp, accentBorder = AuroraWarmGold)
                                            } else {
                                                Modifier.neumorphicRaised(cornerRadius = 10.dp, elevation = 2.dp)
                                            }
                                        )
                                        .clickable {
                                            onUpdateSunriseConfig(sunriseAlarm.hour, sunriseAlarm.minute, dur)
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${dur}m ramp",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (isDur) AuroraWarmGold else AuroraTextMuted
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .neumorphicRaised(cornerRadius = 10.dp, elevation = 2.dp, accentGlow = AuroraWarmGold)
                                .clickable { onPreviewSunrise() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Preview",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = AuroraWarmGold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 4. Mood Presets + Category Filter
            Text(
                text = "MOOD PRESETS",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
                color = AuroraTextSecondary
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sceneCategories.forEach { (key, label) ->
                    val isSelected = selectedCategory == key
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .then(
                                if (isSelected) {
                                    Modifier.neumorphicPressed(cornerRadius = 12.dp, accentBorder = AuroraCyan)
                                } else {
                                    Modifier.neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp)
                                }
                            )
                            .clickable { selectedCategory = key }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (isSelected) AuroraCyan else AuroraTextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                filteredScenes.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { scene ->
                            val sceneColor = scene.lampState.color.toComposeColor()
                            val isActiveScene = currentLampState.power &&
                                currentLampState.mode == scene.lampState.mode &&
                                currentLampState.color == scene.lampState.color
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (isActiveScene) {
                                            Modifier.neumorphicPressed(cornerRadius = 20.dp, accentBorder = sceneColor)
                                        } else {
                                            Modifier.neumorphicRaised(cornerRadius = 20.dp, elevation = 4.dp)
                                        }
                                    )
                                    .clickable { onApplyScene(scene) }
                                    .padding(16.dp)
                                    .testTag("scene_card_${scene.id}")
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(sceneColor)
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = scene.lampState.mode.displayName,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = AuroraCyan
                                            )
                                            if (scene.isCustom) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Delete Custom Scene",
                                                    tint = AuroraTextMuted,
                                                    modifier = Modifier
                                                        .size(15.dp)
                                                        .clickable { onDeleteCustomScene(scene.id) }
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    Text(
                                        text = scene.name,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        ),
                                        color = AuroraPureWhite
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = scene.description,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                                        color = AuroraTextMuted,
                                        maxLines = 2
                                    )
                                }
                            }
                        }

                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
