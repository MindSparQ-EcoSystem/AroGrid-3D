package com.example.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.engine.DroneTelemetry
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.TelemetryEmerald
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private data class Vec3(val x: Float, val y: Float, val z: Float)
private data class ProjectedPoint(val x: Float, val y: Float, val depth: Float, val scale: Float)

/**
 * True 3D Projected Quadcopter Overlay synchronized with the map camera's tilt, bearing, zoom,
 * and drone 6-DoF attitude (yaw, pitch, roll, altitude AGL, rotor RPM).
 */
@Composable
fun Drone3DOverlay(
    telemetry: DroneTelemetry,
    groundScreenOffset: Offset?,
    cameraTiltDeg: Float,
    cameraBearingDeg: Float,
    cameraZoom: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val anchor = groundScreenOffset ?: Offset(size.width / 2f, size.height * 0.56f)
        if (anchor.x < -200f || anchor.x > size.width + 200f ||
            anchor.y < -200f || anchor.y > size.height + 260f
        ) {
            return@Canvas
        }

        drawProjected3DDrone(
            telemetry = telemetry,
            groundAnchor = anchor,
            cameraTiltDeg = cameraTiltDeg,
            cameraBearingDeg = cameraBearingDeg,
            cameraZoom = cameraZoom
        )
    }
}

