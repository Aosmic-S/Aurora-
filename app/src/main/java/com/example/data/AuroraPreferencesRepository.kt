package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.auroraDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "aurora_device_prefs"
)

class AuroraPreferencesRepository(private val context: Context) {
    companion object {
        private val KEY_SAVED_DEVICE_IP = stringPreferencesKey("saved_device_ip")
        private val KEY_RECENT_HOSTS = stringPreferencesKey("recent_hosts")
    }

    val savedDeviceIpFlow: Flow<String?> = context.auroraDataStore.data.map { prefs ->
        prefs[KEY_SAVED_DEVICE_IP]
    }

    val recentHostsFlow: Flow<List<String>> = context.auroraDataStore.data.map { prefs ->
        val raw = prefs[KEY_RECENT_HOSTS].orEmpty()
        if (raw.isBlank()) {
            listOf("192.168.4.1", "aurora.local", "127.0.0.1:18080")
        } else {
            raw.split(",").filter { it.isNotBlank() }.distinct()
        }
    }

    suspend fun saveDeviceIp(ip: String) {
        context.auroraDataStore.edit { prefs ->
            prefs[KEY_SAVED_DEVICE_IP] = ip
            val currentList = prefs[KEY_RECENT_HOSTS]
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?.toMutableList()
                ?: mutableListOf("192.168.4.1", "aurora.local", "127.0.0.1:18080")
            currentList.remove(ip)
            currentList.add(0, ip)
            prefs[KEY_RECENT_HOSTS] = currentList.take(5).joinToString(",")
        }
    }

    suspend fun clearSavedDeviceIp() {
        context.auroraDataStore.edit { prefs ->
            prefs.remove(KEY_SAVED_DEVICE_IP)
        }
    }
}
