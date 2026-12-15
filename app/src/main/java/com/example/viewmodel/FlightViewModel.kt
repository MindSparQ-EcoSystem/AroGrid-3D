package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import java.util.Random
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AeroGridDatabase
import com.example.data.ConnectivityMonitor
import com.example.data.CopernicusTerrainEngine
import com.example.data.FlightLogEntity
import com.example.data.FlightRepository
import com.example.data.MissionEntity
import com.example.data.MissionWithWaypoints
import com.example.data.MobileTrackPointEntity
import com.example.data.NepalFlightSector
import com.example.data.OfflineMapPackageManager
import com.example.data.OfflinePackageEntity
import com.example.data.OfflineRegionEntity
import com.example.data.TerrainProfileSample
import com.example.data.WaypointEntity
import com.example.data.offline.GeoBoundingBox
import com.example.data.offline.OfflineDetailPreset
import com.example.data.offline.OfflineRegionRepository
import com.example.data.offline.PlacePreset
import com.example.data.offline.PlaceSearchResult
import com.example.data.offline.PlaceSearchService
import com.example.engine.AerialRingGate
import com.example.engine.Checkpoint
import com.example.engine.CheckpointGameState
import com.example.engine.CheckpointHouse
import com.example.engine.CheckpointStatus
import com.example.engine.PickupItem
import com.example.engine.PickupType
import com.example.engine.CameraFollowMode
import com.example.engine.DronePhysicsEngine
import com.example.engine.DroneTelemetry
import com.example.engine.FlightSettings
import com.example.engine.FlightSpeedMode
import com.example.engine.FlightState
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.engine.JoystickInput
import com.example.engine.MapStyleMode
import com.example.engine.MissionFinishAction
import com.example.engine.PrecisionLandingTarget
import com.example.engine.WaypointDraft
import com.example.location.LiveTrackingController
import com.example.location.MobileGpsState
import com.example.location.TrackingForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.PI
import kotlin.math.sin

enum class ActiveSheet {
    NONE,
    MISSIONS_AND_LOGS,
    OFFLINE_PACKAGES,
    FLIGHT_SETTINGS,
    WAYPOINT_EDITOR,
    ABOUT_MINDSPARQ
}

