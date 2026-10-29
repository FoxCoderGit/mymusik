package com.foxcode.mymusik

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT COUNT(*) FROM tracks")
    fun observeTrackCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE isFavorite = 1")
    fun observeFavoriteCount(): Flow<Int>

    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE")
    suspend fun getTracksNow(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    fun observeTrackById(id: String): Flow<TrackEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: TrackEntity)

    @Query("DELETE FROM tracks")
    suspend fun clearAll()

    @Query("DELETE FROM tracks WHERE id NOT IN (:ids)")
    suspend fun deleteMissing(ids: List<String>)

    @Query("SELECT * FROM tracks WHERE embeddingVersion < :embeddingVersion OR embedding IS NULL ORDER BY title COLLATE NOCASE")
    suspend fun getTracksNeedingAnalysis(embeddingVersion: Int): List<TrackEntity>

    @Query(
        """
        UPDATE tracks
        SET embedding = :embedding,
            embeddingVersion = :embeddingVersion,
            moodRelaxed = :moodRelaxed,
            moodHappy = :moodHappy,
            moodParty = :moodParty
        WHERE id = :id
        """
    )
    suspend fun updateAnalysis(
        id: String,
        embedding: ByteArray?,
        embeddingVersion: Int,
        moodRelaxed: Float,
        moodHappy: Float,
        moodParty: Float
    )

    @Query(
        """
        UPDATE tracks
        SET rating = :rating,
            isFavorite = :isFavorite
        WHERE id = :id
        """
    )
    suspend fun updatePreference(
        id: String,
        rating: Float,
        isFavorite: Boolean
    )

    @Query(
        """
        UPDATE tracks
        SET playCount = playCount + 1,
            lastPlayedAt = :playedAt
        WHERE id = :id
        """
    )
    suspend fun incrementPlayCount(id: String, playedAt: Long)

    @Query("UPDATE tracks SET lastPositionMs = :positionMs WHERE id = :id")
    suspend fun updateLastPosition(id: String, positionMs: Long)
}
