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
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.db.SwipeHistoryDao
import com.granvia536.oddly.data.db.SwipeHistoryEntity
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocalTasteBackup(
    private val context: Context,
    private val articleDao: ArticleDao,
    private val swipeHistoryDao: SwipeHistoryDao,
    private val preferenceWeightDao: PreferenceWeightDao
) {
    private val saveMutex = Mutex()
    private val pendingPrefs = context.applicationContext.getSharedPreferences("oddly_prefs", Context.MODE_PRIVATE)

    companion object {
        const val FILE_NAME = "oddly-taste-backup.json"
        private const val PENDING_SWIPES_KEY = "pending_taste_backup_swipes"
    }

    private val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Oddly/Taste Backup/"

    @SuppressLint("NewApi")
    suspend fun save(): Result<Unit> = saveMutex.withLock { withContext(Dispatchers.IO) { runCatching {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Automatic local backup requires Android 10 or later."
        }
        val root = JSONObject()
        root.put("format", "oddly-taste-backup")
        root.put("version", 1)

        val weights = JSONArray()
        preferenceWeightDao.getAll().forEach { item ->
            weights.put(JSONObject()
                .put("key", item.key)
                .put("dimension", item.dimension)
                .put("label", item.label)
                .put("weight", item.weight.toDouble())
                .put("positiveCount", item.positiveCount)
                .put("negativeCount", item.negativeCount)
                .put("lastUpdatedEpochMs", item.lastUpdatedEpochMs))
        }
        root.put("weights", weights)

        val swipes = JSONArray()
        articleDao.getSwipedArticlesForBackup().forEach { item ->
            swipes.put(JSONObject()
                .put("canonicalUrl", item.canonicalUrl)
                .put("swipeState", item.swipeState)
                .put("swipedAtEpochMs", item.swipedAtEpochMs ?: JSONObject.NULL))
        }
        root.put("swipes", swipes)

        val history = JSONArray()
        swipeHistoryDao.getAllForBackup().forEach { item ->
            history.put(JSONObject()
                .put("id", item.id)
                .put("articleId", item.articleId)
                .put("articleTitle", item.articleTitle)
                .put("subject", item.subject)
                .put("subcategoriesCsv", item.subcategoriesCsv)
                .put("keywordsCsv", item.keywordsCsv)
                .put("tone", item.tone)
                .put("humourType", item.humourType)
                .put("action", item.action)
                .put("previousSwipeState", item.previousSwipeState)
                .put("timestampEpochMs", item.timestampEpochMs))
        }
        root.put("history", history)

        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val filesCollection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        // Search the broader Files collection as well as Downloads. Some device
        // media providers expose a Downloads file here even when the Downloads
        // collection lookup misses it.
        fun findExistingBackup(): Uri? {
            var exactMatch: Uri? = null
            var newestFallback: Uri? = null
            var newestModified = Long.MIN_VALUE
            resolver.query(
                filesCollection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED
                ),
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf(relativePath, "oddly-taste-backup%.json"),
                null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val itemUri = ContentUris.withAppendedId(filesCollection, cursor.getLong(idColumn))
                    val name = cursor.getString(nameColumn)
                    if (name == FILE_NAME) {
                        exactMatch = itemUri
                        break
                    }
                    val modified = if (cursor.isNull(modifiedColumn)) 0L else cursor.getLong(modifiedColumn)
                    if (modified > newestModified) {
                        newestModified = modified
                        newestFallback = itemUri
                    }
                }
            }
            return exactMatch ?: newestFallback
        }

        var uri = findExistingBackup()
        var isNewFile = false
        if (uri == null) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            // A file can appear between the lookup and insert. If Android rejects
            // the name as already present, look it up again before making a
            // timestamped fallback so the previous backup is never overwritten.
            val insertedUri = runCatching { resolver.insert(collection, values) }.getOrNull()
            if (insertedUri != null) {
                uri = insertedUri
                isNewFile = true
            } else {
                uri = findExistingBackup()
                if (uri == null) {
                    val fallbackName = "${FILE_NAME.removeSuffix(".json")}-${System.currentTimeMillis()}.json"
                    val fallbackValues = ContentValues(values).apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fallbackName)
                    }
                    uri = resolver.insert(collection, fallbackValues)
                        ?: error("Android could not create the backup file.")
                    isNewFile = true
                }
            }
        }

        resolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
            it.write(root.toString())
        } ?: error("Could not write the backup file.")

        if (isNewFile) {
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
    } } }

    suspend fun restore(uri: Uri): Result<Int> = withContext(Dispatchers.IO) { runCatching {
        val json = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("Could not open the selected backup.")
        val root = JSONObject(json)
        require(root.optString("format") == "oddly-taste-backup") {
            "This is not an Oddly taste backup file."
        }
        require(root.optInt("version") == 1) { "This backup version is not supported." }

        val restoredWeights = mutableListOf<PreferenceWeightEntity>()
        val weights = root.optJSONArray("weights") ?: JSONArray()
        for (i in 0 until weights.length()) {
            val item = weights.getJSONObject(i)
            restoredWeights += PreferenceWeightEntity(
                key = item.getString("key"),
                dimension = item.getString("dimension"),
                label = item.getString("label"),
                weight = item.getDouble("weight").toFloat(),
                positiveCount = item.getInt("positiveCount"),
                negativeCount = item.getInt("negativeCount"),
                lastUpdatedEpochMs = item.getLong("lastUpdatedEpochMs")
            )
        }

        val restoredHistory = mutableListOf<SwipeHistoryEntity>()
        val history = root.optJSONArray("history") ?: JSONArray()
        for (i in 0 until history.length()) {
            val item = history.getJSONObject(i)
            restoredHistory += SwipeHistoryEntity(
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

        val swipes = root.optJSONArray("swipes") ?: JSONArray()
        preferenceWeightDao.clearAll()
        if (restoredWeights.isNotEmpty()) preferenceWeightDao.upsertAll(restoredWeights)
        swipeHistoryDao.deleteAllForRestore()
        if (restoredHistory.isNotEmpty()) swipeHistoryDao.insertAllForRestore(restoredHistory)

        pendingPrefs.edit().putString(PENDING_SWIPES_KEY, swipes.toString()).apply()
        val matchedStories = applyPendingSwipeStates()
        restoredWeights.size + matchedStories
    } }

    suspend fun applyPendingSwipeStates(): Int = withContext(Dispatchers.IO) {
        val pendingText = pendingPrefs.getString(PENDING_SWIPES_KEY, null) ?: return@withContext 0
        val pending = JSONArray(pendingText)
        val remaining = JSONArray()
        var restored = 0
        for (i in 0 until pending.length()) {
            val item = pending.getJSONObject(i)
            val count = articleDao.restoreSwipeByCanonicalUrl(
                item.getString("canonicalUrl"),
                item.getInt("swipeState"),
                if (item.isNull("swipedAtEpochMs")) null else item.getLong("swipedAtEpochMs")
            )
            if (count > 0) restored += count else remaining.put(item)
        }
        pendingPrefs.edit().apply {
            if (remaining.length() == 0) remove(PENDING_SWIPES_KEY)
            else putString(PENDING_SWIPES_KEY, remaining.toString())
        }.apply()
        restored
    }

}
