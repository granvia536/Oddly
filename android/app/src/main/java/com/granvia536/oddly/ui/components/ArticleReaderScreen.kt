package com.granvia536.oddly.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.granvia536.oddly.data.db.ArticleEntity
import kotlinx.coroutines.CancellationException

@Composable
fun ArticleReaderScreen(
    article: ArticleEntity,
    onDismiss: () -> Unit,
    onLoadArticleText: suspend (String) -> String
) {
    var articleText by remember(article.id) { mutableStateOf<String?>(null) }
    var loadError by remember(article.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(article.id) { mutableStateOf(true) }

    LaunchedEffect(article.id, article.url) {
        isLoading = true
        articleText = null
        loadError = null
        try {
            articleText = onLoadArticleText(article.url)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadError = error.message ?: "The full article text is not available."
        } finally {
            isLoading = false
        }
    }

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color(0xFF202020)
                    )
                }
            }

            Text(
                text = article.title,
                color = Color(0xFF171717),
                fontSize = 27.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold
            )

            if (article.aiProcessed && !article.aiExcluded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF1EFE8))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(
                        text = "ODDLY CLASSIFICATION",
                        color = Color(0xFF55534A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    ReaderClassificationRow("Main subject", article.effectiveSubject)
                    if (article.subcategories.isNotEmpty()) {
                        ReaderClassificationRow(
                            "Also covers",
                            article.subcategories.joinToString(" · ")
                        )
                    }
                    ReaderClassificationRow("Editorial tone", article.effectiveTone)
                    ReaderClassificationRow("Humour", article.effectiveHumour)
                    if (article.qualities.isNotEmpty()) {
                        ReaderClassificationRow("Qualities", article.qualities.joinToString(" · "))
                    }
                    ReaderClassificationRow(
                        "Unusualness",
                        "${(article.aiUnusualnessScore.coerceIn(0f, 1f) * 100).toInt()}%"
                    )
                }
            }

            when {
                isLoading -> Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFF55534A))
                }

                articleText != null -> Text(
                    text = articleText.orEmpty(),
                    color = Color(0xFF252525),
                    fontSize = 17.sp,
                    lineHeight = 28.sp
                )

                else -> Text(
                    text = loadError ?: "The full article text is not available.",
                    color = Color(0xFF555555),
                    fontSize = 16.sp,
                    lineHeight = 25.sp
                )
            }
        }
    }
}


@Composable
private fun ReaderClassificationRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = Color(0xFF66645D),
            fontSize = 14.sp,
            modifier = Modifier.weight(0.9f)
        )
        Text(
            text = value,
            color = Color(0xFF202020),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1.1f)
        )
    }
}
