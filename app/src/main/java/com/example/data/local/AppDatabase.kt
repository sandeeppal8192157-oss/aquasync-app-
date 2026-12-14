package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.ActivityEventEntity
import com.example.data.model.DailyUsageEntity
import com.example.data.model.PumpScheduleEntity
import com.example.data.model.TankEntity

@Database(
    entities = [
        TankEntity::class,
        PumpScheduleEntity::class,
        ActivityEventEntity::class,
        DailyUsageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun aquaPulseDao(): AquaPulseDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aquapulse_db"
                ).build().also { instance = it }
            }
        }
    }
}
