package com.granvia536.oddly.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.domain.learning.RankedArticle
import com.granvia536.oddly.ui.theme.DislikeCrimson
import com.granvia536.oddly.ui.theme.LikeGreen
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun interleavePublishers(deck: List<RankedArticle>): List<RankedArticle> {
    if (deck.size < 2) return deck

    val remaining = deck.toMutableList()
    val result = ArrayList<RankedArticle>(deck.size)
    var previousPublisher: String? = null

    while (remaining.isNotEmpty()) {
        val nextIndex = remaining.indexOfFirst {
            it.article.publisherName != previousPublisher
        }.let { index ->
            if (index >= 0) index else 0
        }
        val next = remaining.removeAt(nextIndex)
        result += next
        previousPublisher = next.article.publisherName
    }

    return result
}

@Composable
private fun mutedAnimatedGradient(): Brush {
    val transition = rememberInfiniteTransition(label = "mutedGradient")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mutedGradientProgress"
    )
    val top = lerp(Color(0xFF5D7079), Color(0xFF68736F), progress)
    val middle = lerp(Color(0xFF55534A), Color(0xFF62584D), progress)
    val bottom = lerp(Color(0xFF342F27), Color(0xFF40372F), progress)
    return Brush.verticalGradient(
        colorStops = arrayOf(0.0f to top, 0.48f to middle, 1.0f to bottom)
    )
}

