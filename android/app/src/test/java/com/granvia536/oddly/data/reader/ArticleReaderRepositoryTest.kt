package com.granvia536.oddly.data.reader

import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleReaderRepositoryTest {
    @Test
    fun removesCommonPublisherBoilerplateButKeepsArticleParagraphs() {
        val repository = ArticleReaderRepository(OkHttpClient())
        val firstParagraph = "Researchers at the Marine Institute have identified a new pattern in coral reef recovery. " +
            "Their measurements show that water temperature and local biodiversity both influence how quickly damaged reefs recover."
        val secondParagraph = "The team compared observations from several protected sites over multiple seasons. " +
            "They found that areas with healthier fish populations showed stronger signs of coral recruitment and recovery."
        val html = """
            <html>
              <body>
                <article>
                  <h1>How coral reefs recover</h1>
                  <p>$firstParagraph</p>
                  <p>Read more about our other stories</p>
                  <p>$secondParagraph</p>
                  <p>Subscribe to our newsletter for daily updates</p>
                </article>
              </body>
            </html>
        """.trimIndent()

        val extracted = repository.extractReadableText(html)

        assertTrue(extracted.contains(firstParagraph))
        assertTrue(extracted.contains(secondParagraph))
        assertFalse(extracted.contains("Read more about our other stories"))
        assertFalse(extracted.contains("Subscribe to our newsletter"))
    }
    
    @Test
    fun removesAllHyperlinkTextButKeepsUnlinkedArticleText() {
        val repository = ArticleReaderRepository(OkHttpClient())
        val firstParagraph = "Researchers at the Marine Institute have identified a new pattern in coral reef recovery. " +
            "Their measurements show that water temperature and local biodiversity both influence how quickly damaged reefs recover."
        val secondParagraph = "The team compared observations from several protected sites over multiple seasons. " +
            "They found that areas with healthier fish populations showed stronger signs of coral recruitment and recovery."
        val html = """
            <html>
              <body>
                <article>
                  <h1>How coral reefs recover</h1>
                  <p>$firstParagraph <a href="/velociraptors">Discover two new velociraptor species in the Gobi Desert</a></p>
                  <p>$secondParagraph <a href="/paper">Read the scientific paper</a></p>
                </article>
              </body>
            </html>
        """.trimIndent()

        val extracted = repository.extractReadableText(html)

        assertTrue(extracted.contains(firstParagraph))
        assertTrue(extracted.contains(secondParagraph))
        assertFalse(extracted.contains("velociraptor"))
        assertFalse(extracted.contains("scientific paper"))
    }

    @Test
    fun rejectsSubscriberRestrictedArticleInsteadOfReturningPreview() {
        val repository = ArticleReaderRepository(OkHttpClient())
        val preview = "This is a sufficiently long publisher preview that might otherwise look like an article. " +
            "It contains enough text to pass a simple length check but is not the complete story. ".repeat(4)
        val html = """
            <html>
              <body>
                <article class="subscriber-only-content">
                  <p>$preview</p>
                  <p>Subscribe to continue reading this article.</p>
                </article>
              </body>
            </html>
        """.trimIndent()

        val error = runCatching { repository.extractReadableText(html) }.exceptionOrNull()

        assertTrue(error is PublisherArticleRestrictedException)
    }

    @Test
    fun rejectsShortPublisherPreviewAsRestrictedContent() {
        val repository = ArticleReaderRepository(OkHttpClient())
        val html = """
            <html>
              <body>
                <article>
                  <p>This is only a short preview of the publisher's article and not the full story.</p>
                  <p>The remaining paragraphs are hidden behind the publisher's subscription screen.</p>
                </article>
              </body>
            </html>
        """.trimIndent()

        val error = runCatching { repository.extractReadableText(html) }.exceptionOrNull()

        assertTrue(error is PublisherArticleRestrictedException)
    }
}
