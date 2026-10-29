package com.foxcode.mymusik

object TrackMoodClassifier {
    private const val CALM_THRESHOLD = 0.55f
    private const val FUN_ADVANTAGE_THRESHOLD = 0.03f
    private const val MANUAL_MATCH_BOOST = 0.85f
    private const val MANUAL_OPPOSITE_PENALTY = 0.35f
    private const val MODEL_WEIGHT = 0.45f

    fun calmScore(track: TrackEntity): Float = track.moodRelaxed ?: 0f

    fun funScore(track: TrackEntity): Float = ((track.moodParty ?: 0f) + (track.moodHappy ?: 0f)) / 2f

    fun effectiveMood(
        track: TrackEntity,
        overrides: Map<String, TrackMoodOverride>
    ): TrackMoodOverride? {
        overrides[track.id]?.let { return it }

        val calm = calmScore(track)
        val funValue = funScore(track)
        return when {
            calm >= CALM_THRESHOLD && calm >= funValue -> TrackMoodOverride.CALM
            funValue - calm >= FUN_ADVANTAGE_THRESHOLD -> TrackMoodOverride.FUN
            else -> null
        }
    }

    fun moodBoost(
        track: TrackEntity,
        mood: Mood,
        override: TrackMoodOverride?
    ): Float {
        return when (mood) {
            Mood.ANY -> 0f
            Mood.CALM -> when (override) {
                TrackMoodOverride.CALM -> MANUAL_MATCH_BOOST
                TrackMoodOverride.FUN -> -MANUAL_OPPOSITE_PENALTY
                null -> calmScore(track) * MODEL_WEIGHT
            }

            Mood.FUN -> when (override) {
                TrackMoodOverride.FUN -> MANUAL_MATCH_BOOST
                TrackMoodOverride.CALM -> -MANUAL_OPPOSITE_PENALTY
                null -> funScore(track) * MODEL_WEIGHT
            }
        }
    }
}
