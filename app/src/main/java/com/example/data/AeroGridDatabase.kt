package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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

        fun getInstance(context: Context): AeroGridDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AeroGridDatabase::class.java,
                    "aerogrid_drone_db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
