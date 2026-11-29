package com.example.data.remote

import com.example.data.model.GroundingSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

enum class AcademicSource(val displayLabel: String) {
    ARXIV("arXiv"),
    GOOGLE_SCHOLAR("Google Scholar")
}

data class ResearchPaper(
    val title: String,
    val authors: String,
    val yearOrDate: String,
    val summary: String,
    val url: String,
    val source: AcademicSource
)

data class ResearchContext(
    val query: String,
    val papers: List<ResearchPaper>,
    val groundingSources: List<GroundingSource>,
    val promptBlock: String
)

class AcademicResearchClient(okHttpClient: OkHttpClient) {
    private val researchClient: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(9, TimeUnit.SECONDS)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun search(rawQuery: String): ResearchContext = withContext(Dispatchers.IO) {
        val query = buildSearchQuery(rawQuery)
        if (query.isBlank()) {
            return@withContext ResearchContext(
                query = "",
                papers = emptyList(),
                groundingSources = emptyList(),
                promptBlock = ""
            )
        }

        coroutineScope {
            val arxivDeferred = async { runCatching { fetchArxiv(query) }.getOrDefault(emptyList()) }
            val scholarDeferred = async { runCatching { fetchGoogleScholarOrFallback(query) }.getOrDefault(emptyList()) }

            val arxivPapers = arxivDeferred.await()
            val scholarPapers = scholarDeferred.await()
            val combined = (arxivPapers + scholarPapers)
                .distinctBy { it.url.ifBlank { it.title.lowercase() } }

            val sources = combined.map { paper ->
                GroundingSource(
                    title = "[${paper.source.displayLabel}] ${paper.title}".take(110),
                    url = paper.url
                )
            }.toMutableList()

            if (scholarPapers.none { it.url.contains("scholar.google.com") }) {
                val scholarSearchUrl = "https://scholar.google.com/scholar?q=${URLEncoder.encode(query, "UTF-8")}&hl=en"
                sources += GroundingSource(
                    title = "Google Scholar: ${query.take(48)}",
                    url = scholarSearchUrl
                )
            }
            if (arxivPapers.isEmpty()) {
                val arxivSearchUrl = "https://arxiv.org/search/?query=${URLEncoder.encode(query, "UTF-8")}&searchtype=all"
                sources += GroundingSource(
                    title = "arXiv Search: ${query.take(48)}",
                    url = arxivSearchUrl
                )
            }

            ResearchContext(
                query = query,
                papers = combined,
                groundingSources = sources.distinctBy { it.url },
                promptBlock = buildPromptBlock(query, combined)
            )
        }
    }

