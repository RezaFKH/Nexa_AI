package com.example.data.remote

import com.example.data.model.GroundingSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

data class WebSearchContext(
    val query: String,
    val results: List<WebSearchResult>,
    val groundingSources: List<GroundingSource>,
    val promptBlock: String
)

class WebSearchClient(okHttpClient: OkHttpClient) {
    private val searchClient: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    suspend fun search(rawQuery: String): WebSearchContext = withContext(Dispatchers.IO) {
        val query = cleanQuery(rawQuery)
        if (query.isBlank()) {
            return@withContext WebSearchContext("", emptyList(), emptyList(), "")
        }

        coroutineScope {
            val ddgDeferred = async { runCatching { fetchDuckDuckGoHtml(query) }.getOrDefault(emptyList()) }
            val wikiDeferred = async { runCatching { fetchWikipedia(query) }.getOrDefault(emptyList()) }

            val ddg = ddgDeferred.await()
            val wiki = wikiDeferred.await()
            val combined = (ddg + wiki)
                .distinctBy { it.url.trimEnd('/').lowercase() }
                .take(6)

            val sources = combined.map {
                GroundingSource(title = it.title.take(100), url = it.url)
            }

            WebSearchContext(
                query = query,
                results = combined,
                groundingSources = sources,
                promptBlock = buildPromptBlock(query, combined)
            )
        }
    }

    private fun fetchDuckDuckGoHtml(query: String): List<WebSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .addHeader(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .addHeader("Accept", "text/html,application/xhtml+xml")
            .get()
            .build()
        searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val html = resp.body?.string().orEmpty()
            return parseDuckDuckGoHtml(html)
        }
    }

    fun parseDuckDuckGoHtml(html: String): List<WebSearchResult> {
        if (html.isBlank()) return emptyList()
        val linkRegex = Regex(
            """<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetRegex = Regex(
            """class="result__snippet"[^>]*>(.*?)</(?:a|div|span)>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).toList()
        val results = mutableListOf<WebSearchResult>()
        for (i in links.indices) {
            if (results.size >= 5) break
            val rawHref = links[i].groupValues[1]
            val url = unwrapDuckDuckGoUrl(rawHref)
            val title = stripHtml(links[i].groupValues[2])
            if (title.isBlank() || !url.startsWith("http")) continue
            val snippet = snippets.getOrNull(i)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            results += WebSearchResult(title = title, url = url, snippet = snippet.take(360))
        }
        return results
    }

    private fun fetchWikipedia(query: String): List<WebSearchResult> {
        val hasPersian = query.any { it in '\u0600'..'\u06FF' }
        val host = if (hasPersian) "fa.wikipedia.org" else "en.wikipedia.org"
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://$host/w/api.php?action=opensearch&search=$encoded&limit=3&namespace=0&format=json"
        val req = Request.Builder()
            .url(url)
            .addHeader("User-Agent", "NexaAI/1.0")
            .get()
            .build()
        searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            val root = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
            if (root.length() < 4) return emptyList()
            val titles = root.optJSONArray(1) ?: return emptyList()
            val descs = root.optJSONArray(2)
            val urls = root.optJSONArray(3) ?: return emptyList()
            val results = mutableListOf<WebSearchResult>()
            for (i in 0 until minOf(titles.length(), urls.length())) {
                val title = titles.optString(i).trim()
                val link = urls.optString(i).trim()
                val desc = descs?.optString(i).orEmpty().trim()
                if (title.isNotBlank() && link.startsWith("http")) {
                    results += WebSearchResult(title = title, url = link, snippet = desc)
                }
            }
            return results
        }
    }

    private fun unwrapDuckDuckGoUrl(raw: String): String {
        val decodedHref = raw.replace("&amp;", "&").trim()
        val uddgMatch = Regex("""[?&]uddg=([^&]+)""").find(decodedHref)
        if (uddgMatch != null) {
            return runCatching { URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8") }
                .getOrDefault(decodedHref)
        }
        return when {
            decodedHref.startsWith("//") -> "https:$decodedHref"
            else -> decodedHref
        }
    }

    private fun buildPromptBlock(query: String, results: List<WebSearchResult>): String {
        if (results.isEmpty()) return ""
        val sb = StringBuilder()
        sb.appendLine("[Live Web Search Results]")
        sb.appendLine("Query: \"$query\"")
        sb.appendLine("Use these up-to-date web search results when answering and reference relevant sources accurately:")
        results.forEachIndexed { idx, r ->
            sb.appendLine()
            sb.appendLine("${idx + 1}. ${r.title}")
            sb.appendLine("   URL: ${r.url}")
            if (r.snippet.isNotBlank()) {
                sb.appendLine("   Excerpt: ${r.snippet}")
            }
        }
        return sb.toString().trim()
    }

    private fun cleanQuery(raw: String): String {
        val cleaned = raw
            .replace(Regex("""^/\S+\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (cleaned.length <= 180) cleaned else cleaned.take(180).substringBeforeLast(' ').ifBlank { cleaned.take(180) }
    }

    private fun stripHtml(raw: String): String =
        raw.replace(Regex("""<[^>]+>"""), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
