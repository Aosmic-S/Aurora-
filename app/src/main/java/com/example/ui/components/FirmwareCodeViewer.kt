package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AuroraBackground
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraPureWhite
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraTextSecondary
import com.example.ui.theme.AuroraWarmGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Interactive ESP32-C3 Firmware Code Viewer Dialog / Bottom Sheet
 * Displays the complete v4.0.0 production Arduino IDE .ino firmware (2,354 lines),
 * Dual AP+STA configuration, pinout reference, section filters, search, and clipboard copy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirmwareCodeViewerSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    var firmwareCode by remember { mutableStateOf<String?>(null) }
    var codeLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedSection by remember { mutableStateOf("ALL") }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val loaded = runCatching {
                context.assets.open("Aurora_Halo_Lamp.ino").bufferedReader().use { it.readText() }
            }.getOrNull() ?: "// Aurora Halo Lamp ESP32-C3 Firmware\n// Unable to load from assets"
            firmwareCode = loaded
            codeLines = loaded.lines()
            isLoading = false
        }
    }

    val filteredLines = remember(codeLines, searchQuery, selectedSection) {
        val base = when (selectedSection) {
            "DUAL WIFI" -> codeLines.filter {
                it.contains("WIFI_AP_STA") || it.contains("staSsid") || it.contains("iAosmic") ||
                    it.contains("Aurora-Setup") || it.contains("maintainDualWiFi") || it.contains("/api/wifi")
            }
            "PINOUT" -> codeLines.filter { it.contains("PIN_") || it.contains("GPIO") || it.contains("WS2812B") }
            "20 EFFECTS" -> codeLines.filter { it.contains("effect") || it.contains("MODE_") || it.contains("LightingMode") }
            "REST API" -> codeLines.filter { it.contains("webServer.on") || it.contains("/api/") }
            "WEB DASHBOARD" -> codeLines.filter { it.contains("INDEX_HTML") || it.contains("halo-wrapper") || it.contains("<script>") }
            "BUTTON" -> codeLines.filter { it.contains("processButtonInput") || it.contains("buttonState") || it.contains("DeepSleep") }
            else -> codeLines
        }

        if (searchQuery.isBlank()) {
            base
        } else {
            base.filter { it.contains(searchQuery, ignoreCase = true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = AuroraBackground,
        contentColor = AuroraTextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // Header: Title & Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(AuroraCyan.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Aurora_Halo_Lamp.ino",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 15.sp
                            ),
                            color = AuroraPureWhite
                        )
                        Text(
                            text = "ESP32-C3 Firmware • v4.0.0 (${codeLines.size} Lines)",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraTextSecondary
                        )
                    }
                }

                IconButton(
                    onClick = onDismissRequest,
                    modifier = Modifier.testTag("close_firmware_sheet")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = AuroraTextMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Hardware Pinout & Dual-WiFi Quick Reference Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicPressed(cornerRadius = 18.dp)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "MCU: ESP32-C3 (AP+STA)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = AuroraWarmGold
                        )
                        Text(
                            text = "Ring: 12x WS2812B (GPIO 6)",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraTextSecondary
                        )
                        Text(
                            text = "STA: iAosmic • AP: Aurora-Setup",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraCyan
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Status: 1x WS2812B (GPIO 4)",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraTextSecondary
                        )
                        Text(
                            text = "Button: Active-Low (GPIO 7)",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraTextSecondary
                        )
                        Text(
                            text = "20 Effects • REST + WS",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AuroraStatusGreen
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Action: Copy Full Code Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .neumorphicRaised(cornerRadius = 16.dp, elevation = 4.dp, accentGlow = AuroraCyan)
                    .clickable {
                        val fullCode = firmwareCode
                        if (!fullCode.isNullOrBlank()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("Aurora_Halo_Lamp.ino", fullCode)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Copied full Arduino .ino firmware (${codeLines.size} lines)!", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .testTag("copy_full_firmware_btn"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        tint = AuroraCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "COPY FULL .INO CODE (${codeLines.size} LINES)",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = AuroraPureWhite
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search Bar & Filter Section Chips
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .neumorphicPressed(cornerRadius = 14.dp)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = AuroraTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search inside firmware code…",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = AuroraTextMuted
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = AuroraPureWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(AuroraCyan),
                            modifier = Modifier.fillMaxWidth().testTag("firmware_search_input")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Section Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL", "DUAL WIFI", "PINOUT", "20 EFFECTS", "REST API", "WEB DASHBOARD", "BUTTON").forEach { sec ->
                    val isSelected = selectedSection == sec
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .then(
                                if (isSelected) {
                                    Modifier.neumorphicRaised(cornerRadius = 12.dp, elevation = 2.dp, accentGlow = AuroraCyan)
                                } else {
                                    Modifier.neumorphicPressed(cornerRadius = 12.dp)
                                }
                            )
                            .clickable { selectedSection = sec }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = sec,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp
                            ),
                            color = if (isSelected) AuroraPureWhite else AuroraTextMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Code Content Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0A0A0D))
                    .padding(12.dp)
            ) {
                if (isLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = AuroraCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                } else {
                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(filteredLines) { index, line ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp)
                            ) {
                                Text(
                                    text = String.format("%4d ", index + 1),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = Color(0xFF4A4A58)
                                    ),
                                    modifier = Modifier.width(38.dp)
                                )
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = when {
                                            line.trimStart().startsWith("//") || line.trimStart().startsWith("/*") || line.trimStart().startsWith("*") -> Color(0xFF6B7280)
                                            line.contains("#define") || line.contains("#include") -> AuroraCyan
                                            line.contains("void") || line.contains("bool") || line.contains("uint8_t") || line.contains("int") -> AuroraWarmGold
                                            line.contains("http://") || line.contains("ws://") || line.contains("api/") -> AuroraStatusGreen
                                            else -> AuroraTextPrimary
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
