package com.example.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.example.data.OfflineTileManager
import com.example.data.OfflineTileStyle
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.GeoPoint
import com.example.engine.MapLayerMode
import com.example.engine.WaypointDraft
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.TelemetryEmerald
import com.example.viewmodel.FlightUiState
import com.example.viewmodel.MapViewportBounds
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberTileOverlayState

private const val TACTICAL_DARK_MAP_STYLE_JSON = """
[
  {"elementType":"geometry","stylers":[{"color":"#101824"}]},
  {"elementType":"labels.text.fill","stylers":[{"color":"#7b93b2"}]},
  {"elementType":"labels.text.stroke","stylers":[{"color":"#0a0f18"}]},
  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#1e2c40"}]},
  {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#2b4260"}]},
  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#081320"}]},
  {"featureType":"poi","stylers":[{"visibility":"off"}]}
]
"""

/**
 * Unified Hybrid 3D Map Viewport:
 * - Uses live Google Maps SDK (Maps Compose) with 3D buildings, tilt, and custom Offline TileOverlay
 *   whenever a valid MAPS_API_KEY is configured in AI Studio Secrets.
 * - Seamlessly uses the built-in 3D Perspective Offline Tile Map Canvas when offline without key
 *   or when no MAPS_API_KEY is configured yet, guaranteeing 100% immediate usability.
 */
@Composable
fun HybridDroneMapViewport(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    isOnline: Boolean,
    tileManager: OfflineTileManager,
    tileRevision: Long,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onViewportBoundsChanged: (MapViewportBounds) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    modifier: Modifier = Modifier
) {
    val useGoogleMapsEngine = uiState.hasValidGoogleMapsKey

    if (!useGoogleMapsEngine) {
        OfflinePerspectiveMapCanvas(
            telemetry = telemetry,
            cameraMode = uiState.cameraMode,
            tileStyle = uiState.offlineTileStyle,
            allowNetworkTileFetch = isOnline && !uiState.forceOfflineMode,
            tileManager = tileManager,
            tileRevision = tileRevision,
            flightTrail = uiState.flightTrail,
            waypoints = uiState.draftWaypoints,
            geofenceRadiusMeters = uiState.settings.geofenceRadiusMeters,
            isPlanningMode = uiState.isMissionPlanningMode,
            focusCameraTarget = uiState.focusCameraTarget,
            onConsumeFocusTarget = onConsumeFocusTarget,
            onMapTap = onMapTap,
            onWaypointTap = onWaypointTap,
            onViewportBoundsChanged = onViewportBoundsChanged,
            modifier = modifier
        )
    } else {
        GoogleMaps3DDroneViewport(
            telemetry = telemetry,
            uiState = uiState,
            isOnline = isOnline,
            tileManager = tileManager,
            tileRevision = tileRevision,
            onMapTap = onMapTap,
            onWaypointTap = onWaypointTap,
            onViewportBoundsChanged = onViewportBoundsChanged,
            onConsumeFocusTarget = onConsumeFocusTarget,
            modifier = modifier
        )
    }
}

