package cz.daciaspring.app.data.api

import cz.daciaspring.app.data.api.dto.GigyaBaseResponse
import cz.daciaspring.app.data.api.dto.GigyaGetAccountInfoResponseDto
import cz.daciaspring.app.data.api.dto.GigyaGetJwtResponseDto
import cz.daciaspring.app.data.api.dto.GigyaLoginResponseDto
import cz.daciaspring.app.data.api.dto.GigyaTfaCompleteResponseDto
import cz.daciaspring.app.data.api.dto.GigyaTfaEmailDto
import cz.daciaspring.app.data.api.dto.GigyaTfaEmailListResponseDto
import cz.daciaspring.app.data.api.dto.GigyaTfaInitResponseDto
import cz.daciaspring.app.data.api.dto.GigyaTfaSendCodeResponseDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit

data class GigyaDeviceIds(
    val gmid: String? = null,
    val ucid: String? = null
) {
    fun asMap(): Map<String, String> = buildMap {
        if (!gmid.isNullOrBlank()) put("gmid", gmid)
        if (!ucid.isNullOrBlank()) put("ucid", ucid)
    }

    fun asCookieHeader(): String? {
        val parts = asMap().entries.map { "${it.key}=${it.value}" }
        return if (parts.isEmpty()) null else parts.joinToString("; ")
    }

    val isEmpty: Boolean get() = gmid.isNullOrBlank() && ucid.isNullOrBlank()
}

data class GigyaJwtResult(
    val idToken: String,
    val expiresAtEpochSec: Long
)

