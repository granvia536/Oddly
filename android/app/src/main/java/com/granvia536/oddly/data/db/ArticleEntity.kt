package com.granvia536.oddly.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "articles",
    indices = [
        Index(value = ["canonicalUrl"], unique = true),
        Index(value = ["normalizedTitle"]),
        Index(value = ["aiProcessed", "aiExcluded", "swipeState"]),
        Index(value = ["isSaved"]),
        Index(value = ["publishedAtEpochMs"])
    ]
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val url: String,
    val canonicalUrl: String,
    val title: String,
    val normalizedTitle: String,
    val description: String,
    val imageUrl: String?,
    @ColumnInfo(defaultValue = "''") val imageSearchTerms: String = "",
    @ColumnInfo(defaultValue = "''") val keywordsCsv: String = "",
    val imageCredit: String? = null,
    val imageLicense: String? = null,
    val imagePageUrl: String? = null,
    val publisherId: String,
    val publisherName: String,
    val language: String,
    val publishedAtEpochMs: Long,
    val fetchedAtEpochMs: Long,

    // On-device LiteRT-LM Gemma 3 1B analysis fields
    val aiProcessed: Boolean = false,
    val aiProcessedAtEpochMs: Long? = null,
    val aiMainSubject: String? = null,
    val aiSubcategoriesCsv: String = "",
    val aiHumourType: String? = null,
    val aiEditorialTone: String? = null,
    val aiUnusualnessScore: Float = 0f,
    val aiQualitiesCsv: String = "",
    val aiExcluded: Boolean = false,
    val aiExclusionReason: String? = null,
    val aiSimilaritySummary: String? = null,
    val aiConfidence: Float = 0f,
    @ColumnInfo(defaultValue = "0") val aiAttemptCount: Int = 0,
    val aiNextAttemptAtEpochMs: Long? = null,
    val aiLastError: String? = null,
    @ColumnInfo(defaultValue = "0") val aiArticleTextLength: Int = 0,
    @ColumnInfo(defaultValue = "0") val aiChunkCount: Int = 0,

    // User correction overrides
    val userCorrectedSubject: String? = null,
    val userCorrectedTone: String? = null,
    val userCorrectedHumour: String? = null,

    // User state
    val isSaved: Boolean = false,
    val savedAtEpochMs: Long? = null,
    @ColumnInfo(defaultValue = "0") val feedViewCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val firstFeedSeenAtEpochMs: Long? = null,
    val readAtEpochMs: Long? = null,
    /**
     * 0 = UNSEEN, 1 = LIKED, -1 = DISLIKED
     */
    val swipeState: Int = SWIPE_UNSEEN,
    val swipedAtEpochMs: Long? = null
) {
    val effectiveSubject: String
        get() = userCorrectedSubject?.takeIf { it.isNotBlank() }
            ?: aiMainSubject?.takeIf { it.isNotBlank() }
            ?: "Curiosities"

    val effectiveTone: String
        get() = userCorrectedTone?.takeIf { it.isNotBlank() }
            ?: aiEditorialTone?.takeIf { it.isNotBlank() }
            ?: "Intriguing"

    val effectiveHumour: String
        get() = userCorrectedHumour?.takeIf { it.isNotBlank() }
            ?: aiHumourType?.takeIf { it.isNotBlank() }
            ?: "None"

    val subcategories: List<String>
        get() = aiSubcategoriesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    val qualities: List<String>
        get() = aiQualitiesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    val keywords: List<String>
        get() = keywordsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    /** True when aiSimilaritySummary contains an unparsed diagnostic model response. */
    val isGemmaRawOutputDiagnostic: Boolean
        get() = aiSimilaritySummary?.startsWith(GEMMA_RAW_OUTPUT_PREFIX) == true

    companion object {
        const val GEMMA_RAW_OUTPUT_PREFIX = "[ODDLY_GEMMA_RAW_OUTPUT]\\n"
        const val SWIPE_UNSEEN = 0
        const val SWIPE_LIKED = 1
        const val SWIPE_DISLIKED = -1
    }
}
