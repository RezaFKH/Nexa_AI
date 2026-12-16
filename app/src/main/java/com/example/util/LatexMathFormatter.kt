package com.example.util

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

sealed class MathDisplayNode {
    data class TextRun(val content: String) : MathDisplayNode()
    data class Fraction(val numeratorLatex: String, val denominatorLatex: String) : MathDisplayNode()
    data class Matrix(val leftBracket: String, val rightBracket: String, val rows: List<List<String>>) : MathDisplayNode()
}

sealed class InlineSegment {
    data class Plain(val text: String) : InlineSegment()
    data class InlineMath(val latex: String) : InlineSegment()
}

object LatexMathFormatter {

    private const val LRI = "\u2066"
    private const val PDI = "\u2069"

    private val SIZE_PREFIX_COMMANDS = setOf(
        "left", "right",
        "big", "Big", "bigg", "Bigg",
        "bigl", "bigr", "bigm",
        "Bigl", "Bigr", "Bigm",
        "biggl", "biggr", "biggm",
        "Biggl", "Biggr", "Biggm",
        "displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle",
        "limits", "nolimits"
    )

    private val SPACE_COMMANDS = mapOf(
        "quad" to "  ",
        "qquad" to "    ",
        "," to "\u2009",
        ":" to " ",
        ";" to " ",
        " " to " ",
        "!" to "",
        "enspace" to " ",
        "thinspace" to "\u2009",
        "medspace" to " ",
        "thickspace" to " "
    )

    private val TEXT_WRAPPER_COMMANDS = setOf(
        "text", "textrm", "textup", "textsf", "texttt", "textbf", "textit",
        "mathrm", "mathbf", "boldsymbol", "mathit", "mathsf", "mathtt", "mathcal", "mathfrak",
        "operatorname", "operatorname*"
    )

    private val BOLD_WRAPPER_COMMANDS = setOf("mathbf", "textbf", "boldsymbol")
    private val ITALIC_WRAPPER_COMMANDS = setOf("mathit", "textit")

