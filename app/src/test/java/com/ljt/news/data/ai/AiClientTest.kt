package com.ljt.news.data.ai

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiClientTest {

    private fun baseRequest(): Request.Builder =
        Request.Builder().url("https://example.com/v1/chat/completions")

    @Test
    fun `Authorization Bearer header is added when apiKey present`() {
        val req = AiClient.applyAuthHeaders(baseRequest(), "test-key-123", false).build()
        assertEquals("Bearer test-key-123", req.header("Authorization"))
    }

    @Test
    fun `Authorization header omitted when apiKey blank`() {
        val req = AiClient.applyAuthHeaders(baseRequest(), "", false).build()
        assertNull(req.header("Authorization"))
    }

    @Test
    fun `OpenRouter gets HTTP-Referer and X-Title headers`() {
        val req = AiClient.applyAuthHeaders(baseRequest(), "openrouter-key", true).build()
        assertEquals("Bearer openrouter-key", req.header("Authorization"))
        assertEquals("https://github.com/ljt-news/simple-news", req.header("HTTP-Referer"))
        assertEquals("JianWen", req.header("X-Title"))
    }

    @Test
    fun `non-OpenRouter does not get OpenRouter headers`() {
        val req = AiClient.applyAuthHeaders(baseRequest(), "zhipu-key", false).build()
        assertEquals("Bearer zhipu-key", req.header("Authorization"))
        assertNull(req.header("HTTP-Referer"))
        assertNull(req.header("X-Title"))
    }

    @Test
    fun `normalizeBaseUrl handles trailing slash and chat completions suffix`() {
        assertEquals("https://api.zhipu.cn/api/paas/v4/", AiClient.normalizeBaseUrl("https://api.zhipu.cn/api/paas/v4"))
        assertEquals("https://api.zhipu.cn/api/paas/v4/", AiClient.normalizeBaseUrl("https://api.zhipu.cn/api/paas/v4/"))
        assertEquals("https://api.zhipu.cn/api/paas/v4/", AiClient.normalizeBaseUrl("https://api.zhipu.cn/api/paas/v4/chat/completions"))
    }

    @Test
    fun `normalizeBaseUrl prepends https when scheme missing`() {
        assertEquals("https://openrouter.ai/api/v1/", AiClient.normalizeBaseUrl("openrouter.ai/api/v1"))
    }
}
