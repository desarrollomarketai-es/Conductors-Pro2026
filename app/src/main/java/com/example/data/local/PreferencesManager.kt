package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.DriverConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PreferencesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("driver_prefs", Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true }

    private val _configFlow = MutableStateFlow(loadConfig())
    val configFlow: StateFlow<DriverConfig> = _configFlow.asStateFlow()

    private val _scannerEnabledFlow = MutableStateFlow(prefs.getBoolean(KEY_SCANNER_ENABLED, true))
    val scannerEnabledFlow: StateFlow<Boolean> = _scannerEnabledFlow.asStateFlow()

    // Opt-in explícito: por defecto no se pide ni se usa ubicación.
    private val _gpsRecordingEnabledFlow = MutableStateFlow(
        prefs.getBoolean(KEY_GPS_RECORDING_ENABLED, false)
    )
    val gpsRecordingEnabledFlow: StateFlow<Boolean> = _gpsRecordingEnabledFlow.asStateFlow()

    private val _gpsTrackingPausedFlow = MutableStateFlow(
        prefs.getBoolean(KEY_GPS_TRACKING_PAUSED, false)
    )
    val gpsTrackingPausedFlow: StateFlow<Boolean> = _gpsTrackingPausedFlow.asStateFlow()

    fun getConfig(): DriverConfig = _configFlow.value

    fun saveConfig(config: DriverConfig) {
        try {
            val serialized = json.encodeToString(config)
            prefs.edit().putString(KEY_DRIVER_CONFIG, serialized).apply()
            _configFlow.value = config
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Escritura síncrona y verificable para operaciones críticas como restaurar un backup. */
    fun saveConfigVerified(config: DriverConfig): Boolean {
        return try {
            val serialized = json.encodeToString(config)
            val committed = prefs.edit().putString(KEY_DRIVER_CONFIG, serialized).commit()
            if (committed && loadConfig() == config) {
                _configFlow.value = config
                true
            } else {
                false
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun setScannerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCANNER_ENABLED, enabled).apply()
        _scannerEnabledFlow.value = enabled
    }

    fun getScannerEnabled(): Boolean = prefs.getBoolean(KEY_SCANNER_ENABLED, true)

    fun setGpsRecordingEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_GPS_RECORDING_ENABLED, enabled)
        if (!enabled) {
            editor.putBoolean(KEY_GPS_TRACKING_PAUSED, false)
            _gpsTrackingPausedFlow.value = false
        }
        editor.apply()
        _gpsRecordingEnabledFlow.value = enabled
    }

    fun getGpsRecordingEnabled(): Boolean = prefs.getBoolean(KEY_GPS_RECORDING_ENABLED, false)

    fun setGpsTrackingPaused(paused: Boolean) {
        prefs.edit().putBoolean(KEY_GPS_TRACKING_PAUSED, paused).apply()
        _gpsTrackingPausedFlow.value = paused
    }

    fun isGpsTrackingPaused(): Boolean = prefs.getBoolean(KEY_GPS_TRACKING_PAUSED, false)

    private val _manualZoneCodeFlow = MutableStateFlow(
        prefs.getString(KEY_MANUAL_ZONE_CODE, "") ?: ""
    )
    val manualZoneCodeFlow: StateFlow<String> = _manualZoneCodeFlow.asStateFlow()

    fun getHubWindowX(): Int = prefs.getInt(KEY_HUB_WINDOW_X, Int.MIN_VALUE)

    fun getHubWindowY(): Int = prefs.getInt(KEY_HUB_WINDOW_Y, 120)

    fun saveHubWindowPosition(x: Int, y: Int) {
        prefs.edit()
            .putInt(KEY_HUB_WINDOW_X, x)
            .putInt(KEY_HUB_WINDOW_Y, y)
            .apply()
    }

    fun isHubMinimized(): Boolean = prefs.getBoolean(KEY_HUB_MINIMIZED, false)

    fun setHubMinimized(minimized: Boolean) {
        prefs.edit().putBoolean(KEY_HUB_MINIMIZED, minimized).apply()
    }

    fun getManualZoneCode(): String {
        val saved = _manualZoneCodeFlow.value
        if (saved.isNotBlank()) return saved
        return com.example.domain.geo.ManualZoneCatalog.defaultForCountry(getConfig().countryCode).code
    }

    fun setManualZoneCode(code: String) {
        prefs.edit().putString(KEY_MANUAL_ZONE_CODE, code).apply()
        _manualZoneCodeFlow.value = code
    }

    fun getSecurityPin(): String? = prefs.getString(KEY_PIN, null)

    fun setSecurityPin(pin: String?) {
        if (pin == null) {
            prefs.edit().remove(KEY_PIN).apply()
        } else {
            prefs.edit().putString(KEY_PIN, pin).apply()
        }
    }

    private fun loadConfig(): DriverConfig {
        val raw = prefs.getString(KEY_DRIVER_CONFIG, null) ?: return DriverConfig()
        return try {
            val loaded = json.decodeFromString<DriverConfig>(raw)
            val alreadyMigrated = prefs.getBoolean(KEY_GNC_DEFAULT_MIGRATED, false)
            if (!alreadyMigrated && loaded.gncPricePerM3 == 650.0) {
                val updated = loaded.copy(
                    gncPricePerM3 = 790.0,
                    fuelPricePerLiter = if (loaded.fuelType == "GNC" && loaded.fuelPricePerLiter == 650.0) 790.0 else loaded.fuelPricePerLiter
                )
                prefs.edit()
                    .putString(KEY_DRIVER_CONFIG, json.encodeToString(updated))
                    .putBoolean(KEY_GNC_DEFAULT_MIGRATED, true)
                    .apply()
                updated
            } else {
                if (!alreadyMigrated) {
                    prefs.edit().putBoolean(KEY_GNC_DEFAULT_MIGRATED, true).apply()
                }
                loaded
            }
        } catch (e: Exception) {
            DriverConfig()
        }
    }

    companion object {
        private const val KEY_DRIVER_CONFIG = "key_driver_config"
        private const val KEY_SCANNER_ENABLED = "key_scanner_enabled"
        private const val KEY_GPS_RECORDING_ENABLED = "key_gps_recording_enabled"
        private const val KEY_GPS_TRACKING_PAUSED = "key_gps_tracking_paused"
        private const val KEY_HUB_WINDOW_X = "key_hub_window_x"
        private const val KEY_HUB_WINDOW_Y = "key_hub_window_y"
        private const val KEY_HUB_MINIMIZED = "key_hub_minimized"
        private const val KEY_MANUAL_ZONE_CODE = "key_manual_zone_code"
        private const val KEY_PIN = "key_pin"
        private const val KEY_GNC_DEFAULT_MIGRATED = "key_gnc_default_migrated_v1"

        @Volatile
        private var INSTANCE: PreferencesManager? = null

        fun getInstance(context: Context): PreferencesManager {
            return INSTANCE ?: synchronized(this) {
                val instance = PreferencesManager(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
    }
}
