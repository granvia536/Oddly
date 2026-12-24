package com.granvia536.oddly.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Gemma inference is enabled only for the scheduled overnight keyword-learning task. */
const val OVERNIGHT_GEMMA_ENABLED = true

private val LEGACY_KOTLIN_BLOCK_TERMS = listOf(
    "politics",
    "political",
    "election",
    "elections",
    "electoral",
    "referendum",
    "parliament",
    "politician",
    "politicians",
    "political party",
    "puigdemont",
    "junts per catalunya",
    "erc",
    "psc",
    "psoe",
    "gobierno",
    "presidente del gobierno",
    "president del govern",
    "ministro",
    "ministra",
    "ministerio",
    "parlamento",
    "partido politico",
    "partido político",
    "campana electoral",
    "campaña electoral",
    "alcalde",
    "alcaldesa",
    "govern",
    "conseller",
    "consellera",
    "parlament",
    "eleccions municipals",
    "vox",
    "partido popular",
    "pedro sanchez",
    "salvador illa",
    "oriol junqueras",
    "independentismo",
    "procés",
    "legislation",
    "congreso de los diputados",
    "senado español",
    "elecciones",
    "política",
    "político",
    "partidos políticos",
    "referéndum",
    "eleccions",
    "congrés",
    "war",
    "armed conflict",
    "military strike",
    "airstrike",
    "missile attack",
    "invasion",
    "invasión",
    "invasio",
    "invasió",
    "terrorism",
    "terrorist attack",
    "hostage",
    "bombing",
    "guerra",
    "conflicto armado",
    "conflicte armat",
    "bombardeo",
    "bombardeig",
    "rehén",
    "ostatge",
    "ataque militar",
    "atac militar",
    "terrorismo",
    "terrorisme",
    "atentado",
    "atemptat",
    "earthquake",
    "tsunami",
    "hurricane",
    "wildfire",
    "flood",
    "landslide",
    "fatal accident",
    "plane crash",
    "train crash",
    "tragedy",
    "terremoto",
    "terratrèmol",
    "inundación",
    "inundacio",
    "inundació",
    "huracan",
    "huracán",
    "huracà",
    "incendio forestal",
    "incendi forestal",
    "accidente mortal",
    "accident mortal",
    "accidente de tren",
    "accidente aéreo",
    "tragedia",
    "tragèdia",
    "murder",
    "homicide",
    "manslaughter",
    "rape",
    "sexual assault",
    "kidnapping",
    "violent crime",
    "court trial",
    "abuse",
    "robbery",
    "asesinato",
    "assassinat",
    "homicidio",
    "homicidi",
    "violación",
    "violacio",
    "violació",
    "secuestro",
    "segrest",
    "agresión sexual",
    "agressió sexual",
    "robo violento",
    "robatori violent",
    "juicio penal",
    "stock market",
    "quarterly earnings",
    "share price",
    "interest rates",
    "central bank",
    "inflation report",
    "market close",
    "earnings report",
    "bolsa",
    "inflacion",
    "inflación",
    "inflacio",
    "inflació",
    "tipos de interés",
    "tipus d interes",
    "resultados trimestrales",
    "resultats trimestrals"
)

private val ADDITIONAL_REQUESTED_BLOCK_TERMS = listOf(
    "ai",
    "ia",
    "elon",
    "musk",
    "palantar",
    "tesla",
    "lakers",
    "nba",
    "nfl",
    "spacex",
    "ultraderecha",
    "rams",
    "coupon",
    "coupons",
    "cupón",
    "ucrania",
    "jensen",
    "huang",
    "waymo",
    "weride",
    "uber",
    "doctor doom",
    "doom",
    "doomsday",
    "marvel",
    "avengers",
    "baskonia",
    "nvidia"
)

