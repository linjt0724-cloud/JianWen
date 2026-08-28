package com.ljt.news.domain

/**
 * Local pre-filtering rules: decide which articles are AI-rating candidates and which
 * deserve a notification priority boost. Pure Kotlin — no Android deps, fully testable.
 */
object Rules {

    data class KeywordHit(val keyword: String, val position: Int)

    /** Case-insensitive keyword match on title (weight x2) + summary (weight x1). */
    fun keywordHits(title: String, summary: String?, keywords: List<String>): List<KeywordHit> {
        if (keywords.isEmpty()) return emptyList()
        val t = title.lowercase()
        val s = summary?.lowercase().orEmpty()
        return keywords.mapNotNull { kw ->
            val k = kw.trim().lowercase()
            if (k.isEmpty()) return@mapNotNull null
            val pos = t.indexOf(k)
            when {
                pos >= 0 -> KeywordHit(kw.trim(), pos)
                s.contains(k) -> KeywordHit(kw.trim(), Int.MAX_VALUE)
                else -> null
            }
        }
    }

    /**
     * Candidate score: keyword hits dominate; recency adds up to 3 points;
     * high-priority categories add 1.
     */
    fun score(
        title: String,
        summary: String?,
        publishedAt: Long,
        category: String,
        keywords: List<String>,
        now: Long,
    ): Int {
        var score = keywordHits(title, summary, keywords).fold(0) { acc, hit ->
            acc + if (hit.position == Int.MAX_VALUE) 1 else 2
        }
        val ageHours = ((now - publishedAt) / 3_600_000L).coerceAtLeast(0)
        score += when {
            ageHours < 6 -> 3
            ageHours < 24 -> 2
            ageHours < 48 -> 1
            else -> 0
        }
        if (category in HIGH_PRIORITY_CATEGORIES) score += 1
        return score
    }

    const val CANDIDATE_THRESHOLD = 2
    const val MAX_CANDIDATES = 15
    const val CANDIDATE_WINDOW_MS = 48L * 3_600_000L

    /** Pick AI-rating candidates from a list of scored articles (already sorted newest-first). */
    fun <T> pickCandidates(
        articles: List<T>,
        now: Long,
        keyOf: (T) -> String,
        titleOf: (T) -> String,
        summaryOf: (T) -> String?,
        timeOf: (T) -> Long,
        categoryOf: (T) -> String,
        keywords: List<String>,
    ): List<T> {
        if (keywords.isEmpty()) return emptyList()
        return articles
            .filter { now - timeOf(it) <= CANDIDATE_WINDOW_MS && timeOf(it) > 0 }
            .map { it to score(titleOf(it), summaryOf(it), timeOf(it), categoryOf(it), keywords, now) }
            .filter { it.second >= CANDIDATE_THRESHOLD }
            .sortedByDescending { it.second }
            .take(MAX_CANDIDATES)
            .map { it.first }
    }

    val HIGH_PRIORITY_CATEGORIES = setOf("ai", "energy")
}
