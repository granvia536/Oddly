package com.granvia536.oddly

import android.app.Application
import android.app.Activity
import android.content.ComponentCallbacks2
import android.os.Bundle
import android.util.Log
import com.granvia536.oddly.data.rss.FeedSyncWorker
import com.granvia536.oddly.data.ai.GemmaNightWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred

class OddlyApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startupRestore = CompletableDeferred<Unit>()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        GemmaNightWorker.scheduleNext(this)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                savePersistentBackups()
            }
        })

        appScope.launch {
            container.persistentUserDataBackup.restoreAll()
                .onFailure { Log.e("OddlyBackup", "Startup restore failed", it) }
            startupRestore.complete(Unit)
            container.feedCollector.ensureDefaultSourcesSeeded()

            // One-time migration: turn off BBC and EL PAÍS feeds for existing
            // installations without overriding any later user preference.
            val migrationPrefs = getSharedPreferences("oddly_migrations", MODE_PRIVATE)
            if (!migrationPrefs.getBoolean("bbc_elpais_feeds_disabled_v1", false)) {
                listOf(
                    "bbc_science",
                    "bbc_entertainment",
                    "elpais_ciencia",
                    "elpais_cultura",
                    "elpais_english"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, false)
                }
                migrationPrefs.edit().putBoolean("bbc_elpais_feeds_disabled_v1", true).apply()
            }

            // One-time migration: keep only the reef and fish feeds enabled,
            // including on installations that already have source preferences.
            if (!migrationPrefs.getBoolean("only_reef_fish_sources_v1", false)) {
                container.database.feedSourceDao().disableAllExceptReefAndFishSources()
                migrationPrefs.edit().putBoolean("only_reef_fish_sources_v1", true).apply()
            }

            // One-time migration: enable the two requested scuba-diving sources
            // on existing installations as well as fresh installs.
            if (!migrationPrefs.getBoolean("scuba_sites_enabled_v1", false)) {
                listOf("padi_blog", "dive_magazine").forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, true)
                }
                migrationPrefs.edit().putBoolean("scuba_sites_enabled_v1", true).apply()
            }

            // DIVE Magazine is excluded because its content requires a paid subscription.
            // Apply this on every launch so an old saved preference cannot re-enable it.
            container.database.feedSourceDao().setEnabled("dive_magazine", false)

            // One-time migration: enable the requested technology, Xiaomi,
            // Barcelona, Spain and cooking sources on existing installations.
            // User changes made after this migration are left untouched.
            if (!migrationPrefs.getBoolean("new_interest_sources_enabled_v1", false)) {
                listOf(
                    "engadget",
                    "the_verge",
                    "xataka",
                    "wired",
                    "xiaomi_time",
                    "xiaomi_today",
                    "barcelona_ajuntament",
                    "serious_eats",
                    "skinnytaste",
                    "bon_appetit",
                    "budget_bytes"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, true)
                }
                migrationPrefs.edit().putBoolean("new_interest_sources_enabled_v1", true).apply()
            }

            // Remove Spanish general-news sources that frequently publish politics or restrict article access.
            // Xataka remains enabled for Spanish-language technology coverage; the selected Barcelona feeds
            // remain enabled when their RSS endpoints are available.
            if (!migrationPrefs.getBoolean("spanish_general_news_sources_disabled_v1", false)) {
                listOf(
                    "elpuntavui_barcelona",
                    "lavanguardia_catalunya",
                    "eldiario",
                    "the_local_spain"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, false)
                }
                migrationPrefs.edit().putBoolean("spanish_general_news_sources_disabled_v1", true).apply()
            }

            // Enable every source from the requested gadgets, Xiaomi, Barcelona, Spain and cooking shortlist.
            // Headlines and RSS summaries are used for curation; article pages are fetched only when opened.
            if (!migrationPrefs.getBoolean("complete_requested_source_list_v1", false)) {
                listOf(
                    "engadget",
                    "the_verge",
                    "gizmodo",
                    "techcrunch",
                    "wired",
                    "cnet",
                    "digital_trends",
                    "techradar",
                    "the_gadgeteer",
                    "xataka",
                    "xiaomi_time",
                    "xiaomi_today",
                    "xiaomi_corporation",
                    "barcelona_ajuntament",
                    "shbarcelona",
                    "barcelona_navigator",
                    "el_mundo_spain",
                    "elpais_main",
                    "el_confidencial_spain",
                    "efe_english",
                    "serious_eats",
                    "bon_appetit",
                    "the_kitchn",
                    "budget_bytes",
                    "skinnytaste",
                    "love_and_lemons",
                    "cafe_delites",
                    "epicurious",
                    "eater",
                    "tasting_table"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, true)
                }
                migrationPrefs.edit().putBoolean("complete_requested_source_list_v1", true).apply()
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }

            // The complete-source migration previously re-enabled four general-news feeds
            // that were intentionally disabled to keep political coverage out of Discover.
            // Re-apply the user's politics-free source selection on existing installations.
            if (!migrationPrefs.getBoolean("politics_free_general_sources_v2", false)) {
                listOf(
                    "elpuntavui_barcelona",
                    "lavanguardia_catalunya",
                    "eldiario",
                    "the_local_spain"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, false)
                }
                migrationPrefs.edit().putBoolean("politics_free_general_sources_v2", true).apply()
            }

            // One-time cleanup: remove feeds that were disabled previously, plus
            // feeds that had been re-enabled by the old full-text migration but remain
            // marked UNREADABLE. These sources are no longer part of the app.
            if (!migrationPrefs.getBoolean("remove_previously_disabled_sources_v1", false)) {
                container.database.feedSourceDao().deletePreviouslyDisabledSources()
                migrationPrefs.edit().putBoolean("remove_previously_disabled_sources_v1", true).apply()
            }

            // Reclassify existing stories with the expanded Spanish/Catalan politics filter.
            if (!migrationPrefs.getBoolean("politics_filter_reanalysis_v2", false)) {
                container.database.articleDao().markAllForReanalysis()
                migrationPrefs.edit().putBoolean("politics_filter_reanalysis_v2", true).apply()
                if (container.modelDownloadManager.isModelFilePresent()) {
                    FeedSyncWorker.enqueueCurationOnly(this@OddlyApplication)
                }
            }

            // One-time restore of the requested English-language publishers.
            if (!migrationPrefs.getBoolean("guardian_la_times_sources_v1", false)) {
                listOf("guardian_culture", "guardian_science", "la_times").forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, true)
                }
                migrationPrefs.edit().putBoolean("guardian_la_times_sources_v1", true).apply()
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }

            // Add XiaomiTime for existing installations as well as fresh installs.
            if (!migrationPrefs.getBoolean("xiaomitime_rss_enabled_v1", false)) {
                container.database.feedSourceDao().setEnabled("xiaomitime", true)
                migrationPrefs.edit().putBoolean("xiaomitime_rss_enabled_v1", true).apply()
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }

            // Add GQ for existing installations as well as fresh installs.
            if (!migrationPrefs.getBoolean("gq_rss_enabled_v1", false)) {
                container.database.feedSourceDao().setEnabled("gq", true)
                migrationPrefs.edit().putBoolean("gq_rss_enabled_v1", true).apply()
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }

            // Restore Spanish and Catalan newspaper feeds. Keep the publishers enabled;
            // the article-level classifier removes political stories before Discover.
            if (!migrationPrefs.getBoolean("restore_spanish_newspapers_v3", false)) {
                listOf(
                    "elpais_ciencia",
                    "elpais_cultura",
                    "elpuntavui_barcelona",
                    "lavanguardia_catalunya",
                    "eldiario"
                ).forEach { sourceId ->
                    container.database.feedSourceDao().setEnabled(sourceId, true)
                }
                migrationPrefs.edit().putBoolean("restore_spanish_newspapers_v3", true).apply()
                container.database.articleDao().markAllForReanalysis()
                if (container.modelDownloadManager.isModelFilePresent()) {
                    FeedSyncWorker.enqueueCurationOnly(this@OddlyApplication)
                }
                FeedSyncWorker.enqueueNow(this@OddlyApplication)
            }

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

    suspend fun awaitStartupRestore() {
        startupRestore.await()
    }

    /** Save the four independent Downloads backups outside the Activity lifecycle. */
    fun savePersistentBackups() {
        if (!::container.isInitialized) return
        appScope.launch {
            startupRestore.await()
            container.persistentUserDataBackup.saveAll()
                .onFailure { Log.e("OddlyBackup", "Automatic backup failed", it) }
        }
    }

    /**
     * Read acknowledgements must outlive the Activity/ViewModel that initiated them.
     * Keep this tiny Room write in the Application scope so immediately closing
     * Discover cannot cancel the persistence operation.
     */
    fun persistArticleRead(articleId: String) {
        appScope.launch {
            container.database.articleDao().markRead(
                articleId = articleId,
                readAtEpochMs = System.currentTimeMillis()
            )
            container.persistentUserDataBackup.saveAll()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.aiEngineManager.onTrimMemory(level)
            if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                savePersistentBackups()
            }
        }
    }

    companion object {
        private const val BACKGROUND_REFRESH_AGE_MS = 2L * 60L * 60L * 1000L
    }
}
