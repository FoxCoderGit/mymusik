package com.foxcode.mymusik

import android.content.ContentUris
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class AiMusicAnalysisImporter(private val context: Context) {
    fun load(): AiMusicAnalysisReport {
        val text = loadReportText() ?: return AiMusicAnalysisReport.EMPTY
        return runCatching { parse(text) }.getOrDefault(AiMusicAnalysisReport.EMPTY)
    }

    private fun loadReportText(): String? {
        loadFromAppSpecificFile()?.let { return it }
        loadFromDirectFile()?.let { return it }
        return loadFromMediaStore()
    }

    private fun loadFromAppSpecificFile(): String? {
        val roots = buildList {
            context.filesDir?.let(::add)
            context.getExternalFilesDir(null)?.let(::add)
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let(::add)
        }

        return roots.firstNotNullOfOrNull { root ->
            REPORT_FILE_CANDIDATES.firstNotNullOfOrNull { fileName ->
                runCatching {
                    listOf(
                        File(root, fileName),
                        File(root, "AiMusic/$fileName")
                    ).firstOrNull(File::exists)?.readText()
                }.getOrNull()
            }
        }
    }

    private fun loadFromDirectFile(): String? {
        val musicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        return REPORT_FILE_CANDIDATES.firstNotNullOfOrNull { fileName ->
            runCatching {
                listOf(
                    File(musicRoot, fileName),            // Music/<file>
                    File(musicRoot, "AiMusic/$fileName")  // Music/AiMusic/<file>
                ).firstOrNull(File::exists)?.readText()
            }.getOrNull()
        }
    }

    private fun loadFromMediaStore(): String? {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH
        )

        return REPORT_FILE_CANDIDATES.firstNotNullOfOrNull { fileName ->
            SEARCH_FOLDERS.firstNotNullOfOrNull { folder ->
                runCatching {
                    resolver.query(
                        collection,
                        projection,
                        "${MediaStore.Files.FileColumns.DISPLAY_NAME} = ? AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} = ?",
                        arrayOf(fileName, folder),
                        null
                    )?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                        val itemUri = ContentUris.withAppendedId(collection, cursor.getLong(idIndex))
                        resolver.openInputStream(itemUri)?.bufferedReader()?.use { it.readText() }
                    }
                }.getOrNull()
            }
        }
    }

    private fun parse(text: String): AiMusicAnalysisReport {
        val root = JSONObject(text)
        val defaultVersion = root.optInt("embeddingVersion", MusicEmbeddingEngine.EMBEDDING_VERSION)
        val tracks = root.optJSONArray("tracks") ?: JSONArray()
        val items = buildMap {
            for (index in 0 until tracks.length()) {
                val item = tracks.optJSONObject(index) ?: continue
                val fileName = item.optString("fileName")
                    .ifBlank { item.optString("name") }
                    .ifBlank { item.optString("trackName") }
                    .ifBlank { item.optString("title") }
                    .trim()
                if (fileName.isBlank()) continue

                put(
                    normalizeKey(fileName),
                    ImportedTrackAnalysis(
                        embedding = item.optJSONArray("embedding")?.toFloatArray(),
                        embeddingVersion = item.optInt("embeddingVersion", defaultVersion),
                        moodRelaxed = item.optNullableFloat("moodRelaxed"),
                        moodHappy = item.optNullableFloat("moodHappy"),
                        moodParty = item.optNullableFloat("moodParty"),
                        rating = item.optNullableFloat("rating"),
                        isFavorite = item.optNullableBoolean("isFavorite")
                    )
                )
            }
        }
        return AiMusicAnalysisReport(items)
    }

    companion object {
        private const val AI_MUSIC_FOLDER = "Music/AiMusic/"
        private const val MUSIC_FOLDER = "Music/"
        private val SEARCH_FOLDERS = listOf(MUSIC_FOLDER, AI_MUSIC_FOLDER)
        private val REPORT_FILE_CANDIDATES = listOf(
            "aimusic_analysis.json",
            "aimusic_report.json",
            "aimusic_settings.json",
            "analysis.json",
            "report.json"
        )

        private fun normalizeKey(value: String): String = value.trim().lowercase()
    }
}

class AiMusicAnalysisReport(
    private val items: Map<String, ImportedTrackAnalysis>
) {
    fun find(displayName: String?, title: String?): ImportedTrackAnalysis? {
        val candidates = listOfNotNull(displayName, title)
        return candidates.firstNotNullOfOrNull { items[normalizeKey(it)] }
    }

    fun isEmpty(): Boolean = items.isEmpty()

    companion object {
        val EMPTY = AiMusicAnalysisReport(emptyMap())

        private fun normalizeKey(value: String): String = value.trim().lowercase()
    }
}

data class ImportedTrackAnalysis(
    val embedding: FloatArray?,
    val embeddingVersion: Int,
    val moodRelaxed: Float?,
    val moodHappy: Float?,
    val moodParty: Float?,
    val rating: Float?,
    val isFavorite: Boolean?
)

private fun JSONArray.toFloatArray(): FloatArray {
    return FloatArray(length()) { index ->
        optDouble(index, 0.0).toFloat()
    }
}

private fun JSONObject.optNullableFloat(key: String): Float? {
    if (!has(key) || isNull(key)) return null
    return optDouble(key, 0.0).toFloat()
}

private fun JSONObject.optNullableBoolean(key: String): Boolean? {
    if (!has(key) || isNull(key)) return null
    return optBoolean(key)
}
