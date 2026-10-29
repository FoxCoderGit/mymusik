package com.foxcode.mymusik

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MediaStoreScanner(private val context: Context) {
    companion object {
        private const val AI_MUSIC_FOLDER = "Music/AiMusic/"
    }

    suspend fun scan(): List<ScannedTrack> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.IS_MUSIC
        )

        val selection = buildString {
            append("${MediaStore.Audio.Media.IS_MUSIC} != 0")
            append(" AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ?")
        }
        val selectionArgs = arrayOf(AI_MUSIC_FOLDER)
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE"
        val tracks = mutableListOf<ScannedTrack>()

        resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val relativePathIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val displayNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idIndex)
                val contentUri = ContentUris.withAppendedId(collection, mediaId)
                val displayName = cursor.getString(displayNameIndex).orEmpty()
                val relativePath = cursor.getString(relativePathIndex)
                val title = cursor.getString(titleIndex)?.takeIf { it.isNotBlank() }
                    ?: displayName.substringBeforeLast('.')
                val artist = cursor.getString(artistIndex).sanitizeArtist()
                val album = cursor.getString(albumIndex)?.takeIf { it.isNotBlank() }
                val durationMs = cursor.getLong(durationIndex)

                tracks += ScannedTrack(
                    id = contentUri.toString(),
                    contentUri = contentUri,
                    filePath = buildLegacyCompatiblePath(relativePath, displayName),
                    displayName = displayName,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUri = null
                )
            }
        }

        tracks
    }

    private fun String?.sanitizeArtist(): String {
        return this
            ?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
            ?: "Unknown artist"
    }

    private fun buildLegacyCompatiblePath(relativePath: String?, displayName: String): String? {
        if (relativePath.isNullOrBlank() || displayName.isBlank()) return null
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Environment.getExternalStorageDirectory()
        } else {
            Environment.getExternalStorageDirectory()
        }
        return File(root, "$relativePath$displayName").absolutePath
    }
}
