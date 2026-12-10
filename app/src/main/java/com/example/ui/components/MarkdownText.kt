package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.BidiTextHelper
import java.util.Locale

private sealed class MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    selectable: Boolean = true
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val dominantRtl = remember(markdown) { BidiTextHelper.hasPersianScript(markdown) }
    val clipboard = LocalClipboardManager.current

    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.CodeBlock -> {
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
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = block.language.ifBlank { "code" }.uppercase(Locale.ROOT),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    IconButton(
                                        onClick = { clipboard.setText(AnnotatedString(block.code)) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = stringResource(R.string.copy_code_desc),
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = block.code,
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

                    is MarkdownBlock.TextBlock -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            block.lines.forEach { line ->
                                if (line.isBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    return@forEach
                                }
                                val isRtlLine = BidiTextHelper.isRtlLine(line, dominantRtl)
                                val dir = BidiTextHelper.layoutDirectionFor(isRtlLine)
                                val textDir = if (isRtlLine) TextDirection.Rtl else TextDirection.Ltr

                                CompositionLocalProvider(LocalLayoutDirection provides dir) {
                                    when {
                                        line.startsWith("### ") -> {
                                            BidiMarkdownParagraph(
                                                raw = line.removePrefix("### "),
                                                isRtlLine = isRtlLine,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    textDirection = textDir,
                                                    textAlign = TextAlign.Start
                                                ),
                                                color = textColor,
                                                codeBg = MaterialTheme.colorScheme.primaryContainer,
                                                codeFg = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp)
                                            )
                                        }
                                        line.startsWith("## ") -> {
                                            BidiMarkdownParagraph(
                                                raw = line.removePrefix("## "),
                                                isRtlLine = isRtlLine,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    textDirection = textDir,
                                                    textAlign = TextAlign.Start
                                                ),
                                                color = textColor,
                                                codeBg = MaterialTheme.colorScheme.primaryContainer,
                                                codeFg = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 6.dp)
                                            )
                                        }
                                        line.startsWith("# ") -> {
                                            BidiMarkdownParagraph(
                                                raw = line.removePrefix("# "),
                                                isRtlLine = isRtlLine,
                                                style = MaterialTheme.typography.headlineSmall.copy(
                                                    textDirection = textDir,
                                                    textAlign = TextAlign.Start
                                                ),
                                                color = textColor,
                                                codeBg = MaterialTheme.colorScheme.primaryContainer,
                                                codeFg = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 6.dp)
                                            )
                                        }
                                        line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                                            val indent = line.takeWhile { it == ' ' }.length
                                            val bulletText = line.trimStart().drop(2)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = ((indent / 2) * 12).dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "•",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                BidiMarkdownParagraph(
                                                    raw = bulletText,
                                                    isRtlLine = isRtlLine,
                                                    style = MaterialTheme.typography.bodyLarge.copy(
                                                        textDirection = textDir,
                                                        textAlign = TextAlign.Start
                                                    ),
                                                    color = textColor,
                                                    codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    codeFg = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        else -> {
                                            BidiMarkdownParagraph(
                                                raw = line,
                                                isRtlLine = isRtlLine,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    textDirection = textDir,
                                                    textAlign = TextAlign.Start
                                                ),
                                                color = textColor,
                                                codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                codeFg = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.fillMaxWidth()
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
    }

    if (selectable) {
        SelectionContainer(modifier = modifier) {
            content()
        }
    } else {
        Column(modifier = modifier) {
            content()
        }
    }
}

@Composable
private fun BidiMarkdownParagraph(
    raw: String,
    isRtlLine: Boolean,
    style: TextStyle,
    color: Color,
    codeBg: Color,
    codeFg: Color,
    modifier: Modifier = Modifier
) {
    val annotated = remember(raw, isRtlLine, codeBg, codeFg) {
        parseInlineMarkdown(
            text = raw,
            codeBg = codeBg,
            codeFg = codeFg,
            isRtlLine = isRtlLine
        )
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier
    )
}

private fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val lines = input.lines()
    val blocks = mutableListOf<MarkdownBlock>()
    val textAcc = mutableListOf<String>()
    var inCode = false
    var codeLang = ""
    val codeAcc = mutableListOf<String>()

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                if (textAcc.isNotEmpty()) {
                    blocks += MarkdownBlock.TextBlock(textAcc.toList())
                    textAcc.clear()
                }
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeAcc.clear()
            } else {
                blocks += MarkdownBlock.CodeBlock(codeLang, codeAcc.joinToString("\n"))
                inCode = false
                codeLang = ""
                codeAcc.clear()
            }
        } else if (inCode) {
            codeAcc += line
        } else {
            textAcc += line
        }
    }
    if (inCode && codeAcc.isNotEmpty()) {
        blocks += MarkdownBlock.CodeBlock(codeLang, codeAcc.joinToString("\n"))
    }
    if (textAcc.isNotEmpty()) {
        blocks += MarkdownBlock.TextBlock(textAcc.toList())
    }
    return blocks
}

private fun parseInlineMarkdown(
    text: String,
    codeBg: Color,
    codeFg: Color,
    isRtlLine: Boolean = false
): AnnotatedString = buildAnnotatedString {
    val plainBuffer = StringBuilder()

    fun flushPlain() {
        if (plainBuffer.isEmpty()) return
        val chunk = plainBuffer.toString()
        plainBuffer.clear()
        append(BidiTextHelper.isolateLtrRuns(chunk, isRtlLine))
    }

    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    flushPlain()
                    val inner = text.substring(i + 2, end)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(BidiTextHelper.wrapLtrSpan(inner, isRtlLine))
                    }
                    i = end + 2
                } else {
                    plainBuffer.append("**")
                    i += 2
                }
            }
            text[i] == '`' -> {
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
                } else {
                    plainBuffer.append('`')
                    i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    flushPlain()
                    val inner = text.substring(i + 1, end)
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(BidiTextHelper.wrapLtrSpan(inner, isRtlLine))
                    }
                    i = end + 1
                } else {
                    plainBuffer.append('*')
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
