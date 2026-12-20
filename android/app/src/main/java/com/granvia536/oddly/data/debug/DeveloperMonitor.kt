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

data class DeveloperEvent(
    val timeMs: Long,
    val category: String,
    val detail: String,
    val error: String = ""
)

data class DeveloperPublisherStats(
    val sourceId: String,
    val name: String,
    val rawEntries: Int = 0,
    val pulled: Int = 0,
    val inserted: Int = 0,
    val duplicates: Int = 0,
    val capSkipped: Int = 0,
    val invalid: Int = 0,
    val publisherImages: Int = 0,
    val stored: Int = 0,
    val status: String = "Not fetched",
    val lastError: String = "",
    val lastFetchMs: Long = 0,
    val lastDurationMs: Long = 0
)

data class DeveloperSnapshot(
    val stages: List<DeveloperStage> = emptyList(),
    val events: List<DeveloperEvent> = emptyList(),
    val publishers: Map<String, String> = emptyMap(),
    val publisherStats: Map<String, DeveloperPublisherStats> = emptyMap(),
    val articlesAdded: Int = 0,
    val gemmaProcessed: Int = 0,
    val imagesDownloaded: Int = 0,
    val feedItemsReceived: Int = 0,
    val duplicateArticlesSkipped: Int = 0,
    val invalidFeedEntries: Int = 0,
    val publisherImagesFound: Int = 0,
    val pendingAi: Int = 0,
    val pendingImages: Int = 0,
    val discoverCandidates: Int = 0,
    val discoverImageVerified: Int = 0,
    val discoverVisible: Int = 0,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

class DeveloperMonitor {
    private val lock = Any()
    private val stageMap = linkedMapOf<String, DeveloperStage>()
    private val publisherMap = linkedMapOf<String, String>()
    private val publisherStatsMap = linkedMapOf<String, DeveloperPublisherStats>()
    private val eventList = ArrayDeque<DeveloperEvent>()
    private var articlesAdded = 0
    private var gemmaProcessed = 0
    private var imagesDownloaded = 0
    private var feedItemsReceived = 0
    private var duplicateArticlesSkipped = 0
    private var invalidFeedEntries = 0
    private var publisherImagesFound = 0
    private var pendingAi = 0
    private var pendingImages = 0
    private var discoverCandidates = 0
    private var discoverImageVerified = 0
    private var discoverVisible = 0
    private val _snapshot = MutableStateFlow(DeveloperSnapshot())
    val snapshot: StateFlow<DeveloperSnapshot> = _snapshot.asStateFlow()

    fun event(category: String, detail: String, error: String = "") {
        synchronized(lock) {
            eventList.addFirst(DeveloperEvent(System.currentTimeMillis(), category, detail.take(240), error.take(300)))
            while (eventList.size > 40) eventList.removeLast()
            publish()
        }
    }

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
            if (!success || error.isNotBlank()) {
                eventList.addFirst(DeveloperEvent(System.currentTimeMillis(), name, detail.ifBlank { "Operation failed" }, error))
                while (eventList.size > 40) eventList.removeLast()
            }
            publish()
        }
    }

    fun publisher(name: String, status: String) {
        synchronized(lock) { publisherMap[name] = status; publish() }
    }

    fun publisherFetchStarted(sourceId: String, name: String) {
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(name = name, status = "FETCHING", lastError = "")
            publish()
        }
    }

    fun publisherFetchResult(
        sourceId: String,
        name: String,
        rawEntries: Int,
        pulled: Int,
        invalid: Int,
        publisherImages: Int,
        success: Boolean,
        error: String,
        durationMs: Long
    ) {
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(
                name = name,
                rawEntries = old.rawEntries + rawEntries.coerceAtLeast(0),
                pulled = old.pulled + pulled.coerceAtLeast(0),
                invalid = old.invalid + invalid.coerceAtLeast(0),
                publisherImages = old.publisherImages + publisherImages.coerceAtLeast(0),
                status = if (success) "OK" else "FAILED",
                lastError = error.take(300),
                lastFetchMs = System.currentTimeMillis(),
                lastDurationMs = durationMs.coerceAtLeast(0)
            )
            publish()
        }
    }

    fun publisherAdded(sourceId: String, name: String, count: Int) {
        if (count <= 0) return
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(name = name, inserted = old.inserted + count)
            publish()
        }
    }

    fun publisherDuplicate(sourceId: String, name: String, count: Int = 1) {
        if (count <= 0) return
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(name = name, duplicates = old.duplicates + count)
            publish()
        }
    }

    fun publisherCapSkipped(sourceId: String, name: String, count: Int) {
        if (count <= 0) return
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(name = name, capSkipped = old.capSkipped + count)
            publish()
        }
    }

    fun publisherStored(sourceId: String, name: String, count: Int) {
        synchronized(lock) {
            val old = publisherStatsMap[sourceId] ?: DeveloperPublisherStats(sourceId, name)
            publisherStatsMap[sourceId] = old.copy(name = name, stored = count.coerceAtLeast(0))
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

    fun updateDiscoverCounts(candidates: Int, imageVerified: Int, visible: Int) {
        synchronized(lock) {
            discoverCandidates = candidates.coerceAtLeast(0)
            discoverImageVerified = imageVerified.coerceAtLeast(0)
            discoverVisible = visible.coerceAtLeast(0)
            publish()
        }
    }

    fun updateDiscoverVisible(visible: Int) {
        synchronized(lock) {
            discoverVisible = visible.coerceAtLeast(0)
            publish()
        }
    }

    fun reset() {
        synchronized(lock) {
            stageMap.clear()
            publisherMap.clear()
            val storedPublisherStats = publisherStatsMap.values.map { publisher ->
                publisher.copy(
                    rawEntries = 0,
                    pulled = 0,
                    inserted = 0,
                    duplicates = 0,
                    capSkipped = 0,
                    invalid = 0,
                    publisherImages = 0
                )
            }
            publisherStatsMap.clear()
            storedPublisherStats.forEach { publisherStatsMap[it.sourceId] = it }
            eventList.clear()
            articlesAdded = 0
            gemmaProcessed = 0
            imagesDownloaded = 0
            feedItemsReceived = 0
            duplicateArticlesSkipped = 0
            invalidFeedEntries = 0
            publisherImagesFound = 0
            pendingAi = 0
            pendingImages = 0
            discoverCandidates = 0
            discoverImageVerified = 0
            discoverVisible = 0
            publish()
        }
    }

    fun report(): String = synchronized(lock) {
        buildString {
            appendLine("ODDLY PIPELINE DIAGNOSTICS")
            appendLine("RSS items received: $feedItemsReceived")
            appendLine("New articles added: $articlesAdded")
            appendLine("Duplicate articles skipped: $duplicateArticlesSkipped")
            appendLine("Invalid RSS entries: $invalidFeedEntries")
            appendLine("Publisher RSS images found: $publisherImagesFound")
            appendLine("Gemma keyword extractions completed: $gemmaProcessed")
            appendLine("Pending keyword extraction: $pendingAi")
            appendLine("Images downloaded: $imagesDownloaded")
            appendLine("Images pending: $pendingImages")
            appendLine("Discover candidates: $discoverCandidates")
            appendLine("Discover images verified: $discoverImageVerified")
            appendLine("Discover visible after filters: $discoverVisible")
            appendLine()
            appendLine("PUBLISHERS (session totals)")
            publisherStatsMap.values.sortedBy { it.name.lowercase() }.forEach { p ->
                appendLine(p.name + " [" + p.sourceId + "]: raw=" + p.rawEntries + ", pulled=" + p.pulled + ", inserted=" + p.inserted + ", duplicates=" + p.duplicates + ", capSkipped=" + p.capSkipped + ", invalid=" + p.invalid + ", images=" + p.publisherImages + ", stored=" + p.stored + "/20, status=" + p.status + ", lastError=" + p.lastError + ", lastFetchMs=" + p.lastFetchMs + ", durationMs=" + p.lastDurationMs)
            }
            publisherMap.forEach { (name, status) -> appendLine("$name: $status") }
            appendLine()
            appendLine("PROCESSING STAGES")
            stageMap.values.forEach { stage ->
                appendLine("${stage.name}: started=${stage.started}, completed=${stage.completed}, failed=${stage.failed}, active=${stage.active}, avgMs=${stage.averageDurationMs}, lastMs=${stage.lastDurationMs}, detail=${stage.currentDetail}, error=${stage.lastError}")
            }
            appendLine()
            appendLine("RECENT EVENTS")
            eventList.forEach { appendLine("${it.category}: ${it.detail}${if (it.error.isNotBlank()) " | ERROR: ${it.error}" else ""}") }
        }
    }

    private fun publish() {
        _snapshot.value = DeveloperSnapshot(
            stages = stageMap.values.toList(),
            events = eventList.toList(),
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
            pendingImages = pendingImages,
            discoverCandidates = discoverCandidates,
            discoverImageVerified = discoverImageVerified,
            discoverVisible = discoverVisible
        )
    }
}
