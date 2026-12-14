package com.example.data.repository

import com.example.data.local.AquaPulseDao
import com.example.data.model.ActivityCategory
import com.example.data.model.ActivityEventEntity
import com.example.data.model.DailyUsageEntity
import com.example.data.model.MotorMode
import com.example.data.model.PumpScheduleEntity
import com.example.data.model.TankEntity
import kotlinx.coroutines.flow.Flow

class AquaPulseRepository(private val dao: AquaPulseDao) {

    val tanks: Flow<List<TankEntity>> = dao.observeTanks()
    val schedules: Flow<List<PumpScheduleEntity>> = dao.observeSchedules()
    val activityEvents: Flow<List<ActivityEventEntity>> = dao.observeActivityEvents()
    val dailyUsage: Flow<List<DailyUsageEntity>> = dao.observeDailyUsage()

    suspend fun ensureSeeded() {
        if (dao.getTankCount() > 0) return

        val initialTanks = listOf(
            TankEntity(
                id = "roof-tank-1",
                name = "Roof Tank 1",
                sensorDescription = "Ultrasonic sensor · Updated 12s ago",
                percent = 68f,
                capacityLiters = 2000,
                motorName = "Submersible Pump A",
                isRunning = false,
                mode = MotorMode.AUTO.name,
                flowRateLpm = 24,
                dryRunGuardEnabled = true,
                autoCutoffEnabled = true,
                lowCutoffPercent = 25,
                highCutoffPercent = 90,
                lastUpdatedSecondsAgo = 12,
                sortOrder = 0
            ),
            TankEntity(
                id = "ground-sump",
                name = "Ground Sump",
                sensorDescription = "Float & pressure · Updated 8s ago",
                percent = 84f,
                capacityLiters = 5000,
                motorName = "Booster Pump B",
                isRunning = false,
                mode = MotorMode.SCHEDULED.name,
                flowRateLpm = 32,
                dryRunGuardEnabled = true,
                autoCutoffEnabled = true,
                lowCutoffPercent = 25,
                highCutoffPercent = 90,
                lastUpdatedSecondsAgo = 8,
                sortOrder = 1
            )
        )
        dao.insertTanks(initialTanks)

        val initialSchedules = listOf(
            PumpScheduleEntity(
                id = "morning-fill",
                tankId = "roof-tank-1",
                tankName = "Roof Tank 1",
                title = "Morning fill",
                timeLabel = "06:30",
                frequencyLabel = "Daily",
                durationMinutes = 25,
                stopAtPercent = 90,
                isEnabled = true
            ),
            PumpScheduleEntity(
                id = "evening-topup",
                tankId = "ground-sump",
                tankName = "Ground Sump",
                title = "Evening top-up",
                timeLabel = "19:00",
                frequencyLabel = "Mon–Sat",
                durationMinutes = 20,
                stopAtPercent = 85,
                isEnabled = false
            )
        )
        dao.insertSchedules(initialSchedules)

        val now = System.currentTimeMillis()
        val initialEvents = listOf(
            ActivityEventEntity(
                tankId = "roof-tank-1",
                tankName = "Roof Tank 1",
                title = "Morning fill completed",
                detail = "Submersible Pump A stopped automatically at 90% cutoff",
                category = ActivityCategory.AUTOMATION.name,
                timestampMillis = now - 22 * 60 * 1000L
            ),
            ActivityEventEntity(
                tankId = "ground-sump",
                tankName = "Ground Sump",
                title = "Dry-run guard verified",
                detail = "Flow sensor confirmed positive intake pressure on Booster Pump B",
                category = ActivityCategory.ALERT.name,
                timestampMillis = now - 75 * 60 * 1000L
            ),
            ActivityEventEntity(
                tankId = "roof-tank-1",
                tankName = "Roof Tank 1",
                title = "Manual cycle ended",
                detail = "Pumped 480 L in 20 min · Ultrasonic delta +24%",
                category = ActivityCategory.MOTOR.name,
                timestampMillis = now - 4 * 60 * 60 * 1000L
            ),
            ActivityEventEntity(
                tankId = "ground-sump",
                tankName = "Ground Sump",
                title = "ESP32 Node synchronized",
                detail = "Telemetry heartbeat & firmware v2.4.1 nominal",
                category = ActivityCategory.AUTOMATION.name,
                timestampMillis = now - 8 * 60 * 60 * 1000L
            )
        )
        dao.insertActivityEvents(initialEvents)

        val initialUsage = listOf(
            DailyUsageEntity(0, "Mon", 1120, 44, 620, 500),
            DailyUsageEntity(1, "Tue", 1340, 52, 740, 600),
            DailyUsageEntity(2, "Wed", 980, 38, 520, 460),
            DailyUsageEntity(3, "Thu", 1480, 58, 860, 620),
            DailyUsageEntity(4, "Fri", 1210, 47, 680, 530),
            DailyUsageEntity(5, "Sat", 1590, 61, 910, 680),
            DailyUsageEntity(6, "Sun", 1180, 42, 660, 520)
        )
        dao.insertDailyUsage(initialUsage)
    }

    suspend fun getTankById(id: String): TankEntity? = dao.getTankById(id)

    suspend fun updateTank(tank: TankEntity) = dao.updateTank(tank)

    suspend fun addTank(tank: TankEntity) = dao.insertTank(tank)

    suspend fun updateSchedule(schedule: PumpScheduleEntity) = dao.updateSchedule(schedule)

    suspend fun addSchedule(schedule: PumpScheduleEntity) = dao.insertSchedule(schedule)

    suspend fun deleteSchedule(scheduleId: String) = dao.deleteScheduleById(scheduleId)

    suspend fun logEvent(
        tankId: String,
        tankName: String,
        title: String,
        detail: String,
        category: ActivityCategory
    ) {
        dao.insertActivityEvent(
            ActivityEventEntity(
                tankId = tankId,
                tankName = tankName,
                title = title,
                detail = detail,
                category = category.name,
                timestampMillis = System.currentTimeMillis()
            )
        )
    }
}
