package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AeroGridDatabase
import com.example.data.ConnectivityMonitor
import com.example.data.DownloadProgress
import com.example.data.FlightLogEntity
import com.example.data.FlightRepository
import com.example.data.MissionEntity
import com.example.data.MissionWithWaypoints
import com.example.data.OfflineRegionEntity
import com.example.data.OfflineTileManager
import com.example.data.OfflineTileStyle
import com.example.data.SlippyMapMath
import com.example.data.WaypointEntity
import com.example.engine.CameraFollowMode
import com.example.engine.DronePhysicsEngine
import com.example.engine.DroneTelemetry
import com.example.engine.FlightSettings
import com.example.engine.FlightState
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.engine.JoystickInput
import com.example.engine.MapLayerMode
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
    OFFLINE_MAPS,
    FLIGHT_SETTINGS,
    WAYPOINT_EDITOR
}

data class MapViewportBounds(
    val centerLat: Double = DroneTelemetry.DEFAULT_HOME_LAT,
    val centerLng: Double = DroneTelemetry.DEFAULT_HOME_LNG,
    val minLat: Double = DroneTelemetry.DEFAULT_HOME_LAT - 0.012,
    val maxLat: Double = DroneTelemetry.DEFAULT_HOME_LAT + 0.012,
    val minLng: Double = DroneTelemetry.DEFAULT_HOME_LNG - 0.014,
    val maxLng: Double = DroneTelemetry.DEFAULT_HOME_LNG + 0.014,
    val zoom: Float = 16.2f
)

data class FlightUiState(
    val cameraMode: CameraFollowMode = CameraFollowMode.CHASE_3D,
    val mapLayer: MapLayerMode = MapLayerMode.HYBRID,
    val forceOfflineMode: Boolean = false,
    val offlineTileStyle: OfflineTileStyle = OfflineTileStyle.DARK_MATTER,
    val hasValidGoogleMapsKey: Boolean = false,
    val isMissionPlanningMode: Boolean = false,
    val draftWaypoints: List<WaypointDraft> = emptyList(),
    val selectedWaypointId: Int? = null,
    val activeMissionName: String? = null,
    val flightTrail: List<GeoPoint> = emptyList(),
    val settings: FlightSettings = FlightSettings(),
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val viewportBounds: MapViewportBounds = MapViewportBounds(),
    val focusCameraTarget: Pair<GeoPoint, Float>? = null,
    val statusBannerMessage: String? = null
) {
    val isUsingOfflineTiles: Boolean
        get() = forceOfflineMode || mapLayer == MapLayerMode.OFFLINE_CACHE
}

class FlightViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AeroGridDatabase.getInstance(application)
    private val repository = FlightRepository(database.droneDao())
    val tileManager = OfflineTileManager(application)
    private val connectivityMonitor = ConnectivityMonitor(application)
    private val physicsEngine = DronePhysicsEngine()

    private val hasGoogleKey: Boolean = BuildConfig.MAPS_API_KEY.isNotBlank() &&
        BuildConfig.MAPS_API_KEY != "YOUR_GOOGLE_MAPS_API_KEY" &&
        !BuildConfig.MAPS_API_KEY.startsWith("MY_")

    private val _telemetry = MutableStateFlow(DroneTelemetry())
    val telemetry: StateFlow<DroneTelemetry> = _telemetry.asStateFlow()

    private val _uiState = MutableStateFlow(
        FlightUiState(
            hasValidGoogleMapsKey = hasGoogleKey,
            mapLayer = if (hasGoogleKey) MapLayerMode.HYBRID else MapLayerMode.OFFLINE_CACHE
        )
    )
    val uiState: StateFlow<FlightUiState> = _uiState.asStateFlow()

    private val _joystickInput = MutableStateFlow(JoystickInput())
    val joystickInput: StateFlow<JoystickInput> = _joystickInput.asStateFlow()

    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline
    val tileRevision: StateFlow<Long> = tileManager.tileRevision
    val activeDownload: StateFlow<DownloadProgress?> = tileManager.activeDownload
    val totalCacheBytes: StateFlow<Long> = tileManager.totalCacheBytes

    val savedMissions: StateFlow<List<MissionWithWaypoints>> = repository.missions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineRegions: StateFlow<List<OfflineRegionEntity>> = repository.offlineRegions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val flightLogs: StateFlow<List<FlightLogEntity>> = repository.flightLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var nextWaypointDraftId = 1
    private var lastTrailPoint: GeoPoint? = null
    private var sessionStartEpochMs: Long = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedStarterMissionsIfEmpty()
        }
        startPhysicsLoop()
    }

    private fun startPhysicsLoop() {
        viewModelScope.launch {
            var lastNanos = System.nanoTime()
            while (isActive) {
                delay(16L) // ~60 Hz flight simulation loop
                val now = System.nanoTime()
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                lastNanos = now

                val current = _telemetry.value
                val (next, justLanded) = physicsEngine.step(
                    current = current,
                    joystick = _joystickInput.value,
                    settings = _uiState.value.settings,
                    dtRawSec = dt
                )
                _telemetry.value = next

                // Record breadcrumb trail every ~4 meters while airborne
                if (next.flightState.isAirborne) {
                    val prev = lastTrailPoint
                    val movedEnough = prev == null || GeodeticMath.distanceMeters(
                        prev.latitude, prev.longitude, next.latitude, next.longitude
                    ) >= 3.5
                    if (movedEnough) {
                        val pt = next.position
                        lastTrailPoint = pt
                        _uiState.update { state ->
                            val updatedTrail = (state.flightTrail + pt).takeLast(240)
                            state.copy(flightTrail = updatedTrail)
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
        showTransientBanner("Flight landed & logged (${log.durationSeconds}s · ${log.distanceFlownMeters.toInt()}m)")
    }

    // --- Mode 2 Virtual Joystick Handlers ---

    fun updateLeftStick(yaw: Float, throttle: Float) {
        _joystickInput.update {
            it.copy(
                yaw = yaw.coerceIn(-1f, 1f),
                throttle = throttle.coerceIn(-1f, 1f)
            )
        }
    }

    fun updateRightStick(roll: Float, pitch: Float) {
        _joystickInput.update {
            it.copy(
                roll = roll.coerceIn(-1f, 1f),
                pitch = pitch.coerceIn(-1f, 1f)
            )
        }
    }

    // --- Primary Flight Commands ---

    fun onTakeoffOrLandClicked() {
        val current = _telemetry.value
        if (current.flightState == FlightState.DISARMED || current.flightState == FlightState.ARMED) {
            if (current.batteryPercent <= 10f) {
                showTransientBanner("Battery too low — swap battery in Settings first")
                return
            }
            sessionStartEpochMs = System.currentTimeMillis()
            lastTrailPoint = current.position
            _uiState.update { it.copy(flightTrail = listOf(current.position), isMissionPlanningMode = false) }
            _telemetry.value = physicsEngine.startTakeoff(current)
            showTransientBanner("Motors Armed · Climbing to 15m hover")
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
        showTransientBanner("Return-to-Home active · Safe Alt ${_uiState.value.settings.rthAltitudeMeters.toInt()}m")
    }

    fun onEmergencyStopClicked() {
        _telemetry.value = physicsEngine.emergencyStop(_telemetry.value)
        _joystickInput.value = JoystickInput()
        showTransientBanner("Emergency Motor Cut · Disarmed")
    }

    fun swapBatteryToFull() {
        _telemetry.update { it.copy(batteryPercent = 100f, lowBatteryRthTriggered = false) }
        showTransientBanner("Fresh battery installed (100%)")
    }

    fun setHomeLocation(latitude: Double, longitude: Double, moveDroneIfDisarmed: Boolean = true) {
        _telemetry.update { current ->
            val shouldMove = moveDroneIfDisarmed && !current.flightState.isAirborne
            current.copy(
                homeLatitude = latitude,
                homeLongitude = longitude,
                latitude = if (shouldMove) latitude else current.latitude,
                longitude = if (shouldMove) longitude else current.longitude,
                distanceFromHomeMeters = if (shouldMove) 0.0 else GeodeticMath.distanceMeters(
                    latitude, longitude, current.latitude, current.longitude
                )
            )
        }
        _uiState.update {
            it.copy(
                flightTrail = emptyList(),
                focusCameraTarget = GeoPoint(latitude, longitude) to 16.5f
            )
        }
        showTransientBanner("Home Point updated to %.4f, %.4f".format(latitude, longitude))
    }

    // --- Camera & Map Layer Controls ---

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

    fun setCameraMode(mode: CameraFollowMode) {
        _uiState.update { it.copy(cameraMode = mode) }
    }

    fun cycleMapLayer() {
        _uiState.update { state ->
            val available = if (state.hasValidGoogleMapsKey && !state.forceOfflineMode) {
                listOf(
                    MapLayerMode.HYBRID,
                    MapLayerMode.SATELLITE,
                    MapLayerMode.TERRAIN,
                    MapLayerMode.TACTICAL_DARK,
                    MapLayerMode.OFFLINE_CACHE
                )
            } else {
                listOf(MapLayerMode.OFFLINE_CACHE)
            }
            if (available.size == 1) {
                // Cycle offline tile style instead!
                val styles = OfflineTileStyle.entries
                val nextStyle = styles[(styles.indexOf(state.offlineTileStyle) + 1) % styles.size]
                state.copy(offlineTileStyle = nextStyle)
            } else {
                val idx = available.indexOf(state.mapLayer)
                val next = available[(idx + 1) % available.size]
                state.copy(mapLayer = next)
            }
        }
    }

    fun toggleForceOfflineMode() {
        _uiState.update { state ->
            val nextOffline = !state.forceOfflineMode
            state.copy(
                forceOfflineMode = nextOffline,
                mapLayer = if (nextOffline) MapLayerMode.OFFLINE_CACHE
                else if (state.hasValidGoogleMapsKey) MapLayerMode.HYBRID else MapLayerMode.OFFLINE_CACHE
            )
        }
        val modeText = if (_uiState.value.forceOfflineMode) "Offline Cached Tiles Mode ON" else "Online Map Mode ON"
        showTransientBanner(modeText)
    }

    fun setOfflineTileStyle(style: OfflineTileStyle) {
        _uiState.update { it.copy(offlineTileStyle = style) }
    }

    fun updateViewportBounds(bounds: MapViewportBounds) {
        _uiState.update { it.copy(viewportBounds = bounds) }
    }

    fun clearFocusCameraTarget() {
        _uiState.update { it.copy(focusCameraTarget = null) }
    }

    fun focusMapOn(lat: Double, lng: Double, zoom: Float = 15.8f) {
        _uiState.update {
            it.copy(
                cameraMode = CameraFollowMode.ORBIT_3D,
                focusCameraTarget = GeoPoint(lat, lng) to zoom,
                activeSheet = ActiveSheet.NONE
            )
        }
    }

    // --- Waypoint Mission Planning & Execution ---

    fun toggleMissionPlanningMode() {
        _uiState.update { state ->
            val entering = !state.isMissionPlanningMode
            state.copy(
                isMissionPlanningMode = entering,
                cameraMode = if (entering) CameraFollowMode.TOP_DOWN else CameraFollowMode.CHASE_3D
            )
        }
    }

    fun addWaypointOnMapTap(latitude: Double, longitude: Double) {
        if (!_uiState.value.isMissionPlanningMode) return
        val newWp = WaypointDraft(
            id = nextWaypointDraftId++,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = 40f,
            speedMs = 11f,
            hoverSeconds = 2
        )
        _uiState.update { it.copy(draftWaypoints = it.draftWaypoints + newWp, activeMissionName = null) }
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
    }

    fun removeWaypointDraft(id: Int) {
        _uiState.update { state ->
            state.copy(
                draftWaypoints = state.draftWaypoints.filterNot { it.id == id },
                selectedWaypointId = null,
                activeSheet = if (state.activeSheet == ActiveSheet.WAYPOINT_EDITOR) ActiveSheet.NONE else state.activeSheet
            )
        }
    }

    fun undoLastWaypoint() {
        _uiState.update { state ->
            state.copy(draftWaypoints = state.draftWaypoints.dropLast(1))
        }
    }

    fun clearDraftWaypoints() {
        _uiState.update { it.copy(draftWaypoints = emptyList(), activeMissionName = null) }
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
        if (executeImmediately) {
            executeDraftMission()
        } else if (loadedDrafts.isNotEmpty()) {
            _uiState.update {
                it.copy(focusCameraTarget = GeoPoint(loadedDrafts.first().latitude, loadedDrafts.first().longitude) to 15.8f)
            }
            showTransientBanner("Loaded '${missionWithWaypoints.mission.name}' (${loadedDrafts.size} WPs)")
        }
    }

    fun executeDraftMission() {
        val waypoints = _uiState.value.draftWaypoints
        if (waypoints.isEmpty()) {
            showTransientBanner("Tap the map in Plan mode to place waypoints first")
            return
        }
        if (_telemetry.value.batteryPercent <= 15f) {
            showTransientBanner("Battery too low for Auto-Mission — swap battery first")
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
        showTransientBanner("Auto-Mission Active · ${waypoints.size} Waypoints")
    }

    fun deleteSavedMission(missionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteMission(missionId)
        }
    }

    fun deleteFlightLog(logId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteFlightLog(logId)
        }
    }

    // --- Offline Map Region Cache Manager ---

    fun downloadCurrentViewportRegion(
        regionName: String,
        minZoom: Int,
        maxZoom: Int,
        style: OfflineTileStyle
    ) {
        if (!isOnline.value) {
            showTransientBanner("Connect to internet to download new offline map tiles")
            return
        }
        if (activeDownload.value != null) {
            showTransientBanner("A region download is already in progress")
            return
        }
        val bounds = _uiState.value.viewportBounds
        val safeMinZoom = minZoom.coerceIn(11, 16)
        val safeMaxZoom = maxZoom.coerceIn(safeMinZoom, 17)
        val estimatedCount = SlippyMapMath.estimateTileCount(
            bounds.minLat, bounds.maxLat, bounds.minLng, bounds.maxLng, safeMinZoom, safeMaxZoom
        ).coerceAtMost(450)
        val cleanName = regionName.trim().ifEmpty { "Sector ${System.currentTimeMillis() % 1000}" }

        viewModelScope.launch {
            val initialEntity = OfflineRegionEntity(
                name = cleanName,
                minLat = bounds.minLat,
                maxLat = bounds.maxLat,
                minLng = bounds.minLng,
                maxLng = bounds.maxLng,
                minZoom = safeMinZoom,
                maxZoom = safeMaxZoom,
                tileStyle = style.id,
                tileCount = estimatedCount,
                downloadedTiles = 0,
                sizeBytes = 0L,
                status = "DOWNLOADING"
            )
            val regionId = repository.insertOfflineRegion(initialEntity)
            val savedEntity = initialEntity.copy(id = regionId)

            tileManager.downloadRegion(
                regionId = regionId,
                regionName = cleanName,
                minLat = bounds.minLat,
                maxLat = bounds.maxLat,
                minLng = bounds.minLng,
                maxLng = bounds.maxLng,
                minZoom = safeMinZoom,
                maxZoom = safeMaxZoom,
                style = style,
                onProgress = { completed, total, bytes ->
                    repository.updateOfflineRegion(
                        savedEntity.copy(
                            tileCount = total,
                            downloadedTiles = completed,
                            sizeBytes = bytes,
                            status = "DOWNLOADING"
                        )
                    )
                },
                onFinished = { completed, total, bytes, status ->
                    repository.updateOfflineRegion(
                        savedEntity.copy(
                            tileCount = total,
                            downloadedTiles = completed,
                            sizeBytes = bytes,
                            status = status
                        )
                    )
                    showTransientBanner("Offline region '$cleanName' cached ($completed tiles)")
                }
            )
        }
    }

    fun cancelRegionDownload() {
        tileManager.cancelActiveDownload()
        showTransientBanner("Offline region download cancelled")
    }

    fun deleteOfflineRegion(region: OfflineRegionEntity) {
        viewModelScope.launch {
            tileManager.deleteRegionTiles(region)
            repository.deleteOfflineRegion(region.id)
            showTransientBanner("Deleted offline cache '${region.name}'")
        }
    }

    // --- Settings & Sheet Controls ---

    fun updateSettings(transform: (FlightSettings) -> FlightSettings) {
        _uiState.update { it.copy(settings = transform(it.settings)) }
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
        tileManager.cancelActiveDownload()
    }
}
