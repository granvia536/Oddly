package com.granvia536.oddly.data.images

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import com.granvia536.oddly.data.db.ArticleDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.Locale

private data class CommonsImage(val imageUrl: String, val credit: String?, val license: String, val pageUrl: String, val score: Int)

class CommonsImageRepository(context: Context, private val client: OkHttpClient, private val articleDao: ArticleDao) {
    private val imageDirectory = File(context.applicationContext.filesDir, "article_images").apply { mkdirs() }
    suspend fun fillMissingArticleImages(limit: Int = 8): Int = withContext(Dispatchers.IO) {
        // Keep a known species-specific candidate, but download it locally and
        // fall back to the article page if the host blocks or removes the image.
        val abeImageUrl = "https://fishbase.se/images/species/Ceabe_u0.jpg"
        val abeArticles = articleDao.getAbeAngelfishArticlesNeedingImage(abeImageUrl)
        for (article in abeArticles) {
            articleDao.setPinnedArticleImage(
                articleId = article.id,
                imageUrl = abeImageUrl,
                credit = "K. Stender / FishBase",
                license = "FishBase photo; see source page",
                pageUrl = "https://fishbase.se/Fieldguide/FieldGuideSummary.php?c_code=585&genusname=Centropyge&speciesname=abei"
            )
        }

        val articles = articleDao.getArticlesNeedingImages(limit)
        var added = 0
        for (article in articles) {
            val currentUrl = article.imageUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val candidates = mutableListOf<CommonsImage>()
            if (currentUrl != null) {
                candidates.add(CommonsImage(currentUrl, article.imageCredit, article.imageLicense ?: "Feed image", article.imagePageUrl ?: article.url, 200))
            }
            // First try the publisher's own article page: Open Graph, Twitter,
            // JSON-LD and the first content image. This works across normal websites.
            runCatching { findArticlePageImage(article.url, article.title) }.getOrNull()?.let(candidates::add)
            val terms = article.imageSearchTerms.ifBlank {
                listOf(article.title, article.aiMainSubject.orEmpty(), article.subcategories.firstOrNull().orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" ")
            }.take(140)
            if (terms.isNotBlank()) {
                runCatching { findBestImage(terms, article.title) }.getOrNull()?.let(candidates::add)
            }

            var saved = false
            for (candidate in candidates.distinctBy { it.imageUrl }) {
                val localUri = runCatching { downloadImageToAppStorage(article.id, candidate.imageUrl) }.getOrNull()
                    ?: continue
                articleDao.updateArticleImage(
                    article.id, localUri, candidate.credit,
                    candidate.license.ifBlank { "Source image" }, candidate.pageUrl
                )
                added++
                saved = true
                break
            }
            // If all candidates fail, leave the URL empty so a later sync can retry.
            if (!saved) continue
        }
        added
    }

    private fun findArticlePageImage(articleUrl: String, articleTitle: String): CommonsImage? {
        val request = Request.Builder().url(articleUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string()?.take(5_000_000) ?: return null
        }
        val document = Jsoup.parse(html, articleUrl)
        val image = sequenceOf(
            document.selectFirst("meta[property=og:image]")?.attr("content"),
            document.selectFirst("meta[name=twitter:image]")?.attr("content"),
            document.selectFirst("meta[property=twitter:image]")?.attr("content"),
            document.selectFirst("link[rel=image_src]")?.attr("href"),
            document.selectFirst("article img[src]")?.absUrl("src"),
            document.selectFirst("main img[src]")?.absUrl("src"),
            document.selectFirst("img[src]")?.absUrl("src")
        ).filterNotNull().map(String::trim).firstOrNull { it.startsWith("https://") || it.startsWith("http://") }
            ?: return null
        return CommonsImage(
            imageUrl = image,
            credit = document.selectFirst("meta[name=author]")?.attr("content")?.takeIf { it.isNotBlank() },
            license = "Publisher page image; rights not verified",
            pageUrl = articleUrl,
            score = 250
        )
    }

