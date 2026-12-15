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
import kotlin.math.abs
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
        val action = if (liked) ArticleEntity.SWIPE_LIKED else ArticleEntity.SWIPE_DISLIKED
        val previousState = article.swipeState

        articleDao.updateSwipeState(article.id, action, nowMs)
        swipeHistoryDao.insert(
            SwipeHistoryEntity(
                articleId = article.id,
                articleTitle = article.title,
                subject = article.effectiveSubject,
                subcategoriesCsv = article.aiSubcategoriesCsv,
                tone = article.effectiveTone,
                humourType = article.effectiveHumour,
                action = action,
                previousSwipeState = previousState,
                timestampEpochMs = nowMs,
                keywordsCsv = article.keywords.joinToString(",")
            )
        )

        applyWeightUpdates(
            subject = article.effectiveSubject,
            subcategories = article.subcategories,
            keywords = article.keywords,
            tone = article.effectiveTone,
            humourType = article.effectiveHumour,
            liked = liked,
            reverse = false,
            nowMs = nowMs
        )
    }

    suspend fun undoLastSwipe(): ArticleEntity? = withContext(Dispatchers.IO) {
        val latest = swipeHistoryDao.getLatest() ?: return@withContext null
        swipeHistoryDao.deleteById(latest.id)
        articleDao.updateSwipeState(
            articleId = latest.articleId,
            swipeState = latest.previousSwipeState,
            swipedAtEpochMs = null
        )

        val wasLiked = latest.action == ArticleEntity.SWIPE_LIKED
        val subcategories = latest.subcategoriesCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        applyWeightUpdates(
            subject = latest.subject,
            subcategories = subcategories,
            keywords = latest.keywordsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            tone = latest.tone,
            humourType = latest.humourType,
            liked = wasLiked,
            reverse = true,
            // Reverse at the original swipe timestamp so elapsed time does not
            // decay the stored weight before its contribution is removed.
            nowMs = latest.timestampEpochMs
        )
        articleDao.getById(latest.articleId)
    }

    suspend fun deleteSwipeAndRebuildPreferences(swipeId: Long): Boolean = withContext(Dispatchers.IO) {
        val target = swipeHistoryDao.getById(swipeId) ?: return@withContext false
        swipeHistoryDao.deleteById(swipeId)

        // Rebuild weights from the remaining swipe records in their original order.
        // This removes only the selected article's contribution and keeps all others.
        val remaining = swipeHistoryDao.getAllForBackup()
        preferenceWeightDao.clearAll()
        remaining.forEach { entry ->
            applyWeightUpdates(
                subject = entry.subject,
                subcategories = entry.subcategoriesCsv.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() },
                keywords = entry.keywordsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                tone = entry.tone,
                humourType = entry.humourType,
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

    suspend fun correctCategorisation(
        articleId: String,
        newSubject: String,
        newTone: String,
        newHumour: String
    ) = withContext(Dispatchers.IO) {
        articleDao.updateUserCorrection(
            articleId = articleId,
            subject = newSubject.trim().ifBlank { null },
            tone = newTone.trim().ifBlank { null },
            humour = newHumour.trim().ifBlank { null }
        )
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

    private suspend fun applyWeightUpdates(
        subject: String,
        subcategories: List<String>,
        keywords: List<String>,
        tone: String,
        humourType: String,
        liked: Boolean,
        reverse: Boolean,
        nowMs: Long
    ) {
        val sign = if (liked) 1f else -1f
        val dir = if (reverse) -1f else 1f

        val targets = mutableListOf<Triple<String, String, Float>>()
        targets += Triple(
            PreferenceWeightEntity.DIM_SUBJECT,
            subject,
            (if (liked) SUBJECT_LIKE_DELTA else SUBJECT_DISLIKE_DELTA) * sign * dir
        )
        subcategories.take(2).forEach { sub ->
            if (!sub.equals(subject, ignoreCase = true)) {
                targets += Triple(
                    PreferenceWeightEntity.DIM_SUBJECT,
                    sub,
                    (if (liked) SUBCAT_LIKE_DELTA else SUBCAT_DISLIKE_DELTA) * sign * dir
                )
            }
        }
        targets += Triple(
            PreferenceWeightEntity.DIM_TONE,
            tone,
            (if (liked) TONE_LIKE_DELTA else TONE_DISLIKE_DELTA) * sign * dir
        )
        if (!humourType.equals("None", ignoreCase = true)) {
            targets += Triple(
                PreferenceWeightEntity.DIM_HUMOUR,
                humourType,
                (if (liked) HUMOUR_LIKE_DELTA else HUMOUR_DISLIKE_DELTA) * sign * dir
            )
        }
        // Keyword weights let likes and dislikes teach the matcher about specific subjects.
        keywords.distinct().take(8).forEach { keyword ->
            if (keyword.isNotBlank()) {
                targets += Triple(
                    PreferenceWeightEntity.DIM_KEYWORD,
                    keyword,
                    (if (liked) KEYWORD_LIKE_DELTA else KEYWORD_DISLIKE_DELTA) * sign * dir
                )
            }
        }

        // Interaction pair distinguishes e.g. "Animals | Witty" from "Animals | Serious"
        targets += Triple(
            PreferenceWeightEntity.DIM_SUBJECT_TONE,
            "$subject | $tone",
            (if (liked) PAIR_LIKE_DELTA else PAIR_DISLIKE_DELTA) * sign * dir
        )

        val keys = targets.map { PreferenceWeightEntity.makeKey(it.first, it.second) }
        val existingByKey = preferenceWeightDao.getByKeys(keys).associateBy { it.key }

        val toUpsert = mutableListOf<PreferenceWeightEntity>()
        for ((dimension, label, delta) in targets) {
            val key = PreferenceWeightEntity.makeKey(dimension, label)
            val existing = existingByKey[key]
            val decayedOld = if (existing != null) {
                val ageDays = ((nowMs - existing.lastUpdatedEpochMs).coerceAtLeast(0L)) / DAY_MS.toDouble()
                (existing.weight * exp(-ageDays / RECENCY_HALF_LIFE_DAYS)).toFloat()
            } else {
                0f
            }

            val nextWeight = (decayedOld + delta).coerceIn(MIN_WEIGHT, MAX_WEIGHT)
            val posDelta = when {
                !reverse && liked -> 1
                reverse && liked -> -1
                else -> 0
            }
            val negDelta = when {
                !reverse && !liked -> 1
                reverse && !liked -> -1
                else -> 0
            }

            val nextPos = ((existing?.positiveCount ?: 0) + posDelta).coerceAtLeast(0)
            val nextNeg = ((existing?.negativeCount ?: 0) + negDelta).coerceAtLeast(0)

            toUpsert += PreferenceWeightEntity(
                key = key,
                dimension = dimension,
                label = label.trim(),
                weight = nextWeight,
                positiveCount = nextPos,
                negativeCount = nextNeg,
                lastUpdatedEpochMs = nowMs
            )
        }

        if (toUpsert.isNotEmpty()) {
            preferenceWeightDao.upsertAll(toUpsert)
        }
    }

    fun rankCandidates(
        candidates: List<ArticleEntity>,
        weights: List<PreferenceWeightEntity>,
        languageCode: String,
        explorationRate: Float,
        nowMs: Long = System.currentTimeMillis()
    ): List<RankedArticle> {
        val filtered = if (languageCode == "all") {
            candidates
        } else {
            candidates.filter { it.language.equals(languageCode, ignoreCase = true) }
        }
        if (filtered.isEmpty()) return emptyList()

        val weightMap = weights.associateBy { it.key }

        fun decayedWeight(dimension: String, label: String): Pair<Float, Int> {
            val entity = weightMap[PreferenceWeightEntity.makeKey(dimension, label)] ?: return 0f to 0
            val ageDays = ((nowMs - entity.lastUpdatedEpochMs).coerceAtLeast(0L)) / DAY_MS.toDouble()
            val decayed = (entity.weight * exp(-ageDays / RECENCY_HALF_LIFE_DAYS)).toFloat()
            val totalSwipes = entity.positiveCount + entity.negativeCount
            return decayed to totalSwipes
        }

        val scored = filtered.map { article ->
            val subject = article.effectiveSubject
            val tone = article.effectiveTone
            val humour = article.effectiveHumour

            val (subjW, subjCount) = decayedWeight(PreferenceWeightEntity.DIM_SUBJECT, subject)
            val (toneW, _) = decayedWeight(PreferenceWeightEntity.DIM_TONE, tone)
            val (humourW, _) = if (!humour.equals("None", ignoreCase = true)) {
                decayedWeight(PreferenceWeightEntity.DIM_HUMOUR, humour)
            } else 0f to 0
            val (pairW, _) = decayedWeight(PreferenceWeightEntity.DIM_SUBJECT_TONE, "$subject | $tone")

            val subcatBoost = article.subcategories.take(2)
                .map { decayedWeight(PreferenceWeightEntity.DIM_SUBJECT, it).first }
                .average()
                .let { if (it.isNaN()) 0.0 else it }
                .toFloat() * 0.45f

            val ageHours = ((nowMs - article.publishedAtEpochMs).coerceAtLeast(0L)) / HOUR_MS.toFloat()
            val freshnessBoost = (1.1f * exp(-ageHours / 72f))
            val imageBoost = if (!article.imageUrl.isNullOrBlank()) 0.35f else 0f
            val curiosityBoost = article.aiUnusualnessScore * 1.4f
            val keywordBoost = article.keywords.take(8)
                .map { decayedWeight(PreferenceWeightEntity.DIM_KEYWORD, it).first }
                .average()
                .let { if (it.isNaN()) 0.0 else it }
                .toFloat() * 0.7f

            // Under-explored topics receive a soft exploration uplift so 1 dislike never permanently bans a topic
            val isUnexplored = subjCount <= 1 && weights.isNotEmpty()
            val explorationBonus = if (isUnexplored) 0.85f * (explorationRate / 0.18f).coerceIn(0.4f, 1.8f) else 0f

            val totalScore = (subjW * 0.9f) +
                subcatBoost +
                (toneW * 0.85f) +
                (humourW * 0.75f) +
                (pairW * 1.15f) +
                curiosityBoost +
                keywordBoost +
                freshnessBoost +
                imageBoost +
                explorationBonus

            val reason = buildReason(
                article = article,
                subjW = subjW,
                toneW = toneW,
                humourW = humourW,
                pairW = pairW,
                isUnexplored = isUnexplored,
                hasWeights = weights.isNotEmpty()
            )

            RankedArticle(
                article = article,
                score = totalScore,
                recommendationReason = reason,
                isExplorationPick = isUnexplored
            )
        }.sortedByDescending { it.score }

        // Interleave occasional exploration picks (~1 every 5 cards) so tastes keep broadening
        if (weights.size < 3 || explorationRate <= 0.01f) return scored

        val primary = scored.filterNot { it.isExplorationPick }.toMutableList()
        val explorers = scored.filter { it.isExplorationPick }.toMutableList()
        if (explorers.isEmpty() || primary.isEmpty()) return scored

        val stride = (1f / explorationRate.coerceIn(0.08f, 0.4f)).toInt().coerceIn(3, 8)
        val merged = mutableListOf<RankedArticle>()
        var pIdx = 0
        var eIdx = 0
        while (pIdx < primary.size || eIdx < explorers.size) {
            repeat(stride - 1) {
                if (pIdx < primary.size) merged += primary[pIdx++]
            }
            if (eIdx < explorers.size) {
                merged += explorers[eIdx++]
            } else if (pIdx < primary.size) {
                merged += primary[pIdx++]
            }
        }
        return merged
    }

    private fun buildReason(
        article: ArticleEntity,
        subjW: Float,
        toneW: Float,
        humourW: Float,
        pairW: Float,
        isUnexplored: Boolean,
        hasWeights: Boolean
    ): String {
        if (!hasWeights) {
            val quality = article.qualities.firstOrNull() ?: "unusual"
            return "Editorial pick: $quality ${article.effectiveSubject.lowercase()} story (${article.effectiveTone.lowercase()})"
        }
        if (pairW >= 0.45f) {
            return "Strong match for ${article.effectiveTone.lowercase()} ${article.effectiveSubject} stories you liked"
        }
        val bestTrait = listOf(
            subjW to "${article.effectiveSubject} stories",
            toneW to "${article.effectiveTone.lowercase()} editorial tone",
            humourW to "${article.effectiveHumour.lowercase()} humour"
        ).maxByOrNull { it.first }

        return when {
            bestTrait != null && bestTrait.first >= 0.35f ->
                "Recommended for your taste in ${bestTrait.second}"
            isUnexplored ->
                "Discovery pick: exploring ${article.effectiveSubject} to broaden your taste"
            !article.aiSimilaritySummary.isNullOrBlank() && abs(subjW) < 0.35f ->
                article.aiSimilaritySummary
            else ->
                "High curiosity score (${(article.aiUnusualnessScore * 100).toInt()}%) · ${article.effectiveTone} ${article.effectiveSubject}"
        }
    }

    companion object {
        private const val SUBJECT_LIKE_DELTA = 0.45f
        private const val SUBJECT_DISLIKE_DELTA = 0.28f
        private const val SUBCAT_LIKE_DELTA = 0.22f
        private const val SUBCAT_DISLIKE_DELTA = 0.14f
        private const val TONE_LIKE_DELTA = 0.38f
        private const val TONE_DISLIKE_DELTA = 0.25f
        private const val HUMOUR_LIKE_DELTA = 0.36f
        private const val HUMOUR_DISLIKE_DELTA = 0.22f
        private const val PAIR_LIKE_DELTA = 0.50f
        private const val PAIR_DISLIKE_DELTA = 0.35f
        private const val KEYWORD_LIKE_DELTA = 0.18f
        private const val KEYWORD_DISLIKE_DELTA = 0.13f

        private const val MIN_WEIGHT = -2.4f
        private const val MAX_WEIGHT = 4.5f
        private const val RECENCY_HALF_LIFE_DAYS = 21.0
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 86_400_000L
    }
}
