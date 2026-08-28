package com.ljt.news.domain

import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.data.feeds.ArticleIdentity

/**
 * Hides logical duplicates already stored by older identity rules without deleting user data.
 *
 * V0.3.5.1 perf fix: the original implementation compared every row against every existing
 * group member via [ArticleIdentity.isSameLogicalArticle] — O(N x G) string/URL normalization
 * on the home list hot path (up to PAGE_LIMIT rows re-scanned on every category / mode /
 * importance switch). The rewrite groups rows with a union-find over the SAME equivalence
 * keys, so the observable grouping is identical while the cost drops to O(N alpha).
 *
 * Semantics preserved exactly:
 *  - only rows from the same feedId can merge (every equivalence key is source-scoped);
 *  - guid alias OR canonical link OR (title#minute fallback when neither exists) merge;
 *  - the representative row is the one with the most intentional user state, then the
 *    earliest publishedAt, then the smallest id; nothing is deleted or overwritten;
 *  - output is sorted by publishedAt desc, then id desc.
 */
object ArticleDisplayDeduplicator {

    fun deduplicate(rows: List<ArticleListRow>): List<ArticleListRow> {
        if (rows.size <= 1) {
            return rows.sortedWith(compareByDescending<ArticleListRow> { it.publishedAt }.thenByDescending { it.id })
        }

        // union-find over row indexes; rows sharing any equivalence key merge into one group
        val parent = IntArray(rows.size) { it }
        fun find(i: Int): Int {
            var root = i
            while (parent[root] != root) root = parent[root]
            var cursor = i
            while (parent[cursor] != cursor) {
                val next = parent[cursor]
                parent[cursor] = root
                cursor = next
            }
            return root
        }

        val keyOwner = HashMap<String, Int>(rows.size * 2)
        rows.forEachIndexed { index, row ->
            val keys = ArticleIdentity.equivalenceKeys(
                row.feedId, row.guid, row.link, row.title, row.publishedAt,
            )
            for (key in keys) {
                val owner = keyOwner[key]
                if (owner == null) {
                    keyOwner[key] = index
                } else {
                    val rootOwner = find(owner)
                    val rootSelf = find(index)
                    if (rootOwner != rootSelf) parent[rootSelf] = rootOwner
                }
            }
        }

        val groups = LinkedHashMap<Int, MutableList<ArticleListRow>>()
        rows.forEachIndexed { index, row ->
            groups.getOrPut(find(index)) { mutableListOf() }.add(row)
        }
        return groups.values.map(::preferred).sortedWith(compareByDescending<ArticleListRow> { it.publishedAt }.thenByDescending { it.id })
    }

    /** Prefer the row with intentional user state; no row is deleted or overwritten. */
    private fun preferred(rows: List<ArticleListRow>): ArticleListRow = rows.maxWithOrNull(
        compareBy<ArticleListRow> { personalStateScore(it) }
            .thenBy { it.publishedAt }
            .thenBy { it.id },
    ) ?: error("empty duplicate group")

    private fun personalStateScore(row: ArticleListRow): Int =
        (if (row.favorite) 8 else 0) +
            (if (row.readLater) 4 else 0) +
            (if (!row.note.isNullOrBlank()) 2 else 0) +
            (if (!row.highlightsJson.isNullOrBlank()) 1 else 0)
}
