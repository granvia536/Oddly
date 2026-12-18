package com.granvia536.oddly.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.granvia536.oddly.LivingGradientBackground
import com.granvia536.oddly.data.db.ArticleEntity
import kotlinx.coroutines.CancellationException

@Composable
fun ArticleReaderScreen(
    article: ArticleEntity,
    darkMode: Boolean,
    onDismiss: () -> Unit,
    onLoadArticleText: suspend (String) -> String,
    onArticleRead: (String) -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onSwipe: (ArticleEntity, Boolean) -> Unit,
) {
    var articleText by remember(article.id) { mutableStateOf<String?>(null) }
    var loadError by remember(article.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(article.id) { mutableStateOf(true) }
    var isSaved by remember(article.id) { mutableStateOf(article.isSaved) }
    var horizontalDrag by remember(article.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(article.id, article.isSaved) {
        isSaved = article.isSaved
    }

    LaunchedEffect(article.id, article.url) {
        isLoading = true
        articleText = null
        loadError = null
        try {
            val loadedText = onLoadArticleText(article.url)
            articleText = loadedText
            if (loadedText.isNotBlank()) onArticleRead(article.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadError = error.message ?: "The full article text is not available."
        } finally {
            isLoading = false
        }
    }

    val pageBrush = if (darkMode) LivingGradientBackground(darken = 0.5f) else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White, Color.White))
    val titleColor = if (darkMode) Color.White else Color(0xFF171717)
    val bodyColor = if (darkMode) Color(0xFFE0E0E0) else Color(0xFF252525)
    val mutedColor = if (darkMode) Color(0xFFBDBDBD) else Color(0xFF555555)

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
                .graphicsLayer {
                    translationX = horizontalDrag
                    rotationZ = if (size.width > 0f) (horizontalDrag / size.width) * 5f else 0f
                }
                .pointerInput(article.id, article.swipeState) {
                    if (article.swipeState != ArticleEntity.SWIPE_LIKED) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val voteThreshold = size.width * 0.28f
                                val vote = when {
                                    horizontalDrag > voteThreshold -> true
                                    horizontalDrag < -voteThreshold -> false
                                    else -> null
                                }
                                horizontalDrag = 0f
                                if (vote != null) {
                                    onSwipe(article, vote)
                                    onDismiss()
                                }
                            },
                            onDragCancel = { horizontalDrag = 0f },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                horizontalDrag += amount
                            }
                        )
                    }
                }
                .background(pageBrush)
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(1.dp),
                    modifier = Modifier.clickable(onClick = onDismiss)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.padding(8.dp).size(25.dp)
                    )
                }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    onToggleSave(article.copy(isSaved = isSaved))
                    isSaved = !isSaved
                }) {
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isSaved) "Remove bookmark" else "Bookmark article",
                        tint = Color.White,
                        modifier = Modifier.size(25.dp)
                    )
                }
            }

            Text(
                text = article.title,
                color = titleColor,
                fontSize = 27.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold
            )

            if (article.keywords.isNotEmpty()) {
                Text(
                    text = "KEYWORDS  ·  " + article.keywords.joinToString("  ·  "),
                    color = mutedColor,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            when {
                isLoading -> Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = titleColor)
                }

                articleText != null -> Text(
                    text = articleText.orEmpty(),
                    color = bodyColor,
                    fontSize = 17.sp,
                    lineHeight = 28.sp
                )

                else -> Text(
                    text = loadError ?: "The full article text is not available.",
                    color = mutedColor,
                    fontSize = 16.sp,
                    lineHeight = 25.sp
                )
            }
        }
    }
}
