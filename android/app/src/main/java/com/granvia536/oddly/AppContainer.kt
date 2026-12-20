package com.granvia536.oddly

import android.content.Context
import com.granvia536.oddly.data.ai.LocalAiEngineManager
import com.granvia536.oddly.data.ai.FullArticleGemmaProcessor
import com.granvia536.oddly.data.ai.ModelDownloadManager
import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.debug.GemmaTraceLogger
import com.granvia536.oddly.data.db.OddlyDatabase
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.rss.FeedCollector
import com.granvia536.oddly.data.reader.ArticleReaderRepository
import com.granvia536.oddly.data.images.CommonsImageRepository
import com.granvia536.oddly.domain.learning.PreferenceEngine
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val developerMonitor: DeveloperMonitor = DeveloperMonitor()
    val gemmaTraceLogger: GemmaTraceLogger = GemmaTraceLogger(appContext)
    val preferences: AppPreferences = AppPreferences(appContext)
    val database: OddlyDatabase = OddlyDatabase.build(appContext)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val articleReaderRepository: ArticleReaderRepository = ArticleReaderRepository(okHttpClient)

    val commonsImageRepository: CommonsImageRepository = CommonsImageRepository(
        context = appContext,
        client = okHttpClient,
        articleDao = database.articleDao(),
        monitor = developerMonitor
    )

    val modelDownloadManager: ModelDownloadManager = ModelDownloadManager(
        context = appContext,
        okHttpClient = okHttpClient,
        preferences = preferences
    )

    val aiEngineManager: LocalAiEngineManager = LocalAiEngineManager(
        context = appContext,
        downloadManager = modelDownloadManager,
        preferences = preferences,
        traceLogger = gemmaTraceLogger
    )

    val fullArticleGemmaProcessor: FullArticleGemmaProcessor = FullArticleGemmaProcessor(
        articleDao = database.articleDao(),
        articleReader = articleReaderRepository,
        aiEngine = aiEngineManager,
        preferences = preferences,
        monitor = developerMonitor,
        traceLogger = gemmaTraceLogger
    )

    val feedCollector: FeedCollector = FeedCollector(
        context = appContext,
        okHttpClient = okHttpClient,
        articleDao = database.articleDao(),
        feedSourceDao = database.feedSourceDao(),
        preferences = preferences,
        monitor = developerMonitor
    )

    val preferenceEngine: PreferenceEngine = PreferenceEngine(
        articleDao = database.articleDao(),
        swipeHistoryDao = database.swipeHistoryDao(),
        preferenceWeightDao = database.preferenceWeightDao(),
        feedSourceDao = database.feedSourceDao()
    )
}
