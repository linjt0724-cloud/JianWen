package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.EventClusterEntity
import com.ljt.news.data.repo.JsonLists
import com.ljt.news.domain.BriefFallback
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P8: rules-fallback brief — AI failure must never block the brief feature. */
class V030BriefFallbackTest {

    private var counter = 0L

    private fun article(title: String, feed: String = "BBC", rating: Int? = null) = ArticleEntity(
        id = ++counter, feedId = "f-$feed", feedName = feed, category = "world",
        dedupKey = "g:$counter", guid = "g:$counter", link = "https://$feed.example/$counter",
        title = title, author = null, publishedAt = 1_800_000_000_000L,
        summaryText = "s", contentHtml = null, aiRating = rating,
    )

    private fun cluster(title: String, ids: List<Long>, sources: List<String>) = EventClusterEntity(
        title = title,
        articleIdsJson = JsonLists.encodeLongs(ids),
        sourcesJson = JsonLists.encodeStrings(sources),
        firstAt = 1_800_000_000_000L, lastAt = 1_800_000_100_000L,
    )

    @Test
    fun `fallback lists events with media counts first`() {
        val a1 = article("Israel strikes Gaza")
        val a2 = article("Israel strikes Gaza", "Guardian")
        val c = cluster("Israel strikes Gaza", listOf(a1.id, a2.id), listOf("BBC", "Guardian"))
        val out = BriefFallback.daily(listOf(a1, a2), listOf(c))
        assertTrue(out.contains("2 家媒体报道"))
        assertTrue(out.contains("Guardian"))
    }

    @Test
    fun `fallback lists top rated standalone articles`() {
        val clustered = article("Clustered story", rating = 2)
        val top = article("Important solo", rating = 2)
        val plain = article("Plain solo", rating = null)
        val c = cluster("Clustered story", listOf(clustered.id), listOf("BBC"))
        val out = BriefFallback.daily(listOf(clustered, top, plain), listOf(c))
        assertTrue(out.contains("Important solo"))
        assertTrue(out.contains("🔥"))
    }

    @Test
    fun `fallback never crashes with empty input`() {
        val out = BriefFallback.daily(emptyList(), emptyList())
        assertTrue(out.contains("没有可总结"))
    }
}
