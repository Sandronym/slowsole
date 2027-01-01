package com.slowsole.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.WarningConfig
import com.slowsole.app.ui.theme.ThemePaletteConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.slowSoleDataStore by preferencesDataStore(name = "slowsole_settings")

enum class ThemeMode(val displayNameDe: String) {
    DARK("Dunkel"),
    LIGHT("Hell"),
    SYSTEM("System")
}

enum class AudioOutputMode(val displayNameDe: String, val subtitleDe: String) {
    BLUETOOTH_MEDIA(
        "Autoradio (Bluetooth)",
        "Ausgabe über verbundenes Bluetooth-Audio / Medienkanal"
    ),
    PHONE_SPEAKER(
        "Handy-Lautsprecher",
        "Direkt über den internen Lautsprecher – auch bei aktivem Bluetooth"
    )
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val autoStartOnBluetoothEnabled: Boolean = true,
    val savedCarDevices: List<CarBluetoothDevice> = emptyList(),
    val generalThresholdPercent: Double = 10.0,
    val radarThresholdPercent: Double = 5.0,
    val radarDistanceMeters: Double = 500.0,
    val enableOverlay: Boolean = true,
    val alwaysOnDimmedSignOverlay: Boolean = true,
    val enableVibration: Boolean = true,
    val enableSound: Boolean = true,
    val stage1SoundId: String = "soft_tick",
    val stage2SoundId: String = "radar_dual_alarm",
    val audioOutputMode: AudioOutputMode = AudioOutputMode.BLUETOOTH_MEDIA,
    val voiceStandbyEnabled: Boolean = true,
    val calendarBridgeEnabled: Boolean = true,
    val calendarBridgeAutoDelete: Boolean = true,
    val defaultConstructionLengthMeters: Double = 2_000.0,
    val defaultReportedRadarType: RadarType = RadarType.MOBILE,
    val autoFetchOsmEnabled: Boolean = true,
    /** Test-phase safety switch: uploads to OpenStreetMap are opt-in and off by default. */
    val allowOsmSubmissions: Boolean = false,
    val osmCacheMaxAgeHours: Int = 72,
    val osmContributorSignature: String = "SlowSole",
    val showDemoTab: Boolean = true,
    val rgbModeEnabled: Boolean = false,
    val hausmeisterEnabled: Boolean = true,
    val themePalettes: ThemePaletteConfig? = null
) {
    fun toWarningConfig(): WarningConfig = WarningConfig(
        generalThresholdPercent = generalThresholdPercent,
        radarThresholdPercent = radarThresholdPercent,
        radarDistanceMeters = radarDistanceMeters
    )
}

class SettingsRepository(private val context: Context) {

    private val fastSyncPrefs = context.getSharedPreferences(FAST_SYNC_PREFS_NAME, Context.MODE_PRIVATE)

