package com.granvia536.oddly.data.rss

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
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
                // Keep network work separate from local AI so existing stories can be
                // curated while RSS feeds are still downloading and being extracted.
                container.feedCollector.syncAllEnabledFeeds()
                enqueueCurationContinuation(applicationContext)
                return Result.success()
            }

            // This worker is now dedicated to local artwork and AI curation.
            val imagesAdded = container.commonsImageRepository.fillMissingArticleImages(limit = IMAGES_PER_WORKER)
            val imagesStillMissing = container.database.articleDao().countArticlesNeedingImages()
            if (imagesAdded > 0 && imagesStillMissing > 0) {
                enqueueCurationContinuation(applicationContext)
            }

            // Local AI classification runs independently in the background.
            val modelReady = container.aiEngineManager.ensureReadyIfModelInstalled()
            val hasPendingBeforeAnalysis = container.database.articleDao()
                .getUnprocessedArticles(1)
                .isNotEmpty()

            if (!modelReady && hasPendingBeforeAnalysis &&
                container.modelDownloadManager.isModelFilePresent()
            ) {
                // A present but uninitialised model is a temporary engine failure, not an empty queue.
                return if (runAttemptCount < MAX_ZERO_PROGRESS_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }

            if (modelReady) {
                val processed = container.articleAnalyzer.processPendingBatch(maxItems = ARTICLES_PER_WORKER)
                val hasMore = container.database.articleDao()
                    .getUnprocessedArticles(1)
                    .isNotEmpty()

                if (hasMore && processed > 0) {
                    // Continue even after a partial batch; do not require a full batch.
                    enqueueCurationContinuation(applicationContext)
                } else if (hasMore && processed == 0) {
                    // Retry transient inference failures instead of silently abandoning the queue.
                    return if (runAttemptCount < MAX_ZERO_PROGRESS_RETRIES) {
                        Result.retry()
                    } else {
                        Result.failure()
                    }
                }
            }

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
        private const val ARTICLES_PER_WORKER = 16
        private const val IMAGES_PER_WORKER = 8
        private const val MAX_ZERO_PROGRESS_RETRIES = 3

        fun schedulePeriodic(context: Context, intervalHours: Long) {
            val safeHours = intervalHours.coerceIn(4L, 24L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<FeedSyncWorker>(
                safeHours,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        /** Fetch feeds, then begin local curation in the background. */
        fun enqueueNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                // Queue a follow-up refresh if the user reaches the end while a sync is running.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
            // Do not make existing articles wait for the network refresh to finish.
            enqueueCurationOnly(context)
        }

        /** Continue local curation without downloading the feeds again. */
        fun enqueueCurationOnly(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setInputData(workDataOf(INPUT_SKIP_FEED_SYNC to true))
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                CURATION_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        private fun enqueueCurationContinuation(context: Context) {
            enqueueCurationOnly(context)
        }
    }
}
