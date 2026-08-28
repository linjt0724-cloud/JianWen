package com.ljt.news

import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.domain.InfoFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.1: light-projection noise filter (hidden/important filtering now lives in SQL). */
class V031InfoFilterListTest {

    private var counter = 0L

    private fun row(title: String = "News", titleZh: String? = null, summary: String? = null, rating: Int? = null) =
        ArticleListRow(
            id = ++counter, feedId = "f1", feedName = "f1", category = "all",
            publishedAt = 1_700_000_000_000L, title = title, titleZh = titleZh,
            summaryText = summary, imageUrl = null, read = false, favorite = false,
            aiRating = rating, aiReason = null,
        )

    @Test
    fun `applyList drops blocked-keyword rows from title`() {
        val list = listOf(row("某明星新恋情曝光"), row("DeepSeek 发布新模型", summary = "技术新闻"))
        val out = InfoFilter.applyList(list, blockedKeywords = listOf("某明星"))
        assertEquals(1, out.size)
        assertTrue(out.single().title.startsWith("DeepSeek"))
    }

    @Test
    fun `applyList checks translated title and summary too`() {
        val list = listOf(
            row("Breaking News", titleZh = "油价大涨"),
            row("Other", summary = "提到 中东 局势"),
        )
        val out = InfoFilter.applyList(list, blockedKeywords = listOf("油价", "中东"))
        assertTrue(out.isEmpty())
    }

    @Test
    fun `applyList with no keywords returns the same list`() {
        val list = listOf(row("a"), row("b"))
        assertEquals(2, InfoFilter.applyList(list, emptyList()).size)
    }

    @Test
    fun `applyList is case-insensitive`() {
        val list = listOf(row("OpenAI funding round"))
        assertTrue(InfoFilter.applyList(list, listOf("openai")).isEmpty())
    }

    @Test
    fun `applyList survives blank and whitespace keywords`() {
        val list = listOf(row("Clean News"))
        assertEquals(1, InfoFilter.applyList(list, listOf("  ", "", "啊 ")).size)
    }
}
