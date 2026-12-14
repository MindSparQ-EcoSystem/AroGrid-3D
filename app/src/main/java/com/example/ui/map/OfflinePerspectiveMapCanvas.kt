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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.example.data.OfflineTileManager
import com.example.data.OfflineTileStyle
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
import com.example.viewmodel.MapViewportBounds
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Built-in 3D Perspective Offline Tile Map Renderer.
 * Renders cached Slippy Map tiles (and streams/caches open tiles when online without a Google Maps key)
 * on a tilted 3D ground plane with full pan/zoom/rotate gestures, tactical topo grid fallback,
 * geofence perimeter, flight trail, waypoints, and exact screen-coordinate sync with Drone3DOverlay.
 */
@Composable
fun OfflinePerspectiveMapCanvas(
    telemetry: DroneTelemetry,
    cameraMode: CameraFollowMode,
    tileStyle: OfflineTileStyle,
    allowNetworkTileFetch: Boolean,
    tileManager: OfflineTileManager,
    tileRevision: Long,
    flightTrail: List<GeoPoint>,
    waypoints: List<WaypointDraft>,
    geofenceRadiusMeters: Float,
    isPlanningMode: Boolean,
    focusCameraTarget: Pair<GeoPoint, Float>?,
    onConsumeFocusTarget: () -> Unit,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onViewportBoundsChanged: (MapViewportBounds) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var camLat by remember { mutableStateOf(telemetry.latitude) }
    var camLng by remember { mutableStateOf(telemetry.longitude) }
    var camZoom by remember { mutableFloatStateOf(16.2f) }
    var camBearing by remember { mutableFloatStateOf(0f) }
    var camTilt by remember { mutableFloatStateOf(cameraMode.defaultTilt) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    // Smooth camera follow behavior
    LaunchedEffect(
        telemetry.latitude,
        telemetry.longitude,
        telemetry.yawDeg,
        cameraMode
    ) {
        val targetTilt = cameraMode.defaultTilt
        camTilt += (targetTilt - camTilt) * 0.14f

        when (cameraMode) {
            CameraFollowMode.CHASE_3D -> {
                camLat += (telemetry.latitude - camLat) * 0.22
                camLng += (telemetry.longitude - camLng) * 0.22
                val deltaYaw = GeodeticMath.shortestAngleDeltaDeg(camBearing, telemetry.yawDeg)
                camBearing = GeodeticMath.normalizeHeading(camBearing + deltaYaw * 0.14f)
            }
            CameraFollowMode.ORBIT_3D -> {
                // Keep user's chosen bearing & pan offset unless explicitly refocused
            }
            CameraFollowMode.TOP_DOWN -> {
                val deltaNorth = GeodeticMath.shortestAngleDeltaDeg(camBearing, 0f)
                camBearing = GeodeticMath.normalizeHeading(camBearing + deltaNorth * 0.18f)
            }
        }
    }

    // One-shot focus jump (e.g., jumping to downloaded offline region or GPS Home)
    LaunchedEffect(focusCameraTarget) {
        if (focusCameraTarget != null) {
            camLat = focusCameraTarget.first.latitude
            camLng = focusCameraTarget.first.longitude
            camZoom = focusCameraTarget.second.coerceIn(11f, 18.5f)
            onConsumeFocusTarget()
        }
    }

    // Report approximate viewport bounds whenever camera moves significantly
    LaunchedEffect(camLat, camLng, camZoom, canvasSize) {
        if (canvasSize.width > 10 && canvasSize.height > 10) {
            val (centerWx, centerWy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())
            val halfW = canvasSize.width * 0.55
            val halfH = canvasSize.height * 0.55
            val (maxLat, minLng) = SlippyMapMath.worldPixelToLatLng(centerWx - halfW, centerWy - halfH, camZoom.toDouble())
            val (minLat, maxLng) = SlippyMapMath.worldPixelToLatLng(centerWx + halfW, centerWy + halfH, camZoom.toDouble())
            onViewportBoundsChanged(
                MapViewportBounds(
                    centerLat = camLat,
                    centerLng = camLng,
                    minLat = minLat,
                    maxLat = maxLat,
                    minLng = minLng,
                    maxLng = maxLng,
                    zoom = camZoom
                )
            )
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
        // Rotate by -bearing
        val rx = (dx * cos(bearingRad) + dy * sin(bearingRad)).toFloat()
        val ry = (-dx * sin(bearingRad) + dy * cos(bearingRad)).toFloat()
        // Foreshorten Y by cos(tilt) + mild perspective depth factor
        val persp = (1f / (1f - (ry / (height * 2.2f)) * sin(Math.toRadians(camTilt.toDouble())).toFloat()))
            .coerceIn(0.45f, 2.2f)
        val sx = width / 2f + rx * persp
        val sy = height * pivotYFraction + ry * tiltCos * persp
        return Offset(sx, sy)
    }

    fun unprojectScreenToGeo(tap: Offset, width: Float, height: Float): GeoPoint {
        val sx = tap.x - width / 2f
        val sy = (tap.y - height * pivotYFraction) / tiltCos
        // Rotate by +bearing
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CockpitObsidian)
            .onSizeChanged { canvasSize = it }
            .pointerInput(isPlanningMode, waypoints, camLat, camLng, camZoom, camBearing, camTilt) {
                detectTapGestures { tapOffset ->
                    // Check if user tapped an existing waypoint pin first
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
                        camZoom = (camZoom + (zoom - 1f) * 2.2f).coerceIn(11f, 18.8f)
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Reference tileRevision so Compose redraws smoothly as tiles finish loading/caching
            @Suppress("UNUSED_VARIABLE")
            val rev = tileRevision

            val w = size.width
            val h = size.height

            // 1. Atmospheric Horizon Sky Band when Tilted in 3D Mode
            if (camTilt > 12f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF060B14), Color(0xFF0E1A2B), CockpitObsidian),
                        startY = 0f,
                        endY = h * 0.36f
                    )
                )
            }

            // 2. Render Slippy Map Tiles (Local Cache + Optional Online Stream Cache)
            val tileZ = camZoom.roundToInt().coerceIn(11, 17)
            val zoomScaleRatio = 2.0.pow((camZoom - tileZ).toDouble()).toFloat()
            val centerTile = SlippyMapMath.latLngToTile(camLat, camLng, tileZ)
            val nTiles = 1 shl tileZ
            val tileRadius = if (camTilt > 20f) 4 else 3

            var anyTileDrawn = false
            val (centerWx, centerWy) = SlippyMapMath.latLngToWorldPixel(camLat, camLng, camZoom.toDouble())

            for (tx in (centerTile.x - tileRadius)..(centerTile.x + tileRadius)) {
                for (ty in (centerTile.y - tileRadius)..(centerTile.y + tileRadius)) {
                    if (ty < 0 || ty >= nTiles) continue
                    val wrappedX = ((tx % nTiles) + nTiles) % nTiles
                    val bmp = tileManager.getTileBitmap(
                        style = tileStyle,
                        z = tileZ,
                        x = wrappedX,
                        y = ty,
                        allowNetworkFetch = allowNetworkTileFetch,
                        scope = scope
                    )
                    if (bmp != null) {
                        anyTileDrawn = true
                        // Project tile center and draw transformed on tilted plane
                        val tileWorldSize = 256.0 * zoomScaleRatio
                        val tileCenterWx = (tx + 0.5) * tileWorldSize
                        val tileCenterWy = (ty + 0.5) * tileWorldSize
                        val dx = (tileCenterWx - centerWx).toFloat()
                        val dy = (tileCenterWy - centerWy).toFloat()
                        val rx = (dx * cos(bearingRad) + dy * sin(bearingRad)).toFloat()
                        val ry = (-dx * sin(bearingRad) + dy * cos(bearingRad)).toFloat()

                        val screenCx = w / 2f + rx
                        val screenCy = h * pivotYFraction + ry * tiltCos
                        val drawW = (tileWorldSize.toFloat() * 1.015f)
                        val drawH = (tileWorldSize.toFloat() * tiltCos * 1.015f)

                        if (screenCx + drawW > -120f && screenCx - drawW < w + 120f &&
                            screenCy + drawH > -120f && screenCy - drawH < h + 120f
                        ) {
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
                                alpha = 0.92f
                            )
                            drawContext.canvas.restore()
                        }
                    }
                }
            }

            // 3. Tactical Topographic Grid Overlay (prominent when uncached offline, subtle HUD grid over tiles)
            drawTacticalGroundGrid(
                homeLat = telemetry.homeLatitude,
                homeLng = telemetry.homeLongitude,
                geofenceRadiusMeters = geofenceRadiusMeters,
                gridAlpha = if (anyTileDrawn) 0.16f else 0.45f,
                project = { lat, lng -> projectGeoToScreen(lat, lng, w, h) }
            )

            // 4. Flight Breadcrumb Trail
            if (flightTrail.size >= 2) {
                val trailPath = Path()
                flightTrail.forEachIndexed { idx, pt ->
                    val p = projectGeoToScreen(pt.latitude, pt.longitude, w, h)
                    if (idx == 0) trailPath.moveTo(p.x, p.y) else trailPath.lineTo(p.x, p.y)
                }
                drawPath(
                    path = trailPath,
                    color = AviationCyan.copy(alpha = 0.72f),
                    style = Stroke(width = 2.5f * density, cap = StrokeCap.Round)
                )
            }

            // 5. Home Pad Marker
            val homeScreen = projectGeoToScreen(telemetry.homeLatitude, telemetry.homeLongitude, w, h)
            drawHomePad(homeScreen)

            // 6. Planned Waypoint Mission Route + 3D Altitude Posts + Numbered Waypoint Pins
            if (waypoints.isNotEmpty()) {
                val routePath = Path()
                routePath.moveTo(homeScreen.x, homeScreen.y)
                waypoints.forEach { wp ->
                    val p = projectGeoToScreen(wp.latitude, wp.longitude, w, h)
                    routePath.lineTo(p.x, p.y)
                }
                drawPath(
                    path = routePath,
                    color = CautionAmber.copy(alpha = 0.85f),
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
                            color = (if (isCurrent) TelemetryEmerald else CautionAmber).copy(alpha = 0.75f),
                            start = groundPt,
                            end = topPt,
                            strokeWidth = 1.8f * density
                        )
                        drawCircle(
                            color = CautionAmber.copy(alpha = 0.5f),
                            radius = 3.5f * density,
                            center = groundPt
                        )
                    }

                    val pinColor = if (isCurrent) TelemetryEmerald else CautionAmber
                    drawCircle(
                        color = pinColor.copy(alpha = 0.25f),
                        radius = 18f * density,
                        center = topPt
                    )
                    drawCircle(
                        color = pinColor,
                        radius = 11f * density,
                        center = topPt
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        "${idx + 1}",
                        topPt.x,
                        topPt.y + 4f * density,
                        wpPaint
                    )
                }
            }

            // 7. Horizon Atmospheric Haze for 3D Depth Perception
            if (camTilt > 15f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(CockpitObsidian, CockpitObsidian.copy(alpha = 0.45f), Color.Transparent),
                        startY = 0f,
                        endY = h * 0.22f
                    )
                )
            }
        }

        // 8. Synchronized 3D Animated Drone Layer
        Drone3DOverlay(
            telemetry = telemetry,
            groundScreenOffset = droneScreenAnchor,
            cameraTiltDeg = camTilt,
            cameraBearingDeg = camBearing,
            cameraZoom = camZoom
        )
    }
}

