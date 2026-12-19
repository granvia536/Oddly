package com.granvia536.oddly.data.images

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.Locale

private data class CommonsImage(val imageUrl: String, val credit: String?, val license: String, val pageUrl: String, val score: Int)

class CommonsImageRepository(context: Context, private val client: OkHttpClient, private val articleDao: ArticleDao, private val monitor: DeveloperMonitor) {
    private val imageDirectory = File(context.applicationContext.filesDir, "article_images").apply { mkdirs() }
    suspend fun downloadPublisherRssImages(limit: Int = 8): Int = withContext(Dispatchers.IO) {
        val articles = articleDao.getArticlesWithRemotePublisherImages(limit)
        val semaphore = Semaphore(4)
        coroutineScope {
            articles.map { article ->
                async {
                    semaphore.withPermit {
                        val started = System.currentTimeMillis()
                        val sourceUrl = article.imageUrl ?: return@withPermit 0
                        monitor.start("RSS publisher image download", article.title)
                        val localUri = runCatching { downloadImageToAppStorage(article.id, sourceUrl) }.getOrNull()
                        val success = localUri != null
                        if (localUri != null) {
                            articleDao.replacePublisherImageWithLocal(
                                articleId = article.id,
                                sourceImageUrl = sourceUrl,
                                localImageUrl = localUri,
                                credit = article.publisherName,
                                license = "Publisher-supplied image; see source article",
                                pageUrl = article.url
                            )
                            monitor.imageDownloaded()
                        } else {
                            // Do not expose a remote-only image in Discover; clear it so
                            // the approved-article image pipeline can try the publisher page/search.
                            articleDao.clearFailedPublisherImage(article.id, sourceUrl)
                        }
                        monitor.finish(
                            "RSS publisher image download",
                            success,
                            System.currentTimeMillis() - started,
                            article.title,
                            if (success) "" else "Publisher image download failed"
                        )
                        if (success) 1 else 0
                    }
                }
            }.awaitAll().sum()
        }
    }

