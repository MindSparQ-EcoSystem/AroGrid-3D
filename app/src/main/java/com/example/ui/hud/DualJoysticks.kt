package com.example.ui.hud

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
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
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Dronelix-Inspired Tactile RC Mode 2 Dual Virtual Joysticks:
 * - Zero-lag pointer tracking with smooth floating origin inside center zone
 * - Glowing directional thrust chevrons (▲ ▼ ◄ ►) illuminating proportionally with stick deflection
 * - Spring-return visual gimbal snap on release while zeroing flight input immediately
 * - Crisp tactile haptic tick on grab & release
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
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val knobAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isPressed by remember { mutableStateOf(false) }

    val chevronPath = remember { Path() }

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
                        runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

                        val maxRadius = size.width * 0.36f
                        val padCenter = Offset(size.width / 2f, size.height / 2f)
                        val downDist = hypot(down.position.x - padCenter.x, down.position.y - padCenter.y)
                        // Floating center within inner 24% so gentle thumb touch starts at 0 without jump
                        val effectiveOrigin = if (downDist < size.width * 0.24f) down.position else padCenter

                        fun updateFromPosition(pos: Offset) {
                            val dx = pos.x - effectiveOrigin.x
                            val dy = pos.y - effectiveOrigin.y
                            val dist = hypot(dx, dy)
                            val clampedDist = dist.coerceAtMost(maxRadius)
                            val nx = if (dist > 0.01f) (dx / dist) * (clampedDist / maxRadius) else 0f
                            val ny = if (dist > 0.01f) (dy / dist) * (clampedDist / maxRadius) else 0f
                            val norm = Offset(nx, -ny)
                            scope.launch { knobAnim.snapTo(norm) }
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
                        onAxisChanged(0f, 0f)
                        runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                        scope.launch {
                            knobAnim.animateTo(
                                targetValue = Offset.Zero,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessHigh
                                )
                            )
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.size(padSize)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.minDimension / 2f - 4.dp.toPx()
                val innerR = outerR * 0.56f
                val maxTravel = size.minDimension * 0.36f
                val norm = knobAnim.value

                // Glassy gimbal base
                drawCircle(color = HudSurfaceGlass, radius = outerR, center = center)
                drawCircle(
                    color = if (isPressed) accentColor.copy(alpha = 0.85f) else HudBorderSubtle,
                    radius = outerR,
                    center = center,
                    style = Stroke(width = if (isPressed) 2.2.dp.toPx() else 1.2.dp.toPx())
                )

                // Inner deadzone reference ring
                drawCircle(
                    color = accentColor.copy(alpha = if (isPressed) 0.36f else 0.22f),
                    radius = innerR,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Crosshair axis guides
                drawLine(
                    color = accentColor.copy(alpha = 0.22f),
                    start = Offset(center.x - outerR * 0.78f, center.y),
                    end = Offset(center.x + outerR * 0.78f, center.y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = accentColor.copy(alpha = 0.22f),
                    start = Offset(center.x, center.y - outerR * 0.78f),
                    end = Offset(center.x, center.y + outerR * 0.78f),
                    strokeWidth = 1.dp.toPx()
                )

                // Dronelix-inspired glowing directional thrust chevrons inside stick pad
                val chevDist = outerR * 0.70f
                val chevSize = 6.dp.toPx()

                fun drawDirChevron(dirX: Float, dirY: Float, intensity: Float) {
                    val alpha = (0.14f + intensity * 0.78f).coerceIn(0.14f, 0.92f)
                    val cx = center.x + dirX * chevDist
                    val cy = center.y + dirY * chevDist
                    val px = -dirY
                    val py = dirX
                    chevronPath.reset()
                    chevronPath.moveTo(cx + dirX * chevSize, cy + dirY * chevSize)
                    chevronPath.lineTo(cx - dirX * chevSize * 0.4f + px * chevSize, cy - dirY * chevSize * 0.4f + py * chevSize)
                    chevronPath.lineTo(cx - dirX * chevSize * 0.4f - px * chevSize, cy - dirY * chevSize * 0.4f - py * chevSize)
                    chevronPath.close()
                    drawPath(path = chevronPath, color = accentColor.copy(alpha = alpha))
                }

                drawDirChevron(0f, -1f, norm.y.coerceAtLeast(0f))
                drawDirChevron(0f, 1f, (-norm.y).coerceAtLeast(0f))
                drawDirChevron(-1f, 0f, (-norm.x).coerceAtLeast(0f))
                drawDirChevron(1f, 0f, norm.x.coerceAtLeast(0f))

                // Deflection vector line from center to knob
                val knobCenter = Offset(
                    center.x + norm.x * maxTravel,
                    center.y - norm.y * maxTravel
                )
                if (isPressed || abs(norm.x) > 0.02f || abs(norm.y) > 0.02f) {
                    drawLine(
                        color = accentColor.copy(alpha = 0.72f),
                        start = center,
                        end = knobCenter,
                        strokeWidth = 2.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Knurled aerospace thumb knob
                val knobR = 22.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isPressed) 0.62f else 0.28f),
                            Color.Transparent
                        ),
                        center = knobCenter,
                        radius = knobR * 1.48f
                    ),
                    radius = knobR * 1.48f,
                    center = knobCenter
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2E4260), Color(0xFF0E1624)),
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
                    style = Stroke(width = 2.1.dp.toPx())
                )
                drawCircle(
                    color = accentColor,
                    radius = 4.2.dp.toPx(),
                    center = knobCenter
                )
            }

            // Axis micro-labels around perimeter
            Text(
                text = topLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
            )
            Text(
                text = bottomLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
            )
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp)
            )
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor.copy(alpha = 0.88f)
        )
    }
}