    private fun downloadImageToAppStorage(articleId: String, imageUrl: String): String? {
        val request = Request.Builder().url(imageUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
            .build()
        val bytes = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > 15L * 1024L * 1024L) return null
            body.bytes().takeIf { it.isNotEmpty() && it.size <= 15 * 1024 * 1024 } ?: return null
        }
        val isImage = bytes.size >= 12 && (
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() ||
            bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) ||
            String(bytes, 0, 4, Charsets.US_ASCII) in setOf("GIF8", "RIFF") ||
            String(bytes, 0, 4, Charsets.US_ASCII) == "<svg"
        )
        if (!isImage) return null
        val safeId = articleId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(imageDirectory, "$safeId.img")
        FileOutputStream(file).use { it.write(bytes) }
        return file.toURI().toString()
    }

    /**
     * Uses an ordinary image search rather than restricting results to Wikimedia Commons.
     * This is a private, personal-use app, so the search does not filter by licence.
     * The article title is searched separately because AI-generated keywords can be vague.
     */
    private fun findBestImage(searchTerms: String, articleTitle: String): CommonsImage? {
        // Prefer a taxonomic image when the AI supplies a scientific binomial.
        val speciesName = Regex("\\b([A-Z][a-z]+\\s+[a-z]{2,})\\b").find("$searchTerms $articleTitle")?.groupValues?.get(1)
        if (speciesName != null) {
            val speciesImage = findExactSpeciesImage(speciesName)
            if (speciesImage != null) return speciesImage
        }
        val queries = listOf(searchTerms, articleTitle).distinct().filter { it.isNotBlank() }
        for (query in queries) {
            val result = searchDuckDuckGoImages(query, articleTitle)
            if (result != null) return result
        }
        return null
    }

    private fun findExactSpeciesImage(scientificName: String): CommonsImage? {
        val url = HttpUrl.Builder().scheme("https").host("api.inaturalist.org")
            .addPathSegments("v1/taxa/autocomplete")
            .addQueryParameter("q", scientificName)
            .addQueryParameter("per_page", "10")
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "OddlyAndroid/1.0")
            .header("Accept", "application/json")
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string() ?: return null
        }
        val taxa = JSONObject(body).optJSONArray("results") ?: return null
        for (i in 0 until taxa.length()) {
            val taxon = taxa.optJSONObject(i) ?: continue
            if (!taxon.optString("name").equals(scientificName, ignoreCase = true)) continue
            val photo = taxon.optJSONObject("default_photo") ?: continue
            val imageUrl = photo.optString("medium_url").ifBlank { photo.optString("url") }.replace("http://", "https://")
            if (!imageUrl.startsWith("https://")) continue
            return CommonsImage(
                imageUrl = imageUrl,
                credit = "iNaturalist",
                license = "See iNaturalist photo licence",
                pageUrl = "https://www.inaturalist.org/taxa/" + taxon.optLong("id"),
                score = 100
            )
        }
        return null
    }
    private fun searchDuckDuckGoImages(query: String, articleTitle: String): CommonsImage? {
        val searchPage = HttpUrl.Builder().scheme("https").host("duckduckgo.com")
            .addQueryParameter("q", query)
            .addQueryParameter("iax", "images")
            .addQueryParameter("ia", "images")
            .build()
        val pageRequest = Request.Builder().url(searchPage)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .build()
        val html = client.newCall(pageRequest).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string() ?: return null
        }
        val token = Regex("""vqd=['"]([^'"]+)['"]""").find(html)?.groupValues?.get(1)
            ?: Regex("""vqd=([0-9-]+)""").find(html)?.groupValues?.get(1)
            ?: return null

        val apiUrl = HttpUrl.Builder().scheme("https").host("duckduckgo.com").addPathSegment("i.js")
            .addQueryParameter("l", "us-en")
            .addQueryParameter("o", "json")
            .addQueryParameter("q", query)
            .addQueryParameter("vqd", token)
            .addQueryParameter("f", ",,,,,")
            .addQueryParameter("p", "1")
            .build()
        val apiRequest = Request.Builder().url(apiUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Referer", searchPage.toString())
            .header("Accept", "application/json")
            .build()
        val json = client.newCall(apiRequest).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string() ?: return null
        }
        val results = JSONObject(json).optJSONArray("results") ?: return null
        val targetTokens = tokens("$articleTitle $query")
        val candidates = mutableListOf<CommonsImage>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val imageUrl = item.optString("image").ifBlank { item.optString("thumbnail") }
            if (!imageUrl.startsWith("https://")) continue
            val width = item.optInt("width", 0)
            val height = item.optInt("height", 0)
            if (width in 1..399 || height in 1..249) continue
            val title = item.optString("title")
            val source = item.optString("url")
            val score = targetTokens.intersect(tokens("$title $source")).sumOf { if (it.length >= 7) 3 else 1 }
            candidates.add(
                CommonsImage(
                    imageUrl = imageUrl,
                    credit = item.optString("source").takeIf { it.isNotBlank() },
                    license = "Image search result",
                    pageUrl = source.takeIf { it.startsWith("https://") } ?: searchPage.toString(),
                    score = score
                )
            )
        }
        return candidates.maxByOrNull { it.score }
    }

    private fun metadataValue(metadata: JSONObject, key: String): String? {
        val raw = metadata.optJSONObject(key)?.optString("value")?.takeIf { it.isNotBlank() } ?: return null
        return Jsoup.parse(raw).text().replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
    }

    private fun tokens(value: String): Set<String> = Regex("[\\p{L}\\p{N}]{3,}").findAll(value.lowercase(Locale.ROOT))
        .map { it.value }.filterNot { it in STOP_WORDS }.toSet()

    companion object {
        private val STOP_WORDS = setOf("the", "and", "for", "with", "from", "that", "this", "about", "into", "how", "why", "what", "when", "where", "new", "one", "two", "after", "before", "over", "under", "their", "they", "them", "his", "her")
    }
}