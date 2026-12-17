package com.granvia536.oddly

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.granvia536.oddly.ui.screens.DiscoverScreen
import com.granvia536.oddly.ui.screens.SavedScreen
import com.granvia536.oddly.ui.screens.SettingsScreen
import com.granvia536.oddly.ui.screens.SourcesScreen
import com.granvia536.oddly.ui.screens.TasteScreen
import com.granvia536.oddly.ui.theme.OddlyTheme
import com.granvia536.oddly.ui.viewmodel.OddlyViewModel


private enum class OddlyTab(val label: String) {
    DISCOVER("Discover"),
    TASTE("Your Taste"),
    SAVED("Saved"),
    SOURCES("Sources"),
    SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    private val viewModel: OddlyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            OddlyAppRoot(viewModel = viewModel)
        }
    }
}

@Composable
private fun OddlyAppRoot(viewModel: OddlyViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val deck by viewModel.discoverDeck.collectAsStateWithLifecycle()
    val stats by viewModel.discoverStats.collectAsStateWithLifecycle()
    val savedArticles by viewModel.savedArticles.collectAsStateWithLifecycle()
    val preferenceWeights by viewModel.preferenceWeights.collectAsStateWithLifecycle()
    val swipeHistory by viewModel.swipeHistory.collectAsStateWithLifecycle()
    val feedSources by viewModel.feedSources.collectAsStateWithLifecycle()
    val downloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
    val engineStatus by viewModel.aiEngineStatus.collectAsStateWithLifecycle()
    val analysisProgress by viewModel.analysisProgress.collectAsStateWithLifecycle()
    val isSyncingFeeds by viewModel.isSyncingFeeds.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OddlyTab.DISCOVER) }
    var developerOpen by rememberSaveable { mutableStateOf(false) }
    val tabStateHolder = rememberSaveableStateHolder()
    val snackbarHostState = remember { SnackbarHostState() }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalModel(uri)
        }
    }

    val importLocalModel = { modelPickerLauncher.launch(arrayOf("*/*")) }

    val tasteBackupPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadTasteBackup(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    OddlyTheme(themeMode = settings.themeMode) {
        Box(
            modifier = Modifier.fillMaxSize().background(LivingGradientBackground())
        ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .navigationBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    OddlyTab.entries.forEach { tab ->
                        Text(
                            text = tab.label,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { currentTab = tab }
                                .padding(horizontal = 1.dp, vertical = 5.dp),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 10.sp,
                                letterSpacing = (-0.15).sp,
                                fontWeight = if (currentTab == tab) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = Color.White
                        )
                    }
                }
            }
        ) { innerPadding ->
            val contentModifier = Modifier.padding(innerPadding)
            tabStateHolder.SaveableStateProvider(currentTab.name) {
            when (currentTab) {
                OddlyTab.DISCOVER -> DiscoverScreen(
                    deck = deck,
                    sources = feedSources,
                    stats = stats,
                    settings = settings,
                    downloadState = downloadState,
                    engineStatus = engineStatus,
                    analysisProgress = analysisProgress,
                    isSyncingFeeds = isSyncingFeeds,
                    canUndo = swipeHistory.isNotEmpty(),
                    onSwipe = viewModel::swipeArticle,
                    onUndo = viewModel::undoLastSwipe,
                    onToggleSave = viewModel::toggleSave,
                    onArticleSeen = viewModel::recordArticleSeen,
                    onArticleRead = viewModel::markArticleRead,
                    onSyncFeeds = { viewModel.syncFeedsAndAnalyze() },
                    onAnalyzeMore = { viewModel.analyzeMorePending() },
                    onReplaySeen = viewModel::replaySeenArticles,
                    onStartModelDownload = viewModel::startModelDownload,
                    onCancelModelDownload = viewModel::cancelModelDownload,
                    onImportLocalModel = importLocalModel,
                    onLoadArticleText = viewModel::loadArticleText,
                    modifier = contentModifier
                )

                OddlyTab.TASTE -> TasteScreen(
                    weights = preferenceWeights,
                    history = swipeHistory,
                    onResetPreferences = viewModel::resetLearnedPreferencesKeepSaved,
                    onDeleteSwipe = viewModel::deleteIndividualSwipe,
                    modifier = contentModifier
                )

                OddlyTab.SAVED -> SavedScreen(
                    savedArticles = savedArticles,
                    onToggleSave = viewModel::toggleSave,
                    modifier = contentModifier
                )

                OddlyTab.SOURCES -> SourcesScreen(
                    sources = feedSources,
                    isSyncing = isSyncingFeeds,
                    onToggleSource = viewModel::toggleSource,
                    onAddCustomSource = viewModel::addCustomSource,
                    onDeleteCustomSource = viewModel::deleteCustomSource,
                    onSyncNow = { viewModel.syncFeedsAndAnalyze() },
                    modifier = contentModifier
                )

                OddlyTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    stats = stats,
                    downloadState = downloadState,
                    engineStatus = engineStatus,
                    selfTestResult = selfTestResult,
                    isRunningSelfTest = isRunningSelfTest,
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetDarkArticleReader = viewModel::setDarkArticleReader,
                    onSetLanguageFilter = viewModel::setLanguageFilter,
                    onSetRefreshInterval = viewModel::setRefreshIntervalHours,
                    onSetBackendPref = viewModel::setBackendPreference,
                    onSaveStrictKeywords = viewModel::updateStrictKeywords,
                    onLoadSavedStrictKeywords = viewModel::loadSavedStrictKeywords,
                    onReanalyzeAll = viewModel::reanalyzeAllWithUpdatedRules,
                    onStartModelDownload = viewModel::startModelDownload,
                    onCancelModelDownload = viewModel::cancelModelDownload,
                    onImportLocalModel = importLocalModel,
                    onDeleteModel = viewModel::deleteModel,
                    onRunSelfTest = viewModel::runAiSelfTest,
                    onSetSaveTasteBackupLocally = viewModel::setSaveTasteBackupLocally,
                    onSaveTasteBackup = viewModel::saveTasteBackupNow,
                    onLoadTasteBackup = {
                        tasteBackupPickerLauncher.launch(arrayOf("application/json", "text/*"))
                    },
                    modifier = contentModifier
                )
            }
            }
        }
        Text(
            text = if (developerOpen) "CLOSE DEV" else "DEV",
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 42.dp)
                .background(Color(0xE6222528)).clickable { developerOpen = !developerOpen }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        if (developerOpen) {
            Box(
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = 78.dp, start = 10.dp, end = 10.dp, bottom = 90.dp)
                    .fillMaxWidth().heightIn(max = 620.dp)
            ) {
                KeywordLearningDebugPanel(history = swipeHistory, weights = preferenceWeights, incoming = deck)
            }
        }
        }
    }
}


