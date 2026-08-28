package com.ljt.news

import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.domain.EventClusterer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P6: same-event clustering — must merge duplicates, never merge look-alikes. */
class V030EventClusterTest {

    private val NOW = 1_800_000_000_000L
    private var counter = 0L

    private fun article(title: String, feed: String = "BBC", offsetMs: Long = 0L) = ArticleEntity(
        id = ++counter,
        feedId = "f-$feed", feedName = feed, category = "world",
        dedupKey = "g:$counter", guid = "g:$counter", link = "https://$feed.example/$counter",
        title = title, author = null, publishedAt = NOW - offsetMs,
        summaryText = "summary $title", contentHtml = null,
    )

    @Test
    fun `same event across media is clustered once`() {
        val list = listOf(
            article("Israel strikes Gaza overnight", "BBC", 0),
            article("Israel strikes Gaza overnight", "Al Jazeera", 3_600_000),
            article("Israel strikes Gaza overnight", "Guardian", 7_200_000),
        )
        val clusters = EventClusterer.cluster(list)
        assertEquals(1, clusters.size)
        assertEquals(3, clusters.single().articleIds.size)
        assertEquals(3, clusters.single().sources.size)
    }

    @Test
    fun `subtitle variants merge via containment`() {
        val list = listOf(
            article("Oil prices fall as OPEC+ delays output increase", "Reuters", 0),
            article("Oil prices fall as OPEC+ delays output increase, analysts say", "CNBC", 600_000),
        )
        assertEquals(1, EventClusterer.cluster(list).size)
    }

    @Test
    fun `look-alikes that are different events stay separate`() {
        val list = listOf(
            article("Xiaomi unveils new phone", "TechCrunch", 0),
            article("Xiaomi unveils new car", "The Verge", 1_000),
        )
        val clusters = EventClusterer.cluster(list)
        assertEquals(2, clusters.size) // no false merge
    }

    @Test
    fun `exact duplicates collapse into one cluster not two`() {
        val list = listOf(
            article("Fed holds rates steady", "Reuters", 0),
            article("Fed holds rates steady", "Reuters", 60_000),
            article("Fed holds rates steady", "AP", 120_000),
        )
        assertEquals(1, EventClusterer.cluster(list).size)
    }

    @Test
    fun `time window - same title 3 days apart is not merged`() {
        val list = listOf(
            article("Trade talks resume", "BBC", 0),
            article("Trade talks resume", "AP", 3L * 24 * 3600 * 1000),
        )
        assertEquals(2, EventClusterer.cluster(list).size)
    }

    @Test
    fun `normalize - strips punctuation and lowercases`() {
        assertEquals("israel strikes gaza live", EventClusterer.normalizeTitle("Israel Strikes Gaza — LIVE:"))
        assertEquals("油价上涨 3", EventClusterer.normalizeTitle("油价上涨 3%！"))
    }

    @Test
    fun `single-article yields a cluster of one - repository keeps only real events`() {
        val clusters = EventClusterer.cluster(listOf(article("Solo story", "BBC")))
        assertEquals(1, clusters.size)
        assertEquals(1, clusters.single().articleIds.size)
        // V0.3.2 P2: repository-side filter now uses isEvent (single source, <3 articles = no event)
        val kept = clusters.filter { EventClusterer.isEvent(it) }
        assertTrue(kept.isEmpty())
    }

    @Test
    fun `v032 - same-source two articles is not an event`() {
        val list = listOf(
            article("Fed holds rates steady", "Reuters", 0),
            article("Fed holds rates steady", "Reuters", 3_600_000),
        )
        val clusters = EventClusterer.cluster(list)
        assertEquals(1, clusters.size)
        assertTrue(clusters.none { EventClusterer.isEvent(it) }) // same source, only 2 → no event
    }

    @Test
    fun `v032 - same-source three consecutive reports is an event`() {
        val list = listOf(
            article("Fed holds rates steady", "Reuters", 0),
            article("Fed holds rates steady", "Reuters", 3_600_000),
            article("Fed holds rates steady", "Reuters", 7_200_000),
        )
        val clusters = EventClusterer.cluster(list)
        assertEquals(1, clusters.size)
        assertTrue(clusters.any { EventClusterer.isEvent(it) })
    }

    @Test
    fun `v032 - two different sources two articles is an event`() {
        val list = listOf(
            article("Fed holds rates steady", "Reuters", 0),
            article("Fed holds rates steady", "AP", 600_000),
        )
        val clusters = EventClusterer.cluster(list)
        assertEquals(1, clusters.size)
        assertTrue(clusters.any { EventClusterer.isEvent(it) })
    }
}
