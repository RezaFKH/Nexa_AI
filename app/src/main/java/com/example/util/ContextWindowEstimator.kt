package com.example.util

import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.LlmSkill
import kotlin.math.ceil

data class ContextUsage(
    val usedTokens: Int,
    val maxTokens: Int
) {
    val fraction: Float
        get() = if (maxTokens <= 0) 0f else (usedTokens.toFloat() / maxTokens.toFloat()).coerceIn(0f, 1f)

    val percent: Float
        get() = fraction * 100f
}

object ContextWindowEstimator {
    private const val DEFAULT_CONTEXT_WINDOW = 128_000
    internal const val IMAGE_ATTACHMENT_TOKENS = 258
    internal const val FILE_METADATA_TOKENS = 32
    internal const val MESSAGE_OVERHEAD_TOKENS = 4

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        var asciiChars = 0
        var nonAsciiChars = 0
        for (ch in text) {
            if (ch.code <= 127) asciiChars++ else nonAsciiChars++
        }
        val estimated = (asciiChars / 4.0) + (nonAsciiChars / 2.0)
        return ceil(estimated).toInt().coerceAtLeast(1)
    }

    fun takeUpToTokens(text: String, maxTokens: Int): String {
        if (text.isEmpty() || maxTokens <= 0) return ""
        if (estimateTokens(text) <= maxTokens) return text

        var units = 0.0
        val limitUnits = maxTokens.toDouble()
        var endIndex = 0
        for (i in text.indices) {
            val step = if (text[i].code <= 127) 0.25 else 0.5
            if (units + step > limitUnits) break
            units += step
            endIndex = i + 1
        }
        if (endIndex <= 0) return ""
        if (endIndex < text.length) {
            val searchStart = (endIndex - 120).coerceAtLeast(0)
            val slice = text.substring(searchStart, endIndex)
            val breakIdx = maxOf(slice.lastIndexOf('\n'), slice.lastIndexOf(' '))
            if (breakIdx > 0) {
                endIndex = searchStart + breakIdx
            }
        }
        return text.substring(0, endIndex).trimEnd()
    }

    fun estimateAttachmentsTokens(attachments: List<ChatAttachment>): Int {
        var total = 0
        for (att in attachments) {
            total += estimateSingleAttachmentTokens(att)
        }
        return total
    }

    fun estimateSingleAttachmentTokens(att: ChatAttachment): Int {
        return when {
            att.isImage -> IMAGE_ATTACHMENT_TOKENS
            !att.extractedText.isNullOrBlank() ->
                estimateTokens(att.fileName) + estimateTokens(att.extractedText) + 8
            att.pageImagesBase64.isNotEmpty() ->
                estimateTokens(att.fileName) + (att.pageImagesBase64.size * IMAGE_ATTACHMENT_TOKENS) + 8
            else -> estimateTokens(att.fileName) + FILE_METADATA_TOKENS
        }
    }

    fun calculateMessagesTokens(messages: List<ChatMessage>): Int {
        var used = 0
        for (msg in messages) {
            if (msg.errorMessage != null) continue
            used += MESSAGE_OVERHEAD_TOKENS
            used += estimateTokens(msg.content)
            used += estimateAttachmentsTokens(msg.attachments)
        }
        return used
    }

    fun calculateUsage(
        messages: List<ChatMessage>,
        draftText: String,
        pendingAttachments: List<ChatAttachment>,
        activeSkill: LlmSkill?,
        modelContextWindow: Int?
    ): ContextUsage {
        return calculateUsageFromPersisted(
            persistedTokens = calculateMessagesTokens(messages),
            streamingMessage = null,
            draftText = draftText,
            pendingAttachments = pendingAttachments,
            activeSkill = activeSkill,
            modelContextWindow = modelContextWindow
        )
    }

    fun calculateUsageFromPersisted(
        persistedTokens: Int,
        streamingMessage: ChatMessage?,
        draftText: String,
        pendingAttachments: List<ChatAttachment>,
        activeSkill: LlmSkill?,
        modelContextWindow: Int?
    ): ContextUsage {
        val maxTokens = (modelContextWindow ?: DEFAULT_CONTEXT_WINDOW).coerceAtLeast(1)
        var used = persistedTokens

        if (streamingMessage != null && streamingMessage.errorMessage == null) {
            used += MESSAGE_OVERHEAD_TOKENS
            used += estimateTokens(streamingMessage.content)
            used += estimateAttachmentsTokens(streamingMessage.attachments)
        }

        if (draftText.isNotBlank()) {
            used += estimateTokens(draftText)
        }
        if (pendingAttachments.isNotEmpty()) {
            used += estimateAttachmentsTokens(pendingAttachments)
        }
        if (activeSkill != null) {
            used += estimateTokens(activeSkill.systemInstructions) + MESSAGE_OVERHEAD_TOKENS
        }

        return ContextUsage(usedTokens = used, maxTokens = maxTokens)
    }

    fun formatTokenCount(tokens: Int): String {
        return when {
            tokens >= 1_000_000 -> {
                val m = tokens / 1_000_000.0
                if (tokens % 1_000_000 == 0) "${tokens / 1_000_000}M" else String.format(java.util.Locale.US, "%.1fM", m)
            }
            tokens >= 10_000 -> "${tokens / 1_000}K"
            tokens >= 1_000 -> String.format(java.util.Locale.US, "%,d", tokens)
            else -> tokens.toString()
        }
    }
}
