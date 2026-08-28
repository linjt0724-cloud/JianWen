package com.ljt.news

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V0.3.3 (ISSUE 2): 竹新社 builtin 配置回归 — 国际中文新闻应落在 `world`（国际）分类，
 * 语言保持 `zh`，且走 Telegram 公开适配器。任一处回退都会让 竹新社 重新回到错误的分类。
 */
class V033BuiltinConfigTest {

    private fun tnews365Window(): String {
        val json = File("src/main/assets/builtin_feeds.json").readText()
        val idx = json.indexOf("\"id\": \"tnews365\"")
        assertTrue("tnews365 must exist in builtin_feeds.json", idx > 0)
        return json.substring(idx, (idx + 400).coerceAtMost(json.length))
    }

    @Test
    fun `tnews365 - category world, language zh, telegram adapter`() {
        val w = tnews365Window()
        assertTrue("category must be world", "\"category\": \"world\"" in w)
        assertTrue("language must stay zh", "\"language\": \"zh\"" in w)
        assertTrue("sourceType must be TELEGRAM_PUBLIC", "\"sourceType\": \"TELEGRAM_PUBLIC\"" in w)
        assertTrue("defaultEnabled should stay true", "\"defaultEnabled\": true" in w)
    }
}
