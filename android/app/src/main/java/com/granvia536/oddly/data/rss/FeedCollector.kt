package com.granvia536.oddly.data.rss

import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceDao
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.reader.ArticleReaderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class FeedSyncSummary(
    val sourcesSucceeded: Int,
    val sourcesFailed: Int,
    val newArticlesAdded: Int
)

class FeedCollector(
    private val okHttpClient: OkHttpClient,
    private val articleDao: ArticleDao,
    private val feedSourceDao: FeedSourceDao,
    private val preferences: AppPreferences,
    private val articleReaderRepository: ArticleReaderRepository
) {
    companion object {
        private const val MAX_ARTICLES_PER_FEED = 5
        private const val TARGET_NEW_ARTICLES_PER_SYNC = 15
    }

    suspend fun ensureDefaultSourcesSeeded() = withContext(Dispatchers.IO) {
        feedSourceDao.insertIgnore(DefaultSources.all)
    }

    suspend fun syncAllEnabledFeeds(): FeedSyncSummary = withContext(Dispatchers.IO) {
        ensureDefaultSourcesSeeded()
        val enabledSources = feedSourceDao.getEnabledSources()
            .filterNot {
                it.id == "dive_magazine" ||
                    it.publisher.contains("reddit", ignoreCase = true) ||
                    it.name.contains("reddit", ignoreCase = true) ||
                    it.feedUrl.contains("reddit.com", ignoreCase = true)
            }
        if (enabledSources.isEmpty()) {
            return@withContext FeedSyncSummary(0, 0, 0)
        }

        val now = System.currentTimeMillis()
        val knownUrls = articleDao.getAllCanonicalUrls().toMutableSet()
        val recentTitles = articleDao.getRecentNormalizedTitles(
            now - TimeUnit.HOURS.toMillis(72)
        ).toMutableList()

        var succeeded = 0
        var failed = 0
        var totalInserted = 0

        for (source in enabledSources) {
            // Collect a useful batch across publishers, rather than stopping after
            // only a handful of stories from the first few feeds.
            if (totalInserted >= TARGET_NEW_ARTICLES_PER_SYNC) break
            try {
                val xml = fetchFeedXml(source.feedUrl)
                val parsedItems = RssFeedParser.parse(xml, now)
                // Filter already-imported URLs before applying the per-feed limit.
                // Otherwise the newest five can all be known stories and older unseen
                // articles in the same RSS response are never reached.
                val candidateItems = parsedItems
                    .filterNot { it.canonicalUrl in knownUrls }
                    .take(MAX_ARTICLES_PER_FEED)
                // Validate at least one current article even when the feed contains no new URLs,
                // so a source that has become unreadable is still removed.
                val validationItems = candidateItems.ifEmpty { parsedItems.take(1) }

                // Only store stories whose complete article body Oddly can actually extract.
                // This prevents headline-only, preview-only and blocked publisher pages entering Discover.
                val readableValidationItems = coroutineScope {
                    validationItems.map { item ->
                        async(Dispatchers.IO) {
                            runCatching {
                                item to articleReaderRepository.fetchArticleText(item.url)
                            }.getOrNull()
                        }
                    }.awaitAll().filterNotNull()
                }

                if (validationItems.isNotEmpty() && readableValidationItems.isEmpty()) {
                    feedSourceDao.setEnabled(source.id, false)
                    feedSourceDao.updateFetchStatus(
                        sourceId = source.id,
                        fetchedAt = now,
                        status = "UNREADABLE",
                        error = "Disabled: Oddly could not extract full article text from recent stories.",
                        articleCount = parsedItems.size
                    )
                    failed++
                    continue
                }

                val readableItems = if (candidateItems.isEmpty()) {
                    emptyList()
                } else {
                    readableValidationItems
                }
                val newEntities = mutableListOf<ArticleEntity>()

                for ((item, fullArticleText) in readableItems) {
                    if (!knownUrls.add(item.canonicalUrl)) continue
                    val isDupTitle = recentTitles.any { existing ->
                        RssFeedParser.isNearDuplicateTitle(existing, item.normalizedTitle)
                    }
                    if (isDupTitle) continue
                    recentTitles.add(item.normalizedTitle)

                    newEntities.add(
                        ArticleEntity(
                            id = RssFeedParser.deterministicId(item.canonicalUrl),
                            url = item.url,
                            canonicalUrl = item.canonicalUrl,
                            title = item.title,
                            normalizedTitle = item.normalizedTitle,
                            description = fullArticleText.take(600).ifBlank { item.description },
                            imageUrl = item.imageUrl,
                            publisherId = source.id,
                            publisherName = source.publisher,
                            language = source.language,
                            publishedAtEpochMs = item.publishedAtEpochMs,
                            fetchedAtEpochMs = now,
                            // Feed names containing "science" or "ciencia" are
                            // deterministically assigned to Science before local AI analysis.
                            aiMainSubject = if (
                                source.name.contains("science", ignoreCase = true) ||
                                source.name.contains("ciencia", ignoreCase = true)
                            ) "Science" else null
                        )
                    )
                }

                if (newEntities.isNotEmpty()) {
                    articleDao.insertIgnore(newEntities)
                    totalInserted += newEntities.size
                }

                feedSourceDao.updateFetchStatus(
                    sourceId = source.id,
                    fetchedAt = now,
                    status = "OK",
                    error = null,
                    articleCount = parsedItems.size
                )
                succeeded++
            } catch (e: Exception) {
                feedSourceDao.updateFetchStatus(
                    sourceId = source.id,
                    fetchedAt = now,
                    status = "UNAVAILABLE",
                    error = e.message?.take(120) ?: "Feed unavailable",
                    articleCount = source.articleCount
                )
                failed++
            }
        }

        // Light housekeeping of old unbookmarked swiped items (>30 days)
        articleDao.pruneOldUnbookmarked(now - TimeUnit.DAYS.toMillis(30))
        preferences.update { it.copy(lastSyncEpochMs = now) }

        FeedSyncSummary(
            sourcesSucceeded = succeeded,
            sourcesFailed = failed,
            newArticlesAdded = totalInserted
        )
    }

    suspend fun validateAndAddCustomFeed(
        name: String,
        publisher: String,
        url: String,
        language: String
    ): Result<FeedSourceEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedUrl = url.trim()
            require(!trimmedUrl.contains("reddit.com", ignoreCase = true)) {
                "Reddit feeds are no longer supported"
            }
            require(trimmedUrl.startsWith("https://")) {
                "Feed URL must start with https://"
            }
            val xml = fetchFeedXml(trimmedUrl)
            val parsed = RssFeedParser.parse(xml)
            require(parsed.isNotEmpty()) {
                "No valid RSS or Atom items found at this URL"
            }
            val source = FeedSourceEntity(
                id = "custom_" + RssFeedParser.deterministicId(trimmedUrl).take(12),
                name = name.trim().ifBlank { publisher.trim() },
                publisher = publisher.trim().ifBlank { "Custom" },
                feedUrl = trimmedUrl,
                language = language.lowercase().ifBlank { "en" },
                categoryHint = "Custom Feed",
                enabled = true,
                isCustom = true,
                lastFetchedEpochMs = System.currentTimeMillis(),
                lastStatus = "OK",
                lastError = null,
                articleCount = parsed.size
            )
            feedSourceDao.upsert(source)
            source
        }
    }

    private fun fetchFeedXml(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "OddlyAndroid/1.0 (+https://github.com/granvia536/oddly)")
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            return response.body?.string() ?: throw IllegalStateException("Empty response body")
        }
    }
}
