package com.example.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdventureMigrationTest {

    private fun openLegacyDatabase(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name("adventure_migration_${System.nanoTime()}")
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    @Test
    fun `migration 4 to 5 keeps legacy rows and creates adventure save table`() {
        val db = openLegacyDatabase()
        db.execSQL("CREATE TABLE `flight_missions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)")
        db.execSQL("INSERT INTO `flight_missions` (`name`) VALUES ('legacy-mission')")

        AeroGridDatabase.MIGRATION_4_5.migrate(db)

        db.query("SELECT `name` FROM `flight_missions`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy-mission", cursor.getString(0))
        }

        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(`adventure_saves`)").use { cursor ->
            while (cursor.moveToNext()) columns += cursor.getString(1)
        }
        listOf(
            "worldId", "seed", "status", "playerX", "playerY", "playerSpeedMps",
            "playerHeadingDeg", "checkpointIndex", "completedCheckpointIdsCsv",
            "completedTaskIdsCsv", "collectedIdsCsv", "score", "lives", "elapsedMs",
            "tickCount", "updatedAt"
        ).forEach { assertTrue("Missing column $it", columns.contains(it)) }

        db.execSQL(
            """
            INSERT INTO `adventure_saves` (
                `worldId`, `seed`, `status`, `playerX`, `playerY`, `playerSpeedMps`,
                `playerHeadingDeg`, `checkpointIndex`, `completedCheckpointIdsCsv`,
                `completedTaskIdsCsv`, `collectedIdsCsv`, `score`, `lives`, `elapsedMs`,
                `tickCount`, `updatedAt`
            ) VALUES ('training_valley', 7, 'PAUSED', 1, 2, 3, 90, 1, '', '', '', 100, 3, 16, 1, 1)
            """.trimIndent()
        )
        db.query("SELECT `score` FROM `adventure_saves` WHERE `worldId` = 'training_valley'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(100, cursor.getInt(0))
        }
    }

    @Test
    fun `migration 4 to 5 is safe to reapply`() {
        val db = openLegacyDatabase()
        AeroGridDatabase.MIGRATION_4_5.migrate(db)
        AeroGridDatabase.MIGRATION_4_5.migrate(db)

        db.query("SELECT COUNT(*) FROM `sqlite_master` WHERE `type` = 'table' AND `name` = 'adventure_saves'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
    }
}
