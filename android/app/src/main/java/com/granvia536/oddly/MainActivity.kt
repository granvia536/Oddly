package com.granvia536.oddly

import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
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
    val developerSnapshot by viewModel.developerSnapshot.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OddlyTab.DISCOVER) }
    var developerOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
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
                    onAdjustKeywordWeight = viewModel::adjustKeywordWeight,
                    onDeleteKeyword = viewModel::deleteKeywordPreference,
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
                    onSetMaxArticleViewsBeforeHide = viewModel::setMaxArticleViewsBeforeHide,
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
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 42.dp, end = 12.dp)
                .background(Color(0xE6222528)).clickable { developerOpen = !developerOpen }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        if (developerOpen) {
            Column(
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = 78.dp, start = 10.dp, end = 10.dp, bottom = 88.dp)
                    .fillMaxWidth().heightIn(max = 650.dp)
                    .background(Color(0xF20B0D10))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("ODDLY · FEED DIAGNOSTICS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "Session counters · Pulled = valid RSS/Atom entries parsed · Added = inserted into the database",
                    color = Color.LightGray,
                    fontSize = 9.sp
                )
                val publisherRows = feedSources.sortedBy { it.name.lowercase() }
                val rawTotal = developerSnapshot.publisherStats.values.sumOf { it.rawEntries }
                val capTotal = developerSnapshot.publisherStats.values.sumOf { it.capSkipped }
                Text(
                    "TOTALS  Raw $rawTotal · Pulled ${developerSnapshot.feedItemsReceived} · Added ${developerSnapshot.articlesAdded}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Duplicates ${developerSnapshot.duplicateArticlesSkipped} · Invalid ${developerSnapshot.invalidFeedEntries} · Blocked by per-source storage cap $capTotal",
                    color = Color.LightGray,
                    fontSize = 10.sp
                )
                Text("PER PUBLISHER  ·  stored limit: 20 per source", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("PUBLISHER", color = Color.LightGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("PULLED / ADDED / STORED", color = Color.LightGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                publisherRows.forEach { source ->
                    val p = developerSnapshot.publisherStats[source.id]
                    val status = if (!source.enabled) "DISABLED" else
                        p?.status?.takeIf { it != "Not fetched" } ?: source.lastStatus ?: "NOT FETCHED"
                    val error = p?.lastError?.takeIf { it.isNotBlank() } ?: source.lastError.orEmpty()
                    val lastFetch = p?.lastFetchMs?.takeIf { it > 0L } ?: source.lastFetchedEpochMs ?: 0L
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .background(if (source.id == "gq") Color(0x553B3426) else Color(0x221FFFFFFF))
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                if (source.id == "gq") "GQ  ·  ${source.name}" else source.name,
                                color = if (source.id == "gq") Color(0xFFFFD18A) else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                status,
                                color = if (status == "FAILED" || status == "UNAVAILABLE") Color(0xFFFF9C8F) else Color.LightGray,
                                fontSize = 9.sp
                            )
                        }
                        Text(
                            "Pulled ${p?.pulled ?: 0}  ·  Added ${p?.inserted ?: 0}  ·  Stored ${p?.stored?.toString() ?: "—"} / 20",
                            color = Color.White,
                            fontSize = 10.sp
                        )
                        Text(
                            "Raw ${p?.rawEntries ?: 0}  ·  Duplicates ${p?.duplicates ?: 0}  ·  Cap-blocked ${p?.capSkipped ?: 0}  ·  Invalid ${p?.invalid ?: 0}  ·  RSS images ${p?.publisherImages ?: 0}",
                            color = Color.LightGray,
                            fontSize = 9.sp
                        )
                        if (lastFetch > 0L) {
                            Text(
                                "Last fetch: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastFetch))} · ${p?.lastDurationMs ?: 0} ms",
                                color = Color.LightGray,
                                fontSize = 9.sp
                            )
                        }
                        if (error.isNotBlank()) {
                            Text("ERROR: $error", color = Color(0xFFFF9C8F), fontSize = 9.sp)
                        }
                    }
                }
                Text("DOWNSTREAM PIPELINE", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Text(
                    "Waiting for curation ${developerSnapshot.pendingAi} · Waiting for images ${developerSnapshot.pendingImages}",
                    color = Color.White,
                    fontSize = 10.sp
                )
                Text(
                    "Discover candidates ${developerSnapshot.discoverCandidates} · Image verified ${developerSnapshot.discoverImageVerified} · Visible ${developerSnapshot.discoverVisible} · Deck now ${deck.size}",
                    color = Color.White,
                    fontSize = 10.sp
                )
                developerSnapshot.stages.firstOrNull { it.name == "Publisher fetch" }?.let { stage ->
                    Text(
                        "Fetch jobs: ${stage.completed} succeeded · ${stage.failed} failed · ${stage.active} active",
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
                if (developerSnapshot.events.isNotEmpty()) {
                    Text("RECENT ERRORS / EVENTS", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    developerSnapshot.events.take(6).forEach { event ->
                        Text(
                            "${event.category}: ${event.detail}" + if (event.error.isNotBlank()) " · ${event.error}" else "",
                            color = if (event.error.isNotBlank()) Color(0xFFFF9C8F) else Color.LightGray,
                            fontSize = 9.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("COPY REPORT", modifier = Modifier.clickable {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Oddly feed diagnostics", viewModel.developerReport()))
                    }, color = Color(0xFFB8D7E8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("RESET SESSION", modifier = Modifier.clickable {
                        viewModel.resetDeveloperMonitor()
                    }, color = Color(0xFFFFC58A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("CLOSE", modifier = Modifier.clickable { developerOpen = false }, color = Color.White, fontSize = 10.sp)
                }
                Text(
                    "Pulled / Added / duplicate / cap-blocked counts reset when the app process restarts. Stored counts come from the database.",
                    color = Color.LightGray,
                    fontSize = 9.sp
                )
            }
        }
        }
    }
}
