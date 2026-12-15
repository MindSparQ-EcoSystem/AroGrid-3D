package com.example.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import com.example.engine.AerialRingGate
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.GeodeticMath
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.TelemetryEmerald
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Reusable zero-allocation scratch buffers for 60 FPS Draw-only 3D rendering.
 */
private class DroneRenderScratch {
    val conePath = Path()
    val ringPath = Path()
    val wedgePath = Path()
    val lowerPath = Path()
    val upperPath = Path()
    val wallPath = Path()
    val gatePath = Path()
    val innerGatePath = Path()
    val arrowPath = Path()
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))

    // Fixed scratch projection arrays (eliminates per-frame object allocations)
    val armX = FloatArray(4)
    val armY = FloatArray(4)
    val armDepth = FloatArray(4)
    val armScale = FloatArray(4)
    val armOrder = IntArray(4) { it }

    val lowerX = FloatArray(5)
    val lowerY = FloatArray(5)
    val lowerDepth = FloatArray(5)
    val upperX = FloatArray(5)
    val upperY = FloatArray(5)
    val upperDepth = FloatArray(5)
    val quadOrder = IntArray(5) { it }
    val quadDepth = FloatArray(5)

    // 24-point 3D drone screen trail ribbon ring buffer
    val ribbonX = FloatArray(24)
    val ribbonY = FloatArray(24)
    var ribbonCount = 0
    var ribbonHead = 0
    var lastRibbonTime = -1f

    // Temporary out tuple for projectPoint
    var outX = 0f
    var outY = 0f
    var outDepth = 0f
    var outScale = 1f

    val ringTextPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
        isAntiAlias = true
    }
}

private val ARM_X = floatArrayOf(0.96f, -0.96f, 0.96f, -0.96f)
private val ARM_Y = floatArrayOf(0.94f, 0.94f, -0.94f, -0.94f)
private val ARM_Z = floatArrayOf(0.08f, 0.08f, 0.05f, 0.05f)
private val ARM_SPIN = floatArrayOf(1f, -1f, -1f, 1f)

private val LOWER_X = floatArrayOf(0f, 0.44f, 0.32f, -0.32f, -0.44f)
private val LOWER_Y = floatArrayOf(0.84f, 0.16f, -0.74f, -0.74f, 0.16f)
private val LOWER_Z = floatArrayOf(-0.15f, -0.15f, -0.15f, -0.15f, -0.15f)

private val UPPER_X = floatArrayOf(0f, 0.34f, 0.24f, -0.24f, -0.34f)
private val UPPER_Y = floatArrayOf(0.70f, 0.14f, -0.60f, -0.60f, 0.14f)
private val UPPER_Z = floatArrayOf(0.28f, 0.28f, 0.26f, 0.26f, 0.28f)

private val SIDE_WALL_COLORS = arrayOf(
    Color(0xFF263852),
    Color(0xFF1B273A),
    Color(0xFF141E2D),
    Color(0xFF1B273A),
    Color(0xFF263852)
)

/**
 * Dronelix-Grade 60 FPS Zero-Allocation 3D Drone & Aerial Slalom Ring Renderer.
 * Reads high-frequency StateFlow & camera providers strictly inside Canvas.onDraw so parent
 * Compose trees never recompose at 60 Hz.
 */
