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
        VehicleSnapshotEntity::class
    ],
    version = 2,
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

        fun build(context: Context): SpringDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SpringDatabase::class.java,
                "spring_control.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
