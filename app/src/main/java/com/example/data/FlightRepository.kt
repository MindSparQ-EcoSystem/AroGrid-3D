package com.example.data

import kotlinx.coroutines.flow.Flow

class FlightRepository(private val dao: DroneDao) {

    val missions: Flow<List<MissionWithWaypoints>> = dao.observeMissionsWithWaypoints()
    val offlineRegions: Flow<List<OfflineRegionEntity>> = dao.observeOfflineRegions()
    val flightLogs: Flow<List<FlightLogEntity>> = dao.observeFlightLogs()

    suspend fun seedStarterMissionsIfEmpty() {
        if (dao.getMissionCount() > 0) return

        // Starter Mission 1: Kathmandu Valley Tactical Perimeter (around Tribhuvan / Durbar Marg)
        val ktmMission = MissionEntity(
            name = "Kathmandu Tactical Perimeter",
            defaultSpeedMs = 11f,
            finishAction = "RTH",
            totalDistanceMeters = 920.0
        )
        val ktmWaypoints = listOf(
            WaypointEntity(missionId = 0, orderIndex = 0, latitude = 27.7178, longitude = 85.3245, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2),
            WaypointEntity(missionId = 0, orderIndex = 1, latitude = 27.7194, longitude = 85.3264, altitudeMeters = 50f, speedMs = 12f, hoverSeconds = 2),
            WaypointEntity(missionId = 0, orderIndex = 2, latitude = 27.7186, longitude = 85.3284, altitudeMeters = 60f, speedMs = 12f, hoverSeconds = 3),
            WaypointEntity(missionId = 0, orderIndex = 3, latitude = 27.7165, longitude = 85.3270, altitudeMeters = 40f, speedMs = 10f, hoverSeconds = 2)
        )
        dao.saveMissionWithWaypoints(ktmMission, ktmWaypoints)

        // Starter Mission 2: Rapid Survey Grid
        val surveyMission = MissionEntity(
            name = "3D Elevation Survey Sweep",
            defaultSpeedMs = 12f,
            finishAction = "LAND",
            totalDistanceMeters = 680.0
        )
        val surveyWaypoints = listOf(
            WaypointEntity(missionId = 0, orderIndex = 0, latitude = 27.7182, longitude = 85.3228, altitudeMeters = 45f, speedMs = 12f, hoverSeconds = 1),
            WaypointEntity(missionId = 0, orderIndex = 1, latitude = 27.7196, longitude = 85.3228, altitudeMeters = 45f, speedMs = 12f, hoverSeconds = 1),
            WaypointEntity(missionId = 0, orderIndex = 2, latitude = 27.7196, longitude = 85.3248, altitudeMeters = 55f, speedMs = 12f, hoverSeconds = 1),
            WaypointEntity(missionId = 0, orderIndex = 3, latitude = 27.7182, longitude = 85.3248, altitudeMeters = 35f, speedMs = 10f, hoverSeconds = 2)
        )
        dao.saveMissionWithWaypoints(surveyMission, surveyWaypoints)
    }

    suspend fun saveMission(mission: MissionEntity, waypoints: List<WaypointEntity>): Long {
        return dao.saveMissionWithWaypoints(mission, waypoints)
    }

    suspend fun deleteMission(missionId: Long) {
        dao.deleteMissionById(missionId)
    }

    suspend fun insertOfflineRegion(region: OfflineRegionEntity): Long {
        return dao.insertOfflineRegion(region)
    }

    suspend fun updateOfflineRegion(region: OfflineRegionEntity) {
        dao.updateOfflineRegion(region)
    }

    suspend fun deleteOfflineRegion(regionId: Long) {
        dao.deleteOfflineRegionById(regionId)
    }

    suspend fun insertFlightLog(log: FlightLogEntity): Long {
        return dao.insertFlightLog(log)
    }

    suspend fun deleteFlightLog(logId: Long) {
        dao.deleteFlightLogById(logId)
    }
}
