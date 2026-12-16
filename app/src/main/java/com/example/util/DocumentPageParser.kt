package com.example.util

import com.example.data.model.ChatAttachment
import java.util.Locale
import kotlin.math.max

data class DocumentChunk(
    val pageNumber: Int,
    val chunkIndexInPage: Int,
    val totalChunksInPage: Int,
    val globalChunkIndex: Int,
    val text: String,
    val estimatedTokens: Int,
    val charCount: Int
)

data class DocumentPage(
    val pageNumber: Int,
    val totalPages: Int,
    val text: String,
    val imageBase64: String? = null,
    val chunks: List<DocumentChunk>,
    val estimatedTokens: Int
)

data class ParsedDocument(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isPdf: Boolean,
    val pages: List<DocumentPage>,
    val allChunks: List<DocumentChunk>,
    val totalPages: Int,
    val totalChunks: Int,
    val totalEstimatedTokens: Int,
    val hasEmbeddedImages: Boolean
)

data class PageSearchHit(
    val pageNumber: Int,
    val matchCount: Int,
    val previewSnippet: String
)

object DocumentPageParser {

    private val PAGE_HEADER_REGEX = Regex(
        pattern = """^\[Page\s+(\d+)\s*/\s*(\d+)]\s*$""",
        options = setOf(RegexOption.MULTILINE)
    )

    private val FIRST_PAGE_HEADER_REGEX = Regex("""\[Page\s+(\d+)\s*/\s*(\d+)]""")

    /**
     * Lightweight O(1) lookup for attachment chips so scrolling doesn't parse full chunks.
     */
    fun extractPageCountHint(attachment: ChatAttachment): Int? {
        val text = attachment.extractedText
        if (!text.isNullOrBlank()) {
            val match = FIRST_PAGE_HEADER_REGEX.find(text.take(512)) ?: FIRST_PAGE_HEADER_REGEX.find(text)
            val total = match?.groupValues?.getOrNull(2)?.toIntOrNull()
            if (total != null && total > 0) return total
        }
        if (attachment.pageImagesBase64.isNotEmpty()) {
            return attachment.pageImagesBase64.size
        }
        return null
    }

    fun isPdfAttachment(attachment: ChatAttachment): Boolean {
        return attachment.mimeType.equals("application/pdf", ignoreCase = true) ||
            attachment.fileName.lowercase(Locale.ROOT).endsWith(".pdf")
    }

    fun parse(
        attachment: ChatAttachment,
        chunkSizeChars: Int = 1600,
        virtualPageChars: Int = 2600
    ): ParsedDocument {
        val isPdf = isPdfAttachment(attachment)
        val rawText = attachment.extractedText.orEmpty()
        val images = attachment.pageImagesBase64
        val matches = if (rawText.isNotBlank()) PAGE_HEADER_REGEX.findAll(rawText).toList() else emptyList()

        val rawPagesText: Map<Int, String>
        val totalPages: Int

        if (matches.isNotEmpty()) {
            val map = LinkedHashMap<Int, String>()
            var maxDeclaredTotal = images.size
            var maxSeenPage = 1

            for (i in matches.indices) {
                val match = matches[i]
                val pageNum = match.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: (i + 1)
                val declaredTotal = match.groupValues[2].toIntOrNull()?.coerceAtLeast(pageNum) ?: pageNum
                maxSeenPage = max(maxSeenPage, pageNum)
                maxDeclaredTotal = max(maxDeclaredTotal, declaredTotal)

                val bodyStart = match.range.last + 1
                val bodyEnd = if (i + 1 < matches.size) matches[i + 1].range.first else rawText.length
                val pageBody = if (bodyStart < bodyEnd) {
                    rawText.substring(bodyStart, bodyEnd).trim()
                } else {
                    ""
                }
                val existing = map[pageNum]
                map[pageNum] = if (existing.isNullOrBlank()) pageBody else "$existing\n\n$pageBody"
            }

            totalPages = max(maxDeclaredTotal, maxSeenPage)
            rawPagesText = map
        } else if (images.isNotEmpty() && rawText.isBlank()) {
            totalPages = images.size
            rawPagesText = emptyMap()
        } else if (rawText.isNotBlank()) {
            val segments = splitTextRespectingBoundaries(rawText.trim(), virtualPageChars.coerceAtLeast(400))
            totalPages = segments.size.coerceAtLeast(1)
            rawPagesText = segments.mapIndexed { idx, text -> (idx + 1) to text }.toMap()
        } else {
            totalPages = 1
            rawPagesText = emptyMap()
        }

        val pages = ArrayList<DocumentPage>(totalPages)
        val allChunks = ArrayList<DocumentChunk>()
        var globalChunkCounter = 0

        for (pageNumber in 1..totalPages) {
            val pageText = rawPagesText[pageNumber].orEmpty()
            val pageImg = images.getOrNull(pageNumber - 1)
            val chunkTexts = if (pageText.isBlank()) {
                emptyList()
            } else {
                splitTextRespectingBoundaries(pageText, chunkSizeChars.coerceAtLeast(300))
            }
            val totalPageChunks = chunkTexts.size
            val pageChunks = chunkTexts.mapIndexed { idx, chunkStr ->
                globalChunkCounter += 1
                DocumentChunk(
                    pageNumber = pageNumber,
                    chunkIndexInPage = idx + 1,
                    totalChunksInPage = totalPageChunks,
                    globalChunkIndex = globalChunkCounter,
                    text = chunkStr,
                    estimatedTokens = ContextWindowEstimator.estimateTokens(chunkStr),
                    charCount = chunkStr.length
                )
            }
            allChunks.addAll(pageChunks)

            val pageTokens = if (pageImg != null) {
                ContextWindowEstimator.estimateTokens(pageText) + 258
            } else {
                ContextWindowEstimator.estimateTokens(pageText)
            }
            pages += DocumentPage(
                pageNumber = pageNumber,
                totalPages = totalPages,
                text = pageText,
                imageBase64 = pageImg,
                chunks = pageChunks,
                estimatedTokens = pageTokens
            )
        }

        val totalEstimatedTokens = pages.sumOf { it.estimatedTokens }

        return ParsedDocument(
            fileName = attachment.fileName,
            mimeType = attachment.mimeType,
            sizeBytes = attachment.sizeBytes,
            isPdf = isPdf,
            pages = pages,
            allChunks = allChunks,
            totalPages = pages.size,
            totalChunks = allChunks.size,
            totalEstimatedTokens = totalEstimatedTokens,
            hasEmbeddedImages = images.isNotEmpty()
        )
    }

