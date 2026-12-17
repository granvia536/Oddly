package com.granvia536.oddly.data.rss

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.granvia536.oddly.OddlyApplication
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class FeedSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? OddlyApplication ?: return Result.failure()
        val container = app.container

        return try {
            if (!inputData.getBoolean(INPUT_SKIP_FEED_SYNC, false)) {
                var curationStarted = false
                val feedSummary = container.feedCollector.syncAllEnabledFeeds {
                    if (!curationStarted) {
                        curationStarted = true
                        enqueueCurationContinuation(applicationContext)
                    }
                }
                container.developerMonitor.event(
                    "Feed sync completed",
                    "Publishers succeeded=${feedSummary.sourcesSucceeded}, failed=${feedSummary.sourcesFailed}, new articles=${feedSummary.newArticlesAdded}"
                )
                val publisherImagesDownloaded = container.commonsImageRepository.downloadPublisherRssImages(limit = 32)
                container.developerMonitor.event(
                    "Publisher image batch",
                    "Downloaded=$publisherImagesDownloaded; maximum batch=32"
                )
                enqueueCurationContinuation(applicationContext)
                return Result.success()
            }

            // Diagnostic mode stores one raw plain-text Gemma response per article.
            // No JSON parsing, editorial assessment, or RSS-summary fallback is used.
            val articleDao = container.database.articleDao()
            val processed = container.fullArticleGemmaProcessor.processPendingBatch(
                maxItems = ARTICLES_PER_WORKER
            )
            val pendingAi = articleDao.countUnprocessedArticles()
            container.developerMonitor.updateQueues(
                pendingAi,
                articleDao.countArticlesNeedingImages()
            )
            Log.i(TAG, "full_text_gemma processed=$processed pending=$pendingAi")
            container.developerMonitor.event(
                "Gemma batch",
                "Processed=$processed; pending=$pendingAi; engine=${container.aiEngineManager.status.value}"
            )
            val pendingEligibleAi = articleDao.countEligibleUnprocessedArticles(System.currentTimeMillis())
            var shouldContinueCuration =
                container.aiEngineManager.status.value is com.granvia536.oddly.data.ai.AiEngineStatus.Ready &&
                    pendingEligibleAi > 0

            val imageBatchStarted = System.currentTimeMillis()
            val imagesAdded = container.commonsImageRepository.fillMissingArticleImages(limit = IMAGES_PER_WORKER)
            Log.i(TAG, "image_batch downloaded=$imagesAdded limit=$IMAGES_PER_WORKER durationMs=${System.currentTimeMillis() - imageBatchStarted}")
            val imagesStillMissing = container.database.articleDao().countArticlesNeedingImages()
            container.developerMonitor.updateQueues(
                container.database.articleDao().countUnprocessedArticles(),
                imagesStillMissing
            )
            container.developerMonitor.event(
                "Image batch",
                "Downloaded=$imagesAdded; still missing=$imagesStillMissing; batch limit=$IMAGES_PER_WORKER"
            )
            if (imagesAdded > 0 && imagesStillMissing > 0) {
                shouldContinueCuration = true
            } else if (imagesAdded == 0 && imagesStillMissing > 0) {
                container.developerMonitor.event(
                    "Image queue stalled",
                    "No image was added in this batch although images remain pending.",
                    "No automatic image continuation is scheduled when a complete batch makes zero progress."
                )
            }
            if (shouldContinueCuration) enqueueCurationContinuation(applicationContext)

            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "oddly_periodic_feed_sync"
        private const val IMMEDIATE_WORK_NAME = "oddly_immediate_feed_sync"
        private const val CURATION_WORK_NAME = "oddly_local_curation"
        private const val INPUT_SKIP_FEED_SYNC = "skip_feed_sync"
        private const val ARTICLES_PER_WORKER = 1
        private const val IMAGES_PER_WORKER = 8
        private const val MAX_ZERO_PROGRESS_RETRIES = 3
        private const val TAG = "OddlyWorker"

        fun schedulePeriodic(context: Context, intervalHours: Long) {
            val safeHours = intervalHours.coerceIn(4L, 24L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<FeedSyncWorker>(safeHours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }

        /** Start feed collection immediately when the network is available. */
        fun enqueueNow(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>().setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
            enqueueCurationOnly(context)
        }

        /** Continue local curation without downloading the feeds again. */
        fun enqueueCurationOnly(context: Context) {
            // Publisher full-text extraction requires network access. Do not start
            // curation while offline; keep the work queued until connectivity returns.
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setInputData(workDataOf(INPUT_SKIP_FEED_SYNC to true))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                CURATION_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }

        private fun enqueueCurationContinuation(context: Context) {
            enqueueCurationOnly(context)
        }
    }
}
