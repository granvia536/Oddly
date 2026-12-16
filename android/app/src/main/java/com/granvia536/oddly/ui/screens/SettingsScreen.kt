package com.granvia536.oddly.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.ai.ModelDownloadState
import com.granvia536.oddly.data.ai.SelfTestResult
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.LanguageFilter
import com.granvia536.oddly.data.prefs.OddlySettings
import com.granvia536.oddly.data.prefs.ThemeMode
import com.granvia536.oddly.ui.components.ModelSetupCard
import com.granvia536.oddly.ui.theme.DislikeCrimson
import com.granvia536.oddly.ui.theme.LikeGreen
import com.granvia536.oddly.ui.viewmodel.DiscoverStats

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: OddlySettings,
    stats: DiscoverStats,
    downloadState: ModelDownloadState,
    engineStatus: AiEngineStatus,
    selfTestResult: SelfTestResult?,
    isRunningSelfTest: Boolean,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDarkArticleReader: (Boolean) -> Unit,
    onSetLanguageFilter: (LanguageFilter) -> Unit,
    onSetRefreshInterval: (Long) -> Unit,
    onSetGemmaIntervalMinutes: (Long) -> Unit,
    onSetBackendPref: (AiBackendPreference) -> Unit,
    onUpdateExclusions: (
        politics: Boolean,
        wars: Boolean,
        disasters: Boolean,
        crime: Boolean,
        finance: Boolean,
        customKeywords: String
    ) -> Unit,
    onUpdateStrictKeywords: (String) -> Unit,
    onReanalyzeAll: () -> Unit,
    onStartModelDownload: (url: String, token: String) -> Unit,
    onCancelModelDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    onDeleteModel: () -> Unit,
    onRunSelfTest: () -> Unit,
    onSetSaveTasteBackupLocally: (Boolean) -> Unit,
    onSaveTasteBackup: () -> Unit,
    onLoadTasteBackup: () -> Unit,
    learnedKeywordStrikes: Map<String, Int> = emptyMap(),
    onToggleLearnedKeywordAllowed: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var strictKeywordsDraft by remember(settings.customBlockedKeywords) {
        mutableStateOf(settings.customBlockedKeywords.split(",").map { it.trim() }.filter { it.isNotBlank() })
    }
    var newStrictKeyword by remember { mutableStateOf("") }
    var showLearnedExclusions by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("Settings", style = MaterialTheme.typography.displaySmall)
                Text(
                    text = "Local curation, content filters & privacy controls",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Model setup is visible even while normal feed curation remains Kotlin-only.
        item {
            Text("Gemma is used only for the separate overnight keyword-learning task. Normal feed curation continues to use Kotlin rules.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // On-device AI Model Status & Live Self-Test
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ModelSetupCard(
                    downloadState = downloadState,
                    engineStatus = engineStatus,
                    initialUrl = settings.modelDownloadUrl,
                    initialToken = settings.huggingFaceToken,
                    onStartDownload = onStartModelDownload,
                    onCancelDownload = onCancelModelDownload,
                    onImportLocalModel = onImportLocalModel
                )

                if (downloadState is ModelDownloadState.Ready) {
                    Card(
                        shape = RoundedCornerShape(1.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("LiteRT-LM Execution & Verification", style = MaterialTheme.typography.titleMedium)

                            val statusSummary = when (engineStatus) {
                                is AiEngineStatus.Ready ->
                                    "Active: ${engineStatus.activeBackend} · Max context ${engineStatus.maxContextTokens} tokens · ${engineStatus.modelSizeMb} MB"
                                is AiEngineStatus.Initializing ->
                                    "Initializing (${engineStatus.backendLabel})…"
                                is AiEngineStatus.Verifying -> "Verifying model binary…"
                                is AiEngineStatus.Error -> engineStatus.message
                                AiEngineStatus.ModelMissing -> "Model missing"
                            }
                            Text(
                                text = statusSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (engineStatus is AiEngineStatus.Ready) LikeGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (settings.verifiedModelSha256.isNotBlank()) {
                                Text(
                                    text = "Verified SHA-256 prefix: ${settings.verifiedModelSha256}…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text("Execution Backend", style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AiBackendPreference.entries.forEach { pref ->
                                    FilterChip(
                                        selected = settings.backendPreference == pref,
                                        onClick = { onSetBackendPref(pref) },
                                        label = { Text(pref.label) }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onRunSelfTest,
                                    enabled = !isRunningSelfTest,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isRunningSelfTest) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Run Live AI Test")
                                }

                                OutlinedButton(
                                    onClick = onDeleteModel,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = DislikeCrimson
                                    )
                                ) {
                                    Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp))
                                }
                            }

                            selfTestResult?.let { res ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    shape = RoundedCornerShape(1.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (res.success) {
                                                "Live On-Device Output (${res.backendUsed}, ${res.latencyMs} ms)"
                                            } else {
                                                "Self-Test Failed (${res.latencyMs} ms)"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (res.success) LikeGreen else DislikeCrimson,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(res.outputPreview, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }


        // Gemma learning schedule: daily production schedule or short testing intervals.
        item {
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Gemma Learning Schedule", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Choose when Gemma reviews your likes and dislikes. Short intervals are for testing and run even when the phone is not charging.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0L, 5L, 15L, 30L, 60L).forEach { minutes ->
                            FilterChip(
                                selected = settings.gemmaIntervalMinutes == minutes,
                                onClick = { onSetGemmaIntervalMinutes(minutes) },
                                label = { Text(if (minutes == 0L) "Daily · 04:00" else "Every ${minutes} min") }
                            )
                        }
                    }
                    Text(
                        if (settings.gemmaIntervalMinutes == 0L)
                            "Daily at 04:00 · charging required"
                        else
                            "Testing mode · every ${settings.gemmaIntervalMinutes} minutes · charging not required",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Strict Content Exclusions
        item {
            Card(shape = RoundedCornerShape(1.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Learned Exclusions", style = MaterialTheme.typography.headlineSmall)
                    Text("${learnedKeywordStrikes.size} phrases learned from your rejected articles.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { showLearnedExclusions = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("View and manage learned exclusions")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Strict Content Exclusions", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Local Kotlin rules run without Gemma. They check new stories against these filters before they enter the feed. (${stats.excludedCount} previously filtered)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ExclusionToggleRow(
                        label = "Politics & Elections",
                        checked = settings.excludePoliticsAndElections,
                        onCheckedChange = {
                            onUpdateExclusions(
                                it, settings.excludeWarsAndTerrorism,
                                settings.excludeDisastersAndTragedies, settings.excludeSeriousCrime,
                                settings.excludeRoutineFinance, settings.customBlockedKeywords
                            )
                        }
                    )
                    ExclusionToggleRow(
                        label = "Wars & Terrorism",
                        checked = settings.excludeWarsAndTerrorism,
                        onCheckedChange = {
                            onUpdateExclusions(
                                settings.excludePoliticsAndElections, it,
                                settings.excludeDisastersAndTragedies, settings.excludeSeriousCrime,
                                settings.excludeRoutineFinance, settings.customBlockedKeywords
                            )
                        }
                    )
                    ExclusionToggleRow(
                        label = "Disasters & Tragedies",
                        checked = settings.excludeDisastersAndTragedies,
                        onCheckedChange = {
                            onUpdateExclusions(
                                settings.excludePoliticsAndElections, settings.excludeWarsAndTerrorism,
                                it, settings.excludeSeriousCrime,
                                settings.excludeRoutineFinance, settings.customBlockedKeywords
                            )
                        }
                    )
                    ExclusionToggleRow(
                        label = "Serious Crime & Violence",
                        checked = settings.excludeSeriousCrime,
                        onCheckedChange = {
                            onUpdateExclusions(
                                settings.excludePoliticsAndElections, settings.excludeWarsAndTerrorism,
                                settings.excludeDisastersAndTragedies, it,
                                settings.excludeRoutineFinance, settings.customBlockedKeywords
                            )
                        }
                    )
                    ExclusionToggleRow(
                        label = "Routine Financial & Market News",
                        checked = settings.excludeRoutineFinance,
                        onCheckedChange = {
                            onUpdateExclusions(
                                settings.excludePoliticsAndElections, settings.excludeWarsAndTerrorism,
                                settings.excludeDisastersAndTragedies, settings.excludeSeriousCrime,
                                it, settings.customBlockedKeywords
                            )
                        }
                    )

                    Text(
                        "Blocked words and phrases",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Each item is checked against story headlines and RSS descriptions. Edit an entry and press Update, or remove it. Changes are saved on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    strictKeywordsDraft.forEachIndexed { index, keyword ->
                        var editedKeyword by remember(keyword) { mutableStateOf(keyword) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = editedKeyword,
                                onValueChange = { editedKeyword = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                OutlinedButton(
                                    onClick = {
                                        val updated = strictKeywordsDraft.toMutableList()
                                        val cleaned = editedKeyword.trim()
                                        if (cleaned.isNotBlank()) {
                                            updated[index] = cleaned
                                            val unique = updated.distinctBy { it.lowercase() }
                                            strictKeywordsDraft = unique
                                            onUpdateStrictKeywords(unique.joinToString(","))
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text("Update")
                                }
                                IconButton(
                                    onClick = {
                                        val updated = strictKeywordsDraft.toMutableList().also { it.removeAt(index) }
                                        strictKeywordsDraft = updated
                                        onUpdateStrictKeywords(updated.joinToString(","))
                                    }
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Remove strict filter")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newStrictKeyword,
                            onValueChange = { newStrictKeyword = it },
                            label = { Text("Add a blocked word or phrase") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val cleaned = newStrictKeyword.trim()
                                if (cleaned.isNotBlank() && strictKeywordsDraft.none { it.equals(cleaned, true) }) {
                                    val updated = strictKeywordsDraft + cleaned
                                    strictKeywordsDraft = updated
                                    onUpdateStrictKeywords(updated.joinToString(","))
                                    newStrictKeyword = ""
                                }
                            },
                            enabled = newStrictKeyword.isNotBlank()
                        ) {
                            Text("Add")
                        }
                    }

                    Text(
                        "Rebuilds keywords and local classifications for every article already stored on this phone. Saved stories, downloaded images, likes, dislikes and learned preferences are kept. Processing runs in the background in batches.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onReanalyzeAll,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reprocess All Existing Articles")
                    }
                }
            }
        }

        // Local taste backup survives app reinstalls in Downloads/Oddly.
        item {
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Local Taste Backup", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Keep your likes, dislikes and learned preferences in Downloads/Oddly so they can be restored after reinstalling Oddly. The backup stays on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatically save locally", style = MaterialTheme.typography.bodyLarge)
                            Text("Update the backup after every like or dislike.", style = MaterialTheme.typography.labelSmall)
                        }
                        Switch(checked = settings.saveTasteBackupLocally, onCheckedChange = onSetSaveTasteBackupLocally)
                    }
                    OutlinedButton(onClick = onSaveTasteBackup, modifier = Modifier.fillMaxWidth()) {
                        Text("Save backup now")
                    }
                    OutlinedButton(onClick = onLoadTasteBackup, modifier = Modifier.fillMaxWidth()) {
                        Text("Load from local")
                    }
                }
            }
        }

        // Language, Refresh Schedule & Theme
        item {
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Reading & Appearance", style = MaterialTheme.typography.headlineSmall)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dark article reader", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Off: white page with black text. On: dark page with white text.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.darkArticleReader,
                            onCheckedChange = onSetDarkArticleReader
                        )
                    }

                    HorizontalDivider()

                    Text("Feed Language", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguageFilter.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.languageFilter == lang,
                                onClick = { onSetLanguageFilter(lang) },
                                label = { Text(lang.label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text("Background RSS Refresh (WorkManager)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(4L, 8L, 12L, 24L).forEach { hrs ->
                            FilterChip(
                                selected = settings.refreshIntervalHours == hrs,
                                onClick = { onSetRefreshInterval(hrs) },
                                label = { Text("Every ${hrs}h") }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text("Editorial Theme", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }
        }

        // Privacy Guarantee
        item {
            Card(
                shape = RoundedCornerShape(1.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "100% On-Device Privacy",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            "No accounts, no Firebase, no cloud AI, and no analytics SDKs. Your swipes and Room database stay exclusively on your phone. Article filtering and keyword extraction use offline Kotlin rules. No AI model is run.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }
    }

    if (showLearnedExclusions) {
        Dialog(
            onDismissRequest = { showLearnedExclusions = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(onClick = { showLearnedExclusions = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text("Learned Exclusions", style = MaterialTheme.typography.headlineSmall)
                }
                Text(
                    "A phrase is blocked after five different rejected articles within 60 days. Mixed-topic articles remain eligible if they contain another subject keyword.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (learnedKeywordStrikes.isEmpty()) {
                    Text("No rejection patterns learned yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    learnedKeywordStrikes.toList()
                        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
                        .forEach { (phrase, count) ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(phrase, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text(
                                        "$count rejected articles" + if (count >= 5) " · automatic block" else " · learning",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { onToggleLearnedKeywordAllowed(phrase) }) {
                                    Text(if (settings.learnedAllowedKeywords.split(",").any { it.trim().equals(phrase, true) }) "Block again" else "Allow")
                                }
                            }
                            HorizontalDivider()
                        }
                }
            }
        }
    }
}

@Composable
private fun ExclusionToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