val DEFAULT_STRICT_BLOCK_KEYWORDS = (
    listOf(
        "trump", "donald trump", "gaza", "barca", "soccer", "football", "padel", "futbol",
        "futbolistas", "baloncesto", "ada colau", "elon musk"
    ) + LEGACY_KOTLIN_BLOCK_TERMS + ADDITIONAL_REQUESTED_BLOCK_TERMS
).distinct()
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
        // Migrate every former hard-coded Kotlin exclusion into the editable list once.
        if (!prefs.getBoolean("strict_kotlin_terms_migrated_v1", false)) {
            val existing = if (prefs.contains("strict_blocked_v2")) {
                prefs.getString("strict_blocked_v2", "") ?: ""
            } else {
                (DEFAULT_STRICT_BLOCK_KEYWORDS +
                    (prefs.getString("custom_blocked", "") ?: "").split(",").map { it.trim() })
                    .filter { it.isNotBlank() }
                    .joinToString(",")
            }
            val migrated = (existing.split(",").map { it.trim() } + LEGACY_KOTLIN_BLOCK_TERMS)
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", migrated)
                .putString("custom_blocked", migrated)
                .putBoolean("strict_kotlin_terms_migrated_v1", true)
                .apply()
        }
        // Keep a recoverable on-device snapshot for the Settings Load button.
        // Append the user's newly requested exclusions to existing installations once,
        // without replacing any words the user has already edited or removed.
        // Add the latest requested terms to existing editable lists without
        // replacing any entries the user has already changed.
        if (!prefs.getBoolean("strict_requested_terms_migrated_v3", false)) {
            val existing = prefs.getString("strict_blocked_v2", null)
                ?: DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(",")
            val updated = (existing.split(",").map { it.trim() } + listOf("avengers", "baskonia"))
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", updated)
                .putString("custom_blocked", updated)
                .putString("strict_blocked_saved_v1", updated)
                .putBoolean("strict_requested_terms_migrated_v3", true)
                .apply()
        }

        if (!prefs.getBoolean("strict_requested_terms_migrated_v2", false)) {
            val existing = prefs.getString("strict_blocked_v2", null)
                ?: DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(",")
            val latestTerms = listOf("jensen", "huang", "waymo", "weride", "uber", "doctor doom", "doom", "doomsday", "marvel")
            val updated = (existing.split(",").map { it.trim() } + latestTerms)
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", updated)
                .putString("custom_blocked", updated)
                .putString("strict_blocked_saved_v1", updated)
                .putBoolean("strict_requested_terms_migrated_v2", true)
                .apply()
        }

        if (!prefs.getBoolean("strict_requested_terms_migrated_v1", false)) {
            val existing = prefs.getString("strict_blocked_v2", null)
                ?: DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(",")
            val updated = (existing.split(",").map { it.trim() } + ADDITIONAL_REQUESTED_BLOCK_TERMS)
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", updated)
                .putString("custom_blocked", updated)
                .putString("strict_blocked_saved_v1", updated)
                .putBoolean("strict_requested_terms_migrated_v1", true)
                .apply()
        }

        if (!prefs.getBoolean("strict_requested_terms_migrated_v4", false)) {
            val existing = prefs.getString("strict_blocked_v2", null)
                ?: DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(",")
            val updated = (existing.split(",").map { it.trim() } + "nvidia")
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .joinToString(",")
            prefs.edit()
                .putString("strict_blocked_v2", updated)
                .putString("custom_blocked", updated)
                .putString("strict_blocked_saved_v1", updated)
                .putBoolean("strict_requested_terms_migrated_v4", true)
                .apply()
        }

        if (!prefs.contains("strict_blocked_saved_v1")) {
            val current = prefs.getString("strict_blocked_v2", null)
                ?: DEFAULT_STRICT_BLOCK_KEYWORDS.joinToString(",")
            prefs.edit().putString("strict_blocked_saved_v1", current).apply()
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

    fun saveStrictKeywordsSnapshot(keywords: String) {
        prefs.edit().putString("strict_blocked_saved_v1", keywords).apply()
    }

    fun loadStrictKeywordsSnapshot(): String? = prefs.getString("strict_blocked_saved_v1", null)
}
