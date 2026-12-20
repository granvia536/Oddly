package com.granvia536.oddly.data.debug

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeveloperStage(
    val name: String,
    val started: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val active: Int = 0,
    val lastDurationMs: Long = 0,
    val averageDurationMs: Long = 0,
    val currentDetail: String = "",
    val lastError: String = "",
    val activeSinceMs: Long = 0
)

data class PublisherSessionStats(
    val name: String,
    val raw: Int = 0,
    val pulled: Int = 0,
    val inserted: Int = 0,
    val duplicates: Int = 0,
    val capSkipped: Int = 0,
    val invalid: Int = 0,
    val imageUrls: Int = 0
)

data class DeveloperSnapshot(
    val stages: List<DeveloperStage> = emptyList(),
    val publishers: Map<String, String> = emptyMap(),
    val publisherStats: Map<String, PublisherSessionStats> = emptyMap(),
    val articlesAdded: Int = 0,
    val gemmaProcessed: Int = 0,
    val imagesDownloaded: Int = 0,
    val feedItemsReceived: Int = 0,
    val duplicateArticlesSkipped: Int = 0,
    val invalidFeedEntries: Int = 0,
    val publisherImagesFound: Int = 0,
    val pendingAi: Int = 0,
    val pendingImages: Int = 0,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

class DeveloperMonitor {
    private val lock = Any()
    private val stageMap = linkedMapOf<String, DeveloperStage>()
    private val publisherMap = linkedMapOf<String, String>()
    private val publisherStatsMap = linkedMapOf<String, PublisherSessionStats>()
    private var articlesAdded = 0
    private var gemmaProcessed = 0
    private var imagesDownloaded = 0
    private var feedItemsReceived = 0
    private var duplicateArticlesSkipped = 0
    private var invalidFeedEntries = 0
    private var publisherImagesFound = 0
    private var pendingAi = 0
    private var pendingImages = 0
    private val _snapshot = MutableStateFlow(DeveloperSnapshot())
    val snapshot: StateFlow<DeveloperSnapshot> = _snapshot.asStateFlow()

    fun start(name: String, detail: String = "") {
        synchronized(lock) {
            val old = stageMap[name] ?: DeveloperStage(name)
            stageMap[name] = old.copy(
                started = old.started + 1,
                active = old.active + 1,
                currentDetail = detail,
                activeSinceMs = if (old.active == 0) System.currentTimeMillis() else old.activeSinceMs
            )
            publish()
        }
    }

    fun finish(name: String, success: Boolean, durationMs: Long, detail: String = "", error: String = "") {
        synchronized(lock) {
            val old = stageMap[name] ?: DeveloperStage(name)
            val completed = old.completed + if (success) 1 else 0
            val failed = old.failed + if (success) 0 else 1
            val samples = completed + failed
            stageMap[name] = old.copy(
                completed = completed,
                failed = failed,
                active = (old.active - 1).coerceAtLeast(0),
                lastDurationMs = durationMs,
                averageDurationMs = if (samples > 0) ((old.averageDurationMs * (samples - 1) + durationMs) / samples) else durationMs,
                currentDetail = if (old.active <= 1) detail else old.currentDetail,
                lastError = error,
                activeSinceMs = if (old.active <= 1) 0 else old.activeSinceMs
            )
            publish()
        }
    }

    fun publisher(name: String, status: String) {
        synchronized(lock) {
            publisherMap[name] = status
            publish()
        }
    }

    fun recordPublisherFetch(name: String, raw: Int, pulled: Int, invalid: Int, imageUrls: Int) {
        synchronized(lock) {
            val old = publisherStatsMap[name] ?: PublisherSessionStats(name)
            publisherStatsMap[name] = old.copy(
                raw = old.raw + raw.coerceAtLeast(0),
                pulled = old.pulled + pulled.coerceAtLeast(0),
                invalid = old.invalid + invalid.coerceAtLeast(0),
                imageUrls = old.imageUrls + imageUrls.coerceAtLeast(0)
            )
            publish()
        }
    }

    fun publisherInserted(name: String, count: Int) {
        synchronized(lock) {
            val old = publisherStatsMap[name] ?: PublisherSessionStats(name)
            publisherStatsMap[name] = old.copy(inserted = old.inserted + count.coerceAtLeast(0))
            publish()
        }
    }

    fun publisherDuplicates(name: String, count: Int) {
        synchronized(lock) {
            val old = publisherStatsMap[name] ?: PublisherSessionStats(name)
            publisherStatsMap[name] = old.copy(duplicates = old.duplicates + count.coerceAtLeast(0))
            publish()
        }
    }

    fun publisherCapSkipped(name: String, count: Int) {
        synchronized(lock) {
            val old = publisherStatsMap[name] ?: PublisherSessionStats(name)
            publisherStatsMap[name] = old.copy(capSkipped = old.capSkipped + count.coerceAtLeast(0))
            publish()
        }
    }

    fun articleAdded(count: Int) {
        synchronized(lock) { articlesAdded += count; publish() }
    }

    fun gemmaProcessed(count: Int = 1) {
        synchronized(lock) { gemmaProcessed += count; publish() }
    }

    fun imageDownloaded() {
        synchronized(lock) { imagesDownloaded++; publish() }
    }

    fun recordFeedItems(received: Int, invalid: Int, publisherImages: Int) {
        synchronized(lock) {
            feedItemsReceived += received.coerceAtLeast(0)
            invalidFeedEntries += invalid.coerceAtLeast(0)
            publisherImagesFound += publisherImages.coerceAtLeast(0)
            publish()
        }
    }

    fun duplicateArticlesSkipped(count: Int) {
        synchronized(lock) { duplicateArticlesSkipped += count.coerceAtLeast(0); publish() }
    }

    fun updateQueues(ai: Int, images: Int) {
        synchronized(lock) {
            pendingAi = ai.coerceAtLeast(0)
            pendingImages = images.coerceAtLeast(0)
            publish()
        }
    }

    fun reset() {
        synchronized(lock) {
            stageMap.clear()
            publisherMap.clear()
            publisherStatsMap.clear()
            articlesAdded = 0
            gemmaProcessed = 0
            imagesDownloaded = 0
            feedItemsReceived = 0
            duplicateArticlesSkipped = 0
            invalidFeedEntries = 0
            publisherImagesFound = 0
            pendingAi = 0
            pendingImages = 0
            publish()
        }
    }

    fun report(): String = synchronized(lock) {
        buildString {
            appendLine("ODDLY DEVELOPER REPORT")
            appendLine("Articles added: $articlesAdded")
            appendLine("Gemma articles processed: $gemmaProcessed")
            appendLine("Publisher image URLs found: $publisherImagesFound")
            appendLine("Images downloaded locally: $imagesDownloaded")
            appendLine("Feed items received: $feedItemsReceived")
            appendLine("Duplicate articles skipped: $duplicateArticlesSkipped")
            appendLine("Invalid feed entries skipped: $invalidFeedEntries")
            appendLine("Pending curation: $pendingAi")
            appendLine("Pending images: $pendingImages")
            stageMap.values.forEach {
                appendLine("${it.name}: started=${it.started}, completed=${it.completed}, failed=${it.failed}, active=${it.active}, avgMs=${it.averageDurationMs}, lastMs=${it.lastDurationMs}, detail=${it.currentDetail}, error=${it.lastError}")
            }
            appendLine("PUBLISHERS — SESSION TOTALS")
            publisherStatsMap.values.sortedBy { it.name.lowercase() }.forEach {
                appendLine("${it.name}: raw=${it.raw}, pulled=${it.pulled}, inserted=${it.inserted}, duplicates=${it.duplicates}, capSkipped=${it.capSkipped}, invalid=${it.invalid}, imageUrls=${it.imageUrls}")
            }
            appendLine("Publisher fetch status:")
            publisherMap.forEach { (name, status) -> appendLine("$name: $status") }
        }
    }

    private fun publish() {
        _snapshot.value = DeveloperSnapshot(
            stages = stageMap.values.toList(),
            publishers = publisherMap.toMap(),
            publisherStats = publisherStatsMap.toMap(),
            articlesAdded = articlesAdded,
            gemmaProcessed = gemmaProcessed,
            imagesDownloaded = imagesDownloaded,
            feedItemsReceived = feedItemsReceived,
            duplicateArticlesSkipped = duplicateArticlesSkipped,
            invalidFeedEntries = invalidFeedEntries,
            publisherImagesFound = publisherImagesFound,
            pendingAi = pendingAi,
            pendingImages = pendingImages
        )
    }
}
