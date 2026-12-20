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

    private const val MAX_HTML_BYTES = 2 * 1024 * 1024
    private val BAD_TAGS = "script,style,nav,header,footer,aside,form,noscript,iframe,svg,button"

    fun extractFromHtml(html: String, baseUrl: String): String? {
        return try {
            val doc = Jsoup.parse(html, baseUrl)
            doc.select(BAD_TAGS).remove()
            val publisherBody = chinaNewsBody(doc)
            ReaderTailCleanup.prune(doc)
            extract(doc, publisherBody)
        } catch (_: Exception) {
            null
        }
    }

    // China News puts its site-wide recommendations next to, not inside, this body.
    // Keep the trusted boundary even if the sidebar makes the whole page score higher.
    private fun chinaNewsBody(doc: Document): Element? {
        if (!ReaderTailCleanup.isChinaNews(doc.location())) return null
        val bodies = doc.select("div.left_zw")
        if (bodies.size != 1) return null
        return bodies.first()?.apply { select(".adEditor, .recommend_news_wrapper").remove() }
    }

    private fun extract(doc: Document, publisherBody: Element?): String? {
        // 1) semantic candidates
        val candidates = doc.select("article, [itemprop=articleBody], div.article-body, div.article__body, " +
            "div.story-body, div.post-content, div.entry-content, main")
        var best: Element? = null
        var bestScore = 0
        for (c in if (publisherBody != null) listOf(publisherBody) else candidates + doc.body()) {
            val paras = c.select("p")
            val score = paras.sumOf { it.text().length } + c.text().length / 10
            if (score > bestScore && c.text().length > 300) {
                bestScore = score
                best = c
            }
        }
        val container = publisherBody ?: best ?: doc.body()
        val parts = container.select("p").map { it.text().trim() }
            .filter { if (publisherBody != null) it.isNotBlank() else it.length >= 20 }
        if (parts.isEmpty() || (publisherBody == null && parts.sumOf { it.length } < 250)) return null

        // rebuild as clean minimal HTML paragraphs
        val sb = StringBuilder()
        for (p in parts.take(120)) {
            sb.append("<p>").append(p.escapeHtml()).append("</p>")
        }
        return sb.toString().takeIf { it.isNotBlank() }?.let { ReaderTailCleanup.removeFromFragment(it, doc.location()) }
    }

    private fun String.escapeHtml(): String =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** og:image lookup used for card thumbnails when the feed ships none. */
    fun extractOgImage(html: String): String? =
        try {
            Jsoup.parse(html).selectFirst("meta[property=og:image], meta[name=og:image]")
                ?.attr("content")
                ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
        } catch (_: Exception) {
            null
        }

    suspend fun fetch(url: String, timeoutMs: Int = 12_000): String? = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext null
        }
        var conn: java.net.HttpURLConnection? = null
        try {
            val parsed = java.net.URL(cleanUrl)
            if (parsed.protocol != "http" && parsed.protocol != "https") return@withContext null
            conn = (parsed.openConnection() as? java.net.HttpURLConnection) ?: return@withContext null
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36",
            )
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            val contentType = conn.contentType?.lowercase().orEmpty()
            if (contentType.isNotBlank() &&
                !contentType.contains("text") &&
                !contentType.contains("html") &&
                !contentType.contains("xml") &&
                !contentType.contains("xhtml")
            ) {
                return@withContext null
            }
            conn.inputStream.use { inp ->
                readUtf8Bounded(inp, MAX_HTML_BYTES)
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readUtf8Bounded(input: java.io.InputStream, maxBytes: Int): String? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes + 1 - total))
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            if (total > maxBytes) return null
        }
        return out.toByteArray().toString(Charsets.UTF_8)
    }
}
