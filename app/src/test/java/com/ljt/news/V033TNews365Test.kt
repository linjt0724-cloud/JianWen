package com.ljt.news

import com.ljt.news.data.feeds.DateParser
import com.ljt.news.data.feeds.TNews365
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.3 P0 (ISSUE 2): 竹新社 ingestion must be resilient to Telegram preview-page
 * markup drift and must produce VERIFIABLE parsed counts. Each test asserts concrete
 * numbers so a future markup change shows up as a red test, not silent zero-news.
 */
class V033TNews365Test {

    private fun load(name: String): String =
        checkNotNull(
            Thread.currentThread().contextClassLoader?.getResourceAsStream(name)
                ?: javaClass.classLoader?.getResourceAsStream(name),
        ) { "missing test resource: $name" }
            .bufferedReader().readText()

    @Test
    fun `parse standard widget markup - 2 real posts, blank block skipped, postId + time resolved`() {
        val posts = TNews365.parse(load("tnews365_fixture.html"))
        // 3 widget blocks, but block 102 text is whitespace-only -> skipped
        assertEquals(2, posts.size)

        val first = posts[0]
        assertEquals("竹新社快讯：国际局势更新测试正文一", first.text)
        assertEquals("100", first.postId) // href ".../100?comment=1" -> postId 100
        assertEquals(DateParser.parse("2026-08-23T10:00:00+00:00"), first.postedAt)

        val second = posts[1]
        assertEquals("竹新社快讯：第二条测试正文，包含 链接 内容", second.text) // link text inlined
        assertEquals("101", second.postId)
        assertEquals(DateParser.parse("2026-08-23T11:30:00+00:00"), second.postedAt)
    }

    @Test
    fun `parse drifted markup - fallback selectors recover posts, time may be null`() {
        val posts = TNews365.parse(load("tnews365_bare.html"))
        // no .tgme_widget_message_wrap wrapper -> fallback div.tgme_widget_message (2 blocks)
        assertEquals(2, posts.size)

        val first = posts[0]
        assertEquals("竹新社更新：无 js-message_text 的裸结构正文", first.text)
        assertEquals("200", first.postId) // from data-post attribute (no anchor href)
        assertNull(first.postedAt) // no anchor -> time null, must not crash

        val second = posts[1]
        assertEquals("竹新社更新：content 选择器兜底正文", second.text)
        assertEquals("201", second.postId)
        assertNull(second.postedAt)
    }

    @Test
    fun `parse empty html - zero posts, no crash`() {
        assertEquals(0, TNews365.parse("").size)
        assertEquals(0, TNews365.parse("<html><body></body></html>").size)
    }

    @Test
    fun `parse garbage html - zero posts, no crash`() {
        val posts = TNews365.parse("<div>not telegram at all <script>var x=1;</script></div>")
        assertEquals(0, posts.size)
    }

    @Test
    fun `parse dedup - identical first-120-char bodies collapse to one`() {
        val html = """
            <div class="tgme_widget_message_wrap">
              <div class="tgme_widget_message " data-post="tnews365/1">
                <a class="tgme_widget_message_date" href="https://t.me/tnews365/1"><time datetime="2026-08-23T10:00:00+00:00">x</time></a>
                <div class="tgme_widget_message_text js-message_text">重复正文用于去重测试</div>
              </div>
              <div class="tgme_widget_message " data-post="tnews365/2">
                <a class="tgme_widget_message_date" href="https://t.me/tnews365/2"><time datetime="2026-08-23T10:05:00+00:00">x</time></a>
                <div class="tgme_widget_message_text js-message_text">重复正文用于去重测试</div>
              </div>
            </div>
        """.trimIndent()
        val posts = TNews365.parse(html)
        assertEquals(1, posts.size)
        assertTrue(posts[0].postId == "1" || posts[0].postId == "2")
    }
}
