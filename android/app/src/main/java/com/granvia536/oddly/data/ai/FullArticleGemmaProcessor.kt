package com.granvia536.oddly.data.ai

import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.debug.GemmaTraceLogger
import com.granvia536.oddly.data.ai.AiEngineStatus
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.ArticleEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.reader.ArticleReaderRepository
import com.granvia536.oddly.data.reader.PublisherArticleRestrictedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

internal fun splitArticleTextIntoChunks(
    text: String,
    maxChars: Int = 1_400,
    overlap: Int = 0,
    maxChunks: Int = Int.MAX_VALUE
): List<String> {
    require(maxChars > overlap && overlap >= 0 && maxChunks > 0) { "Invalid chunk sizing." }
    val clean = text.replace(Regex("[\\t ]+"), " ")
        .replace(Regex("\\n{3,}"), "\\n\\n")
        .trim()
    require(clean.length >= 400) { "Publisher article text is too short to assess as a full article." }
    val chunks = mutableListOf<String>()
    var start = 0
    while (start < clean.length && chunks.size < maxChunks) {
        val hardEnd = (start + maxChars).coerceAtMost(clean.length)
        var end = hardEnd
        if (hardEnd < clean.length) {
            val minimumBoundary = start + maxChars * 2 / 3
            val paragraph = clean.lastIndexOf("\\n\\n", hardEnd)
            val sentence = listOf(
                clean.lastIndexOf(". ", hardEnd),
                clean.lastIndexOf("? ", hardEnd),
                clean.lastIndexOf("! ", hardEnd),
                clean.lastIndexOf(": ", hardEnd)
            ).maxOrNull() ?: -1
            val word = clean.lastIndexOf(' ', hardEnd)
            end = when {
                paragraph >= minimumBoundary -> (paragraph + 2).coerceAtMost(hardEnd)
                sentence >= minimumBoundary -> sentence + 1
                word >= minimumBoundary -> word
                else -> hardEnd
            }
        }
        val piece = clean.substring(start, end).trim()
        if (piece.isNotEmpty()) chunks += piece
        if (end >= clean.length) break
        val overlapTarget = (end - overlap).coerceAtLeast(start + 1)
        val previousWordBoundary = clean.lastIndexOf(' ', overlapTarget)
        start = if (previousWordBoundary > start) previousWordBoundary + 1 else overlapTarget
    }
    return chunks
}

/**
 * Extract up to four plain-text keywords from one article section.
 * Any non-empty set of valid keywords is accepted; only an empty result fails.
 * No JSON, summaries, editorial classifications or quality judgements.
 */
internal fun parseGemmaKeywords(raw: String, sourceText: String = raw): List<String> {
    val cleaned = raw.trim()
    val entries = if (cleaned.contains('\n')) {
        cleaned.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
    } else {
        cleaned.split(Regex("[,;|]")).map { it.trim() }.filter { it.isNotBlank() }
    }

    fun normalise(value: String): List<String> {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
            .split(Regex("[^\\p{L}]+"))
            .filter { it.isNotBlank() }
    }

    val stopWords = setOf(
        "a", "an", "and", "are", "as", "at", "by", "de", "del", "desde", "during",
        "el", "en", "es", "for", "from", "has", "have", "in", "into", "la", "las",
        "le", "les", "los", "of", "on", "or", "para", "por", "que", "se", "su",
        "the", "this", "to", "un", "una", "uno", "unos", "unas", "with", "y",
        "noticias", "news", "article", "articulo", "actualidad", "tema", "general",
        "technology", "tecnologia", "business", "negocios", "society", "sociedad",
        "lifestyle", "hardware", "innovation", "innovacion"
    )
    val sourceWords = normalise(sourceText).toSet()

    val keywords = entries.map { entry ->
        entry.replace(Regex("^\\s*(?:[-*•]+|\\d+[.)])\\s*"), "")
            .trim().trim('"', '\'', '.', ',', ';', ':')
            .replace(Regex("\\s+"), " ")
            // A bare number is never a subject; remove a leading list/count number too.
            .replace(Regex("^\\d+(?:[.,]\\d+)?\\s+"), "")
    }.filter { candidate ->
        val words = normalise(candidate)
        val meaningfulWords = words.filter { it !in stopWords && it.any(Char::isLetter) }
        val wordCount = words.size
        val hasSourceEvidence = meaningfulWords.any { it in sourceWords }
        candidate.isNotBlank() &&
            candidate.length <= 60 &&
            wordCount in 1..5 &&
            meaningfulWords.isNotEmpty() &&
            hasSourceEvidence &&
            !candidate.endsWith("?") &&
            !candidate.endsWith("!")
    }

    val distinct = keywords.distinctBy { it.lowercase(Locale.ROOT) }.take(4)
    require(distinct.isNotEmpty()) {
        "Gemma returned no relevant, source-grounded keywords. Raw response: ${raw.take(240)}"
    }
    return distinct
}

