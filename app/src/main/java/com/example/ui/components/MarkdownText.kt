package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VazirmatnFontFamily
import com.example.util.BidiTextHelper
import com.example.util.InChatSearchHelper
import com.example.util.LatexMathFormatter
import com.example.util.MathDisplayNode
import kotlinx.coroutines.delay
import java.util.Locale

internal data class InChatSearchHighlight(
    val query: String = "",
    val background: Color = Color.Unspecified,
    val foreground: Color = Color.Unspecified
)

internal val LocalInChatSearchHighlight = compositionLocalOf { InChatSearchHighlight() }

internal enum class TableAlignment {
    DEFAULT,
    LEFT,
    CENTER,
    RIGHT
}

internal enum class CalloutType(val title: String) {
    NOTE("Note"),
    TIP("Tip"),
    IMPORTANT("Important"),
    WARNING("Warning"),
    CAUTION("Caution")
}

internal sealed class MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
    data class MathBlock(val latex: String) : MarkdownBlock()
    data class QuoteBlock(
        val calloutType: CalloutType?,
        val lines: List<String>
    ) : MarkdownBlock()
    data class TableBlock(
        val headers: List<String>,
        val alignments: List<TableAlignment>,
        val rows: List<List<String>>
    ) : MarkdownBlock()
    data object DividerBlock : MarkdownBlock()
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    selectable: Boolean = true,
    highlightQuery: String = "",
    isActiveSearchMatch: Boolean = false
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val dominantRtl = remember(markdown) { BidiTextHelper.hasPersianScript(markdown) }
    val highlightState = if (highlightQuery.isNotBlank()) {
        InChatSearchHighlight(
            query = highlightQuery,
            background = if (isActiveSearchMatch) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            foreground = if (isActiveSearchMatch) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            }
        )
    } else {
        InChatSearchHighlight()
    }

    val movableBlocks = remember {
        movableContentOf { renderedBlocks: List<MarkdownBlock>, isRtl: Boolean, color: Color ->
            MarkdownBlocksColumn(
                blocks = renderedBlocks,
                dominantRtl = isRtl,
                textColor = color
            )
        }
    }

    CompositionLocalProvider(LocalInChatSearchHighlight provides highlightState) {
        if (selectable) {
            SelectionContainer(modifier = modifier) {
                movableBlocks(blocks, dominantRtl, textColor)
            }
        } else {
            Column(modifier = modifier) {
                movableBlocks(blocks, dominantRtl, textColor)
            }
        }
    }
}

