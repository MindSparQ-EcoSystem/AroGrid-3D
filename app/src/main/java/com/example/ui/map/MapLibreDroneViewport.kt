package com.example.ui.map

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.CopernicusTerrainEngine
import com.example.data.OfflineMapPackageManager
import com.example.data.OfflinePackageFormat
import com.example.data.OfflineRegionEntity
import com.example.data.offline.GeoBoundingBox
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.engine.MapStyleMode
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.FlightUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionBase
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionColor
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionHeight
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionOpacity
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.hillshadeExaggeration
import org.maplibre.android.style.layers.PropertyFactory.hillshadeHighlightColor
import org.maplibre.android.style.layers.PropertyFactory.hillshadeShadowColor
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import com.example.location.MobileGpsState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

private class CameraRenderHolder(
    var droneAnchor: Offset? = null,
    var camTiltDeg: Float = 60f,
    var camBearingDeg: Float = 0f,
    var camZoom: Float = 16.7f,
    val ringScreenCoords: FloatArray = FloatArray(16) { Float.NaN }
)

@Composable
fun OpenSourceDroneMapViewport(
    telemetryFlow: StateFlow<DroneTelemetry>,
    hudTelemetry: DroneTelemetry,
    mapTrail: List<GeoPoint>,
    uiState: FlightUiState,
    mobileGps: MobileGpsState,
    isOnline: Boolean,
    offlineRegions: List<OfflineRegionEntity>,
    packageManager: OfflineMapPackageManager,
    terrainEngine: CopernicusTerrainEngine,
    demRevision: Long,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    onAdjustCameraZoom: (Float) -> Unit,
    onSetCameraPitch: (Float) -> Unit,
    onAdjustOrbitHeading: (Float) -> Unit,
    onUpdateAreaSelectorCenter: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePkg = uiState.activeOfflinePackage
    val isLocalPmTiles = uiState.isOfflineActive &&
        activePkg != null &&
        activePkg.format == OfflinePackageFormat.PMTILES.id
    val isMbTilesPkg = uiState.isOfflineActive &&
        activePkg != null &&
        activePkg.format == OfflinePackageFormat.MBTILES.id
    val hasCompletedRegion = uiState.activeOfflineRegion != null ||
        offlineRegions.any { it.status == "COMPLETED" }
    val hasActiveDownload = offlineRegions.any { it.status == "DOWNLOADING" || it.status == "QUEUED" }

    val useMapLibreNative = !isMbTilesPkg &&
        (isLocalPmTiles || (!uiState.isOfflineActive && isOnline) || hasCompletedRegion)

    Box(modifier = modifier.fillMaxSize()) {
        if (useMapLibreNative) {
            MapLibreNative3DViewport(
                telemetryFlow = telemetryFlow,
                hudTelemetry = hudTelemetry,
                mapTrail = mapTrail,
                uiState = uiState,
                mobileGps = mobileGps,
                isOnline = isOnline,
                hasActiveDownload = hasActiveDownload,
                demCacheDirPath = terrainEngine.demCacheDirectoryPath,
                packageManager = packageManager,
                isLocalPmTiles = isLocalPmTiles,
                onMapTap = onMapTap,
                onWaypointTap = onWaypointTap,
                onConsumeFocusTarget = onConsumeFocusTarget,
                onAdjustCameraZoom = onAdjustCameraZoom,
                onSetCameraPitch = onSetCameraPitch,
                onAdjustOrbitHeading = onAdjustOrbitHeading,
                onUpdateAreaSelectorCenter = onUpdateAreaSelectorCenter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            OfflinePerspectiveMapCanvas(
                telemetryFlow = telemetryFlow,
                telemetry = hudTelemetry,
                cameraMode = uiState.cameraMode,
                activeOfflinePackage = activePkg,
                packageManager = packageManager,
                terrainEngine = terrainEngine,
                demRevision = demRevision,
                flightTrail = mapTrail,
                waypoints = uiState.draftWaypoints,
                geofenceRadiusMeters = uiState.settings.geofenceRadiusMeters,
                terrainExaggeration = uiState.settings.terrainExaggeration,
                isPlanningMode = uiState.isMissionPlanningMode,
                focusCameraTarget = uiState.focusCameraTarget,
                onConsumeFocusTarget = onConsumeFocusTarget,
                onMapTap = onMapTap,
                onWaypointTap = onWaypointTap,
                modifier = Modifier.fillMaxSize()
            )
        }

        Surface(
            color = HudSurfaceGlass.copy(alpha = 0.72f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
        ) {
            Text(
                text = when {
                    uiState.activeOfflineRegion != null && uiState.isOfflineActive ->
                        "© OpenStreetMap (ODbL) · Offline: ${uiState.activeOfflineRegion.name} · MapLibre"
                    activePkg != null && uiState.isOfflineActive ->
                        "${activePkg.attribution} · MapLibre"
                    else ->
                        "© OpenStreetMap · OpenFreeMap · Copernicus DEM · MapLibre"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun MapLibreNative3DViewport(
    telemetryFlow: StateFlow<DroneTelemetry>,
    hudTelemetry: DroneTelemetry,
    mapTrail: List<GeoPoint>,
    uiState: FlightUiState,
    mobileGps: MobileGpsState,
    isOnline: Boolean,
    hasActiveDownload: Boolean,
    demCacheDirPath: String,
    packageManager: OfflineMapPackageManager,
    isLocalPmTiles: Boolean,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    onAdjustCameraZoom: (Float) -> Unit,
    onSetCameraPitch: (Float) -> Unit,
    onAdjustOrbitHeading: (Float) -> Unit,
    onUpdateAreaSelectorCenter: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    var viewportSize by remember { mutableStateOf(IntSize(1, 1)) }

    remember(context) {
        MapLibre.getInstance(context.applicationContext)
        true
    }

    LaunchedEffect(uiState.isOfflineActive, isOnline, hasActiveDownload) {
        MapLibre.getInstance(context.applicationContext)
        MapLibre.setConnected(hasActiveDownload || (!uiState.isOfflineActive && isOnline))
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var isUserGesturing by remember { mutableStateOf(false) }
    var lastGestureZoom by remember { mutableDoubleStateOf(uiState.cameraMode.defaultZoom.toDouble()) }
    var lastGestureBearing by remember { mutableDoubleStateOf(0.0) }
    var lastGestureTilt by remember { mutableDoubleStateOf(uiState.cameraPitchDeg.toDouble()) }

    val renderHolder = remember {
        CameraRenderHolder(
            camTiltDeg = uiState.cameraMode.defaultTilt,
            camZoom = uiState.cameraMode.defaultZoom
        )
    }

    val latestUiState by rememberUpdatedState(uiState)
    val latestMobileGps by rememberUpdatedState(mobileGps)
    val latestOnMapTap by rememberUpdatedState(onMapTap)
    val latestOnWaypointTap by rememberUpdatedState(onWaypointTap)
    val latestOnAdjustCameraZoom by rememberUpdatedState(onAdjustCameraZoom)
    val latestOnSetCameraPitch by rememberUpdatedState(onSetCameraPitch)
    val latestOnAdjustOrbitHeading by rememberUpdatedState(onAdjustOrbitHeading)
    val latestOnUpdateAreaSelectorCenter by rememberUpdatedState(onUpdateAreaSelectorCenter)
    val latestOnConsumeFocusTarget by rememberUpdatedState(onConsumeFocusTarget)

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    val isOfflineRender = uiState.isOfflineActive || !isOnline
    val isLive3DMode = uiState.cameraMode == CameraFollowMode.LIVE_3D
    val effectiveStyleUrl = when {
        uiState.activeOfflineRegion != null && uiState.isOfflineActive -> uiState.activeOfflineRegion.styleUrl
        uiState.mapStyle.styleUrl != null -> uiState.mapStyle.styleUrl
        uiState.activeOfflineRegion != null -> uiState.activeOfflineRegion.styleUrl
        else -> MapStyleMode.SATELLITE_HYBRID_3D.styleUrl
    }

    val styleKey = remember(
        uiState.mapStyle,
        isLocalPmTiles,
        isOfflineRender,
        effectiveStyleUrl,
        uiState.activeOfflinePackage?.filePath,
        uiState.settings.terrainExaggeration,
        isLive3DMode
    ) {
        "${uiState.mapStyle.name}|$isLocalPmTiles|$isOfflineRender|$effectiveStyleUrl|${uiState.activeOfflinePackage?.filePath}|${uiState.settings.terrainExaggeration}|$isLive3DMode"
    }

    LaunchedEffect(mapLibreMap, styleKey) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val builder = when {
            isLocalPmTiles && uiState.activeOfflinePackage != null -> {
                Style.Builder().fromJson(packageManager.buildLocalPmTilesStyleJson(uiState.activeOfflinePackage))
            }
            effectiveStyleUrl != null -> {
                Style.Builder().fromUri(effectiveStyleUrl)
            }
            else -> {
                Style.Builder().fromJson(packageManager.buildSelfContainedOfflineStyleJson())
            }
        }
        map.setStyle(builder) { style ->
            setupMapLibreDroneLayers(
                style = style,
                enableDemHillshade = uiState.mapStyle.enableDemHillshade && !isLocalPmTiles,
                isOfflineRender = isOfflineRender,
                demCacheDirPath = demCacheDirPath,
                terrainExaggeration = uiState.settings.terrainExaggeration,
                lowProfileBuildings = isLive3DMode
            )
            loadedStyle = style
        }
    }

    // Split GeoJSON Effects: static home/geofence never re-upload during flight
    LaunchedEffect(loadedStyle, hudTelemetry.homeLatitude, hudTelemetry.homeLongitude, uiState.settings.geofenceRadiusMeters) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateHomeAndGeofenceGeoJson(style, hudTelemetry.homeLatitude, hudTelemetry.homeLongitude, uiState.settings.geofenceRadiusMeters)
    }

    LaunchedEffect(loadedStyle, uiState.draftWaypoints, hudTelemetry.homeLatitude, hudTelemetry.homeLongitude) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateRouteAndWaypointsGeoJson(style, hudTelemetry.homeLatitude, hudTelemetry.homeLongitude, uiState)
    }

    LaunchedEffect(
        loadedStyle,
        uiState.isSelectingOfflineArea,
        uiState.areaSelectorCenter,
        uiState.areaSelectorRadiusKm,
        uiState.activeOfflineRegion,
        uiState.isOfflineActive
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateOfflineBoxGeoJson(style, uiState)
    }

    LaunchedEffect(loadedStyle, mapTrail) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateTrailGeoJson(style, mapTrail)
    }

    LaunchedEffect(loadedStyle, uiState.checkpointGame) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateCheckpointGameGeoJson(style, uiState.checkpointGame)
    }

    // Device GPS (blue) — never reuse the drone telemetry stream for this marker/trail.
    LaunchedEffect(loadedStyle, mobileGps.fix?.latitude, mobileGps.fix?.longitude, mobileGps.trail) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateMobileGpsGeoJson(style, mobileGps)
    }

    LaunchedEffect(uiState.focusCameraTarget, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val target = uiState.focusCameraTarget ?: return@LaunchedEffect
        val nextCam = CameraPosition.Builder()
            .target(LatLng(target.first.latitude, target.first.longitude))
            .zoom(target.second.toDouble())
            .tilt(uiState.cameraPitchDeg.toDouble())
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(nextCam), 450)
        latestOnConsumeFocusTarget()
    }

    // Dronelix-grade dt-independent critically-damped 3D spring camera + zero-lag projection
    LaunchedEffect(mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val initialT = telemetryFlow.value
        var smoothLat = initialT.latitude
        var smoothLng = initialT.longitude
        var smoothBearing = initialT.yawDeg.toDouble()
        var smoothTilt = latestUiState.cameraPitchDeg.toDouble()
        var smoothZoom = latestUiState.cameraMode.defaultZoom.toDouble()

        var lastMovedLat = smoothLat
        var lastMovedLng = smoothLng
        var lastMovedBearing = smoothBearing
        var lastMovedTilt = smoothTilt
        var lastMovedZoom = smoothZoom
        var prevNanos = System.nanoTime()

        while (isActive) {
            withFrameNanos { nowNanos ->
                val frameDt = ((nowNanos - prevNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
                prevNanos = nowNanos

                val t = telemetryFlow.value
                val st = latestUiState

                if (!isUserGesturing &&
                    !st.isMissionPlanningMode &&
                    !st.isSelectingOfflineArea &&
                    st.focusCameraTarget == null &&
                    st.cameraMode != CameraFollowMode.FREE_CAM
                ) {
                    val followingDevice = st.cameraMode == CameraFollowMode.LIVE_3D ||
                        st.cameraMode == CameraFollowMode.MOBILE_FOLLOW_3D ||
                        st.cameraMode == CameraFollowMode.MOBILE_TOP_DOWN
                    val deviceFix = latestMobileGps.fix
                    val altBucket = (t.altitudeMeters / 12f).toInt()
                    val altPullback = if (followingDevice) 0f else (altBucket * 12f / 400f).coerceIn(0f, 1.4f)
                    val desiredZoomRaw = (st.cameraMode.defaultZoom - altPullback + st.cameraZoomOffset)
                        .coerceIn(12.5f, 19.5f).toDouble()
                    val targetZoom = if (kotlin.math.abs(desiredZoomRaw - lastMovedZoom) > 0.08) {
                        desiredZoomRaw
                    } else {
                        lastMovedZoom
                    }

                    val lookAheadMeters = when (st.cameraMode) {
                        CameraFollowMode.CHASE_3D -> 18.0 * 2.0.pow(16.7 - targetZoom)
                        CameraFollowMode.FPV_COCKPIT -> 34.0 * 2.0.pow(17.3 - targetZoom)
                        CameraFollowMode.LIVE_3D -> 14.0 * 2.0.pow(17.2 - targetZoom)
                        CameraFollowMode.MOBILE_FOLLOW_3D -> 12.0 * 2.0.pow(17f - targetZoom)
                        CameraFollowMode.ORBIT_3D, CameraFollowMode.TOP_DOWN,
                        CameraFollowMode.MOBILE_TOP_DOWN, CameraFollowMode.FREE_CAM -> 0.0
                    }

                    val targetPoint = when {
                        followingDevice && deviceFix != null -> {
                            val moveHeadingDeg = if (st.cameraMode == CameraFollowMode.LIVE_3D &&
                                deviceFix.bearingDeg != null
                            ) {
                                deviceFix.bearingDeg
                            } else {
                                latestMobileGps.headingDeg
                            }
                            val hRad = Math.toRadians(moveHeadingDeg.toDouble())
                            if (lookAheadMeters > 0.5) {
                                GeodeticMath.offsetByEnuMeters(
                                    deviceFix.latitude,
                                    deviceFix.longitude,
                                    northMeters = cos(hRad) * lookAheadMeters,
                                    eastMeters = sin(hRad) * lookAheadMeters
                                )
                            } else {
                                GeoPoint(deviceFix.latitude, deviceFix.longitude)
                            }
                        }
                        lookAheadMeters > 0.5 -> {
                            val hRad = Math.toRadians(t.yawDeg.toDouble())
                            GeodeticMath.offsetByEnuMeters(
                                t.latitude,
                                t.longitude,
                                northMeters = cos(hRad) * lookAheadMeters,
                                eastMeters = sin(hRad) * lookAheadMeters
                            )
                        }
                        else -> GeoPoint(t.latitude, t.longitude)
                    }

                    val desiredBearing = when (st.cameraMode) {
                        CameraFollowMode.CHASE_3D, CameraFollowMode.FPV_COCKPIT -> t.yawDeg.toDouble()
                        CameraFollowMode.ORBIT_3D -> GeodeticMath.normalizeHeading(t.yawDeg + st.orbitHeadingOffsetDeg).toDouble()
                        CameraFollowMode.LIVE_3D -> when {
                            deviceFix?.bearingDeg != null -> deviceFix.bearingDeg.toDouble()
                            latestMobileGps.headingSource == "COMPASS" -> latestMobileGps.headingDeg.toDouble()
                            else -> t.yawDeg.toDouble()
                        }
                        CameraFollowMode.MOBILE_FOLLOW_3D -> latestMobileGps.headingDeg.toDouble()
                        CameraFollowMode.TOP_DOWN, CameraFollowMode.MOBILE_TOP_DOWN -> 0.0
                        CameraFollowMode.FREE_CAM -> smoothBearing
                    }

                    val desiredTilt = when (st.cameraMode) {
                        CameraFollowMode.TOP_DOWN, CameraFollowMode.MOBILE_TOP_DOWN -> 0.0
                        else -> st.cameraPitchDeg.toDouble().coerceIn(0.0, 60.0)
                    }

                    // dt-independent exponential spring damping (smooth across any refresh rate)
                    val posK = when (st.cameraMode) {
                        CameraFollowMode.FPV_COCKPIT -> 11.0
                        CameraFollowMode.LIVE_3D -> 6.5
                        else -> 7.5
                    }
                    val alphaPos = 1.0 - exp(-posK * frameDt)
                    val alphaYaw = (1.0 - exp(-6.5 * frameDt)).toFloat()
                    val alphaTilt = 1.0 - exp(-5.5 * frameDt)
                    val alphaZoom = 1.0 - exp(-5.0 * frameDt)

                    smoothLat += (targetPoint.latitude - smoothLat) * alphaPos
                    smoothLng += (targetPoint.longitude - smoothLng) * alphaPos
                    val bearingDelta = GeodeticMath.shortestAngleDeltaDeg(smoothBearing.toFloat(), desiredBearing.toFloat())
                    smoothBearing = GeodeticMath.normalizeHeading(smoothBearing.toFloat() + bearingDelta * alphaYaw).toDouble()
                    smoothTilt += (desiredTilt - smoothTilt) * alphaTilt
                    smoothZoom += (targetZoom - smoothZoom) * alphaZoom

                    val movedMeters = GeodeticMath.distanceMeters(lastMovedLat, lastMovedLng, smoothLat, smoothLng)
                    val bearingDiff = kotlin.math.abs(
                        GeodeticMath.shortestAngleDeltaDeg(lastMovedBearing.toFloat(), smoothBearing.toFloat())
                    )
                    val shouldMove = movedMeters > 0.20 ||
                        bearingDiff > 0.30f ||
                        kotlin.math.abs(smoothTilt - lastMovedTilt) > 0.30 ||
                        kotlin.math.abs(smoothZoom - lastMovedZoom) > 0.02

                    if (shouldMove) {
                        val nextCam = CameraPosition.Builder()
                            .target(LatLng(smoothLat, smoothLng))
                            .zoom(smoothZoom)
                            .tilt(smoothTilt)
                            .bearing(smoothBearing)
                            .build()
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(nextCam))
                        lastMovedLat = smoothLat
                        lastMovedLng = smoothLng
                        lastMovedBearing = smoothBearing
                        lastMovedTilt = smoothTilt
                        lastMovedZoom = smoothZoom
                        renderHolder.camTiltDeg = nextCam.tilt.toFloat()
                        renderHolder.camBearingDeg = nextCam.bearing.toFloat()
                        renderHolder.camZoom = nextCam.zoom.toFloat()
                    }
                } else {
                    val cur = map.cameraPosition
                    smoothLat = cur.target?.latitude ?: smoothLat
                    smoothLng = cur.target?.longitude ?: smoothLng
                    smoothBearing = cur.bearing
                    smoothTilt = cur.tilt
                    smoothZoom = cur.zoom
                    lastMovedLat = smoothLat
                    lastMovedLng = smoothLng
                    lastMovedBearing = smoothBearing
                    lastMovedTilt = smoothTilt
                    lastMovedZoom = smoothZoom
                    renderHolder.camTiltDeg = cur.tilt.toFloat()
                    renderHolder.camBearingDeg = cur.bearing.toFloat()
                    renderHolder.camZoom = cur.zoom.toFloat()
                }

                // Pure-Kotlin MapLibre-exact Web Mercator 3D projection (zero JNI / GL lock per frame!)
                val vw = viewportSize.width.toFloat()
                val vh = viewportSize.height.toFloat()
                if (vw > 1f && vh > 1f) {
                    val camLat = smoothLat
                    val camLng = smoothLng
                    val camZ = renderHolder.camZoom.toDouble()
                    val camB = renderHolder.camBearingDeg.toDouble()
                    val camT = renderHolder.camTiltDeg.toDouble()

                    renderHolder.droneAnchor = projectMapLibreToScreen(
                        t.latitude, t.longitude, camLat, camLng, camZ, camB, camT, vw, vh, density
                    )

                    if (st.isRingChallengeActive && st.aerialRings.isNotEmpty()) {
                        for (i in st.aerialRings.indices) {
                            if (i * 2 + 1 >= renderHolder.ringScreenCoords.size) break
                            val g = st.aerialRings[i]
                            val gpt = projectMapLibreToScreen(
                                g.latitude, g.longitude, camLat, camLng, camZ, camB, camT, vw, vh, density
                            )
                            renderHolder.ringScreenCoords[i * 2] = gpt.x
                            renderHolder.ringScreenCoords[i * 2 + 1] = gpt.y
                        }
                    }
                } else {
                    renderHolder.droneAnchor = null
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
    ) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        map.uiSettings.isAttributionEnabled = false
                        map.uiSettings.isTiltGesturesEnabled = true
                        map.uiSettings.isRotateGesturesEnabled = true
                        map.setMinZoomPreference(4.0)
                        map.setMaxZoomPreference(20.5)

                        val initialT = telemetryFlow.value
                        val initialCam = CameraPosition.Builder()
                            .target(LatLng(initialT.latitude, initialT.longitude))
                            .zoom(latestUiState.cameraMode.defaultZoom.toDouble())
                            .tilt(latestUiState.cameraPitchDeg.toDouble())
                            .bearing(0.0)
                            .build()
                        map.cameraPosition = initialCam
                        lastGestureZoom = initialCam.zoom
                        lastGestureBearing = initialCam.bearing
                        lastGestureTilt = initialCam.tilt

                        map.addOnCameraMoveStartedListener { reason ->
                            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                                isUserGesturing = true
                                lastGestureZoom = map.cameraPosition.zoom
                                lastGestureBearing = map.cameraPosition.bearing
                                lastGestureTilt = map.cameraPosition.tilt
                            }
                        }

                        map.addOnCameraIdleListener {
                            isUserGesturing = false
                        }

                        map.addOnCameraMoveListener {
                            val pos = map.cameraPosition
                            renderHolder.camTiltDeg = pos.tilt.toFloat()
                            renderHolder.camBearingDeg = pos.bearing.toFloat()
                            renderHolder.camZoom = pos.zoom.toFloat()

                            if (isUserGesturing) {
                                val dz = (pos.zoom - lastGestureZoom).toFloat()
                                if (kotlin.math.abs(dz) > 0.02f) {
                                    lastGestureZoom = pos.zoom
                                    latestOnAdjustCameraZoom(dz)
                                }
                                if (latestUiState.cameraMode != CameraFollowMode.TOP_DOWN &&
                                    kotlin.math.abs(pos.tilt - lastGestureTilt) > 2.5
                                ) {
                                    lastGestureTilt = pos.tilt
                                    latestOnSetCameraPitch(pos.tilt.toFloat())
                                }
                                if (latestUiState.cameraMode == CameraFollowMode.ORBIT_3D) {
                                    val db = GeodeticMath.shortestAngleDeltaDeg(lastGestureBearing.toFloat(), pos.bearing.toFloat())
                                    if (kotlin.math.abs(db) > 0.2f) {
                                        lastGestureBearing = pos.bearing
                                        latestOnAdjustOrbitHeading(db)
                                    }
                                }
                                if (latestUiState.isSelectingOfflineArea && pos.target != null) {
                                    latestOnUpdateAreaSelectorCenter(
                                        GeoPoint(pos.target!!.latitude, pos.target!!.longitude)
                                    )
                                }
                            }
                        }

                        map.addOnMapClickListener { latLng ->
                            val hitWp = latestUiState.draftWaypoints.firstOrNull { wp ->
                                GeodeticMath.distanceMeters(
                                    latLng.latitude, latLng.longitude, wp.latitude, wp.longitude
                                ) < 26.0
                            }
                            if (hitWp != null) {
                                latestOnWaypointTap(hitWp.id)
                                true
                            } else if (latestUiState.isMissionPlanningMode) {
                                latestOnMapTap(latLng.latitude, latLng.longitude)
                                true
                            } else if (latestUiState.isSelectingOfflineArea) {
                                latestOnUpdateAreaSelectorCenter(GeoPoint(latLng.latitude, latLng.longitude))
                                true
                            } else {
                                false
                            }
                        }

                        mapLibreMap = map
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (uiState.cameraPitchDeg > 45f &&
            uiState.cameraMode != CameraFollowMode.TOP_DOWN &&
            uiState.cameraMode != CameraFollowMode.MOBILE_TOP_DOWN
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isLive3DMode) 44.dp else 56.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                CockpitObsidian.copy(alpha = if (isLive3DMode) 0.18f else 0.28f),
                                CockpitObsidian.copy(alpha = if (isLive3DMode) 0.05f else 0.08f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        // Zero-Recomposition 60 FPS 3D Drone & Aerial Slalom Ring Overlay
        Drone3DOverlay(
            telemetryFlow = telemetryFlow,
            groundAnchorProvider = { renderHolder.droneAnchor },
            cameraTiltProvider = { renderHolder.camTiltDeg },
            cameraBearingProvider = { renderHolder.camBearingDeg },
            cameraZoomProvider = { renderHolder.camZoom },
            cameraMode = uiState.cameraMode,
            aerialRings = uiState.aerialRings,
            activeRingIndex = uiState.activeRingIndex,
            lastRingPassEpochMs = uiState.lastRingPassEpochMs,
            ringScreenCoords = renderHolder.ringScreenCoords
        )
    }
}

private fun setupMapLibreDroneLayers(
    style: Style,
    enableDemHillshade: Boolean,
    isOfflineRender: Boolean,
    demCacheDirPath: String,
    terrainExaggeration: Float,
    lowProfileBuildings: Boolean = false
) {
    try {
        if (enableDemHillshade) {
            val demTileUrl = if (isOfflineRender) {
                "file://$demCacheDirPath/{z}/{x}/{y}.png"
            } else {
                "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
            }
            val demTileSet = TileSet("2.2.0", demTileUrl).apply {
                encoding = "terrarium"
                minZoom = if (isOfflineRender) 8f else 0f
                maxZoom = if (isOfflineRender) 13f else 14f
            }
            if (style.getSource("copernicus-dem-src") == null) {
                style.addSource(RasterDemSource("copernicus-dem-src", demTileSet, 256))
            }
            if (style.getLayer("copernicus-hillshade") == null) {
                val hillshade = HillshadeLayer("copernicus-hillshade", "copernicus-dem-src").withProperties(
                    hillshadeExaggeration((terrainExaggeration * 0.42f).coerceIn(0.25f, 0.95f)),
                    hillshadeShadowColor("#030812"),
                    hillshadeHighlightColor("#4FD8FF")
                )
                val anchorId = listOf("waterway", "waterway-line", "building", "building-3d", "buildings-3d")
                    .firstOrNull { style.getLayer(it) != null }
                if (anchorId != null) {
                    style.addLayerBelow(hillshade, anchorId)
                } else {
                    style.addLayer(hillshade)
                }
            }
        }

        val has3dBuildings = style.getLayer("buildings-3d") != null ||
            style.getLayer("building-3d") != null ||
            style.getLayer("aerogrid-3d-buildings") != null
        if (style.getSource("openmaptiles") != null && !has3dBuildings) {
            val buildingColor = if (lowProfileBuildings) "#35566F" else "#2E4A6B"
            val buildingOpacity = if (lowProfileBuildings) 0.30f else 0.45f
            val defaultHeight = if (lowProfileBuildings) 4f else 6f
            val buildings3d = FillExtrusionLayer("aerogrid-3d-buildings", "openmaptiles")
                .withSourceLayer("building")
                .withProperties(
                    fillExtrusionColor(AndroidColor.parseColor(buildingColor)),
                    fillExtrusionOpacity(buildingOpacity),
                    fillExtrusionHeight(
                        Expression.coalesce(
                            Expression.get("render_height"),
                            Expression.get("height"),
                            Expression.literal(defaultHeight)
                        )
                    ),
                    fillExtrusionBase(
                        Expression.coalesce(
                            Expression.get("render_min_height"),
                            Expression.literal(0f)
                        )
                    )
                ).apply {
                    minZoom = if (lowProfileBuildings) 15.2f else 14.2f
                }
            style.addLayer(buildings3d)
        }

        if (style.getSource("offline-bbox-src") == null) {
            style.addSource(GeoJsonSource("offline-bbox-src"))
            style.addLayer(
                FillLayer("offline-bbox-fill", "offline-bbox-src").withProperties(
                    fillColor(AndroidColor.parseColor("#00E5FF")),
                    fillOpacity(0.10f)
                )
            )
            style.addLayer(
                LineLayer("offline-bbox-line", "offline-bbox-src").withProperties(
                    lineColor(AndroidColor.parseColor("#00E5FF")),
                    lineWidth(2.6f),
                    lineDasharray(arrayOf(3f, 2f))
                )
            )
        }

        if (style.getSource("geofence-src") == null) {
            style.addSource(GeoJsonSource("geofence-src"))
            style.addLayer(
                LineLayer("geofence-layer", "geofence-src").withProperties(
                    lineColor(AndroidColor.parseColor("#FFB300")),
                    lineWidth(2.2f),
                    lineDasharray(arrayOf(3f, 2f))
                )
            )
        }

        if (style.getSource("trail-src") == null) {
            style.addSource(GeoJsonSource("trail-src"))
            style.addLayer(
                LineLayer("trail-layer", "trail-src").withProperties(
                    lineColor(AndroidColor.parseColor("#FFFFFF")),
                    lineWidth(3.2f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        if (style.getSource("route-src") == null) {
            style.addSource(GeoJsonSource("route-src"))
            style.addLayer(
                LineLayer("route-layer", "route-src").withProperties(
                    lineColor(AndroidColor.parseColor("#2979FF")),
                    lineWidth(3.4f),
                    lineDasharray(arrayOf(2.5f, 1.5f)),
                    lineCap(Property.LINE_CAP_ROUND)
                )
            )
        }

        if (style.getSource("home-src") == null) {
            style.addSource(GeoJsonSource("home-src"))
            style.addLayer(
                CircleLayer("home-layer", "home-src").withProperties(
                    circleRadius(9f),
                    circleColor(AndroidColor.parseColor("#0B3122")),
                    circleStrokeWidth(2.6f),
                    circleStrokeColor(AndroidColor.parseColor("#00E676"))
                )
            )
        }

        // Live device/controller GPS: blue dot + blue breadcrumb (distinct from drone red/yellow).
        if (style.getSource("mobile-gps-src") == null) {
            style.addSource(GeoJsonSource("mobile-gps-src"))
            style.addLayer(
                CircleLayer("mobile-gps-halo-layer", "mobile-gps-src").withProperties(
                    circleRadius(15f),
                    circleColor(AndroidColor.parseColor("#332979FF")),
                    circleStrokeWidth(1.2f),
                    circleStrokeColor(AndroidColor.parseColor("#AA2979FF"))
                )
            )
            style.addLayer(
                CircleLayer("mobile-gps-layer", "mobile-gps-src").withProperties(
                    circleRadius(6.5f),
                    circleColor(AndroidColor.parseColor("#2979FF")),
                    circleStrokeWidth(2f),
                    circleStrokeColor(AndroidColor.parseColor("#FFFFFF"))
                )
            )
        }

        if (style.getSource("mobile-trail-src") == null) {
            style.addSource(GeoJsonSource("mobile-trail-src"))
            style.addLayer(
                LineLayer("mobile-trail-layer", "mobile-trail-src").withProperties(
                    lineColor(AndroidColor.parseColor("#2979FF")),
                    lineWidth(3f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        if (style.getSource("waypoints-src") == null) {
            style.addSource(GeoJsonSource("waypoints-src"))
            style.addLayer(
                CircleLayer("waypoints-layer", "waypoints-src").withProperties(
                    circleRadius(8.5f),
                    circleColor(AndroidColor.parseColor("#FFB300")),
                    circleStrokeWidth(2f),
                    circleStrokeColor(AndroidColor.parseColor("#0A0F18"))
                )
            )
        }

        // Checkpoint / house / pickup game layers
        if (style.getSource("checkpoints-src") == null) {
            style.addSource(GeoJsonSource("checkpoints-src"))
            style.addLayer(
                CircleLayer("checkpoints-layer", "checkpoints-src").withProperties(
                    circleRadius(Expression.get("radius")),
                    circleColor(Expression.get("color")),
                    circleStrokeWidth(2.6f),
                    circleStrokeColor(AndroidColor.parseColor("#0A0F18"))
                )
            )
        }
        if (style.getSource("houses-src") == null) {
            style.addSource(GeoJsonSource("houses-src"))
            style.addLayer(
                CircleLayer("houses-layer", "houses-src").withProperties(
                    circleRadius(7f),
                    circleColor(Expression.get("color")),
                    circleStrokeWidth(1.8f),
                    circleStrokeColor(AndroidColor.parseColor("#0A0F18"))
                )
            )
        }
        if (style.getSource("pickups-src") == null) {
            style.addSource(GeoJsonSource("pickups-src"))
            style.addLayer(
                CircleLayer("pickups-layer", "pickups-src").withProperties(
                    circleRadius(6f),
                    circleColor(Expression.get("color")),
                    circleStrokeWidth(1.6f),
                    circleStrokeColor(AndroidColor.parseColor("#0A0F18"))
                )
            )
        }
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateHomeAndGeofenceGeoJson(
    style: Style,
    homeLat: Double,
    homeLng: Double,
    geofenceRadiusMeters: Float
) {
    try {
        style.getSourceAs<GeoJsonSource>("home-src")?.setGeoJson(
            Feature.fromGeometry(Point.fromLngLat(homeLng, homeLat))
        )
        val geofencePoints = (0..48).map { idx ->
            val angle = (idx.toDouble() / 48.0) * 2.0 * PI
            val pt = GeodeticMath.offsetByEnuMeters(
                homeLat,
                homeLng,
                northMeters = cos(angle) * geofenceRadiusMeters,
                eastMeters = sin(angle) * geofenceRadiusMeters
            )
            Point.fromLngLat(pt.longitude, pt.latitude)
        }
        style.getSourceAs<GeoJsonSource>("geofence-src")?.setGeoJson(
            Feature.fromGeometry(LineString.fromLngLats(geofencePoints))
        )
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateRouteAndWaypointsGeoJson(
    style: Style,
    homeLat: Double,
    homeLng: Double,
    uiState: FlightUiState
) {
    try {
        if (uiState.draftWaypoints.isNotEmpty()) {
            val routePts = listOf(Point.fromLngLat(homeLng, homeLat)) +
                uiState.draftWaypoints.map { Point.fromLngLat(it.longitude, it.latitude) }
            style.getSourceAs<GeoJsonSource>("route-src")?.setGeoJson(
                Feature.fromGeometry(LineString.fromLngLats(routePts))
            )
            val wpFeatures = uiState.draftWaypoints.map { wp ->
                Feature.fromGeometry(Point.fromLngLat(wp.longitude, wp.latitude))
            }
            style.getSourceAs<GeoJsonSource>("waypoints-src")?.setGeoJson(
                FeatureCollection.fromFeatures(wpFeatures)
            )
        } else {
            style.getSourceAs<GeoJsonSource>("route-src")?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            style.getSourceAs<GeoJsonSource>("waypoints-src")?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateOfflineBoxGeoJson(
    style: Style,
    uiState: FlightUiState
) {
    try {
        val boxToDraw: GeoBoundingBox? = when {
            uiState.isSelectingOfflineArea -> GeoBoundingBox.fromCenterRadiusKm(
                uiState.areaSelectorCenter.latitude,
                uiState.areaSelectorCenter.longitude,
                uiState.areaSelectorRadiusKm.toDouble()
            )
            uiState.isOfflineActive && uiState.activeOfflineRegion != null -> {
                val r = uiState.activeOfflineRegion
                GeoBoundingBox(r.minLat, r.maxLat, r.minLng, r.maxLng)
            }
            else -> null
        }

        if (boxToDraw != null) {
            val ring = listOf(
                Point.fromLngLat(boxToDraw.minLng, boxToDraw.minLat),
                Point.fromLngLat(boxToDraw.maxLng, boxToDraw.minLat),
                Point.fromLngLat(boxToDraw.maxLng, boxToDraw.maxLat),
                Point.fromLngLat(boxToDraw.minLng, boxToDraw.maxLat),
                Point.fromLngLat(boxToDraw.minLng, boxToDraw.minLat)
            )
            style.getSourceAs<GeoJsonSource>("offline-bbox-src")?.setGeoJson(
                Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))
            )
        } else {
            style.getSourceAs<GeoJsonSource>("offline-bbox-src")?.setGeoJson(
                FeatureCollection.fromFeatures(emptyArray())
            )
        }
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateTrailGeoJson(
    style: Style,
    trail: List<GeoPoint>
) {
    try {
        val trailPts = trail.map { Point.fromLngLat(it.longitude, it.latitude) }
        val trailCollection = if (trailPts.size >= 2) {
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(trailPts)))
        } else {
            FeatureCollection.fromFeatures(emptyArray())
        }
        style.getSourceAs<GeoJsonSource>("trail-src")?.setGeoJson(trailCollection)
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateMobileGpsGeoJson(
    style: Style,
    mobileGps: MobileGpsState
) {
    try {
        val marker = mobileGps.fix?.let { fix ->
            Feature.fromGeometry(Point.fromLngLat(fix.longitude, fix.latitude)).apply {
                addStringProperty("provider", fix.provider)
                addNumberProperty("accuracy", fix.accuracyMeters.toDouble())
            }
        }
        style.getSourceAs<GeoJsonSource>("mobile-gps-src")?.setGeoJson(
            if (marker != null) FeatureCollection.fromFeature(marker)
            else FeatureCollection.fromFeatures(emptyArray())
        )
        val trailPts = mobileGps.trail.map { Point.fromLngLat(it.longitude, it.latitude) }
        style.getSourceAs<GeoJsonSource>("mobile-trail-src")?.setGeoJson(
            if (trailPts.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(trailPts)))
            else FeatureCollection.fromFeatures(emptyArray())
        )
    } catch (_: Exception) {
        // Safe guard
    }
}

private fun updateCheckpointGameGeoJson(
    style: Style,
    game: com.example.engine.CheckpointGameState
) {
    try {
        val cpFeatures = mutableListOf<org.maplibre.geojson.Feature>()
        val houseFeatures = mutableListOf<org.maplibre.geojson.Feature>()
        val pickupFeatures = mutableListOf<org.maplibre.geojson.Feature>()

        for (cp in game.checkpoints) {
            val cpColor = when (cp.status) {
                com.example.engine.CheckpointStatus.ACTIVE -> "#00E6FF"
                com.example.engine.CheckpointStatus.COMPLETED -> "#00E676"
                com.example.engine.CheckpointStatus.LOCKED -> "#FFB300"
            }
            cpFeatures.add(
                org.maplibre.geojson.Feature.fromGeometry(
                    org.maplibre.geojson.Point.fromLngLat(cp.longitude, cp.latitude)
                ).apply {
                    addStringProperty("color", cpColor)
                    addNumberProperty("radius", (cp.radiusMeters * 1.6).toDouble())
                }
            )
            for (house in cp.houses) {
                houseFeatures.add(
                    org.maplibre.geojson.Feature.fromGeometry(
                        org.maplibre.geojson.Point.fromLngLat(house.longitude, house.latitude)
                    ).apply {
                        addStringProperty("color", "#FFB300")
                        addStringProperty("id", house.id)
                    }
                )
            }
            for (item in cp.items) {
                if (item.collected) continue
                val pColor = when (item.type) {
                    com.example.engine.PickupType.GIFT -> "#FFD700"
                    com.example.engine.PickupType.FRUIT -> "#2ECC71"
                    com.example.engine.PickupType.ITEM -> "#3498DB"
                }
                pickupFeatures.add(
                    org.maplibre.geojson.Feature.fromGeometry(
                        org.maplibre.geojson.Point.fromLngLat(item.longitude, item.latitude)
                    ).apply {
                        addStringProperty("color", pColor)
                        addStringProperty("label", item.type.label)
                    }
                )
            }
        }

        style.getSourceAs<GeoJsonSource>("checkpoints-src")?.setGeoJson(
            org.maplibre.geojson.FeatureCollection.fromFeatures(cpFeatures.toTypedArray())
        )
        style.getSourceAs<GeoJsonSource>("houses-src")?.setGeoJson(
            org.maplibre.geojson.FeatureCollection.fromFeatures(houseFeatures.toTypedArray())
        )
        style.getSourceAs<GeoJsonSource>("pickups-src")?.setGeoJson(
            org.maplibre.geojson.FeatureCollection.fromFeatures(pickupFeatures.toTypedArray())
        )
    } catch (_: Exception) {
    }
}

/**
 * Pure-Kotlin Web Mercator + 3D Perspective projection matching MapLibre Native's camera transform
 * (512px tile scale * density, 36.87 deg vertical FOV -> camDist = 1.5 * height).
 * Eliminates 60 Hz JNI mutex stalls on MapLibre's GL thread!
 */
private fun projectMapLibreToScreen(
    lat: Double,
    lng: Double,
    camLat: Double,
    camLng: Double,
    zoom: Double,
    bearingDeg: Double,
    tiltDeg: Double,
    viewWidth: Float,
    viewHeight: Float,
    density: Float
): Offset {
    val worldSize = 512.0 * 2.0.pow(zoom) * density
    val cwx = (camLng + 180.0) / 360.0 * worldSize
    val cLatRad = Math.toRadians(camLat.coerceIn(-85.0511, 85.0511))
    val cwy = (1.0 - ln(tan(cLatRad) + 1.0 / cos(cLatRad)) / PI) / 2.0 * worldSize

    val wx = (lng + 180.0) / 360.0 * worldSize
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    val wy = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * worldSize

    val dx = (wx - cwx).toFloat()
    val dy = (wy - cwy).toFloat()
    val bRad = Math.toRadians(bearingDeg)
    val cosB = cos(bRad).toFloat()
    val sinB = sin(bRad).toFloat()

    val rx = dx * cosB + dy * sinB
    val ry = -dx * sinB + dy * cosB

    val tiltRad = Math.toRadians(tiltDeg)
    val cosT = cos(tiltRad).toFloat()
    val sinT = sin(tiltRad).toFloat()
    val camDist = 1.5f * viewHeight
    val zCam = (camDist - ry * sinT).coerceAtLeast(camDist * 0.25f)
    val persp = (camDist / zCam).coerceIn(0.35f, 2.5f)

    return Offset(
        x = viewWidth * 0.5f + rx * persp,
        y = viewHeight * 0.5f + ry * cosT * persp
    )
}