@Composable
fun SwipeDeck(
    deck: List<RankedArticle>,
    sources: List<FeedSourceEntity>,
    canUndo: Boolean,
    onSwipe: (ArticleEntity, Boolean) -> Unit,
    onUndo: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onOpenDetails: (RankedArticle) -> Unit,
    onOpenEditTags: (RankedArticle) -> Unit,
    headerStatus: String,
    isSyncingFeeds: Boolean,
    onSyncFeeds: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf("RSS") }
    val sourceById = remember(sources) { sources.associateBy { it.id } }
    fun sourceCategory(article: ArticleEntity): String {
        val source = sourceById[article.publisherId] ?: return "RSS"
        val identity = "${source.id} ${source.name} ${source.publisher} ${source.feedUrl}".lowercase()
        return when {
            "reddit.com" in identity || "reddit" in identity -> "Removed"
            "instagram.com" in identity || "instagram" in identity -> "Instagram"
            else -> "RSS"
        }
    }
    // Keep publishers mixed in the visible deck. Treat different feeds from the
    // same publisher as one publisher, using the name shown on the article card.
    val categoryDeck = deck.filter { sourceCategory(it.article) == selectedCategory }
    val distinctPublisherCount = categoryDeck
        .map { it.article.publisherName.trim().lowercase() }
        .filter { it.isNotBlank() }
        .distinct()
        .size

    // Articles remain in the database with swipeState = 0 while we wait for
    // another publisher. They become eligible automatically when one arrives.
    val filteredDeck = if (distinctPublisherCount >= 2) {
        interleavePublishers(categoryDeck)
    } else {
        emptyList()
    }
    val categories = listOf("RSS", "Instagram")
    var displayedArticleId by remember(selectedCategory) { mutableStateOf<String?>(null) }
    val topItem = filteredDeck.firstOrNull { it.article.id == displayedArticleId }
        ?: filteredDeck.firstOrNull()
    if (topItem == null) {
        Box(
            modifier = modifier.fillMaxSize().background(
                mutedAnimatedGradient()
            ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    categories.forEach { category ->
                        Column(
                            modifier = Modifier.weight(1f).clickable { selectedCategory = category }
                                .padding(horizontal = 2.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                category,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = if (selectedCategory == category) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.size(6.dp))
                            if (selectedCategory == category) {
                                Box(Modifier.width(30.dp).height(2.dp).background(Color.White, CircleShape))
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "No $selectedCategory stories available",
                    color = Color.White,
                    fontSize = 16.sp
                )
                Text(
                    if (selectedCategory == "Instagram") {
                        "Instagram posts need an Instagram-compatible feed to be connected in Sources"
                    } else {
                        "Stories will appear when at least two different publishers have articles. Your existing stories are being kept."
                    },
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Spacer(Modifier.weight(1f))

            }
        }
        return
    }
    LaunchedEffect(topItem.article.id) {
        displayedArticleId = topItem.article.id
    }
    val context = LocalContext.current

    // Fetch the next three card images into Coil's cache before the user swipes to them.
    LaunchedEffect(topItem.article.id, filteredDeck) {
        filteredDeck.drop(1).take(3)
            .mapNotNull { it.article.imageUrl?.takeIf(String::isNotBlank) }
            .distinct()
            .forEach { url ->
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .build()
                )
            }
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val swipeThresholdPx = screenWidthPx * 0.28f
    val offsetX = remember(topItem.article.id) { Animatable(0f) }
    var isAnimatingOut by remember(topItem.article.id) { mutableStateOf(false) }
    var isInfoPanelOpen by remember { mutableStateOf(false) }

    LaunchedEffect(topItem.article.id) {
        offsetX.snapTo(0f)
        isAnimatingOut = false
    }

    fun triggerSwipe(liked: Boolean) {
        if (isAnimatingOut) return
        isAnimatingOut = true
        scope.launch {
            offsetX.animateTo(
                targetValue = if (liked) -screenWidthPx * 1.35f else screenWidthPx * 1.35f,
                animationSpec = tween(230)
            )
            onSwipe(topItem.article, liked)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .offset { IntOffset(offsetX.value.roundToInt(), 0) }
            .rotate((offsetX.value / screenWidthPx) * 5f)
            .pointerInput(topItem.article.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (isAnimatingOut) return@detectHorizontalDragGestures
                        when {
                            offsetX.value > swipeThresholdPx -> triggerSwipe(false)
                            offsetX.value < -swipeThresholdPx -> triggerSwipe(true)
                            else -> scope.launch {
                                offsetX.animateTo(
                                    0f,
                                    spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        if (!isAnimatingOut) scope.launch { offsetX.animateTo(0f) }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (!isAnimatingOut) {
                            change.consume()
                            scope.launch { offsetX.snapTo(offsetX.value + dragAmount) }
                        }
                    }
                )
            }
    ) {
        FullScreenArticleArtwork(ranked = topItem, onClick = { onOpenDetails(topItem) })

        // Contrast gradients preserve legibility over both bright and dark photographs.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.48f),
                        0.16f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.76f to Color.Black.copy(alpha = 0.48f),
                        1f to Color.Black.copy(alpha = 0.94f)
                    )
                )
        )

        AnimatedVisibility(
            visible = isInfoPanelOpen,
            enter = slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(240)),
            exit = slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(200)),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(1.dp),
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .fillMaxHeight(0.34f)
                    .clip(RoundedCornerShape(1.dp))
            ) {
                Box {
                    if (!topItem.article.imageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = topItem.article.imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().blur(26.dp)
                        )
                    } else {
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    0.0f to Color(0xFF5D7079),
                                    0.48f to Color(0xFF55534A),
                                    1.0f to Color(0xFF342F27)
                                )
                            ).blur(26.dp)
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth()
                            .background(
                                if (headerStatus.startsWith("Curating with Gemma")) {
                                    Color.Black.copy(alpha = 0.50f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Oddly: Gives me News that I want to read", color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                        Text(headerStatus, color = Color.White.copy(alpha = 0.86f), fontSize = 13.sp)
                        if (isSyncingFeeds) LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(), color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.20f)
                        )
                        Text("Refresh stories  ↻", color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onSyncFeeds(); isInfoPanelOpen = false }
                                .padding(top = 3.dp))
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            categories.forEach { category ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { selectedCategory = category }
                        .padding(horizontal = 2.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = category,
                        color = Color.White.copy(alpha = if (selectedCategory == category) 1f else 0.82f),
                        fontSize = 11.sp,
                        fontWeight = if (selectedCategory == category) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.size(7.dp))
                    if (selectedCategory == category) {
                        Box(
                            Modifier
                                .width(30.dp)
                                .height(2.dp)
                                .background(Color.White, CircleShape)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 9.dp)
                .padding(top = 34.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RailAction(
                icon = Icons.Outlined.Menu,
                contentDescription = "Load stories",
                onClick = { isInfoPanelOpen = !isInfoPanelOpen }
            )
            RailAction(
                icon = if (topItem.article.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = if (topItem.article.isSaved) "Remove bookmark" else "Bookmark article",
                onClick = { onToggleSave(topItem.article) }
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.84f)
                .clickable { onOpenDetails(topItem) }
                .padding(start = 18.dp, end = 8.dp, bottom = 82.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = topItem.article.title,
                color = Color.White,
                fontSize = 23.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = topItem.article.publisherName,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }



        if (abs(offsetX.value) > 28f) {
            val isRight = offsetX.value < 0f
            Surface(
                modifier = Modifier
                    .align(if (isRight) Alignment.TopStart else Alignment.TopEnd)
                    .padding(28.dp)
                    .rotate(if (isRight) -12f else 12f)
                    .alpha((abs(offsetX.value) / (swipeThresholdPx * 0.8f)).coerceIn(0f, 1f)),
                color = (if (isRight) LikeGreen else DislikeCrimson).copy(alpha = 0.18f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(1.dp),
                border = BorderStroke(2.dp, if (isRight) LikeGreen else DislikeCrimson)
            ) {
                Text(
                    if (isRight) "ODDLY GOOD" else "NOT FOR ME",
                    color = if (isRight) LikeGreen else DislikeCrimson,
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun FullScreenArticleArtwork(
    ranked: RankedArticle,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val article = ranked.article
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xFF20252B))
            .clickable(onClick = onClick)
    ) {
        if (!article.imageUrl.isNullOrBlank()) {
            val request = remember(article.imageUrl) {
                ImageRequest.Builder(context)
                    .data(article.imageUrl)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = 1.18f; scaleY = 1.18f }
                    .blur(34.dp)
                    .alpha(0.82f)
            )
            AsyncImage(
                model = request,
                contentDescription = article.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        mutedAnimatedGradient()
                    )
            )
        }

    }
}

@Composable
private fun RailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.25f),
            shape = RoundedCornerShape(1.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.padding(8.dp).size(25.dp)
            )
        }
    }
}

@Composable
private fun CategoryPill(text: String) {
    Surface(
        color = Color.White.copy(alpha = 0.20f),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}
