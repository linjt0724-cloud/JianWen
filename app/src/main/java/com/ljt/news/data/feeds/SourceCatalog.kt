package com.ljt.news.data.feeds

import com.ljt.news.data.db.FeedEntity

/**
 * V0.3.0 P0: builtin source catalog reconciliation.
 *
 * Semantics (task book §6-§10):
 *  - The catalog (builtin_feeds.json) is the full source directory; Room holds ALL of it.
 *    User subscriptions are just the `enabled` flag — a source is never absent from Room
 *    merely because the user did not tick it.
 *  - Reconcile merges official metadata into existing rows while preserving user state
 *    (enabled / notifyMode / health fields) and user overrides (renamed name, custom category).
 *  - Builtin sources removed from the catalog get `deprecated = true` (soft state, never deleted),
 *    so favorites/history referencing them stay intact.
 *  - User-added feeds (`builtin = false`) are never touched.
 *
 * Pure function: takes existing rows + catalog entries, returns the exact list of rows to upsert.
 */
object SourceCatalog {

    data class Result(
        /** Rows to write back to Room (merged builtins + newly deprecated ones). */
        val upserts: List<FeedEntity>,
        val added: List<String>,
        val updated: List<String>,
        val deprecated: List<String>,
    )

    fun reconcile(existing: List<FeedEntity>, catalog: List<BuiltinFeed>): Result {
        val byId = existing.associateBy { it.id }
        val catalogIds = catalog.map { it.id }.toSet()
        val upserts = mutableListOf<FeedEntity>()
        val added = mutableListOf<String>()
        val updated = mutableListOf<String>()
        val deprecated = mutableListOf<String>()

        for (feed in catalog) {
            val current = byId[feed.id]
            if (current == null) {
                upserts += FeedEntity(
                    id = feed.id,
                    name = feed.name,
                    category = feed.category,
                    language = feed.language,
                    feedUrl = feed.feedUrl,
                    websiteUrl = feed.websiteUrl,
                    builtin = true,
                    enabled = feed.defaultEnabled,
                    sourceType = feed.sourceType,
                )
                added += feed.id
            } else {
                if (!current.builtin) continue // safety: never touch user rows even on id collision
                upserts += current.copy(
                    // official metadata refresh; user overrides win
                    name = if (current.nameCustom) current.name else feed.name,
                    category = if (current.categoryCustom) current.category else feed.category,
                    language = feed.language,
                    feedUrl = feed.feedUrl,
                    websiteUrl = feed.websiteUrl,
                    sourceType = feed.sourceType,
                    builtin = true,
                    deprecated = false, // re-added to catalog -> un-deprecate
                    // enabled / notifyMode / lastFetch* / failCount preserved via copy
                )
                updated += feed.id
            }
        }

        for (row in existing) {
            if (row.builtin && row.id !in catalogIds && !row.deprecated) {
                upserts += row.copy(deprecated = true)
                deprecated += row.id
            }
            // user feeds and already-deprecated rows: no write at all
        }

        return Result(upserts = upserts, added = added, updated = updated, deprecated = deprecated)
    }

    const val KEY_CATALOG_VERSION = "catalogVersion"
    const val KEY_LAST_RECONCILED_AT = "lastReconciledAt"
}
