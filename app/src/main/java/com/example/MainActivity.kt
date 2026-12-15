package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.offline.GeoBoundingBox
import com.example.data.offline.OfflineDetailPreset
import com.example.data.offline.TileMath
import com.example.engine.GeodeticMath
import com.example.engine.MapStyleMode
import com.example.ui.hud.AttitudeIndicatorBadge
import com.example.ui.hud.LeftCameraAndSpeedRail
import com.example.ui.hud.Mode2DualJoysticks
import com.example.ui.hud.RightFlightActionRail
import com.example.ui.hud.SafetyAndStatusBanners
import com.example.ui.hud.TopTelemetryHudBar
import com.example.ui.hud.WaypointPlanningBar
import com.example.ui.map.OpenSourceDroneMapViewport
import com.example.ui.game.AdventureGameScreen
import com.example.ui.sheets.AboutMindSparqSheet
import com.example.ui.sheets.FlightSettingsSheet
import com.example.ui.sheets.MissionsAndLogsSheet
import com.example.ui.sheets.OfflineMapsSheet
import com.example.ui.sheets.WaypointEditorSheet
import com.example.ui.theme.AeroGridTheme
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TextPrimaryLight
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.ActiveSheet
import com.example.viewmodel.FlightUiState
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

private enum class AppMode { SIMULATION, ADVENTURE }

