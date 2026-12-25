package com.granvia536.oddly.data.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class ArticleReaderRepository(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchArticleText(url: String): String = withContext(Dispatchers.IO) {
        val parsedUrl = java.net.URI(url)
        require(parsedUrl.scheme.equals("https", ignoreCase = true) ||
            parsedUrl.scheme.equals("http", ignoreCase = true)) {
            "This story has an invalid web address."
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36 OddlyReader/1.0")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9,es-ES;q=0.8,es;q=0.7")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    if (response.code == 401 || response.code == 403 || response.code == 402) {
                        "The publisher is restricting access to this article."
                    } else {
                        "The publisher could not provide this article (HTTP ${response.code})."
                    }
                )
            }

            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.contains("html", ignoreCase = true)) {
                throw IllegalStateException("The publisher did not return an article page.")
            }

            val html = response.body?.string()
                ?: throw IllegalStateException("The publisher returned an empty page.")
            require(html.isNotBlank()) { "The publisher returned an empty page." }

            extractReadableText(html, response.request.url.toString())
        }
    }

    internal fun extractReadableText(html: String, baseUrl: String = ""): String {
        val document = Jsoup.parse(html, baseUrl)

        // Publishers often expose the complete body in JSON-LD. Read it before
        // removing scripts; deleting scripts first silently discarded this source.
        val structuredBody = document.select("script[type=application/ld+json]")
            .asSequence()
            .mapNotNull { script ->
                runCatching { findArticleBody(JSONTokener(script.data()).nextValue()) }.getOrNull()
            }
            .firstOrNull { it.length >= MIN_FULL_TEXT_LENGTH }
            ?.let(::normalizeStructuredBody)

        if (!structuredBody.isNullOrBlank()) {
            validateFullText(structuredBody)
            return addInlineArticleImages(structuredBody, extractArticleImageUrls(document))
        }

        document.select(
            "script, style, noscript, svg, iframe, nav, footer, header, aside, form, button, " +
                "[role=navigation], [role=advertisement], .advert, .advertisement, " +
                "[class*=advert], [id*=advert], [class*=newsletter], [id*=newsletter], " +
                "[class*=social], [class*=share], [class*=comment], [id*=comment], " +
                "[class*=related], [class*=recommend], [class*=promo], [class*=sponsor]"
        ).remove()

        // Prefer explicit article-body containers used by publishers (including
        // Spanish-language sites such as El País) over a generic page-wide <article>.
        val preferredRoot = document.select(
            "[itemprop=articleBody], [data-dtm-region*=articulo_cuerpo], " +
                ".articulo-cuerpo, [class*=article-body], [class*=articleBody], " +
                "[id*=article-body], [id*=articulo-cuerpo]"
        ).maxByOrNull { it.text().length }

        val articleRoot = preferredRoot?.takeIf { it.text().length >= 250 }
            ?: document.select("article")
                .maxByOrNull { it.text().length }
                ?.takeIf { it.text().length >= 400 }
            ?: document.select("main")
                .maxByOrNull { it.text().length }
                ?.takeIf { it.text().length >= 400 }
            ?: document.body()
                ?.takeIf { it.text().length >= 400 }
            ?: throw IllegalStateException(
                "The publisher does not expose a readable article body to Oddly."
            )

        validatePaywall(articleRoot.text())
        articleRoot.select("a").unwrap()

        val paragraphs = articleRoot.select("h2, h3, p, blockquote, li")
            .map { it.normalizedText() }
            .filter { it.length >= 28 }
            .distinct()

        val result = paragraphs.joinToString("\n\n").trim()
        validateFullText(result, paragraphs.size)
        return addInlineArticleImages(result, extractArticleImageUrls(articleRoot))
    }

    private fun extractArticleImageUrls(root: Element): List<String> {
        val articleRoot = root.select(
            "[itemprop=articleBody], [data-dtm-region*=articulo_cuerpo], " +
                ".articulo-cuerpo, [class*=article-body], [class*=articleBody], " +
                "[id*=article-body], [id*=articulo-cuerpo]"
        ).maxByOrNull { it.text().length }
            ?: root.select("article").maxByOrNull { it.text().length }
            ?: root.select("main").maxByOrNull { it.text().length }
            ?: root
        return articleRoot.select("figure img, p img, picture img, img")
            .asSequence()
            .mapNotNull { image ->
                val candidate = sequenceOf(
                    "data-src", "data-original", "data-lazy-src", "src"
                ).map { image.attr(it).trim() }.firstOrNull { it.isNotBlank() }
                    ?: image.attr("srcset").substringBefore(",").trim().substringBefore(" ").takeIf { it.isNotBlank() }
                if (candidate.isNullOrBlank()) return@mapNotNull null
                val resolved = runCatching {
                    java.net.URI(image.baseUri()).resolve(candidate).toString()
                }.getOrDefault(candidate)
                val uri = runCatching { java.net.URI(resolved) }.getOrNull() ?: return@mapNotNull null
                if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) return@mapNotNull null
                val width = image.attr("width").toIntOrNull() ?: 0
                val height = image.attr("height").toIntOrNull() ?: 0
                if ((width in 1..159) || (height in 1..119)) return@mapNotNull null
                resolved
            }
            .distinct()
            .take(MAX_INLINE_ARTICLE_IMAGES)
            .toList()
    }

    private fun addInlineArticleImages(text: String, imageUrls: List<String>): String {
        val paragraphs = text.split(Regex("\\n\\s*\\n"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (paragraphs.size < 2 || imageUrls.isEmpty()) {
            return text.trimEnd() + "\n\n[[ODDLY_IMAGES_CHECKED]]"
        }

        val imagesToPlace = imageUrls.take(minOf(MAX_INLINE_ARTICLE_IMAGES, paragraphs.size - 1))
        val imagePositions = imagesToPlace.indices
            .map { imageIndex -> ((imageIndex + 1) * paragraphs.size / (imagesToPlace.size + 1)) - 1 }
            .toSet()
        val result = StringBuilder()
        paragraphs.forEachIndexed { index, paragraph ->
            if (result.isNotEmpty()) result.append("\n\n")
            result.append(paragraph)
            if (index in imagePositions) {
                val imageUrl = imagesToPlace[imagePositions.count { it < index }]
                result.append("\n\n[[ODDLY_IMAGE:")
                    .append(imageUrl)
                    .append("]]")
            }
        }
        result.append("\n\n[[ODDLY_IMAGES_CHECKED]]")
        return result.toString()
    }

    private fun findArticleBody(value: Any?): String? = when (value) {
        is JSONObject -> {
            val direct = value.optString("articleBody").takeIf { it.isNotBlank() }
            direct ?: value.keys().asSequence()
                .filter { it != "articleBody" }
                .mapNotNull { key -> runCatching { findArticleBody(value.get(key)) }.getOrNull() }
                .firstOrNull()
        }
        is JSONArray -> (0 until value.length())
            .asSequence()
            .mapNotNull { index -> runCatching { findArticleBody(value.get(index)) }.getOrNull() }
            .firstOrNull()
        else -> null
    }

    private fun normalizeStructuredBody(raw: String): String {
        val paragraphParts = raw
            .split(Regex("(?i)</(?:p|h2|h3|blockquote|li)\\s*>|\\n\\s*\\n"))
            .map { part -> Jsoup.parse(part).text().replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
        return if (paragraphParts.size >= 2) {
            paragraphParts.joinToString("\\n\\n")
        } else {
            Jsoup.parse(raw).text().replace(Regex("\\s+"), " ").trim()
        }
    }

    private fun validateFullText(text: String, paragraphCount: Int = 2) {
        validatePaywall(text)
        if (text.length < MIN_FULL_TEXT_LENGTH || paragraphCount < 2) {
            throw IllegalStateException(
                "The publisher does not make the full article text available to Oddly."
            )
        }
    }

    private fun validatePaywall(text: String) {
        val articleBodyLower = text.lowercase()
        val paywallIndicators = listOf(
            "suscríbete para seguir leyendo",
            "solo para suscriptores",
            "contenido exclusivo para suscriptores",
            "hazte suscriptor para continuar",
            "inicia sesión para seguir leyendo",
            "regístrate para seguir leyendo",
            "subscribe to continue reading",
            "subscribe to read this article",
            "this article is for subscribers",
            "subscriber-only content",
            "sign in to continue reading",
            "log in to read the full article"
        )
        if (paywallIndicators.any(articleBodyLower::contains)) {
            throw IllegalStateException(
                "The publisher restricts the full article to subscribers."
            )
        }
    }

    private fun Element.normalizedText(): String =
        text().replace(Regex("\\s+"), " ").trim()

    companion object {
        private const val MIN_FULL_TEXT_LENGTH = 400
        private const val MAX_INLINE_ARTICLE_IMAGES = 8
    }
}
