package com.granvia536.oddly.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "preference_weights",
    indices = [Index(value = ["dimension"])]
)
data class PreferenceWeightEntity(
    @PrimaryKey val key: String,
    val dimension: String,
    val label: String,
    val weight: Float,
    val positiveCount: Int,
    val negativeCount: Int,
    val lastUpdatedEpochMs: Long
) {
    companion object {
        const val DIM_SUBJECT = "SUBJECT"
        const val DIM_TONE = "TONE"
        const val DIM_HUMOUR = "HUMOUR"
        const val DIM_SUBJECT_TONE = "SUBJECT_TONE_PAIR"
        const val DIM_KEYWORD = "KEYWORD"

        fun normalizeKeywordLabel(value: String): String =
            value.lowercase()
                .replace(Regex("[’‘`´\u0027]"), "")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
                .replace(Regex("\\s+"), " ")

        fun makeKey(dimension: String, label: String): String {
            val normalized = if (dimension == DIM_KEYWORD) normalizeKeywordLabel(label)
            else label.trim().lowercase()
            return "$dimension:$normalized"
        }
    }
}
