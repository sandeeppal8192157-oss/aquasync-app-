package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MotorMode(val label: String) {
    MANUAL("Manual"),
    AUTO("Auto"),
    SCHEDULED("Scheduled");

    companion object {
        fun fromString(value: String): MotorMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: AUTO
    }
}

enum class TankHealth(val label: String) {
    HEALTHY("Healthy"),
    LOW("Low level"),
    CRITICAL("Critical"),
    NEAR_FULL("Near full")
}

enum class ActivityCategory(val label: String) {
    ALL("All"),
    MOTOR("Motor"),
    AUTOMATION("Automation"),
    ALERT("Alerts")
}

@Entity(tableName = "tanks")
data class TankEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sensorDescription: String,
    val percent: Float,
    val capacityLiters: Int,
    val motorName: String,
    val isRunning: Boolean,
    val mode: String,
    val flowRateLpm: Int,
    val dryRunGuardEnabled: Boolean = true,
    val autoCutoffEnabled: Boolean = true,
    val lowCutoffPercent: Int = 25,
    val highCutoffPercent: Int = 90,
    val lastUpdatedSecondsAgo: Int = 12,
    val sortOrder: Int = 0
) {
    val motorMode: MotorMode
        get() = MotorMode.fromString(mode)

    val roundedPercent: Int
        get() = percent.toInt().coerceIn(0, 100)

    val currentVolumeLiters: Int
        get() = ((percent / 100f) * capacityLiters).toInt().coerceIn(0, capacityLiters)

    val health: TankHealth
        get() = when {
            roundedPercent <= 15 -> TankHealth.CRITICAL
            roundedPercent < lowCutoffPercent -> TankHealth.LOW
            roundedPercent >= highCutoffPercent -> TankHealth.NEAR_FULL
            else -> TankHealth.HEALTHY
        }
}

@Entity(tableName = "schedules")
data class PumpScheduleEntity(
    @PrimaryKey val id: String,
    val tankId: String,
    val tankName: String,
    val title: String,
    val timeLabel: String,
    val frequencyLabel: String,
    val durationMinutes: Int,
    val stopAtPercent: Int,
    val isEnabled: Boolean
)

@Entity(tableName = "activity_events")
data class ActivityEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tankId: String,
    val tankName: String,
    val title: String,
    val detail: String,
    val category: String,
    val timestampMillis: Long
)

@Entity(tableName = "daily_usage")
data class DailyUsageEntity(
    @PrimaryKey val dayIndex: Int,
    val dayLabel: String,
    val litersPumped: Int,
    val runtimeMinutes: Int,
    val roofTankLiters: Int,
    val groundSumpLiters: Int
)
