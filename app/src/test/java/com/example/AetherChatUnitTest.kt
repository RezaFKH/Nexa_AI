package com.example

import com.example.data.model.GroundingSource
import com.example.data.model.LlmSkill
import com.example.data.model.ProviderType
import com.example.data.remote.DiscoveredModel
import com.example.data.remote.LlmGateway
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.SettingsUiState
import com.example.util.AttachmentHelper
import com.example.util.LocaleHelper
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AetherChatUnitTest {
    @Test
    fun `gateway helpers mask keys and build models with search grounding cleanly`() {
        val gateway = LlmGateway(OkHttpClient())
        assertEquals("AIza••••9012", gateway.maskKey("AIzaSy123456789012"))
        assertTrue(gateway.inferThinking("gemini-4-hydrogen"))
        val built = gateway.buildModelsForProvider(
            "p1",
            listOf(
                DiscoveredModel(
                    modelId = "gemini-4-hydrogen",
                    displayName = "Gemini 4 Hydrogen",
                    supportsThinking = true,
                    supportsVision = true,
                    supportsFiles = true,
                    supportsSearchGrounding = true,
                    contextWindow = 1048576
                ),
                DiscoveredModel(
                    modelId = "gpt-4o",
                    displayName = "GPT-4o",
                    supportsThinking = false,
                    supportsVision = true,
                    supportsFiles = true,
                    supportsSearchGrounding = false,
                    contextWindow = 128000
                )
            )
        )
        assertEquals("p1:gemini-4-hydrogen", built[0].id)
        assertTrue(built[0].supportsThinking)
        assertTrue(built[0].supportsSearchGrounding)
        assertFalse(built[1].supportsThinking)
        assertFalse(built[1].supportsSearchGrounding)
        assertTrue(built[1].supportsVision)
        assertEquals("2.0 MB", AttachmentHelper.formatSize(2 * 1024 * 1024L))
        assertEquals(ProviderType.ANTHROPIC, ProviderType.fromString("anthropic"))
        val src = GroundingSource("Google AI", "https://ai.google.dev")
        assertEquals("Google AI", src.title)
    }

    @Test
    fun `skill command sanitization and persian locale helper work cleanly`() {
        val sanitize = { raw: String ->
            raw.trim()
                .removePrefix("/")
                .replace(Regex("\\s+"), "_")
                .replace(Regex("[^\\p{L}\\p{N}_-]"), "")
        }
        assertEquals("code_review", sanitize("/code review"))
        assertEquals("ترجمه_فارسی", sanitize("/ترجمه فارسی!"))

        val skill = LlmSkill(
            id = "s1",
            commandName = "code_review",
            title = "Code Reviewer",
            description = "Audits code",
            systemInstructions = "Review code carefully."
        )
        assertEquals("code_review", skill.commandName)
        assertEquals("fa", LocaleHelper.resolveLocale(AppLanguage.PERSIAN).language)
        assertEquals("en", LocaleHelper.resolveLocale(AppLanguage.ENGLISH).language)
        assertTrue(LocaleHelper.isPersian(AppLanguage.PERSIAN))
        assertFalse(LocaleHelper.isPersian(AppLanguage.ENGLISH))
        assertFalse(LocaleHelper.isPersian(AppLanguage.SYSTEM))
        assertEquals(ThemeMode.SYSTEM, SettingsUiState().themeMode)
    }
}
