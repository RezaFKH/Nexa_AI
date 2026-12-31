package com.example

import com.example.data.backup.BackupConversationEntry
import com.example.data.backup.BackupConversationMetadata
import com.example.data.backup.BackupMessageEntry
import com.example.data.backup.ConversationBackupManager
import com.example.data.backup.NexaConversationBackup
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
import com.example.data.remote.WebSearchClient
import com.example.ui.components.CalloutType
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.TableAlignment
import com.example.ui.components.parseInlineMarkdown
import com.example.ui.components.parseMarkdownBlocks
import com.example.ui.components.splitTableRowCells
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.SettingsUiState
import com.example.util.AttachmentHelper
import com.example.util.BidiTextHelper
import com.example.util.ContextWindowEstimator
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.example.util.DocumentPageParser
import com.example.util.InChatSearchHelper
import com.example.util.LatexMathFormatter
import com.example.util.LocaleHelper
import com.example.util.MathDisplayNode
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun `web search client parses duckduckgo results and unwraps redirects`() {
        val client = WebSearchClient(OkHttpClient())
        val html = """
            <div class="result">
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fdocs%2Fhome.html&amp;rut=1">Kotlin <b>Docs</b></a>
              <a class="result__snippet">Official Kotlin documentation and language guide.</a>
            </div>
        """.trimIndent()

        val parsed = client.parseDuckDuckGoHtml(html)
        assertEquals(1, parsed.size)
        assertEquals("Kotlin Docs", parsed[0].title)
        assertEquals("https://kotlinlang.org/docs/home.html", parsed[0].url)
        assertEquals("Official Kotlin documentation and language guide.", parsed[0].snippet)
    }

    @Test
    fun `bidi helper detects persian rtl lines and isolates embedded english runs`() {
        assertTrue(BidiTextHelper.hasPersianScript("سلام دنیا"))
        assertFalse(BidiTextHelper.hasPersianScript("Hello Kotlin"))

        // Mixed Persian line starting with English must still be RTL
        assertTrue(BidiTextHelper.isRtlLine("React یک کتابخانه است", fallbackRtl = false))
        // Pure English line inside a Persian message must be LTR
        assertFalse(BidiTextHelper.isRtlLine("npm install react-dom", fallbackRtl = true))
        // Neutral line inherits dominant direction
        assertTrue(BidiTextHelper.isRtlLine("1234", fallbackRtl = true))
        assertFalse(BidiTextHelper.isRtlLine("1234", fallbackRtl = false))

        val mixed = "مدل GPT 6 Luna و فایل build.gradle.kts آماده است."
        val isolated = BidiTextHelper.isolateLtrRuns(mixed, isRtlContext = true)
        assertTrue(isolated.contains("\u2066GPT 6 Luna\u2069"))
        assertTrue(isolated.contains("\u2066build.gradle.kts\u2069"))
        // Should not swallow trailing Persian text or spaces
        assertTrue(isolated.contains("\u2066GPT 6 Luna\u2069 و"))
    }

    @Test
    fun `conversation backup manager round-trips selected conversations and rejects invalid files`() {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val manager = ConversationBackupManager(moshi)

        val backup = NexaConversationBackup(
            exportedAt = 1_765_400_000_000L,
            conversations = listOf(
                BackupConversationEntry(
                    conversation = BackupConversationMetadata(
                        id = "conv-1",
                        title = "Architecture Review",
                        providerId = "prov-1",
                        modelId = "gemini-4-hydrogen",
                        thinkModeEnabled = true,
                        isPinned = true,
                        createdAt = 1_765_399_000_000L,
                        updatedAt = 1_765_399_500_000L,
                        previewText = "Clean MVVM overview"
                    ),
                    messages = listOf(
                        BackupMessageEntry(
                            id = "msg-1",
                            role = "USER",
                            content = "Summarize the PDF",
                            attachments = listOf(
                                ChatAttachment(
                                    id = "att-1",
                                    fileName = "spec.pdf",
                                    mimeType = "application/pdf",
                                    sizeBytes = 4096L,
                                    extractedText = "Section 1: Overview"
                                )
                            ),
                            createdAt = 1_765_399_100_000L
                        ),
                        BackupMessageEntry(
                            id = "msg-2",
                            role = "ASSISTANT",
                            content = "Here is the summary.",
                            thinkingContent = "Checking section 1.",
                            modelId = "Gemini 4 Hydrogen",
                            providerName = "Gemini",
                            groundingSources = listOf(GroundingSource("Spec", "https://example.com")),
                            createdAt = 1_765_399_200_000L
                        )
                    )
                )
            )
        )

        val json = manager.encodeBackup(backup)
        val decoded = manager.decodeBackup(json)
        assertTrue(decoded.isSuccess)
        val parsed = decoded.getOrThrow()
        assertEquals(1, parsed.conversations.size)
        assertEquals("Architecture Review", parsed.conversations[0].conversation.title)
        assertEquals(2, parsed.conversations[0].messages.size)
        assertEquals("Section 1: Overview", parsed.conversations[0].messages[0].attachments[0].extractedText)
        assertEquals("https://example.com", parsed.conversations[0].messages[1].groundingSources[0].url)

        assertTrue(manager.decodeBackup("").isFailure)
        assertTrue(manager.decodeBackup("{}").isFailure)
        assertTrue(manager.decodeBackup("""{"format":"other-app","conversations":[]}""").isFailure)

        val singleName = manager.suggestedFileName(1, "My Chat: V2!", 1_765_400_000_000L)
        assertTrue(singleName.startsWith("nexaai_My_Chat_V2_"))
        assertTrue(singleName.endsWith(".json"))

        val multiName = manager.suggestedFileName(3, null, 1_765_400_000_000L)
        assertTrue(multiName.startsWith("nexaai_backup_3chats_"))
        assertTrue(multiName.endsWith(".json"))
    }

    @Test
    fun `latex math formatter converts display formulas, inline math, fractions, and matrices readably`() {
        val sample = """\phi(x) = \big(\phi_1(x), \phi_2(x), \ldots, \phi_n(x)\big)"""
        val formatted = LatexMathFormatter.formatPlainReadableMath(sample)
        assertEquals("φ(x) = (φ1(x), φ2(x), …, φn(x))", formatted)
        assertFalse(formatted.contains("\\"))

        val nodes = LatexMathFormatter.parseDisplayNodes("""y = \frac{a + b}{c + d}""")
        assertEquals(2, nodes.size)
        assertTrue(nodes[1] is MathDisplayNode.Fraction)
        val frac = nodes[1] as MathDisplayNode.Fraction
        assertEquals("a + b", frac.numeratorLatex)
        assertEquals("c + d", frac.denominatorLatex)

        val matrixNodes = LatexMathFormatter.parseDisplayNodes("""\begin{pmatrix} 1 & 0 \\ 0 & 1 \end{pmatrix}""")
        assertEquals(1, matrixNodes.size)
        val mat = matrixNodes[0] as MathDisplayNode.Matrix
        assertEquals("(", mat.leftBracket)
        assertEquals(")", mat.rightBracket)
        assertEquals(listOf(listOf("1", "0"), listOf("0", "1")), mat.rows)

        // Currency amounts should not be treated as inline math, while real formulas should
        val currency = LatexMathFormatter.formatInlineTextWithMath("Price is $10 to $20 today.", isRtlContext = false)
        assertTrue(currency.contains("$10 to $20"))

        val rtlWithMath = LatexMathFormatter.formatInlineTextWithMath("فرمول \\(x^2 + \\alpha\\) است", isRtlContext = true)
        assertTrue(rtlWithMath.contains("\u2066x2 + α\u2069"))
    }

    @Test
    fun `markdown parser extracts display math blocks, dividers, and persian tables cleanly`() {
        val md = """
            ---
            جدول مقایسه کلی
            | ویژگی | تلگرام اصلی (Telegram) | تلگراف (Telegraph)
            :--- | :--- | :---
            مصرف باتری | بسیار کم و بهینه | متوسط رو به بالا
            | امنیت کدهای زمینه | تایید شده | دارای کدهای شخص ثالث |
            ---
            \[\phi(x) = \big(\phi_1(x), \phi_2(x), \ldots, \phi_n(x)\big)\]
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertTrue(blocks.any { it is MarkdownBlock.DividerBlock })
        val table = blocks.filterIsInstance<MarkdownBlock.TableBlock>().single()
        assertEquals(listOf("ویژگی", "تلگرام اصلی (Telegram)", "تلگراف (Telegraph)"), table.headers)
        assertEquals(listOf(TableAlignment.LEFT, TableAlignment.LEFT, TableAlignment.LEFT), table.alignments)
        assertEquals(2, table.rows.size)
        assertEquals("مصرف باتری", table.rows[0][0])
        assertEquals("دارای کدهای شخص ثالث", table.rows[1][2])

        val mathBlock = blocks.filterIsInstance<MarkdownBlock.MathBlock>().single()
        assertEquals("""\phi(x) = \big(\phi_1(x), \phi_2(x), \ldots, \phi_n(x)\big)""", mathBlock.latex)
    }

    @Test
    fun `full 46-page pdf text is preserved without 32k truncation and fitted to model maximum input`() {
        // 46 pages * ~3000 chars = ~138,000 chars (well above old 32,000 cap)
        val pageChunk = "Section overview with technical analysis and financial figures. ".repeat(48)
        val pages = (1..46).map { idx -> "PageMarker_$idx $pageChunk" }
        val extracted = AttachmentHelper.formatPdfPagesText(pages, totalPages = 46)!!

        assertTrue(extracted.length > 100_000)
        assertTrue(extracted.contains("[Page 1/46]"))
        assertTrue(extracted.contains("[Page 46/46]"))
        assertTrue(extracted.contains("PageMarker_46"))
        assertFalse(extracted.contains("[truncated]"))

        val gateway = LlmGateway(OkHttpClient())

        // With 128K or 400K context window, all 46 pages pass untouched
        val pdfAttachment = ChatAttachment(
            id = "pdf-46",
            fileName = "report_46_pages.pdf",
            mimeType = "application/pdf",
            sizeBytes = 5_700_000L,
            extractedText = extracted
        )
        val userMsg = ChatMessage(
            id = "u1",
            conversationId = "c1",
            role = MessageRole.USER,
            content = "Summarize every section of this 46-page PDF.",
            attachments = listOf(pdfAttachment)
        )
        val fullPayload = gateway.fitToModelInputBudget(
            maxInputTokens = 128_000,
            systemPrompt = "Be thorough.",
            history = listOf(userMsg),
            latestAttachments = listOf(pdfAttachment)
        )
        assertEquals(1, fullPayload.messages.size)
        val sentText = fullPayload.messages[0].attachments[0].extractedText!!
        assertEquals(extracted, sentText)
        assertTrue(sentText.contains("PageMarker_46"))

        // When document genuinely exceeds a smaller model's max input (e.g., 4,000 tokens), it fits cleanly to the limit
        val olderMsg = ChatMessage(
            id = "u0",
            conversationId = "c1",
            role = MessageRole.USER,
            content = "Earlier long message context that should be dropped when budget overflows. ".repeat(12)
        )
        val fittedSmall = gateway.fitToModelInputBudget(
            maxInputTokens = 4_000,
            systemPrompt = "Be thorough.",
            history = listOf(olderMsg, userMsg),
            latestAttachments = listOf(pdfAttachment)
        )
        // Older message dropped first to maximize room for the attached file
        assertEquals(1, fittedSmall.messages.size)
        val trimmedText = fittedSmall.messages[0].attachments[0].extractedText!!
        assertTrue(trimmedText.contains("Input fitted to model maximum of 4000 tokens"))
        assertTrue(ContextWindowEstimator.estimateTokens(trimmedText) <= 4_000)

        // Mixed Persian/ASCII prefix cutting stays within token budget
        val mixedSample = "سلام دنیا این یک متن آزمایشی طولانی است. ".repeat(200)
        val capped = ContextWindowEstimator.takeUpToTokens(mixedSample, 120)
        assertTrue(ContextWindowEstimator.estimateTokens(capped) <= 120)
        assertTrue(capped.isNotEmpty())
    }

    @Test
    fun `document page parser paginates 46-page pdf, preserves empty pages, chunks text, and searches`() {
        val longFirstPage = List(5) { idx ->
            "Paragraph $idx explains model context window scaling and architectural choices in detail. ".repeat(10)
        }.joinToString("\n\n")

        val pages = (1..46).map { pageNum ->
            when (pageNum) {
                1 -> longFirstPage
                5 -> "" // scanned or blank page 5 omitted in formatted text
                46 -> "Conclusion: NexaAI reads every single page including page 46."
                else -> "Standard technical body for page $pageNum."
            }
        }
        val formatted = AttachmentHelper.formatPdfPagesText(pages, totalPages = 46)!!
        val pdfAttachment = ChatAttachment(
            id = "pdf-inspect-46",
            fileName = "architecture_46.pdf",
            mimeType = "application/pdf",
            sizeBytes = 5_700_000L,
            extractedText = formatted
        )

        assertEquals(46, DocumentPageParser.extractPageCountHint(pdfAttachment))

        val parsed = DocumentPageParser.parse(pdfAttachment, chunkSizeChars = 1200)
        assertTrue(parsed.isPdf)
        assertEquals(46, parsed.totalPages)
        assertTrue(parsed.pages[0].chunks.size >= 2)
        assertEquals("", parsed.pages[4].text) // page 5 preserved as empty
        assertTrue(parsed.pages[4].chunks.isEmpty())
        assertTrue(parsed.pages[45].text.contains("page 46"))
        assertEquals(parsed.allChunks.size, parsed.totalChunks)
        assertTrue(parsed.totalEstimatedTokens > 0)

        val hits = DocumentPageParser.searchPages(parsed, "NexaAI")
        assertEquals(1, hits.size)
        assertEquals(46, hits[0].pageNumber)
        assertEquals(1, hits[0].matchCount)
    }

    @Test
    fun `document page parser handles scanned images, plain text, and persisted token cache parity`() {
        val scannedPdf = ChatAttachment(
            id = "scan-1",
            fileName = "scanned_notes.pdf",
            mimeType = "application/pdf",
            pageImagesBase64 = listOf("aW1nMQ==", "aW1nMg==", "aW1nMw==")
        )
        assertEquals(3, DocumentPageParser.extractPageCountHint(scannedPdf))
        val parsedScanned = DocumentPageParser.parse(scannedPdf)
        assertEquals(3, parsedScanned.totalPages)
        assertTrue(parsedScanned.hasEmbeddedImages)
        assertEquals("aW1nMg==", parsedScanned.pages[1].imageBase64)

        val plainTextDoc = ChatAttachment(
            id = "txt-1",
            fileName = "notes.txt",
            mimeType = "text/plain",
            extractedText = "Section note line.\n".repeat(320)
        )
        assertEquals(null, DocumentPageParser.extractPageCountHint(plainTextDoc))
        val parsedTxt = DocumentPageParser.parse(plainTextDoc, chunkSizeChars = 1000, virtualPageChars = 2000)
        assertFalse(parsedTxt.isPdf)
        assertTrue(parsedTxt.totalPages >= 2)
        assertTrue(parsedTxt.totalChunks >= parsedTxt.totalPages)

        val persisted = listOf(
            ChatMessage(
                id = "m1",
                conversationId = "c1",
                role = MessageRole.USER,
                content = "Check this document.",
                attachments = listOf(plainTextDoc)
            )
        )
        val streaming = ChatMessage(
            id = "m2",
            conversationId = "c1",
            role = MessageRole.ASSISTANT,
            content = "Partial streamed answer",
            thinkingContent = "Internal thoughts",
            isStreaming = true
        )
        val fullUsage = ContextWindowEstimator.calculateUsage(
            messages = persisted + streaming,
            draftText = "follow-up",
            pendingAttachments = emptyList(),
            activeSkill = null,
            modelContextWindow = 128_000
        )
        val cachedTokens = ContextWindowEstimator.calculateMessagesTokens(persisted)
        val cachedUsage = ContextWindowEstimator.calculateUsageFromPersisted(
            persistedTokens = cachedTokens,
            streamingMessage = streaming,
            draftText = "follow-up",
            pendingAttachments = emptyList(),
            activeSkill = null,
            modelContextWindow = 128_000
        )
        assertEquals(fullUsage, cachedUsage)
    }

    @Test
    fun `markdown parser handles blockquotes, callouts, tilde code fences, links, emphasis, and piped code in tables`() {
        val md = """
            > [!WARNING]
            > Pay attention to `config_v2` and **bold** rules.
            > Second line with [Docs](https://kotlinlang.org/docs)

            ~~~python
            print("hello")
            ~~~

            | Expr | Notes |
            | :--- | :--- |
            | `a | b` | Line1<br/>Line2 |
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        val quote = blocks.filterIsInstance<MarkdownBlock.QuoteBlock>().single()
        assertEquals(CalloutType.WARNING, quote.calloutType)
        assertEquals(2, quote.lines.size)

        val code = blocks.filterIsInstance<MarkdownBlock.CodeBlock>().single()
        assertEquals("python", code.language)
        assertEquals("print(\"hello\")", code.code)

        val table = blocks.filterIsInstance<MarkdownBlock.TableBlock>().single()
        assertEquals(listOf("`a | b`", "Line1<br/>Line2"), table.rows[0])
        assertEquals(listOf("`a | b`", "Line2"), splitTableRowCells("| `a | b` | Line2 |"))

        // Inline formatting: links, strikethrough, bold+italic, snake_case safety, HTML entities
        val inline = parseInlineMarkdown(
            text = "See ***very important*** __bold__ _italic_ ~~old~~ snake_case_id &amp; [Nexa](https://example.com) \\*raw\\*",
            isRtlLine = false
        )
        assertTrue(inline.text.contains("very important"))
        assertTrue(inline.text.contains("bold"))
        assertTrue(inline.text.contains("italic"))
        assertTrue(inline.text.contains("old"))
        assertTrue(inline.text.contains("snake_case_id"))
        assertTrue(inline.text.contains("&"))
        assertTrue(inline.text.contains("Nexa"))
        assertTrue(inline.text.contains("*raw*"))
        assertFalse(inline.text.contains("~~"))
        assertFalse(inline.text.contains("https://example.com"))
    }

    @Test
    fun `bidi helper isolates compound numbers and cleans html breaks while preserving latex extras`() {
        val persianWithNumbers = "در تاریخ 2026/12/16 نسخه 2.4.1 با پیشرفت 95% و <br> متن‌جدید"
        val cleaned = BidiTextHelper.normalizeHtmlArtifacts(persianWithNumbers)
        assertTrue(cleaned.contains("\n"))
        val isolated = BidiTextHelper.isolateLtrRuns(cleaned, isRtlContext = true)
        assertTrue(isolated.contains("\u20662026/12/16\u2069"))
        assertTrue(isolated.contains("\u20662.4.1\u2069"))
        assertTrue(isolated.contains("\u206695%\u2069"))

        // Extended LaTeX commands & chemistry
        val boxed = LatexMathFormatter.formatPlainReadableMath("""\boxed{x \colon x \mid y}""")
        assertTrue(boxed.contains("[ x : x ∣ y ]"))
        val chem = LatexMathFormatter.formatPlainReadableMath("""\ce{H2O -> H+ + OH-}""")
        assertTrue(chem.contains("H2O → H+ + OH-"))
        val arrayNodes = LatexMathFormatter.parseDisplayNodes("""\begin{array}{cc} 1 & 2 \\ 3 & 4 \end{array}""")
        assertEquals(1, arrayNodes.size)
        val arr = arrayNodes[0] as MathDisplayNode.Matrix
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4")), arr.rows)
    }

    @Test
    fun `in-chat search matches content, thoughts, attachments, and wraps navigation cleanly`() {
        val msgs = listOf(
            ChatMessage(
                id = "m1",
                conversationId = "c1",
                role = MessageRole.USER,
                content = "Compare Kotlin and Java for Android",
                attachments = listOf(
                    ChatAttachment(
                        id = "a1",
                        fileName = "kotlin_guide.pdf",
                        mimeType = "application/pdf"
                    )
                )
            ),
            ChatMessage(
                id = "m2",
                conversationId = "c1",
                role = MessageRole.ASSISTANT,
                content = "این یک پاسخ فارسی است",
                thinkingContent = "I should weigh Kotlin coroutines first."
            ),
            ChatMessage(
                id = "m3",
                conversationId = "c1",
                role = MessageRole.ASSISTANT,
                content = "نتیجه نهایی: kotlin سریع‌تر و خواناتر است"
            )
        )

        val kotlinMatches = InChatSearchHelper.findMatches(msgs, "kotlin")
        assertEquals(3, kotlinMatches.size)
        assertTrue(kotlinMatches[0].matchedInContent && kotlinMatches[0].matchedInAttachmentName)
        assertEquals(2, kotlinMatches[0].occurrenceCount)
        assertFalse(kotlinMatches[1].matchedInContent)
        assertTrue(kotlinMatches[1].matchedInThinking)
        assertTrue(kotlinMatches[2].matchedInContent)

        val persianMatches = InChatSearchHelper.findMatches(msgs, "فارسی")
        assertEquals(1, persianMatches.size)
        assertEquals("m2", persianMatches[0].messageId)
        assertEquals(1, persianMatches[0].messageIndex)

        assertTrue(InChatSearchHelper.findMatches(msgs, "   ").isEmpty())

        assertEquals(2, InChatSearchHelper.wrapMatchIndex(0, -1, 3))
        assertEquals(0, InChatSearchHelper.wrapMatchIndex(2, 1, 3))
        assertEquals(-1, InChatSearchHelper.wrapMatchIndex(0, 1, 0))

        val source = AnnotatedString("Hello Kotlin world, kotlin!")
        val highlighted = InChatSearchHelper.highlightAnnotatedString(
            source = source,
            rawQuery = "kotlin",
            highlightBg = Color.Yellow,
            highlightFg = Color.Black
        )
        assertEquals(source.text, highlighted.text)
        assertEquals(2, highlighted.spanStyles.size)
        assertEquals(6, highlighted.spanStyles[0].start)
        assertEquals(12, highlighted.spanStyles[0].end)
        assertEquals(20, highlighted.spanStyles[1].start)
        assertEquals(26, highlighted.spanStyles[1].end)
    }

    @Test
    fun `sanitizePdfPageText cleans math garbage, ligatures, hyphen breaks, and preserves persian zwnj`() {
        val messy = buildString {
            append("\uFEFF\u00ADOptimi-\nzation of \uFB01lters and \uFB02ow\u0000\u0007\u000C")
            append("متن می‌\u200Bشود خوانا\u00A0بماند      ستون دوم\n\n\n\n")
            repeat(9) { idx ->
                append("x$idx=\uE000\uE001\uFFFD ")
            }
        }
        val cleaned = AttachmentHelper.sanitizePdfPageText(messy)

        assertTrue(cleaned.contains("Optimization"))
        assertTrue(cleaned.contains("filters"))
        assertTrue(cleaned.contains("flow"))
        assertFalse(cleaned.contains("\u0000"))
        assertFalse(cleaned.contains("\u0007"))
        assertFalse(cleaned.contains("\uFEFF"))
        assertFalse(cleaned.contains("\u00AD"))
        assertFalse(cleaned.contains("\u200B"))
        assertFalse(cleaned.contains("\uE000"))
        assertFalse(cleaned.contains("\uFFFD"))
        // Persian ZWNJ preserved!
        assertTrue(cleaned.contains("می\u200Cشود"))
        // Excessive positioning spaces collapsed
        assertFalse(cleaned.contains("      "))
        assertFalse(cleaned.contains("\n\n\n"))
        // PUA math garbage collapsed and single-line note appended when >= 8 placeholders
        assertTrue(cleaned.contains("[?]"))
        assertTrue(cleaned.contains("Some math symbols/formulas on this page could not be decoded cleanly"))
    }

    @Test
    fun `gateway recognizes qwen4 and modern reasoning models and reserves output token headroom`() {
        val gateway = LlmGateway(OkHttpClient())

        assertTrue(gateway.inferThinking("qwen4-35b-a3b"))
        assertTrue(gateway.inferThinking("qwen/qwen3-235b-a22b"))
        assertTrue(gateway.inferThinking("z-ai/glm-4.5"))
        assertTrue(gateway.inferThinking("moonshotai/kimi-k2-thinking"))
        assertTrue(gateway.inferThinking("mistralai/magistral-medium"))
        assertTrue(gateway.inferThinking("minimax/minimax-m2"))
        assertTrue(gateway.inferThinking("deepseek/deepseek-r1"))
        assertTrue(gateway.inferThinking("nousresearch/hermes-4"))
        assertTrue(gateway.inferThinking("nvidia/nemotron-ultra"))
        assertFalse(gateway.inferThinking("gpt-4o-mini"))

        assertEquals(16_384, gateway.computeReservedOutputTokens(128_000))
        assertEquals(8_000, gateway.computeReservedOutputTokens(32_000))
        assertEquals(800, gateway.computeReservedOutputTokens(4_000))
        assertEquals(0, gateway.computeReservedOutputTokens(1_024))

        // Huge PDF into 64K window must leave 16,384 tokens reserved for thinking + final answer
        val giantText = "Dense formula and table analysis line for model context test. ".repeat(4_000)
        val giantAtt = ChatAttachment(
            id = "pdf-huge",
            fileName = "paper.pdf",
            mimeType = "application/pdf",
            extractedText = giantText
        )
        val userMsg = ChatMessage(
            id = "u1",
            conversationId = "c1",
            role = MessageRole.USER,
            content = "Explain the whole paper.",
            attachments = listOf(giantAtt)
        )
        val fitted = gateway.fitToModelInputBudget(
            maxInputTokens = 64_000,
            systemPrompt = "Be clear.",
            history = listOf(userMsg),
            latestAttachments = listOf(giantAtt)
        )
        val fittedText = fitted.messages.single().attachments.single().extractedText!!
        val usedTokens = ContextWindowEstimator.estimateTokens(fittedText) +
            ContextWindowEstimator.estimateTokens(userMsg.content)
        assertTrue(usedTokens <= 64_000 - 16_384)
    }

    @Test
    fun `generation notifier formats preview snippets and computes stable distinct notification ids`() {
        val snippet = com.example.background.GenerationNotifier.buildPreviewSnippet(
            content = "## Summary\nSee [the paper](https://example.com/paper) with **key** findings and \$\$E = mc^2\$\$ plus `code_block`.",
            errorMessage = null
        )
        assertFalse(snippet.contains("##"))
        assertFalse(snippet.contains("**"))
        assertFalse(snippet.contains("\$\$"))
        assertFalse(snippet.contains("`"))
        assertFalse(snippet.contains("https://example.com"))
        assertTrue(snippet.contains("Summary See the paper with key findings"))

        val longText = "word ".repeat(60)
        val truncated = com.example.background.GenerationNotifier.buildPreviewSnippet(
            content = longText,
            errorMessage = null,
            maxChars = 40
        )
        assertTrue(truncated.endsWith("…"))
        assertTrue(truncated.length <= 41)

        assertEquals(
            "Provider timed out",
            com.example.background.GenerationNotifier.buildPreviewSnippet(
                content = "   ",
                errorMessage = "  Provider timed out  "
            )
        )
        assertEquals(
            "",
            com.example.background.GenerationNotifier.buildPreviewSnippet(
                content = "",
                errorMessage = null
            )
        )

        val idA1 = com.example.background.GenerationNotifier.completionNotificationId("conv-alpha")
        val idA2 = com.example.background.GenerationNotifier.completionNotificationId("conv-alpha")
        val idB = com.example.background.GenerationNotifier.completionNotificationId("conv-beta")
        assertEquals(idA1, idA2)
        assertTrue(idA1 >= com.example.background.GenerationNotifier.NOTIFICATION_COMPLETE_BASE_ID)
        assertTrue(idA1 != com.example.background.GenerationNotifier.NOTIFICATION_PROGRESS_ID)
        assertTrue(idA1 != idB)
    }

    @Test
    fun `termux command protocol builds prompt, extracts fenced commands, and round-trips results cleanly`() {
        val sysPrompt = com.example.termux.TermuxCommandProtocol.buildSystemPrompt("/data/data/com.termux/files/home/app")
        assertTrue(sysPrompt.contains("Termux Linux shell"))
        assertTrue(sysPrompt.contains("/data/data/com.termux/files/home/app"))
        assertTrue(sysPrompt.contains("```termux"))
        assertTrue(sysPrompt.contains("[TERMUX_RESULT]"))

        val reply = """
            Let me check the repository status first.
            ```termux
            git status && git --no-pager log -n 3
            ```
        """.trimIndent()
        assertEquals(
            "git status && git --no-pager log -n 3",
            com.example.termux.TermuxCommandProtocol.extractCommand(reply)
        )
        assertEquals(
            null,
            com.example.termux.TermuxCommandProtocol.extractCommand("Regular answer with ```python\nprint(1)\n```")
        )

        val okResult = com.example.termux.TermuxCommandResult(
            command = "git status",
            exitCode = 0,
            stdout = "On branch main\nnothing to commit",
            stderr = ""
        )
        val formattedOk = com.example.termux.TermuxCommandProtocol.formatResultMessage(okResult)
        assertTrue(com.example.termux.TermuxCommandProtocol.isResultMessage(formattedOk))
        val parsedOk = com.example.termux.TermuxCommandProtocol.parseResultMessage(formattedOk)!!
        assertTrue(parsedOk.isSuccess)
        assertEquals("git status", parsedOk.command)
        assertEquals(0, parsedOk.exitCode)
        assertEquals("On branch main\nnothing to commit", parsedOk.stdout)

        val denied = com.example.termux.TermuxCommandResult(
            command = "rm -rf build",
            exitCode = -1,
            denied = true
        )
        val parsedDenied = com.example.termux.TermuxCommandProtocol.parseResultMessage(
            com.example.termux.TermuxCommandProtocol.formatResultMessage(denied)
        )!!
        assertTrue(parsedDenied.denied)
        assertFalse(parsedDenied.isSuccess)

        val termuxResultOk = com.example.termux.TermuxCommandResult(
            command = "echo ok",
            exitCode = 0,
            stdout = "NexaAI connected!",
            stderr = "",
            errCode = -1
        )
        assertTrue(termuxResultOk.isSuccess)
        assertFalse(termuxResultOk.hasPluginError)
        assertTrue(
            com.example.termux.TermuxCommandProtocol.formatResultMessage(termuxResultOk)
                .contains("STATUS: OK")
        )

        val pluginErr = com.example.termux.TermuxCommandResult(
            command = "echo ok",
            exitCode = 0,
            errCode = 2,
            errMessage = "allow-external-apps disabled"
        )
        assertFalse(pluginErr.isSuccess)
        assertTrue(pluginErr.hasPluginError)

        val timedOutResult = com.example.termux.TermuxCommandResult(
            command = "pkg install python",
            exitCode = -1,
            timedOut = true,
            errMessage = "Timed out after 60s"
        )
        assertFalse(timedOutResult.isSuccess)
        assertFalse(timedOutResult.hasPluginError)
        assertFalse(denied.hasPluginError)

        val wrapped = com.example.termux.TermuxBridge.wrapWithTermuxEnv("git --version")
        assertTrue(wrapped.contains("export PREFIX="))
        assertTrue(wrapped.contains("\$PREFIX/bin"))
        assertTrue(wrapped.contains("\$PREFIX/lib"))
        assertTrue(wrapped.endsWith("\ngit --version"))
        assertTrue(com.example.termux.TermuxBridge.TEST_COMMAND.contains("NexaAI connected!"))
        assertTrue(com.example.termux.TermuxBridge.TEST_COMMAND.contains("uname -m"))
        assertFalse(com.example.termux.TermuxBridge.TEST_COMMAND.contains("git"))

        val huge = "line\n".repeat(5_000)
        val truncated = com.example.termux.TermuxCommandProtocol.truncateOutput(huge, maxChars = 1_000)
        assertTrue(truncated.contains("[truncated "))
        assertTrue(truncated.length < huge.length)
    }

    @Test
    fun `device resource profiler computes power budgets, throttles under strain, and injects into termux prompt`() {
        assertEquals(
            "Samsung SM-S928B",
            com.example.termux.DeviceResourceProfiler.formatDeviceName("samsung", "SM-S928B")
        )
        assertEquals(
            "Google Pixel 9",
            com.example.termux.DeviceResourceProfiler.formatDeviceName("Google", "Google Pixel 9")
        )

        val lowBudget = com.example.termux.DeviceResourceProfiler.computeBudget(
            cpuCores = 4,
            totalRamGb = 3.5,
            availableRamGb = 1.6,
            lowMemory = false,
            freeStorageGb = 10.0,
            batteryPercent = 70,
            isCharging = false,
            batteryTempC = 32f
        )
        assertEquals(com.example.termux.DevicePowerTier.LOW, lowBudget.tier)
        assertEquals(1, lowBudget.maxParallelJobs)
        assertEquals(256, lowBudget.maxHeapMb)
        assertEquals(15, lowBudget.recommendedNice)

        val highBudget = com.example.termux.DeviceResourceProfiler.computeBudget(
            cpuCores = 8,
            totalRamGb = 12.0,
            availableRamGb = 6.0,
            lowMemory = false,
            freeStorageGb = 80.0,
            batteryPercent = 85,
            isCharging = true,
            batteryTempC = 34f
        )
        assertEquals(com.example.termux.DevicePowerTier.HIGH, highBudget.tier)
        assertEquals(4, highBudget.maxParallelJobs)
        assertEquals(1024, highBudget.maxHeapMb)

        val throttledBudget = com.example.termux.DeviceResourceProfiler.computeBudget(
            cpuCores = 8,
            totalRamGb = 12.0,
            availableRamGb = 0.9,
            lowMemory = true,
            isLowRamDevice = true,
            freeStorageGb = 1.2,
            batteryPercent = 14,
            isCharging = false,
            batteryTempC = 42.5f,
            isPowerSaveMode = true,
            thermalStatusCode = com.example.termux.DeviceResourceProfiler.THERMAL_SEVERE
        )
        assertEquals(com.example.termux.DevicePowerTier.LOW, throttledBudget.tier)
        assertEquals(1, throttledBudget.maxParallelJobs)
        assertEquals(256, throttledBudget.maxHeapMb)
        assertEquals(18, throttledBudget.recommendedNice)
        assertTrue(throttledBudget.isConstrained)
        assertEquals(7, throttledBudget.notes.size)

        val enforcedShell = com.example.termux.TermuxBridge.wrapWithTermuxEnv("make", throttledBudget)
        assertTrue(enforcedShell.contains("export MAKEFLAGS=\"-j1\""))
        assertTrue(enforcedShell.contains("export OMP_NUM_THREADS=\"1\""))
        assertTrue(enforcedShell.contains("--max-old-space-size=256"))
        assertTrue(enforcedShell.contains("renice -n 18 $$"))
        assertTrue(enforcedShell.endsWith("\nmake"))

        val profile = com.example.termux.DeviceResourceProfile(
            deviceName = "Samsung SM-A145F",
            androidVersion = "14 (API 34)",
            chipset = "MediaTek MT6769",
            abi = "arm64-v8a",
            cpuCores = 8,
            totalRamGb = 4.0,
            availableRamGb = 1.4,
            lowMemory = false,
            isLowRamDevice = true,
            freeStorageGb = 18.5,
            totalStorageGb = 64.0,
            batteryPercent = 18,
            isCharging = false,
            batteryTempC = 38.0f,
            isPowerSaveMode = true,
            thermalStatusLabel = "Moderate",
            budget = lowBudget
        )
        val prompt = com.example.termux.TermuxCommandProtocol.buildSystemPrompt(
            workDir = "/data/data/com.termux/files/home",
            deviceProfile = profile
        )
        assertTrue(prompt.contains("Samsung SM-A145F"))
        assertTrue(prompt.contains("MediaTek MT6769"))
        assertTrue(prompt.contains("arm64-v8a"))
        assertTrue(prompt.contains("18% (on battery, 38.0°C)"))
        assertTrue(prompt.contains("Thermal=Moderate | Battery Saver=ON"))
        assertTrue(prompt.contains("[LOW-RAM DEVICE]"))
        assertTrue(prompt.contains("max 1 parallel job(s)"))
        assertTrue(prompt.contains("nice=15"))
        assertTrue(prompt.contains("NODE_OPTIONS=--max-old-space-size=256"))

        val liveLine = profile.toLiveStatusLine()
        assertTrue(liveLine.startsWith("[LIVE_DEVICE_STATE]"))
        assertTrue(liveLine.contains("Thermal: Moderate"))
        assertTrue(liveLine.contains("Battery Saver: ON"))
    }

    @Test
    fun `app update manager matches DevCop VPN flow for RezaFKH Nexa_AI`() {
        assertEquals("RezaFKH", com.example.update.AppUpdateManager.GITHUB_OWNER)
        assertEquals("Nexa_AI", com.example.update.AppUpdateManager.GITHUB_REPO)
        assertEquals(
            "https://api.github.com/repos/RezaFKH/Nexa_AI/releases/latest",
            com.example.update.AppUpdateManager.LATEST_RELEASE_API_URL
        )

        assertEquals("1.1.3", com.example.update.AppUpdateManager.normalizeVersion("NexaAI-v1.1.3"))
        assertEquals("1.2.3-beta.1", com.example.update.AppUpdateManager.normalizeVersion("v1.2.3-beta.1"))
        assertEquals("2.0+build4", com.example.update.AppUpdateManager.normalizeVersion("2.0+build4"))

        assertTrue(com.example.update.AppUpdateManager.compareVersions("NexaAI-v1.1.3", "1.0") > 0)
        assertTrue(com.example.update.AppUpdateManager.compareVersions("1.10.0", "1.2.9") > 0)
        assertEquals(0, com.example.update.AppUpdateManager.compareVersions("v1.0.0", "1.0"))
        assertTrue(com.example.update.AppUpdateManager.compareVersions("0.9.9", "1.0") < 0)
        // Release is newer than prerelease of same core version
        assertTrue(com.example.update.AppUpdateManager.compareVersions("1.2.0", "1.2.0-beta.1") > 0)
        assertTrue(com.example.update.AppUpdateManager.compareVersions("1.2.0-beta.1", "1.2.0") < 0)

        assertTrue(
            com.example.update.AppUpdateManager.isNewerRelease(
                remoteTag = "NexaAI-v1.0",
                remoteBody = "- **Version Code:** `12`",
                currentVersionName = "1.0",
                currentVersionCode = 11
            )
        )
        assertFalse(
            com.example.update.AppUpdateManager.isNewerRelease(
                remoteTag = "NexaAI-v1.0",
                remoteBody = "- **Version Code:** `11`",
                currentVersionName = "1.0",
                currentVersionCode = 11
            )
        )

        assertTrue(
            com.example.update.AppUpdateManager.isTrustedGitHubHttpsUrl(
                "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.1.3/NexaAI-v1.1.3.apk"
            )
        )
        assertTrue(
            com.example.update.AppUpdateManager.isTrustedGitHubHttpsUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-123"
            )
        )
        assertFalse(
            com.example.update.AppUpdateManager.isTrustedGitHubHttpsUrl(
                "http://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.1.3/NexaAI-v1.1.3.apk"
            )
        )
        assertFalse(
            com.example.update.AppUpdateManager.isTrustedGitHubHttpsUrl(
                "https://evil-githubusercontent.com/file.apk"
            )
        )
        assertFalse(
            com.example.update.AppUpdateManager.isTrustedGitHubHttpsUrl(
                "https://github.com@evil.com/file.apk"
            )
        )

        val sampleJson = """
            {
              "tag_name": "NexaAI-v1.2.0",
              "name": "NexaAI v1.2.0",
              "body": "## Changes\n- Added smooth updater\n- **Version Code:** `42`",
              "html_url": "https://github.com/RezaFKH/Nexa_AI/releases/tag/NexaAI-v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "NexaAI-v1.2.0.aab",
                  "size": 15000000,
                  "browser_download_url": "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.2.0/NexaAI-v1.2.0.aab"
                },
                {
                  "name": "NexaAI-v1.2.0-armeabi-v7a.apk",
                  "size": 18000000,
                  "browser_download_url": "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.2.0/NexaAI-v1.2.0-armeabi-v7a.apk"
                },
                {
                  "name": "NexaAI-v1.2.0-arm64-v8a.apk",
                  "size": 21000000,
                  "browser_download_url": "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.2.0/NexaAI-v1.2.0-arm64-v8a.apk"
                },
                {
                  "name": "NexaAI-v1.2.0.apk",
                  "size": 24444070,
                  "browser_download_url": "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.2.0/NexaAI-v1.2.0.apk"
                },
                {
                  "name": "NexaAI-v1.2.0-checksums.sha256",
                  "size": 168,
                  "browser_download_url": "https://github.com/RezaFKH/Nexa_AI/releases/download/NexaAI-v1.2.0/NexaAI-v1.2.0-checksums.sha256"
                }
              ]
            }
        """.trimIndent()
        val parsedArm64 = com.example.update.AppUpdateManager.parseLatestReleaseJson(
            rawJson = sampleJson,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertNotNull(parsedArm64)
        assertEquals("1.2.0", parsedArm64!!.displayVersion)
        assertEquals("NexaAI-v1.2.0-arm64-v8a.apk", parsedArm64.apkName)
        assertEquals(21000000L, parsedArm64.apkSizeBytes)
        assertEquals(42, parsedArm64.remoteVersionCode)
        assertTrue(parsedArm64.releaseNotes.contains("Added smooth updater"))

        val parsedUniversal = com.example.update.AppUpdateManager.parseLatestReleaseJson(
            rawJson = sampleJson,
            supportedAbis = listOf("mips")
        )
        assertNotNull(parsedUniversal)
        assertEquals("NexaAI-v1.2.0.apk", parsedUniversal!!.apkName)

        // Reject prereleases and drafts
        val prereleaseJson = sampleJson.replace("\"prerelease\": false", "\"prerelease\": true")
        assertNull(com.example.update.AppUpdateManager.parseLatestReleaseJson(prereleaseJson))
        assertEquals(
            "NexaAI-v1.2.0.apk",
            com.example.update.AppUpdateManager.sanitizeFileName("../../NexaAI-v1.2.0.apk", "1.2.0")
        )
        assertEquals(
            "NexaAI-v1.2.0.apk",
            com.example.update.AppUpdateManager.sanitizeFileName("not-an-apk.txt", "1.2.0")
        )
        assertEquals("21.0 MB", com.example.update.AppUpdateManager.formatBytes(22020096L))
    }

    @Test
    fun `termux bridge builds adb grant command and detects xiaomi poco devices`() {
        assertEquals(
            "adb shell pm grant com.aistudio.aetherchat.vrmkqp com.termux.permission.RUN_COMMAND",
            com.example.termux.TermuxBridge.adbGrantCommand("com.aistudio.aetherchat.vrmkqp")
        )
        assertTrue(com.example.termux.TermuxBridge.isXiaomiFamilyDevice("Xiaomi", "POCO"))
        assertTrue(com.example.termux.TermuxBridge.isXiaomiFamilyDevice("Xiaomi", "Redmi"))
        assertTrue(com.example.termux.TermuxBridge.isXiaomiFamilyDevice("POCO", "poco"))
        assertFalse(com.example.termux.TermuxBridge.isXiaomiFamilyDevice("Google", "google"))

        val missingDecl = com.example.termux.TermuxEnvironmentStatus(
            isInstalled = true,
            hasPermission = false,
            isPermissionDeclared = false
        )
        assertFalse(missingDecl.isReadyForCommands)
        assertFalse(missingDecl.isPermissionDeclared)
    }
}


