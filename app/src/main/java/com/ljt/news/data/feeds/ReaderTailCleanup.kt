package com.ljt.news.data.feeds

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Only remove an explicit, link-heavy recommendation tail. Uncertain fragments stay as-is.
 * No database or annotation changes are made here.
 */
internal object ReaderTailCleanup {
    private val marker = Regex("^(?:相关阅读|相关推荐|推荐阅读|新闻推荐|更多新闻|热门评论)[：:]?$")
    private val probes = listOf("相关阅读", "相关推荐", "推荐阅读", "新闻推荐", "更多新闻", "热门评论")
    private val markerElements = "h2,h3,h4,h5,p,div,strong"
    private val payloadTags = setOf("p", "blockquote", "h2", "h3", "h4", "table", "figure")
    private val noiseLabels = Regex("^(?:分享到|分享至|热门评论|查看全部评论|打开新闻客户端查看全部评论)(?:[：:].*|[（(]?[0-9]+[）)]?)?$")
    private val space = Regex("\\s+")

    fun removeFromFragment(html: String): String {
        if (html.length > 350_000 || probes.none(html::contains)) return html
        return runCatching {
            val doc = Jsoup.parseBodyFragment(html)
            if (prune(doc)) doc.outputSettings(Document.OutputSettings().prettyPrint(false)).body().html() else html
        }.getOrDefault(html)
    }

    /** Called before the existing lazy-page extraction, which continues to own parsing and fallback. */
    fun prune(doc: Document): Boolean {
        var changed = false
        for (start in doc.select(markerElements)) {
            if (start.parent() == null || start.parents().none { it === doc.body() }) continue
            if (!marker.matches(start.text().replace(space, "")) || start.select("a,img").isNotEmpty()) continue
            val previous = start.previousElementSiblings()
            val tail = start.nextElementSiblings()
            if (tail.isEmpty() || previous.sumOf { it.text().length } < 36) continue
            if (previous.none { it.normalName() in payloadTags || it.select("p,blockquote").isNotEmpty() }) continue
            // Pictures, captions, quotes and tables are never treated as recommendations.
            if (tail.any { it.normalName() in setOf("img","figure","figcaption","blockquote","table") ||
                    it.select("img,figure,figcaption,blockquote,table").isNotEmpty() }) continue
            val anchors = tail.flatMap { it.select("a[href]") }
            if (anchors.size < 2) continue
            // Check every element, not just the aggregate, to keep prose after a link list.
            val safeTail = tail.all { item ->
                val t = item.text().trim()
                if (t.isBlank() || noiseLabels.matches(t)) true
                else item.select("a[href]").sumOf { it.text().trim().length } * 100 >= t.length * 82
            }
            if (!safeTail) continue
            tail.forEach(Element::remove)
            start.remove()
            changed = true
        }
        return changed
    }
}
