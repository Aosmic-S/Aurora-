package com.example.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LampMode
import com.example.model.LampState
import com.example.model.RgbColor
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraStatusGreen
import com.example.ui.theme.AuroraTextMuted
import com.example.ui.theme.AuroraTextPrimary
import com.example.ui.theme.AuroraWarmGold
import com.example.ui.theme.NeumorphicDarkEdge
import com.example.ui.theme.NeumorphicLightEdge
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The "Halo" Interface — Neumorphic & Minimalist 12-LED Interactive Visualizer
 * Accurately models the physical Aurora Halo Lamp v4.0:
 * - 12x WS2812B LEDs Ring on GPIO 6 running all 20 firmware algorithms in math
 * - 1x WS2812B Status LED under the button on GPIO 4 (STA Emerald / AP Cyan / Sleep Amber)
 * - Outer HSV Chromatic Track for instant 360-degree color selection
 * - Supports CW/CCW reverse orbit direction & chromatic intensity scaling
 * - Tactile Center Neumorphic Power Button (emulates GPIO 7 button)
 */
@Composable
fun InteractiveHaloVisualizer(
    lampState: LampState,
    onPowerToggle: () -> Unit,
    onColorSelected: (RgbColor) -> Unit,
    modifier: Modifier = Modifier
) {
    val targetComposeColor = lampState.color.toComposeColor()
    val animatedLampColor by animateColorAsState(
        targetValue = if (lampState.power) targetComposeColor else Color(0xFF232329),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "halo_color"
    )

    val normalizedBrightness by animateFloatAsState(
        targetValue = if (lampState.power) (lampState.brightness / 255f).coerceIn(0.1f, 1f) else 0f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "halo_brightness"
    )

    val speedDuration = remember(lampState.speed) {
        (8000 - (lampState.speed.coerceIn(1, 100) * 55)).coerceIn(2200, 8000)
    }

    // Animation transition driving the 20 continuous algorithms
    val infiniteTransition = rememberInfiniteTransition(label = "halo_algorithms")
    val animProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = speedDuration, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "anim_step"
    )

    val currentHsv = remember(lampState.color) {
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(lampState.color.r, lampState.color.g, lampState.color.b, hsv)
        hsv
    }

    val hueWheelColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .testTag("halo_interactive_wheel")
            .semantics { contentDescription = "Aurora Halo 12-LED Interactive Visualizer" }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val dx = offset.x - center.x
                    val dy = offset.y - center.y
                    val dist = hypot(dx, dy)
                    val maxRadius = size.width.coerceAtMost(size.height) / 2f
                    if (dist in (maxRadius * 0.45f)..(maxRadius * 1.02f)) {
                        val rgb = offsetToRgb(dx, dy, dist, maxRadius)
                        onColorSelected(rgb)
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val dx = change.position.x - center.x
                    val dy = change.position.y - center.y
                    val dist = hypot(dx, dy)
                    val maxRadius = size.width.coerceAtMost(size.height) / 2f
                    if (dist >= maxRadius * 0.36f) {
                        val rgb = offsetToRgb(dx, dy, dist, maxRadius)
                        onColorSelected(rgb)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f
            val chassisRadius = maxRadius * 0.92f
            val outerRingRadius = maxRadius * 0.82f
            val outerRingStroke = maxRadius * 0.095f
            val lampHaloRadius = maxRadius * 0.60f
            val lampHaloStroke = maxRadius * 0.13f

            // 1. Neumorphic Extruded Circular Chassis
            val shadowShift = 8.dp.toPx()
            drawCircle(
                color = NeumorphicDarkEdge.copy(alpha = 0.85f),
                radius = chassisRadius,
                center = Offset(center.x + shadowShift, center.y + shadowShift)
            )
            drawCircle(
                color = NeumorphicLightEdge.copy(alpha = 0.45f),
                radius = chassisRadius,
                center = Offset(center.x - shadowShift * 0.65f, center.y - shadowShift * 0.65f)
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF202026),
                        Color(0xFF17171B),
                        Color(0xFF121216)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                ),
                radius = chassisRadius,
                center = center
            )

            // 2. Outer Recessed HSV Color Selection Track
            drawCircle(
                color = NeumorphicDarkEdge,
                radius = outerRingRadius,
                center = center,
                style = Stroke(width = outerRingStroke + 5.dp.toPx())
            )
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = hueWheelColors,
                    center = center
                ),
                radius = outerRingRadius,
                center = center,
                alpha = if (lampState.power) 0.88f else 0.30f,
                style = Stroke(width = outerRingStroke)
            )

            // 3. Inner Recessed Channel for the 12 WS2812B LEDs Halo Ring
            drawCircle(
                color = Color(0xFF0E0E12),
                radius = lampHaloRadius,
                center = center,
                style = Stroke(width = lampHaloStroke + 6.dp.toPx())
            )

            // Ambient Halo Glow
            if (lampState.power && normalizedBrightness > 0.02f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedLampColor.copy(alpha = 0.34f * normalizedBrightness),
                            animatedLampColor.copy(alpha = 0.09f * normalizedBrightness),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxRadius * 0.95f
                    ),
                    radius = maxRadius * 0.95f,
                    center = center
                )
            }

            // 4. Render the 12 WS2812B NeoPixel LEDs based on the active Lighting Algorithm
            val numLeds = 12
            val ledRadius = lampHaloStroke * 0.34f
            val intensityScale = (lampState.intensity.coerceIn(10, 100) / 100f)

            for (i in 0 until numLeds) {
                val angleDeg = (i * (360f / numLeds)) - 90f
                val angleRad = Math.toRadians(angleDeg.toDouble())
                val ledCenter = Offset(
                    x = (center.x + lampHaloRadius * cos(angleRad)).toFloat(),
                    y = (center.y + lampHaloRadius * sin(angleRad)).toFloat()
                )

                val mappedIndex = if (lampState.reverse) (numLeds - 1 - i) else i
                val pixelColor = if (lampState.power) {
                    calculateNeoPixelColor(
                        index = mappedIndex,
                        total = numLeds,
                        mode = lampState.mode,
                        baseColor = lampState.color,
                        animStep = animProgress,
                        intensityScale = intensityScale
                    )
                } else {
                    Color(0xFF1E1E24)
                }

                // Diffused LED Glow
                if (lampState.power) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                pixelColor.copy(alpha = 0.85f * normalizedBrightness),
                                pixelColor.copy(alpha = 0.22f * normalizedBrightness),
                                Color.Transparent
                            ),
                            center = ledCenter,
                            radius = ledRadius * 2.25f
                        ),
                        radius = ledRadius * 2.25f,
                        center = ledCenter
                    )
                }

                // Physical WS2812B Diode Dot
                drawCircle(
                    color = pixelColor,
                    radius = ledRadius,
                    center = ledCenter
                )
                // Lens Specular Highlight
                drawCircle(
                    color = Color.White.copy(alpha = if (lampState.power) 0.6f else 0.15f),
                    radius = ledRadius * 0.45f,
                    center = Offset(ledCenter.x - ledRadius * 0.25f, ledCenter.y - ledRadius * 0.25f)
                )
            }

            // 5. Tactile HSV Knob on the Outer Color Track
            val hsvRad = (currentHsv[0] * PI / 180.0).toFloat()
            val thumbCenter = Offset(
                x = center.x + outerRingRadius * cos(hsvRad),
                y = center.y + outerRingRadius * sin(hsvRad)
            )
            drawCircle(
                color = NeumorphicDarkEdge.copy(alpha = 0.85f),
                radius = outerRingStroke * 0.74f,
                center = Offset(thumbCenter.x + 2.dp.toPx(), thumbCenter.y + 2.dp.toPx())
            )
            drawCircle(
                color = Color(0xFF232329),
                radius = outerRingStroke * 0.66f,
                center = thumbCenter
            )
            drawCircle(
                color = targetComposeColor,
                radius = outerRingStroke * 0.44f,
                center = thumbCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = outerRingStroke * 0.66f,
                center = thumbCenter,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // 6. Status LED Ring (GPIO 4) beneath the tactile power button
            val statusRadius = maxRadius * 0.32f
            val statusColor = when {
                lampState.sleepTimerMinutes > 0 -> AuroraWarmGold   // Amber when sleep timer armed
                lampState.staConnected -> AuroraStatusGreen         // Emerald when Wi-Fi STA online
                lampState.power -> AuroraCyan                       // Live Cyan when lamp active
                else -> Color(0xFF3B82F6)                           // Standby AP beacon
            }
            drawCircle(
                color = statusColor.copy(alpha = if (lampState.power) 0.50f else 0.25f),
                radius = statusRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        // 7. Center Tactile Neumorphic Power Button (Emulates GPIO 7 Push Button)
        NeumorphicCircleButton(
            onClick = onPowerToggle,
            isActive = lampState.power,
            activeColor = animatedLampColor,
            modifier = Modifier
                .size(104.dp)
                .testTag("power_toggle_button")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (lampState.nightlight && lampState.power) {
                        Icons.Default.Bedtime
                    } else {
                        Icons.Default.PowerSettingsNew
                    },
                    contentDescription = "Toggle Lamp Power",
                    tint = if (lampState.power) animatedLampColor else AuroraTextMuted,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        !lampState.power -> "OFF"
                        lampState.nightlight -> "2200K"
                        else -> "${((lampState.brightness / 255f) * 100).roundToInt()}%"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        letterSpacing = 1.sp
                    ),
                    color = if (lampState.power) AuroraTextPrimary else AuroraTextMuted
                )
            }
        }
    }
}

