package com.granvia536.oddly

import com.granvia536.oddly.data.rss.RssFeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = OddlyTestApplication::class)
class RssFeedParserTest {

    @Test
    fun parsesGuardianMediaWidthPickingLargestAndCleansHtml() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Science | The Guardian</title>
                <item>
                  <title>Rare cat-sized crocodile roamed land 100m years ago</title>
                  <link>https://www.theguardian.com/science/2026/dec/10/cat-sized-croc?utm_source=rss&amp;CMP=share</link>
                  <description>&lt;p&gt;Fossils reveal an &amp;amp; unusually agile reptile.&lt;/p&gt;</description>
                  <pubDate>Thu, 10 Dec 2026 16:00:00 +0000</pubDate>
                  <media:content width="140" url="https://i.guim.co.uk/small.jpg"/>
                  <media:content width="700" url="https://i.guim.co.uk/large.jpg"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = RssFeedParser.parse(xml, fallbackNowMs = 1000L)
        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("Rare cat-sized crocodile roamed land 100m years ago", item.title)
        assertEquals("https://i.guim.co.uk/large.jpg", item.imageUrl)
        assertEquals("https://theguardian.com/science/2026/dec/10/cat-sized-croc", item.canonicalUrl)
        assertTrue(item.description.contains("Fossils reveal"))
        assertFalse(item.description.contains("<p>"))
        assertTrue(item.publishedAtEpochMs > 1_700_000_000_000L)
    }

    @Test
    fun parsesSmithsonianEnclosureAndElPaisMediaContent() {
        val xml = """
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <item>
                  <title>Four Lucky Couples Can Get Married at Stonehenge</title>
                  <link>https://www.smithsonianmag.com/smart-news/stonehenge-wedding/</link>
                  <description>Millennia-old monument hosts civil ceremonies.</description>
                  <enclosure length="93446" type="image/webp" url="https://th-thumbnailer.cdn-si-edu.com/stonehenge.webp"/>
                </item>
                <item>
                  <title>BepiColombo despliega dos sondas espaciales en Mercurio</title>
                  <link>https://elpais.com/ciencia/2026-12-10/bepicolombo.html</link>
                  <description>Éxito histórico de la misión espacial.</description>
                  <pubDate>Thu, 10 Dec 2026 10:33:37 GMT</pubDate>
                  <media:content url="https://imagenes.elpais.com/bepi.jpg" type="image/jpeg" medium="image"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = RssFeedParser.parse(xml)
        assertEquals(2, items.size)
        assertEquals("https://th-thumbnailer.cdn-si-edu.com/stonehenge.webp", items[0].imageUrl)
        assertEquals("https://imagenes.elpais.com/bepi.jpg", items[1].imageUrl)
    }

    @Test
    fun deduplicatesNearIdenticalCrossPublisherHeadlines() {
        val a = RssFeedParser.normalizeTitle("Cat-sized crocodile fossil discovered in North America")
        val b = RssFeedParser.normalizeTitle("Cat sized crocodile fossil discovered in North America, study finds")
        val c = RssFeedParser.normalizeTitle("Scientists bake ancient Roman sourdough bread in Pompeii")

        assertTrue(RssFeedParser.isNearDuplicateTitle(a, b))
        assertFalse(RssFeedParser.isNearDuplicateTitle(a, c))
        assertNotNull(RssFeedParser.deterministicId("https://example.com/a"))
    }

    @Test
    fun repairsRedditFeedWithEmbeddedHtmlFormInDescription() {
        val xml = """
            <rss version="2.0">
              <channel>
                <item>
                  <title>Unusual reef fish spotted by divers</title>
                  <link>https://www.reddit.com/r/scuba/comments/example/</link>
                  <description>Post text <form hidden='snoo-cls-9'>blocked</form> more text</description>
                  <pubDate>Thu, 10 Dec 2026 10:00:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = RssFeedParser.parse(xml, fallbackNowMs = 1000L)
        assertEquals(1, items.size)
        assertEquals("Unusual reef fish spotted by divers", items.first().title)
        assertEquals("https://www.reddit.com/r/scuba/comments/example/", items.first().url)
    }
}
