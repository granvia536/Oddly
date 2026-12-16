package com.granvia536.oddly.data.ai

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import com.granvia536.oddly.OddlyApplication
import kotlinx.coroutines.CancellationException

/**
 * Runs the editorial pass at 02:00 local time. Each work request handles a
 * bounded batch, then appends another request while work remains. WorkManager
 * may defer execution under Android battery/doze restrictions; 02:00 is the
 * scheduled start, not an exact-alarm guarantee.
 */
class NightlyEditorialWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? OddlyApplication ?: return Result.failure()
        val container = app.container

        return try {
            if (!container.modelDownloadManager.isModelFilePresent()) {
                container.developerMonitor.updateQueues(
                    container.database.articleDao().countUnprocessedArticles(),
                    container.database.articleDao().countArticlesNeedingImages()
                )
                scheduleNextRun(applicationContext)
                return Result.success()
            }

            val modelReady = container.aiEngineManager.ensureReadyIfModelInstalled()
            if (!modelReady) {
                Log.w(TAG, "Gemma is not ready; overnight editorial pass will retry tomorrow.")
                scheduleNextRun(applicationContext)
                return Result.success()
            }

            val dao = container.database.articleDao()
            val pendingBefore = dao.countUnprocessedArticles()
            val pendingImagesBefore = dao.countArticlesNeedingImages()
            container.developerMonitor.updateQueues(pendingBefore, pendingImagesBefore)

            if (pendingBefore > 0) {
                val started = System.currentTimeMillis()
                val processed = container.articleAnalyzer.processPendingBatch(ARTICLES_PER_WORKER)
                val pendingAfter = dao.countUnprocessedArticles()
                Log.i(
                    TAG,
                    "nightly_gemma_batch processed=$processed pending=$pendingAfter durationMs=${System.currentTimeMillis() - started}"
                )
                container.developerMonitor.updateQueues(
                    pendingAfter,
                    dao.countArticlesNeedingImages()
                )

                if (pendingAfter > 0) {
                    return if (processed > 0) {
                        enqueueContinuation(applicationContext)
                        Result.success()
                    } else {
                        Result.retry()
                    }
                }
            }

            // Images are filled only after the pending editorial queue has drained.
            val imagesAdded = container.commonsImageRepository.fillMissingArticleImages(IMAGES_PER_WORKER)
            val imagesRemaining = dao.countArticlesNeedingImages()
            container.developerMonitor.updateQueues(dao.countUnprocessedArticles(), imagesRemaining)
            if (imagesAdded > 0 && imagesRemaining > 0) {
                enqueueContinuation(applicationContext)
            } else {
                scheduleNextRun(applicationContext)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Nightly editorial processing failed", error)
            if (runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                scheduleNextRun(applicationContext)
                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "OddlyNightly"
        private const val UNIQUE_WORK_NAME = "oddly_nightly_editorial"
        private const val ARTICLES_PER_WORKER = 8
        private const val IMAGES_PER_WORKER = 8
        private const val MAX_RETRIES = 4

        /** Schedule the next local 02:00 run without creating duplicate chains. */
        fun scheduleDaily(context: Context) {
            val request = buildRequest(delayUntilNextTwoAm())
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        private fun scheduleNextRun(context: Context) {
            val request = buildRequest(delayUntilNextTwoAm())
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        private fun enqueueContinuation(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<NightlyEditorialWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        private fun buildRequest(delayMs: Long) =
            OneTimeWorkRequestBuilder<NightlyEditorialWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()

        private fun delayUntilNextTwoAm(): Long {
            val now = ZonedDateTime.now()
            var nextRun = now.withHour(2).withMinute(0).withSecond(0).withNano(0)
            if (!nextRun.isAfter(now)) nextRun = nextRun.plusDays(1)
            return Duration.between(now, nextRun).toMillis().coerceAtLeast(0L)
        }
    }
}
