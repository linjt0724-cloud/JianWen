package com.ljt.news

import com.ljt.news.data.ai.AiOutputParser
import com.ljt.news.data.feeds.Normalizer
import com.ljt.news.data.repo.ProviderConfig
import com.ljt.news.domain.Bilingual
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.2.3 Beta Polish test suite:
 * translation robustness, multi-provider config serialization, image URL selection.
 * DB migration 2->3 is compile-verified by KSP + validated on device via覆盖安装.
 */
class V023PolishTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------- Translation ----------

    @Test
    fun `parseTranslation handles valid json array`() {
        val out = Bilingual.parseTranslation("""{"t":["一","二","三"]}""")
        assertEquals(listOf("一", "二", "三"), out)
    }

    @Test
    fun `parseTranslation survives markdown fences and prose`() {
        val fenced = """
            好的，以下是翻译：
            ```json
            {"t":["甲"]}
            ```
            以上。
        """.trimIndent()
        assertEquals(listOf("甲"), Bilingual.parseTranslation(fenced))
    }

    @Test
    fun `parseTranslation returns empty on malformed output instead of crashing`() {
        assertTrue(Bilingual.parseTranslation("完全不是 JSON").isEmpty())
        assertTrue(Bilingual.parseTranslation("{\"t\":").isEmpty())
        assertTrue(Bilingual.parseTranslation("").isEmpty())
    }

    @Test
    fun `isMostlyChinese detects zh vs en`() {
        assertTrue(Bilingual.isMostlyChinese("这是一条中文新闻标题"))
        assertTrue(!Bilingual.isMostlyChinese("OpenAI releases new model"))
    }

    @Test
    fun `rating parser still tolerant for shared AI pipeline`() {
        val parsed = AiOutputParser.parseRatings("""{"items":[{"key":"a","rating":"fire","reason":"x"}]}""")
        assertEquals(1, parsed.size)
        assertEquals("a", parsed[0].key)
    }

    // ---------- Multi-provider config (T6) ----------

    @Test
    fun `provider config round-trips through json`() {
        val list = listOf(
            ProviderConfig("id1", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4.7-flash", "cipher1"),
            ProviderConfig("id2", "OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free"),
        )
        val encoded = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
        val decoded = json.decodeFromString(ListSerializer(ProviderConfig.serializer()), encoded)
        assertEquals(list, decoded)
    }

    @Test
    fun `provider config tolerates unknown keys and blank cipher default`() {
        val decoded = json.decodeFromString(
            ListSerializer(ProviderConfig.serializer()),
            """[{"id":"x","name":"N","baseUrl":"https://a","model":"m","future":"ignored"}]""",
        )
        assertEquals(1, decoded.size)
        assertEquals("", decoded[0].keyCipher)
        assertTrue(decoded[0].configured)
    }

    @Test
    fun `provider with blank model is not configured`() {
        val p = ProviderConfig("x", "N", "https://a", " ")
        assertTrue(!p.configured)
    }

    // ---------- Image URL selection (T3) ----------

    @Test
    fun `enclosure wins when valid http url`() {
        assertEquals(
            "https://example.com/a.jpg",
            Normalizer.pickImageUrl("https://example.com/a.jpg", "<img src=\"https://b.com/c.png\">"),
        )
    }

    @Test
    fun `falls back to first img in html when no enclosure`() {
        assertEquals(
            "https://cdn.example.com/pic.webp",
            Normalizer.pickImageUrl(null, "<p>x</p><img src='https://cdn.example.com/pic.webp'>"),
        )
    }

    @Test
    fun `no image anywhere returns null`() {
        assertNull(Normalizer.pickImageUrl(null, "<p>纯文字</p>"))
        assertNull(Normalizer.pickImageUrl(null, null))
        assertNull(Normalizer.pickImageUrl(null, ""))
    }

    @Test
    fun `bad urls are rejected - relative, data uri, broken scheme`() {
        assertNull(Normalizer.pickImageUrl("/relative/a.jpg", null))
        assertNull(Normalizer.pickImageUrl("data:image/png;base64,AAAA", null))
        assertNull(Normalizer.pickImageUrl("javascript:alert(1)", null))
        assertNull(Normalizer.pickImageUrl(null, "<img src=\"/relative/b.jpg\">"))
        assertNull(Normalizer.pickImageUrl(null, "<img src=\"data:image/gif;base64,AAAA\">"))
    }

    @Test
    fun `domain helper parses host from link`() {
        assertNotNull(com.ljt.news.ui.reader.domainOf("https://www.example.com/x?y=1"))
        assertEquals("www.example.com", com.ljt.news.ui.reader.domainOf("https://www.example.com/x?y=1"))
        assertNull(com.ljt.news.ui.reader.domainOf("not-a-url"))
    }
}
