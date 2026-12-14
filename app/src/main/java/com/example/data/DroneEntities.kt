package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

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
