package com.foxcode.mymusik

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class PlaybackService : MediaSessionService() {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val appContainer: AppContainer
        get() = (application as AiMusicApp).container

    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null

    private val favoriteCommand = SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY)
    private val playRecommendedCommand = SessionCommand(COMMAND_PLAY_RECOMMENDED, Bundle.EMPTY)
    private val refreshQueueCommand = SessionCommand(COMMAND_REFRESH_QUEUE, Bundle.EMPTY)
    private val dislikeCommand = SessionCommand(COMMAND_DISLIKE_CURRENT, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()

        player = ExoPlayer.Builder(this).build().apply {
            addListener(PlayerEventListener())
        }

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    1,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setCustomLayout(buildCustomLayout(isFavorite = false))
            .build()

        workerScope.launch {
            restoreFromSettings()
        }
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        val snapshot = if (::player.isInitialized) {
            readPlayerSnapshotOnMain()
        } else {
            null
        }
        snapshot?.let {
            workerScope.launch {
                savePlaybackSnapshot(it)
            }
        }
        mediaSession?.release()
        mediaSession = null
        player.release()
        super.onDestroy()
    }

    private suspend fun restoreFromSettings() {
        val settings = appContainer.settingsRepository.settingsSnapshot()
        val queue = if (settings.queueIds.isNotEmpty()) {
            settings.queueIds.mapNotNull { appContainer.libraryRepository.getTrack(it) }
        } else {
            appContainer.libraryRepository.buildQueue(settings, settings.currentTrackId)
        }

        if (queue.isEmpty()) return

        val startIndex = queue.indexOfFirst { it.id == settings.currentTrackId }
            .takeIf { it >= 0 } ?: 0
        withContext(Dispatchers.Main.immediate) {
            player.repeatMode = settings.repeatMode
            player.shuffleModeEnabled = settings.shuffleEnabled
            setQueue(
                queue = queue,
                startIndex = startIndex,
                startPositionMs = settings.currentPositionMs,
                playWhenReady = false
            )
        }
    }

    private suspend fun refreshQueue(
        preferredTrackId: String?,
        playWhenReady: Boolean,
        preservePosition: Boolean = true
    ) {
        val settings = appContainer.settingsRepository.settingsSnapshot()
        val queue = appContainer.libraryRepository.buildQueue(settings, preferredTrackId)
        val currentSnapshot = if (preservePosition) readPlayerSnapshot() else null
        if (queue.isEmpty()) {
            withContext(Dispatchers.Main.immediate) {
                player.pause()
                player.clearMediaItems()
            }
            appContainer.settingsRepository.setPlaybackSnapshot(emptyList(), null, 0L)
            return
        }

        val startIndex = queue.indexOfFirst { it.id == preferredTrackId }
            .takeIf { it >= 0 } ?: 0
        val startPosition = if (
            preservePosition &&
            queue.getOrNull(startIndex)?.id == currentSnapshot?.currentTrackId
        ) {
            currentSnapshot?.currentPositionMs ?: 0L
        } else {
            queue.getOrNull(startIndex)?.lastPositionMs ?: 0L
        }

        withContext(Dispatchers.Main.immediate) {
            setQueue(
                queue = queue,
                startIndex = startIndex,
                startPositionMs = startPosition,
                playWhenReady = playWhenReady
            )
        }
    }

    private fun setQueue(
        queue: List<TrackEntity>,
        startIndex: Int,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        val items = queue.map(::trackToMediaItem)
        player.setMediaItems(items, startIndex, startPositionMs)
        player.prepare()
        player.playWhenReady = playWhenReady
        workerScope.launch {
            appContainer.settingsRepository.setPlaybackSnapshot(
                queueIds = queue.map { it.id },
                currentTrackId = queue.getOrNull(startIndex)?.id,
                currentPositionMs = startPositionMs
            )
            updateFavoriteButton(queue.getOrNull(startIndex)?.id)
        }
    }

    private fun trackToMediaItem(track: TrackEntity): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.displayArtist())
            .setAlbumTitle(track.album)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.contentUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildCustomLayout(isFavorite: Boolean): List<CommandButton> {
        val favoriteButton = CommandButton.Builder(
            if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName(if (isFavorite) "Remove favorite" else "Add favorite")
            .setSessionCommand(favoriteCommand)
            .setCustomIconResId(if (isFavorite) R.drawable.favorite_full_24dp else R.drawable.favorite_24dp)
            .build()

        val dislikeButton = CommandButton.Builder(CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName("Dislike")
            .setSessionCommand(dislikeCommand)
            .setCustomIconResId(R.drawable.heart_broken_24dp)
            .build()

        return listOf(dislikeButton, favoriteButton)
    }

    private suspend fun updateFavoriteButton(trackId: String?) {
        val isFavorite = appContainer.libraryRepository.getTrack(trackId)?.isFavorite == true
        withContext(Dispatchers.Main.immediate) {
            mediaSession?.setCustomLayout(buildCustomLayout(isFavorite))
        }
    }

    private suspend fun savePlaybackSnapshot() {
        savePlaybackSnapshot(readPlayerSnapshot())
    }

    private suspend fun savePlaybackSnapshot(snapshot: PlayerSnapshot) {
        val currentTrackId = snapshot.currentTrackId
        appContainer.settingsRepository.setPlaybackSnapshot(
            queueIds = snapshot.queueIds,
            currentTrackId = currentTrackId,
            currentPositionMs = snapshot.currentPositionMs
        )
        currentTrackId?.let {
            appContainer.libraryRepository.updatePlaybackPosition(it, snapshot.currentPositionMs)
        }
    }

    private inner class PlayerEventListener : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val currentMediaId = player.currentMediaItem?.mediaId
            val playbackState = player.playbackState
            val hasNextMediaItem = player.hasNextMediaItem()
            val queueIds = (0 until player.mediaItemCount).mapNotNull { index -> player.getMediaItemAt(index).mediaId }
            val currentPositionMs = player.currentPosition
            val playWhenReady = player.playWhenReady
            workerScope.launch {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    currentMediaId?.let { mediaId ->
                        appContainer.libraryRepository.markPlayed(mediaId)
                        updateFavoriteButton(mediaId)
                    }
                }
                if (
                    events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(Player.EVENT_REPEAT_MODE_CHANGED) ||
                    events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
                ) {
                    savePlaybackSnapshot(
                        PlayerSnapshot(
                            queueIds = queueIds,
                            currentTrackId = currentMediaId,
                            currentPositionMs = currentPositionMs,
                            playWhenReady = playWhenReady,
                            playbackState = playbackState,
                            hasNextMediaItem = hasNextMediaItem
                        )
                    )
                }

                if (
                    playbackState == Player.STATE_ENDED &&
                    !hasNextMediaItem
                ) {
                    refreshQueue(
                        preferredTrackId = currentMediaId,
                        playWhenReady = true,
                        preservePosition = false
                    )
                }
            }
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: ControllerInfo): ConnectionResult {
            val availableSessionCommands = ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(playRecommendedCommand)
                .add(refreshQueueCommand)
                .add(favoriteCommand)
                .add(dislikeCommand)
                .build()

            return ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(availableSessionCommands)
                .setCustomLayout(buildCustomLayout(isFavorite = false))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): com.google.common.util.concurrent.ListenableFuture<SessionResult> {
            val future = SettableFuture.create<SessionResult>()
            workerScope.launch {
                runCatching {
                    when (customCommand.customAction) {
                        COMMAND_PLAY_RECOMMENDED -> {
                            val snapshot = readPlayerSnapshot()
                            refreshQueue(
                                preferredTrackId = snapshot.currentTrackId,
                                playWhenReady = true,
                                preservePosition = false
                            )
                        }

                        COMMAND_REFRESH_QUEUE -> {
                            val snapshot = readPlayerSnapshot()
                            refreshQueue(
                                preferredTrackId = snapshot.currentTrackId,
                                playWhenReady = snapshot.playWhenReady
                            )
                        }

                        COMMAND_TOGGLE_FAVORITE -> {
                            readPlayerSnapshot().currentTrackId?.let { mediaId ->
                                appContainer.libraryRepository.toggleFavorite(mediaId)
                                updateFavoriteButton(mediaId)
                            }
                        }

                        COMMAND_DISLIKE_CURRENT -> {
                            val currentId = readPlayerSnapshot().currentTrackId
                            if (currentId != null) {
                                appContainer.libraryRepository.dislike(currentId)
                            }
                            refreshQueue(
                                preferredTrackId = null,
                                playWhenReady = true,
                                preservePosition = false
                            )
                        }
                    }
                }.fold(
                    onSuccess = { future.set(SessionResult(SessionResult.RESULT_SUCCESS, Bundle.EMPTY)) },
                    onFailure = { future.set(SessionResult(SessionResult.RESULT_ERROR_UNKNOWN, Bundle.EMPTY)) }
                )
            }
            return future
        }
    }

    private fun readPlayerSnapshotOnMain(): PlayerSnapshot {
        return PlayerSnapshot(
            queueIds = (0 until player.mediaItemCount).mapNotNull { index -> player.getMediaItemAt(index).mediaId },
            currentTrackId = player.currentMediaItem?.mediaId,
            currentPositionMs = player.currentPosition,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState,
            hasNextMediaItem = player.hasNextMediaItem()
        )
    }

    private suspend fun readPlayerSnapshot(): PlayerSnapshot = withContext(Dispatchers.Main.immediate) {
        readPlayerSnapshotOnMain()
    }

    private data class PlayerSnapshot(
        val queueIds: List<String>,
        val currentTrackId: String?,
        val currentPositionMs: Long,
        val playWhenReady: Boolean,
        val playbackState: Int,
        val hasNextMediaItem: Boolean
    )
}
