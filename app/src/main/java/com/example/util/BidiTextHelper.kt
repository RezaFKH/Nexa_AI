package com.example.util

import androidx.compose.ui.unit.LayoutDirection

object BidiTextHelper {

    private const val LRI = '\u2066'
    private const val PDI = '\u2069'

    // Runs of Latin letters (and attached numbers/URLs/identifiers/punctuation bridging Latin tokens)
    private val LTR_RUN_REGEX = Regex(
        """[A-Za-z][A-Za-z0-9]*(?:[ \t_./:?&=@+#*,+~-]+(?=[A-Za-z0-9])[A-Za-z0-9]+)*"""
    )

    fun hasPersianScript(text: String): Boolean =
        text.any { ch ->
            ch in '\u0600'..'\u06FF' ||
                ch in '\u0750'..'\u077F' ||
                ch in '\u08A0'..'\u08FF' ||
                ch in '\uFB50'..'\uFDFF' ||
                ch in '\uFE70'..'\uFEFF'
        }

    fun hasLatinScript(text: String): Boolean =
        text.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' }

    fun isRtlLine(line: String, fallbackRtl: Boolean): Boolean = when {
        hasPersianScript(line) -> true
        hasLatinScript(line) -> false
        else -> fallbackRtl
    }

    fun layoutDirectionFor(isRtl: Boolean): LayoutDirection =
        if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    /**
     * Wraps embedded English/ASCII runs inside RTL text with Unicode LRI..PDI isolates
     * so multi-word English phrases, product names, numbers, and URLs read strictly LTR
     * without breaking surrounding Persian right-to-left sentence flow.
     */
    fun isolateLtrRuns(text: String, isRtlContext: Boolean): String {
        if (!isRtlContext || text.isEmpty() || !hasLatinScript(text)) return text
        if (text.indexOf(LRI) >= 0) return text
        return LTR_RUN_REGEX.replace(text) { match ->
            "$LRI${match.value}$PDI"
        }
    }

    fun wrapLtrSpan(text: String, isRtlContext: Boolean): String {
        if (!isRtlContext || text.isEmpty()) return text
        return if (!hasPersianScript(text) && (hasLatinScript(text) || text.any { it in '0'..'9' })) {
            "$LRI$text$PDI"
        } else {
            isolateLtrRuns(text, isRtlContext = true)
        }
    }
}
