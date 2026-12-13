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
    onDeletePreference: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showResetDialog by remember { mutableStateOf(false) }
    var preferencePendingDeletion by remember { mutableStateOf<PreferenceWeightEntity?>(null) }

    val subjectWeights = remember(weights) {
        weights.filter { it.dimension == PreferenceWeightEntity.DIM_SUBJECT }
            .sortedByDescending { it.weight }
    }
    val toneAndHumourWeights = remember(weights) {
        weights.filter {
            it.dimension == PreferenceWeightEntity.DIM_TONE ||
                it.dimension == PreferenceWeightEntity.DIM_HUMOUR
        }.sortedByDescending { it.weight }
    }
    val pairWeights = remember(weights) {
        weights.filter { it.dimension == PreferenceWeightEntity.DIM_SUBJECT_TONE }
            .sortedByDescending { abs(it.weight) }
            .take(8)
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
                        text = "Multidimensional profile stored strictly on-device",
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

        if (weights.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(1.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("No swipes recorded yet", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "Swipe right on stories you love and left on ones that miss the mark. Oddly learns subjects separately from editorial tone and humour style.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                TasteDimensionCard(
                    title = "Subjects & Curiosities",
                    subtitle = "One dislike never permanently bans a topic",
                    items = subjectWeights,
                    onDeletePreference = { preferencePendingDeletion = it }
                )
            }

            item {
                TasteDimensionCard(
                    title = "Editorial Tone & Humour",
                    subtitle = "How you like your stories told",
                    items = toneAndHumourWeights,
                    onDeletePreference = { preferencePendingDeletion = it }
                )
            }

            if (pairWeights.isNotEmpty()) {
                item {
                    TasteDimensionCard(
                        title = "Subject × Tone Nuance",
                        subtitle = "Distinguishes witty vs serious takes on the same subject",
                        items = pairWeights,
                        onDeletePreference = { preferencePendingDeletion = it }
                    )
                }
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
                                    text = "${entry.subject} · ${entry.tone}" +
                                        if (!entry.humourType.equals("None", ignoreCase = true)) {
                                            " · ${entry.humourType}"
                                        } else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (preferencePendingDeletion != null) {
        val pending = preferencePendingDeletion!!
        AlertDialog(
            onDismissRequest = { preferencePendingDeletion = null },
            title = { Text("Remove this taste?") },
            text = { Text("Remove ‘${pending.label}’ from your learned taste profile? This deletes only this preference, not your swipe history or saved stories.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePreference(pending.key)
                    preferencePendingDeletion = null
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { preferencePendingDeletion = null }) { Text("Cancel") }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Learned Preferences?") },
            text = {
                Text("This clears your learned subject/tone weights and swipe history so you can start fresh. Your Saved stories will NOT be deleted.")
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
    onDeletePreference: (PreferenceWeightEntity) -> Unit
) {
    Card(
        shape = RoundedCornerShape(1.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (items.isEmpty()) {
                Text(
                    "Keep swiping to populate this dimension.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val maxMag = items.maxOfOrNull { abs(it.weight) }?.coerceAtLeast(1f) ?: 1f
                items.forEach { pref ->
                    val isPositive = pref.weight >= 0f
                    val fraction = (abs(pref.weight) / maxMag).coerceIn(0.08f, 1f)
                    val barColor = if (isPositive) LikeGreen else DislikeCrimson

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = pref.label,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${if (isPositive) "+" else ""}${String.format("%.2f", pref.weight)} (${pref.positiveCount}♥ / ${pref.negativeCount}✕)",
                                style = MaterialTheme.typography.labelMedium,
                                color = barColor
                            )
                            IconButton(
                                onClick = { onDeletePreference(pref) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = "Remove ${pref.label} from learned tastes",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(barColor)
                            )
                        }
                    }
                }
            }
        }
    }
}
