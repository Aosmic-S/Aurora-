package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.NeumorphicSurfaceCard
import com.example.ui.components.neumorphicPressed
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.AuroraBackground
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraStatusRed
import com.example.ui.theme.AuroraSurface
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraWarmGold

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    ipInput: String,
    recentHosts: List<String>,
    isConnecting: Boolean,
    errorMessage: String?,
    onIpChanged: (String) -> Unit,
    onConnectClicked: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AuroraBackground)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            NeumorphicSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 32.dp,
                elevation = 7.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_aurora_hero_lamp_1791716423639),
                            contentDescription = "Aurora Smart LED Table Lamp",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            AuroraSurface.copy(alpha = 0.82f),
                                            AuroraSurface
                                        )
                                    )
                                )
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "A U R O R A",
                            style = MaterialTheme.typography.displayMedium.copy(
                                letterSpacing = 7.sp,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            ),
                            color = AuroraPureWhite
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "ESP32-C3 HALO LUMINANCE • V4.0",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 11.sp,
                                letterSpacing = 1.8.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = AuroraWarmGold,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Dual Connectivity (STA + AP) Overview Pills
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicPressed(cornerRadius = 16.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Wifi,
                                    contentDescription = null,
                                    tint = AuroraStatusGreen,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "STA Wi-Fi: iAosmic • aurora.local",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = AuroraTextPrimary
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.WifiTethering,
                                    contentDescription = null,
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SoftAP: Aurora-Setup (192.168.4.1 • Pass: 12345678)",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = AuroraTextSecondary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Recessed Neumorphic Input Well for IP / mDNS
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .neumorphicPressed(cornerRadius = 18.dp)
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Router,
                                    contentDescription = "Device IP",
                                    tint = AuroraWarmGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (ipInput.isEmpty()) {
                                        Text(
                                            text = "192.168.4.1 or aurora.local",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = AuroraTextMuted
                                        )
                                    }
                                    BasicTextField(
                                        value = ipInput,
                                        onValueChange = onIpChanged,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = AuroraTextPrimary
                                        ),
                                        cursorBrush = SolidColor(AuroraWarmGold),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onDone = {
                                                focusManager.clearFocus()
                                                onConnectClicked(null)
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("device_ip_input")
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Host Preset Chips
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentHosts.forEach { host ->
                                val isSelected = ipInput.trim().equals(host, ignoreCase = true)
                                val displayLabel = when (host) {
                                    "aurora.local" -> "aurora.local (STA)"
                                    "192.168.4.1" -> "192.168.4.1 (AP)"
                                    else -> host
                                }
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (isSelected) {
                                                Modifier.neumorphicPressed(
                                                    cornerRadius = 50.dp,
                                                    accentBorder = AuroraWarmGold
                                                )
                                            } else {
                                                Modifier.neumorphicRaised(
                                                    cornerRadius = 50.dp,
                                                    elevation = 2.dp
                                                )
                                            }
                                        )
                                        .clickable { onIpChanged(host) }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = displayLabel,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                        color = if (isSelected) AuroraWarmGold else AuroraTextSecondary
                                    )
                                }
                            }
                        }

                        // Error Banner
                        AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp)
                                    .neumorphicPressed(
                                        cornerRadius = 14.dp,
                                        accentBorder = AuroraStatusRed
                                    )
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Connection Error",
                                    tint = AuroraStatusRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                    color = AuroraTextPrimary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        // Connect Button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .neumorphicRaised(
                                    cornerRadius = 18.dp,
                                    elevation = 4.dp,
                                    accentGlow = AuroraWarmGold
                                )
                                .clickable(enabled = !isConnecting) {
                                    focusManager.clearFocus()
                                    onConnectClicked(null)
                                }
                                .testTag("connect_lamp_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isConnecting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = AuroraWarmGold
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "SYNCING WITH LAMP…",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 2.sp
                                        ),
                                        color = AuroraPureWhite
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = AuroraWarmGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "CONNECT",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 3.sp
                                        ),
                                        color = AuroraPureWhite
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Quick Pair Button (Default AP or Local Simulator)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !isConnecting) {
                                    focusManager.clearFocus()
                                    onConnectClicked("192.168.4.1")
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("pair_virtual_esp32_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(AuroraStatusGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Pair Default AP Gateway (192.168.4.1)",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = AuroraTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
