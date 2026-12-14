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
    private val neutralArticle = "<p>研究记录是由不同观测点同步生成的，工作人员仔细核实了每一份原始表格及记录时间，并核对阶段性的数值差异。</p>" +
        "<p>工作人员也保留每个观测点最早的记录，供下个月再比较。这一轮只核查收集与整理过程，不引入新的估算。</p>"
    private val flatSuggestions = "<p>旧市场为何成了街坊的新去处？</p><p>周末公共图书馆有哪些新活动</p><p>城市绿地的另一种打开方式</p>"

    @Test fun fullWidthAndAsciiArticleEndRemoveFlatRecommendationParagraphs() {
        for (marker in listOf("（完）", "(完)")) {
            val html = "<article>$neutralArticle<p>本次记录仍在整理。$marker</p>$flatSuggestions</article>"
            val out = ReaderTailCleanup.removeFromFragment(html)
            assertTrue(out.contains("本次记录仍在整理。$marker"))
            assertFalse(out.contains("旧市场为何成了街坊"))
            assertTrue(out.contains("不同观测点"))
        }
    }

    @Test fun tailWithEvidenceOrRealContinuationIsNotRemoved() {
        val kept = listOf(
            "<figure><img src='/fig.png'><figcaption>实测照片</figcaption></figure>",
            "<h3>补充材料</h3>",
            "<p>此外，工作人员还需要对照原始表格及下一次检查结果。</p>",
            "<table><tr><td>测量数据</td></tr></table>",
        )
        for (part in kept) {
            val html = "$neutralArticle<p>本次记录仍在整理。（完）</p>$flatSuggestions$part"
            assertEquals(html, ReaderTailCleanup.removeFromFragment(html))
        }
        val quoted = "$neutralArticle<blockquote><p>原稿最后写着。（完）</p></blockquote>$flatSuggestions"
        assertEquals(quoted, ReaderTailCleanup.removeFromFragment(quoted))
        val inline = "$neutralArticle<p>（完）是提示，两篇稿子随后还会修订。</p>$flatSuggestions"
        assertEquals(inline, ReaderTailCleanup.removeFromFragment(inline))
    }

    @Test fun shortUncertainTextIsUnchanged() {
        val html = "<p>展厅周一闭馆。</p><h3>推荐阅读</h3>$links"
        assertEquals(html, ReaderTailCleanup.removeFromFragment(html))
    }
}