@Composable
private fun GoogleMaps3DDroneViewport(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    isOnline: Boolean,
    tileManager: OfflineTileManager,
    tileRevision: Long,
    onMapTap: (Double, Double) -> Unit,
    onWaypointTap: (Int) -> Unit,
    onViewportBoundsChanged: (MapViewportBounds) -> Unit,
    onConsumeFocusTarget: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.Builder()
            .target(LatLng(telemetry.latitude, telemetry.longitude))
            .zoom(17.2f)
            .tilt(uiState.cameraMode.defaultTilt)
            .bearing(telemetry.yawDeg)
            .build()
    }

    val tileOverlayState = rememberTileOverlayState()
    val useOfflineOverlay = uiState.isUsingOfflineTiles || !isOnline

    val diskTileProvider = remember(uiState.offlineTileStyle) {
        tileManager.createLocalDiskTileProvider(uiState.offlineTileStyle)
    }

    LaunchedEffect(tileRevision, useOfflineOverlay) {
        if (useOfflineOverlay) {
            try {
                tileOverlayState.clearTileCache()
            } catch (_: Exception) {
                // Safe ignore before map attaches
            }
        }
    }

    // Smoothly track drone in Chase 3D or apply Top-Down / Orbit transitions
    LaunchedEffect(
        telemetry.latitude,
        telemetry.longitude,
        telemetry.yawDeg,
        uiState.cameraMode
    ) {
        if (uiState.cameraMode == CameraFollowMode.CHASE_3D) {
            val currentZoom = cameraPositionState.position.zoom.coerceIn(15.5f, 19.5f)
            val newCam = CameraPosition.Builder()
                .target(LatLng(telemetry.latitude, telemetry.longitude))
                .zoom(currentZoom)
                .tilt(58f)
                .bearing(telemetry.yawDeg)
                .build()
            cameraPositionState.move(CameraUpdateFactory.newCameraPosition(newCam))
        }
    }

    LaunchedEffect(uiState.cameraMode) {
        val current = cameraPositionState.position
        val nextCam = CameraPosition.Builder(current)
            .tilt(uiState.cameraMode.defaultTilt)
            .bearing(if (uiState.cameraMode == CameraFollowMode.TOP_DOWN) 0f else current.bearing)
            .build()
        cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(nextCam), 350)
    }

    LaunchedEffect(uiState.focusCameraTarget) {
        val target = uiState.focusCameraTarget ?: return@LaunchedEffect
        val cam = CameraPosition.Builder()
            .target(LatLng(target.first.latitude, target.first.longitude))
            .zoom(target.second)
            .tilt(uiState.cameraMode.defaultTilt)
            .build()
        cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(cam), 450)
        onConsumeFocusTarget()
    }

    // Report visible bounding box back to ViewModel for Offline Region Downloader
    LaunchedEffect(cameraPositionState.isMoving, cameraPositionState.position) {
        val visible = cameraPositionState.projection?.visibleRegion?.latLngBounds
        if (visible != null) {
            onViewportBoundsChanged(
                MapViewportBounds(
                    centerLat = cameraPositionState.position.target.latitude,
                    centerLng = cameraPositionState.position.target.longitude,
                    minLat = visible.southwest.latitude,
                    maxLat = visible.northeast.latitude,
                    minLng = visible.southwest.longitude,
                    maxLng = visible.northeast.longitude,
                    zoom = cameraPositionState.position.zoom
                )
            )
        }
    }

    val darkMapStyle = remember { MapStyleOptions(TACTICAL_DARK_MAP_STYLE_JSON) }

    val mapProperties = remember(uiState.mapLayer, useOfflineOverlay) {
        val type = when {
            useOfflineOverlay -> MapType.NONE
            uiState.mapLayer == MapLayerMode.HYBRID -> MapType.HYBRID
            uiState.mapLayer == MapLayerMode.SATELLITE -> MapType.SATELLITE
            uiState.mapLayer == MapLayerMode.TERRAIN -> MapType.TERRAIN
            else -> MapType.NORMAL
        }
        MapProperties(
            mapType = type,
            isBuildingEnabled = !useOfflineOverlay,
            mapStyleOptions = if (!useOfflineOverlay && uiState.mapLayer == MapLayerMode.TACTICAL_DARK) darkMapStyle else null
        )
    }

    val mapUiSettings = remember {
        MapUiSettings(
            compassEnabled = false,
            myLocationButtonEnabled = false,
            zoomControlsEnabled = false,
            mapToolbarEnabled = false,
            tiltGesturesEnabled = true,
            rotationGesturesEnabled = true
        )
    }

    // Compute exact screen offset of drone's ground LatLng from live GoogleMap Projection
    val droneScreenOffset: Offset? = cameraPositionState.projection?.toScreenLocation(
        LatLng(telemetry.latitude, telemetry.longitude)
    )?.let { Offset(it.x.toFloat(), it.y.toFloat()) }

    Box(modifier = modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            properties = mapProperties,
            uiSettings = mapUiSettings,
            onMapClick = { latLng ->
                if (uiState.isMissionPlanningMode) {
                    onMapTap(latLng.latitude, latLng.longitude)
                }
            }
        ) {
            if (useOfflineOverlay) {
                TileOverlay(
                    tileProvider = diskTileProvider,
                    state = tileOverlayState,
                    fadeIn = true
                )
            }

            // Geofence Perimeter Circle
            Circle(
                center = LatLng(telemetry.homeLatitude, telemetry.homeLongitude),
                radius = uiState.settings.geofenceRadiusMeters.toDouble(),
                strokeColor = CautionAmber.copy(alpha = 0.65f),
                strokeWidth = 4f,
                fillColor = Color.Transparent
            )

            // Home Point Marker
            Marker(
                state = MarkerState(position = LatLng(telemetry.homeLatitude, telemetry.homeLongitude)),
                title = "Home Point",
                snippet = "RTH Alt ${uiState.settings.rthAltitudeMeters.toInt()}m"
            )

            // Live Flight Breadcrumb Trail
            if (uiState.flightTrail.size >= 2) {
                Polyline(
                    points = uiState.flightTrail.map { LatLng(it.latitude, it.longitude) },
                    color = AviationCyan.copy(alpha = 0.85f),
                    width = 7f
                )
            }

            // Planned Waypoint Mission Route
            if (uiState.draftWaypoints.isNotEmpty()) {
                val route = listOf(LatLng(telemetry.homeLatitude, telemetry.homeLongitude)) +
                    uiState.draftWaypoints.map { LatLng(it.latitude, it.longitude) }
                Polyline(
                    points = route,
                    color = CautionAmber,
                    width = 8f
                )
                uiState.draftWaypoints.forEachIndexed { idx, wp ->
                    Marker(
                        state = MarkerState(position = LatLng(wp.latitude, wp.longitude)),
                        title = "WP ${idx + 1} · ${wp.altitudeMeters.toInt()}m",
                        snippet = "Speed ${wp.speedMs.toInt()} m/s · Hover ${wp.hoverSeconds}s",
                        onClick = {
                            onWaypointTap(wp.id)
                            true
                        }
                    )
                }
            }
        }

        // Synchronized 3D Animated Drone Layer on top of Google Maps 3D
        Drone3DOverlay(
            telemetry = telemetry,
            groundScreenOffset = droneScreenOffset,
            cameraTiltDeg = cameraPositionState.position.tilt,
            cameraBearingDeg = cameraPositionState.position.bearing,
            cameraZoom = cameraPositionState.position.zoom
        )
    }
}