class GigyaClient(
    private val logStore: DiagnosticLogStore,
    baseOkHttp: OkHttpClient = defaultOkHttpClient(),
    private val rateLimitGuard: RateLimitGuard = RateLimitGuard()
) {
    // Explicitly disable shared CookieJar so multiple Dacia accounts never leak cookies into each other.
    private val httpClient: OkHttpClient = baseOkHttp.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun login(
        rootUrl: String,
        apiKey: String,
        loginId: String,
        password: String,
        deviceIds: GigyaDeviceIds? = null
    ): String {
        val form = FormBody.Builder()
            .add("ApiKey", apiKey)
            .add("loginID", loginId)
            .add("password", password)
            .build()

        val bodyText = executePostForm(
            url = "${rootUrl.trimEnd('/')}/accounts.login",
            formBody = form,
            deviceIds = deviceIds,
            logLabel = "/accounts.login"
        )

        val dto = parseJson<GigyaLoginResponseDto>(bodyText, "Gigya /accounts.login")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, dto.regToken)

        return dto.sessionInfo?.cookieValue?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(
                httpCode = 200,
                errorCode = null,
                userMessage = "Server Gigya nevrátil přihlašovací token."
            )
    }

    /**
     * Fetches fresh device identifiers (gmid/ucid) from Set-Cookie headers of /accounts.webSdkBootstrap.
     */
    suspend fun getDeviceIds(
        rootUrl: String,
        apiKey: String
    ): GigyaDeviceIds = withContext(Dispatchers.IO) {
        val url = "${rootUrl.trimEnd('/')}/accounts.webSdkBootstrap"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("APIKey", apiKey)
            .build()

        val request = Request.Builder().url(url).get().build()
        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(request).execute().use { response ->
                val duration = System.currentTimeMillis() - startMs
                val cookies = response.headers("Set-Cookie")
                var gmid: String? = null
                var ucid: String? = null
                for (header in cookies) {
                    val nameValue = header.substringBefore(';').trim()
                    val name = nameValue.substringBefore('=').trim()
                    val value = nameValue.substringAfter('=', "").trim()
                    when (name) {
                        "gmid" -> if (value.isNotEmpty()) gmid = value
                        "ucid" -> if (value.isNotEmpty()) ucid = value
                    }
                }
                logStore.log(
                    category = LogCategory.AUTH,
                    method = "GET",
                    endpoint = "/accounts.webSdkBootstrap",
                    statusCode = response.code,
                    durationMs = duration,
                    message = "Device IDs získány (gmid=${gmid != null}, ucid=${ucid != null})"
                )
                if (!response.isSuccessful) {
                    throw ServerApiException(
                        httpCode = response.code,
                        errorCode = null,
                        userMessage = "Server Gigya vrátil chybu při inicializaci zařízení (HTTP ${response.code})."
                    )
                }
                GigyaDeviceIds(gmid = gmid, ucid = ucid)
            }
        } catch (e: IOException) {
            logNetworkError("GET", "/accounts.webSdkBootstrap", startMs, e)
            throw mapIoException(e)
        }
    }

    suspend fun initTfa(
        rootUrl: String,
        apiKey: String,
        regToken: String,
        deviceIds: GigyaDeviceIds
    ): String {
        val params = buildMap {
            put("APIKey", apiKey)
            put("regToken", regToken)
            put("provider", "gigyaEmail")
            put("mode", "verify")
            putAll(deviceIds.asMap())
        }
        val bodyText = executeGet(
            url = "${rootUrl.trimEnd('/')}/accounts.tfa.initTFA",
            params = params,
            deviceIds = deviceIds,
            logLabel = "/accounts.tfa.initTFA"
        )
        val dto = parseJson<GigyaTfaInitResponseDto>(bodyText, "Gigya initTFA")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
        return dto.gigyaAssertion?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(200, null, "Gigya nevrátila gigyaAssertion pro 2FA.")
    }

    suspend fun getTfaEmails(
        rootUrl: String,
        apiKey: String,
        gigyaAssertion: String,
        deviceIds: GigyaDeviceIds
    ): List<GigyaTfaEmailDto> {
        val bodyText = executeGet(
            url = "${rootUrl.trimEnd('/')}/accounts.tfa.email.getEmails",
            params = mapOf(
                "APIKey" to apiKey,
                "gigyaAssertion" to gigyaAssertion
            ),
            deviceIds = deviceIds,
            logLabel = "/accounts.tfa.email.getEmails"
        )
        val dto = parseJson<GigyaTfaEmailListResponseDto>(bodyText, "Gigya getEmails")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
        return dto.emails.orEmpty().filter { !it.id.isNullOrBlank() }
    }

    suspend fun sendTfaEmailCode(
        rootUrl: String,
        apiKey: String,
        gigyaAssertion: String,
        emailId: String,
        lang: String?,
        deviceIds: GigyaDeviceIds
    ): String {
        val params = buildMap {
            put("APIKey", apiKey)
            put("gigyaAssertion", gigyaAssertion)
            put("emailID", emailId)
            if (!lang.isNullOrBlank()) put("lang", lang)
        }
        val bodyText = executeGet(
            url = "${rootUrl.trimEnd('/')}/accounts.tfa.email.sendVerificationCode",
            params = params,
            deviceIds = deviceIds,
            logLabel = "/accounts.tfa.email.sendVerificationCode"
        )
        val dto = parseJson<GigyaTfaSendCodeResponseDto>(bodyText, "Gigya sendVerificationCode")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
        return dto.phvToken?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(200, null, "Gigya nevrátila phvToken po odeslání 2FA kódu.")
    }

    suspend fun completeTfaEmailVerification(
        rootUrl: String,
        apiKey: String,
        gigyaAssertion: String,
        phvToken: String,
        code: String,
        deviceIds: GigyaDeviceIds
    ): String {
        val bodyText = executeGet(
            url = "${rootUrl.trimEnd('/')}/accounts.tfa.email.completeVerification",
            params = mapOf(
                "APIKey" to apiKey,
                "gigyaAssertion" to gigyaAssertion,
                "phvToken" to phvToken,
                "code" to code.trim()
            ),
            deviceIds = deviceIds,
            logLabel = "/accounts.tfa.email.completeVerification"
        )
        val dto = parseJson<GigyaTfaCompleteResponseDto>(bodyText, "Gigya completeVerification")
        if (dto.errorCode == ApiConstants.GIGYA_ERR_INVALID_PARAM) {
            throw InvalidVerificationCodeException(technicalDetail = dto.errorDetails ?: dto.errorMessage)
        }
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
        return dto.providerAssertion?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(200, null, "Gigya nevrátila providerAssertion po ověření kódu.")
    }

    suspend fun finalizeTfa(
        rootUrl: String,
        apiKey: String,
        gigyaAssertion: String,
        providerAssertion: String,
        regToken: String,
        rememberDevice: Boolean = true,
        deviceIds: GigyaDeviceIds
    ) {
        val bodyText = executeGet(
            url = "${rootUrl.trimEnd('/')}/accounts.tfa.finalizeTFA",
            params = mapOf(
                "APIKey" to apiKey,
                "gigyaAssertion" to gigyaAssertion,
                "providerAssertion" to providerAssertion,
                "regToken" to regToken,
                // Inverted flag matching renault-api: tempDevice=false remembers the device (~30 days)
                "tempDevice" to (!rememberDevice).toString()
            ),
            deviceIds = deviceIds,
            logLabel = "/accounts.tfa.finalizeTFA"
        )
        val dto = parseJson<GigyaBaseResponse>(bodyText, "Gigya finalizeTFA")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
    }

    suspend fun getAccountInfo(
        rootUrl: String,
        apiKey: String,
        loginToken: String
    ): String {
        val form = FormBody.Builder()
            .add("ApiKey", apiKey)
            .add("login_token", loginToken)
            .build()

        val bodyText = executePostForm(
            url = "${rootUrl.trimEnd('/')}/accounts.getAccountInfo",
            formBody = form,
            deviceIds = null,
            logLabel = "/accounts.getAccountInfo"
        )
        val dto = parseJson<GigyaGetAccountInfoResponseDto>(bodyText, "Gigya getAccountInfo")
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)
        return dto.data?.personId?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(200, null, "Gigya nevrátila personId účtu.")
    }

    suspend fun getJwt(
        rootUrl: String,
        apiKey: String,
        loginToken: String
    ): GigyaJwtResult {
        val form = FormBody.Builder()
            .add("ApiKey", apiKey)
            .add("login_token", loginToken)
            .add("fields", "data.personId,data.gigyaDataCenter")
            .add("expiration", "900")
            .build()

        val bodyText = executePostForm(
            url = "${rootUrl.trimEnd('/')}/accounts.getJWT",
            formBody = form,
            deviceIds = null,
            logLabel = "/accounts.getJWT"
        )
        val dto = parseJson<GigyaGetJwtResponseDto>(bodyText, "Gigya getJWT")
        if (dto.errorCode == ApiConstants.GIGYA_ERR_TOKEN_EXPIRED_1 ||
            dto.errorCode == ApiConstants.GIGYA_ERR_TOKEN_EXPIRED_2
        ) {
            throw AuthExpiredException(
                technicalDetail = "Gigya error ${dto.errorCode}: ${dto.errorDetails ?: dto.errorMessage}"
            )
        }
        checkGigyaError(dto.errorCode, dto.errorDetails ?: dto.errorMessage, null)

        val token = dto.idToken?.takeIf { it.isNotBlank() }
            ?: throw ServerApiException(200, null, "Gigya nevrátila JWT (id_token).")
        return GigyaJwtResult(
            idToken = token,
            expiresAtEpochSec = extractJwtExpirationEpochSec(token)
        )
    }

    private suspend fun executeGet(
        url: String,
        params: Map<String, String>,
        deviceIds: GigyaDeviceIds?,
        logLabel: String
    ): String = withContext(Dispatchers.IO) {
        val httpUrlBuilder = url.toHttpUrl().newBuilder()
        params.forEach { (k, v) -> httpUrlBuilder.addQueryParameter(k, v) }

        val reqBuilder = Request.Builder().url(httpUrlBuilder.build()).get()
        deviceIds?.asCookieHeader()?.let { reqBuilder.header("Cookie", it) }

        executeCall(reqBuilder.build(), "GET", logLabel)
    }

    private suspend fun executePostForm(
        url: String,
        formBody: FormBody,
        deviceIds: GigyaDeviceIds?,
        logLabel: String
    ): String = withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder().url(url).post(formBody)
        deviceIds?.asCookieHeader()?.let { reqBuilder.header("Cookie", it) }

        executeCall(reqBuilder.build(), "POST", logLabel)
    }

    private fun executeCall(request: Request, method: String, logLabel: String): String {
        val startMs = System.currentTimeMillis()
        try {
            httpClient.newCall(request).execute().use { response ->
                val duration = System.currentTimeMillis() - startMs
                val text = response.body?.string().orEmpty()
                // Log only status & errorCode metadata for Gigya auth calls (never raw tokens/cookies)
                val safeSummary = extractSafeGigyaSummary(text)
                logStore.log(
                    category = if (response.isSuccessful) LogCategory.AUTH else LogCategory.ERROR,
                    method = method,
                    endpoint = logLabel,
                    statusCode = response.code,
                    durationMs = duration,
                    message = safeSummary
                )
                if (response.code == 429) {
                    val msg = "Přihlašovací server Dacia/Gigya dočasně omezil požadavky (HTTP 429). Automatické dotazy byly pozastaveny."
                    rateLimitGuard.trip(RateLimitGuard.GIGYA_LOCKOUT_COOLDOWN_MINUTES, msg)
                    throw RateLimitException(httpCode = 429, errorCode = "429", userMessage = msg)
                }
                if (!response.isSuccessful && text.isBlank()) {
                    throw ServerApiException(
                        httpCode = response.code,
                        errorCode = null,
                        userMessage = "Přihlašovací server Dacia/Gigya vrátil chybu HTTP ${response.code}."
                    )
                }
                return text
            }
        } catch (e: IOException) {
            logNetworkError(method, logLabel, startMs, e)
            throw mapIoException(e)
        }
    }

    private inline fun <reified T> parseJson(text: String, context: String): T {
        return try {
            json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw ServerApiException(
                httpCode = null,
                errorCode = null,
                userMessage = "Neplatná odpověď přihlašovacího serveru ($context).",
                technicalDetail = e.message,
                cause = e
            )
        }
    }

    private fun checkGigyaError(errorCode: Int, details: String?, regToken: String?) {
        if (errorCode == 0) return
        if (errorCode == ApiConstants.GIGYA_ERR_PENDING_TFA && !regToken.isNullOrBlank()) {
            throw PendingTwoFactorException(regToken = regToken, technicalDetail = details)
        }
        if (errorCode == ApiConstants.GIGYA_ERR_INVALID_CREDENTIALS) {
            throw InvalidCredentialsException(technicalDetail = details)
        }
        val lowerDetails = details?.lowercase().orEmpty()
        val isRateLimited = errorCode == 403047 ||
            errorCode == 403048 ||
            errorCode == 429000 ||
            errorCode == 429 ||
            lowerDetails.contains("rate limit") ||
            lowerDetails.contains("too many") ||
            lowerDetails.contains("temporarily locked") ||
            lowerDetails.contains("blocked")
        if (isRateLimited) {
            val msg = "Přihlašovací server Dacia dočasně zablokoval požadavky (kód $errorCode). Automatické dotazy byly pozastaveny – počkejte prosím před dalším pokusem."
            rateLimitGuard.trip(RateLimitGuard.GIGYA_LOCKOUT_COOLDOWN_MINUTES, msg)
            throw RateLimitException(
                httpCode = null,
                errorCode = errorCode.toString(),
                userMessage = msg,
                technicalDetail = details
            )
        }
        if (errorCode == ApiConstants.GIGYA_ERR_TOKEN_EXPIRED_1 ||
            errorCode == ApiConstants.GIGYA_ERR_TOKEN_EXPIRED_2
        ) {
            throw AuthExpiredException(technicalDetail = "Gigya $errorCode: $details")
        }
        throw ServerApiException(
            httpCode = null,
            errorCode = errorCode.toString(),
            userMessage = "Chyba přihlášení Gigya (kód $errorCode): ${details ?: "Neznámá chyba"}",
            technicalDetail = details
        )
    }

    private fun extractSafeGigyaSummary(rawJson: String): String {
        return try {
            val base = json.decodeFromString<GigyaBaseResponse>(rawJson)
            if (base.errorCode == 0) {
                "OK (errorCode=0)"
            } else {
                "errorCode=${base.errorCode}, details=${base.errorDetails ?: base.errorMessage ?: "-"}"
            }
        } catch (_: Exception) {
            "Odpověď (${rawJson.length} B)"
        }
    }

    private fun logNetworkError(method: String, label: String, startMs: Long, e: IOException) {
        logStore.log(
            category = LogCategory.ERROR,
            method = method,
            endpoint = label,
            durationMs = System.currentTimeMillis() - startMs,
            message = "Síťová chyba: ${e.javaClass.simpleName}: ${e.message}"
        )
    }

    private fun mapIoException(e: IOException): NetworkException {
        val msg = when (e) {
            is UnknownHostException -> "Nelze přeložit adresu serveru Dacia/Gigya – zkontrolujte připojení k internetu."
            is SocketTimeoutException -> "Vypršel časový limit připojení k přihlašovacímu serveru."
            else -> "Chyba síťového připojení: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
        return NetworkException(userMessage = msg, technicalDetail = e.toString(), cause = e)
    }

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()

        fun extractJwtExpirationEpochSec(jwt: String, nowEpochSec: Long = System.currentTimeMillis() / 1000L): Long {
            return try {
                val parts = jwt.split('.')
                if (parts.size < 2) return nowEpochSec + 840L
                val payloadBytes = Base64.getUrlDecoder().decode(parts[1])
                val obj = Json.parseToJsonElement(String(payloadBytes, Charsets.UTF_8)) as? JsonObject
                obj?.get("exp")?.jsonPrimitive?.longOrNull ?: (nowEpochSec + 840L)
            } catch (_: Exception) {
                nowEpochSec + 840L
            }
        }
    }
}
