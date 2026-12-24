package dev.rouzbeh.hybridvpn.feature.dashboard

/**
 * Structured introductory summary extracted from a GitHub release body.
 */
data class ReleaseSummary(
    val title: String?,
    val body: String?
) {
    val isNotEmpty: Boolean
        get() = !title.isNullOrBlank() || !body.isNullOrBlank()

    fun toDisplayText(): String = listOfNotNull(
        title?.takeIf { it.isNotBlank() },
        body?.takeIf { it.isNotBlank() }
    ).joinToString("\n\n")
}

/**
 * Pure-Kotlin extractor for the introductory release title and summary paragraph
 * from a GitHub release Markdown or plain-text body, excluding subsequent
 * Upgrade-safe notices, horizontal separators, and changelog sections.
 */
object ReleaseSummaryExtractor {

    private val htmlCommentRegex = Regex("^<!--.*-->$")
    private val atxHeadingRegex = Regex("^(#{1,6})(?:\\s+(.*))?$")
    private val trailingHashesRegex = Regex("\\s+#+\\s*$")
    private val setextH1UnderlineRegex = Regex("^={3,}\\s*$")
    private val horizontalRuleRegex = Regex("^([-*_])(?:\\s*\\1){2,}\\s*$")
    private val listItemPrefixRegex = Regex("^(?:[-*+]|\\d+[.)])\\s+")

    private val leadingSymbolPrefixRegex = Regex("^[^\\p{L}\\p{N}*_]+")
    private val wrappedUpgradeSafeRegex = Regex(
        """^(\*\*|__|\*|_)\s*upgrade[\s-]+safe(?:\s*:)?\s*\1(?:\s*[:—–\-|]|\s|$)""",
        RegexOption.IGNORE_CASE
    )
    private val plainUpgradeSafeRegex = Regex(
        """^upgrade[\s-]+safe(?:\s*[:—–\-|]|\s*$)""",
        RegexOption.IGNORE_CASE
    )
    private val blockquoteUpgradeSafeRegex = Regex(
        """^upgrade[\s-]+safe\b""",
        RegexOption.IGNORE_CASE
    )

    private val mdImageRegex = Regex("""!\[([^\]]*)]\([^)]+\)""")
    private val mdLinkRegex = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val inlineCodeRegex = Regex("""`([^`]+)`""")
    private val boldAsteriskRegex = Regex("""\*\*(.+?)\*\*""")
    private val boldUnderscoreRegex = Regex("""(?<!\w)__(.+?)__(?!\w)""")
    private val strikeRegex = Regex("""~~(.+?)~~""")
    private val italicAsteriskRegex = Regex("""(?<!\*)\*(?!\s)(.+?)(?<!\s)\*(?!\*)""")
    private val italicUnderscoreRegex = Regex("""(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)""")
    private val multiSpaceRegex = Regex("""\s{2,}""")

