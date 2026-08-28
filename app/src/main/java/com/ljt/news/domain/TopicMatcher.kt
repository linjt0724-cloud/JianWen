package com.ljt.news.domain

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.data.feeds.Normalizer

/**
 * V0.3.0 P5 + V0.3.2 P5: local keyword matching for topic virtual feeds.
 *
 * V0.3.2 redesign (task book P5): matching must NOT use category or feedName —
 * a topic like "OpenAI" with keyword "ChatGPT" must not pull in the whole AI
 * category just because the source/channel name smells related. Matching fields
 * are exactly: 标题 title / 中文标题 titleZh / 摘要 summaryText / 正文 contentHtml.
 * Optional exclude words veto a match even when a keyword hits.
 * No boolean syntax in v1 (keywords are a union, excludes are a veto).
 */
object TopicMatcher {

    fun parseKeywords(raw: String): List<String> =
        raw.split(',', '\n', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /** Stable followed feed ids share the same comma/newline input grammar as keywords. */
    fun parseSourceIds(raw: String): List<String> = parseKeywords(raw)

    /** Text of an article that topic matching is allowed to look at (no feedName/category). */
    private fun searchableText(article: ArticleEntity): String = buildString {
        append(article.title.lowercase())
        if (!article.titleZh.isNullOrBlank()) {
            append('\n').append(article.titleZh!!.lowercase())
        }
        if (!article.summaryText.isNullOrBlank()) {
            append('\n').append(article.summaryText!!.lowercase())
        }
        // full text is stripped of HTML tags; only topics consume this (never the home list)
        if (!article.contentHtml.isNullOrBlank()) {
            Normalizer.htmlToText(article.contentHtml!!)?.let { append('\n').append(it.lowercase()) }
        }
    }

    /** v1 matcher (V0.3.0 contract, kept for callers without full rows). */
    fun matches(article: ArticleEntity, keywords: List<String>): Boolean {
        if (keywords.isEmpty()) return false
        val text = searchableText(article)
        return keywords.any { it.lowercase() in text }
    }

    /** Light projection has no contentHtml — title / zh title / summary only. */
    fun matches(article: ArticleListRow, keywords: List<String>): Boolean {
        if (keywords.isEmpty()) return false
        val text = buildString {
            append(article.title.lowercase())
            if (!article.titleZh.isNullOrBlank()) append('\n').append(article.titleZh!!.lowercase())
            if (!article.summaryText.isNullOrBlank()) append('\n').append(article.summaryText!!.lowercase())
        }
        return keywords.any { it.lowercase() in text }
    }

    /**
     * V0.3.5: explicit source follow. The source dimension is strictly feedId-based; display
     * names and categories intentionally never participate. Empty sourceIds preserve old Topic
     * behavior rather than matching every article.
     */
    fun matches(
        article: ArticleEntity,
        keywords: List<String>,
        excludeWords: List<String>,
        sourceIds: List<String>,
    ): Boolean = matches(
        feedId = article.feedId,
        text = searchableText(article),
        keywords = keywords,
        excludeWords = excludeWords,
        sourceIds = sourceIds,
    )

    /** Same semantics for the light Home projection used by 今日精选. */
    fun matches(
        article: ArticleListRow,
        keywords: List<String>,
        excludeWords: List<String>,
        sourceIds: List<String>,
    ): Boolean = matches(
        feedId = article.feedId,
        text = searchableText(article),
        keywords = keywords,
        excludeWords = excludeWords,
        sourceIds = sourceIds,
    )

    /**
     * V0.3.5.1 hot-path helper: build the searchable text ONCE per row, then match it against
     * many topics without rebuilding the string for every topic (home curated filtering used
     * to rebuild it rows x topics times per emission).
     */
    fun searchableTextOf(article: ArticleListRow): String = searchableText(article)

    /** Match prebuilt text; same contract as the per-row overload above. */
    fun matches(
        feedId: String,
        text: String,
        keywords: List<String>,
        excludeWords: List<String>,
        sourceIds: List<String>,
    ): Boolean {
        val keywordMatch = keywords.isNotEmpty() && keywords.any { it.lowercase() in text }
        val sourceMatch = sourceIds.isNotEmpty() && feedId in sourceIds
        if (!keywordMatch && !sourceMatch) return false
        return excludeWords.none { it.isNotBlank() && it.lowercase() in text }
    }

    /**
     * V0.3.2 P5: full matcher with exclude words.
     * [keywords] hit = union over title/titleZh/summary/contentHtml;
     * [excludeWords] veto = any exclude present in the same text kills the match.
     */
    fun matches(article: ArticleEntity, keywords: List<String>, excludeWords: List<String>): Boolean {
        return matches(article, keywords, excludeWords, emptyList())
    }

    private fun searchableText(article: ArticleListRow): String = buildString {
        append(article.title.lowercase())
        if (!article.titleZh.isNullOrBlank()) append('\n').append(article.titleZh!!.lowercase())
        if (!article.summaryText.isNullOrBlank()) append('\n').append(article.summaryText!!.lowercase())
    }
}
