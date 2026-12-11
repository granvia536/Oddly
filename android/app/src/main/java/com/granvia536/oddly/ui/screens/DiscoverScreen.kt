package com.granvia536.oddly.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.AnalysisProgress
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.prefs.OddlySettings
import com.granvia536.oddly.domain.learning.RankedArticle
import com.granvia536.oddly.ui.components.ArticleDetailSheet
import com.granvia536.oddly.ui.components.ModelSetupCard
import com.granvia536.oddly.ui.components.SwipeDeck
import com.granvia536.oddly.ui.viewmodel.DiscoverStats

@Composable
fun DiscoverScreen(
    deck: List<RankedArticle>,
    stats: DiscoverStats,
    settings: OddlySettings,
    downloadState: ModelDownloadState,
    engineStatus: AiEngineStatus,
    analysisProgress: AnalysisProgress,
    isSyncingFeeds: Boolean,
    canUndo: Boolean,
    onSwipe: (ArticleEntity, Boolean) -> Unit,
    onUndo: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onCorrectTags: (articleId: String, subject: String, tone: String, humour: String) -> Unit,
    onSyncFeeds: () -> Unit,
    onAnalyzeMore: () -> Unit,
    onReplaySeen: () -> Unit,
    onStartModelDownload: (url: String, token: String) -> Unit,
    onCancelModelDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedDetail by remember { mutableStateOf<RankedArticle?>(null) }
    var openInEditMode by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        // Editorial Masthead Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Oddly",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                val subtitle = when {
                    analysisProgress.isRunning ->
                        "Curating with Gemma 3 1B (${analysisProgress.processedInBatch + 1}/${analysisProgress.totalInBatch})…"
                    isSyncingFeeds -> "Fetching legitimate publisher feeds…"
                    deck.isNotEmpty() -> "${deck.size} curious stories queued"
                    stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.ModelMissing ->
                        "${stats.pendingAiCount} stories awaiting local AI setup"
                    else -> "Curated entirely on-device"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isSyncingFeeds || analysisProgress.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(22.dp)
                            .padding(2.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onSyncFeeds, enabled = !isSyncingFeeds) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh feeds")
                }
            }
        }

        // Subtle on-device AI batch progress bar
        if (analysisProgress.isRunning && analysisProgress.totalInBatch > 0) {
            LinearProgressIndicator(
                progress = {
                    (analysisProgress.processedInBatch.toFloat() / analysisProgress.totalInBatch.toFloat())
                        .coerceIn(0.05f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(4.dp)
            )
            Spacer(Modifier.height(6.dp))
        }

        when {
            // Model missing & no curated articles yet -> Show clear Model Setup Screen
            downloadState !is ModelDownloadState.Ready && deck.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ModelSetupCard(
                        downloadState = downloadState,
                        engineStatus = engineStatus,
                        initialUrl = settings.modelDownloadUrl,
                        initialToken = settings.huggingFaceToken,
                        onStartDownload = onStartModelDownload,
                        onCancelDownload = onCancelModelDownload,
                        onImportLocalModel = onImportLocalModel
                    )

                    if (stats.pendingAiCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${stats.pendingAiCount} fresh RSS articles are downloaded and waiting in Room. Once Gemma 3 1B is verified, Oddly will filter out gloomy news and rank the best curiosities.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
            }

            // Active Swipe Deck
            deck.isNotEmpty() -> {
                SwipeDeck(
                    deck = deck,
                    canUndo = canUndo,
                    onSwipe = onSwipe,
                    onUndo = onUndo,
                    onToggleSave = onToggleSave,
                    onOpenDetails = {
                        openInEditMode = false
                        selectedDetail = it
                    },
                    onOpenEditTags = {
                        openInEditMode = true
                        selectedDetail = it
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Deck empty while model IS ready
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = when {
                                    analysisProgress.isRunning -> "Analyzing Stories Locally…"
                                    stats.pendingAiCount > 0 -> "${stats.pendingAiCount} Stories Ready for Local AI"
                                    else -> "You're All Caught Up"
                                },
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Text(
                                text = when {
                                    analysisProgress.isRunning ->
                                        "Gemma 3 1B is reading \"${analysisProgress.currentTitle.take(60)}\"…"
                                    stats.pendingAiCount > 0 ->
                                        "Tap below to analyze the next batch on-device with LiteRT-LM."
                                    else ->
                                        "Fetch fresh articles from your publishers or replay previously seen cards if you'd like another look."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (stats.pendingAiCount > 0 && !analysisProgress.isRunning) {
                                Button(
                                    onClick = onAnalyzeMore,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Curate Next Batch (${stats.pendingAiCount} pending)", fontWeight = FontWeight.SemiBold)
                                }
                            } else if (!analysisProgress.isRunning) {
                                Button(
                                    onClick = onSyncFeeds,
                                    enabled = !isSyncingFeeds,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Fetch New Stories")
                                }
                                if (stats.totalSwipeCount > 0) {
                                    OutlinedButton(
                                        onClick = onReplaySeen,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Outlined.Replay, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Replay Seen Stories")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedDetail?.let { current ->
        val freshRanked = deck.firstOrNull { it.article.id == current.article.id } ?: current
        ArticleDetailSheet(
            ranked = freshRanked,
            startInEditMode = openInEditMode,
            onDismiss = { selectedDetail = null },
            onToggleSave = { onToggleSave(freshRanked.article) },
            onCorrectTags = { subj, tone, humour ->
                onCorrectTags(freshRanked.article.id, subj, tone, humour)
            }
        )
    }
}
