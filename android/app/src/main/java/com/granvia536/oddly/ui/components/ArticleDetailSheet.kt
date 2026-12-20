package com.granvia536.oddly.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.granvia536.oddly.domain.learning.RankedArticle
import java.text.DateFormat
import java.util.Date

private val SUBJECT_OPTIONS = listOf(
    "Animals", "Science", "Archaeology", "History", "Architecture",
    "Food Curiosities", "Inventions", "Unusual Places", "Human Stories", "Space", "Culture"
)

private val TONE_OPTIONS = listOf(
    "Witty", "Wonder-filled", "Bizarre", "Delightful", "Quirky", "Mind-bending", "Serious"
)

private val HUMOUR_OPTIONS = listOf(
    "Deadpan", "Absurdist", "Playful", "Whimsical", "Ironic", "Satirical", "None"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArticleDetailSheet(
    ranked: RankedArticle,
    startInEditMode: Boolean = false,
    onDismiss: () -> Unit,
    onToggleSave: () -> Unit,
    onCorrectTags: (subject: String, tone: String, humour: String) -> Unit
) {
    val context = LocalContext.current
    val article = ranked.article
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var isDownloadingImage by remember(article.id) { mutableStateOf(false) }

    val downloadArticleImage: () -> Unit = {
        if (!isDownloadingImage) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                Toast.makeText(context, "Image saving requires Android 10 or later.", Toast.LENGTH_LONG).show()
            } else {
                isDownloadingImage = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val sourceUri = Uri.parse(article.imageUrl)
                            val sourcePath = sourceUri.path ?: error("Image file is unavailable")
                            val sourceFile = File(sourcePath)
                            check(sourceFile.isFile && sourceFile.length() > 0L) { "Image file is unavailable" }

                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(sourceFile.absolutePath, options)
                            check(options.outWidth > 0 && options.outHeight > 0) { "Image cannot be decoded" }
                            val mimeType = options.outMimeType ?: "image/jpeg"
                            val extension = when (mimeType) {
                                "image/png" -> "png"
                                "image/webp" -> "webp"
                                "image/gif" -> "gif"
                                else -> "jpg"
                            }
                            val safeTitle = article.title
                                .replace(Regex("[^A-Za-z0-9 _-]"), "")
                                .trim()
                                .replace(Regex("\\s+"), "_")
                                .take(70)
                                .ifBlank { "Oddly_image" }
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, "$safeTitle.$extension")
                                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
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
                                val ready = ContentValues().apply {
                                    put(MediaStore.Images.Media.IS_PENDING, 0)
                                }
                                resolver.update(destination, ready, null, null)
                                "$destination"
                            } catch (error: Throwable) {
                                resolver.delete(destination, null, null)
                                throw error
                            }
                        }
                    }
                    isDownloadingImage = false
                    result.onSuccess {
                        Toast.makeText(context, "Original image saved to Pictures/Oddly", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "Could not save image: ${it.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    var isEditing by remember(article.id, startInEditMode) { mutableStateOf(startInEditMode) }
    var editedSubject by remember(article.id) { mutableStateOf(article.effectiveSubject) }
    var editedTone by remember(article.id) { mutableStateOf(article.effectiveTone) }
    var editedHumour by remember(article.id) { mutableStateOf(article.effectiveHumour) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!article.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = article.imageUrl,
                    contentDescription = article.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .pointerInput(article.id, isDownloadingImage) {
                            detectTapGestures(
                                onLongPress = { downloadArticleImage() }
                            )
                        }
                )
            }


            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${article.publisherName.uppercase()} · ${
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(article.publishedAtEpochMs))
                    }",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                TextButton(onClick = onToggleSave) {
                    Icon(
                        imageVector = if (article.isSaved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (article.isSaved) "Saved" else "Save")
                }
            }

            Text(
                text = article.title,
                style = MaterialTheme.typography.headlineMedium
            )

            if (article.description.isNotBlank()) {
                Text(
                    text = article.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = { CustomTabHelper.openUrl(context, article.url) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(1.dp)
            ) {
                Text("READ ORIGINAL ARTICLE", fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }

            // Why recommended + On-device AI analysis card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (article.isGemmaRawOutputDiagnostic) "Gemma raw response test" else "On-Device Gemma 3 1B Analysis",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (!article.isGemmaRawOutputDiagnostic) {
                            TextButton(onClick = { isEditing = !isEditing }) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isEditing) "Close" else "Correct")
                            }
                        }
                    }

                    if (article.isGemmaRawOutputDiagnostic) {
                        Text(
                            text = "RAW GEMMA RESPONSE · PLAIN TEXT TEST · NOT PARSED OR CATEGORISED",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = article.aiSimilaritySummary.orEmpty()
                                .removePrefix(com.granvia536.oddly.data.db.ArticleEntity.GEMMA_RAW_OUTPUT_PREFIX),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Why recommended: ${ranked.recommendationReason}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )

                        if (!article.aiSimilaritySummary.isNullOrBlank()) {
                            Text(
                                text = "Article summary: ${article.aiSimilaritySummary}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider()

                        MetadataRow("Main Subject", article.effectiveSubject)
                        if (article.subcategories.isNotEmpty()) {
                            MetadataRow("Subcategories", article.subcategories.joinToString(" · "))
                        }
                        MetadataRow("Editorial Tone", article.effectiveTone)
                        MetadataRow("Humour Type", article.effectiveHumour)
                        if (article.qualities.isNotEmpty()) {
                            MetadataRow("Qualities", article.qualities.joinToString(", "))
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Unusualness Score", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${(article.aiUnusualnessScore * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { article.aiUnusualnessScore.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        }
                    }
                }
            }

            if (isEditing && !article.isGemmaRawOutputDiagnostic) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    ),
                    shape = RoundedCornerShape(1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Correct AI Categorisation",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text("Subject", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SUBJECT_OPTIONS.forEach { option ->
                                FilterChip(
                                    selected = editedSubject.equals(option, ignoreCase = true),
                                    onClick = { editedSubject = option },
                                    label = { Text(option) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = editedSubject,
                            onValueChange = { editedSubject = it },
                            label = { Text("Custom Subject") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Editorial Tone", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TONE_OPTIONS.forEach { option ->
                                FilterChip(
                                    selected = editedTone.equals(option, ignoreCase = true),
                                    onClick = { editedTone = option },
                                    label = { Text(option) }
                                )
                            }
                        }

                        Text("Humour Type", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            HUMOUR_OPTIONS.forEach { option ->
                                FilterChip(
                                    selected = editedHumour.equals(option, ignoreCase = true),
                                    onClick = { editedHumour = option },
                                    label = { Text(option) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(onClick = { isEditing = false }) {
                                Text("Cancel")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    onCorrectTags(editedSubject, editedTone, editedHumour)
                                    isEditing = false
                                }
                            ) {
                                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Correction")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
