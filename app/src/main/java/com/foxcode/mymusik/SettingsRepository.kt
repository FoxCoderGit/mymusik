package com.foxcode.mymusik

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.Player
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appSettingsDataStore by preferencesDataStore(name = "app_settings")

class SettingsRepository(private val context: Context) {
    private val queueSeparator = "\u001F"

    val settings: Flow<AppSettings> = context.appSettingsDataStore.data.map { prefs ->
        AppSettings(
            mood = prefs[keyMood]?.let(Mood::valueOf) ?: Mood.ANY,
            filter = prefs[keyFilter]?.let(LibraryFilter::valueOf) ?: LibraryFilter.ALL,
            shuffleEnabled = prefs[keyShuffle] ?: false,
            repeatMode = prefs[keyRepeatMode] ?: Player.REPEAT_MODE_OFF,
            queueIds = decodeQueue(prefs[keyQueueIds]),
            currentTrackId = prefs[keyCurrentTrackId],
            currentPositionMs = prefs[keyCurrentPositionMs] ?: 0L,
            legacyImported = prefs[keyLegacyImported] ?: false,
            trackMoodOverrides = decodeTrackMoodOverrides(prefs[keyTrackMoodOverrides])
        )
    }

    suspend fun setMood(mood: Mood) = update { it[keyMood] = mood.name }

    suspend fun setFilter(filter: LibraryFilter) = update { it[keyFilter] = filter.name }

    suspend fun setShuffleEnabled(enabled: Boolean) = update { it[keyShuffle] = enabled }

    suspend fun setRepeatMode(repeatMode: Int) = update { it[keyRepeatMode] = repeatMode }

    suspend fun setPlaybackSnapshot(
        queueIds: List<String>,
        currentTrackId: String?,
        currentPositionMs: Long
    ) = update {
        it[keyQueueIds] = encodeQueue(queueIds)
        if (currentTrackId == null) {
            it.remove(keyCurrentTrackId)
        } else {
            it[keyCurrentTrackId] = currentTrackId
        }
        it[keyCurrentPositionMs] = currentPositionMs
    }

    suspend fun setLegacyImported(imported: Boolean) = update { it[keyLegacyImported] = imported }

    suspend fun setTrackMoodOverride(trackId: String, override: TrackMoodOverride?) = update {
        val overrides = decodeTrackMoodOverrides(it[keyTrackMoodOverrides]).toMutableMap()
        if (override == null) {
            overrides.remove(trackId)
        } else {
            overrides[trackId] = override
        }

        val encoded = encodeTrackMoodOverrides(overrides)
        if (encoded.isBlank()) {
            it.remove(keyTrackMoodOverrides)
        } else {
            it[keyTrackMoodOverrides] = encoded
        }
    }

    suspend fun settingsSnapshot(): AppSettings = settings.first()

    private suspend fun update(block: suspend (MutablePreferencesAdapter) -> Unit) {
        context.appSettingsDataStore.edit { prefs ->
            block(MutablePreferencesAdapter(prefs))
        }
    }

    private fun encodeQueue(queueIds: List<String>): String = queueIds.joinToString(queueSeparator)

    private fun decodeQueue(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return value.split(queueSeparator).filter { it.isNotBlank() }
    }

    private fun encodeTrackMoodOverrides(overrides: Map<String, TrackMoodOverride>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries.joinToString(entrySeparator) { (trackId, mood) ->
            trackId + fieldSeparator + mood.name
        }
    }

    private fun decodeTrackMoodOverrides(value: String?): Map<String, TrackMoodOverride> {
        if (value.isNullOrBlank()) return emptyMap()
        return value.split(entrySeparator)
            .mapNotNull { entry ->
                val parts = entry.split(fieldSeparator, limit = 2)
                if (parts.size != 2 || parts[0].isBlank()) return@mapNotNull null
                val mood = runCatching { TrackMoodOverride.valueOf(parts[1]) }.getOrNull() ?: return@mapNotNull null
                parts[0] to mood
            }
            .toMap()
    }

    private class MutablePreferencesAdapter(private val prefs: androidx.datastore.preferences.core.MutablePreferences) {
        operator fun <T> get(key: Preferences.Key<T>): T? = prefs[key]

        operator fun <T> set(key: Preferences.Key<T>, value: T) {
            prefs[key] = value
        }

        fun <T> remove(key: Preferences.Key<T>) {
            prefs.remove(key)
        }
    }

    companion object {
        private const val entrySeparator = "\u001E"
        private const val fieldSeparator = "\u001F"
        private val keyMood = stringPreferencesKey("mood")
        private val keyFilter = stringPreferencesKey("filter")
        private val keyShuffle = booleanPreferencesKey("shuffle")
        private val keyRepeatMode = intPreferencesKey("repeat_mode")
        private val keyQueueIds = stringPreferencesKey("queue_ids")
        private val keyCurrentTrackId = stringPreferencesKey("current_track_id")
        private val keyCurrentPositionMs = longPreferencesKey("current_position_ms")
        private val keyLegacyImported = booleanPreferencesKey("legacy_imported")
        private val keyTrackMoodOverrides = stringPreferencesKey("track_mood_overrides")
    }
}
