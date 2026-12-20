package com.ljt.news.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

@Serializable
data class ChatMessage(val role: String, val content: String)

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.3,
    @SerialName("max_tokens") val maxTokens: Int = 1500,
    @SerialName("response_format") val responseFormat: ResponseFormat? = null,
)

@Serializable
data class ResponseFormat(val type: String)

@Serializable
data class ChatChoiceMessage(val role: String = "assistant", val content: String = "")

@Serializable
data class ChatChoice(val index: Int = 0, val message: ChatChoiceMessage = ChatChoiceMessage())

@Serializable
data class ChatResponse(val choices: List<ChatChoice> = emptyList())

interface ChatCompletionsApi {
    @POST("chat/completions")
    suspend fun chat(@Body body: ChatRequest): ChatResponse
}

/**
 * Pluggable transport behind [AiClient.complete]. Production uses the Retrofit-backed
 * [defaultTransport]; tests inject a scripted fake so the retry policy is unit-testable
 * without a live HTTP server.
 */
interface ChatTransport {
    suspend fun chat(request: ChatRequest): ChatResponse
}

/**
 * OpenAI-compatible /chat/completions client.
 * Works with DeepSeek/Kimi/GLM/Qwen/Gemini/OpenRouter.
 *
 * @param forceOpenRouterHeaders for tests; when true the OpenRouter headers are always added.
 * @param transport override the HTTP transport (tests only); defaults to a Retrofit client.
 * @param onRetry optional callback (no sensitive data) fired before each retry attempt.
 */
class AiClient(
    baseUrl: String,
    apiKey: String = "",
    forceOpenRouterHeaders: Boolean = false,
    transport: ChatTransport? = null,
    private val onRetry: ((String) -> Unit)? = null,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        isLenient = true
    }

    private val api: ChatTransport = transport ?: defaultTransport(baseUrl, apiKey, forceOpenRouterHeaders)

    /**
     * Returns assistant message text.
     *
     * Retries on:
     *  - rate-limit (429, honoring `Retry-After` when present)
     *  - transient 5xx
     *  - connection-layer interruptions (SocketException / EOFException / SocketTimeoutException /
     *    other IOException) — these are exactly what unstable free tiers (e.g. Ox Alpha) throw
     *    mid-stream, and previously caused an immediate hard failure.
     *
     * Does NOT retry:
     *  - auth/format errors (401/403/404/400)
     *  - definitive network-outage signals (UnknownHost/ConnectException) — fails fast instead.
     *
     * Never logs the request body or API key.
     */
    suspend fun complete(request: ChatRequest): Result<String> {
        val maxAttempts = 4
        var lastError: Throwable? = null
        repeat(maxAttempts) { attempt ->
            val outcome: Result<String> = try {
                val resp = api.chat(request)
                val text = resp.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                // V0.3.6: language-neutral marker (never shown raw — see AiError.from).
                if (text.isEmpty()) Result.failure(Exception(AiError.MARKER_EMPTY_RESPONSE)) else Result.success(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (outcome.isSuccess) return outcome
            val error = outcome.exceptionOrNull()!!
            lastError = error
            when (val plan = RetryPlan.forError(error, attempt)) {
                is RetryPlan.Fail -> return outcome
                is RetryPlan.Wait -> {
                    if (attempt < maxAttempts - 1) {
                        onRetry?.invoke(
                            "retry model=${request.model} type=${error::class.simpleName} " +
                                "attempt=${attempt + 1}/$maxAttempts waitMs=${plan.ms}",
                        )
                        delay(plan.ms)
                    }
                }
            }
        }
        return Result.failure(lastError ?: Exception(AiError.MARKER_EMPTY_RESPONSE))
    }

    private fun defaultTransport(baseUrl: String, apiKey: String, forceOpenRouter: Boolean): ChatTransport {
        val delegate by lazy {
            val normalized = normalizeBaseUrl(baseUrl)
            val openRouter = forceOpenRouter || normalized.contains("openrouter.ai", ignoreCase = true)
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(
                    baseClient.newBuilder()
                        .addInterceptor(AuthInterceptor(apiKey, openRouter))
                        .build(),
                )
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ChatCompletionsApi::class.java)
        }
        return object : ChatTransport {
            override suspend fun chat(request: ChatRequest): ChatResponse = delegate.chat(request)
        }
    }

    companion object {
        private val baseClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(180, TimeUnit.SECONDS)
                .build()
        }

        fun normalizeBaseUrl(url: String): String {
            var u = url.trim().trimEnd('/')
            if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
                u = "https://$u"
            }
            // user may paste the full endpoint; strip so Retrofit appends "chat/completions"
            u = u.removeSuffix("/chat/completions")
            return "$u/"
        }

        /**
         * Applies auth + provider headers to a request builder.
         * Exposed for unit testing without a live HTTP server.
         * @param apiKey raw key (never logged by callers)
         * @param isOpenRouter when true adds OpenRouter's recommended referer/title headers
         */
        internal fun applyAuthHeaders(
            builder: okhttp3.Request.Builder,
            apiKey: String,
            isOpenRouter: Boolean,
        ): okhttp3.Request.Builder = builder.apply {
            val key = apiKey.trim()
            if (key.isNotEmpty()) {
                if (key.any { it !in '\u0021'..'\u007E' }) {
                    throw IllegalStateException(AiError.MARKER_NOT_CONFIGURED)
                }
                header("Authorization", "Bearer $key")
            }
            if (isOpenRouter) {
                // OpenRouter recommends these headers for free-tier routing/quotas.
                // Values must be ASCII (OkHttp rejects non-ASCII header values).
                header("HTTP-Referer", "https://github.com/ljt-news/simple-news")
                header("X-Title", "JianWen")
            }
        }
    }
}

/** Decides whether a thrown error should be retried, and how long to wait. */
private sealed interface RetryPlan {
    object Fail : RetryPlan
    class Wait(val ms: Long) : RetryPlan

    companion object {
        fun forError(e: Throwable, attempt: Int): RetryPlan {
            (e as? HttpException)?.let { he ->
                return when (he.code()) {
                    429 -> Wait(retryAfterMs(he) ?: backoff(attempt))
                    401, 403, 404, 400 -> Fail
                    in 500..599 -> Wait(backoff(attempt))
                    else -> Fail
                }
            }
            return when (e) {
                is java.net.UnknownHostException,
                is java.net.ConnectException,
                -> Fail // no route / DNS failure → network is down, don't burn 4 attempts

                is java.net.SocketTimeoutException -> Wait(backoff(attempt))
                is java.io.EOFException,
                is java.net.SocketException,
                is javax.net.ssl.SSLException,
                -> Wait(backoff(attempt))

                is java.io.IOException -> Wait(backoff(attempt))
                else -> Fail
            }
        }

        /** 1.5s, 3s, 4.5s, 6s — bounded exponential backoff. */
        fun backoff(attempt: Int): Long = 1500L * (attempt + 1)

        /** Honor server `Retry-After` (seconds), clamped to a sane bound. */
        fun retryAfterMs(he: HttpException): Long? {
            val raw = he.response()?.headers()?.get("Retry-After") ?: return null
            val secs = raw.toLongOrNull() ?: return null
            return (secs * 1000).coerceIn(500, 30_000)
        }
    }
}

/** Injects Authorization and provider-specific headers. Key is never logged. */
private class AuthInterceptor(private val apiKey: String, private val isOpenRouter: Boolean) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = AiClient.applyAuthHeaders(chain.request().newBuilder(), apiKey, isOpenRouter).build()
        return chain.proceed(req)
    }
}
