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
        container.developerMonitor.start(stage, "Reviewing liked and disliked stories")
        return try {
            if (!container.modelDownloadManager.isModelFilePresent()) error("Gemma model is not installed")
            val history = container.database.swipeHistoryDao().getAllForBackup()
            // The installed 1B model is configured for a 1,024-token input limit.
            // Use a small, recent sample so Spanish titles/keywords cannot overflow it.
            val rejected = history.filter { it.action == ArticleEntity.SWIPE_DISLIKED }
                .sortedByDescending { it.timestampEpochMs }.take(5)
            val liked = history.filter { it.action == ArticleEntity.SWIPE_LIKED }
                .sortedByDescending { it.timestampEpochMs }.take(3)
            if (rejected.size < 5) error("Not enough rejected stories yet; at least five are required")

            fun examples(rows: List<com.granvia536.oddly.data.db.SwipeHistoryEntity>) =
                rows.joinToString("\n") {
                    "- ${it.articleTitle.take(65)} | keywords: ${it.keywordsCsv.take(35)}"
                }

            val prompt = """
                Find repeated, specific subjects in these recent dislikes.
                DISLIKED:
                ${examples(rejected)}
                LIKED (do not block):
                ${examples(liked)}
                Return only a subject repeated across dislikes and absent from likes.
                Ignore generic terms, publishers, people, politics and one-off events.
                Return up to 10 short phrases, or an empty array if no clear pattern exists.
            """.trimIndent().take(1500)
            val schema = """{"type":"object","properties":{"blockedKeywords":{"type":"array","items":{"type":"string"}}},"required":["blockedKeywords"]}"""
            val response = container.aiEngineManager.generateStructuredJson(
                systemInstruction = "You are a cautious personal content-preference analyst. Learn only recurring topic exclusions from the supplied swipe examples. Do not infer more than the evidence supports. Return valid JSON only.",
                userPrompt = prompt,
                jsonSchema = schema
            ).getOrThrow()
            val json = JSONObject(extractJsonObject(response))
            val array = json.optJSONArray("blockedKeywords") ?: error("Gemma response missing blockedKeywords")
            val safe = buildList {
                for (i in 0 until array.length()) {
                    val phrase = array.optString(i).trim().lowercase()
                    val words = phrase.split(Regex("\\s+")).filter { it.isNotBlank() }
                    if (phrase.length in 3..48 && words.size in 1..4 &&
                        words.none { it in GENERIC_WORDS } &&
                        !phrase.contains(",") && !phrase.contains("\n")
                    ) add(phrase)
                }
            }.distinct().take(20)
            container.gemmaKeywordStore.recordRun(
                success = true, keywords = safe,
                result = "Completed · reviewed ${rejected.size} dislikes and ${liked.size} likes"
            )
            container.developerMonitor.gemmaProcessed()
            container.developerMonitor.finish(stage, true, System.currentTimeMillis() - started, "Added ${safe.size} keyword candidates")
            Result.success()
        } catch (cancelled: CancellationException) {
            container.developerMonitor.finish(stage, false, System.currentTimeMillis() - started, error = "Cancelled")
            throw cancelled
        } catch (error: Exception) {
            container.gemmaKeywordStore.recordRun(false, emptyList(), "Failed · ${error.message ?: "unknown error"}")
            container.developerMonitor.finish(stage, false, System.currentTimeMillis() - started, error = error.message ?: "Unknown error")
            Result.failure()
        } finally {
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
