package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.ActivityEventEntity
import com.example.data.model.DailyUsageEntity
import com.example.data.model.PumpScheduleEntity
import com.example.data.model.TankEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AquaPulseDao {
    @Query("SELECT * FROM tanks ORDER BY sortOrder ASC")
    fun observeTanks(): Flow<List<TankEntity>>

    @Query("SELECT COUNT(*) FROM tanks")
    suspend fun getTankCount(): Int

    @Query("SELECT * FROM tanks WHERE id = :tankId LIMIT 1")
    suspend fun getTankById(tankId: String): TankEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTanks(tanks: List<TankEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTank(tank: TankEntity)

    @Update
    suspend fun updateTank(tank: TankEntity)

    @Query("SELECT * FROM schedules ORDER BY timeLabel ASC")
    fun observeSchedules(): Flow<List<PumpScheduleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedules(schedules: List<PumpScheduleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(schedule: PumpScheduleEntity)

    @Update
    suspend fun updateSchedule(schedule: PumpScheduleEntity)

    @Query("DELETE FROM schedules WHERE id = :scheduleId")
    suspend fun deleteScheduleById(scheduleId: String)

    @Query("SELECT * FROM activity_events ORDER BY timestampMillis DESC LIMIT 60")
    fun observeActivityEvents(): Flow<List<ActivityEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertActivityEvent(event: ActivityEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertActivityEvents(events: List<ActivityEventEntity>)

    @Query("SELECT * FROM daily_usage ORDER BY dayIndex ASC")
    fun observeDailyUsage(): Flow<List<DailyUsageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyUsage(items: List<DailyUsageEntity>)
}
