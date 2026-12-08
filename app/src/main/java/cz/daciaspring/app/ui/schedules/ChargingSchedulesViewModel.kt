package cz.daciaspring.app.ui.schedules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.data.api.EndpointRegistry
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.EvProgramDto
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChargingSchedulesUiState(
    val vin: String = "",
    val vehicleName: String = "",
    val supportsHvacTargetTemperature: Boolean = false,
    val settings: EvSettingsDto = EvSettingsDto(),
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

    private val _uiState = MutableStateFlow(ChargingSchedulesUiState(vin = vin))
    val uiState: StateFlow<ChargingSchedulesUiState> = _uiState.asStateFlow()
    private var saveJob: Job? = null

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            val vehicle = container.vehicleRepository.getVehicle(vin)
            val caps = EndpointRegistry.capabilitiesFor(vehicle?.vehicle?.modelCode)
            val cachedSettings = container.vehicleRepository.parseEvSettingsOrNull(vehicle?.snapshot?.evSettingsJson)
            _uiState.update {
                it.copy(
                    vehicleName = vehicle?.vehicle?.effectiveName ?: "Dacia Spring",
                    supportsHvacTargetTemperature = caps.supportsHvacTargetTemperature,
                    settings = cachedSettings ?: it.settings
                )
            }
            if (cachedSettings == null && !container.rateLimitGuard.isBlocked()) {
                refreshFromServer(forceOverwrite = false)
            }
        }
    }

    fun refreshFromServer(forceOverwrite: Boolean = true) {
        if (_uiState.value.isLoading || _uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val fresh = container.vehicleRepository.refreshEvSettings(vin)
                _uiState.update { state ->
                    if (!forceOverwrite && state.hasUnsavedChanges) {
                        state.copy(isLoading = false)
                    } else {
                        state.copy(
                            settings = fresh,
                            isLoading = false,
                            hasUnsavedChanges = false,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: SpringApiException) {
                _uiState.update { it.copy(isLoading = false, errorMessage = e.userMessage) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.localizedMessage ?: "Nepodařilo se načíst plány nabíjení."
                    )
                }
            }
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

    fun saveToVehicle() {
        val current = _uiState.value
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    saveStatusLabel = "Ukládám časy nabíjení do vozu…",
                    errorMessage = null
                )
            }
            try {
                val saved = container.vehicleRepository.saveEvSettings(vin, current.settings) { progress ->
                    _uiState.update { it.copy(saveStatusLabel = progress) }
                }
                _uiState.update {
                    it.copy(
                        settings = saved,
                        isSaving = false,
                        saveStatusLabel = null,
                        hasUnsavedChanges = false,
                        snackbarMessage = "Plány nabíjení byly odeslány do vozu."
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        saveStatusLabel = null,
                        snackbarMessage = "Ukládání bylo zrušeno."
                    )
                }
            } catch (e: SpringApiException) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        saveStatusLabel = null,
                        errorMessage = e.userMessage,
                        snackbarMessage = e.userMessage
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Nepodařilo se uložit plány nabíjení."
                _uiState.update {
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
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun updateSettings(transform: (EvSettingsDto) -> EvSettingsDto) {
        _uiState.update { state ->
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
