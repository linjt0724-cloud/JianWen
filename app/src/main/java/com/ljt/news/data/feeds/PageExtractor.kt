package com.ljt.news.data.feeds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Lazy full-text extraction for feeds that only ship a summary.
 * Heuristic jsoup extraction (largest candidate text container) — no heavy readability lib.
 * Returns null when nothing usable is found; caller degrades gracefully.
 */
object PageExtractor {

    private val BAD_TAGS = "script,style,nav,header,footer,aside,form,noscript,iframe,svg,button"

    fun extractFromHtml(html: String, baseUrl: String): String? {
        return try {
            val doc = Jsoup.parse(html, baseUrl)
            doc.select(BAD_TAGS).remove()
            ReaderTailCleanup.prune(doc)
            extract(doc)
        } catch (_: Exception) {
            null
        }
    }

    private fun extract(doc: Document): String? {
        // 1) semantic candidates
        val candidates = doc.select("article, [itemprop=articleBody], div.article-body, div.article__body, " +
            "div.story-body, div.post-content, div.entry-content, main")
        var best: Element? = null
        var bestScore = 0
        for (c in candidates + doc.body()) {
            val paras = c.select("p")
            val score = paras.sumOf { it.text().length } + c.text().length / 10
            if (score > bestScore && c.text().length > 300) {
                bestScore = score
                best = c
            }
        }
        val container = best ?: doc.body() ?: return null
        val parts = container.select("p").map { it.text().trim() }
            .filter { it.length >= 20 }
        if (parts.sumOf { it.length } < 250) return null

        // rebuild as clean minimal HTML paragraphs
        val sb = StringBuilder()
        for (p in parts.take(120)) {
            sb.append("<p>").append(p.escapeHtml()).append("</p>")
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun String.escapeHtml(): String =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** og:image lookup used for card thumbnails when the feed ships none. */
    fun extractOgImage(html: String): String? =
        try {
            Jsoup.parse(html).selectFirst("meta[property=og:image], meta[name=og:image]")
                ?.attr("content")?.takeIf { it.startsWith("http") }
        } catch (_: Exception) {
            null
        }

    suspend fun fetch(url: String, timeoutMs: Int = 12_000): String? = withContext(Dispatchers.IO) {
        try {
            java.net.URL(url).openConnection().apply {
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36",
                )
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
            }.getInputStream().use { inp ->
                inp.readBytes().toString(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }
}
