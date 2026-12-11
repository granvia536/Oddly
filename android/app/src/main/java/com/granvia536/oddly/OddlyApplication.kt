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
            // Initialize local engine off the main thread once if already installed
            if (container.modelDownloadManager.isModelFilePresent()) {
                container.aiEngineManager.ensureReadyIfModelInstalled()
            }
        }

        val intervalHours = container.preferences.settings.value.refreshIntervalHours
        FeedSyncWorker.schedulePeriodic(this, intervalHours)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.aiEngineManager.onTrimMemory(level)
        }
    }
}
