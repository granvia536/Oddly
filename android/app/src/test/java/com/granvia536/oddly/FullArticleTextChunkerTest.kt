package com.granvia536.oddly

import com.granvia536.oddly.data.ai.splitArticleTextIntoChunks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullArticleTextChunkerTest {
    @Test
    fun splitsLongArticleIntoBoundedOverlappingSections() {
        val paragraph = (1..80).joinToString(" ") { "fact$it" }
        val chunks = splitArticleTextIntoChunks(paragraph, maxChars = 220, overlap = 35)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 220 })
        assertTrue(chunks.all { it.isNotBlank() })
        assertTrue(chunks.first().startsWith("fact1"))
        assertTrue(chunks.last().endsWith("fact80"))

        chunks.zipWithNext().forEach { (first, second) ->
            val shared = first.takeLast(35)
            assertTrue("Adjacent chunks should overlap", second.contains(shared.trimStart().take(15)))
        }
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
}