/**
 * Calculates the mathematical color of a single WS2812B LED (0 to 11)
 * matching the 20 algorithms in ESP32-C3 Firmware v4.0.
 */
private fun calculateNeoPixelColor(
    index: Int,
    total: Int,
    mode: LampMode,
    baseColor: RgbColor,
    animStep: Float,
    intensityScale: Float
): Color {
    val base = baseColor.toComposeColor()
    val sat = (0.4f + 0.6f * intensityScale).coerceIn(0.2f, 1f)

    return when (mode) {
        LampMode.SOLID -> base

        LampMode.RAINBOW -> {
            val hue = (animStep + (index * 360f / total)) % 360f
            Color.hsv(hue, sat, 1f)
        }

        LampMode.AURORA -> {
            val t = (animStep * 0.05f) + (index * 0.52f)
            val wave = (sin(t) + 1.0f) * 0.5f
            when {
                wave < 0.25f -> Color(0xFF5CE1E6)
                wave < 0.50f -> Color(0xFF34D399)
                wave < 0.75f -> Color(0xFFA855F7)
                else -> Color(0xFFEC4899)
            }
        }

        LampMode.BREATHE -> {
            val breath = (1f - 0.8f * intensityScale) + (0.8f * intensityScale) * ((sin(animStep * 0.06f) + 1f) * 0.5f).pow(2)
            base.copy(alpha = breath.coerceIn(0.15f, 1f))
        }

        LampMode.CANDLE -> {
            val flicker = 0.60f + 0.40f * sin((animStep * 0.35f) + (index * 1.7f)).pow(2)
            Color(
                red = (base.red * flicker).coerceIn(0f, 1f),
                green = (base.green * flicker * 0.75f).coerceIn(0f, 1f),
                blue = (base.blue * flicker * 0.25f).coerceIn(0f, 1f)
            )
        }

        LampMode.CYCLE -> {
            val hue = (animStep * 2f) % 360f
            Color.hsv(hue, sat, 1f)
        }

        LampMode.WAVE -> {
            val wave = ((sin((animStep * 0.1f) - (index * 0.5236f)) + 1f) * 0.5f).pow(2)
            base.copy(alpha = (0.12f + wave * 0.88f * intensityScale).coerceIn(0.1f, 1f))
        }

        LampMode.COMET -> {
            val head = (animStep * 0.12f) % total
            val dist = (head - index + total) % total
            val tailFactor = if (dist < 4f) (1f - dist / 4f).pow(2.2f) else 0.05f
            base.copy(alpha = (0.06f + tailFactor * 0.94f).coerceIn(0.05f, 1f))
        }

        LampMode.SPARKLE -> {
            val isSparkle = ((animStep.toInt() + index * 7) % 9) == 0
            if (isSparkle) Color.White else base.copy(alpha = 0.25f)
        }

        LampMode.EMBER -> {
            val glow = ((sin((animStep * 0.04f) + (index * 1.3f)) + 1f) * 0.5f).coerceIn(0.15f, 1f)
            Color(1f * glow, 0.28f * glow, 0.04f * glow)
        }

        LampMode.OCEAN -> {
            val swell = ((sin((animStep * 0.06f) + (index * 0.6f)) + 1f) * 0.5f)
            Color(0.08f * swell, 0.5f + 0.35f * swell, 0.85f + 0.15f * swell)
        }

        LampMode.SUNSET -> {
            val pos = ((animStep * 0.03f) + (index / 12f)) % 1f
            when {
                pos < 0.33f -> Color(0xFFFF5E62)
                pos < 0.66f -> Color(0xFFFF9966)
                else -> Color(0xFFFFE259)
            }
        }

        LampMode.THEATER -> {
            val phase = (animStep.toInt() / 4) % 3
            if ((index % 3) == phase) base else base.copy(alpha = 0.12f)
        }

        LampMode.PULSE -> {
            val cycle = (animStep.toInt() * 2) % 60
            val beat = when {
                cycle < 12 -> sin((cycle / 12f) * PI.toFloat())
                cycle in 18..27 -> sin(((cycle - 18) / 10f) * PI.toFloat()) * 0.6f
                else -> 0.08f
            }
            base.copy(alpha = beat.coerceIn(0.08f, 1f))
        }

        LampMode.PLASMA -> {
            val t = animStep * (PI.toFloat() / 180f) * 2f
            val v1 = sin(index * 0.65f + t)
            val v2 = cos(index * 0.42f - t * 1.4f)
            val combined = ((v1 + v2) * 0.25f) + 0.5f
            val hue = ((combined * 200f) + (animStep * 0.8f)) % 360f
            Color.hsv(hue, sat, 0.55f + combined * 0.45f)
        }

        LampMode.METEOR -> {
            val head = (animStep * 0.16f) % total
            val dist = (head - index + total) % total
            when {
                dist < 0.8f -> Color.White
                dist < 5.0f -> {
                    val decay = (1f - dist / 5.0f).pow(1.8f)
                    lerp(Color(0xFF0A0A14), base, decay * intensityScale)
                }
                else -> Color(0xFF14141B)
            }
        }

        LampMode.FIREWORKS -> {
            val cycle = ((animStep / 360f) * 3f) % 1f
            val burstCenter = ((animStep / 120f).toInt() * 5) % total
            val ringDist = minCircularDistance(index, burstCenter, total)
            if (cycle < 0.2f) {
                if (ringDist == 0) Color.White else Color(0xFF181820)
            } else {
                val radius = (cycle - 0.2f) * 6f
                val energy = (1f - abs(ringDist - radius) / 2.2f).coerceIn(0f, 1f) * (1f - cycle)
                val hue = ((burstCenter * 47f) + ringDist * 22f) % 360f
                Color.hsv(hue, sat, energy.coerceIn(0.06f, 1f))
            }
        }

        LampMode.BIPOLAR -> {
            val arc1 = (animStep * 0.1f) % total
            val arc2 = (arc1 + total / 2f) % total
            val d1 = minCircularFloatDistance(index.toFloat(), arc1, total.toFloat())
            val d2 = minCircularFloatDistance(index.toFloat(), arc2, total.toFloat())
            val w1 = (1f - d1 / 3.2f).coerceIn(0f, 1f).pow(1.6f)
            val w2 = (1f - d2 / 3.2f).coerceIn(0f, 1f).pow(1.6f)
            val hsv = FloatArray(3)
            AndroidColor.RGBToHSV(baseColor.r, baseColor.g, baseColor.b, hsv)
            val compColor = Color.hsv((hsv[0] + 180f) % 360f, 0.9f, 1f)
            Color(
                red = (base.red * w1 + compColor.red * w2 + 0.08f).coerceIn(0f, 1f),
                green = (base.green * w1 + compColor.green * w2 + 0.08f).coerceIn(0f, 1f),
                blue = (base.blue * w1 + compColor.blue * w2 + 0.1f).coerceIn(0f, 1f)
            )
        }

        LampMode.PENDULUM -> {
            val swingPos = ((sin(animStep * (PI.toFloat() / 180f) * 2f) + 1f) * 0.5f) * (total - 1)
            val dist = abs(index - swingPos)
            val weight = (1f - dist / 2.8f).coerceIn(0.06f, 1f).pow(1.7f)
            base.copy(alpha = weight)
        }

        LampMode.NEON_SCAN -> {
            val beamA = (animStep * 0.15f) % total
            val beamB = (total - beamA) % total
            val dA = minCircularFloatDistance(index.toFloat(), beamA, total.toFloat())
            val dB = minCircularFloatDistance(index.toFloat(), beamB, total.toFloat())
            val glowA = (1f - dA / 2.2f).coerceIn(0f, 1f).pow(2f)
            val glowB = (1f - dB / 2.2f).coerceIn(0f, 1f).pow(2f)
            val magenta = Color(0xFFEC4899)
            val cyan = Color(0xFF5CE1E6)
            Color(
                red = (cyan.red * glowA + magenta.red * glowB + 0.06f).coerceIn(0f, 1f),
                green = (cyan.green * glowA + magenta.green * glowB + 0.06f).coerceIn(0f, 1f),
                blue = (cyan.blue * glowA + magenta.blue * glowB + 0.10f).coerceIn(0f, 1f)
            )
        }

        LampMode.OFF -> Color(0xFF1E1E24)
    }
}

