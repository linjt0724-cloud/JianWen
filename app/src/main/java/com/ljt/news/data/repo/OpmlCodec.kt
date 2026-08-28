package com.ljt.news.data.repo

import com.ljt.news.data.db.FeedEntity
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/** OPML 2.0 import/export via jsoup XML parser (works on JVM and Android). */
object OpmlCodec {

    data class OpmlFeed(val name: String, val feedUrl: String, val websiteUrl: String?, val category: String?)

    fun export(feeds: List<FeedEntity>, title: String = "Android News App Subscriptions"): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n<head><title>").append(escape(title)).append("</title></head>\n<body>\n")
        for (f in feeds) {
            sb.append("<outline text=\"").append(escape(f.name)).append("\" type=\"rss\"")
            sb.append(" xmlUrl=\"").append(escape(f.feedUrl)).append("\"")
            sb.append(" htmlUrl=\"").append(escape(f.websiteUrl)).append("\"")
            if (f.category.isNotBlank()) {
                sb.append(" category=\",").append(escape(f.category)).append(",\"")
            }
            sb.append("/>\n")
        }
        sb.append("</body>\n</opml>\n")
        return sb.toString()
    }

    fun parse(opmlText: String): List<OpmlFeed> {
        val doc = Jsoup.parse(opmlText, "", Parser.xmlParser())
        return doc.select("outline[xmlUrl]").map { el ->
            OpmlFeed(
                name = el.attr("text").ifBlank { el.attr("title") }.ifBlank { el.attr("xmlUrl") },
                feedUrl = el.attr("xmlUrl"),
                websiteUrl = el.attr("htmlUrl").ifBlank { null },
                category = el.attr("category").split(',')
                    .map { it.trim() }
                    .firstOrNull { it.isNotBlank() && it in NewsRepository.CATEGORIES }
                    ?: "other",
            )
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;")
}
