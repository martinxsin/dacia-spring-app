package cz.daciaspring.app.data.api.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class KamereonErrorDto(
    val errorCode: String? = null,
    val errorMessage: String? = null
)

@Serializable
data class KamereonErrorEnvelopeDto(
    val errors: List<KamereonErrorDto>? = null
)

@Serializable
data class KamereonPersonAccountDto(
    val accountId: String? = null,
    val accountType: String? = null,
    val accountStatus: String? = null,
    val country: String? = null
)

@Serializable
data class KamereonPersonResponseDto(
    val accounts: List<KamereonPersonAccountDto>? = null,
    val errors: List<KamereonErrorDto>? = null
)

@Serializable
data class KamereonCodeLabelDto(
    val code: String? = null,
    val label: String? = null,
    val group: String? = null
)

@Serializable
data class KamereonVehicleDetailsDto(
    val vin: String? = null,
    val registrationNumber: String? = null,
    val brand: KamereonCodeLabelDto? = null,
    val model: KamereonCodeLabelDto? = null,
    val energy: KamereonCodeLabelDto? = null,
    val engineEnergyType: String? = null
)

@Serializable
data class KamereonVehicleLinkDto(
    val vin: String? = null,
    val status: String? = null,
    val vehicleDetails: KamereonVehicleDetailsDto? = null
)

@Serializable
data class KamereonVehiclesResponseDto(
    val accountId: String? = null,
    val country: String? = null,
    val vehicleLinks: List<KamereonVehicleLinkDto>? = null,
    val errors: List<KamereonErrorDto>? = null
)

@Serializable
data class KamereonDataWrapperDto<T>(
    val data: KamereonDataItemDto<T>? = null,
    val errors: List<KamereonErrorDto>? = null
)

@Serializable
data class KamereonDataItemDto<T>(
    val type: String? = null,
    val id: String? = null,
    val attributes: T? = null
)

@Serializable
data class BatteryStatusAttributesDto(
    val timestamp: String? = null,
    val batteryLevel: Int? = null,
    val batteryTemperature: Int? = null,
    val batteryAutonomy: Int? = null,
    val batteryCapacity: Int? = null,
    val batteryAvailableEnergy: Int? = null,
    val plugStatus: Int? = null,
    val chargingStatus: Double? = null,
    val chargingRemainingTime: Int? = null,
    val chargingInstantaneousPower: Double? = null
)

/**
 * Flat JSON returned by GET /kcm/v1/vehicles/{vin}/ev/soc-levels
 */
@Serializable
data class SocLevelsDto(
    val lastEnergyUpdateTimestamp: String? = null,
    val socMin: Int? = null,
    val socTarget: Int? = null,
    val errors: List<KamereonErrorDto>? = null
)

@Serializable
data class CockpitAttributesDto(
    val totalMileage: Double? = null,
    val fuelAutonomy: Double? = null,
    val fuelQuantity: Double? = null
)

@Serializable
data class LocationAttributesDto(
    val lastUpdateTime: String? = null,
    val gpsLatitude: Double? = null,
    val gpsLongitude: Double? = null
)

@Serializable
data class HvacStatusAttributesDto(
    val lastUpdateTime: String? = null,
    val externalTemperature: Double? = null,
    val internalTemperature: Double? = null,
    val hvacStatus: String? = null,
    val nextHvacStartDate: String? = null,
    val socThreshold: Double? = null
)

@Serializable
data class GenericActionResponseDto(
    val data: JsonElement? = null,
    val commandId: String? = null,
    val status: String? = null,
    val errors: List<KamereonErrorDto>? = null
)

enum class PlugState(val code: Int, val labelCz: String) {
    UNPLUGGED(0, "Kabel odpojen"),
    PLUGGED(1, "Kabel připojen"),
    ERROR(-1, "Chyba kabelu"),
    UNKNOWN(-2147483648, "Neznámý stav kabelu");

