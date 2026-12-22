package com.example.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.data.model.ChatMessage

data class InChatSearchMatch(
    val messageId: String,
    val messageIndex: Int,
    val matchedInContent: Boolean,
    val matchedInThinking: Boolean,
    val matchedInAttachmentName: Boolean,
    val occurrenceCount: Int
)

object InChatSearchHelper {

    fun findMatches(
        messages: List<ChatMessage>,
        rawQuery: String
    ): List<InChatSearchMatch> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()

        val matches = mutableListOf<InChatSearchMatch>()
        messages.forEachIndexed { index, message ->
            val contentHits = countOccurrences(message.content, query)
            val thinkingHits = countOccurrences(message.thinkingContent, query)
            val attachmentHits = message.attachments.sumOf { countOccurrences(it.fileName, query) }
            val totalHits = contentHits + thinkingHits + attachmentHits
            if (totalHits > 0) {
                matches += InChatSearchMatch(
                    messageId = message.id,
                    messageIndex = index,
                    matchedInContent = contentHits > 0,
                    matchedInThinking = thinkingHits > 0,
                    matchedInAttachmentName = attachmentHits > 0,
                    occurrenceCount = totalHits
                )
            }
        }
        return matches
    }

    fun countOccurrences(text: String, query: String): Int {
        if (text.isEmpty() || query.isEmpty()) return 0
        var count = 0
        var startIndex = 0
        while (startIndex <= text.length - query.length) {
            val idx = text.indexOf(query, startIndex, ignoreCase = true)
            if (idx < 0) break
            count++
            startIndex = idx + query.length.coerceAtLeast(1)
        }
        return count
    }

    fun wrapMatchIndex(currentIndex: Int, delta: Int, total: Int): Int {
        if (total <= 0) return -1
        val base = if (currentIndex in 0 until total) currentIndex else 0
        val mod = (base + delta) % total
        return if (mod < 0) mod + total else mod
    }

    /**
     * Overlays highlight [SpanStyle]s onto an existing [AnnotatedString] while preserving
     * all inline styles, links, math formatting, and bidi runs.
     */
    fun highlightAnnotatedString(
        source: AnnotatedString,
        rawQuery: String,
        highlightBg: Color,
        highlightFg: Color
    ): AnnotatedString {
        val query = rawQuery.trim()
        if (query.isEmpty() || source.text.isEmpty()) return source

        val rawText = source.text
        val firstHit = rawText.indexOf(query, ignoreCase = true)
        if (firstHit < 0) return source

        val builder = AnnotatedString.Builder(source)
        val style = SpanStyle(
            background = highlightBg,
            color = highlightFg,
            fontWeight = FontWeight.SemiBold
        )
        var startIndex = firstHit
        while (startIndex <= rawText.length - query.length) {
            val idx = rawText.indexOf(query, startIndex, ignoreCase = true)
            if (idx < 0) break
            builder.addStyle(style, idx, idx + query.length)
            startIndex = idx + query.length.coerceAtLeast(1)
        }
        return builder.toAnnotatedString()
    }
}
