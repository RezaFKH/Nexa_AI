package com.example.data.backup

import com.example.data.model.ChatAttachment
import com.example.data.model.GroundingSource
import com.squareup.moshi.Moshi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NexaConversationBackup(
    val format: String = BACKUP_FORMAT_ID,
    val version: Int = BACKUP_FORMAT_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val conversations: List<BackupConversationEntry> = emptyList()
) {
    companion object {
        const val BACKUP_FORMAT_ID = "nexaai-conversations"
        const val BACKUP_FORMAT_VERSION = 1
    }
}

data class BackupConversationEntry(
    val conversation: BackupConversationMetadata,
    val messages: List<BackupMessageEntry> = emptyList()
)

data class BackupConversationMetadata(
    val id: String,
    val title: String,
    val providerId: String? = null,
    val modelId: String? = null,
    val thinkModeEnabled: Boolean = false,
    val isPinned: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val previewText: String = ""
)

data class BackupMessageEntry(
    val id: String,
    val role: String,
    val content: String = "",
    val thinkingContent: String = "",
    val modelId: String = "",
    val providerName: String = "",
    val skillCommand: String = "",
    val attachments: List<ChatAttachment> = emptyList(),
    val groundingSources: List<GroundingSource> = emptyList(),
    val errorMessage: String? = null,
    val createdAt: Long = 0L
)

enum class RestoreConflictMode {
    OVERWRITE_EXISTING,
    KEEP_AS_COPY,
    SKIP_EXISTING
}

data class ParsedBackupPreview(
    val backup: NexaConversationBackup,
    val existingConversationIds: Set<String>
)

data class RestoreSummary(
    val restoredCount: Int,
    val skippedCount: Int,
    val messageCount: Int
)

class ConversationBackupManager(moshi: Moshi) {
    private val adapter = moshi.adapter(NexaConversationBackup::class.java)
        .indent("  ")

    fun encodeBackup(backup: NexaConversationBackup): String =
        adapter.toJson(backup)

    fun decodeBackup(rawJson: String): Result<NexaConversationBackup> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("The selected file is empty."))
        }
        return runCatching {
            val parsed = adapter.lenient().fromJson(trimmed)
                ?: throw IllegalArgumentException("Could not parse backup JSON.")
            if (parsed.format.isNotBlank() && parsed.format != NexaConversationBackup.BACKUP_FORMAT_ID) {
                throw IllegalArgumentException("Unsupported backup format: ${parsed.format}")
            }
            val validEntries = parsed.conversations.filter { entry ->
                entry.conversation.id.isNotBlank()
            }
            if (validEntries.isEmpty()) {
                throw IllegalArgumentException("This backup file contains no conversations.")
            }
            parsed.copy(conversations = validEntries)
        }
    }

    fun suggestedFileName(
        selectedCount: Int,
        singleTitle: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(nowMillis))
        if (selectedCount == 1 && !singleTitle.isNullOrBlank()) {
            val clean = singleTitle
                .trim()
                .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
                .trim('_')
                .take(28)
            if (clean.isNotBlank()) {
                return "nexaai_${clean}_$stamp.json"
            }
        }
        return "nexaai_backup_${selectedCount}chats_$stamp.json"
    }
}
