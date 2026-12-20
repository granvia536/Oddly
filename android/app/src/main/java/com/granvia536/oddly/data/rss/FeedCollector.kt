package com.granvia536.oddly.data.rss

import android.content.Context
import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceDao
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class FeedSyncSummary(
    val sourcesSucceeded: Int,
    val sourcesFailed: Int,
    val newArticlesAdded: Int
)

private data class FeedSnapshot(
    val source: FeedSourceEntity,
    val items: List<ParsedRssItem>,
    val rawItemCount: Int = items.size,
    val error: String? = null
)

private data class FeedCandidate(
    val source: FeedSourceEntity,
    val item: ParsedRssItem
)

class FeedCollector(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val articleDao: ArticleDao,
    private val feedSourceDao: FeedSourceDao,
    private val preferences: AppPreferences,
    private val monitor: DeveloperMonitor
) {
    private val feedCacheDirectory = File(context.applicationContext.cacheDir, "rss_feed_cache").apply { mkdirs() }
    private val feedCachePreferences = context.applicationContext.getSharedPreferences(
        "oddly_rss_http_cache",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val MAX_ARTICLES_PER_FEED_PER_SYNC = 20
        private const val MAX_STORED_ARTICLES_PER_FEED = 20
        private const val ARTICLES_PER_INSERT_BATCH = 8
        private const val FIRST_WAVE_PER_SOURCE = 5
    }

    suspend fun ensureDefaultSourcesSeeded() = withContext(Dispatchers.IO) {
        feedSourceDao.insertIgnore(DefaultSources.all)
        feedSourceDao.deleteRemovedDefaultSources(
            listOf(
                "padi_blog", "reefs_com", "barcelona_ajuntament", "barcelona_navigator",
                "efe_english", "shbarcelona", "the_gadgeteer", "xiaomi_corporation", "xiaomi_time",
                "aquarium_coop", "skinnytaste", "cnet", "cracked"
            )
        )
        if (!feedCachePreferences.getBoolean("strict_exclusions_v1_applied", false)) {
            articleDao.markAllForReanalysis()
            feedCachePreferences.edit().putBoolean("strict_exclusions_v1_applied", true).apply()
        }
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
        val knownTitles = recentTitles.toHashSet()
        // Each refresh can add up to twenty new stories per feed, up to twenty
        // stored stories per feed in total.
        val remainingBySource = enabledSources.associate { source ->
            source.id to (MAX_STORED_ARTICLES_PER_FEED - articleDao.countArticlesForSource(source.id))
                .coerceIn(0, MAX_ARTICLES_PER_FEED_PER_SYNC)
        }
        val targetNewArticles = remainingBySource.values.sum()
        val sourceById = enabledSources.associateBy { it.id }
        val pendingBySource = linkedMapOf<String, ArrayDeque<ParsedRssItem>>()
        val channel = Channel<FeedSnapshot>(Channel.UNLIMITED)
        var succeeded = 0
        var failed = 0
        var totalInserted = 0

        suspend fun insertCandidates(candidates: List<FeedCandidate>) {
            if (candidates.isEmpty() || totalInserted >= targetNewArticles) return
            val entities = mutableListOf<ArticleEntity>()
            val entityPublisherIds = mutableListOf<String>()

            for (candidate in candidates) {
                if (totalInserted + entities.size >= targetNewArticles) break
                val source = candidate.source
                val item = candidate.item
                if (!knownUrls.add(item.canonicalUrl)) {
                    monitor.duplicateArticlesSkipped(1)
                    monitor.publisherDuplicate(source.id, source.name, 1)
                    continue
                }

                if (!knownTitles.add(item.normalizedTitle)) {
                    monitor.duplicateArticlesSkipped(1)
                    monitor.publisherDuplicate(source.id, source.name, 1)
                    continue
                }
                val isDuplicateTitle = recentTitles.any { existing ->
                    RssFeedParser.isNearDuplicateTitle(existing, item.normalizedTitle)
                }
                if (isDuplicateTitle) {
                    monitor.duplicateArticlesSkipped(1)
                    monitor.publisherDuplicate(source.id, source.name, 1)
                    continue
                }
                recentTitles.add(item.normalizedTitle)

                entities += ArticleEntity(
                    id = RssFeedParser.deterministicId(item.canonicalUrl),
                    url = item.url,
                    canonicalUrl = item.canonicalUrl,
                    title = item.title,
                    normalizedTitle = item.normalizedTitle,
                    description = item.description.ifBlank { item.title }.take(600),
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
                entityPublisherIds += source.id
            }

            if (entities.isNotEmpty()) {
                val insertedIds = articleDao.insertIgnore(entities)
                val insertedByPublisher = mutableMapOf<String, Int>()
                var insertDuplicates = 0
                insertedIds.forEachIndexed { index, rowId ->
                    val sourceId = entityPublisherIds[index]
                    if (rowId != -1L) {
                        insertedByPublisher[sourceId] = (insertedByPublisher[sourceId] ?: 0) + 1
                    } else {
                        insertDuplicates++
                        val sourceName = sourceById[sourceId]?.name ?: sourceId
                        monitor.publisherDuplicate(sourceId, sourceName, 1)
                    }
                }
                val actuallyInserted = insertedByPublisher.values.sum()
                monitor.duplicateArticlesSkipped(insertDuplicates)
                insertedByPublisher.forEach { (sourceId, count) ->
                    val sourceName = sourceById[sourceId]?.name ?: sourceId
                    monitor.publisherAdded(sourceId, sourceName, count)
                }
                totalInserted += actuallyInserted
                if (actuallyInserted > 0) {
                    monitor.articleAdded(actuallyInserted)
                    onArticlesInserted(actuallyInserted)
                }
            }
        }

        suspend fun takeFairRound(): List<FeedCandidate> {
            val round = mutableListOf<FeedCandidate>()
            for ((sourceId, queue) in pendingBySource) {
                if (queue.isNotEmpty()) {
                    val item = queue.removeFirst()
                    sourceById[sourceId]?.let { round += FeedCandidate(it, item) }
                }
            }
            return round
        }

        // Each publisher downloads independently. The first completed feed is inserted
        // immediately, so curation can start without waiting for the slowest publisher.
        val fetchJob = launch {
            enabledSources.map { source ->
                launch(Dispatchers.IO) {
                    val startedAt = System.currentTimeMillis()
                    monitor.start("Publisher fetch", source.name)
                    monitor.publisherFetchStarted(source.id, source.name)
                    monitor.publisher(source.name, "Downloading")
                    val snapshot = runCatching {
                        val xml = fetchFeedXml(source.feedUrl, source.id)
                        val parsedItems = RssFeedParser.parse(xml, now)
                        val rawItemCount = Regex("(?i)<(?:item|entry)\\b").findAll(xml).count()
                        FeedSnapshot(source, parsedItems, rawItemCount = rawItemCount)
                    }.getOrElse { error ->
                        FeedSnapshot(
                            source = source,
                            items = emptyList(),
                            rawItemCount = 0,
                            error = error.message?.take(120) ?: "Feed unavailable"
                        )
                    }
                    val elapsed = System.currentTimeMillis() - startedAt
                    monitor.finish(
                        "Publisher fetch",
                        success = snapshot.error == null,
                        durationMs = elapsed,
                        detail = source.name,
                        error = snapshot.error.orEmpty()
                    )
                    val invalidEntries = (snapshot.rawItemCount - snapshot.items.size).coerceAtLeast(0)
                    val publisherImageCount = snapshot.items.count { !it.imageUrl.isNullOrBlank() }
                    if (snapshot.error == null) {
                        monitor.recordFeedItems(
                            received = snapshot.items.size,
                            invalid = invalidEntries,
                            publisherImages = publisherImageCount
                        )
                    }
                    monitor.publisherFetchResult(
                        sourceId = source.id,
                        name = source.name,
                        rawEntries = snapshot.rawItemCount,
                        pulled = snapshot.items.size,
                        invalid = invalidEntries,
                        publisherImages = publisherImageCount,
                        success = snapshot.error == null,
                        error = snapshot.error.orEmpty(),
                        durationMs = elapsed
                    )
                    monitor.publisher(
                        source.name,
                        if (snapshot.error == null) "OK — ${snapshot.items.size} feed items, ${elapsed}ms"
                        else "FAILED — ${snapshot.error} (${elapsed}ms)"
                    )
                    channel.send(snapshot)
                }
            }.joinAll()
            channel.close()
        }

        try {
            for (snapshot in channel) {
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

                feedSourceDao.updateFetchStatus(
                    sourceId = source.id,
                    fetchedAt = now,
                    status = "OK",
                    error = null,
                    articleCount = snapshot.items.size
                )
                succeeded++

                // Fetch up to twenty new stories for this feed while its stored total
                // remains below twenty.
                val urlFreshItems = snapshot.items.filterNot { it.canonicalUrl in knownUrls }
                val knownUrlDuplicates = snapshot.items.size - urlFreshItems.size
                monitor.duplicateArticlesSkipped(knownUrlDuplicates)
                monitor.publisherDuplicate(source.id, source.name, knownUrlDuplicates)
                val sourceAllowance = remainingBySource[source.id] ?: 0
                val freshItems = urlFreshItems.take(sourceAllowance)
                monitor.publisherCapSkipped(
                    source.id,
                    source.name,
                    (urlFreshItems.size - freshItems.size).coerceAtLeast(0)
                )
                pendingBySource[source.id] = ArrayDeque(freshItems)

                val firstWave = buildList {
                    repeat(FIRST_WAVE_PER_SOURCE) {
                        if (totalInserted < targetNewArticles) {
                            addAll(takeFairRound())
                        }
                    }
                }
                insertCandidates(firstWave)
            }

            // Drain remaining candidates in balanced publisher rounds, respecting
            // each feed's individual allowance and twenty-story storage ceiling.
            while (totalInserted < targetNewArticles) {
                val round = takeFairRound()
                if (round.isEmpty()) break
                insertCandidates(round.chunked(ARTICLES_PER_INSERT_BATCH).flatten())
            }
        } finally {
            fetchJob.join()
        }

        articleDao.pruneOldUnbookmarked(now - TimeUnit.DAYS.toMillis(30))
        enabledSources.forEach { source ->
            monitor.publisherStored(
                source.id,
                source.name,
                articleDao.countArticlesForSource(source.id)
            )
        }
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
            val parsed = RssFeedParser.parse(fetchFeedXml(trimmedUrl))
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

    private fun fetchFeedXml(url: String, cacheKey: String = url): String {
        val safeKey = RssFeedParser.deterministicId(cacheKey)
        val cachedFile = File(feedCacheDirectory, "$safeKey.xml")
        val etagKey = "etag_$safeKey"
        val modifiedKey = "modified_$safeKey"

        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "OddlyAndroid/1.0 (+https://github.com/granvia536/oddly)")
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
        if (cachedFile.isFile) {
            feedCachePreferences.getString(etagKey, null)?.let {
                requestBuilder.header("If-None-Match", it)
            }
            feedCachePreferences.getString(modifiedKey, null)?.let {
                requestBuilder.header("If-Modified-Since", it)
            }
        }

        val request = requestBuilder.build()
        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 304 && cachedFile.isFile) {
                return cachedFile.readText(Charsets.UTF_8)
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val xml = response.body?.string()
                ?: throw IllegalStateException("Empty response body")
            val tempFile = File(feedCacheDirectory, "$safeKey.tmp")
            tempFile.writeText(xml, Charsets.UTF_8)
            if (!tempFile.renameTo(cachedFile)) {
                cachedFile.writeText(xml, Charsets.UTF_8)
                tempFile.delete()
            }
            feedCachePreferences.edit()
                .putString(etagKey, response.header("ETag"))
                .putString(modifiedKey, response.header("Last-Modified"))
                .apply()
            return xml
        }
    }
}
