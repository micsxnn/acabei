package com.micaelsan.acabei.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.acabeiDataStore: DataStore<Preferences> by preferencesDataStore(name = "acabei")

data class AcabeiSettings(
    val serverUrl: String = "",
    val token: String = "",
    val publicUrl: String = "",
    val deviceName: String = Build.MODEL.orEmpty(),
    val notifyDone: Boolean = true,
    val notifyAttention: Boolean = true,
    val notifyReplies: Boolean = true,
    val dynamicColor: Boolean = false,
    val sound: Boolean = true,
    val lastNotifiedUpdate: Int = 0,
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && token.isNotBlank()
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val token = stringPreferencesKey("token")
        val publicUrl = stringPreferencesKey("public_url")
        val deviceName = stringPreferencesKey("device_name")
        val notifyDone = booleanPreferencesKey("notify_done")
        val notifyAttention = booleanPreferencesKey("notify_attention")
        val notifyReplies = booleanPreferencesKey("notify_replies")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val sound = booleanPreferencesKey("sound")
        val lastNotifiedUpdate = intPreferencesKey("last_notified_update")
    }

    val settings: Flow<AcabeiSettings> = context.acabeiDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs ->
            AcabeiSettings(
                serverUrl = prefs[Keys.serverUrl].orEmpty(),
                token = prefs[Keys.token].orEmpty(),
                publicUrl = prefs[Keys.publicUrl].orEmpty(),
                deviceName = prefs[Keys.deviceName] ?: Build.MODEL.orEmpty(),
                notifyDone = prefs[Keys.notifyDone] ?: true,
                notifyAttention = prefs[Keys.notifyAttention] ?: true,
                notifyReplies = prefs[Keys.notifyReplies] ?: true,
                dynamicColor = prefs[Keys.dynamicColor] ?: false,
                sound = prefs[Keys.sound] ?: true,
                lastNotifiedUpdate = prefs[Keys.lastNotifiedUpdate] ?: 0,
            )
        }

    suspend fun save(settings: AcabeiSettings) {
        context.acabeiDataStore.edit { prefs ->
            prefs[Keys.serverUrl] = settings.serverUrl
            prefs[Keys.token] = settings.token
            prefs[Keys.publicUrl] = settings.publicUrl
            prefs[Keys.deviceName] = settings.deviceName
            prefs[Keys.notifyDone] = settings.notifyDone
            prefs[Keys.notifyAttention] = settings.notifyAttention
            prefs[Keys.notifyReplies] = settings.notifyReplies
            prefs[Keys.dynamicColor] = settings.dynamicColor
            prefs[Keys.sound] = settings.sound
            prefs[Keys.lastNotifiedUpdate] = settings.lastNotifiedUpdate
        }
    }
}

class EventStore(private val context: Context) {
    private val key = stringPreferencesKey("events_json")

    val events: Flow<List<AcabeiEvent>> = context.acabeiDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs -> EventJson.decodeEvents(prefs[key]) }

    suspend fun save(events: List<AcabeiEvent>) {
        context.acabeiDataStore.edit { prefs ->
            prefs[key] = EventJson.encodeEvents(events)
        }
    }
}
