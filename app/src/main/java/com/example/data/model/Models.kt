package com.example.data.model

import com.squareup.moshi.JsonClass

data class AiProvider(
    val id: String,
    val name: String,
    val providerType: ProviderType,
    val baseUrl: String,
    val apiKey: String,
    val apiKeyHint: String,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class AiModel(
    val id: String,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val supportsThinking: Boolean,
    val supportsVision: Boolean,
    val supportsFiles: Boolean,
    val supportsSearchGrounding: Boolean = false,
    val contextWindow: Int = 128000
)

data class ProviderWithModels(
    val provider: AiProvider,
    val models: List<AiModel>
)

@JsonClass(generateAdapter = true)
data class ChatAttachment(
    val id: String,
    val uriString: String = "",
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val isImage: Boolean = false,
    val extractedText: String? = null,
    val base64Data: String? = null,
    val pageImagesBase64: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class GroundingSource(
    val title: String,
    val url: String
)

data class ChatConversation(
    val id: String,
    val title: String,
    val providerId: String?,
    val modelId: String?,
    val thinkModeEnabled: Boolean,
    val isPinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val previewText: String = ""
)

enum class MessageRole {
    USER, ASSISTANT
}

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val content: String,
    val thinkingContent: String = "",
    val modelId: String = "",
    val providerName: String = "",
    val skillCommand: String = "",
    val attachments: List<ChatAttachment> = emptyList(),
    val groundingSources: List<GroundingSource> = emptyList(),
    val isStreaming: Boolean = false,
    val isThinkingStreaming: Boolean = false,
    val isResearchSearching: Boolean = false,
    val isWebSearching: Boolean = false,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class LlmSkill(
    val id: String,
    val commandName: String,
    val title: String,
    val description: String,
    val systemInstructions: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class BackendConfig(
    val enabled: Boolean = false,
    val baseUrl: String = "http://10.0.2.2:3000",
    val isHealthy: Boolean? = null,
    val statusMessage: String = "Direct On-Device Mode"
)
