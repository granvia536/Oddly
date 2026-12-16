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
import com.granvia536.oddly.data.ai.GemmaNightWorker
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
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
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
    val gemmaNightStatus = container.gemmaKeywordStore.status
    val gemmaDiagnosticReport = container.gemmaDiagnostics.report

    fun resetDeveloperMonitor() = container.developerMonitor.reset()
    fun developerReport(): String = container.gemmaDiagnostics.report.value
    fun resetDeveloperMonitor() = container.gemmaDiagnostics.clear()
    fun resetDeveloperMonitor() = container.gemmaDiagnostics.clear()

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
            container.feedCollector.ensureDefaultSourcesSeeded()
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
        _snackbarMessages.tryEmit("Rule-based feed processing queued. Gemma is reserved for the overnight task.")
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
                container.aiEngineManager.reloadWithNewSettings()
                _snackbarMessages.tryEmit("Gemma 3 1B downloaded and ready for testing.")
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
                container.aiEngineManager.reloadWithNewSettings()
                _snackbarMessages.tryEmit("Model imported and ready for testing.")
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
        if (container.preferences.settings.value.gemmaIntervalMinutes <= 0L) {
            _snackbarMessages.tryEmit(
                "Set Gemma Learning Schedule to a testing interval to run the live AI test."
            )
            return
        }
        if (_isRunningSelfTest.value) return

        viewModelScope.launch {
            _isRunningSelfTest.value = true
            _selfTestResult.value = null
            try {
                val result = container.aiEngineManager.runLiveSelfTest()
                _selfTestResult.value = result
                _snackbarMessages.tryEmit(
                    if (result.success) "Gemma live AI test passed."
                    else "Gemma live AI test failed: ${result.outputPreview}"
                )
            } catch (error: Exception) {
                val message = error.message ?: "Unknown AI test error"
                _snackbarMessages.tryEmit("Gemma live AI test failed: $message")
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
            .distinctBy { it.lowercase() }.joinToString(",")
        container.preferences.update { it.copy(customBlockedKeywords = cleaned) }
        viewModelScope.launch {
            articleDao.markAllForReanalysis()
            FeedSyncWorker.enqueueCurationOnly(app)
            _snackbarMessages.tryEmit("Strict filters updated. Stories are being checked again.")
        }
    }

    fun setLanguageFilter(lang: LanguageFilter) {
        container.preferences.update { it.copy(languageFilter = lang) }
    }

    fun setRefreshIntervalHours(hours: Long) {
        container.preferences.update { it.copy(refreshIntervalHours = hours) }
        FeedSyncWorker.schedulePeriodic(app, hours)
        _snackbarMessages.tryEmit("Background sync set to every ${hours}h")
    }

    fun setGemmaIntervalMinutes(minutes: Long) {
        val safeMinutes = minutes.coerceIn(0L, 60L)
        container.preferences.update { it.copy(gemmaIntervalMinutes = safeMinutes) }
        GemmaNightWorker.scheduleNext(app, replaceExisting = true)
        _snackbarMessages.tryEmit(
            if (safeMinutes == 0L) "Gemma scheduled daily at 04:00 (while charging)"
            else "Gemma testing schedule set to every ${safeMinutes} minutes"
        )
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
