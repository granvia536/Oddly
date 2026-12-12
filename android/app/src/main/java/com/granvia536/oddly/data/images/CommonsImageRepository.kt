package com.granvia536.oddly.data.images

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

class CommonsImageRepository(private val client: OkHttpClient, private val articleDao: ArticleDao) {
    suspend fun fillMissingArticleImages(limit: Int = 8): Int = withContext(Dispatchers.IO) {
        // This species is exceptionally rare and generic image search often returns
        // unrelated angelfish. Pin a verified photograph of Centropyge abei.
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
        var added = abeArticles.size
        for (article in articles) {
            val terms = article.imageSearchTerms.ifBlank {
                listOf(article.title, article.aiMainSubject.orEmpty(), article.subcategories.firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            }.take(140)
            if (terms.isBlank()) continue
            val selected = runCatching { findBestImage(terms, article.title) }.getOrNull() ?: continue
            articleDao.updateArticleImage(article.id, selected.imageUrl, selected.credit, selected.license, selected.pageUrl)
            added++
        }
        added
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