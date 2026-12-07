package cz.daciaspring.app.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GigyaBaseResponse(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val regToken: String? = null
)

@Serializable
data class GigyaSessionInfoDto(
    val cookieName: String? = null,
    val cookieValue: String? = null
)

@Serializable
data class GigyaLoginResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val regToken: String? = null,
    val sessionInfo: GigyaSessionInfoDto? = null
)

@Serializable
data class GigyaAccountDataDto(
    val personId: String? = null
)

@Serializable
data class GigyaGetAccountInfoResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val data: GigyaAccountDataDto? = null
)

@Serializable
data class GigyaGetJwtResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    @SerialName("id_token")
    val idToken: String? = null
)

@Serializable
data class GigyaTfaInitResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val gigyaAssertion: String? = null
)

@Serializable
data class GigyaTfaEmailDto(
    val id: String? = null,
    val obfuscated: String? = null
)

@Serializable
data class GigyaTfaEmailListResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val emails: List<GigyaTfaEmailDto>? = null
)

@Serializable
data class GigyaTfaSendCodeResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val phvToken: String? = null
)

@Serializable
data class GigyaTfaCompleteResponseDto(
    val errorCode: Int = 0,
    val errorDetails: String? = null,
    val errorMessage: String? = null,
    val providerAssertion: String? = null
)