@Composable
fun Drone3DOverlay(
    telemetryFlow: StateFlow<DroneTelemetry>,
    groundAnchorProvider: () -> Offset?,
    cameraTiltProvider: () -> Float,
    cameraBearingProvider: () -> Float,
    cameraZoomProvider: () -> Float,
    cameraMode: CameraFollowMode = CameraFollowMode.CHASE_3D,
    aerialRings: List<AerialRingGate> = emptyList(),
    activeRingIndex: Int = 0,
    lastRingPassEpochMs: Long = 0L,
    ringScreenCoords: FloatArray? = null,
    modifier: Modifier = Modifier
) {
    var animTimeSec by remember { mutableFloatStateOf(0f) }
    val scratch = remember { DroneRenderScratch() }

    LaunchedEffect(Unit) {
        val startNanos = System.nanoTime()
        while (isActive) {
            withFrameNanos { now ->
                animTimeSec = (now - startNanos) / 1_000_000_000f
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val telemetry = telemetryFlow.value
        val cameraTiltDeg = cameraTiltProvider()
        val cameraBearingDeg = cameraBearingProvider()
        val cameraZoom = cameraZoomProvider()

        if (aerialRings.isNotEmpty() && ringScreenCoords != null) {
            draw3DAerialRings(
                telemetry = telemetry,
                aerialRings = aerialRings,
                activeRingIndex = activeRingIndex,
                lastRingPassEpochMs = lastRingPassEpochMs,
                ringScreenCoords = ringScreenCoords,
                cameraTiltDeg = cameraTiltDeg,
                cameraBearingDeg = cameraBearingDeg,
                cameraZoom = cameraZoom,
                animTimeSec = animTimeSec,
                s = scratch
            )
        }

        if (cameraMode == CameraFollowMode.FPV_COCKPIT) {
            drawFpvCockpitHud(telemetry, animTimeSec)
            return@Canvas
        }

        val anchor = groundAnchorProvider() ?: Offset(size.width / 2f, size.height * 0.62f)
        if (anchor.x < -260f || anchor.x > size.width + 260f ||
            anchor.y < -260f || anchor.y > size.height + 300f
        ) {
            return@Canvas
        }

        drawProjected3DDrone(
            telemetry = telemetry,
            groundAnchor = anchor,
            cameraTiltDeg = cameraTiltDeg,
            cameraBearingDeg = cameraBearingDeg,
            cameraZoom = cameraZoom,
            animTimeSec = animTimeSec,
            s = scratch
        )
    }
}

private fun DrawScope.drawFpvCockpitHud(telemetry: DroneTelemetry, animTimeSec: Float) {
    val cx = size.width / 2f
    val cy = size.height * 0.48f
    val r = (size.minDimension * 0.22f).coerceIn(72f * density, 140f * density)

    rotate(degrees = -telemetry.rollDeg, pivot = Offset(cx, cy)) {
        val pitchOffset = (telemetry.pitchDeg / 35f) * r * 0.85f
        drawLine(AviationCyan.copy(alpha = 0.80f), Offset(cx - r, cy + pitchOffset), Offset(cx - r * 0.28f, cy + pitchOffset), strokeWidth = 2.2f * density, cap = StrokeCap.Round)
        drawLine(AviationCyan.copy(alpha = 0.80f), Offset(cx + r * 0.28f, cy + pitchOffset), Offset(cx + r, cy + pitchOffset), strokeWidth = 2.2f * density, cap = StrokeCap.Round)
        val yUp = cy + pitchOffset - r * 0.42f
        val yDn = cy + pitchOffset + r * 0.42f
        drawLine(TelemetryEmerald.copy(alpha = 0.6f), Offset(cx - r * 0.48f, yUp), Offset(cx - r * 0.18f, yUp), strokeWidth = 1.5f * density)
        drawLine(TelemetryEmerald.copy(alpha = 0.6f), Offset(cx + r * 0.18f, yUp), Offset(cx + r * 0.48f, yUp), strokeWidth = 1.5f * density)
        drawLine(CautionAmber.copy(alpha = 0.6f), Offset(cx - r * 0.48f, yDn), Offset(cx - r * 0.18f, yDn), strokeWidth = 1.5f * density)
        drawLine(CautionAmber.copy(alpha = 0.6f), Offset(cx + r * 0.18f, yDn), Offset(cx + r * 0.48f, yDn), strokeWidth = 1.5f * density)
    }

    // High-speed FPV peripheral airflow streaks
    if (telemetry.groundSpeedMs > 28f) {
        val streakAlpha = ((telemetry.groundSpeedMs - 28f) / 100f).coerceIn(0.15f, 0.65f)
        for (i in 0 until 8) {
            val angle = (i / 8f) * 2f * PI.toFloat() + 0.35f
            val phase = (animTimeSec * 3.2f + i * 0.19f) % 1f
            val r0 = r * (0.95f + phase * 0.9f)
            val r1 = r0 + 26f * density
            drawLine(
                color = AviationCyan.copy(alpha = (1f - phase) * streakAlpha),
                start = Offset(cx + cos(angle) * r0, cy + sin(angle) * r0),
                end = Offset(cx + cos(angle) * r1, cy + sin(angle) * r1),
                strokeWidth = 1.8f * density,
                cap = StrokeCap.Round
            )
        }
    }

    val pulse = 1f + 0.10f * sin(animTimeSec * 4.5f)
    drawCircle(TelemetryEmerald.copy(alpha = 0.88f), radius = 9f * density * pulse, center = Offset(cx, cy), style = Stroke(width = 1.8f * density))
    drawCircle(TelemetryEmerald, radius = 2.2f * density, center = Offset(cx, cy))
    drawLine(CautionAmber, Offset(cx - 14f * density, cy + 16f * density), Offset(cx, cy + 8f * density), strokeWidth = 2.2f * density, cap = StrokeCap.Round)
    drawLine(CautionAmber, Offset(cx + 14f * density, cy + 16f * density), Offset(cx, cy + 8f * density), strokeWidth = 2.2f * density, cap = StrokeCap.Round)
}

private fun DrawScope.draw3DAerialRings(
    telemetry: DroneTelemetry,
    aerialRings: List<AerialRingGate>,
    activeRingIndex: Int,
    lastRingPassEpochMs: Long,
    ringScreenCoords: FloatArray,
    cameraTiltDeg: Float,
    cameraBearingDeg: Float,
    cameraZoom: Float,
    animTimeSec: Float,
    s: DroneRenderScratch
) {
    val tiltRad = Math.toRadians(cameraTiltDeg.toDouble()).toFloat()
    val metersPerPixel = (156543.03392 * cos(Math.toRadians(telemetry.latitude)) / 2.0.pow(cameraZoom.toDouble()))
        .toFloat()
        .coerceAtLeast(0.12f)
    val zoomScale = 2f.pow((cameraZoom - 16.4f) * 0.36f).coerceIn(0.55f, 1.95f)
    s.ringTextPaint.textSize = 11f * density

    for (i in aerialRings.indices) {
        if (i * 2 + 1 >= ringScreenCoords.size) break
        val gate = aerialRings[i]
        val gx = ringScreenCoords[i * 2]
        val gy = ringScreenCoords[i * 2 + 1]
        if (gx.isNaN() || gy.isNaN()) continue

        val isTarget = i == activeRingIndex
        val offscreen = gx < -60f || gx > size.width + 60f || gy < -60f || gy > size.height + 60f

        if (isTarget && offscreen) {
            // Dronelix-style off-screen edge target pointer arrow
            val cx = size.width / 2f
            val cy = size.height / 2f
            val dx = gx - cx
            val dy = gy - cy
            val ang = atan2(dy, dx)
            val edgeX = (cx + cos(ang) * (size.width * 0.38f)).coerceIn(48f * density, size.width - 48f * density)
            val edgeY = (cy + sin(ang) * (size.height * 0.34f)).coerceIn(110f * density, size.height - 130f * density)
            val arrowLen = 14f * density
            s.arrowPath.reset()
            s.arrowPath.moveTo(edgeX + cos(ang) * arrowLen, edgeY + sin(ang) * arrowLen)
            s.arrowPath.lineTo(edgeX + cos(ang + 2.4f) * arrowLen, edgeY + sin(ang + 2.4f) * arrowLen)
            s.arrowPath.lineTo(edgeX + cos(ang - 2.4f) * arrowLen, edgeY + sin(ang - 2.4f) * arrowLen)
            s.arrowPath.close()
            drawPath(s.arrowPath, color = TelemetryEmerald)
            continue
        }

        if (offscreen) continue

        val rawLift = (gate.altitudeAgl / metersPerPixel) * sin(tiltRad).coerceAtLeast(0.24f)
        val liftPx = if (rawLift <= 115f * density) rawLift else 115f * density + (rawLift - 115f * density) * 0.25f
        val ringCy = gy - liftPx.coerceIn(0f, size.height * 0.38f)

        // Vertical tether from ground to floating 3D ring
        val baseColor = when {
            gate.passed -> TelemetryEmerald.copy(alpha = 0.45f)
            isTarget -> AviationCyan
            else -> CautionAmber.copy(alpha = 0.55f)
        }
        drawLine(
            color = baseColor.copy(alpha = 0.45f),
            start = Offset(gx, gy),
            end = Offset(gx, ringCy),
            strokeWidth = 1.6f * density,
            pathEffect = s.dashEffect
        )
        drawCircle(color = baseColor.copy(alpha = 0.6f), radius = 3.5f * density, center = Offset(gx, gy))

        // Project 3D ring loop perpendicular to gate.headingDeg
        val relHeadingRad = Math.toRadians((gate.headingDeg - cameraBearingDeg).toDouble()).toFloat()
        val ringR = (if (isTarget) 34f else 26f) * density * zoomScale
        val pulse = if (isTarget) 1f + 0.08f * sin(animTimeSec * 6f) else 1f
        val steps = 20
        s.gatePath.reset()
        s.innerGatePath.reset()
        for (st in 0..steps) {
            val theta = (st.toFloat() / steps) * 2f * PI.toFloat()
            val localRight = cos(theta) * ringR * pulse
            val localUp = sin(theta) * ringR * pulse
            val sx = gx + localRight * cos(relHeadingRad)
            val sy = ringCy - localRight * sin(relHeadingRad) * cos(tiltRad) - localUp * sin(tiltRad).coerceAtLeast(0.35f)
            if (st == 0) s.gatePath.moveTo(sx, sy) else s.gatePath.lineTo(sx, sy)

            val ir = 0.78f
            val isx = gx + (localRight * ir) * cos(relHeadingRad)
            val isy = ringCy - (localRight * ir) * sin(relHeadingRad) * cos(tiltRad) - (localUp * ir) * sin(tiltRad).coerceAtLeast(0.35f)
            if (st == 0) s.innerGatePath.moveTo(isx, isy) else s.innerGatePath.lineTo(isx, isy)
        }
        s.gatePath.close()
        s.innerGatePath.close()

        drawPath(path = s.gatePath, color = baseColor.copy(alpha = if (isTarget) 0.20f else 0.08f))
        drawPath(path = s.gatePath, color = baseColor, style = Stroke(width = (if (isTarget) 4.2f else 2.4f) * density))
        if (isTarget) {
            drawPath(path = s.innerGatePath, color = TelemetryEmerald.copy(alpha = 0.85f), style = Stroke(width = 1.6f * density))
        }
        drawContext.canvas.nativeCanvas.drawText("${i + 1}", gx, ringCy + 4f * density, s.ringTextPaint)
    }

    // Golden pass shockwave when user just flew through a ring
    val elapsedSincePass = (System.currentTimeMillis() - lastRingPassEpochMs) / 1000f
    if (lastRingPassEpochMs > 0L && elapsedSincePass in 0f..0.65f) {
        val frac = elapsedSincePass / 0.65f
        val cx = size.width / 2f
        val cy = size.height * 0.56f
        drawCircle(
            color = TelemetryEmerald.copy(alpha = (1f - frac) * 0.75f),
            radius = (26f + frac * 110f) * density,
            center = Offset(cx, cy),
            style = Stroke(width = 4f * (1f - frac) * density)
        )
    }
}

private fun DrawScope.drawProjected3DDrone(
    telemetry: DroneTelemetry,
    groundAnchor: Offset,
    cameraTiltDeg: Float,
    cameraBearingDeg: Float,
    cameraZoom: Float,
    animTimeSec: Float,
    s: DroneRenderScratch
) {
    val densityScale = density
    val zoomScale = 2f.pow((cameraZoom - 16.4f) * 0.36f).coerceIn(0.62f, 2.05f)
    val tiltRad = Math.toRadians(cameraTiltDeg.toDouble()).toFloat()

    val metersPerPixel = (156543.03392 * cos(Math.toRadians(telemetry.latitude)) / 2.0.pow(cameraZoom.toDouble()))
        .toFloat()
        .coerceAtLeast(0.12f)
    val rawLiftPx = (telemetry.altitudeMeters / metersPerPixel) * sin(tiltRad).coerceAtLeast(0.24f)
    val altitudeLiftPx = if (rawLiftPx <= 115f * densityScale) {
        rawLiftPx
    } else {
        115f * densityScale + (rawLiftPx - 115f * densityScale) * 0.25f
    }.coerceIn(0f, size.height * 0.34f)

    // Smooth 60 FPS organic hover float & micro-stabilization
    val hoverBobPx = if (telemetry.flightState.isAirborne) sin(animTimeSec * 3.1f) * 3.4f * densityScale else 0f
    val hoverSwayRoll = if (telemetry.flightState.isAirborne) sin(animTimeSec * 2.1f) * 1.3f else 0f
    val hoverSwayPitch = if (telemetry.flightState.isAirborne) cos(animTimeSec * 2.5f) * 1.0f else 0f

    val altitudePerspectiveBoost = 1f + (telemetry.altitudeMeters / 300f).coerceIn(0f, 0.30f)
    val droneUnitPx = 30f * densityScale * zoomScale * altitudePerspectiveBoost
    val droneCenter = Offset(groundAnchor.x, groundAnchor.y - altitudeLiftPx + hoverBobPx)

    // Record 24-point 3D ribbon trail behind the drone at ~30 Hz
    if (telemetry.flightState.isAirborne && telemetry.groundSpeedMs > 2.0f) {
        if (animTimeSec - s.lastRibbonTime >= 0.032f || s.lastRibbonTime < 0f) {
            s.lastRibbonTime = animTimeSec
            s.ribbonX[s.ribbonHead] = droneCenter.x
            s.ribbonY[s.ribbonHead] = droneCenter.y
            s.ribbonHead = (s.ribbonHead + 1) % 24
            if (s.ribbonCount < 24) s.ribbonCount++
        }
    } else if (!telemetry.flightState.isAirborne) {
        s.ribbonCount = 0
    }

    val relYawRad = Math.toRadians((telemetry.yawDeg - cameraBearingDeg).toDouble()).toFloat()
    val pitchRad = Math.toRadians((telemetry.pitchDeg + hoverSwayPitch).toDouble()).toFloat()
    val rollRad = Math.toRadians((telemetry.rollDeg + hoverSwayRoll).toDouble()).toFloat()

    val cosRoll = cos(rollRad); val sinRoll = sin(rollRad)
    val cosPitch = cos(pitchRad); val sinPitch = sin(pitchRad)
    val cosYaw = cos(relYawRad); val sinYaw = sin(relYawRad)
    val cosTilt = cos(tiltRad); val sinTilt = sin(tiltRad)

    fun projectIntoScratch(
        px0: Float, py0: Float, pz0: Float,
        centerX: Float, centerY: Float, unitPx: Float,
        flattenShadow: Boolean = false
    ) {
        val rx = px0 * cosRoll + pz0 * sinRoll
        val rz = -px0 * sinRoll + pz0 * cosRoll
        val py = py0 * cosPitch - rz * sinPitch
        val pz = py0 * sinPitch + rz * cosPitch
        val yx = rx * cosYaw + py * sinYaw
        val yy = -rx * sinYaw + py * cosYaw
        val yz = if (flattenShadow) 0f else pz
        val camY = -yy * cosTilt - yz * sinTilt
        val depth = yy * sinTilt - yz * cosTilt
        val focal = 5.6f
        val persp = (focal / (focal - depth * 0.58f)).coerceIn(0.60f, 1.55f)
        s.outX = centerX + yx * unitPx * persp
        s.outY = centerY + camY * unitPx * persp
        s.outDepth = depth
        s.outScale = persp
    }

    val shadowCenter = Offset(groundAnchor.x, groundAnchor.y)
    val shadowAlpha = (0.58f - (telemetry.altitudeMeters / 300f) * 0.36f).coerceIn(0.18f, 0.58f)
    val shadowScale = (1f + (telemetry.altitudeMeters / 320f).coerceIn(0f, 0.45f)) * 0.92f

    // 1. Stick-Arm Progress Ring
    if (telemetry.armingProgress > 0.01f) {
        val ringR = 28f * densityScale * zoomScale
        drawArc(
            color = TelemetryEmerald,
            startAngle = -90f,
            sweepAngle = 360f * telemetry.armingProgress,
            useCenter = false,
            topLeft = Offset(shadowCenter.x - ringR, shadowCenter.y - ringR),
            size = Size(ringR * 2f, ringR * 2f),
            style = Stroke(width = 3.4f * densityScale, cap = StrokeCap.Round)
        )
    }

    // 2. Ground Prop-Wash Downwash Ripples
    if (telemetry.flightState.isAirborne && telemetry.altitudeMeters < 65f) {
        val washStrength = (1f - telemetry.altitudeMeters / 65f).coerceIn(0.18f, 1f)
        for (ringIdx in 0..1) {
            val phase = ((animTimeSec * 1.65f) + ringIdx * 0.5f) % 1f
            val r = (14f + phase * 34f) * densityScale * zoomScale
            val alpha = (1f - phase) * 0.45f * washStrength
            drawCircle(AviationCyan.copy(alpha = alpha), radius = r, center = shadowCenter, style = Stroke(width = 1.6f * densityScale))
        }
    }

    // 3. Ground Velocity Vector Arrow
    if (telemetry.groundSpeedMs > 0.4f) {
        val bRad = Math.toRadians(cameraBearingDeg.toDouble())
        val vx = (telemetry.velocityEast * cos(bRad) - telemetry.velocityNorth * sin(bRad)).toFloat()
        val vyRaw = -(telemetry.velocityEast * sin(bRad) + telemetry.velocityNorth * cos(bRad)).toFloat()
        val vy = vyRaw * cosTilt.coerceAtLeast(0.32f)
        val screenDirLen = hypot(vx, vy).coerceAtLeast(0.001f)
        val arrowLen = (telemetry.groundSpeedMs * 1.15f * densityScale).coerceIn(16f * densityScale, 76f * densityScale)
        val ux = vx / screenDirLen
        val uy = vy / screenDirLen
        val tip = Offset(shadowCenter.x + ux * arrowLen, shadowCenter.y + uy * arrowLen)

        drawLine(TelemetryEmerald.copy(alpha = 0.92f), shadowCenter, tip, strokeWidth = 2.6f * densityScale, cap = StrokeCap.Round)
        val angle = atan2(uy, ux)
        val headLen = 8.5f * densityScale
        drawLine(TelemetryEmerald, tip, Offset(tip.x + cos(angle + 2.55f) * headLen, tip.y + sin(angle + 2.55f) * headLen), strokeWidth = 2.4f * densityScale, cap = StrokeCap.Round)
        drawLine(TelemetryEmerald, tip, Offset(tip.x + cos(angle - 2.55f) * headLen, tip.y + sin(angle - 2.55f) * headLen), strokeWidth = 2.4f * densityScale, cap = StrokeCap.Round)
    }

    // 4. Ground Reticle + Altitude Drop Tether
    if (telemetry.altitudeMeters > 0.3f) {
        drawCircle(AviationCyan.copy(alpha = 0.48f), radius = 12f * densityScale * zoomScale, center = shadowCenter, style = Stroke(width = 1.5f * densityScale))
        drawCircle(AviationCyan.copy(alpha = 0.88f), radius = 2.8f * densityScale, center = shadowCenter)
        drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(AviationCyan.copy(alpha = 0.85f), AviationCyan.copy(alpha = 0.18f)),
                startY = droneCenter.y,
                endY = shadowCenter.y
            ),
            start = droneCenter,
            end = shadowCenter,
            strokeWidth = 1.6f * densityScale,
            pathEffect = s.dashEffect
        )
    }

    // 5. Projected X-frame Ground Shadow
    projectIntoScratch(0f, 0f, 0f, shadowCenter.x, shadowCenter.y, droneUnitPx * shadowScale, flattenShadow = true)
    val scx = s.outX; val scy = s.outY
    for (idx in 0 until 4) {
        projectIntoScratch(ARM_X[idx], ARM_Y[idx], ARM_Z[idx], shadowCenter.x, shadowCenter.y, droneUnitPx * shadowScale, flattenShadow = true)
        drawLine(Color.Black.copy(alpha = shadowAlpha), Offset(scx, scy), Offset(s.outX, s.outY), strokeWidth = 4.6f * densityScale * zoomScale, cap = StrokeCap.Round)
        drawCircle(Color.Black.copy(alpha = shadowAlpha * 0.58f), radius = 9f * densityScale * zoomScale * shadowScale, center = Offset(s.outX, s.outY))
    }

    // 6. 3D Silk Ribbon Flight Contrail (24-point ring buffer) + Wingtip Airflow Streaks
    val ribbonColor = if (telemetry.groundSpeedMs > 55f) CautionAmber else AviationCyan
    if (s.ribbonCount >= 2) {
        for (step in 0 until s.ribbonCount - 1) {
            val i0 = (s.ribbonHead - s.ribbonCount + step + 24) % 24
            val i1 = (i0 + 1) % 24
            val frac = (step + 1).toFloat() / s.ribbonCount.toFloat()
            val dx = s.ribbonX[i1] - s.ribbonX[i0]
            val dy = s.ribbonY[i1] - s.ribbonY[i0]
            if (hypot(dx, dy) < 120f * densityScale) {
                drawLine(
                    color = ribbonColor.copy(alpha = frac * 0.58f),
                    start = Offset(s.ribbonX[i0], s.ribbonY[i0]),
                    end = Offset(s.ribbonX[i1], s.ribbonY[i1]),
                    strokeWidth = (1.4f + frac * 3.6f) * densityScale,
                    cap = StrokeCap.Round
                )
            }
        }
    }

    if (telemetry.groundSpeedMs > 3.0f) {
        val speedNorm = (telemetry.groundSpeedMs / 80f).coerceIn(0.15f, 1.4f)
        for (idx in 0 until 4) {
            projectIntoScratch(ARM_X[idx], ARM_Y[idx], ARM_Z[idx], droneCenter.x, droneCenter.y, droneUnitPx)
            val sx = s.outX; val sy = s.outY
            val tailLen = 1.2f + speedNorm * 1.9f
            projectIntoScratch(ARM_X[idx], ARM_Y[idx] - tailLen, ARM_Z[idx], droneCenter.x, droneCenter.y, droneUnitPx)
            val ex = s.outX; val ey = s.outY
            drawLine(
                brush = Brush.linearGradient(listOf(ribbonColor.copy(alpha = 0.72f), Color.Transparent), Offset(sx, sy), Offset(ex, ey)),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = 2.4f * densityScale * zoomScale,
                cap = StrokeCap.Round
            )
            val pFrac = ((animTimeSec * (2.6f + speedNorm * 2.5f)) + idx * 0.27f) % 1f
            drawCircle(
                color = ribbonColor.copy(alpha = (1f - pFrac) * 0.85f),
                radius = 2.2f * densityScale * zoomScale,
                center = Offset(sx + (ex - sx) * pFrac, sy + (ey - sy) * pFrac)
            )
        }
    }

    // 7. Heading Vector Cone
    projectIntoScratch(0f, 2.20f, 0.05f, droneCenter.x, droneCenter.y, droneUnitPx)
    val nTipX = s.outX; val nTipY = s.outY
    projectIntoScratch(-0.34f, 1.40f, 0.05f, droneCenter.x, droneCenter.y, droneUnitPx)
    val nLX = s.outX; val nLY = s.outY
    projectIntoScratch(0.34f, 1.40f, 0.05f, droneCenter.x, droneCenter.y, droneUnitPx)
    val nRX = s.outX; val nRY = s.outY
    s.conePath.reset()
    s.conePath.moveTo(nTipX, nTipY)
    s.conePath.lineTo(nLX, nLY)
    s.conePath.lineTo(nRX, nRY)
    s.conePath.close()
    drawPath(path = s.conePath, color = AviationCyan.copy(alpha = if (telemetry.flightState.isAirborne) 0.56f else 0.25f))

    // 8. Project & Insertion-Sort 4 Arms (zero List allocation)
    projectIntoScratch(0f, 0f, 0.22f, droneCenter.x, droneCenter.y, droneUnitPx)
    val hubTopX = s.outX; val hubTopY = s.outY
    projectIntoScratch(0f, 0f, -0.14f, droneCenter.x, droneCenter.y, droneUnitPx)
    val hubBotX = s.outX; val hubBotY = s.outY

    for (idx in 0 until 4) {
        projectIntoScratch(ARM_X[idx], ARM_Y[idx], ARM_Z[idx], droneCenter.x, droneCenter.y, droneUnitPx)
        s.armX[idx] = s.outX
        s.armY[idx] = s.outY
        s.armDepth[idx] = s.outDepth
        s.armScale[idx] = s.outScale
        s.armOrder[idx] = idx
    }
    for (i in 1 until 4) {
        val key = s.armOrder[i]
        var j = i - 1
        while (j >= 0 && s.armDepth[s.armOrder[j]] < s.armDepth[key]) {
            s.armOrder[j + 1] = s.armOrder[j]
            j--
        }
        s.armOrder[j + 1] = key
    }

    fun drawArmAndMachRotor(idx: Int) {
        val mx = s.armX[idx]
        val my = s.armY[idx]
        val mScale = s.armScale[idx]
        val isFront = idx < 2

        drawLine(Color(0xFF151E2E), Offset(hubBotX, hubBotY), Offset(mx, my), strokeWidth = 5.6f * densityScale * zoomScale * mScale, cap = StrokeCap.Round)
        drawLine(Color(0xFF5A7696), Offset(hubTopX, hubTopY), Offset(mx, my), strokeWidth = 2.2f * densityScale * zoomScale * mScale, cap = StrokeCap.Round)
        drawCircle(Color(0xFF0E1522), radius = 4.8f * densityScale * zoomScale * mScale, center = Offset(mx, my))

        val ledColor = if (isFront) AlertRed else TelemetryEmerald
        drawCircle(ledColor.copy(alpha = 0.48f), radius = 6.4f * densityScale * zoomScale * mScale, center = Offset(mx, my))
        drawCircle(ledColor, radius = 2.6f * densityScale * zoomScale * mScale, center = Offset(mx, my))

        val rotorR = 0.64f
        val ringSteps = 20
        s.ringPath.reset()
        for (st in 0..ringSteps) {
            val angle = (st.toFloat() / ringSteps) * 2f * PI.toFloat()
            projectIntoScratch(
                ARM_X[idx] + cos(angle) * rotorR,
                ARM_Y[idx] + sin(angle) * rotorR,
                ARM_Z[idx] + 0.09f,
                droneCenter.x, droneCenter.y, droneUnitPx
            )
            if (st == 0) s.ringPath.moveTo(s.outX, s.outY) else s.ringPath.lineTo(s.outX, s.outY)
        }
        s.ringPath.close()

        val discAlpha = 0.14f + telemetry.rotorRpmFactor * 0.24f
        drawPath(path = s.ringPath, color = AviationCyan.copy(alpha = discAlpha))
        drawPath(path = s.ringPath, color = AviationCyan.copy(alpha = 0.45f + telemetry.rotorRpmFactor * 0.50f), style = Stroke(width = 1.8f * densityScale * mScale))

        // Dual swept Mach-blur fan wedges spinning at 60 FPS
        val livePhase = animTimeSec * (16f + telemetry.rotorRpmFactor * 38f) * ARM_SPIN[idx] + idx * 1.15f
        val bladeR = rotorR * 0.96f
        val wedgeSpanRad = 0.54f
        projectIntoScratch(ARM_X[idx], ARM_Y[idx], ARM_Z[idx] + 0.10f, droneCenter.x, droneCenter.y, droneUnitPx)
        val hx = s.outX; val hy = s.outY

        for (bladeIdx in 0..1) {
            val baseA = livePhase + bladeIdx * PI.toFloat()
            s.wedgePath.reset()
            s.wedgePath.moveTo(hx, hy)
            for (step in 0..4) {
                val a = baseA + (step / 4f) * wedgeSpanRad
                projectIntoScratch(ARM_X[idx] + cos(a) * bladeR, ARM_Y[idx] + sin(a) * bladeR, ARM_Z[idx] + 0.10f, droneCenter.x, droneCenter.y, droneUnitPx)
                s.wedgePath.lineTo(s.outX, s.outY)
            }
            s.wedgePath.close()
            drawPath(path = s.wedgePath, color = Color(0xFFE0F7FA).copy(alpha = 0.44f + telemetry.rotorRpmFactor * 0.44f))
        }

        projectIntoScratch(ARM_X[idx] + cos(livePhase) * bladeR, ARM_Y[idx] + sin(livePhase) * bladeR, ARM_Z[idx] + 0.10f, droneCenter.x, droneCenter.y, droneUnitPx)
        val b1x = s.outX; val b1y = s.outY
        projectIntoScratch(ARM_X[idx] - cos(livePhase) * bladeR, ARM_Y[idx] - sin(livePhase) * bladeR, ARM_Z[idx] + 0.10f, droneCenter.x, droneCenter.y, droneUnitPx)
        drawLine(Color.White.copy(alpha = 0.94f), Offset(b1x, b1y), Offset(s.outX, s.outY), strokeWidth = 2.0f * densityScale * zoomScale * mScale, cap = StrokeCap.Round)
    }

    for (k in 0 until 4) {
        val idx = s.armOrder[k]
        if (s.armDepth[idx] >= 0f) drawArmAndMachRotor(idx)
    }

    // 9. 3D Landing Gear Skids
    for (sideSign in -1..1 step 2) {
        val sideX = sideSign * 0.34f
        projectIntoScratch(sideX, 0.42f, -0.30f, droneCenter.x, droneCenter.y, droneUnitPx)
        val sfx = s.outX; val sfy = s.outY
        projectIntoScratch(sideX, -0.46f, -0.30f, droneCenter.x, droneCenter.y, droneUnitPx)
        val srx = s.outX; val sry = s.outY
        projectIntoScratch(sideX * 0.85f, 0.20f, -0.14f, droneCenter.x, droneCenter.y, droneUnitPx)
        drawLine(Color(0xFF28374D), Offset(s.outX, s.outY), Offset(sfx, sfy), strokeWidth = 2.0f * densityScale)
        projectIntoScratch(sideX * 0.85f, -0.25f, -0.14f, droneCenter.x, droneCenter.y, droneUnitPx)
        drawLine(Color(0xFF28374D), Offset(s.outX, s.outY), Offset(srx, sry), strokeWidth = 2.0f * densityScale)
        drawLine(Color(0xFF4F698A), Offset(sfx, sfy), Offset(srx, sry), strokeWidth = 2.6f * densityScale, cap = StrokeCap.Round)
    }

    // 10. Volumetric 3D Extruded Carbon-Fiber Fuselage
    s.lowerPath.reset()
    s.upperPath.reset()
    for (i in 0 until 5) {
        projectIntoScratch(LOWER_X[i], LOWER_Y[i], LOWER_Z[i], droneCenter.x, droneCenter.y, droneUnitPx)
        s.lowerX[i] = s.outX; s.lowerY[i] = s.outY; s.lowerDepth[i] = s.outDepth
        if (i == 0) s.lowerPath.moveTo(s.outX, s.outY) else s.lowerPath.lineTo(s.outX, s.outY)

        projectIntoScratch(UPPER_X[i], UPPER_Y[i], UPPER_Z[i], droneCenter.x, droneCenter.y, droneUnitPx)
        s.upperX[i] = s.outX; s.upperY[i] = s.outY; s.upperDepth[i] = s.outDepth
        if (i == 0) s.upperPath.moveTo(s.outX, s.outY) else s.upperPath.lineTo(s.outX, s.outY)
    }
    s.lowerPath.close()
    s.upperPath.close()

    drawPath(path = s.lowerPath, color = Color(0xFF0A101B))

    for (i in 0 until 5) {
        val next = (i + 1) % 5
        s.quadDepth[i] = (s.lowerDepth[i] + s.lowerDepth[next] + s.upperDepth[i] + s.upperDepth[next]) * 0.25f
        s.quadOrder[i] = i
    }
    for (i in 1 until 5) {
        val key = s.quadOrder[i]
        var j = i - 1
        while (j >= 0 && s.quadDepth[s.quadOrder[j]] < s.quadDepth[key]) {
            s.quadOrder[j + 1] = s.quadOrder[j]
            j--
        }
        s.quadOrder[j + 1] = key
    }
    for (k in 0 until 5) {
        val i = s.quadOrder[k]
        val next = (i + 1) % 5
        s.wallPath.reset()
        s.wallPath.moveTo(s.lowerX[i], s.lowerY[i])
        s.wallPath.lineTo(s.lowerX[next], s.lowerY[next])
        s.wallPath.lineTo(s.upperX[next], s.upperY[next])
        s.wallPath.lineTo(s.upperX[i], s.upperY[i])
        s.wallPath.close()
        drawPath(path = s.wallPath, color = SIDE_WALL_COLORS[i])
        drawPath(path = s.wallPath, color = AviationCyan.copy(alpha = 0.22f), style = Stroke(width = 0.8f * densityScale))
    }

    drawPath(
        path = s.upperPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF5D7699), Color(0xFF212E42)),
            start = Offset(s.upperX[0], s.upperY[0]),
            end = Offset(s.upperX[2], s.upperY[2])
        )
    )
    drawPath(path = s.upperPath, color = AviationCyan.copy(alpha = 0.76f), style = Stroke(width = 1.4f * densityScale))

    // Dorsal LiPo Status Light Bar
    projectIntoScratch(0f, 0.30f, 0.30f, droneCenter.x, droneCenter.y, droneUnitPx)
    val barFx = s.outX; val barFy = s.outY
    projectIntoScratch(0f, -0.32f, 0.28f, droneCenter.x, droneCenter.y, droneUnitPx)
    val barColor = if (telemetry.batteryPercent > 30f) TelemetryEmerald else AlertRed
    drawLine(barColor.copy(alpha = 0.85f), Offset(barFx, barFy), Offset(s.outX, s.outY), strokeWidth = 2.6f * densityScale, cap = StrokeCap.Round)

    // Rear Thruster Core + Strobe Beacon
    projectIntoScratch(0f, -0.64f, 0.08f, droneCenter.x, droneCenter.y, droneUnitPx)
    val thrusterColor = if (telemetry.groundSpeedMs > 55f) CautionAmber else AviationCyan
    drawCircle(thrusterColor.copy(alpha = 0.55f + 0.35f * sin(animTimeSec * 8f)), radius = 5.5f * densityScale * zoomScale * s.outScale, center = Offset(s.outX, s.outY))
    drawCircle(Color.White, radius = 2.2f * densityScale * zoomScale * s.outScale, center = Offset(s.outX, s.outY))

    if (telemetry.flightState.isAirborne && (animTimeSec % 0.85f) < 0.14f) {
        projectIntoScratch(0f, -0.10f, 0.35f, droneCenter.x, droneCenter.y, droneUnitPx)
        drawCircle(Color.White.copy(alpha = 0.55f), radius = 9f * densityScale * zoomScale, center = Offset(s.outX, s.outY))
        drawCircle(Color.White, radius = 3.2f * densityScale * zoomScale, center = Offset(s.outX, s.outY))
    }

    // Counter-Stabilized 3-Axis Gimbal Camera (stays horizon-leveled independently of body pitch/roll!)
    val gimbalBaseX = droneCenter.x + sinYaw * 0.74f * droneUnitPx
    val gimbalBaseY = droneCenter.y - cosYaw * cosTilt * 0.74f * droneUnitPx + sinTilt * 0.06f * droneUnitPx
    drawCircle(Color(0xFF0A0F18), radius = 5.0f * densityScale * zoomScale, center = Offset(gimbalBaseX, gimbalBaseY))
    drawCircle(AviationCyan, radius = 2.4f * densityScale * zoomScale, center = Offset(gimbalBaseX, gimbalBaseY))

    for (k in 0 until 4) {
        val idx = s.armOrder[k]
        if (s.armDepth[idx] < 0f) drawArmAndMachRotor(idx)
    }
}
