package com.granvia536.oddly.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.granvia536.oddly.data.db.FeedSourceEntity
import com.granvia536.oddly.ui.theme.DislikeCrimson
import com.granvia536.oddly.ui.theme.LikeGreen

@Composable
fun SourcesScreen(
    sources: List<FeedSourceEntity>,
    isSyncing: Boolean,
    onToggleSource: (sourceId: String, enabled: Boolean) -> Unit,
    onAddCustomSource: (name: String, publisher: String, url: String, language: String) -> Unit,
    onDeleteCustomSource: (sourceId: String) -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sources", style = MaterialTheme.typography.displaySmall)
                Text(
                    text = "Legitimate RSS & Atom feeds only — headlines, summaries & permitted images with direct publisher links.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onSyncNow,
                        enabled = !isSyncing,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) "Syncing…" else "Sync All")
                    }

                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add RSS Feed")
                    }
                }
            }
        }

        items(sources.filterNot {
            it.publisher.contains("reddit", ignoreCase = true) ||
                it.name.contains("reddit", ignoreCase = true) ||
                it.feedUrl.contains("reddit.com", ignoreCase = true)
        }, key = { it.id }) { source ->
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = source.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(1.dp)
                            ) {
                                Text(
                                    text = source.language.uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Text(
                            text = "${source.publisher} · ${source.categoryHint}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val isPaywalledDiveSource = source.id == "dive_magazine"
                        val statusText = if (isPaywalledDiveSource) {
                            "Disabled — subscription content"
                        } else {
                            when (source.lastStatus) {
                                "OK" -> "OK · ${source.articleCount} items"
                                "UNAVAILABLE" -> "Feed unavailable (${source.lastError ?: "offline"})"
                                else -> "Ready to sync"
                            }
                        }
                        val statusColor = if (isPaywalledDiveSource) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            when (source.lastStatus) {
                                "OK" -> LikeGreen
                                "UNAVAILABLE" -> DislikeCrimson
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (source.isCustom) {
                        IconButton(onClick = { onDeleteCustomSource(source.id) }) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete custom feed",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    Switch(
                        checked = source.enabled && source.id != "dive_magazine",
                        onCheckedChange = { onToggleSource(source.id, it) },
                        enabled = source.id != "dive_magazine"
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddFeedDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, publisher, url, lang ->
                onAddCustomSource(name, publisher, url, lang)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddFeedDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, publisher: String, url: String, language: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var language by remember { mutableStateOf("en") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add RSS or Atom Feed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = publisher,
                    onValueChange = { publisher = it },
                    label = { Text("Publisher (e.g., Reuters, Aeon)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Feed Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("HTTPS Feed URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("en" to "English", "es" to "Español").forEach { (code, label) ->
                        FilterChip(
                            selected = language == code,
                            onClick = { language = code },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, publisher, url, language) },
                enabled = url.startsWith("https://") && publisher.isNotBlank()
            ) {
                Text("Validate & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
