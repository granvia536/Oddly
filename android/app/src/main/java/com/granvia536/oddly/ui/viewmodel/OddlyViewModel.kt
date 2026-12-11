package com.granvia536.oddly.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.granvia536.oddly.OddlyApplication
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.AnalysisProgress
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.ai.SelfTestResult
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.LanguageFilter
import com.granvia536.oddly.data.prefs.OddlySettings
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    val settings: StateFlow<OddlySettings> = container.preferences.settings
    val modelDownloadState: StateFlow<ModelDownloadState> = container.modelDownloadManager.state
    val aiEngineStatus: StateFlow<AiEngineStatus> = container.aiEngineManager.status
    val analysisProgress: StateFlow<AnalysisProgress> = container.articleAnalyzer.progress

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

    val discoverDeck: StateFlow<List<RankedArticle>> = combine(
        articleDao.observeDiscoverCandidates(150),
        preferenceWeightDao.observeAll(),
        settings
    ) { candidates, weights, prefs ->
        container.preferenceEngine.rankCandidates(
            candidates = candidates,
            weights = weights,
            languageCode = prefs.languageFilter.code,
            explorationRate = prefs.explorationRate
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isSyncingFeeds = MutableStateFlow(false)
    val isSyncingFeeds: StateFlow<Boolean> = _isSyncingFeeds.asStateFlow()

    private val _lastSyncSummary = MutableStateFlow<FeedSyncSummary?>(null)
    val lastSyncSummary: StateFlow<FeedSyncSummary?> = _lastSyncSummary.asStateFlow()

    private val _selfTestResult = MutableStateFlow<SelfTestResult?>(null)
    val selfTestResult: StateFlow<SelfTestResult?> = _selfTestResult.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            container.feedCollector.ensureDefaultSourcesSeeded()
            // Perform initial RSS fetch if database has no feeds fetched yet
            if (settings.value.lastSyncEpochMs == 0L) {
                syncFeedsAndAnalyze(analyzeBatchLimit = 8)
            } else if (container.modelDownloadManager.isModelFilePresent()) {
                container.articleAnalyzer.processPendingBatch(maxItems = 8)
            }
        }
    }

    fun syncFeedsAndAnalyze(analyzeBatchLimit: Int = 10) {
        if (_isSyncingFeeds.value) return
        viewModelScope.launch {
            _isSyncingFeeds.value = true
            try {
                val summary = container.feedCollector.syncAllEnabledFeeds()
                _lastSyncSummary.value = summary
                if (container.modelDownloadManager.isModelFilePresent()) {
                    val analyzed = container.articleAnalyzer.processPendingBatch(maxItems = analyzeBatchLimit)
                    _snackbarMessages.tryEmit(
                        "Fetched ${summary.newArticlesAdded} new stories · AI analyzed $analyzed"
                    )
                } else {
                    _snackbarMessages.tryEmit(
                        "Fetched ${summary.newArticlesAdded} stories. Download Gemma 3 1B to curate them."
                    )
                }
            } catch (e: Exception) {
                _snackbarMessages.tryEmit("Sync issue: ${e.message ?: "check internet connection"}")
            } finally {
                _isSyncingFeeds.value = false
            }
        }
    }

    fun analyzeMorePending(batchLimit: Int = 12) {
        viewModelScope.launch {
            if (!container.aiEngineManager.ensureReadyIfModelInstalled()) {
                _snackbarMessages.tryEmit("Install & verify Gemma 3 1B model first.")
                return@launch
            }
            val count = container.articleAnalyzer.processPendingBatch(maxItems = batchLimit)
            _snackbarMessages.tryEmit(
                if (count > 0) "Local AI curated $count more stories" else "All fetched stories are analyzed"
            )
        }
    }

    fun swipeArticle(article: ArticleEntity, liked: Boolean) {
        viewModelScope.launch {
            container.preferenceEngine.recordSwipe(article, liked)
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

    fun resetLearnedPreferencesKeepSaved() {
        viewModelScope.launch {
            container.preferenceEngine.resetLearnedPreferencesKeepSaved()
            _snackbarMessages.tryEmit("Learned preferences reset. Saved stories preserved.")
        }
    }

    fun replaySeenArticles() {
        viewModelScope.launch {
            articleDao.resetSwipeStatesKeepSaved()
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
                val ready = container.aiEngineManager.ensureReadyIfModelInstalled()
                if (ready) {
                    _snackbarMessages.tryEmit("Gemma 3 1B verified and loaded on-device!")
                    container.articleAnalyzer.processPendingBatch(maxItems = 10)
                }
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
                val ready = container.aiEngineManager.ensureReadyIfModelInstalled()
                if (ready) {
                    _snackbarMessages.tryEmit("Imported & verified .litertlm model!")
                    container.articleAnalyzer.processPendingBatch(maxItems = 10)
                }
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
            _selfTestResult.value = null
            _snackbarMessages.tryEmit("On-device model removed")
        }
    }

    fun runAiSelfTest() {
        if (_isRunningSelfTest.value) return
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            try {
                _selfTestResult.value = container.aiEngineManager.runLiveSelfTest()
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

    fun updateExclusions(
        politics: Boolean = settings.value.excludePoliticsAndElections,
        wars: Boolean = settings.value.excludeWarsAndTerrorism,
        disasters: Boolean = settings.value.excludeDisastersAndTragedies,
        crime: Boolean = settings.value.excludeSeriousCrime,
        finance: Boolean = settings.value.excludeRoutineFinance,
        customKeywords: String = settings.value.customBlockedKeywords
    ) {
        container.preferences.update {
            it.copy(
                excludePoliticsAndElections = politics,
                excludeWarsAndTerrorism = wars,
                excludeDisastersAndTragedies = disasters,
                excludeSeriousCrime = crime,
                excludeRoutineFinance = finance,
                customBlockedKeywords = customKeywords
            )
        }
    }

    fun reanalyzeAllWithUpdatedRules() {
        viewModelScope.launch {
            articleDao.markAllForReanalysis()
            val analyzed = container.articleAnalyzer.processPendingBatch(maxItems = 12)
            _snackbarMessages.tryEmit("Re-evaluated $analyzed stories against updated filters")
        }
    }
}
