package com.foxcode.mymusik

import android.app.Application
import android.content.ComponentName
import android.media.MediaMetadataRetriever
import android.os.Bundle
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContainer = (application as AiMusicApp).container

    private val _controllerState = MutableStateFlow(ControllerSnapshot())
    private val _status = MutableStateFlow("")
    private val _isBusy = MutableStateFlow(false)
    private val _permissionRequired = MutableStateFlow(false)

    private var controller: MediaController? = null
    private var playerListener: Player.Listener? = null
    private var syncJob: Job? = null

    private val settingsFlow = appContainer.settingsRepository.settings
    private val allTracksFlow = appContainer.libraryRepository.observeTracks(LibraryFilter.ALL)

    private val currentTrackFlow = _controllerState
        .map { it.currentTrackId }
        .distinctUntilChanged()
        .flatMapLatest { trackId ->
            if (trackId == null) {
                flowOf(null)
            } else {
                appContainer.libraryRepository.observeTrack(trackId)
            }
        }

    private val baseUiState = combine(
        settingsFlow,
        appContainer.libraryRepository.observeLibrarySummary(),
        _controllerState,
        currentTrackFlow
    ) { settings, summary, controllerState, currentTrack ->
        PlaybackUiState(
            currentTrackId = controllerState.currentTrackId,
            currentTrackTitle = controllerState.title ?: "FoxCode Music",
            currentArtist = controllerState.artist ?: "AI DJ Ready",
            currentArtwork = controllerState.artwork,
            totalTracks = summary.first,
            totalFavorites = summary.second,
            mood = settings.mood,
            filter = settings.filter,
            isPlaying = controllerState.isPlaying,
            isFavorite = currentTrack?.isFavorite == true,
            shuffleEnabled = controllerState.shuffleEnabled,
            repeatMode = controllerState.repeatMode,
            currentPositionMs = controllerState.currentPositionMs,
            durationMs = controllerState.durationMs
        )
    }

    private val debugInfoFlow = combine(
        baseUiState,
        allTracksFlow,
        settingsFlow,
    ) { baseState, tracks, settings ->
        baseState to buildDebugMenuState(tracks, settings.trackMoodOverrides)
    }

    val uiState = combine(
        debugInfoFlow,
        _isBusy,
        _status,
        _permissionRequired
    ) { debugInfo, isBusy, status, permissionRequired ->
        val (baseState, debugMenu) = debugInfo
        baseState.copy(
            isBusy = isBusy,
            status = if (permissionRequired) {
                "Grant audio access to index your library"
            } else {
                status
            },
            permissionRequired = permissionRequired,
            debugMenu = debugMenu
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlaybackUiState()
    )

    init {
        connectController()
        if (!_permissionRequired.value) syncLibrary(analyze = false)
    }

    fun onPermissionChanged(granted: Boolean) {
        _permissionRequired.value = !granted
        if (granted) syncLibrary(analyze = false)
    }

    fun onSyncLibrary() {
        if (_permissionRequired.value) {
            _status.value = "Grant audio access to index your library"
            return
        }
        syncLibrary()
    }

    fun onPlayPause() {
        if (_permissionRequired.value) return
        val controller = controller ?: return
        if (controller.mediaItemCount == 0 || controller.currentMediaItem == null) {
            sendCustomCommand(COMMAND_PLAY_RECOMMENDED)
            return
        }
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun onNext() {
        if (_permissionRequired.value) return
        val controller = controller ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        } else {
            sendCustomCommand(COMMAND_PLAY_RECOMMENDED)
        }
    }

    fun onPrevious() {
        val controller = controller ?: return
        if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else {
            controller.seekTo(0L)
        }
    }

    fun onToggleFavorite() {
        sendCustomCommand(COMMAND_TOGGLE_FAVORITE)
    }

    fun onDislike() {
        sendCustomCommand(COMMAND_DISLIKE_CURRENT)
    }

    fun onMoodChange(mood: Mood) {
        viewModelScope.launch {
            appContainer.settingsRepository.setMood(mood)
            sendCustomCommand(COMMAND_REFRESH_QUEUE)
        }
    }

    fun onFilterChange(filter: LibraryFilter) {
        viewModelScope.launch {
            appContainer.settingsRepository.setFilter(filter)
            sendCustomCommand(COMMAND_REFRESH_QUEUE)
        }
    }

    fun onToggleShuffle() {
        val controller = controller ?: return
        val newValue = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = newValue
        viewModelScope.launch {
            appContainer.settingsRepository.setShuffleEnabled(newValue)
            refreshControllerState(loadArtwork = false)
        }
    }

    fun onCycleRepeatMode() {
        val controller = controller ?: return
        val newMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = newMode
        viewModelScope.launch {
            appContainer.settingsRepository.setRepeatMode(newMode)
            refreshControllerState(loadArtwork = false)
        }
    }

    fun onSetTrackMoodOverride(trackId: String, override: TrackMoodOverride?) {
        viewModelScope.launch {
            appContainer.settingsRepository.setTrackMoodOverride(trackId, override)
            sendCustomCommand(COMMAND_REFRESH_QUEUE)
        }
    }

    override fun onCleared() {
        playerListener?.let { listener -> controller?.removeListener(listener) }
        controller?.release()
        controller = null
        super.onCleared()
    }

    private fun connectController() {
        val token = SessionToken(
            getApplication(),
            ComponentName(getApplication(), PlaybackService::class.java)
        )
        val future = MediaController.Builder(getApplication(), token).buildAsync()
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { mediaController ->
                        controller = mediaController
                        val listener = object : Player.Listener {
                            override fun onEvents(player: Player, events: Player.Events) {
                                val needsArtwork = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                                viewModelScope.launch {
                                    refreshControllerState(loadArtwork = needsArtwork)
                                }
                            }
                        }
                        playerListener = listener
                        mediaController.addListener(listener)
                        viewModelScope.launch {
                            refreshControllerState(loadArtwork = true)
                        }
                    }
                    .onFailure {
                        _status.value = "Player connection failed"
                    }
            },
            MoreExecutors.directExecutor()
        )
    }

    private fun syncLibrary(analyze: Boolean = true) {
        if (syncJob?.isActive == true) return

        syncJob = viewModelScope.launch {
            _isBusy.value = true
            val total = appContainer.libraryRepository.syncLibrary(
                onStatus = { message -> _status.value = message },
                analyze = analyze
            )
            _isBusy.value = false
            _status.value = if (total > 0) {
                "Ready. Tracks: $total"
            } else {
                "No audio found"
            }
            sendCustomCommand(COMMAND_REFRESH_QUEUE)
        }
    }

    private suspend fun refreshControllerState(loadArtwork: Boolean) {
        val controller = controller ?: return
        val trackId = controller.currentMediaItem?.mediaId
        val track = appContainer.libraryRepository.getTrack(trackId)
        val artwork = if (loadArtwork) loadArtworkBytes(track) else _controllerState.value.artwork

        _controllerState.value = ControllerSnapshot(
            currentTrackId = trackId,
            title = controller.mediaMetadata.title?.toString(),
            artist = controller.mediaMetadata.artist?.toString() ?: track?.displayArtist(),
            artwork = artwork,
            isPlaying = controller.isPlaying,
            shuffleEnabled = controller.shuffleModeEnabled,
            repeatMode = controller.repeatMode,
            currentPositionMs = controller.currentPosition,
            durationMs = controller.duration.coerceAtLeast(0L)
        )
    }

    private fun sendCustomCommand(action: String) {
        viewModelScope.launch {
            runCatching { sendCustomCommandInternal(action) }
            refreshControllerState(loadArtwork = false)
        }
    }

    private suspend fun sendCustomCommandInternal(action: String) {
        val controller = controller ?: return
        val future = withContext(Dispatchers.Main.immediate) {
            controller.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), Bundle.EMPTY)
        }
        future.awaitResult()
    }

    private suspend fun <T> ListenableFuture<T>.awaitResult(): T =
        suspendCancellableCoroutine { continuation ->
            addListener(
                {
                    runCatching { get() }
                        .onSuccess { result ->
                            if (continuation.isActive) continuation.resume(result)
                        }
                        .onFailure { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                },
                MoreExecutors.directExecutor()
            )
            continuation.invokeOnCancellation {
                cancel(false)
            }
        }

    private suspend fun loadArtworkBytes(track: TrackEntity?): ByteArray? = withContext(Dispatchers.IO) {
        if (track == null) return@withContext null
        val retriever = MediaMetadataRetriever()
        return@withContext try {
            getApplication<Application>().contentResolver.openFileDescriptor(track.contentUri.toUri(), "r")?.use { parcel ->
                retriever.setDataSource(parcel.fileDescriptor)
                retriever.embeddedPicture
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun buildDebugMenuState(
        tracks: List<TrackEntity>,
        overrides: Map<String, TrackMoodOverride>
    ): DebugMenuUiState {
        val items = tracks.map { track ->
            DebugTrackUiState(
                id = track.id,
                title = track.title,
                artist = track.displayArtist(),
                calmScore = TrackMoodClassifier.calmScore(track),
                funScore = TrackMoodClassifier.funScore(track),
                override = overrides[track.id],
                effectiveMood = TrackMoodClassifier.effectiveMood(track, overrides)
            )
        }

        return DebugMenuUiState(
            totalTracks = tracks.size,
            calmTracks = items.count { it.effectiveMood == TrackMoodOverride.CALM },
            funTracks = items.count { it.effectiveMood == TrackMoodOverride.FUN },
            tracks = items
        )
    }

    private data class ControllerSnapshot(
        val currentTrackId: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val artwork: ByteArray? = null,
        val isPlaying: Boolean = false,
        val shuffleEnabled: Boolean = false,
        val repeatMode: Int = Player.REPEAT_MODE_OFF,
        val currentPositionMs: Long = 0L,
        val durationMs: Long = 0L
    )
}