data class FlightUiState(
    val cameraMode: CameraFollowMode = CameraFollowMode.LIVE_3D,
    val cameraZoomOffset: Float = 0f,
    val cameraPitchDeg: Float = CameraFollowMode.LIVE_3D.defaultTilt,
    val orbitHeadingOffsetDeg: Float = 35f,
    val isBoostActive: Boolean = false,
    val mapStyle: MapStyleMode = MapStyleMode.MAPLIBRE_TERRAIN_DEM,
    val forceOfflineMode: Boolean = false,
    val activeOfflinePackage: OfflinePackageEntity? = null,
    val activeOfflineRegion: OfflineRegionEntity? = null,
    val activeNepalSectorId: String = "butwal_palpa",
    val isMissionPlanningMode: Boolean = false,
    val isSelectingOfflineArea: Boolean = false,
    val areaSelectorCenter: GeoPoint = GeoPoint(DroneTelemetry.DEFAULT_HOME_LAT, DroneTelemetry.DEFAULT_HOME_LNG),
    val areaSelectorRadiusKm: Float = 3.2f,
    val areaSelectorDetail: OfflineDetailPreset = OfflineDetailPreset.STANDARD,
    val areaSelectorStyle: MapStyleMode = MapStyleMode.SATELLITE_HYBRID_3D,
    val areaSelectorName: String = "Butwal City & Chure Hills",
    val placeSearchQuery: String = "",
    val placeSearchResults: List<PlaceSearchResult> = emptyList(),
    val isSearchingPlaces: Boolean = false,
    val placeSearchError: String? = null,
    val draftWaypoints: List<WaypointDraft> = emptyList(),
    val missionTerrainProfile: List<TerrainProfileSample> = emptyList(),
    val selectedWaypointId: Int? = null,
    val activeMissionName: String? = null,
    val isRingChallengeActive: Boolean = false,
    val aerialRings: List<AerialRingGate> = emptyList(),
    val activeRingIndex: Int = 0,
    val ringScore: Int = 0,
    val ringCombo: Int = 0,
    val lastRingPassEpochMs: Long = 0L,
    val checkpointGame: CheckpointGameState = CheckpointGameState(),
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
    val offlineRegionRepo = OfflineRegionRepository.getInstance(application).also {
        it.attachTerrainEngine(terrainEngine)
    }
    private val placeSearchService = PlaceSearchService()
    private val connectivityMonitor = ConnectivityMonitor(application)
    private val physicsEngine = DronePhysicsEngine()

    /** Device/controller GPS. Deliberately separate from [telemetry] (drone GPS). */
    val liveGps: LiveTrackingController = LiveTrackingController.get(application)
    val mobileGps: StateFlow<MobileGpsState> = liveGps.state

    val storedMobileTrack: StateFlow<List<MobileTrackPointEntity>> = repository.mobileTrackPoints
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val placePresets: List<PlacePreset> = placeSearchService.nepalPresets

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

    // Throttled 12 Hz telemetry for Compose text HUDs (eliminates 60 Hz text layout jank)
    private val _hudTelemetry = MutableStateFlow(_telemetry.value)
    val hudTelemetry: StateFlow<DroneTelemetry> = _hudTelemetry.asStateFlow()

    // Throttled <= 4 Hz breadcrumb trail separated from FlightUiState
    private val _mapTrail = MutableStateFlow<List<GeoPoint>>(emptyList())
    val mapTrail: StateFlow<List<GeoPoint>> = _mapTrail.asStateFlow()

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

    val offlineRegions: StateFlow<List<OfflineRegionEntity>> = offlineRegionRepo.offlineRegions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val flightLogs: StateFlow<List<FlightLogEntity>> = repository.flightLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var nextWaypointDraftId = 1
    private var lastTrailPoint: GeoPoint? = null
    private var lastTrailPublishMs: Long = 0L
    private var sessionStartEpochMs: Long = 0L
    private var lastDisarmedHintAtMs: Long = 0L
    private var lastPrefetchAtMs: Long = 0L
    private var lastMobileTrackPersistMs: Long = 0L
    private var bannerClearJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedStarterDataIfEmpty()
        }
        // Local-only device GPS history: one point every ~2 s, no network sync.
        viewModelScope.launch(Dispatchers.IO) {
            liveGps.fixes.collect { fix ->
                val now = System.currentTimeMillis()
                if (now - lastMobileTrackPersistMs >= 2_000L) {
                    lastMobileTrackPersistMs = now
                    runCatching {
                        repository.insertMobileTrackPoint(
                            MobileTrackPointEntity(
                                latitude = fix.latitude,
                                longitude = fix.longitude,
                                accuracyMeters = fix.accuracyMeters,
                                altitudeMsl = fix.altitudeMsl,
                                speedMs = fix.speedMs,
                                headingDeg = fix.bearingDeg,
                                provider = fix.provider,
                                recordedAt = fix.timestampEpochMs
                            )
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            offlineRegions.collect { list ->
                val latestDone = list.firstOrNull { it.status == "COMPLETED" }
                if (latestDone != null && _uiState.value.activeOfflineRegion == null) {
                    _uiState.update { it.copy(activeOfflineRegion = latestDone) }
                }
            }
        }
        startPhysicsLoop()
        startHudTelemetryLoop()
    }

    private fun startHudTelemetryLoop() {
        viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(80L) // ~12 Hz crisp HUD readouts with zero 60 Hz recomposition storms
                _hudTelemetry.value = _telemetry.value
            }
        }
    }

    private fun startPhysicsLoop() {
        viewModelScope.launch(Dispatchers.Default) {
            var lastNanos = System.nanoTime()
            var accumulator = 0f
            val fixedDt = 1f / 120f

            while (isActive) {
                delay(16L)
                val now = System.nanoTime()
                val frameDt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                accumulator += frameDt

                val ui = _uiState.value
                val allowOnlineDem = isOnline.value && !ui.isOfflineActive
                val stick = _joystickInput.value

                var latest = _telemetry.value
                var landedThisFrame = false
                var steps = 0

                while (accumulator >= fixedDt && steps < 4) {
                    val (next, justLanded) = physicsEngine.step(
                        current = latest,
                        joystick = stick,
                        settings = ui.settings,
                        dtRawSec = fixedDt,
                        sampleGroundElevationMsl = { lat, lng ->
                            terrainEngine.sampleGroundElevationMsl(lat, lng, allowOnlineDem)
                        }
                    )
                    latest = next
                    if (justLanded) landedThisFrame = true
                    accumulator -= fixedDt
                    steps++
                }
                if (steps == 0) {
                    val (next, justLanded) = physicsEngine.step(
                        current = latest,
                        joystick = stick,
                        settings = ui.settings,
                        dtRawSec = frameDt,
                        sampleGroundElevationMsl = { lat, lng ->
                            terrainEngine.sampleGroundElevationMsl(lat, lng, allowOnlineDem)
                        }
                    )
                    latest = next
                    landedThisFrame = justLanded
                    accumulator = 0f
                }

                val activeRegion = ui.activeOfflineRegion
                val outsideBounds = ui.isOfflineActive &&
                    activeRegion != null &&
                    !activeRegion.contains(latest.latitude, latest.longitude)
                if (outsideBounds != latest.outsideOfflineBoundsWarning) {
                    latest = latest.copy(outsideOfflineBoundsWarning = outsideBounds)
                }

                _telemetry.value = latest

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastPrefetchAtMs > 1500L) {
                    lastPrefetchAtMs = nowMs
                    terrainEngine.prefetchNeighborhood(latest.latitude, latest.longitude, allowOnlineDem)
                }

                if (latest.flightState == FlightState.DISARMED &&
                    (abs(stick.pitch) > 0.35f || abs(stick.roll) > 0.35f) &&
                    stick.throttle < 0.3f &&
                    nowMs - lastDisarmedHintAtMs > 5000L
                ) {
                    lastDisarmedHintAtMs = nowMs
                    showTransientBanner("Disarmed — Tap TAKEOFF or hold ▲ ALT up to arm & fly")
                }

                if (latest.flightState.isAirborne) {
                    val prev = lastTrailPoint
                    val movedEnough = prev == null || GeodeticMath.distanceMeters(
                        prev.latitude, prev.longitude, latest.latitude, latest.longitude
                    ) >= 6.0
                    if (movedEnough && nowMs - lastTrailPublishMs >= 250L) {
                        val pt = latest.position
                        lastTrailPoint = pt
                        lastTrailPublishMs = nowMs
                        _mapTrail.update { (it + pt).takeLast(180) }
                    }
                }

                // Dronelix-style 3D Aerial Ring Course collision check
                if (ui.isRingChallengeActive && ui.aerialRings.isNotEmpty() && latest.flightState.isAirborne) {
                    val ringIdx = ui.activeRingIndex
                    val targetRing = ui.aerialRings.getOrNull(ringIdx)
                    if (targetRing != null) {
                        val hDist = GeodeticMath.distanceMeters(
                            latest.latitude, latest.longitude,
                            targetRing.latitude, targetRing.longitude
                        )
                        val altDiff = abs(latest.altitudeMeters - targetRing.altitudeAgl).toDouble()
                        if (hypot(hDist, altDiff) < 16.5) {
                            val newCombo = ui.ringCombo + 1
                            val bonus = 100 * newCombo
                            val updatedRings = ui.aerialRings.map { r ->
                                if (r.index == ringIdx) r.copy(passed = true) else r
                            }
                            val nextIdx = ringIdx + 1
                            if (nextIdx >= updatedRings.size) {
                                _uiState.update {
                                    it.copy(
                                        aerialRings = buildSlalomRings(latest),
                                        activeRingIndex = 0,
                                        ringScore = it.ringScore + bonus + 250,
                                        ringCombo = newCombo,
                                        lastRingPassEpochMs = nowMs
                                    )
                                }
                                showTransientBanner("Course Clear! +${bonus + 250} · Next Wave Ready!")
                            } else {
                                _uiState.update {
                                    it.copy(
                                        aerialRings = updatedRings,
                                        activeRingIndex = nextIdx,
                                        ringScore = it.ringScore + bonus,
                                        ringCombo = newCombo,
                                        lastRingPassEpochMs = nowMs
                                    )
                                }
                            }
                        }
                    }
                }

                // Checkpoint / house-landing / pickup game system
                updateCheckpointGame(latest, landedThisFrame)

                if (landedThisFrame) {
                    recordCompletedFlightLog(latest)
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
            _mapTrail.value = listOf(current.position)
            _uiState.update {
                it.copy(
                    isMissionPlanningMode = false,
                    isSelectingOfflineArea = false
                )
            }
            _telemetry.value = physicsEngine.startTakeoff(current)
            _hudTelemetry.value = _telemetry.value
            showTransientBanner("Motors Armed · Climbing to 18m AGL")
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

    fun toggleBoost() {
        val next = !_uiState.value.isBoostActive
        _uiState.update { it.copy(isBoostActive = next) }
        _joystickInput.update { it.copy(boostActive = next) }
        showTransientBanner(if (next) "⚡ BOOST ON (1.85x Speed)" else "Boost OFF")
    }

    fun cycleSpeedMode() {
        val modes = FlightSpeedMode.entries
        val next = modes[(modes.indexOf(_uiState.value.settings.speedMode) + 1) % modes.size]
        setSpeedMode(next)
    }

    fun setSpeedMode(mode: FlightSpeedMode) {
        _uiState.update { state ->
            state.copy(
                settings = state.settings.copy(
                    speedMode = mode,
                    maxHorizontalSpeedMs = mode.horizontalSpeedMs,
                    maxVerticalSpeedMs = mode.verticalSpeedMs
                )
            )
        }
        showTransientBanner("Speed Mode: ${mode.label} (${mode.horizontalSpeedMs.toInt()} m/s)")
    }

    fun toggleRingChallenge() {
        val entering = !_uiState.value.isRingChallengeActive
        if (entering) {
            val t = _telemetry.value
            val rings = buildSlalomRings(t)
            _uiState.update {
                it.copy(
                    isRingChallengeActive = true,
                    aerialRings = rings,
                    activeRingIndex = 0,
                    ringScore = 0,
                    ringCombo = 0,
                    lastRingPassEpochMs = 0L,
                    isMissionPlanningMode = false,
                    isSelectingOfflineArea = false
                )
            }
            showTransientBanner("3D Slalom Rings Active · Fly through Cyan Ring #1!")
        } else {
            _uiState.update {
                it.copy(
                    isRingChallengeActive = false,
                    aerialRings = emptyList(),
                    activeRingIndex = 0
                )
            }
            showTransientBanner("3D Rings Closed")
        }
    }

    private fun buildSlalomRings(origin: DroneTelemetry): List<AerialRingGate> {
        val baseYaw = origin.yawDeg.toDouble()
        val list = mutableListOf<AerialRingGate>()
        var curLat = origin.latitude
        var curLng = origin.longitude
        for (i in 0 until 8) {
            val slalomOffsetDeg = if (i % 2 == 0) 14.0 else -14.0
            val segHeading = baseYaw + slalomOffsetDeg
            val rad = Math.toRadians(segHeading)
            val distM = 75.0
            val next = GeodeticMath.offsetByEnuMeters(
                curLat, curLng,
                northMeters = cos(rad) * distM,
                eastMeters = sin(rad) * distM
            )
            curLat = next.latitude
            curLng = next.longitude
            val alt = (24f + (i % 4) * 9f).coerceIn(18f, 60f)
            list.add(
                AerialRingGate(
                    index = i,
                    latitude = curLat,
                    longitude = curLng,
                    altitudeAgl = alt,
                    headingDeg = GeodeticMath.normalizeHeading(segHeading.toFloat())
                )
            )
        }
        return list
    }

    /** Start / stop continuous phone GPS tracking with a foreground service. */
    fun toggleLiveTracking() {
        val app = getApplication<Application>()
        if (liveGps.state.value.isTracking) {
            liveGps.stop()
            runCatching { app.stopService(Intent(app, TrackingForegroundService::class.java)) }
            showTransientBanner("Live GPS बन्द · ड्रोन टेलिमेट्री अलगै रह्यो")
            return
        }
        if (!liveGps.hasLocationPermission()) {
            showTransientBanner("Location अनुमति आवश्यक — Live GPS सुरु गर्न सकिएन")
            return
        }
        liveGps.start()
        if (liveGps.state.value.isTracking) {
            runCatching {
                ContextCompat.startForegroundService(app, Intent(app, TrackingForegroundService::class.java))
            }.onFailure {
                liveGps.stop()
                showTransientBanner("Foreground service सुरु गर्न सकिएन")
            }
            if (liveGps.state.value.isTracking) {
                showTransientBanner("Live GPS सुरु · मोबाइल नीलो मार्कर, ड्रोन टेलिमेट्री अलग")
            }
        }
    }

    fun resetMobileGpsTrack() {
        liveGps.resetTrack()
        viewModelScope.launch(Dispatchers.IO) { runCatching { repository.clearMobileTrackPoints() } }
        showTransientBanner("मोबाइल GPS ट्र्याक खाली गरियो")
    }

    /** Use the most recent device fix as the drone's home point (ground station location). */
    fun setHomeFromMobileGps() {
        val fix = liveGps.state.value.fix
        if (fix == null) {
            showTransientBanner("Device GPS fix अझै छैन — Live GPS सुरु गर्नुहोस्")
            return
        }
        setHomeLocation(fix.latitude, fix.longitude, label = "Mobile GPS home")
        showTransientBanner("Home मोबाइल GPS बाट सेट गरियो · ±${fix.accuracyMeters.toInt()} m")
    }

    /** Start / stop the checkpoint + house-landing + pickup game around the drone's current position. */
    fun toggleCheckpointGame() {
        val entering = !_uiState.value.checkpointGame.isActive
        if (entering) {
            val t = _telemetry.value
            if (!t.flightState.isAirborne) {
                showTransientBanner("उड्नुहोस् पहिले — चेक पोइन्ट खेल हावामा मात्र खेल्न सकिन्छ (Take off first)")
                return
            }
            val checkpoints = buildCheckpointsAround(t)
            val game = _uiState.value.checkpointGame.copy(
                isActive = true,
                checkpoints = checkpoints,
                activeCheckpointIndex = 0
            )
            _uiState.update { it.copy(checkpointGame = game) }
            // Activate the first checkpoint
            val cp = checkpoints.firstOrNull()
            if (cp != null) {
                _uiState.update { it.copy(
                    checkpointGame = it.checkpointGame.copy(
                        checkpoints = it.checkpointGame.checkpoints.mapIndexed { idx, c ->
                            if (idx == 0) c.copy(status = CheckpointStatus.ACTIVE, enteredAtEpochMs = System.currentTimeMillis()) else c
                        },
                        activeCheckpointIndex = 0
                    )
                )}
                showTransientBanner("चेक पोइन्ट खेल सुरु · पहिलो लक्ष्य: ${cp.name} · घरमा ल्यान्ड गर्नुहोस् र सामान संकलन गर्नुहोस्!")
            }
        } else {
            physicsEngine.cancelPrecisionLanding()
            _uiState.update { it.copy(checkpointGame = CheckpointGameState()) }
            showTransientBanner("चेक पोइन्ट खेल बन्द")
        }
    }

    /**
     * The user does not have to fly down manually: as soon as a checkpoint is
     * reached the autopilot aligns over the nearest house and lands there.
     */
    private fun startCheckpointPrecisionLanding(
        checkpoint: Checkpoint,
        latest: DroneTelemetry
    ) {
        val house = checkpoint.houses.minByOrNull { h ->
            GeodeticMath.distanceMeters(
                latest.latitude, latest.longitude, h.latitude, h.longitude
            )
        } ?: return
        val target = PrecisionLandingTarget(
            latitude = house.latitude,
            longitude = house.longitude,
            radiusMeters = 4f,
            approachAltitudeMeters = 12f
        )
        val guided = physicsEngine.startPrecisionLanding(latest, target)
        if (guided === latest) return

        _telemetry.value = guided
        _uiState.update { state ->
            state.copy(
                checkpointGame = state.checkpointGame.copy(
                    isPrecisionLanding = true,
                    precisionLandingHouseId = house.id,
                    checkpoints = state.checkpointGame.checkpoints.mapIndexed { idx, cp ->
                        if (idx == state.checkpointGame.activeCheckpointIndex) {
                            cp.copy(
                                landingTargetHouseId = house.id,
                                precisionLandingActive = true
                            )
                        } else cp
                    }
                )
            )
        }
        showTransientBanner("${checkpoint.name}: ${house.label} माथि स्वतः ल्यान्डिङ सुरु")
    }

    private fun buildCheckpointsAround(origin: DroneTelemetry): List<Checkpoint> {
        val baseYaw = origin.yawDeg.toDouble()
        val list = mutableListOf<Checkpoint>()
        val rng = java.util.Random(4242L) // deterministic, reproducible courses
        var curLat = origin.latitude
        var curLng = origin.longitude
        for (i in 0 until 5) {
            // Each checkpoint ~110-160 m ahead in a slalom pattern
            val offsetDeg = if (i % 2 == 0) 22.0 else -22.0
            val segHeading = baseYaw + offsetDeg
            val rad = Math.toRadians(segHeading)
            val distM = 110.0 + (i * 30.0)
            val next = GeodeticMath.offsetByEnuMeters(
                curLat, curLng,
                northMeters = cos(rad) * distM,
                eastMeters = sin(rad) * distM
            )
            curLat = next.latitude
            curLng = next.longitude

            // 2-3 houses clustered around the checkpoint center
            val houseCount = 2 + (i % 2)
            val houses = mutableListOf<CheckpointHouse>()
            val items = mutableListOf<PickupItem>()
            for (h in 0 until houseCount) {
                val hAngle = (rng.nextDouble() * 2 * PI)
                val hDist = 8.0 + rng.nextDouble() * 14.0
                val hr = Math.toRadians(hAngle)
                val house = GeodeticMath.offsetByEnuMeters(
                    curLat, curLng,
                    northMeters = cos(hr) * hDist,
                    eastMeters = sin(hr) * hDist
                )
                val houseId = "cp${i}_house${h}"
                val hasItem = rng.nextDouble() < 0.7
                houses.add(
                    CheckpointHouse(
                        id = houseId,
                        latitude = house.latitude,
                        longitude = house.longitude,
                        label = "घर ${h + 1}",
                        hasPickup = hasItem,
                        landingBonus = 50
                    )
                )
                if (hasItem) {
                    val type = when (rng.nextInt(3)) {
                        0 -> PickupType.GIFT
                        1 -> PickupType.FRUIT
                        else -> PickupType.ITEM
                    }
                    items.add(
                        PickupItem(
                            id = "${houseId}_${type.name}",
                            type = type,
                            latitude = house.latitude,
                            longitude = house.longitude,
                            label = type.label,
                            collected = false
                        )
                    )
                }
            }
            list.add(
                Checkpoint(
                    id = "checkpoint_$i",
                    latitude = curLat,
                    longitude = curLng,
                    name = "चेक पोइन्ट ${i + 1}",
                    radiusMeters = 110f,
                    status = if (i == 0) CheckpointStatus.ACTIVE else CheckpointStatus.LOCKED,
                    houses = houses,
                    items = items,
                    arrivalBonus = 200 + (i * 50)
                )
            )
        }
        return list
    }

    private fun updateCheckpointGame(latest: DroneTelemetry, justLanded: Boolean) {
        val ui = _uiState.value
        val game = ui.checkpointGame
        if (!game.isActive || game.checkpoints.isEmpty() || !latest.flightState.isAirborne && !justLanded) return

        var updatedGame = game
        // Manual stick input or an RTH override can cancel the guided descent.
        if (game.isPrecisionLanding && !justLanded &&
            latest.flightState != FlightState.LANDING
        ) {
            updatedGame = updatedGame.copy(
                isPrecisionLanding = false,
                precisionLandingHouseId = null,
                checkpoints = updatedGame.checkpoints.map { cp ->
                    if (cp.precisionLandingActive) cp.copy(precisionLandingActive = false) else cp
                }
            )
            _uiState.update { it.copy(checkpointGame = updatedGame) }
        }
        var changed = false

        // --- Pickup collection (fly low over a gift/fruit/item) ---
        val activeCp = updatedGame.activeCheckpoint
        if (activeCp != null) {
            val remaining = activeCp.items.filterNot { it.collected }
            for (item in remaining) {
                val d = GeodeticMath.distanceMeters(
                    latest.latitude, latest.longitude, item.latitude, item.longitude
                )
                // Must be low (near ground/house) to "pick up"
                if (d <= 6.0 && latest.altitudeMeters <= 14f) {
                    val collectedItem = item.copy(collected = true, collectedAtEpochMs = System.currentTimeMillis())
                    val newItems = activeCp.items.map { it2 -> if (it2.id == item.id) collectedItem else it2 }
                    val newCp = activeCp.copy(items = newItems)
                    updatedGame = updatedGame.copy(
                        checkpoints = updatedGame.checkpoints.map { c ->
                            if (c.id == activeCp.id) newCp else c
                        },
                        collectedPickupIds = updatedGame.collectedPickupIds + item.id,
                        score = updatedGame.score + item.type.points,
                        pickupsCollected = updatedGame.pickupsCollected + 1
                    )
                    changed = true
                    showTransientBanner("संग्रह गरियो: ${typeLabel(item.type)} +${item.type.points} punto!")
                }
            }
        }

        // --- Checkpoint entry ---
        val cpIdx = updatedGame.activeCheckpointIndex
        val targetCp = updatedGame.checkpoints.getOrNull(cpIdx)
        if (targetCp != null && targetCp.status == CheckpointStatus.ACTIVE) {
            val d = GeodeticMath.distanceMeters(
                latest.latitude, latest.longitude, targetCp.latitude, targetCp.longitude
            )
            if (d <= targetCp.radiusMeters.toDouble() && !targetCp.isCompleted) {
                // Entered the checkpoint zone: guide the descent to a house immediately.
                if (updatedGame.checkpoints.getOrNull(cpIdx)!!.enteredAtEpochMs == 0L) {
                    val now = System.currentTimeMillis()
                    updatedGame = updatedGame.copy(
                        checkpoints = updatedGame.checkpoints.mapIndexed { idx, c ->
                            if (idx == cpIdx) c.copy(enteredAtEpochMs = now) else c
                        }
                    )
                    changed = true
                    showTransientBanner("चेक पोइन्टमा पुग्यो: ${targetCp.name} · घर ल्यान्डिङ सुरु")
                    startCheckpointPrecisionLanding(targetCp, latest)
                    updatedGame = _uiState.value.checkpointGame
                }
            }
        }

        // --- Landing on a house inside the active checkpoint completes it ---
        if (justLanded && targetCp != null && targetCp.status == CheckpointStatus.ACTIVE) {
            val landingDistance = targetCp.houses.minOfOrNull { house ->
                GeodeticMath.distanceMeters(
                    latest.latitude, latest.longitude, house.latitude, house.longitude
                )
            } ?: Double.MAX_VALUE
            val landedAtCheckpoint = GeodeticMath.distanceMeters(
                latest.latitude, latest.longitude, targetCp.latitude, targetCp.longitude
            ) <= targetCp.radiusMeters.toDouble()
            // Guided landings aim within 4 m of a house. Accept a normal landing
            // anywhere inside the checkpoint too, using the closest house for scoring.
            val landedHouse = if (landingDistance <= 25.0) {
                targetCp.houses.minByOrNull { house ->
                    GeodeticMath.distanceMeters(
                        latest.latitude, latest.longitude, house.latitude, house.longitude
                    )
                }
            } else if (landedAtCheckpoint) {
                targetCp.houses.firstOrNull()
            } else null
            if (landedHouse != null) {
                // Award landing bonus + arrival bonus
                updatedGame = updatedGame.copy(
                    score = updatedGame.score + landedHouse.landingBonus + targetCp.arrivalBonus,
                    landingsCompleted = updatedGame.landingsCompleted + 1,
                    landedHouseId = landedHouse.id,
                    isPrecisionLanding = false,
                    precisionLandingHouseId = null,
                    checkpoints = updatedGame.checkpoints.mapIndexed { idx, c ->
                        if (idx == cpIdx) c.copy(
                            status = CheckpointStatus.COMPLETED,
                            completedAtEpochMs = System.currentTimeMillis(),
                            precisionLandingActive = false
                        ) else c
                    },
                    checkpointsCompleted = updatedGame.checkpointsCompleted + 1
                )
                changed = true

                // Advance to next checkpoint
                val nextIdx = cpIdx + 1
                if (nextIdx < updatedGame.checkpoints.size) {
                    updatedGame = updatedGame.copy(
                        activeCheckpointIndex = nextIdx,
                        checkpoints = updatedGame.checkpoints.mapIndexed { idx, c ->
                            if (idx == nextIdx) c.copy(status = CheckpointStatus.ACTIVE, enteredAtEpochMs = System.currentTimeMillis()) else c
                        }
                    )
                    val nextCp = updatedGame.checkpoints.getOrNull(nextIdx)
                    val msg = "घरमा ल्यान्ड सफल! +${landedHouse.landingBonus + targetCp.arrivalBonus} · अर्को लक्ष्य: ${nextCp?.name ?: "-"}"
                    showTransientBanner(msg)
                } else {
                    // Course complete
                    val finalScore = updatedGame.score
                    updatedGame = updatedGame.copy(isActive = false, activeCheckpointIndex = -1)
                    showTransientBanner("सबै चेक पोइन्ट पुग्यो! खेल सम्पन्न · जम्मा स्कोर: $finalScore")
                }
            }
        }

        if (changed) {
            _uiState.update { it.copy(checkpointGame = updatedGame) }
        }
    }

    private fun showTransientbanner(message: String) {
        showTransientBanner(message)
    }

    private fun typeLabel(t: PickupType): String = when (t) {
        PickupType.GIFT -> "गिफ्ट"
        PickupType.FRUIT -> "फलफूल"
        PickupType.ITEM -> "वस्तु"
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
        _mapTrail.value = emptyList()
        _uiState.update {
            it.copy(
                focusCameraTarget = GeoPoint(latitude, longitude) to it.cameraMode.defaultZoom
            )
        }
        _hudTelemetry.value = _telemetry.value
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
            val modes = CameraFollowMode.entries
            val next = modes[(modes.indexOf(state.cameraMode) + 1) % modes.size]
            state.copy(
                cameraMode = next,
                cameraPitchDeg = next.defaultTilt
            )
        }
        showTransientBanner("Camera: ${_uiState.value.cameraMode.label}")
    }

    fun adjustCameraZoom(delta: Float) {
        _uiState.update { state ->
            state.copy(cameraZoomOffset = (state.cameraZoomOffset + delta).coerceIn(-3.2f, 2.0f))
        }
    }

    fun cycleCameraPitch() {
        val current = _uiState.value.cameraPitchDeg
        val next = when {
            current >= 52f -> 40f
            current >= 32f -> 20f
            else -> 60f
        }
        setCameraPitch(next)
    }

    fun setCameraPitch(pitchDeg: Float) {
        _uiState.update { it.copy(cameraPitchDeg = pitchDeg.coerceIn(0f, 60f)) }
    }

    fun adjustOrbitHeading(deltaDeg: Float) {
        _uiState.update { state ->
            state.copy(
                orbitHeadingOffsetDeg = GeodeticMath.normalizeHeading(state.orbitHeadingOffsetDeg + deltaDeg)
            )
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

    /**
     * One-tap clean online mode: free/open-source OpenFreeMap vector tiles plus
     * a calm 3D camera that follows the live phone/controller GPS fix when available.
     */
    fun activateLive3DMode() {
        _uiState.update { state ->
            state.copy(
                mapStyle = MapStyleMode.MAPLIBRE_TERRAIN_DEM,
                forceOfflineMode = false,
                cameraMode = CameraFollowMode.LIVE_3D,
                cameraPitchDeg = CameraFollowMode.LIVE_3D.defaultTilt,
                cameraZoomOffset = 0f,
                activeSheet = ActiveSheet.NONE
            )
        }
        showTransientBanner("LIVE 3D · OpenFreeMap · free & open-source")
    }

    fun toggleForceOfflineMode() {
        val completedRegions = offlineRegions.value.filter { it.status == "COMPLETED" }
        _uiState.update { state ->
            val nextOffline = !state.forceOfflineMode
            val targetRegion = state.activeOfflineRegion ?: completedRegions.firstOrNull()
            val nextStyle = when {
                nextOffline && targetRegion != null -> {
                    MapStyleMode.entries.firstOrNull { it.styleUrl == targetRegion.styleUrl }
                        ?: state.mapStyle
                }
                nextOffline -> MapStyleMode.OFFLINE_PACKAGE
                state.mapStyle == MapStyleMode.OFFLINE_PACKAGE -> MapStyleMode.MAPLIBRE_TERRAIN_DEM
                else -> state.mapStyle
            }
            state.copy(
                forceOfflineMode = nextOffline,
                activeOfflineRegion = targetRegion ?: state.activeOfflineRegion,
                mapStyle = nextStyle
            )
        }
        val msg = if (_uiState.value.forceOfflineMode) {
            val reg = _uiState.value.activeOfflineRegion
            if (reg != null) "Offline Mode ON · ${reg.name}" else "Offline Mode ON · Local DEM"
        } else {
            "Online Mode · OpenFreeMap Dark 3D"
        }
        showTransientBanner(msg)
    }

    fun clearFocusCameraTarget() {
        _uiState.update { it.copy(focusCameraTarget = null) }
    }

    // --- Place-by-Place Offline Map Region Downloader ---

    fun updatePlaceSearchQuery(query: String) {
        _uiState.update { it.copy(placeSearchQuery = query, placeSearchError = null) }
    }

    fun searchPlacesNow() {
        val query = _uiState.value.placeSearchQuery.trim()
        if (query.length < 2) {
            _uiState.update { it.copy(placeSearchResults = emptyList(), placeSearchError = "Type at least 2 characters") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingPlaces = true, placeSearchError = null) }
            val result = placeSearchService.searchPlaces(query)
            result.onSuccess { hits ->
                _uiState.update {
                    it.copy(
                        isSearchingPlaces = false,
                        placeSearchResults = hits,
                        placeSearchError = if (hits.isEmpty()) "No places found for '$query'" else null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSearchingPlaces = false,
                        placeSearchError = "Search unavailable offline (${err.localizedMessage ?: "network error"})"
                    )
                }
            }
        }
    }

    fun startAreaSelectionOnMap(
        name: String? = null,
        center: GeoPoint? = null,
        radiusKm: Float = 4.0f
    ) {
        val targetCenter = center ?: _telemetry.value.position
        _uiState.update { state ->
            state.copy(
                activeSheet = ActiveSheet.NONE,
                isMissionPlanningMode = false,
                isSelectingOfflineArea = true,
                cameraMode = CameraFollowMode.TOP_DOWN,
                cameraPitchDeg = 0f,
                areaSelectorCenter = targetCenter,
                areaSelectorRadiusKm = radiusKm.coerceIn(1.5f, 12f),
                areaSelectorName = name ?: state.areaSelectorName.ifBlank { "Custom Map Area" },
                focusCameraTarget = targetCenter to 13.4f
            )
        }
    }

    fun updateAreaSelectorCenter(center: GeoPoint) {
        _uiState.update { it.copy(areaSelectorCenter = center) }
    }

    fun updateAreaSelectorRadius(radiusKm: Float) {
        _uiState.update { it.copy(areaSelectorRadiusKm = radiusKm.coerceIn(1.5f, 12f)) }
    }

    fun updateAreaSelectorDetail(detail: OfflineDetailPreset) {
        _uiState.update { it.copy(areaSelectorDetail = detail) }
    }

    fun updateAreaSelectorStyle(style: MapStyleMode) {
        if (style.styleUrl != null) {
            _uiState.update { it.copy(areaSelectorStyle = style) }
        }
    }

    fun updateAreaSelectorName(name: String) {
        _uiState.update { it.copy(areaSelectorName = name) }
    }

    fun cancelAreaSelectionOnMap() {
        _uiState.update {
            it.copy(
                isSelectingOfflineArea = false,
                cameraMode = CameraFollowMode.CHASE_3D,
                cameraPitchDeg = CameraFollowMode.CHASE_3D.defaultTilt
            )
        }
    }

    fun downloadPresetOrPlace(
        name: String,
        box: GeoBoundingBox,
        detail: OfflineDetailPreset,
        style: MapStyleMode
    ) {
        val styleUrl = style.styleUrl ?: MapStyleMode.SATELLITE_HYBRID_3D.styleUrl!!
        viewModelScope.launch {
            val res = offlineRegionRepo.enqueueRegionDownload(
                name = name,
                styleUrl = styleUrl,
                styleLabel = style.label,
                box = box,
                detail = detail
            )
            res.onSuccess {
                showTransientBanner("Downloading '$name' in background...")
            }.onFailure { err ->
                showTransientBanner(err.message ?: "Download limit exceeded")
            }
        }
    }

    fun downloadSelectedMapArea() {
        val state = _uiState.value
        val box = GeoBoundingBox.fromCenterRadiusKm(
            state.areaSelectorCenter.latitude,
            state.areaSelectorCenter.longitude,
            state.areaSelectorRadiusKm.toDouble()
        )
        val style = state.areaSelectorStyle
        val name = state.areaSelectorName.ifBlank {
            "Area %.3f, %.3f".format(box.centerLat, box.centerLng)
        }
        _uiState.update {
            it.copy(
                isSelectingOfflineArea = false,
                cameraMode = CameraFollowMode.CHASE_3D,
                cameraPitchDeg = CameraFollowMode.CHASE_3D.defaultTilt,
                activeSheet = ActiveSheet.OFFLINE_PACKAGES
            )
        }
        downloadPresetOrPlace(name, box, state.areaSelectorDetail, style)
    }

    fun pauseOfflineRegion(regionId: Long) {
        viewModelScope.launch {
            offlineRegionRepo.pauseDownload(regionId)
            showTransientBanner("Download paused")
        }
    }

    fun resumeOfflineRegion(regionId: Long) {
        viewModelScope.launch {
            offlineRegionRepo.resumeDownload(regionId)
            showTransientBanner("Download resumed")
        }
    }

    fun redownloadOfflineRegion(regionId: Long) {
        viewModelScope.launch {
            offlineRegionRepo.redownloadRegion(regionId)
            showTransientBanner("Updating offline area...")
        }
    }

    fun deleteOfflineRegion(regionId: Long) {
        viewModelScope.launch {
            offlineRegionRepo.deleteRegion(regionId)
            _uiState.update { state ->
                if (state.activeOfflineRegion?.id == regionId) state.copy(activeOfflineRegion = null) else state
            }
            showTransientBanner("Deleted offline map region")
        }
    }

    fun flyInOfflineRegion(region: OfflineRegionEntity) {
        val matchingStyle = MapStyleMode.entries.firstOrNull { it.styleUrl == region.styleUrl }
            ?: MapStyleMode.SATELLITE_HYBRID_3D
        _uiState.update {
            it.copy(
                activeOfflineRegion = region,
                activeOfflinePackage = null,
                mapStyle = matchingStyle,
                forceOfflineMode = true,
                activeSheet = ActiveSheet.NONE,
                isSelectingOfflineArea = false,
                cameraMode = CameraFollowMode.CHASE_3D,
                cameraPitchDeg = CameraFollowMode.CHASE_3D.defaultTilt,
                focusCameraTarget = GeoPoint(region.centerLat, region.centerLng) to CameraFollowMode.CHASE_3D.defaultZoom
            )
        }
        setHomeLocation(
            latitude = region.centerLat,
            longitude = region.centerLng,
            moveDroneIfDisarmed = true,
            label = "Flying in Offline Area: ${region.name}"
        )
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
                activeOfflineRegion = null,
                forceOfflineMode = true,
                mapStyle = MapStyleMode.OFFLINE_PACKAGE,
                activeSheet = ActiveSheet.NONE,
                focusCameraTarget = GeoPoint(pkg.centerLat, pkg.centerLng) to 16.2f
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
            val nextCam = if (entering) CameraFollowMode.TOP_DOWN else CameraFollowMode.CHASE_3D
            state.copy(
                isMissionPlanningMode = entering,
                isSelectingOfflineArea = false,
                cameraMode = nextCam,
                cameraPitchDeg = nextCam.defaultTilt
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

        val targetCam = if (executeImmediately) CameraFollowMode.CHASE_3D else CameraFollowMode.TOP_DOWN
        _uiState.update { state ->
            state.copy(
                draftWaypoints = loadedDrafts,
                activeMissionName = missionWithWaypoints.mission.name,
                settings = state.settings.copy(missionFinishAction = finishAction),
                activeSheet = ActiveSheet.NONE,
                isMissionPlanningMode = !executeImmediately,
                cameraMode = targetCam,
                cameraPitchDeg = targetCam.defaultTilt
            )
        }
        recomputeTerrainProfile()

        if (executeImmediately) {
            executeDraftMission()
        } else if (firstWp != null) {
            _uiState.update { it.copy(focusCameraTarget = GeoPoint(firstWp.latitude, firstWp.longitude) to 16.0f) }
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
            _mapTrail.value = listOf(_telemetry.value.position)
        }
        _uiState.update {
            it.copy(
                isMissionPlanningMode = false,
                isSelectingOfflineArea = false,
                cameraMode = CameraFollowMode.CHASE_3D,
                cameraPitchDeg = CameraFollowMode.CHASE_3D.defaultTilt,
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
        bannerClearJob?.cancel()
        _uiState.update { it.copy(statusBannerMessage = message) }
        bannerClearJob = viewModelScope.launch {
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
