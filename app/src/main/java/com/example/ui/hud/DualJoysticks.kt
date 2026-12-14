package com.example.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TextSecondaryMuted
import kotlin.math.hypot

/**
 * Standard RC Mode 2 Dual Virtual Joysticks:
 * - Left Stick: Vertical = Throttle (Altitude Climb/Descend), Horizontal = Yaw (Heading)
 * - Right Stick: Vertical = Pitch (Forward/Back), Horizontal = Roll (Strafe Left/Right)
 * Supports independent simultaneous multi-touch on both sticks with radial clamping and auto-center.
 */
@Composable
fun Mode2DualJoysticks(
    onLeftStickChange: (yaw: Float, throttle: Float) -> Unit,
    onRightStickChange: (roll: Float, pitch: Float) -> Unit,
    stickSize: Dp = 136.dp,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        VirtualStickPad(
            title = "THR / YAW",
            topLabel = "▲ ALT",
            bottomLabel = "▼ ALT",
            leftLabel = "◄ YAW",
            rightLabel = "YAW ►",
            accentColor = TelemetryEmerald,
            padSize = stickSize,
            testTagName = "left_joystick_thr_yaw",
            onAxisChanged = onLeftStickChange
        )

        VirtualStickPad(
            title = "PITCH / ROLL",
            topLabel = "▲ FWD",
            bottomLabel = "▼ REV",
            leftLabel = "◄ L",
            rightLabel = "R ►",
            accentColor = AviationCyan,
            padSize = stickSize,
            testTagName = "right_joystick_pitch_roll",
            onAxisChanged = onRightStickChange
        )
    }
}

@Composable
private fun VirtualStickPad(
    title: String,
    topLabel: String,
    bottomLabel: String,
    leftLabel: String,
    rightLabel: String,
    accentColor: Color,
    padSize: Dp,
    testTagName: String,
    onAxisChanged: (x: Float, y: Float) -> Unit
) {
    var knobNormalized by remember { mutableStateOf(Offset.Zero) }
    var isPressed by remember { mutableStateOf(false) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(padSize)
                .testTag(testTagName)
                .semantics { contentDescription = "Drone joystick $title" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        val maxRadius = size.width * 0.36f
                        val center = Offset(size.width / 2f, size.height / 2f)

                        fun updateFromPosition(pos: Offset) {
                            val dx = pos.x - center.x
                            val dy = pos.y - center.y
                            val dist = hypot(dx, dy)
                            val clampedDist = dist.coerceAtMost(maxRadius)
                            val nx = if (dist > 0.01f) (dx / dist) * (clampedDist / maxRadius) else 0f
                            val ny = if (dist > 0.01f) (dy / dist) * (clampedDist / maxRadius) else 0f
                            // Invert Y so dragging UP = +1.0 (Climb / Pitch Forward)
                            val norm = Offset(nx, -ny)
                            knobNormalized = norm
                            onAxisChanged(norm.x, norm.y)
                        }

                        updateFromPosition(down.position)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
                            change.consume()
                            updateFromPosition(change.position)
                        }

                        isPressed = false
                        knobNormalized = Offset.Zero
                        onAxisChanged(0f, 0f)
                    }
                }
        ) {
            Canvas(modifier = Modifier.size(padSize)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.minDimension / 2f - 4.dp.toPx()
                val innerR = outerR * 0.56f
                val maxTravel = size.minDimension * 0.36f

                // Glassy gimbal base
                drawCircle(
                    color = HudSurfaceGlass,
                    radius = outerR,
                    center = center
                )
                drawCircle(
                    color = if (isPressed) accentColor.copy(alpha = 0.75f) else HudBorderSubtle,
                    radius = outerR,
                    center = center,
                    style = Stroke(width = if (isPressed) 2.dp.toPx() else 1.2.dp.toPx())
                )

                // Inner deadzone reference ring
                drawCircle(
                    color = accentColor.copy(alpha = 0.22f),
                    radius = innerR,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Crosshair axis guides
                drawLine(
                    color = accentColor.copy(alpha = 0.24f),
                    start = Offset(center.x - outerR * 0.78f, center.y),
                    end = Offset(center.x + outerR * 0.78f, center.y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = accentColor.copy(alpha = 0.24f),
                    start = Offset(center.x, center.y - outerR * 0.78f),
                    end = Offset(center.x, center.y + outerR * 0.78f),
                    strokeWidth = 1.dp.toPx()
                )

                // Deflection vector line from center to knob
                val knobCenter = Offset(
                    center.x + knobNormalized.x * maxTravel,
                    center.y - knobNormalized.y * maxTravel
                )
                if (isPressed) {
                    drawLine(
                        color = accentColor.copy(alpha = 0.65f),
                        start = center,
                        end = knobCenter,
                        strokeWidth = 2.5.dp.toPx()
                    )
                }

                // Knurled aerospace thumb knob
                val knobR = 22.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isPressed) 0.55f else 0.28f),
                            Color.Transparent
                        ),
                        center = knobCenter,
                        radius = knobR * 1.45f
                    ),
                    radius = knobR * 1.45f,
                    center = knobCenter
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2B3D57), Color(0xFF0E1624)),
                        center = Offset(knobCenter.x - 4.dp.toPx(), knobCenter.y - 4.dp.toPx()),
                        radius = knobR
                    ),
                    radius = knobR,
                    center = knobCenter
                )
                drawCircle(
                    color = accentColor,
                    radius = knobR,
                    center = knobCenter,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = accentColor,
                    radius = 4.dp.toPx(),
                    center = knobCenter
                )
            }

            // Axis micro-labels around perimeter
            Text(
                text = topLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            )
            Text(
                text = bottomLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
            )
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
            )
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor.copy(alpha = 0.88f)
        )
    }
}