    suspend fun fillMissingArticleImages(limit: Int = 8): Int = withContext(Dispatchers.IO) {
        val articles = articleDao.getArticlesNeedingImages(limit)
        val semaphore = Semaphore(4)
        coroutineScope {
            articles.map { article ->
                async {
                    semaphore.withPermit { fillImageForArticle(article) }
                }
            }.awaitAll().sum()
        }
    }
    private suspend fun fillImageForArticle(article: com.granvia536.oddly.data.db.ArticleEntity): Int {
        val totalStarted = System.currentTimeMillis()
        monitor.start("Image pipeline", article.title)

        suspend fun tryCandidate(candidate: CommonsImage, source: String): Boolean {
            val downloadStarted = System.currentTimeMillis()
            monitor.start("Image download", "$source — ${article.title}")
            val localUri = runCatching { downloadImageToAppStorage(article.id, candidate.imageUrl) }.getOrNull()
            val downloadDuration = System.currentTimeMillis() - downloadStarted
            monitor.finish("Image download", localUri != null, downloadDuration, source, if (localUri == null) "Download failed or response was not a valid image" else "")
            Log.i(TAG, "image_download source=$source article=${article.id} success=${localUri != null} durationMs=$downloadDuration")
            if (localUri == null) return false
            articleDao.updateArticleImage(article.id, localUri, candidate.credit ?: "Image search result", candidate.license.ifBlank { "Image source; rights not verified" }, candidate.pageUrl)
            monitor.imageDownloaded()
            Log.i(TAG, "image_complete article=${article.id} totalMs=${System.currentTimeMillis() - totalStarted}")
            return true
        }

        if (article.title.contains("Centropyge abei", ignoreCase = true) || article.title.contains("Abe", ignoreCase = true) && article.title.contains("angelfish", ignoreCase = true)) {
            val known = CommonsImage("https://fishbase.se/images/species/Ceabe_u0.jpg", "K. Stender / FishBase", "FishBase photo; see source page", "https://fishbase.se/Fieldguide/FieldGuideSummary.php?c_code=585&genusname=Centropyge&speciesname=abei", 1000)
            if (tryCandidate(known, "fishbase")) {
                monitor.finish("Image pipeline", true, System.currentTimeMillis() - totalStarted, article.title)
                return 1
            }
        }

        // Use the publisher headline as a simple image-search query. No article
        // keyword extraction or keyword generation is performed by this pipeline.
        val terms = article.title.trim().take(160)
        val pageStarted = System.currentTimeMillis()
        monitor.start("Publisher image lookup", article.title)
        val pageCandidate = runCatching { findArticlePageImage(article.url) }.getOrNull()
        val pageDuration = System.currentTimeMillis() - pageStarted
        monitor.finish("Publisher image lookup", pageCandidate != null, pageDuration, if (pageCandidate != null) "Image found" else "No image", if (pageCandidate == null) "No usable publisher image" else "")
        Log.i(TAG, "image_search source=publisher article=${article.id} found=${pageCandidate != null} durationMs=$pageDuration")
        if (pageCandidate != null && tryCandidate(pageCandidate, "publisher")) {
            monitor.finish("Image pipeline", true, System.currentTimeMillis() - totalStarted, article.title)
            return 1
        }

        if (terms.isNotBlank()) {
            val started = System.currentTimeMillis()
            monitor.start("Google image search", article.title)
            val candidates = runCatching { searchGoogleImages(terms, article.title) }.getOrDefault(emptyList())
            val searchDuration = System.currentTimeMillis() - started
            monitor.finish("Google image search", candidates.isNotEmpty(), searchDuration, "Candidates: ${candidates.size}", if (candidates.isEmpty()) "No candidates returned" else "")
            Log.i(TAG, "image_search source=google article=${article.id} candidates=${candidates.size} durationMs=$searchDuration")
            for (candidate in candidates) if (tryCandidate(candidate, "google")) {
                monitor.finish("Image pipeline", true, System.currentTimeMillis() - totalStarted, article.title)
                return 1
            }
        }

        if (terms.isNotBlank()) {
            val started = System.currentTimeMillis()
            monitor.start("DuckDuckGo image search", article.title)
            val candidate = runCatching { searchDuckDuckGoImages(terms, article.title) }.getOrNull()
            val searchDuration = System.currentTimeMillis() - started
            monitor.finish("DuckDuckGo image search", candidate != null, searchDuration, if (candidate != null) "Image found" else "No image", if (candidate == null) "No image candidate returned" else "")
            Log.i(TAG, "image_search source=duckduckgo article=${article.id} found=${candidate != null} durationMs=$searchDuration")
            if (candidate != null && tryCandidate(candidate, "duckduckgo")) {
                monitor.finish("Image pipeline", true, System.currentTimeMillis() - totalStarted, article.title)
                return 1
            }
        }
        val totalDuration = System.currentTimeMillis() - totalStarted
        monitor.finish("Image pipeline", false, totalDuration, article.title, "No image found after all search sources")
        Log.i(TAG, "image_unavailable article=${article.id} totalMs=$totalDuration")
        return 0
    }
    private fun searchGoogleImages(query: String, articleTitle: String): List<CommonsImage> {
        val searchUrl = HttpUrl.Builder()
            .scheme("https")
            .host("www.google.com")
            .addPathSegment("search")
            .addQueryParameter("q", query)
            .addQueryParameter("udm", "2")
            .addQueryParameter("hl", "en")
            .build()
        val request = Request.Builder().url(searchUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string()?.take(8_000_000) ?: return emptyList()
        }

        val found = linkedMapOf<String, CommonsImage>()
        val document = Jsoup.parse(html, searchUrl.toString())

        // Google sometimes supplies directly usable thumbnails in image elements.
        document.select("img").forEach { img ->
            val src = sequenceOf(img.attr("src"), img.attr("data-src"), img.attr("data-iurl"))
                .firstOrNull { it.startsWith("https://") } ?: return@forEach
            if (src.contains("googlelogo") || src.contains("gstatic.com/images/branding")) return@forEach
            val sourcePage = img.closest("a")?.absUrl("href")
                ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?: searchUrl.toString()
            val sourceCredit = sourcePage.toHttpUrlOrNull()?.host
                ?.takeIf { it != "www.google.com" } ?: "Google Images result"
            found.putIfAbsent(
                src,
                CommonsImage(src, sourceCredit, "Image source; rights not verified", sourcePage, 100)
            )
        }

        // Other Google responses embed original image URLs in script data rather than <img> tags.
        val decoded = html
            .replace("\\u003d", "=").replace("\\u0026", "&")
            .replace("\\u003a", ":").replace("\\u002f", "/")
            .replace("\\u003D", "=").replace("\\u0026", "&")
            .replace("\\/", "/").replace("&amp;", "&")
        val urlPattern = Regex("""https?://[^\s"'<>\\]+?\.(?:jpg|jpeg|png|webp)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        for (match in urlPattern.findAll(decoded)) {
            val imageUrl = match.value.trimEnd(')', ']', ',', ';')
            if (imageUrl.contains("google.com/images") || imageUrl.contains("googlelogo")) continue
            found.putIfAbsent(
                imageUrl,
                CommonsImage(imageUrl, "Google Images result", "Image source; rights not verified", searchUrl.toString(), 90)
            )
            if (found.size >= 12) break
        }

        val titleTokens = tokens(articleTitle)
        return found.values.sortedByDescending { candidate ->
            val candidateTokens = tokens(candidate.imageUrl)
            titleTokens.intersect(candidateTokens).size
        }.take(8)
    }

    private fun findArticlePageImage(articleUrl: String): CommonsImage? {
        val request = Request.Builder().url(articleUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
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
        ).filterNotNull().map(String::trim).firstOrNull {
            it.startsWith("https://") || it.startsWith("http://")
        } ?: return null
        return CommonsImage(image, null, "Publisher page image; rights not verified", articleUrl, 200)
    }

    private fun downloadImageToAppStorage(articleId: String, imageUrl: String): String? {
        val request = Request.Builder().url(imageUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .build()
        val bytes = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    monitor.event("Image HTTP response", "Article $articleId · HTTP ${response.code} · host=${response.request.url.host}", "Image server returned HTTP ${response.code}")
                    return null
                }
                val body = response.body
                if (body == null) {
                    monitor.event("Image response", "Article $articleId · host=${response.request.url.host}", "Response body was empty")
                    return null
                }
                if (body.contentLength() > 15L * 1024L * 1024L) {
                    monitor.event("Image response", "Article $articleId · host=${response.request.url.host}", "Image exceeds the 15 MB limit")
                    return null
                }
                body.bytes().takeIf { it.isNotEmpty() && it.size <= 15 * 1024 * 1024 } ?: run {
                    monitor.event("Image response", "Article $articleId · host=${response.request.url.host}", "Downloaded image was empty or exceeded the 15 MB limit")
                    return null
                }
            }
        } catch (error: Exception) {
            monitor.event("Image network failure", "Article $articleId · host=${runCatching { request.url.host }.getOrDefault("unknown")}", error.message ?: error.javaClass.simpleName)
            return null
        }

        // Require an image Android can actually decode; HTML error pages, SVG
        // snippets and truncated files must never be stored as published artwork.
        val decodeOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val decodable = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            decodeOptions.outWidth > 0 && decodeOptions.outHeight > 0
        }.getOrDefault(false)
        if (!decodable) {
            monitor.event("Image validation failure", "Article $articleId · ${bytes.size} bytes", "Downloaded response is not a decodable Android image")
            return null
        }

        val safeId = articleId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(imageDirectory, "$safeId.img")
        val temporaryFile = File(imageDirectory, "$safeId.tmp")
        return runCatching {
            FileOutputStream(temporaryFile).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (file.exists() && !file.delete()) error("Could not replace old image file")
            if (!temporaryFile.renameTo(file)) error("Could not finalise downloaded image")
            file.toURI().toString()
        }.getOrElse {
            temporaryFile.delete()
            file.delete()
            monitor.event("Image storage failure", "Article $articleId", it.message ?: it.javaClass.simpleName)
            null
        }
    }

    /**
     * Uses an ordinary image search rather than restricting results to Wikimedia Commons.
     * This is a private, personal-use app, so the search does not filter by licence.
     * The article title is searched separately because the article title is searched separately.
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
        private const val TAG = "OddlyImages"
        private val STOP_WORDS = setOf("the", "and", "for", "with", "from", "that", "this", "about", "into", "how", "why", "what", "when", "where", "new", "one", "two", "after", "before", "over", "under", "their", "they", "them", "his", "her")
    }
}