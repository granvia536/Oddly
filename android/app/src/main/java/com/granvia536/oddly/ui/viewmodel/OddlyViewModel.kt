package com.granvia536.oddly.ui.viewmodel

import android.app.Application
import android.content.ContentValues
import android.content.ContentUris
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.granvia536.oddly.OddlyApplication
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.AnalysisProgress
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.ai.SelfTestResult
import com.granvia536.oddly.data.debug.DeveloperSnapshot
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.db.PublisherArticleCounts
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.LanguageFilter
import com.granvia536.oddly.data.prefs.OddlySettings
import com.granvia536.oddly.data.prefs.LocalTasteBackup
import com.granvia536.oddly.data.prefs.ThemeMode
import com.granvia536.oddly.data.rss.FeedSyncSummary
import com.granvia536.oddly.data.rss.FeedSyncWorker
import com.granvia536.oddly.data.rss.OfflineArticleDownloadWorker
import com.granvia536.oddly.domain.learning.RankedArticle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import org.json.JSONArray

data class DiscoverStats(
    val pendingAiCount: Int = 0,
    val analyzedCount: Int = 0,
    val excludedCount: Int = 0,
    val totalSwipeCount: Int = 0
)

class OddlyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OddlyApplication
    private val container = app.container

    private val strictBackupMutex = Mutex()

    private val articleDao = container.database.articleDao()
    private val swipeHistoryDao = container.database.swipeHistoryDao()
    private val preferenceWeightDao = container.database.preferenceWeightDao()
    private val feedSourceDao = container.database.feedSourceDao()
    private val localTasteBackup = LocalTasteBackup(
        application,
        articleDao,
        swipeHistoryDao,
        preferenceWeightDao
    )

    val settings: StateFlow<OddlySettings> = container.preferences.settings
    val modelDownloadState: StateFlow<ModelDownloadState> = container.modelDownloadManager.state
    val aiEngineStatus: StateFlow<AiEngineStatus> = container.aiEngineManager.status
    val analysisProgress: StateFlow<AnalysisProgress> = MutableStateFlow(AnalysisProgress())
    val developerSnapshot: StateFlow<DeveloperSnapshot> = container.developerMonitor.snapshot
    val gemmaNightStatus = container.gemmaKeywordStore.status

    fun resetDeveloperMonitor() = container.developerMonitor.reset()
    val publisherInventory: StateFlow<List<PublisherArticleCounts>> = articleDao.observePublisherArticleCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun developerReport(): String = buildString {
        append(container.developerMonitor.report())
        appendLine()
        appendLine("DATABASE INVENTORY BY PUBLISHER")
        appendLine("publisher | total | pending AI | approved | excluded | image refs | remote refs | missing refs | disliked | liked | saved | unseen | eligible before file verification | full text saved | preview only | text pending")
        publisherInventory.value.forEach { p ->
            appendLine("${p.publisherName} [${p.publisherId}] | ${p.total} | ${p.pendingAi} | ${p.approved} | ${p.excluded} | ${p.withImage} | ${p.remoteImage} | ${p.withoutImage} | ${p.disliked} | ${p.liked} | ${p.saved} | ${p.unseen} | ${p.eligibleBeforeImageVerification} | ${p.offlineTextDownloaded} | ${p.offlineTextSummaryOnly} | ${p.offlineTextPending}")
        }
    }

    /**
     * Exports every locally stored article that is not currently in Discover,
     * together with the curation or eligibility reason available on this phone.
     */
    @Suppress("NewApi")
    fun exportUnshownArticlesReport() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        error("Automatic Downloads export requires Android 10 or later.")
                    }
                    val articles = articleDao.getAllForDeveloperReport()
                    val visibleIds = discoverDeck.value.map { it.article.id }.toSet()
                    val enabledSourceIds = feedSources.value.filter { it.enabled }.map { it.id }.toSet()
                    val sourceNames = feedSources.value.associate { it.id to it.publisher }
                    val currentSettings = settings.value
                    val learnedBlocked = blockedLearnedKeywords.value
                    val strictBlocked = currentSettings.customBlockedKeywords
                        .split(",").map { it.trim() }.filter { it.isNotBlank() }
                    val gemmaBlocked = container.gemmaKeywordStore.blockedKeywords()
                    val unshown = articles.filterNot { it.id in visibleIds }

                    fun reason(article: ArticleEntity): String {
                        val keywords = article.keywords.map { it.trim().lowercase() }.filter { it.isNotBlank() }
                        val learnedMatches = keywords.filter { it in learnedBlocked }
                        val hasOtherMeaningfulKeyword = keywords.any {
                            it !in learnedBlocked && it.length > 3
                        }
                        return when {
                            article.aiExcluded -> article.aiExclusionReason
                                ?.takeIf { it.isNotBlank() } ?: "Excluded by content rules (reason not recorded)"
                            !article.aiProcessed -> "Awaiting rule-based curation"
                            article.publisherId !in enabledSourceIds -> "Publisher source is disabled"
                            article.isRead -> "Already marked as read"
                            article.swipeState == ArticleEntity.SWIPE_DISLIKED -> "Previously disliked"
                            currentSettings.languageFilter.code != "all" &&
                                !article.language.equals(currentSettings.languageFilter.code, ignoreCase = true) ->
                                "Language filter: ${currentSettings.languageFilter.code}"
                            article.imageUrl.isNullOrBlank() -> "No image available; Discover requires a local image"
                            article.imageUrl?.startsWith("http", ignoreCase = true) == true ->
                                "Image URL is remote; waiting for a verified local image"
                            learnedMatches.isNotEmpty() && !hasOtherMeaningfulKeyword ->
                                "Learned keyword restriction: ${learnedMatches.distinct().joinToString(", ")}"
                            else -> "Not in the current Discover selection (publisher balancing/ranking or display limit)"
                        }
                    }

                    val grouped = unshown.groupBy(::reason).toSortedMap()
                    val report = buildString {
                        appendLine("ODDLY — ARTICLES NOT CURRENTLY SHOWN IN DISCOVER")
                        appendLine("Generated: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())}")
                        appendLine("App version: ${com.granvia536.oddly.BuildConfig.VERSION_NAME}")
                        appendLine("Stored articles checked: ${articles.size}")
                        appendLine("Currently in Discover: ${visibleIds.size}")
                        appendLine("Stored articles not currently shown: ${unshown.size}")
                        appendLine()
                        appendLine("ACTIVE STRICT KEYWORDS")
                        if (strictBlocked.isEmpty()) appendLine("(none)") else strictBlocked.forEach { appendLine("- $it") }
                        appendLine()
                        appendLine("ACTIVE OVERNIGHT GEMMA KEYWORDS")
                        if (gemmaBlocked.isEmpty()) appendLine("(none)") else gemmaBlocked.sorted().forEach { appendLine("- $it") }
                        appendLine()
                        appendLine("ACTIVE LEARNED KEYWORDS")
                        if (learnedBlocked.isEmpty()) appendLine("(none)") else learnedBlocked.sorted().forEach { appendLine("- $it") }
                        appendLine()
                        appendLine("ARTICLES GROUPED BY REASON")
                        grouped.forEach { (why, rows) ->
                            appendLine()
                            appendLine("=== $why (${rows.size}) ===")
                            rows.forEach { article ->
                                appendLine("TITLE: ${article.title}")
                                appendLine("PUBLISHER: ${sourceNames[article.publisherId] ?: article.publisherName}")
                                appendLine("PUBLISHED: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(article.publishedAtEpochMs))}")
                                appendLine("KEYWORDS: ${article.keywordsCsv.ifBlank { "(not extracted)" }}")
                                appendLine("RECORDED EXCLUSION: ${article.aiExclusionReason ?: "(none)"}")
                                appendLine("URL: ${article.url}")
                                appendLine()
                            }
                        }
                        appendLine()
                        appendLine("LIMITATIONS")
                        appendLine("This report covers articles still stored in this phone's Oddly database. RSS entries discarded before storage (invalid entries, duplicates, and per-feed collection caps) cannot be listed individually because their article records were not retained.")
                        appendLine("An article may be absent from the current deck because it is excluded by a keyword, awaiting curation, lacks a verified local image, belongs to a disabled source, has been read/disliked, fails the language filter, or falls outside the current publisher/ranking selection.")
                    }

                    val fileName = "oddly-unshown-articles-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date())}.txt"
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Oddly/")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = app.contentResolver.insert(collection, values)
                        ?: error("Android could not create the report in Downloads/Oddly.")
                    try {
                        app.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(report)
                        } ?: error("Could not write the report file.")
                        app.contentResolver.update(uri, ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }, null, null)
                    } catch (error: Exception) {
                        app.contentResolver.delete(uri, null, null)
                        throw error
                    }
                    fileName to unshown.size
                }
            }
            result.onSuccess { (fileName, count) ->
                _snackbarMessages.tryEmit("Saved Downloads/Oddly/$fileName — $count stored articles not shown.")
            }.onFailure { error ->
                _snackbarMessages.tryEmit("Could not save unshown-articles report: ${error.message ?: "storage unavailable"}")
            }
        }
    }

    val feedSources: StateFlow<List<FeedSourceEntity>> = feedSourceDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedArticles: StateFlow<List<ArticleEntity>> = articleDao.observeSavedArticles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferenceWeights: StateFlow<List<PreferenceWeightEntity>> = preferenceWeightDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val swipeHistory: StateFlow<List<SwipeHistoryEntity>> = swipeHistoryDao.observeRecent(40)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Distinct rejected articles per keyword, limited to a rolling 60-day window.
    val learnedKeywordStrikes: StateFlow<Map<String, Int>> = swipeHistoryDao.observeRecent(10000)
        .map { entries ->
            val cutoff = System.currentTimeMillis() - 60L * 24L * 60L * 60L * 1000L
            entries.asSequence()
                .filter { it.action == ArticleEntity.SWIPE_DISLIKED && it.timestampEpochMs >= cutoff }
                .flatMap { entry -> entry.keywordsCsv.split(",").asSequence().map { it.trim().lowercase() to entry.articleId } }
                .filter { it.first.isNotBlank() }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, articleIds) -> articleIds.distinct().size }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val blockedLearnedKeywords: StateFlow<Set<String>> = combine(learnedKeywordStrikes, settings) { strikes, prefs ->
        val allowed = prefs.learnedAllowedKeywords.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        strikes.filter { (phrase, count) -> count >= 5 && phrase !in allowed }.keys
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleLearnedKeywordAllowed(keyword: String) {
        val normalized = keyword.trim().lowercase()
        container.preferences.update { current ->
            val allowed = current.learnedAllowedKeywords.split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            if (!allowed.add(normalized)) allowed.remove(normalized)
            current.copy(learnedAllowedKeywords = allowed.joinToString(","))
        }
    }

    val discoverStats: StateFlow<DiscoverStats> = combine(
        articleDao.observePendingAiCount(),
        articleDao.observeAnalyzedCount(),
        articleDao.observeExcludedCount(),
        swipeHistoryDao.observeTotalCount()
    ) { pending, analyzed, excluded, swipes ->
        DiscoverStats(
            pendingAiCount = pending,
            analyzedCount = analyzed,
            excludedCount = excluded,
            totalSwipeCount = swipes
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DiscoverStats())

    // A database URI is not proof that its image still exists. Validate every
    // candidate on IO before it can enter Discover; clear stale/corrupt references
    // so the normal image pipeline can retry them.
    private val verifiedDiscoverCandidates = articleDao.observeDiscoverCandidates(12000)
        .mapLatest { candidates ->
            withContext(Dispatchers.IO) {
                candidates.filter { article ->
                    val imageUrl = article.imageUrl
                    val imageFile = imageUrl
                        ?.takeIf { Uri.parse(it).scheme == "file" }
                        ?.let { Uri.parse(it).path }
                        ?.let(::File)
                    val isUsable = imageFile?.isFile == true &&
                        imageFile.length() > 0L &&
                        runCatching {
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(imageFile.absolutePath, options)
                            options.outWidth > 0 && options.outHeight > 0
                        }.getOrDefault(false)

                    if (!isUsable && !imageUrl.isNullOrBlank()) {
                        articleDao.clearInvalidLocalArticleImage(article.id, imageUrl)
                    }
                    isUsable
                }
            }
        }

    val discoverDeck: StateFlow<List<RankedArticle>> = combine(
        verifiedDiscoverCandidates,
        preferenceWeightDao.observeAll(),
        settings,
        feedSources,
        blockedLearnedKeywords
    ) { candidates, weights, prefs, sources, blockedKeywords ->
        // Take up to forty unseen, AI-approved stories from every enabled publisher.
        // Rank that balanced pool, then interleave publishers to prevent source blocks.
        val enabledSourceIds = sources.filter { it.enabled }.map { it.id }.toSet()
        val balancedCandidates = candidates
            .filter { article ->
                if (article.publisherId !in enabledSourceIds) return@filter false
                val keywords = article.keywords.map { it.trim().lowercase() }.filter { it.isNotBlank() }
                val matchingBlocked = keywords.any { it in blockedKeywords }
                // Do not discard mixed-subject stories when they also contain another topic.
                !matchingBlocked || keywords.any { it !in blockedKeywords && it.length > 3 }
            }
            .groupBy { it.publisherId }
            .values
            .flatMap { publisherArticles -> publisherArticles.take(50) }

        val ranked = container.preferenceEngine.rankCandidates(
            candidates = balancedCandidates,
            weights = weights,
            languageCode = prefs.languageFilter.code,
            explorationRate = prefs.explorationRate
        )

        val publisherQueues = ranked
            .groupBy { it.article.publisherId }
            .values
            .map { it.toMutableList() }
            .toMutableList()

        val mixed = mutableListOf<RankedArticle>()
        while (publisherQueues.isNotEmpty()) {
            val iterator = publisherQueues.iterator()
            while (iterator.hasNext()) {
                val queue = iterator.next()
                mixed += queue.removeAt(0)
                if (queue.isEmpty()) iterator.remove()
            }
        }
        mixed
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isSyncingFeeds = MutableStateFlow(false)
    val isSyncingFeeds: StateFlow<Boolean> = _isSyncingFeeds.asStateFlow()

    private val immediateWorkObserver = Observer<List<WorkInfo>> { workInfos ->
        _isSyncingFeeds.value = workInfos.orEmpty().any { workInfo ->
            workInfo.state == WorkInfo.State.ENQUEUED ||
                workInfo.state == WorkInfo.State.RUNNING ||
                workInfo.state == WorkInfo.State.BLOCKED
        }
    }

    init {
        viewModelScope.launch {
            app.awaitStartupRestore()
            restoreStrictContentExclusionsFromDownloads()
            container.feedCollector.ensureDefaultSourcesSeeded()
            OfflineArticleDownloadWorker.enqueue(app)
        }
        WorkManager.getInstance(app)
            .getWorkInfosForUniqueWorkLiveData("oddly_immediate_feed_sync")
            .observeForever(immediateWorkObserver)
    }

    override fun onCleared() {
        WorkManager.getInstance(app)
            .getWorkInfosForUniqueWorkLiveData("oddly_immediate_feed_sync")
            .removeObserver(immediateWorkObserver)
        super.onCleared()
    }

    private val _lastSyncSummary = MutableStateFlow<FeedSyncSummary?>(null)
    val lastSyncSummary: StateFlow<FeedSyncSummary?> = _lastSyncSummary.asStateFlow()

    private val _selfTestResult = MutableStateFlow<SelfTestResult?>(null)
    val selfTestResult: StateFlow<SelfTestResult?> = _selfTestResult.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    suspend fun loadArticleText(article: ArticleEntity): String {
        val current = articleDao.getById(article.id) ?: article
        current.offlineText?.takeIf { it.isNotBlank() }?.let { cached ->
            if (cached.contains("[[ODDLY_IMAGES_CHECKED]]")) return cached
        }
        val text = container.articleReaderRepository.fetchArticleText(current.url)
        articleDao.saveOfflineText(current.id, text, System.currentTimeMillis())
        return text
    }

    suspend fun retryArticleText(article: ArticleEntity): String {
        val current = articleDao.getById(article.id) ?: article
        return try {
            val text = container.articleReaderRepository.fetchArticleText(current.url)
            articleDao.saveOfflineText(current.id, text, System.currentTimeMillis())
            text
        } catch (error: Exception) {
            val preview = current.offlineText?.takeIf { it.isNotBlank() } ?: buildString {
                append(current.title.trim())
                if (current.description.isNotBlank()) {
                    append("\n\n")
                    append(current.description.trim())
                }
            }.trim()
            if (preview.isNotBlank()) {
                articleDao.saveOfflineSummary(
                    current.id,
                    preview,
                    System.currentTimeMillis(),
                    (error.message ?: "Full publisher text unavailable").take(240)
                )
            }
            throw error
        }
    }

    fun syncFeedsAndAnalyze(analyzeBatchLimit: Int = 10) {
        // Retained parameter for existing UI call sites; WorkManager owns batch sizing.
        FeedSyncWorker.enqueueNow(app)
    }

    fun analyzeMorePending(batchLimit: Int = 12) {
        FeedSyncWorker.enqueueCurationOnly(app)
        _snackbarMessages.tryEmit("Rule-based feed processing queued. Gemma is reserved for the overnight task.")
    }

    fun swipeArticle(article: ArticleEntity, liked: Boolean) {
        viewModelScope.launch {
            container.preferenceEngine.recordSwipe(article, liked)
            app.savePersistentBackups()
            if (settings.value.saveTasteBackupLocally) {
                localTasteBackup.save().onFailure {
                    _snackbarMessages.tryEmit("Local taste backup failed: ${it.message ?: "storage unavailable"}")
                }
            }
        }
    }

    fun setSaveTasteBackupLocally(enabled: Boolean) {
        container.preferences.update { it.copy(saveTasteBackupLocally = enabled) }
        if (enabled) saveTasteBackupNow()
    }

    fun saveTasteBackupNow() {
        viewModelScope.launch {
            localTasteBackup.save()
                .onSuccess { _snackbarMessages.tryEmit("Taste backup saved to Downloads/Oddly.") }
                .onFailure { _snackbarMessages.tryEmit("Could not save taste backup: ${it.message ?: "storage unavailable"}") }
        }
    }

    fun loadTasteBackup(uri: Uri) {
        viewModelScope.launch {
            localTasteBackup.restore(uri)
                .onSuccess {
                    _snackbarMessages.tryEmit("Taste preferences restored. Sync your feeds and load the backup again to restore ratings for stories not yet on this phone.")
                }
                .onFailure {
                    _snackbarMessages.tryEmit("Could not load taste backup: ${it.message ?: "invalid backup"}")
                }
        }
    }

    fun undoLastSwipe() {
        viewModelScope.launch {
            val restored = container.preferenceEngine.undoLastSwipe()
            app.savePersistentBackups()
            if (restored != null) {
                _snackbarMessages.tryEmit("Restored \"${restored.title.take(38)}…\"")
            } else {
                _snackbarMessages.tryEmit("Nothing to undo yet")
            }
        }
    }

    fun toggleSave(article: ArticleEntity) {
        viewModelScope.launch {
            val wasSaved = article.isSaved
            container.preferenceEngine.toggleSave(article)
            app.savePersistentBackups()
            _snackbarMessages.tryEmit(if (wasSaved) "Removed from Saved" else "Saved for later")
        }
    }

    fun markArticleRead(article: ArticleEntity) {
        // Do not tie this database write to viewModelScope: closing Discover
        // immediately after tapping the book icon could cancel the coroutine.
        app.persistArticleRead(article.id)
        _snackbarMessages.tryEmit("Marked as read")
    }

    fun correctCategorisation(
        articleId: String,
        newSubject: String,
        newTone: String,
        newHumour: String
    ) {
        viewModelScope.launch {
            container.preferenceEngine.correctCategorisation(articleId, newSubject, newTone, newHumour)
            _snackbarMessages.tryEmit("Updated story tags")
        }
    }

    fun deleteIndividualSwipe(id: Long) {
        viewModelScope.launch {
            val removed = container.preferenceEngine.deleteSwipeAndRebuildPreferences(id)
            if (removed) {
                app.savePersistentBackups()
                if (settings.value.saveTasteBackupLocally) {
                    localTasteBackup.save().onFailure {
                        _snackbarMessages.tryEmit("Taste backup update failed: ${it.message ?: "storage unavailable"}")
                    }
                }
                _snackbarMessages.tryEmit("Swipe removed and learned tastes recalculated")
            }
        }
    }

    fun resetLearnedPreferencesKeepSaved() {
        viewModelScope.launch {
            container.preferenceEngine.resetLearnedPreferencesKeepSaved()
            app.savePersistentBackups()
            _snackbarMessages.tryEmit("Learned preferences reset. Saved stories preserved.")
        }
    }

    fun replaySeenArticles() {
        viewModelScope.launch {
            articleDao.resetSwipeStatesKeepSaved()
            app.savePersistentBackups()
            _snackbarMessages.tryEmit("Previously swiped stories returned to deck")
        }
    }

    fun startModelDownload(url: String, hfToken: String) {
        viewModelScope.launch {
            container.preferences.update {
                it.copy(
                    modelDownloadUrl = url.trim().ifBlank { OddlySettings.DEFAULT_MODEL_URL },
                    huggingFaceToken = hfToken.trim()
                )
            }
            val result = container.modelDownloadManager.startDownload(url, hfToken)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit("Gemma 3 1B downloaded for overnight keyword learning.")
            }
        }
    }

    fun cancelModelDownload() {
        container.modelDownloadManager.cancelDownload()
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            val result = container.modelDownloadManager.importLocalModel(uri)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit("Model imported for overnight keyword learning.")
            } else {
                _snackbarMessages.tryEmit(
                    result.exceptionOrNull()?.message ?: "Could not verify selected file"
                )
            }
        }
    }

    fun deleteModel() {
        viewModelScope.launch {
            container.aiEngineManager.closeEngine()
            container.modelDownloadManager.deleteModel()
            _snackbarMessages.tryEmit("On-device model removed")
        }
    }

    fun runAiSelfTest() {
        _snackbarMessages.tryEmit("Gemma is reserved for overnight keyword learning at 04:00.")
    }

    fun toggleSource(sourceId: String, enabled: Boolean) {
        viewModelScope.launch {
            feedSourceDao.setEnabled(sourceId, enabled)
        }
    }

    fun addCustomSource(name: String, publisher: String, url: String, language: String) {
        viewModelScope.launch {
            val res = container.feedCollector.validateAndAddCustomFeed(name, publisher, url, language)
            res.onSuccess {
                _snackbarMessages.tryEmit("Added ${it.name}")
                syncFeedsAndAnalyze(analyzeBatchLimit = 8)
            }.onFailure {
                _snackbarMessages.tryEmit(it.message ?: "Invalid RSS/Atom feed")
            }
        }
    }

    fun deleteCustomSource(sourceId: String) {
        viewModelScope.launch {
            feedSourceDao.deleteCustomSource(sourceId)
            _snackbarMessages.tryEmit("Removed custom feed")
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        container.preferences.update { it.copy(themeMode = mode) }
    }

    fun setDarkArticleReader(enabled: Boolean) {
        container.preferences.update { it.copy(darkArticleReader = enabled) }
    }


    /**
     * Adds only terms explicitly selected from a left-swiped article.
     * Existing strict terms are retained; the shared Downloads copy survives app removal.
     */
    // This branch-only flow is invoked only after an explicit keyword selection.
    fun addStrictContentExclusions(keywords: List<String>) {
        val additions = keywords.map { it.trim() }.filter { it.isNotBlank() }
        if (additions.isEmpty()) return
        val merged = (
            settings.value.customBlockedKeywords.split(",").map { it.trim() } + additions
        ).filter { it.isNotBlank() }
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            .joinToString(", ")

        // Save the new rules now, but defer the expensive article reprocessing until next launch.
        container.preferences.update { it.copy(customBlockedKeywords = merged) }
        container.preferences.saveStrictKeywordsSnapshot(merged)
        app.getSharedPreferences("strict_content_exclusions", 0)
            .edit().putBoolean("reprocess_pending", true).apply()
        viewModelScope.launch { saveStrictContentExclusionsToDownloads(merged) }
        _snackbarMessages.tryEmit("Strict exclusions updated. Saving the phone backup…")
    }

    // The shared Downloads copy is authoritative after reinstall. Replace the
    // app-private copy with it rather than merging stale local defaults back in.
    private suspend fun restoreStrictContentExclusionsFromDownloads() {
        val restored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    fun findBackup(relativePath: String): Uri? {
                        return app.contentResolver.query(
                            collection,
                            arrayOf(MediaStore.MediaColumns._ID),
                            MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                                MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                            arrayOf("strict-content-exclusions.json", relativePath),
                            MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                ContentUris.withAppendedId(collection, cursor.getLong(0))
                            } else null
                        }
                    }
                    val uri = findBackup(Environment.DIRECTORY_DOWNLOADS + "/Oddly/Strict Exclusions/")
                        ?: findBackup(Environment.DIRECTORY_DOWNLOADS + "/Oddly/")
                    uri?.let {
                        app.contentResolver.openInputStream(it)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                            reader.readText()
                        }
                    }
                }.getOrNull()
            }
        } else null

        val restoredTerms = restored?.let { raw ->
            runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { index ->
                    array.optString(index).trim().takeIf { it.isNotBlank() }
                }
            }.getOrElse {
                raw.split(",").map { term -> term.trim() }.filter { it.isNotBlank() }
            }
        }

        // If a shared backup exists, it wins. Otherwise retain the current local list.
        val authoritativeTerms = restoredTerms
        val currentTerms = settings.value.customBlockedKeywords
            .split(",").map { it.trim() }.filter { it.isNotBlank() }
        val restoredList = (authoritativeTerms ?: currentTerms)
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            .joinToString(", ")
        val rulesChanged = restoredList != settings.value.customBlockedKeywords

        if (rulesChanged) {
            container.preferences.update { it.copy(customBlockedKeywords = restoredList) }
            container.preferences.saveStrictKeywordsSnapshot(restoredList)
        }

        val pending = app.getSharedPreferences("strict_content_exclusions", 0)
            .getBoolean("reprocess_pending", false)
        if (rulesChanged || pending) {
            withContext(Dispatchers.IO) { articleDao.markAllForReanalysis() }
            FeedSyncWorker.enqueueCurationOnly(app)
            app.getSharedPreferences("strict_content_exclusions", 0)
                .edit().remove("reprocess_pending").apply()
        }
    }

    @Suppress("NewApi")
    private suspend fun saveStrictContentExclusionsToDownloads(keywords: String) {
        val result = strictBackupMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        error("Shared Downloads backup requires Android 10 or later.")
                    }
                    val terms = keywords.split(",").map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinctBy { it.lowercase(java.util.Locale.ROOT) }
                    val text = JSONArray(terms).toString()
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val relativePath = Environment.DIRECTORY_DOWNLOADS + "/Oddly/Strict Exclusions/"
                    val oldUris = app.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                            MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                        arrayOf("strict-content-exclusions.json", relativePath),
                        null
                    )?.use { cursor ->
                        buildList {
                            while (cursor.moveToNext()) {
                                add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
                            }
                        }
                    }.orEmpty()

                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "strict-content-exclusions.json")
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = app.contentResolver.insert(collection, values)
                        ?: error("Android could not create the strict exclusion backup.")
                    try {
                        app.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(text)
                        } ?: error("Could not write the strict exclusion backup.")
                        val published = app.contentResolver.update(uri, ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }, null, null)
                        if (published <= 0) error("Android could not finish saving the strict exclusion backup.")

                        // Keep the previous good copy until the new file is fully written.
                        oldUris.forEach { oldUri -> app.contentResolver.delete(oldUri, null, null) }
                    } catch (error: Exception) {
                        app.contentResolver.delete(uri, null, null)
                        throw error
                    }
                }
            }
        }
        result.onSuccess {
            _snackbarMessages.tryEmit(
                "Strict exclusions backed up to Downloads/Oddly/Strict Exclusions/strict-content-exclusions.json."
            )
        }.onFailure { error ->
            _snackbarMessages.tryEmit(
                "WARNING: strict list is only saved inside Oddly; Downloads backup failed: " +
                    (error.message ?: "storage unavailable")
            )
        }
    }

    fun updateStrictKeywords(keywords: String) {
        val cleaned = keywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }.joinToString(", ")
        container.preferences.update { it.copy(customBlockedKeywords = cleaned) }
        container.preferences.saveStrictKeywordsSnapshot(cleaned)
        viewModelScope.launch {
            saveStrictContentExclusionsToDownloads(cleaned)
            articleDao.markAllForReanalysis()
            FeedSyncWorker.enqueueCurationOnly(app)
        }
    }

    fun loadSavedStrictKeywords() {
        val saved = container.preferences.loadStrictKeywordsSnapshot()
        if (saved.isNullOrBlank()) {
            _snackbarMessages.tryEmit("No saved blocked list was found on this phone.")
            return
        }
        updateStrictKeywords(saved)
        _snackbarMessages.tryEmit("Saved blocked list loaded from this phone.")
    }

    fun setLanguageFilter(lang: LanguageFilter) {
        container.preferences.update { it.copy(languageFilter = lang) }
    }

    fun setRefreshIntervalHours(hours: Long) {
        container.preferences.update { it.copy(refreshIntervalHours = hours) }
        FeedSyncWorker.schedulePeriodic(app, hours)
        _snackbarMessages.tryEmit("Background sync set to every ${hours}h")
    }

    fun setBackendPreference(pref: AiBackendPreference) {
        container.preferences.update { it.copy(backendPreference = pref) }
        viewModelScope.launch {
            container.aiEngineManager.reloadWithNewSettings()
        }
    }


    fun reanalyzeAllWithUpdatedRules() {
        viewModelScope.launch {
            val queued = articleDao.markAllForReanalysis()
            if (queued > 0) {
                FeedSyncWorker.enqueueCurationOnly(app)
                _snackbarMessages.tryEmit("Reprocessing $queued existing articles in the background.")
            } else {
                _snackbarMessages.tryEmit("There are no stored articles to reprocess.")
            }
        }
    }
}
