package com.ljt.news

import com.ljt.news.ui.brief.BriefShareCardFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefShareCardFormatterTest {

    @Test
    fun `strips markdown headings bold links inline code and normalizes bullets`() {
        val md = """
            # 今日要点
            ---
            - **AI** 行业动态见 [详细报道](https://example.com/a)
            * `v0.4.0` 优化发布
            普通段落内容
        """.trimIndent()
        val data = BriefShareCardFormatter.build(
            appName = "简闻",
            title = "今日简报",
            dateLabel = "2026-12-20",
            rawMarkdown = md,
            footer = "简闻本地生成",
        )
        assertFalse(data.truncated)
        assertEquals(4, data.lines.size)
        assertTrue(data.lines[0].isHeading)
        assertEquals("今日要点", data.lines[0].text)
        assertTrue(data.lines[1].isBullet)
        assertEquals("• AI 行业动态见 详细报道", data.lines[1].text)
        assertEquals("• v0.4.0 优化发布", data.lines[2].text)
        assertEquals("普通段落内容", data.lines[3].text)
    }

    @Test
    fun `blank markdown falls back to title placeholder`() {
        val data = BriefShareCardFormatter.build(
            appName = "简闻",
            title = "今日简报",
            dateLabel = "2026-12-20",
            rawMarkdown = "   \n---\n  ",
            footer = "footer",
        )
        assertEquals(1, data.lines.size)
        assertEquals("今日简报", data.lines.single().text)
        assertFalse(data.truncated)
    }

    @Test
    fun `enforces maxLines and maxChars truncation flags`() {
        val manyLines = (1..10).joinToString("\n") { "- 条目 $it" }
        val byLines = BriefShareCardFormatter.build("简闻", "标题", "2026-12-20", manyLines, "f", maxLines = 4)
        assertTrue(byLines.truncated)
        assertEquals(4, byLines.lines.size)

        val longPara = "新闻内容".repeat(50)
        val byChars = BriefShareCardFormatter.build("简闻", "标题", "2026-12-20", longPara, "f", maxChars = 30)
        assertTrue(byChars.truncated)
        assertTrue(byChars.lines.single().text.endsWith("…"))
        assertTrue(byChars.lines.single().text.length <= 30)
    }
}