    private val SYMBOL_COMMANDS = mapOf(
        // Lowercase Greek
        "alpha" to "α",
        "beta" to "β",
        "gamma" to "γ",
        "delta" to "δ",
        "epsilon" to "ε",
        "varepsilon" to "ε",
        "zeta" to "ζ",
        "eta" to "η",
        "theta" to "θ",
        "vartheta" to "ϑ",
        "iota" to "ι",
        "kappa" to "κ",
        "varkappa" to "ϰ",
        "lambda" to "λ",
        "mu" to "μ",
        "nu" to "ν",
        "xi" to "ξ",
        "pi" to "π",
        "varpi" to "ϖ",
        "rho" to "ρ",
        "varrho" to "ϱ",
        "sigma" to "σ",
        "varsigma" to "ς",
        "tau" to "τ",
        "upsilon" to "υ",
        "phi" to "φ",
        "varphi" to "ϕ",
        "chi" to "χ",
        "psi" to "ψ",
        "omega" to "ω",

        // Uppercase Greek
        "Gamma" to "Γ",
        "Delta" to "Δ",
        "Theta" to "Θ",
        "Lambda" to "Λ",
        "Xi" to "Ξ",
        "Pi" to "Π",
        "Sigma" to "Σ",
        "Upsilon" to "Υ",
        "Phi" to "Φ",
        "Psi" to "Ψ",
        "Omega" to "Ω",

        // Operators & binary symbols
        "times" to "×",
        "cdot" to "·",
        "div" to "÷",
        "pm" to "±",
        "mp" to "∓",
        "ast" to "∗",
        "star" to "⋆",
        "circ" to "∘",
        "bullet" to "•",
        "oplus" to "⊕",
        "ominus" to "⊖",
        "otimes" to "⊗",
        "odot" to "⊙",
        "dagger" to "†",
        "ddagger" to "‡",
        "setminus" to "∖",
        "bmod" to " mod ",
        "mod" to " mod ",

        // Dots
        "ldots" to "…",
        "dots" to "…",
        "cdots" to "⋯",
        "dotsm" to "⋯",
        "dotsb" to "⋯",
        "dotsi" to "⋯",
        "dotso" to "…",
        "vdots" to "⋮",
        "ddots" to "⋱",
        "colon" to ":",

        // Relations
        "leq" to "≤",
        "le" to "≤",
        "geq" to "≥",
        "ge" to "≥",
        "neq" to "≠",
        "ne" to "≠",
        "approx" to "≈",
        "equiv" to "≡",
        "sim" to "∼",
        "simeq" to "≃",
        "cong" to "≅",
        "propto" to "∝",
        "ll" to "≪",
        "gg" to "≫",
        "prec" to "≺",
        "succ" to "≻",
        "preceq" to "⪯",
        "succeq" to "⪰",
        "asymp" to "≍",
        "doteq" to "≐",
        "models" to "⊨",
        "vdash" to "⊢",

        // Calculus, big operators, logic & sets
        "infty" to "∞",
        "partial" to "∂",
        "nabla" to "∇",
        "sum" to "∑",
        "prod" to "∏",
        "coprod" to "∐",
        "int" to "∫",
        "iint" to "∬",
        "iiint" to "∭",
        "oint" to "∮",
        "forall" to "∀",
        "exists" to "∃",
        "nexists" to "∄",
        "in" to "∈",
        "notin" to "∉",
        "ni" to "∋",
        "subset" to "⊂",
        "subseteq" to "⊆",
        "subsetneq" to "⊊",
        "nsubseteq" to "⊈",
        "supset" to "⊃",
        "supseteq" to "⊇",
        "supsetneq" to "⊋",
        "sqsubseteq" to "⊑",
        "sqsupseteq" to "⊒",
        "mid" to "∣",
        "nmid" to "∤",
        "cup" to "∪",
        "bigcup" to "⋃",
        "cap" to "∩",
        "bigcap" to "⋂",
        "emptyset" to "∅",
        "varnothing" to "∅",
        "land" to "∧",
        "wedge" to "∧",
        "lor" to "∨",
        "vee" to "∨",
        "neg" to "¬",
        "lnot" to "¬",
        "therefore" to "∴",
        "because" to "∵",
        "top" to "⊤",
        "bot" to "⊥",
        "perp" to "⊥",
        "parallel" to "∥",
        "angle" to "∠",
        "triangle" to "△",
        "square" to "□",
        "degree" to "°",
        "prime" to "′",
        "ell" to "ℓ",
        "hbar" to "ℏ",
        "Re" to "ℜ",
        "Im" to "ℑ",
        "aleph" to "ℵ",
        "checkmark" to "✓",

        // Arrows
        "to" to "→",
        "rightarrow" to "→",
        "longrightarrow" to "⟶",
        "leftarrow" to "←",
        "longleftarrow" to "⟵",
        "leftrightarrow" to "↔",
        "longleftrightarrow" to "⟷",
        "Rightarrow" to "⇒",
        "implies" to "⇒",
        "Leftarrow" to "⇐",
        "Leftrightarrow" to "⇔",
        "iff" to "⇔",
        "mapsto" to "↦",
        "longmapsto" to "⟼",
        "uparrow" to "↑",
        "downarrow" to "↓",
        "updownarrow" to "↕",

        // Delimiters
        "langle" to "⟨",
        "rangle" to "⟩",
        "lfloor" to "⌊",
        "rfloor" to "⌋",
        "lceil" to "⌈",
        "rceil" to "⌉",
        "{" to "{",
        "}" to "}",
        "|" to "‖",
        "%" to "%",
        "&" to "&",
        "$" to "$",
        "#" to "#",
        "_" to "_"
    )

