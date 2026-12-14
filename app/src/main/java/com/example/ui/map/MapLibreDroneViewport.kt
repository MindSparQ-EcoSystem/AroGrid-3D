package com.example.ui.map

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.CopernicusTerrainEngine
import com.example.data.OfflineMapPackageManager
import com.example.data.OfflinePackageFormat
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.GeodeticMath
import com.example.engine.MapStyleMode
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.FlightUiState
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified 100% Open-Source Map Viewport (Zero Google Billing / Zero API Key):
 * 1. Online Mode (or Imported Local .pmtiles Offline Package):
 *    Uses MapLibre Native for Android (OpenGL ES) with OpenFreeMap vector styles,
 *    Copernicus/Terrarium DEM Hillshade terrain relief, GeoJSON flight overlays,
 *    and synchronized 3D Animated Drone projection.
 * 2. Offline Mode (MBTiles SQLite or Built-in Nepal DEM Starter Packs or No Internet):
 *    Uses OfflinePerspectiveMapCanvas with local MBTiles SQLite reader + real-time
 *    Copernicus/Nepal DEM elevation contours, zero network calls, and synchronized 3D Drone.
 */
@Composable
fun OpenSourceDroneMapViewport(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    isOnline: Boolean,
    packageManager: OfflineMapPackageManager,
    terrainEngine: CopernicusTerrainEngine,
    demRevision: Long,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePkg = uiState.activeOfflinePackage
    val isLocalPmTiles = uiState.isOfflineActive &&
        activePkg != null &&
        activePkg.format == OfflinePackageFormat.PMTILES.id

    val useMapLibreNative = isLocalPmTiles || (!uiState.isOfflineActive && isOnline)

    Box(modifier = modifier.fillMaxSize()) {
        if (useMapLibreNative) {
            MapLibreNative3DViewport(
                telemetry = telemetry,
                uiState = uiState,
                packageManager = packageManager,
                isLocalPmTiles = isLocalPmTiles,
                onMapTap = onMapTap,
                onWaypointTap = onWaypointTap,
                onConsumeFocusTarget = onConsumeFocusTarget,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            OfflinePerspectiveMapCanvas(
                telemetry = telemetry,
                cameraMode = uiState.cameraMode,
                activeOfflinePackage = activePkg,
                packageManager = packageManager,
                terrainEngine = terrainEngine,
                demRevision = demRevision,
                flightTrail = uiState.flightTrail,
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

        // Required Open-Source Attribution Badge (OSM + Copernicus DEM + MapLibre)
        Surface(
            color = HudSurfaceGlass.copy(alpha = 0.72f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
        ) {
            Text(
                text = if (activePkg != null && uiState.isOfflineActive) {
                    "${activePkg.attribution} · MapLibre"
                } else {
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
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    packageManager: OfflineMapPackageManager,
    isLocalPmTiles: Boolean,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Initialize MapLibre Native once before instantiating MapView
    remember(context) {
        MapLibre.getInstance(context.applicationContext)
        true
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var camTilt by remember { mutableDoubleStateOf(uiState.cameraMode.defaultTilt.toDouble()) }
    var camBearing by remember { mutableDoubleStateOf(0.0) }
    var camZoom by remember { mutableDoubleStateOf(15.6) }

    val latestUiState by rememberUpdatedState(uiState)
    val latestOnMapTap by rememberUpdatedState(onMapTap)
    val latestOnWaypointTap by rememberUpdatedState(onWaypointTap)

    // Forward Android lifecycle events safely to MapLibre MapView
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

    // Load or reload MapLibre Style when style mode or active PMTiles package changes
    val styleKey = remember(uiState.mapStyle, isLocalPmTiles, uiState.activeOfflinePackage?.filePath, uiState.settings.terrainExaggeration) {
        "${uiState.mapStyle.name}|$isLocalPmTiles|${uiState.activeOfflinePackage?.filePath}|${uiState.settings.terrainExaggeration}"
    }

    LaunchedEffect(mapLibreMap, styleKey) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val builder = when {
            isLocalPmTiles && uiState.activeOfflinePackage != null -> {
                Style.Builder().fromJson(packageManager.buildLocalPmTilesStyleJson(uiState.activeOfflinePackage))
            }
            uiState.mapStyle.styleUrl != null -> {
                Style.Builder().fromUri(uiState.mapStyle.styleUrl)
            }
            else -> {
                Style.Builder().fromJson(packageManager.buildSelfContainedOfflineStyleJson())
            }
        }
        map.setStyle(builder) { style ->
            setupMapLibreDroneLayers(
                style = style,
                enableDemHillshade = uiState.mapStyle.enableDemHillshade && !isLocalPmTiles,
                terrainExaggeration = uiState.settings.terrainExaggeration
            )
            loadedStyle = style
        }
    }

    // Update GeoJSON sources whenever trail, waypoints, home, or geofence change
    LaunchedEffect(
        loadedStyle,
        telemetry.homeLatitude,
        telemetry.homeLongitude,
        uiState.flightTrail,
        uiState.draftWaypoints,
        uiState.settings.geofenceRadiusMeters
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateMapLibreDroneGeoJson(
            style = style,
            telemetry = telemetry,
            uiState = uiState
        )
    }

    // Chase 3D / Top-Down / Orbit Camera Tracking
    LaunchedEffect(telemetry.latitude, telemetry.longitude, telemetry.yawDeg, uiState.cameraMode, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (uiState.cameraMode == CameraFollowMode.CHASE_3D) {
            val curZoom = map.cameraPosition.zoom.coerceIn(14.8, 18.8)
            val nextCam = CameraPosition.Builder()
                .target(LatLng(telemetry.latitude, telemetry.longitude))
                .zoom(curZoom)
                .tilt(56.0)
                .bearing(telemetry.yawDeg.toDouble())
                .build()
            map.moveCamera(CameraUpdateFactory.newCameraPosition(nextCam))
            camTilt = nextCam.tilt
            camBearing = nextCam.bearing
            camZoom = nextCam.zoom
        }
    }

    LaunchedEffect(uiState.cameraMode, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val cur = map.cameraPosition
        val nextCam = CameraPosition.Builder(cur)
            .tilt(uiState.cameraMode.defaultTilt.toDouble())
            .bearing(if (uiState.cameraMode == CameraFollowMode.TOP_DOWN) 0.0 else cur.bearing)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(nextCam), 350)
    }

    LaunchedEffect(uiState.focusCameraTarget, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val target = uiState.focusCameraTarget ?: return@LaunchedEffect
        val nextCam = CameraPosition.Builder()
            .target(LatLng(target.first.latitude, target.first.longitude))
            .zoom(target.second.toDouble())
            .tilt(uiState.cameraMode.defaultTilt.toDouble())
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(nextCam), 450)
        onConsumeFocusTarget()
    }

    // Compute exact screen anchor for 3D Animated Drone from MapLibre Projection
    val droneScreenAnchor: Offset? = mapLibreMap?.let { map ->
        try {
            val pt = map.projection.toScreenLocation(LatLng(telemetry.latitude, telemetry.longitude))
            Offset(pt.x, pt.y)
        } catch (_: Exception) {
            null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        map.uiSettings.isAttributionEnabled = false
                        map.uiSettings.isTiltGesturesEnabled = true
                        map.uiSettings.isRotateGesturesEnabled = true

                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(telemetry.latitude, telemetry.longitude))
                            .zoom(15.6)
                            .tilt(latestUiState.cameraMode.defaultTilt.toDouble())
                            .bearing(0.0)
                            .build()

                        map.addOnCameraMoveListener {
                            val pos = map.cameraPosition
                            camTilt = pos.tilt
                            camBearing = pos.bearing
                            camZoom = pos.zoom
                        }

                        map.addOnMapClickListener { latLng ->
                            // Check if user tapped near an existing waypoint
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

        // Synchronized 3D Animated Drone Renderer on top of MapLibre Native
        Drone3DOverlay(
            telemetry = telemetry,
            groundScreenOffset = droneScreenAnchor,
            cameraTiltDeg = camTilt.toFloat(),
            cameraBearingDeg = camBearing.toFloat(),
            cameraZoom = camZoom.toFloat()
        )
    }
}

private fun setupMapLibreDroneLayers(
    style: Style,
    enableDemHillshade: Boolean,
    terrainExaggeration: Float
) {
    try {
        // 1. Open Copernicus/SRTM Terrarium DEM Hillshade Layer (Zero Billing, Zero API Key)
        if (enableDemHillshade) {
            val demTileSet = TileSet(
                "2.2.0",
                "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
            ).apply {
                encoding = "terrarium"
                minZoom = 0f
                maxZoom = 14f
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
                style.addLayer(hillshade)
            }
        }

        // 2. Geofence Circle Ring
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

        // 3. Live Flight Breadcrumb Trail
        if (style.getSource("trail-src") == null) {
            style.addSource(GeoJsonSource("trail-src"))
            style.addLayer(
                LineLayer("trail-layer", "trail-src").withProperties(
                    lineColor(AndroidColor.parseColor("#00E5FF")),
                    lineWidth(3.2f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        // 4. Planned Waypoint Route Polyline
        if (style.getSource("route-src") == null) {
            style.addSource(GeoJsonSource("route-src"))
            style.addLayer(
                LineLayer("route-layer", "route-src").withProperties(
                    lineColor(AndroidColor.parseColor("#FFB300")),
                    lineWidth(3.4f),
                    lineDasharray(arrayOf(2.5f, 1.5f)),
                    lineCap(Property.LINE_CAP_ROUND)
                )
            )
        }

        // 5. Home Point Pad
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

        // 6. Waypoint Markers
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
    } catch (_: Exception) {
        // Safe guard if style is mid-reload
    }
}

private fun updateMapLibreDroneGeoJson(
    style: Style,
    telemetry: DroneTelemetry,
    uiState: FlightUiState
) {
    try {
        // Home Point
        style.getSourceAs<GeoJsonSource>("home-src")?.setGeoJson(
            Feature.fromGeometry(Point.fromLngLat(telemetry.homeLongitude, telemetry.homeLatitude))
        )

        // Geofence ring (48 segments)
        val geofencePoints = (0..48).map { idx ->
            val angle = (idx.toDouble() / 48.0) * 2.0 * PI
            val pt = GeodeticMath.offsetByEnuMeters(
                telemetry.homeLatitude,
                telemetry.homeLongitude,
                northMeters = cos(angle) * uiState.settings.geofenceRadiusMeters,
                eastMeters = sin(angle) * uiState.settings.geofenceRadiusMeters
            )
            Point.fromLngLat(pt.longitude, pt.latitude)
        }
        style.getSourceAs<GeoJsonSource>("geofence-src")?.setGeoJson(
            Feature.fromGeometry(LineString.fromLngLats(geofencePoints))
        )

        // Flight Trail
        val trailPts = uiState.flightTrail.map { Point.fromLngLat(it.longitude, it.latitude) }
        val trailCollection = if (trailPts.size >= 2) {
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(trailPts)))
        } else {
            FeatureCollection.fromFeatures(emptyArray())
        }
        style.getSourceAs<GeoJsonSource>("trail-src")?.setGeoJson(trailCollection)

        // Planned Route + Waypoints
        if (uiState.draftWaypoints.isNotEmpty()) {
            val routePts = listOf(Point.fromLngLat(telemetry.homeLongitude, telemetry.homeLatitude)) +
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
