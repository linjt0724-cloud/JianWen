package com.ljt.news.ui.brief

/**
 * Pure Kotlin formatter preparing Markdown brief content for local Bitmap/Canvas rendering.
 */
data class BriefShareLine(
    val text: String,
    val isHeading: Boolean = false,
    val isBullet: Boolean = false,
)

data class BriefShareCardData(
    val appName: String,
    val title: String,
    val dateLabel: String,
    val lines: List<BriefShareLine>,
    val truncated: Boolean,
    val footer: String,
)

object BriefShareCardFormatter {
    const val MAX_LINES = 36
    const val MAX_CHARS = 1800

    private val HEADING_PREFIX = Regex("^#{1,6}\\s+")
    private val BULLET_PREFIX = Regex("^[-*•]\\s+")
    private val LINK_REGEX = Regex("\\[([^]]+)]\\([^)]+\\)")
    private val INLINE_FORMATTING = Regex("(\\*\\*|__|`|\\*)")
    private val MULTI_SPACE = Regex("\\s+")

    fun build(
        appName: String,
        title: String,
        dateLabel: String,
        rawMarkdown: String,
        footer: String,
        maxLines: Int = MAX_LINES,
        maxChars: Int = MAX_CHARS,
    ): BriefShareCardData {
        val result = mutableListOf<BriefShareLine>()
        var totalChars = 0
        var truncated = false
        val safeMaxLines = maxLines.coerceAtLeast(1)
        val safeMaxChars = maxChars.coerceAtLeast(1)

        val rawLines = rawMarkdown.replace("\r\n", "\n").split('\n')
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.matches(Regex("^[-*_]{3,}$"))) continue

            val isHeading = HEADING_PREFIX.containsMatchIn(trimmed)
            val isBullet = !isHeading && BULLET_PREFIX.containsMatchIn(trimmed)
            var cleaned = trimmed
                .replace(HEADING_PREFIX, "")
                .replace(BULLET_PREFIX, "")
                .replace(LINK_REGEX, "$1")
                .replace(INLINE_FORMATTING, "")
                .replace(MULTI_SPACE, " ")
                .trim()
            if (cleaned.isEmpty()) continue
            if (isBullet) cleaned = "• $cleaned"

            if (result.size >= safeMaxLines) {
                truncated = true
                break
            }
            val remaining = safeMaxChars - totalChars
            if (remaining <= 0) {
                truncated = true
                break
            }
            if (cleaned.length > remaining) {
                val snippet = if (remaining > 1) cleaned.take(remaining - 1).trimEnd() + "…" else "…"
                result.add(BriefShareLine(text = snippet, isHeading = isHeading, isBullet = isBullet))
                totalChars = safeMaxChars
                truncated = true
                break
            }
            result.add(BriefShareLine(text = cleaned, isHeading = isHeading, isBullet = isBullet))
            totalChars += cleaned.length
        }

        if (result.isEmpty()) {
            result.add(BriefShareLine(text = title.ifBlank { appName }))
        }

        return BriefShareCardData(
            appName = appName.trim(),
            title = title.trim(),
            dateLabel = dateLabel.trim(),
            lines = result,
            truncated = truncated,
            footer = footer.trim(),
        )
    }
}
