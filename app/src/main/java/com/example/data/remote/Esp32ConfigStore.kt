package com.example.data.remote

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.esp32DataStore: DataStore<Preferences> by preferencesDataStore(
    name = "aquasync_esp32_prefs"
)

class Esp32ConfigStore(private val context: Context) {

    private object Keys {
        val ENDPOINT_URL = stringPreferencesKey("esp32_endpoint_url")
        val DEVICE_ID = stringPreferencesKey("esp32_device_id")
        val AUTH_TOKEN = stringPreferencesKey("esp32_auth_token")
        val POLL_INTERVAL = intPreferencesKey("esp32_poll_interval")
        val ENABLED = booleanPreferencesKey("esp32_enabled")
    }

    val config: Flow<Esp32ConnectionConfig> = context.esp32DataStore.data.map { prefs ->
        Esp32ConnectionConfig(
            endpointUrl = prefs[Keys.ENDPOINT_URL] ?: "",
            deviceId = prefs[Keys.DEVICE_ID] ?: "esp32-tank-01",
            authToken = prefs[Keys.AUTH_TOKEN] ?: "",
            pollIntervalSeconds = (prefs[Keys.POLL_INTERVAL] ?: 5).coerceIn(3, 60),
            enabled = prefs[Keys.ENABLED] ?: false
        )
    }

    suspend fun saveConfig(config: Esp32ConnectionConfig) {
        context.esp32DataStore.edit { prefs ->
            prefs[Keys.ENDPOINT_URL] = config.endpointUrl.trim()
            prefs[Keys.DEVICE_ID] = config.deviceId.trim().take(64)
            prefs[Keys.AUTH_TOKEN] = config.authToken.trim().take(256)
            prefs[Keys.POLL_INTERVAL] = config.pollIntervalSeconds.coerceIn(3, 60)
            prefs[Keys.ENABLED] = config.enabled
        }
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.esp32DataStore.edit { prefs ->
            prefs[Keys.ENABLED] = enabled
        }
    }
}
