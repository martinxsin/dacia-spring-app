package cz.daciaspring.app.data.api

enum class ChargeStartMode {
    /** Dacia Spring MY24/25 (XBG2VE), Renault 5, Scenic, R4, Master: GET + POST /kcm/v1/vehicles/{vin}/ev/settings */
    KCM_SETTINGS,
    /** Dacia Spring MY21-23 (XBG1VE): POST /kcm/v1/vehicles/{vin}/charge/pause-resume with action="resume" */
    KCM_PAUSE_RESUME,
    /** Megane E-Tech, Twingo III: POST /kcm/v1/vehicles/{vin}/charge/start */
    KCM_START,
    /** Legacy Zoe / default: POST /kca/car-adapter/v1/cars/{vin}/actions/charging-start */
    KCA_DEFAULT
}

enum class HvacStopAction(val wireValue: String) {
    /** Confirmed required on XBG2VE (Dacia Spring 2024-2025) & XBG1VE: "cancel" returns 200 but does nothing */
    STOP("stop"),
    CANCEL("cancel")
}

data class VehicleCapabilities(
    val modelCode: String?,
    val chargeStartMode: ChargeStartMode,
    val supportsChargeStop: Boolean,
    val supportsSocLevels: Boolean,
    val supportsEvSettingsSchedule: Boolean,
    val supportsHornLights: Boolean,
    val supportsHvacTargetTemperature: Boolean,
    val hvacStopAction: HvacStopAction,
    val reportsPowerInWatts: Boolean = false
)

/**
 * Verified model endpoint specifications aligned with hacf-fr/renault-api.
 */
object EndpointRegistry {
    const val ACCOUNT_KAMEREON_ROOT = "/commerce/v1/accounts/{account_id}/kamereon"

    const val BATTERY_STATUS = "/kca/car-adapter/v2/cars/{vin}/battery-status"
    const val COCKPIT = "/kca/car-adapter/v1/cars/{vin}/cockpit"
    const val LOCATION = "/kca/car-adapter/v1/cars/{vin}/location"
    const val HVAC_STATUS = "/kca/car-adapter/v1/cars/{vin}/hvac-status"
    const val SOC_LEVELS = "/kcm/v1/vehicles/{vin}/ev/soc-levels"
    const val EV_SETTINGS = "/kcm/v1/vehicles/{vin}/ev/settings"

    const val ACTION_HVAC_START = "/kca/car-adapter/v1/cars/{vin}/actions/hvac-start"
    const val ACTION_REFRESH_LOCATION = "/kca/car-adapter/v1/cars/{vin}/actions/refresh-location"
    const val ACTION_HORN_LIGHTS = "/kca/car-adapter/v1/cars/{vin}/actions/horn-lights"
    const val ACTION_CHARGE_START_KCA = "/kca/car-adapter/v1/cars/{vin}/actions/charging-start"
    const val ACTION_CHARGE_START_KCM = "/kcm/v1/vehicles/{vin}/charge/start"
    const val ACTION_CHARGE_PAUSE_RESUME_KCM = "/kcm/v1/vehicles/{vin}/charge/pause-resume"

    fun capabilitiesFor(modelCode: String?): VehicleCapabilities {
        return when (modelCode?.uppercase()) {
            "XBG2VE", "XBG2DE" -> VehicleCapabilities(
                modelCode = modelCode.uppercase(),
                chargeStartMode = ChargeStartMode.KCM_SETTINGS,
                supportsChargeStop = false,
                supportsSocLevels = true,
                supportsEvSettingsSchedule = true,
                supportsHornLights = true,
                supportsHvacTargetTemperature = false,
                hvacStopAction = HvacStopAction.STOP
            )
            "XBG1VE" -> VehicleCapabilities(
                modelCode = "XBG1VE",
                chargeStartMode = ChargeStartMode.KCM_PAUSE_RESUME,
                supportsChargeStop = true,
                supportsSocLevels = false,
                supportsEvSettingsSchedule = false,
                supportsHornLights = false,
                supportsHvacTargetTemperature = false,
                hvacStopAction = HvacStopAction.STOP
            )
            "R5E1VE", "A5E1AE", "A4E1VE", "XCB1SE", "XDD1VE" -> VehicleCapabilities(
                modelCode = modelCode.uppercase(),
                chargeStartMode = ChargeStartMode.KCM_SETTINGS,
                supportsChargeStop = false,
                supportsSocLevels = true,
                supportsEvSettingsSchedule = true,
                supportsHornLights = true,
                supportsHvacTargetTemperature = true,
                hvacStopAction = HvacStopAction.STOP
            )
            "XCB1VE" -> VehicleCapabilities(
                modelCode = "XCB1VE",
                chargeStartMode = ChargeStartMode.KCM_START,
                supportsChargeStop = false,
                supportsSocLevels = true,
                supportsEvSettingsSchedule = false,
                supportsHornLights = true,
                supportsHvacTargetTemperature = true,
                hvacStopAction = HvacStopAction.STOP
            )
            "X101VE" -> VehicleCapabilities(
                modelCode = "X101VE",
                chargeStartMode = ChargeStartMode.KCA_DEFAULT,
                supportsChargeStop = false,
                supportsSocLevels = false,
                supportsEvSettingsSchedule = false,
                supportsHornLights = false,
                supportsHvacTargetTemperature = true,
                hvacStopAction = HvacStopAction.CANCEL,
                reportsPowerInWatts = true
            )
            "X102VE" -> VehicleCapabilities(
                modelCode = "X102VE",
                chargeStartMode = ChargeStartMode.KCA_DEFAULT,
                supportsChargeStop = true,
                supportsSocLevels = false,
                supportsEvSettingsSchedule = false,
                supportsHornLights = false,
                supportsHvacTargetTemperature = true,
                hvacStopAction = HvacStopAction.CANCEL
            )
            else -> VehicleCapabilities(
                // Default tuned for Dacia Spring models while gracefully handling unknown codes
                modelCode = modelCode,
                chargeStartMode = ChargeStartMode.KCM_SETTINGS,
                supportsChargeStop = false,
                supportsSocLevels = true,
                supportsEvSettingsSchedule = true,
                supportsHornLights = true,
                supportsHvacTargetTemperature = false,
                hvacStopAction = HvacStopAction.STOP
            )
        }
    }

    fun buildPath(accountId: String, vin: String, relativeEndpoint: String): String {
        return (ACCOUNT_KAMEREON_ROOT + relativeEndpoint)
            .replace("{account_id}", accountId)
            .replace("{vin}", vin)
    }
}
