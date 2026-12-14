package com.ljt.news.data.feeds

import java.io.File
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class PageExtractorChinaNewsTest {
    private val reportText = "图书馆今日恢复正常开放。改造完成后，工作人员对借阅区的设备和无障碍设施进行了逐项检查。"
    private val report = "<p>$reportText</p><p>入口移至北门。</p><p>请按现场指示进入。(完)</p>"
    private val sidebar = "<div class='recommend_news_wrapper'>" +
        (1..18).joinToString("") { "<p>这段与报道无关，只是侧栏里的一条新闻推荐，点击封面还可以查看另一条消息。$it</p>" } + "</div>"

    @Test fun trustedPublisherBoundaryKeepsShortLegitimateParagraphs() {
        val html = "<div class='left_zw'>$report<div class='adEditor'>编辑标签</div></div>$sidebar"
        val clean = PageExtractor.extractFromHtml(html, "https://www.chinanews.com.cn/gj/example.shtml")
        assertNotNull(clean)
        val text = Jsoup.parseBodyFragment(clean!!).text()
        assertTrue(text.contains(reportText))
        assertTrue(text.contains("入口移至北门。"))
        assertTrue(text.endsWith("(完)"))
        assertFalse(text.contains("侧栏"))
        assertFalse(text.contains("编辑标签"))
    }

    @Test fun publisherSelectorIsNotAppliedToOtherHost() {
        val html = "<div class='left_zw'>$report</div>$sidebar"
        val text = PageExtractor.extractFromHtml(html, "https://chinanews.com.cn.example.test/a").orEmpty()
        assertTrue(text.contains("侧栏"))
    }

    @Test fun cachedPlainTitlesWithClosingQuotesAreRemovedOnlyForChinaNews() {
        val cached = "<p>$reportText</p><p>$reportText</p><p>请按现场指示进入。(完)</p>" +
            "<p>周末影院开新专场</p><p>公园上线新花展</p><p>音乐厅发布新节目</p>" +
            "<p>文化漫谈：街坊拆封“回忆录”</p><p>看展还有哪些选择？</p>"
        val local = ReaderTailCleanup.removeFromFragment(cached, "https://www.chinanews.com.cn/gj/a.shtml")
        assertFalse(local.contains("回忆录"))
        assertEquals(cached, ReaderTailCleanup.removeFromFragment(cached, "https://example.test"))
        val continuation = cached + "<p>此外，工作人员还说明了进入场馆的具体路线。</p>"
        assertEquals(continuation, ReaderTailCleanup.removeFromFragment(continuation, "https://www.chinanews.com/gj/a.shtml"))
    }

    @Test fun publicPagesWhenCaptured() {
        val folder = System.getenv("JIANWEN_ARTICLE_CAPTURE")
        org.junit.Assume.assumeTrue(folder != null)
        for (id in listOf("10748300", "10748304")) {
            val html = File(folder, "$id.html").readText()
            val url = "https://www.chinanews.com.cn/gj/2026/12-14/$id.shtml"
            assertTrue(html.contains("早餐桌"))
            val clean = PageExtractor.extractFromHtml(html, url)
            assertNotNull(id, clean)
            val text = Jsoup.parseBodyFragment(clean!!).text()
            assertTrue(id, text.endsWith("(完)") || text.endsWith("（完）"))
            assertFalse(id, text.contains("早餐桌"))
            assertFalse(id, text.contains("商业航天加速出海"))
            val cached = File(folder, "old-$id.html").readText()
            assertTrue(id, cached.contains("早餐桌"))
            val cleanedCache = ReaderTailCleanup.removeFromFragment(cached, url)
            assertFalse(id, cleanedCache.contains("早餐桌"))
            val before = com.ljt.news.domain.Bilingual.segment(cached)
            val after = com.ljt.news.domain.Bilingual.segment(cleanedCache)
            assertTrue(id, after.isNotEmpty() && after.size < before.size)
            assertEquals(id, after, before.take(after.size))
            assertEquals(id, Jsoup.parseBodyFragment(clean).select("p").last()?.text(),
                Jsoup.parseBodyFragment(cleanedCache).select("p").last()?.text())
        }
    }
}
