package com.granvia536.oddly.data.prefs

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.SwipeHistoryDao
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import com.granvia536.oddly.data.rss.FeedSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Separate, automatically maintained Downloads backups for the user's persistent
 * content decisions. The JSON files are independent of Room and survive reinstall.
 */
@SuppressLint("NewApi")
class PersistentUserDataBackup(
    private val context: Context,
    private val articleDao: ArticleDao,
    private val swipeHistoryDao: SwipeHistoryDao,
    private val preferences: AppPreferences
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val mutex = Mutex()
    private val pendingPrefs = appContext.getSharedPreferences("oddly_pending_user_state", Context.MODE_PRIVATE)

    companion object {
        private const val ROOT = "Oddly/"
        private const val STRICT_FOLDER = "Strict Exclusions/"
        private const val BOOKMARKS_FOLDER = "Bookmarks/"
        private const val READ_FOLDER = "Read Status/"
        private const val SWIPES_FOLDER = "Swipe History/"
        private const val STRICT_FILE = "strict-content-exclusions.json"
        private const val BOOKMARKS_FILE = "bookmarks.json"
        private const val READ_FILE = "read-status.json"
        private const val SWIPES_FILE = "swipe-history.json"
        private const val PENDING_BOOKMARKS = "bookmarks"
        private const val PENDING_READ = "read"
        private const val PENDING_SWIPES = "swipes"
    }

    suspend fun restoreAll(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                error("Automatic Downloads backups require Android 10 or later.")
            }
            restoreStrictExclusions()
            restoreBookmarks()
            restoreReadStatus()
            restoreSwipeHistory()
            applyPendingArticleStates()
        }
    }

    suspend fun saveAll(): Result<Unit> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    error("Automatic Downloads backups require Android 10 or later.")
                }
                saveStrictExclusions()
                saveBookmarks()
                saveReadStatus()
                saveSwipeHistory()
            }
        }
    }

    suspend fun applyPendingArticleStates() = withContext(Dispatchers.IO) {
        applyPending(PENDING_BOOKMARKS, "canonicalUrl") { item ->
            articleDao.restoreSavedByCanonicalUrl(
                item.getString("canonicalUrl"), true, nullableLong(item, "savedAtEpochMs")
            )
        }
        applyPending(PENDING_READ, "canonicalUrl") { item ->
            articleDao.restoreReadByCanonicalUrl(
                item.getString("canonicalUrl"), true, nullableLong(item, "readAtEpochMs")
            )
        }
        applyPending(PENDING_SWIPES, "canonicalUrl") { item ->
            articleDao.restoreSwipeByCanonicalUrl(
                item.getString("canonicalUrl"),
                item.getInt("swipeState"),
                nullableLong(item, "swipedAtEpochMs")
            )
        }
    }

    private suspend fun restoreStrictExclusions() {
        val raw = readJson(STRICT_FOLDER, STRICT_FILE) ?: return
        val terms = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotBlank) }
        }.getOrElse { raw.split(",").map(String::trim).filter(String::isNotBlank) }
            .distinctBy { it.lowercase(Locale.ROOT) }
        val restored = terms.joinToString(", ")
        val changed = restored != preferences.settings.value.customBlockedKeywords
        if (changed) {
            preferences.update { it.copy(customBlockedKeywords = restored) }
            preferences.saveStrictKeywordsSnapshot(restored)
        }
        val pending = appContext.getSharedPreferences("strict_content_exclusions", Context.MODE_PRIVATE)
            .getBoolean("reprocess_pending", false)
        if (changed || pending) {
            articleDao.markAllForReanalysis()
            FeedSyncWorker.enqueueCurationOnly(appContext)
            appContext.getSharedPreferences("strict_content_exclusions", Context.MODE_PRIVATE)
                .edit().remove("reprocess_pending").apply()
        }
    }

    private suspend fun saveStrictExclusions() {
        val terms = preferences.settings.value.customBlockedKeywords
            .split(",").map(String::trim).filter(String::isNotBlank)
            .distinctBy { it.lowercase(Locale.ROOT) }
        writeJson(STRICT_FOLDER, STRICT_FILE, JSONArray(terms).toString())
    }

    private suspend fun saveBookmarks() {
        val rows = JSONArray()
        articleDao.getAllForDeveloperReport().filter { it.isSaved }.forEach { article ->
            rows.put(JSONObject()
                .put("canonicalUrl", article.canonicalUrl)
                .put("savedAtEpochMs", nullableJson(article.savedAtEpochMs)))
        }
        val merged = mergePendingRows(rows, PENDING_BOOKMARKS)
        writeJson(BOOKMARKS_FOLDER, BOOKMARKS_FILE, JSONObject()
            .put("format", "oddly-bookmarks").put("version", 1).put("items", merged).toString())
    }

    private suspend fun saveReadStatus() {
        val rows = JSONArray()
        articleDao.getAllForDeveloperReport().filter { it.isRead }.forEach { article ->
            rows.put(JSONObject()
                .put("canonicalUrl", article.canonicalUrl)
                .put("readAtEpochMs", nullableJson(article.readAtEpochMs)))
        }
        val merged = mergePendingRows(rows, PENDING_READ)
        writeJson(READ_FOLDER, READ_FILE, JSONObject()
            .put("format", "oddly-read-status").put("version", 1).put("items", merged).toString())
    }

    private suspend fun saveSwipeHistory() {
        val articles = articleDao.getSwipedArticlesForBackup()
        val states = JSONArray()
        articles.forEach { article ->
            states.put(JSONObject()
                .put("canonicalUrl", article.canonicalUrl)
                .put("swipeState", article.swipeState)
                .put("swipedAtEpochMs", nullableJson(article.swipedAtEpochMs)))
        }
        val history = JSONArray()
        swipeHistoryDao.getAllForBackup().forEach { entry ->
            history.put(JSONObject()
                .put("id", entry.id)
                .put("articleId", entry.articleId)
                .put("articleTitle", entry.articleTitle)
                .put("subject", entry.subject)
                .put("subcategoriesCsv", entry.subcategoriesCsv)
                .put("tone", entry.tone)
                .put("humourType", entry.humourType)
                .put("action", entry.action)
                .put("previousSwipeState", entry.previousSwipeState)
                .put("timestampEpochMs", entry.timestampEpochMs)
                .put("keywordsCsv", entry.keywordsCsv))
        }
        val mergedStates = mergePendingRows(states, PENDING_SWIPES)
        writeJson(SWIPES_FOLDER, SWIPES_FILE, JSONObject()
            .put("format", "oddly-swipe-history")
            .put("version", 1)
            .put("states", mergedStates)
            .put("history", history)
            .toString())
    }

    private suspend fun restoreBookmarks() {
        val raw = readJson(BOOKMARKS_FOLDER, BOOKMARKS_FILE) ?: return
        val rows = JSONObject(raw).optJSONArray("items") ?: JSONArray()
        pendingPrefs.edit().putString(PENDING_BOOKMARKS, rows.toString()).apply()
    }

    private suspend fun restoreReadStatus() {
        val raw = readJson(READ_FOLDER, READ_FILE) ?: return
        val rows = JSONObject(raw).optJSONArray("items") ?: JSONArray()
        pendingPrefs.edit().putString(PENDING_READ, rows.toString()).apply()
    }

    private suspend fun restoreSwipeHistory() {
        val raw = readJson(SWIPES_FOLDER, SWIPES_FILE) ?: return
        val root = JSONObject(raw)
        val states = root.optJSONArray("states") ?: JSONArray()
        pendingPrefs.edit().putString(PENDING_SWIPES, states.toString()).apply()

        val history = root.optJSONArray("history") ?: JSONArray()
        if (history.length() > 0) {
            val entries = mutableListOf<SwipeHistoryEntity>()
            for (i in 0 until history.length()) {
                val item = history.getJSONObject(i)
                entries += SwipeHistoryEntity(
                    id = item.getLong("id"),
                    articleId = item.getString("articleId"),
                    articleTitle = item.getString("articleTitle"),
                    subject = item.getString("subject"),
                    subcategoriesCsv = item.getString("subcategoriesCsv"),
                    tone = item.getString("tone"),
                    humourType = item.getString("humourType"),
                    action = item.getInt("action"),
                    previousSwipeState = item.getInt("previousSwipeState"),
                    timestampEpochMs = item.getLong("timestampEpochMs"),
                    keywordsCsv = item.optString("keywordsCsv", "")
                )
            }
            swipeHistoryDao.deleteAllForRestore()
            swipeHistoryDao.insertAllForRestore(entries)
        }
    }

    /** Keep records for articles not yet re-downloaded after a reinstall. */
    private fun mergePendingRows(current: JSONArray, pendingKey: String): JSONArray {
        val byUrl = linkedMapOf<String, JSONObject>()
        for (i in 0 until current.length()) {
            val item = current.getJSONObject(i)
            val url = item.optString("canonicalUrl")
            if (url.isNotBlank()) byUrl[url] = item
        }
        val pending = pendingPrefs.getString(pendingKey, null)?.let { JSONArray(it) } ?: JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.getJSONObject(i)
            val url = item.optString("canonicalUrl")
            if (url.isNotBlank() && url !in byUrl) byUrl[url] = item
        }
        return JSONArray().also { result -> byUrl.values.forEach { result.put(it) } }
    }

    private suspend fun applyPending(
        key: String,
        identityField: String,
        restore: suspend (JSONObject) -> Int
    ) {
        val raw = pendingPrefs.getString(key, null) ?: return
        val pending = JSONArray(raw)
        val remaining = JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.getJSONObject(i)
            // Validate the identity before attempting the update. Unmatched records
            // remain pending until their RSS article is downloaded on this device.
            if (item.optString(identityField).isBlank() || restore(item) == 0) {
                remaining.put(item)
            }
        }
        pendingPrefs.edit().apply {
            if (remaining.length() == 0) remove(key) else putString(key, remaining.toString())
        }.apply()
    }

    private suspend fun readJson(folder: String, fileName: String): String? {
        val uri = findFile(folder, fileName) ?: return null
        return resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    }

    private suspend fun writeJson(folder: String, fileName: String, text: String) {
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + ROOT + folder
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val oldUris = findFiles(relativePath, fileName)
        val tempName = ".$fileName.${System.currentTimeMillis()}.tmp"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, tempName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Android could not create Downloads/Oddly/$folder$fileName.")
        try {
            resolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(text)
                it.flush()
            } ?: error("Could not write $fileName.")
            val published = resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            if (published <= 0) error("Android could not finish saving $fileName.")
            oldUris.forEach { old -> resolver.delete(old, null, null) }
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun findFile(folder: String, fileName: String): Uri? {
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + ROOT + folder
        return findFiles(relativePath, fileName).firstOrNull()
    }

    private fun findFiles(relativePath: String, fileName: String): List<Uri> {
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                MediaStore.MediaColumns.RELATIVE_PATH + "=?",
            arrayOf(fileName, relativePath),
            MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
                }
            }
        }.orEmpty()
    }

    private fun nullableLong(item: JSONObject, key: String): Long? =
        if (item.isNull(key)) null else item.optLong(key).takeIf { item.has(key) }

    private fun nullableJson(value: Long?): Any = value ?: JSONObject.NULL
}
