package cz.daciaspring.app.data.repository

import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.AuthExpiredException
import cz.daciaspring.app.data.api.CommandInProgressException
import cz.daciaspring.app.data.api.DiagnosticLogStore
import cz.daciaspring.app.data.api.EndpointRegistry
import cz.daciaspring.app.data.api.KamereonAuthContext
import cz.daciaspring.app.data.api.KamereonClient
import cz.daciaspring.app.data.api.LogCategory
import cz.daciaspring.app.data.api.NetworkException
import cz.daciaspring.app.data.api.RateLimitGuard
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.EvProgramDto
import cz.daciaspring.app.data.api.dto.EvProgramType
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.local.ScheduleProfileEntity
import cz.daciaspring.app.data.local.SpringDao
import cz.daciaspring.app.data.local.VehicleEntity
import cz.daciaspring.app.data.local.VehicleHistoryPointEntity
import cz.daciaspring.app.data.local.VehicleSnapshotEntity
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import cz.daciaspring.app.util.SpringChargeCalculator
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class RefreshOutcome(
    val succeeded: Boolean,
    val errorMessage: String? = null,
    val isNetworkError: Boolean = false,
    val authExpired: Boolean = false,
    val skippedRateLimit: Boolean = false
)

class VehicleRepository(
    private val dao: SpringDao,
    private val accountRepository: AccountRepository,
    private val kamereonClient: KamereonClient,
    private val logStore: DiagnosticLogStore,
    private val rateLimitGuard: RateLimitGuard = RateLimitGuard(),
    private val onSnapshotUpdated: suspend (String) -> Unit = {}
) {
    private val commandLocks = ConcurrentHashMap<String, Mutex>()
    private val lastFullDetailsFetchMs = ConcurrentHashMap<String, Long>()

    fun observeVehicles(): Flow<List<VehicleWithSnapshot>> = dao.observeVehiclesWithSnapshots()

    suspend fun getVehicles(): List<VehicleWithSnapshot> = dao.getVehiclesWithSnapshots()

    suspend fun getVehicle(vin: String): VehicleWithSnapshot? = dao.getVehicleWithSnapshot(vin)

    suspend fun renameVehicle(vin: String, customName: String?) {
        dao.updateVehicleCustomName(vin, customName?.trim()?.takeIf { it.isNotEmpty() })
        onSnapshotUpdated(vin)
    }

    /**
     * Ultra-lean 1-request refresh (battery-status only) designed for home screen widget updates.
     */
    suspend fun refreshBatteryOnly(vin: String): RefreshOutcome {
        if (rateLimitGuard.isBlocked()) {
            return RefreshOutcome(false, rateLimitGuard.state.value.reason, skippedRateLimit = true)
        }
        val vehicle = dao.getVehicleByVin(vin)
            ?: return RefreshOutcome(false, "Vozidlo nebylo nalezeno.")
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        val caps = EndpointRegistry.capabilitiesFor(vehicle.modelCode)

        return try {
            var battery: cz.daciaspring.app.data.api.dto.BatteryStatusAttributesDto? = null
            executeWithAuthRetryOnce(vehicle) { auth ->
                battery = kamereonClient.getBatteryStatus(auth, vehicle.kamereonAccountId, vin)
            }
            val powerKw = battery?.chargingInstantaneousPower?.let { raw ->
                if (caps.reportsPowerInWatts) raw / 1000.0 else raw
            }
            val merged = existing.copy(
                batteryLevel = battery?.batteryLevel ?: existing.batteryLevel,
                batteryAutonomyKm = battery?.batteryAutonomy ?: existing.batteryAutonomyKm,
                batteryTemperatureC = battery?.batteryTemperature ?: existing.batteryTemperatureC,
                batteryCapacityKwh = battery?.batteryCapacity ?: existing.batteryCapacityKwh,
                batteryAvailableEnergyKwh = battery?.batteryAvailableEnergy ?: existing.batteryAvailableEnergyKwh,
                plugStatus = battery?.plugStatus ?: existing.plugStatus,
                chargingStatus = battery?.chargingStatus ?: existing.chargingStatus,
                chargingInstantaneousPowerKw = if (battery != null) powerKw else existing.chargingInstantaneousPowerKw,
                chargingRemainingTimeMin = if (battery != null) battery?.chargingRemainingTime else existing.chargingRemainingTimeMin,
                batteryTimestamp = battery?.timestamp ?: existing.batteryTimestamp,
                lastFetchedEpochMs = if (battery != null) System.currentTimeMillis() else existing.lastFetchedEpochMs,
                lastRefreshError = null,
                lastRefreshErrorIsNetwork = false
            )
            dao.upsertSnapshot(merged)
            if (battery != null) {
                recordHistorySnapshotIfChanged(merged)
            }
            onSnapshotUpdated(vin)
            RefreshOutcome(succeeded = battery != null)
        } catch (e: AuthExpiredException) {
            saveErrorOnSnapshot(existing, e.userMessage, isNetwork = false)
            RefreshOutcome(false, e.userMessage, authExpired = true)
        } catch (e: SpringApiException) {
            val isNet = e is NetworkException
            saveErrorOnSnapshot(existing, e.userMessage, isNetwork = isNet)
            RefreshOutcome(false, e.userMessage, isNetworkError = isNet)
        }
    }

    /**
     * Cache-first refresh.
     * - When fullRefresh = false (automatic background refresh), fetches ONLY battery-status + hvac-status
     *   (2 requests instead of 6), and only fetches slow-changing endpoints (cockpit, location, soc-levels,
     *   ev/settings) if they haven't been refreshed in the last 30 minutes.
     * - When fullRefresh = true (explicit manual pull-to-refresh), fetches all supported endpoints.
     */
    suspend fun refreshVehicle(vin: String, fullRefresh: Boolean = true): RefreshOutcome {
        if (!fullRefresh && rateLimitGuard.isBlocked()) {
            return RefreshOutcome(false, rateLimitGuard.state.value.reason, skippedRateLimit = true)
        }
        val vehicle = dao.getVehicleByVin(vin)
            ?: return RefreshOutcome(false, "Vozidlo nebylo nalezeno.")

        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        val caps = EndpointRegistry.capabilitiesFor(vehicle.modelCode)
        val nowMs = System.currentTimeMillis()
        val lastDetails = lastFullDetailsFetchMs[vin] ?: 0L
        val includeSlowEndpoints = fullRefresh ||
            existing.totalMileageKm == null ||
            (nowMs - lastDetails) > FULL_DETAILS_TTL_MS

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
            fetchAndMerge(vehicle, existing, caps, auth, includeSlowEndpoints)
        } catch (e: AuthExpiredException) {
            try {
                val freshAuth = accountRepository.getValidKamereonAuth(vehicle.accountLocalId, forceRefreshJwt = true)
                fetchAndMerge(vehicle, existing, caps, freshAuth, includeSlowEndpoints)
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
        auth: KamereonAuthContext,
        includeSlowEndpoints: Boolean
    ): RefreshOutcome = supervisorScope {
        val batteryDeferred = async {
            runCatching { kamereonClient.getBatteryStatus(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val hvacDeferred = async {
            runCatching { kamereonClient.getHvacStatus(auth, vehicle.kamereonAccountId, vehicle.vin) }
        }
        val socDeferred = async {
            if (includeSlowEndpoints && caps.supportsSocLevels) {
                runCatching { kamereonClient.getSocLevels(auth, vehicle.kamereonAccountId, vehicle.vin) }
            } else {
                Result.success(null)
            }
        }
        val cockpitDeferred = async {
            if (includeSlowEndpoints) {
                runCatching { kamereonClient.getCockpit(auth, vehicle.kamereonAccountId, vehicle.vin) }
            } else {
                Result.success(null)
            }
        }
        val locationDeferred = async {
            if (includeSlowEndpoints) {
                runCatching { kamereonClient.getLocation(auth, vehicle.kamereonAccountId, vehicle.vin) }
            } else {
                Result.success(null)
            }
        }
        val evSettingsDeferred = async {
            if (includeSlowEndpoints && caps.supportsEvSettingsSchedule) {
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
        if (includeSlowEndpoints && (cockpit != null || location != null || soc != null || evSettingsRaw != null)) {
            lastFullDetailsFetchMs[vehicle.vin] = System.currentTimeMillis()
        }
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
        if (anySuccess) {
            recordHistorySnapshotIfChanged(merged)
        }
        onSnapshotUpdated(vehicle.vin)

        RefreshOutcome(
            succeeded = anySuccess && batteryRes.isSuccess,
            errorMessage = errorMsg,
            isNetworkError = isNetworkErr
        )
    }

    fun observeHistory(vin: String): Flow<List<VehicleHistoryPointEntity>> = dao.observeHistory(vin)

    fun observeScheduleProfiles(): Flow<List<ScheduleProfileEntity>> = dao.observeScheduleProfiles()

    suspend fun ensureDefaultScheduleProfiles() {
        if (dao.countScheduleProfiles() > 0) return
        val now = System.currentTimeMillis()
        val winterPrograms = listOf(
            EvProgramDto(
                programActivationStatus = true,
                programType = EvProgramType.CHARGE_AND_PRECONDITIONING.wireValue,
                programDepartureTime = "06:45",
                programActivationMonday = true,
                programActivationTuesday = true,
                programActivationWednesday = true,
                programActivationThursday = true,
                programActivationFriday = true,
                programActivationSaturday = false,
                programActivationSunday = false
            ),
            EvProgramDto(
                programActivationStatus = true,
                programType = EvProgramType.CHARGE_AND_PRECONDITIONING.wireValue,
                programDepartureTime = "09:00",
                programActivationMonday = false,
                programActivationTuesday = false,
                programActivationWednesday = false,
                programActivationThursday = false,
                programActivationFriday = false,
                programActivationSaturday = true,
                programActivationSunday = true
            )
        )
        val summerPrograms = listOf(
            EvProgramDto(
                programActivationStatus = true,
                programType = EvProgramType.CHARGE.wireValue,
                programDepartureTime = "07:00",
                programActivationMonday = true,
                programActivationTuesday = true,
                programActivationWednesday = true,
                programActivationThursday = true,
                programActivationFriday = true,
                programActivationSaturday = true,
                programActivationSunday = true
            )
        )
        val defaults = listOf(
            ScheduleProfileEntity(
                id = "preset_winter_hdo",
                name = "Zima – HDO + předehřev",
                chargeModeRq = "SCHEDULED",
                chargeTimeStart = "22:00",
                chargeDuration = 480,
                programsJson = profileJson.encodeToString(winterPrograms),
                createdAtEpochMs = now
            ),
            ScheduleProfileEntity(
                id = "preset_summer_night",
                name = "Léto – noční nabíjení",
                chargeModeRq = "SCHEDULED",
                chargeTimeStart = "22:00",
                chargeDuration = 480,
                programsJson = profileJson.encodeToString(summerPrograms),
                createdAtEpochMs = now + 1L
            ),
            ScheduleProfileEntity(
                id = "preset_immediate",
                name = "Ihned bez plánů",
                chargeModeRq = "ALWAYS",
                chargeTimeStart = "00:00",
                chargeDuration = 480,
                programsJson = profileJson.encodeToString(emptyList<EvProgramDto>()),
                createdAtEpochMs = now + 2L
            )
        )
        dao.insertScheduleProfiles(defaults)
    }

    suspend fun saveScheduleProfile(name: String, settings: EvSettingsDto) {
        val cleanName = name.trim().ifEmpty { "Můj profil" }
        val entity = ScheduleProfileEntity(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            chargeModeRq = settings.chargeModeRq,
            chargeTimeStart = settings.chargeTimeStart,
            chargeDuration = settings.chargeDuration,
            programsJson = profileJson.encodeToString(settings.programs),
            createdAtEpochMs = System.currentTimeMillis()
        )
        dao.upsertScheduleProfile(entity)
    }

    suspend fun deleteScheduleProfile(id: String) {
        dao.deleteScheduleProfile(id)
    }

    fun decodeProfileToEvSettings(profile: ScheduleProfileEntity, base: EvSettingsDto): EvSettingsDto {
        val programs = runCatching {
            profileJson.decodeFromString<List<EvProgramDto>>(profile.programsJson)
        }.getOrDefault(emptyList())
        return base.copy(
            chargeModeRq = profile.chargeModeRq,
            chargeTimeStart = profile.chargeTimeStart,
            chargeDuration = profile.chargeDuration,
            programs = programs
        )
    }

    private suspend fun recordHistorySnapshotIfChanged(snapshot: VehicleSnapshotEntity) {
        val hasUsefulData = snapshot.batteryLevel != null || snapshot.totalMileageKm != null
        if (!hasUsefulData) return
        val nowMs = System.currentTimeMillis()
        val latest = dao.getLatestHistoryPoint(snapshot.vin)
        val shouldInsert = if (latest == null) {
            true
        } else {
            val socChanged = snapshot.batteryLevel != null && snapshot.batteryLevel != latest.batteryLevel
            val autonomyChanged = snapshot.batteryAutonomyKm != null &&
                latest.batteryAutonomyKm != null &&
                abs(snapshot.batteryAutonomyKm - latest.batteryAutonomyKm) >= 3
            val mileageChanged = snapshot.totalMileageKm != null &&
                latest.totalMileageKm != null &&
                abs(snapshot.totalMileageKm - latest.totalMileageKm) >= 1.0
            val ageMs = nowMs - latest.recordedAtEpochMs
            socChanged || autonomyChanged || mileageChanged || ageMs >= HISTORY_HEARTBEAT_MS
        }
        if (shouldInsert) {
            val fullRange = SpringChargeCalculator.estimateFullRangeKm(
                snapshot.batteryLevel,
                snapshot.batteryAutonomyKm
            )
            dao.insertHistoryPoint(
                VehicleHistoryPointEntity(
                    vin = snapshot.vin,
                    recordedAtEpochMs = nowMs,
                    batteryLevel = snapshot.batteryLevel,
                    batteryAutonomyKm = snapshot.batteryAutonomyKm,
                    totalMileageKm = snapshot.totalMileageKm,
                    estimatedFullRangeKm = fullRange
                )
            )
            dao.pruneHistoryOlderThan(nowMs - HISTORY_RETENTION_MS)
        }
    }

    fun parseEvSettingsOrNull(rawJson: String?): EvSettingsDto? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { kamereonClient.parseEvSettings(rawJson) }.getOrNull()
    }

    suspend fun refreshEvSettings(vin: String): EvSettingsDto {
        val vehicle = requireVehicle(vin)
        var rawJson = ""
        executeWithAuthRetryOnce(vehicle) { auth ->
            rawJson = kamereonClient.getEvSettingsRaw(auth, vehicle.kamereonAccountId, vin)
        }
        val parsed = kamereonClient.parseEvSettings(rawJson)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        dao.upsertSnapshot(existing.copy(evSettingsJson = rawJson))
        return parsed
    }

    suspend fun saveEvSettings(
        vin: String,
        updated: EvSettingsDto,
        onProgress: (String) -> Unit = {}
    ): EvSettingsDto {
        val vehicle = requireVehicle(vin)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        var mergedSentJson = ""
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Ukládám časy nabíjení do vozu…",
            onProgress = onProgress
        ) { auth ->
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

    suspend fun setSocTarget(
        vin: String,
        targetPercent: Int,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        val existing = dao.getSnapshot(vin) ?: VehicleSnapshotEntity(vin = vin)
        val socMin = (existing.socMin ?: ApiConstants.DEFAULT_SOC_MIN)
            .coerceIn(ApiConstants.MIN_SOC_MIN, ApiConstants.MAX_SOC_MIN)
        val snappedTarget = ((targetPercent + 2) / ApiConstants.SOC_STEP * ApiConstants.SOC_STEP)
            .coerceIn(ApiConstants.MIN_SOC_TARGET, ApiConstants.MAX_SOC_TARGET)

        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Nastavuji limit nabíjení na $snappedTarget %…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.setSocLevels(auth, vehicle.kamereonAccountId, vin, socMin, snappedTarget)
        }

        // Optimistically persist new limit so dashboard & widget reflect it immediately
        dao.upsertSnapshot(existing.copy(socMin = socMin, socTarget = snappedTarget))
        onSnapshotUpdated(vin)
        return "Limit nabíjení nastaven na $snappedTarget %"
    }

    suspend fun startCharging(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Spouštím nabíjení…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.startCharging(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz ke spuštění nabíjení byl odeslán do vozu."
    }

    suspend fun stopCharging(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Zastavuji nabíjení…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.stopCharging(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz k zastavení nabíjení byl odeslán do vozu."
    }

    suspend fun startHvac(
        vin: String,
        targetTempC: Double,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        val caps = EndpointRegistry.capabilitiesFor(vehicle.modelCode)
        val effectiveTemp = if (caps.supportsHvacTargetTemperature) targetTempC else 21.0
        val label = if (caps.supportsHvacTargetTemperature) {
            "Spouštím předehřev (${String.format("%.1f", effectiveTemp)} °C)…"
        } else {
            "Spouštím předehřev kabiny…"
        }
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = label,
            onProgress = onProgress
        ) { auth ->
            kamereonClient.startHvac(auth, vehicle.kamereonAccountId, vin, effectiveTemp)
        }
        return if (caps.supportsHvacTargetTemperature) {
            "Předehřev / klimatizace spuštěna (${String.format("%.1f", effectiveTemp)} °C)."
        } else {
            "Příkaz ke spuštění předehřevu kabiny byl odeslán do vozu."
        }
    }

    suspend fun stopHvac(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Zastavuji klimatizaci…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.stopHvac(auth, vehicle.kamereonAccountId, vin, vehicle.modelCode)
        }
        return "Příkaz k zastavení klimatizace byl odeslán."
    }

    suspend fun triggerLights(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Odesílám bliknutí světly…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.triggerHornOrLights(auth, vehicle.kamereonAccountId, vin, "lights")
        }
        return "Příkaz k bliknutí světly byl odeslán."
    }

    suspend fun triggerHorn(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Odesílám zatroubení…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.triggerHornOrLights(auth, vehicle.kamereonAccountId, vin, "horn")
        }
        return "Příkaz k zatroubení byl odeslán."
    }

    suspend fun refreshLocation(
        vin: String,
        onProgress: (String) -> Unit = {}
    ): String {
        val vehicle = requireVehicle(vin)
        executeVehicleCommand(
            vehicle = vehicle,
            actionLabel = "Aktualizuji GPS polohu…",
            onProgress = onProgress
        ) { auth ->
            kamereonClient.refreshLocation(auth, vehicle.kamereonAccountId, vin)
        }
        delay(2000)
        runCatching { refreshVehicle(vin) }
        return "Požadavek na aktualizaci GPS polohy byl odeslán."
    }

    /**
     * Runs vehicle write commands sequentially per VIN and automatically retries with a live
     * countdown when Dacia/Renault returns 409/409100/409001 ("previous command still in progress").
     */
    private suspend fun executeVehicleCommand(
        vehicle: VehicleEntity,
        actionLabel: String,
        onProgress: (String) -> Unit,
        block: suspend (KamereonAuthContext) -> Unit
    ) {
        val mutex = commandLocks.computeIfAbsent(vehicle.vin) { Mutex() }
        if (mutex.isLocked) {
            onProgress("Čekám na dokončení předchozího příkazu…")
        }
        mutex.withLock {
            // Gentle retry: max 2 automatic retries (12 s, 20 s) so we never spam Dacia servers
            val retryDelaysSec = intArrayOf(12, 20)
            var attempt = 0
            while (true) {
                onProgress(
                    if (attempt == 0) actionLabel
                    else "$actionLabel (pokus ${attempt + 1}/${retryDelaysSec.size + 1})"
                )
                try {
                    executeWithAuthRetryOnce(vehicle, block)
                    return
                } catch (busy: CommandInProgressException) {
                    if (attempt >= retryDelaysSec.size) {
                        throw busy
                    }
                    val waitSec = retryDelaysSec[attempt]
                    logStore.log(
                        category = LogCategory.COMMAND,
                        method = "QUEUE",
                        endpoint = vehicle.vin,
                        message = "Server zpracovává předchozí požadavek (${busy.errorCode}), opakuji za ${waitSec} s (pokus ${attempt + 1}/${retryDelaysSec.size})."
                    )
                    for (remaining in waitSec downTo 1) {
                        onProgress(
                            "Vůz ještě zpracovává předchozí požadavek – automaticky zkusím znovu za $remaining s (${attempt + 1}/${retryDelaysSec.size})…"
                        )
                        delay(1000L)
                    }
                    attempt++
                }
            }
        }
    }

    private suspend fun executeWithAuthRetryOnce(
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

    companion object {
        private const val FULL_DETAILS_TTL_MS = 30 * 60_000L
        private const val HISTORY_HEARTBEAT_MS = 6L * 3_600_000L
        private const val HISTORY_RETENTION_MS = 180L * 24 * 3_600_000L
        private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
