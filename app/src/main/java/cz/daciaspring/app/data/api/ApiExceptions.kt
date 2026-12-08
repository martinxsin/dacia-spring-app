package cz.daciaspring.app.data.api

sealed class SpringApiException(
    val userMessage: String,
    val technicalDetail: String? = null,
    cause: Throwable? = null
) : Exception(userMessage, cause)

class NetworkException(
    userMessage: String = "Chyba sítě – zkontrolujte připojení k internetu.",
    technicalDetail: String? = null,
    cause: Throwable? = null
) : SpringApiException(userMessage, technicalDetail, cause)

class AuthExpiredException(
    userMessage: String = "Přihlášení vypršelo. Obnovte prosím přihlášení účtu.",
    technicalDetail: String? = null,
    cause: Throwable? = null
) : SpringApiException(userMessage, technicalDetail, cause)

class InvalidCredentialsException(
    userMessage: String = "Neplatný e-mail nebo heslo.",
    technicalDetail: String? = null
) : SpringApiException(userMessage, technicalDetail)

class PendingTwoFactorException(
    val regToken: String,
    technicalDetail: String? = null
) : SpringApiException("Účet vyžaduje dvoufázové ověření (2FA) kódem z e-mailu.", technicalDetail)

class InvalidVerificationCodeException(
    userMessage: String = "Neplatný ověřovací kód. Zkuste kód zadat znovu.",
    technicalDetail: String? = null
) : SpringApiException(userMessage, technicalDetail)

open class ServerApiException(
    val httpCode: Int?,
    val errorCode: String?,
    userMessage: String,
    technicalDetail: String? = null,
    cause: Throwable? = null
) : SpringApiException(userMessage, technicalDetail, cause)

/**
 * Thrown when the Dacia/Renault backend reports that a previous vehicle command is still being
 * processed (e.g. errorCode 409100 "Ev Settings already in progress" or 409001).
 */
class CommandInProgressException(
    httpCode: Int?,
    errorCode: String?,
    userMessage: String = "Vůz ještě zpracovává předchozí požadavek. Je potřeba chvíli počkat.",
    technicalDetail: String? = null
) : ServerApiException(httpCode, errorCode, userMessage, technicalDetail)

class RateLimitException(
    httpCode: Int?,
    errorCode: String?,
    userMessage: String = "Server Dacia/Renault dočasně omezil požadavky. Automatické dotazy byly pozastaveny.",
    technicalDetail: String? = null
) : ServerApiException(httpCode, errorCode, userMessage, technicalDetail)

class UnsupportedEndpointException(
    val endpointName: String,
    val modelCode: String?
) : SpringApiException(
    userMessage = "Tento příkaz není pro model ${modelCode ?: "vozidla"} podporován ($endpointName)."
)
