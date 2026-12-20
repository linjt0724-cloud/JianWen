package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.feeds.TNews365
import com.ljt.news.work.NotificationSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSelectorTest {

    private fun article(
        id: Long,
        feedId: String = "bbc-world",
        feedName: String = "BBC World",
        dedupKey: String = "key-$id",
        link: String = "https://example.com/$id",
        title: String = "Headline $id",
        publishedAt: Long = 1_700_000_000_000L + id,
        summaryText: String? = "Summary for article $id",
        contentHtml: String? = null,
        aiRating: Int? = null,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        feedName = feedName,
        category = "world",
        dedupKey = dedupKey,
        guid = "g-$id",
        link = link,
        title = title,
        author = null,
        publishedAt = publishedAt,
        summaryText = summaryText,
        contentHtml = contentHtml,
        imageUrl = null,
        aiRating = aiRating,
    )

    @Test
    fun `ordinary articles are excluded while curated keyword and TNews365 are selected`() {
        val ordinary = article(1, aiRating = 0)
        val starOnly = article(2, aiRating = 1)
        val aiTop = article(3, aiRating = 2, publishedAt = 100L)
        val keyword = article(4, dedupKey = "kw-hit", publishedAt = 200L)
        val tnewsById = article(5, feedId = TNews365.FEED_ID, feedName = "竹新社", publishedAt = 300L)
        val tnewsByLink = article(6, feedId = "custom", feedName = "Mirror", link = "https://t.me/tnews365/1234", publishedAt = 400L)
        val tnewsByName = article(7, feedId = "other", feedName = "竹新社", link = "https://other.example/7", publishedAt = 500L)

        val selected = NotificationSelector.select(
            articles = listOf(ordinary, starOnly, tnewsById, tnewsByLink, tnewsByName, keyword, aiTop),
            keywordBoostedKeys = setOf("kw-hit"),
            maxCount = 10,
        )

        assertEquals(listOf(3L, 4L, 7L, 6L, 5L), selected.map { it.article.id })
        assertEquals(NotificationSelector.Reason.AI_CURATED, selected[0].reason)
        assertEquals(NotificationSelector.Reason.KEYWORD_BOOST, selected[1].reason)
        assertEquals(NotificationSelector.Reason.TNEWS365, selected[2].reason)
        assertFalse(selected.any { it.article.id == 1L || it.article.id == 2L })
    }

    @Test
    fun `deduplicates by dedupKey preferring higher priority and enforces maxCount`() {
        val lowDup = article(1, feedId = TNews365.FEED_ID, dedupKey = "same", publishedAt = 500L)
        val highDup = article(2, feedId = TNews365.FEED_ID, dedupKey = "same", aiRating = 2, publishedAt = 400L)
        val extras = (3L..8L).map { article(it, aiRating = 2, publishedAt = it * 100L) }

        val selected = NotificationSelector.select(
            articles = listOf(lowDup, highDup) + extras,
            keywordBoostedKeys = emptySet(),
            maxCount = 3,
        )

        assertEquals(3, selected.size)
        assertEquals(listOf(8L, 7L, 6L), selected.map { it.article.id })

        val dedupOnly = NotificationSelector.select(listOf(lowDup, highDup), emptySet(), maxCount = 5)
        assertEquals(1, dedupOnly.size)
        assertEquals(2L, dedupOnly.single().article.id)
        assertEquals(NotificationSelector.Reason.AI_CURATED, dedupOnly.single().reason)
    }

    @Test
    fun `buildSummary strips HTML collapses whitespace falls back and truncates`() {
        val fromSummary = article(1, summaryText = "<p>Hello   <b>world</b>\n\nline two</p>")
        assertEquals("Hello world line two", NotificationSelector.buildSummary(fromSummary))

        val fromBody = article(2, summaryText = "   ", contentHtml = "<div>First <em>clean</em> sentence.</div>")
        assertEquals("First clean sentence.", NotificationSelector.buildSummary(fromBody))

        val fallbackSource = article(3, feedName = "竹新社", summaryText = null, contentHtml = "<script>x</script>")
        assertEquals("竹新社", NotificationSelector.buildSummary(fallbackSource))

        val longText = "简闻精选摘要内容" .repeat(30)
        val truncated = NotificationSelector.buildSummary(article(4, summaryText = longText), maxLength = 40)
        assertTrue(truncated.endsWith("…"))
        assertTrue(truncated.length <= 40)
    }
}
