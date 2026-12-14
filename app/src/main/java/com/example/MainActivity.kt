package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.engine.GeodeticMath
import com.example.ui.hud.AttitudeIndicatorBadge
import com.example.ui.hud.Mode2DualJoysticks
import com.example.ui.hud.RightFlightActionRail
import com.example.ui.hud.SafetyAndStatusBanners
import com.example.ui.hud.TopTelemetryHudBar
import com.example.ui.hud.WaypointPlanningBar
import com.example.ui.map.HybridDroneMapViewport
import com.example.ui.sheets.FlightSettingsSheet
import com.example.ui.sheets.MissionsAndLogsSheet
import com.example.ui.sheets.OfflineMapsSheet
import com.example.ui.sheets.WaypointEditorSheet
import com.example.ui.theme.AeroGridTheme
import com.example.viewmodel.ActiveSheet
import com.example.viewmodel.FlightViewModel
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            AeroGridTheme {
                AeroGridCockpitScreen()
            }
        }
    }
}

@Composable
fun AeroGridCockpitScreen(
    viewModel: FlightViewModel = viewModel()
) {
    val context = LocalContext.current
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val tileRevision by viewModel.tileRevision.collectAsStateWithLifecycle()
    val savedMissions by viewModel.savedMissions.collectAsStateWithLifecycle()
    val offlineRegions by viewModel.offlineRegions.collectAsStateWithLifecycle()
    val flightLogs by viewModel.flightLogs.collectAsStateWithLifecycle()
    val activeDownload by viewModel.activeDownload.collectAsStateWithLifecycle()
    val totalCacheBytes by viewModel.totalCacheBytes.collectAsStateWithLifecycle()

    val fusedLocationClient = remember(context) {
        LocationServices.getFusedLocationProviderClient(context)
    }

    @SuppressLint("MissingPermission")
    fun fetchCurrentGpsAndSetHome() {
        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    viewModel.setHomeLocation(loc.latitude, loc.longitude)
                } else {
                    fusedLocationClient.lastLocation.addOnSuccessListener { last ->
                        if (last != null) {
                            viewModel.setHomeLocation(last.latitude, last.longitude)
                        } else {
                            viewModel.showTransientBanner("GPS fix unavailable — using current Home Point")
                        }
                    }
                }
            }
            .addOnFailureListener {
                viewModel.showTransientBanner("Unable to read device GPS — using current Home Point")
            }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentGpsAndSetHome()
        } else {
            viewModel.showTransientBanner("Location denied — operating at default flight field")
        }
    }

    fun requestGpsHomePoint() {
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            fetchCurrentGpsAndSetHome()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Smooth back handling for sheets and mission planning mode
    BackHandler(enabled = uiState.activeSheet != ActiveSheet.NONE || uiState.isMissionPlanningMode) {
        when {
            uiState.activeSheet != ActiveSheet.NONE -> viewModel.dismissSheet()
            uiState.isMissionPlanningMode -> viewModel.toggleMissionPlanningMode()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 600.dp
        val joystickSize = if (isCompactWidth) 132.dp else 156.dp

        // 1. Full-Bleed Hybrid 3D Map + Animated 3D Drone Viewport
        HybridDroneMapViewport(
            telemetry = telemetry,
            uiState = uiState,
            isOnline = isOnline,
            tileManager = viewModel.tileManager,
            tileRevision = tileRevision,
            onMapTap = { lat, lng -> viewModel.addWaypointOnMapTap(lat, lng) },
            onWaypointTap = { wpId -> viewModel.selectWaypointForEdit(wpId) },
            onViewportBoundsChanged = { bounds -> viewModel.updateViewportBounds(bounds) },
            onConsumeFocusTarget = { viewModel.clearFocusCameraTarget() },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Tactical Telemetry Bar + Compass Tape
        TopTelemetryHudBar(
            telemetry = telemetry,
            uiState = uiState,
            isOnline = isOnline,
            onOfflineBadgeClick = { viewModel.toggleForceOfflineMode() },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )

        // 3. Left-Side Artificial Horizon Attitude Indicator
        AttitudeIndicatorBadge(
            pitchDeg = telemetry.pitchDeg,
            rollDeg = telemetry.rollDeg,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 114.dp)
        )

        // 4. Safety Alerts & Transient Status Pill
        SafetyAndStatusBanners(
            telemetry = telemetry,
            statusMessage = uiState.statusBannerMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 118.dp, start = 84.dp, end = 84.dp)
        )

        // 5. Right Tactical Action Rail
        RightFlightActionRail(
            telemetry = telemetry,
            uiState = uiState,
            onTakeoffLand = { viewModel.onTakeoffOrLandClicked() },
            onRth = { viewModel.onRthClicked() },
            onCycleCamera = { viewModel.cycleCameraMode() },
            onCycleMapLayer = { viewModel.cycleMapLayer() },
            onTogglePlanMode = { viewModel.toggleMissionPlanningMode() },
            onOpenMissions = { viewModel.openSheet(ActiveSheet.MISSIONS_AND_LOGS) },
            onOpenOfflineMaps = { viewModel.openSheet(ActiveSheet.OFFLINE_MAPS) },
            onOpenSettings = { viewModel.openSheet(ActiveSheet.FLIGHT_SETTINGS) },
            onRequestGpsHome = { requestGpsHomePoint() },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp, bottom = if (isCompactWidth) 80.dp else 12.dp)
        )

        // 6. Bottom Controls: Waypoint Mission Planner Bar OR Mode 2 Dual Virtual Joysticks
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            if (uiState.isMissionPlanningMode) {
                val totalDist = remember(telemetry.homePosition, uiState.draftWaypoints) {
                    GeodeticMath.totalPathDistanceMeters(telemetry.homePosition, uiState.draftWaypoints)
                }
                WaypointPlanningBar(
                    waypoints = uiState.draftWaypoints,
                    totalDistanceMeters = totalDist,
                    onUndo = { viewModel.undoLastWaypoint() },
                    onClear = { viewModel.clearDraftWaypoints() },
                    onSaveMission = { viewModel.openSheet(ActiveSheet.MISSIONS_AND_LOGS) },
                    onExecuteMission = { viewModel.executeDraftMission() },
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .padding(horizontal = 12.dp)
                )
            } else {
                Mode2DualJoysticks(
                    onLeftStickChange = { yaw, throttle -> viewModel.updateLeftStick(yaw, throttle) },
                    onRightStickChange = { roll, pitch -> viewModel.updateRightStick(roll, pitch) },
                    stickSize = joystickSize,
                    modifier = Modifier.widthIn(max = 760.dp)
                )
            }
        }
    }

    // 7. Interactive Modal Sheets
    when (uiState.activeSheet) {
        ActiveSheet.MISSIONS_AND_LOGS -> {
            MissionsAndLogsSheet(
                missions = savedMissions,
                flightLogs = flightLogs,
                draftWaypointCount = uiState.draftWaypoints.size,
                onSaveCurrentDraft = { name -> viewModel.saveDraftMission(name) },
                onLoadMission = { mission, execute -> viewModel.loadSavedMission(mission, execute) },
                onDeleteMission = { id -> viewModel.deleteSavedMission(id) },
                onDeleteFlightLog = { id -> viewModel.deleteFlightLog(id) },
                onDismiss = { viewModel.dismissSheet() }
            )
        }

        ActiveSheet.OFFLINE_MAPS -> {
            OfflineMapsSheet(
                viewportBounds = uiState.viewportBounds,
                regions = offlineRegions,
                activeDownload = activeDownload,
                totalCacheBytes = totalCacheBytes,
                isOnline = isOnline,
                forceOfflineMode = uiState.forceOfflineMode,
                selectedStyle = uiState.offlineTileStyle,
                onToggleForceOffline = { viewModel.toggleForceOfflineMode() },
                onSelectStyle = { style -> viewModel.setOfflineTileStyle(style) },
                onStartDownload = { name, minZ, maxZ, style ->
                    viewModel.downloadCurrentViewportRegion(name, minZ, maxZ, style)
                },
                onCancelDownload = { viewModel.cancelRegionDownload() },
                onJumpToRegion = { region ->
                    viewModel.focusMapOn(region.centerLat, region.centerLng, region.maxZoom.toFloat().coerceAtMost(16.5f))
                },
                onDeleteRegion = { region -> viewModel.deleteOfflineRegion(region) },
                onDismiss = { viewModel.dismissSheet() }
            )
        }

        ActiveSheet.FLIGHT_SETTINGS -> {
            FlightSettingsSheet(
                settings = uiState.settings,
                hasValidGoogleMapsKey = uiState.hasValidGoogleMapsKey,
                onUpdateSettings = { transform -> viewModel.updateSettings(transform) },
                onSwapBattery = { viewModel.swapBatteryToFull() },
                onEmergencyStop = { viewModel.onEmergencyStopClicked() },
                onDismiss = { viewModel.dismissSheet() }
            )
        }

        ActiveSheet.WAYPOINT_EDITOR -> {
            val idx = uiState.draftWaypoints.indexOfFirst { it.id == uiState.selectedWaypointId }
            val wp = uiState.draftWaypoints.getOrNull(idx)
            if (wp != null) {
                WaypointEditorSheet(
                    waypoint = wp,
                    orderNumber = idx + 1,
                    maxAltitudeMeters = uiState.settings.maxAltitudeMeters,
                    maxSpeedMs = uiState.settings.maxHorizontalSpeedMs,
                    onSave = { alt, spd, hover -> viewModel.updateWaypointDraft(wp.id, alt, spd, hover) },
                    onDelete = { viewModel.removeWaypointDraft(wp.id) },
                    onDismiss = { viewModel.dismissSheet() }
                )
            }
        }

        ActiveSheet.NONE -> Unit
    }
}
