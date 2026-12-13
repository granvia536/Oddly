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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    // Six closely related palettes, each with seven colour stops.
    // The extra slate, sage, stone, taupe and warm-brown shades give
    // the gradient more depth without introducing bright or harsh colours.
    val palettes = listOf(
        listOf(
            Color(0xFF5D7079), Color(0xFF65777A), Color(0xFF68736F),
            Color(0xFF62665D), Color(0xFF62584D), Color(0xFF51463B),
            Color(0xFF342F27)
        ),
        listOf(
            Color(0xFF667783), Color(0xFF6D777A), Color(0xFF70766D),
            Color(0xFF68685D), Color(0xFF66594F), Color(0xFF55483D),
            Color(0xFF40372F)
        ),
        listOf(
            Color(0xFF626B78), Color(0xFF69727A), Color(0xFF6C706B),
            Color(0xFF625F55), Color(0xFF5D5148), Color(0xFF4D433A),
            Color(0xFF39332D)
        ),
        listOf(
            Color(0xFF6B7478), Color(0xFF717A75), Color(0xFF73766B),
            Color(0xFF69665A), Color(0xFF65574B), Color(0xFF55463A),
            Color(0xFF3D342D)
        ),
        listOf(
            Color(0xFF5F707D), Color(0xFF687782), Color(0xFF6D756F),
            Color(0xFF68685E), Color(0xFF695B50), Color(0xFF574A40),
            Color(0xFF3B342F)
        ),
        listOf(
            Color(0xFF68757B), Color(0xFF707A78), Color(0xFF74766E),
            Color(0xFF6B665B), Color(0xFF66564B), Color(0xFF51453C),
            Color(0xFF38312C)
        )
    )
    val segment = phase.toInt().coerceIn(0, palettes.lastIndex)
    val fraction = phase - segment
    val next = (segment + 1) % palettes.size
    val stops = listOf(0.0f, 0.16f, 0.32f, 0.5f, 0.68f, 0.84f, 1.0f)
    val colorStops = stops.mapIndexed { index, position ->
        position to lerp(palettes[segment][index], palettes[next][index], fraction)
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
    val isSyncingFeeds by viewModel.isSyncingFeeds.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OddlyTab.DISCOVER) }
    val snackbarHostState = remember { SnackbarHostState() }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalModel(uri)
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
                    onSetLanguageFilter = viewModel::setLanguageFilter,
                    onSetRefreshInterval = viewModel::setRefreshIntervalHours,
                    onSetBackendPref = viewModel::setBackendPreference,
                    onUpdateExclusions = { pol, war, dis, cri, fin, kw ->
                        viewModel.updateExclusions(pol, war, dis, cri, fin, kw)
                    },
                    onReanalyzeAll = viewModel::reanalyzeAllWithUpdatedRules,
                    onStartModelDownload = viewModel::startModelDownload,
                    onCancelModelDownload = viewModel::cancelModelDownload,
                    onImportLocalModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
                    onDeleteModel = viewModel::deleteModel,
                    onRunSelfTest = viewModel::runAiSelfTest,
                    modifier = contentModifier
                )
            }
        }
        }
    }
}
