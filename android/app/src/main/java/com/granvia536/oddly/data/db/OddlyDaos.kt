package com.granvia536.oddly.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class PublisherArticleCounts(
    val publisherId: String,
    val publisherName: String,
    val total: Int,
    val pendingAi: Int,
    val approved: Int,
    val excluded: Int,
    val withImage: Int,
    val withoutImage: Int,
    val remoteImage: Int,
    val disliked: Int,
    val liked: Int,
    val saved: Int,
    val unseen: Int,
    val eligibleBeforeImageVerification: Int,
    val offlineTextDownloaded: Int,
    val offlineTextSummaryOnly: Int,
    val offlineTextPending: Int
)

@Dao
interface ArticleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(articles: List<ArticleEntity>): List<Long>

    @Update
    suspend fun update(article: ArticleEntity)

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ArticleEntity?

    @Query("SELECT * FROM articles ORDER BY publishedAtEpochMs DESC")
    suspend fun getAllForDeveloperReport(): List<ArticleEntity>

    @Query("""
        SELECT * FROM articles
        WHERE aiProcessed = 1 AND aiExcluded = 0
          AND (offlineText IS NULL OR offlineTextStatus = 'SUMMARY_ONLY')
          AND (offlineTextAttemptedAtEpochMs IS NULL OR offlineTextAttemptedAtEpochMs < :retryBeforeEpochMs)
        ORDER BY publishedAtEpochMs DESC
        LIMIT :limit
    """)
    suspend fun getArticlesNeedingOfflineText(limit: Int, retryBeforeEpochMs: Long): List<ArticleEntity>

    @Query("""
        SELECT COUNT(*) FROM articles
        WHERE aiProcessed = 1 AND aiExcluded = 0
          AND (offlineText IS NULL OR offlineTextStatus = 'SUMMARY_ONLY')
          AND (offlineTextAttemptedAtEpochMs IS NULL OR offlineTextAttemptedAtEpochMs < :retryBeforeEpochMs)
    """)
    suspend fun countPendingOfflineText(retryBeforeEpochMs: Long): Int

    @Query("""
        UPDATE articles SET offlineText = :text, offlineTextStatus = 'DOWNLOADED',
            offlineTextAttemptedAtEpochMs = :attemptedAtEpochMs, offlineTextError = NULL
        WHERE id = :articleId
    """)
    suspend fun saveOfflineText(articleId: String, text: String, attemptedAtEpochMs: Long)

    @Query("""
        UPDATE articles SET offlineText = :summary, offlineTextStatus = 'SUMMARY_ONLY',
            offlineTextAttemptedAtEpochMs = :attemptedAtEpochMs, offlineTextError = :error
        WHERE id = :articleId AND offlineTextStatus != 'DOWNLOADED'
    """)
    suspend fun saveOfflineSummary(articleId: String, summary: String, attemptedAtEpochMs: Long, error: String)

    @Query("SELECT canonicalUrl FROM articles")
    suspend fun getAllCanonicalUrls(): List<String>

    @Query("SELECT normalizedTitle FROM articles WHERE fetchedAtEpochMs >= :sinceEpochMs")
    suspend fun getRecentNormalizedTitles(sinceEpochMs: Long): List<String>

    @Query(
        """
        SELECT * FROM articles
        WHERE aiProcessed = 0
        ORDER BY publishedAtEpochMs DESC
        LIMIT :limit
        """
    )
    suspend fun getUnprocessedArticles(limit: Int): List<ArticleEntity>

    @Query("SELECT COUNT(*) FROM articles WHERE aiProcessed = 0")
    suspend fun countUnprocessedArticles(): Int

    /** Re-queue rows promoted by the earlier headline-only Gemma-disabled test. */
    @Query("""
        UPDATE articles
        SET aiProcessed = 0,
            aiProcessedAtEpochMs = NULL,
            aiMainSubject = NULL,
            aiSubcategoriesCsv = '',
            aiHumourType = NULL,
            aiEditorialTone = NULL,
            aiUnusualnessScore = 0.0,
            aiQualitiesCsv = '',
            aiExcluded = 0,
            aiExclusionReason = NULL,
            aiSimilaritySummary = NULL,
            aiConfidence = 0.0,
            imageSearchTerms = ''
        WHERE aiSimilaritySummary = 'Gemma disabled performance test'
    """)
    suspend fun resetLegacyPerformanceTestArticles(): Int

    @Query("""
        SELECT * FROM articles
        WHERE imageUrl IS NULL
          AND aiProcessed = 1
          AND aiExcluded = 0
        ORDER BY publishedAtEpochMs DESC
        LIMIT :limit
    """)
    suspend fun getArticlesNeedingImages(limit: Int): List<ArticleEntity>

    @Query("""
        SELECT * FROM articles
        WHERE (
            LOWER(title) LIKE '%abe%angelfish%'
            OR LOWER(title) LIKE '%centropyge abei%'
            OR LOWER(description) LIKE '%centropyge abei%'
        )
        AND (imageUrl IS NULL OR imageUrl != :pinnedImageUrl)
    """)
    suspend fun getAbeAngelfishArticlesNeedingImage(pinnedImageUrl: String): List<ArticleEntity>

    @Query("""
        UPDATE articles
        SET imageUrl = :imageUrl, imageCredit = :credit,
            imageLicense = :license, imagePageUrl = :pageUrl
        WHERE id = :articleId AND imageUrl IS NULL
    """)
    suspend fun updateArticleImage(articleId: String, imageUrl: String, credit: String?, license: String, pageUrl: String)

    @Query("""
        UPDATE articles
        SET imageUrl = :imageUrl, imageCredit = :credit,
            imageLicense = :license, imagePageUrl = :pageUrl
        WHERE id = :articleId
    """)
    suspend fun setPinnedArticleImage(articleId: String, imageUrl: String, credit: String?, license: String, pageUrl: String)

    @Query("SELECT COUNT(*) FROM articles WHERE (imageUrl IS NULL AND aiProcessed = 1 AND aiExcluded = 0) OR (imageUrl LIKE 'http%' AND imageCredit IS NULL)")
    suspend fun countArticlesNeedingImages(): Int
    @Query("""
        SELECT * FROM articles
        WHERE imageUrl LIKE 'http%'
          AND imageCredit IS NULL
        ORDER BY fetchedAtEpochMs DESC
        LIMIT :limit
    """)
    suspend fun getArticlesWithRemotePublisherImages(limit: Int): List<ArticleEntity>

    @Query("""
        UPDATE articles
        SET imageUrl = :localImageUrl, imageCredit = :credit,
            imageLicense = :license, imagePageUrl = :pageUrl
        WHERE id = :articleId AND imageUrl = :sourceImageUrl
    """)
    suspend fun replacePublisherImageWithLocal(
        articleId: String,
        sourceImageUrl: String,
        localImageUrl: String,
        credit: String,
        license: String,
        pageUrl: String
    )
    @Query("UPDATE articles SET imageUrl = NULL WHERE id = :articleId AND imageUrl = :sourceImageUrl")
    suspend fun clearFailedPublisherImage(articleId: String, sourceImageUrl: String)

    @Query("""
        UPDATE articles
        SET imageUrl = NULL, imageCredit = NULL, imageLicense = NULL, imagePageUrl = NULL
        WHERE id = :articleId AND imageUrl = :expectedImageUrl
    """)
    suspend fun clearInvalidLocalArticleImage(articleId: String, expectedImageUrl: String)

    @Query(
        """
        SELECT
            publisherId AS publisherId,
            publisherName AS publisherName,
            COUNT(*) AS total,
            SUM(CASE WHEN aiProcessed = 0 THEN 1 ELSE 0 END) AS pendingAi,
            SUM(CASE WHEN aiProcessed = 1 AND aiExcluded = 0 THEN 1 ELSE 0 END) AS approved,
            SUM(CASE WHEN aiProcessed = 1 AND aiExcluded = 1 THEN 1 ELSE 0 END) AS excluded,
            SUM(CASE WHEN imageUrl IS NOT NULL AND imageUrl != '' THEN 1 ELSE 0 END) AS withImage,
            SUM(CASE WHEN imageUrl IS NULL OR imageUrl = '' THEN 1 ELSE 0 END) AS withoutImage,
            SUM(CASE WHEN imageUrl LIKE 'http%' THEN 1 ELSE 0 END) AS remoteImage,
            SUM(CASE WHEN swipeState = -1 THEN 1 ELSE 0 END) AS disliked,
            SUM(CASE WHEN swipeState = 1 THEN 1 ELSE 0 END) AS liked,
            SUM(CASE WHEN isSaved = 1 THEN 1 ELSE 0 END) AS saved,
            SUM(CASE WHEN swipeState = 0 THEN 1 ELSE 0 END) AS unseen,
            SUM(CASE WHEN imageUrl IS NOT NULL AND imageUrl != ''
                AND aiProcessed = 1 AND aiExcluded = 0 AND imageUrl NOT LIKE 'http%'
                AND swipeState != -1 THEN 1 ELSE 0 END) AS eligibleBeforeImageVerification,
            SUM(CASE WHEN offlineTextStatus = 'DOWNLOADED' AND LENGTH(TRIM(COALESCE(offlineText, ''))) >= 400 THEN 1 ELSE 0 END) AS offlineTextDownloaded,
            SUM(CASE WHEN offlineTextStatus = 'SUMMARY_ONLY' THEN 1 ELSE 0 END) AS offlineTextSummaryOnly,
            SUM(CASE WHEN aiProcessed = 1 AND aiExcluded = 0 AND (offlineTextStatus = 'PENDING' OR offlineText IS NULL) THEN 1 ELSE 0 END) AS offlineTextPending
        FROM articles
        GROUP BY publisherId, publisherName
        ORDER BY publisherName COLLATE NOCASE
        """
    )
    fun observePublisherArticleCounts(): Flow<List<PublisherArticleCounts>>

    @Query("SELECT COUNT(*) FROM articles WHERE aiProcessed = 0")
    fun observePendingAiCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE aiProcessed = 1 AND aiExcluded = 0")
    fun observeAnalyzedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE aiProcessed = 1 AND aiExcluded = 1")
    fun observeExcludedCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM articles
        WHERE imageUrl IS NOT NULL
          AND isRead = 0
          AND aiProcessed = 1
          AND aiExcluded = 0
          AND imageUrl NOT LIKE 'http%'
          AND swipeState != -1
        ORDER BY publishedAtEpochMs DESC
        LIMIT :limit
        """
    )
    fun observeDiscoverCandidates(limit: Int = 300): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE swipeState != 0")
    suspend fun getSwipedArticlesForBackup(): List<ArticleEntity>

    @Query("UPDATE articles SET swipeState = :swipeState, swipedAtEpochMs = :swipedAt WHERE canonicalUrl = :canonicalUrl")
    suspend fun restoreSwipeByCanonicalUrl(canonicalUrl: String, swipeState: Int, swipedAt: Long?): Int

    @Query("UPDATE articles SET isSaved = :isSaved, savedAtEpochMs = :savedAt WHERE canonicalUrl = :canonicalUrl")
    suspend fun restoreSavedByCanonicalUrl(canonicalUrl: String, isSaved: Boolean, savedAt: Long?): Int

    @Query("UPDATE articles SET isRead = :isRead, readAtEpochMs = :readAt WHERE canonicalUrl = :canonicalUrl")
    suspend fun restoreReadByCanonicalUrl(canonicalUrl: String, isRead: Boolean, readAt: Long?): Int

    @Query(
        """
        SELECT * FROM articles
        WHERE isSaved = 1
          AND imageUrl IS NOT NULL
        ORDER BY COALESCE(savedAtEpochMs, fetchedAtEpochMs) DESC
        """
    )
    fun observeSavedArticles(): Flow<List<ArticleEntity>>

    @Query(
        """
        SELECT * FROM articles
        WHERE swipeState != 0
        ORDER BY COALESCE(swipedAtEpochMs, fetchedAtEpochMs) DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentSwipedArticles(limit: Int = 15): List<ArticleEntity>

    @Query(
        """
        UPDATE articles
        SET swipeState = :swipeState, swipedAtEpochMs = :swipedAtEpochMs
        WHERE id = :articleId
        """
    )
    suspend fun updateSwipeState(articleId: String, swipeState: Int, swipedAtEpochMs: Long?)

    @Query(
        """
        UPDATE articles
        SET isSaved = :isSaved, savedAtEpochMs = :savedAtEpochMs
        WHERE id = :articleId
        """
    )
    suspend fun updateSaved(articleId: String, isSaved: Boolean, savedAtEpochMs: Long?)

    @Query(
        """
        UPDATE articles
        SET isRead = 1, readAtEpochMs = :readAtEpochMs
        WHERE id = :articleId
        """
    )
    suspend fun markRead(articleId: String, readAtEpochMs: Long?)

    @Query(
        """
        UPDATE articles
        SET userCorrectedSubject = :subject,
            userCorrectedTone = :tone,
            userCorrectedHumour = :humour
        WHERE id = :articleId
        """
    )
    suspend fun updateUserCorrection(
        articleId: String,
        subject: String?,
        tone: String?,
        humour: String?
    )

    @Query("UPDATE articles SET swipeState = 0, swipedAtEpochMs = NULL WHERE swipeState != 0")
    suspend fun resetSwipeStatesKeepSaved()

    @Query("""
        UPDATE articles
        SET aiProcessed = 0,
            aiProcessedAtEpochMs = NULL,
            aiMainSubject = NULL,
            aiSubcategoriesCsv = '',
            aiHumourType = NULL,
            aiEditorialTone = NULL,
            aiUnusualnessScore = 0.0,
            aiQualitiesCsv = '',
            aiExcluded = 0,
            aiExclusionReason = NULL,
            aiSimilaritySummary = NULL,
            aiConfidence = 0.0
    """)
    suspend fun markAllForReanalysis(): Int

    @Query("DELETE FROM articles WHERE isSaved = 0 AND fetchedAtEpochMs < :cutoffEpochMs AND swipeState != 0")
    suspend fun pruneOldUnbookmarked(cutoffEpochMs: Long)
}

