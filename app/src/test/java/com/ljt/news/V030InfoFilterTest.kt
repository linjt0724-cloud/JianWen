package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.domain.InfoFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P7: information-noise filter pipeline. */
class V030InfoFilterTest {

    private var counter = 0L

    private fun article(title: String = "News", feedId: String = "f1", rating: Int? = null, summary: String? = null) =
        ArticleEntity(
            id = ++counter, feedId = feedId, feedName = feedId, category = "all",
            dedupKey = "g:$counter", guid = "g:$counter", link = "https://x.example/$counter",
            title = title, author = null, publishedAt = 1_700_000_000_000L,
            summaryText = summary, contentHtml = null, aiRating = rating,
        )

    @Test
    fun `blocked keywords hide matching articles`() {
        val list = listOf(
            article("某明星新恋情曝光"),
            article("DeepSeek 发布新模型", summary = "技术新闻"),
        )
        val out = InfoFilter.apply(list, blockedKeywords = listOf("某明星"), hiddenFeedIds = emptySet(), importantOnly = false, clusterArticleIds = emptySet())
        assertEquals(1, out.size)
        assertTrue(out.single().title.startsWith("DeepSeek"))
    }

    @Test
    fun `hidden sources drop that feed without unsubscribing`() {
        val list = listOf(article(feedId = "sports-x"), article(feedId = "tech-y"))
        val out = InfoFilter.apply(list, emptyList(), hiddenFeedIds = setOf("sports-x"), importantOnly = false, emptySet())
        assertEquals(1, out.size)
        assertEquals("tech-y", out.single().feedId)
    }

    @Test
    fun `important only keeps rated and clustered articles only`() {
        val list = listOf(
            article("rated star", rating = 1),
            article("rated fire", rating = 2),
            article("in cluster", feedId = "f2"),
            article("plain"),
        )
        val out = InfoFilter.apply(list, emptyList(), emptySet(), importantOnly = true, clusterArticleIds = setOf(3L))
        assertEquals(listOf("rated star", "rated fire", "in cluster"), out.map { it.title })
    }

    @Test
    fun `important only is reversible - full feed returns with off`() {
        val list = listOf(article("plain"), article("rated", rating = 2))
        assertEquals(2, InfoFilter.apply(list, emptyList(), emptySet(), importantOnly = false, emptySet()).size)
        assertEquals(1, InfoFilter.apply(list, emptyList(), emptySet(), importantOnly = true, emptySet()).size)
    }

    @Test
    fun `blocking wins over importance - blocked rated article stays hidden`() {
        val list = listOf(article("明星 A 事件", rating = 2))
        val out = InfoFilter.apply(list, listOf("明星"), emptySet(), importantOnly = true, emptySet())
        assertTrue(out.isEmpty())
    }
}
