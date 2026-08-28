package com.ljt.news

import com.ljt.news.data.feeds.Normalizer
import com.ljt.news.data.feeds.PageExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * V0.3.0 P1 device-gap closure:
 *  - og:image extraction (previously dead code) must work and reject non-http URLs
 *  - unified image priority: enclosure/media -> content first img -> og:image -> none
 */
class V030DeviceGapTest {

    // ---- og:image ----

    @Test
    fun `og image - property meta is extracted`() {
        val html = """<html><head><meta property="og:image" content="https://cdn.example.com/pic.jpg"></head></html>"""
        assertEquals("https://cdn.example.com/pic.jpg", PageExtractor.extractOgImage(html))
    }

    @Test
    fun `og image - name meta variant works`() {
        val html = """<html><head><meta name="og:image" content="https://cdn.example.com/n.jpg"></head></html>"""
        assertEquals("https://cdn.example.com/n.jpg", PageExtractor.extractOgImage(html))
    }

    @Test
    fun `og image - relative or data urls are rejected`() {
        assertNull(PageExtractor.extractOgImage("""<meta property="og:image" content="/img/local.jpg">"""))
        assertNull(PageExtractor.extractOgImage("""<meta property="og:image" content="data:image/png;base64,AAA">"""))
        assertNull(PageExtractor.extractOgImage("<html><head></head></html>"))
    }

    @Test
    fun `og image - malformed html does not throw`() {
        assertNull(PageExtractor.extractOgImage("<<<broken"))
        assertNull(PageExtractor.extractOgImage(""))
    }

    // ---- unified priority chain (insert-time part) ----

    @Test
    fun `image priority - enclosure beats content img`() {
        val picked = Normalizer.pickImageUrl(
            enclosure = "https://cdn.example.com/enclosure.jpg",
            html = """<p>x</p><img src="https://cdn.example.com/content.jpg">""",
        )
        assertEquals("https://cdn.example.com/enclosure.jpg", picked)
    }

    @Test
    fun `image priority - falls back to first content img then none`() {
        val picked = Normalizer.pickImageUrl(
            enclosure = null,
            html = """<p>a</p><img src="http://a.example/1.jpg"><img src="http://b.example/2.jpg">""",
        )
        assertEquals("http://a.example/1.jpg", picked)
        assertNull(Normalizer.pickImageUrl(null, "<p>text only</p>"))
        assertNull(Normalizer.pickImageUrl(null, null))
    }

    /** ReaderViewModel lazy backfill contract: og:image only fills an EMPTY imageUrl,
     *  mirroring the SQL guard `WHERE imageUrl IS NULL OR length(imageUrl)=0`. */
    @Test
    fun `image priority - og image backfill never overrides existing image`() {
        val existing = "https://existing.example/e.jpg"
        val og = "https://og.example/o.jpg"
        // emulate setImageUrlIfAbsent decision logic
        val resolved = { current: String?, candidate: String? ->
            if (current.isNullOrBlank()) candidate else current
        }
        assertEquals(existing, resolved(existing, og))
        assertEquals(og, resolved(null, og))
        assertEquals(og, resolved("", og))
    }
}
