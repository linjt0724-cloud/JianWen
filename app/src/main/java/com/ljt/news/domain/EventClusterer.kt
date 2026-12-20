package com.ljt.news.domain

import com.ljt.news.data.db.ArticleDao
import com.ljt.news.data.db.ArticleEntity

/**
 * V0.3.0 P6: same-event clustering — rules-first, cheap and explainable (task book §50-53).
 *
 * Two-layer model:
 *  - Layer 1 (insert time): exact duplicates are dropped by the dedupKey unique index
 *    (guid -> canonical URL -> normalized title+time). Nothing here deletes rows.
 *  - Layer 2 (this file): groups Same-Event articles (different media, same story)
 *    into clusters for display; a cluster is NOT a deletion, different angles still
 *    exist as separate articles inside the cluster.
 *
 * v1 similarity rule (deliberately conservative, no expensive pairwise AI):
 *  normalized-title equality OR containment, within a moving time window.
 *  This merges identical wire-copy headlines and subtitle variants, but keeps
 *  "Xiaomi unveils new phone" vs "Xiaomi unveils new car" apart.
 */
object EventClusterer {

    const val DEFAULT_WINDOW_MS = 24L * 60 * 60 * 1000

    data class Cluster(
        val title: String,
        val articleIds: List<Long>,
        val sources: List<String>,
        val firstAt: Long,
        val lastAt: Long,
    )

    /** keep letters, numbers, CJK and spaces; drop punctuation; lowercase. */
    fun normalizeTitle(t: String): String =
        t.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * Cluster articles newest-first; each article joins the newest compatible cluster
     * within [timeWindowMs] (moving window anchored at the cluster's latest article).
     */
    fun cluster(articles: List<ArticleEntity>, timeWindowMs: Long = DEFAULT_WINDOW_MS): List<Cluster> =
        clusterRows(
            articles.map { ArticleDao.ClusterArticleRow(it.id, it.feedName, it.title, it.publishedAt) },
            timeWindowMs,
        )

    /** Light-projection overload so clustering never loads contentHtml/translationJson into heap. */
    fun clusterRows(
        articles: List<ArticleDao.ClusterArticleRow>,
        timeWindowMs: Long = DEFAULT_WINDOW_MS,
    ): List<Cluster> {
        val ordered = articles
            .filter { it.publishedAt > 0 }
            .sortedByDescending { it.publishedAt }
        val clusters = mutableListOf<Cluster>()

        for (a in ordered) {
            val norm = normalizeTitle(a.title)
            if (norm.isEmpty()) continue
            var joined = false
            for (c in clusters) {
                // window: article must be within window of the cluster's latest time
                if (c.lastAt - a.publishedAt > timeWindowMs) continue
                val cNorm = normalizeTitle(c.title)
                if (norm == cNorm || norm in cNorm || cNorm in norm) {
                    clusters[clusters.indexOf(c)] = c.copy(
                        articleIds = c.articleIds + a.id,
                        sources = if (a.feedName in c.sources) c.sources else c.sources + a.feedName,
                        firstAt = minOf(c.firstAt, a.publishedAt),
                        lastAt = maxOf(c.lastAt, a.publishedAt),
                    )
                    joined = true
                    break
                }
            }
            if (!joined) {
                clusters.add(
                    Cluster(
                        title = a.title,
                        articleIds = listOf(a.id),
                        sources = listOf(a.feedName),
                        firstAt = a.publishedAt,
                        lastAt = a.publishedAt,
                    ),
                )
            }
        }
        return clusters
            .sortedByDescending { it.lastAt }
    }

    /**
     * V0.3.2 P2: an event must be reported by at least TWO different sources, OR
     * by the SAME source in three or more consecutive reports. A single source with
     * two articles is no longer an event — that was the main source of false clusters.
     */
    fun isEvent(cluster: Cluster): Boolean {
        if (cluster.sources.distinct().size >= 2) return true
        return cluster.articleIds.size >= 3 // same source, consecutive multi-report coverage
    }
}
