package com.granvia536.oddly.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.domain.learning.RankedArticle
import com.granvia536.oddly.ui.theme.DislikeCrimson
import com.granvia536.oddly.ui.theme.LikeGreen
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun SwipeDeck(
    deck: List<RankedArticle>,
    canUndo: Boolean,
    onSwipe: (ArticleEntity, Boolean) -> Unit,
    onUndo: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onOpenDetails: (RankedArticle) -> Unit,
    onOpenEditTags: (RankedArticle) -> Unit,
    modifier: Modifier = Modifier
) {
    val topItem = deck.firstOrNull() ?: return
    val nextItem = deck.getOrNull(1)

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val swipeThresholdPx = screenWidthPx * 0.28f

    val offsetX = remember(topItem.article.id) { Animatable(0f) }
    var isAnimatingOut by remember(topItem.article.id) { mutableStateOf(false) }

    LaunchedEffect(topItem.article.id) {
        offsetX.snapTo(0f)
        isAnimatingOut = false
    }

    fun triggerSwipe(liked: Boolean) {
        if (isAnimatingOut) return
        isAnimatingOut = true
        scope.launch {
            val targetX = if (liked) screenWidthPx * 1.35f else -screenWidthPx * 1.35f
            offsetX.animateTo(
                targetValue = targetX,
                animationSpec = tween(durationMillis = 230)
            )
            onSwipe(topItem.article, liked)
        }
    }

    val dragProgress = (abs(offsetX.value) / swipeThresholdPx).coerceIn(0f, 1f)

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (nextItem != null) {
                val nextScale = 0.94f + (0.06f * dragProgress)
                val nextAlpha = 0.65f + (0.35f * dragProgress)
                EditorialArticleCard(
                    ranked = nextItem,
                    onClick = {},
                    onReadOriginal = {},
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(nextScale)
                        .alpha(nextAlpha)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(offsetX.value.roundToInt(), (abs(offsetX.value) * 0.06f).roundToInt()) }
                    .rotate((offsetX.value / screenWidthPx) * 11f)
                    .pointerInput(topItem.article.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (isAnimatingOut) return@detectHorizontalDragGestures
                                when {
                                    offsetX.value > swipeThresholdPx -> triggerSwipe(true)
                                    offsetX.value < -swipeThresholdPx -> triggerSwipe(false)
                                    else -> scope.launch {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                if (!isAnimatingOut) {
                                    scope.launch { offsetX.animateTo(0f) }
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (isAnimatingOut) return@detectHorizontalDragGestures
                                change.consume()
                                scope.launch {
                                    offsetX.snapTo(offsetX.value + dragAmount)
                                }
                            }
                        )
                    }
            ) {
                EditorialArticleCard(
                    ranked = topItem,
                    onClick = { onOpenDetails(topItem) },
                    onReadOriginal = { /* handled inside card button */ },
                    modifier = Modifier.fillMaxSize()
                )

                // Stamp overlay during swipe
                if (abs(offsetX.value) > 28f) {
                    val isRight = offsetX.value > 0f
                    val stampColor = if (isRight) LikeGreen else DislikeCrimson
                    val stampText = if (isRight) "ODDLY GOOD" else "NOT FOR ME"
                    Surface(
                        color = stampColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(3.dp, stampColor),
                        modifier = Modifier
                            .align(if (isRight) Alignment.TopStart else Alignment.TopEnd)
                            .padding(24.dp)
                            .rotate(if (isRight) -12f else 12f)
                            .alpha((abs(offsetX.value) / (swipeThresholdPx * 0.8f)).coerceIn(0f, 1f))
                    ) {
                        Text(
                            text = stampText,
                            color = stampColor,
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Action Bar below the card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Undo
            FilledIconButton(
                onClick = onUndo,
                enabled = canUndo && !isAnimatingOut,
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Outlined.Undo, contentDescription = "Undo last swipe", modifier = Modifier.size(20.dp))
            }

            // Dislike (Swipe Left)
            FilledIconButton(
                onClick = { triggerSwipe(false) },
                enabled = !isAnimatingOut,
                modifier = Modifier.size(62.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = DislikeCrimson.copy(alpha = 0.14f),
                    contentColor = DislikeCrimson
                )
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Dislike story", modifier = Modifier.size(30.dp))
            }

            // Save Bookmark
            FilledIconButton(
                onClick = { onToggleSave(topItem.article) },
                modifier = Modifier.size(46.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (topItem.article.isSaved) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (topItem.article.isSaved) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            ) {
                Icon(
                    imageVector = if (topItem.article.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = "Save story",
                    modifier = Modifier.size(22.dp)
                )
            }

            // Like (Swipe Right)
            FilledIconButton(
                onClick = { triggerSwipe(true) },
                enabled = !isAnimatingOut,
                modifier = Modifier.size(62.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = LikeGreen.copy(alpha = 0.16f),
                    contentColor = LikeGreen
                )
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = "Like story", modifier = Modifier.size(29.dp))
            }

            // Correct AI tags
            FilledIconButton(
                onClick = { onOpenEditTags(topItem) },
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = "Correct AI category", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorialArticleCard(
    ranked: RankedArticle,
    onClick: () -> Unit,
    onReadOriginal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val article = ranked.article

    Card(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1816)),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Hero Photograph or Editorial Pattern Fallback
            if (!article.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(article.imageUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = article.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF2B5B4E), Color(0xFF1F2833), Color(0xFF5A2A1B))
                            )
                        )
                )
            }

            // Top and Bottom Editorial Scrim Gradients
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.45f),
                            0.28f to Color.Transparent,
                            0.48f to Color.Black.copy(alpha = 0.28f),
                            0.74f to Color.Black.copy(alpha = 0.80f),
                            1.0f to Color.Black.copy(alpha = 0.94f)
                        )
                    )
            )

            // Top Editorial Masthead Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.56f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                ) {
                    Text(
                        text = article.publisherName.uppercase(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        letterSpacing = 1.1.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${(article.aiUnusualnessScore * 100).toInt()}% ODD",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            // Bottom Story Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EditorialTagBadge(text = article.effectiveSubject, highlighted = true)
                    EditorialTagBadge(text = article.effectiveTone)
                    if (!article.effectiveHumour.equals("None", ignoreCase = true)) {
                        EditorialTagBadge(text = "${article.effectiveHumour} humour")
                    }
                }

                Text(
                    text = article.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )

                if (article.description.isNotBlank()) {
                    Text(
                        text = article.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.86f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Clear indication of WHY this article was recommended
                Surface(
                    color = Color.White.copy(alpha = 0.13f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = Color(0xFFFFD8C2),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = ranked.recommendationReason,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontStyle = FontStyle.Italic,
                                fontSize = 12.5.sp
                            ),
                            color = Color(0xFFFDF5EE),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Direct Read Original Article Link + Details hint
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.clickable {
                            CustomTabHelper.openUrl(context, article.url)
                            onReadOriginal()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "READ ORIGINAL ARTICLE",
                                color = Color(0xFF1A1816),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = Icons.Outlined.OpenInNew,
                                contentDescription = null,
                                tint = Color(0xFF1A1816),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Text(
                        text = "Tap card for AI notes",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorialTagBadge(
    text: String,
    highlighted: Boolean = false
) {
    Surface(
        color = if (highlighted) Color(0xFFD94E28).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.18f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}
