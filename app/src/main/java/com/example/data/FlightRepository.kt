package com.example.data

import kotlinx.coroutines.flow.Flow

class FlightRepository(private val dao: DroneDao) {

    val missions: Flow<List<MissionWithWaypoints>> = dao.observeMissionsWithWaypoints()
    val offlinePackages: Flow<List<OfflinePackageEntity>> = dao.observeOfflinePackages()
    val flightLogs: Flow<List<FlightLogEntity>> = dao.observeFlightLogs()

    suspend fun seedStarterDataIfEmpty() {
        if (dao.getMissionCount() == 0) {
            // Mission 1: Butwal Tinau Gorge & Chure Foothill Survey (Tests terrain-following climb!)
            dao.saveMissionWithWaypoints(
                mission = MissionEntity(
                    name = "Butwal Chure Ridge Survey",
                    defaultSpeedMs = 11f,
                    finishAction = "RTH",
                    totalDistanceMeters = 1040.0
                ),
                waypoints = listOf(
                    WaypointEntity(missionId = 0, orderIndex = 0, latitude = 27.7024, longitude = 83.4495, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 1, latitude = 27.7052, longitude = 83.4518, altitudeMeters = 45f, speedMs = 11f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 2, latitude = 27.7044, longitude = 83.4552, altitudeMeters = 55f, speedMs = 12f, hoverSeconds = 3),
                    WaypointEntity(missionId = 0, orderIndex = 3, latitude = 27.7010, longitude = 83.4526, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2)
                )
            )

            // Mission 2: Dang Valley (Ghorahi) Corridor Patrol
            dao.saveMissionWithWaypoints(
                mission = MissionEntity(
                    name = "Dang Valley Terrain Patrol",
                    defaultSpeedMs = 12f,
                    finishAction = "RTH",
                    totalDistanceMeters = 980.0
                ),
                waypoints = listOf(
                    WaypointEntity(missionId = 0, orderIndex = 0, latitude = 28.0436, longitude = 82.4892, altitudeMeters = 40f, speedMs = 12f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 1, latitude = 28.0462, longitude = 82.4915, altitudeMeters = 50f, speedMs = 12f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 2, latitude = 28.0445, longitude = 82.4946, altitudeMeters = 45f, speedMs = 11f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 3, latitude = 28.0415, longitude = 82.4910, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2)
                )
            )

            // Mission 3: Kathmandu Tactical Perimeter
            dao.saveMissionWithWaypoints(
                mission = MissionEntity(
                    name = "Kathmandu Tactical Perimeter",
                    defaultSpeedMs = 11f,
                    finishAction = "RTH",
                    totalDistanceMeters = 920.0
                ),
                waypoints = listOf(
                    WaypointEntity(missionId = 0, orderIndex = 0, latitude = 27.7178, longitude = 85.3245, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 1, latitude = 27.7194, longitude = 85.3264, altitudeMeters = 50f, speedMs = 12f, hoverSeconds = 2),
                    WaypointEntity(missionId = 0, orderIndex = 2, latitude = 27.7186, longitude = 85.3284, altitudeMeters = 60f, speedMs = 12f, hoverSeconds = 3),
                    WaypointEntity(missionId = 0, orderIndex = 3, latitude = 27.7165, longitude = 85.3270, altitudeMeters = 40f, speedMs = 10f, hoverSeconds = 2)
                )
            )
        }

        if (dao.getOfflinePackageCount() == 0) {
            // Built-in Offline Nepal Regional DEM & Topo Packs (zero network, ready for Butwal, Dang & Kathmandu offline tests)
            dao.insertOfflinePackage(
                OfflinePackageEntity(
                    name = "Butwal & Palpa Chure (Built-in DEM)",
                    format = OfflinePackageFormat.NEPAL_DEM_PACK.id,
                    filePath = "builtin://butwal_palpa",
                    attribution = "© OpenStreetMap · Copernicus GLO-30 Calibrated DEM",
                    minLat = 27.64, maxLat = 27.78, minLng = 83.38, maxLng = 83.52,
                    minZoom = 11, maxZoom = 17,
                    sizeBytes = 420_000L,
                    tileCount = 0,
                    integritySha256 = "BUILTIN-BTW-DEM",
                    isBuiltIn = true,
                    status = "READY OFFLINE"
                )
            )
            dao.insertOfflinePackage(
                OfflinePackageEntity(
                    name = "Dang Valley & Siwalik (Built-in DEM)",
                    format = OfflinePackageFormat.NEPAL_DEM_PACK.id,
                    filePath = "builtin://dang_valley",
                    attribution = "© OpenStreetMap · Copernicus GLO-30 Calibrated DEM",
                    minLat = 27.96, maxLat = 28.14, minLng = 82.38, maxLng = 82.58,
                    minZoom = 11, maxZoom = 17,
                    sizeBytes = 460_000L,
                    tileCount = 0,
                    integritySha256 = "BUILTIN-DNG-DEM",
                    isBuiltIn = true,
                    status = "READY OFFLINE"
                )
            )
            dao.insertOfflinePackage(
                OfflinePackageEntity(
                    name = "Kathmandu Valley Basin (Built-in DEM)",
                    format = OfflinePackageFormat.NEPAL_DEM_PACK.id,
                    filePath = "builtin://kathmandu_valley",
                    attribution = "© OpenStreetMap · Copernicus GLO-30 Calibrated DEM",
                    minLat = 27.64, maxLat = 27.79, minLng = 85.24, maxLng = 85.42,
                    minZoom = 11, maxZoom = 17,
                    sizeBytes = 510_000L,
                    tileCount = 0,
                    integritySha256 = "BUILTIN-KTM-DEM",
                    isBuiltIn = true,
                    status = "READY OFFLINE"
                )
            )
        }
    }

    suspend fun saveMission(mission: MissionEntity, waypoints: List<WaypointEntity>): Long =
        dao.saveMissionWithWaypoints(mission, waypoints)

    suspend fun deleteMission(missionId: Long) = dao.deleteMissionById(missionId)

    suspend fun insertOfflinePackage(pkg: OfflinePackageEntity): Long = dao.insertOfflinePackage(pkg)

    suspend fun deleteOfflinePackage(pkgId: Long) = dao.deleteOfflinePackageById(pkgId)

    suspend fun insertFlightLog(log: FlightLogEntity): Long = dao.insertFlightLog(log)

    suspend fun deleteFlightLog(logId: Long) = dao.deleteFlightLogById(logId)
}
