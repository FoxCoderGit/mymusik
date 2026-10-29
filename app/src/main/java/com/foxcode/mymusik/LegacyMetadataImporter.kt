package com.foxcode.mymusik

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

class LegacyMetadataImporter(private val context: Context) {
    fun load(): Map<String, LegacyTrackPreference> {
        val file = File(context.filesDir, "ai_metadata.json")
        if (!file.exists()) return emptyMap()

        return runCatching {
            val root = JSONObject(file.readText())
            val tracks = root.optJSONArray("tracks") ?: return emptyMap()
            buildMap {
                for (index in 0 until tracks.length()) {
                    val item = tracks.getJSONObject(index)
                    val path = item.optString("path").takeIf { it.isNotBlank() } ?: continue
                    val rating = item.optDouble("rating", 0.0).toFloat()
                    val energy = if (item.has("energy")) item.optDouble("energy", 0.0).toFloat() else null
                    put(
                        path,
                        LegacyTrackPreference(
                            rating = rating,
                            isFavorite = rating > 0.5f,
                            moodRelaxed = energy?.let { (1f - it).coerceIn(0f, 1f) },
                            moodHappy = energy?.let { (0.5f + (it - 0.5f) * 0.4f).coerceIn(0f, 1f) },
                            moodParty = energy?.let { (it - 0.1f).coerceIn(0f, 1f) }
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }
}

data class LegacyTrackPreference(
    val rating: Float,
    val isFavorite: Boolean,
    val moodRelaxed: Float?,
    val moodHappy: Float?,
    val moodParty: Float?
)
