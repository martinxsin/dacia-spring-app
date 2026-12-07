package cz.daciaspring.app.data.repository

import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.AuthExpiredException
import cz.daciaspring.app.data.api.DiagnosticLogStore
import cz.daciaspring.app.data.api.EndpointRegistry
import cz.daciaspring.app.data.api.KamereonAuthContext
import cz.daciaspring.app.data.api.KamereonClient
import cz.daciaspring.app.data.api.LogCategory
import cz.daciaspring.app.data.api.NetworkException
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.local.SpringDao
import cz.daciaspring.app.data.local.VehicleEntity
import cz.daciaspring.app.data.local.VehicleSnapshotEntity
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.supervisorScope

data class RefreshOutcome(
    val succeeded: Boolean,
    val errorMessage: String? = null,
    val isNetworkError: Boolean = false,
    val authExpired: Boolean = false
)

class VehicleRepository(
    private val dao: SpringDao,
    private val accountRepository: AccountRepository,
    private val kamereonClient: KamereonClient,
    private val logStore: DiagnosticLogStore,
    private val onSnapshotUpdated: suspend (String) -> Unit = {}
) {
    fun observeVehicles(): Flow<List<VehicleWithSnapshot>> = dao.observeVehiclesWithSnapshots()

    suspend fun getVehicles(): List<VehicleWithSnapshot> = dao.getVehiclesWithSnapshots()

    suspend fun getVehicle(vin: String): VehicleWithSnapshot? = dao.getVehicleWithSnapshot(vin)

    suspend fun renameVehicle(vin: String, customName: String?) {
        dao.updateVehicleCustomName(vin, customName?.trim()?.takeIf { it.isNotEmpty() })
        onSnapshotUpdated(vin)
    }

    /**
     * Cache-first refresh: fetches battery-status, soc-levels (if supported), cockpit, location,
     * and hvac-status in parallel and merges non-null results onto the existing cached snapshot.
     */
    suspend fun refreshVehicle(vin: String): RefreshOutcome {
        val vehicle = dao.getVehicleByVin(vin)
            ?: return RefreshOutcome(false, "Vozidlo nebylo nalezeno.")

        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        val caps = EndpointRegistry.capabilitiesFor(vehicle.modelCode)

        val auth = try {
            accountRepository.getValidKamereonAuth(vehicle.accountLocalId)
        } catch (e: AuthExpiredException) {
            saveErrorOnSnapshot(existing, e.userMessage, isNetwork = false)
            return RefreshOutcome(false, e.userMessage, authExpired = true)
        } catch (e: SpringApiException) {
            val isNet = e is NetworkException
            saveErrorOnSnapshot(existing, e.userMessage, isNetwork = isNet)
            return RefreshOutcome(false, e.userMessage, isNetworkError = isNet)
        }

        // First try with current JWT; if Kamereon returns 401 once, force-refresh JWT and retry once
        return try {
            fetchAndMerge(vehicle, existing, caps, auth)
        } catch (e: AuthExpiredException) {
            try {
                val freshAuth = accountRepository.getValidKamereonAuth(vehicle.accountLocalId, forceRefreshJwt = true)
                fetchAndMerge(vehicle, existing, caps, freshAuth)
            } catch (retryErr: AuthExpiredException) {
                accountRepository.markAccountAuthExpired(vehicle.accountLocalId, retryErr.userMessage)
                saveErrorOnSnapshot(existing, retryErr.userMessage, isNetwork = false)
                RefreshOutcome(false, retryErr.userMessage, authExpired = true)
            } catch (retryErr: SpringApiException) {
                val isNet = retryErr is NetworkException
                saveErrorOnSnapshot(existing, retryErr.userMessage, isNetwork = isNet)
                RefreshOutcome(false, retryErr.userMessage, isNetworkError = isNet)
            }
        }
    }

    private suspend fun fetchAndMerge(
        vehicle: VehicleEntity,
        existing: VehicleSnapshotEntity,
        caps: cz.daciaspring.app.data.api.VehicleCapabilities,
        auth: KamereonAuthContext
    ): RefreshOutcome = supervisorScope {
        val batteryDeferred = async {
            runCatching { kamereonClient.getBatteryStatus(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val socDeferred = async {
            if (caps.supportsSocLevels) {
                runCatching { kamereonClient.getSocLevels(auth, vehicle.kamereonAccountId, vehicle.vin) }
            } else {
                Result.success(null)
            }
        }
        val cockpitDeferred = async {
            runCatching { kamereonClient.getCockpit(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val locationDeferred = async {
            runCatching { kamereonClient.getLocation(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val hvacDeferred = async {
            runCatching { kamereonClient.getHvacStatus(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val evSettingsDeferred = async {
            if (caps.supportsEvSettingsSchedule) {
                runCatching { kamereonClient.getEvSettingsRaw(auth, vehicle.kamereonAccountId, vehicle.vin) }
            } else {
                Result.success(null)
            }
        }

        val batteryRes = batteryDeferred.await()
        val socRes = socDeferred.await()
        val cockpitRes = cockpitDeferred.await()
        val locationRes = locationDeferred.await()
        val hvacRes = hvacDeferred.await()
        val evSettingsRes = evSettingsDeferred.await()

        // If any call reports AuthExpiredException, propagate so outer handler refreshes JWT once
        val allFailures = listOfNotNull(
            batteryRes.exceptionOrNull(),
            socRes.exceptionOrNull(),
            cockpitRes.exceptionOrNull(),
            locationRes.exceptionOrNull(),
            hvacRes.exceptionOrNull(),
            evSettingsRes.exceptionOrNull()
        )
        allFailures.firstOrNull { it is AuthExpiredException }?.let { throw it }

        val battery = batteryRes.getOrNull()
        val soc = socRes.getOrNull()
        val cockpit = cockpitRes.getOrNull()
        val location = locationRes.getOrNull()
        val hvac = hvacRes.getOrNull()
        val evSettingsRaw = evSettingsRes.getOrNull()

        val anySuccess = battery != null || soc != null || cockpit != null ||
            location != null || hvac != null || evSettingsRaw != null
        val powerKw = battery?.chargingInstantaneousPower?.let { raw ->
            if (caps.reportsPowerInWatts) raw / 1000.0 else raw
        }

        val primaryFailure = batteryRes.exceptionOrNull() ?: allFailures.firstOrNull()
        val errorMsg = if (!anySuccess) {
            (primaryFailure as? SpringApiException)?.userMessage
                ?: primaryFailure?.localizedMessage
                ?: "Nepodařilo se načíst data vozidla."
        } else if (batteryRes.isFailure) {
            (batteryRes.exceptionOrNull() as? SpringApiException)?.userMessage
        } else {
            null
        }
        val isNetworkErr = primaryFailure is NetworkException

        val merged = existing.copy(
            batteryLevel = battery?.batteryLevel ?: existing.batteryLevel,
            batteryAutonomyKm = battery?.batteryAutonomy ?: existing.batteryAutonomyKm,
            batteryTemperatureC = battery?.batteryTemperature ?: existing.batteryTemperatureC,
            batteryCapacityKwh = battery?.batteryCapacity ?: existing.batteryCapacityKwh,
            batteryAvailableEnergyKwh = battery?.batteryAvailableEnergy ?: existing.batteryAvailableEnergyKwh,
            plugStatus = battery?.plugStatus ?: existing.plugStatus,
            chargingStatus = battery?.chargingStatus ?: existing.chargingStatus,
            chargingInstantaneousPowerKw = if (battery != null) powerKw else existing.chargingInstantaneousPowerKw,
            chargingRemainingTimeMin = if (battery != null) battery.chargingRemainingTime else existing.chargingRemainingTimeMin,
            batteryTimestamp = battery?.timestamp ?: existing.batteryTimestamp,
            socMin = soc?.socMin ?: existing.socMin,
            socTarget = soc?.socTarget ?: existing.socTarget,
            socTimestamp = soc?.lastEnergyUpdateTimestamp ?: existing.socTimestamp,
            totalMileageKm = cockpit?.totalMileage ?: existing.totalMileageKm,
            gpsLatitude = location?.gpsLatitude ?: existing.gpsLatitude,
            gpsLongitude = location?.gpsLongitude ?: existing.gpsLongitude,
            locationTimestamp = location?.lastUpdateTime ?: existing.locationTimestamp,
            hvacStatus = hvac?.hvacStatus ?: existing.hvacStatus,
            internalTemperatureC = hvac?.internalTemperature ?: existing.internalTemperatureC,
            externalTemperatureC = hvac?.externalTemperature ?: existing.externalTemperatureC,
            hvacTimestamp = hvac?.lastUpdateTime ?: existing.hvacTimestamp,
            evSettingsJson = evSettingsRaw ?: existing.evSettingsJson,
            lastFetchedEpochMs = if (anySuccess) System.currentTimeMillis() else existing.lastFetchedEpochMs,
            lastRefreshError = errorMsg,
            lastRefreshErrorIsNetwork = isNetworkErr
        )
        dao.upsertSnapshot(merged)
        onSnapshotUpdated(vehicle.vin)

        RefreshOutcome(
            succeeded = anySuccess && batteryRes.isSuccess,
            errorMessage = errorMsg,
            isNetworkError = isNetworkErr
        )
    }

    fun parseEvSettingsOrNull(rawJson: String?): EvSettingsDto? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { kamereonClient.parseEvSettings(rawJson) }.getOrNull()
    }

    suspend fun refreshEvSettings(vin: String): EvSettingsDto {
        val vehicle = requireVehicle(vin)
        var rawJson = ""
        executeCommandWithAuthRetry(vehicle) { auth ->
            rawJson = kamereonClient.getEvSettingsRaw(auth, vehicle.kamereonAccountId, vin)
        }
        val parsed = kamereonClient.parseEvSettings(rawJson)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        dao.upsertSnapshot(existing.copy(evSettingsJson = rawJson))
        return parsed
    }

    suspend fun saveEvSettings(vin: String, updated: EvSettingsDto): EvSettingsDto {
        val vehicle = requireVehicle(vin)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        var mergedSentJson = ""
        executeCommandWithAuthRetry(vehicle) { auth ->
            // Prefer cached raw JSON; if absent, fetch current settings first so untouched fields stay preserved
            val baseRaw = existing.evSettingsJson ?: runCatching {
                kamereonClient.getEvSettingsRaw(auth, vehicle.kamereonAccountId, vin)
            }.getOrNull()
            val (sentJson, _) = kamereonClient.saveEvSettings(
                auth = auth,
                kamereonAccountId = vehicle.kamereonAccountId,
                vin = vin,
                baseRawJson = baseRaw,
                updated = updated
            )
            mergedSentJson = sentJson
        }
        dao.upsertSnapshot(existing.copy(evSettingsJson = mergedSentJson))
        onSnapshotUpdated(vin)
        return kamereonClient.parseEvSettings(mergedSentJson)
    }

    suspend fun setSocTarget(vin: String, targetPercent: Int): String {
        val vehicle = requireVehicle(vin)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        val socMin = (existing.socMin ?: ApiConstants.DEFAULT_SOC_MIN)
            .coerceIn(ApiConstants.MIN_SOC_MIN, ApiConstants.MAX_SOC_MIN)
        val snappedTarget = ((targetPercent + 2) / ApiConstants.SOC_STEP * ApiConstants.SOC_STEP)
            .coerceIn(ApiConstants.MIN_SOC_TARGET, ApiConstants.MAX_SOC_TARGET)

        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.setSocLevels(auth, vehicle.kamereonAccountId, vin, socMin, snappedTarget)
        }

        // Optimistically persist new limit so dashboard & widget reflect it immediately
        dao.upsertSnapshot(existing.copy(socMin = socMin, socTarget = snappedTarget))
        onSnapshotUpdated(vin)
        return "Limit nabíjení nastaven na $snappedTarget %"
    }

    suspend fun startCharging(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.startCharging(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz ke spuštění nabíjení byl odeslán do vozu."
    }

    suspend fun stopCharging(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.stopCharging(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz k zastavení nabíjení byl odeslán do vozu."
    }

    suspend fun startHvac(vin: String, targetTempC: Double): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.startHvac(auth, vehicle.kamereonAccountId, vin, targetTempC)
        }
        return "Předehřev / klimatizace spuštěna (${String.format("%.1f", targetTempC)} °C)."
    }

    suspend fun stopHvac(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.stopHvac(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz k zastavení klimatizace byl odeslán."
    }

    suspend fun triggerLights(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.triggerHornOrLights(auth, vehicle.kamereonAccountId, vin, "lights")
        }
        return "Příkaz k bliknutí světly byl odeslán."
    }

    suspend fun triggerHorn(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.triggerHornOrLights(auth, vehicle.kamereonAccountId, vin, "horn")
        }
        return "Příkaz k zatroubení byl odeslán."
    }

    suspend fun refreshLocation(vin: String): String {
        val vehicle = requireVehicle(vin)
        executeCommandWithAuthRetry(vehicle) { auth ->
            kamereonClient.refreshLocation(auth, vehicle.kamereonAccountId, vin)
        }
        delay(2000)
        runCatching { refreshVehicle(vin) }
        return "Požadavek na aktualizaci GPS polohy byl odeslán."
    }

    private suspend fun executeCommandWithAuthRetry(
        vehicle: VehicleEntity,
        block: suspend (KamereonAuthContext) -> Unit
    ) {
        val auth = accountRepository.getValidKamereonAuth(vehicle.accountLocalId)
        try {
            block(auth)
        } catch (e: AuthExpiredException) {
            logStore.log(
                category = LogCategory.AUTH,
                method = "AUTH",
                endpoint = "jwt-retry",
                message = "JWT odmítnut, zkouším obnovit token a opakovat příkaz."
            )
            val freshAuth = accountRepository.getValidKamereonAuth(vehicle.accountLocalId, forceRefreshJwt = true)
            block(freshAuth)
        }
    }

    private suspend fun requireVehicle(vin: String): VehicleEntity {
        return dao.getVehicleByVin(vin)
            ?: throw IllegalStateException("Vozidlo $vin nebylo nalezeno.")
    }

    private suspend fun saveErrorOnSnapshot(
        existing: VehicleSnapshotEntity,
        message: String,
        isNetwork: Boolean
    ) {
        dao.upsertSnapshot(
            existing.copy(
                lastRefreshError = message,
                lastRefreshErrorIsNetwork = isNetwork
            )
        )
    }
}