@Composable
fun AeroGridCockpitScreen(
    viewModel: FlightViewModel = viewModel()
) {
    var appMode by rememberSaveable { mutableStateOf(AppMode.SIMULATION) }
    if (appMode == AppMode.ADVENTURE) {
        AdventureGameScreen(onExit = { appMode = AppMode.SIMULATION })
        return
    }
    val context = LocalContext.current
    val hudTelemetry by viewModel.hudTelemetry.collectAsStateWithLifecycle()
    val mapTrail by viewModel.mapTrail.collectAsStateWithLifecycle()
    val mobileGps by viewModel.mobileGps.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val demRevision by viewModel.demRevision.collectAsStateWithLifecycle()
    val savedMissions by viewModel.savedMissions.collectAsStateWithLifecycle()
    val offlinePackages by viewModel.offlinePackages.collectAsStateWithLifecycle()
    val offlineRegions by viewModel.offlineRegions.collectAsStateWithLifecycle()
    val flightLogs by viewModel.flightLogs.collectAsStateWithLifecycle()
    val totalPackageBytes by viewModel.totalPackageBytes.collectAsStateWithLifecycle()

    val packageImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importOfflinePackageUri(uri)
        }
    }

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
        // Prefer the continuous, accuracy-tagged device fix when Live GPS is active.
        if (mobileGps.fix != null) {
            viewModel.setHomeFromMobileGps()
            return
        }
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

    val liveTrackingPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.toggleLiveTracking()
        } else {
            viewModel.showTransientBanner("Location अनुमति बिना Live GPS चल्दैन · अफलाइन नक्सा भने चल्छ")
        }
    }

    fun requestLiveGpsTracking() {
        if (mobileGps.isTracking) {
            viewModel.toggleLiveTracking()
            return
        }
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val needsRequest = permissions.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needsRequest) {
            liveTrackingPermissionLauncher.launch(permissions.toTypedArray())
        } else {
            viewModel.toggleLiveTracking()
        }
    }

    BackHandler(
        enabled = uiState.activeSheet != ActiveSheet.NONE ||
            uiState.isMissionPlanningMode ||
            uiState.isSelectingOfflineArea
    ) {
        when {
            uiState.activeSheet != ActiveSheet.NONE -> viewModel.dismissSheet()
            uiState.isSelectingOfflineArea -> viewModel.cancelAreaSelectionOnMap()
            uiState.isMissionPlanningMode -> viewModel.toggleMissionPlanningMode()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 600.dp
        val isLandscapeShort = maxHeight < 520.dp
        val joystickSize = if (isCompactWidth || isLandscapeShort) 126.dp else 156.dp

        // 1. Full-Bleed Open-Source MapLibre 3D + Offline Regions + DEM/PMTiles/MBTiles Viewport
        OpenSourceDroneMapViewport(
            telemetryFlow = viewModel.telemetry,
            hudTelemetry = hudTelemetry,
            mapTrail = mapTrail,
            uiState = uiState,
            mobileGps = mobileGps,
            isOnline = isOnline,
            offlineRegions = offlineRegions,
            packageManager = viewModel.packageManager,
            terrainEngine = viewModel.terrainEngine,
            demRevision = demRevision,
            onMapTap = { lat, lng -> viewModel.addWaypointOnMapTap(lat, lng) },
            onWaypointTap = { wpId -> viewModel.selectWaypointForEdit(wpId) },
            onConsumeFocusTarget = { viewModel.clearFocusCameraTarget() },
            onAdjustCameraZoom = { delta -> viewModel.adjustCameraZoom(delta) },
            onSetCameraPitch = { pitch -> viewModel.setCameraPitch(pitch) },
            onAdjustOrbitHeading = { delta -> viewModel.adjustOrbitHeading(delta) },
            onUpdateAreaSelectorCenter = { pt -> viewModel.updateAreaSelectorCenter(pt) },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Tactical Telemetry Bar (AGL, MSL, DEM, SPD, HOME) + Compass Tape (12 Hz)
        TopTelemetryHudBar(
            telemetry = hudTelemetry,
            uiState = uiState,
            isOnline = isOnline,
            onOfflineBadgeClick = { viewModel.toggleForceOfflineMode() },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )

        // 3. Left Artificial Horizon Attitude Indicator + Camera Zoom/Angle & Speed Mode Rail
        AttitudeIndicatorBadge(
            pitchDeg = hudTelemetry.pitchDeg,
            rollDeg = hudTelemetry.rollDeg,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 114.dp)
        )

        LeftCameraAndSpeedRail(
            uiState = uiState,
            onZoomIn = { viewModel.adjustCameraZoom(0.55f) },
            onZoomOut = { viewModel.adjustCameraZoom(-0.55f) },
            onCyclePitch = { viewModel.cycleCameraPitch() },
            onCycleSpeedMode = { viewModel.cycleSpeedMode() },
            onToggleBoost = { viewModel.toggleBoost() },
            horizontal = isLandscapeShort,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(
                    start = if (isLandscapeShort) 84.dp else 12.dp,
                    top = if (isLandscapeShort) 114.dp else 188.dp
                )
        )

        // 4. Safety Alerts (Terrain Clearance, Geofence, Bounds, Rings, Auto-RTH) & Status Pill
        SafetyAndStatusBanners(
            telemetry = hudTelemetry,
            uiState = uiState,
            statusMessage = uiState.statusBannerMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(
                    top = if (isLandscapeShort) 104.dp else 118.dp,
                    start = if (isLandscapeShort) 275.dp else 84.dp,
                    end = 84.dp
                )
        )

        // Adventure mode entry (separate from drone simulation)
        Surface(
            color = HudSurfaceGlass.copy(alpha = 0.9f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.8f)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 84.dp)
        ) {
            OutlinedButton(
                onClick = { appMode = AppMode.ADVENTURE },
                border = BorderStroke(0.dp, Color.Transparent),
                modifier = Modifier.height(34.dp)
            ) {
                Text("ADVENTURE", color = CautionAmber, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }

        // 5. Right Tactical Action Rail
        RightFlightActionRail(
            telemetry = hudTelemetry,
            uiState = uiState,
            mobileGps = mobileGps,
            onTakeoffLand = { viewModel.onTakeoffOrLandClicked() },
            onRth = { viewModel.onRthClicked() },
            onCycleCamera = { viewModel.cycleCameraMode() },
            onActivateLive3D = {
                viewModel.activateLive3DMode()
                if (!mobileGps.isTracking) requestLiveGpsTracking()
            },
            onCycleMapStyle = { viewModel.cycleMapStyle() },
            onToggleRings = { viewModel.toggleRingChallenge() },
            onToggleCheckpointGame = { viewModel.toggleCheckpointGame() },
            onToggleLiveTracking = { requestLiveGpsTracking() },
            onTogglePlanMode = { viewModel.toggleMissionPlanningMode() },
            onOpenMissions = { viewModel.openSheet(ActiveSheet.MISSIONS_AND_LOGS) },
            onOpenOfflinePackages = { viewModel.openSheet(ActiveSheet.OFFLINE_PACKAGES) },
            onOpenSettings = { viewModel.openSheet(ActiveSheet.FLIGHT_SETTINGS) },
            onOpenAbout = { viewModel.openSheet(ActiveSheet.ABOUT_MINDSPARQ) },
            onRequestGpsHome = { requestNativeGpsHomePoint() },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(end = 10.dp, top = 8.dp, bottom = if (isCompactWidth && !isLandscapeShort) 80.dp else 8.dp)
        )

        // 8. Checkpoint / House-Landing / Pickup Game Status HUD
        val game = uiState.checkpointGame
        if (game.isActive || game.checkpoints.isNotEmpty()) {
            val activeCp = game.activeCheckpoint
            Surface(
                color = HudSurfaceGlass.copy(alpha = 0.82f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.2.dp, AviationCyan.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 130.dp, top = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "चेक पोइन्ट खेल / Checkpoint Game",
                        style = MaterialTheme.typography.labelSmall,
                        color = AviationCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            game.isPrecisionLanding -> "घर ल्यान्डिङ · ${game.precisionLandingHouseId ?: "लक्ष्य"} · स्कोर ${game.score}"
                            !game.isActive && game.checkpointsCompleted > 0 -> "सम्पन्न · स्कोर ${game.score} · सामान ${game.pickupsCollected} · घर ल्यान्ड ${game.landingsCompleted}"
                            activeCp == null -> "सक्रिय लक्ष्य छैन · स्कोर ${game.score}"
                            else -> "${activeCp.name} · स्कोर ${game.score} · सामान ${game.pickupsCollected}/${activeCp.totalPickups} · घर ${activeCp.houses.size}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimaryLight
                    )
                }
            }
        }

        // 7. Live device GPS accuracy / timestamp HUD (phone marker, never drone telemetry)
        val gpsFix = mobileGps.fix
        if (mobileGps.isTracking || gpsFix != null) {
            val fixAgeSec = if (mobileGps.lastUpdateEpochMs > 0L) {
                ((System.currentTimeMillis() - mobileGps.lastUpdateEpochMs) / 1000L).coerceAtLeast(0L)
            } else {
                -1L
            }
            val poorFix = mobileGps.lowAccuracy || mobileGps.isStale
            Surface(
                color = HudSurfaceGlass.copy(alpha = 0.86f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.2.dp,
                    if (poorFix) CautionAmber.copy(alpha = 0.75f) else AviationCyan.copy(alpha = 0.65f)
                ),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 182.dp, top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                    Text(
                        text = if (mobileGps.isTracking) "LIVE GPS · मोबाइल / Controller" else "GPS · मोबाइल (बन्द)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mobileGps.isTracking) AviationCyan else TextSecondaryMuted,
                        fontWeight = FontWeight.Bold
                    )
                    if (gpsFix != null) {
                        Text(
                            text = "±${gpsFix.accuracyMeters.toInt()} m · ${
                                gpsFix.altitudeMsl?.let { "MSL ${it.toInt()} m" } ?: "alt n/a"
                            } · ${gpsFix.speedMs?.let { "${(it * 3.6).toInt()} km/h" } ?: "speed n/a"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimaryLight
                        )
                        Text(
                            text = "heading ${mobileGps.headingDeg.toInt()}° (${mobileGps.headingSource}) · track ${(mobileGps.distanceMeters / 1000.0).let { "%.2f".format(it) }} km",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimaryLight
                        )
                        Text(
                            text = if (fixAgeSec >= 0L) "fix age ${fixAgeSec}s · ${gpsFix.provider}" else gpsFix.provider,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondaryMuted
                        )
                        if (poorFix) {
                            Text(
                                text = "कमजोर/पुरानो GPS · ±${gpsFix.accuracyMeters.toInt()} m भन्दा बढी हुन सक्छ",
                                style = MaterialTheme.typography.labelSmall,
                                color = CautionAmber
                            )
                        }
                    } else {
                        Text(
                            text = mobileGps.statusMessage ?: "GPS fix प्रतीक्षामा · offline map चलिरहन्छ",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondaryMuted
                        )
                    }
                    Text(
                        text = "नीलो मार्कर = मोबाइल · ड्रोन टेलिमेट्री अलग",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondaryMuted
                    )
                    OutlinedButton(
                        onClick = { viewModel.resetMobileGpsTrack() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryMuted)
                    ) {
                        Text(text = " Clear local GPS track", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // 6. Bottom Controls: Offline Area Selector OR Waypoint Planner OR Mode 2 Dual Joysticks
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            when {
                uiState.isSelectingOfflineArea -> {
                    OfflineAreaSelectorBar(
                        uiState = uiState,
                        onNameChange = { viewModel.updateAreaSelectorName(it) },
                        onRadiusChange = { viewModel.updateAreaSelectorRadius(it) },
                        onDetailChange = { viewModel.updateAreaSelectorDetail(it) },
                        onStyleChange = { viewModel.updateAreaSelectorStyle(it) },
                        onCancel = { viewModel.cancelAreaSelectionOnMap() },
                        onDownload = { viewModel.downloadSelectedMapArea() },
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .padding(horizontal = 12.dp)
                    )
                }

                uiState.isMissionPlanningMode -> {
                    val totalDist = remember(hudTelemetry.homePosition, uiState.draftWaypoints) {
                        GeodeticMath.totalPathDistanceMeters(hudTelemetry.homePosition, uiState.draftWaypoints)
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
                }

                else -> {
                    Mode2DualJoysticks(
                        onLeftStickChange = { yaw, throttle -> viewModel.updateLeftStick(yaw, throttle) },
                        onRightStickChange = { roll, pitch -> viewModel.updateRightStick(roll, pitch) },
                        stickSize = joystickSize,
                        modifier = Modifier.widthIn(max = 760.dp)
                    )
                }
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
            OfflineMapsSheet(
                offlineRegions = offlineRegions,
                activeOfflineRegion = uiState.activeOfflineRegion,
                placePresets = viewModel.placePresets,
                placeSearchQuery = uiState.placeSearchQuery,
                placeSearchResults = uiState.placeSearchResults,
                isSearchingPlaces = uiState.isSearchingPlaces,
                placeSearchError = uiState.placeSearchError,
                packages = offlinePackages,
                activePackage = uiState.activeOfflinePackage,
                nepalSectors = viewModel.terrainEngine.nepalSectors,
                activeSectorId = uiState.activeNepalSectorId,
                totalPackageStorageBytes = totalPackageBytes,
                forceOfflineMode = uiState.forceOfflineMode,
                onToggleForceOffline = { viewModel.toggleForceOfflineMode() },
                onQueryChange = { viewModel.updatePlaceSearchQuery(it) },
                onSearchPlaces = { viewModel.searchPlacesNow() },
                onPickAreaOnMap = { name, center, radius ->
                    viewModel.startAreaSelectionOnMap(name, center, radius)
                },
                onEnqueueDownload = { name, box, detail, style ->
                    viewModel.downloadPresetOrPlace(name, box, detail, style)
                },
                onPauseRegion = { viewModel.pauseOfflineRegion(it) },
                onResumeRegion = { viewModel.resumeOfflineRegion(it) },
                onRedownloadRegion = { viewModel.redownloadOfflineRegion(it) },
                onDeleteRegion = { viewModel.deleteOfflineRegion(it) },
                onFlyInRegion = { viewModel.flyInOfflineRegion(it) },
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
                onSelectSpeedMode = { mode -> viewModel.setSpeedMode(mode) },
                onSwapBattery = { viewModel.swapBatteryToFull() },
                onEmergencyStop = { viewModel.onEmergencyStopClicked() },
                onOpenAbout = { viewModel.openSheet(ActiveSheet.ABOUT_MINDSPARQ) },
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

        ActiveSheet.ABOUT_MINDSPARQ -> {
            AboutMindSparqSheet(
                onDismiss = { viewModel.dismissSheet() }
            )
        }

        ActiveSheet.NONE -> Unit
    }
}

@Composable
private fun OfflineAreaSelectorBar(
    uiState: FlightUiState,
    onNameChange: (String) -> Unit,
    onRadiusChange: (Float) -> Unit,
    onDetailChange: (OfflineDetailPreset) -> Unit,
    onStyleChange: (MapStyleMode) -> Unit,
    onCancel: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val box = remember(uiState.areaSelectorCenter, uiState.areaSelectorRadiusKm) {
        GeoBoundingBox.fromCenterRadiusKm(
            uiState.areaSelectorCenter.latitude,
            uiState.areaSelectorCenter.longitude,
            uiState.areaSelectorRadiusKm.toDouble()
        )
    }
    val estimate = remember(box, uiState.areaSelectorDetail, uiState.areaSelectorStyle) {
        TileMath.estimateOfflineRegion(
            box,
            uiState.areaSelectorDetail,
            isSatelliteHybrid = uiState.areaSelectorStyle == MapStyleMode.SATELLITE_HYBRID_3D
        )
    }
    val estColor = when {
        estimate.exceedsHardCap -> AlertRed
        estimate.isSoftWarning -> CautionAmber
        else -> TelemetryEmerald
    }

    Surface(
        color = HudSurfaceGlass,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.2.dp, AviationCyan.copy(alpha = 0.8f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PAN OR TAP MAP TO POSITION AREA",
                    style = MaterialTheme.typography.labelMedium,
                    color = AviationCyan,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "~${estimate.vectorTileCount} tiles · ~${"%.1f".format(estimate.estimatedMb)} MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = estColor,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedTextField(
                value = uiState.areaSelectorName,
                onValueChange = onNameChange,
                label = { Text("Area Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Radius: ${"%.1f".format(uiState.areaSelectorRadiusKm)} km",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimaryLight
                )
                Slider(
                    value = uiState.areaSelectorRadiusKm,
                    onValueChange = onRadiusChange,
                    valueRange = 1.5f..12.0f,
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OfflineDetailPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = uiState.areaSelectorDetail == preset,
                        onClick = { onDetailChange(preset) },
                        label = { Text(preset.id, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    MapStyleMode.SATELLITE_HYBRID_3D,
                    MapStyleMode.MAPLIBRE_LIBERTY,
                    MapStyleMode.MAPLIBRE_TERRAIN_DEM,
                    MapStyleMode.MAPLIBRE_BRIGHT
                ).forEach { st ->
                    FilterChip(
                        selected = uiState.areaSelectorStyle == st,
                        onClick = { onStyleChange(st) },
                        label = { Text(st.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (estimate.exceedsHardCap) {
                Text(
                    text = "Area exceeds 150 MB / 12,000 tile limit — reduce radius or detail.",
                    style = MaterialTheme.typography.labelSmall,
                    color = AlertRed
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    border = BorderStroke(1.dp, HudBorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryMuted),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onDownload,
                    enabled = !estimate.exceedsHardCap,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelemetryEmerald,
                        contentColor = CockpitObsidian
                    ),
                    modifier = Modifier.weight(1.3f).height(46.dp)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Download Area", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
