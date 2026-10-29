package com.foxcode.mymusik

import android.net.Uri
import androidx.media3.common.Player

enum class Mood {
    ANY,
    CALM,
    FUN
}

enum class TrackMoodOverride {
    CALM,
    FUN
}

enum class LibraryFilter {
    ALL,
    FAVORITES
}

data class AppSettings(
    val mood: Mood = Mood.ANY,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queueIds: List<String> = emptyList(),
    val currentTrackId: String? = null,
    val currentPositionMs: Long = 0L,
    val legacyImported: Boolean = false,
    val trackMoodOverrides: Map<String, TrackMoodOverride> = emptyMap()
)

data class PlaybackUiState(
    val currentTrackId: String? = null,
    val currentTrackTitle: String? = null,
    val currentArtist: String? = null,
    val currentArtwork: ByteArray? = null,
    val totalTracks: Int = 0,
    val totalFavorites: Int = 0,
    val mood: Mood = Mood.ANY,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val isBusy: Boolean = false,
    val status: String = "",
    val isPlaying: Boolean = false,
    val isFavorite: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val permissionRequired: Boolean = false,
    val debugMenu: DebugMenuUiState = DebugMenuUiState()
)

data class ScannedTrack(
    val id: String,
    val contentUri: Uri,
    val filePath: String?,
    val displayName: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val artworkUri: Uri?
)

data class TrackAnalysis(
    val embedding: FloatArray,
    val moodRelaxed: Float,
    val moodHappy: Float,
    val moodParty: Float
)

data class DebugMenuUiState(
    val totalTracks: Int = 0,
    val calmTracks: Int = 0,
    val funTracks: Int = 0,
    val tracks: List<DebugTrackUiState> = emptyList()
)

data class DebugTrackUiState(
    val id: String,
    val title: String,
    val artist: String,
    val calmScore: Float,
    val funScore: Float,
    val override: TrackMoodOverride? = null,
    val effectiveMood: TrackMoodOverride? = null
)