@Dao
interface SwipeHistoryDao {
    @Insert
    suspend fun insert(entry: SwipeHistoryEntity): Long

    @Query("SELECT * FROM swipe_history ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(): SwipeHistoryEntity?

    @Query("SELECT * FROM swipe_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SwipeHistoryEntity?

    @Query("DELETE FROM swipe_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM swipe_history ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 30): Flow<List<SwipeHistoryEntity>>

    @Query("SELECT COUNT(*) FROM swipe_history")
    fun observeTotalCount(): Flow<Int>

    @Query("DELETE FROM swipe_history")
    suspend fun clearAll()

    @Query("SELECT * FROM swipe_history ORDER BY id ASC")
    suspend fun getAllForBackup(): List<SwipeHistoryEntity>

    @Query("DELETE FROM swipe_history")
    suspend fun deleteAllForRestore()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllForRestore(entries: List<SwipeHistoryEntity>)
}

@Dao
interface PreferenceWeightDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(weights: List<PreferenceWeightEntity>)

    @Query("SELECT * FROM preference_weights WHERE `key` IN (:keys)")
    suspend fun getByKeys(keys: List<String>): List<PreferenceWeightEntity>

    @Query("SELECT * FROM preference_weights ORDER BY weight DESC")
    fun observeAll(): Flow<List<PreferenceWeightEntity>>

    @Query("SELECT * FROM preference_weights")
    suspend fun getAll(): List<PreferenceWeightEntity>

    @Query("DELETE FROM preference_weights WHERE `key` = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM preference_weights")
    suspend fun clearAll()
}

@Dao
interface FeedSourceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(sources: List<FeedSourceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: FeedSourceEntity)

    @Query("SELECT * FROM feed_sources ORDER BY isCustom ASC, publisher ASC, name ASC")
    fun observeAll(): Flow<List<FeedSourceEntity>>

    @Query("SELECT * FROM feed_sources WHERE enabled = 1")
    suspend fun getEnabledSources(): List<FeedSourceEntity>

    @Query("UPDATE feed_sources SET enabled = :enabled WHERE id = :sourceId")
    suspend fun setEnabled(sourceId: String, enabled: Boolean)

    @Query("DELETE FROM feed_sources WHERE id IN (:sourceIds) AND isCustom = 0")
    suspend fun deleteRemovedDefaultSources(sourceIds: List<String>)

    @Query("DELETE FROM feed_sources WHERE isCustom = 0 AND (enabled = 0 OR lastStatus = 'UNREADABLE')")
    suspend fun deletePreviouslyDisabledSources()

    @Query("""
        UPDATE feed_sources SET enabled = 0
        WHERE id NOT IN ('reefbuilders', 'aquarium_coop', 'reefs_com')
    """)
    suspend fun disableAllExceptReefAndFishSources()

    @Query(
        """
        UPDATE feed_sources
        SET lastFetchedEpochMs = :fetchedAt,
            lastStatus = :status,
            lastError = :error,
            articleCount = :articleCount
        WHERE id = :sourceId
        """
    )
    suspend fun updateFetchStatus(
        sourceId: String,
        fetchedAt: Long,
        status: String,
        error: String?,
        articleCount: Int
    )

    @Query("DELETE FROM feed_sources WHERE id = :sourceId AND isCustom = 1")
    suspend fun deleteCustomSource(sourceId: String)

    @Transaction
    suspend fun resetPreferencesWithoutDeletingSaved(
        articleDao: ArticleDao,
        swipeHistoryDao: SwipeHistoryDao,
        preferenceWeightDao: PreferenceWeightDao
    ) {
        preferenceWeightDao.clearAll()
        swipeHistoryDao.clearAll()
        articleDao.resetSwipeStatesKeepSaved()
    }
}
