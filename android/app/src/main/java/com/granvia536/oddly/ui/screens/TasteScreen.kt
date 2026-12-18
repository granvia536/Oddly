package com.granvia536.oddly.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import com.granvia536.oddly.ui.theme.DislikeCrimson
import com.granvia536.oddly.ui.theme.LikeGreen
import kotlin.math.abs

@Composable
fun TasteScreen(
    weights: List<PreferenceWeightEntity>,
    history: List<SwipeHistoryEntity>,
    onResetPreferences: () -> Unit,
    onDeleteSwipe: (Long) -> Unit,
    onAdjustKeywordWeight: (String, Boolean) -> Unit,
    onDeleteKeyword: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showResetDialog by remember { mutableStateOf(false) }
    var swipePendingDeletion by remember { mutableStateOf<SwipeHistoryEntity?>(null) }
    var keywordPendingDeletion by remember { mutableStateOf<PreferenceWeightEntity?>(null) }

    val keywordWeights = remember(weights) {
        weights.filter { it.dimension == PreferenceWeightEntity.DIM_KEYWORD }
            .sortedByDescending { it.weight }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Your Taste", style = MaterialTheme.typography.displaySmall)
                    Text(
                        text = "Learns from the four keywords attached to each article",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (weights.isNotEmpty() || history.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset")
                    }
                }
            }
        }

        if (keywordWeights.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(1.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("No keyword preferences yet", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "Swipe right on stories you love and left on ones that miss the mark. Oddly learns from the four keywords extracted from each article.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                TasteDimensionCard(
                    title = "Article Keywords",
                    subtitle = "Liked keywords rise; disliked keywords fall",
                    items = keywordWeights,
                    onAdjustKeywordWeight = onAdjustKeywordWeight,
                    onDeleteKeyword = { keywordPendingDeletion = it }
                )
            }

            if (history.isNotEmpty()) {
                item {
                    Text(
                        text = "Recent Swipe Log",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(history.take(15), key = { it.id }) { entry ->
                    val liked = entry.action == ArticleEntity.SWIPE_LIKED
                    Card(
                        shape = RoundedCornerShape(1.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (liked) Icons.Outlined.ThumbUp else Icons.Outlined.ThumbDown,
                                contentDescription = null,
                                tint = if (liked) LikeGreen else DislikeCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.articleTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = entry.keywordsCsv.ifBlank { "No keywords stored for this earlier swipe" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { swipePendingDeletion = entry },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = "Remove this individual swipe",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (keywordPendingDeletion != null) {
        val pending = keywordPendingDeletion!!
        AlertDialog(
            onDismissRequest = { keywordPendingDeletion = null },
            title = { Text("Delete keyword?") },
            text = { Text("Remove ‘${pending.label}’ from Your Taste and erase its existing swipe-learning entries? This does not change the original article text.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteKeyword(pending.label)
                    keywordPendingDeletion = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { keywordPendingDeletion = null }) { Text("Cancel") } }
        )
    }

    if (swipePendingDeletion != null) {
        val pending = swipePendingDeletion!!
        AlertDialog(
            onDismissRequest = { swipePendingDeletion = null },
            title = { Text("Remove this individual swipe?") },
            text = {
                Text("This removes only ‘${pending.articleTitle}’ from your swipe history and recalculates your learned tastes without it. Your other likes and dislikes are kept.")
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSwipe(pending.id)
                    swipePendingDeletion = null
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { swipePendingDeletion = null }) { Text("Cancel") }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Learned Preferences?") },
            text = {
                Text("This clears your learned keyword weights and swipe history so you can start fresh. Your Saved stories will NOT be deleted.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetPreferences()
                        showResetDialog = false
                    }
                ) {
                    Text("Reset Taste", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TasteDimensionCard(
    title: String,
    subtitle: String,
    items: List<PreferenceWeightEntity>,
    onAdjustKeywordWeight: (String, Boolean) -> Unit,
    onDeleteKeyword: (PreferenceWeightEntity) -> Unit
) {
    Card(shape = RoundedCornerShape(1.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (items.isEmpty()) {
                Text("Keep swiping to populate this dimension.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxMag = items.maxOfOrNull { abs(it.weight) }?.coerceAtLeast(1f) ?: 1f
                items.forEach { pref ->
                    val isPositive = pref.weight >= 0f
                    val fraction = (abs(pref.weight) / maxMag).coerceIn(0.04f, 1f)
                    val barColor = if (isPositive) LikeGreen else DislikeCrimson
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(pref.label, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${if (isPositive) "+" else ""}${String.format("%.2f", pref.weight)}  ·  ${pref.positiveCount} likes  ·  ${pref.negativeCount} dislikes", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontSize = 11.sp, lineHeight = 14.sp, color = barColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { onAdjustKeywordWeight(pref.label, false) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Remove, contentDescription = "Decrease ${pref.label} by 0.55", modifier = Modifier.size(15.dp)) }
                            IconButton(onClick = { onAdjustKeywordWeight(pref.label, true) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Add, contentDescription = "Increase ${pref.label} by 0.55", modifier = Modifier.size(15.dp)) }
                            IconButton(onClick = { onDeleteKeyword(pref) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Delete, contentDescription = "Delete ${pref.label} keyword", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp)) }
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(1.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            Box(modifier = Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(1.dp)).background(barColor))
                        }
                    }
                }
            }
        }
    }
}