package com.foxcode.mymusik

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

class MusicLibraryRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val settingsRepository: SettingsRepository,
    private val scanner: MediaStoreScanner,
    private val analyzer: MusicEmbeddingEngine,
    private val recommender: MusicRecommender,
    private val legacyImporter: LegacyMetadataImporter,
    private val aiMusicAnalysisImporter: AiMusicAnalysisImporter
) {
    fun observeTracks(filter: LibraryFilter): Flow<List<TrackEntity>> {
        return when (filter) {
            LibraryFilter.ALL -> trackDao.observeTracks()
            LibraryFilter.FAVORITES -> trackDao.observeFavoriteTracks()
        }
    }

    fun observeTrack(trackId: String): Flow<TrackEntity?> = trackDao.observeTrackById(trackId)

    fun observeLibrarySummary(): Flow<Pair<Int, Int>> {
        return combine(
            trackDao.observeTrackCount(),
            trackDao.observeFavoriteCount()
        ) { total, favorites -> total to favorites }
    }

    suspend fun syncLibrary(onStatus: (String) -> Unit = {}, analyze: Boolean = true): Int = withContext(Dispatchers.IO) {
        onStatus("Scanning library...")
        val scannedTracks = scanner.scan()
        val existing = trackDao.getTracksNow().associateBy { it.id }
        onStatus("Looking for AiMusic report...")
        val importedReport = aiMusicAnalysisImporter.load()

        val merged = scannedTracks.map { scanned ->
            val previous = existing[scanned.id]
            val imported = importedReport.find(scanned.displayName, scanned.title)
            val importedRating = imported?.rating
            val importedFavorite = imported?.isFavorite ?: (importedRating?.let { it > 0.5f })
            TrackEntity(
                id = scanned.id,
                contentUri = scanned.contentUri.toString(),
                filePath = scanned.filePath,
                title = scanned.title,
                artist = scanned.artist,
                album = scanned.album,
                durationMs = scanned.durationMs,
                artworkUri = scanned.artworkUri?.toString(),
                embedding = imported?.embedding?.let(EmbeddingCodec::encode) ?: previous?.embedding,
                embeddingVersion = when {
                    imported?.embedding != null -> imported.embeddingVersion
                    else -> previous?.embeddingVersion ?: 0
                },
                moodRelaxed = imported?.moodRelaxed ?: previous?.moodRelaxed,
                moodHappy = imported?.moodHappy ?: previous?.moodHappy,
                moodParty = imported?.moodParty ?: previous?.moodParty,
                rating = importedRating ?: previous?.rating ?: 0f,
                isFavorite = importedFavorite ?: previous?.isFavorite ?: false,
                playCount = previous?.playCount ?: 0,
                lastPlayedAt = previous?.lastPlayedAt,
                lastPositionMs = previous?.lastPositionMs ?: 0L
            )
        }

        if (merged.isEmpty()) {
            trackDao.clearAll()
            return@withContext 0
        }

        trackDao.upsertAll(merged)
        trackDao.deleteMissing(merged.map { it.id })

        val settings = settingsRepository.settingsSnapshot()
        if (!settings.legacyImported) {
            importLegacyMetadata()
            settingsRepository.setLegacyImported(true)
        }

        if (analyze) {
            val toAnalyze = trackDao.getTracksNeedingAnalysis(MusicEmbeddingEngine.EMBEDDING_VERSION)
            toAnalyze.forEachIndexed { index, track ->
                onStatus("Analysing ${index + 1}/${toAnalyze.size}: ${track.title}")
                runCatching { analyzer.analyze(track) }.getOrNull()?.let { analysis ->
                    trackDao.updateAnalysis(
                        id = track.id,
                        embedding = EmbeddingCodec.encode(analysis.embedding),
                        embeddingVersion = MusicEmbeddingEngine.EMBEDDING_VERSION,
                        moodRelaxed = analysis.moodRelaxed,
                        moodHappy = analysis.moodHappy,
                        moodParty = analysis.moodParty
                    )
                }
            }
        }

        trackDao.getTracksNow().size
    }

    suspend fun getTrack(trackId: String?): TrackEntity? {
        if (trackId.isNullOrBlank()) return null
        return trackDao.getTrackById(trackId)
    }

    suspend fun buildQueue(
        settings: AppSettings,
        seedTrackId: String?,
        limit: Int = Int.MAX_VALUE
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        var tracks = trackDao.getTracksNow()

        // If DB is empty, do a lightweight scan to get playable tracks without full analysis
        if (tracks.isEmpty()) {
            val scanned = scanner.scan()
            if (scanned.isNotEmpty()) {
                val entities = scanned.map { s ->
                    TrackEntity(
                        id = s.id,
                        contentUri = s.contentUri.toString(),
                        filePath = s.filePath,
                        title = s.title,
                        artist = s.artist,
                        album = s.album,
                        durationMs = s.durationMs,
                        artworkUri = s.artworkUri?.toString(),
                        embedding = null,
                        embeddingVersion = 0,
                        moodRelaxed = null,
                        moodHappy = null,
                        moodParty = null,
                        rating = 0f,
                        isFavorite = false,
                        playCount = 0,
                        lastPlayedAt = null,
                        lastPositionMs = 0L
                    )
                }
                trackDao.upsertAll(entities)
                tracks = entities
            }
        }

        val filtered = when (settings.filter) {
            LibraryFilter.ALL -> tracks
            LibraryFilter.FAVORITES -> tracks.filter { it.isFavorite }.takeIf { it.isNotEmpty() } ?: tracks
        }

        recommender.buildQueue(
            tracks = filtered,
            mood = settings.mood,
            filter = LibraryFilter.ALL,
            seedTrackId = seedTrackId,
            maxItems = limit,
            trackMoodOverrides = settings.trackMoodOverrides
        ).ifEmpty {
            noRepeatShuffle(filtered, seedTrackId).take(limit)
        }
    }

    // Shuffle so least-recently-played tracks come first, most-recently-played last.
    // Tracks within each fifth of the "played" range are shuffled randomly for variety.
    private fun noRepeatShuffle(tracks: List<TrackEntity>, seedTrackId: String?): List<TrackEntity> {
        val rng = java.util.Random()

        val neverPlayed = tracks.filter { it.lastPlayedAt == null }.shuffled(rng)
        val played = tracks.filter { it.lastPlayedAt != null }.sortedBy { it.lastPlayedAt }
        val bucketSize = maxOf(1, played.size / 5)
        val shuffledPlayed = played.chunked(bucketSize).flatMap { it.shuffled(rng) }

        val result = (neverPlayed + shuffledPlayed).toMutableList()

        seedTrackId?.let { id ->
            val idx = result.indexOfFirst { it.id == id }
            if (idx > 0) {
                val seed = result.removeAt(idx)
                result.add(0, seed)
            }
        }

        return result
    }

    suspend fun toggleFavorite(trackId: String): TrackEntity? {
        val track = trackDao.getTrackById(trackId) ?: return null
        val favorite = !track.isFavorite
        val newRating = if (favorite) maxOf(track.rating, 2f) else track.rating.coerceAtMost(0.5f)
        trackDao.updatePreference(trackId, newRating, favorite)
        return trackDao.getTrackById(trackId)
    }

    suspend fun dislike(trackId: String): TrackEntity? {
        val track = trackDao.getTrackById(trackId) ?: return null
        val newRating = (track.rating - 2f).coerceAtLeast(-4f)
        trackDao.updatePreference(trackId, newRating, false)
        return trackDao.getTrackById(trackId)
    }

    suspend fun updatePlaybackPosition(trackId: String, positionMs: Long) {
        trackDao.updateLastPosition(trackId, positionMs)
    }

    suspend fun markPlayed(trackId: String) {
        trackDao.incrementPlayCount(trackId, System.currentTimeMillis())
    }

    private suspend fun importLegacyMetadata() {
        val preferencesByPath = legacyImporter.load()
        if (preferencesByPath.isEmpty()) return

        trackDao.getTracksNow().forEach { track ->
            val preference = preferencesByPath[track.filePath] ?: return@forEach
            val merged = track.copy(
                rating = preference.rating,
                isFavorite = preference.isFavorite,
                moodRelaxed = track.moodRelaxed ?: preference.moodRelaxed,
                moodHappy = track.moodHappy ?: preference.moodHappy,
                moodParty = track.moodParty ?: preference.moodParty
            )
            trackDao.upsert(merged)
        }
    }
}
