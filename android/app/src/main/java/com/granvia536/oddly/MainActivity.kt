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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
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

@Composable
private fun LivingGradientBackground(): Brush {
    val transition = rememberInfiniteTransition(label = "livingBackground")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6667, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gradientCycle"
    )

    // Six high-contrast palettes with much brighter highlights and deep,
    // near-black shadows. Slate, teal, olive and amber tones stay related
    // while the larger tonal range makes the movement more noticeable.
    val palettes = listOf(
        listOf(
            Color(0xFF9ABBC8), Color(0xFF83B5AE), Color(0xFFA8B978),
            Color(0xFF77845C), Color(0xFF514C3D), Color(0xFF29251F),
            Color(0xFF090D12)
        ),
        listOf(
            Color(0xFFB1C6D8), Color(0xFF8CBCC8), Color(0xFF9FC58D),
            Color(0xFF7C9368), Color(0xFF554B3C), Color(0xFF30271F),
            Color(0xFF0B0B0D)
        ),
        listOf(
            Color(0xFF9DB6D0), Color(0xFF85AFC0), Color(0xFFB2C58A),
            Color(0xFF858D68), Color(0xFF55483B), Color(0xFF28221D),
            Color(0xFF080B10)
        ),
        listOf(
            Color(0xFFA9C5C1), Color(0xFF91C0A5), Color(0xFFB8C78A),
            Color(0xFF92956A), Color(0xFF62503B), Color(0xFF30251C),
            Color(0xFF0B0A09)
        ),
        listOf(
            Color(0xFF9BBEDB), Color(0xFF83B9C9), Color(0xFFAAC49A),
            Color(0xFF788B70), Color(0xFF51483F), Color(0xFF292522),
            Color(0xFF080B0F)
        ),
        listOf(
            Color(0xFFB6C7CF), Color(0xFF94BBAF), Color(0xFFB8C18B),
            Color(0xFF8A8B69), Color(0xFF62503F), Color(0xFF30251F),
            Color(0xFF090908)
        )
    )
    val darknessTransition = rememberInfiniteTransition(label = "gradientDarkness")
    val darkness by darknessTransition.animateFloat(
        initialValue = 0.04f,
        targetValue = 0.58f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gradientDarkening"
    )

    val segment = phase.toInt().coerceIn(0, palettes.lastIndex)
    val fraction = phase - segment
    val next = (segment + 1) % palettes.size
    val stops = listOf(0.0f, 0.16f, 0.32f, 0.5f, 0.68f, 0.84f, 1.0f)
    val colorStops = stops.mapIndexed { index, position ->
        position to lerp(lerp(palettes[segment][index], palettes[next][index], fraction), Color.Black, darkness)
    }.toTypedArray()

    return Brush.verticalGradient(colorStops = colorStops)
}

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
    val developerSnapshot by viewModel.developerSnapshot.collectAsStateWithLifecycle()
    val isSyncingFeeds by viewModel.isSyncingFeeds.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OddlyTab.DISCOVER) }
    var developerOpen by rememberSaveable { mutableStateOf(false) }
    var developerClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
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

    val tasteBackupPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadTasteBackup(uri)
        }
    }

    LaunchedEffect(developerOpen) {
        while (developerOpen) {
            delay(1000)
            developerClock = System.currentTimeMillis()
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
                    onCorrectTags = viewModel::correctCategorisation,
                    onSyncFeeds = { viewModel.syncFeedsAndAnalyze() },
                    onAnalyzeMore = { viewModel.analyzeMorePending() },
                    onReplaySeen = viewModel::replaySeenArticles,
                    onStartModelDownload = viewModel::startModelDownload,
                    onCancelModelDownload = viewModel::cancelModelDownload,
                    onImportLocalModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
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
                    onUpdateExclusions = { pol, war, dis, cri, fin, kw ->
                        viewModel.updateExclusions(pol, war, dis, cri, fin, kw)
                    },
                    onUpdateStrictKeywords = viewModel::updateStrictKeywords,
                    onReanalyzeAll = viewModel::reanalyzeAllWithUpdatedRules,
                    onStartModelDownload = viewModel::startModelDownload,
                    onCancelModelDownload = viewModel::cancelModelDownload,
                    onImportLocalModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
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
            Column(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 78.dp, start = 10.dp, end = 10.dp, bottom = 90.dp)
                    .fillMaxWidth().heightIn(max = 620.dp)
                    .background(Color(0xF20B0D10)).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("ODDLY — DEVELOPER MONITOR", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("This app session · updates live", color = Color.LightGray, fontSize = 10.sp)
                Text("Publisher feed fetches: ${developerSnapshot.stages.firstOrNull { it.name == "Publisher fetch" }?.completed ?: 0} done", color = Color.White, fontSize = 12.sp)
                Text("Feed items received: ${developerSnapshot.feedItemsReceived}", color = Color.White, fontSize = 12.sp)
                Text("New articles saved: ${developerSnapshot.articlesAdded}", color = Color.White, fontSize = 12.sp)
                Text("Duplicates skipped: ${developerSnapshot.duplicateArticlesSkipped}", color = Color.White, fontSize = 12.sp)
                Text("Invalid feed entries: ${developerSnapshot.invalidFeedEntries}", color = Color.White, fontSize = 12.sp)
                Text("Publisher image URLs found: ${developerSnapshot.publisherImagesFound}", color = Color.White, fontSize = 12.sp)
                Text("Images downloaded locally: ${developerSnapshot.imagesDownloaded}", color = Color.White, fontSize = 12.sp)
                Text("Gemma articles processed: ${developerSnapshot.gemmaProcessed}", color = Color.White, fontSize = 12.sp)
                Text("Rule-based stories processed: ${developerSnapshot.stages.firstOrNull { it.name == "Rule-based article processing" }?.completed ?: 0}", color = Color.White, fontSize = 12.sp)
                Text("Waiting for curation: ${developerSnapshot.pendingAi}", color = Color.White, fontSize = 12.sp)
                Text("Waiting for images: ${developerSnapshot.pendingImages}", color = Color.White, fontSize = 12.sp)
                Text("PROCESS COUNTS & TIMINGS", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                developerSnapshot.stages.forEach { stage ->
                    val activeFor = if (stage.active > 0 && stage.activeSinceMs > 0) developerClock - stage.activeSinceMs else 0L
                    val stalled = activeFor >= 30000
                    Text(
                        text = "${stage.name}: ${stage.completed} done · ${stage.failed} failed · ${stage.active} active",
                        color = if (stalled) Color(0xFFFFB36B) else Color.White,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Avg ${stage.averageDurationMs}ms · last ${stage.lastDurationMs}ms" +
                            (if (activeFor > 0) " · running ${activeFor / 1000}s" else "") +
                            (if (stage.currentDetail.isNotBlank()) " · ${stage.currentDetail.take(90)}" else "") +
                            (if (stage.lastError.isNotBlank()) " · Error: ${stage.lastError}" else ""),
                        color = Color.LightGray,
                        fontSize = 10.sp
                    )
                }
                Text("PUBLISHERS", color = Color(0xFFB8C6D0), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                developerSnapshot.publishers.forEach { (name, status) ->
                    Text("$name — $status", color = Color.White, fontSize = 10.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("COPY REPORT", modifier = Modifier.clickable {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Oddly developer report", viewModel.developerReport()))
                    }, color = Color(0xFFB8D7E8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("RESET COUNTERS", modifier = Modifier.clickable {
                        viewModel.resetDeveloperMonitor()
                    }, color = Color(0xFFFFC58A), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("CLOSE", modifier = Modifier.clickable { developerOpen = false }, color = Color.White, fontSize = 11.sp)
                }
                Text("An operation running for 30 seconds or more is highlighted. Counters reset when the app process restarts.", color = Color.LightGray, fontSize = 9.sp)
            }
        }
        }
    }
}
