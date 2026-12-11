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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.BidiTextHelper
import com.example.util.LatexMathFormatter
import com.example.util.MathDisplayNode
import java.util.Locale

internal enum class TableAlignment {
    DEFAULT,
    LEFT,
    CENTER,
    RIGHT
}

internal sealed class MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
    data class MathBlock(val latex: String) : MarkdownBlock()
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

                    is MarkdownBlock.MathBlock -> {
                        MathFormulaCard(
                            latex = block.latex,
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
                                        line.trimStart().startsWith("> ") -> {
                                            val quoteText = line.trimStart().removePrefix("> ")
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(3.dp)
                                                        .fillMaxHeight()
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                                BidiMarkdownParagraph(
                                                    raw = quoteText,
                                                    isRtlLine = isRtlLine,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        textDirection = textDir,
                                                        textAlign = TextAlign.Start
                                                    ),
                                                    color = textColor.copy(alpha = 0.9f),
                                                    codeBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    codeFg = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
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
    val isRtlCell = BidiTextHelper.isRtlLine(raw, isRtlTable)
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
            fontWeight = FontWeight.SemiBold,
            lineHeight = 20.sp,
            textDirection = cellTextDir,
            textAlign = resolvedAlign
        )
    } else {
        MaterialTheme.typography.bodyMedium.copy(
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
                raw = raw,
                isRtlLine = isRtlCell,
                style = baseStyle,
                color = textColor,
                codeBg = MaterialTheme.colorScheme.surfaceContainerHighest,
                codeFg = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun visibleLengthForColumn(raw: String): Int {
    return raw
        .replace("**", "")
        .replace("`", "")
        .replace(Regex("""\\(left|right|big|Big|bigg|Bigg)\b"""), "")
        .trim()
        .length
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
    val annotated = remember(raw, isRtlLine, codeBg, codeFg, style.fontSize) {
        parseInlineMarkdown(
            text = raw,
            codeBg = codeBg,
            codeFg = codeFg,
            isRtlLine = isRtlLine,
            baseFontSize = if (style.fontSize != androidx.compose.ui.unit.TextUnit.Unspecified) {
                style.fontSize
            } else {
                15.sp
            }
        )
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

        // 1. Fenced code block ```
        if (trimmed.startsWith("```")) {
            flushText()
            val codeLang = trimmed.removePrefix("```").trim()
            val codeAcc = mutableListOf<String>()
            idx++
            while (idx < lines.size && !lines[idx].trim().startsWith("```")) {
                codeAcc += lines[idx]
                idx++
            }
            if (idx < lines.size && lines[idx].trim().startsWith("```")) {
                idx++
            }
            blocks += MarkdownBlock.CodeBlock(codeLang, codeAcc.joinToString("\n"))
            continue
        }

        // 2. Display math block \[ ... \] or $$ ... $$ or \begin{equation|align|...}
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

        val beginEnvMatch = Regex("""^\\begin\{(equation\*?|align\*?|aligned|gather\*?|pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix|matrix|cases)\}(.*)$""")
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

        // 4. Horizontal rule (---, ***, ___)
        if (isHorizontalRule(trimmed)) {
            flushText()
            blocks += MarkdownBlock.DividerBlock
            idx++
            continue
        }

        // 5. Regular text line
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
    while (i < working.length) {
        val ch = working[i]
        if (ch == '\\' && i + 1 < working.length && working[i + 1] == '|') {
            current.append('|')
            i += 2
        } else if (ch == '|') {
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

private fun parseInlineMarkdown(
    text: String,
    codeBg: Color,
    codeFg: Color,
    isRtlLine: Boolean = false,
    baseFontSize: androidx.compose.ui.unit.TextUnit = 15.sp
): AnnotatedString = buildAnnotatedString {
    appendFormattedInlineSpan(
        text = text,
        codeBg = codeBg,
        codeFg = codeFg,
        isRtlLine = isRtlLine,
        baseFontSize = baseFontSize
    )
}

private fun AnnotatedString.Builder.appendFormattedInlineSpan(
    text: String,
    codeBg: Color,
    codeFg: Color,
    isRtlLine: Boolean,
    baseFontSize: androidx.compose.ui.unit.TextUnit
) {
    val plainBuffer = StringBuilder()

    fun flushPlain() {
        if (plainBuffer.isEmpty()) return
        val chunk = plainBuffer.toString()
        plainBuffer.clear()
        append(BidiTextHelper.isolateLtrRuns(chunk, isRtlLine))
    }

    var i = 0
    while (i < text.length) {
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

        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    flushPlain()
                    val inner = text.substring(i + 2, end)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        if (inner.indexOf('$') < 0 && inner.indexOf("\\(") < 0 && inner.indexOf('`') < 0 && inner.indexOf('*') < 0) {
                            append(BidiTextHelper.wrapLtrSpan(inner, isRtlLine))
                        } else {
                            appendFormattedInlineSpan(
                                text = inner,
                                codeBg = codeBg,
                                codeFg = codeFg,
                                isRtlLine = isRtlLine,
                                baseFontSize = baseFontSize
                            )
                        }
                    }
                    i = end + 2
                } else {
                    plainBuffer.append("**")
                    i += 2
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    flushPlain()
                    val inner = text.substring(i + 1, end)
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        if (inner.indexOf('$') < 0 && inner.indexOf("\\(") < 0 && inner.indexOf('`') < 0) {
                            append(BidiTextHelper.wrapLtrSpan(inner, isRtlLine))
                        } else {
                            appendFormattedInlineSpan(
                                text = inner,
                                codeBg = codeBg,
                                codeFg = codeFg,
                                isRtlLine = isRtlLine,
                                baseFontSize = baseFontSize
                            )
                        }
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
