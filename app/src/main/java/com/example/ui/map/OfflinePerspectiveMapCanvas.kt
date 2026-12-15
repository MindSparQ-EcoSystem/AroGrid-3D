package com.example.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.data.CopernicusTerrainEngine
import com.example.data.OfflineMapPackageManager
import com.example.data.OfflinePackageEntity
import com.example.data.OfflinePackageFormat
import com.example.data.SlippyMapMath
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.engine.WaypointDraft
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.TelemetryEmerald
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 100% Zero-Network Offline 3D Terrain & Local MBTiles Map Viewport.
 * - Renders local SQLite .mbtiles raster tiles directly from device storage when an MBTiles package is active.
 * - Renders real-time Copernicus/Nepal DEM hypsometric elevation contours & topographic terrain shading
 *   offline (covering Butwal/Chure Hills, Dang Valley, Kathmandu, Pokhara) with 3D tilt, bearing,
 *   geofence ring, flight breadcrumb trail, 3D altitude waypoint posts, and synchronized Drone3DOverlay.
 */
@Composable
fun OfflinePerspectiveMapCanvas(
    telemetryFlow: StateFlow<DroneTelemetry>,
    telemetry: DroneTelemetry,
    cameraMode: CameraFollowMode,
    activeOfflinePackage: OfflinePackageEntity?,
    packageManager: OfflineMapPackageManager,
    terrainEngine: CopernicusTerrainEngine,
    demRevision: Long,
    flightTrail: List<GeoPoint>,
    waypoints: List<WaypointDraft>,
    geofenceRadiusMeters: Float,
    terrainExaggeration: Float,
    isPlanningMode: Boolean,
    focusCameraTarget: Pair<GeoPoint, Float>?,
    onConsumeFocusTarget: () -> Unit,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var camLat by remember { mutableStateOf(telemetry.latitude) }
    var camLng by remember { mutableStateOf(telemetry.longitude) }
    var camZoom by remember { mutableFloatStateOf(15.6f) }
    var camBearing by remember { mutableFloatStateOf(0f) }
    var camTilt by remember { mutableFloatStateOf(cameraMode.defaultTilt) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    LaunchedEffect(cameraMode) {
        var prevNanos = System.nanoTime()
        while (isActive) {
            withFrameNanos { now ->
                val dt = ((now - prevNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
                prevNanos = now
                val t = telemetryFlow.value
                val alphaTilt = (1.0 - kotlin.math.exp(-7.0 * dt)).toFloat()
                camTilt += (cameraMode.defaultTilt - camTilt) * alphaTilt
                when (cameraMode) {
                    CameraFollowMode.CHASE_3D, CameraFollowMode.FPV_COCKPIT,
                    CameraFollowMode.LIVE_3D -> {
                        val alphaPos = 1.0 - kotlin.math.exp(-8.5 * dt)
                        val alphaYaw = (1.0 - kotlin.math.exp(-6.5 * dt)).toFloat()
                        camLat += (t.latitude - camLat) * alphaPos
                        camLng += (t.longitude - camLng) * alphaPos
                        val deltaYaw = GeodeticMath.shortestAngleDeltaDeg(camBearing, t.yawDeg)
                        camBearing = GeodeticMath.normalizeHeading(camBearing + deltaYaw * alphaYaw)
                    }
                    CameraFollowMode.ORBIT_3D, CameraFollowMode.FREE_CAM,
                    CameraFollowMode.MOBILE_FOLLOW_3D, CameraFollowMode.MOBILE_TOP_DOWN -> Unit
                    CameraFollowMode.TOP_DOWN -> {
                        val alphaPos = 1.0 - kotlin.math.exp(-7.0 * dt)
                        val alphaYaw = (1.0 - kotlin.math.exp(-6.0 * dt)).toFloat()
                        camLat += (t.latitude - camLat) * alphaPos
                        camLng += (t.longitude - camLng) * alphaPos
                        val deltaNorth = GeodeticMath.shortestAngleDeltaDeg(camBearing, 0f)
                        camBearing = GeodeticMath.normalizeHeading(camBearing + deltaNorth * alphaYaw)
                    }
                }
            }
        }
    }

    LaunchedEffect(focusCameraTarget) {
        if (focusCameraTarget != null) {
            camLat = focusCameraTarget.first.latitude
            camLng = focusCameraTarget.first.longitude
            camZoom = focusCameraTarget.second.coerceIn(11f, 18.5f)
            onConsumeFocusTarget()
        }
    }

    val pivotYFraction = if (camTilt > 15f) 0.58f else 0.50f
    val tiltCos = cos(Math.toRadians(camTilt.toDouble())).toFloat().coerceAtLeast(0.32f)
    val bearingRad = Math.toRadians(camBearing.toDouble())

    fun projectGeoToScreen(lat: Double, lng: Double, width: Float, height: Float): Offset {
        val (cwx, cwy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())
        val (wx, wy) = SlippyMapMath.latLngToWorldPixel(lat, lng, camZoom.toDouble())
        val dx = (wx - cwx).toFloat()
        val dy = (wy - cwy).toFloat()
        val rx = (dx * cos(bearingRad) + dy * sin(bearingRad)).toFloat()
        val ry = (-dx * sin(bearingRad) + dy * cos(bearingRad)).toFloat()
        val persp = (1f / (1f - (ry / (height * 2.2f)) * sin(Math.toRadians(camTilt.toDouble())).toFloat()))
            .coerceIn(0.45f, 2.2f)
        return Offset(width / 2f + rx * persp, height * pivotYFraction + ry * tiltCos * persp)
    }

    fun unprojectScreenToGeo(tap: Offset, width: Float, height: Float): GeoPoint {
        val sx = tap.x - width / 2f
        val sy = (tap.y - height * pivotYFraction) / tiltCos
        val dx = sx * cos(bearingRad) - sy * sin(bearingRad)
        val dy = sx * sin(bearingRad) + sy * cos(bearingRad)
        val (cwx, cwy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())
        val (lat, lng) = SlippyMapMath.worldPixelToLatLng(cwx + dx, cwy + dy, camZoom.toDouble())
        return GeoPoint(lat, lng)
    }

    val droneScreenAnchor = remember(
        telemetry.latitude, telemetry.longitude, camLat, camLng, camZoom, camBearing, camTilt, canvasSize
    ) {
        if (canvasSize.width > 1 && canvasSize.height > 1) {
            projectGeoToScreen(
                telemetry.latitude, telemetry.longitude,
                canvasSize.width.toFloat(), canvasSize.height.toFloat()
            )
        } else null
    }

    val isMbTilesActive = activeOfflinePackage != null &&
        activeOfflinePackage.format == OfflinePackageFormat.MBTILES.id

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CockpitObsidian)
            .onSizeChanged { canvasSize = it }
            .pointerInput(isPlanningMode, waypoints, camLat, camLng, camZoom, camBearing, camTilt) {
                detectTapGestures { tapOffset ->
                    val hitWp = waypoints.firstOrNull { wp ->
                        val pt = projectGeoToScreen(wp.latitude, wp.longitude, size.width.toFloat(), size.height.toFloat())
                        hypot(pt.x - tapOffset.x, pt.y - tapOffset.y) < 42f * density
                    }
                    if (hitWp != null) {
                        onWaypointTap(hitWp.id)
                    } else if (isPlanningMode) {
                        val geo = unprojectScreenToGeo(tapOffset, size.width.toFloat(), size.height.toFloat())
                        onMapTap(geo.latitude, geo.longitude)
                    }
                }
            }
            .pointerInput(cameraMode) {
                detectTransformGestures { _, pan, zoom, rotation ->
                    if (zoom != 1f) {
                        camZoom = (camZoom + (zoom - 1f) * 2.2f).coerceIn(11f, 18.5f)
                    }
                    if (cameraMode != CameraFollowMode.CHASE_3D) {
                        if (rotation != 0f && cameraMode == CameraFollowMode.ORBIT_3D) {
                            camBearing = GeodeticMath.normalizeHeading(camBearing - rotation)
                        }
                        if (pan != Offset.Zero) {
                            val bRad = Math.toRadians(camBearing.toDouble())
                            val adjPanY = pan.y / cos(Math.toRadians(camTilt.toDouble())).coerceAtLeast(0.35)
                            val worldDx = -(pan.x * cos(bRad) - adjPanY * sin(bRad))
                            val worldDy = -(pan.x * sin(bRad) + adjPanY * cos(bRad))
                            val (cwx, cwy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())
                            val (newLat, newLng) = SlippyMapMath.worldPixelToLatLng(cwx + worldDx, cwy + worldDy, camZoom.toDouble())
                            camLat = newLat
                            camLng = newLng
                        }
                    }
                }
            }
    ) {
        val stepDeg = when {
            camZoom >= 17.2f -> 0.00035
            camZoom >= 15.5f -> 0.00070
            else -> 0.00140
        }
        val snappedLat = floor(camLat / stepDeg) * stepDeg
        val snappedLng = floor(camLng / stepDeg) * stepDeg
        val gridHalfCells = 9
        val gridCols = gridHalfCells * 2 + 1
        val elevations = remember(snappedLat, snappedLng, stepDeg, demRevision) {
            Array(gridCols) { r ->
                val lat = snappedLat + (r - gridHalfCells) * stepDeg
                FloatArray(gridCols) { c ->
                    val lng = snappedLng + (c - gridHalfCells) * stepDeg
                    terrainEngine.sampleGroundElevationMsl(lat, lng)
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val rev = demRevision
            val w = size.width
            val h = size.height

            // 1. Deep Atmospheric Horizon Sky
            if (camTilt > 12f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF050A12), Color(0xFF0E1B2E), CockpitObsidian),
                        startY = 0f,
                        endY = h * 0.36f
                    )
                )
            }

            // 2. Local MBTiles Raster Tile Layer (if user imported & activated an .mbtiles archive)
            var drewMbTiles = false
            if (isMbTilesActive && activeOfflinePackage != null) {
                val tileZ = camZoom.roundToInt().coerceIn(activeOfflinePackage.minZoom, activeOfflinePackage.maxZoom)
                val zoomScaleRatio = 2.0.pow((camZoom - tileZ).toDouble()).toFloat()
                val (_, centerX, centerY) = SlippyMapMath.latLngToTile(camLat, camLng, tileZ)
                val nTiles = 1 shl tileZ
                val tileRadius = 3
                val (centerWx, centerWy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())

                for (tx in (centerX - tileRadius)..(centerX + tileRadius)) {
                    for (ty in (centerY - tileRadius)..(centerY + tileRadius)) {
                        if (ty < 0 || ty >= nTiles) continue
                        val wrappedX = ((tx % nTiles) + nTiles) % nTiles
                        val bmp = packageManager.getMbTilesRasterBitmap(activeOfflinePackage.filePath, tileZ, wrappedX, ty)
                        if (bmp != null) {
                            drewMbTiles = true
                            val tileWorldSize = 256.0 * zoomScaleRatio
                            drawContext.canvas.save()
                            drawContext.canvas.translate(w / 2f, h * pivotYFraction)
                            drawContext.canvas.scale(1f, tiltCos)
                            drawContext.canvas.rotate(-camBearing)
                            val left = (tx * tileWorldSize - centerWx).toFloat()
                            val top = (ty * tileWorldSize - centerWy).toFloat()
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(floor(left).toInt(), floor(top).toInt()),
                                dstSize = IntSize(ceil(tileWorldSize).toInt() + 1, ceil(tileWorldSize).toInt() + 1),
                                alpha = 0.94f
                            )
                            drawContext.canvas.restore()
                        }
                    }
                }
            }

            // 3. Offline 3D DEM Terrain Wireframe & Elevation Shading (World-Anchored, non-sliding!)
            if (!drewMbTiles) {
                drawOffline3DTerrainMesh(
                    centerLat = camLat,
                    centerLng = camLng,
                    snappedLat = snappedLat,
                    snappedLng = snappedLng,
                    stepDeg = stepDeg,
                    gridHalfCells = gridHalfCells,
                    elevations = elevations,
                    camZoom = camZoom,
                    camTiltDeg = camTilt,
                    exaggeration = terrainExaggeration,
                    baseElev = elevations[gridHalfCells][gridHalfCells],
                    project = { lat, lng -> projectGeoToScreen(lat, lng, w, h) }
                )
            }

            // 4. Tactical Geofence & Range Rings
            drawTacticalGeofenceRings(
                homeLat = telemetry.homeLatitude,
                homeLng = telemetry.homeLongitude,
                geofenceRadiusMeters = geofenceRadiusMeters,
                project = { lat, lng -> projectGeoToScreen(lat, lng, w, h) }
            )

            // 5. Flight Trail
            if (flightTrail.size >= 2) {
                val trailPath = Path()
                flightTrail.forEachIndexed { idx, pt ->
                    val p = projectGeoToScreen(pt.latitude, pt.longitude, w, h)
                    if (idx == 0) trailPath.moveTo(p.x, p.y) else trailPath.lineTo(p.x, p.y)
                }
                drawPath(
                    path = trailPath,
                    color = AviationCyan.copy(alpha = 0.80f),
                    style = Stroke(width = 2.6f * density, cap = StrokeCap.Round)
                )
            }

            // 6. Home Pad
            val homeScreen = projectGeoToScreen(telemetry.homeLatitude, telemetry.homeLongitude, w, h)
            drawHomePad(homeScreen)

            // 7. Waypoint Mission Route + 3D Altitude Posts
            if (waypoints.isNotEmpty()) {
                val routePath = Path()
                routePath.moveTo(homeScreen.x, homeScreen.y)
                waypoints.forEach { wp ->
                    val p = projectGeoToScreen(wp.latitude, wp.longitude, w, h)
                    routePath.lineTo(p.x, p.y)
                }
                drawPath(
                    path = routePath,
                    color = CautionAmber.copy(alpha = 0.88f),
                    style = Stroke(
                        width = 2.8f * density,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f * density, 8f * density))
                    )
                )

                val wpPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.parseColor("#0A0F18")
                    textSize = 11f * density
                    textAlign = android.graphics.Paint.Align.CENTER
                    isFakeBoldText = true
                    isAntiAlias = true
                }

                waypoints.forEachIndexed { idx, wp ->
                    val groundPt = projectGeoToScreen(wp.latitude, wp.longitude, w, h)
                    val isCurrent = telemetry.activeWaypointIndex == idx
                    val postLift = if (camTilt > 12f) (wp.altitudeMeters * 0.8f * density).coerceIn(10f, 55f * density) else 0f
                    val topPt = Offset(groundPt.x, groundPt.y - postLift)

                    if (postLift > 2f) {
                        drawLine(
                            color = (if (isCurrent) TelemetryEmerald else CautionAmber).copy(alpha = 0.78f),
                            start = groundPt,
                            end = topPt,
                            strokeWidth = 1.8f * density
                        )
                        drawCircle(color = CautionAmber.copy(alpha = 0.55f), radius = 3.5f * density, center = groundPt)
                    }

                    val pinColor = if (isCurrent) TelemetryEmerald else CautionAmber
                    drawCircle(color = pinColor.copy(alpha = 0.24f), radius = 18f * density, center = topPt)
                    drawCircle(color = pinColor, radius = 11f * density, center = topPt)
                    drawContext.canvas.nativeCanvas.drawText("${idx + 1}", topPt.x, topPt.y + 4f * density, wpPaint)
                }
            }

            if (camTilt > 15f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(CockpitObsidian, CockpitObsidian.copy(alpha = 0.42f), Color.Transparent),
                        startY = 0f,
                        endY = h * 0.22f
                    )
                )
            }
        }

        // 8. Synchronized 3D Animated Drone Layer
        Drone3DOverlay(
            telemetryFlow = telemetryFlow,
            groundAnchorProvider = {
                val t = telemetryFlow.value
                if (canvasSize.width > 1 && canvasSize.height > 1) {
                    projectGeoToScreen(
                        t.latitude, t.longitude,
                        canvasSize.width.toFloat(), canvasSize.height.toFloat()
                    )
                } else null
            },
            cameraTiltProvider = { camTilt },
            cameraBearingProvider = { camBearing },
            cameraZoomProvider = { camZoom },
            cameraMode = cameraMode
        )
    }
}

