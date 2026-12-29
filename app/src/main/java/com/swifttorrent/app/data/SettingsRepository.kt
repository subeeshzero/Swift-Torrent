package com.swifttorrent.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "swift_torrent_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AUTO_STOP_SEEDING = booleanPreferencesKey("auto_stop_seeding")
        val STOP_SEEDING_MOBILE = booleanPreferencesKey("stop_seeding_mobile")
        val RATIO_LIMIT = floatPreferencesKey("ratio_limit")
        val DOWNLOAD_LIMIT_KBPS = intPreferencesKey("download_limit_kbps")
        val UPLOAD_LIMIT_KBPS = intPreferencesKey("upload_limit_kbps")
        val PERSISTENT_SERVICE = booleanPreferencesKey("persistent_service")
        val BATTERY_SAVER_15 = booleanPreferencesKey("battery_saver_15")

        val TURBO_SPEED_MODE = booleanPreferencesKey("turbo_speed_mode")
        val FORCE_ENCRYPTION = booleanPreferencesKey("force_encryption")
        val ENABLE_DHT = booleanPreferencesKey("enable_dht")
        val ENABLE_PEX = booleanPreferencesKey("enable_pex")
        val ENABLE_LSD = booleanPreferencesKey("enable_lsd")
        val AUTO_UPDATE_TRACKERS = booleanPreferencesKey("auto_update_trackers")
        val CUSTOM_TRACKERS = stringPreferencesKey("custom_trackers")
        val LAST_TRACKER_UPDATE = longPreferencesKey("last_tracker_update")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            autoStopSeedingAt100 = prefs[Keys.AUTO_STOP_SEEDING] ?: true,
            stopSeedingOnMobileData = prefs[Keys.STOP_SEEDING_MOBILE] ?: true,
            ratioLimit = prefs[Keys.RATIO_LIMIT] ?: 0.0f,
            downloadSpeedLimitKbps = prefs[Keys.DOWNLOAD_LIMIT_KBPS] ?: 0,
            uploadSpeedLimitKbps = prefs[Keys.UPLOAD_LIMIT_KBPS] ?: 0,
            persistentForegroundService = prefs[Keys.PERSISTENT_SERVICE] ?: true,
            batterySaverStopAt15 = prefs[Keys.BATTERY_SAVER_15] ?: true,
            turboSpeedMode = prefs[Keys.TURBO_SPEED_MODE] ?: true,
            forceProtocolEncryption = prefs[Keys.FORCE_ENCRYPTION] ?: false,
            enableDht = prefs[Keys.ENABLE_DHT] ?: true,
            enablePex = prefs[Keys.ENABLE_PEX] ?: true,
            enableLsd = prefs[Keys.ENABLE_LSD] ?: true,
            autoUpdateTrackers = prefs[Keys.AUTO_UPDATE_TRACKERS] ?: true,
            customTrackers = prefs[Keys.CUSTOM_TRACKERS] ?: "",
            lastTrackerUpdateMs = prefs[Keys.LAST_TRACKER_UPDATE] ?: 0L
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = AppSettings(
                autoStopSeedingAt100 = prefs[Keys.AUTO_STOP_SEEDING] ?: true,
                stopSeedingOnMobileData = prefs[Keys.STOP_SEEDING_MOBILE] ?: true,
                ratioLimit = prefs[Keys.RATIO_LIMIT] ?: 0.0f,
                downloadSpeedLimitKbps = prefs[Keys.DOWNLOAD_LIMIT_KBPS] ?: 0,
                uploadSpeedLimitKbps = prefs[Keys.UPLOAD_LIMIT_KBPS] ?: 0,
                persistentForegroundService = prefs[Keys.PERSISTENT_SERVICE] ?: true,
                batterySaverStopAt15 = prefs[Keys.BATTERY_SAVER_15] ?: true,
                turboSpeedMode = prefs[Keys.TURBO_SPEED_MODE] ?: true,
                forceProtocolEncryption = prefs[Keys.FORCE_ENCRYPTION] ?: false,
                enableDht = prefs[Keys.ENABLE_DHT] ?: true,
                enablePex = prefs[Keys.ENABLE_PEX] ?: true,
                enableLsd = prefs[Keys.ENABLE_LSD] ?: true,
                autoUpdateTrackers = prefs[Keys.AUTO_UPDATE_TRACKERS] ?: true,
                customTrackers = prefs[Keys.CUSTOM_TRACKERS] ?: "",
                lastTrackerUpdateMs = prefs[Keys.LAST_TRACKER_UPDATE] ?: 0L
            )
            val updated = transform(current)
            prefs[Keys.AUTO_STOP_SEEDING] = updated.autoStopSeedingAt100
            prefs[Keys.STOP_SEEDING_MOBILE] = updated.stopSeedingOnMobileData
            prefs[Keys.RATIO_LIMIT] = updated.ratioLimit
            prefs[Keys.DOWNLOAD_LIMIT_KBPS] = updated.downloadSpeedLimitKbps
            prefs[Keys.UPLOAD_LIMIT_KBPS] = updated.uploadSpeedLimitKbps
            prefs[Keys.PERSISTENT_SERVICE] = updated.persistentForegroundService
            prefs[Keys.BATTERY_SAVER_15] = updated.batterySaverStopAt15
            prefs[Keys.TURBO_SPEED_MODE] = updated.turboSpeedMode
            prefs[Keys.FORCE_ENCRYPTION] = updated.forceProtocolEncryption
            prefs[Keys.ENABLE_DHT] = updated.enableDht
            prefs[Keys.ENABLE_PEX] = updated.enablePex
            prefs[Keys.ENABLE_LSD] = updated.enableLsd
            prefs[Keys.AUTO_UPDATE_TRACKERS] = updated.autoUpdateTrackers
            prefs[Keys.CUSTOM_TRACKERS] = updated.customTrackers
            prefs[Keys.LAST_TRACKER_UPDATE] = updated.lastTrackerUpdateMs
        }
    }
}