    val settingsFlow: Flow<UserSettings> = context.slowSoleDataStore.data.map { prefs ->
        val themeMode = prefs[KEY_THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.DARK
        val paletteRaw = prefs[KEY_THEME_PALETTES]
        UserSettings(
            themeMode = themeMode,
            autoStartOnBluetoothEnabled = prefs[KEY_AUTO_START_BT] ?: true,
            savedCarDevices = decodeCarDevices(prefs[KEY_SAVED_CARS]),
            generalThresholdPercent = prefs[KEY_GENERAL_THRESHOLD_PCT] ?: 10.0,
            radarThresholdPercent = prefs[KEY_RADAR_THRESHOLD_PCT] ?: 5.0,
            radarDistanceMeters = prefs[KEY_RADAR_DISTANCE_M] ?: 500.0,
            enableOverlay = prefs[KEY_ENABLE_OVERLAY] ?: true,
            alwaysOnDimmedSignOverlay = prefs[KEY_ALWAYS_ON_DIMMED_OVERLAY] ?: true,
            enableVibration = prefs[KEY_ENABLE_VIBRATION] ?: true,
            enableSound = prefs[KEY_ENABLE_SOUND] ?: true,
            stage1SoundId = prefs[KEY_STAGE1_SOUND_ID] ?: "soft_tick",
            stage2SoundId = prefs[KEY_STAGE2_SOUND_ID] ?: "radar_dual_alarm",
            audioOutputMode = prefs[KEY_AUDIO_OUTPUT]?.let { runCatching { AudioOutputMode.valueOf(it) }.getOrNull() }
                ?: AudioOutputMode.BLUETOOTH_MEDIA,
            voiceStandbyEnabled = prefs[KEY_VOICE_STANDBY] ?: true,
            calendarBridgeEnabled = prefs[KEY_CALENDAR_BRIDGE] ?: true,
            calendarBridgeAutoDelete = prefs[KEY_CALENDAR_AUTO_DELETE] ?: true,
            defaultConstructionLengthMeters = prefs[KEY_CONSTRUCTION_LENGTH_M] ?: 2_000.0,
            defaultReportedRadarType = prefs[KEY_DEFAULT_RADAR_TYPE]?.let { runCatching { RadarType.valueOf(it) }.getOrNull() }
                ?: RadarType.MOBILE,
            autoFetchOsmEnabled = prefs[KEY_AUTO_FETCH_OSM] ?: true,
            allowOsmSubmissions = prefs[KEY_ALLOW_OSM_SUBMISSIONS] ?: false,
            osmCacheMaxAgeHours = prefs[KEY_OSM_CACHE_HOURS] ?: 72,
            osmContributorSignature = prefs[KEY_OSM_SIGNATURE] ?: "SlowSole",
            showDemoTab = prefs[KEY_SHOW_DEMO_TAB] ?: true,
            rgbModeEnabled = prefs[KEY_RGB_MODE] ?: false,
            hausmeisterEnabled = prefs[KEY_HAUSMEISTER_ENABLED] ?: true,
            themePalettes = paletteRaw?.takeIf { it.isNotBlank() }?.let {
                runCatching { ThemePaletteConfig.decode(it, dark = themeMode != ThemeMode.LIGHT) }.getOrNull()
            }
        )
    }

    /**
     * Synchronous fast-path read for [com.slowsole.app.service.BluetoothReceiver] so ACL broadcasts
     * finish in < 2 ms without WakeLocks or launching blocking coroutines on the main thread.
     */
    fun getSavedCarsFastSync(): List<CarBluetoothDevice> =
        decodeCarDevices(fastSyncPrefs.getString(KEY_SAVED_CARS.name, null))

    fun isAutoStartOnBluetoothEnabledFastSync(): Boolean =
        fastSyncPrefs.getBoolean(KEY_AUTO_START_BT.name, true)

    suspend fun setThemeMode(mode: ThemeMode) = update { it[KEY_THEME_MODE] = mode.name }

    suspend fun setAutoStartOnBluetoothEnabled(enabled: Boolean) {
        fastSyncPrefs.edit().putBoolean(KEY_AUTO_START_BT.name, enabled).apply()
        update { it[KEY_AUTO_START_BT] = enabled }
    }

    suspend fun setSavedCarDevices(devices: List<CarBluetoothDevice>) {
        val encoded = encodeCarDevices(devices)
        fastSyncPrefs.edit().putString(KEY_SAVED_CARS.name, encoded).apply()
        update { it[KEY_SAVED_CARS] = encoded }
    }

    suspend fun toggleCarDevice(device: CarBluetoothDevice, current: List<CarBluetoothDevice>) {
        val exists = current.any {
            it.address.equals(device.address, ignoreCase = true) ||
                (it.address.isBlank() && it.name.equals(device.name, ignoreCase = true))
        }
        val updated = if (exists) {
            current.filterNot {
                it.address.equals(device.address, ignoreCase = true) ||
                    (it.address.isBlank() && it.name.equals(device.name, ignoreCase = true))
            }
        } else {
            current + device
        }
        setSavedCarDevices(updated)
    }

    suspend fun setGeneralThresholdPercent(value: Double) =
        update { it[KEY_GENERAL_THRESHOLD_PCT] = value.coerceIn(0.0, 40.0) }

    suspend fun setRadarThresholdPercent(value: Double) =
        update { it[KEY_RADAR_THRESHOLD_PCT] = value.coerceIn(0.0, 30.0) }

    suspend fun setRadarDistanceMeters(value: Double) =
        update { it[KEY_RADAR_DISTANCE_M] = value.coerceIn(150.0, 2_000.0) }

    suspend fun setEnableOverlay(enabled: Boolean) = update { it[KEY_ENABLE_OVERLAY] = enabled }
    suspend fun setAlwaysOnDimmedSignOverlay(enabled: Boolean) =
        update { it[KEY_ALWAYS_ON_DIMMED_OVERLAY] = enabled }
    suspend fun setEnableVibration(enabled: Boolean) = update { it[KEY_ENABLE_VIBRATION] = enabled }
    suspend fun setEnableSound(enabled: Boolean) = update { it[KEY_ENABLE_SOUND] = enabled }
    suspend fun setStage1SoundId(id: String) = update { it[KEY_STAGE1_SOUND_ID] = id }
    suspend fun setStage2SoundId(id: String) = update { it[KEY_STAGE2_SOUND_ID] = id }
    suspend fun setAudioOutputMode(mode: AudioOutputMode) = update { it[KEY_AUDIO_OUTPUT] = mode.name }
    suspend fun setVoiceStandbyEnabled(enabled: Boolean) = update { it[KEY_VOICE_STANDBY] = enabled }
    suspend fun setCalendarBridgeEnabled(enabled: Boolean) = update { it[KEY_CALENDAR_BRIDGE] = enabled }
    suspend fun setCalendarBridgeAutoDelete(enabled: Boolean) = update { it[KEY_CALENDAR_AUTO_DELETE] = enabled }
    suspend fun setDefaultConstructionLengthMeters(meters: Double) =
        update { it[KEY_CONSTRUCTION_LENGTH_M] = meters.coerceIn(200.0, 20_000.0) }
    suspend fun setDefaultReportedRadarType(type: RadarType) = update { it[KEY_DEFAULT_RADAR_TYPE] = type.name }
    suspend fun setAutoFetchOsmEnabled(enabled: Boolean) = update { it[KEY_AUTO_FETCH_OSM] = enabled }
    suspend fun setAllowOsmSubmissions(enabled: Boolean) = update { it[KEY_ALLOW_OSM_SUBMISSIONS] = enabled }
    suspend fun setOsmContributorSignature(sig: String) = update { it[KEY_OSM_SIGNATURE] = sig.trim().ifBlank { "SlowSole" } }
    suspend fun setShowDemoTab(enabled: Boolean) = update { it[KEY_SHOW_DEMO_TAB] = enabled }
    suspend fun setRgbModeEnabled(enabled: Boolean) = update { it[KEY_RGB_MODE] = enabled }
    suspend fun setHausmeisterEnabled(enabled: Boolean) = update { it[KEY_HAUSMEISTER_ENABLED] = enabled }
    suspend fun setThemePalettes(config: ThemePaletteConfig?) = update { prefs ->
        if (config == null) prefs.remove(KEY_THEME_PALETTES) else prefs[KEY_THEME_PALETTES] = config.toJson()
    }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.slowSoleDataStore.edit(block)
    }

