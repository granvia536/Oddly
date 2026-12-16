package com.granvia536.oddly.data.debug

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keyword troubleshooting log. It records request settings, a short source
 * preview, Gemma's exact keyword response, parsing outcome and failures.
 * The complete publisher article is never written to the log.
 */
class GemmaTraceLogger(context: Context) {
    private val appContext = context.applicationContext
    private val logFile = File(appContext.filesDir, "logs/oddly-gemma-trace.txt").apply {
        parentFile?.mkdirs()
        if (!exists()) createNewFile()
    }
    private val timestampFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun record(event: String, details: String) {
        val compact = compactDetails(event, details) ?: return
        runCatching {
            // Discard the old verbose-format log once, so the first export after
            // this update is compact rather than carrying megabytes of old data.
            if (!compactFormatStarted) {
                logFile.writeText("")
                compactFormatStarted = true
            }
            logFile.appendText(
                "${timestampFormat.format(Date())} | $event\n$compact\n"
            )
        }
    }

    private fun compactDetails(event: String, details: String): String? {
        val lines = details.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        fun line(prefix: String) = lines.firstOrNull { it.startsWith(prefix, ignoreCase = true) }
        fun short(value: String?, limit: Int = 220) = value?.take(limit)

        return when (event) {
            "ARTICLE CHUNK PLAN" -> listOfNotNull(
                line("Title:"), line("Article characters:"), line("Chunk count:"),
                line("Coverage:"), line("Chunk sizes:")
            ).joinToString(" | ").ifBlank { null }

            "ARTICLE ASSESSMENT REJECTED",
            "INFERENCE FAILURE",
            "STRUCTURED RESPONSE ERROR",
            "JSON FALLBACK ERROR",
            "MODEL ENGINE INITIALIZATION FAILURE" -> {
                val useful = lines.filter {
                    it.startsWith("Title:", true) ||
                    it.startsWith("Backend:", true) ||
                    it.contains("Exception") ||
                    it.startsWith("Caused by:", true) ||
                    it.startsWith("Gemma ") ||
                    it.startsWith("Structured ") ||
                    it.startsWith("LiteRT")
                }.take(4)
                short(useful.joinToString(" | ").ifBlank { lines.firstOrNull() }, 500)
            }

            "KEYWORD REQUEST" -> short(details.lineSequence().joinToString(" "), 650)
            "KEYWORD RESPONSE" -> short(details.lineSequence().joinToString(" "), 900)
            "KEYWORD PARSE RESULT" -> short(details.lineSequence().joinToString(" "), 500)
            "KEYWORD PARSE FAILURE",
            "KEYWORD GENERATION FAILURE",
            "PLAIN-TEXT ARTICLE TEST FAILED" -> short(details.lineSequence().joinToString(" "), 900)

            "STRUCTURED JSON VALIDATION" -> {
                if (!details.startsWith("Structured output rejected:", true)) null
                else short(details.replace('\n', ' '), 300)
            }

            "JSON FALLBACK REQUEST" -> "Fallback inference was needed."
            "STRUCTURED RESPONSE",
            "JSON FALLBACK RESPONSE" -> short(
                lines.filter { it.startsWith("Duration:", true) || it.startsWith("Raw response characters:", true) }
                    .joinToString(" | "), 180
            )
            "CHUNK NOTE RETRY" -> short(lines.firstOrNull(), 240)
            "CHUNK NOTE RETRY SUCCESS",
            "NOTE COMPACTION RETRY SUCCESS",
            "FINAL SUBJECT RETRY",
            "FINAL ASSESSMENT RETRY" -> short(lines.firstOrNull(), 240)
            "NOTE COMPACTION RETRY" -> short(lines.firstOrNull(), 220)
            "ASSESSMENT COMPLETE" -> short(details.replace('\n', ' '), 520)

            // Everything else is routine or duplicates information above.
            else -> null
        }
    }

    @Volatile
    private var compactFormatStarted = false

    fun currentLogSizeBytes(): Long = logFile.length()

    suspend fun exportToDownloads(): String = withContext(Dispatchers.IO) {
        check(logFile.isFile && logFile.length() > 0L) {
            "No Gemma diagnostic events have been logged yet."
        }
        val displayName = "Oddly-Gemma-trace-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = appContext.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                values
            ) ?: error("Android could not create the trace file in Downloads.")
            try {
                appContext.contentResolver.openOutputStream(uri, "w")?.use { output ->
                    logFile.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Android could not open the trace file for writing.")
                val ready = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                appContext.contentResolver.update(uri, ready, null, null)
            } catch (error: Exception) {
                appContext.contentResolver.delete(uri, null, null)
                throw error
            }
        } else {
            val downloads = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: error("Downloads storage is unavailable.")
            val destination = File(downloads, displayName)
            logFile.copyTo(destination, overwrite = true)
        }
        displayName
    }
}
