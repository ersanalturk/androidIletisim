package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "yakinag_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val LOCAL_NODE_ID = stringPreferencesKey("local_node_id")
    }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isNotBlank()) model.take(24) else "Android Cihaz"
    }

    val deviceNameFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: defaultDeviceName()
    }

    suspend fun setDeviceName(name: String) {
        val sanitized = name.trim().take(28)
        if (sanitized.isNotEmpty()) {
            context.dataStore.edit { prefs ->
                prefs[Keys.DEVICE_NAME] = sanitized
            }
        }
    }

    suspend fun getOrCreateLocalNodeId(): String {
        val current = context.dataStore.data.first()[Keys.LOCAL_NODE_ID]
        if (!current.isNullOrBlank()) return current
        val generated = UUID.randomUUID().toString()
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_NODE_ID] = generated
        }
        return generated
    }

    suspend fun getDeviceNameSnapshot(): String {
        return deviceNameFlow.first()
    }
}
