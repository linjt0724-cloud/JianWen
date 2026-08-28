package com.ljt.news

import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.data.feeds.ArticleIdentity
import com.ljt.news.data.feeds.Normalizer
import com.ljt.news.domain.ArticleDisplayDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V035DuplicateArticleTest {

    private fun row(
        id: Long,
        feedId: String = "bbc-zh",
        guid: String? = null,
        link: String = "",
        title: String = "同一篇 BBC 新闻",
        favorite: Boolean = false,
        readLater: Boolean = false,
    ) = ArticleListRow(
        id = id, feedId = feedId, feedName = feedId, category = "zh",
        publishedAt = 1_800_000_000_000L, title = title, titleZh = null, summaryText = "摘要",
        imageUrl = null, read = false, favorite = favorite, aiRating = null, aiReason = null,
        guid = guid, link = link, readLater = readLater,
    )

    @Test
    fun `BBC volatile guid fragments resolve to one source identity`() {
        val base = "https://www.bbc.com/zhongwen/articles/cwyzlnde773o/trad"
        val first = ArticleIdentity.primaryDedupKey("bbc-zh", "$base#0", "$base?at_medium=RSS&at_campaign=rss", "新闻", 1L)
        val second = ArticleIdentity.primaryDedupKey("bbc-zh", "$base#1", "$base?at_medium=RSS&at_campaign=rss", "新闻", 1L)
        assertEquals(first, second)
        assertTrue(ArticleIdentity.isSameLogicalArticle("bbc-zh", "$base#0", "$base?at_medium=RSS", "新闻", 1L, "$base#1", "$base?at_campaign=rss", "新闻", 1L))
    }

    @Test
    fun `same item refreshed twice has one identity while different stories survive`() {
        val sameA = ArticleIdentity.primaryDedupKey("bbc-zh", "guid-1", "https://example.com/a", "标题", 10L)
        val sameB = ArticleIdentity.primaryDedupKey("bbc-zh", "guid-1", "https://example.com/a?utm_source=x", "标题", 10L)
        val other = ArticleIdentity.primaryDedupKey("bbc-zh", "guid-2", "https://example.com/b", "标题", 10L)
        assertEquals(sameA, sameB)
        assertNotEquals(sameA, other)
    }

    @Test
    fun `tracking and fragments are removed but business query is retained`() {
        val base = Normalizer.normalizeUrl("https://Example.com/story/?id=7&utm_source=rss&ref=home#part")
        assertEquals("https://example.com/story?id=7", base)
        assertEquals(base, Normalizer.normalizeUrl("http://example.com/story?id=7&at_campaign=rss"))
        assertNotEquals(base, Normalizer.normalizeUrl("https://example.com/story?id=8"))
    }

    @Test
    fun `same title with different url or different source is never title deduplicated`() {
        val a = row(1, link = "https://example.com/a", title = "突发新闻")
        val b = row(2, link = "https://example.com/b", title = "突发新闻")
        val c = row(3, feedId = "another-source", link = "https://example.com/a", title = "突发新闻")
        val kept = ArticleDisplayDeduplicator.deduplicate(listOf(a, b, c))
        assertEquals(listOf(3L, 2L, 1L), kept.map { it.id })
    }

    @Test
    fun `existing duplicate rows are hidden non destructively and personal state wins`() {
        val base = "https://www.bbc.com/zhongwen/articles/cwyzlnde773o/trad"
        val old = row(1, guid = "$base#0", link = "$base?at_medium=RSS")
        val saved = row(2, guid = "$base#1", link = "$base?at_campaign=rss", favorite = true, readLater = true)
        val kept = ArticleDisplayDeduplicator.deduplicate(listOf(old, saved))
        assertEquals(1, kept.size)
        assertEquals(2L, kept.single().id)
        assertTrue(kept.single().favorite)
        assertTrue(kept.single().readLater)
    }

    @Test
    fun `missing guid falls back to canonical link and missing link uses narrow fallback`() {
        val byLinkA = ArticleIdentity.primaryDedupKey("bbc-zh", null, "https://example.com/a?spm=1", "标题", 1L)
        val byLinkB = ArticleIdentity.primaryDedupKey("bbc-zh", null, "https://example.com/a", "标题", 2L)
        assertEquals(byLinkA, byLinkB)
        val fallbackA = ArticleIdentity.primaryDedupKey("bbc-zh", null, null, "相同 标题", 60_000L)
        val fallbackB = ArticleIdentity.primaryDedupKey("bbc-zh", null, null, "相同 标题", 60_001L)
        val fallbackOtherSource = ArticleIdentity.primaryDedupKey("other", null, null, "相同 标题", 60_000L)
        assertEquals(fallbackA, fallbackB)
        assertNotEquals(fallbackA, fallbackOtherSource)
    }

    @Test
    fun `existing and incoming equivalence sets block a second insert`() {
        val base = "https://www.bbc.com/zhongwen/articles/cwyzlnde773o/trad"
        val occupied = ArticleIdentity.equivalenceKeys("bbc-zh", "$base#0", "$base?at_medium=RSS", "新闻", 1L).toMutableSet()
        val incoming = ArticleIdentity.equivalenceKeys("bbc-zh", "$base#1", "$base?at_campaign=rss", "新闻", 1L)
        assertTrue(incoming.any { it in occupied })
        assertFalse(ArticleIdentity.equivalenceKeys("bbc-zh", null, "https://example.com/other", "新闻", 1L).any { it in occupied })
    }
}
