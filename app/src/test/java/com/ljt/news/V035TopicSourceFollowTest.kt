package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.domain.TopicMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V035TopicSourceFollowTest {

    private fun article(feedId: String = "tnews365", feedName: String = "竹新社", title: String = "国际快讯", summary: String? = "摘要") =
        ArticleEntity(1, feedId, feedName, "world", "k", "g", "https://example.com/1", title, null, 1L, summary, "正文")

    private fun row(feedId: String = "tnews365", feedName: String = "竹新社", title: String = "国际快讯", summary: String? = "摘要") =
        ArticleListRow(1, feedId, feedName, "world", 1L, title, null, summary, null, false, false, null, null)

    @Test fun `keyword only old topic remains keyword based`() {
        assertTrue(TopicMatcher.matches(article(title = "OpenAI 发布"), listOf("OpenAI"), emptyList(), emptyList()))
        assertFalse(TopicMatcher.matches(article(title = "无关键词"), listOf("OpenAI"), emptyList(), emptyList()))
    }

    @Test fun `source only topic matches stable feed id`() {
        assertTrue(TopicMatcher.matches(article(), emptyList(), emptyList(), listOf("tnews365")))
        assertFalse(TopicMatcher.matches(article(feedId = "other", feedName = "竹新社"), emptyList(), emptyList(), listOf("tnews365")))
    }

    @Test fun `keyword or source is a union`() {
        assertTrue(TopicMatcher.matches(article(feedId = "other", title = "OpenAI 发布"), listOf("OpenAI"), emptyList(), listOf("tnews365")))
        assertTrue(TopicMatcher.matches(article(title = "无关键词"), listOf("OpenAI"), emptyList(), listOf("tnews365")))
    }

    @Test fun `exclude veto applies to both dimensions`() {
        assertFalse(TopicMatcher.matches(article(title = "国际快讯 广告"), emptyList(), listOf("广告"), listOf("tnews365")))
        assertFalse(TopicMatcher.matches(article(title = "OpenAI 广告"), listOf("OpenAI"), listOf("广告"), emptyList()))
    }

    @Test fun `renaming a source does not change source matching`() {
        assertTrue(TopicMatcher.matches(article(feedName = "改名后的竹新社"), emptyList(), emptyList(), listOf("tnews365")))
    }

    @Test fun `same display name with different id does not match`() {
        assertFalse(TopicMatcher.matches(article(feedId = "lookalike", feedName = "竹新社"), emptyList(), emptyList(), listOf("tnews365")))
    }

    @Test fun `empty source ids never match all articles`() {
        assertFalse(TopicMatcher.matches(article(title = "无关键词"), emptyList(), emptyList(), emptyList()))
    }

    @Test fun `source only criteria works on home light projection for curated mode`() {
        assertTrue(TopicMatcher.matches(row(), emptyList(), emptyList(), listOf("tnews365")))
        assertFalse(TopicMatcher.matches(row(feedId = "other"), emptyList(), emptyList(), listOf("tnews365")))
    }
}
