package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.model.ActivityCategory
import com.example.data.model.ActivityEventEntity
import com.example.data.model.DailyUsageEntity
import com.example.data.model.MotorMode
import com.example.data.model.PumpScheduleEntity
import com.example.data.model.TankEntity
import com.example.data.remote.Esp32ApiClient
import com.example.data.remote.Esp32CallResult
import com.example.data.remote.Esp32ConfigStore
import com.example.data.remote.Esp32ConnectionConfig
import com.example.data.remote.Esp32ConnectionStatus
import com.example.data.remote.Esp32NodeTelemetry
import com.example.data.repository.AquaPulseRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AnalyticsPeriod(val label: String, val multiplier: Float) {
    TODAY("Today", 0.18f),
    WEEK("7 Days", 1f),
    MONTH("30 Days", 4.1f)
}

data class Esp32RuntimeState(
    val config: Esp32ConnectionConfig = Esp32ConnectionConfig(),
    val status: Esp32ConnectionStatus = Esp32ConnectionStatus.NOT_CONFIGURED,
    val telemetry: Esp32NodeTelemetry? = null,
    val lastError: String? = null,
    val isCommandInFlight: Boolean = false,
    val commandFeedback: String? = null
)

data class AquaPulseUiState(
    val tanks: List<TankEntity> = emptyList(),
    val activeTankId: String = "roof-tank-1",
    val schedules: List<PumpScheduleEntity> = emptyList(),
    val activityEvents: List<ActivityEventEntity> = emptyList(),
    val dailyUsage: List<DailyUsageEntity> = emptyList(),
    val selectedActivityCategory: ActivityCategory = ActivityCategory.ALL,
    val selectedAnalyticsPeriod: AnalyticsPeriod = AnalyticsPeriod.WEEK,
    val isAddTankSheetOpen: Boolean = false,
    val isAddScheduleSheetOpen: Boolean = false,
    val isCutoffConfigSheetOpen: Boolean = false,
    val isEsp32SheetOpen: Boolean = false,
    val esp32: Esp32RuntimeState = Esp32RuntimeState()
) {
    val activeTank: TankEntity?
        get() = tanks.firstOrNull { it.id == activeTankId } ?: tanks.firstOrNull()

    val activeSchedulesForTank: List<PumpScheduleEntity>
        get() {
            val tankId = activeTank?.id ?: return emptyList()
            val tankSchedules = schedules.filter { it.tankId == tankId }
            return tankSchedules.ifEmpty { schedules.take(1) }
        }

    val filteredActivityEvents: List<ActivityEventEntity>
        get() = when (selectedActivityCategory) {
            ActivityCategory.ALL -> activityEvents
            else -> activityEvents.filter { it.category == selectedActivityCategory.name }
        }

    val isEsp32Linked: Boolean
        get() = esp32.config.enabled && esp32.config.endpointUrl.isNotBlank()
}

class AquaPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AquaPulseRepository(
        AppDatabase.getInstance(application).aquaPulseDao()
    )
    private val esp32ConfigStore = Esp32ConfigStore(application)
    private val esp32Client = Esp32ApiClient()

    private val activeTankId = MutableStateFlow("roof-tank-1")
    private val selectedActivityCategory = MutableStateFlow(ActivityCategory.ALL)
    private val selectedAnalyticsPeriod = MutableStateFlow(AnalyticsPeriod.WEEK)
    private val isAddTankSheetOpen = MutableStateFlow(false)
    private val isAddScheduleSheetOpen = MutableStateFlow(false)
    private val isCutoffConfigSheetOpen = MutableStateFlow(false)
    private val isEsp32SheetOpen = MutableStateFlow(false)

    private val esp32Status = MutableStateFlow(Esp32ConnectionStatus.NOT_CONFIGURED)
    private val esp32Telemetry = MutableStateFlow<Esp32NodeTelemetry?>(null)
    private val esp32LastError = MutableStateFlow<String?>(null)
    private val isCommandInFlight = MutableStateFlow(false)
    private val commandFeedback = MutableStateFlow<String?>(null)

    private val esp32MetaFlow = combine(
        esp32Status,
        esp32Telemetry,
        esp32LastError
    ) { status, telemetry, error ->
        Triple(status, telemetry, error)
    }

    private val esp32CommandFlow = combine(
        isCommandInFlight,
        commandFeedback
    ) { inFlight, feedback ->
        Pair(inFlight, feedback)
    }

    private val esp32RuntimeFlow = combine(
        esp32ConfigStore.config,
        esp32MetaFlow,
        esp32CommandFlow
    ) { config, meta, cmd ->
        Esp32RuntimeState(
            config = config,
            status = meta.first,
            telemetry = meta.second,
            lastError = meta.third,
            isCommandInFlight = cmd.first,
            commandFeedback = cmd.second
        )
    }

    private val uiSelectionFlow = combine(
        activeTankId,
        selectedActivityCategory,
        selectedAnalyticsPeriod
    ) { tankId, category, period ->
        Triple(tankId, category, period)
    }

    private val uiSheetsFlow = combine(
        isAddTankSheetOpen,
        isAddScheduleSheetOpen,
        isCutoffConfigSheetOpen,
        isEsp32SheetOpen
    ) { addTankOpen, addScheduleOpen, cutoffConfigOpen, esp32Open ->
        SheetFlags(addTankOpen, addScheduleOpen, cutoffConfigOpen, esp32Open)
    }

    private val uiControlsFlow = combine(
        uiSelectionFlow,
        uiSheetsFlow,
        esp32RuntimeFlow
    ) { selection, sheets, esp32Runtime ->
        UiControls(
            activeTankId = selection.first,
            selectedCategory = selection.second,
            selectedPeriod = selection.third,
            sheets = sheets,
            esp32 = esp32Runtime
        )
    }

    val uiState: StateFlow<AquaPulseUiState> = combine(
        repository.tanks,
        repository.schedules,
        repository.activityEvents,
        repository.dailyUsage,
        uiControlsFlow
    ) { tanks, schedules, events, usage, controls ->
        val resolvedActiveId = if (tanks.any { it.id == controls.activeTankId }) {
            controls.activeTankId
        } else {
            tanks.firstOrNull()?.id ?: controls.activeTankId
        }
        AquaPulseUiState(
            tanks = tanks,
            activeTankId = resolvedActiveId,
            schedules = schedules,
            activityEvents = events,
            dailyUsage = usage,
            selectedActivityCategory = controls.selectedCategory,
            selectedAnalyticsPeriod = controls.selectedPeriod,
            isAddTankSheetOpen = controls.sheets.addTankOpen,
            isAddScheduleSheetOpen = controls.sheets.addScheduleOpen,
            isCutoffConfigSheetOpen = controls.sheets.cutoffConfigOpen,
            isEsp32SheetOpen = controls.sheets.esp32Open,
            esp32 = controls.esp32
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AquaPulseUiState()
    )

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            val savedConfig = esp32ConfigStore.config.first()
            if (savedConfig.enabled && savedConfig.endpointUrl.isNotBlank()) {
                syncFromEsp32Internal(savedConfig, silent = true)
            }
        }
        startEsp32PollingLoop()
        startLocalPreviewTicker()
    }

    private fun startEsp32PollingLoop() {
        viewModelScope.launch {
            while (isActive) {
                val config = uiState.value.esp32.config
                if (config.enabled && config.endpointUrl.isNotBlank()) {
                    delay(config.pollIntervalSeconds.coerceIn(3, 60) * 1000L)
                    val latestConfig = uiState.value.esp32.config
                    if (latestConfig.enabled && latestConfig.endpointUrl.isNotBlank()) {
                        syncFromEsp32Internal(latestConfig, silent = true)
                    }
                } else {
                    delay(1500L)
                }
            }
        }
    }

    private fun startLocalPreviewTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                // Only run local preview simulation when not linked to real ESP32 hardware
                if (uiState.value.isEsp32Linked) continue

                val currentTanks = uiState.value.tanks
                for (tank in currentTanks) {
                    if (tank.isRunning) {
                        val nextPercent = (tank.percent + 0.45f).coerceAtMost(100f)
                        val hitHighCutoff = tank.autoCutoffEnabled && nextPercent >= tank.highCutoffPercent
                        val hitMax = nextPercent >= 100f
                        val shouldStop = hitHighCutoff || hitMax

                        val updatedTank = tank.copy(
                            percent = if (hitHighCutoff) tank.highCutoffPercent.toFloat() else nextPercent,
                            isRunning = !shouldStop,
                            sensorDescription = buildSensorSubtitle(tank.sensorDescription, 0),
                            lastUpdatedSecondsAgo = 0
                        )
                        repository.updateTank(updatedTank)

                        if (hitHighCutoff) {
                            repository.logEvent(
                                tankId = tank.id,
                                tankName = tank.name,
                                title = "Auto-cutoff stopped ${tank.motorName}",
                                detail = "Reached ${tank.highCutoffPercent}% upper threshold",
                                category = ActivityCategory.AUTOMATION
                            )
                        } else if (hitMax) {
                            repository.logEvent(
                                tankId = tank.id,
                                tankName = tank.name,
                                title = "Tank full protection",
                                detail = "${tank.motorName} stopped at 100% capacity",
                                category = ActivityCategory.ALERT
                            )
                        }
                    }
                }
            }
        }
    }

    fun validateEsp32Url(url: String): String? = esp32Client.validateEndpointUrl(url)

    fun connectToEsp32(
        endpointUrl: String,
        deviceId: String,
        authToken: String,
        pollIntervalSeconds: Int
    ) {
        val validationError = esp32Client.validateEndpointUrl(endpointUrl)
        if (validationError != null) {
            esp32LastError.value = validationError
            esp32Status.value = Esp32ConnectionStatus.ERROR
            return
        }

        val candidate = Esp32ConnectionConfig(
            endpointUrl = endpointUrl.trim(),
            deviceId = deviceId.trim().ifEmpty { "esp32-tank-01" },
            authToken = authToken.trim(),
            pollIntervalSeconds = pollIntervalSeconds.coerceIn(3, 60),
            enabled = true
        )

        viewModelScope.launch {
            esp32Status.value = Esp32ConnectionStatus.CONNECTING
            esp32LastError.value = null
            when (val result = esp32Client.fetchStatus(candidate)) {
                is Esp32CallResult.Success -> {
                    esp32ConfigStore.saveConfig(candidate)
                    esp32Status.value = Esp32ConnectionStatus.CONNECTED
                    esp32Telemetry.value = result.data
                    esp32LastError.value = null
                    applyRemoteTelemetry(result.data)
                    commandFeedback.value = "Connected to ESP32 (${result.latencyMs}ms)"
                    repository.logEvent(
                        tankId = uiState.value.activeTankId,
                        tankName = uiState.value.activeTank?.name ?: "ESP32 Node",
                        title = "ESP32 connected over Internet",
                        detail = "${candidate.hostDisplay} responded in ${result.latencyMs}ms",
                        category = ActivityCategory.AUTOMATION
                    )
                }
                is Esp32CallResult.Failure -> {
                    esp32ConfigStore.saveConfig(candidate.copy(enabled = false))
                    esp32Status.value = Esp32ConnectionStatus.ERROR
                    esp32LastError.value = result.message
                    repository.logEvent(
                        tankId = uiState.value.activeTankId,
                        tankName = "ESP32 Node",
                        title = "ESP32 connection failed",
                        detail = result.message,
                        category = ActivityCategory.ALERT
                    )
                }
            }
        }
    }

    fun syncEsp32Now() {
        val config = uiState.value.esp32.config
        if (config.endpointUrl.isBlank()) {
            isEsp32SheetOpen.value = true
            return
        }
        viewModelScope.launch {
            syncFromEsp32Internal(config, silent = false)
        }
    }

    fun disconnectEsp32() {
        viewModelScope.launch {
            esp32ConfigStore.setEnabled(false)
            esp32Status.value = Esp32ConnectionStatus.NOT_CONFIGURED
            esp32Telemetry.value = null
            esp32LastError.value = null
            commandFeedback.value = "Disconnected from ESP32 · Local preview active"
            repository.logEvent(
                tankId = uiState.value.activeTankId,
                tankName = "ESP32 Node",
                title = "ESP32 link disconnected",
                detail = "Switched back to local control mode",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun dismissCommandFeedback() {
        commandFeedback.value = null
    }

    private suspend fun syncFromEsp32Internal(config: Esp32ConnectionConfig, silent: Boolean) {
        if (!silent) {
            esp32Status.value = Esp32ConnectionStatus.CONNECTING
        }
        when (val result = esp32Client.fetchStatus(config)) {
            is Esp32CallResult.Success -> {
                esp32Status.value = Esp32ConnectionStatus.CONNECTED
                esp32Telemetry.value = result.data
                esp32LastError.value = null
                applyRemoteTelemetry(result.data)
                if (!silent) {
                    commandFeedback.value = "Synced live telemetry (${result.latencyMs}ms)"
                }
            }
            is Esp32CallResult.Failure -> {
                esp32Status.value = Esp32ConnectionStatus.ERROR
                esp32LastError.value = result.message
                if (!silent) {
                    commandFeedback.value = result.message
                }
            }
        }
    }

    private suspend fun applyRemoteTelemetry(telemetry: Esp32NodeTelemetry) {
        if (telemetry.tanks.isEmpty()) return
        val existingTanks = uiState.value.tanks
        if (existingTanks.isEmpty()) return

        for ((index, remote) in telemetry.tanks.withIndex()) {
            val target = when {
                remote.id != null -> existingTanks.firstOrNull { it.id.equals(remote.id, ignoreCase = true) }
                telemetry.tanks.size == 1 -> uiState.value.activeTank ?: existingTanks.firstOrNull()
                index < existingTanks.size -> existingTanks[index]
                else -> null
            } ?: continue

            val sensorLabel = if (remote.distanceCm != null) {
                "ESP32 live (${remote.distanceCm.toInt()} cm) · Updated just now"
            } else {
                "ESP32 live · Updated just now"
            }

            val updated = target.copy(
                percent = remote.percent ?: target.percent,
                capacityLiters = remote.capacityLiters ?: target.capacityLiters,
                isRunning = remote.isRunning ?: target.isRunning,
                mode = remote.mode?.name ?: target.mode,
                flowRateLpm = remote.flowRateLpm?.takeIf { it > 0 } ?: target.flowRateLpm,
                dryRunGuardEnabled = remote.dryRunGuardEnabled ?: target.dryRunGuardEnabled,
                autoCutoffEnabled = remote.autoCutoffEnabled ?: target.autoCutoffEnabled,
                lowCutoffPercent = remote.lowCutoffPercent ?: target.lowCutoffPercent,
                highCutoffPercent = remote.highCutoffPercent ?: target.highCutoffPercent,
                sensorDescription = sensorLabel,
                lastUpdatedSecondsAgo = 0
            )
            repository.updateTank(updated)
        }
    }

    private fun buildSensorSubtitle(existing: String, secondsAgo: Int): String {
        val prefix = existing.substringBefore("·").trim().ifEmpty { "Ultrasonic sensor" }
        val timeLabel = if (secondsAgo <= 2) "Just now" else "${secondsAgo}s ago"
        return "$prefix · Updated $timeLabel"
    }

    fun selectTank(tankId: String) {
        activeTankId.value = tankId
    }

    fun toggleMotor() {
        val tank = uiState.value.activeTank ?: return
        val config = uiState.value.esp32.config
        val nextRunning = !tank.isRunning

        viewModelScope.launch {
            if (config.enabled && config.endpointUrl.isNotBlank()) {
                isCommandInFlight.value = true
                commandFeedback.value = if (nextRunning) {
                    "Sending START command to ESP32…"
                } else {
                    "Sending STOP command to ESP32…"
                }
                when (val result = esp32Client.sendMotorCommand(config, tank.id, nextRunning)) {
                    is Esp32CallResult.Success -> {
                        esp32Status.value = Esp32ConnectionStatus.CONNECTED
                        esp32LastError.value = null
                        if (result.data != null && result.data.tanks.isNotEmpty()) {
                            esp32Telemetry.value = result.data
                            applyRemoteTelemetry(result.data)
                        } else {
                            repository.updateTank(
                                tank.copy(
                                    isRunning = nextRunning,
                                    sensorDescription = "ESP32 live · Updated just now",
                                    lastUpdatedSecondsAgo = 0
                                )
                            )
                        }
                        commandFeedback.value = if (nextRunning) {
                            "ESP32 started ${tank.motorName} (${result.latencyMs}ms)"
                        } else {
                            "ESP32 stopped ${tank.motorName} (${result.latencyMs}ms)"
                        }
                        repository.logEvent(
                            tankId = tank.id,
                            tankName = tank.name,
                            title = if (nextRunning) "ESP32 started ${tank.motorName}" else "ESP32 stopped ${tank.motorName}",
                            detail = "Remote Internet command acknowledged in ${result.latencyMs}ms",
                            category = ActivityCategory.MOTOR
                        )
                    }
                    is Esp32CallResult.Failure -> {
                        esp32Status.value = Esp32ConnectionStatus.ERROR
                        esp32LastError.value = result.message
                        commandFeedback.value = "Motor command failed: ${result.message}"
                        repository.logEvent(
                            tankId = tank.id,
                            tankName = tank.name,
                            title = "Motor command failed",
                            detail = result.message,
                            category = ActivityCategory.ALERT
                        )
                    }
                }
                isCommandInFlight.value = false
                return@launch
            }

            if (nextRunning && tank.autoCutoffEnabled && tank.percent >= tank.highCutoffPercent) {
                val updated = tank.copy(
                    isRunning = true,
                    mode = MotorMode.MANUAL.name,
                    sensorDescription = buildSensorSubtitle(tank.sensorDescription, 0)
                )
                repository.updateTank(updated)
                repository.logEvent(
                    tankId = tank.id,
                    tankName = tank.name,
                    title = "${tank.motorName} started (Manual override)",
                    detail = "Tank already at ${tank.roundedPercent}% · Switched to Manual mode",
                    category = ActivityCategory.MOTOR
                )
            } else {
                val updated = tank.copy(
                    isRunning = nextRunning,
                    sensorDescription = buildSensorSubtitle(tank.sensorDescription, 0)
                )
                repository.updateTank(updated)
                repository.logEvent(
                    tankId = tank.id,
                    tankName = tank.name,
                    title = if (nextRunning) "${tank.motorName} started" else "${tank.motorName} stopped",
                    detail = if (nextRunning) {
                        "Pumping at ${tank.flowRateLpm} L/min in ${tank.motorMode.label} mode"
                    } else {
                        "Stopped at ${tank.roundedPercent}% (${tank.currentVolumeLiters} L)"
                    },
                    category = ActivityCategory.MOTOR
                )
            }
        }
    }

    fun setMotorMode(mode: MotorMode) {
        val tank = uiState.value.activeTank ?: return
        if (tank.motorMode == mode) return
        val config = uiState.value.esp32.config

        viewModelScope.launch {
            if (config.enabled && config.endpointUrl.isNotBlank()) {
                isCommandInFlight.value = true
                when (val result = esp32Client.sendModeCommand(config, tank.id, mode)) {
                    is Esp32CallResult.Success -> {
                        esp32Status.value = Esp32ConnectionStatus.CONNECTED
                        esp32LastError.value = null
                        repository.updateTank(tank.copy(mode = mode.name))
                        commandFeedback.value = "ESP32 mode set to ${mode.label} (${result.latencyMs}ms)"
                        repository.logEvent(
                            tankId = tank.id,
                            tankName = tank.name,
                            title = "ESP32 mode set to ${mode.label}",
                            detail = "${tank.motorName} updated remotely in ${result.latencyMs}ms",
                            category = ActivityCategory.AUTOMATION
                        )
                    }
                    is Esp32CallResult.Failure -> {
                        esp32Status.value = Esp32ConnectionStatus.ERROR
                        esp32LastError.value = result.message
                        commandFeedback.value = "Mode change failed: ${result.message}"
                    }
                }
                isCommandInFlight.value = false
                return@launch
            }

            repository.updateTank(tank.copy(mode = mode.name))
            repository.logEvent(
                tankId = tank.id,
                tankName = tank.name,
                title = "Mode set to ${mode.label}",
                detail = "${tank.motorName} control profile updated",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun toggleAutoCutoff(enabled: Boolean) {
        val tank = uiState.value.activeTank ?: return
        val config = uiState.value.esp32.config

        viewModelScope.launch {
            if (config.enabled && config.endpointUrl.isNotBlank()) {
                isCommandInFlight.value = true
                val result = esp32Client.sendCutoffConfig(
                    config = config,
                    tankId = tank.id,
                    enabled = enabled,
                    lowPercent = tank.lowCutoffPercent,
                    highPercent = tank.highCutoffPercent,
                    dryRunGuard = tank.dryRunGuardEnabled
                )
                isCommandInFlight.value = false
                when (result) {
                    is Esp32CallResult.Success -> {
                        esp32Status.value = Esp32ConnectionStatus.CONNECTED
                        esp32LastError.value = null
                        repository.updateTank(tank.copy(autoCutoffEnabled = enabled))
                        commandFeedback.value = "ESP32 cutoffs ${if (enabled) "enabled" else "paused"}"
                    }
                    is Esp32CallResult.Failure -> {
                        esp32Status.value = Esp32ConnectionStatus.ERROR
                        esp32LastError.value = result.message
                        commandFeedback.value = "Cutoff sync failed: ${result.message}"
                        return@launch
                    }
                }
            } else {
                repository.updateTank(tank.copy(autoCutoffEnabled = enabled))
            }

            repository.logEvent(
                tankId = tank.id,
                tankName = tank.name,
                title = if (enabled) "Auto-level cutoffs enabled" else "Auto-level cutoffs paused",
                detail = "Range ${tank.lowCutoffPercent}% – ${tank.highCutoffPercent}% on ${tank.name}",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun updateCutoffThresholds(tankId: String, lowPercent: Int, highPercent: Int, dryRunGuard: Boolean) {
        val config = uiState.value.esp32.config
        viewModelScope.launch {
            val tank = repository.getTankById(tankId) ?: return@launch
            val safeLow = lowPercent.coerceIn(5, 50)
            val safeHigh = highPercent.coerceIn(safeLow + 15, 98)

            if (config.enabled && config.endpointUrl.isNotBlank()) {
                isCommandInFlight.value = true
                val result = esp32Client.sendCutoffConfig(
                    config = config,
                    tankId = tank.id,
                    enabled = tank.autoCutoffEnabled,
                    lowPercent = safeLow,
                    highPercent = safeHigh,
                    dryRunGuard = dryRunGuard
                )
                isCommandInFlight.value = false
                when (result) {
                    is Esp32CallResult.Success -> {
                        esp32Status.value = Esp32ConnectionStatus.CONNECTED
                        esp32LastError.value = null
                        commandFeedback.value = "Thresholds pushed to ESP32 (${result.latencyMs}ms)"
                    }
                    is Esp32CallResult.Failure -> {
                        esp32Status.value = Esp32ConnectionStatus.ERROR
                        esp32LastError.value = result.message
                        commandFeedback.value = "Threshold sync failed: ${result.message}"
                        return@launch
                    }
                }
            }

            repository.updateTank(
                tank.copy(
                    lowCutoffPercent = safeLow,
                    highCutoffPercent = safeHigh,
                    dryRunGuardEnabled = dryRunGuard
                )
            )
            repository.logEvent(
                tankId = tank.id,
                tankName = tank.name,
                title = "Cutoff thresholds updated",
                detail = "Start < $safeLow% · Stop at $safeHigh% · Dry-run ${if (dryRunGuard) "ON" else "OFF"}",
                category = ActivityCategory.AUTOMATION
            )
            isCutoffConfigSheetOpen.value = false
        }
    }

    fun toggleSchedule(schedule: PumpScheduleEntity) {
        val config = uiState.value.esp32.config
        viewModelScope.launch {
            val next = !schedule.isEnabled
            val updated = schedule.copy(isEnabled = next)

            if (config.enabled && config.endpointUrl.isNotBlank()) {
                isCommandInFlight.value = true
                val result = esp32Client.sendScheduleUpdate(config, updated)
                isCommandInFlight.value = false
                when (result) {
                    is Esp32CallResult.Success -> {
                        esp32Status.value = Esp32ConnectionStatus.CONNECTED
                        esp32LastError.value = null
                        commandFeedback.value = "Schedule synced to ESP32 (${result.latencyMs}ms)"
                    }
                    is Esp32CallResult.Failure -> {
                        esp32Status.value = Esp32ConnectionStatus.ERROR
                        esp32LastError.value = result.message
                        commandFeedback.value = "Schedule sync failed: ${result.message}"
                        return@launch
                    }
                }
            }

            repository.updateSchedule(updated)
            repository.logEvent(
                tankId = schedule.tankId,
                tankName = schedule.tankName,
                title = "${schedule.title} ${if (next) "enabled" else "paused"}",
                detail = "${schedule.timeLabel} · ${schedule.frequencyLabel} (${schedule.durationMinutes} min)",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun addTank(name: String, capacityLiters: Int, linkedMotor: String, initialPercent: Int) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val safeCapacity = capacityLiters.coerceIn(100, 100_000)
        val trimmedMotor = linkedMotor.trim().ifEmpty { "Booster Pump C" }
        val id = "tank-${System.currentTimeMillis()}"
        viewModelScope.launch {
            val nextOrder = uiState.value.tanks.size
            val newTank = TankEntity(
                id = id,
                name = trimmedName,
                sensorDescription = "Just paired · Live",
                percent = initialPercent.coerceIn(5, 95).toFloat(),
                capacityLiters = safeCapacity,
                motorName = trimmedMotor,
                isRunning = false,
                mode = MotorMode.AUTO.name,
                flowRateLpm = 22,
                dryRunGuardEnabled = true,
                autoCutoffEnabled = true,
                lowCutoffPercent = 25,
                highCutoffPercent = 90,
                lastUpdatedSecondsAgo = 0,
                sortOrder = nextOrder
            )
            repository.addTank(newTank)
            activeTankId.value = id
            isAddTankSheetOpen.value = false
            repository.logEvent(
                tankId = id,
                tankName = trimmedName,
                title = "Paired $trimmedName",
                detail = "$safeCapacity L vessel linked to $trimmedMotor",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun addSchedule(
        tank: TankEntity,
        title: String,
        timeLabel: String,
        frequencyLabel: String,
        durationMinutes: Int,
        stopAtPercent: Int
    ) {
        val trimmedTitle = title.trim().ifEmpty { "Scheduled fill" }
        val id = "sched-${System.currentTimeMillis()}"
        val config = uiState.value.esp32.config
        viewModelScope.launch {
            val newSchedule = PumpScheduleEntity(
                id = id,
                tankId = tank.id,
                tankName = tank.name,
                title = trimmedTitle,
                timeLabel = timeLabel,
                frequencyLabel = frequencyLabel,
                durationMinutes = durationMinutes.coerceIn(5, 120),
                stopAtPercent = stopAtPercent.coerceIn(50, 98),
                isEnabled = true
            )
            if (config.enabled && config.endpointUrl.isNotBlank()) {
                esp32Client.sendScheduleUpdate(config, newSchedule)
            }
            repository.addSchedule(newSchedule)
            isAddScheduleSheetOpen.value = false
            repository.logEvent(
                tankId = tank.id,
                tankName = tank.name,
                title = "Schedule \"$trimmedTitle\" created",
                detail = "$timeLabel $frequencyLabel · Stops after $durationMinutes min or at $stopAtPercent%",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun deleteSchedule(schedule: PumpScheduleEntity) {
        viewModelScope.launch {
            repository.deleteSchedule(schedule.id)
            repository.logEvent(
                tankId = schedule.tankId,
                tankName = schedule.tankName,
                title = "Removed schedule \"${schedule.title}\"",
                detail = "Was set for ${schedule.timeLabel} ${schedule.frequencyLabel}",
                category = ActivityCategory.AUTOMATION
            )
        }
    }

    fun selectActivityCategory(category: ActivityCategory) {
        selectedActivityCategory.value = category
    }

    fun selectAnalyticsPeriod(period: AnalyticsPeriod) {
        selectedAnalyticsPeriod.value = period
    }

    fun setAddTankSheetOpen(open: Boolean) {
        isAddTankSheetOpen.value = open
    }

    fun setAddScheduleSheetOpen(open: Boolean) {
        isAddScheduleSheetOpen.value = open
    }

    fun setCutoffConfigSheetOpen(open: Boolean) {
        isCutoffConfigSheetOpen.value = open
    }

    fun setEsp32SheetOpen(open: Boolean) {
        isEsp32SheetOpen.value = open
    }

    private data class SheetFlags(
        val addTankOpen: Boolean,
        val addScheduleOpen: Boolean,
        val cutoffConfigOpen: Boolean,
        val esp32Open: Boolean
    )

    private data class UiControls(
        val activeTankId: String,
        val selectedCategory: ActivityCategory,
        val selectedPeriod: AnalyticsPeriod,
        val sheets: SheetFlags,
        val esp32: Esp32RuntimeState
    )
}
