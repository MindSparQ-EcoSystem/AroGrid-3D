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

    // Offline Map Packages (PMTiles / MBTiles / Built-in Nepal DEM Packs)
    @Query("SELECT * FROM offline_map_packages ORDER BY isBuiltIn DESC, createdAt DESC")
    fun observeOfflinePackages(): Flow<List<OfflinePackageEntity>>

    @Query("SELECT COUNT(*) FROM offline_map_packages")
    suspend fun getOfflinePackageCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOfflinePackage(pkg: OfflinePackageEntity): Long

    @Query("DELETE FROM offline_map_packages WHERE id = :pkgId")
    suspend fun deleteOfflinePackageById(pkgId: Long)

    @Query("DELETE FROM offline_map_packages WHERE isBuiltIn = 1")
    suspend fun deleteBuiltinDemPackages()

    // Flight Logs
    @Query("SELECT * FROM flight_logs ORDER BY startedAt DESC")
    fun observeFlightLogs(): Flow<List<FlightLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlightLog(log: FlightLogEntity): Long

    @Query("DELETE FROM flight_logs WHERE id = :logId")
    suspend fun deleteFlightLogById(logId: Long)

    // MapLibre Offline Downloaded Regions
    @Query("SELECT * FROM offline_regions ORDER BY createdAt DESC")
    fun observeOfflineRegions(): Flow<List<OfflineRegionEntity>>

    @Query("SELECT * FROM offline_regions WHERE id = :regionId LIMIT 1")
    suspend fun getOfflineRegionById(regionId: Long): OfflineRegionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOfflineRegion(region: OfflineRegionEntity): Long

    @Update
    suspend fun updateOfflineRegion(region: OfflineRegionEntity)

    @Query("DELETE FROM offline_regions WHERE id = :regionId")
    suspend fun deleteOfflineRegionById(regionId: Long)

    // Device GPS track history (local-only)
    @Query("SELECT * FROM mobile_track_points ORDER BY recordedAt DESC")
    fun observeMobileTrackPoints(): Flow<List<MobileTrackPointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMobileTrackPoint(point: MobileTrackPointEntity): Long

    @Query("DELETE FROM mobile_track_points")
    suspend fun clearMobileTrackPoints()

    // Adventure game save (local only, separate from drone simulation)
    @Query("SELECT * FROM adventure_saves WHERE worldId = :worldId LIMIT 1")
    suspend fun getAdventureSave(worldId: String): AdventureSaveEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAdventureSave(save: AdventureSaveEntity)

    @Query("DELETE FROM adventure_saves WHERE worldId = :worldId")
    suspend fun deleteAdventureSave(worldId: String)
}
