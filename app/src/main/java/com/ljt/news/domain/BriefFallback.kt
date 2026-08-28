package com.ljt.news.domain

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.i18n.AiOutputLanguage

/**
 * V0.3.0 P8: rules fallback for intelligence briefs when AI is unavailable —
 * reading, search, favorites, history and topics must keep working (task book §98).
 * Deterministic and explainable: events first, then top-rated standalones.
 *
 * V0.3.6: the fallback is user-visible, so its headings follow the resolved UI language.
 * The default stays Chinese so existing behaviour (and tests) are unchanged.
 */
object BriefFallback {

    fun daily(
        articles: List<ArticleEntity>,
        clusters: List<com.ljt.news.data.db.EventClusterEntity>,
        lang: AiOutputLanguage = AiOutputLanguage.CHINESE,
    ): String {
        val zh = lang == AiOutputLanguage.CHINESE
        val sb = StringBuilder()
        sb.appendLine(
            if (zh) "## 今天值得关注的几件事（规则生成 · AI 暂不可用）"
            else "## What matters today (rule-based · AI unavailable)",
        )
        val eventLines = clusters.take(6)
        if (eventLines.isNotEmpty()) {
            eventLines.forEachIndexed { i, c ->
                val sources = com.ljt.news.data.repo.JsonLists.decodeStrings(c.sourcesJson)
                val joined = sources.joinToString(if (zh) "、" else ", ")
                sb.appendLine("${i + 1}. **${c.title}**")
                sb.appendLine(
                    if (zh) "   - 来源：${sources.size} 家媒体报道（$joined）"
                    else "   - Sources: ${sources.size} outlets ($joined)",
                )
            }
        }
        val top = articles
            .sortedByDescending { it.aiRating ?: 0 }
            .take(8)
            .filter { a -> clusters.none { c -> a.id in com.ljt.news.data.repo.JsonLists.decodeLongs(c.articleIdsJson) } }
        if (top.isNotEmpty()) {
            sb.appendLine(if (zh) "### 重要文章" else "### Important articles")
            top.forEach { a ->
                val tag = when (a.aiRating) { 2 -> "🔥"; 1 -> "⭐"; else -> "" }
                sb.appendLine("- $tag [${a.feedName}] ${a.title}")
            }
        }
        if (eventLines.isEmpty() && top.isEmpty()) {
            sb.appendLine(
                if (zh) "（今天还没有可总结的新闻）" else "(nothing to summarize yet today)",
            )
        }
        return sb.toString()
    }
}
