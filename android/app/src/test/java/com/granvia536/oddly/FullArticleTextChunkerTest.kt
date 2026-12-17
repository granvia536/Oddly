package com.granvia536.oddly

import com.granvia536.oddly.data.ai.splitArticleTextIntoChunks
import com.granvia536.oddly.data.ai.parseGemmaKeywords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullArticleTextChunkerTest {
    @Test
    fun splitsLongArticleIntoBoundedSectionsWithoutDroppingOrRepeatingText() {
        val paragraph = (1..80).joinToString(" ") { "fact$it" }
        val chunks = splitArticleTextIntoChunks(paragraph, maxChars = 220, overlap = 0)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 220 })
        assertTrue(chunks.all { it.isNotBlank() })
        assertTrue(chunks.first().startsWith("fact1"))
        assertTrue(chunks.last().endsWith("fact80"))

        assertEquals(paragraph, chunks.joinToString(" "))
    }

    @Test
    fun limitsDiagnosticInputToOneChunkWithoutPretendingTheRestWasRead() {
        val article = (1..500).joinToString(" ") { "fact$it" }
        val chunks = splitArticleTextIntoChunks(article, maxChars = 180, overlap = 0, maxChunks = 1)

        assertEquals(1, chunks.size)
        assertTrue(chunks.single().length <= 180)
        assertTrue(chunks.single().startsWith("fact1"))
        assertTrue(!chunks.single().endsWith("fact500"))
    }

    @Test
    fun aShortOrMissingArticleCannotBePassedOffAsFullText() {
        val error = runCatching { splitArticleTextIntoChunks("Only a headline and a short RSS summary.") }
            .exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun oneCompleteArticleFitsInOneChunk() {
        val article = "This is a full publisher article paragraph. ".repeat(12)
        val chunks = splitArticleTextIntoChunks(article, maxChars = 1_400, overlap = 180)
        assertEquals(1, chunks.size)
        assertEquals(article.trim(), chunks.single())
    }

    @Test
    fun acceptsOneTwoThreeOrFourPlainTextKeywords() {
        assertEquals(listOf("coral reefs"), parseGemmaKeywords("coral reefs"))
        assertEquals(listOf("frentes", "Aemet"), parseGemmaKeywords("frentes\nAemet"))
        assertEquals(listOf("Aaron Swartz", "Anthropic", "LibGen"), parseGemmaKeywords("Aaron Swartz\nAnthropic\nLibGen"))
        assertEquals(
            listOf("coral reefs", "marine conservation", "tropical fish", "ocean habitats"),
            parseGemmaKeywords("coral reefs\nmarine conservation\ntropical fish\nocean habitats")
        )
    }

    @Test
    fun acceptsNumberedLinesAndCommaSeparatedKeywords() {
        val expected = listOf("coral reefs", "marine conservation", "tropical fish", "ocean habitats")
        assertEquals(expected, parseGemmaKeywords("1. coral reefs\n2. marine conservation\n3. tropical fish\n4. ocean habitats"))
        assertEquals(expected, parseGemmaKeywords("coral reefs, marine conservation, tropical fish, ocean habitats"))
    }

    @Test
    fun rejectsOnlyAnEmptyKeywordResultAndIgnoresDuplicates() {
        assertTrue(runCatching { parseGemmaKeywords("") }.isFailure)
        assertTrue(runCatching { parseGemmaKeywords("   \n  ") }.isFailure)
        assertEquals(
            listOf("coral reefs", "tropical fish"),
            parseGemmaKeywords("coral reefs\ncoral reefs\ntropical fish")
        )
    }

    @Test
    fun acceptsSpecificPhrasesButRejectsSentenceLengthKeywordLines() {
        assertEquals(
            listOf("Royal Institution Christmas Lectures", "Professor Jim Al Khalili"),
            parseGemmaKeywords(
                "Royal Institution Christmas Lectures\n" +
                    "Time speeds up as we age\n" +
                    "Professor Jim Al Khalili"
            )
        )
        assertTrue(
            runCatching {
                parseGemmaKeywords("YouTube wants you to pay for a TV feature that's already free on desktop")
            }.isFailure
        )
    }

    @Test
    fun rejectsNumbersAndTermsNotGroundedInTheArticle() {
        val article = "La Guardia Civil detecta más de 90 infracciones en tiendas de juguetes " +
            "de la provincia de Girona durante una campaña de control de juguetes."
        assertTrue(runCatching { parseGemmaKeywords("60", article) }.isFailure)
        assertTrue(runCatching { parseGemmaKeywords("Reina", article) }.isFailure)
        assertEquals(
            listOf("Guardia Civil", "infracciones", "Girona"),
            parseGemmaKeywords("Guardia Civil\\ninfracciones\\nGirona", article)
        )
    }

    @Test
    fun keepsAtMostFourKeywordsWhenGemmaReturnsMore() {
        assertEquals(
            listOf("coral reefs", "marine conservation", "tropical fish", "ocean habitats"),
            parseGemmaKeywords("coral reefs\nmarine conservation\ntropical fish\nocean habitats\nsea turtles")
        )
    }

    @Test
    fun prefersSentenceBoundariesWhenSplittingLongText() {
        val article = ("This is a complete sentence with useful facts. ").repeat(12)
        val chunks = splitArticleTextIntoChunks(article, maxChars = 150, overlap = 0)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.first().endsWith("."))
        assertEquals(article.trim(), chunks.joinToString(" "))
        assertTrue(chunks.all { it.length <= 150 })
    }
}
