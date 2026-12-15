package com.example.data

import kotlinx.coroutines.flow.Flow

class FlightRepository(private val dao: DroneDao) {

    val missions: Flow<List<MissionWithWaypoints>> = dao.observeMissionsWithWaypoints()
    val offlinePackages: Flow<List<OfflinePackageEntity>> = dao.observeOfflinePackages()
    val offlineRegions: Flow<List<OfflineRegionEntity>> = dao.observeOfflineRegions()
    val flightLogs: Flow<List<FlightLogEntity>> = dao.observeFlightLogs()
    val mobileTrackPoints: Flow<List<MobileTrackPointEntity>> = dao.observeMobileTrackPoints()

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

        // Built-in Nepal DEM sectors are provided via PlacePresets/NepalSectors without cluttering imported archive packages
        dao.deleteBuiltinDemPackages()
    }

    suspend fun saveMission(mission: MissionEntity, waypoints: List<WaypointEntity>): Long =
        dao.saveMissionWithWaypoints(mission, waypoints)

    suspend fun deleteMission(missionId: Long) = dao.deleteMissionById(missionId)

    suspend fun insertOfflinePackage(pkg: OfflinePackageEntity): Long = dao.insertOfflinePackage(pkg)

    suspend fun deleteOfflinePackage(pkgId: Long) = dao.deleteOfflinePackageById(pkgId)

    suspend fun insertFlightLog(log: FlightLogEntity): Long = dao.insertFlightLog(log)

    suspend fun deleteFlightLog(logId: Long) = dao.deleteFlightLogById(logId)

    suspend fun insertMobileTrackPoint(point: MobileTrackPointEntity) = dao.insertMobileTrackPoint(point)

    suspend fun clearMobileTrackPoints() = dao.clearMobileTrackPoints()

    // Adventure save
    suspend fun getAdventureSave(worldId: String) = dao.getAdventureSave(worldId)
    suspend fun upsertAdventureSave(save: AdventureSaveEntity) = dao.upsertAdventureSave(save)
    suspend fun deleteAdventureSave(worldId: String) = dao.deleteAdventureSave(worldId)
}
