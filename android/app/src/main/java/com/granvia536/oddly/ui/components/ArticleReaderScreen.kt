package com.granvia536.oddly.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.granvia536.oddly.LivingGradientBackground
import com.granvia536.oddly.data.db.ArticleEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@Composable
fun ArticleReaderScreen(
    article: ArticleEntity,
    darkMode: Boolean,
    onDismiss: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onLoadArticleText: suspend (ArticleEntity) -> String,
    onRetryArticleText: suspend (ArticleEntity) -> String
) {
    var articleText by remember(article.id) { mutableStateOf<String?>(null) }
    var loadError by remember(article.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(article.id) { mutableStateOf(true) }
    var isRetrying by remember(article.id) { mutableStateOf(false) }
    var retryError by remember(article.id) { mutableStateOf<String?>(null) }
    var isFullTextSaved by remember(article.id) {
        mutableStateOf(article.offlineTextStatus == "DOWNLOADED")
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(article.id, article.url) {
        isLoading = true
        articleText = null
        loadError = null
        try {
            val cachedText = article.offlineText?.takeIf { it.isNotBlank() }
            articleText = if (cachedText?.contains("[[ODDLY_IMAGES_CHECKED]]") == true) {
                cachedText
            } else {
                try {
                    onLoadArticleText(article)
                } catch (error: Exception) {
                    cachedText ?: throw error
                }
            }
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
                .background(pageBrush)
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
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
                Surface(
                    color = Color.Black.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(1.dp),
                    modifier = Modifier.clickable { onToggleSave(article) }
                ) {
                    Icon(
                        imageVector = if (article.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (article.isSaved) "Remove bookmark" else "Bookmark article",
                        tint = Color.White,
                        modifier = Modifier.padding(8.dp).size(25.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "EXTRACTED KEYWORDS",
                    color = mutedColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = article.keywords.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                        ?: "No keywords extracted yet",
                    color = mutedColor,
                    fontSize = 14.sp,
                    lineHeight = 21.sp
                )
            }

            Text(
                text = article.title,
                color = titleColor,
                fontSize = 27.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold
            )

            when {
                isLoading -> Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = titleColor)
                }

                articleText != null -> {
                    if (article.offlineTextStatus == "SUMMARY_ONLY" && !isFullTextSaved) {
                        Text(
                            text = "OFFLINE PREVIEW · Full publisher text could not be saved",
                            color = mutedColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        TextButton(
                            enabled = !isRetrying,
                            onClick = {
                                scope.launch {
                                    isRetrying = true
                                    retryError = null
                                    try {
                                        articleText = onRetryArticleText(article)
                                        isFullTextSaved = true
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        retryError = error.message
                                            ?: "The publisher could not provide the full article."
                                    } finally {
                                        isRetrying = false
                                    }
                                }
                            }
                        ) {
                            if (isRetrying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = titleColor,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("RETRY FULL TEXT", color = titleColor, fontWeight = FontWeight.Bold)
                            }
                        }
                        retryError?.let { message ->
                            Text(
                                text = "Retry failed: $message",
                                color = mutedColor,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                    ArticleBodyWithImages(
                        content = articleText.orEmpty(),
                        excludedImageUrl = article.imageUrl,
                        textColor = bodyColor
                    )
                }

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

@Composable
private fun ArticleBodyWithImages(
    content: String,
    excludedImageUrl: String?,
    textColor: Color
) {
    val marker = remember { Regex("""\[\[ODDLY_IMAGE:(https?://[^\]]+)\]\]""") }
    val parts = remember(content, excludedImageUrl) {
        val cleanContent = content.replace("[[ODDLY_IMAGES_CHECKED]]", "").trim()
        buildList {
            var cursor = 0
            marker.findAll(cleanContent).forEach { match ->
                val preceding = cleanContent.substring(cursor, match.range.first).trim()
                if (preceding.isNotBlank()) add(ArticleBodyPart.Text(preceding))
                val imageUrl = match.groupValues[1]
                if (!imageUrl.equals(excludedImageUrl, ignoreCase = true)) {
                    add(ArticleBodyPart.Image(imageUrl))
                }
                cursor = match.range.last + 1
            }
            val trailing = cleanContent.substring(cursor).trim()
            if (trailing.isNotBlank()) add(ArticleBodyPart.Text(trailing))
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        parts.forEach { part ->
            when (part) {
                is ArticleBodyPart.Text -> Text(
                    text = part.value,
                    color = textColor,
                    fontSize = 17.sp,
                    lineHeight = 28.sp
                )
                is ArticleBodyPart.Image -> AsyncImage(
                    model = part.url,
                    contentDescription = "Photograph from the original article",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .background(Color.Black.copy(alpha = 0.06f))
                )
            }
        }
    }
}

private sealed interface ArticleBodyPart {
    data class Text(val value: String) : ArticleBodyPart
    data class Image(val url: String) : ArticleBodyPart
}
