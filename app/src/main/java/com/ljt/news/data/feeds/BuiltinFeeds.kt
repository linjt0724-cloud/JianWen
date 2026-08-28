package com.ljt.news.data.feeds

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BuiltinFeed(
    val id: String,
    val name: String,
    val category: String,
    val language: String,
    val feedUrl: String,
    val websiteUrl: String,
    val defaultEnabled: Boolean = true,
    val recommended: Boolean = true,
    /** V0.3.0: SourceType name; default RSS_ATOM */
    val sourceType: String = "RSS_ATOM",
)

/**
 * V0.3.0: builtin source catalog with its own version, independent of app versionCode.
 * Bump [BuiltinCatalog.catalogVersion] whenever builtin_feeds.json content changes;
 * reconciliation re-syncs Room from the catalog on every app start regardless.
 */
@Serializable
data class BuiltinCatalog(
    val catalogVersion: Int = 1,
    val feeds: List<BuiltinFeed> = emptyList(),
)

object BuiltinFeeds {
    private val json = Json { ignoreUnknownKeys = true }

    /** V0.2.x format: bare JSON array of feeds. */
    fun loadLegacy(assetText: String): List<BuiltinFeed> = json.decodeFromString(assetText)

    /** V0.3.0+ format: {"catalogVersion": N, "feeds": [...]}. Falls back to legacy array. */
    fun loadCatalog(assetText: String): BuiltinCatalog =
        runCatching { json.decodeFromString<BuiltinCatalog>(assetText) }
            .getOrElse { BuiltinCatalog(catalogVersion = 1, feeds = loadLegacy(assetText)) }
}
