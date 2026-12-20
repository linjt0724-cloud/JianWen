package com.ljt.news

import com.ljt.news.data.ai.AiClient
import com.ljt.news.data.ai.AiError
import com.ljt.news.data.ai.ChatMessage
import com.ljt.news.data.ai.ChatRequest
import com.ljt.news.data.ai.ChatResponse
import com.ljt.news.data.ai.ChatTransport
import com.ljt.news.data.ai.runIncrementalTranslation
import com.ljt.news.data.feeds.HotList
import com.ljt.news.data.feeds.PageExtractor
import com.ljt.news.data.repo.StorageManager
import com.ljt.news.ui.adaptive.AdaptiveLayoutPolicy
import com.ljt.news.ui.adaptive.FoldGeometry
import com.ljt.news.ui.adaptive.PaneMode
import com.ljt.news.ui.reader.clampParagraphTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Offline regression tests for the JIANWEN-CODE-REVIEW-OPT-01 fixes. */
class CodeReviewOptRegressionTest {

    @Test
    fun `runIncrementalTranslation rethrows CancellationException without calling onProgress`() = runTest {
        var progressCalls = 0
        var caught: Throwable? = null
        try {
            runIncrementalTranslation(
                paragraphs = listOf("first paragraph", "second paragraph"),
                existing = emptyMap(),
                translateChunk = { throw CancellationException("cancelled by caller") },
                onProgress = { progressCalls++ },
                chunkSize = 1,
            )
        } catch (e: CancellationException) {
            caught = e
        }
        assertTrue("Expected CancellationException to propagate", caught is CancellationException)
        assertEquals(0, progressCalls)
    }

    @Test
    fun `AiClient complete rethrows CancellationException`() = runTest {
        val cancellingTransport = object : ChatTransport {
            override suspend fun chat(request: ChatRequest): ChatResponse {
                throw CancellationException("scope cancelled")
            }
        }
        val client = AiClient(baseUrl = "https://example.com/v1", transport = cancellingTransport)
        var caught: Throwable? = null
        try {
            client.complete(ChatRequest(model = "test", messages = listOf(ChatMessage("user", "hi"))))
        } catch (e: CancellationException) {
            caught = e
        }
        assertTrue("Expected CancellationException to propagate", caught is CancellationException)
    }

    @Test
    fun `AiClient normalizeBaseUrl handles schemes whitespace and casing`() {
        assertEquals("https://httpx://foo/", AiClient.normalizeBaseUrl("httpx://foo"))
        assertEquals("https://api.example.com/v1/", AiClient.normalizeBaseUrl("  api.example.com/v1/chat/completions  "))
        assertEquals("HTTPS://api.example.com/v1/", AiClient.normalizeBaseUrl("HTTPS://api.example.com/v1/"))
        assertEquals("http://localhost:8080/v1/", AiClient.normalizeBaseUrl("http://localhost:8080/v1"))
    }

    @Test
    fun `AiClient constructor does not throw on malformed URL and complete fails cleanly`() = runTest {
        val client = AiClient(baseUrl = "http://invalid host with spaces")
        val result = client.complete(ChatRequest(model = "test", messages = listOf(ChatMessage("user", "hi"))))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `AiClient applyAuthHeaders rejects non-ASCII or newline API keys as AuthError`() {
        val errNewline = runCatching {
            AiClient.applyAuthHeaders(Request.Builder().url("https://example.com"), "sk-abc\ndef", false)
        }.exceptionOrNull()
        assertEquals(AiError.AuthError, AiError.from(errNewline))

        val errNonAscii = runCatching {
            AiClient.applyAuthHeaders(Request.Builder().url("https://example.com"), "sk-密钥", false)
        }.exceptionOrNull()
        assertEquals(AiError.AuthError, AiError.from(errNonAscii))

        val okReq = AiClient.applyAuthHeaders(Request.Builder().url("https://example.com"), "  sk-valid-123  ", false).build()
        assertEquals("Bearer sk-valid-123", okReq.header("Authorization"))
    }

    @Test
    fun `HotList parsers ignore JSON null titles and skip malformed siblings`() {
        val weiboJson = """
            {
              "data": {
                "realtime": [
                  {"word": null, "num": 100},
                  {"word": {"bad": 1}, "num": 200},
                  {"word": "有效热搜", "num": 300}
                ]
              }
            }
        """.trimIndent()
        val weibo = HotList.parseWeiboDirect(weiboJson)
        assertEquals(listOf("有效热搜"), weibo.map { it.title })

        val s60Json = """
            {
              "code": 200,
              "data": [
                {"title": null, "hot_value": 10},
                {"title": ["not-a-string"], "hot_value": 20},
                {"title": "有效条目", "hot_value": 30, "link": "https://example.com/a"}
              ]
            }
        """.trimIndent()
        val s60 = HotList.parse60s(s60Json)
        assertEquals(listOf("有效条目"), s60.map { it.title })
        assertEquals("https://example.com/a", s60.single().url)

        val zhihuJson = """
            {
              "data": [
                {"target": {"title": null, "id": 1}, "detail_text": "100 万热度"},
                {"target": {"title": {"obj": true}, "id": 2}, "detail_text": "200 万热度"},
                {"target": {"title": "有效知乎问题", "id": 42}, "detail_text": "292 万热度"}
              ]
            }
        """.trimIndent()
        val zhihu = HotList.parseZhihuDirect(zhihuJson)
        assertEquals(listOf("有效知乎问题"), zhihu.map { it.title })
        assertEquals(2_920_000L, zhihu.single().heat)
        assertEquals("https://www.zhihu.com/question/42", zhihu.single().url)
    }

    @Test
    fun `PageExtractor validates HTTP schemes strictly`() = runTest {
        assertNull(PageExtractor.extractOgImage("""<meta property="og:image" content="httpfoo://evil/img.png">"""))
        assertEquals(
            "HTTPS://example.com/cover.jpg",
            PageExtractor.extractOgImage("""<meta property="og:image" content="HTTPS://example.com/cover.jpg">"""),
        )
        assertNull(PageExtractor.fetch("file:///etc/hosts"))
    }

    @Test
    fun `AdaptiveLayoutPolicy ignores separating fold outside pane bounds`() {
        val leftOutside = FoldGeometry(vertical = true, startDp = -40f, endDp = 0f, separating = true)
        val rightOutside = FoldGeometry(vertical = true, startDp = 700f, endDp = 720f, separating = true)
        val insideTooNarrow = FoldGeometry(vertical = true, startDp = 120f, endDp = 140f, separating = true)

        assertEquals(PaneMode.LIST_DETAIL, AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, 700f, leftOutside).mode)
        assertEquals(PaneMode.LIST_DETAIL, AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, 700f, rightOutside).mode)
        assertEquals(PaneMode.SINGLE, AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, 700f, insideTooNarrow).mode)
    }

    @Test
    fun `StorageManager clearOldTranslationCaches rejects non-positive days`() = runTest {
        assertEquals(0, StorageManager.clearOldTranslationCaches(0))
        assertEquals(0, StorageManager.clearOldTranslationCaches(-7))
    }

    @Test
    fun `clampParagraphTarget handles empty list without crashing and clamps bounds`() {
        assertNull(clampParagraphTarget(current = -1, delta = 1, size = 0))
        assertNull(clampParagraphTarget(current = 0, delta = -1, size = 0))
        assertEquals(0, clampParagraphTarget(current = 0, delta = -5, size = 3))
        assertEquals(2, clampParagraphTarget(current = 1, delta = 5, size = 3))
        assertEquals(1, clampParagraphTarget(current = 0, delta = 1, size = 3))
    }
}
