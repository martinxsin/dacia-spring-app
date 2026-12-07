package cz.daciaspring.app.data.api

data class LocaleConfig(
    val locale: String,
    val country: String,
    val displayName: String,
    val gigyaUrl: String = ApiConstants.GIGYA_URL_EU,
    val gigyaApiKey: String = ApiConstants.GIGYA_KEY_EU,
    val kamereonUrl: String = ApiConstants.KAMEREON_URL_EU,
    val kamereonApiKey: String = ApiConstants.DEFAULT_KAMEREON_API_KEY
)

object ApiConstants {
    const val GIGYA_URL_EU = "https://accounts.eu1.gigya.com"
    const val GIGYA_KEY_EU = "3_VgdkgtIRH3AdHvJm-cjV2ug2EFE0lxt0IJzMC4MFqZjFpn_GYFXVdNZ19L7wZX0N"

    const val KAMEREON_URL_EU = "https://api-wired-prod-1-euw1.wrd-aws.com"
    const val DEFAULT_KAMEREON_API_KEY = "YjkKtHmGfaceeuExUDKGxrLZGGvtVS0J"

    const val DEFAULT_LOCALE = "cs_CZ"

    // Renault/Dacia SoC target boundaries (verified in hacf-fr/renault-api)
    const val MIN_SOC_MIN = 15
    const val MAX_SOC_MIN = 45
    const val DEFAULT_SOC_MIN = 20
    const val MIN_SOC_TARGET = 55
    const val MAX_SOC_TARGET = 100
    const val SOC_STEP = 5

    // Gigya error codes
    const val GIGYA_ERR_INVALID_PARAM = 400006
    const val GIGYA_ERR_INVALID_CREDENTIALS = 403042
    const val GIGYA_ERR_PENDING_TFA = 403101
    const val GIGYA_ERR_TOKEN_EXPIRED_1 = 403005
    const val GIGYA_ERR_TOKEN_EXPIRED_2 = 403013

    val SUPPORTED_LOCALES: List<LocaleConfig> = listOf(
        LocaleConfig("cs_CZ", "CZ", "Česko (cs_CZ)"),
        LocaleConfig("sk_SK", "SK", "Slovensko (sk_SK)"),
        LocaleConfig("de_DE", "DE", "Německo (de_DE)"),
        LocaleConfig("de_AT", "AT", "Rakousko (de_AT)"),
        LocaleConfig("pl_PL", "PL", "Polsko (pl_PL)"),
        LocaleConfig("fr_FR", "FR", "Francie (fr_FR)"),
        LocaleConfig("en_GB", "GB", "Velká Británie (en_GB)"),
        LocaleConfig("hu_HU", "HU", "Maďarsko (hu_HU)"),
        LocaleConfig("ro_RO", "RO", "Rumunsko (ro_RO)"),
        LocaleConfig("it_IT", "IT", "Itálie (it_IT)"),
        LocaleConfig("es_ES", "ES", "Španělsko (es_ES)"),
        LocaleConfig("nl_NL", "NL", "Nizozemsko (nl_NL)"),
        LocaleConfig("de_CH", "CH", "Švýcarsko DE (de_CH)"),
        LocaleConfig("fr_BE", "BE", "Belgie FR (fr_BE)"),
        LocaleConfig("hr_HR", "HR", "Chorvatsko (hr_HR)"),
        LocaleConfig("sl_SI", "SI", "Slovinsko (sl_SI)")
    )

    fun localeConfigFor(locale: String): LocaleConfig {
        return SUPPORTED_LOCALES.firstOrNull { it.locale.equals(locale, ignoreCase = true) }
            ?: LocaleConfig(
                locale = locale,
                country = locale.substringAfter('_', "CZ").uppercase(),
                displayName = locale
            )
    }
}
