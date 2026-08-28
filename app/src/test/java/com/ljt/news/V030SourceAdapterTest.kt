package com.ljt.news

import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.feeds.HotList
import com.ljt.news.data.feeds.SourceType
import com.ljt.news.data.feeds.TelegramSourceAdapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P3: unified source/hot adapter architecture + zhihu hotlist. */
class V030SourceAdapterTest {

    private fun feed(id: String, type: String) = FeedEntity(
        id = id, name = id, category = "ai", language = "en",
        feedUrl = "https://example.com/$id", websiteUrl = "https://example.com/$id",
        builtin = true, sourceType = type,
    )

    // ---- SourceType resolution: unknown/legacy rows default to RSS_ATOM ----

    @Test
    fun `source type - explicit types resolve, legacy null defaults to RSS_ATOM`() {
        assertEquals(SourceType.TELEGRAM_PUBLIC, SourceType.of("TELEGRAM_PUBLIC"))
        assertEquals(SourceType.HOTLIST, SourceType.of("HOTLIST"))
        assertEquals(SourceType.API, SourceType.of("API"))
        assertEquals(SourceType.RSS_ATOM, SourceType.of("RSS_ATOM"))
        assertEquals(SourceType.RSS_ATOM, SourceType.of(null))
        assertEquals(SourceType.RSS_ATOM, SourceType.of("SOMETHING_NEW_LATER"))
    }

    // ---- Telegram adapter keeps the legacy dedup key format (upgrade compatibility) ----

    @Test
    fun `telegram adapter - produces legacy t-hash dedup keys and permalink`() = runBlocking {
        val posts = listOf(
            com.ljt.news.data.feeds.TNews365.Post(
                text = "第一条快讯正文\n更多内容",
                html = "<p>第一条快讯正文</p>",
                postedAt = 1_700_000_000_000,
                postId = "123/456",
            ),
        )
        val drafts = TelegramSourceAdapter(fetchLatest = { posts }).fetch(feed("tnews365", "TELEGRAM_PUBLIC"))
        assertEquals(1, drafts.size)
        val d = drafts.single()
        assertEquals("123/456", d.guid)
        assertEquals("https://t.me/tnews365/123/456", d.link)
        assertTrue(d.title.startsWith("第一条快讯正文"))
    }

    // ---- Zhihu hotlist parsers ----

    @Test
    fun `zhihu direct parse - extracts title question url and heat`() {
        val body = """
            {"data":[
              {"target":{"id":2074611538749551180,"title":"问题标题一","type":"question"},"detail_text":"292 万热度"},
              {"target":{"id":42,"title":"问题标题二"},"detail_text":"1234 万热度"},
              {"other":"skipped"}
            ]}
        """.trimIndent()
        val entries = HotList.parseZhihuDirect(body, 10)
        assertEquals(2, entries.size)
        assertEquals("问题标题一", entries[0].title)
        assertEquals("https://www.zhihu.com/question/2074611538749551180", entries[0].url)
        assertEquals(2_920_000L, entries[0].heat)
        assertEquals(12_340_000L, entries[1].heat)
    }

    @Test
    fun `heat text - wan scale, plain digits, garbage`() {
        assertEquals(2_920_000L, HotList.parseHeatText("292 万热度"))
        assertEquals(12_340_000L, HotList.parseHeatText("1234 万热度"))
        assertEquals(987L, HotList.parseHeatText("987"))
        assertEquals(null, HotList.parseHeatText("no numbers here"))
        assertEquals(null, HotList.parseHeatText(null))
    }

    @Test
    fun `hot fetch dispatcher - unknown source fails cleanly without network`() = runBlocking {
        val r = HotList.fetch("baidu", 10)
        assertTrue(r.isFailure)
    }
}
