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
import com.granvia536.oddly.data.ai.FastArticleProcessor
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
            app.awaitStartupRestore()
            if (!inputData.getBoolean(INPUT_SKIP_FEED_SYNC, false)) {
                var curationStarted = false
                container.feedCollector.syncAllEnabledFeeds {
                    if (!curationStarted) {
                        curationStarted = true
                        enqueueCurationContinuation(applicationContext)
                    }
                }
                // Reapply backed-up states to RSS stories that have returned after reinstall.
                container.persistentUserDataBackup.applyPendingArticleStates()
                container.persistentUserDataBackup.saveAll()
                container.commonsImageRepository.downloadPublisherRssImages(limit = 32)
                enqueueCurationContinuation(applicationContext)
                return Result.success()
            }

            // All article classification is deterministic and on-device. No model
            // verification, model loading, or AI inference is part of this worker.
            val articleDao = container.database.articleDao()
            val legacyReset = articleDao.resetLegacyPerformanceTestArticles()
            if (legacyReset > 0) {
                Log.i(TAG, "fast_curation requeued_legacy=$legacyReset")
            }
            val processor = FastArticleProcessor(
                articleDao = articleDao,
                preferenceWeightDao = container.database.preferenceWeightDao(),
                preferences = container.preferences,
                monitor = container.developerMonitor,
                gemmaKeywordStore = container.gemmaKeywordStore
            )
            val processed = processor.processPendingBatch(maxItems = ARTICLES_PER_WORKER)
            val pendingAi = articleDao.countUnprocessedArticles()
            container.developerMonitor.updateQueues(
                pendingAi,
                articleDao.countArticlesNeedingImages()
            )
            Log.i(TAG, "rule_curation processed=$processed pending=$pendingAi")
            var shouldContinueCuration = pendingAi > 0 && processed > 0

            val imageBatchStarted = System.currentTimeMillis()
            val imagesAdded = container.commonsImageRepository.fillMissingArticleImages(limit = IMAGES_PER_WORKER)
            Log.i(TAG, "image_batch downloaded=$imagesAdded limit=$IMAGES_PER_WORKER durationMs=${System.currentTimeMillis() - imageBatchStarted}")
            val imagesStillMissing = container.database.articleDao().countArticlesNeedingImages()
            container.developerMonitor.updateQueues(
                container.database.articleDao().countUnprocessedArticles(),
                imagesStillMissing
            )
            if (imagesAdded > 0 && imagesStillMissing > 0) {
                shouldContinueCuration = true
            }
            if (shouldContinueCuration) enqueueCurationContinuation(applicationContext)
            OfflineArticleDownloadWorker.enqueue(applicationContext)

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
        private const val ARTICLES_PER_WORKER = 40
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
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setInputData(workDataOf(INPUT_SKIP_FEED_SYNC to true))
                .setConstraints(Constraints.Builder().build())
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
