package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.ui.map.OpenSourceDroneMapViewport
import com.example.ui.sheets.FlightSettingsSheet
import com.example.ui.sheets.MissionsAndLogsSheet
import com.example.ui.sheets.OfflinePackagesSheet
import com.example.ui.sheets.WaypointEditorSheet
import com.example.ui.theme.AeroGridTheme
import com.example.viewmodel.ActiveSheet
import com.example.viewmodel.FlightViewModel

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
    val demRevision by viewModel.demRevision.collectAsStateWithLifecycle()
    val savedMissions by viewModel.savedMissions.collectAsStateWithLifecycle()
    val offlinePackages by viewModel.offlinePackages.collectAsStateWithLifecycle()
    val flightLogs by viewModel.flightLogs.collectAsStateWithLifecycle()
    val totalPackageBytes by viewModel.totalPackageBytes.collectAsStateWithLifecycle()

    // Zero-Permission Storage Access Framework picker for importing local .pmtiles / .mbtiles packages
    val packageImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importOfflinePackageUri(uri)
        }
    }

    // Pure Android OS LocationManager (Zero Google Play Services Location dependency!)
    @SuppressLint("MissingPermission")
    fun fetchNativeAndroidGpsAndSetHome() {
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val bestLocation = providers
                .filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }

            if (bestLocation != null) {
                viewModel.setHomeLocation(bestLocation.latitude, bestLocation.longitude)
            } else {
                viewModel.showTransientBanner("No cached GPS fix yet — staying on current Nepal flight sector")
            }
        } catch (_: Exception) {
            viewModel.showTransientBanner("Native GPS unavailable — using current Nepal flight sector")
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchNativeAndroidGpsAndSetHome()
        } else {
            viewModel.showTransientBanner("Location denied — operating on Nepal flight sector")
        }
    }

    fun requestNativeGpsHomePoint() {
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            fetchNativeAndroidGpsAndSetHome()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    BackHandler(enabled = uiState.activeSheet != ActiveSheet.NONE || uiState.isMissionPlanningMode) {
        when {
            uiState.activeSheet != ActiveSheet.NONE -> viewModel.dismissSheet()
            uiState.isMissionPlanningMode -> viewModel.toggleMissionPlanningMode()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 600.dp
        val joystickSize = if (isCompactWidth) 132.dp else 156.dp

        // 1. Full-Bleed Open-Source MapLibre 3D + Offline DEM/PMTiles/MBTiles Viewport
        OpenSourceDroneMapViewport(
            telemetry = telemetry,
            uiState = uiState,
            isOnline = isOnline,
            packageManager = viewModel.packageManager,
            terrainEngine = viewModel.terrainEngine,
            demRevision = demRevision,
            onMapTap = { lat, lng -> viewModel.addWaypointOnMapTap(lat, lng) },
            onWaypointTap = { wpId -> viewModel.selectWaypointForEdit(wpId) },
            onConsumeFocusTarget = { viewModel.clearFocusCameraTarget() },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Tactical Telemetry Bar (AGL, MSL, DEM, SPD, HOME) + Compass Tape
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

        // 3. Left Artificial Horizon Attitude Indicator
        AttitudeIndicatorBadge(
            pitchDeg = telemetry.pitchDeg,
            rollDeg = telemetry.rollDeg,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 114.dp)
        )

        // 4. Safety Alerts (Terrain Clearance, Geofence, Auto-RTH) & Status Pill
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
            onCycleMapStyle = { viewModel.cycleMapStyle() },
            onTogglePlanMode = { viewModel.toggleMissionPlanningMode() },
            onOpenMissions = { viewModel.openSheet(ActiveSheet.MISSIONS_AND_LOGS) },
            onOpenOfflinePackages = { viewModel.openSheet(ActiveSheet.OFFLINE_PACKAGES) },
            onOpenSettings = { viewModel.openSheet(ActiveSheet.FLIGHT_SETTINGS) },
            onRequestGpsHome = { requestNativeGpsHomePoint() },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp, bottom = if (isCompactWidth) 80.dp else 12.dp)
        )

        // 6. Bottom Controls: 3D Terrain Mission Planner Bar OR Mode 2 Dual Joysticks
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            if (uiState.isMissionPlanningMode) {
                val totalDist = remember(telemetry.homePosition, uiState.draftWaypoints) {
                    GeodeticMath.totalPathDistanceMeters(telemetry.homePosition, uiState.draftWaypoints)
                }
                WaypointPlanningBar(
                    waypoints = uiState.draftWaypoints,
                    terrainProfile = uiState.missionTerrainProfile,
                    terrainFollowingEnabled = uiState.settings.terrainFollowingEnabled,
                    minClearanceMeters = uiState.settings.minTerrainClearanceMeters,
                    hasTerrainRisk = uiState.hasMissionTerrainRisk,
                    totalDistanceMeters = totalDist,
                    onToggleTerrainFollow = { viewModel.toggleTerrainFollowing() },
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

        ActiveSheet.OFFLINE_PACKAGES -> {
            OfflinePackagesSheet(
                packages = offlinePackages,
                activePackage = uiState.activeOfflinePackage,
                nepalSectors = viewModel.terrainEngine.nepalSectors,
                activeSectorId = uiState.activeNepalSectorId,
                totalStorageBytes = totalPackageBytes,
                forceOfflineMode = uiState.forceOfflineMode,
                onToggleForceOffline = { viewModel.toggleForceOfflineMode() },
                onImportPackageClick = {
                    packageImportLauncher.launch(arrayOf("*/*"))
                },
                onActivatePackage = { pkg -> viewModel.activateOfflinePackage(pkg) },
                onDeletePackage = { pkg -> viewModel.deleteOfflinePackage(pkg) },
                onSelectNepalSector = { sector -> viewModel.selectNepalSector(sector) },
                onDismiss = { viewModel.dismissSheet() }
            )
        }

        ActiveSheet.FLIGHT_SETTINGS -> {
            FlightSettingsSheet(
                settings = uiState.settings,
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
