package com.ljt.news.work

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.feeds.Normalizer
import com.ljt.news.data.feeds.TNews365

/**
 * Pure Kotlin selector for curated push notifications.
 *
 * Replaces category count-based alerts: only AI-curated (`aiRating == 2`),
 * user keyword-boosted, or 竹新社 (TNews365) articles are eligible.
 */
object NotificationSelector {

    const val MAX_NOTIFICATIONS_PER_REFRESH = 5
    const val MAX_SUMMARY_LENGTH = 140
    private val WHITESPACE_REGEX = Regex("\\s+")

    enum class Reason(val priority: Int) {
        AI_CURATED(3),
        KEYWORD_BOOST(2),
        TNEWS365(1),
    }

    data class SelectedNotification(
        val article: ArticleEntity,
        val reason: Reason,
        val summary: String,
    )

    fun isTNews365(article: ArticleEntity): Boolean =
        article.feedId.equals(TNews365.FEED_ID, ignoreCase = true) ||
            article.link.startsWith(TNews365.POST_URL_PREFIX, ignoreCase = true) ||
            article.link.startsWith(TNews365.CHANNEL_URL, ignoreCase = true) ||
            article.feedName.trim() == "竹新社"

    fun buildSummary(article: ArticleEntity, maxLength: Int = MAX_SUMMARY_LENGTH): String {
        val raw = cleanText(article.summaryText)
            ?: cleanText(article.contentHtml)
            ?: cleanText(article.feedName)
            ?: cleanText(article.title)
            ?: ""
        if (maxLength <= 0 || raw.length <= maxLength) return raw
        if (maxLength == 1) return raw.take(1)
        return raw.take(maxLength - 1).trimEnd() + "…"
    }

    fun select(
        articles: List<ArticleEntity>,
        keywordBoostedKeys: Set<String>,
        maxCount: Int = MAX_NOTIFICATIONS_PER_REFRESH,
    ): List<SelectedNotification> {
        if (maxCount <= 0 || articles.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<String, Pair<ArticleEntity, Reason>>()
        for (article in articles) {
            if (article.title.isBlank() && article.titleZh.isNullOrBlank()) continue
            val reason = when {
                article.aiRating == 2 -> Reason.AI_CURATED
                article.dedupKey in keywordBoostedKeys -> Reason.KEYWORD_BOOST
                isTNews365(article) -> Reason.TNEWS365
                else -> continue
            }
            val key = article.dedupKey.ifBlank { "${article.feedId}:${article.id}:${article.title}" }
            val existing = deduped[key]
            if (existing == null ||
                reason.priority > existing.second.priority ||
                (reason.priority == existing.second.priority && article.publishedAt > existing.first.publishedAt)
            ) {
                deduped[key] = article to reason
            }
        }
        return deduped.values
            .sortedWith(
                compareByDescending<Pair<ArticleEntity, Reason>> { it.second.priority }
                    .thenByDescending { it.first.publishedAt }
                    .thenByDescending { it.first.id },
            )
            .take(maxCount)
            .map { (article, reason) ->
                SelectedNotification(
                    article = article,
                    reason = reason,
                    summary = buildSummary(article),
                )
            }
    }

    private fun cleanText(input: String?): String? {
        if (input.isNullOrBlank()) return null
        val stripped = Normalizer.htmlToText(input) ?: return null
        return stripped.replace(WHITESPACE_REGEX, " ").trim().takeIf { it.isNotEmpty() }
    }
}
