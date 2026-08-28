package com.ljt.news.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Pure bilingual-reading logic: HTML -> segmentable blocks, AI translation output parsing,
 * and paragraph alignment. No Android deps — fully unit-testable.
 */
object Bilingual {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    enum class Mode { BILINGUAL, ZH_ONLY, ORIGINAL }

    /** One renderable block in the reader. */
    data class Block(
        val kind: Kind,
        val original: String,
        val zh: String? = null,
    )

    enum class Kind { HEADING, PARAGRAPH, IMAGE }

    /**
     * Split sanitized article HTML into ordered blocks.
     * Keeps headings separate so the reader can style them; images become IMAGE blocks.
     */
    fun segment(html: String): List<Block> {
        val body = Jsoup.parse(html).body()
        val blocks = mutableListOf<Block>()
        val seen = HashSet<String>()

        fun walk(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase()) {
                    "h1", "h2", "h3", "h4" -> {
                        val text = child.text().trim()
                        if (text.isNotEmpty()) blocks.add(Block(Kind.HEADING, text))
                    }
                    "p", "blockquote" -> {
                        val img = child.selectFirst("img")
                        if (img != null) addImage(img.attr("abs:src").ifEmpty { img.attr("src") }, seen, blocks)
                        val text = child.text().trim()
                        if (text.isNotEmpty()) blocks.add(Block(Kind.PARAGRAPH, text))
                    }
                    "img" -> addImage(child.attr("abs:src").ifEmpty { child.attr("src") }, seen, blocks)
                    "figure", "div", "section", "article", "ul", "ol", "table" -> walk(child)
                    else -> {
                        // leaf containers with stray text
                        val text = child.text().trim()
                        if (text.length > 40) blocks.add(Block(Kind.PARAGRAPH, text))
                    }
                }
            }
        }
        walk(body)

        // fallback: no structural paragraphs found -> whole text as one block
        if (blocks.none { it.kind == Kind.PARAGRAPH || it.kind == Kind.HEADING }) {
            val text = body.text().trim()
            if (text.isNotEmpty()) blocks.add(Block(Kind.PARAGRAPH, text))
        }
        return blocks
    }

    private fun addImage(src: String, seen: MutableSet<String>, blocks: MutableList<Block>) {
        if (src.isBlank() || !src.startsWith("http")) return
        if (!seen.add(src)) return
        if (blocks.none { it.kind == Kind.IMAGE && it.original == src }) {
            blocks.add(Block(Kind.IMAGE, src))
        }
    }

    /** Paragraph texts eligible for translation (skip images/headings shorter than 8 chars). */
    fun translatableParagraphs(blocks: List<Block>): List<String> =
        blocks.filter { it.kind == Kind.PARAGRAPH && it.original.length >= 4 }.map { it.original }

    /**
     * Parse AI translation output. Expected shape:
     *   {"t": ["段1译文", "段2译文", ...]}   or a bare ["...","..."] array.
     * Defensive: returns empty list on malformed input; never throws.
     */
    fun parseTranslation(raw: String): List<String> {
        val body = extractJsonBody(raw) ?: return emptyList()
        return try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
            val element = json.parseToJsonElement(body)
            val array = when (element) {
                is kotlinx.serialization.json.JsonArray -> element
                is kotlinx.serialization.json.JsonObject ->
                    (element["t"] ?: element["translations"] ?: element["items"])
                        ?.let { it as? kotlinx.serialization.json.JsonArray }
                        ?: return emptyList()
                else -> return emptyList()
            }
            array.mapNotNull { el ->
                ((el as? kotlinx.serialization.json.JsonObject)?.get("zh")
                    ?: (el as? kotlinx.serialization.json.JsonPrimitive))
                    ?.toString()
                    ?.removeSurrounding("\"")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && it != "null" }
            }.map { unescapeJson(it) }.map { stripInlineTags(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** translators sometimes echo inline markup; renderers show plain text */
    private fun stripInlineTags(s: String): String =
        s.replace(Regex("</?[a-zA-Z][^>]*>"), "").trim()

    private fun extractJsonBody(text: String): String? {
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val open = text[start]
        val close = if (open == '{') '}' else ']'
        var depth = 0
        var inString = false
        var escape = false
        for (i in start until text.length) {
            val c = text[i]
            if (escape) { escape = false; continue }
            when {
                inString && c == '\\' -> escape = true
                inString && c == '"' -> inString = false
                !inString && c == '"' -> inString = true
                !inString && c == open -> depth++
                !inString && c == close -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun unescapeJson(s: String): String =
        s.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")

    /**
     * Align translated paragraphs to source blocks by order of translatable paragraphs.
     * Missing translations leave zh = null for that block (graceful degradation).
     */
    fun align(blocks: List<Block>, translations: List<String>): List<Block> {
        if (translations.isEmpty()) return blocks
        val queue = ArrayDeque(translations)
        return blocks.map { block ->
            if (block.kind == Kind.PARAGRAPH && block.zh == null) {
                block.copy(zh = queue.removeFirstOrNull())
            } else block
        }
    }

    /** True when the string looks like Chinese already (no need to translate). */
    fun isMostlyChinese(text: String): Boolean {
        val cjk = text.count { it.code in 0x4E00..0x9FFF }
        val letters = text.count { it.isLetter() }
        return letters == 0 || cjk.toDouble() / letters > 0.35
    }

    // ---------- Resumable translation cache (V0.2.4) ----------

    /**
     * Indexed translation cache. Stored JSON shape (resumable):
     *   {"v":2,"map":{"0":"段0译文","3":"段3译文"}}
     * where keys are the GLOBAL paragraph indices of [translatableParagraphs].
     *
     * Legacy cached formats (a bare `["..."]` array or `{"t":[...]}`) are treated as a
     * fully-translated list keyed by order, so existing V0.2.3 caches keep rendering.
     * Never throws.
     */
    fun parseTranslationMap(rawJson: String?): Map<Int, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return try {
            val el = json.parseToJsonElement(rawJson)
            if (el is JsonObject && el.containsKey("map")) {
                val m = el["map"]?.let { it as? JsonObject } ?: return emptyMap()
                val out = mutableMapOf<Int, String>()
                for ((k, v) in m.entries) {
                    val idx = k.toIntOrNull() ?: continue
                    val zh = (v as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: continue
                    out[idx] = zh
                }
                out
            } else {
                parseTranslation(rawJson).mapIndexed { i, zh -> i to zh }.toMap()
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** Encode an index->zh map into the resumable cache JSON. */
    fun encodeTranslationMap(map: Map<Int, String>): String = buildJsonObject {
        put("v", 2)
        putJsonObject("map") {
            map.forEach { (k, v) -> put(k.toString(), v) }
        }
    }.toString()

    /** Align a translation map onto blocks by global paragraph index. */
    fun alignWithMap(blocks: List<Block>, map: Map<Int, String>): List<Block> {
        if (map.isEmpty()) return blocks
        var paraIdx = -1
        return blocks.map { block ->
            if (block.kind == Kind.PARAGRAPH) {
                paraIdx++
                val zh = map[paraIdx]
                if (zh != null) block.copy(zh = zh) else block
            } else {
                block
            }
        }
    }

    /** Reader entry: parse any translation cache (legacy or resumable) and align. */
    fun alignedBlocks(blocks: List<Block>, json: String?): List<Block> =
        alignWithMap(blocks, parseTranslationMap(json))
}