    companion object {
        fun fromCode(code: Int?): PlugState = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

enum class ChargeState(val code: Double, val labelCz: String) {
    NOT_IN_CHARGE(0.0, "Nenabíjí se"),
    WAITING_PLANNED(0.1, "Čeká na plánované nabíjení"),
    CHARGE_ENDED(0.2, "Nabíjení dokončeno"),
    WAITING_CURRENT(0.3, "Čeká na spuštění nabíjení"),
    ENERGY_FLAP_OPENED(0.4, "Otevřená krytka nabíjení"),
    CHARGE_IN_PROGRESS(1.0, "Nabíjí se"),
    V2G_WAITING(-1.3, "V2G čeká"),
    V2L_CONNECTED(-1.4, "V2L připojeno"),
    V2G_DISCHARGING(-1.5, "V2G vybíjení"),
    V2G_NORMAL(-1.6, "V2G nabíjení"),
    CHARGE_ERROR(-1.0, "Chyba / nenabíjí se"),
    UNAVAILABLE(-1.1, "Stav nedostupný");

    val isCharging: Boolean get() = this == CHARGE_IN_PROGRESS || this == V2G_NORMAL

    /**
     * Dacia Spring (XBG1VE/XBG2VE/XBG2DE) has no charge-flap sensor and frequently reports
     * chargingStatus = 0.4 while unplugged and idle with the flap closed.
     */
    fun displayLabelCz(modelCode: String?, plugState: PlugState?): String {
        val isSpring = modelCode?.uppercase()?.startsWith("XBG") == true
        if (this == ENERGY_FLAP_OPENED && (isSpring || plugState == PlugState.UNPLUGGED)) {
            return if (plugState == PlugState.PLUGGED) {
                "Připojeno – nenabíjí se"
            } else {
                "Nenabíjí se"
            }
        }
        return labelCz
    }

    companion object {
        fun fromCode(code: Double?): ChargeState? {
            if (code == null) return null
            return entries.firstOrNull { kotlin.math.abs(it.code - code) < 0.01 }
        }
    }
}

enum class EvProgramType(val wireValue: String, val labelCz: String) {
    CHARGE("CHARGE", "Nabíjení"),
    CHARGE_AND_PRECONDITIONING("CHARGE_AND_PRECONDITIONING", "Nabíjení + předehřev"),
    PRECONDITIONING("PRECONDITIONING", "Jen předehřev");

    companion object {
        fun fromWire(value: String?): EvProgramType {
            return entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: CHARGE
        }
    }
}

@Serializable
data class EvProgramDto(
    val programActivationStatus: Boolean = true,
    val programType: String = EvProgramType.CHARGE.wireValue,
    val programDepartureTime: String = "07:00",
    val programActivationMonday: Boolean = true,
    val programActivationTuesday: Boolean = true,
    val programActivationWednesday: Boolean = true,
    val programActivationThursday: Boolean = true,
    val programActivationFriday: Boolean = true,
    val programActivationSaturday: Boolean = false,
    val programActivationSunday: Boolean = false
) {
    fun activeDaysSummaryCz(): String {
        val flags = listOf(
            programActivationMonday to "Po",
            programActivationTuesday to "Út",
            programActivationWednesday to "St",
            programActivationThursday to "Čt",
            programActivationFriday to "Pá",
            programActivationSaturday to "So",
            programActivationSunday to "Ne"
        )
        val active = flags.filter { it.first }.map { it.second }
        return when {
            active.size == 7 -> "Každý den"
            active.isEmpty() -> "Žádný den"
            active == listOf("Po", "Út", "St", "Čt", "Pá") -> "Po–Pá"
            active == listOf("So", "Ne") -> "Víkend"
            else -> active.joinToString(", ")
        }
    }
}

@Serializable
data class EvSettingsDto(
    val lastSettingsUpdateTimestamp: String? = null,
    val delegatedActivated: Boolean? = null,
    val chargeModeRq: String = "SCHEDULED",
    val chargeTimeStart: String = "22:00",
    val chargeDuration: Int = 480,
    val preconditioningTemperature: Double? = null,
    val preconditioningHeatedStrgWheel: Boolean? = null,
    val preconditioningHeatedRightSeat: Boolean? = null,
    val preconditioningHeatedLeftSeat: Boolean? = null,
    val programs: List<EvProgramDto> = emptyList()
)

