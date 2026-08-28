package com.ljt.news

import com.ljt.news.data.repo.OpmlCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpmlCodecTest {

    @Test
    fun `export then parse round trip preserves feeds`() {
        val feeds = listOf(
            com.ljt.news.data.db.FeedEntity(
                id = "f1", name = "BBC & 新闻", category = "world", language = "en",
                feedUrl = "https://example.com/rss?a=1&b=2", websiteUrl = "https://example.com",
                builtin = true,
            ),
            com.ljt.news.data.db.FeedEntity(
                id = "f2", name = "OilPrice", category = "energy", language = "en",
                feedUrl = "https://oilprice.com/rss/main", websiteUrl = "https://oilprice.com",
                builtin = false,
            ),
        )
        val xml = OpmlCodec.export(feeds)
        val parsed = OpmlCodec.parse(xml)
        assertEquals(2, parsed.size)
        assertEquals("BBC & 新闻", parsed[0].name)
        assertEquals("https://example.com/rss?a=1&b=2", parsed[0].feedUrl)
        assertEquals("world", parsed[0].category)
        assertEquals("energy", parsed[1].category)
    }

    @Test
    fun `parses opml with folder structure and unknown categories map to other`() {
        val xml = """
            <?xml version="1.0"?>
            <opml version="2.0"><head><title>t</title></head><body>
              <outline text="folder">
                <outline type="rss" text="Some Blog" xmlUrl="https://b.example/feed" htmlUrl="https://b.example"/>
              </outline>
              <outline type="rss" text="TechCrunch" xmlUrl="https://techcrunch.com/feed/" category=",tech,"/>
            </body></opml>
        """.trimIndent()
        val parsed = OpmlCodec.parse(xml)
        assertEquals(2, parsed.size)
        assertTrue(parsed.any { it.category == "tech" })
        // unknown categories are normalized to "other"
        assertTrue(parsed.any { it.category == "other" })
    }

    @Test
    fun `garbage input does not crash`() {
        val parsed = OpmlCodec.parse("this is not xml at all <<<>>>")
        assertTrue(parsed.isEmpty())
    }
}
