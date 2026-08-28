package com.ljt.news.domain

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.ArticleListRow

/**
 * V0.3.0 P7: information-noise filter pipeline (task book §59-64).
 * Explicit, explainable filters — no black-box recommendation:
 *   blocked keywords  -> drop matching articles
 *   hidden sources    -> drop those feeds' articles
 *   important-only    -> keep rated (star/fire) or multi-source event articles
 * Unit-testable; used by HomeViewModel.
 */
object InfoFilter {

    fun apply(
        articles: List<ArticleEntity>,
        blockedKeywords: List<String>,
        hiddenFeedIds: Set<String>,
        importantOnly: Boolean,
        clusterArticleIds: Set<Long>,
    ): List<ArticleEntity> {
        val blocked = blockedKeywords
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return articles.filter { a ->
            if (a.feedId in hiddenFeedIds) return@filter false
            val title = a.title.lowercase()
            val titleZh = a.titleZh?.lowercase().orEmpty()
            val summary = a.summaryText?.lowercase().orEmpty()
            if (blocked.any { it in title || it in titleZh || it in summary }) return@filter false
            if (importantOnly) {
                val rated = a.aiRating != null && a.aiRating >= 1
                if (!rated && a.id !in clusterArticleIds) return@filter false
            }
            true
        }
    }

    /**
     * V0.3.1: filter for lightweight list rows. Hidden sources and important-only /
     * cluster membership are already applied in SQL (see ArticleDao.observeListPage),
     * so this only drops rows matching blocked keywords — cheap even on a few thousand rows.
     */
    fun applyList(
        rows: List<ArticleListRow>,
        blockedKeywords: List<String>,
    ): List<ArticleListRow> {
        val blocked = blockedKeywords
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        if (blocked.isEmpty()) return rows
        return rows.filter { a ->
            val title = a.title.lowercase()
            val titleZh = a.titleZh?.lowercase().orEmpty()
            val summary = a.summaryText?.lowercase().orEmpty()
            blocked.none { it in title || it in titleZh || it in summary }
        }
    }
}
