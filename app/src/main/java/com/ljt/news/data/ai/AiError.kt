package com.ljt.news.data.ai

import androidx.annotation.StringRes
import com.ljt.news.R
import retrofit2.HttpException
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Structured, user-facing AI error categories.
 *
 * V0.3.6: the business classification is unchanged — only the presentation is localized.
 * Each category now carries a string-resource id; the UI resolves it with the current app
 * language instead of embedding Chinese text here. Raw Java/Kotlin/OkHttp exception strings
 * are still never surfaced to the user.
 */
sealed class AiError(@StringRes val messageRes: Int) {
    /** 401 — bad / missing API key. */
    object AuthError : AiError(R.string.error_ai_auth)

    /** 403 — key works but is not allowed to use this model. */
    object PermissionDenied : AiError(R.string.error_ai_permission)

    /** 404 — wrong model slug or wrong base URL. */
    object ModelNotFound : AiError(R.string.error_ai_model_not_found)

    /** 429 — rate limited by the provider. */
    object RateLimit : AiError(R.string.error_ai_rate_limit)

    /** UnknownHost / ConnectException — device cannot reach the endpoint. */
    object NetworkOffline : AiError(R.string.error_ai_network_offline)

    /** SocketTimeoutException — response took too long (after retries exhausted). */
    object Timeout : AiError(R.string.error_ai_timeout)

    /** EOF / connection reset / SSL drop mid-stream (after retries exhausted). */
    object ConnectionInterrupted : AiError(R.string.error_ai_connection_interrupted)

    /** 5xx — provider server error. */
    object ServerError : AiError(R.string.error_ai_server_error)

    /** Empty or unparseable model response. */
    object InvalidResponse : AiError(R.string.error_ai_invalid_response)

    /** Anything else. */
    object Unknown : AiError(R.string.error_ai_unknown)

    companion object {
        /**
         * Stable, language-neutral markers thrown by the AI layer. They classify failures
         * without leaking provider text and without depending on any UI language.
         */
        const val MARKER_NOT_CONFIGURED = "AI_NOT_CONFIGURED"
        const val MARKER_EMPTY_RESPONSE = "AI_EMPTY_RESPONSE"
        const val MARKER_UNPARSEABLE = "AI_UNPARSEABLE"

        /**
         * Map a thrown error to a friendly [AiError].
         * HTTP status codes win; otherwise connection-layer types are classified by exception class.
         */
        fun from(e: Throwable?): AiError {
            if (e == null) return Unknown
            (e as? HttpException)?.let { he ->
                return when (he.code()) {
                    401 -> AuthError
                    403 -> PermissionDenied
                    404 -> ModelNotFound
                    429 -> RateLimit
                    in 500..599 -> ServerError
                    else -> Unknown
                }
            }
            val msg = e.message?.lowercase().orEmpty()
            return when {
                e is UnknownHostException || e is ConnectException -> NetworkOffline
                e is SocketTimeoutException -> Timeout
                e is EOFException || e is SocketException || e is SSLException -> ConnectionInterrupted
                e is java.io.IOException -> ConnectionInterrupted
                msg.contains("api key") ||
                    msg.contains(MARKER_NOT_CONFIGURED.lowercase()) ||
                    msg.contains("not configured") -> AuthError
                msg.contains(MARKER_EMPTY_RESPONSE.lowercase()) ||
                    msg.contains(MARKER_UNPARSEABLE.lowercase()) ||
                    msg.contains("empty response") ||
                    msg.contains("unparseable") -> InvalidResponse
                else -> Unknown
            }
        }
    }
}
