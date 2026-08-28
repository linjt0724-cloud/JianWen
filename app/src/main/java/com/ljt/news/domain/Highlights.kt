package com.ljt.news.domain

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * V0.3.0 P4: paragraph-level highlights (single color, first version).
 * Stored as JSON int array of block indexes on the article row.
 */
object Highlights {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(ids: Collection<Int>): String = json.encodeToString(ids.toList())

    fun decode(jsonText: String?): Set<Int> =
        if (jsonText.isNullOrBlank()) emptySet()
        else runCatching { json.decodeFromString<List<Int>>(jsonText).toSet() }.getOrDefault(emptySet())
}
