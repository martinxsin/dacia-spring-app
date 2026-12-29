package cz.daciaspring.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.BuildConfig
import cz.daciaspring.app.data.api.GitHubUpdateChecker
import cz.daciaspring.app.data.api.RateLimitState
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.UpdateCheckResult
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.local.AppSettings
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    val rateLimitState: RateLimitState = RateLimitState(),
    val availableUpdate: UpdateCheckResult.UpdateAvailable? = null,
    val isRefreshing: Boolean = false,
    val activeCommandLabel: String? = null,
    val cooldownSecondsRemaining: Int = 0,
    val snackbarMessage: String? = null,
    val targetHvacTempC: Double = 21.0
)

class DashboardViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _transient = MutableStateFlow(TransientState())
    private var initialCheckedVin: String? = null
    private var activeCommandJob: Job? = null
    private var cooldownJob: Job? = null

    private data class TransientState(
        val isRefreshing: Boolean = false,
        val activeCommandLabel: String? = null,
        val cooldownSecondsRemaining: Int = 0,
        val snackbarMessage: String? = null,
        val overrideHvacTempC: Double? = null,
        val availableUpdate: UpdateCheckResult.UpdateAvailable? = null
    )

    val uiState: StateFlow<DashboardUiState> = combine(
        container.vehicleRepository.observeVehicles(),
        container.settingsStore.settingsFlow,
        container.rateLimitGuard.state,
        _transient
    ) { vehicles, settings, rateLimit, transient ->
        val selected = vehicles.firstOrNull { it.vehicle.vin == settings.selectedVehicleVin }
            ?: vehicles.firstOrNull()
        val parsedEvSettings = container.vehicleRepository.parseEvSettingsOrNull(selected?.snapshot?.evSettingsJson)
        val visibleUpdate = transient.availableUpdate?.takeIf {
            it.latestVersion != settings.dismissedUpdateVersion
        }
        DashboardUiState(
            vehicles = vehicles,
            selectedVehicle = selected,
            evSettings = parsedEvSettings,
            settings = settings,
            rateLimitState = rateLimit,
            availableUpdate = visibleUpdate,
            isRefreshing = transient.isRefreshing,
            activeCommandLabel = transient.activeCommandLabel,
            cooldownSecondsRemaining = transient.cooldownSecondsRemaining,
            snackbarMessage = transient.snackbarMessage,
            targetHvacTempC = transient.overrideHvacTempC ?: settings.defaultHvacTempC
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    init {
        // Respect autoRefreshMinutes & RateLimitGuard: never spam Dacia servers when reopening the app
        viewModelScope.launch {
            uiState.collect { state ->
                val sel = state.selectedVehicle
                val vin = sel?.vehicle?.vin
                if (vin != null && vin != initialCheckedVin) {
                    initialCheckedVin = vin
                    maybeAutoRefresh(vin, sel.snapshot?.lastFetchedEpochMs ?: 0L, state.settings.autoRefreshMinutes)
                }
            }
        }
        checkAppUpdateSilently()
    }

    private fun checkAppUpdateSilently() {
        viewModelScope.launch {
            val currentSettings = container.settingsStore.currentSettings()
            val now = System.currentTimeMillis()
            val twelveHoursMs = 12L * 3_600_000L
            if (now - currentSettings.lastUpdateCheckEpochMs < twelveHoursMs) return@launch

            val token = container.secretVault.loadStringSecret(GitHubUpdateChecker.VAULT_KEY_GITHUB_TOKEN)
            val result = container.gitHubUpdateChecker.checkLatestRelease(
                currentVersion = BuildConfig.VERSION_NAME,
                githubToken = token
            )
            container.settingsStore.setLastUpdateCheckEpochMs(now)
            if (result is UpdateCheckResult.UpdateAvailable) {
                _transient.update { it.copy(availableUpdate = result) }
            }
        }
    }

    fun dismissUpdateBanner(version: String) {
        viewModelScope.launch {
            container.settingsStore.setDismissedUpdateVersion(version)
            _transient.update { it.copy(availableUpdate = null) }
        }
    }

    private fun maybeAutoRefresh(vin: String, lastFetchedMs: Long, autoRefreshMinutes: Int) {
        if (autoRefreshMinutes <= 0) return
        if (container.rateLimitGuard.isBlocked()) return
        val ageMs = System.currentTimeMillis() - lastFetchedMs
        val ttlMs = autoRefreshMinutes * 60_000L
        if (lastFetchedMs <= 0L || ageMs >= ttlMs) {
            refreshVehicle(vin, silent = true, fullRefresh = false)
        }
    }

    fun selectVehicle(vin: String) {
        viewModelScope.launch {
            container.settingsStore.setSelectedVehicleVin(vin)
            val cached = container.vehicleRepository.getVehicle(vin)
            val autoMinutes = container.settingsStore.currentSettings().autoRefreshMinutes
            maybeAutoRefresh(vin, cached?.snapshot?.lastFetchedEpochMs ?: 0L, autoMinutes)
        }
    }

    fun refreshSelected(silent: Boolean = false) {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        refreshVehicle(vin, silent = silent, fullRefresh = !silent)
    }

    fun clearRateLimitPause() {
        container.rateLimitGuard.clear()
        _transient.update { it.copy(snackbarMessage = "Pauza po omezení požadavků byla zrušena.") }
    }

    private fun refreshVehicle(vin: String, silent: Boolean, fullRefresh: Boolean) {
        if (_transient.value.isRefreshing) return
        viewModelScope.launch {
            _transient.update { it.copy(isRefreshing = true) }
            val outcome = container.vehicleRepository.refreshVehicle(vin, fullRefresh = fullRefresh)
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
        runCommand("Nastavuji limit nabíjení na $targetPercent %…") { onProgress ->
            container.vehicleRepository.setSocTarget(vin, targetPercent, onProgress)
        }
    }

    fun startCharging() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Spouštím nabíjení…") { onProgress ->
            container.vehicleRepository.startCharging(vin, onProgress)
        }
    }

    fun stopCharging() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Zastavuji nabíjení…") { onProgress ->
            container.vehicleRepository.stopCharging(vin, onProgress)
        }
    }

    fun startHvac() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        val temp = uiState.value.targetHvacTempC
        runCommand("Spouštím předehřev…") { onProgress ->
            container.vehicleRepository.startHvac(vin, temp, onProgress)
        }
    }

    fun stopHvac() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Zastavuji klimatizaci…") { onProgress ->
            container.vehicleRepository.stopHvac(vin, onProgress)
        }
    }

    fun triggerLights() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Odesílám bliknutí světly…") { onProgress ->
            container.vehicleRepository.triggerLights(vin, onProgress)
        }
    }

    fun triggerHorn() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Odesílám zatroubení…") { onProgress ->
            container.vehicleRepository.triggerHorn(vin, onProgress)
        }
    }

    fun refreshLocation() {
        val vin = uiState.value.selectedVehicle?.vehicle?.vin ?: return
        runCommand("Aktualizuji GPS polohu…") { onProgress ->
            container.vehicleRepository.refreshLocation(vin, onProgress)
        }
    }

    fun cancelActiveCommand() {
        activeCommandJob?.cancel()
        activeCommandJob = null
        _transient.update {
            it.copy(
                activeCommandLabel = null,
                snackbarMessage = "Čekání na příkaz bylo zrušeno."
            )
        }
    }

    fun clearSnackbar() {
        _transient.update { it.copy(snackbarMessage = null) }
    }

    private fun startPostCommandCooldown(seconds: Int = 20) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (sec in seconds downTo 1) {
                _transient.update { it.copy(cooldownSecondsRemaining = sec) }
                delay(1000L)
            }
            _transient.update { it.copy(cooldownSecondsRemaining = 0) }
        }
    }

    private fun runCommand(
        initialLabel: String,
        action: suspend (onProgress: (String) -> Unit) -> String
    ) {
        if (activeCommandJob?.isActive == true) return
        activeCommandJob = viewModelScope.launch {
            _transient.update { it.copy(activeCommandLabel = initialLabel) }
            try {
                val msg = action { progressText ->
                    _transient.update { it.copy(activeCommandLabel = progressText) }
                }
                _transient.update { it.copy(activeCommandLabel = null, snackbarMessage = msg) }
                startPostCommandCooldown(20)
            } catch (_: CancellationException) {
                _transient.update { it.copy(activeCommandLabel = null) }
            } catch (e: SpringApiException) {
                _transient.update { it.copy(activeCommandLabel = null, snackbarMessage = e.userMessage) }
            } catch (e: Exception) {
                _transient.update {
                    it.copy(
                        activeCommandLabel = null,
                        snackbarMessage = "Chyba při odeslání příkazu: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    )
                }
            } finally {
                activeCommandJob = null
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
