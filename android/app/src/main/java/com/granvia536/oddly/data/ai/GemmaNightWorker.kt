package com.granvia536.oddly.data.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.granvia536.oddly.OddlyApplication
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.prefs.OVERNIGHT_GEMMA_ENABLED
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** The only path that asks Gemma to learn exclusions; normal feed processing remains Kotlin-only. */
class GemmaNightWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!OVERNIGHT_GEMMA_ENABLED) return Result.success()
        val app = applicationContext as? OddlyApplication ?: return Result.failure()
        val container = app.container
        val started = System.currentTimeMillis()
        val stage = "Overnight Gemma keyword refinement"
        container.gemmaDiagnostics.event("WORKER_STARTED", "workId=$id; attempt=$runAttemptCount; modelPresent=${container.modelDownloadManager.isModelFilePresent()}")
        container.developerMonitor.start(stage, "Reviewing liked and disliked keyword sets")
        return try {
            if (!container.modelDownloadManager.isModelFilePresent()) error("Gemma model is not installed")
            val modelFile = container.modelDownloadManager.modelFile
            container.gemmaDiagnostics.event("MODEL_FILE", "exists=${modelFile.exists()}; bytes=${modelFile.length()}; readable=${modelFile.canRead()}; modified=${modelFile.lastModified()}; filename=${modelFile.name}")
            val history = container.database.swipeHistoryDao().getAllForBackup()
            // Send keyword metadata only. Article titles and other article text must never reach Gemma.
            val rejected = history.filter { it.action == ArticleEntity.SWIPE_DISLIKED }
                .sortedByDescending { it.timestampEpochMs }.take(8)
            val liked = history.filter { it.action == ArticleEntity.SWIPE_LIKED }
                .sortedByDescending { it.timestampEpochMs }.take(4)
            container.gemmaDiagnostics.event("SWIPE_HISTORY", "total=${history.size}; disliked=${history.count { it.action == ArticleEntity.SWIPE_DISLIKED }}; liked=${history.count { it.action == ArticleEntity.SWIPE_LIKED }}; selectedDisliked=${rejected.size}; selectedLiked=${liked.size}")
            if (rejected.size < 3) error("Not enough rejected stories yet; at least three are required")

            fun keywordExamples(rows: List<com.granvia536.oddly.data.db.SwipeHistoryEntity>) =
                rows.joinToString("\n") { "- ${it.keywordsCsv.take(80)}" }

            val likedSection = if (liked.isEmpty()) {
                "LIKED KEYWORDS: none available; be especially conservative and do not infer broad exclusions."
            } else {
                "LIKED KEYWORDS (never block):\n${keywordExamples(liked)}"
            }
            val prompt = """
                Find only specific topics that recur across multiple DISLIKED keyword sets.
                Do not block a topic that appears in LIKED keywords.
                DISLIKED KEYWORDS:
                ${keywordExamples(rejected)}
                ${likedSection}
                Ignore generic or broad terms. Return no more than 5 short, specific topic keywords.
                If evidence is weak or no clear repeated pattern exists, return an empty array.
            """.trimIndent()
            val schema = """{"type":"object","properties":{"blockedKeywords":{"type":"array","maxItems":5,"items":{"type":"string"}}},"required":["blockedKeywords"]}"""
            val systemInstruction = "Learn cautious recurring topic exclusions from keyword lists only. Return valid JSON only."
            container.gemmaDiagnostics.event("PROMPT_BUILT", "dislikedSets=${rejected.size}; likedSets=${liked.size}; keywordChars=${(rejected + liked).sumOf { it.keywordsCsv.take(80).length }}; systemChars=${systemInstruction.length}; promptChars=${prompt.length}; promptUtf8Bytes=${prompt.toByteArray().size}; schemaChars=${schema.length}; schemaUtf8Bytes=${schema.toByteArray().size}; titlesIncluded=false; rawPromptLogged=false")
            val response = container.aiEngineManager.generateStructuredJson(
                systemInstruction = systemInstruction,
                userPrompt = prompt,
                jsonSchema = schema
            ).getOrThrow()
            container.gemmaDiagnostics.event("MODEL_RESPONSE_RECEIVED", "responseChars=${response.length}; responseUtf8Bytes=${response.toByteArray().size}; responseBlank=${response.isBlank()}")
            val extractedJson = extractJsonObject(response)
            container.gemmaDiagnostics.event("JSON_EXTRACTION", "extractedChars=${extractedJson.length}; startsWithObject=${extractedJson.trimStart().startsWith("{")}; endsWithObject=${extractedJson.trimEnd().endsWith("}")}")
            val json = JSONObject(extractedJson)
            val array = json.optJSONArray("blockedKeywords") ?: error("Gemma response missing blockedKeywords")
            container.gemmaDiagnostics.event("JSON_PARSED", "returnedKeywordCount=${array.length()}")
            val safe = buildList {
                for (i in 0 until array.length()) {
                    val phrase = array.optString(i).trim().lowercase()
                    val words = phrase.split(Regex("\\s+")).filter { it.isNotBlank() }
                    if (phrase.length in 3..48 && words.size in 1..4 &&
                        words.none { it in GENERIC_WORDS } &&
                        !phrase.contains(",") && !phrase.contains("\n")
                    ) add(phrase)
                }
            }.distinct().take(5)
            container.gemmaDiagnostics.event("RESULT_VALIDATED", "returned=${array.length()}; accepted=${safe.size}; rejectedOrFiltered=${(array.length() - safe.size).coerceAtLeast(0)}; hardMaximum=5")
            container.gemmaDiagnostics.event("LEARNED_KEYWORDS", if (safe.isEmpty()) "none" else safe.joinToString(", "))
            container.gemmaKeywordStore.recordRun(
                success = true, keywords = safe,
                result = "Completed · reviewed ${rejected.size} disliked and ${liked.size} liked keyword sets"
            )
            container.developerMonitor.gemmaProcessed()
            container.developerMonitor.finish(stage, true, System.currentTimeMillis() - started, "Added ${safe.size} keyword candidates")
            container.gemmaDiagnostics.event("WORKER_SUCCESS", "elapsedMs=${System.currentTimeMillis() - started}; acceptedKeywords=${safe.size}")
            Result.success()
        } catch (cancelled: CancellationException) {
            container.gemmaDiagnostics.exception("WORKER_CANCELLED", cancelled)
            container.developerMonitor.finish(stage, false, System.currentTimeMillis() - started, error = "Cancelled")
            throw cancelled
        } catch (error: Throwable) {
            container.gemmaDiagnostics.exception("WORKER_FAILURE elapsedMs=${System.currentTimeMillis() - started}", error)
            container.gemmaKeywordStore.recordRun(false, emptyList(), "Failed · ${error.message ?: "unknown error"}")
            container.developerMonitor.finish(stage, false, System.currentTimeMillis() - started, error = error.message ?: "Unknown error")
            Result.failure()
        } finally {
            container.gemmaDiagnostics.event("WORKER_FINISHED", "elapsedMs=${System.currentTimeMillis() - started}; nextRunScheduled=true")
            scheduleNext(applicationContext, append = true)
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "oddly_gemma_overnight_0400"
        private val GENERIC_WORDS = setOf("news", "story", "stories", "article", "articles", "people", "person", "thing", "things", "new", "latest", "report", "reports", "study", "research")

        private fun extractJsonObject(raw: String): String {
            val cleaned = raw.replace("```json", "").replace("```", "").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            return if (start >= 0 && end > start) cleaned.substring(start, end + 1) else "{}"
        }

        fun scheduleNext(
            context: Context,
            append: Boolean = false,
            replaceExisting: Boolean = false
        ) {
            if (!OVERNIGHT_GEMMA_ENABLED) return

            val intervalMinutes = context.applicationContext
                .getSharedPreferences("oddly_prefs", Context.MODE_PRIVATE)
                .getLong("gemma_interval_minutes", 0L)
                .coerceIn(0L, 60L)
            val testingInterval = intervalMinutes > 0L

            val delayMs = if (testingInterval) {
                TimeUnit.MINUTES.toMillis(intervalMinutes)
            } else {
                val now = ZonedDateTime.now()
                var next = now.withHour(4).withMinute(0).withSecond(0).withNano(0)
                if (!next.isAfter(now)) next = next.plusDays(1)
                java.time.Duration.between(now, next).toMillis().coerceAtLeast(0L)
            }

            val request = OneTimeWorkRequestBuilder<GemmaNightWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        // Short testing intervals should work even when the phone is unplugged.
                        .setRequiresCharging(!testingInterval)
                        .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                        .build()
                ).build()
            val policy = when {
                append -> ExistingWorkPolicy.APPEND_OR_REPLACE
                replaceExisting -> ExistingWorkPolicy.REPLACE
                else -> ExistingWorkPolicy.KEEP
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                policy,
                request
            )
        }
    }
}
