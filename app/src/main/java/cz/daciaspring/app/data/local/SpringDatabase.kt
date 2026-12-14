package cz.daciaspring.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        VehicleEntity::class,
        VehicleSnapshotEntity::class,
        VehicleHistoryPointEntity::class,
        ScheduleProfileEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class SpringDatabase : RoomDatabase() {
    abstract fun springDao(): SpringDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicle_snapshots ADD COLUMN evSettingsJson TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vehicle_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `vin` TEXT NOT NULL,
                        `recordedAtEpochMs` INTEGER NOT NULL,
                        `batteryLevel` INTEGER,
                        `batteryAutonomyKm` INTEGER,
                        `totalMileageKm` REAL,
                        `estimatedFullRangeKm` INTEGER,
                        FOREIGN KEY(`vin`) REFERENCES `vehicles`(`vin`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vehicle_history_vin_recordedAtEpochMs` ON `vehicle_history` (`vin`, `recordedAtEpochMs`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `schedule_profiles` (
                        `id` TEXT PRIMARY KEY NOT NULL,
                        `name` TEXT NOT NULL,
                        `chargeModeRq` TEXT NOT NULL,
                        `chargeTimeStart` TEXT NOT NULL,
                        `chargeDuration` INTEGER NOT NULL,
                        `programsJson` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): SpringDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SpringDatabase::class.java,
                "spring_control.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}
