package com.granvia536.oddly.data.rss

import android.util.Xml
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedRssItem(
    val title: String,
    val url: String,
    val canonicalUrl: String,
    val normalizedTitle: String,
    val description: String,
    val imageUrl: String?,
    val publishedAtEpochMs: Long
)

object RssFeedParser {

    private val trackingParams = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "fbclid", "gclid", "mc_cid", "mc_eid", "ref", "CMP", "cmp"
    )

    private val imgSrcRegex = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val whitespaceRegex = Regex("""\s+""")
    private val nonWordRegex = Regex("""[^\p{L}\p{N}\s]""")

    fun parse(xmlContent: String, fallbackNowMs: Long = System.currentTimeMillis()): List<ParsedRssItem> {
        return try {
            parseStrict(xmlContent, fallbackNowMs)
        } catch (originalError: Exception) {
            // Reddit can embed unescaped HTML fragments in RSS descriptions.
            // Repair malformed markup before retrying Android's XML parser.
            val repairedXml = runCatching {
                Jsoup.parse(xmlContent, "", Parser.xmlParser()).outerHtml()
            }.getOrElse { throw originalError }
            try {
                parseStrict(repairedXml, fallbackNowMs)
            } catch (_: Exception) {
                throw IllegalArgumentException(
                    "The server did not return a readable RSS or Atom feed. Reddit may have returned an HTML block page; try again later.",
                    originalError
                )
            }
        }
    }

    private fun parseStrict(xmlContent: String, fallbackNowMs: Long): List<ParsedRssItem> {
        val cleanedXml = xmlContent.trimStart { it == '\uFEFF' || it.isWhitespace() }
        if (cleanedXml.isBlank()) return emptyList()

        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(cleanedXml))
        }

        val items = mutableListOf<ParsedRssItem>()
        var insideItem = false
        var isAtomEntry = false

        var title = ""
        var link = ""
        var description = ""
        var contentEncoded = ""
        var pubDateRaw = ""
        var bestImageUrl: String? = null
        var bestImageWidth = -1

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase(Locale.ROOT).orEmpty()
                    val ns = parser.namespace?.lowercase(Locale.ROOT).orEmpty()

                    if (!insideItem && (tag == "item" || tag == "entry")) {
                        insideItem = true
                        isAtomEntry = (tag == "entry")
                        title = ""
                        link = ""
                        description = ""
                        contentEncoded = ""
                        pubDateRaw = ""
                        bestImageUrl = null
                        bestImageWidth = -1
                    } else if (insideItem) {
                        when {
                            tag == "title" && title.isEmpty() -> {
                                title = safeNextText(parser)
                            }
                            tag == "link" -> {
                                if (isAtomEntry) {
                                    val rel = parser.getAttributeValue(null, "rel") ?: "alternate"
                                    val href = parser.getAttributeValue(null, "href")
                                    if (!href.isNullOrBlank() && rel == "alternate" && link.isEmpty()) {
                                        link = href.trim()
                                    } else if (!href.isNullOrBlank() && rel == "enclosure") {
                                        val type = parser.getAttributeValue(null, "type").orEmpty()
                                        if (type.startsWith("image/") && bestImageUrl == null) {
                                            bestImageUrl = normalizeImageUrl(href)
                                        }
                                    }
                                } else if (link.isEmpty()) {
                                    link = safeNextText(parser).trim()
                                }
                            }
                            tag == "description" || tag == "summary" -> {
                                if (description.isEmpty()) {
                                    description = safeNextText(parser)
                                }
                            }
                            tag == "encoded" || (tag == "content" && ns.contains("purl.org/rss/1.0/modules/content")) -> {
                                if (contentEncoded.isEmpty()) {
                                    contentEncoded = safeNextText(parser)
                                }
                            }
                            tag == "content" && isAtomEntry && description.isEmpty() -> {
                                description = safeNextText(parser)
                            }
                            tag == "pubdate" || tag == "published" || tag == "updated" || tag == "date" -> {
                                if (pubDateRaw.isEmpty()) {
                                    pubDateRaw = safeNextText(parser)
                                }
                            }
                            (tag == "content" || tag == "thumbnail") && (ns.contains("mrss") || ns.contains("media")) -> {
                                val urlAttr = parser.getAttributeValue(null, "url")?.trim()
                                val medium = parser.getAttributeValue(null, "medium")?.lowercase(Locale.ROOT)
                                val type = parser.getAttributeValue(null, "type")?.lowercase(Locale.ROOT)
                                val width = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                                val isImage = medium == null || medium == "image" || type?.startsWith("image/") == true
                                if (!urlAttr.isNullOrBlank() && isImage) {
                                    if (bestImageUrl == null || width > bestImageWidth) {
                                        bestImageUrl = normalizeImageUrl(urlAttr)
                                        bestImageWidth = width
                                    }
                                }
                            }
                            tag == "enclosure" -> {
                                val urlAttr = parser.getAttributeValue(null, "url")?.trim()
                                val type = parser.getAttributeValue(null, "type")?.lowercase(Locale.ROOT).orEmpty()
                                if (!urlAttr.isNullOrBlank() && (type.startsWith("image/") || looksLikeImageUrl(urlAttr))) {
                                    if (bestImageUrl == null) {
                                        bestImageUrl = normalizeImageUrl(urlAttr)
                                        bestImageWidth = 500
                                    }
                                }
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase(Locale.ROOT).orEmpty()
                    if (insideItem && (tag == "item" || tag == "entry")) {
                        insideItem = false
                        val cleanTitle = cleanText(title)
                        val cleanLink = link.trim()
                        if (cleanTitle.isNotBlank() && cleanLink.startsWith("http")) {
                            val rawDesc = description.ifBlank { contentEncoded }
                            if (bestImageUrl == null) {
                                val match = imgSrcRegex.find(rawDesc)
                                    ?: imgSrcRegex.find(contentEncoded)
                                bestImageUrl = match?.groupValues?.getOrNull(1)?.let(::normalizeImageUrl)
                            }
                            val cleanDesc = cleanText(rawDesc).take(600)
                            val canonical = canonicalizeUrl(cleanLink)
                            val normalized = normalizeTitle(cleanTitle)
                            val pubMs = parseDateEpochMs(pubDateRaw) ?: fallbackNowMs

                            items.add(
                                ParsedRssItem(
                                    title = cleanTitle,
                                    url = cleanLink,
                                    canonicalUrl = canonical,
                                    normalizedTitle = normalized,
                                    description = cleanDesc,
                                    imageUrl = bestImageUrl,
                                    publishedAtEpochMs = pubMs
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return items
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText()
        } catch (_: Exception) {
            ""
        }
    }

    fun cleanText(raw: String): String {
        if (raw.isBlank()) return ""
        val unescaped = unescapeHtml(raw)
        val noTags = htmlTagRegex.replace(unescaped, " ")
        return whitespaceRegex.replace(unescapeHtml(noTags), " ").trim()
    }

    private fun unescapeHtml(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&#8217;", "’")
            .replace("&#8216;", "‘")
            .replace("&#8220;", "“")
            .replace("&#8221;", "”")
            .replace("&#8211;", "–")
            .replace("&#8212;", "—")
            .replace("&#038;", "&")
    }

    fun canonicalizeUrl(url: String): String {
        return try {
            val uri = URI(url.trim())
            val scheme = (uri.scheme ?: "https").lowercase(Locale.ROOT)
            val host = (uri.host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
            val path = (uri.path ?: "").trimEnd('/')
            val filteredQuery = uri.rawQuery
                ?.split("&")
                ?.mapNotNull { param ->
                    val key = param.substringBefore("=")
                    if (key.isBlank() || key in trackingParams) null else param
                }
                ?.sorted()
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            if (filteredQuery != null) "$scheme://$host$path?$filteredQuery" else "$scheme://$host$path"
        } catch (_: Exception) {
            url.trim().trimEnd('/')
        }
    }

    fun normalizeTitle(title: String): String {
        val cleaned = nonWordRegex.replace(title.lowercase(Locale.ROOT), " ")
        return whitespaceRegex.replace(cleaned, " ").trim()
    }

    fun isNearDuplicateTitle(aNormalized: String, bNormalized: String): Boolean {
        if (aNormalized.isBlank() || bNormalized.isBlank()) return false
        if (aNormalized == bNormalized) return true
        val tokensA = aNormalized.split(" ").filter { it.length > 2 }.toSet()
        val tokensB = bNormalized.split(" ").filter { it.length > 2 }.toSet()
        if (tokensA.size < 3 || tokensB.size < 3) return false
        val intersection = tokensA.intersect(tokensB).size
        val union = tokensA.union(tokensB).size
        return union > 0 && (intersection.toFloat() / union.toFloat()) >= 0.72f
    }

    fun deterministicId(canonicalUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalUrl.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun parseDateEpochMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.recoverCatching {
            OffsetDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
        }.recoverCatching {
            Instant.parse(trimmed).toEpochMilli()
        }.getOrNull()
    }

    private fun normalizeImageUrl(raw: String): String? {
        val cleaned = raw.trim().replace("&amp;", "&")
        return when {
            cleaned.startsWith("https://") -> cleaned
            cleaned.startsWith("http://") -> "https://" + cleaned.removePrefix("http://")
            else -> null
        }
    }

    private fun looksLikeImageUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains(".jpg") || lower.contains(".jpeg") ||
            lower.contains(".png") || lower.contains(".webp")
    }
}
