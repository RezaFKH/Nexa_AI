package com.example

import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.LlmSkill
import com.example.data.model.MessageRole
import com.example.data.model.ProviderType
import com.example.data.remote.AcademicResearchClient
import com.example.data.remote.AcademicSource
import com.example.data.remote.DiscoveredModel
import com.example.data.remote.LlmGateway
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.SettingsUiState
import com.example.util.AttachmentHelper
import com.example.util.ContextWindowEstimator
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

    @Test
    fun `context window estimator tracks message, draft, attachment, and model capacity`() {
        val messages = listOf(
            ChatMessage(
                id = "m1",
                conversationId = "c1",
                role = MessageRole.USER,
                content = "Hello world!", // 12 ASCII chars -> 3 tokens + 4 overhead = 7
                attachments = listOf(
                    ChatAttachment(
                        id = "a1",
                        fileName = "photo.png",
                        mimeType = "image/png",
                        isImage = true
                    )
                )
            ),
            ChatMessage(
                id = "m2",
                conversationId = "c1",
                role = MessageRole.ASSISTANT,
                content = "سلام دنیا", // non-ASCII + space
                errorMessage = null
            ),
            ChatMessage(
                id = "m3",
                conversationId = "c1",
                role = MessageRole.ASSISTANT,
                content = "Ignored error text",
                errorMessage = "Network error"
            )
        )

        val smallWindowUsage = ContextWindowEstimator.calculateUsage(
            messages = messages,
            draftText = "Draft message",
            pendingAttachments = emptyList(),
            activeSkill = LlmSkill(
                id = "s1",
                commandName = "review",
                title = "Review",
                description = "",
                systemInstructions = "Review code carefully."
            ),
            modelContextWindow = 500
        )

        assertTrue(smallWindowUsage.usedTokens > 265)
        assertEquals(500, smallWindowUsage.maxTokens)
        assertTrue(smallWindowUsage.fraction in 0.5f..1.0f)

        val largeWindowUsage = ContextWindowEstimator.calculateUsage(
            messages = messages,
            draftText = "",
            pendingAttachments = emptyList(),
            activeSkill = null,
            modelContextWindow = 1_048_576
        )
        assertTrue(largeWindowUsage.fraction < smallWindowUsage.fraction)
        assertEquals("1.0M", ContextWindowEstimator.formatTokenCount(1_048_576))
        assertEquals("128K", ContextWindowEstimator.formatTokenCount(128_000))
    }

    @Test
    fun `academic research client parses arXiv atom and Google Scholar html cleanly`() {
        val client = AcademicResearchClient(OkHttpClient())

        val arxivXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>http://arxiv.org/abs/1706.03762v7</id>
                <published>2017-06-12T17:57:34Z</published>
                <title>Attention Is All You Need</title>
                <summary>We propose a new simple network architecture, the Transformer.</summary>
                <author><name>Ashish Vaswani</name></author>
                <author><name>Noam Shazeer</name></author>
              </entry>
            </feed>
        """.trimIndent()

        val arxivPapers = client.parseArxivAtom(arxivXml)
        assertEquals(1, arxivPapers.size)
        assertEquals(AcademicSource.ARXIV, arxivPapers[0].source)
        assertEquals("Attention Is All You Need", arxivPapers[0].title)
        assertEquals("https://arxiv.org/abs/1706.03762v7", arxivPapers[0].url)
        assertTrue(arxivPapers[0].authors.contains("Ashish Vaswani"))

        val scholarHtml = """
            <div class="gs_r gs_or gs_scl"><div class="gs_ri">
              <h3 class="gs_rt"><a href="https://proceedings.neurips.cc/paper/2017">Attention is all you need</a></h3>
              <div class="gs_a">A Vaswani, N Shazeer - Advances in neural information processing, 2017</div>
              <div class="gs_rs">The dominant sequence transduction models are based on complex recurrent networks.</div>
            <div class="gs_fl gs_flb"></div></div></div>
        """.trimIndent()

        val scholarPapers = client.parseGoogleScholarHtml(scholarHtml)
        assertEquals(1, scholarPapers.size)
        assertEquals(AcademicSource.GOOGLE_SCHOLAR, scholarPapers[0].source)
        assertEquals("2017", scholarPapers[0].yearOrDate)
        assertEquals("https://proceedings.neurips.cc/paper/2017", scholarPapers[0].url)

        val promptBlock = client.buildPromptBlock("transformer attention", arxivPapers + scholarPapers)
        assertTrue(promptBlock.contains("[arXiv] Attention Is All You Need"))
        assertTrue(promptBlock.contains("[Google Scholar] Attention is all you need"))
    }
}