    private val FUNCTION_COMMANDS = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc",
        "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
        "log", "ln", "lg", "exp", "lim", "limsup", "liminf",
        "sup", "inf", "max", "min", "argmax", "argmin", "arg",
        "det", "dim", "ker", "deg", "gcd", "lcm", "Pr", "Var", "Cov"
    )

    private val BLACKBOARD_MAP = mapOf(
        "R" to "ℝ",
        "N" to "ℕ",
        "Z" to "ℤ",
        "Q" to "ℚ",
        "C" to "ℂ",
        "E" to "𝔼",
        "P" to "ℙ",
        "F" to "𝔽",
        "H" to "ℍ",
        "I" to "𝕀",
        "1" to "𝟙"
    )

    private val COMBINING_ACCENTS = mapOf(
        "vec" to "\u20D7",
        "hat" to "\u0302",
        "widehat" to "\u0302",
        "bar" to "\u0304",
        "overline" to "\u0304",
        "tilde" to "\u0303",
        "widetilde" to "\u0303",
        "dot" to "\u0307",
        "ddot" to "\u0308"
    )

    private val SIMPLE_FRACTIONS = mapOf(
        ("1" to "2") to "½",
        ("1" to "3") to "⅓",
        ("2" to "3") to "⅔",
        ("1" to "4") to "¼",
        ("3" to "4") to "¾"
    )

    /**
     * If an inline LaTeX math expression (`\(...\)` or `$...$`) starts at [startIndex],
     * returns `(innerLatex, nextIndexAfterClosingDelimiter)`, otherwise null.
     */
    fun matchInlineMathAt(text: String, startIndex: Int): Pair<String, Int>? {
        if (startIndex >= text.length) return null
        if (text.startsWith("\\(", startIndex)) {
            val end = findClosingParenMath(text, startIndex + 2)
            if (end >= 0) {
                val inner = text.substring(startIndex + 2, end).trim()
                if (inner.isNotEmpty()) {
                    return inner to (end + 2)
                }
            }
            return null
        }
        if (text[startIndex] == '$' && (startIndex == 0 || text[startIndex - 1] != '\\')) {
            if (text.startsWith("$$", startIndex)) {
                val end = findClosingDoubleDollar(text, startIndex + 2)
                if (end >= 0) {
                    val inner = text.substring(startIndex + 2, end).trim()
                    if (inner.isNotEmpty()) {
                        return inner to (end + 2)
                    }
                }
                return null
            }
            val end = findClosingSingleDollar(text, startIndex + 1)
            if (end > startIndex + 1) {
                val inner = text.substring(startIndex + 1, end).trim()
                if (inner.isNotEmpty()) {
                    return inner to (end + 1)
                }
            }
        }
        return null
    }

    /**
     * Splits an inline line into alternating plain text and inline LaTeX math segments
     * (`\(...\)` and `$...$`). Escaped `\$` is preserved as plain text.
     */
    fun splitInlineMath(text: String): List<InlineSegment> {
        if (text.indexOf('\\') < 0 && text.indexOf('$') < 0) {
            return listOf(InlineSegment.Plain(text))
        }
        val segments = mutableListOf<InlineSegment>()
        val plain = StringBuilder()
        var i = 0

        fun flushPlain() {
            if (plain.isNotEmpty()) {
                segments += InlineSegment.Plain(plain.toString())
                plain.clear()
            }
        }

        while (i < text.length) {
            val matched = matchInlineMathAt(text, i)
            if (matched != null) {
                flushPlain()
                segments += InlineSegment.InlineMath(matched.first)
                i = matched.second
            } else {
                plain.append(text[i])
                i++
            }
        }
        flushPlain()
        return segments
    }

    private fun findClosingParenMath(text: String, start: Int): Int {
        var i = start
        while (i < text.length - 1) {
            if (text[i] == '\\' && text[i + 1] == ')') {
                return i
            }
            i++
        }
        return -1
    }

    private fun findClosingDoubleDollar(text: String, start: Int): Int {
        var i = start
        while (i < text.length - 1) {
            if (text[i] == '$' && text[i + 1] == '$' && (i == 0 || text[i - 1] != '\\')) {
                return i
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleDollar(text: String, start: Int): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\n' || ch == '\r') return -1
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '$') {
                val prevIsSpace = i > start && text[i - 1].isWhitespace()
                val nextIsDigit = i + 1 < text.length && text[i + 1].isDigit()
                if (!prevIsSpace && !nextIsDigit) {
                    val candidate = text.substring(start, i).trim()
                    if (candidate.isNotEmpty() && looksLikeMath(candidate)) {
                        return i
                    }
                }
                return -1
            }
            i++
        }
        return -1
    }

    private fun looksLikeMath(inner: String): Boolean {
        if (inner.any { it in setOf('\\', '^', '_', '=', '+', '<', '>', '{', '}', '(', ')', '[', ']') }) {
            return true
        }
        // Single variable or short symbol/expression like $x$, $n$, $a_1$, $k - 1$
        if (inner.length <= 24 && inner.any { it in 'A'..'Z' || it in 'a'..'z' }) {
            // Avoid accidentally matching plain currency ranges like "5 and 10"
            val startsWithDigitWord = inner.first().isDigit() && inner.contains(' ')
            return !startsWithDigitWord
        }
        return false
    }

    /**
     * Parses top-level display LaTeX into structural nodes (`Matrix`, `Fraction`, `TextRun`)
     * so display math blocks can render real stacked fractions and aligned matrices/cases.
     */
    fun parseDisplayNodes(rawLatex: String): List<MathDisplayNode> {
        val cleaned = unwrapEnvironment(rawLatex.trim())
        val matrixParsed = tryParseMatrixEnvironment(cleaned)
        if (matrixParsed != null) {
            return matrixParsed
        }

        val nodes = mutableListOf<MathDisplayNode>()
        val textAcc = StringBuilder()
        var i = 0

        fun flushText() {
            if (textAcc.isNotEmpty()) {
                nodes += MathDisplayNode.TextRun(textAcc.toString())
                textAcc.clear()
            }
        }

        while (i < cleaned.length) {
            if (cleaned[i] == '\\') {
                val cmdEnd = scanCommandEnd(cleaned, i + 1)
                val cmd = cleaned.substring(i + 1, cmdEnd)
                if (cmd == "frac" || cmd == "dfrac" || cmd == "tfrac" || cmd == "cfrac") {
                    val arg1 = readBracedOrSingleArg(cleaned, cmdEnd)
                    if (arg1 != null) {
                        val arg2 = readBracedOrSingleArg(cleaned, arg1.nextIndex)
                        if (arg2 != null) {
                            flushText()
                            nodes += MathDisplayNode.Fraction(arg1.value, arg2.value)
                            i = arg2.nextIndex
                            continue
                        }
                    }
                } else if (cmd == "begin") {
                    val envArg = readBracedOrSingleArg(cleaned, cmdEnd)
                    if (envArg != null && isMatrixEnvName(envArg.value)) {
                        val endTag = "\\end{${envArg.value}}"
                        val endIdx = cleaned.indexOf(endTag, envArg.nextIndex)
                        if (endIdx >= 0) {
                            val body = cleaned.substring(envArg.nextIndex, endIdx)
                            flushText()
                            nodes += buildMatrixNode(envArg.value, body)
                            i = endIdx + endTag.length
                            continue
                        }
                    }
                }
                textAcc.append(cleaned, i, cmdEnd)
                i = cmdEnd
            } else {
                textAcc.append(cleaned[i])
                i++
            }
        }
        flushText()
        return nodes
    }

    private fun unwrapEnvironment(latex: String): String {
        val envNames = listOf(
            "equation", "equation*",
            "align", "align*", "aligned",
            "gather", "gather*", "gathered",
            "split", "multline", "multline*",
            "eqnarray", "eqnarray*"
        )
        for (env in envNames) {
            val startTag = "\\begin{$env}"
            val endTag = "\\end{$env}"
            if (latex.startsWith(startTag) && latex.endsWith(endTag)) {
                return latex.removePrefix(startTag).removeSuffix(endTag)
                    .replace("&=", "=")
                    .replace(" & ", " ")
                    .trim()
            }
        }
        return latex
    }

    private fun isMatrixEnvName(env: String): Boolean =
        env in setOf("pmatrix", "bmatrix", "Bmatrix", "vmatrix", "Vmatrix", "matrix", "smallmatrix", "cases", "array")

    private fun tryParseMatrixEnvironment(latex: String): List<MathDisplayNode>? {
        val trimmed = latex.trim()
        val match = Regex("""^\\begin\{([A-Za-z]+)\}([\s\S]*?)\\end\{\1\}$""").matchEntire(trimmed)
            ?: return null
        val env = match.groupValues[1]
        if (!isMatrixEnvName(env)) return null
        return listOf(buildMatrixNode(env, match.groupValues[2]))
    }

    private fun buildMatrixNode(env: String, rawBody: String): MathDisplayNode.Matrix {
        val (left, right) = when (env) {
            "pmatrix" -> "(" to ")"
            "bmatrix" -> "[" to "]"
            "Bmatrix" -> "{" to "}"
            "vmatrix" -> "|" to "|"
            "Vmatrix" -> "‖" to "‖"
            "cases" -> "{" to ""
            else -> "" to ""
        }
        var body = rawBody.trim()
        // For \begin{array}{lcc}, strip column alignment spec block
        if (env == "array") {
            val colSpec = readBracedOrSingleArg(body, 0)
            if (colSpec != null) {
                body = body.substring(colSpec.nextIndex).trim()
            }
        }
        val rawRows = body.split(Regex("""\\\\""")).map { it.trim() }.filter { it.isNotEmpty() }
        val rows = rawRows.map { row ->
            row.split('&').map { cell -> cell.trim() }
        }
        return MathDisplayNode.Matrix(left, right, rows)
    }

    /**
     * Converts a LaTeX math expression into a rich AnnotatedString with proper Unicode symbols,
     * clean parentheses/brackets, and styled BaselineShift subscripts/superscripts.
     */
    fun formatAnnotatedMath(
        latex: String,
        baseFontSize: TextUnit = 15.sp,
        italicizeVariables: Boolean = false
    ): AnnotatedString = buildAnnotatedString {
        appendFormattedLatex(
            latex = latex,
            baseFontSize = baseFontSize,
            italicizeVariables = italicizeVariables,
            currentShift = BaselineShift.None
        )
    }

    /**
     * Plain-text fallback for tests or contexts that accept a String.
     */
    fun formatPlainReadableMath(latex: String): String =
        formatAnnotatedMath(latex).text

    /**
     * Replaces inline math segments in plain text lines (such as ThinkingAccordion lines)
     * with readable Unicode + LTR-isolated math strings.
     */
    fun formatInlineTextWithMath(text: String, isRtlContext: Boolean): String {
        val segments = splitInlineMath(text)
        if (segments.size == 1 && segments[0] is InlineSegment.Plain) {
            return BidiTextHelper.isolateLtrRuns(text, isRtlContext)
        }
        return buildString {
            for (seg in segments) {
                when (seg) {
                    is InlineSegment.Plain -> append(BidiTextHelper.isolateLtrRuns(seg.text, isRtlContext))
                    is InlineSegment.InlineMath -> {
                        val readable = formatPlainReadableMath(seg.latex)
                        if (isRtlContext) append(LRI).append(readable).append(PDI) else append(readable)
                    }
                }
            }
        }
    }

    private fun AnnotatedString.Builder.appendFormattedLatex(
        latex: String,
        baseFontSize: TextUnit,
        italicizeVariables: Boolean,
        currentShift: BaselineShift
    ) {
        val src = normalizeWhitespaceAndBreaks(latex)
        var i = 0
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '\\' -> {
                    if (i + 1 >= src.length) {
                        i++
                        continue
                    }
                    // Line break `\\`
                    if (src[i + 1] == '\\') {
                        append("\n")
                        i += 2
                        continue
                    }
                    // Escaped single non-letter symbol e.g. \{ \} \, \; \! \: \| \% \$
                    val next = src[i + 1]
                    if (!next.isLetter()) {
                        val single = next.toString()
                        val replacement = SPACE_COMMANDS[single] ?: SYMBOL_COMMANDS[single] ?: single
                        append(replacement)
                        i += 2
                        continue
                    }

                    val cmdEnd = scanCommandEnd(src, i + 1)
                    val cmd = src.substring(i + 1, cmdEnd)
                    i = cmdEnd

                    when {
                        cmd in SIZE_PREFIX_COMMANDS -> {
                            // Consume optional delimiter right after \left / \right if it's `.`
                            if (cmd == "left" || cmd == "right") {
                                while (i < src.length && src[i] == ' ') i++
                                if (i < src.length && src[i] == '.') {
                                    i++
                                }
                            }
                        }
                        cmd in SPACE_COMMANDS -> {
                            append(SPACE_COMMANDS[cmd] ?: " ")
                        }
                        cmd == "frac" || cmd == "dfrac" || cmd == "tfrac" || cmd == "cfrac" -> {
                            val num = readBracedOrSingleArg(src, i)
                            val den = if (num != null) readBracedOrSingleArg(src, num.nextIndex) else null
                            if (num != null && den != null) {
                                i = den.nextIndex
                                val simpleVulgar = SIMPLE_FRACTIONS[num.value.trim() to den.value.trim()]
                                if (simpleVulgar != null && currentShift == BaselineShift.None) {
                                    append(simpleVulgar)
                                } else {
                                    val numText = formatPlainReadableMath(num.value)
                                    val denText = formatPlainReadableMath(den.value)
                                    val wrapNum = needsFractionParens(numText)
                                    val wrapDen = needsFractionParens(denText)
                                    if (wrapNum) append("(")
                                    appendFormattedLatex(num.value, baseFontSize, italicizeVariables, currentShift)
                                    if (wrapNum) append(")")
                                    append("/")
                                    if (wrapDen) append("(")
                                    appendFormattedLatex(den.value, baseFontSize, italicizeVariables, currentShift)
                                    if (wrapDen) append(")")
                                }
                            }
                        }
                        cmd == "binom" || cmd == "dbinom" || cmd == "tbinom" -> {
                            val nArg = readBracedOrSingleArg(src, i)
                            val kArg = if (nArg != null) readBracedOrSingleArg(src, nArg.nextIndex) else null
                            if (nArg != null && kArg != null) {
                                i = kArg.nextIndex
                                append("C(")
                                appendFormattedLatex(nArg.value, baseFontSize, italicizeVariables, currentShift)
                                append(", ")
                                appendFormattedLatex(kArg.value, baseFontSize, italicizeVariables, currentShift)
                                append(")")
                            }
                        }
                        cmd == "sqrt" -> {
                            var degArg: String? = null
                            var cur = skipSpaces(src, i)
                            if (cur < src.length && src[cur] == '[') {
                                val close = findMatchingBracket(src, cur, '[', ']')
                                if (close > cur) {
                                    degArg = src.substring(cur + 1, close)
                                    cur = close + 1
                                }
                            }
                            val rad = readBracedOrSingleArg(src, cur)
                            if (rad != null) {
                                i = rad.nextIndex
                                if (!degArg.isNullOrBlank()) {
                                    withStyle(
                                        SpanStyle(
                                            baselineShift = BaselineShift.Superscript,
                                            fontSize = baseFontSize * 0.72f
                                        )
                                    ) {
                                        appendFormattedLatex(degArg, baseFontSize * 0.72f, italicizeVariables, BaselineShift.Superscript)
                                    }
                                }
                                append("√")
                                val plainRad = formatPlainReadableMath(rad.value)
                                val needsParens = plainRad.length > 1
                                if (needsParens) append("(")
                                appendFormattedLatex(rad.value, baseFontSize, italicizeVariables, currentShift)
                                if (needsParens) append(")")
                            } else {
                                append("√")
                            }
                        }
                        cmd == "mathbb" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                val key = arg.value.trim()
                                val mapped = BLACKBOARD_MAP[key]
                                if (mapped != null) {
                                    append(mapped)
                                } else {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                        appendFormattedLatex(key, baseFontSize, false, currentShift)
                                    }
                                }
                            }
                        }
                        cmd in COMBINING_ACCENTS -> {
                            val arg = readBracedOrSingleArg(src, i)
                            val mark = COMBINING_ACCENTS[cmd] ?: ""
                            if (arg != null) {
                                i = arg.nextIndex
                                val innerPlain = formatPlainReadableMath(arg.value).trim()
                                if (innerPlain.length == 1) {
                                    append(innerPlain)
                                    append(mark)
                                } else {
                                    appendFormattedLatex(arg.value, baseFontSize, italicizeVariables, currentShift)
                                    if (cmd == "vec") append("⃗")
                                }
                            }
                        }
                        cmd == "overset" || cmd == "stackrel" -> {
                            val topArg = readBracedOrSingleArg(src, i)
                            val baseArg = if (topArg != null) readBracedOrSingleArg(src, topArg.nextIndex) else null
                            if (topArg != null && baseArg != null) {
                                i = baseArg.nextIndex
                                val supSize = baseFontSize * 0.72f
                                appendFormattedLatex(baseArg.value, baseFontSize, italicizeVariables, currentShift)
                                withStyle(
                                    SpanStyle(
                                        baselineShift = BaselineShift.Superscript,
                                        fontSize = supSize
                                    )
                                ) {
                                    appendFormattedLatex(topArg.value, supSize, italicizeVariables, BaselineShift.Superscript)
                                }
                            }
                        }
                        cmd == "underset" -> {
                            val botArg = readBracedOrSingleArg(src, i)
                            val baseArg = if (botArg != null) readBracedOrSingleArg(src, botArg.nextIndex) else null
                            if (botArg != null && baseArg != null) {
                                i = baseArg.nextIndex
                                val subSize = baseFontSize * 0.72f
                                appendFormattedLatex(baseArg.value, baseFontSize, italicizeVariables, currentShift)
                                withStyle(
                                    SpanStyle(
                                        baselineShift = BaselineShift.Subscript,
                                        fontSize = subSize
                                    )
                                ) {
                                    appendFormattedLatex(botArg.value, subSize, italicizeVariables, BaselineShift.Subscript)
                                }
                            }
                        }
                        cmd == "xrightarrow" || cmd == "xleftarrow" -> {
                            val labelArg = readBracedOrSingleArg(src, i)
                            val arrow = if (cmd == "xrightarrow") "→" else "←"
                            if (labelArg != null) {
                                i = labelArg.nextIndex
                                append(" ")
                                append(arrow)
                                if (labelArg.value.isNotBlank()) {
                                    val supSize = baseFontSize * 0.72f
                                    withStyle(
                                        SpanStyle(
                                            baselineShift = BaselineShift.Superscript,
                                            fontSize = supSize
                                        )
                                    ) {
                                        appendFormattedLatex(labelArg.value, supSize, italicizeVariables, BaselineShift.Superscript)
                                    }
                                }
                                append(" ")
                            } else {
                                append(" $arrow ")
                            }
                        }
                        cmd == "boxed" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                append("[ ")
                                appendFormattedLatex(arg.value, baseFontSize, italicizeVariables, currentShift)
                                append(" ]")
                            }
                        }
                        cmd == "cancel" || cmd == "bcancel" || cmd == "xcancel" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                appendFormattedLatex(arg.value, baseFontSize, italicizeVariables, currentShift)
                            }
                        }
                        cmd == "ce" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                appendFormattedChemistry(arg.value, baseFontSize)
                            }
                        }
                        cmd == "phantom" || cmd == "hphantom" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                append(" ")
                            }
                        }
                        cmd in TEXT_WRAPPER_COMMANDS -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                                val style = when {
                                    cmd in BOLD_WRAPPER_COMMANDS -> SpanStyle(fontWeight = FontWeight.SemiBold)
                                    cmd in ITALIC_WRAPPER_COMMANDS -> SpanStyle(fontStyle = FontStyle.Italic)
                                    else -> SpanStyle(fontStyle = FontStyle.Normal)
                                }
                                withStyle(style) {
                                    append(arg.value)
                                }
                            }
                        }
                        cmd in FUNCTION_COMMANDS -> {
                            withStyle(SpanStyle(fontStyle = FontStyle.Normal)) {
                                append(cmd)
                            }
                        }
                        cmd in SYMBOL_COMMANDS -> {
                            append(SYMBOL_COMMANDS[cmd] ?: cmd)
                        }
                        cmd == "begin" || cmd == "end" -> {
                            val arg = readBracedOrSingleArg(src, i)
                            if (arg != null) {
                                i = arg.nextIndex
                            }
                        }
                        else -> {
                            append(cmd)
                        }
                    }
                }
                ch == '_' || ch == '^' -> {
                    val isSub = ch == '_'
                    val arg = readBracedOrSingleArg(src, i + 1)
                    if (arg != null) {
                        i = arg.nextIndex
                        val targetShift = if (isSub) BaselineShift.Subscript else BaselineShift.Superscript
                        val subSize = baseFontSize * 0.72f
                        withStyle(
                            SpanStyle(
                                baselineShift = targetShift,
                                fontSize = subSize
                            )
                        ) {
                            appendFormattedLatex(
                                latex = arg.value,
                                baseFontSize = subSize,
                                italicizeVariables = italicizeVariables,
                                currentShift = targetShift
                            )
                        }
                    } else {
                        append(ch)
                        i++
                    }
                }
                ch == '{' || ch == '}' -> {
                    // Unwrapped grouping braces in math
                    i++
                }
                else -> {
                    if (italicizeVariables && ch in 'A'..'Z' || italicizeVariables && ch in 'a'..'z') {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(ch)
                        }
                    } else {
                        append(ch)
                    }
                    i++
                }
            }
        }
    }

    private fun AnnotatedString.Builder.appendFormattedChemistry(
        raw: String,
        baseFontSize: TextUnit
    ) {
        val cleaned = raw
            .replace("<->", "↔")
            .replace("<=>", "⇌")
            .replace("->", "→")
            .replace("<-", "←")
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            val prev = if (i > 0) cleaned[i - 1] else ' '
            if (ch.isDigit() && (prev.isLetter() || prev == ')' || prev == ']')) {
                val start = i
                while (i < cleaned.length && cleaned[i].isDigit()) i++
                withStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Subscript,
                        fontSize = baseFontSize * 0.72f
                    )
                ) {
                    append(cleaned.substring(start, i))
                }
            } else if (ch == '^') {
                val arg = readBracedOrSingleArg(cleaned, i + 1)
                if (arg != null) {
                    i = arg.nextIndex
                    withStyle(
                        SpanStyle(
                            baselineShift = BaselineShift.Superscript,
                            fontSize = baseFontSize * 0.72f
                        )
                    ) {
                        append(arg.value)
                    }
                } else {
                    append(ch)
                    i++
                }
            } else {
                append(ch)
                i++
            }
        }
    }

    private fun normalizeWhitespaceAndBreaks(raw: String): String {
        return raw.trim()
            .replace(Regex("""[ \t]+"""), " ")
    }

    private fun needsFractionParens(text: String): Boolean {
        val t = text.trim()
        if (t.length <= 1) return false
        return t.any { it in setOf('+', '-', ' ', '×', '·', '/') }
    }

    private fun skipSpaces(text: String, start: Int): Int {
        var idx = start
        while (idx < text.length && text[idx].isWhitespace()) idx++
        return idx
    }

    private fun scanCommandEnd(text: String, start: Int): Int {
        var idx = start
        while (idx < text.length && text[idx].isLetter()) idx++
        if (idx < text.length && text[idx] == '*') idx++
        return idx
    }

    private data class ParsedArg(val value: String, val nextIndex: Int)

    private fun readBracedOrSingleArg(text: String, start: Int): ParsedArg? {
        val idx = skipSpaces(text, start)
        if (idx >= text.length) return null
        return if (text[idx] == '{') {
            val close = findMatchingBracket(text, idx, '{', '}')
            if (close > idx) {
                ParsedArg(text.substring(idx + 1, close), close + 1)
            } else {
                ParsedArg(text.substring(idx + 1), text.length)
            }
        } else if (text[idx] == '\\') {
            val cmdEnd = scanCommandEnd(text, idx + 1)
            if (cmdEnd > idx + 1) {
                ParsedArg(text.substring(idx, cmdEnd), cmdEnd)
            } else if (idx + 1 < text.length) {
                ParsedArg(text.substring(idx, idx + 2), idx + 2)
            } else {
                null
            }
        } else {
            ParsedArg(text[idx].toString(), idx + 1)
        }
    }

    private fun findMatchingBracket(text: String, openIndex: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        var i = openIndex
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == openChar) {
                depth++
            } else if (c == closeChar) {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }
}