@Composable
private fun KeywordLearningDebugPanel(
    history: List<com.granvia536.oddly.data.db.SwipeHistoryEntity>,
    weights: List<com.granvia536.oddly.data.db.PreferenceWeightEntity>,
    incoming: List<com.granvia536.oddly.domain.learning.RankedArticle>
) {
    val latestSwipe = history.firstOrNull()
    val weightByKey = weights.associateBy { it.key }
    val now = System.currentTimeMillis()

    Column(
        modifier = Modifier.fillMaxSize()
            .background(Color(0xF20B0D10))
            .verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text("KEYWORD LEARNING", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text("LEFT = dislike · RIGHT = like. Each article keyword changes its learned weight.", color = Color.LightGray, fontSize = 10.sp)
        Text("LATEST SWIPE", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
        if (latestSwipe == null) {
            Text("No swipe recorded yet.", color = Color.LightGray, fontSize = 11.sp)
        } else {
            val liked = latestSwipe.action == com.granvia536.oddly.data.db.ArticleEntity.SWIPE_LIKED
            Text(
                (if (liked) "RIGHT · LIKED" else "LEFT · DISLIKED") + " — " + latestSwipe.articleTitle,
                color = if (liked) Color(0xFF9DD9A5) else Color(0xFFFFA0A0),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            val swipedKeywords = latestSwipe.keywordsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (swipedKeywords.isEmpty()) {
                Text("This article had no stored keywords, so no keyword weights changed.", color = Color.LightGray, fontSize = 10.sp)
            } else {
                swipedKeywords.forEach { keyword ->
                    val key = com.granvia536.oddly.data.db.PreferenceWeightEntity.makeKey(
                        com.granvia536.oddly.data.db.PreferenceWeightEntity.DIM_KEYWORD,
                        keyword
                    )
                    val weight = weightByKey[key]
                    Text(
                        "$keyword  ${if (liked) "+0.55" else "−0.55"} → weight " +
                            (weight?.weight?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "0.00") +
                            "  (liked ${weight?.positiveCount ?: 0} · disliked ${weight?.negativeCount ?: 0})",
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
            }
        }
        Text("INCOMING ARTICLES — FINAL DECK ORDER", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(
            "Keyword weights are added together. Recent articles and articles with images also get small bonuses. Publishers are then interleaved.",
            color = Color.LightGray,
            fontSize = 10.sp
        )
        if (incoming.isEmpty()) {
            Text("No incoming articles are ready for Discover.", color = Color.LightGray, fontSize = 11.sp)
        } else {
            incoming.take(8).forEachIndexed { index, ranked ->
                val article = ranked.article
                val matching = article.keywords.distinctBy { it.trim().lowercase() }.mapNotNull { keyword ->
                    val key = com.granvia536.oddly.data.db.PreferenceWeightEntity.makeKey(
                        com.granvia536.oddly.data.db.PreferenceWeightEntity.DIM_KEYWORD,
                        keyword
                    )
                    val learned = weightByKey[key] ?: return@mapNotNull null
                    val ageDays = ((now - learned.lastUpdatedEpochMs).coerceAtLeast(0L)) / 86_400_000.0
                    val effective = learned.weight * kotlin.math.exp(-ageDays / 30.0).toFloat()
                    keyword to effective
                }
                val keywordContribution = matching.sumOf { it.second.toDouble() }.toFloat()
                Text(
                    "${index + 1}. ${article.title}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text("Keywords: " + article.keywords.joinToString(", ").ifBlank { "none" }, color = Color.LightGray, fontSize = 10.sp)
                Text(
                    "Learned matches: " + (if (matching.isEmpty()) "none" else matching.joinToString(" · ") {
                        "${it.first} ${String.format(java.util.Locale.US, "%+.2f", it.second)}"
                    }),
                    color = Color(0xFFB8D7E8),
                    fontSize = 10.sp
                )
                Text(
                    "Keyword contribution: ${String.format(java.util.Locale.US, "%+.2f", keywordContribution)} · total ranking score: ${String.format(java.util.Locale.US, "%.3f", ranked.score)}",
                    color = Color.White,
                    fontSize = 10.sp
                )
            }
        }
        Text("Weights decay with a 30-day half-life. Ranking score = keyword contribution + freshness bonus + image bonus.", color = Color.LightGray, fontSize = 9.sp)
    }
}
