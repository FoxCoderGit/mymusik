package com.foxcode.mymusik

import kotlin.math.sqrt

class MusicRecommender {

    fun buildQueue(
        tracks: List<TrackEntity>,
        mood: Mood,
        filter: LibraryFilter,
        seedTrackId: String?,
        maxItems: Int = 64,
        trackMoodOverrides: Map<String, TrackMoodOverride> = emptyMap()
    ): List<TrackEntity> {
        val filtered = when (filter) {
            LibraryFilter.ALL -> tracks
            LibraryFilter.FAVORITES -> tracks.filter { it.isFavorite }.takeIf { it.isNotEmpty() } ?: tracks
        }
        if (filtered.isEmpty()) return emptyList()

        // Pre-decode embeddings once to avoid redundant work
        val embeddings: Map<String, FloatArray> = filtered.mapNotNull { track ->
            EmbeddingCodec.decode(track.embedding)?.let { track.id to it }
        }.toMap()

        val userProfile = computeUserProfile(filtered, embeddings) ?: embeddings[seedTrackId]

        // Score each track with relevance + mood + exploration
        val scored = filtered.map { track ->
            val emb = embeddings[track.id]
            val similarity = if (emb != null && userProfile != null) cosine(userProfile, emb) else 0f
            val ratingBoost = track.rating.coerceIn(-4f, 4f) * 0.12f
            val moodBoost = TrackMoodClassifier.moodBoost(track, mood, trackMoodOverrides[track.id])
            // Boost tracks the user hasn't heard much yet — helps discovery
            val explorationBonus = if (track.playCount < EXPLORATION_PLAY_THRESHOLD) EXPLORATION_BONUS else 0f
            ScoredTrack(track, similarity + ratingBoost + moodBoost + explorationBonus, emb)
        }.sortedByDescending { it.score }

        // Prune to top candidates before MMR so the O(n²) loop stays fast on large libraries
        val candidates = buildList {
            scored.firstOrNull { it.track.id == seedTrackId }?.let(::add)
            scored.filter { it.track.id != seedTrackId }
                .take(MMR_CANDIDATE_POOL)
                .forEach(::add)
        }

        // MMR selection: balances relevance to user taste with diversity across the queue
        return mmrSelect(candidates, seedTrackId, maxItems)
    }

    /**
     * Maximal Marginal Relevance (MMR) selection.
     *
     * At each step picks the track that maximises:
     *   λ * relevance_score  −  (1 − λ) * max_cosine_similarity_to_already_selected
     *
     * With λ = MMR_LAMBDA (0.75) the queue stays close to the user's taste but is
     * prevented from collapsing into a single genre/mood cluster. If the user likes
     * a few ambient tracks the rest of the queue won't become entirely ambient.
     */
    private fun mmrSelect(
        scored: List<ScoredTrack>,
        seedTrackId: String?,
        maxItems: Int
    ): List<TrackEntity> {
        val result = mutableListOf<TrackEntity>()
        val selectedEmbeddings = mutableListOf<FloatArray>()
        val remaining = scored.toMutableList()

        // Pin seed track at position 0
        val seedIdx = remaining.indexOfFirst { it.track.id == seedTrackId }
        if (seedIdx >= 0) {
            val seed = remaining.removeAt(seedIdx)
            result.add(seed.track)
            seed.embedding?.let { selectedEmbeddings.add(it) }
        }

        // Track how many times each artist has been picked to penalise repeats
        val artistCounts = mutableMapOf<String, Int>()
        result.forEach { t -> artistCounts.merge(t.artist, 1, Int::plus) }

        while (result.size < maxItems && remaining.isNotEmpty()) {
            val bestIdx = if (selectedEmbeddings.isEmpty()) {
                0 // nothing selected yet — just take the highest-scored track
            } else {
                remaining.indices.maxByOrNull { i ->
                    val st = remaining[i]
                    val maxSimToSelected = st.embedding?.let { emb ->
                        selectedEmbeddings.maxOf { sel -> cosine(sel, emb) }
                    } ?: 0f
                    // Penalise artists that already appear in the queue
                    val artistPenalty = (artistCounts[st.track.artist] ?: 0) * ARTIST_REPEAT_PENALTY
                    MMR_LAMBDA * st.score - (1f - MMR_LAMBDA) * maxSimToSelected - artistPenalty
                } ?: break
            }

            val chosen = remaining.removeAt(bestIdx)
            result.add(chosen.track)
            chosen.embedding?.let { selectedEmbeddings.add(it) }
            artistCounts.merge(chosen.track.artist, 1, Int::plus)
        }

        return result
    }

