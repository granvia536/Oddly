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
 * Persistent, append-only record of the complete Gemma request/response path.
 * The private working log survives app restarts and can be copied to Downloads
 * from the developer diagnostics panel.
 */
class GemmaTraceLogger(context: Context) {
    private val appContext = context.applicationContext
    private val logFile = File(appContext.filesDir, "logs/oddly-gemma-trace.txt").apply {
        parentFile?.mkdirs()
        if (!exists()) createNewFile()
    }
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)

    @Synchronized
    fun record(event: String, details: String) {
        runCatching {
            logFile.appendText(
                "\n\n========== ${timestampFormat.format(Date())} | $event ==========\n" +
                    details + "\n"
            )
        }
    }

    fun currentLogSizeBytes(): Long = logFile.length()

    suspend fun exportToDownloads(): String = withContext(Dispatchers.IO) {
        check(logFile.isFile && logFile.length() > 0L) {
            "The Gemma trace is empty. Run an assessment first."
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
