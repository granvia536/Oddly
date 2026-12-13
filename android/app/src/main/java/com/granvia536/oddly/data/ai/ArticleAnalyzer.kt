package com.granvia536.oddly.data.ai

import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject

data class AiAnalysisResult(
    val mainSubject: String,
    val subcategories: List<String>,
    val humourType: String,
    val editorialTone: String,
    val unusualnessScore: Float,
    val qualities: List<String>,
    val violatesExclusions: Boolean,
    val exclusionReason: String?,
    val similaritySummary: String,
    val confidence: Float,
    val imageSearchTerms: String
)

data class AnalysisProgress(
    val isRunning: Boolean = false,
    val processedInBatch: Int = 0,
    val totalInBatch: Int = 0,
    val currentTitle: String = ""
)

class ArticleAnalyzer(
    private val engineManager: LocalAiEngineManager,
    private val articleDao: ArticleDao,
    private val preferenceWeightDao: PreferenceWeightDao,
    private val preferences: AppPreferences,
    private val monitor: DeveloperMonitor
) {
    private val batchMutex = Mutex()
    private val _progress = MutableStateFlow(AnalysisProgress())
    val progress: StateFlow<AnalysisProgress> = _progress.asStateFlow()

    suspend fun processPendingBatch(maxItems: Int = 10): Int = withContext(Dispatchers.Default) {
        if (!engineManager.ensureReadyIfModelInstalled()) return@withContext 0

        batchMutex.withLock {
            val pending = articleDao.getUnprocessedArticles(maxItems)
            if (pending.isEmpty()) return@withContext 0

            val weights = preferenceWeightDao.getAll()
            val recentSwipes = articleDao.getRecentSwipedArticles(10)
            val tasteSummary = buildTasteContextSummary(weights, recentSwipes)
            val settings = preferences.settings.value
            val exclusionsText = settings.activeExclusionTopics.joinToString("; ")
            val customKeywords = settings.customBlockedKeywords
                .split(",")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }

            var analyzedCount = 0
            _progress.value = AnalysisProgress(
                isRunning = true,
                processedInBatch = 0,
                totalInBatch = pending.size,
                currentTitle = pending.first().title
            )

            try {
                for ((index, article) in pending.withIndex()) {
                    val itemStartedAt = System.currentTimeMillis()
                    monitor.start("Gemma classification", article.title)
                    _progress.value = AnalysisProgress(
                        isRunning = true,
                        processedInBatch = index,
                        totalInBatch = pending.size,
                        currentTitle = article.title
                    )

                    // Classify from the headline alone. The feed summary and full article
                    // are not needed to identify the subject or create image-search keywords.
                    val filterText = "${article.title} ${article.description}".lowercase()
                    val matchedCustom = customKeywords.firstOrNull { filterText.contains(it) }
                    val politicalMatch = if (settings.excludePoliticsAndElections) {
                        POLITICAL_BLOCK_PATTERN.find(filterText)?.value
                    } else null

                    if (politicalMatch != null) {
                        articleDao.update(
                            article.copy(
                                aiProcessed = true,
                                aiProcessedAtEpochMs = System.currentTimeMillis(),
                                aiExcluded = true,
                                aiExclusionReason = "Political content: $politicalMatch"
                            )
                        )
                        analyzedCount++
                        monitor.gemmaProcessed()
                        monitor.finish("Gemma classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
                        yield()
                        continue
                    }

                    if (matchedCustom != null) {
                        articleDao.update(
                            article.copy(
                                aiProcessed = true,
                                aiProcessedAtEpochMs = System.currentTimeMillis(),
                                aiExcluded = true,
                                aiExclusionReason = "Blocked keyword: $matchedCustom"
                            )
                        )
                        analyzedCount++
                        monitor.gemmaProcessed()
                        monitor.finish("Gemma classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
                        yield()
                        continue
                    }

                    val prompt = buildArticlePrompt(article, exclusionsText, tasteSummary)
                    val aiCall = engineManager.generateStructuredJson(
                        systemInstruction = SYSTEM_INSTRUCTION,
                        userPrompt = prompt,
                        jsonSchema = RESPONSE_JSON_SCHEMA
                    )

                    if (aiCall.isFailure) {
                        // Leave aiProcessed = false if engine failed so it can retry once engine recovers
                        monitor.finish(
                            "Gemma classification",
                            false,
                            System.currentTimeMillis() - itemStartedAt,
                            article.title,
                            aiCall.exceptionOrNull()?.message ?: "Gemma returned no result"
                        )
                        break
                    }

                    val parsed = parseAnalysisJson(aiCall.getOrThrow())
                    val isExcluded = parsed.violatesExclusions
                    val exclusionReason = if (parsed.violatesExclusions) {
                        parsed.exclusionReason ?: "Excluded topic"
                    } else null

                    val updated = article.copy(
                        aiProcessed = true,
                        aiProcessedAtEpochMs = System.currentTimeMillis(),
                        // Preserve the deterministic Science category assigned from the RSS feed name.
                        aiMainSubject = if (article.aiMainSubject == "Science") {
                            "Science"
                        } else {
                            parsed.mainSubject
                        },
                        aiSubcategoriesCsv = (
                            if (article.aiMainSubject == "Science") {
                                (listOf("Science") + parsed.subcategories).distinct().take(3)
                            } else {
                                parsed.subcategories
                            }
                        ).joinToString(","),
                        aiHumourType = parsed.humourType,
                        aiEditorialTone = parsed.editorialTone,
                        aiUnusualnessScore = parsed.unusualnessScore.coerceIn(0f, 1f),
                        aiQualitiesCsv = parsed.qualities.joinToString(","),
                        aiExcluded = isExcluded,
                        aiExclusionReason = exclusionReason,
                        aiSimilaritySummary = parsed.similaritySummary,
                        aiConfidence = parsed.confidence.coerceIn(0f, 1f),
                        imageSearchTerms = parsed.imageSearchTerms
                    )
                    articleDao.update(updated)
                    analyzedCount++
                    monitor.gemmaProcessed()
                    monitor.finish("Gemma classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
                    yield()
                }
            } finally {
                _progress.value = AnalysisProgress(isRunning = false)
            }
            analyzedCount
        }
    }

    private fun buildTasteContextSummary(
        weights: List<PreferenceWeightEntity>,
        recentSwipes: List<ArticleEntity>
    ): String {
        if (weights.isEmpty() && recentSwipes.isEmpty()) {
            return "No prior user swipes yet."
        }
        val topLikes = weights.filter { it.weight > 0.25f }
            .sortedByDescending { it.weight }
            .take(5)
            .joinToString(", ") { "${it.label} (${it.dimension.lowercase()})" }
        val topDislikes = weights.filter { it.weight < -0.25f }
            .sortedBy { it.weight }
            .take(4)
            .joinToString(", ") { "${it.label} (${it.dimension.lowercase()})" }
        val likedTitles = recentSwipes.filter { it.swipeState == ArticleEntity.SWIPE_LIKED }
            .take(3).joinToString(" | ") { it.title.take(60) }
        val dislikedTitles = recentSwipes.filter { it.swipeState == ArticleEntity.SWIPE_DISLIKED }
            .take(2).joinToString(" | ") { it.title.take(60) }

        return buildString {
            if (topLikes.isNotEmpty()) append("Liked traits: $topLikes. ")
            if (topDislikes.isNotEmpty()) append("Disliked traits: $topDislikes. ")
            if (likedTitles.isNotEmpty()) append("Recently liked: $likedTitles. ")
            if (dislikedTitles.isNotEmpty()) append("Recently disliked: $dislikedTitles.")
        }.ifBlank { "No strong preference pattern yet." }
    }

    private fun buildArticlePrompt(
        article: ArticleEntity,
        exclusionsText: String,
        tasteSummary: String
    ): String {
        return """
Analyze this article for Oddly, an app for funny, bizarre, fascinating, and unusual stories.
STRICTLY EXCLUDE (set violatesExclusions=true) if the story is primarily about: $exclusionsText.

User taste profile: $tasteSummary

Article:
Publisher: ${article.publisherName} (${article.language})
Headline: ${article.title}

Use the headline as the source of truth. Do not expect or request the full article text. Infer only what the headline clearly supports; if it is ambiguous, use cautious broad labels rather than inventing details. Return valid JSON matching the schema. Keep every text value very short. Also provide imageSearchTerms: 3 to 5 concrete visual search keywords describing the main subject, species, place, object or event. For an animal story, include an exact scientific name only if the headline states it; never invent one. Avoid generic words such as news or article.
        """.trimIndent()
    }

    companion object {
        // Word-boundary matching avoids accidental matches inside unrelated words.
        // Includes Spanish and Catalan parties, institutions, political offices and common political reporting terms.
        private val POLITICAL_BLOCK_PATTERN = Regex(
            """(?<![A-Za-z0-9ÁÉÍÓÚÜÑáéíóúüñ])(?:puigdemont|junts per catalunya|junts per|erc|psc|cup|comuns|vox|psoe|partido popular|partido socialista|salvador illa|pedro sánchez|pedro sanchez|feijóo|feijoo|isabel díaz ayuso|ayuso|santiago abascal|alberto núñez feijóo|alberto nunez feijoo|oriol junqueras|pere aragonès|pere aragones|yolanda díaz|yolanda diaz|marta rovira|política catalana|política española|política|político|partidos políticos|partido político|elecciones|electoral|referéndum|referendum|independencia de cataluña|independentismo|independentista|independentisme|procés|moción de censura|moció de censura|campaña electoral|campanya electoral|candidatura|candidato|candidata|candidat|candidata|legislatura|coalición de gobierno|pactos de gobierno|oposición política|congreso de los diputados|senado español|ley de amnistía|amnistía|amnistia|investidura|presupuestos generales|pressupostos generals|portavoz parlamentario|portavoz del gobierno|reforma constitucional|eleccions|congrés|senat|independència|referèndum)(?![A-Za-z0-9ÁÉÍÓÚÜÑáéíóúüñ])""",
            RegexOption.IGNORE_CASE
        )

        private const val SYSTEM_INSTRUCTION =
            "You are Oddly's fast editorial classifier. Return concise JSON only. " +
                "Use short labels and brief summaries; do not explain reasoning. Subjects: Animals, Science, Archaeology, History, Architecture, " +
                "Food Curiosities, Inventions, Unusual Places, Human Stories, Space, Culture). " +
                "Humour types: Deadpan, Absurdist, Playful, Whimsical, Satirical, Ironic, None. " +
                "Editorial tones: Witty, Wonder-filled, Bizarre, Delightful, Quirky, Mind-bending, Serious, Melancholic."

        val RESPONSE_JSON_SCHEMA: String = """
            {
              "type": "object",
              "properties": {
                "mainSubject": { "type": "string" },
                "subcategories": { "type": "array", "items": { "type": "string" } },
                "humourType": { "type": "string" },
                "editorialTone": { "type": "string" },
                "unusualnessScore": { "type": "number" },
                "qualities": { "type": "array", "items": { "type": "string" } },
                "violatesExclusions": { "type": "boolean" },
                "exclusionReason": { "type": "string" },
                "similaritySummary": { "type": "string" },
                "confidence": { "type": "number" },
                "imageSearchTerms": { "type": "string" }
              },
              "required": [
                "mainSubject", "subcategories", "humourType", "editorialTone",
                "unusualnessScore", "qualities", "violatesExclusions", "similaritySummary", "imageSearchTerms"
              ]
            }
        """.trimIndent()

        fun parseAnalysisJson(rawOutput: String): AiAnalysisResult {
            val jsonStr = extractJsonObject(rawOutput)
            val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: JSONObject()

            val mainSubject = obj.optString("mainSubject").trim().ifBlank { "Curiosities" }
            val subcategories = parseStringArray(obj.optJSONArray("subcategories")).ifEmpty {
                listOf(mainSubject)
            }.take(3)
            val humourType = obj.optString("humourType").trim().ifBlank { "None" }
            val editorialTone = obj.optString("editorialTone").trim().ifBlank { "Quirky" }
            val unusualness = obj.optDouble("unusualnessScore", 0.65).toFloat().coerceIn(0f, 1f)
            val qualities = parseStringArray(obj.optJSONArray("qualities"))
                .filter { it.isNotBlank() }
                .ifEmpty { listOf("fascinating") }
                .take(4)
            val violates = obj.optBoolean("violatesExclusions", false)
            val reason = obj.optString("exclusionReason").trim().takeIf {
                it.isNotEmpty() && !it.equals("null", ignoreCase = true)
            }
            val similarity = obj.optString("similaritySummary").trim()
                .ifBlank { "Fresh topic for your discovery feed" }
                .take(140)
            val confidence = obj.optDouble("confidence", 0.8).toFloat().coerceIn(0f, 1f)
            val imageSearchTerms = obj.optString("imageSearchTerms").trim().take(100)
                .ifBlank { listOf(mainSubject, subcategories.firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ") }

            return AiAnalysisResult(
                mainSubject = mainSubject,
                subcategories = subcategories,
                humourType = humourType,
                editorialTone = editorialTone,
                unusualnessScore = unusualness,
                qualities = qualities,
                violatesExclusions = violates,
                exclusionReason = reason,
                similaritySummary = similarity,
                confidence = confidence,
                imageSearchTerms = imageSearchTerms
            )
        }

        private fun parseStringArray(array: JSONArray?): List<String> {
            if (array == null) return emptyList()
            return buildList {
                for (i in 0 until array.length()) {
                    val item = array.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        fun extractJsonObject(raw: String): String {
            val cleaned = raw
                .replace("```json", "")
                .replace("```", "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            return if (start >= 0 && end > start) {
                cleaned.substring(start, end + 1)
            } else {
                "{}"
            }
        }
    }
}
