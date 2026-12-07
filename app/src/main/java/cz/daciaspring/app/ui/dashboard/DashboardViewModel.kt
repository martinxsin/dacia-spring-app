package cz.daciaspring.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.local.AppSettings
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val vehicles: List<VehicleWithSnapshot> = emptyList(),
    val selectedVehicle: VehicleWithSnapshot? = null,
    val evSettings: EvSettingsDto? = null,
    val settings: AppSettings = AppSettings(),
    val isRefreshing: Boolean = false,
    val activeCommandLabel: String? = null,
    val snackbarMessage: String? = null,
    val targetHvacTempC: Double = 21.0
)

class DashboardViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _transient = MutableStateFlow(TransientState())
    private var initialAutoRefreshedVin: String? = null

    private data class TransientState(
        val isRefreshing: Boolean = false,
        val activeCommandLabel: String? = null,
        val snackbarMessage: String? = null,
        val overrideHvacTempC: Double? = null
    )

    val uiState: StateFlow<DashboardUiState> = combine(
        container.vehicleRepository.observeVehicles(),
        container.settingsStore.settingsFlow,
        _transient
    ) { vehicles, settings, transient ->
        val selected = vehicles.firstOrNull { it.vehicle.vin == settings.selectedVehicleVin }
            ?: vehicles.firstOrNull()
        val parsedEvSettings = container.vehicleRepository.parseEvSettingsOrNull(selected?.snapshot?.evSettingsJson)
        DashboardUiState(
            vehicles = vehicles,
            selectedVehicle = selected,
            evSettings = parsedEvSettings,
            settings = settings,
            isRefreshing = transient.isRefreshing,
            activeCommandLabel = transient.activeCommandLabel,
            snackbarMessage = transient.snackbarMessage,
            targetHvacTempC = transient.overrideHvacTempC ?: settings.defaultHvacTempC
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    init {
        // Silently refresh selected vehicle once cache has loaded (cache-first UX)
        viewModelScope.launch {
            uiState.collect { state ->
                val vin = state.selectedVehicle?.vehicle?.vin
                if (vin != null && vin != initialAutoRefreshedVin) {
                    initialAutoRefreshedVin = vin
                    refreshSelected(silent = true)
                }
            }
        }
    }

    fun selectVehicle(vin: String) {
        viewModelScope.launch {
            container.settingsStore.setSelectedVehicleVin(vin)
            val cached = container.vehicleRepository.getVehicle(vin)
            val staleMs = System.currentTimeMillis() - (cached?.snapshot?.lastFetchedEpochMs ?: 0L)
            if (staleMs > 60_000L) {
                refreshVehicle(vin, silent = true)
            }
        }
    }

    fun refreshSelected(silent: Boolean = false) {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        refreshVehicle(vin, silent)
    }

    private fun refreshVehicle(vin: String, silent: Boolean) {
        if (_transient.value.isRefreshing) return
        viewModelScope.launch {
            _transient.update { it.copy(isRefreshing = true) }
            val outcome = container.vehicleRepository.refreshVehicle(vin)
            _transient.update {
                it.copy(
                    isRefreshing = false,
                    snackbarMessage = if (!silent && !outcome.succeeded && !outcome.errorMessage.isNullOrBlank()) {
                        outcome.errorMessage
                    } else {
                        it.snackbarMessage
                    }
                )
            }
        }
    }

    fun adjustHvacTemp(delta: Double) {
        val next = (uiState.value.targetHvacTempC + delta).coerceIn(18.0, 25.0)
        _transient.update { it.copy(overrideHvacTempC = next) }
        viewModelScope.launch {
            container.settingsStore.setDefaultHvacTempC(next)
        }
    }

    fun setSocTarget(targetPercent: Int) {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Nastavuji limit nabíjení na $targetPercent %…") {
            container.vehicleRepository.setSocTarget(vin, targetPercent)
        }
    }

    fun startCharging() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Spouštím nabíjení…") {
            container.vehicleRepository.startCharging(vin)
        }
    }

    fun stopCharging() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Zastavuji nabíjení…") {
            container.vehicleRepository.stopCharging(vin)
        }
    }

    fun startHvac() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        val temp = uiState.value.targetHvacTempC
        runCommand("Spouštím předehřev (${String.format("%.1f", temp)} °C)…") {
            container.vehicleRepository.startHvac(vin, temp)
        }
    }

    fun stopHvac() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Zastavuji klimatizaci…") {
            container.vehicleRepository.stopHvac(vin)
        }
    }

    fun triggerLights() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Odesílám bliknutí světly…") {
            container.vehicleRepository.triggerLights(vin)
        }
    }

    fun triggerHorn() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Odesílám zatroubení…") {
            container.vehicleRepository.triggerHorn(vin)
        }
    }

    fun refreshLocation() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Aktualizuji GPS polohu…") {
            container.vehicleRepository.refreshLocation(vin)
        }
    }

    fun clearSnackbar() {
        _transient.update { it.copy(snackbarMessage = null) }
    }

    private fun runCommand(progressLabel: String, action: suspend () -> String) {
        if (_transient.value.activeCommandLabel != null) return
        viewModelScope.launch {
            _transient.update { it.copy(activeCommandLabel = progressLabel) }
            try {
                val msg = action()
                _transient.update { it.copy(activeCommandLabel = null, snackbarMessage = msg) }
            } catch (e: SpringApiException) {
                _transient.update { it.copy(activeCommandLabel = null, snackbarMessage = e.userMessage) }
            } catch (e: Exception) {
                _transient.update {
                    it.copy(
                        activeCommandLabel = null,
                        snackbarMessage = "Chyba při odeslání příkazu: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    )
                }
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(container) as T
        }
    }
}
