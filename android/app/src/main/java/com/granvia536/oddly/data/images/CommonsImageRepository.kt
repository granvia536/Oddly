package com.granvia536.oddly.data.images

import com.granvia536.oddly.data.db.ArticleDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.Locale

private data class CommonsImage(val imageUrl: String, val credit: String?, val license: String, val pageUrl: String, val score: Int)

class CommonsImageRepository(private val client: OkHttpClient, private val articleDao: ArticleDao) {
    suspend fun fillMissingArticleImages(limit: Int = 8): Int = withContext(Dispatchers.IO) {
        val articles = articleDao.getArticlesNeedingImages(limit)
        var added = 0
        for (article in articles) {
            val terms = article.imageSearchTerms.ifBlank {
                listOf(article.title, article.aiMainSubject.orEmpty(), article.subcategories.firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            }.take(140)
            if (terms.isBlank()) continue
            val selected = runCatching { findBestLicensedImage(terms, article.title) }.getOrNull() ?: continue
            articleDao.updateArticleImage(article.id, selected.imageUrl, selected.credit, selected.license, selected.pageUrl)
            added++
        }
        added
    }

    private fun findBestLicensedImage(searchTerms: String, articleTitle: String): CommonsImage? {
        val url = HttpUrl.Builder().scheme("https").host("commons.wikimedia.org").addPathSegment("w").addPathSegment("api.php")
            .addQueryParameter("action", "query").addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", "filetype:bitmap $searchTerms").addQueryParameter("gsrnamespace", "6")
            .addQueryParameter("gsrlimit", "10").addQueryParameter("prop", "imageinfo")
            .addQueryParameter("iiprop", "url|mime|size|extmetadata").addQueryParameter("iiurlwidth", "1400")
            .addQueryParameter("iiextmetadatafilter", "LicenseShortName|Artist|Credit|LicenseUrl|UsageTerms|AttributionRequired|Copyrighted")
            .addQueryParameter("format", "json").addQueryParameter("formatversion", "2").build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "OddlyAndroid/1.0 (https://github.com/granvia536/Odfly; article image lookup)")
            .header("Accept", "application/json").build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string() ?: return null
        }
        val pages = JSONObject(body).optJSONObject("query")?.optJSONArray("pages") ?: return null
        val articleTokens = tokens(articleTitle + " " + searchTerms)
        val candidates = mutableListOf<CommonsImage>()
        for (i in 0 until pages.length()) {
            val page = pages.optJSONObject(i) ?: continue
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            if (!info.optString("mime").startsWith("image/")) continue
            if (info.optLong("width") < 500L || info.optLong("height") < 300L) continue
            val metadata = info.optJSONObject("extmetadata") ?: continue
            val licenseName = metadataValue(metadata, "LicenseShortName") ?: continue
            if (!isReusableLicense(licenseName)) continue
            if (metadataValue(metadata, "Copyrighted").equals("true", true)) continue
            val artist = metadataValue(metadata, "Artist")
            val creditLine = metadataValue(metadata, "Credit")
            val credit = artist?.takeIf { it.isNotBlank() } ?: creditLine?.takeIf { it.isNotBlank() }
            val licenseUrl = metadataValue(metadata, "LicenseUrl") ?: continue
            if (licenseName.contains("CC BY", true) && credit.isNullOrBlank()) continue
            val imageUrl = info.optString("thumburl").ifBlank { info.optString("url") }
            if (!imageUrl.startsWith("https://")) continue
            val pageTitle = page.optString("title")
            val description = metadataValue(metadata, "ImageDescription").orEmpty()
            val score = articleTokens.intersect(tokens(pageTitle + " " + description)).sumOf { if (it.length >= 7) 3 else 1 }
            if (score < 1) continue
            val pageUrl = "https://commons.wikimedia.org/wiki/" + pageTitle.removePrefix("File:").replace(" ", "_")
            candidates.add(CommonsImage(imageUrl, credit, "$licenseName — $licenseUrl", pageUrl, score))
        }
        return candidates.maxByOrNull { it.score }
    }

    private fun isReusableLicense(value: String): Boolean {
        val v = value.lowercase(Locale.ROOT)
        if (v.contains("noncommercial") || v.contains("no derivatives") || v.contains("nc") || v.contains("nd")) return false
        return v.contains("public domain") || v == "cc0" || v.contains("cc0") || v.contains("cc by-sa") || v.contains("cc by ")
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