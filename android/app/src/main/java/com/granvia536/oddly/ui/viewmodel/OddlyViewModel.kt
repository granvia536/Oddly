package com.granvia536.oddly.ui.viewmodel

import android.app.Application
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
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.LanguageFilter
import com.granvia536.oddly.data.prefs.OddlySettings
import com.granvia536.oddly.data.prefs.LocalTasteBackup
import com.granvia536.oddly.data.prefs.ThemeMode
import com.granvia536.oddly.data.rss.FeedSyncSummary
import com.granvia536.oddly.data.rss.FeedSyncWorker
import com.granvia536.oddly.domain.learning.RankedArticle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class DiscoverStats(
    val pendingAiCount: Int = 0,
    val analyzedCount: Int = 0,
    val excludedCount: Int = 0,
    val totalSwipeCount: Int = 0
)

class OddlyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OddlyApplication
    private val container = app.container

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

    fun resetDeveloperMonitor() = container.developerMonitor.reset()
    fun developerReport(): String = container.developerMonitor.report()

    fun saveGemmaTraceToDownloads() {
        viewModelScope.launch {
            try {
                val fileName = container.gemmaTraceLogger.exportToDownloads()
                _snackbarMessages.tryEmit("Gemma trace saved to Downloads/$fileName")
            } catch (error: Exception) {
                _snackbarMessages.tryEmit(error.message ?: "Could not save Gemma trace")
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
    private val verifiedDiscoverCandidates = settings
        .flatMapLatest { currentSettings ->
            kotlinx.coroutines.flow.flow {
                while (true) {
                    emit(System.currentTimeMillis() - 24L * 60L * 60L * 1000L)
                    kotlinx.coroutines.delay(60_000L)
                }
            }.flatMapLatest { expiryCutoff ->
                articleDao.observeDiscoverCandidates(
                    12000,
                    currentSettings.maxArticleViewsBeforeHide,
                    expiryCutoff
                )
            }
        }
        .mapLatest { candidates ->
            withContext(Dispatchers.IO) {
                val verified = candidates.filter { article ->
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
                        container.developerMonitor.event(
                            "Discover image validation",
                            article.title,
                            "Stored image file is missing, empty, corrupt, or not a local file."
                        )
                    }
                    isUsable
                }
                container.developerMonitor.updateDiscoverCounts(candidates.size, verified.size, 0)
                verified
            }
        }

    val discoverDeck: StateFlow<List<RankedArticle>> = combine(
        verifiedDiscoverCandidates,
        preferenceWeightDao.observeAll(),
        settings,
        feedSources
    ) { candidates, weights, prefs, sources ->
        // Take up to forty unseen, AI-approved stories from every enabled publisher.
        // Rank that balanced pool, then interleave publishers to prevent source blocks.
        val enabledSourceIds = sources.filter { it.enabled }.map { it.id }.toSet()
        val enabledPublisherCandidates = candidates.filter { it.publisherId in enabledSourceIds }
        val balancedCandidates = enabledPublisherCandidates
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
        container.developerMonitor.updateDiscoverVisible(mixed.size)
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
            container.preferenceEngine.consolidateKeywordPreferences()
            container.feedCollector.ensureDefaultSourcesSeeded()
            feedSourceDao.observeAll().first().forEach { source ->
                container.developerMonitor.publisherStored(
                    source.id,
                    source.name,
                    articleDao.countArticlesForSource(source.id)
                )
            }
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

    suspend fun loadArticleText(url: String): String =
        container.articleReaderRepository.fetchArticleText(url)

    fun syncFeedsAndAnalyze(analyzeBatchLimit: Int = 10) {
        // Retained parameter for existing UI call sites; WorkManager owns batch sizing.
        FeedSyncWorker.enqueueNow(app)
    }

    fun analyzeMorePending(batchLimit: Int = 12) {
        FeedSyncWorker.enqueueCurationOnly(app)
        _snackbarMessages.tryEmit("Full-article Gemma assessment queued.")
    }

    fun recordArticleSeen(articleId: String) {
        viewModelScope.launch {
            articleDao.incrementFeedViewCount(articleId, System.currentTimeMillis())
        }
    }

    fun markArticleRead(articleId: String) {
        viewModelScope.launch {
            articleDao.markArticleRead(articleId, System.currentTimeMillis())
        }
    }

    fun swipeArticle(article: ArticleEntity, liked: Boolean) {
        viewModelScope.launch {
            container.preferenceEngine.recordSwipe(article, liked)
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
            _snackbarMessages.tryEmit(if (wasSaved) "Removed from Saved" else "Saved for later")
        }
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

    fun adjustKeywordWeight(keyword: String, increase: Boolean) {
        viewModelScope.launch {
            container.preferenceEngine.adjustKeywordWeight(keyword, increase)
            if (settings.value.saveTasteBackupLocally) {
                localTasteBackup.save().onFailure {
                    _snackbarMessages.tryEmit("Taste backup update failed: ${it.message ?: "storage unavailable"}")
                }
            }
        }
    }

    fun deleteKeywordPreference(keyword: String) {
        viewModelScope.launch {
            container.preferenceEngine.deleteKeywordPreference(keyword)
            if (settings.value.saveTasteBackupLocally) {
                localTasteBackup.save().onFailure {
                    _snackbarMessages.tryEmit("Taste backup update failed: ${it.message ?: "storage unavailable"}")
                }
            }
            _snackbarMessages.tryEmit("Removed ‘$keyword’ from Your Taste")
        }
    }
    fun deleteIndividualSwipe(id: Long) {
        viewModelScope.launch {
            val removed = container.preferenceEngine.deleteSwipeAndRebuildPreferences(id)
            if (removed) {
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
            _snackbarMessages.tryEmit("Learned preferences reset. Saved stories preserved.")
        }
    }

    fun replaySeenArticles() {
        viewModelScope.launch {
            articleDao.resetDiscoverExposure()
            _snackbarMessages.tryEmit("Previously seen stories returned to Discover")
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
                _snackbarMessages.tryEmit("Gemma 3 1B downloaded for full-article assessment.")
                FeedSyncWorker.enqueueCurationOnly(app)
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
                _snackbarMessages.tryEmit("Model imported for full-article assessment.")
                FeedSyncWorker.enqueueCurationOnly(app)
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
        if (_isRunningSelfTest.value) return
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            try {
                _selfTestResult.value = withContext(Dispatchers.IO) {
                    container.aiEngineManager.runLiveSelfTest()
                }
            } finally {
                _isRunningSelfTest.value = false
            }
        }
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

    fun updateStrictKeywords(keywords: String) {
        val cleaned = keywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }.joinToString(", ")
        container.preferences.update { it.copy(customBlockedKeywords = cleaned) }
        container.preferences.saveStrictKeywordsSnapshot(cleaned)
        viewModelScope.launch {
            articleDao.markAllForReanalysis()
            FeedSyncWorker.enqueueCurationOnly(app)
            _snackbarMessages.tryEmit("Blocked list saved to this phone. Existing stories are being checked again.")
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

    fun setMaxArticleViewsBeforeHide(views: Int) {
        container.preferences.update { it.copy(maxArticleViewsBeforeHide = views.coerceIn(1, 100)) }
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
