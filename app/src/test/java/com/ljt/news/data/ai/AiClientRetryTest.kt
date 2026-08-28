package com.ljt.news.data.ai

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * DEF-101 / DEF-104: AiClient.complete() retry policy over a scripted fake transport.
 * Covers connection-layer interruptions, transient 5xx, rate-limit, and non-retryable 4xx.
 * No live HTTP / MockWebServer — runs fully on the JVM.
 */
class AiClientRetryTest {

    private class FakeTransport(private val script: ArrayDeque<suspend () -> ChatResponse>) : ChatTransport {
        val calls = mutableListOf<ChatRequest>()
        override suspend fun chat(request: ChatRequest): ChatResponse {
            calls.add(request)
            val action = script.removeFirst()
            return action()
        }
    }

    private fun ok(content: String) = ChatResponse(
        listOf(ChatChoice(message = ChatChoiceMessage(content = content))),
    )

    /** Build an HttpException with the given HTTP status code. */
    private fun httpError(code: Int): HttpException {
        @Suppress("DEPRECATION")
        val body = ResponseBody.create("application/json".toMediaType(), "{}")
        return HttpException(Response.error<Any>(code, body))
    }

    private val req = ChatRequest("m", listOf(ChatMessage("user", "hi")))

    // Case 1: connection reset first, then success
    @Test
    fun `SocketException then success recovers`() = runTest {
        val t = FakeTransport(
            ArrayDeque(
                listOf(
                    { throw SocketException("connection reset") },
                    { ok("""{"t":["ok"]}""") },
                ),
            ),
        )
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertTrue(r.isSuccess)
        assertEquals(2, t.calls.size)
    }

    // Case 2: EOFException first, then success
    @Test
    fun `EOFException then success recovers`() = runTest {
        val t = FakeTransport(
            ArrayDeque(
                listOf(
                    { throw java.io.EOFException("stream closed") },
                    { ok("""{"t":["ok"]}""") },
                ),
            ),
        )
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertTrue(r.isSuccess)
        assertEquals(2, t.calls.size)
    }

    // Case 3: persistent SocketTimeoutException exhausts attempts (maxAttempts = 4)
    @Test
    fun `persistent timeout fails after maxAttempts`() = runTest {
        val t = FakeTransport(
            ArrayDeque(
                List(4) { { throw SocketTimeoutException("read timed out") } },
            ),
        )
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertFalse(r.isSuccess)
        assertEquals(4, t.calls.size)
    }

    // Case 4: 401 is NOT retried
    @Test
    fun `401 is not retried`() = runTest {
        val t = FakeTransport(ArrayDeque(listOf { throw httpError(401) }))
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertFalse(r.isSuccess)
        assertEquals(1, t.calls.size)
    }

    // Case 5: 404 is NOT retried
    @Test
    fun `404 is not retried`() = runTest {
        val t = FakeTransport(ArrayDeque(listOf { throw httpError(404) }))
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertFalse(r.isSuccess)
        assertEquals(1, t.calls.size)
    }

    // Case 6: 429 is retried, then success
    @Test
    fun `429 is retried then succeeds`() = runTest {
        val t = FakeTransport(
            ArrayDeque(
                listOf(
                    { throw httpError(429) },
                    { ok("""{"t":["ok"]}""") },
                ),
            ),
        )
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertTrue(r.isSuccess)
        assertEquals(2, t.calls.size)
    }

    // Case 7: 503 then success
    @Test
    fun `503 then success recovers`() = runTest {
        val t = FakeTransport(
            ArrayDeque(
                listOf(
                    { throw httpError(503) },
                    { ok("""{"t":["ok"]}""") },
                ),
            ),
        )
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertTrue(r.isSuccess)
        assertEquals(2, t.calls.size)
    }

    // Bonus: UnknownHostException (no network) fails fast, no retries
    @Test
    fun `no network fails fast without retries`() = runTest {
        val t = FakeTransport(ArrayDeque(listOf { throw UnknownHostException("unable to resolve host") }))
        val r = AiClient("https://x/v1", "k", transport = t).complete(req)
        assertFalse(r.isSuccess)
        assertEquals(1, t.calls.size)
    }
}
