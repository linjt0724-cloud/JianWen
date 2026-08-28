package com.ljt.news

import com.ljt.news.data.feeds.HotList
import com.ljt.news.domain.Bilingual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualTest {

    @Test
    fun `segments paragraphs headings and images`() {
        val html = "<h2>Intro</h2><p>First paragraph text.</p>" +
            "<p><img src=\"https://example.com/a.jpg\"></p>" +
            "<div><p>Second paragraph inside div, long enough to keep.</p></div>"
        val blocks = Bilingual.segment(html)
        assertTrue(blocks.any { it.kind == Bilingual.Kind.HEADING && it.original == "Intro" })
        assertEquals(2, blocks.count { it.kind == Bilingual.Kind.PARAGRAPH })
        assertTrue(blocks.any { it.kind == Bilingual.Kind.IMAGE && it.original.contains("a.jpg") })
    }

    @Test
    fun `translatable excludes images and short fragments`() {
        val blocks = listOf(
            Bilingual.Block(Bilingual.Kind.HEADING, "Head"),
            Bilingual.Block(Bilingual.Kind.IMAGE, "https://x.com/i.png"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "ok"), // too short
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "A real paragraph worth translating."),
        )
        assertEquals(listOf("A real paragraph worth translating."), Bilingual.translatableParagraphs(blocks))
    }

    @Test
    fun `parses wrapper json translation`() {
        val raw = """{"t":["第一段","第二段 <b>加粗</b>"]}"""
        val zh = Bilingual.parseTranslation(raw)
        assertEquals(listOf("第一段", "第二段 加粗"), zh)
    }

    @Test
    fun `parses bare array translation`() {
        val zh = Bilingual.parseTranslation("""["甲","乙","丙"]""")
        assertEquals(3, zh.size)
    }

    @Test
    fun `malformed translation yields empty not exception`() {
        assertTrue(Bilingual.parseTranslation("不是 JSON").isEmpty())
        assertTrue(Bilingual.parseTranslation("{\"t\": broken").isEmpty())
        assertTrue(Bilingual.parseTranslation("").isEmpty())
    }

    @Test
    fun `align maps translations to paragraph blocks in order`() {
        val blocks = listOf(
            Bilingual.Block(Bilingual.Kind.HEADING, "H"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P1"),
            Bilingual.Block(Bilingual.Kind.IMAGE, "img"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P2"),
        )
        val aligned = Bilingual.align(blocks, listOf("译一", "译二"))
        assertEquals("译一", aligned[1].zh)
        assertEquals("译二", aligned[3].zh)
        assertEquals(null, aligned[0].zh)
    }

    @Test
    fun `chinese detection skips translation for zh articles`() {
        assertTrue(Bilingual.isMostlyChinese("这是一条中文新闻标题，关于能源市场。"))
        assertTrue(!Bilingual.isMostlyChinese("OpenAI announces a new model release today"))
    }
}

class HotListParserTest {

    @Test
    fun `parses weibo direct endpoint shape`() {
        val body = """{"ok":1,"data":{"realtime":[
            {"word":"#话题一#","num":1234567,"rank":1},
            {"word":"话题二","num":88,"rank":2},
            {"realpos":1}
        ]}}"""
        val entries = HotList.parseWeiboDirect(body)
        assertEquals(2, entries.size)
        assertEquals("话题一", entries[0].title)
        assertEquals(1234567L, entries[0].heat)
        assertTrue(entries[0].url.startsWith("https://s.weibo.com/weibo?q="))
    }

    @Test
    fun `parses 60s fallback shape and caps limit`() {
        val items = (1..30).joinToString(",") { i ->
            """{"title":"热搜$i","hot_value":${100 - i},"link":"https://s.weibo.com/weibo?q=$i"}"""
        }
        val entries = HotList.parse60s("""{"code":200,"data":[$items]}""", limit = 10)
        assertEquals(10, entries.size)
        assertEquals("热搜1", entries[0].title)
    }

    @Test
    fun `garbled input returns empty list`() {
        assertTrue(HotList.parseWeiboDirect("forbidden").isEmpty())
        assertTrue(HotList.parse60s("{}").isEmpty())
        assertTrue(HotList.parseWeiboDirect("").isEmpty())
    }

    @Test
    fun `search url is urlencoded`() {
        val url = HotList.searchUrl("油价 上涨")
        assertTrue(url.startsWith("https://s.weibo.com/weibo?q="))
        assertTrue(!url.contains(" "))
    }
}
