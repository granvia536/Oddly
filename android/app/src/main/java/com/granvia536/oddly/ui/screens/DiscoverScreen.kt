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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.AnalysisProgress
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.data.prefs.OddlySettings
import com.granvia536.oddly.domain.learning.RankedArticle
import com.granvia536.oddly.ui.components.ArticleReaderScreen
import com.granvia536.oddly.ui.components.SwipeDeck
import com.granvia536.oddly.ui.viewmodel.DiscoverStats

@Composable
fun DiscoverScreen(
    deck: List<RankedArticle>,
    sources: List<FeedSourceEntity>,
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
    onArticleSeen: (String) -> Unit,
    onArticleRead: (String) -> Unit,
    onSyncFeeds: () -> Unit,
    onAnalyzeMore: () -> Unit,
    onReplaySeen: () -> Unit,
    onStartModelDownload: (url: String, token: String) -> Unit,
    onCancelModelDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    onLoadArticleText: suspend (String) -> String,
    modifier: Modifier = Modifier
) {
    var selectedDetail by remember { mutableStateOf<RankedArticle?>(null) }
    var selectedDetailDeck by remember { mutableStateOf<List<RankedArticle>>(emptyList()) }

    val headerStatus = when {
        deck.isNotEmpty() -> "${deck.size} stories ready"
        isSyncingFeeds -> "Fetching new stories…"
        stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.ModelMissing ->
            "${stats.pendingAiCount} stories ready"
        else -> "Finding stories…"
    }

    Column(modifier = modifier.fillMaxSize()) {
        when {
            // Model missing & no curated articles yet -> Show clear Model Setup Screen            // Active Swipe Deck
            deck.isNotEmpty() -> {
                SwipeDeck(
                    deck = deck,
                    sources = sources,
                    canUndo = canUndo,
                    onSwipe = onSwipe,
                    onUndo = onUndo,
                    onToggleSave = onToggleSave,
                    onArticleSeen = onArticleSeen,
                    onOpenDetails = { item, readerOrder ->
                        selectedDetailDeck = readerOrder
                        selectedDetail = item
                    },
                    headerStatus = headerStatus,
                    isSyncingFeeds = isSyncingFeeds,
                    onSyncFeeds = onSyncFeeds,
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = when {
                                analysisProgress.isRunning -> "Getting stories ready…"
                                stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.ModelMissing ->
                                    "${stats.pendingAiCount} Stories Waiting for Gemma"
                                stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.Error ->
                                    "Gemma Could Not Start"
                                stats.pendingAiCount > 0 -> "${stats.pendingAiCount} Stories Waiting for Gemma"
                                else -> "You're All Caught Up"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = when {
                                analysisProgress.isRunning ->
                                    "New stories will appear here as soon as they are downloaded."
                                stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.ModelMissing ->
                                    "Import your .litertlm model in Settings. Oddly will extract four keywords from articles automatically once Gemma is ready."
                                stats.pendingAiCount > 0 && engineStatus is AiEngineStatus.Error ->
                                    (engineStatus as AiEngineStatus.Error).message
                                stats.pendingAiCount > 0 ->
                                    "Gemma is extracting four keywords from publisher articles. Stories appear here after keyword extraction and image preparation."
                                else ->
                                    "Fetch fresh articles from your publishers or replay previously seen cards if you'd like another look."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.86f)
                        )

                        if (stats.pendingAiCount > 0 && !analysisProgress.isRunning) {
                            Button(
                                onClick = if (engineStatus is AiEngineStatus.ModelMissing) onImportLocalModel else onAnalyzeMore,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(1.dp)
                            ) {
                                Text(
                                    if (engineStatus is AiEngineStatus.ModelMissing) "Import Gemma Model"
                                    else "Retry Keyword Extraction",
                                    fontWeight = FontWeight.SemiBold
                                )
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

    selectedDetail?.let { current ->
        val readerIndex = selectedDetailDeck.indexOfFirst { it.article.id == current.article.id }
        val freshRanked = deck.firstOrNull { it.article.id == current.article.id } ?: current
        ArticleReaderScreen(
            article = freshRanked.article,
            darkMode = settings.darkArticleReader,
            onDismiss = { selectedDetail = null },
            onLoadArticleText = onLoadArticleText,
            onArticleRead = onArticleRead,
            onToggleSave = onToggleSave,
            canGoPrevious = readerIndex > 0,
            canGoNext = readerIndex >= 0 && readerIndex < selectedDetailDeck.lastIndex,
            onPrevious = {
                if (readerIndex > 0) selectedDetail = selectedDetailDeck[readerIndex - 1]
            },
            onNext = {
                if (readerIndex >= 0 && readerIndex < selectedDetailDeck.lastIndex) {
                    selectedDetail = selectedDetailDeck[readerIndex + 1]
                }
            }
        )
    }
}
