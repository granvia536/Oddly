package com.granvia536.oddly.data.ai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.Normalizer
import java.util.Locale

data class GemmaKeywordStatus(
    val attemptedNights: Int = 0,
    val completedNights: Int = 0,
    val lastRunAtEpochMs: Long = 0L,
    val lastResult: String = "Not run yet",
    val blockedKeywords: List<String> = emptyList()
)

/** Stores persistent results from the dedicated overnight Gemma task. */
class GemmaKeywordStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("oddly_gemma_night", Context.MODE_PRIVATE)
    private val lock = Any()
    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<GemmaKeywordStatus> = _status.asStateFlow()

    fun blockedKeywords(): List<String> = _status.value.blockedKeywords

    fun findMatch(text: String): String? {
        val normalizedText = normalize(text)
        return blockedKeywords().firstOrNull { phrase ->
            val normalizedPhrase = normalize(phrase)
            normalizedPhrase.isNotBlank() &&
                Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(normalizedPhrase) + "(?![\\p{L}\\p{N}])")
                    .containsMatchIn(normalizedText)
        }
    }

    fun recordRun(success: Boolean, keywords: List<String>, result: String) {
        synchronized(lock) {
            val old = readStatus()
            val cleaned = if (success) {
                (old.blockedKeywords + keywords.map { it.trim().lowercase(Locale.ROOT) })
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase(Locale.ROOT) }
                    .take(50)
            } else old.blockedKeywords
            prefs.edit()
                .putInt("attempted_nights", old.attemptedNights + 1)
                .putInt("completed_nights", old.completedNights + if (success) 1 else 0)
                .putLong("last_run_ms", System.currentTimeMillis())
                .putString("last_result", result.take(240))
                .putString("blocked_keywords", cleaned.joinToString("\n"))
                .commit()
            _status.value = readStatus()
        }
    }

    private fun readStatus() = GemmaKeywordStatus(
        attemptedNights = prefs.getInt("attempted_nights", 0),
        completedNights = prefs.getInt("completed_nights", 0),
        lastRunAtEpochMs = prefs.getLong("last_run_ms", 0L),
        lastResult = prefs.getString("last_result", "Not run yet") ?: "Not run yet",
        blockedKeywords = (prefs.getString("blocked_keywords", "") ?: "")
            .lines().map { it.trim() }.filter { it.isNotBlank() }
    )

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }
}
