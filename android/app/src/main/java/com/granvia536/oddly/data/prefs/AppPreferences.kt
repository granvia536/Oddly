package com.granvia536.oddly.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Gemma inference is enabled only for the scheduled overnight keyword-learning task. */
const val OVERNIGHT_GEMMA_ENABLED = true

val DEFAULT_STRICT_BLOCK_KEYWORDS = listOf(
    "trump", "donald trump", "gaza", "barca", "soccer", "football", "padel", "futbol", "puigdemont",
    "elon musk", "futbolistas", "baloncesto", "ada colau"
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Editorial Cream"),
    DARK("Midnight Ink")
}

enum class LanguageFilter(val code: String, val label: String) {
    ALL("all", "All Languages"),
    ENGLISH("en", "English"),
    SPANISH("es", "Español")
}

enum class AiBackendPreference(val label: String) {
    AUTO_CPU_FIRST("Balanced CPU (Recommended)"),
    GPU_WITH_FALLBACK("GPU with CPU Fallback"),
    CPU_ONLY("CPU Only")
}

data class OddlySettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val languageFilter: LanguageFilter = LanguageFilter.ALL,
    val refreshIntervalHours: Long = 8L,
    // 0 = daily at 04:00; positive values run at a testing interval in minutes.
    val gemmaIntervalMinutes: Long = 0L,
    val excludePoliticsAndElections: Boolean = true,
    val excludeWarsAndTerrorism: Boolean = true,
    val excludeDisastersAndTragedies: Boolean = true,
    val excludeSeriousCrime: Boolean = true,
    val excludeRoutineFinance: Boolean = true,
    val customBlockedKeywords: String = DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(","),
    val explorationRate: Float = 0.18f,
    val backendPreference: AiBackendPreference = AiBackendPreference.AUTO_CPU_FIRST,
    val modelDownloadUrl: String = DEFAULT_MODEL_URL,
    val huggingFaceToken: String = "",
    val verifiedModelSha256: String = "",
    val verifiedModelSizeBytes: Long = 0L,
    val lastSyncEpochMs: Long = 0L,
    val saveTasteBackupLocally: Boolean = true,
    val darkArticleReader: Boolean = true,
    val learnedAllowedKeywords: String = ""
) {
    val activeExclusionTopics: List<String>
        get() = buildList {
            if (excludePoliticsAndElections) add("politics, elections, legislation, partisan disputes")
            if (excludeWarsAndTerrorism) add("wars, armed conflict, military strikes, terrorism")
            if (excludeDisastersAndTragedies) add("natural disasters, fatal accidents, tragedies, depressing grief")
            if (excludeSeriousCrime) add("murder, violent crime, court trials, abuse")
            if (excludeRoutineFinance) add("stock markets, quarterly earnings, interest rates, routine financial news")
            customBlockedKeywords.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { add(it) }
        }

    companion object {
        const val DEFAULT_MODEL_URL =
            "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.litertlm"
        const val MODEL_FILE_NAME = "gemma3-1b-it-int4.litertlm"
        const val EXPECTED_MODEL_MIN_BYTES = 250_000_000L
    }
}

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("oddly_prefs", Context.MODE_PRIVATE)

    init {
        // Add these requested permanent exclusions to existing installations exactly once.
        if (!prefs.getBoolean("strict_block_trump_gaza_migration_v1", false)) {
            val existing = if (prefs.contains("strict_blocked_v2")) {
                prefs.getString("strict_blocked_v2", "") ?: ""
            } else {
                (DEFAULT_STRICT_BLOCK_KEYWORDS +
                    (prefs.getString("custom_blocked", "") ?: "").split(",")
                        .map { it.trim() }.filter { it.isNotBlank() })
                    .distinctBy { it.lowercase() }
                    .joinToString(",")
            }
            val updated = (existing.split(",").map { it.trim() } +
                listOf("trump", "donald trump", "gaza"))
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", updated)
                .putString("custom_blocked", updated)
                .putBoolean("strict_block_trump_gaza_migration_v1", true)
                .apply()
        }
    }

    private val _settings = MutableStateFlow(readFromPrefs())
    val settings: StateFlow<OddlySettings> = _settings.asStateFlow()

    private fun readFromPrefs(): OddlySettings {
        // Always open Oddly in Midnight Ink; in-session theme changes remain available.
        val theme = ThemeMode.DARK
        val lang = runCatching {
            LanguageFilter.valueOf(prefs.getString("language_filter", LanguageFilter.ALL.name) ?: LanguageFilter.ALL.name)
        }.getOrDefault(LanguageFilter.ALL)
        val backend = runCatching {
            AiBackendPreference.valueOf(
                prefs.getString("backend_pref", AiBackendPreference.AUTO_CPU_FIRST.name)
                    ?: AiBackendPreference.AUTO_CPU_FIRST.name
            )
        }.getOrDefault(AiBackendPreference.AUTO_CPU_FIRST)

        val strictKeywords = if (prefs.contains("strict_blocked_v2")) {
            prefs.getString("strict_blocked_v2", "") ?: ""
        } else {
            (DEFAULT_STRICT_BLOCK_KEYWORDS +
                (prefs.getString("custom_blocked", "") ?: "").split(",").map { it.trim() }.filter { it.isNotBlank() })
                .distinctBy { it.lowercase() }
                .joinToString(",")
        }

        return OddlySettings(
            themeMode = theme,
            languageFilter = lang,
            refreshIntervalHours = prefs.getLong("refresh_hours", 8L),
            gemmaIntervalMinutes = prefs.getLong("gemma_interval_minutes", 0L).coerceIn(0L, 60L),
            excludePoliticsAndElections = prefs.getBoolean("excl_politics", true),
            excludeWarsAndTerrorism = prefs.getBoolean("excl_wars", true),
            excludeDisastersAndTragedies = prefs.getBoolean("excl_disasters", true),
            excludeSeriousCrime = prefs.getBoolean("excl_crime", true),
            excludeRoutineFinance = prefs.getBoolean("excl_finance", true),
            customBlockedKeywords = strictKeywords,
            explorationRate = prefs.getFloat("exploration_rate", 0.18f),
            backendPreference = backend,
            modelDownloadUrl = prefs.getString("model_url", OddlySettings.DEFAULT_MODEL_URL)
                ?: OddlySettings.DEFAULT_MODEL_URL,
            huggingFaceToken = prefs.getString("hf_token", "") ?: "",
            verifiedModelSha256 = prefs.getString("model_sha256", "") ?: "",
            verifiedModelSizeBytes = prefs.getLong("model_size_bytes", 0L),
            lastSyncEpochMs = prefs.getLong("last_sync_epoch_ms", 0L),
            saveTasteBackupLocally = prefs.getBoolean("save_taste_backup_locally", true),
            darkArticleReader = if (!prefs.getBoolean("dark_article_reader_default_v1", false)) { prefs.edit().putBoolean("dark_article_reader", true).putBoolean("dark_article_reader_default_v1", true).commit(); true } else { prefs.getBoolean("dark_article_reader", true) },
            learnedAllowedKeywords = prefs.getString("learned_allowed_keywords", "") ?: ""
        )
    }

    fun update(transform: (OddlySettings) -> OddlySettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putString("theme_mode", next.themeMode.name)
            .putString("language_filter", next.languageFilter.name)
            .putLong("refresh_hours", next.refreshIntervalHours)
            .putLong("gemma_interval_minutes", next.gemmaIntervalMinutes.coerceIn(0L, 60L))
            .putBoolean("excl_politics", next.excludePoliticsAndElections)
            .putBoolean("excl_wars", next.excludeWarsAndTerrorism)
            .putBoolean("excl_disasters", next.excludeDisastersAndTragedies)
            .putBoolean("excl_crime", next.excludeSeriousCrime)
            .putBoolean("excl_finance", next.excludeRoutineFinance)
            .putString("custom_blocked", next.customBlockedKeywords)
            .putString("strict_blocked_v2", next.customBlockedKeywords)
            .putFloat("exploration_rate", next.explorationRate)
            .putString("backend_pref", next.backendPreference.name)
            .putString("model_url", next.modelDownloadUrl.ifBlank { OddlySettings.DEFAULT_MODEL_URL })
            .putString("hf_token", next.huggingFaceToken.trim())
            .putString("model_sha256", next.verifiedModelSha256)
            .putLong("model_size_bytes", next.verifiedModelSizeBytes)
            .putLong("last_sync_epoch_ms", next.lastSyncEpochMs)
            .putBoolean("save_taste_backup_locally", next.saveTasteBackupLocally)
            .putBoolean("dark_article_reader", next.darkArticleReader)
            .putString("learned_allowed_keywords", next.learnedAllowedKeywords)
            .apply()
        _settings.value = next
    }
}