    private fun fetchArxiv(query: String, maxResults: Int = 5): List<ResearchPaper> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://export.arxiv.org/api/query?search_query=all:$encoded&start=0&max_results=$maxResults&sortBy=relevance&sortOrder=descending"
        val req = Request.Builder()
            .url(url)
            .addHeader("Accept", "application/atom+xml")
            .addHeader("User-Agent", "AetherChat-Research/1.0")
            .get()
            .build()
        researchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val xml = resp.body?.string().orEmpty()
            return parseArxivAtom(xml)
        }
    }

    private fun fetchGoogleScholarOrFallback(query: String, maxResults: Int = 5): List<ResearchPaper> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val scholarUrl = "https://scholar.google.com/scholar?q=$encoded&hl=en&as_sdt=0,5"
        val req = Request.Builder()
            .url(scholarUrl)
            .addHeader(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .addHeader("Accept", "text/html,application/xhtml+xml")
            .addHeader("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()

        val scholarHtmlResults = runCatching {
            researchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseGoogleScholarHtml(resp.body?.string().orEmpty()).take(maxResults)
            }
        }.getOrDefault(emptyList())

        if (scholarHtmlResults.isNotEmpty()) {
            return scholarHtmlResults
        }

        // OpenAlex fallback when Google Scholar blocks automated mobile requests with CAPTCHA/429
        return runCatching { fetchOpenAlexScholarFallback(query, maxResults) }.getOrDefault(emptyList())
    }

    private fun fetchOpenAlexScholarFallback(query: String, maxResults: Int): List<ResearchPaper> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://api.openalex.org/works?search=$encoded&per-page=$maxResults"
        val req = Request.Builder()
            .url(url)
            .addHeader("Accept", "application/json")
            .addHeader("User-Agent", "AetherChat-Research/1.0")
            .get()
            .build()
        researchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = JSONObject(resp.body?.string().orEmpty())
            val results = root.optJSONArray("results") ?: return emptyList()
            val papers = mutableListOf<ResearchPaper>()
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val title = obj.optString("display_name").trim()
                if (title.isBlank()) continue
                val year = obj.optInt("publication_year", 0).let { if (it > 0) it.toString() else "" }
                val primaryUrl = obj.optJSONObject("primary_location")
                    ?.optString("landing_page_url")
                    ?.takeIf { it.startsWith("http") }
                    ?: obj.optString("doi").takeIf { it.startsWith("http") }
                    ?: obj.optString("id").takeIf { it.startsWith("http") }
                    ?: continue
                val authorsList = mutableListOf<String>()
                val authorships = obj.optJSONArray("authorships")
                if (authorships != null) {
                    for (a in 0 until minOf(3, authorships.length())) {
                        val name = authorships.optJSONObject(a)
                            ?.optJSONObject("author")
                            ?.optString("display_name")
                            ?.trim()
                        if (!name.isNullOrBlank()) authorsList += name
                    }
                }
                val abstractText = reconstructOpenAlexAbstract(obj.optJSONObject("abstract_inverted_index"))
                papers += ResearchPaper(
                    title = title,
                    authors = authorsList.joinToString(", "),
                    yearOrDate = year,
                    summary = abstractText.take(420),
                    url = primaryUrl,
                    source = AcademicSource.GOOGLE_SCHOLAR
                )
            }
            return papers
        }
    }

    private fun reconstructOpenAlexAbstract(invertedIndex: JSONObject?): String {
        if (invertedIndex == null || invertedIndex.length() == 0) return ""
        val positioned = sortedMapOf<Int, String>()
        val keys = invertedIndex.keys()
        while (keys.hasNext()) {
            val word = keys.next()
            val positions = invertedIndex.optJSONArray(word) ?: continue
            for (i in 0 until positions.length()) {
                val pos = positions.optInt(i, -1)
                if (pos >= 0 && pos < 120) {
                    positioned[pos] = word
                }
            }
        }
        return positioned.values.joinToString(" ")
    }

    fun parseArxivAtom(xml: String): List<ResearchPaper> {
        if (xml.isBlank()) return emptyList()
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val entries = doc.getElementsByTagName("entry")
            val list = mutableListOf<ResearchPaper>()
            for (i in 0 until entries.length) {
                val entry = entries.item(i) as? Element ?: continue
                val title = entry.firstTagText("title").cleanWhitespace()
                if (title.isBlank()) continue
                val rawId = entry.firstTagText("id").trim()
                val link = rawId.replace("http://", "https://").ifBlank { continue }
                val summary = entry.firstTagText("summary").cleanWhitespace().take(480)
                val published = entry.firstTagText("published").trim().take(10)
                val authorNodes = entry.getElementsByTagName("author")
                val authors = mutableListOf<String>()
                for (a in 0 until minOf(4, authorNodes.length)) {
                    val authorEl = authorNodes.item(a) as? Element ?: continue
                    val name = authorEl.firstTagText("name").cleanWhitespace()
                    if (name.isNotBlank()) authors += name
                }
                list += ResearchPaper(
                    title = title,
                    authors = authors.joinToString(", "),
                    yearOrDate = published,
                    summary = summary,
                    url = link,
                    source = AcademicSource.ARXIV
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    fun parseGoogleScholarHtml(html: String): List<ResearchPaper> {
        if (html.isBlank()) return emptyList()
        val blockRegex = Regex("""<div class="gs_ri">(.*?)<div class="gs_fl""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleLinkRegex = Regex("""<h3 class="gs_rt"[^>]*>.*?<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val metaRegex = Regex("""<div class="gs_a"[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val snippetRegex = Regex("""<div class="gs_rs"[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val yearRegex = Regex("""\b(19|20)\d{2}\b""")

        val results = mutableListOf<ResearchPaper>()
        for (match in blockRegex.findAll(html)) {
            val block = match.groupValues[1]
            val titleMatch = titleLinkRegex.find(block) ?: continue
            val url = decodeHtmlEntities(titleMatch.groupValues[1]).trim()
            val title = stripHtml(titleMatch.groupValues[2])
            if (title.isBlank() || !url.startsWith("http")) continue
            val meta = metaRegex.find(block)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            val snippet = snippetRegex.find(block)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            val year = yearRegex.find(meta)?.value.orEmpty()
            results += ResearchPaper(
                title = title,
                authors = meta,
                yearOrDate = year,
                summary = snippet.take(420),
                url = url,
                source = AcademicSource.GOOGLE_SCHOLAR
            )
        }
        return results
    }

    fun buildSearchQuery(rawQuery: String): String {
        val cleaned = rawQuery
            .replace(Regex("""^/\S+\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (cleaned.length <= 180) cleaned else cleaned.take(180).substringBeforeLast(' ').ifBlank { cleaned.take(180) }
    }

    fun buildPromptBlock(query: String, papers: List<ResearchPaper>): String {
        if (papers.isEmpty()) {
            return """
                [Academic Research Mode Active: arXiv & Google Scholar]
                The user enabled Academic Research mode for query: "$query".
                No direct paper metadata was retrieved over the network; rely only on verified scientific knowledge and avoid fabricating paper citations or URLs.
            """.trimIndent()
        }
        val sb = StringBuilder()
        sb.appendLine("[Academic Research Context from arXiv & Google Scholar]")
        sb.appendLine("Search query: \"$query\"")
        sb.appendLine("Use these retrieved scholarly papers to ground your response. Cite paper titles, authors/years, and URLs accurately:")
        papers.forEachIndexed { idx, p ->
            sb.appendLine()
            sb.appendLine("${idx + 1}. [${p.source.displayLabel}] ${p.title}")
            if (p.authors.isNotBlank() || p.yearOrDate.isNotBlank()) {
                sb.appendLine("   Authors/Meta: ${listOf(p.authors, p.yearOrDate).filter { it.isNotBlank() }.joinToString(" • ")}")
            }
            sb.appendLine("   URL: ${p.url}")
            if (p.summary.isNotBlank()) {
                sb.appendLine("   Abstract/Excerpt: ${p.summary}")
            }
        }
        return sb.toString().trim()
    }

    private fun Element.firstTagText(tag: String): String {
        val nodes = getElementsByTagName(tag)
        if (nodes.length == 0) return ""
        return nodes.item(0)?.textContent.orEmpty()
    }

    private fun String.cleanWhitespace(): String =
        replace(Regex("""\s+"""), " ").trim()

    private fun stripHtml(raw: String): String =
        decodeHtmlEntities(raw.replace(Regex("""<[^>]+>"""), " ")).cleanWhitespace()

    private fun decodeHtmlEntities(text: String): String =
        text.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
}
