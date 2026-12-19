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
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import kotlin.math.roundToInt

private fun interleavePublishers(
    deck: List<RankedArticle>,
    startingPublisher: String? = null
): List<RankedArticle> {
    if (deck.size < 2) return deck

    val remaining = deck.toMutableList()
    val result = ArrayList<RankedArticle>(deck.size)
    var previousPublisher: String? = startingPublisher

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
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mutedGradientProgress"
    )
    val top = lerp(Color(0xFF5D7079), Color(0xFF68736F), progress)
    val middle = lerp(Color(0xFF55534A), Color(0xFF62584D), progress)
    val bottom = lerp(Color(0xFF342F27), Color(0xFF40372F), progress)
    val darkening = progress * 0.58f
    val darkTop = lerp(top, Color.Black, darkening)
    val darkMiddle = lerp(middle, Color.Black, darkening)
    val darkBottom = lerp(bottom, Color.Black, darkening)
    return Brush.verticalGradient(
        colorStops = arrayOf(0.0f to darkTop, 0.48f to darkMiddle, 1.0f to darkBottom)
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
    onArticleSeen: (String) -> Unit,
    onArticleRead: (String) -> Unit,
    onOpenDetails: (RankedArticle) -> Unit,
    headerStatus: String,
    isSyncingFeeds: Boolean,
    onSyncFeeds: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sourceById = remember(sources) { sources.associateBy { it.id } }
    val context = LocalContext.current
    val eligibleDeck = remember(deck, sourceById) {
        deck.filter { item ->
            val source = sourceById[item.article.publisherId]
            val identity = source?.let { "${it.id} ${it.name} ${it.publisher} ${it.feedUrl}".lowercase() }.orEmpty()
            "reddit" !in identity
        }
    }
    val articleIdsInFeedOrder = rememberSaveable(
        saver = listSaver(
            save = { state -> state.toList() },
            restore = { restored -> mutableStateListOf<String>().apply { addAll(restored) } }
        )
    ) { mutableStateListOf<String>() }
    val locallyMarkedReadIds = rememberSaveable { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    val shuffleScope = rememberCoroutineScope()
    var titleSearch by rememberSaveable { mutableStateOf("") }
    var isTitleSearchOpen by rememberSaveable { mutableStateOf(false) }

    // Keep the article currently at the top of the viewport anchored.
    // Insert newly curated stories directly after it so they are easy to find
    // without shifting the visible article or interrupting the scroll.
    LaunchedEffect(eligibleDeck) {
        val availableIds = eligibleDeck.map { it.article.id }.toSet()
        articleIdsInFeedOrder.removeAll { it !in availableIds }

        val alreadyOrdered = articleIdsInFeedOrder.toSet()
        val additions = eligibleDeck.filter { it.article.id !in alreadyOrdered }
        if (additions.isNotEmpty()) {
            val newStoryIds = interleavePublishers(additions).map { it.article.id }
            // Use the stable key of the first item that is actually visible.
            // firstVisibleItemIndex alone can become stale while the incoming
            // deck and the LazyColumn are updating. The key identifies the
            // exact on-screen article, even when only a small part is visible.
            val onScreenArticleId = listState.layoutInfo.visibleItemsInfo
                .firstOrNull()
                ?.key as? String
            val anchorIndex = onScreenArticleId?.let(articleIdsInFeedOrder::indexOf) ?: -1
            val insertionIndex = when {
                articleIdsInFeedOrder.isEmpty() -> 0
                anchorIndex >= 0 -> anchorIndex + 1
                else -> articleIdsInFeedOrder.size
            }.coerceIn(0, articleIdsInFeedOrder.size)
            articleIdsInFeedOrder.addAll(insertionIndex, newStoryIds)
        }
    }

    val eligibleById = remember(eligibleDeck) { eligibleDeck.associateBy { it.article.id } }
    val orderedDeck = articleIdsInFeedOrder.mapNotNull { eligibleById[it] }

    // Count a story each time at least half of its card enters the viewport.
    // Leaving and later returning to the card counts as another appearance.
    LaunchedEffect(listState) {
        var previouslyVisibleIds = emptySet<String>()
        snapshotFlow {
            val layout = listState.layoutInfo
            val viewportStart = layout.viewportStartOffset
            val viewportEnd = layout.viewportEndOffset
            layout.visibleItemsInfo.mapNotNull { item ->
                val articleId = item.key as? String ?: return@mapNotNull null
                val itemStart = item.offset
                val itemEnd = item.offset + item.size
                val visiblePixels = (minOf(itemEnd, viewportEnd) - maxOf(itemStart, viewportStart))
                    .coerceAtLeast(0)
                articleId.takeIf { visiblePixels >= item.size * 0.5f }
            }.toSet()
        }.collect { currentlyVisibleIds ->
            (currentlyVisibleIds - previouslyVisibleIds).forEach(onArticleSeen)
            previouslyVisibleIds = currentlyVisibleIds
        }
    }

    // Warm Coil's memory/disk cache for the next three cards while the current
    // story is on screen, reducing the delay when the user scrolls.
    LaunchedEffect(listState, eligibleDeck, articleIdsInFeedOrder.size) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisibleIndex ->
                orderedDeck.drop(firstVisibleIndex + 1).take(3).forEach { nextStory ->
                    val imageUrl = nextStory.article.imageUrl
                    if (!imageUrl.isNullOrBlank()) {
                        context.imageLoader.enqueue(
                            ImageRequest.Builder(context)
                                .data(imageUrl)
                                .size(720, 1280)
                                .build()
                        )
                    }
                }
            }
    }
    // A single publisher can legitimately be the only source with ready,
    // image-verified stories. Never hide an otherwise valid deck just because
    // fewer than two publishers currently have articles available.
    val fullVisibleDeck = orderedDeck.filter { it.article.id !in locallyMarkedReadIds }
    val searchTerms = titleSearch.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val visibleDeck = if (searchTerms.isEmpty()) fullVisibleDeck else fullVisibleDeck.filter { item ->
        val title = item.article.title.lowercase()
        searchTerms.all { term -> term.lowercase() in title }
    }
    var refreshRequestedAtEnd by rememberSaveable { mutableStateOf(false) }
    var lastDeckSize by rememberSaveable { mutableStateOf(visibleDeck.size) }
    val refreshTransition = rememberInfiniteTransition(label = "refreshIcon")
    val refreshRotation by refreshTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "refreshRotation"
    )

    LaunchedEffect(listState, visibleDeck.size) {
        // A larger deck means the previous refresh produced new stories.
        // Allow another refresh once the user approaches the end of this new batch.
        if (visibleDeck.size > lastDeckSize) {
            refreshRequestedAtEnd = false
        }
        lastDeckSize = visibleDeck.size

        snapshotFlow {
            val layout = listState.layoutInfo
            val totalItems = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to totalItems
        }.collect { (lastVisible, totalItems) ->
            if (totalItems > 0) {
                // For short reels, wait until the actual final card is reached.
                // Once there are more than five cards, begin five cards from the end.
                val refreshAtIndex = if (totalItems > 5) totalItems - 5 else totalItems - 1
                val nearEnd = lastVisible >= refreshAtIndex
                if (nearEnd && !refreshRequestedAtEnd) {
                    refreshRequestedAtEnd = true
                    onSyncFeeds()
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(mutedAnimatedGradient())) {
        Row(
            Modifier.fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (searchTerms.isNotEmpty()) { if (visibleDeck.isEmpty()) "No matching titles" else "${visibleDeck.size} matching stories" } else if (visibleDeck.isEmpty()) "No stories available right now" else "${visibleDeck.size} stories",
                color = Color.White.copy(alpha = 0.9f), fontSize = 10.sp)
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isTitleSearchOpen) {
                    TextField(
                        value = titleSearch,
                        onValueChange = { titleSearch = it },
                        singleLine = true,
                        placeholder = { Text("Search titles", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
                        modifier = Modifier.width(170.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Color.White,
                            focusedIndicatorColor = Color.White.copy(alpha = 0.65f),
                            unfocusedIndicatorColor = Color.White.copy(alpha = 0.35f)
                        )
                    )
                    IconButton(onClick = {
                        titleSearch = ""
                        isTitleSearchOpen = false
                        shuffleScope.launch { listState.scrollToItem(0) }
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel title search", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                } else {
                    IconButton(onClick = { isTitleSearchOpen = true }) {
                        Icon(Icons.Outlined.Search, contentDescription = "Search article titles", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(
                    onClick = {
                        val currentOrder = articleIdsInFeedOrder.toList()
                        val shuffledOrder = currentOrder.shuffled().toMutableList()
                        if (shuffledOrder.size > 1 && shuffledOrder == currentOrder) {
                            val first = shuffledOrder[0]
                            shuffledOrder[0] = shuffledOrder[1]
                            shuffledOrder[1] = first
                        }
                        articleIdsInFeedOrder.clear()
                        articleIdsInFeedOrder.addAll(shuffledOrder)
                        refreshRequestedAtEnd = false
                        shuffleScope.launch {
                            if (shuffledOrder.isNotEmpty()) listState.scrollToItem(0)
                        }
                    }
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        val sx = size.width / 100f
                        val sy = size.height / 100f
                        drawContext.transform.scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero)
                        val clover = Path().apply {
                            moveTo(50f, 52f)
                            cubicTo(30f, 48f, 10f, 44f, 14f, 25f)
                            cubicTo(18f, 7f, 39f, 10f, 50f, 32f)
                            cubicTo(61f, 10f, 82f, 7f, 86f, 25f)
                            cubicTo(90f, 44f, 70f, 48f, 50f, 52f)
                            cubicTo(70f, 56f, 90f, 60f, 86f, 79f)
                            cubicTo(82f, 97f, 61f, 94f, 50f, 72f)
                            cubicTo(39f, 94f, 18f, 97f, 14f, 79f)
                            cubicTo(10f, 60f, 30f, 56f, 50f, 52f)
                            close()
                        }
                        drawPath(clover, Color.White, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        val stem = Path().apply {
                            moveTo(50f, 69f)
                            cubicTo(49f, 81f, 43f, 91f, 35f, 98f)
                        }
                        drawPath(stem, Color.White, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                IconButton(onClick = onSyncFeeds) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh feeds",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp).rotate(if (isSyncingFeeds) refreshRotation else 0f)
                    )
                }
            }
        }
        if (visibleDeck.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No stories to show. New stories appear as your feeds update.",
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(28.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)
            ) {
                items(visibleDeck, key = { it.article.id }) { item ->
                    ArticleFeedCard(
                        ranked = item,
                        onMarkRead = {
                            if (item.article.id !in locallyMarkedReadIds) {
                                locallyMarkedReadIds.add(item.article.id)
                            }
                            articleIdsInFeedOrder.remove(item.article.id)
                            onArticleRead(item.article.id)
                        },
                        onSwipe = { article, liked ->
                            onSwipe(article, liked)
                            if (
                                item.article.id == visibleDeck.lastOrNull()?.article?.id &&
                                !refreshRequestedAtEnd
                            ) {
                                // Safety net if the final card is voted before the scroll observer fires.
                                refreshRequestedAtEnd = true
                                onSyncFeeds()
                            }
                        },
                        onOpen = { onOpenDetails(item) },
                        onToggleSave = onToggleSave
                    )
                }
            }
        }
    }
}

@Composable
private fun ArticleFeedCard(
    ranked: RankedArticle,
    onSwipe: (ArticleEntity, Boolean) -> Unit,
    onOpen: () -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onMarkRead: () -> Unit
) {
    val article = ranked.article
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val widthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val threshold = widthPx * 0.28f
    val x = remember(article.id) { Animatable(0f) }
    var swiping by remember(article.id) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().height(620.dp)
            .offset { IntOffset(x.value.roundToInt(), 0) }
            .rotate((x.value / widthPx) * 5f)
            .clip(RoundedCornerShape(2.dp))
            .pointerInput(article.id, article.swipeState) {
                if (article.swipeState != ArticleEntity.SWIPE_LIKED) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (swiping) return@detectHorizontalDragGestures
                            when {
                                x.value > threshold -> {
                                    swiping = true
                                    scope.launch {
                                        x.animateTo(widthPx * 1.3f, tween(220))
                                        onSwipe(article, true)
                                        x.snapTo(0f)
                                        swiping = false
                                    }
                                }
                                x.value < -threshold -> {
                                    swiping = true
                                    scope.launch {
                                        x.animateTo(-widthPx * 1.3f, tween(220))
                                        onSwipe(article, false)
                                        x.snapTo(0f)
                                        swiping = false
                                    }
                                }
                                else -> scope.launch { x.animateTo(0f, spring()) }
                            }
                        },
                        onDragCancel = { if (!swiping) scope.launch { x.animateTo(0f) } },
                        onHorizontalDrag = { change, amount ->
                            if (!swiping) {
                                change.consume()
                                scope.launch { x.snapTo(x.value + amount) }
                            }
                        }
                    )
                }
            }
    ) {
        FullScreenArticleArtwork(ranked, onOpen)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.35f),
            0.55f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.92f)
        )))
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RailAction(
                icon = if (article.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = if (article.isSaved) "Remove bookmark" else "Bookmark article",
                onClick = { onToggleSave(article) },
                tint = Color.White
            )
            RailAction(
                icon = Icons.Outlined.FileDownload,
                contentDescription = "Download article photo",
                onClick = {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Image saving requires Android 10 or later" }
                                val sourceUri = android.net.Uri.parse(article.imageUrl)
                                val sourceFile = File(sourceUri.path ?: error("Image file is unavailable"))
                                check(sourceFile.isFile && sourceFile.length() > 0L) { "Image file is unavailable" }
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
                                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Image cannot be decoded" }
                                val mime = bounds.outMimeType ?: "image/jpeg"
                                val extension = when (mime) {
                                    "image/png" -> "png"
                                    "image/webp" -> "webp"
                                    "image/gif" -> "gif"
                                    else -> "jpg"
                                }
                                val name = article.title.replace(Regex("[^A-Za-z0-9 _-]"), "")
                                    .trim().replace(Regex("\\s+"), "_").take(70).ifBlank { "Oddly_image" }
                                val values = ContentValues().apply {
                                    put(MediaStore.Images.Media.DISPLAY_NAME, "$name.$extension")
                                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Oddly")
                                    put(MediaStore.Images.Media.IS_PENDING, 1)
                                }
                                val resolver = context.contentResolver
                                val destination = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                    ?: error("Could not create image in gallery")
                                try {
                                    resolver.openOutputStream(destination)?.use { output ->
                                        sourceFile.inputStream().use { input -> input.copyTo(output) }
                                    } ?: error("Could not write image to gallery")
                                    resolver.update(destination, ContentValues().apply {
                                        put(MediaStore.Images.Media.IS_PENDING, 0)
                                    }, null, null)
                                } catch (error: Throwable) {
                                    resolver.delete(destination, null, null)
                                    throw error
                                }
                            }
                        }
                        result.onSuccess {
                            Toast.makeText(context, "Photo saved to Pictures/Oddly", Toast.LENGTH_LONG).show()
                        }.onFailure {
                            Toast.makeText(context, "Could not save photo: ${it.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                tint = Color.White
            )
        }
        RailAction(
            icon = Icons.Outlined.MenuBook,
            contentDescription = "Mark as read",
            onClick = onMarkRead,
            tint = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(22.dp)
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().clickable(onClick = onOpen)
                .padding(start = 16.dp, end = 16.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(article.title, color = Color.White, fontSize = 22.sp, lineHeight = 27.sp,
                fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(article.publisherName, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp)
            if (article.swipeState == ArticleEntity.SWIPE_LIKED) {
                Text(
                    "ODDLY GOOD",
                    color = LikeGreen,
                    fontSize = 10.sp
                )
            }
        }
        if (abs(x.value) > 28f) {
            val liked = x.value > 0f
            Surface(
                Modifier.align(if (liked) Alignment.TopStart else Alignment.TopEnd)
                    .padding(22.dp).rotate(if (liked) -12f else 12f)
                    .alpha((abs(x.value) / (threshold * 0.8f)).coerceIn(0f, 1f)),
                color = (if (liked) LikeGreen else DislikeCrimson).copy(alpha = 0.18f),
                shape = RoundedCornerShape(1.dp),
                border = BorderStroke(2.dp, if (liked) LikeGreen else DislikeCrimson)
            ) {
                Text(if (liked) "ODDLY GOOD" else "NOT FOR ME",
                    color = if (liked) LikeGreen else DislikeCrimson,
                    fontWeight = FontWeight.Black, modifier = Modifier.padding(12.dp))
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
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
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
