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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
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
    onAddStrictContentExclusions: (List<String>) -> Unit,
    onUndo: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onMarkRead: (ArticleEntity) -> Unit,
    onCorrectTags: (articleId: String, subject: String, tone: String, humour: String) -> Unit,
    onSyncFeeds: () -> Unit,
    onAnalyzeMore: () -> Unit,
    onReplaySeen: () -> Unit,
    onStartModelDownload: (url: String, token: String) -> Unit,
    onCancelModelDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    onLoadArticleText: suspend (ArticleEntity) -> String,
    onRetryArticleText: suspend (ArticleEntity) -> String,
    modifier: Modifier = Modifier
) {
    var selectedDetail by remember { mutableStateOf<RankedArticle?>(null) }
    var openInEditMode by remember { mutableStateOf(false) }
    var pendingReviewArticle by remember { mutableStateOf<ArticleEntity?>(null) }
    var selectedExclusionKeywords by remember { mutableStateOf<Set<String>>(emptySet()) }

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
                    onSwipe = { article, liked ->
                        onSwipe(article, liked)
                        if (!liked) {
                            pendingReviewArticle = article
                            selectedExclusionKeywords = emptySet()
                        }
                    },
                    onUndo = onUndo,
                    onToggleSave = onToggleSave,
                    onMarkRead = onMarkRead,
                    onOpenDetails = {
                        openInEditMode = false
                        selectedDetail = it
                    },
                    onOpenEditTags = {
                        openInEditMode = true
                        selectedDetail = it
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
                                stats.pendingAiCount > 0 -> "${stats.pendingAiCount} Stories Waiting for Local Rules"
                                else -> "You're All Caught Up"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = when {
                                analysisProgress.isRunning ->
                                    "New stories will appear here as soon as they are downloaded."
                                stats.pendingAiCount > 0 ->
                                    "Tap below to process the next batch using local Kotlin rules."
                                else ->
                                    "Fetch fresh articles from your publishers or replay previously seen cards if you'd like another look."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.86f)
                        )

                        if (stats.pendingAiCount > 0 && !analysisProgress.isRunning) {
                            Button(
                                onClick = onAnalyzeMore,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(1.dp)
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


    pendingReviewArticle?.let { article ->
        AlertDialog(
            onDismissRequest = { pendingReviewArticle = null },
            title = { Text("Exclude keywords?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Choose keywords from this disliked article to add to your strict content exclusion list.")
                    if (article.keywords.isEmpty()) {
                        Text("No extracted keywords are available for this article.")
                    } else {
                        article.keywords.distinct().forEach { keyword ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = keyword in selectedExclusionKeywords,
                                    onCheckedChange = { checked ->
                                        selectedExclusionKeywords = if (checked) selectedExclusionKeywords + keyword
                                        else selectedExclusionKeywords - keyword
                                    }
                                )
                                Text(keyword)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedExclusionKeywords.isNotEmpty(),
                    onClick = {
                        onAddStrictContentExclusions(selectedExclusionKeywords.toList())
                        pendingReviewArticle = null
                    }
                ) { Text("Add selected") }
            },
            dismissButton = { TextButton(onClick = { pendingReviewArticle = null }) { Text("Cancel") } }
        )
    }

    selectedDetail?.let { current ->
        val freshRanked = deck.firstOrNull { it.article.id == current.article.id } ?: current
        ArticleReaderScreen(
            article = freshRanked.article,
            darkMode = settings.darkArticleReader,
            onDismiss = { selectedDetail = null },
            onToggleSave = onToggleSave,
            onLoadArticleText = onLoadArticleText,
            onRetryArticleText = onRetryArticleText
        )
    }
}