    fun searchPages(parsed: ParsedDocument, query: String): List<PageSearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()

        val hits = mutableListOf<PageSearchHit>()
        parsed.pages.forEach { page ->
            if (page.text.isBlank()) return@forEach
            var count = 0
            var firstMatchIdx = -1
            var searchStart = 0
            while (searchStart < page.text.length) {
                val foundIdx = page.text.indexOf(needle, startIndex = searchStart, ignoreCase = true)
                if (foundIdx < 0) break
                if (firstMatchIdx < 0) firstMatchIdx = foundIdx
                count += 1
                searchStart = foundIdx + needle.length.coerceAtLeast(1)
            }
            if (count > 0 && firstMatchIdx >= 0) {
                val snippetStart = (firstMatchIdx - 40).coerceAtLeast(0)
                val snippetEnd = (firstMatchIdx + needle.length + 70).coerceAtMost(page.text.length)
                val rawSnippet = page.text.substring(snippetStart, snippetEnd)
                    .replace('\n', ' ')
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val prefix = if (snippetStart > 0) "…" else ""
                val suffix = if (snippetEnd < page.text.length) "…" else ""
                hits += PageSearchHit(
                    pageNumber = page.pageNumber,
                    matchCount = count,
                    previewSnippet = "$prefix$rawSnippet$suffix"
                )
            }
        }
        return hits
    }

    internal fun splitTextRespectingBoundaries(text: String, maxChars: Int): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChars) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        var start = 0
        val minPreferredBreak = (maxChars * 0.45f).toInt()

        while (start < cleaned.length) {
            val remaining = cleaned.length - start
            if (remaining <= maxChars) {
                val tail = cleaned.substring(start).trim()
                if (tail.isNotEmpty()) chunks += tail
                break
            }

            val hardEnd = (start + maxChars).coerceAtMost(cleaned.length)
            var splitIdx = -1

            // 1. Prefer paragraph break
            val paragraphBreak = cleaned.lastIndexOf("\n\n", startIndex = hardEnd)
            if (paragraphBreak - start >= minPreferredBreak) {
                splitIdx = paragraphBreak + 2
            }

            // 2. Fall back to newline
            if (splitIdx < 0) {
                val lineBreak = cleaned.lastIndexOf('\n', startIndex = hardEnd)
                if (lineBreak - start >= minPreferredBreak) {
                    splitIdx = lineBreak + 1
                }
            }

            // 3. Fall back to sentence / whitespace boundary
            if (splitIdx < 0) {
                val spaceBreak = cleaned.lastIndexOf(' ', startIndex = hardEnd)
                if (spaceBreak - start >= minPreferredBreak) {
                    splitIdx = spaceBreak + 1
                }
            }

            if (splitIdx <= start) {
                splitIdx = hardEnd
            }

            val part = cleaned.substring(start, splitIdx).trim()
            if (part.isNotEmpty()) {
                chunks += part
            }
            start = splitIdx
            while (start < cleaned.length && cleaned[start].isWhitespace()) {
                start += 1
            }
        }

        return chunks
    }
}