    /**
     * Builds a weighted average embedding representing the user's taste.
     *
     * Weights come from two sources:
     * - Preference strength: favorites get 2×, rated tracks get their rating as weight.
     * - Recency: tracks played more recently contribute slightly more. This means a
     *   burst of liking one genre doesn't permanently dominate the profile — as the user
     *   listens to other music the weights naturally rebalance over time.
     */
    private fun computeUserProfile(
        tracks: List<TrackEntity>,
        embeddings: Map<String, FloatArray>
    ): FloatArray? {
        val now = System.currentTimeMillis()

        val liked = tracks.mapNotNull { track ->
            val baseWeight = when {
                track.isFavorite -> 2f
                track.rating > 0.5f -> track.rating
                else -> return@mapNotNull null
            }
            // Recency decay: 1 / (1 + days * 0.02) — halves at ~50 days, never reaches 0
            val daysSincePlayed = track.lastPlayedAt
                ?.let { (now - it) / MS_PER_DAY }
                ?: NEUTRAL_DAYS_SINCE_PLAYED
            val recencyFactor = 1f / (1f + daysSincePlayed * RECENCY_DECAY_PER_DAY)
            val embedding = embeddings[track.id] ?: return@mapNotNull null
            embedding to (baseWeight * recencyFactor)
        }
        if (liked.isEmpty()) return null

        val dimension = liked.first().first.size
        val profile = FloatArray(dimension)
        var weightSum = 0f
        liked.forEach { (embedding, weight) ->
            for (i in 0 until dimension) profile[i] += embedding[i] * weight
            weightSum += weight
        }
        if (weightSum == 0f) return null
        for (i in profile.indices) profile[i] /= weightSum
        normalize(profile)
        return profile
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        val limit = minOf(a.size, b.size)
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in 0 until limit) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0f) dot / denom else 0f
    }

    private fun normalize(values: FloatArray) {
        var normSq = 0f
        values.forEach { normSq += it * it }
        val norm = sqrt(normSq)
        if (norm > 0f) for (i in values.indices) values[i] /= norm
    }

    private data class ScoredTrack(
        val track: TrackEntity,
        val score: Float,
        val embedding: FloatArray?
    )

    companion object {
        /** How many top-scored candidates to feed into MMR. Limits O(n²) work. */
        private const val MMR_CANDIDATE_POOL = 150

        /** Relevance vs diversity trade-off: 0 = pure diversity, 1 = pure relevance. */
        private const val MMR_LAMBDA = 0.75f

        /** Score penalty applied for each time an artist already appears in the queue. */
        private const val ARTIST_REPEAT_PENALTY = 0.15f

        /** Small score bonus for tracks the user hasn't played many times yet. */
        private const val EXPLORATION_BONUS = 0.05f
        private const val EXPLORATION_PLAY_THRESHOLD = 3

        /** Recency decay rate per day in the user profile calculation. */
        private const val RECENCY_DECAY_PER_DAY = 0.02f

        /** Assumed days since last play when lastPlayedAt is null (neutral decay). */
        private const val NEUTRAL_DAYS_SINCE_PLAYED = 30L

        private const val MS_PER_DAY = 86_400_000L
    }
}
