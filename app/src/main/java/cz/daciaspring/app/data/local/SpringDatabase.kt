package cz.daciaspring.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AccountEntity::class,
        VehicleEntity::class,
        VehicleSnapshotEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SpringDatabase : RoomDatabase() {
    abstract fun springDao(): SpringDao

    companion object {
        fun build(context: Context): SpringDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SpringDatabase::class.java,
                "spring_control.db"
            ).build()
        }
    }
}
