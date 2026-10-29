package com.foxcode.mymusik

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicRecommenderTest {
    private val recommender = MusicRecommender()

    @Test
    fun favoritesFilterReturnsOnlyFavorites() {
        val tracks = listOf(
            track(
                id = "a",
                embedding = floatArrayOf(1f, 0f),
                isFavorite = true,
                rating = 2f
            ),
            track(
                id = "b",
                embedding = floatArrayOf(0f, 1f),
                isFavorite = false,
                rating = 0f
            )
        )

        val queue = recommender.buildQueue(
            tracks = tracks,
            mood = Mood.ANY,
            filter = LibraryFilter.FAVORITES,
            seedTrackId = null
        )

        assertThat(queue.map { it.id }).containsExactly("a")
    }

    @Test
    fun calmMoodBoostsRelaxedTracks() {
        val relaxed = track(
            id = "relaxed",
            embedding = floatArrayOf(1f, 0f),
            moodRelaxed = 0.95f,
            rating = 0f
        )
        val party = track(
            id = "party",
            embedding = floatArrayOf(1f, 0f),
            moodRelaxed = 0.05f,
            rating = 0f
        )

        val queue = recommender.buildQueue(
            tracks = listOf(relaxed, party),
            mood = Mood.CALM,
            filter = LibraryFilter.ALL,
            seedTrackId = null
        )

        assertThat(queue.first().id).isEqualTo("relaxed")
    }

    @Test
    fun queueIsNotDominatedBySingleType() {
        // Three ambient tracks (similar embeddings) liked by user + two energetic tracks
        // Without MMR the whole queue would be ambient; with MMR energetic tracks must appear too.
        val ambientEmbedding = floatArrayOf(1f, 0f, 0f)
        val energeticEmbedding = floatArrayOf(0f, 1f, 0f)

        val tracks = listOf(
            track(id = "a1", embedding = ambientEmbedding, isFavorite = true, rating = 2f),
            track(id = "a2", embedding = floatArrayOf(0.99f, 0.14f, 0f), isFavorite = true, rating = 2f),
            track(id = "a3", embedding = floatArrayOf(0.98f, 0.2f, 0f), isFavorite = true, rating = 2f),
            track(id = "e1", embedding = energeticEmbedding, isFavorite = false, rating = 0f),
            track(id = "e2", embedding = floatArrayOf(0f, 0.99f, 0.14f), isFavorite = false, rating = 0f)
        )

        val queue = recommender.buildQueue(
            tracks = tracks,
            mood = Mood.ANY,
            filter = LibraryFilter.ALL,
            seedTrackId = null
        )

        val ids = queue.map { it.id }
        // The queue must contain at least one energetic track despite user liking ambient ones
        assertThat(ids).containsAnyOf("e1", "e2")
    }

    @Test
    fun manualCalmOverrideWinsForCalmMood() {
        val manuallyCalm = track(
            id = "manual",
            embedding = floatArrayOf(1f, 0f),
            moodRelaxed = 0.05f,
            moodHappy = 0.95f,
            moodParty = 0.95f
        )
        val energetic = track(
            id = "energetic",
            embedding = floatArrayOf(1f, 0f),
            moodRelaxed = 0.10f,
            moodHappy = 0.90f,
            moodParty = 0.90f
        )

        val queue = recommender.buildQueue(
            tracks = listOf(manuallyCalm, energetic),
            mood = Mood.CALM,
            filter = LibraryFilter.ALL,
            seedTrackId = null,
            trackMoodOverrides = mapOf("manual" to TrackMoodOverride.CALM)
        )

        assertThat(queue.first().id).isEqualTo("manual")
    }

    private fun track(
        id: String,
        embedding: FloatArray,
        isFavorite: Boolean = false,
        moodRelaxed: Float? = null,
        moodHappy: Float? = 0.1f,
        moodParty: Float? = 0.1f,
        rating: Float = 0f
    ) = TrackEntity(
        id = id,
        contentUri = id,
        filePath = null,
        title = id,
        artist = "artist",
        album = null,
        durationMs = 1L,
        artworkUri = null,
        embedding = EmbeddingCodec.encode(embedding),
        embeddingVersion = MusicEmbeddingEngine.EMBEDDING_VERSION,
        moodRelaxed = moodRelaxed,
        moodHappy = moodHappy,
        moodParty = moodParty,
        rating = rating,
        isFavorite = isFavorite,
        playCount = 0,
        lastPlayedAt = null,
        lastPositionMs = 0L
    )
}
