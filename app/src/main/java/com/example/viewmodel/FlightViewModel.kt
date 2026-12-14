package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AeroGridDatabase
import com.example.data.ConnectivityMonitor
import com.example.data.CopernicusTerrainEngine
import com.example.data.FlightLogEntity
import com.example.data.FlightRepository
import com.example.data.MissionEntity
import com.example.data.MissionWithWaypoints
import com.example.data.NepalFlightSector
import com.example.data.OfflineMapPackageManager
import com.example.data.OfflinePackageEntity
import com.example.data.TerrainProfileSample
import com.example.data.WaypointEntity
import com.example.engine.CameraFollowMode
import com.example.engine.DronePhysicsEngine
import com.example.engine.DroneTelemetry
import com.example.engine.FlightSettings
import com.example.engine.FlightState
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.engine.JoystickInput
import com.example.engine.MapStyleMode
import com.example.engine.MissionFinishAction
import com.example.engine.WaypointDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ActiveSheet {
    NONE,
    MISSIONS_AND_LOGS,
    OFFLINE_PACKAGES,
    FLIGHT_SETTINGS,
    WAYPOINT_EDITOR
}

data class FlightUiState(
    val cameraMode: CameraFollowMode = CameraFollowMode.CHASE_3D,
    val mapStyle: MapStyleMode = MapStyleMode.MAPLIBRE_TERRAIN_DEM,
    val forceOfflineMode: Boolean = false,
    val activeOfflinePackage: OfflinePackageEntity? = null,
    val activeNepalSectorId: String = "butwal_palpa",
    val isMissionPlanningMode: Boolean = false,
    val draftWaypoints: List<WaypointDraft> = emptyList(),
    val missionTerrainProfile: List<TerrainProfileSample> = emptyList(),
    val selectedWaypointId: Int? = null,
    val activeMissionName: String? = null,
    val flightTrail: List<GeoPoint> = emptyList(),
    val settings: FlightSettings = FlightSettings(),
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val focusCameraTarget: Pair<GeoPoint, Float>? = null,
    val statusBannerMessage: String? = null
) {
    val isOfflineActive: Boolean
        get() = forceOfflineMode || mapStyle == MapStyleMode.OFFLINE_PACKAGE

    val hasMissionTerrainRisk: Boolean
        get() = missionTerrainProfile.any { it.clearanceAgl < settings.minTerrainClearanceMeters }
}

class FlightViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AeroGridDatabase.getInstance(application)
    private val repository = FlightRepository(database.droneDao())
    val packageManager = OfflineMapPackageManager(application)
    val terrainEngine = CopernicusTerrainEngine(application)
    private val connectivityMonitor = ConnectivityMonitor(application)
    private val physicsEngine = DronePhysicsEngine()

    private val initialGround = terrainEngine.sampleGroundElevationMsl(
        DroneTelemetry.DEFAULT_HOME_LAT,
        DroneTelemetry.DEFAULT_HOME_LNG
    )

    private val _telemetry = MutableStateFlow(
        DroneTelemetry(
            groundElevationMsl = initialGround,
            altitudeMsl = initialGround,
            homeGroundElevationMsl = initialGround
        )
    )
    val telemetry: StateFlow<DroneTelemetry> = _telemetry.asStateFlow()

    private val _uiState = MutableStateFlow(FlightUiState())
    val uiState: StateFlow<FlightUiState> = _uiState.asStateFlow()

    private val _joystickInput = MutableStateFlow(JoystickInput())
    val joystickInput: StateFlow<JoystickInput> = _joystickInput.asStateFlow()

    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline
    val demRevision: StateFlow<Long> = terrainEngine.demRevision
    val totalPackageBytes: StateFlow<Long> = packageManager.totalStorageBytes

    val savedMissions: StateFlow<List<MissionWithWaypoints>> = repository.missions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlinePackages: StateFlow<List<OfflinePackageEntity>> = repository.offlinePackages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val flightLogs: StateFlow<List<FlightLogEntity>> = repository.flightLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var nextWaypointDraftId = 1
    private var lastTrailPoint: GeoPoint? = null
    private var sessionStartEpochMs: Long = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedStarterDataIfEmpty()
        }
        startPhysicsLoop()
    }

    private fun startPhysicsLoop() {
        viewModelScope.launch {
            var lastNanos = System.nanoTime()
            while (isActive) {
                delay(16L) // ~60 Hz flight loop
                val now = System.nanoTime()
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                lastNanos = now

                val allowOnlineDem = isOnline.value && !_uiState.value.isOfflineActive
                val current = _telemetry.value
                val (next, justLanded) = physicsEngine.step(
                    current = current,
                    joystick = _joystickInput.value,
                    settings = _uiState.value.settings,
                    dtRawSec = dt,
                    sampleGroundElevationMsl = { lat, lng ->
                        terrainEngine.sampleGroundElevationMsl(lat, lng, allowOnlineDem, viewModelScope)
                    }
                )
                _telemetry.value = next

                if (next.flightState.isAirborne) {
                    val prev = lastTrailPoint
                    val movedEnough = prev == null || GeodeticMath.distanceMeters(
                        prev.latitude, prev.longitude, next.latitude, next.longitude
                    ) >= 3.5
                    if (movedEnough) {
                        val pt = next.position
                        lastTrailPoint = pt
                        _uiState.update { state ->
                            state.copy(flightTrail = (state.flightTrail + pt).takeLast(240))
                        }
                    }
                }

                if (justLanded) {
                    recordCompletedFlightLog(next)
                }
            }
        }
    }

    private fun recordCompletedFlightLog(finalTelemetry: DroneTelemetry) {
        val summary = physicsEngine.getSessionModeSummary()
        val log = FlightLogEntity(
            startedAt = if (sessionStartEpochMs > 0L) sessionStartEpochMs else System.currentTimeMillis(),
            durationSeconds = finalTelemetry.flightDurationSeconds.toInt().coerceAtLeast(1),
            maxAltitudeMeters = finalTelemetry.sessionMaxAltitudeMeters,
            maxSpeedMs = finalTelemetry.sessionMaxSpeedMs,
            distanceFlownMeters = finalTelemetry.sessionDistanceFlownMeters,
            flightModeSummary = summary,
            startLat = finalTelemetry.homeLatitude,
            startLng = finalTelemetry.homeLongitude
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertFlightLog(log)
        }
        showTransientBanner("Landed & logged (${log.durationSeconds}s · ${log.distanceFlownMeters.toInt()}m)")
    }

    // --- Mode 2 Virtual Joysticks ---

    fun updateLeftStick(yaw: Float, throttle: Float) {
        _joystickInput.update {
            it.copy(yaw = yaw.coerceIn(-1f, 1f), throttle = throttle.coerceIn(-1f, 1f))
        }
    }

    fun updateRightStick(roll: Float, pitch: Float) {
        _joystickInput.update {
            it.copy(roll = roll.coerceIn(-1f, 1f), pitch = pitch.coerceIn(-1f, 1f))
        }
    }

    // --- Flight Control Commands ---

    fun onTakeoffOrLandClicked() {
        val current = _telemetry.value
        if (current.flightState == FlightState.DISARMED || current.flightState == FlightState.ARMED) {
            if (current.batteryPercent <= 10f) {
                showTransientBanner("Battery too low — swap battery in Settings")
                return
            }
            sessionStartEpochMs = System.currentTimeMillis()
            lastTrailPoint = current.position
            _uiState.update { it.copy(flightTrail = listOf(current.position), isMissionPlanningMode = false) }
            _telemetry.value = physicsEngine.startTakeoff(current)
            showTransientBanner("Motors Armed · Climbing to 15m AGL")
        } else {
            _telemetry.value = physicsEngine.startLanding(current)
            showTransientBanner("Auto-Landing initiated")
        }
    }

    fun onRthClicked() {
        val current = _telemetry.value
        if (!current.flightState.isAirborne) {
            showTransientBanner("Drone is already on the ground")
            return
        }
        _telemetry.value = physicsEngine.startRth(current, _uiState.value.settings)
        showTransientBanner("RTH Active · Safe Alt ${_uiState.value.settings.rthAltitudeMeters.toInt()}m AGL")
    }

    fun onEmergencyStopClicked() {
        _telemetry.value = physicsEngine.emergencyStop(_telemetry.value)
        _joystickInput.value = JoystickInput()
        showTransientBanner("Emergency Motor Cut · Disarmed")
    }

    fun swapBatteryToFull() {
        _telemetry.update { it.copy(batteryPercent = 100f, lowBatteryRthTriggered = false) }
        showTransientBanner("Battery swapped (100%)")
    }

    fun setHomeLocation(latitude: Double, longitude: Double, moveDroneIfDisarmed: Boolean = true, label: String? = null) {
        val groundMsl = terrainEngine.sampleGroundElevationMsl(latitude, longitude)
        _telemetry.update { current ->
            val shouldMove = moveDroneIfDisarmed && !current.flightState.isAirborne
            val newLat = if (shouldMove) latitude else current.latitude
            val newLng = if (shouldMove) longitude else current.longitude
            val droneGround = if (shouldMove) groundMsl else current.groundElevationMsl
            current.copy(
                homeLatitude = latitude,
                homeLongitude = longitude,
                homeGroundElevationMsl = groundMsl,
                latitude = newLat,
                longitude = newLng,
                groundElevationMsl = droneGround,
                altitudeMsl = droneGround + current.altitudeMeters,
                distanceFromHomeMeters = if (shouldMove) 0.0 else GeodeticMath.distanceMeters(latitude, longitude, newLat, newLng)
            )
        }
        _uiState.update {
            it.copy(
                flightTrail = emptyList(),
                focusCameraTarget = GeoPoint(latitude, longitude) to 15.6f
            )
        }
        recomputeTerrainProfile()
        showTransientBanner(label ?: "Home updated · Ground ${groundMsl.toInt()}m MSL")
    }

    fun selectNepalSector(sector: NepalFlightSector) {
        _uiState.update { it.copy(activeNepalSectorId = sector.id, activeSheet = ActiveSheet.NONE) }
        setHomeLocation(
            latitude = sector.latitude,
            longitude = sector.longitude,
            moveDroneIfDisarmed = true,
            label = "${sector.name} · Base ${sector.baseElevationMsl.toInt()}m MSL"
        )
    }

    // --- Camera & MapLibre Style Controls ---

    fun cycleCameraMode() {
        _uiState.update { state ->
            val next = when (state.cameraMode) {
                CameraFollowMode.CHASE_3D -> CameraFollowMode.ORBIT_3D
                CameraFollowMode.ORBIT_3D -> CameraFollowMode.TOP_DOWN
                CameraFollowMode.TOP_DOWN -> CameraFollowMode.CHASE_3D
            }
            state.copy(cameraMode = next)
        }
    }

    fun cycleMapStyle() {
        _uiState.update { state ->
            val styles = MapStyleMode.entries
            val next = styles[(styles.indexOf(state.mapStyle) + 1) % styles.size]
            state.copy(
                mapStyle = next,
                forceOfflineMode = next == MapStyleMode.OFFLINE_PACKAGE
            )
        }
        showTransientBanner("Map Style: ${_uiState.value.mapStyle.label}")
    }

    fun toggleForceOfflineMode() {
        _uiState.update { state ->
            val nextOffline = !state.forceOfflineMode
            state.copy(
                forceOfflineMode = nextOffline,
                mapStyle = if (nextOffline) MapStyleMode.OFFLINE_PACKAGE else MapStyleMode.MAPLIBRE_TERRAIN_DEM
            )
        }
        val msg = if (_uiState.value.forceOfflineMode) {
            "Offline Mode ON · Zero Network · Local DEM/Packages"
        } else {
            "Online Mode · MapLibre OpenFreeMap + Copernicus DEM"
        }
        showTransientBanner(msg)
    }

    fun clearFocusCameraTarget() {
        _uiState.update { it.copy(focusCameraTarget = null) }
    }

    // --- Offline PMTiles / MBTiles Package Management ---

    fun importOfflinePackageUri(uri: Uri) {
        viewModelScope.launch {
            val result = packageManager.importLocalPackage(uri)
            if (result.success && result.entity != null) {
                val id = repository.insertOfflinePackage(result.entity)
                val saved = result.entity.copy(id = id)
                activateOfflinePackage(saved)
            }
            showTransientBanner(result.message)
        }
    }

    fun activateOfflinePackage(pkg: OfflinePackageEntity) {
        _uiState.update {
            it.copy(
                activeOfflinePackage = pkg,
                forceOfflineMode = true,
                mapStyle = MapStyleMode.OFFLINE_PACKAGE,
                activeSheet = ActiveSheet.NONE,
                focusCameraTarget = GeoPoint(pkg.centerLat, pkg.centerLng) to 14.8f
            )
        }
        setHomeLocation(
            latitude = pkg.centerLat,
            longitude = pkg.centerLng,
            moveDroneIfDisarmed = true,
            label = "Offline Active: ${pkg.name}"
        )
    }

    fun deleteOfflinePackage(pkg: OfflinePackageEntity) {
        if (pkg.isBuiltIn) {
            showTransientBanner("Built-in Nepal DEM starter packs cannot be deleted")
            return
        }
        viewModelScope.launch {
            packageManager.deleteLocalPackageFile(pkg)
            repository.deleteOfflinePackage(pkg.id)
            _uiState.update { state ->
                if (state.activeOfflinePackage?.id == pkg.id) state.copy(activeOfflinePackage = null) else state
            }
            showTransientBanner("Removed offline package '${pkg.name}'")
        }
    }

    // --- Waypoint Mission Planner + Terrain-Following Validation ---

    fun toggleMissionPlanningMode() {
        _uiState.update { state ->
            val entering = !state.isMissionPlanningMode
            state.copy(
                isMissionPlanningMode = entering,
                cameraMode = if (entering) CameraFollowMode.TOP_DOWN else CameraFollowMode.CHASE_3D
            )
        }
        recomputeTerrainProfile()
    }

    fun addWaypointOnMapTap(latitude: Double, longitude: Double) {
        if (!_uiState.value.isMissionPlanningMode) return
        val newWp = WaypointDraft(
            id = nextWaypointDraftId++,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = 42f,
            speedMs = 11f,
            hoverSeconds = 2
        )
        _uiState.update { it.copy(draftWaypoints = it.draftWaypoints + newWp, activeMissionName = null) }
        recomputeTerrainProfile()
    }

    fun selectWaypointForEdit(waypointId: Int) {
        _uiState.update { it.copy(selectedWaypointId = waypointId, activeSheet = ActiveSheet.WAYPOINT_EDITOR) }
    }

    fun updateWaypointDraft(id: Int, altitudeMeters: Float, speedMs: Float, hoverSeconds: Int) {
        _uiState.update { state ->
            state.copy(
                draftWaypoints = state.draftWaypoints.map { wp ->
                    if (wp.id == id) wp.copy(
                        altitudeMeters = altitudeMeters.coerceIn(5f, state.settings.maxAltitudeMeters),
                        speedMs = speedMs.coerceIn(3f, state.settings.maxHorizontalSpeedMs),
                        hoverSeconds = hoverSeconds.coerceIn(0, 15)
                    ) else wp
                }
            )
        }
        recomputeTerrainProfile()
    }

    fun removeWaypointDraft(id: Int) {
        _uiState.update { state ->
            state.copy(
                draftWaypoints = state.draftWaypoints.filterNot { it.id == id },
                selectedWaypointId = null,
                activeSheet = if (state.activeSheet == ActiveSheet.WAYPOINT_EDITOR) ActiveSheet.NONE else state.activeSheet
            )
        }
        recomputeTerrainProfile()
    }

    fun undoLastWaypoint() {
        _uiState.update { it.copy(draftWaypoints = it.draftWaypoints.dropLast(1)) }
        recomputeTerrainProfile()
    }

    fun clearDraftWaypoints() {
        _uiState.update { it.copy(draftWaypoints = emptyList(), missionTerrainProfile = emptyList(), activeMissionName = null) }
    }

    fun toggleTerrainFollowing() {
        _uiState.update { state ->
            val enabled = !state.settings.terrainFollowingEnabled
            state.copy(settings = state.settings.copy(terrainFollowingEnabled = enabled))
        }
        recomputeTerrainProfile()
        val label = if (_uiState.value.settings.terrainFollowingEnabled) {
            "Terrain-Following ON (Constant AGL over hills)"
        } else {
            "Fixed Barometric Alt ON (Relative to Home MSL)"
        }
        showTransientBanner(label)
    }

    private fun recomputeTerrainProfile() {
        val state = _uiState.value
        val t = _telemetry.value
        val profile = terrainEngine.computeMissionTerrainProfile(
            homePosition = t.homePosition,
            homeGroundMsl = t.homeGroundElevationMsl,
            waypoints = state.draftWaypoints,
            terrainFollowingEnabled = state.settings.terrainFollowingEnabled
        )
        _uiState.update { it.copy(missionTerrainProfile = profile) }
    }

    fun saveDraftMission(name: String) {
        val waypoints = _uiState.value.draftWaypoints
        if (waypoints.isEmpty()) {
            showTransientBanner("Add at least 1 waypoint on the map first")
            return
        }
        val trimmed = name.trim().ifEmpty { "Mission ${System.currentTimeMillis() % 1000}" }
        val totalDist = GeodeticMath.totalPathDistanceMeters(_telemetry.value.homePosition, waypoints)
        val settings = _uiState.value.settings
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveMission(
                mission = MissionEntity(
                    name = trimmed,
                    defaultSpeedMs = settings.maxHorizontalSpeedMs * 0.75f,
                    finishAction = settings.missionFinishAction.id,
                    totalDistanceMeters = totalDist
                ),
                waypoints = waypoints.mapIndexed { idx, wp ->
                    WaypointEntity(
                        missionId = 0,
                        orderIndex = idx,
                        latitude = wp.latitude,
                        longitude = wp.longitude,
                        altitudeMeters = wp.altitudeMeters,
                        speedMs = wp.speedMs,
                        hoverSeconds = wp.hoverSeconds
                    )
                }
            )
        }
        _uiState.update { it.copy(activeMissionName = trimmed) }
        showTransientBanner("Mission '$trimmed' saved locally (Room DB)")
    }

    fun loadSavedMission(missionWithWaypoints: MissionWithWaypoints, executeImmediately: Boolean) {
        val loadedDrafts = missionWithWaypoints.sortedWaypoints.map { entity ->
            WaypointDraft(
                id = nextWaypointDraftId++,
                latitude = entity.latitude,
                longitude = entity.longitude,
                altitudeMeters = entity.altitudeMeters,
                speedMs = entity.speedMs,
                hoverSeconds = entity.hoverSeconds
            )
        }
        val finishAction = MissionFinishAction.fromId(missionWithWaypoints.mission.finishAction)

        // Move home near the mission area if drone is currently disarmed far away (e.g. Butwal vs Dang vs Kathmandu)
        val firstWp = loadedDrafts.firstOrNull()
        if (firstWp != null && !_telemetry.value.flightState.isAirborne) {
            val distToMission = GeodeticMath.distanceMeters(
                _telemetry.value.homeLatitude, _telemetry.value.homeLongitude,
                firstWp.latitude, firstWp.longitude
            )
            if (distToMission > 1500.0) {
                val offsetHome = GeodeticMath.offsetByEnuMeters(firstWp.latitude, firstWp.longitude, -120.0, -80.0)
                setHomeLocation(offsetHome.latitude, offsetHome.longitude, moveDroneIfDisarmed = true)
            }
        }

        _uiState.update { state ->
            state.copy(
                draftWaypoints = loadedDrafts,
                activeMissionName = missionWithWaypoints.mission.name,
                settings = state.settings.copy(missionFinishAction = finishAction),
                activeSheet = ActiveSheet.NONE,
                isMissionPlanningMode = !executeImmediately,
                cameraMode = if (executeImmediately) CameraFollowMode.CHASE_3D else CameraFollowMode.TOP_DOWN
            )
        }
        recomputeTerrainProfile()

        if (executeImmediately) {
            executeDraftMission()
        } else if (firstWp != null) {
            _uiState.update { it.copy(focusCameraTarget = GeoPoint(firstWp.latitude, firstWp.longitude) to 15.2f) }
            showTransientBanner("Loaded '${missionWithWaypoints.mission.name}' (${loadedDrafts.size} WPs)")
        }
    }

    fun executeDraftMission() {
        val waypoints = _uiState.value.draftWaypoints
        if (waypoints.isEmpty()) {
            showTransientBanner("Place waypoints on the map first")
            return
        }
        if (_telemetry.value.batteryPercent <= 15f) {
            showTransientBanner("Battery too low — swap battery in Settings")
            return
        }
        if (!_telemetry.value.flightState.isAirborne) {
            sessionStartEpochMs = System.currentTimeMillis()
            lastTrailPoint = _telemetry.value.position
            _uiState.update { it.copy(flightTrail = listOf(_telemetry.value.position)) }
        }
        _uiState.update {
            it.copy(
                isMissionPlanningMode = false,
                cameraMode = CameraFollowMode.CHASE_3D,
                activeSheet = ActiveSheet.NONE
            )
        }
        _telemetry.value = physicsEngine.startMission(_telemetry.value, waypoints)
        showTransientBanner("Auto-Mission Active · ${waypoints.size} WPs")
    }

    fun deleteSavedMission(missionId: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.deleteMission(missionId) }
    }

    fun deleteFlightLog(logId: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.deleteFlightLog(logId) }
    }

    // --- Settings & Sheet Controls ---

    fun updateSettings(transform: (FlightSettings) -> FlightSettings) {
        _uiState.update { it.copy(settings = transform(it.settings)) }
        recomputeTerrainProfile()
    }

    fun openSheet(sheet: ActiveSheet) {
        _uiState.update { it.copy(activeSheet = sheet) }
    }

    fun dismissSheet() {
        _uiState.update { it.copy(activeSheet = ActiveSheet.NONE, selectedWaypointId = null) }
    }

    fun showTransientBanner(message: String) {
        _uiState.update { it.copy(statusBannerMessage = message) }
        viewModelScope.launch {
            delay(3200L)
            _uiState.update { state ->
                if (state.statusBannerMessage == message) state.copy(statusBannerMessage = null) else state
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        connectivityMonitor.unregister()
        packageManager.close()
    }
}
