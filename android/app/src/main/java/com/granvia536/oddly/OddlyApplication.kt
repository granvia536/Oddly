package com.granvia536.oddly

import android.app.Application
import com.granvia536.oddly.data.rss.FeedSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OddlyApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        appScope.launch {
            container.feedCollector.ensureDefaultSourcesSeeded()

            val lastSync = container.preferences.settings.value.lastSyncEpochMs
            val syncIsStale = lastSync == 0L ||
                System.currentTimeMillis() - lastSync >= BACKGROUND_REFRESH_AGE_MS
            val hasUnprocessedArticles = container.database.articleDao()
                .getUnprocessedArticles(1)
                .isNotEmpty()

            // Keep the first screen responsive: WorkManager fetches and curates
            // while the app is open or in the background.
            if (syncIsStale ||
                (container.modelDownloadManager.isModelFilePresent() && hasUnprocessedArticles)
            ) {
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }
        }

        FeedSyncWorker.schedulePeriodic(
            this,
            container.preferences.settings.value.refreshIntervalHours
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.aiEngineManager.onTrimMemory(level)
        }
    }

    companion object {
        private const val BACKGROUND_REFRESH_AGE_MS = 2L * 60L * 60L * 1000L
    }
}
