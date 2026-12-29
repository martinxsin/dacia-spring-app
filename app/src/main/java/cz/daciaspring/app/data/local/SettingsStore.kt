package cz.daciaspring.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.LocaleConfig
import cz.daciaspring.app.util.ChargerPreset
import cz.daciaspring.app.util.SpringChargeCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "spring_control_settings"
)

data class AppSettings(
    val locale: String = ApiConstants.DEFAULT_LOCALE,
    val customKamereonApiKey: String = "",
    val customGigyaApiKey: String = "",
    val selectedVehicleVin: String? = null,
    /** Minimum age (in minutes) before auto-refreshing when opening app or switching cars. 0 = manual only. */
    val autoRefreshMinutes: Int = 10,
    /** Background widget refresh interval in minutes (battery-status only). 0 = disabled. */
    val widgetRefreshMinutes: Int = 60,
    val defaultHvacTempC: Double = 21.0,
    /** Default charger assumed for charging duration estimates (Wallbox 16 A / 3.7 kW by default). */
    val defaultChargerPresetId: String = ChargerPreset.DEFAULT.id,
    /** Last chosen target finish time (HH:mm) for smart backward charging schedule calculation. */
    val targetFinishTimeHhMm: String = "07:00",
    /** Safety buffer in minutes added when backward-calculating charging start time (40 min default). */
    val targetFinishReserveMinutes: Int = SpringChargeCalculator.DEFAULT_TARGET_RESERVE_MINUTES,
    /** Timestamp of last automatic GitHub update check. */
    val lastUpdateCheckEpochMs: Long = 0L,
    /** Version string dismissed by the user on the dashboard update banner. */
    val dismissedUpdateVersion: String = ""
) {
    val defaultChargerPreset: ChargerPreset
        get() = ChargerPreset.fromId(defaultChargerPresetId)

    fun resolveLocaleConfig(overrideLocale: String? = null): LocaleConfig {
        val base = ApiConstants.localeConfigFor(overrideLocale ?: locale)
        return base.copy(
            kamereonApiKey = customKamereonApiKey.trim().ifEmpty { base.kamereonApiKey },
            gigyaApiKey = customGigyaApiKey.trim().ifEmpty { base.gigyaApiKey }
        )
    }
}

class SettingsStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            locale = prefs[KEY_LOCALE] ?: ApiConstants.DEFAULT_LOCALE,
            customKamereonApiKey = prefs[KEY_KAMEREON_API_KEY] ?: "",
            customGigyaApiKey = prefs[KEY_GIGYA_API_KEY] ?: "",
            selectedVehicleVin = prefs[KEY_SELECTED_VIN],
            autoRefreshMinutes = prefs[KEY_AUTO_REFRESH_MINUTES] ?: 10,
            widgetRefreshMinutes = prefs[KEY_WIDGET_REFRESH_MINUTES] ?: 60,
            defaultHvacTempC = prefs[KEY_DEFAULT_HVAC_TEMP] ?: 21.0,
            defaultChargerPresetId = prefs[KEY_DEFAULT_CHARGER_PRESET] ?: ChargerPreset.DEFAULT.id,
            targetFinishTimeHhMm = prefs[KEY_TARGET_FINISH_TIME] ?: "07:00",
            targetFinishReserveMinutes = prefs[KEY_TARGET_FINISH_RESERVE_MIN]
                ?: SpringChargeCalculator.DEFAULT_TARGET_RESERVE_MINUTES,
            lastUpdateCheckEpochMs = prefs[KEY_LAST_UPDATE_CHECK_MS] ?: 0L,
            dismissedUpdateVersion = prefs[KEY_DISMISSED_UPDATE_VERSION] ?: ""
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun setLocale(locale: String) {
        context.settingsDataStore.edit { it[KEY_LOCALE] = locale }
    }

    suspend fun setCustomKamereonApiKey(apiKey: String) {
        context.settingsDataStore.edit { it[KEY_KAMEREON_API_KEY] = apiKey.trim() }
    }

    suspend fun setCustomGigyaApiKey(apiKey: String) {
        context.settingsDataStore.edit { it[KEY_GIGYA_API_KEY] = apiKey.trim() }
    }

    suspend fun setSelectedVehicleVin(vin: String?) {
        context.settingsDataStore.edit {
            if (vin.isNullOrBlank()) it.remove(KEY_SELECTED_VIN) else it[KEY_SELECTED_VIN] = vin
        }
    }

    suspend fun setAutoRefreshMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_AUTO_REFRESH_MINUTES] = minutes.coerceAtLeast(0) }
    }

    suspend fun setWidgetRefreshMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_WIDGET_REFRESH_MINUTES] = minutes.coerceAtLeast(0) }
    }

    suspend fun setDefaultHvacTempC(tempC: Double) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_HVAC_TEMP] = tempC }
    }

    suspend fun setDefaultChargerPreset(preset: ChargerPreset) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_CHARGER_PRESET] = preset.id }
    }

    suspend fun setTargetFinishTimeHhMm(hhMm: String) {
        context.settingsDataStore.edit { it[KEY_TARGET_FINISH_TIME] = hhMm }
    }

    suspend fun setTargetFinishReserveMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_TARGET_FINISH_RESERVE_MIN] = minutes.coerceIn(0, 180) }
    }

    suspend fun setLastUpdateCheckEpochMs(epochMs: Long) {
        context.settingsDataStore.edit { it[KEY_LAST_UPDATE_CHECK_MS] = epochMs }
    }

    suspend fun setDismissedUpdateVersion(version: String) {
        context.settingsDataStore.edit { it[KEY_DISMISSED_UPDATE_VERSION] = version.trim() }
    }

    companion object {
        private val KEY_LOCALE = stringPreferencesKey("locale")
        private val KEY_KAMEREON_API_KEY = stringPreferencesKey("custom_kamereon_api_key")
        private val KEY_GIGYA_API_KEY = stringPreferencesKey("custom_gigya_api_key")
        private val KEY_SELECTED_VIN = stringPreferencesKey("selected_vehicle_vin")
        private val KEY_AUTO_REFRESH_MINUTES = intPreferencesKey("auto_refresh_minutes")
        private val KEY_WIDGET_REFRESH_MINUTES = intPreferencesKey("widget_refresh_minutes")
        private val KEY_DEFAULT_HVAC_TEMP = doublePreferencesKey("default_hvac_temp")
        private val KEY_DEFAULT_CHARGER_PRESET = stringPreferencesKey("default_charger_preset")
        private val KEY_TARGET_FINISH_TIME = stringPreferencesKey("target_finish_time_hhmm")
        private val KEY_TARGET_FINISH_RESERVE_MIN = intPreferencesKey("target_finish_reserve_min")
        private val KEY_LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_epoch_ms")
        private val KEY_DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
    }
}