    companion object {
        private const val FAST_SYNC_PREFS_NAME = "slowsole_bt_fast_sync"

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AUTO_START_BT = booleanPreferencesKey("auto_start_bt")
        private val KEY_SAVED_CARS = stringPreferencesKey("saved_cars_json")
        private val KEY_GENERAL_THRESHOLD_PCT = doublePreferencesKey("general_threshold_pct")
        private val KEY_RADAR_THRESHOLD_PCT = doublePreferencesKey("radar_threshold_pct")
        private val KEY_RADAR_DISTANCE_M = doublePreferencesKey("radar_distance_m")
        private val KEY_ENABLE_OVERLAY = booleanPreferencesKey("enable_overlay")
        private val KEY_ALWAYS_ON_DIMMED_OVERLAY = booleanPreferencesKey("always_on_dimmed_overlay")
        private val KEY_ENABLE_VIBRATION = booleanPreferencesKey("enable_vibration")
        private val KEY_ENABLE_SOUND = booleanPreferencesKey("enable_sound")
        private val KEY_STAGE1_SOUND_ID = stringPreferencesKey("stage1_sound_id")
        private val KEY_STAGE2_SOUND_ID = stringPreferencesKey("stage2_sound_id")
        private val KEY_AUDIO_OUTPUT = stringPreferencesKey("audio_output")
        private val KEY_VOICE_STANDBY = booleanPreferencesKey("voice_standby")
        private val KEY_CALENDAR_BRIDGE = booleanPreferencesKey("calendar_bridge_enabled")
        private val KEY_CALENDAR_AUTO_DELETE = booleanPreferencesKey("calendar_bridge_auto_delete")
        private val KEY_CONSTRUCTION_LENGTH_M = doublePreferencesKey("default_construction_length_m")
        private val KEY_DEFAULT_RADAR_TYPE = stringPreferencesKey("default_radar_type")
        private val KEY_AUTO_FETCH_OSM = booleanPreferencesKey("auto_fetch_osm")
        private val KEY_ALLOW_OSM_SUBMISSIONS = booleanPreferencesKey("allow_osm_submissions")
        private val KEY_OSM_CACHE_HOURS = intPreferencesKey("osm_cache_hours")
        private val KEY_OSM_SIGNATURE = stringPreferencesKey("osm_signature")
        private val KEY_SHOW_DEMO_TAB = booleanPreferencesKey("show_demo_tab")
        private val KEY_RGB_MODE = booleanPreferencesKey("rgb_mode_enabled")
        private val KEY_HAUSMEISTER_ENABLED = booleanPreferencesKey("hausmeister_enabled")
        private val KEY_THEME_PALETTES = stringPreferencesKey("theme_palettes_json")

        fun encodeCarDevices(devices: List<CarBluetoothDevice>): String {
            val arr = JSONArray()
            for (d in devices) {
                arr.put(JSONObject().apply {
                    put("name", d.name)
                    put("address", d.address)
                })
            }
            return arr.toString()
        }

        fun decodeCarDevices(raw: String?): List<CarBluetoothDevice> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name")
                        val address = obj.optString("address")
                        if (name.isNotBlank() || address.isNotBlank()) {
                            add(CarBluetoothDevice(name = name.ifBlank { address }, address = address))
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
