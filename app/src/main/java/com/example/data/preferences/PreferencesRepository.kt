package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "prime_settings")

data class UserPreferences(
    val darkMode: Boolean = true,
    val wifiOnly: Boolean = false,
    val exportToPublicDownloads: Boolean = true
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val EXPORT_PUBLIC = booleanPreferencesKey("export_public_downloads")
    }

    val userPreferences: Flow<UserPreferences> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            UserPreferences(
                darkMode = prefs[Keys.DARK_MODE] ?: true,
                wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
                exportToPublicDownloads = prefs[Keys.EXPORT_PUBLIC] ?: true
            )
        }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setExportToPublicDownloads(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EXPORT_PUBLIC] = enabled }
    }
}