/**
 * Renders a genuine World-Anchored 3D Elevation Wireframe + Shaded Hypsometric Relief Mesh
 * sampled from CopernicusTerrainEngine — cells snap to world coordinates so ground visibly scrolls
 * smoothly as the drone flies!
 */
private fun DrawScope.drawOffline3DTerrainMesh(
    centerLat: Double,
    centerLng: Double,
    snappedLat: Double,
    snappedLng: Double,
    stepDeg: Double,
    gridHalfCells: Int,
    elevations: Array<FloatArray>,
    camZoom: Float,
    camTiltDeg: Float,
    exaggeration: Float,
    baseElev: Float,
    project: (Double, Double) -> Offset
) {
    val liftFactor = (sin(Math.toRadians(camTiltDeg.toDouble())).toFloat() * 0.14f * exaggeration * density)
    val gridCols = gridHalfCells * 2 + 1
    val projectedPts = Array(gridCols) { Array(gridCols) { Offset.Zero } }

    for (r in 0 until gridCols) {
        val lat = snappedLat + (r - gridHalfCells) * stepDeg
        for (c in 0 until gridCols) {
            val lng = snappedLng + (c - gridHalfCells) * stepDeg
            val elev = elevations[r][c]
            val flat = project(lat, lng)
            val relLift = ((elev - baseElev) * liftFactor).coerceIn(-56f * density, 140f * density)
            projectedPts[r][c] = Offset(flat.x, flat.y - relLift)
        }
    }

    // 1. Filled translucent hypsometric quads with simple directional slope shading
    val quadPath = Path()
    for (r in 0 until gridCols - 1) {
        for (c in 0 until gridCols - 1) {
            val e00 = elevations[r][c]
            val e01 = elevations[r][c + 1]
            val e10 = elevations[r + 1][c]
            val slopeBias = ((e10 - e00) + (e01 - e00)) * 0.008f
            val elevDelta = ((e00 + e01 + e10) / 3f) - baseElev
            val baseColor = when {
                elevDelta > 120f -> AviationCyan
                elevDelta > 35f -> CautionAmber
                else -> TelemetryEmerald
            }
            val quadAlpha = (0.07f + slopeBias.coerceIn(-0.04f, 0.10f)).coerceIn(0.03f, 0.18f)
            quadPath.reset()
            quadPath.moveTo(projectedPts[r][c].x, projectedPts[r][c].y)
            quadPath.lineTo(projectedPts[r][c + 1].x, projectedPts[r][c + 1].y)
            quadPath.lineTo(projectedPts[r + 1][c + 1].x, projectedPts[r + 1][c + 1].y)
            quadPath.lineTo(projectedPts[r + 1][c].x, projectedPts[r + 1][c].y)
            quadPath.close()
            drawPath(path = quadPath, color = baseColor.copy(alpha = quadAlpha))
        }
    }

    // 2. Crisp hypsometric elevation-tinted mesh lines
    for (r in 0 until gridCols) {
        for (c in 0 until gridCols) {
            val elevDelta = elevations[r][c] - baseElev
            val meshColor = when {
                elevDelta > 120f -> AviationCyan.copy(alpha = 0.48f)
                elevDelta > 35f -> CautionAmber.copy(alpha = 0.38f)
                else -> TelemetryEmerald.copy(alpha = 0.28f)
            }
            if (c + 1 < gridCols) {
                drawLine(
                    color = meshColor,
                    start = projectedPts[r][c],
                    end = projectedPts[r][c + 1],
                    strokeWidth = 1.1f * density
                )
            }
            if (r + 1 < gridCols) {
                drawLine(
                    color = meshColor,
                    start = projectedPts[r][c],
                    end = projectedPts[r + 1][c],
                    strokeWidth = 1.1f * density
                )
            }
        }
    }

    // 3. Fine ~10m world-anchored tactical crosshairs when zoomed in close so slow motion is unmistakable
    if (camZoom >= 16.6f) {
        val subStep = 0.00010 // ~11m
        val subLat = floor(centerLat / subStep) * subStep
        val subLng = floor(centerLng / subStep) * subStep
        val armPx = 3.5f * density
        for (sr in -6..6) {
            val lat = subLat + sr * subStep
            for (sc in -6..6) {
                val lng = subLng + sc * subStep
                val p = project(lat, lng)
                if (p.x in -20f..(size.width + 20f) && p.y in -20f..(size.height + 20f)) {
                    drawLine(
                        color = AviationCyan.copy(alpha = 0.24f),
                        start = Offset(p.x - armPx, p.y),
                        end = Offset(p.x + armPx, p.y),
                        strokeWidth = 1f * density
                    )
                    drawLine(
                        color = AviationCyan.copy(alpha = 0.24f),
                        start = Offset(p.x, p.y - armPx),
                        end = Offset(p.x, p.y + armPx),
                        strokeWidth = 1f * density
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawTacticalGeofenceRings(
    homeLat: Double,
    homeLng: Double,
    geofenceRadiusMeters: Float,
    project: (Double, Double) -> Offset
) {
    val rings = listOf(150.0, 400.0, geofenceRadiusMeters.toDouble())
    rings.forEachIndexed { idx, radius ->
        val isGeofence = idx == rings.lastIndex
        val path = Path()
        val segs = 48
        for (s in 0..segs) {
            val angle = (s.toDouble() / segs) * 2.0 * PI
            val pt = GeodeticMath.offsetByEnuMeters(
                homeLat, homeLng,
                northMeters = cos(angle) * radius,
                eastMeters = sin(angle) * radius
            )
            val screenPt = project(pt.latitude, pt.longitude)
            if (s == 0) path.moveTo(screenPt.x, screenPt.y) else path.lineTo(screenPt.x, screenPt.y)
        }
        path.close()
        drawPath(
            path = path,
            color = if (isGeofence) CautionAmber.copy(alpha = 0.58f) else AviationCyan.copy(alpha = 0.22f),
            style = Stroke(
                width = if (isGeofence) 2f * density else 1f * density,
                pathEffect = if (isGeofence) PathEffect.dashPathEffect(floatArrayOf(10f * density, 8f * density)) else null
            )
        )
    }
}

private fun DrawScope.drawHomePad(center: Offset) {
    drawCircle(color = TelemetryEmerald.copy(alpha = 0.22f), radius = 18f * density, center = center)
    drawCircle(color = TelemetryEmerald, radius = 10f * density, center = center, style = Stroke(width = 2f * density))
    val hPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.parseColor("#00E676")
        textSize = 11f * density
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
        isAntiAlias = true
    }
    drawContext.canvas.nativeCanvas.drawText("H", center.x, center.y + 4f * density, hPaint)
}
