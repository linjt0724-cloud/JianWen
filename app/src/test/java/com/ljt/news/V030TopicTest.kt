package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.domain.TopicMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P5: topic virtual-feed matching. */
class V030TopicTest {

    private fun article(
        title: String = "OpenAI releases GPT-7",
        titleZh: String? = "OpenAI 发布 GPT-7",
        summary: String? = "新模型在推理任务上表现优异",
        feedName: String = "OpenAI News",
        contentHtml: String? = null,
    ) = ArticleEntity(
        feedId = "openai-news", feedName = feedName, category = "ai",
        dedupKey = "g:test", guid = "g:test", link = "https://example.com",
        title = title, author = null, publishedAt = 1_700_000_000_000L,
        summaryText = summary, contentHtml = contentHtml, titleZh = titleZh,
    )

    @Test
    fun `keywords - parse commas chinese commas and newlines, dedupe, trim`() {
        assertEquals(listOf("DeepSeek", "油价", "CNOOC"), TopicMatcher.parseKeywords("DeepSeek, 油价\nCNOOC，DeepSeek"))
    }

    @Test
    fun `match - hits title titleZh summary and contentHtml`() {
        val kw = listOf("gpt-7")
        assertTrue(TopicMatcher.matches(article(), kw))
        assertTrue(TopicMatcher.matches(article(title = "x", summary = "提及 gpt-7 性能"), kw))
        assertTrue(TopicMatcher.matches(article(title = "x", summary = null, titleZh = "GPT-7 中文"), kw))
        assertTrue(
            TopicMatcher.matches(
                article(title = "x", summary = null, titleZh = null, contentHtml = "<p>正文提到 gpt-7 模型</p>"),
                kw,
            ),
        )
    }

    @Test
    fun `v032 - feedName and category never match`() {
        // V0.3.2 P5: source/channel name must NOT pull in the whole category —
        // a topic "OpenAI" with keyword "ChatGPT" must not match "AI 前线" articles.
        assertFalse(
            TopicMatcher.matches(
                article(title = "行业动态", titleZh = null, summary = null, feedName = "ChatGPT 资讯"),
                listOf("chatgpt"),
            ),
        )
        // category field itself is never read by the matcher (article.category = "ai" above)
        assertFalse(TopicMatcher.matches(article(title = "hello world", titleZh = null, summary = null), listOf("ai")))
    }

    @Test
    fun `v032 - exclude words veto a keyword hit`() {
        val kw = listOf("openai")
        val excludes = listOf("裁员")
        assertTrue(TopicMatcher.matches(article(title = "OpenAI 发布新模型"), kw))
        assertFalse(TopicMatcher.matches(article(title = "OpenAI 裁员传闻"), kw, excludes))
        // exclude without any keyword hit stays irrelevant
        assertFalse(TopicMatcher.matches(article(title = "无关新闻", summary = "裁员"), listOf("openai"), excludes))
    }

    @Test
    fun `match - case insensitive and no false positives`() {
        assertTrue(TopicMatcher.matches(article(title = "hello openai today"), listOf("openai")))
        assertFalse(
            TopicMatcher.matches(
                article(title = "hello world", titleZh = null, summary = null, feedName = "Test Feed"),
                listOf("openai"),
            ),
        )
        assertFalse(TopicMatcher.matches(article(title = "hello"), emptyList()))
    }

    @Test
    fun `match - any keyword suffices (union)`() {
        assertTrue(TopicMatcher.matches(article(title = "关于油价的分析"), listOf("DeepSeek", "油价")))
        assertFalse(TopicMatcher.matches(article(title = "普通新闻"), listOf("DeepSeek", "油价")))
    }
}
