package com.ljt.news.data.feeds

import com.ljt.news.domain.Bilingual
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ReaderTailCleanupTest {
    private val prose = """<h2>最新进展</h2><p>这是新闻正文，研究小组在周一公布了新的观测记录，并说明接下来两周还会继续核对数据。<a href="https://example.test/record">原始记录</a>。</p>"""
    private val links = """<ul><li><a href="/one">演唱会推荐</a></li><li><a href="/two">旅行指南</a></li></ul>"""
    @Test fun explicitTrailingListRemovedButProseMediaAndLinksRemain() {
        val html = """<article>$prose<figure><img src="https://example.test/a.jpg"><figcaption>现场图说明</figcaption></figure><h3>推荐阅读</h3>$links</article>"""
        val clean = ReaderTailCleanup.removeFromFragment(html)
        val doc = Jsoup.parse(clean)
        assertEquals("原始记录", doc.selectFirst("p a")?.text())
        assertEquals("现场图说明", doc.selectFirst("figcaption")?.text())
        assertTrue(doc.text().contains("最新进展"))
        assertFalse(doc.text().contains("演唱会推荐"))
        val before = Bilingual.segment(html)
        val after = Bilingual.segment(clean)
        assertEquals(after, before.take(after.size))
    }
    @Test fun realFollowUpProseAndUnmarkedSectionsAreNotRemoved() {
        val withProse = "$prose<h3>相关阅读</h3>$links<p>以上不是全部，下午最新通告确认这次调整仍会持续一周。</p>"
        val unmarked = "$prose<h3>资料链接</h3>$links"
        assertEquals(withProse, ReaderTailCleanup.removeFromFragment(withProse))
        assertEquals(unmarked, ReaderTailCleanup.removeFromFragment(unmarked))
    }
    @Test fun shortUncertainTextIsUnchanged() {
        val html = "<p>展厅周一闭馆。</p><h3>推荐阅读</h3>$links"
        assertEquals(html, ReaderTailCleanup.removeFromFragment(html))
    }
}