@Composable
private fun MarkdownBlocksColumn(
    blocks: List<MarkdownBlock>,
    dominantRtl: Boolean,
    textColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.CodeBlock -> {
                    CodeBlockCard(
                        language = block.language,
                        code = block.code
                    )
                }

                is MarkdownBlock.MathBlock -> {
                    MathFormulaCard(
                        latex = block.latex,
                        textColor = textColor
                    )
                }

                is MarkdownBlock.QuoteBlock -> {
                    MarkdownQuoteCard(
                        block = block,
                        dominantRtl = dominantRtl,
                        textColor = textColor
                    )
                }

                is MarkdownBlock.DividerBlock -> {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                is MarkdownBlock.TableBlock -> {
                    MarkdownTable(
                        table = block,
                        dominantRtl = dominantRtl,
                        textColor = textColor
                    )
                }

                is MarkdownBlock.TextBlock -> {
                    MarkdownLinesColumn(
                        lines = block.lines,
                        dominantRtl = dominantRtl,
                        textColor = textColor,
                        baseBodyStyle = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String,
    code: String
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = language.ifBlank { "code" }.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.testTag("copy_code_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.copy_code_desc),
                        modifier = Modifier.size(16.dp),
                        tint = if (copied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            val searchHighlight = LocalInChatSearchHighlight.current
            val highlightedCode = remember(code, searchHighlight) {
                if (searchHighlight.query.isBlank()) {
                    AnnotatedString(code)
                } else {
                    InChatSearchHelper.highlightAnnotatedString(
                        source = AnnotatedString(code),
                        rawQuery = searchHighlight.query,
                        highlightBg = searchHighlight.background,
                        highlightFg = searchHighlight.foreground
                    )
                }
            }
            Text(
                text = highlightedCode,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    textDirection = TextDirection.Ltr,
                    textAlign = TextAlign.Start
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            )
        }
    }
}

@Composable
private fun MarkdownQuoteCard(
    block: MarkdownBlock.QuoteBlock,
    dominantRtl: Boolean,
    textColor: Color
) {
    val callout = block.calloutType
    val accentColor = when (callout) {
        CalloutType.TIP -> MaterialTheme.colorScheme.secondary
        CalloutType.IMPORTANT -> MaterialTheme.colorScheme.tertiary
        CalloutType.WARNING -> MaterialTheme.colorScheme.tertiary
        CalloutType.CAUTION -> MaterialTheme.colorScheme.error
        CalloutType.NOTE, null -> MaterialTheme.colorScheme.primary
    }
    val containerColor = when (callout) {
        CalloutType.TIP -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
        CalloutType.IMPORTANT, CalloutType.WARNING ->
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        CalloutType.CAUTION -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        CalloutType.NOTE -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        null -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
    }

    val quoteDirRtl = remember(block.lines, dominantRtl) {
        val sample = block.lines.joinToString(" ")
        BidiTextHelper.isRtlLine(sample, fallbackRtl = dominantRtl)
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(quoteDirRtl)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(12.dp))
                .background(containerColor)
                .border(
                    width = 1.dp,
                    color = accentColor.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (callout != null) {
                    val icon = when (callout) {
                        CalloutType.NOTE -> Icons.Rounded.Info
                        CalloutType.TIP -> Icons.Rounded.Lightbulb
                        CalloutType.IMPORTANT -> Icons.Rounded.PriorityHigh
                        CalloutType.WARNING -> Icons.Rounded.WarningAmber
                        CalloutType.CAUTION -> Icons.Rounded.ErrorOutline
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = callout.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = accentColor
                        )
                    }
                }
                if (block.lines.isNotEmpty()) {
                    MarkdownLinesColumn(
                        lines = block.lines,
                        dominantRtl = quoteDirRtl,
                        textColor = textColor.copy(alpha = 0.92f),
                        baseBodyStyle = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*$""")
private val TASK_LIST_REGEX = Regex("""^(\s*)([-*+])\s+\[([ xX✓])\]\s*(.*)$""")
private val ORDERED_LIST_REGEX = Regex("""^(\s*)([0-9\u06F0-\u06F9]+)([.)])\s+(.*)$""")
private val UNORDERED_LIST_REGEX = Regex("""^(\s*)([-*+])\s+(.*)$""")

@Composable
internal fun MarkdownLinesColumn(
    lines: List<String>,
    dominantRtl: Boolean,
    textColor: Color,
    baseBodyStyle: TextStyle = MaterialTheme.typography.bodyLarge
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        lines.forEach { rawLine ->
            // Convert HTML <br> tags emitted inside prose into visual line breaks cleanly
            val expandedLine = BidiTextHelper.normalizeHtmlArtifacts(rawLine)
            val subLines = if (expandedLine.contains('\n')) expandedLine.lines() else listOf(expandedLine)
            subLines.forEach { line ->
                if (line.isBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    return@forEach
                }

                val headingMatch = HEADING_REGEX.matchEntire(line)
                val taskMatch = if (headingMatch == null) TASK_LIST_REGEX.matchEntire(line) else null
                val orderedMatch = if (headingMatch == null && taskMatch == null) {
                    ORDERED_LIST_REGEX.matchEntire(line)
                } else null
                val unorderedMatch = if (headingMatch == null && taskMatch == null && orderedMatch == null) {
                    UNORDERED_LIST_REGEX.matchEntire(line)
                } else null

                val semanticBody = when {
                    headingMatch != null -> headingMatch.groupValues[2]
                    taskMatch != null -> taskMatch.groupValues[4]
                    orderedMatch != null -> orderedMatch.groupValues[4]
                    unorderedMatch != null -> unorderedMatch.groupValues[3]
                    else -> line
                }

                val isRtlLine = BidiTextHelper.isRtlLine(semanticBody.ifBlank { line }, dominantRtl)
                val hasPersian = BidiTextHelper.hasPersianScript(line)
                val dir = BidiTextHelper.layoutDirectionFor(isRtlLine)
                val textDir = if (isRtlLine) TextDirection.Rtl else TextDirection.Ltr

                CompositionLocalProvider(LocalLayoutDirection provides dir) {
                    when {
                        headingMatch != null -> {
                            val level = headingMatch.groupValues[1].length
                            val headingText = headingMatch.groupValues[2]
                                .replace(Regex("""\s+#+\s*$"""), "")
                            val headingStyle = when (level) {
                                1 -> MaterialTheme.typography.headlineSmall
                                2 -> MaterialTheme.typography.titleLarge
                                3 -> MaterialTheme.typography.titleMedium
                                4 -> MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                else -> MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }.let { base ->
                                base.copy(
                                    fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else base.fontFamily,
                                    textDirection = textDir,
                                    textAlign = TextAlign.Start
                                )
                            }
                            val topPad = when (level) {
                                1, 2 -> 6.dp
                                3 -> 4.dp
                                else -> 2.dp
                            }
                            BidiMarkdownParagraph(
                                raw = headingText,
                                isRtlLine = isRtlLine,
                                style = headingStyle,
                                color = if (level >= 5) MaterialTheme.colorScheme.onSurfaceVariant else textColor,
                                codeBg = MaterialTheme.colorScheme.primaryContainer,
                                codeFg = MaterialTheme.colorScheme.onPrimaryContainer,
                                linkColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = topPad)
                            )
                        }

                        taskMatch != null -> {
                            val indentSpaces = taskMatch.groupValues[1].length
                            val checked = taskMatch.groupValues[3].let { it == "x" || it == "X" || it == "✓" }
                            val body = taskMatch.groupValues[4]
                            val indentLevel = (indentSpaces / 2).coerceAtMost(4)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (indentLevel * 14).dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = if (checked) {
                                        Icons.Rounded.CheckBox
                                    } else {
                                        Icons.Rounded.CheckBoxOutlineBlank
                                    },
                                    contentDescription = null,
                                    tint = if (checked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier
                                        .padding(top = 3.dp)
                                        .size(18.dp)
                                )
                                BidiMarkdownParagraph(
                                    raw = body,
                                    isRtlLine = isRtlLine,
                                    style = baseBodyStyle.copy(
                                        fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else baseBodyStyle.fontFamily,
                                        textDirection = textDir,
                                        textAlign = TextAlign.Start
                                    ),
                                    color = if (checked) textColor.copy(alpha = 0.78f) else textColor,
                                    codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    codeFg = MaterialTheme.colorScheme.primary,
                                    linkColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        orderedMatch != null -> {
                            val indentSpaces = orderedMatch.groupValues[1].length
                            val number = orderedMatch.groupValues[2]
                            val delim = orderedMatch.groupValues[3]
                            val body = orderedMatch.groupValues[4]
                            val indentLevel = (indentSpaces / 2).coerceAtMost(4)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (indentLevel * 14).dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "$number$delim",
                                    style = baseBodyStyle.copy(
                                        fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else baseBodyStyle.fontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        textDirection = textDir
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                BidiMarkdownParagraph(
                                    raw = body,
                                    isRtlLine = isRtlLine,
                                    style = baseBodyStyle.copy(
                                        fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else baseBodyStyle.fontFamily,
                                        textDirection = textDir,
                                        textAlign = TextAlign.Start
                                    ),
                                    color = textColor,
                                    codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    codeFg = MaterialTheme.colorScheme.primary,
                                    linkColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        unorderedMatch != null -> {
                            val indentSpaces = unorderedMatch.groupValues[1].length
                            val body = unorderedMatch.groupValues[3]
                            val indentLevel = (indentSpaces / 2).coerceAtMost(4)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (indentLevel * 14).dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = if (indentLevel > 0) "◦" else "•",
                                    style = baseBodyStyle.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                BidiMarkdownParagraph(
                                    raw = body,
                                    isRtlLine = isRtlLine,
                                    style = baseBodyStyle.copy(
                                        fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else baseBodyStyle.fontFamily,
                                        textDirection = textDir,
                                        textAlign = TextAlign.Start
                                    ),
                                    color = textColor,
                                    codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    codeFg = MaterialTheme.colorScheme.primary,
                                    linkColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        else -> {
                            BidiMarkdownParagraph(
                                raw = line,
                                isRtlLine = isRtlLine,
                                style = baseBodyStyle.copy(
                                    fontFamily = if (hasPersian || isRtlLine) VazirmatnFontFamily else baseBodyStyle.fontFamily,
                                    textDirection = textDir,
                                    textAlign = TextAlign.Start
                                ),
                                color = textColor,
                                codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                codeFg = MaterialTheme.colorScheme.primary,
                                linkColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MathFormulaCard(
    latex: String,
    textColor: Color
) {
    val nodes = remember(latex) { LatexMathFormatter.parseDisplayNodes(latex) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(14.dp)
                )
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                nodes.forEach { node ->
                    when (node) {
                        is MathDisplayNode.TextRun -> {
                            val formatted = remember(node.content) {
                                LatexMathFormatter.formatAnnotatedMath(
                                    latex = node.content,
                                    baseFontSize = 15.5.sp
                                )
                            }
                            Text(
                                text = formatted,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 15.5.sp,
                                    lineHeight = 24.sp,
                                    textDirection = TextDirection.Ltr,
                                    textAlign = TextAlign.Start
                                ),
                                color = textColor
                            )
                        }
                        is MathDisplayNode.Fraction -> {
                            val numFormatted = remember(node.numeratorLatex) {
                                LatexMathFormatter.formatAnnotatedMath(
                                    latex = node.numeratorLatex,
                                    baseFontSize = 13.5.sp
                                )
                            }
                            val denFormatted = remember(node.denominatorLatex) {
                                LatexMathFormatter.formatAnnotatedMath(
                                    latex = node.denominatorLatex,
                                    baseFontSize = 13.5.sp
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .width(IntrinsicSize.Max)
                                    .padding(horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = numFormatted,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 18.sp,
                                        textDirection = TextDirection.Ltr,
                                        textAlign = TextAlign.Center
                                    ),
                                    color = textColor,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .height(1.2.dp)
                                        .background(textColor.copy(alpha = 0.78f))
                                )
                                Text(
                                    text = denFormatted,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 18.sp,
                                        textDirection = TextDirection.Ltr,
                                        textAlign = TextAlign.Center
                                    ),
                                    color = textColor,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                        is MathDisplayNode.Matrix -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (node.leftBracket.isNotEmpty()) {
                                    Text(
                                        text = node.leftBracket,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.Light,
                                            fontSize = (18 + (node.rows.size * 6).coerceAtMost(24)).sp
                                        ),
                                        color = textColor.copy(alpha = 0.85f)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    node.rows.forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            row.forEach { cell ->
                                                val cellText = remember(cell) {
                                                    LatexMathFormatter.formatAnnotatedMath(
                                                        latex = cell,
                                                        baseFontSize = 14.sp
                                                    )
                                                }
                                                Text(
                                                    text = cellText,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontSize = 14.sp,
                                                        textDirection = TextDirection.Ltr
                                                    ),
                                                    color = textColor
                                                )
                                            }
                                        }
                                    }
                                }
                                if (node.rightBracket.isNotEmpty()) {
                                    Text(
                                        text = node.rightBracket,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.Light,
                                            fontSize = (18 + (node.rows.size * 6).coerceAtMost(24)).sp
                                        ),
                                        color = textColor.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownTable(
    table: MarkdownBlock.TableBlock,
    dominantRtl: Boolean,
    textColor: Color
) {
    val isRtlTable = remember(table, dominantRtl) {
        val sample = (table.headers + table.rows.flatten()).joinToString(" ")
        when {
            BidiTextHelper.hasPersianScript(sample) -> true
            BidiTextHelper.hasLatinScript(sample) -> false
            else -> dominantRtl
        }
    }

    val columnWidths: List<Dp> = remember(table) {
        val colCount = table.headers.size
        (0 until colCount).map { col ->
            val maxChars = maxOf(
                visibleLengthForColumn(table.headers.getOrElse(col) { "" }),
                table.rows.maxOfOrNull { row ->
                    visibleLengthForColumn(row.getOrElse(col) { "" })
                } ?: 0
            )
            when {
                maxChars <= 10 -> 104.dp
                maxChars <= 22 -> 150.dp
                maxChars <= 40 -> 200.dp
                else -> 240.dp
            }
        }
    }

    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val evenRowBg = MaterialTheme.colorScheme.surfaceContainerLow
    val oddRowBg = MaterialTheme.colorScheme.surface

    CompositionLocalProvider(
        LocalLayoutDirection provides BidiTextHelper.layoutDirectionFor(isRtlTable)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(evenRowBg)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                // Header row
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .background(headerBg),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    table.headers.forEachIndexed { colIndex, headerText ->
                        if (colIndex > 0) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(dividerColor)
                            )
                        }
                        val colWidth = columnWidths.getOrElse(colIndex) { 140.dp }
                        val alignment = table.alignments.getOrElse(colIndex) { TableAlignment.DEFAULT }
                        TableCell(
                            raw = headerText,
                            width = colWidth,
                            alignment = alignment,
                            isRtlTable = isRtlTable,
                            isHeader = true,
                            textColor = textColor
                        )
                    }
                }

                // Body rows
                table.rows.forEachIndexed { rowIndex, row ->
                    HorizontalDivider(color = dividerColor, thickness = 1.dp)
                    val rowBg = if (rowIndex % 2 == 0) evenRowBg else oddRowBg
                    Row(
                        modifier = Modifier
                            .height(IntrinsicSize.Min)
                            .background(rowBg),
                        verticalAlignment = Alignment.Top
                    ) {
                        table.headers.indices.forEach { colIndex ->
                            if (colIndex > 0) {
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(dividerColor)
                                )
                            }
                            val cellRaw = row.getOrElse(colIndex) { "" }
                            val colWidth = columnWidths.getOrElse(colIndex) { 140.dp }
                            val alignment = table.alignments.getOrElse(colIndex) { TableAlignment.DEFAULT }
                            TableCell(
                                raw = cellRaw,
                                width = colWidth,
                                alignment = alignment,
                                isRtlTable = isRtlTable,
                                isHeader = false,
                                textColor = textColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    raw: String,
    width: Dp,
    alignment: TableAlignment,
    isRtlTable: Boolean,
    isHeader: Boolean,
    textColor: Color
) {
    val normalizedRaw = BidiTextHelper.normalizeHtmlArtifacts(raw)
    val isRtlCell = BidiTextHelper.isRtlLine(normalizedRaw, isRtlTable)
    val hasPersian = BidiTextHelper.hasPersianScript(normalizedRaw)
    val cellLayoutDir = BidiTextHelper.layoutDirectionFor(isRtlCell)
    val cellTextDir = if (isRtlCell) TextDirection.Rtl else TextDirection.Ltr
    val resolvedAlign = when (alignment) {
        TableAlignment.CENTER -> TextAlign.Center
        TableAlignment.RIGHT -> if (isRtlTable) TextAlign.End else TextAlign.Right
        TableAlignment.LEFT -> if (isRtlTable) TextAlign.Start else TextAlign.Left
        TableAlignment.DEFAULT -> TextAlign.Start
    }
    val baseStyle = if (isHeader) {
        MaterialTheme.typography.titleSmall.copy(
            fontFamily = if (hasPersian || isRtlCell) VazirmatnFontFamily else MaterialTheme.typography.titleSmall.fontFamily,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 20.sp,
            textDirection = cellTextDir,
            textAlign = resolvedAlign
        )
    } else {
        MaterialTheme.typography.bodyMedium.copy(
            fontFamily = if (hasPersian || isRtlCell) VazirmatnFontFamily else MaterialTheme.typography.bodyMedium.fontFamily,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            textDirection = cellTextDir,
            textAlign = resolvedAlign
        )
    }

    CompositionLocalProvider(LocalLayoutDirection provides cellLayoutDir) {
        Box(
            modifier = Modifier
                .width(width)
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            BidiMarkdownParagraph(
                raw = normalizedRaw,
                isRtlLine = isRtlCell,
                style = baseStyle,
                color = textColor,
                codeBg = MaterialTheme.colorScheme.surfaceContainerHighest,
                codeFg = MaterialTheme.colorScheme.primary,
                linkColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun visibleLengthForColumn(raw: String): Int {
    val normalized = BidiTextHelper.normalizeHtmlArtifacts(raw)
    val longestLine = normalized.lines().maxOfOrNull { line ->
        line
            .replace("**", "")
            .replace("~~", "")
            .replace("`", "")
            .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            .replace(Regex("""\\(left|right|big|Big|bigg|Bigg)\b"""), "")
            .trim()
            .length
    } ?: 0
    return longestLine
}

@Composable
internal fun BidiMarkdownParagraph(
    raw: String,
    isRtlLine: Boolean,
    style: TextStyle,
    color: Color,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val searchHighlight = LocalInChatSearchHighlight.current
    val annotated = remember(raw, isRtlLine, codeBg, codeFg, linkColor, style.fontSize, searchHighlight) {
        val base = parseInlineMarkdown(
            text = raw,
            codeBg = codeBg,
            codeFg = codeFg,
            linkColor = linkColor,
            isRtlLine = isRtlLine,
            baseFontSize = if (style.fontSize != TextUnit.Unspecified) {
                style.fontSize
            } else {
                15.sp
            }
        )
        if (searchHighlight.query.isBlank()) {
            base
        } else {
            InChatSearchHelper.highlightAnnotatedString(
                source = base,
                rawQuery = searchHighlight.query,
                highlightBg = searchHighlight.background,
                highlightFg = searchHighlight.foreground
            )
        }
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier
    )
}

private val HORIZONTAL_RULE_REGEX = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
private val TABLE_ALIGNMENT_CELL_REGEX = Regex("""^:?-{2,}:?$""")
private val CALLOUT_HEADER_REGEX = Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\s*(.*)$""", RegexOption.IGNORE_CASE)

internal fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val lines = input.lines()
    val blocks = mutableListOf<MarkdownBlock>()
    val textAcc = mutableListOf<String>()

    fun flushText() {
        if (textAcc.isNotEmpty()) {
            blocks += MarkdownBlock.TextBlock(textAcc.toList())
            textAcc.clear()
        }
    }

    var idx = 0
    while (idx < lines.size) {
        val line = lines[idx]
        val trimmed = line.trim()

        // 1. Fenced code block ``` or ~~~
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            flushText()
            val fence = if (trimmed.startsWith("```")) "```" else "~~~"
            val codeLang = trimmed.removePrefix(fence).trim()
            val codeAcc = mutableListOf<String>()
            idx++
            while (idx < lines.size && !lines[idx].trim().startsWith(fence)) {
                codeAcc += lines[idx]
                idx++
            }
            if (idx < lines.size && lines[idx].trim().startsWith(fence)) {
                idx++
            }
            blocks += MarkdownBlock.CodeBlock(codeLang, codeAcc.joinToString("\n"))
            continue
        }

        // 2. Display math block \[ ... \] or $$ ... $$ or \begin{...}
        if (trimmed.startsWith("\\[") || trimmed.startsWith("$$")) {
            val openDelim = if (trimmed.startsWith("\\[")) "\\[" else "$$"
            val closeDelim = if (openDelim == "\\[") "\\]" else "$$"
            val afterOpen = trimmed.removePrefix(openDelim)
            val closeInSameLine = afterOpen.indexOf(closeDelim)
            if (closeInSameLine >= 0) {
                flushText()
                val mathBody = afterOpen.substring(0, closeInSameLine).trim()
                if (mathBody.isNotEmpty()) {
                    blocks += MarkdownBlock.MathBlock(mathBody)
                }
                val trailing = afterOpen.substring(closeInSameLine + closeDelim.length).trim()
                if (trailing.isNotEmpty()) {
                    textAcc += trailing
                }
                idx++
                continue
            } else {
                flushText()
                val mathAcc = mutableListOf<String>()
                if (afterOpen.isNotBlank()) mathAcc += afterOpen
                idx++
                while (idx < lines.size) {
                    val cur = lines[idx]
                    val closePos = cur.indexOf(closeDelim)
                    if (closePos >= 0) {
                        val beforeClose = cur.substring(0, closePos)
                        if (beforeClose.isNotBlank()) mathAcc += beforeClose
                        val afterClose = cur.substring(closePos + closeDelim.length).trim()
                        if (afterClose.isNotEmpty()) textAcc += afterClose
                        idx++
                        break
                    } else {
                        mathAcc += cur
                        idx++
                    }
                }
                val joined = mathAcc.joinToString("\n").trim()
                if (joined.isNotEmpty()) {
                    blocks += MarkdownBlock.MathBlock(joined)
                }
                continue
            }
        }

        val inlineDisplayMatch = Regex("""^(.*?)(\\\[(.+?)\\\]|\$\$(.+?)\$\$)(.*)$""").matchEntire(line)
        if (inlineDisplayMatch != null) {
            val prefix = inlineDisplayMatch.groupValues[1].trim()
            val mathInner = (inlineDisplayMatch.groupValues[3].ifBlank { inlineDisplayMatch.groupValues[4] }).trim()
            val suffix = inlineDisplayMatch.groupValues[5].trim()
            if (mathInner.isNotEmpty()) {
                if (prefix.isNotEmpty()) textAcc += prefix
                flushText()
                blocks += MarkdownBlock.MathBlock(mathInner)
                if (suffix.isNotEmpty()) textAcc += suffix
                idx++
                continue
            }
        }

        val beginEnvMatch = Regex("""^\\begin\{(equation\*?|align\*?|aligned|gather\*?|gathered|split|multline\*?|eqnarray\*?|pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix|matrix|smallmatrix|array|cases)\}(.*)$""")
            .matchEntire(trimmed)
        if (beginEnvMatch != null) {
            val envName = beginEnvMatch.groupValues[1]
            val endTag = "\\end{$envName}"
            flushText()
            val mathAcc = mutableListOf(line)
            if (!trimmed.contains(endTag)) {
                idx++
                while (idx < lines.size) {
                    mathAcc += lines[idx]
                    if (lines[idx].contains(endTag)) {
                        idx++
                        break
                    }
                    idx++
                }
            } else {
                idx++
            }
            blocks += MarkdownBlock.MathBlock(mathAcc.joinToString("\n").trim())
            continue
        }

        // 3. Markdown Table (header row with `|` followed by alignment separator row)
        if (line.contains('|') && idx + 1 < lines.size && isTableDividerLine(lines[idx + 1])) {
            val headers = splitTableRowCells(line)
            val dividerCells = splitTableRowCells(lines[idx + 1])
            if (headers.isNotEmpty() && dividerCells.isNotEmpty()) {
                flushText()
                val colCount = headers.size
                val alignments = (0 until colCount).map { c ->
                    parseColumnAlignment(dividerCells.getOrElse(c) { "---" })
                }
                val bodyRows = mutableListOf<List<String>>()
                var r = idx + 2
                while (r < lines.size) {
                    val rowLine = lines[r]
                    val rowTrimmed = rowLine.trim()
                    if (rowTrimmed.isEmpty() ||
                        rowTrimmed.startsWith("```") ||
                        rowTrimmed.startsWith("~~~") ||
                        rowTrimmed.startsWith("#") ||
                        isHorizontalRule(rowTrimmed) ||
                        !rowLine.contains('|')
                    ) {
                        break
                    }
                    val parsedCells = normalizeRowCells(splitTableRowCells(rowLine), colCount)
                    bodyRows += parsedCells
                    r++
                }
                blocks += MarkdownBlock.TableBlock(
                    headers = headers,
                    alignments = alignments,
                    rows = bodyRows
                )
                idx = r
                continue
            }
        }

        // 4. Blockquote / Callout block (`> ...` grouped cleanly into one unified card)
        if (trimmed == ">" || trimmed.startsWith("> ")) {
            flushText()
            val quoteLines = mutableListOf<String>()
            while (idx < lines.size) {
                val qt = lines[idx].trim()
                if (qt == ">" || qt.startsWith("> ")) {
                    val unwrapped = if (qt == ">") "" else qt.removePrefix("> ").let {
                        if (it.startsWith(" ")) it.drop(1) else it
                    }
                    quoteLines += unwrapped
                    idx++
                } else {
                    break
                }
            }
            var detectedCallout: CalloutType? = null
            if (quoteLines.isNotEmpty()) {
                val first = quoteLines.first().trim()
                val calloutMatch = CALLOUT_HEADER_REGEX.matchEntire(first)
                if (calloutMatch != null) {
                    detectedCallout = runCatching {
                        CalloutType.valueOf(calloutMatch.groupValues[1].uppercase(Locale.ROOT))
                    }.getOrNull()
                    if (detectedCallout != null) {
                        val remainder = calloutMatch.groupValues[2].trim()
                        quoteLines.removeAt(0)
                        if (remainder.isNotEmpty()) {
                            quoteLines.add(0, remainder)
                        }
                    }
                }
            }
            blocks += MarkdownBlock.QuoteBlock(
                calloutType = detectedCallout,
                lines = quoteLines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            )
            continue
        }

        // 5. Horizontal rule (---, ***, ___)
        if (isHorizontalRule(trimmed)) {
            flushText()
            blocks += MarkdownBlock.DividerBlock
            idx++
            continue
        }

        // 6. Regular text line
        textAcc += line
        idx++
    }

    flushText()
    return blocks
}

private fun isHorizontalRule(trimmed: String): Boolean {
    if (trimmed.contains('|')) return false
    return HORIZONTAL_RULE_REGEX.matches(trimmed)
}

internal fun isTableDividerLine(line: String): Boolean {
    if (!line.contains('|')) return false
    val cells = splitTableRowCells(line)
    if (cells.isEmpty()) return false
    return cells.all { cell ->
        val t = cell.trim()
        t.isNotEmpty() && TABLE_ALIGNMENT_CELL_REGEX.matches(t)
    }
}

internal fun splitTableRowCells(line: String): List<String> {
    var working = line.trim()
    if (working.startsWith("|")) {
        working = working.substring(1)
    }
    if (working.endsWith("|") && !working.endsWith("\\|")) {
        working = working.substring(0, working.length - 1)
    }
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var i = 0
    var inBackticks = false
    while (i < working.length) {
        val ch = working[i]
        if (ch == '\\' && i + 1 < working.length && working[i + 1] == '|') {
            current.append('|')
            i += 2
        } else if (ch == '`') {
            inBackticks = !inBackticks
            current.append(ch)
            i++
        } else if (ch == '|' && !inBackticks) {
            cells += current.toString().trim()
            current.clear()
            i++
        } else {
            current.append(ch)
            i++
        }
    }
    cells += current.toString().trim()
    return cells
}

private fun normalizeRowCells(rawCells: List<String>, colCount: Int): List<String> {
    var cells = rawCells
    if (cells.size > colCount && cells.firstOrNull()?.isEmpty() == true) {
        cells = cells.drop(1)
    }
    if (cells.size > colCount && cells.lastOrNull()?.isEmpty() == true) {
        cells = cells.dropLast(1)
    }
    return when {
        cells.size == colCount -> cells
        cells.size < colCount -> cells + List(colCount - cells.size) { "" }
        else -> cells.take(colCount - 1) + listOf(cells.drop(colCount - 1).joinToString(" | "))
    }
}

private fun parseColumnAlignment(dividerCell: String): TableAlignment {
    val t = dividerCell.trim()
    val startsColon = t.startsWith(":")
    val endsColon = t.endsWith(":")
    return when {
        startsColon && endsColon -> TableAlignment.CENTER
        endsColon -> TableAlignment.RIGHT
        startsColon -> TableAlignment.LEFT
        else -> TableAlignment.DEFAULT
    }
}

internal fun parseInlineMarkdown(
    text: String,
    codeBg: Color = Color.Transparent,
    codeFg: Color = Color.Unspecified,
    linkColor: Color = Color.Blue,
    isRtlLine: Boolean = false,
    baseFontSize: TextUnit = 15.sp
): AnnotatedString = buildAnnotatedString {
    appendFormattedInlineSpan(
        text = text,
        codeBg = codeBg,
        codeFg = codeFg,
        linkColor = linkColor,
        isRtlLine = isRtlLine,
        baseFontSize = baseFontSize
    )
}

private val BARE_URL_REGEX = Regex("""https?://[^\s<>\u2066\u2069"']+""")

private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

private fun isValidOpeningEmphasis(text: String, startIndex: Int, markerLength: Int): Boolean {
    val after = startIndex + markerLength
    if (after >= text.length || text[after].isWhitespace()) return false
    // Underscores inside snake_case identifiers should not trigger bold/italic
    if (text[startIndex] == '_' && startIndex > 0 && isWordChar(text[startIndex - 1])) {
        return false
    }
    return true
}

private fun findClosingEmphasis(text: String, searchFrom: Int, delimiter: String): Int {
    val isUnderscore = delimiter.startsWith('_')
    var idx = searchFrom
    while (idx <= text.length - delimiter.length) {
        val hit = text.indexOf(delimiter, idx)
        if (hit < 0) return -1
        if (hit > searchFrom && text[hit - 1] == '\\') {
            idx = hit + 1
            continue
        }
        val prevIsSpace = hit > 0 && text[hit - 1].isWhitespace()
        val nextIdx = hit + delimiter.length
        val insideWord = isUnderscore && nextIdx < text.length && isWordChar(text[nextIdx])
        if (!prevIsSpace && !insideWord) {
            return hit
        }
        idx = hit + 1
    }
    return -1
}

private fun matchMarkdownLinkAt(text: String, startIndex: Int): Triple<String, String, Int>? {
    if (startIndex >= text.length || text[startIndex] != '[') return null
    var i = startIndex + 1
    var bracketDepth = 1
    while (i < text.length && bracketDepth > 0) {
        val ch = text[i]
        if (ch == '\\') {
            i += 2
            continue
        }
        if (ch == '[') bracketDepth++
        else if (ch == ']') bracketDepth--
        i++
    }
    if (bracketDepth != 0) return null
    val closeBracket = i - 1
    if (closeBracket + 1 >= text.length || text[closeBracket + 1] != '(') return null

    var j = closeBracket + 2
    var parenDepth = 1
    while (j < text.length && parenDepth > 0) {
        val ch = text[j]
        if (ch == '\\') {
            j += 2
            continue
        }
        if (ch == '(') parenDepth++
        else if (ch == ')') parenDepth--
        j++
    }
    if (parenDepth != 0) return null
    val label = text.substring(startIndex + 1, closeBracket)
    val rawUrl = text.substring(closeBracket + 2, j - 1).trim()
    if (label.isEmpty() || rawUrl.isEmpty() || rawUrl.any { it.isWhitespace() }) return null
    return Triple(label, rawUrl, j)
}

private fun isNavigableUrl(url: String): Boolean {
    val lower = url.lowercase(Locale.ROOT)
    return lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")
}

private fun AnnotatedString.Builder.appendFormattedInlineSpan(
    text: String,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color,
    isRtlLine: Boolean,
    baseFontSize: TextUnit
) {
    val plainBuffer = StringBuilder()

    fun flushPlain() {
        if (plainBuffer.isEmpty()) return
        val chunk = BidiTextHelper.normalizeHtmlArtifacts(plainBuffer.toString())
        plainBuffer.clear()
        append(BidiTextHelper.isolateLtrRuns(chunk, isRtlLine))
    }

    var i = 0
    while (i < text.length) {
        // 1. Inline code span `...`
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                flushPlain()
                val codeContent = " ${text.substring(i + 1, end)} "
                withStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        background = codeBg,
                        color = codeFg
                    )
                ) {
                    append(if (isRtlLine) "\u2066$codeContent\u2069" else codeContent)
                }
                i = end + 1
                continue
            }
        }

        // 2. Inline LaTeX math \(...\) or $...$
        val mathMatch = LatexMathFormatter.matchInlineMathAt(text, i)
        if (mathMatch != null) {
            flushPlain()
            val formatted = LatexMathFormatter.formatAnnotatedMath(
                latex = mathMatch.first,
                baseFontSize = baseFontSize
            )
            if (isRtlLine) append("\u2066")
            append(formatted)
            if (isRtlLine) append("\u2069")
            i = mathMatch.second
            continue
        }

        // 3. Escaped markdown symbols (\*, \_, \`, \[, \], \\, \~, \|, \#, \$)
        if (text[i] == '\\' && i + 1 < text.length && text[i + 1] in setOf('*', '_', '`', '[', ']', '\\', '~', '|', '#', '$')) {
            plainBuffer.append(text[i + 1])
            i += 2
            continue
        }

        // 4. Markdown links [label](https://...)
        if (text[i] == '[') {
            val linkMatch = matchMarkdownLinkAt(text, i)
            if (linkMatch != null) {
                val (label, url, nextIdx) = linkMatch
                if (isNavigableUrl(url)) {
                    flushPlain()
                    val linkStyle = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium
                    )
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(style = linkStyle)
                        )
                    ) {
                        appendFormattedInlineSpan(
                            text = label,
                            codeBg = codeBg,
                            codeFg = codeFg,
                            linkColor = linkColor,
                            isRtlLine = isRtlLine,
                            baseFontSize = baseFontSize
                        )
                    }
                    i = nextIdx
                    continue
                }
            }
        }

        // 5. Bare URLs http(s)://...
        if (text.startsWith("http://", i) || text.startsWith("https://", i)) {
            val urlMatch = BARE_URL_REGEX.matchAt(text, i)
            if (urlMatch != null) {
                val cleanUrl = urlMatch.value.trimEnd('.', ',', ';', ':', ')', ']', '!', '?')
                if (cleanUrl.length > 8) {
                    flushPlain()
                    val linkStyle = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    )
                    withLink(
                        LinkAnnotation.Url(
                            url = cleanUrl,
                            styles = TextLinkStyles(style = linkStyle)
                        )
                    ) {
                        append(if (isRtlLine) "\u2066$cleanUrl\u2069" else cleanUrl)
                    }
                    i += cleanUrl.length
                    continue
                }
            }
        }

        // 6. Emphasis & Strikethrough: ***, ___, **, __, ~~, *, _
        when {
            (text.startsWith("***", i) || text.startsWith("___", i)) &&
                isValidOpeningEmphasis(text, i, 3) -> {
                val delim = text.substring(i, i + 3)
                val end = findClosingEmphasis(text, i + 3, delim)
                if (end > i + 3) {
                    flushPlain()
                    val inner = text.substring(i + 3, end)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                        appendFormattedInlineSpan(inner, codeBg, codeFg, linkColor, isRtlLine, baseFontSize)
                    }
                    i = end + 3
                } else {
                    plainBuffer.append(delim)
                    i += 3
                }
            }

            (text.startsWith("**", i) || text.startsWith("__", i)) &&
                isValidOpeningEmphasis(text, i, 2) -> {
                val delim = text.substring(i, i + 2)
                val end = findClosingEmphasis(text, i + 2, delim)
                if (end > i + 2) {
                    flushPlain()
                    val inner = text.substring(i + 2, end)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        if (inner.indexOf('$') < 0 &&
                            inner.indexOf("\\(") < 0 &&
                            inner.indexOf('`') < 0 &&
                            inner.indexOf('*') < 0 &&
                            inner.indexOf('_') < 0 &&
                            inner.indexOf('[') < 0 &&
                            inner.indexOf('~') < 0 &&
                            !inner.contains("http")
                        ) {
                            append(BidiTextHelper.wrapLtrSpan(BidiTextHelper.normalizeHtmlArtifacts(inner), isRtlLine))
                        } else {
                            appendFormattedInlineSpan(inner, codeBg, codeFg, linkColor, isRtlLine, baseFontSize)
                        }
                    }
                    i = end + 2
                } else {
                    plainBuffer.append(delim)
                    i += 2
                }
            }

            text.startsWith("~~", i) && isValidOpeningEmphasis(text, i, 2) -> {
                val end = findClosingEmphasis(text, i + 2, "~~")
                if (end > i + 2) {
                    flushPlain()
                    val inner = text.substring(i + 2, end)
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        appendFormattedInlineSpan(inner, codeBg, codeFg, linkColor, isRtlLine, baseFontSize)
                    }
                    i = end + 2
                } else {
                    plainBuffer.append("~~")
                    i += 2
                }
            }

            (text[i] == '*' || text[i] == '_') && isValidOpeningEmphasis(text, i, 1) -> {
                val delim = text[i].toString()
                val end = findClosingEmphasis(text, i + 1, delim)
                if (end > i + 1) {
                    flushPlain()
                    val inner = text.substring(i + 1, end)
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        if (inner.indexOf('$') < 0 &&
                            inner.indexOf("\\(") < 0 &&
                            inner.indexOf('`') < 0 &&
                            inner.indexOf('[') < 0 &&
                            !inner.contains("http")
                        ) {
                            append(BidiTextHelper.wrapLtrSpan(BidiTextHelper.normalizeHtmlArtifacts(inner), isRtlLine))
                        } else {
                            appendFormattedInlineSpan(inner, codeBg, codeFg, linkColor, isRtlLine, baseFontSize)
                        }
                    }
                    i = end + 1
                } else {
                    plainBuffer.append(delim)
                    i++
                }
            }

            else -> {
                plainBuffer.append(text[i])
                i++
            }
        }
    }
    flushPlain()
}
