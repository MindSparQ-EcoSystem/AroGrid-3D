package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.data.offline.OfflineDownloadProgress

@Entity(tableName = "flight_missions")
data class MissionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val defaultSpeedMs: Float = 10f,
    val finishAction: String = "RTH",
    val totalDistanceMeters: Double = 0.0
)

@Entity(
    tableName = "mission_waypoints",
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["id"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class WaypointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val missionId: Long,
    val orderIndex: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Float = 35f,
    val speedMs: Float = 10f,
    val hoverSeconds: Int = 2
)

data class MissionWithWaypoints(
    @Embedded val mission: MissionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "missionId"
    )
    val waypoints: List<WaypointEntity>
) {
    val sortedWaypoints: List<WaypointEntity>
        get() = waypoints.sortedBy { it.orderIndex }
}

@Entity(tableName = "offline_map_packages")
data class OfflinePackageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val format: String, // PMTILES, MBTILES, NEPAL_DEM_PACK
    val filePath: String,
    val attribution: String,
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val sizeBytes: Long = 0L,
    val tileCount: Int = 0,
    val integritySha256: String = "",
    val isBuiltIn: Boolean = false,
    val status: String = "VERIFIED",
    val createdAt: Long = System.currentTimeMillis()
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLng: Double get() = (minLng + maxLng) / 2.0
}

@Entity(tableName = "flight_logs")
data class FlightLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val durationSeconds: Int,
    val maxAltitudeMeters: Float,
    val maxSpeedMs: Float,
    val distanceFlownMeters: Double,
    val flightModeSummary: String,
    val startLat: Double,
    val startLng: Double
)

/** Device/controller GPS history — stored on-device only, never synced. */
@Entity(tableName = "mobile_track_points")
data class MobileTrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMsl: Float? = null,
    val speedMs: Float? = null,
    val headingDeg: Float? = null,
    val provider: String,
    val recordedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "offline_regions")
data class OfflineRegionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val maplibreRegionId: Long = -1L,
    val name: String,
    val styleUrl: String,
    val styleLabel: String,
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val completedResources: Long = 0L,
    val requiredResources: Long = 0L,
    val sizeBytes: Long = 0L,
    val demTilesDownloaded: Int = 0,
    val demTilesTotal: Int = 0,
    val status: String = "QUEUED", // QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLng: Double get() = (minLng + maxLng) / 2.0

    val progressFraction: Float
        get() = OfflineDownloadProgress.fraction(
            completedResources = completedResources,
            requiredResources = requiredResources,
            demTilesDownloaded = demTilesDownloaded,
            demTilesTotal = demTilesTotal,
            completed = status == "COMPLETED"
        )

    fun contains(lat: Double, lng: Double): Boolean =
        lat in minLat..maxLat && lng in minLng..maxLng
}

/** Adventure-mode save (separate from drone simulation logs/missions). */
@Entity(tableName = "adventure_saves")
data class AdventureSaveEntity(
    @PrimaryKey val worldId: String,
    val seed: Long,
    val status: String,
    val playerX: Float,
    val playerY: Float,
    val playerSpeedMps: Float,
    val playerHeadingDeg: Float,
    val checkpointIndex: Int,
    val completedCheckpointIdsCsv: String,
    val completedTaskIdsCsv: String,
    val collectedIdsCsv: String,
    val score: Int,
    val lives: Int,
    val elapsedMs: Long,
    val tickCount: Long,
    val updatedAt: Long = System.currentTimeMillis()
)
