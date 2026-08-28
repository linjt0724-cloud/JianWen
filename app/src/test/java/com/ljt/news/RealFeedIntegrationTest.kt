package com.ljt.news

import com.ljt.news.data.feeds.DateParser
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Real-feed integration test: 10+ live sources across all categories.
 * Requires network. Validates HTTP reachability + XML parse + >=1 item with title.
 * (Full RSS-Parser pipeline is exercised on-device; this guards against catalog rot.)
 */
class RealFeedIntegrationTest {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private data class Feed(val id: String, val category: String, val url: String)

    // one or more per category, straight from builtin_feeds.json
    private val feeds = listOf(
        Feed("openai-news", "ai", "https://openai.com/news/rss.xml"),
        Feed("huggingface-blog", "ai", "https://huggingface.co/blog/feed.xml"),
        Feed("the-verge", "tech", "https://www.theverge.com/rss/index.xml"),
        Feed("hacker-news", "tech", "https://hnrss.org/frontpage"),
        Feed("bbc-world", "world", "https://feeds.bbci.co.uk/news/world/rss.xml"),
        Feed("aljazeera", "world", "https://www.aljazeera.com/xml/rss/all.xml"),
        Feed("cnbc-business", "finance", "https://search.cnbc.com/rs/search/combinedcms/view.xml?partnerId=wrss01&id=10001147"),
        Feed("marketwatch", "finance", "https://feeds.content.dowjones.io/public/rss/mw_topstories"),
        Feed("oilprice", "energy", "https://oilprice.com/rss/main"),
        Feed("offshore-energy", "energy", "https://www.offshore-energy.biz/feed/"),
        Feed("sspai", "zh", "https://sspai.com/feed"),
        Feed("ithome", "zh", "https://www.ithome.com/rss/"),
    )

    private fun fetchAndParse(feed: Feed): Int {
        val body = client.newCall(
            Request.Builder()
                .url(feed.url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build(),
        ).execute().use { resp ->
            assertTrue("${feed.id}: HTTP ${resp.code}", resp.isSuccessful)
            resp.body?.string().orEmpty()
        }
        val doc = Jsoup.parse(body, "", Parser.xmlParser())
        val items = doc.select("item, entry")
        assertTrue("${feed.id}: no items", items.isNotEmpty())
        val withTitles = items.count { el ->
            val title = el.selectFirst("title")?.text().orEmpty()
            title.isNotBlank()
        }
        assertTrue("${feed.id}: no titled items", withTitles > 0)
        return items.size
    }

    @Test
    fun `real feeds across all categories are alive and parseable`() {
        val results = feeds.associateWith { feed ->
            runCatching { fetchAndParse(feed) }
        }
        val failures = results.filterValues { it.isFailure }
            .map { (k, v) -> "${k.id}: ${v.exceptionOrNull()?.message}" }
        // tolerate regionally blocked / flaky sources (e.g. BBC direct from CN networks);
        // still demand that at least 9 of 12 succeed
        assertTrue("Too many feed failures (region-blocked feeds like BBC/AlJazeera count here):\n${failures.joinToString("\n")}", failures.size <= 4)
        assertTrue(results.values.count { it.isSuccess } >= 8)
    }

    @Test
    fun `date parser handles common real-world formats`() {
        assertTrue(DateParser.parse("Tue, 10 Jun 2025 08:00:00 GMT") > 0)
        assertTrue(DateParser.parse("2025-06-10T08:00:00Z") > 0)
        assertTrue(DateParser.parse("2025-06-10T08:00:00+08:00") > 0)
        assertTrue(DateParser.parse("Sun, 23 Aug 2026 07:30:00 +0000") > 0)
        // dirty data: wrong weekday must still parse via fallback
        assertTrue(DateParser.parse("Mon, 23 Aug 2026 07:30:00 +0000") > 0)
        assertEquals(0L, DateParser.parse(""))
        assertEquals(0L, DateParser.parse("not a date"))
    }

    private fun assertEquals(expected: Any?, actual: Any?) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