    fun extract(rawBody: String?): ReleaseSummary? {
        if (rawBody.isNullOrBlank()) return null

        val normalized = rawBody.replace("\r\n", "\n").replace("\r", "\n")
        val lines = normalized.split('\n')

        var idx = 0
        while (idx < lines.size) {
            val trimmed = lines[idx].trim()
            if (trimmed.isEmpty() || htmlCommentRegex.matches(trimmed)) {
                idx++
            } else {
                break
            }
        }
        if (idx >= lines.size) return null

        var title: String? = null
        val firstLine = lines[idx].trim()

        if (isUpgradeSafeBoundary(firstLine) || isHorizontalRule(firstLine)) {
            return null
        }

        val atxMatch = atxHeadingRegex.matchEntire(firstLine)
        if (atxMatch != null) {
            val headingContent = atxMatch.groupValues[2]
                .replace(trailingHashesRegex, "")
                .trim()
            val cleanedTitle = cleanInlineMarkdown(headingContent).ifBlank { null }
            title = cleanedTitle
            idx++
        } else if (idx + 1 < lines.size && setextH1UnderlineRegex.matches(lines[idx + 1].trim())) {
            val cleanedTitle = cleanInlineMarkdown(firstLine).ifBlank { null }
            title = cleanedTitle
            idx += 2
        }

        if (title != null) {
            while (idx < lines.size && lines[idx].trim().isEmpty()) {
                idx++
            }
        }

        val bodyLines = mutableListOf<String>()
        var collectingList = false

        while (idx < lines.size) {
            val line = lines[idx].trim()
            if (line.isEmpty()) {
                if (bodyLines.isNotEmpty()) break
                idx++
                continue
            }

            if (htmlCommentRegex.matches(line)) {
                idx++
                continue
            }

            if (isUpgradeSafeBoundary(line) ||
                isAtxHeading(line) ||
                isHorizontalRule(line) ||
                line.startsWith(">")
            ) {
                break
            }

            // Stop before a Setext heading that starts a subsequent section inside the intro.
            if (bodyLines.isNotEmpty() &&
                idx + 1 < lines.size &&
                setextH1UnderlineRegex.matches(lines[idx + 1].trim())
            ) {
                break
            }

            val isListItem = listItemPrefixRegex.containsMatchIn(line)
            if (isListItem) {
                if (bodyLines.isNotEmpty() && !collectingList) {
                    break
                }
                if (bodyLines.isEmpty()) {
                    collectingList = true
                }
                val cleaned = cleanInlineMarkdown(line)
                if (cleaned.isNotEmpty()) {
                    bodyLines.add(cleaned)
                }
            } else {
                if (collectingList) {
                    break
                }
                val cleaned = cleanInlineMarkdown(line)
                if (cleaned.isNotEmpty()) {
                    bodyLines.add(cleaned)
                }
            }

            idx++
        }

        val body = when {
            bodyLines.isEmpty() -> null
            collectingList -> bodyLines.joinToString("\n").ifBlank { null }
            else -> bodyLines.joinToString(" ")
                .replace(multiSpaceRegex, " ")
                .trim()
                .ifBlank { null }
        }

        return if (title.isNullOrBlank() && body.isNullOrBlank()) {
            null
        } else {
            ReleaseSummary(title = title?.ifBlank { null }, body = body)
        }
    }

    internal fun isAtxHeading(line: String): Boolean = atxHeadingRegex.matches(line)

    internal fun isHorizontalRule(line: String): Boolean = horizontalRuleRegex.matches(line)

    internal fun isUpgradeSafeBoundary(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false

        val isBlockquote = trimmed.startsWith(">")
        var candidate = trimmed
        while (candidate.startsWith(">")) {
            candidate = candidate.removePrefix(">").trimStart()
        }

        val atx = atxHeadingRegex.matchEntire(candidate)
        if (atx != null) {
            candidate = atx.groupValues[2].replace(trailingHashesRegex, "").trimStart()
        }

        candidate = candidate.replace(leadingSymbolPrefixRegex, "").trimStart()
        if (candidate.isEmpty()) return false

        return wrappedUpgradeSafeRegex.containsMatchIn(candidate) ||
            plainUpgradeSafeRegex.containsMatchIn(candidate) ||
            (isBlockquote && blockquoteUpgradeSafeRegex.containsMatchIn(candidate))
    }

    internal fun cleanInlineMarkdown(text: String): String {
        var result = text
        result = mdImageRegex.replace(result, "$1")
        result = mdLinkRegex.replace(result, "$1")
        result = inlineCodeRegex.replace(result, "$1")
        result = boldAsteriskRegex.replace(result, "$1")
        result = boldUnderscoreRegex.replace(result, "$1")
        result = strikeRegex.replace(result, "$1")
        result = italicAsteriskRegex.replace(result, "$1")
        result = italicUnderscoreRegex.replace(result, "$1")
        return result.trim()
    }
}
