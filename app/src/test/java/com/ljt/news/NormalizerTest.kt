package com.ljt.news

import com.ljt.news.data.feeds.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizerTest {

    @Test
    fun `html stripped and entities decoded`() {
        assertEquals(
            "油价上涨 5% & 天然气 <下跌>",
            Normalizer.htmlToText("<p>油价上涨 5% &amp; 天然气 &lt;下跌&gt;</p>"),
        )
    }

    @Test
    fun `blank html returns null`() {
        assertNull(Normalizer.htmlToText(null))
        assertNull(Normalizer.htmlToText("   "))
        assertNull(Normalizer.htmlToText("<br/>"))
    }

    @Test
    fun `guid takes priority in dedup key`() {
        val k1 = Normalizer.dedupKey("guid-1", "https://a.com/x", "标题", 123L)
        val k2 = Normalizer.dedupKey("guid-1", "https://b.com/y", "别的标题", 456L)
        assertEquals(k1, k2)
    }

    @Test
    fun `link fallback normalizes tracking`() {
        val a = Normalizer.dedupKey(null, "https://Example.com/story/?utm_source=x", "t", 1L)
        val b = Normalizer.dedupKey(null, "https://example.com/story/", "t", 1L)
        assertEquals(a, b)
    }

    @Test
    fun `title fallback when no guid no link`() {
        val a = Normalizer.dedupKey(null, null, "Same Title", 1000L)
        val b = Normalizer.dedupKey(null, null, "Same Title", 1000L)
        assertEquals(a, b)
        assertTrue(a.startsWith("t:"))
    }

    @Test
    fun `sanitize removes scripts`() {
        val clean = Normalizer.sanitizeHtml("<p>正文</p><script>alert(1)</script><style>.x{}</style>")
        assertTrue(!clean.contains("script"))
        assertTrue(!clean.contains("alert"))
        assertTrue(clean.contains("正文"))
    }
}