private fun DrawScope.drawTacticalGroundGrid(
    homeLat: Double,
    homeLng: Double,
    geofenceRadiusMeters: Float,
    gridAlpha: Float,
    project: (Double, Double) -> Offset
) {
    val gridExtentMeters = 1000.0
    val stepMeters = 100.0
    val steps = (gridExtentMeters / stepMeters).toInt()

    // North-South & East-West tactical 100m grid lines around Home Point
    for (i in -steps..steps) {
        val offset = i * stepMeters
        val isMajor = i % 5 == 0
        val lineColor = AviationCyan.copy(alpha = if (isMajor) gridAlpha * 1.15f else gridAlpha * 0.55f)
        val strokeW = if (isMajor) 1.3f * density else 0.7f * density

        val nStart = GeodeticMath.offsetByEnuMeters(homeLat, homeLng, -gridExtentMeters, offset)
        val nEnd = GeodeticMath.offsetByEnuMeters(homeLat, homeLng, gridExtentMeters, offset)
        drawLine(
            color = lineColor,
            start = project(nStart.latitude, nStart.longitude),
            end = project(nEnd.latitude, nEnd.longitude),
            strokeWidth = strokeW
        )

        val eStart = GeodeticMath.offsetByEnuMeters(homeLat, homeLng, offset, -gridExtentMeters)
        val eEnd = GeodeticMath.offsetByEnuMeters(homeLat, homeLng, offset, gridExtentMeters)
        drawLine(
            color = lineColor,
            start = project(eStart.latitude, eStart.longitude),
            end = project(eEnd.latitude, eEnd.longitude),
            strokeWidth = strokeW
        )
    }

    // Concentric Range Rings (100m, 300m, Geofence)
    val rings = listOf(100.0, 300.0, geofenceRadiusMeters.toDouble())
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
            color = if (isGeofence) CautionAmber.copy(alpha = 0.52f) else AviationCyan.copy(alpha = gridAlpha * 0.8f),
            style = Stroke(
                width = if (isGeofence) 2f * density else 1f * density,
                pathEffect = if (isGeofence) PathEffect.dashPathEffect(floatArrayOf(10f * density, 8f * density)) else null
            )
        )
    }
}

private fun DrawScope.drawHomePad(center: Offset) {
    drawCircle(
        color = TelemetryEmerald.copy(alpha = 0.22f),
        radius = 18f * density,
        center = center
    )
    drawCircle(
        color = TelemetryEmerald,
        radius = 10f * density,
        center = center,
        style = Stroke(width = 2f * density)
    )
    val hPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.parseColor("#00E676")
        textSize = 11f * density
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
        isAntiAlias = true
    }
    drawContext.canvas.nativeCanvas.drawText("H", center.x, center.y + 4f * density, hPaint)
}
