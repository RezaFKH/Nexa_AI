package com.example.data.model

import androidx.compose.ui.graphics.Color

enum class ProviderType(
    val displayName: String,
    val defaultBaseUrl: String,
    val keyHint: String,
    val badgeColor: Color
) {
    GEMINI(
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        keyHint = "AIzaSy...",
        badgeColor = Color(0xFF4285F4)
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com",
        keyHint = "sk-proj-...",
        badgeColor = Color(0xFF10A37F)
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com",
        keyHint = "sk-ant-...",
        badgeColor = Color(0xFFD97757)
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api",
        keyHint = "sk-or-v1-...",
        badgeColor = Color(0xFF7C6BFF)
    ),
    GROQ(
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai",
        keyHint = "gsk_...",
        badgeColor = Color(0xFFF55036)
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        keyHint = "sk-...",
        badgeColor = Color(0xFF4D6BFE)
    ),
    CUSTOM(
        displayName = "Custom OpenAI API",
        defaultBaseUrl = "https://api.example.com",
        keyHint = "Bearer API key",
        badgeColor = Color(0xFF5CE1E6)
    );

    companion object {
        fun fromString(value: String?): ProviderType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CUSTOM
    }
}
