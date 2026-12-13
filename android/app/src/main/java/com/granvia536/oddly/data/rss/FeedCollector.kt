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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class FeedSyncSummary(
    val sourcesSucceeded: Int,
    val sourcesFailed: Int,
    val newArticlesAdded: Int
)

private data class FeedSnapshot(
    val source: FeedSourceEntity,
    val items: List<ParsedRssItem>,
    val error: String? = null
)

class FeedCollector(
    private val okHttpClient: OkHttpClient,
    private val articleDao: ArticleDao,
    private val feedSourceDao: FeedSourceDao,
    private val preferences: AppPreferences,
    private val articleReaderRepository: ArticleReaderRepository
) {
    companion object {
        private const val MAX_ARTICLES_PER_FEED = 2
        private const val TARGET_NEW_ARTICLES_PER_SYNC = 15
        private const val MAX_CONCURRENT_ARTICLE_DOWNLOADS = 8
    }

    suspend fun ensureDefaultSourcesSeeded() = withContext(Dispatchers.IO) {
        feedSourceDao.insertIgnore(DefaultSources.all)
    }

    suspend fun syncAllEnabledFeeds(
        onArticlesInserted: suspend (Int) -> Unit = {}
    ): FeedSyncSummary = withContext(Dispatchers.IO) {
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

        // Download and parse all publisher feeds together instead of waiting for each
        // publisher's network request to finish before starting the next one.
        val snapshots = coroutineScope {
            enabledSources.map { source ->
                async(Dispatchers.IO) {
                    runCatching {
                        FeedSnapshot(source, RssFeedParser.parse(fetchFeedXml(source.feedUrl), now))
                    }.getOrElse { error ->
                        FeedSnapshot(
                            source = source,
                            items = emptyList(),
                            error = error.message?.take(120) ?: "Feed unavailable"
                        )
                    }
                }
            }.awaitAll()
        }

        // Do not re-open old articles merely to test a publisher. Only genuinely new
        // URLs are checked, with at most two article pages initially requested per feed.
        val candidatesBySource = snapshots.associate { snapshot ->
            snapshot.source.id to snapshot.items
                .filterNot { it.canonicalUrl in knownUrls }
                .take(MAX_ARTICLES_PER_FEED)
        }
        val allCandidates = snapshots.flatMap { snapshot ->
            candidatesBySource[snapshot.source.id].orEmpty()
        }.distinctBy { it.canonicalUrl }

        // Full article pages are fetched concurrently across publishers, with a cap
        // to avoid overwhelming the phone or publishers' websites.
        val pageSemaphore = Semaphore(MAX_CONCURRENT_ARTICLE_DOWNLOADS)
        val readableByUrl = coroutineScope {
            allCandidates.map { item ->
                async(Dispatchers.IO) {
                    pageSemaphore.withPermit {
                        runCatching {
                            item.canonicalUrl to articleReaderRepository.fetchArticleText(item.url)
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }

        var succeeded = 0
        var failed = 0
        var totalInserted = 0

        for (snapshot in snapshots) {
            val source = snapshot.source
            if (snapshot.error != null) {
                feedSourceDao.updateFetchStatus(
                    sourceId = source.id,
                    fetchedAt = now,
                    status = "UNAVAILABLE",
                    error = snapshot.error,
                    articleCount = source.articleCount
                )
                failed++
                continue
            }

            val candidates = candidatesBySource[source.id].orEmpty()
            val readableItems = candidates.mapNotNull { item ->
                readableByUrl[item.canonicalUrl]?.let { text -> item to text }
            }

            if (candidates.isNotEmpty() && readableItems.isEmpty()) {
                feedSourceDao.setEnabled(source.id, false)
                feedSourceDao.updateFetchStatus(
                    sourceId = source.id,
                    fetchedAt = now,
                    status = "UNREADABLE",
                    error = "Disabled: Oddly could not extract full article text from recent stories.",
                    articleCount = snapshot.items.size
                )
                failed++
                continue
            }

            val newEntities = mutableListOf<ArticleEntity>()
            for ((item, fullArticleText) in readableItems) {
                if (totalInserted + newEntities.size >= TARGET_NEW_ARTICLES_PER_SYNC) break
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
                // Start local AI curation as soon as a publisher contributes articles,
                // rather than waiting for every publisher to finish.
                onArticlesInserted(newEntities.size)
            }

            feedSourceDao.updateFetchStatus(
                sourceId = source.id,
                fetchedAt = now,
                status = "OK",
                error = null,
                articleCount = snapshot.items.size
            )
            succeeded++
        }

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
