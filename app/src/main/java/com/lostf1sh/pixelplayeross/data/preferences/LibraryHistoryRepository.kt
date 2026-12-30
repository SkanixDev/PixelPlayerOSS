package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the user keeps in "Your Library" (liked albums, followed artists), when each entry was last
 * played, and which ones are pinned. Keys come from LibraryKeys.
 */
@Singleton
class LibraryHistoryRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val json: Json
) {
    val lastPlayedFlow: Flow<Map<String, Long>> = dataStore.data
        .map { decode(it[LAST_PLAYED]) }
        .distinctUntilChanged()

    val pinnedFlow: Flow<Set<String>> = dataStore.data
        .map { it[PINNED].orEmpty() }
        .distinctUntilChanged()

    val savedFlow: Flow<Set<String>> = dataStore.data
        .map { it[SAVED].orEmpty() }
        .distinctUntilChanged()

    suspend fun toggleSaved(key: String) {
        dataStore.edit { preferences ->
            val saved = preferences[SAVED].orEmpty()
            preferences[SAVED] = if (key in saved) saved - key else saved + key
        }
    }

    suspend fun recordPlayed(key: String, timestamp: Long = System.currentTimeMillis()) {
        dataStore.edit { preferences ->
            val updated = decode(preferences[LAST_PLAYED]) + (key to timestamp)
            val trimmed = updated.entries
                .sortedByDescending { it.value }
                .take(MAX_ENTRIES)
                .associate { it.key to it.value }
            preferences[LAST_PLAYED] = json.encodeToString(trimmed)
        }
    }

    suspend fun togglePinned(key: String) {
        dataStore.edit { preferences ->
            val pinned = preferences[PINNED].orEmpty()
            preferences[PINNED] = if (key in pinned) pinned - key else pinned + key
        }
    }

    private fun decode(raw: String?): Map<String, Long> =
        raw?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()

    private companion object {
        const val MAX_ENTRIES = 300
        val LAST_PLAYED = stringPreferencesKey("library_last_played")
        val PINNED = stringSetPreferencesKey("library_pinned")
        val SAVED = stringSetPreferencesKey("library_saved")
    }
}
