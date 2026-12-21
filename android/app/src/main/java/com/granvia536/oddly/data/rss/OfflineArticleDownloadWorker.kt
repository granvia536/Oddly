package com.granvia536.oddly.data.rss

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.granvia536.oddly.OddlyApplication
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class OfflineArticleDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? OddlyApplication ?: return Result.failure()
        val container = app.container
        val dao = container.database.articleDao()
        val now = System.currentTimeMillis()
        val retryBefore = now - TimeUnit.DAYS.toMillis(1)
        return try {
            val batch = dao.getArticlesNeedingOfflineText(BATCH_SIZE, retryBefore)
            for (article in batch) {
                try {
                    val text = container.articleReaderRepository.fetchArticleText(article.url)
                    dao.saveOfflineText(article.id, text, System.currentTimeMillis())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val preview = buildString {
                        append(article.title.trim())
                        if (article.description.isNotBlank()) {
                            append("\n\n")
                            append(article.description.trim())
                        }
                    }.trim()
                    if (preview.isNotBlank()) {
                        dao.saveOfflineSummary(
                            article.id,
                            preview,
                            System.currentTimeMillis(),
                            (error.message ?: "Full publisher text unavailable").take(240)
                        )
                    }
                }
            }
            if (batch.size == BATCH_SIZE && dao.countPendingOfflineText(retryBefore) > 0) {
                enqueue(applicationContext)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "oddly_offline_article_download"
        private const val BATCH_SIZE = 5

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<OfflineArticleDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}
