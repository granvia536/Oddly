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
import com.granvia536.oddly.data.prefs.GEMMA_ENABLED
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
                // Begin local curation as soon as the first publisher contributes
                // readable stories; do not wait for the full feed collection.
                var curationStarted = false
                container.feedCollector.syncAllEnabledFeeds {
                    if (!curationStarted) {
                        curationStarted = true
                        enqueueCurationContinuation(applicationContext)
                    }
                }
                // Download publisher-supplied RSS images independently of Gemma.
                container.commonsImageRepository.downloadPublisherRssImages(limit = 32)
                enqueueCurationContinuation(applicationContext)
                return Result.success()
            }

            if (!GEMMA_ENABLED) {
                // Performance-test mode: do not verify, initialise, or invoke the Gemma model.
                // Make RSS stories eligible for the existing image pipeline using their headlines.
                val articleDao = container.database.articleDao()
                val promoted = articleDao.markPendingReadyWithoutAi(System.currentTimeMillis())
                container.developerMonitor.updateQueues(
                    articleDao.countUnprocessedArticles(),
                    articleDao.countArticlesNeedingImages()
                )
                Log.i(TAG, "gemma_disabled promoted=$promoted")
            } else {
            // Curate first. Image search uses AI-generated subject keywords and must
            // not delay classification or the availability of already-curated stories.
            val modelReady = container.aiEngineManager.ensureReadyIfModelInstalled()
            val pendingAiBeforeAnalysis = container.database.articleDao().countUnprocessedArticles()
            val pendingImagesBeforeAnalysis = container.database.articleDao().countArticlesNeedingImages()
            container.developerMonitor.updateQueues(pendingAiBeforeAnalysis, pendingImagesBeforeAnalysis)
            val hasPendingBeforeAnalysis = pendingAiBeforeAnalysis > 0

            if (!modelReady && hasPendingBeforeAnalysis &&
                container.modelDownloadManager.isModelFilePresent()
            ) {
                return if (runAttemptCount < MAX_ZERO_PROGRESS_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }

            if (modelReady) {
                val analysisStarted = System.currentTimeMillis()
                val processed = container.articleAnalyzer.processPendingBatch(maxItems = ARTICLES_PER_WORKER)
                Log.i(TAG, "curation_batch processed=$processed max=$ARTICLES_PER_WORKER durationMs=${System.currentTimeMillis() - analysisStarted}")
                val pendingAiAfterAnalysis = container.database.articleDao().countUnprocessedArticles()
                val hasMore = pendingAiAfterAnalysis > 0
                container.developerMonitor.updateQueues(
                    pendingAiAfterAnalysis,
                    container.database.articleDao().countArticlesNeedingImages()
                )

                if (hasMore && processed > 0) {
                    enqueueCurationContinuation(applicationContext)
                } else if (hasMore && processed == 0) {
                    return if (runAttemptCount < MAX_ZERO_PROGRESS_RETRIES) {
                        Result.retry()
                    } else {
                        Result.failure()
                    }
                }
            }


            }

            // Only search images for articles already approved by local AI.
            // Articles without an image remain out of Discover until an image is found.
            val imageBatchStarted = System.currentTimeMillis()
            val imagesAdded = container.commonsImageRepository.fillMissingArticleImages(limit = IMAGES_PER_WORKER)
            Log.i(TAG, "image_batch downloaded=$imagesAdded limit=$IMAGES_PER_WORKER durationMs=${System.currentTimeMillis() - imageBatchStarted}")
            val imagesStillMissing = container.database.articleDao().countArticlesNeedingImages()
            container.developerMonitor.updateQueues(
                container.database.articleDao().countUnprocessedArticles(),
                imagesStillMissing
            )
            if (imagesAdded > 0 && imagesStillMissing > 0) {
                enqueueCurationContinuation(applicationContext)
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
        private const val TAG = "OddlyWorker"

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

        /** Start feed collection immediately when the network is available. */
        fun enqueueNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
            enqueueCurationOnly(context)
        }

        /** Continue local curation without downloading the feeds again. */
        fun enqueueCurationOnly(context: Context) {
            // Do not impose a battery-not-low restriction on work requested while
            // the user is actively waiting for stories to appear.
            val constraints = Constraints.Builder().build()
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
