package com.ljt.news.data.feeds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * 竹新社 (@tnews365) fetcher: parses the public Telegram channel preview page
 * https://t.me/s/tnews365 — verified working 2026-08-23 (38 message blocks).
 * Each post becomes one article; links inside the post are kept in the body.
 */
object TNews365 {

    const val CHANNEL_URL = "https://t.me/s/tnews365"
    const val FEED_ID = "tnews365"
    const val POST_URL_PREFIX = "https://t.me/tnews365/"

    data class Post(val text: String, val html: String, val postedAt: Long?, val postId: String?)

    /**
     * Pure parse — unit-testable.
     *
     * Resilient selector strategy so the feed survives Telegram preview-page
     * markup changes (observed drift between `.js-message_text` and bare
     * `.tgme_widget_message_text`, and between the widget wrapper and a bare
     * post div). Each fallback is verified by fixture tests.
     */
    fun parse(html: String): List<Post> {
        val doc = Jsoup.parse(html, CHANNEL_URL)
        val widgets = doc.select(".tgme_widget_message_wrap .tgme_widget_message")
            .ifEmpty { doc.select("div.tgme_widget_message") }
        val posts = mutableListOf<Post>()
        for (w in widgets) {
            val textEl = w.selectFirst(".tgme_widget_message_text.js-message_text")
                ?: w.selectFirst(".tgme_widget_message_text")
                ?: w.selectFirst(".tgme_widget_message_content")
                ?: continue // no body text in this block — skip
            val text = textEl.text().trim()
            if (text.isBlank()) continue
            val dateAnchor = w.selectFirst("a.tgme_widget_message_date")
            val href = dateAnchor?.attr("href").orEmpty()
            val postId = href.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: w.attr("data-post").substringAfterLast('/').takeIf { it.isNotBlank() }
            val at = dateAnchor?.selectFirst("time[datetime]")?.attr("datetime")
                ?.let { DateParser.parse(it) }?.takeIf { it > 0 }
                ?: dateAnchor?.selectFirst("time[datetime]")?.attr("unixtime")?.toLongOrNull()?.times(1000)
                ?: dateAnchor?.attr("data-time")?.toLongOrNull()?.times(1000)
            posts.add(
                Post(
                    text = text,
                    html = textEl.html(),
                    postedAt = at,
                    postId = postId,
                ),
            )
        }
        return posts.distinctBy { it.text.take(120) }
    }

    suspend fun fetchLatest(): Result<List<Post>> = runCatching {
        withContext(Dispatchers.IO) {
            val html = java.net.URL(CHANNEL_URL).openConnection().apply {
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                connectTimeout = 12_000
                readTimeout = 12_000
            }.getInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
            parse(html)
        }
    }
}
