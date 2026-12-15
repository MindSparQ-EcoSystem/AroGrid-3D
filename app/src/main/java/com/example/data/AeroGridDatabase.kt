package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MissionEntity::class,
        WaypointEntity::class,
        OfflinePackageEntity::class,
        FlightLogEntity::class,
        OfflineRegionEntity::class,
        MobileTrackPointEntity::class,
        AdventureSaveEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AeroGridDatabase : RoomDatabase() {
    abstract fun droneDao(): DroneDao

    companion object {
        @Volatile
        private var INSTANCE: AeroGridDatabase? = null

        /** v4 -> v5: adds Adventure mode save table. Existing simulation data is preserved. */
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `adventure_saves` (
                        `worldId` TEXT NOT NULL,
                        `seed` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `playerX` REAL NOT NULL,
                        `playerY` REAL NOT NULL,
                        `playerSpeedMps` REAL NOT NULL,
                        `playerHeadingDeg` REAL NOT NULL,
                        `checkpointIndex` INTEGER NOT NULL,
                        `completedCheckpointIdsCsv` TEXT NOT NULL,
                        `completedTaskIdsCsv` TEXT NOT NULL,
                        `collectedIdsCsv` TEXT NOT NULL,
                        `score` INTEGER NOT NULL,
                        `lives` INTEGER NOT NULL,
                        `elapsedMs` INTEGER NOT NULL,
                        `tickCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`worldId`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AeroGridDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AeroGridDatabase::class.java,
                    "aerogrid_drone_db"
                )
                    .addMigrations(MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
