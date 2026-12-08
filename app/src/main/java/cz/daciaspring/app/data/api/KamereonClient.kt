package cz.daciaspring.app.data.api

import cz.daciaspring.app.data.api.dto.BatteryStatusAttributesDto
import cz.daciaspring.app.data.api.dto.CockpitAttributesDto
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.api.dto.HvacStatusAttributesDto
import cz.daciaspring.app.data.api.dto.KamereonDataWrapperDto
import cz.daciaspring.app.data.api.dto.KamereonErrorDto
import cz.daciaspring.app.data.api.dto.KamereonErrorEnvelopeDto
import cz.daciaspring.app.data.api.dto.KamereonPersonResponseDto
import cz.daciaspring.app.data.api.dto.KamereonVehiclesResponseDto
import cz.daciaspring.app.data.api.dto.LocationAttributesDto
import cz.daciaspring.app.data.api.dto.SocLevelsDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class KamereonAuthContext(
    val rootUrl: String,
    val apiKey: String,
    val country: String,
    val gigyaJwt: String
)

class KamereonClient(
    private val logStore: DiagnosticLogStore,
    private val httpClient: OkHttpClient = GigyaClient.defaultOkHttpClient(),
    private val rateLimitGuard: RateLimitGuard = RateLimitGuard()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val vndApiJsonMediaType = "application/vnd.api+json; charset=utf-8".toMediaType()

    suspend fun getPerson(
        auth: KamereonAuthContext,
        personId: String
    ): KamereonPersonResponseDto {
        val text = executeWithRetry(
            auth = auth,
            method = "GET",
            path = "/commerce/v1/persons/$personId",
            category = LogCategory.API
        )
        return decodeAndValidate(text)
    }

    suspend fun getAccountVehicles(
        auth: KamereonAuthContext,
        kamereonAccountId: String
    ): KamereonVehiclesResponseDto {
        val text = executeWithRetry(
            auth = auth,
            method = "GET",
            path = "/commerce/v1/accounts/$kamereonAccountId/vehicles",
            category = LogCategory.API
        )
        return decodeAndValidate(text)
    }

    suspend fun getBatteryStatus(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): BatteryStatusAttributesDto? {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.BATTERY_STATUS)
        val text = executeWithRetry(auth, "GET", path, category = LogCategory.API)
        val dto = decodeAndValidate<KamereonDataWrapperDto<BatteryStatusAttributesDto>>(text)
        return dto.data?.attributes
    }

    suspend fun getSocLevels(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): SocLevelsDto {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.SOC_LEVELS)
        val text = executeWithRetry(auth, "GET", path, category = LogCategory.API)
        return decodeAndValidate(text)
    }

    suspend fun setSocLevels(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        socMin: Int,
        socTarget: Int
    ): String {
        val clampedMin = socMin.coerceIn(ApiConstants.MIN_SOC_MIN, ApiConstants.MAX_SOC_MIN)
        val clampedTarget = socTarget.coerceIn(ApiConstants.MIN_SOC_TARGET, ApiConstants.MAX_SOC_TARGET)
        val payload = buildJsonObject {
            put("socMin", clampedMin)
            put("socTarget", clampedTarget)
        }
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.SOC_LEVELS)
        return executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = json.encodeToString(payload),
            category = LogCategory.COMMAND
        )
    }

    suspend fun getCockpit(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): CockpitAttributesDto? {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.COCKPIT)
        val text = executeWithRetry(auth, "GET", path, category = LogCategory.API)
        val dto = decodeAndValidate<KamereonDataWrapperDto<CockpitAttributesDto>>(text)
        return dto.data?.attributes
    }

    suspend fun getLocation(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): LocationAttributesDto? {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.LOCATION)
        val text = executeWithRetry(auth, "GET", path, category = LogCategory.API)
        val dto = decodeAndValidate<KamereonDataWrapperDto<LocationAttributesDto>>(text)
        return dto.data?.attributes
    }

    suspend fun refreshLocation(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): String {
        val payload = buildJsonObject {
            putJsonObject("data") {
                put("type", "RefreshLocation")
            }
        }
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.ACTION_REFRESH_LOCATION)
        return executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = json.encodeToString(payload),
            category = LogCategory.COMMAND
        )
    }

    suspend fun getHvacStatus(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): HvacStatusAttributesDto? {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.HVAC_STATUS)
        val text = executeWithRetry(auth, "GET", path, category = LogCategory.API)
        val dto = decodeAndValidate<KamereonDataWrapperDto<HvacStatusAttributesDto>>(text)
        return dto.data?.attributes
    }

    suspend fun startHvac(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        targetTemperature: Double = 21.0
    ): String {
        val payload = buildJsonObject {
            putJsonObject("data") {
                put("type", "HvacStart")
                putJsonObject("attributes") {
                    put("action", "start")
                    put("targetTemperature", targetTemperature)
                }
            }
        }
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.ACTION_HVAC_START)
        return executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = json.encodeToString(payload),
            category = LogCategory.COMMAND
        )
    }

    suspend fun stopHvac(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        modelCode: String?
    ): String {
        val caps = EndpointRegistry.capabilitiesFor(modelCode)
        val payload = buildJsonObject {
            putJsonObject("data") {
                put("type", "HvacStart")
                putJsonObject("attributes") {
                    put("action", caps.hvacStopAction.wireValue)
                }
            }
        }
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.ACTION_HVAC_START)
        return executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = json.encodeToString(payload),
            category = LogCategory.COMMAND
        )
    }

    /**
     * Starts charging using the model-appropriate endpoint.
     * On Dacia Spring 2024-2025 (XBG2VE), uses KCM ev/settings:
     *   1) GET /kcm/v1/vehicles/{vin}/ev/settings
     *   2) Disable all entries in programs[] (programActivationStatus = false)
     *   3) POST modified JSON back to /kcm/v1/vehicles/{vin}/ev/settings
     */
    suspend fun startCharging(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        modelCode: String?
    ): String {
        val caps = EndpointRegistry.capabilitiesFor(modelCode)
        return when (caps.chargeStartMode) {
            ChargeStartMode.KCM_SETTINGS -> {
                val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.EV_SETTINGS)
                val currentText = executeWithRetry(auth, "GET", path, category = LogCategory.COMMAND)
                val modifiedPayload = disableAllScheduledPrograms(currentText)
                executeOnce(
                    auth = auth,
                    method = "POST",
                    path = path,
                    jsonBody = modifiedPayload,
                    category = LogCategory.COMMAND
                )
            }
            ChargeStartMode.KCM_PAUSE_RESUME -> {
                val path = EndpointRegistry.buildPath(
                    kamereonAccountId,
                    vin,
                    EndpointRegistry.ACTION_CHARGE_PAUSE_RESUME_KCM
                )
                val payload = buildJsonObject {
                    putJsonObject("data") {
                        put("type", "ChargePauseResume")
                        putJsonObject("attributes") { put("action", "resume") }
                    }
                }
                executeOnce(auth, "POST", path, json.encodeToString(payload), LogCategory.COMMAND)
            }
            ChargeStartMode.KCM_START -> {
                val path = EndpointRegistry.buildPath(
                    kamereonAccountId,
                    vin,
                    EndpointRegistry.ACTION_CHARGE_START_KCM
                )
                val payload = buildJsonObject {
                    putJsonObject("data") {
                        put("type", "ChargingStart")
                        putJsonObject("attributes") { put("action", "start") }
                    }
                }
                executeOnce(auth, "POST", path, json.encodeToString(payload), LogCategory.COMMAND)
            }
            ChargeStartMode.KCA_DEFAULT -> {
                val path = EndpointRegistry.buildPath(
                    kamereonAccountId,
                    vin,
                    EndpointRegistry.ACTION_CHARGE_START_KCA
                )
                val payload = buildJsonObject {
                    putJsonObject("data") {
                        put("type", "ChargingStart")
                        putJsonObject("attributes") { put("action", "start") }
                    }
                }
                executeOnce(auth, "POST", path, json.encodeToString(payload), LogCategory.COMMAND)
            }
        }
    }

    suspend fun stopCharging(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        modelCode: String?
    ): String {
        val caps = EndpointRegistry.capabilitiesFor(modelCode)
        if (!caps.supportsChargeStop) {
            throw UnsupportedEndpointException("actions/charge-stop", modelCode)
        }
        val path = EndpointRegistry.buildPath(
            kamereonAccountId,
            vin,
            EndpointRegistry.ACTION_CHARGE_PAUSE_RESUME_KCM
        )
        val payload = buildJsonObject {
            putJsonObject("data") {
                put("type", "ChargePauseResume")
                putJsonObject("attributes") { put("action", "pause") }
            }
        }
        return executeOnce(auth, "POST", path, json.encodeToString(payload), LogCategory.COMMAND)
    }

    suspend fun triggerHornOrLights(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        target: String // "lights" or "horn"
    ): String {
        val payload = buildJsonObject {
            putJsonObject("data") {
                put("type", "HornLights")
                putJsonObject("attributes") {
                    put("action", "start")
                    put("target", target)
                }
            }
        }
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.ACTION_HORN_LIGHTS)
        return executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = json.encodeToString(payload),
            category = LogCategory.COMMAND
        )
    }

    suspend fun getEvSettingsRaw(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String
    ): String {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.EV_SETTINGS)
        return executeWithRetry(auth, "GET", path, category = LogCategory.API)
    }

    fun parseEvSettings(rawJson: String): EvSettingsDto {
        return try {
            json.decodeFromString<EvSettingsDto>(rawJson)
        } catch (e: Exception) {
            throw ServerApiException(
                httpCode = null,
                errorCode = null,
                userMessage = "Neočekávaný formát plánů nabíjení (ev/settings).",
                technicalDetail = e.message,
                cause = e
            )
        }
    }

    /**
     * Merges updated charging mode, window, and programs[] into the vehicle's latest raw ev/settings JSON
     * so all untouched vehicle-specific fields (e.g. delegatedActivated, heated seats/wheel) remain intact.
     */
    internal fun mergeEvSettingsPayload(baseRawJson: String?, updated: EvSettingsDto): String {
        val baseMap = if (!baseRawJson.isNullOrBlank()) {
            runCatching { json.parseToJsonElement(baseRawJson).jsonObject.toMutableMap() }
                .getOrElse { mutableMapOf() }
        } else {
            mutableMapOf()
        }

        // Preserve any extra fields from the car, overwrite the edited schedule fields
        baseMap.putIfAbsent("delegatedActivated", JsonPrimitive(updated.delegatedActivated ?: false))
        baseMap["chargeModeRq"] = JsonPrimitive(updated.chargeModeRq)
        baseMap["chargeTimeStart"] = JsonPrimitive(updated.chargeTimeStart)
        baseMap["chargeDuration"] = JsonPrimitive(updated.chargeDuration)
        updated.preconditioningTemperature?.let {
            baseMap["preconditioningTemperature"] = JsonPrimitive(it)
        }
        baseMap["programs"] = json.encodeToJsonElement(updated.programs)
        return json.encodeToString(JsonObject(baseMap))
    }

    suspend fun saveEvSettings(
        auth: KamereonAuthContext,
        kamereonAccountId: String,
        vin: String,
        baseRawJson: String?,
        updated: EvSettingsDto
    ): Pair<String, String> {
        val path = EndpointRegistry.buildPath(kamereonAccountId, vin, EndpointRegistry.EV_SETTINGS)
        val mergedJson = mergeEvSettingsPayload(baseRawJson, updated)
        val response = executeOnce(
            auth = auth,
            method = "POST",
            path = path,
            jsonBody = mergedJson,
            category = LogCategory.COMMAND
        )
        return mergedJson to response
    }

    /**
     * Pure helper mirroring renault-api's kcm-settings charge start logic:
     * keeps every field of GET /ev/settings intact and sets programActivationStatus=false on all programs.
     */
    internal fun disableAllScheduledPrograms(evSettingsJson: String): String {
        val rootObj = try {
            json.parseToJsonElement(evSettingsJson).jsonObject
        } catch (e: Exception) {
            throw ServerApiException(
                httpCode = null,
                errorCode = null,
                userMessage = "Neočekávaný formát odpovědi z ev/settings.",
                technicalDetail = e.message,
                cause = e
            )
        }

        val updatedMap = rootObj.toMutableMap()
        val existingPrograms = rootObj["programs"]
        if (existingPrograms is JsonArray) {
            val disabledPrograms = JsonArray(
                existingPrograms.map { element ->
                    if (element is JsonObject) {
                        val mutableProgram = element.toMutableMap()
                        mutableProgram["programActivationStatus"] = JsonPrimitive(false)
                        JsonObject(mutableProgram)
                    } else {
                        element
                    }
                }
            )
            updatedMap["programs"] = disabledPrograms
        }
        return json.encodeToString(JsonObject(updatedMap))
    }

    private suspend fun executeWithRetry(
        auth: KamereonAuthContext,
        method: String,
        path: String,
        category: LogCategory,
        maxRetries: Int = 1
    ): String {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt <= maxRetries) {
            try {
                return executeOnce(auth, method, path, null, category)
            } catch (e: NetworkException) {
                lastError = e
                if (attempt == maxRetries) throw e
            }
            // Never automatically retry HTTP 4xx/5xx/429 server errors so we never amplify load or trigger lockouts.
            attempt++
            delay(800L)
        }
        throw lastError ?: NetworkException()
    }

    private suspend fun executeOnce(
        auth: KamereonAuthContext,
        method: String,
        path: String,
        jsonBody: String?,
        category: LogCategory
    ): String = withContext(Dispatchers.IO) {
        val url = "${auth.rootUrl.trimEnd('/')}$path"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("country", auth.country)
            .build()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/vnd.api+json")
            .header("apikey", auth.apiKey)
            .header("x-gigya-id_token", auth.gigyaJwt)

        if (method == "POST") {
            val body = (jsonBody ?: "{}").toRequestBody(vndApiJsonMediaType)
            reqBuilder.post(body)
        } else {
            reqBuilder.get()
        }

        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val duration = System.currentTimeMillis() - startMs
                val responseText = response.body?.string().orEmpty()
                val shortEndpoint = "$path?country=${auth.country}"

                logStore.log(
                    category = if (response.isSuccessful) category else LogCategory.ERROR,
                    method = method,
                    endpoint = shortEndpoint,
                    statusCode = response.code,
                    durationMs = duration,
                    requestBody = jsonBody,
                    responseBody = responseText
                )

                // Check for structured Kamereon errors first even when HTTP status is 4xx/5xx/200
                checkKamereonErrors(response.code, responseText)

                if (response.code == 401) {
                    throw AuthExpiredException(
                        technicalDetail = "Kamereon HTTP 401 on $shortEndpoint"
                    )
                }
                if (!response.isSuccessful) {
                    throw mapHttpStatusToException(response.code, null, responseText)
                }

                responseText
            }
        } catch (e: IOException) {
            logStore.log(
                category = LogCategory.ERROR,
                method = method,
                endpoint = path,
                durationMs = System.currentTimeMillis() - startMs,
                requestBody = jsonBody,
                message = "Síťová chyba: ${e.javaClass.simpleName}: ${e.message}"
            )
            val msg = when (e) {
                is UnknownHostException -> "Bez připojení k internetu nebo nelze kontaktovat server Dacia/Renault."
                is SocketTimeoutException -> "Server Dacia/Renault neodpověděl včas (timeout)."
                else -> "Chyba sítě při komunikaci se serverem Dacia/Renault."
            }
            throw NetworkException(userMessage = msg, technicalDetail = e.toString(), cause = e)
        }
    }

    private inline fun <reified T> decodeAndValidate(responseText: String): T {
        if (responseText.isBlank()) {
            throw ServerApiException(200, null, "Server Dacia/Renault vrátil prázdnou odpověď.")
        }
        return try {
            json.decodeFromString<T>(responseText)
        } catch (e: Exception) {
            throw ServerApiException(
                httpCode = 200,
                errorCode = null,
                userMessage = "Neočekávaný formát odpovědi ze serveru Dacia/Renault.",
                technicalDetail = "${e.message}\nBody: ${responseText.take(300)}",
                cause = e
            )
        }
    }

    private fun checkKamereonErrors(httpCode: Int, responseText: String) {
        if (!responseText.trimStart().startsWith("{")) return
        val envelope = try {
            json.decodeFromString<KamereonErrorEnvelopeDto>(responseText)
        } catch (_: Exception) {
            return
        }
        val firstError = envelope.errors?.firstOrNull() ?: return
        val code = firstError.errorCode
        val detail = extractErrorDetail(firstError)

        if (code == "err.func.wired.unauthorized" || httpCode == 401) {
            throw AuthExpiredException(technicalDetail = "$code: $detail")
        }
        throw mapHttpStatusToException(httpCode, code, detail)
    }

    private fun extractErrorDetail(error: KamereonErrorDto): String? {
        val raw = error.errorMessage ?: return null
        return try {
            val inner = json.parseToJsonElement(raw).jsonObject
            val errors = inner["errors"]?.jsonArray ?: return raw
            val descriptions = errors.mapNotNull { el ->
                val obj = el.jsonObject
                listOfNotNull(
                    obj["errorCode"]?.jsonPrimitive?.content,
                    obj["errorMessage"]?.jsonPrimitive?.content,
                    obj["title"]?.jsonPrimitive?.content,
                    obj["detail"]?.jsonPrimitive?.content
                ).joinToString(" – ").takeIf { it.isNotBlank() }
            }
            descriptions.joinToString(", ").ifBlank { raw }
        } catch (_: Exception) {
            raw
        }
    }

    private fun mapHttpStatusToException(
        httpCode: Int,
        errorCode: String?,
        detail: String?
    ): ServerApiException {
        val isCommandBusy = httpCode == 409 ||
            errorCode == "409100" ||
            errorCode == "409001" ||
            detail?.contains("409100") == true ||
            detail?.contains("409001") == true ||
            detail?.contains("already in progress", ignoreCase = true) == true ||
            detail?.contains("in progress", ignoreCase = true) == true

        if (isCommandBusy) {
            return CommandInProgressException(
                httpCode = httpCode,
                errorCode = errorCode ?: "409",
                userMessage = "Vůz ještě zpracovává předchozí požadavek (${errorCode ?: "409"}). Počkejte prosím chvíli, než se dokončí.",
                technicalDetail = detail
            )
        }

        val isRateLimited = httpCode == 429 ||
            errorCode == "err.func.wired.overloaded" ||
            detail?.contains("too many requests", ignoreCase = true) == true ||
            detail?.contains("rate limit", ignoreCase = true) == true

        if (isRateLimited) {
            val msg = "Server Dacia/Renault dočasně omezil požadavky (${errorCode ?: "HTTP 429"}). Automatické obnovy i widget byly pozastaveny."
            rateLimitGuard.trip(RateLimitGuard.DEFAULT_COOLDOWN_MINUTES, msg)
            return RateLimitException(
                httpCode = httpCode,
                errorCode = errorCode ?: "429",
                userMessage = msg,
                technicalDetail = detail
            )
        }

        val message = when {
            errorCode == "err.func.privacy.on" ->
                "Ve voze je aktivní režim soukromí – sdílení dat z vozu je vypnuto."
            errorCode == "err.func.wired.low.battery.level" ->
                "Příliš nízké nabití baterie pro spuštění této funkce."
            errorCode == "err.func.wired.forbidden" || errorCode == "err.func.403" || httpCode == 403 ->
                "Server Dacia/Renault zamítl přístup (403). Zkontrolujte Kamereon API klíč v Nastavení nebo podporu funkce."
            errorCode == "err.func.wired.notFound" || httpCode == 404 ->
                "Server Dacia/Renault nemá pro tuto funkci data (404)."
            errorCode == "err.tech.500" || errorCode == "err.tech.wired.kamereon-proxy" || httpCode in 500..599 ->
                "Dočasná chyba serveru Dacia/Renault (HTTP $httpCode). Zkuste to za okamžik znovu."
            else ->
                "Chyba serveru Dacia/Renault (${errorCode ?: "HTTP $httpCode"})${detail?.let { ": $it" } ?: ""}"
        }
        return ServerApiException(
            httpCode = httpCode,
            errorCode = errorCode,
            userMessage = message,
            technicalDetail = detail
        )
    }
}
