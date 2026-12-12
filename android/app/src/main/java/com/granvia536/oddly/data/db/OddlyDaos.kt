package com.granvia536.oddly.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(articles: List<ArticleEntity>): List<Long>

    @Update
    suspend fun update(article: ArticleEntity)

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ArticleEntity?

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

    @Query("""
        SELECT * FROM articles
        WHERE imageUrl IS NULL
          AND (aiProcessed = 0 OR aiExcluded = 0)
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

    @Query("SELECT COUNT(*) FROM articles WHERE imageUrl IS NULL AND (aiProcessed = 0 OR aiExcluded = 0)")
    suspend fun countArticlesNeedingImages(): Int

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
          AND aiProcessed = 1
          AND aiExcluded = 0
          AND swipeState = 0
          AND NOT (
              LOWER(title) LIKE '%puigdemont%' OR LOWER(description) LIKE '%puigdemont%'
              OR LOWER(title) LIKE '%junts%' OR LOWER(description) LIKE '%junts%'
              OR LOWER(title) LIKE '%independence%' OR LOWER(description) LIKE '%independence%'
              OR LOWER(title) LIKE '%independentista%' OR LOWER(description) LIKE '%independentista%'
              OR LOWER(title) LIKE '%procés%' OR LOWER(description) LIKE '%procés%'
              OR LOWER(title) LIKE '%generalitat%' OR LOWER(description) LIKE '%generalitat%'
              OR LOWER(title) LIKE '%parlament%' OR LOWER(description) LIKE '%parlament%'
              OR LOWER(title) LIKE '%election%' OR LOWER(description) LIKE '%election%'
              OR LOWER(title) LIKE '%elecciones%' OR LOWER(description) LIKE '%elecciones%'
              OR LOWER(title) LIKE '%referendum%' OR LOWER(description) LIKE '%referendum%'
              OR LOWER(title) LIKE '%referéndum%' OR LOWER(description) LIKE '%referéndum%'
              OR LOWER(title) LIKE '%vox%' OR LOWER(description) LIKE '%vox%'
              OR LOWER(title) LIKE '%psoe%' OR LOWER(description) LIKE '%psoe%'
              OR LOWER(title) LIKE '%erc%' OR LOWER(description) LIKE '%erc%'
              OR LOWER(title) LIKE '%pp party%' OR LOWER(description) LIKE '%pp party%'
              OR LOWER(title) LIKE '%political party%' OR LOWER(description) LIKE '%political party%'
              OR LOWER(title) LIKE '%prime minister%' OR LOWER(description) LIKE '%prime minister%'
              OR LOWER(title) LIKE '%president of the government%' OR LOWER(description) LIKE '%president of the government%'
              OR LOWER(title) LIKE '%coalition government%' OR LOWER(description) LIKE '%coalition government%'
              OR LOWER(title) LIKE '%political%' OR LOWER(description) LIKE '%political%'
              OR LOWER(title) LIKE '%politics%' OR LOWER(description) LIKE '%politics%'
              OR LOWER(title) LIKE '%politician%' OR LOWER(description) LIKE '%politician%'
          )
        ORDER BY publishedAtEpochMs DESC
        LIMIT :limit
        """
    )
    fun observeDiscoverCandidates(limit: Int = 120): Flow<List<ArticleEntity>>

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

    @Query("UPDATE articles SET aiProcessed = 0, aiExcluded = 0, aiExclusionReason = NULL")
    suspend fun markAllForReanalysis()

    @Query("DELETE FROM articles WHERE isSaved = 0 AND fetchedAtEpochMs < :cutoffEpochMs AND swipeState != 0")
    suspend fun pruneOldUnbookmarked(cutoffEpochMs: Long)
}

@Dao
interface SwipeHistoryDao {
    @Insert
    suspend fun insert(entry: SwipeHistoryEntity): Long

    @Query("SELECT * FROM swipe_history ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(): SwipeHistoryEntity?

    @Query("DELETE FROM swipe_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM swipe_history ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 30): Flow<List<SwipeHistoryEntity>>

    @Query("SELECT COUNT(*) FROM swipe_history")
    fun observeTotalCount(): Flow<Int>

    @Query("DELETE FROM swipe_history")
    suspend fun clearAll()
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
