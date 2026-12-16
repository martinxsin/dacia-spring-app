package cz.daciaspring.app.ui.schedules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.data.api.EndpointRegistry
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.EvProgramDto
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.local.ScheduleProfileEntity
import cz.daciaspring.app.util.ChargerPreset
import cz.daciaspring.app.util.SpringChargeCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChargingSchedulesUiState(
    val vin: String = "",
    val vehicleName: String = "",
    val supportsHvacTargetTemperature: Boolean = false,
    val currentBatteryLevel: Int? = null,
    val vehicleSocTarget: Int? = null,
    val defaultChargerPreset: ChargerPreset = ChargerPreset.DEFAULT,
    val targetFinishTimeHhMm: String = "07:00",
    val targetFinishReserveMinutes: Int = SpringChargeCalculator.DEFAULT_TARGET_RESERVE_MINUTES,
    val settings: EvSettingsDto = EvSettingsDto(),
    val profiles: List<ScheduleProfileEntity> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val saveStatusLabel: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
)

class ChargingSchedulesViewModel(
    private val container: AppContainer,
    private val vin: String
) : ViewModel() {

    private val _local = MutableStateFlow(ChargingSchedulesUiState(vin = vin))
    private var saveJob: Job? = null

    val uiState: StateFlow<ChargingSchedulesUiState> = combine(
        _local,
        container.vehicleRepository.observeScheduleProfiles(),
        container.settingsStore.settingsFlow
    ) { local, profiles, appSettings ->
        local.copy(
            profiles = profiles,
            defaultChargerPreset = appSettings.defaultChargerPreset,
            targetFinishTimeHhMm = appSettings.targetFinishTimeHhMm,
            targetFinishReserveMinutes = appSettings.targetFinishReserveMinutes
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ChargingSchedulesUiState(vin = vin)
    )

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            container.vehicleRepository.ensureDefaultScheduleProfiles()
            val vehicle = container.vehicleRepository.getVehicle(vin)
            val caps = EndpointRegistry.capabilitiesFor(vehicle?.vehicle?.modelCode)
            val cachedSettings = container.vehicleRepository.parseEvSettingsOrNull(vehicle?.snapshot?.evSettingsJson)
            _local.update {
                it.copy(
                    vehicleName = vehicle?.vehicle?.effectiveName ?: "Dacia Spring",
                    supportsHvacTargetTemperature = caps.supportsHvacTargetTemperature,
                    currentBatteryLevel = vehicle?.snapshot?.batteryLevel,
                    vehicleSocTarget = vehicle?.snapshot?.socTarget,
                    settings = cachedSettings ?: it.settings
                )
            }
            if (cachedSettings == null && !container.rateLimitGuard.isBlocked()) {
                refreshFromServer(forceOverwrite = false)
            }
        }
    }

    fun refreshFromServer(forceOverwrite: Boolean = true) {
        if (_local.value.isLoading || _local.value.isSaving) return
        viewModelScope.launch {
            _local.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val fresh = container.vehicleRepository.refreshEvSettings(vin)
                val vehicle = container.vehicleRepository.getVehicle(vin)
                _local.update { state ->
                    val updatedBattery = vehicle?.snapshot?.batteryLevel ?: state.currentBatteryLevel
                    val updatedTarget = vehicle?.snapshot?.socTarget ?: state.vehicleSocTarget
                    if (!forceOverwrite && state.hasUnsavedChanges) {
                        state.copy(
                            currentBatteryLevel = updatedBattery,
                            vehicleSocTarget = updatedTarget,
                            isLoading = false
                        )
                    } else {
                        state.copy(
                            currentBatteryLevel = updatedBattery,
                            vehicleSocTarget = updatedTarget,
                            settings = fresh,
                            isLoading = false,
                            hasUnsavedChanges = false,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: SpringApiException) {
                _local.update { it.copy(isLoading = false, errorMessage = e.userMessage) }
            } catch (e: Exception) {
                _local.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.localizedMessage ?: "Nepodařilo se načíst plány nabíjení."
                    )
                }
            }
        }
    }

    fun setTargetFinishTime(hhMm: String) {
        viewModelScope.launch {
            container.settingsStore.setTargetFinishTimeHhMm(hhMm)
        }
    }

    fun setTargetFinishReserveMinutes(minutes: Int) {
        viewModelScope.launch {
            container.settingsStore.setTargetFinishReserveMinutes(minutes)
        }
    }

    fun applyTargetFinishWindow(
        startHhMm: String,
        durationMinutes: Int,
        windowEndHhMm: String,
        saveImmediately: Boolean
    ) {
        val clampedDuration = durationMinutes.coerceIn(15, 1440)
        _local.update { state ->
            state.copy(
                settings = state.settings.copy(
                    chargeModeRq = "SCHEDULED",
                    chargeTimeStart = startHhMm,
                    chargeDuration = clampedDuration
                ),
                hasUnsavedChanges = true,
                errorMessage = null,
                snackbarMessage = if (saveImmediately) {
                    null
                } else {
                    "Nastaveno okno nabíjení $startHhMm → $windowEndHhMm."
                }
            )
        }
        if (saveImmediately) {
            saveToVehicle(
                initialProgressLabel = "Odesílám okno nabíjení $startHhMm → $windowEndHhMm do vozu…",
                successMessage = "Okno nabíjení $startHhMm → $windowEndHhMm uloženo do vozu."
            )
        }
    }

    fun applyProfile(profile: ScheduleProfileEntity, saveImmediately: Boolean) {
        val nextSettings = container.vehicleRepository.decodeProfileToEvSettings(profile, _local.value.settings)
        _local.update {
            it.copy(
                settings = nextSettings,
                hasUnsavedChanges = true,
                errorMessage = null,
                snackbarMessage = if (saveImmediately) null else "Načten profil „${profile.name}“."
            )
        }
        if (saveImmediately) {
            saveToVehicle("Odesílám profil „${profile.name}“ do vozu…", "Profil „${profile.name}“ byl uložen do vozu.")
        }
    }

    fun saveCurrentAsProfile(name: String) {
        val currentSettings = _local.value.settings
        viewModelScope.launch {
            container.vehicleRepository.saveScheduleProfile(name, currentSettings)
            _local.update { it.copy(snackbarMessage = "Profil „${name.trim()}“ byl uložen.") }
        }
    }

    fun deleteProfile(profile: ScheduleProfileEntity) {
        viewModelScope.launch {
            container.vehicleRepository.deleteScheduleProfile(profile.id)
            _local.update { it.copy(snackbarMessage = "Profil „${profile.name}“ byl odstraněn.") }
        }
    }

    fun setChargeMode(mode: String) {
        updateSettings { it.copy(chargeModeRq = mode) }
    }

    fun setChargeTimeStart(hhMm: String) {
        updateSettings { it.copy(chargeTimeStart = hhMm) }
    }

    fun setChargeDurationMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(15, 1440)
        updateSettings { it.copy(chargeDuration = clamped) }
    }

    fun adjustPreconditioningTemp(delta: Double) {
        updateSettings { current ->
            val base = current.preconditioningTemperature ?: 21.0
            current.copy(preconditioningTemperature = (base + delta).coerceIn(16.0, 26.0))
        }
    }

    fun toggleProgram(index: Int, enabled: Boolean) {
        updateSettings { current ->
            val updated = current.programs.mapIndexed { idx, p ->
                if (idx == index) p.copy(programActivationStatus = enabled) else p
            }
            val nextMode = if (enabled) "SCHEDULED" else current.chargeModeRq
            current.copy(chargeModeRq = nextMode, programs = updated)
        }
    }

    fun addProgram(program: EvProgramDto) {
        updateSettings { current ->
            val nextMode = if (program.programActivationStatus) "SCHEDULED" else current.chargeModeRq
            current.copy(
                chargeModeRq = nextMode,
                programs = current.programs + program
            )
        }
    }

    fun updateProgram(index: Int, program: EvProgramDto) {
        updateSettings { current ->
            val updated = current.programs.mapIndexed { idx, p ->
                if (idx == index) program else p
            }
            val nextMode = if (program.programActivationStatus) "SCHEDULED" else current.chargeModeRq
            current.copy(chargeModeRq = nextMode, programs = updated)
        }
    }

    fun deleteProgram(index: Int) {
        updateSettings { current ->
            current.copy(programs = current.programs.filterIndexed { idx, _ -> idx != index })
        }
    }

    fun saveToVehicle(
        initialProgressLabel: String = "Ukládám časy nabíjení do vozu…",
        successMessage: String = "Plány nabíjení byly odeslány do vozu."
    ) {
        val current = _local.value
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            _local.update {
                it.copy(
                    isSaving = true,
                    saveStatusLabel = initialProgressLabel,
                    errorMessage = null
                )
            }
            try {
                val saved = container.vehicleRepository.saveEvSettings(vin, current.settings) { progress ->
                    _local.update { it.copy(saveStatusLabel = progress) }
                }
                _local.update {
                    it.copy(
                        settings = saved,
                        isSaving = false,
                        saveStatusLabel = null,
                        hasUnsavedChanges = false,
                        snackbarMessage = successMessage
                    )
                }
            } catch (_: CancellationException) {
                _local.update {
                    it.copy(
                        isSaving = false,
                        saveStatusLabel = null,
                        snackbarMessage = "Ukládání bylo zrušeno."
                    )
                }
            } catch (e: SpringApiException) {
                _local.update {
                    it.copy(
                        isSaving = false,
                        saveStatusLabel = null,
                        errorMessage = e.userMessage,
                        snackbarMessage = e.userMessage
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Nepodařilo se uložit plány nabíjení."
                _local.update {
                    it.copy(
                        isSaving = false,
                        saveStatusLabel = null,
                        errorMessage = msg,
                        snackbarMessage = msg
                    )
                }
            } finally {
                saveJob = null
            }
        }
    }

    fun cancelSave() {
        saveJob?.cancel()
        saveJob = null
    }

    fun clearSnackbar() {
        _local.update { it.copy(snackbarMessage = null) }
    }

    private fun updateSettings(transform: (EvSettingsDto) -> EvSettingsDto) {
        _local.update { state ->
            state.copy(
                settings = transform(state.settings),
                hasUnsavedChanges = true,
                errorMessage = null
            )
        }
    }

    class Factory(
        private val container: AppContainer,
        private val vin: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChargingSchedulesViewModel(container, vin) as T
        }
    }
}
