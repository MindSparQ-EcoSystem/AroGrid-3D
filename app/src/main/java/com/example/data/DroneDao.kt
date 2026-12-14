package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DroneDao {

    @Transaction
    @Query("SELECT * FROM flight_missions ORDER BY createdAt DESC")
    fun observeMissionsWithWaypoints(): Flow<List<MissionWithWaypoints>>

    @Query("SELECT COUNT(*) FROM flight_missions")
    suspend fun getMissionCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMission(mission: MissionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaypoints(waypoints: List<WaypointEntity>)

    @Transaction
    suspend fun saveMissionWithWaypoints(
        mission: MissionEntity,
        waypoints: List<WaypointEntity>
    ): Long {
        val missionId = insertMission(mission)
        val linkedWaypoints = waypoints.mapIndexed { index, wp ->
            wp.copy(id = 0, missionId = missionId, orderIndex = index)
        }
        insertWaypoints(linkedWaypoints)
        return missionId
    }

    @Query("DELETE FROM flight_missions WHERE id = :missionId")
    suspend fun deleteMissionById(missionId: Long)

    // Offline Map Regions
    @Query("SELECT * FROM offline_map_regions ORDER BY createdAt DESC")
    fun observeOfflineRegions(): Flow<List<OfflineRegionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOfflineRegion(region: OfflineRegionEntity): Long

    @Update
    suspend fun updateOfflineRegion(region: OfflineRegionEntity)

    @Query("DELETE FROM offline_map_regions WHERE id = :regionId")
    suspend fun deleteOfflineRegionById(regionId: Long)

    // Flight Logs
    @Query("SELECT * FROM flight_logs ORDER BY startedAt DESC")
    fun observeFlightLogs(): Flow<List<FlightLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlightLog(log: FlightLogEntity): Long

    @Query("DELETE FROM flight_logs WHERE id = :logId")
    suspend fun deleteFlightLogById(logId: Long)
}