class FullArticleGemmaProcessor(
    private val articleDao: ArticleDao,
    private val articleReader: ArticleReaderRepository,
    private val aiEngine: LocalAiEngineManager,
    private val preferences: AppPreferences,
    private val monitor: DeveloperMonitor,
    private val traceLogger: GemmaTraceLogger
) {
    suspend fun processPendingBatch(maxItems: Int = 1): Int = withContext(Dispatchers.IO) {
        monitor.start("Gemma model readiness")
        val readinessStarted = System.currentTimeMillis()
        val readinessResult = try {
            aiEngine.ensureReadyIfModelInstalled()
        } catch (cancelled: CancellationException) {
            monitor.finish(
                "Gemma model readiness",
                false,
                System.currentTimeMillis() - readinessStarted,
                "Gemma initialisation cancelled",
                "Cancelled"
            )
            throw cancelled
        } catch (error: Exception) {
            monitor.finish(
                "Gemma model readiness",
                false,
                System.currentTimeMillis() - readinessStarted,
                "Gemma initialisation threw an exception",
                error.message ?: error.javaClass.simpleName
            )
            return@withContext 0
        }

        val readinessError = when (val status = aiEngine.status.value) {
            is AiEngineStatus.Error -> status.message
            AiEngineStatus.ModelMissing -> "No .litertlm model is installed."
            else -> if (readinessResult) "" else "Gemma engine is not ready: $status"
        }
        monitor.finish(
            "Gemma model readiness",
            readinessResult,
            System.currentTimeMillis() - readinessStarted,
            detail = if (readinessResult) "Gemma engine ready" else "Gemma engine unavailable",
            error = readinessError
        )
        if (!readinessResult) return@withContext 0

        val pending = articleDao.getUnprocessedArticles(
            limit = maxItems,
            nowEpochMs = System.currentTimeMillis()
        )
        var processed = 0

        for (article in pending) {
            try {
                currentCoroutineContext().ensureActive()
                val extractionStarted = System.currentTimeMillis()
                monitor.start("Full article extraction", article.title)
                val fetchedArticle = try {
                    articleReader.fetchArticle(article.url)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = error.message ?: "Publisher article extraction failed."
                    if (error is PublisherArticleRestrictedException) {
                        markPublisherRestricted(article, message)
                        monitor.finish(
                            "Full article extraction",
                            false,
                            System.currentTimeMillis() - extractionStarted,
                            "Article excluded because the publisher restricts access",
                            message
                        )
                        processed++
                    } else {
                        recordRetry(article, message)
                        monitor.finish(
                            "Full article extraction",
                            false,
                            System.currentTimeMillis() - extractionStarted,
                            article.title,
                            message
                        )
                    }
                    continue
                }

                val fullText = fetchedArticle.text
                traceLogger.record(
                    "PUBLISHER ARTICLE EXTRACTED",
                    "Title: ${article.title}\nPublisher: ${article.publisherName}\nRequested URL: ${fetchedArticle.requestedUrl}\nFinal URL: ${fetchedArticle.finalUrl}\nExtracted characters: ${fullText.length}\n\nCOMPLETE EXTRACTED ARTICLE TEXT:\n$fullText"
                )
                monitor.finish(
                    "Full article extraction",
                    true,
                    System.currentTimeMillis() - extractionStarted,
                    "Requested URL: ${fetchedArticle.requestedUrl} | Final URL: ${fetchedArticle.finalUrl} | ${fullText.length} chars | Preview: ${fullText.take(180)}"
                )

                val exclusion = findExclusionReason(
                    "${article.title}\n$fullText",
                    preferences.settings.value.customBlockedKeywords
                )
                if (exclusion != null) {
                    articleDao.update(
                        article.copy(
                            aiProcessed = true,
                            aiProcessedAtEpochMs = System.currentTimeMillis(),
                            aiMainSubject = null,
                            aiSubcategoriesCsv = "",
                            aiHumourType = null,
                            aiEditorialTone = null,
                            aiUnusualnessScore = 0f,
                            aiQualitiesCsv = "",
                            aiExcluded = true,
                            aiExclusionReason = exclusion,
                            aiSimilaritySummary = "Excluded by strict full-text content rules",
                            aiConfidence = 0f,
                            aiAttemptCount = article.aiAttemptCount + 1,
                            aiNextAttemptAtEpochMs = null,
                            aiLastError = null,
                            aiArticleTextLength = fullText.length,
                            aiChunkCount = 0,
                            keywordsCsv = ""
                        )
                    )
                    processed++
                    continue
                }

                val analysisStarted = System.currentTimeMillis()
                monitor.start("Gemma keyword generation", article.title)
                val chunks = try {
                    splitArticleTextIntoChunks(
                        fullText,
                        maxChars = 1_800,
                        overlap = 0,
                        maxChunks = 1
                    )
                } catch (error: Exception) {
                    recordRetry(article, error.message ?: "Could not prepare article text.")
                    monitor.finish(
                        "Gemma keyword generation",
                        false,
                        System.currentTimeMillis() - analysisStarted,
                        article.title,
                        error.message ?: "Could not prepare article text."
                    )
                    continue
                }

                val inputText = chunks.single()
                val partialInput = fullText.trim().length > inputText.length + 10
                traceLogger.record(
                    "ARTICLE CHUNK PLAN",
                    "Title: ${article.title}\nArticle characters: ${fullText.length}\nChunk count: 1\nChunk size: ${inputText.length}\nMaximum chunks: 1\nCoverage: ${if (partialInput) "first 1800 characters only" else "entire extracted article"}\nJSON mode: OFF\nCategorisation: OFF"
                )

                val systemInstruction = """
                    Extract one to four highly specific keywords or short keyword phrases that identify what this article is actually about.
                    Choose terms that would help distinguish this article from many other articles in a personal-interest feed.
                    Prioritise concrete, discriminative subjects that are explicitly supported by the title or article text:
                    named people and organisations; product or model names; precise places; species; specific technologies;
                    scientific subjects; named events; and concrete issues or concepts.
                    Prefer a precise phrase over a broad label, for example "AI video generation" rather than "technology",
                    "Apple Vision Pro" rather than "hardware", or "nitrogen oxide emissions" rather than "environment".
                    Do not use vague umbrella words such as technology, business, community, news, lifestyle, hardware,
                    innovation or society unless that broad subject is genuinely the main topic and no more precise term fits.
                    Do not output emotions, mood words, opinions, article-quality labels, generic categories, dates or numbers alone,
                    unrelated details, or phrases copied wholesale from the headline.
                    Use only subjects actually present in the supplied title or article text. Do not guess or add related topics.
                    Return one keyword or short phrase per line, with no numbering or explanations.
                    Return fewer than four when fewer genuinely useful subjects are present. Never invent keywords to reach four.
                    Do not add headings, punctuation, categories, summaries or JSON.
                """.trimIndent()

                traceLogger.record(
                    "KEYWORD REQUEST",
                    "Title: ${article.title}\nBackend: ${aiEngine.status.value}\nInput characters: ${inputText.length}\nCoverage: ${if (partialInput) "first 1800 characters only" else "complete extracted article"}\nMax output tokens: 128\nResponse format: plain text; JSON disabled\nSystem instruction: $systemInstruction\nExact article text sent to Gemma:\n$inputText"
                )

                val rawResponse = try {
                    aiEngine.generatePlainText(
                        systemInstruction = systemInstruction,
                        userPrompt = buildString {
                            appendLine("Article title: ${article.title}")
                            appendLine("Publisher: ${article.publisherName}")
                            appendLine(
                                if (partialInput) {
                                    "This is the first 1800 characters of the article, not the complete article."
                                } else {
                                    "This is the complete extracted article."
                                }
                            )
                            appendLine("Identify the most specific subjects in this article, not broad categories. Prefer names and precise concepts that distinguish it from unrelated stories. Return one to four useful keywords, one per line. Do not force four; do not use generic filler words.")
                            appendLine()
                            appendLine(inputText)
                        },
                        maxOutputTokens = 128
                    ).getOrThrow()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = error.message ?: "Gemma plain-text generation failed."
                    traceLogger.record(
                        "PLAIN-TEXT ARTICLE TEST FAILED",
                        "Title: ${article.title}\n${error.stackTraceToString()}"
                    )
                    recordRetry(article, message)
                    monitor.finish(
                        "Gemma keyword generation",
                        false,
                        System.currentTimeMillis() - analysisStarted,
                        article.title,
                        message
                    )
                    continue
                }

                traceLogger.record(
                    "KEYWORD RESPONSE",
                    "Title: ${article.title}\nDuration: ${System.currentTimeMillis() - analysisStarted} ms\nRaw response characters: ${rawResponse.length}\nRaw response:\n$rawResponse"
                )

                val keywords = try {
                    parseGemmaKeywords(rawResponse, "${article.title}\\n$inputText")
                } catch (error: Exception) {
                    val message = error.message ?: "Gemma returned no valid keywords."
                    traceLogger.record(
                        "KEYWORD PARSE FAILURE",
                        "Title: ${article.title}\nReason: $message\nRaw response:\n$rawResponse"
                    )
                    recordRetry(article, message)
                    monitor.finish(
                        "Gemma keyword generation",
                        false,
                        System.currentTimeMillis() - analysisStarted,
                        "Raw response: ${rawResponse.take(260)}",
                        message
                    )
                    continue
                }

                traceLogger.record(
                    "KEYWORD PARSE RESULT",
                    "Title: ${article.title}\nValid: true\nKeyword count: ${keywords.size}\nKeywords: ${keywords.joinToString(" | ")}"
                )

                articleDao.update(
                    article.copy(
                        aiProcessed = true,
                        aiProcessedAtEpochMs = System.currentTimeMillis(),
                        aiMainSubject = null,
                        aiSubcategoriesCsv = "",
                        aiHumourType = null,
                        aiEditorialTone = null,
                        aiUnusualnessScore = 0f,
                        aiQualitiesCsv = "",
                        aiExcluded = false,
                        aiExclusionReason = null,
                        aiSimilaritySummary = null,
                        aiConfidence = 0f,
                        aiAttemptCount = article.aiAttemptCount + 1,
                        aiNextAttemptAtEpochMs = null,
                        aiLastError = null,
                        aiArticleTextLength = fullText.length,
                        aiChunkCount = 1,
                        keywordsCsv = keywords.joinToString(",")
                    )
                )

                monitor.gemmaProcessed()
                monitor.finish(
                    "Gemma keyword generation",
                    true,
                    System.currentTimeMillis() - analysisStarted,
                    "Input: ${inputText.length} chars | Raw: ${rawResponse.take(180)} | Parsed ${keywords.size}: ${keywords.joinToString(", ")}"
                )
                processed++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                recordRetry(article, error.message ?: "Unexpected AI processing error.")
            }
        }
        processed
    }

    private suspend fun markPublisherRestricted(article: ArticleEntity, message: String) {
        articleDao.update(
            article.copy(
                aiProcessed = true,
                aiProcessedAtEpochMs = System.currentTimeMillis(),
                aiExcluded = true,
                aiExclusionReason = "Publisher restricted access",
                aiSimilaritySummary = message,
                aiAttemptCount = article.aiAttemptCount + 1,
                aiNextAttemptAtEpochMs = null,
                aiLastError = null,
                aiArticleTextLength = 0,
                aiChunkCount = 0,
                keywordsCsv = ""
            )
        )
    }

    private suspend fun recordRetry(article: ArticleEntity, message: String) {
        val attempts = article.aiAttemptCount + 1
        val delayMs = when (attempts) {
            1 -> 6L * 60L * 60L * 1000L
            2 -> 24L * 60L * 60L * 1000L
            3 -> 72L * 60L * 60L * 1000L
            else -> 7L * 24L * 60L * 60L * 1000L
        }
        articleDao.update(
            article.copy(
                aiProcessed = false,
                aiAttemptCount = attempts,
                aiNextAttemptAtEpochMs = System.currentTimeMillis() + delayMs,
                aiLastError = message.take(500),
                keywordsCsv = ""
            )
        )
    }

    private fun findExclusionReason(text: String, commaSeparatedTerms: String): String? {
        val normalizedText = normalize(text)
        val terms = commaSeparatedTerms.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return terms.firstOrNull { term ->
            val normalizedTerm = normalize(term)
            normalizedTerm.isNotBlank() &&
                Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(normalizedTerm) + "(?![\\p{L}\\p{N}])")
                    .containsMatchIn(normalizedText)
        }?.let { "Strict exclusion: $it" }
    }

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim().replace(Regex("\\s+"), " ")
    }
}