private fun DrawScope.drawProjected3DDrone(
    telemetry: DroneTelemetry,
    groundAnchor: Offset,
    cameraTiltDeg: Float,
    cameraBearingDeg: Float,
    cameraZoom: Float
) {
    val densityScale = density
    val zoomScale = (cameraZoom / 16f).coerceIn(0.68f, 1.38f)
    val tiltRad = Math.toRadians(cameraTiltDeg.toDouble()).toFloat()

    // Compute visually clear yet physically proportional altitude lift along tilted camera vertical axis
    val metersPerPixel = (156543.03392 * cos(Math.toRadians(telemetry.latitude)) / 2.0.pow(cameraZoom.toDouble()))
        .toFloat()
        .coerceAtLeast(0.15f)
    val rawLiftPx = (telemetry.altitudeMeters / metersPerPixel) * sin(tiltRad).coerceAtLeast(0.22f)
    // Smooth logarithmic compression above 40m so drone stays framed in view even at 120m AGL
    val altitudeLiftPx = if (rawLiftPx <= 120f * densityScale) {
        rawLiftPx
    } else {
        120f * densityScale + (rawLiftPx - 120f * densityScale) * 0.35f
    }.coerceIn(0f, size.height * 0.38f)

    // Drone scales slightly larger as it rises closer to the camera
    val altitudePerspectiveBoost = 1f + (telemetry.altitudeMeters / 120f) * 0.28f
    val droneUnitPx = 28f * densityScale * zoomScale * altitudePerspectiveBoost
    val droneCenter = Offset(groundAnchor.x, groundAnchor.y - altitudeLiftPx)

    val relYawRad = Math.toRadians((telemetry.yawDeg - cameraBearingDeg).toDouble()).toFloat()
    val pitchRad = Math.toRadians(telemetry.pitchDeg.toDouble()).toFloat()
    val rollRad = Math.toRadians(telemetry.rollDeg.toDouble()).toFloat()

    fun projectBodyPoint(p: Vec3, center: Offset, unitPx: Float, flattenShadow: Boolean = false): ProjectedPoint {
        // 1. Body Roll (about forward Y axis)
        val rx = p.x * cos(rollRad) + p.z * sin(rollRad)
        val ry = p.y
        val rz = -p.x * sin(rollRad) + p.z * cos(rollRad)

        // 2. Body Pitch (about right X axis) — positive pitch tilts nose up, negative forward speed tilts nose down
        val px = rx
        val py = ry * cos(pitchRad) - rz * sin(pitchRad)
        val pz = ry * sin(pitchRad) + rz * cos(pitchRad)

        // 3. Relative Yaw (heading relative to camera bearing; clockwise positive)
        val yx = px * cos(relYawRad) + py * sin(relYawRad)
        val yy = -px * sin(relYawRad) + py * cos(relYawRad)
        val yz = if (flattenShadow) 0f else pz

        // 4. Camera Tilt projection (camera looks along +Y tilted down from +Z)
        val camY = -yy * cos(tiltRad) - yz * sin(tiltRad)
        val depth = yy * sin(tiltRad) - yz * cos(tiltRad)
        val focal = 6.5f
        val persp = (focal / (focal - depth * 0.55f)).coerceIn(0.65f, 1.45f)

        return ProjectedPoint(
            x = center.x + yx * unitPx * persp,
            y = center.y + camY * unitPx * persp,
            depth = depth,
            scale = persp
        )
    }

    // 1. Ground Reticle + Dynamic Altitude Drop Shadow
    val shadowAlpha = (0.58f - (telemetry.altitudeMeters / 140f) * 0.35f).coerceIn(0.18f, 0.58f)
    val shadowScale = (1f + telemetry.altitudeMeters / 160f) * 0.92f
    val shadowCenter = Offset(groundAnchor.x, groundAnchor.y)

    if (telemetry.altitudeMeters > 0.3f) {
        // Ground target ring
        drawCircle(
            color = AviationCyan.copy(alpha = 0.42f),
            radius = 12f * densityScale * zoomScale,
            center = shadowCenter,
            style = Stroke(width = 1.5f * densityScale)
        )
        drawCircle(
            color = AviationCyan.copy(alpha = 0.85f),
            radius = 2.6f * densityScale,
            center = shadowCenter
        )

        // Glowing vertical altitude tether line connecting ground shadow to 3D drone
        drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(AviationCyan.copy(alpha = 0.85f), AviationCyan.copy(alpha = 0.18f)),
                startY = droneCenter.y,
                endY = shadowCenter.y
            ),
            start = droneCenter,
            end = shadowCenter,
            strokeWidth = 1.6f * densityScale,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * densityScale, 6f * densityScale))
        )
    }

    // Projected X-frame Ground Shadow
    val armCoords = listOf(
        Vec3(0.95f, 0.95f, 0.08f),   // Front-Right (0)
        Vec3(-0.95f, 0.95f, 0.08f),  // Front-Left (1)
        Vec3(0.95f, -0.95f, 0.05f),  // Rear-Right (2)
        Vec3(-0.95f, -0.95f, 0.05f)  // Rear-Left (3)
    )
    val shadowCenterProj = projectBodyPoint(Vec3(0f, 0f, 0f), shadowCenter, droneUnitPx * shadowScale, flattenShadow = true)
    armCoords.forEach { arm ->
        val sp = projectBodyPoint(arm, shadowCenter, droneUnitPx * shadowScale, flattenShadow = true)
        drawLine(
            color = Color.Black.copy(alpha = shadowAlpha),
            start = Offset(shadowCenterProj.x, shadowCenterProj.y),
            end = Offset(sp.x, sp.y),
            strokeWidth = 4.5f * densityScale * zoomScale,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = Color.Black.copy(alpha = shadowAlpha * 0.65f),
            radius = 9f * densityScale * zoomScale * shadowScale,
            center = Offset(sp.x, sp.y)
        )
    }

    // 2. Heading Vector Cone (projects forward along drone's nose so orientation is unmistakable)
    val noseTip = projectBodyPoint(Vec3(0f, 2.05f, 0.05f), droneCenter, droneUnitPx)
    val noseLeft = projectBodyPoint(Vec3(-0.32f, 1.35f, 0.05f), droneCenter, droneUnitPx)
    val noseRight = projectBodyPoint(Vec3(0.32f, 1.35f, 0.05f), droneCenter, droneUnitPx)
    val conePath = Path().apply {
        moveTo(noseTip.x, noseTip.y)
        lineTo(noseLeft.x, noseLeft.y)
        lineTo(noseRight.x, noseRight.y)
        close()
    }
    drawPath(
        path = conePath,
        color = AviationCyan.copy(alpha = if (telemetry.flightState.isAirborne) 0.52f else 0.25f)
    )

    // 3. Depth-Sorted 3D Quadcopter Arms + Motors + Spinning Rotor Discs
    data class ArmRenderItem(
        val index: Int,
        val motorPos: Vec3,
        val proj: ProjectedPoint,
        val isFront: Boolean,
        val spinSign: Float
    )

    val hubTop = projectBodyPoint(Vec3(0f, 0f, 0.16f), droneCenter, droneUnitPx)
    val hubBottom = projectBodyPoint(Vec3(0f, 0f, -0.10f), droneCenter, droneUnitPx)

    val arms = armCoords.mapIndexed { idx, coord ->
        ArmRenderItem(
            index = idx,
            motorPos = coord,
            proj = projectBodyPoint(coord, droneCenter, droneUnitPx),
            isFront = idx < 2,
            spinSign = if (idx == 0 || idx == 3) 1f else -1f
        )
    }.sortedByDescending { it.proj.depth } // Painter's algorithm: farthest first

    fun drawArmAndRotor(item: ArmRenderItem) {
        val m = item.proj
        // Carbon-fiber arm strut (dark body + specular highlight edge)
        drawLine(
            color = Color(0xFF1A2230),
            start = Offset(hubBottom.x, hubBottom.y),
            end = Offset(m.x, m.y),
            strokeWidth = 5.4f * densityScale * zoomScale * m.scale,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color(0xFF475A75),
            start = Offset(hubTop.x, hubTop.y),
            end = Offset(m.x, m.y),
            strokeWidth = 2.0f * densityScale * zoomScale * m.scale,
            cap = StrokeCap.Round
        )

        // Motor nacelle housing
        drawCircle(
            color = Color(0xFF111824),
            radius = 4.6f * densityScale * zoomScale * m.scale,
            center = Offset(m.x, m.y)
        )

        // Aviation Navigation LED on arm tip (Red = Front, Emerald = Rear)
        val ledColor = if (item.isFront) AlertRed else TelemetryEmerald
        drawCircle(
            color = ledColor.copy(alpha = 0.4f),
            radius = 5.8f * densityScale * zoomScale * m.scale,
            center = Offset(m.x, m.y)
        )
        drawCircle(
            color = ledColor,
            radius = 2.4f * densityScale * zoomScale * m.scale,
            center = Offset(m.x, m.y)
        )

        // 3D Tilted Rotor Guard / Spinning Prop Disc
        val rotorRadiusBody = 0.56f
        val ringSteps = 18
        val ringPath = Path()
        for (s in 0..ringSteps) {
            val angle = (s.toFloat() / ringSteps) * 2f * PI.toFloat()
            val rp = projectBodyPoint(
                Vec3(
                    item.motorPos.x + cos(angle) * rotorRadiusBody,
                    item.motorPos.y + sin(angle) * rotorRadiusBody,
                    item.motorPos.z + 0.08f
                ),
                droneCenter,
                droneUnitPx
            )
            if (s == 0) ringPath.moveTo(rp.x, rp.y) else ringPath.lineTo(rp.x, rp.y)
        }
        ringPath.close()

        // Motion-blur translucent disc when spinning
        val discAlpha = 0.08f + telemetry.rotorRpmFactor * 0.20f
        drawPath(path = ringPath, color = AviationCyan.copy(alpha = discAlpha))
        drawPath(
            path = ringPath,
            color = AviationCyan.copy(alpha = 0.35f + telemetry.rotorRpmFactor * 0.55f),
            style = Stroke(width = 1.6f * densityScale * m.scale)
        )

        // Spinning 2-blade propeller projected in 3D
        val bladeAngle = telemetry.rotorPhaseRad * item.spinSign + item.index * 0.9f
        val bladeR = rotorRadiusBody * 0.94f
        val b1 = projectBodyPoint(
            Vec3(
                item.motorPos.x + cos(bladeAngle) * bladeR,
                item.motorPos.y + sin(bladeAngle) * bladeR,
                item.motorPos.z + 0.09f
            ),
            droneCenter,
            droneUnitPx
        )
        val b2 = projectBodyPoint(
            Vec3(
                item.motorPos.x - cos(bladeAngle) * bladeR,
                item.motorPos.y - sin(bladeAngle) * bladeR,
                item.motorPos.z + 0.09f
            ),
            droneCenter,
            droneUnitPx
        )
        drawLine(
            color = Color(0xFFE0F7FA).copy(alpha = if (telemetry.rotorRpmFactor > 0.5f) 0.72f else 0.95f),
            start = Offset(b1.x, b1.y),
            end = Offset(b2.x, b2.y),
            strokeWidth = 2.2f * densityScale * zoomScale * m.scale,
            cap = StrokeCap.Round
        )
    }

    // Draw back arms first (depth > 0), then central 3D fuselage, then front arms (depth <= 0)
    arms.filter { it.proj.depth >= 0f }.forEach { drawArmAndRotor(it) }

    // 4. Central 3D Carbon-Fiber Fuselage + Gimbal Camera Nose
    val bodyLower = listOf(
        Vec3(0f, 0.72f, -0.14f),
        Vec3(0.42f, 0.16f, -0.14f),
        Vec3(0.32f, -0.68f, -0.14f),
        Vec3(-0.32f, -0.68f, -0.14f),
        Vec3(-0.42f, 0.16f, -0.14f)
    ).map { projectBodyPoint(it, droneCenter, droneUnitPx) }

    val bodyUpper = listOf(
        Vec3(0f, 0.64f, 0.22f),
        Vec3(0.34f, 0.14f, 0.22f),
        Vec3(0.24f, -0.58f, 0.20f),
        Vec3(-0.24f, -0.58f, 0.20f),
        Vec3(-0.34f, 0.14f, 0.22f)
    ).map { projectBodyPoint(it, droneCenter, droneUnitPx) }

    val lowerPath = Path().apply {
        moveTo(bodyLower[0].x, bodyLower[0].y)
        bodyLower.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path = lowerPath, color = Color(0xFF0E1522))

    val upperPath = Path().apply {
        moveTo(bodyUpper[0].x, bodyUpper[0].y)
        bodyUpper.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(
        path = upperPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF495B75), Color(0xFF1F2B3E)),
            start = Offset(bodyUpper[0].x, bodyUpper[0].y),
            end = Offset(bodyUpper[2].x, bodyUpper[2].y)
        )
    )
    drawPath(
        path = upperPath,
        color = AviationCyan.copy(alpha = 0.65f),
        style = Stroke(width = 1.2f * densityScale)
    )

    // Front 3-axis gimbal camera lens
    val gimbal = projectBodyPoint(Vec3(0f, 0.66f, -0.04f), droneCenter, droneUnitPx)
    drawCircle(
        color = Color(0xFF0A0F18),
        radius = 4.2f * densityScale * zoomScale * gimbal.scale,
        center = Offset(gimbal.x, gimbal.y)
    )
    drawCircle(
        color = AviationCyan,
        radius = 2.0f * densityScale * zoomScale * gimbal.scale,
        center = Offset(gimbal.x, gimbal.y)
    )

    // Draw front arms on top of fuselage
    arms.filter { it.proj.depth < 0f }.forEach { drawArmAndRotor(it) }
}
