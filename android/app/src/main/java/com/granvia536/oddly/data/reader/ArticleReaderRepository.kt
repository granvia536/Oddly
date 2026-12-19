package com.granvia536.oddly.data.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class PublisherArticleRestrictedException(message: String) : IllegalStateException(message)

class ArticleReaderRepository(
    private val okHttpClient: OkHttpClient
) {
    data class FetchedArticleText(
        val requestedUrl: String,
        val finalUrl: String,
        val text: String
    )

    suspend fun fetchArticleText(url: String): String = fetchArticle(url).text

    suspend fun fetchArticle(url: String): FetchedArticleText = withContext(Dispatchers.IO) {
        val parsedUrl = java.net.URI(url)
        require(parsedUrl.scheme.equals("https", ignoreCase = true) ||
            parsedUrl.scheme.equals("http", ignoreCase = true)) {
            "This story has an invalid web address."
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36 OddlyReader/1.0")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9,es;q=0.8")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401 || response.code == 403 || response.code == 402) {
                    throw PublisherArticleRestrictedException(
                        "The publisher is restricting access to this article (HTTP ${response.code})."
                    )
                } else {
                    throw IllegalStateException(
                        "The publisher could not provide this article (HTTP ${response.code})."
                    )
                }
            }

            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.contains("html", ignoreCase = true)) {
                throw IllegalStateException("The publisher did not return an article page.")
            }

            val html = response.body?.string()
                ?: throw IllegalStateException("The publisher returned an empty page.")
            require(html.isNotBlank()) { "The publisher returned an empty page." }

            FetchedArticleText(
                requestedUrl = url,
                finalUrl = response.request.url.toString(),
                text = extractReadableText(html, response.request.url.toString())
            )
        }
    }

    internal fun extractReadableText(html: String, baseUrl: String = ""): String {
        val document = Jsoup.parse(html, baseUrl)

        val restrictionMarkers = document.select(
            "[class*=paywall], [id*=paywall], [class*=subscriber-only], " +
                "[id*=subscriber-only], [data-testid*=paywall], [class*=metered-content]"
        )
        if (restrictionMarkers.isNotEmpty()) {
            throw PublisherArticleRestrictedException(
                "The publisher restricts the full article to subscribers."
            )
        }

        document.select(
            "script, style, noscript, svg, iframe, nav, footer, header, aside, form, button, " +
                "[role=navigation], [role=advertisement], .advert, .advertisement, " +
                "[class*=advert], [id*=advert], [class*=newsletter], [id*=newsletter], " +
                "[class*=social], [class*=share], [class*=comment], [id*=comment], " +
                "[class*=related], [class*=recommend], [class*=promo], [class*=sponsor]"
        ).remove()

        val articleRoot = document.selectFirst("[itemprop=articleBody]")
            ?: document.select("article")
                .maxByOrNull { it.text().length }
                ?.takeIf { it.text().length >= 400 }
            ?: document.select("main")
                .maxByOrNull { it.text().length }
                ?.takeIf { it.text().length >= 400 }
            ?: throw PublisherArticleRestrictedException(
                "The publisher does not provide enough article text for Oddly to use."
            )

        val articleBodyLower = articleRoot.text().lowercase()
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
            "log in to read the full article",
            "continue reading with a subscription",
            "unlock this article",
            "unlock the full article",
            "subscribe to unlock",
            "this content is for subscribers",
            "contenido reservado a suscriptores",
            "contenido solo para suscriptores",
            "continúa leyendo con una suscripción",
            "desbloquea el artículo",
            "hazte premium para seguir leyendo"
        )
        if (paywallIndicators.any(articleBodyLower::contains)) {
            throw PublisherArticleRestrictedException(
                "The publisher restricts the full article to subscribers."
            )
        }

        // Keep the words in links so sentences remain readable, but strip the
        // link elements and their destinations before extracting plain text.
        articleRoot.select("a").unwrap()

        val paragraphs = articleRoot.select("h2, h3, p, blockquote, li")
            .map { it.normalizedText() }
            .filter { it.length >= 28 }
            .filterNot(::isBoilerplateParagraph)
            .distinct()

        val result = paragraphs.joinToString("\n\n").trim()
        if (result.length < 400 || paragraphs.size < 2) {
            throw PublisherArticleRestrictedException(
                "The publisher does not provide the full article text to Oddly."
            )
        }
        return result
    }

    private fun isBoilerplateParagraph(text: String): Boolean {
        val value = text.lowercase().replace(Regex("\\s+"), " ").trim()
        val boilerplateStarts = listOf(
            "advertisement",
            "sponsored content",
            "read more",
            "related articles",
            "related stories",
            "you may also like",
            "recommended for you",
            "subscribe to",
            "subscribe now",
            "sign in to",
            "log in to",
            "follow us",
            "share this article",
            "share this story",
            "download our app",
            "accept all cookies",
            "manage cookies",
            "privacy policy",
            "terms of service",
            "all rights reserved",
            "newsletter:"
        )
        return boilerplateStarts.any { value == it || value.startsWith("$it ") || value.startsWith("$it:") }
    }

    private fun Element.normalizedText(): String =
        text().replace(Regex("\\s+"), " ").trim()
}
