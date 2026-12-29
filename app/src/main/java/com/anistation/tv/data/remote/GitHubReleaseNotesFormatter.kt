package com.anistation.tv.data.remote

enum class ReleaseNoteSpanStyle {
    NORMAL,
    BOLD,
    CODE,
}

data class ReleaseNoteSpan(
    val text: String,
    val style: ReleaseNoteSpanStyle = ReleaseNoteSpanStyle.NORMAL,
)

data class ReleaseNoteItem(
    val spans: List<ReleaseNoteSpan>,
    val isSubItem: Boolean = false,
) {
    val plainText: String = spans.joinToString(separator = "") { it.text }
}

data class ReleaseNotesSection(
    val title: String? = null,
    val items: List<ReleaseNoteItem>,
)

data class ReleaseNotesDocument(
    val sections: List<ReleaseNotesSection>,
) {
    val hasContent: Boolean = sections.any { it.items.isNotEmpty() }
    val totalItemCount: Int = sections.sumOf { it.items.size }
}

object ReleaseNotesFormatter {

    private val HTML_COMMENT_REGEX = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
    private val FULL_CHANGELOG_LINE_REGEX = Regex(
        """^\s*(?:\*\*|__)?full\s+changelog(?:\*\*|__)?\s*:.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val COMPARE_URL_ONLY_REGEX = Regex(
        """^\s*https?://github\.com/\S+/compare/\S+\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val HORIZONTAL_RULE_REGEX = Regex("""^\s*([-*_])\1{2,}\s*$""")
    private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val VERSION_HEADING_REGEX = Regex(
        """^\[?v?\d+\.\d+(?:\.\d+)?(?:[-+][^\s\]]+)?\]?(?:\s*[-–—].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val BULLET_REGEX = Regex("""^(\s*)(?:[-*+•]|\d+[.)])\s+(.*)$""")
    private val BLOCKQUOTE_PREFIX_REGEX = Regex("""^\s*>\s*(?:\[![A-Z]+\]\s*)?""")
    private val IMAGE_REGEX = Regex("""!\[([^\]]*)]\([^)]+\)""")
    private val LINK_REGEX = Regex("""\[([^\]]+)]\(([^)]+)\)""")
    private val AUTOLINK_REGEX = Regex("""<(https?://[^>]+)>""")
    private val PR_ATTRIBUTION_REGEX = Regex(
        """\s+by\s+@[\w-]+\s+in\s+https?://\S+\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_COMPARE_OR_PR_URL_REGEX = Regex(
        """\s*\(?\s*https?://github\.com/\S+/(?:pull|commit|compare)/\S+\s*\)?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val CHANGELOG_SECTION_HEADER_REGEX = Regex(
        """^##\s+\[?v?([^\s\]-]+)\]?.*$""",
        RegexOption.IGNORE_CASE,
    )

    fun hasMeaningfulNotes(rawMarkdown: String?): Boolean =
        parse(rawMarkdown).hasContent

    fun extractVersionSectionFromChangelog(changelogMarkdown: String, version: String): String? {
        val targetVersion = normalizeVersionToken(version)
        if (targetVersion.isBlank() || changelogMarkdown.isBlank()) return null

        val lines = changelogMarkdown.replace("\r\n", "\n").replace('\r', '\n').lines()
        val startIndex = lines.indexOfFirst { line ->
            val match = CHANGELOG_SECTION_HEADER_REGEX.matchEntire(line.trim()) ?: return@indexOfFirst false
            normalizeVersionToken(match.groupValues[1]).equals(targetVersion, ignoreCase = true)
        }
        if (startIndex < 0) return null

        val collected = mutableListOf<String>()
        for (index in (startIndex + 1) until lines.size) {
            val line = lines[index]
            if (line.trimStart().startsWith("## ")) break
            collected += line
        }
        val body = collected.joinToString("\n").trim()
        return body.takeIf { hasMeaningfulNotes(it) }
    }

    fun parse(rawMarkdown: String?): ReleaseNotesDocument {
        if (rawMarkdown.isNullOrBlank()) return ReleaseNotesDocument(emptyList())

        val sanitized = HTML_COMMENT_REGEX
            .replace(rawMarkdown.replace("\r\n", "\n").replace('\r', '\n'), "")
            .trim()
        if (sanitized.isBlank()) return ReleaseNotesDocument(emptyList())

        val sections = mutableListOf<ReleaseNotesSection>()
        var currentTitle: String? = null
        var currentItems = mutableListOf<ReleaseNoteItem>()
        var inCodeBlock = false

        fun flushSection() {
            if (currentItems.isNotEmpty()) {
                sections += ReleaseNotesSection(
                    title = currentTitle,
                    items = currentItems.toList(),
                )
                currentItems = mutableListOf()
            }
        }

        val lines = sanitized.lines()
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                inCodeBlock = !inCodeBlock
                continue
            }
            if (inCodeBlock) continue
            if (trimmed.isEmpty()) continue
            if (HORIZONTAL_RULE_REGEX.matches(trimmed)) continue
            if (FULL_CHANGELOG_LINE_REGEX.matches(trimmed)) continue
            if (COMPARE_URL_ONLY_REGEX.matches(trimmed)) continue

            val headingMatch = HEADING_REGEX.matchEntire(rawLine)
            if (headingMatch != null) {
                val rawHeadingText = stripAllMarkdown(headingMatch.groupValues[2]).trim()
                if (rawHeadingText.isBlank() || VERSION_HEADING_REGEX.matches(rawHeadingText)) {
                    continue
                }
                flushSection()
                currentTitle = localizeSectionTitle(rawHeadingText)
                continue
            }

            val withoutQuote = BLOCKQUOTE_PREFIX_REGEX.replace(rawLine, "")
            val bulletMatch = BULLET_REGEX.matchEntire(withoutQuote)
            if (bulletMatch != null) {
                val indent = bulletMatch.groupValues[1].replace("\t", "  ").length
                val rawContent = bulletMatch.groupValues[2].trim()
                val spans = parseInlineSpans(rawContent)
                if (spans.isNotEmpty()) {
                    currentItems += ReleaseNoteItem(
                        spans = spans,
                        isSubItem = indent >= 2,
                    )
                }
                continue
            }

            val cleanedParagraph = withoutQuote.trim()
            if (FULL_CHANGELOG_LINE_REGEX.matches(cleanedParagraph)) continue
            val spans = parseInlineSpans(cleanedParagraph)
            if (spans.isNotEmpty()) {
                currentItems += ReleaseNoteItem(
                    spans = spans,
                    isSubItem = false,
                )
            }
        }
        flushSection()

        return ReleaseNotesDocument(sections)
    }

    internal fun localizeSectionTitle(rawTitle: String): String {
        val normalized = rawTitle.trim().trimEnd(':').lowercase()
        return when (normalized) {
            "added", "new", "features", "new features" -> "Новое"
            "changed", "improvements", "updated", "enhancements", "refactored" -> "Улучшения"
            "fixed", "fixes", "bug fixes", "bugfixes" -> "Исправления"
            "removed", "deleted" -> "Удалено"
            "security" -> "Безопасность"
            "deprecated" -> "Устарело"
            "what's changed", "whats changed", "changes", "changelog" -> "Что изменилось"
            else -> rawTitle.trim().trimEnd(':')
        }
    }

    internal fun parseInlineSpans(raw: String): List<ReleaseNoteSpan> {
        var text = raw.trim()
        if (text.isBlank()) return emptyList()

        // Pre-clean links, images, and GitHub auto-generated PR metadata
        text = IMAGE_REGEX.replace(text) { it.groupValues[1].trim() }
        text = LINK_REGEX.replace(text) { match ->
            val label = match.groupValues[1].trim()
            val url = match.groupValues[2].trim()
            if (label.isNotBlank() && !label.startsWith("http", ignoreCase = true)) {
                label
            } else if (url.contains("/compare/", ignoreCase = true)) {
                ""
            } else {
                label
            }
        }
        text = AUTOLINK_REGEX.replace(text) { match ->
            val url = match.groupValues[1]
            if (url.contains("/compare/", ignoreCase = true)) "" else url
        }
        text = PR_ATTRIBUTION_REGEX.replace(text, "")
        text = TRAILING_COMPARE_OR_PR_URL_REGEX.replace(text, "")
        text = text.replace(Regex("""~~([^~]+)~~"""), "$1")
        text = unescapeMarkdown(text)
        text = text.replace(Regex("""\s+"""), " ").trim()

        if (text.isBlank() || FULL_CHANGELOG_LINE_REGEX.matches(text) || COMPARE_URL_ONLY_REGEX.matches(text)) {
            return emptyList()
        }

        val result = mutableListOf<ReleaseNoteSpan>()
        val buffer = StringBuilder()

        fun flushBuffer(style: ReleaseNoteSpanStyle = ReleaseNoteSpanStyle.NORMAL) {
            if (buffer.isNotEmpty()) {
                appendMerged(result, buffer.toString(), style)
                buffer.clear()
            }
        }

        var i = 0
        while (i < text.length) {
            // Bold: **...** or __...__
            if ((text.startsWith("**", i) || text.startsWith("__", i))) {
                val marker = text.substring(i, i + 2)
                val end = text.indexOf(marker, startIndex = i + 2)
                if (end > i + 2) {
                    flushBuffer()
                    val inner = text.substring(i + 2, end)
                        .replace("`", "")
                        .replace(Regex("""\s+"""), " ")
                    if (inner.isNotBlank()) {
                        appendMerged(result, inner, ReleaseNoteSpanStyle.BOLD)
                    }
                    i = end + 2
                    continue
                } else {
                    // Stray unmatched ** / __ — drop it instead of showing raw markdown
                    i += 2
                    continue
                }
            }

            // Inline code: `...`
            if (text[i] == '`') {
                val end = text.indexOf('`', startIndex = i + 1)
                if (end > i + 1) {
                    flushBuffer()
                    val inner = text.substring(i + 1, end)
                    if (inner.isNotEmpty()) {
                        appendMerged(result, inner, ReleaseNoteSpanStyle.CODE)
                    }
                    i = end + 1
                    continue
                } else {
                    i += 1
                    continue
                }
            }

            // Italic with single *: *text* (only when matching closing * exists and not surrounded by spaces)
            if (text[i] == '*' && i + 1 < text.length && !text[i + 1].isWhitespace()) {
                val end = text.indexOf('*', startIndex = i + 1)
                if (end > i + 1 && !text[end - 1].isWhitespace()) {
                    val inner = text.substring(i + 1, end)
                    if (!inner.contains('*')) {
                        buffer.append(inner)
                        i = end + 1
                        continue
                    }
                }
            }

            // Italic with single _ on word boundaries: _text_ (preserve snake_case identifiers!)
            if (text[i] == '_' &&
                (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                i + 1 < text.length &&
                !text[i + 1].isWhitespace()
            ) {
                val end = text.indexOf('_', startIndex = i + 1)
                if (end > i + 1 &&
                    !text[end - 1].isWhitespace() &&
                    (end + 1 == text.length || !text[end + 1].isLetterOrDigit())
                ) {
                    val inner = text.substring(i + 1, end)
                    if (!inner.contains('_')) {
                        buffer.append(inner)
                        i = end + 1
                        continue
                    }
                }
            }

            buffer.append(text[i])
            i += 1
        }
        flushBuffer()

        return result
            .filter { it.text.isNotEmpty() }
            .let { spans ->
                if (spans.all { it.text.isBlank() }) emptyList() else spans
            }
    }

    private fun appendMerged(
        target: MutableList<ReleaseNoteSpan>,
        text: String,
        style: ReleaseNoteSpanStyle,
    ) {
        if (text.isEmpty()) return
        val last = target.lastOrNull()
        if (last != null && last.style == style) {
            target[target.lastIndex] = last.copy(text = last.text + text)
        } else {
            target += ReleaseNoteSpan(text = text, style = style)
        }
    }

    private fun stripAllMarkdown(raw: String): String =
        parseInlineSpans(raw).joinToString(separator = "") { it.text }

    private fun unescapeMarkdown(raw: String): String =
        raw.replace(Regex("""\\([\\`*_{}\[\]()#+\-.!~])"""), "$1")

    private fun normalizeVersionToken(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()
}