private fun minCircularDistance(a: Int, b: Int, total: Int): Int {
    val diff = abs(a - b)
    return minOf(diff, total - diff)
}

private fun minCircularFloatDistance(a: Float, b: Float, total: Float): Float {
    val diff = abs(a - b)
    return minOf(diff, total - diff)
}

private fun offsetToRgb(dx: Float, dy: Float, dist: Float, maxRadius: Float): RgbColor {
    var angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    if (angleDeg < 0f) angleDeg += 360f
    val normalizedDist = (dist / (maxRadius * 0.82f)).coerceIn(0.65f, 1.0f)
    val hsv = floatArrayOf(angleDeg, normalizedDist, 1.0f)
    val argb = AndroidColor.HSVToColor(hsv)
    return RgbColor(
        r = AndroidColor.red(argb),
        g = AndroidColor.green(argb),
        b = AndroidColor.blue(argb)
    )
}

/**
 * Recessed Neumorphic Vertical Brightness Slider (Range 0 - 255) on the right side of the Halo.
 */
@Composable
fun VerticalBrightnessSlider(
    brightness: Int,
    accentColor: Color,
    isPoweredOn: Boolean,
    onBrightnessChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDragging by remember { mutableStateOf(false) }
    val fraction = (brightness.coerceIn(0, 255) / 255f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = if (isDragging) 35 else 220, easing = FastOutSlowInEasing),
        label = "brightness_fill"
    )

    val activeColor by animateColorAsState(
        targetValue = if (isPoweredOn) accentColor else Color(0xFF4A4A54),
        animationSpec = tween(durationMillis = 250),
        label = "slider_accent"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.LightMode,
            contentDescription = "Maximum Brightness",
            tint = if (isPoweredOn) activeColor else AuroraTextMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .width(46.dp)
                .weight(1f)
                .neumorphicPressed(cornerRadius = 23.dp)
                .testTag("brightness_vertical_slider")
                .semantics {
                    contentDescription = "Vertical Brightness Slider, current value $brightness of 255"
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        val newFraction = 1f - (offset.y / heightPx).coerceIn(0f, 1f)
                        onBrightnessChange((newFraction * 255f).roundToInt())
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false }
                    ) { change, _ ->
                        change.consume()
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        val newFraction = 1f - (change.position.y / heightPx).coerceIn(0f, 1f)
                        onBrightnessChange((newFraction * 255f).roundToInt())
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackWidth = size.width
                val trackHeight = size.height
                val pad = 5.dp.toPx()
                val usableHeight = (trackHeight - pad * 2f).coerceAtLeast(1f)
                val fillHeight = (usableHeight * animatedFraction).coerceIn(0f, usableHeight)
                val topY = trackHeight - pad - fillHeight

                // Soft glowing column inside recessed groove
                if (fillHeight > 1f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                activeColor.copy(alpha = 0.92f),
                                activeColor.copy(alpha = 0.35f)
                            ),
                            startY = topY,
                            endY = trackHeight - pad
                        ),
                        topLeft = Offset(pad, topY),
                        size = Size(trackWidth - pad * 2f, fillHeight),
                        cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                    )
                }

                // Tactile Neumorphic Pill Cap
                val thumbY = topY.coerceIn(pad + 6.dp.toPx(), trackHeight - pad - 6.dp.toPx())
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(trackWidth * 0.30f, thumbY),
                    end = Offset(trackWidth * 0.70f, thumbY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "$brightness",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp
            ),
            color = AuroraTextPrimary
        )
    }
}
