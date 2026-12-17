package com.micaelsan.acabei.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
    val ipv6Url: String = "",
    val deviceName: String = Build.MODEL.orEmpty(),
    val notifyDone: Boolean = true,
    val notifyAttention: Boolean = true,
    val notifyReplies: Boolean = true,
    val dynamicColor: Boolean = false,
    val sound: Boolean = true,
    val lastNotifiedVersion: String = "",
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && token.isNotBlank()
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val token = stringPreferencesKey("token")
        val publicUrl = stringPreferencesKey("public_url")
        val ipv6Url = stringPreferencesKey("ipv6_url")
        val deviceName = stringPreferencesKey("device_name")
        val notifyDone = booleanPreferencesKey("notify_done")
        val notifyAttention = booleanPreferencesKey("notify_attention")
        val notifyReplies = booleanPreferencesKey("notify_replies")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val sound = booleanPreferencesKey("sound")
        val lastNotifiedVersion = stringPreferencesKey("last_notified_version")
    }

    val settings: Flow<AcabeiSettings> = context.acabeiDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs ->
            AcabeiSettings(
                serverUrl = prefs[Keys.serverUrl].orEmpty(),
                token = prefs[Keys.token].orEmpty(),
                publicUrl = prefs[Keys.publicUrl].orEmpty(),
                ipv6Url = prefs[Keys.ipv6Url].orEmpty(),
                deviceName = prefs[Keys.deviceName] ?: Build.MODEL.orEmpty(),
                notifyDone = prefs[Keys.notifyDone] ?: true,
                notifyAttention = prefs[Keys.notifyAttention] ?: true,
                notifyReplies = prefs[Keys.notifyReplies] ?: true,
                dynamicColor = prefs[Keys.dynamicColor] ?: false,
                sound = prefs[Keys.sound] ?: true,
                lastNotifiedVersion = prefs[Keys.lastNotifiedVersion].orEmpty(),
            )
        }

    suspend fun save(settings: AcabeiSettings) {
        context.acabeiDataStore.edit { prefs ->
            prefs[Keys.serverUrl] = settings.serverUrl
            prefs[Keys.token] = settings.token
            prefs[Keys.publicUrl] = settings.publicUrl
            prefs[Keys.ipv6Url] = settings.ipv6Url
            prefs[Keys.deviceName] = settings.deviceName
            prefs[Keys.notifyDone] = settings.notifyDone
            prefs[Keys.notifyAttention] = settings.notifyAttention
            prefs[Keys.notifyReplies] = settings.notifyReplies
            prefs[Keys.dynamicColor] = settings.dynamicColor
            prefs[Keys.sound] = settings.sound
            prefs[Keys.lastNotifiedVersion] = settings.lastNotifiedVersion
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

// última atualização conhecida — o card sobrevive a reinício do app
// mesmo sem conexão nenhuma no momento
class UpdateStore(private val context: Context) {
    private val key = stringPreferencesKey("update_json")

    val update: Flow<UpdateInfo?> = context.acabeiDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs -> EventJson.decodeUpdate(prefs[key]) }

    suspend fun save(update: UpdateInfo?) {
        context.acabeiDataStore.edit { prefs ->
            if (update == null) prefs.remove(key)
            else prefs[key] = EventJson.json.encodeToString(UpdateInfo.serializer(), update)
        }
    }
}
