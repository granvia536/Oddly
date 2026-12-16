package com.granvia536.oddly.data.ai

import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.reader.ArticleReaderRepository
import kotlinx.coroutines.CancellationException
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
    private val articleReaderRepository: ArticleReaderRepository,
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
            val tasteSummary = buildTasteContextSummary(weights)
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
                    monitor.start("Article classification", article.title)
                    _progress.value = AnalysisProgress(
                        isRunning = true,
                        processedInBatch = index,
                        totalInBatch = pending.size,
                        currentTitle = article.title
                    )

                    // Keep deterministic exclusions fast, then give Gemma the readable
                    // publisher article whenever it is publicly available.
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
                        
                        monitor.finish("Article classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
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
                        
                        monitor.finish("Article classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
                        yield()
                        continue
                    }

                    val articleFetchStartedAt = System.currentTimeMillis()
                    monitor.start("Full article retrieval", article.title)
                    val fetchedArticleText = try {
                        Result.success(articleReaderRepository.fetchArticleText(article.url))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    val fullArticleText = fetchedArticleText.getOrNull()
                    val articleTextWasTruncated = fullArticleText != null &&
                        fullArticleText.length > MAX_ARTICLE_TEXT_CHARS
                    monitor.finish(
                        "Full article retrieval",
                        success = fullArticleText != null,
                        durationMs = System.currentTimeMillis() - articleFetchStartedAt,
                        detail = when {
                            fullArticleText == null -> "RSS fallback"
                            articleTextWasTruncated ->
                                "Trimmed for context: ${MAX_ARTICLE_TEXT_CHARS}/${fullArticleText.length} characters sent"
                            else -> "Full article sent: ${fullArticleText.length} characters"
                        },
                        error = fetchedArticleText.exceptionOrNull()?.message.orEmpty()
                    )
                    val articleTextForGemma = fullArticleText
                        ?.take(MAX_ARTICLE_TEXT_CHARS)
                        ?: article.description
                    val prompt = buildArticlePrompt(
                        article,
                        exclusionsText,
                        tasteSummary,
                        articleTextForGemma,
                        usingFullArticle = fullArticleText != null,
                        articleTextWasTruncated = articleTextWasTruncated
                    )
                    val aiCall = engineManager.generateStructuredJson(
                        systemInstruction = SYSTEM_INSTRUCTION,
                        userPrompt = prompt,
                        jsonSchema = RESPONSE_JSON_SCHEMA
                    )

                    if (aiCall.isFailure) {
                        // Leave aiProcessed = false if engine failed so it can retry once engine recovers
                        monitor.finish(
                            "Article classification",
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
                    monitor.finish("Article classification", true, System.currentTimeMillis() - itemStartedAt, article.title)
                    yield()
                }
            } finally {
                _progress.value = AnalysisProgress(isRunning = false)
            }
            analyzedCount
        }
    }

    private fun buildTasteContextSummary(
        weights: List<PreferenceWeightEntity>
    ): String {
        if (weights.isEmpty()) {
            return "No prior user swipes yet."
        }
        val topLikes = weights.filter { it.weight > 0.25f }
            .sortedByDescending { it.weight }
            .take(3)
            .joinToString(", ") { "${it.label} (${it.dimension.lowercase()})" }
        val topDislikes = weights.filter { it.weight < -0.25f }
            .sortedBy { it.weight }
            .take(2)
            .joinToString(", ") { "${it.label} (${it.dimension.lowercase()})" }
        return buildString {
            if (topLikes.isNotEmpty()) append("Liked traits: $topLikes. ")
            if (topDislikes.isNotEmpty()) append("Disliked traits: $topDislikes.")
        }.ifBlank { "No strong preference pattern yet." }
    }

    private fun buildArticlePrompt(
        article: ArticleEntity,
        exclusionsText: String,
        tasteSummary: String,
        articleText: String,
        usingFullArticle: Boolean,
        articleTextWasTruncated: Boolean
    ): String {
        val articleSource = when {
            usingFullArticle && articleTextWasTruncated ->
                "Publisher article text (trimmed to fit Gemma's context):"
            usingFullArticle -> "Full publisher article text:"
            else -> "RSS description (full publisher article unavailable):"
        }
        return """
Evaluate this story for Oddly. Read the supplied article content, not just its headline.
Decide whether it is genuinely interesting, funny, bizarre, fascinating, quirky or an unusual discovery. Identify its actual subject, subcategories, humour (if any), editorial tone, unusualness and useful visual search terms. Do not invent details or treat promotional language as fact.
Exclude it if primarily about: $exclusionsText.
Taste context: $tasteSummary
Publisher: ${article.publisherName}; language: ${article.language}
Headline: ${article.title}
RSS description: ${article.description}
$articleSource
$articleText
Return concise JSON only. Use cautious broad labels. Include a scientific species name only if it appears in the supplied story.
        """.trimIndent()
    }

    companion object {
        // Word-boundary matching avoids accidental matches inside unrelated words.
        // Includes Spanish and Catalan parties, institutions, political offices and common political reporting terms.
        private val POLITICAL_BLOCK_PATTERN = Regex(
            """(?<![A-Za-z0-9ÁÉÍÓÚÜÑáéíóúüñ])(?:puigdemont|junts per catalunya|junts per|erc|psc|cup|comuns|vox|psoe|partido popular|partido socialista|salvador illa|pedro sánchez|pedro sanchez|feijóo|feijoo|isabel díaz ayuso|ayuso|santiago abascal|alberto núñez feijóo|alberto nunez feijoo|oriol junqueras|pere aragonès|pere aragones|yolanda díaz|yolanda diaz|marta rovira|política catalana|política española|política|político|partidos políticos|partido político|elecciones|electoral|referéndum|referendum|independencia de cataluña|independentismo|independentista|independentisme|procés|moción de censura|moció de censura|campaña electoral|campanya electoral|candidatura|candidato|candidata|candidat|candidata|legislatura|coalición de gobierno|pactos de gobierno|oposición política|congreso de los diputados|senado español|ley de amnistía|amnistía|amnistia|investidura|presupuestos generales|pressupostos generals|portavoz parlamentario|portavoz del gobierno|reforma constitucional|eleccions|congrés|senat|independència|referèndum)(?![A-Za-z0-9ÁÉÍÓÚÜÑáéíóúüñ])""",
            RegexOption.IGNORE_CASE
        )

        // Gemma 3 1B has a 1,280-token context. This conservative character ceiling
        // leaves room for instructions, metadata and the structured response.
        private const val MAX_ARTICLE_TEXT_CHARS = 2200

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
                "violatesExclusions": { "type": "boolean" },
                "imageSearchTerms": { "type": "string" }
              },
              "required": [
                "mainSubject", "subcategories", "humourType", "editorialTone",
                "unusualnessScore", "violatesExclusions", "imageSearchTerms"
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
            val qualities = listOfNotNull(
                editorialTone.takeIf { it != "Quirky" },
                humourType.takeIf { it != "None" },
                if (unusualness >= 0.75f) "unusual" else "fascinating"
            ).distinct().take(3)
            val violates = obj.optBoolean("violatesExclusions", false)
            // Preserve explicit exclusion reasons while keeping the model response compact.
            val reason = obj.optString("exclusionReason").trim().takeIf {
                it.isNotEmpty() && !it.equals("null", ignoreCase = true)
            } ?: if (violates) "Excluded by content rules" else null
            val similarity = "Fresh topic for your discovery feed"
            val confidence = 0.8f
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
