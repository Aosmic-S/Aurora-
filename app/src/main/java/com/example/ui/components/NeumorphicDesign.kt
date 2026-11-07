package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AuroraSurface
import com.example.ui.theme.AuroraSurfaceRecessed
import com.example.ui.theme.NeumorphicDarkEdge
import com.example.ui.theme.NeumorphicLightEdge

/**
 * Draws a raised dark-neumorphic dual-shadow extrusion around a rounded rectangle:
 * - Soft top-left highlight offset
 * - Deep bottom-right shadow offset
 * - Diagonal specular rim bevel
 */
fun Modifier.neumorphicRaised(
    cornerRadius: Dp = 24.dp,
    elevation: Dp = 5.dp,
    surfaceColor: Color = AuroraSurface,
    accentGlow: Color? = null
): Modifier = this
    .drawBehind {
        val radiusPx = cornerRadius.toPx()
        val offsetPx = elevation.toPx()

        // 1. Bottom-right dark shadow
        drawRoundRect(
            color = NeumorphicDarkEdge.copy(alpha = 0.88f),
            topLeft = Offset(offsetPx, offsetPx),
            size = size,
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )

        // 2. Top-left subtle highlight
        drawRoundRect(
            color = NeumorphicLightEdge.copy(alpha = 0.55f),
            topLeft = Offset(-offsetPx * 0.65f, -offsetPx * 0.65f),
            size = size,
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )

        // 3. Optional subtle ambient glow when active
        if (accentGlow != null) {
            drawRoundRect(
                color = accentGlow.copy(alpha = 0.12f),
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        }
    }
    .clip(RoundedCornerShape(cornerRadius))
    .background(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF212126),
                surfaceColor,
                Color(0xFF161619)
            ),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    )
    .drawWithContent {
        drawContent()
        val radiusPx = cornerRadius.toPx()
        val strokePx = 1.dp.toPx()
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    NeumorphicLightEdge.copy(alpha = 0.7f),
                    Color.Transparent,
                    NeumorphicDarkEdge.copy(alpha = 0.85f)
                )
            ),
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(size.width - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = strokePx)
        )
    }

/**
 * Draws a sunken / concave dark-neumorphic well (recessed groove for inputs, sliders, segmented tracks).
 */
fun Modifier.neumorphicPressed(
    cornerRadius: Dp = 20.dp,
    recessedColor: Color = AuroraSurfaceRecessed,
    accentBorder: Color? = null
): Modifier = this
    .clip(RoundedCornerShape(cornerRadius))
    .background(
        brush = Brush.linearGradient(
            colors = listOf(
                NeumorphicDarkEdge,
                recessedColor,
                Color(0xFF19191E)
            ),
            start = Offset.Zero,
            end = Offset(0f, Float.POSITIVE_INFINITY)
        )
    )
    .drawWithContent {
        drawContent()
        val radiusPx = cornerRadius.toPx()
        val strokePx = 1.2.dp.toPx()
        // Inner top-left dark shadow & bottom-right light rim
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = if (accentBorder != null) {
                    listOf(
                        accentBorder.copy(alpha = 0.55f),
                        accentBorder.copy(alpha = 0.25f)
                    )
                } else {
                    listOf(
                        NeumorphicDarkEdge.copy(alpha = 0.95f),
                        Color.Transparent,
                        NeumorphicLightEdge.copy(alpha = 0.65f)
                    )
                }
            ),
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(size.width - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = strokePx)
        )
    }

@Composable
fun NeumorphicSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    elevation: Dp = 5.dp,
    isPressed: Boolean = false,
    accentGlow: Color? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit
) {
    val appliedModifier = if (isPressed) {
        modifier.neumorphicPressed(cornerRadius = cornerRadius, accentBorder = accentGlow)
    } else {
        modifier.neumorphicRaised(cornerRadius = cornerRadius, elevation = elevation, accentGlow = accentGlow)
    }

    Box(
        modifier = appliedModifier,
        contentAlignment = contentAlignment,
        content = content
    )
}

@Composable
fun NeumorphicCircleButton(
    onClick: () -> Unit,
    isActive: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val borderGlow by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.65f) else NeumorphicLightEdge,
        animationSpec = tween(durationMillis = 250),
        label = "neu_circle_border"
    )

    Box(
        modifier = modifier
            .drawBehind {
                val radius = size.minDimension / 2f
                val shift = 5.dp.toPx()
                // Dark drop shadow (bottom-right)
                drawCircle(
                    color = NeumorphicDarkEdge.copy(alpha = 0.9f),
                    radius = radius,
                    center = Offset(center.x + shift, center.y + shift)
                )
                // Soft top-left highlight
                drawCircle(
                    color = NeumorphicLightEdge.copy(alpha = 0.6f),
                    radius = radius,
                    center = Offset(center.x - shift * 0.6f, center.y - shift * 0.6f)
                )
            }
            .clip(CircleShape)
            .background(
                brush = Brush.linearGradient(
                    colors = if (isActive) {
                        listOf(Color(0xFF131316), Color(0xFF1E1E24))
                    } else {
                        listOf(Color(0xFF232329), Color(0xFF16161A))
                    }
                )
            )
            .drawWithContent {
                drawContent()
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = if (isActive) {
                            listOf(borderGlow, borderGlow.copy(alpha = 0.2f))
                        } else {
                            listOf(NeumorphicLightEdge, NeumorphicDarkEdge)
                        }
                    ),
                    radius = (size.minDimension / 2f) - 1.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}
