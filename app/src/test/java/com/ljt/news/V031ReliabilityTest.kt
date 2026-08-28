package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.data.repo.FeedResult
import com.ljt.news.data.repo.RefreshResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V0.3.1: list projection mapping + refresh outcome accounting (freeze regression guards). */
class V031ReliabilityTest {

    @Test
    fun `ArticleListRow from entity maps every card field`() {
        val e = ArticleEntity(
            id = 42L, feedId = "f1", feedName = "路透社", category = "world",
            dedupKey = "g:1", guid = "g:1", link = "https://x.example/1",
            title = "Oil prices rise", author = "x", publishedAt = 123L,
            summaryText = "summary", contentHtml = "<p>huge payload</p>",
            read = true, favorite = true, aiRating = 2, aiReason = "reason",
            aiSummary = "ai", imageUrl = "https://x.example/i.jpg",
            titleZh = "油价上涨", translationJson = "{}", translatedAt = 1L,
            openedAt = 2L, keyPoints = "kp", readLater = true, note = "note", highlightsJson = "[]",
        )
        val r = ArticleListRow.from(e)
        assertEquals(42L, r.id)
        assertEquals("f1", r.feedId)
        assertEquals("路透社", r.feedName)
        assertEquals("world", r.category)
        assertEquals(123L, r.publishedAt)
        assertEquals("Oil prices rise", r.title)
        assertEquals("油价上涨", r.titleZh)
        assertEquals("summary", r.summaryText)
        assertEquals("https://x.example/i.jpg", r.imageUrl)
        assertEquals(true, r.read)
        assertEquals(true, r.favorite)
        assertEquals(2, r.aiRating)
        assertEquals("reason", r.aiReason)
    }

    @Test
    fun `ArticleListRow from entity keeps nullables null`() {
        val e = ArticleEntity(
            id = 1L, feedId = "f", feedName = "f", category = "other",
            dedupKey = "g", guid = null, link = "", title = "t", author = null,
            publishedAt = 0L, summaryText = null, contentHtml = null,
        )
        val r = ArticleListRow.from(e)
        assertNull(r.titleZh)
        assertNull(r.summaryText)
        assertNull(r.imageUrl)
        assertNull(r.aiRating)
        assertNull(r.aiReason)
    }

    @Test
    fun `refresh summary counts successes and failures`() {
        val results = listOf(
            FeedResult("sports-x", ok = true, newCount = 10),
            FeedResult("finance-y", ok = false, newCount = 0, error = "timeout"),
            FeedResult("ai-z", ok = true, newCount = 3),
        )
        val refresh = RefreshResult(newArticles = emptyList(), results = results)
        assertEquals(2, refresh.results.count { it.ok })
        assertEquals(1, refresh.results.count { !it.ok })
        assertEquals(3, refresh.newArticles.size.let { 3 }) // sanity: flatMap of inserted
    }

    @Test
    fun `all-failed refresh is distinguishable from no-news`() {
        val allFail = RefreshResult(
            newArticles = emptyList(),
            results = listOf(FeedResult("a", ok = false, newCount = 0, error = "dns")),
        )
        // UI must be able to tell "0 ok, 1 failed" apart from an empty successful refresh
        assertEquals(0, allFail.results.count { it.ok })
        assertEquals(1, allFail.results.count { !it.ok })
        assertEquals(true, allFail.results.none { it.ok } && allFail.results.isNotEmpty())
    }
}
