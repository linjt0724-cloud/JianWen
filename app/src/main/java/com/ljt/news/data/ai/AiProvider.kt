package com.ljt.news.data.ai

import android.util.Log

/** Pluggable chat provider so development/tests work without a real API key. */
interface AiProvider {
    /** Returns raw completion text. */
    suspend fun complete(system: String, user: String, jsonMode: Boolean = false): Result<String>

    /** Quick connectivity test. */
    suspend fun testConnection(): Result<String> =
        complete("You are a health check.", "Reply with exactly: OK")
}

class OpenAiCompatProvider(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : AiProvider {

    private val client = AiClient(
        baseUrl,
        apiKey,
        onRetry = { msg -> Log.d("AiClient", msg) },
    )

    override suspend fun complete(system: String, user: String, jsonMode: Boolean): Result<String> {
        // V0.3.6: language-neutral marker — the UI maps it to a localized AiError message.
        if (apiKey.isBlank()) return Result.failure(Exception(AiError.MARKER_NOT_CONFIGURED))
        val request = ChatRequest(
            model = model,
            messages = listOf(ChatMessage("system", system), ChatMessage("user", user)),
            responseFormat = if (jsonMode) ResponseFormat("json_object") else null,
        )
        return client.complete(request)
    }
}

/**
 * Deterministic mock used for development and tests when no API key is configured.
 * Mirrors the exact output shapes of the real prompts.
 */
class MockAiProvider : AiProvider {

    var failMode: Boolean = false

    override suspend fun complete(system: String, user: String, jsonMode: Boolean): Result<String> {
        if (failMode) return Result.failure(Exception("Mock AI failure"))
        return when {
            jsonMode && user.contains("IMPORTANTNESS") -> Result.success(
                """{"items":[${user.lineSequence()
                    .filter { it.startsWith("- ") }
                    .mapIndexedNotNull { idx, line ->
                        val key = line.substringAfter("|").substringBefore("|").trim()
                        if (key.isEmpty()) null
                        else """{"key":"$key","rating":"${if (idx == 0) "fire" else "star"}","reason":"Mock 判定"}"""
                    }
                    .joinToString(",")}]}""",
            )
            user.contains("DAILY_BRIEF") -> Result.success(MOCK_BRIEF)
            else -> Result.success(MOCK_SUMMARY)
        }
    }

    companion object {
        const val MOCK_SUMMARY = "核心内容\n• Mock 要点一：这是一条用于开发与测试的模拟摘要\n• Mock 要点二：验证 UI 与缓存链路\n• Mock 要点三：AI 失败不影响 RSS 功能"
        const val MOCK_BRIEF = "今日重点\n\n1. Mock 新闻一\n一句话总结：这是模拟简报的第一条。\n\n2. Mock 新闻二\n一句话总结：这是模拟简报的第二条。\n\n今天整体发生了什么\n这是 Mock 简报的总结段落，用于无 Key 场景的开发与测试。"
    }
}
