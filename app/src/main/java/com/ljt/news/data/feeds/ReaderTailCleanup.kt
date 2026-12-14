package com.ljt.news.data.feeds

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Remove only well-supported recommendation tails; uncertain fragments stay as-is.
 * No database or annotation changes are made here.
 */
internal object ReaderTailCleanup {
    private val marker = Regex("^(?:相关阅读|相关推荐|推荐阅读|新闻推荐|更多新闻|热门评论)[：:]?$")
    private val probes = listOf("相关阅读", "相关推荐", "推荐阅读", "新闻推荐", "更多新闻", "热门评论", "（完）", "(完)")
    private val markerElements = "h2,h3,h4,h5,p,div,strong"
    private val payloadTags = setOf("p", "blockquote", "h2", "h3", "h4", "table", "figure")
    private val noiseLabels = Regex("^(?:分享到|分享至|热门评论|查看全部评论|打开新闻客户端查看全部评论)(?:[：:].*|[（(]?[0-9]+[）)]?)?$")
    private val space = Regex("\\s+")

    private val articleEnd = Regex("(?:^|[。！？!?]\\s*)(?:（完）|\\(完\\))$")
    private val notPlainTitle = Regex("[。；;”’」』]$")
    private val continuation = Regex("^(?:据报道|此外|随后|目前|记者|其中|该部门|与此同时)[，,：:]")
    private val protectedTail = "h1,h2,h3,h4,h5,h6,figure,figcaption,img,blockquote,table,video,audio"
    private val plainContainers = setOf("p", "div", "ul", "ol")

    internal fun isChinaNews(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase(java.util.Locale.ROOT) }.getOrNull()
        return host in setOf("chinanews.com", "www.chinanews.com", "chinanews.com.cn", "www.chinanews.com.cn")
    }

    private fun pruneAfterArticleEnd(doc: Document, trustedPublisher: Boolean): Boolean {
        for (end in doc.select("p")) {
            val parents = end.parents()
            if (end.parent() == null || parents.none { it === doc.body() } ||
                parents.any { it.normalName() in setOf("blockquote", "figure", "table") } ||
                !articleEnd.containsMatchIn(end.text().trim())) continue
            val earlier = end.previousElementSiblings().filter { it.normalName() == "p" }
            if (earlier.size < 2 || earlier.sumOf { it.text().length } < 80) continue
            val tail = end.nextElementSiblings()
            if (tail.any { it.normalName() !in plainContainers || it.select(protectedTail).isNotEmpty() }) continue
            val titles = tail.flatMap { part ->
                if (part.normalName() == "ul" || part.normalName() == "ol") part.children().map { it.text().trim() }
                else listOf(part.text().trim())
            }.filter(String::isNotBlank)
            // The old China News extractor flattened the sidebar into plain paragraphs.
            // There can be quoted titles, but require a sustained run with no body prose.
            val chinaNewsLegacy = trustedPublisher && titles.size >= 5 &&
                tail.all { it.normalName() == "p" && it.childrenSize() == 0 }
            if (titles.size < 2 || titles.any { t ->
                    t.length !in 6..85 || (!chinaNewsLegacy && notPlainTitle.containsMatchIn(t)) ||
                    continuation.containsMatchIn(t) || t.any { it == '。' || it == '；' || it == ';' }
                }) continue
            tail.forEach(Element::remove)
            return true
        }
        return false
    }

    fun removeFromFragment(html: String, articleUrl: String = ""): String {
        if (html.length > 350_000 || probes.none(html::contains)) return html
        return runCatching {
            val doc = Jsoup.parseBodyFragment(html)
            if (prune(doc, isChinaNews(articleUrl))) doc.outputSettings(Document.OutputSettings().prettyPrint(false)).body().html() else html
        }.getOrDefault(html)
    }

    /** Called before the existing lazy-page extraction, which continues to own parsing and fallback. */
    fun prune(doc: Document, trustedPublisher: Boolean = false): Boolean {
        var changed = pruneAfterArticleEnd(doc, trustedPublisher)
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
