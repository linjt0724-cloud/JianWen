package com.ljt.news.data.repo

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** V0.3.0 P6: JSON array codec for cluster payloads (article ids / source names). */
object JsonLists {
    private val json = Json { ignoreUnknownKeys = true }

    fun encodeLongs(ids: List<Long>): String = json.encodeToString(ids)

    fun encodeStrings(values: List<String>): String = json.encodeToString(values)

    fun decodeLongs(raw: String?): List<Long> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<Long>>(raw) }.getOrDefault(emptyList())

    fun decodeStrings(raw: String?): List<String> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
}
