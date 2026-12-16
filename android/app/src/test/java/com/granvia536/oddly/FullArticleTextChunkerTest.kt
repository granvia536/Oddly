package com.granvia536.oddly

import com.granvia536.oddly.data.ai.splitArticleTextIntoChunks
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
    fun rejectsChunkNotesAboutAnUnrelatedArticle() {
        val source = "Action has Christmas lights and festive decorations for the home before Christmas Eve."
        val unrelated = "This article analyzes various Switch cases and charging grips for a console."
        assertTrue(!com.granvia536.oddly.data.ai.isGroundedInSource(unrelated, source))
    }

    @Test
    fun acceptsChunkNotesThatRetainTheActualArticleSubjects() {
        val source = "Action has Christmas lights and festive decorations for the home before Christmas Eve."
        val relevant = "The article describes Christmas lights sold by Action and festive home decorations."
        assertTrue(com.granvia536.oddly.data.ai.isGroundedInSource(relevant, source))
    }

    @Test
    fun acceptsTranslatedNotesWhenTheyRetainAConcreteSourceAnchor() {
        val source = "La pantalla OLED de Samsung ofrece una resolución de alta calidad."
        val translatedNote = "Samsung's OLED display provides a high-resolution picture."
        assertTrue(com.granvia536.oddly.data.ai.isGroundedInSource(translatedNote, source))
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