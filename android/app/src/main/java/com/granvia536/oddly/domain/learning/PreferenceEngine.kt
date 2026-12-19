package com.granvia536.oddly.domain.learning

import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceDao
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.db.SwipeHistoryDao
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp

data class RankedArticle(
    val article: ArticleEntity,
    val score: Float,
    val recommendationReason: String,
    val isExplorationPick: Boolean
)

class PreferenceEngine(
    private val articleDao: ArticleDao,
    private val swipeHistoryDao: SwipeHistoryDao,
    private val preferenceWeightDao: PreferenceWeightDao,
    private val feedSourceDao: FeedSourceDao
) {
    suspend fun recordSwipe(
        article: ArticleEntity,
        liked: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        consolidateKeywordPreferences()
        val action = if (liked) ArticleEntity.SWIPE_LIKED else ArticleEntity.SWIPE_DISLIKED
        articleDao.updateSwipeState(article.id, action, nowMs)
        val keywords = article.keywords.distinctBy { normalizeKeyword(it) }
        swipeHistoryDao.insert(
            SwipeHistoryEntity(
                articleId = article.id,
                articleTitle = article.title,
                subject = "",
                subcategoriesCsv = "",
                tone = "",
                humourType = "None",
                action = action,
                previousSwipeState = article.swipeState,
                timestampEpochMs = nowMs,
                keywordsCsv = keywords.joinToString(",")
            )
        )
        applyKeywordWeightUpdates(keywords, liked, reverse = false, nowMs = nowMs)
    }

    suspend fun undoLastSwipe(): ArticleEntity? = withContext(Dispatchers.IO) {
        val latest = swipeHistoryDao.getLatest() ?: return@withContext null
        swipeHistoryDao.deleteById(latest.id)
        articleDao.updateSwipeState(
            articleId = latest.articleId,
            swipeState = latest.previousSwipeState,
            swipedAtEpochMs = null
        )
        val keywords = latest.keywordsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        applyKeywordWeightUpdates(
            keywords,
            liked = latest.action == ArticleEntity.SWIPE_LIKED,
            reverse = true,
            nowMs = latest.timestampEpochMs
        )
        articleDao.getById(latest.articleId)
    }

    suspend fun deleteSwipeAndRebuildPreferences(swipeId: Long): Boolean = withContext(Dispatchers.IO) {
        val target = swipeHistoryDao.getById(swipeId) ?: return@withContext false
        swipeHistoryDao.deleteById(swipeId)
        val remaining = swipeHistoryDao.getAllForBackup()
        preferenceWeightDao.clearAll()
        remaining.forEach { entry ->
            val keywords = entry.keywordsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            applyKeywordWeightUpdates(
                keywords,
                liked = entry.action == ArticleEntity.SWIPE_LIKED,
                reverse = false,
                nowMs = entry.timestampEpochMs
            )
        }
        val latestForArticle = remaining.lastOrNull { it.articleId == target.articleId }
        articleDao.updateSwipeState(
            articleId = target.articleId,
            swipeState = latestForArticle?.action ?: target.previousSwipeState,
            swipedAtEpochMs = latestForArticle?.timestampEpochMs
        )
        true
    }

    // Kept as a no-op compatibility entry point for older UI state; keyword learning
    // no longer has subject, tone or humour corrections.
    suspend fun correctCategorisation(
        articleId: String,
        newSubject: String,
        newTone: String,
        newHumour: String
    ) = Unit

    suspend fun adjustKeywordWeight(keyword: String, increase: Boolean, nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        consolidateKeywordPreferences()
        val label = keyword.trim()
        if (label.isBlank()) return@withContext
        val key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, label)
        val existing = preferenceWeightDao.getByKeys(listOf(key)).firstOrNull()
        val decayedOld = existing?.let { effectiveWeight(it.weight, it.lastUpdatedEpochMs, nowMs) } ?: 0f
        val adjustment = if (increase) KEYWORD_MANUAL_ADJUSTMENT else -KEYWORD_MANUAL_ADJUSTMENT
        preferenceWeightDao.upsertAll(listOf(
            PreferenceWeightEntity(
                key = key,
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = existing?.label ?: label,
                weight = (decayedOld + adjustment).coerceIn(MIN_WEIGHT, MAX_WEIGHT),
                positiveCount = existing?.positiveCount ?: 0,
                negativeCount = existing?.negativeCount ?: 0,
                lastUpdatedEpochMs = nowMs
            )
        ))
    }

    suspend fun deleteKeywordPreference(keyword: String) = withContext(Dispatchers.IO) {
        consolidateKeywordPreferences()
        val label = keyword.trim()
        if (label.isBlank()) return@withContext
        val key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, label)
        preferenceWeightDao.deleteByKey(key)
        // Remove the term from old swipe records so rebuilding preferences
        // after deleting a swipe cannot silently restore this keyword.
        val normalized = normalizeKeyword(label)
        swipeHistoryDao.getAllForBackup().forEach { entry ->
            val retained = entry.keywordsCsv.split(",").map { it.trim() }
                .filter { it.isNotBlank() && normalizeKeyword(it) != normalized }
            val updated = retained.joinToString(",")
            if (updated != entry.keywordsCsv) swipeHistoryDao.update(entry.copy(keywordsCsv = updated))
        }
    }
    suspend fun toggleSave(article: ArticleEntity) = withContext(Dispatchers.IO) {
        val nextSaved = !article.isSaved
        articleDao.updateSaved(
            articleId = article.id,
            isSaved = nextSaved,
            savedAtEpochMs = if (nextSaved) System.currentTimeMillis() else null
        )
    }

    suspend fun resetLearnedPreferencesKeepSaved() = withContext(Dispatchers.IO) {
        feedSourceDao.resetPreferencesWithoutDeletingSaved(
            articleDao = articleDao,
            swipeHistoryDao = swipeHistoryDao,
            preferenceWeightDao = preferenceWeightDao
        )
    }

    suspend fun consolidateKeywordPreferences() = withContext(Dispatchers.IO) {
        val existing = preferenceWeightDao.getAll()
            .filter { it.dimension == PreferenceWeightEntity.DIM_KEYWORD }
        val groups = existing.groupBy {
            PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, it.label)
        }
        groups.forEach { (canonicalKey, duplicates) ->
            val keeper = duplicates.first()
            val merged = keeper.copy(
                key = canonicalKey,
                label = duplicates.maxByOrNull { it.label.length }?.label ?: keeper.label,
                weight = duplicates.sumOf { it.weight.toDouble() }.toFloat().coerceIn(MIN_WEIGHT, MAX_WEIGHT),
                positiveCount = duplicates.sumOf { it.positiveCount },
                negativeCount = duplicates.sumOf { it.negativeCount },
                lastUpdatedEpochMs = duplicates.maxOf { it.lastUpdatedEpochMs }
            )
            preferenceWeightDao.upsertAll(listOf(merged))
            duplicates.filter { it.key != canonicalKey }.forEach { preferenceWeightDao.deleteByKey(it.key) }
        }
    }

    private suspend fun applyKeywordWeightUpdates(
        keywords: List<String>,
        liked: Boolean,
        reverse: Boolean,
        nowMs: Long
    ) {
        if (keywords.isEmpty()) return
        val sign = if (liked) 1f else -1f
        val direction = if (reverse) -1f else 1f
        val uniqueKeywords = keywords.map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { normalizeKeyword(it) }.take(4)
        val keys = uniqueKeywords.map { PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, it) }
        val existingByKey = preferenceWeightDao.getByKeys(keys).associateBy { it.key }
        val updates = uniqueKeywords.map { keyword ->
            val key = PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, keyword)
            val existing = existingByKey[key]
            val decayedOld = existing?.let { effectiveWeight(it.weight, it.lastUpdatedEpochMs, nowMs) } ?: 0f
            val delta = if (liked) KEYWORD_LIKE_DELTA else KEYWORD_DISLIKE_DELTA
            val nextPositive = ((existing?.positiveCount ?: 0) + when {
                !reverse && liked -> 1
                reverse && liked -> -1
                else -> 0
            }).coerceAtLeast(0)
            val nextNegative = ((existing?.negativeCount ?: 0) + when {
                !reverse && !liked -> 1
                reverse && !liked -> -1
                else -> 0
            }).coerceAtLeast(0)
            PreferenceWeightEntity(
                key = key,
                dimension = PreferenceWeightEntity.DIM_KEYWORD,
                label = keyword,
                weight = (decayedOld + delta * sign * direction).coerceIn(MIN_WEIGHT, MAX_WEIGHT),
                positiveCount = nextPositive,
                negativeCount = nextNegative,
                lastUpdatedEpochMs = nowMs
            )
        }
        preferenceWeightDao.upsertAll(updates)
    }

    fun rankCandidates(
        candidates: List<ArticleEntity>,
        weights: List<PreferenceWeightEntity>,
        languageCode: String,
        explorationRate: Float,
        nowMs: Long = System.currentTimeMillis()
    ): List<RankedArticle> {
        val filtered = if (languageCode == "all") candidates
            else candidates.filter { it.language.equals(languageCode, ignoreCase = true) }
        if (filtered.isEmpty()) return emptyList()

        val keywordWeights = weights.filter { it.dimension == PreferenceWeightEntity.DIM_KEYWORD }
            .associateBy { it.key }

        fun keywordWeight(keyword: String): Float {
            val item = keywordWeights[PreferenceWeightEntity.makeKey(PreferenceWeightEntity.DIM_KEYWORD, keyword)]
                ?: return 0f
            return effectiveWeight(item.weight, item.lastUpdatedEpochMs, nowMs)
        }

        return filtered.mapNotNull { article ->
            val keywords = article.keywords.distinctBy { normalizeKeyword(it) }
            val matching = keywords.mapNotNull { keyword ->
                val weight = keywordWeight(keyword)
                if (weight == 0f) null else keyword to weight
            }
            val keywordScore = matching.sumOf { it.second.toDouble() }.toFloat()
            if (keywordScore <= MIN_VISIBLE_KEYWORD_SCORE) return@mapNotNull null
            val ageHours = ((nowMs - article.publishedAtEpochMs).coerceAtLeast(0L)) / HOUR_MS.toFloat()
            val freshnessScore = 0.08f * exp(-ageHours / 72f)
            val imageScore = if (article.imageUrl.isNullOrBlank()) 0f else 0.02f
            val reason = when {
                matching.isEmpty() -> "No learned keyword matches yet"
                keywordScore > 0f -> "Matches keywords you like: " + matching.filter { it.second > 0f }.joinToString(", ") { it.first }
                else -> "Matches topics you usually skip: " + matching.filter { it.second < 0f }.joinToString(", ") { it.first }
            }
            RankedArticle(
                article = article,
                score = keywordScore + freshnessScore + imageScore,
                recommendationReason = reason,
                isExplorationPick = matching.isEmpty()
            )
        }.sortedByDescending { it.score }
    }

    private fun effectiveWeight(weight: Float, lastUpdatedEpochMs: Long, nowMs: Long): Float {
        // Negative preferences are deliberate exclusions and never fade with time.
        if (weight < 0f) return weight
        val ageDays = ((nowMs - lastUpdatedEpochMs).coerceAtLeast(0L)) / DAY_MS.toDouble()
        return (weight * exp(-ageDays / RECENCY_HALF_LIFE_DAYS)).toFloat()
    }

    private fun normalizeKeyword(value: String): String =
        PreferenceWeightEntity.normalizeKeywordLabel(value)

    companion object {
        private const val KEYWORD_LIKE_DELTA = 0.55f
        private const val KEYWORD_DISLIKE_DELTA = 0.55f
        private const val KEYWORD_MANUAL_ADJUSTMENT = 0.55f
        private const val MIN_WEIGHT = -3.0f
        private const val MAX_WEIGHT = 5.0f
        private const val MIN_VISIBLE_KEYWORD_SCORE = -3.0f
        private const val RECENCY_HALF_LIFE_DAYS = 30.0
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 86_400_000L
    }
}
