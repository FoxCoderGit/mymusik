package com.foxcode.mymusik

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val contentUri: String,
    val filePath: String?,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val artworkUri: String?,
    val embedding: ByteArray?,
    val embeddingVersion: Int,
    val moodRelaxed: Float?,
    val moodHappy: Float?,
    val moodParty: Float?,
    val rating: Float,
    val isFavorite: Boolean,
    val playCount: Int,
    val lastPlayedAt: Long?,
    val lastPositionMs: Long
)

fun TrackEntity.displayArtist(): String = artist.ifBlank { "Unknown artist" }
