package com.ljt.news.data.feeds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream

/**
 * 微博热搜 Top N fetcher.
 *
 * Primary (verified 2026-08-23): official web endpoint
 *   GET https://weibo.com/ajax/side/hotSearch
 *   headers: mobile User-Agent + Referer: https://weibo.com  -> data.realtime[{word, num}]
 *
 * Fallback: open-source aggregator 60s API (github.com/vikiboss/60s)
 *   GET https://60s.viki.moe/v2/weibo -> {code:200, data:[{title, hot_value, link}]}
 */
object HotList {

    const val SOURCE_WEIBO = "weibo"
    const val SOURCE_ZHIHU = "zhihu"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class HotEntry(val rank: Int, val title: String, val heat: Long?, val url: String)

    private const val MAX_BODY_BYTES = 1 * 1024 * 1024
    private val WAN_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*万")
    private val DIGITS_REGEX = Regex("\\d+")

    private fun JsonElement?.asStringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonElement?.asLongOrNull(): Long? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    // ---------- pure parsers (unit-testable) ----------

    fun parseWeiboDirect(body: String, limit: Int = 10): List<HotEntry> {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val realtime = (root["data"] as? JsonObject)?.get("realtime") as? JsonArray ?: return emptyList()
            realtime.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val word = (o["word"].asStringOrNull() ?: o["name"].asStringOrNull())?.trim().orEmpty()
                if (word.isEmpty()) return@mapNotNull null
                val num = o["num"].asLongOrNull()
                HotEntry(0, cleanWord(word), num, searchUrl(word))
            }.take(limit)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parse60s(body: String, limit: Int = 10): List<HotEntry> {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val codeEl = root["code"]
            val codeStr = codeEl.asStringOrNull()
            if (codeStr != "200" && codeStr != null) {
                if (codeEl.asLongOrNull() != 200L) return emptyList()
            }
            val arr = root["data"] as? JsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val title = o["title"].asStringOrNull()?.trim().orEmpty()
                if (title.isEmpty()) return@mapNotNull null
                val link = o["link"].asStringOrNull()
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                    ?: searchUrl(title)
                HotEntry(
                    0,
                    title,
                    o["hot_value"].asLongOrNull(),
                    link,
                )
            }.take(limit)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** strip leading rank markers like "1 " and trailing topic hashes kept readable */
    fun cleanWord(word: String): String =
        word.removePrefix("#").removeSuffix("#").trim()

    fun searchUrl(word: String): String =
        "https://s.weibo.com/weibo?q=" + java.net.URLEncoder.encode(word, "UTF-8")

    // ---------- network ----------

    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    private fun get(url: String, headers: Map<String, String>): String? = try {
        val b = okhttp3.Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            body.byteStream().use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf, 0, minOf(buf.size, MAX_BODY_BYTES + 1 - total))
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (total > MAX_BODY_BYTES) return null
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }
        }
    } catch (_: Exception) {
        null
    }

    private const val UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"

    suspend fun fetchWeiboTop(limit: Int = 10): Result<List<HotEntry>> = withContext(Dispatchers.IO) {
        val direct = get(
            "https://weibo.com/ajax/side/hotSearch",
            mapOf("Referer" to "https://weibo.com", "MWeibo-Pwa" to "1", "X-Requested-With" to "XMLHttpRequest"),
        )?.let { parseWeiboDirect(it, limit) }

        if (!direct.isNullOrEmpty()) {
            return@withContext Result.success(direct.mapIndexed { i, e -> e.copy(rank = i + 1) })
        }
        val fallback = get("https://60s.viki.moe/v2/weibo", emptyMap())
            ?.let { parse60s(it, limit) }
            ?.mapIndexed { i, e -> e.copy(rank = i + 1) }
            .orEmpty()
        if (fallback.isNotEmpty()) Result.success(fallback)
        else Result.failure(Exception(com.ljt.news.data.repo.ErrorMarkers.HOT_LIST_UNAVAILABLE))
    }

    // ---------- V0.3.0 P3: 知乎热榜 (HOTLIST source type, not disguised as RSS) ----------

    /** "292 万热度" / "1234万热度" -> heat value; plain digits pass through. */
    fun parseHeatText(text: String?): Long? {
        text ?: return null
        val wan = WAN_REGEX.find(text)?.groupValues?.get(1)
            ?.toDoubleOrNull()?.times(10_000)?.toLong()
        if (wan != null) return wan
        return DIGITS_REGEX.find(text)?.value?.toLongOrNull()
    }

    fun zhihuQuestionUrl(id: Long?): String =
        if (id != null && id > 0) "https://www.zhihu.com/question/$id" else "https://www.zhihu.com/hot"

    /**
     * Primary (verified 2026-08-24): GET https://api.zhihu.com/topstory/hot-list?limit=N
     * headers: mobile UA + Referer: https://www.zhihu/
     * -> data[].target.{title,id}, data[].detail_text ("292 万热度")
     */
    fun parseZhihuDirect(body: String, limit: Int = 10): List<HotEntry> {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val arr = root["data"] as? JsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val target = o["target"] as? JsonObject ?: return@mapNotNull null
                val title = target["title"].asStringOrNull()?.trim().orEmpty()
                if (title.isEmpty()) return@mapNotNull null
                HotEntry(
                    rank = 0,
                    title = title,
                    heat = parseHeatText(o["detail_text"].asStringOrNull()),
                    url = zhihuQuestionUrl(target["id"].asLongOrNull()),
                )
            }.take(limit)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchZhihuTop(limit: Int = 10): Result<List<HotEntry>> = withContext(Dispatchers.IO) {
        val primary = get(
            "https://api.zhihu.com/topstory/hot-list?limit=$limit",
            mapOf("Referer" to "https://www.zhihu.com/"),
        )?.let { parseZhihuDirect(it, limit) }
        if (!primary.isNullOrEmpty()) {
            return@withContext Result.success(primary.mapIndexed { i, e -> e.copy(rank = i + 1) })
        }
        // Fallback: same 60s aggregator family as weibo (title/link compatible with parse60s)
        val fallback = get("https://60s.viki.moe/v2/zhihu", emptyMap())
            ?.let { parse60s(it, limit) }
            ?.mapIndexed { i, e -> e.copy(rank = i + 1) }
            .orEmpty()
        if (fallback.isNotEmpty()) Result.success(fallback)
        else Result.failure(Exception(com.ljt.news.data.repo.ErrorMarkers.HOT_LIST_UNAVAILABLE))
    }

    /** Unified hotlist entry point — one dispatcher, no per-source branching at call sites. */
    suspend fun fetch(source: String, limit: Int = 10): Result<List<HotEntry>> = when (source) {
        SOURCE_WEIBO -> fetchWeiboTop(limit)
        SOURCE_ZHIHU -> fetchZhihuTop(limit)
        else -> Result.failure(Exception(com.ljt.news.data.repo.ErrorMarkers.HOT_LIST_UNKNOWN_SOURCE))
    }
}
