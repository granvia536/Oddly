package com.granvia536.oddly.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.prefs.OddlySettings

@Composable
fun ModelSetupCard(
    downloadState: ModelDownloadState,
    engineStatus: AiEngineStatus,
    initialUrl: String,
    initialToken: String,
    onStartDownload: (url: String, token: String) -> Unit,
    onCancelDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hfToken by remember(initialToken) { mutableStateOf(initialToken) }
    var customUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var showAdvancedUrl by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(1.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Column {
                    Text(
                        text = "On-Device AI Setup",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Gemma 3 1B Instruct · LiteRT-LM (.litertlm, ~557 MB)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "Oddly classifies stories, filters out gloomy news, and learns your tastes 100% locally on your Redmi Note 12 Pro+ — zero cloud AI or tracking.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (downloadState) {
                is ModelDownloadState.Downloading -> {
                    val mbDone = downloadState.bytesDownloaded / (1024f * 1024f)
                    val mbTotal = if (downloadState.totalBytes > 0L) {
                        downloadState.totalBytes / (1024f * 1024f)
                    } else 557f
                    val speedMb = downloadState.speedBytesPerSec / (1024f * 1024f)

                    if (downloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = String.format("%.1f / %.0f MB", mbDone, mbTotal),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (speedMb > 0.05f) {
                            Text(
                                text = String.format("%.1f MB/s", speedMb),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onCancelDownload,
                        shape = RoundedCornerShape(1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pause / Cancel Download")
                    }
                }

                is ModelDownloadState.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Checking .litertlm file integrity before local engine startup…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is ModelDownloadState.Ready -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        val statusLine = when (engineStatus) {
                            is AiEngineStatus.Ready -> "Engine ready (${engineStatus.activeBackend})"
                            is AiEngineStatus.Initializing -> "Loading weights (${engineStatus.backendLabel})…"
                            is AiEngineStatus.Error -> engineStatus.message
                            else -> "Verified (${downloadState.sizeBytes / (1024 * 1024)} MB)"
                        }
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is ModelDownloadState.NotInstalled,
                is ModelDownloadState.AuthRequired,
                is ModelDownloadState.Error -> {
                    if (downloadState is ModelDownloadState.AuthRequired) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            shape = RoundedCornerShape(1.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Hugging Face Gemma License Required",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = downloadState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                TextButton(
                                    onClick = {
                                        CustomTabHelper.openUrl(
                                            context,
                                            "https://huggingface.co/litert-community/Gemma3-1B-IT"
                                        )
                                    }
                                ) {
                                    Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Accept License on Hugging Face")
                                }
                            }
                        }
                    } else if (downloadState is ModelDownloadState.Error) {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    OutlinedTextField(
                        value = hfToken,
                        onValueChange = { hfToken = it },
                        label = { Text("Hugging Face Read Token (hf_...)") },
                        placeholder = { Text("Required by litert-community/Gemma3-1B-IT") },
                        leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(1.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                CustomTabHelper.openUrl(
                                    context,
                                    "https://huggingface.co/litert-community/Gemma3-1B-IT"
                                )
                            }
                        ) {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Model Page")
                        }
                        TextButton(onClick = { showAdvancedUrl = !showAdvancedUrl }) {
                            Text(if (showAdvancedUrl) "Hide URL" else "Custom URL")
                        }
                    }

                    AnimatedVisibility(visible = showAdvancedUrl) {
                        OutlinedTextField(
                            value = customUrl,
                            onValueChange = { customUrl = it },
                            label = { Text(".litertlm HTTPS URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(1.dp)
                        )
                    }

                    Button(
                        onClick = { onStartDownload(customUrl, hfToken) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(1.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Download Gemma 3 1B (557 MB)")
                    }

                    OutlinedButton(
                        onClick = onImportLocalModel,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(1.dp)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import .litertlm From Storage")
                    }
                }
            }
        }
    }
}
