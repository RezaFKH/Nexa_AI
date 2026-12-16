package com.example.util

import androidx.compose.ui.unit.LayoutDirection

object BidiTextHelper {

    private const val LRI = '\u2066'
    private const val PDI = '\u2069'

    // Runs of Latin letters (and attached numbers/URLs/identifiers/punctuation bridging Latin tokens)
    // plus compound numeric tokens (versions, dates, ratios, ranges, percentages) that flip in RTL if unisolated.
    private val LTR_RUN_REGEX = Regex(
        """https?://[^\s\u2066\u2069<>()\[\]"']+|[A-Za-z][A-Za-z0-9]*(?:[ \t_./:?&=@+#*,~-]+(?=[A-Za-z0-9])[A-Za-z0-9]+)*|\d+(?:[./:-]\d+)+%?|\d+%"""
    )

    private val PERSIAN_OR_ARABIC_DIGITS_CHECK = Regex("""[\u0660-\u0669\u06F0-\u06F9]""")

    private val HTML_BREAK_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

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
     * Normalizes HTML `<br>` tags and common HTML character entities emitted inside Markdown
     * paragraphs and table cells while preserving Persian ZWNJ (`\u200C`) and code blocks untouched.
     */
    fun normalizeHtmlArtifacts(text: String): String {
        if (text.indexOf('<') < 0 && text.indexOf('&') < 0) return text
        var out = HTML_BREAK_REGEX.replace(text, "\n")
        if (out.indexOf('&') >= 0) {
            out = out
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&rarr;", "→")
                .replace("&larr;", "←")
                .replace("&times;", "×")
                .replace("&divide;", "÷")
                .replace("&ndash;", "–")
                .replace("&mdash;", "—")
        }
        return out
    }

    /**
     * Wraps embedded English/ASCII runs, URLs, and compound numeric expressions inside RTL text
     * with Unicode LRI..PDI isolates so they read strictly LTR without breaking surrounding
     * Persian right-to-left sentence flow.
     */
    fun isolateLtrRuns(text: String, isRtlContext: Boolean): String {
        if (!isRtlContext || text.isEmpty()) return text
        if (text.indexOf(LRI) >= 0) return text
        val hasCandidate = hasLatinScript(text) || text.any { it in '0'..'9' }
        if (!hasCandidate) return text
        return LTR_RUN_REGEX.replace(text) { match ->
            // Do not wrap pure Persian/Arabic localized digits unless paired with Latin
            if (PERSIAN_OR_ARABIC_DIGITS_CHECK.containsMatchIn(match.value) && !hasLatinScript(match.value)) {
                match.value
            } else {
                "$LRI${match.value}$PDI"
            }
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
