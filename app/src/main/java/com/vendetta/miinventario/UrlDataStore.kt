package com.vendetta.miinventario

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore("settings")

object UrlDataStore {
    private val URL_KEY = stringPreferencesKey("saved_url")

    suspend fun saveUrl(context: Context, url: String) {
        context.dataStore.edit { prefs ->
            prefs[URL_KEY] = url
        }
    }

    suspend fun clearUrl(context: Context) {
        context.dataStore.edit { prefs ->
            prefs.remove(URL_KEY)
        }
    }

    fun getUrl(context: Context) = context.dataStore.data.map { prefs ->
        prefs[URL_KEY]
    }
}
