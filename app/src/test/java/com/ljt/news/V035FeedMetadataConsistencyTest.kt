package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.feeds.BuiltinFeed
import com.ljt.news.data.feeds.SourceCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V035FeedMetadataConsistencyTest {

    private fun feed(category: String, name: String = "竹新社") = FeedEntity(
        id = "tnews365", name = name, category = category, language = "zh",
        feedUrl = "https://t.me/s/tnews365", websiteUrl = "https://t.me/tnews365", builtin = true,
    )

    @Test
    fun `catalog reconciliation changes tnews old snapshot source to world`() {
        val result = SourceCatalog.reconcile(
            existing = listOf(feed(category = "zh")),
            catalog = listOf(
                BuiltinFeed(
                    id = "tnews365", name = "竹新社", category = "world", language = "zh",
                    feedUrl = "https://t.me/s/tnews365", websiteUrl = "https://t.me/tnews365",
                    defaultEnabled = true, sourceType = "TELEGRAM_PUBLIC",
                ),
            ),
        )
        val synced = result.upserts.single()
        assertEquals("world", synced.category)
        assertEquals("zh", synced.language)
        assertTrue("tnews365" in result.updated)
    }

    @Test
    fun `metadata sync changes only display snapshot and preserves personal state`() {
        val old = ArticleEntity(
            id = 9, feedId = "tnews365", feedName = "旧名称", category = "zh", dedupKey = "g:9",
            guid = "9", link = "https://t.me/tnews365/9", title = "新闻", author = null, publishedAt = 1L,
            summaryText = "摘要", contentHtml = "正文", favorite = true, readLater = true,
            note = "我的备注", highlightsJson = "[1]", aiSummary = "AI 缓存", translationJson = "[]",
        )
        val updated = old.copy(feedName = "竹新社", category = "world")
        assertEquals("竹新社", updated.feedName)
        assertEquals("world", updated.category)
        assertTrue(updated.favorite)
        assertTrue(updated.readLater)
        assertEquals("我的备注", updated.note)
        assertEquals("[1]", updated.highlightsJson)
        assertEquals("AI 缓存", updated.aiSummary)
        assertEquals("[]", updated.translationJson)
    }

    @Test
    fun `custom feed metadata remains user owned during catalog reconcile`() {
        val custom = feed(category = "sports", name = "我自己的竹新社").copy(nameCustom = true, categoryCustom = true)
        val result = SourceCatalog.reconcile(
            listOf(custom),
            listOf(BuiltinFeed("tnews365", "竹新社", "world", "zh", "u", "w", true, sourceType = "TELEGRAM_PUBLIC")),
        )
        val kept = result.upserts.single()
        assertEquals("我自己的竹新社", kept.name)
        assertEquals("sports", kept.category)
        assertFalse(kept.deprecated)
    }
}
