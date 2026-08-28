package com.ljt.news.data.feeds

/**
 * V0.3.5 article identity policy. Keys are source-scoped: two sources may legitimately
 * publish the same story, while one source must never create multiple rows for one item.
 */
object ArticleIdentity {

    /**
     * Persisted primary key: a stable source GUID when supplied, then canonical article URL,
     * then a deliberately narrow title/time fallback. URL GUIDs are canonicalized too because
     * some publishers append a volatile fragment to an otherwise identical article URL.
     */
    fun primaryDedupKey(feedId: String, guid: String?, link: String?, title: String, publishedAt: Long): String {
        val source = feedId.trim()
        val stableGuid = guid?.trim()?.takeIf { it.isNotEmpty() }
        if (stableGuid != null) return "g:$source:${canonicalGuid(stableGuid)}"
        val canonicalLink = link?.trim()?.takeIf { it.isNotEmpty() }
        if (canonicalLink != null) return "l:$source:${Normalizer.normalizeUrl(canonicalLink)}"
        return "t:$source:${normalizedTitle(title)}#${publishedAt / 60_000}"
    }

    /**
     * All safe aliases for comparing records. A URL alias is deliberately retained when a GUID
     * exists: it prevents an upstream GUID revision from duplicating the same canonical link.
     * Title/time is used only when neither GUID nor URL is available.
     */
    fun equivalenceKeys(feedId: String, guid: String?, link: String?, title: String, publishedAt: Long): Set<String> {
        val source = feedId.trim()
        val keys = linkedSetOf<String>()
        guid?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += "g:$source:${canonicalGuid(it)}" }
        link?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += "l:$source:${Normalizer.normalizeUrl(it)}" }
        if (keys.isEmpty()) keys += "t:$source:${normalizedTitle(title)}#${publishedAt / 60_000}"
        return keys
    }

    fun isSameLogicalArticle(
        feedId: String,
        firstGuid: String?, firstLink: String?, firstTitle: String, firstPublishedAt: Long,
        secondGuid: String?, secondLink: String?, secondTitle: String, secondPublishedAt: Long,
    ): Boolean = equivalenceKeys(feedId, firstGuid, firstLink, firstTitle, firstPublishedAt)
        .intersect(equivalenceKeys(feedId, secondGuid, secondLink, secondTitle, secondPublishedAt))
        .isNotEmpty()

    private fun canonicalGuid(guid: String): String =
        if (guid.startsWith("http://", ignoreCase = true) || guid.startsWith("https://", ignoreCase = true)) {
            Normalizer.normalizeUrl(guid)
        } else {
            guid.trim()
        }

    private fun normalizedTitle(title: String): String =
        title.trim().lowercase().replace(Regex("\\s+"), " ")
}
