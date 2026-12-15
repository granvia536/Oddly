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

        fun makeKey(dimension: String, label: String): String =
            "$dimension:${label.trim().lowercase()}"
    }
}
