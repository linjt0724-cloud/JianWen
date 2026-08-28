package com.ljt.news.data.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Rating result for one article. */
data class Rating(val key: String, val rating: Int, val reason: String)

/**
 * Parses AI outputs defensively. All functions return empty/partial results on malformed
 * JSON instead of throwing — AI output quality must never crash the app.
 */
object AiOutputParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Expects {"items":[{"key":"...","rating":"fire|star|normal","reason":"..."}]} or a bare array. */
    fun parseRatings(raw: String): List<Rating> {
        val body = extractJsonBody(raw) ?: return emptyList()
        val array: JsonArray = try {
            when (val root = json.parseToJsonElement(body)) {
                is JsonArray -> root
                is JsonObject -> root["items"]?.jsonArray ?: return emptyList()
                else -> return emptyList()
            }
        } catch (_: Exception) {
            return emptyList()
        }
        val ratings = mutableListOf<Rating>()
        for (el in array) {
            val obj = el as? JsonObject ?: continue
            val key = obj["key"]?.jsonPrimitive?.content ?: continue
            val rating = normalizeRating(
                obj["rating"]?.jsonPrimitive?.intOrNull
                    ?: ratingWordToInt(obj["rating"]?.jsonPrimitive?.content),
            )
            val reason = obj["reason"]?.jsonPrimitive?.content?.take(120)
            ratings.add(Rating(key, rating, reason ?: ""))
        }
        return ratings
    }

    /**
     * V0.3.1: parse editorially-localized titles, keyed by article id.
     * Expects {"items":[{"id":123,"zh":"中文标题"}]} (or a bare array of the same shape).
     * Keyed-by-id — unlike the old positional zip — so a dropped/extra model item can
     * never shift a translation onto the wrong article.
     */
    fun parseTitleTranslations(raw: String): Map<Long, String> {
        val body = extractJsonBody(raw) ?: return emptyMap()
        val array: JsonArray = try {
            when (val root = json.parseToJsonElement(body)) {
                is JsonArray -> root
                is JsonObject -> root["items"]?.jsonArray ?: return emptyMap()
                else -> return emptyMap()
            }
        } catch (_: Exception) {
            return emptyMap()
        }
        val map = mutableMapOf<Long, String>()
        for (el in array) {
            val obj = el as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.longOrNull ?: continue
            val zh = obj["zh"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (zh.isNotEmpty()) map[id] = zh
        }
        return map
    }

    /** Extract first {...} or [...] block from noisy model output. */
    fun extractJsonBody(text: String): String? {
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

    fun ratingWordToInt(word: String?): Int? = when (word?.trim()?.lowercase()) {
        "fire", "important", "重要" -> 2
        "star", "noteworthy", "值得关注" -> 1
        "normal", "普通" -> 0
        else -> null
    }

    private fun normalizeRating(v: Int?): Int = when (v) {
        2 -> 2; 1 -> 1; 0 -> 0; else -> 0
    }
}
