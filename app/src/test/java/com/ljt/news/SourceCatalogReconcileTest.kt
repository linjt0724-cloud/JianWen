package com.ljt.news

import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.feeds.BuiltinFeed
import com.ljt.news.data.feeds.BuiltinFeeds
import com.ljt.news.data.feeds.SourceCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * V0.3.0 P0 gate: builtin source catalog reconciliation (task book §11).
 * Covers the 5 mandatory cases plus user-override preservation and soft deprecation.
 */
class SourceCatalogReconcileTest {

    private fun catalogFeed(id: String, url: String = "https://example.com/$id/rss", name: String = "Feed $id",
                            category: String = "ai", defaultEnabled: Boolean = true) =
        BuiltinFeed(id = id, name = name, category = category, language = "en",
            feedUrl = url, websiteUrl = "https://example.com/$id", defaultEnabled = defaultEnabled)

    private fun entity(id: String, builtin: Boolean = true, enabled: Boolean = true,
                       name: String = "Feed $id", category: String = "ai",
                       nameCustom: Boolean = false, categoryCustom: Boolean = false,
                       deprecated: Boolean = false) =
        FeedEntity(id = id, name = name, category = category, language = "en",
            feedUrl = "https://example.com/$id/rss", websiteUrl = "https://example.com/$id",
            builtin = builtin, enabled = enabled, notifyMode = 1,
            lastFetchAt = 123L, lastStatusOk = true, failCount = 2, lastError = null,
            nameCustom = nameCustom, categoryCustom = categoryCustom, deprecated = deprecated)

    /** 11 sources like the legacy onboarding seed (5 ai + 4 tech + 2 energy). */
    private fun legacyRoom(): List<FeedEntity> =
        (1..5).map { entity("ai-$it") } + (1..4).map { entity("tech-$it") } +
            (1..2).map { entity("energy-$it") }

    /** Full 64-source catalog whose first 11 ids overlap the legacy Room seed. */
    private fun fullCatalog(n: Int = 64): List<BuiltinFeed> {
        val legacyIds = (1..5).map { "ai-$it" } + (1..4).map { "tech-$it" } + (1..2).map { "energy-$it" }
        val extras = (1..(n - legacyIds.size)).map { "extra-$it" }
        return (legacyIds + extras).map { catalogFeed(it) }
    }

    // ---- Case 1: legacy Room with 11 sources, catalog has 64 -> Room ends with 64 builtins ----

    @Test
    fun `case1 - legacy 11 sources upgraded to full catalog`() {
        val room = legacyRoom()
        val catalog = fullCatalog(64)
        val result = SourceCatalog.reconcile(room, catalog)

        assertEquals(11, result.updated.size)
        assertEquals(53, result.added.size)
        val finalIds = (room + result.upserts.filter { it.id !in room.map(FeedEntity::id) })
            .map { it.id }.toSet()
        assertEquals(64, finalIds.intersect(catalog.map { it.id }.toSet()).size)
        // every catalog source present exactly once
        val written = result.upserts.map { it.id }
        assertEquals(written.size, written.toSet().size)
    }

    // ---- Case 2: disabled source stays disabled after reconciliation ----

    @Test
    fun `case2 - enabled=false survives reconciliation`() {
        val room = listOf(entity("src-1", enabled = false), entity("user-x", builtin = false))
        val catalog = listOf(catalogFeed("src-1"), catalogFeed("src-2"))
        val merged = SourceCatalog.reconcile(room, catalog).upserts.first { it.id == "src-1" }
        assertFalse(merged.enabled)
        // user state fields preserved
        assertEquals(1, merged.notifyMode)
        assertEquals(123L, merged.lastFetchAt)
    }

    // ---- Case 3: official URL update keeps user enabled state ----

    @Test
    fun `case3 - official url refresh keeps enabled state`() {
        val room = listOf(entity("src-1", enabled = true))
        val catalog = listOf(catalogFeed("src-1", url = "https://new.example.com/rss"))
        val merged = SourceCatalog.reconcile(room, catalog).upserts.single()
        assertEquals("https://new.example.com/rss", merged.feedUrl)
        assertTrue(merged.enabled)
    }

    // ---- Case 4: user-added custom feeds are never touched ----

    @Test
    fun `case4 - user custom rss survives upgrade untouched`() {
        val custom = entity("u_abc123", builtin = false, name = "My Blog", category = "other")
        val room = legacyRoom() + custom
        val result = SourceCatalog.reconcile(room, fullCatalog(64))

        assertFalse(custom.id in result.upserts.map { it.id })
        assertFalse(custom.id in result.deprecated)
        // even an id collision between catalog and a user row must not rewrite the user row
        val collision = SourceCatalog.reconcile(
            listOf(entity("clash", builtin = false)),
            listOf(catalogFeed("clash")),
        )
        assertTrue(collision.upserts.isEmpty())
    }

    // ---- Case 5: running reconciliation twice does not duplicate or drift ----

    @Test
    fun `case5 - reconciliation is idempotent, no duplicate rows`() {
        val room = legacyRoom()
        val catalog = fullCatalog(64)
        val first = SourceCatalog.reconcile(room, catalog)
        val stateAfterFirst = (room + first.upserts.filter { u -> room.none { it.id == u.id } })
            .sortedBy { it.id }

        val second = SourceCatalog.reconcile(stateAfterFirst, catalog)
        val stateAfterSecond = (stateAfterFirst + second.upserts.filter { u -> stateAfterFirst.none { it.id == u.id } })
            .sortedBy { it.id }

        assertTrue(second.added.isEmpty())
        assertTrue(second.deprecated.isEmpty())
        assertEquals(stateAfterFirst.size, stateAfterSecond.size)
        assertEquals(
            stateAfterFirst.map { it.id to it.enabled },
            stateAfterSecond.map { it.id to it.enabled },
        )
    }

    // ---- Extra: user renames / custom categories survive official metadata refresh ----

    @Test
    fun `user overrides - renamed name and custom category are kept`() {
        val room = listOf(
            entity("src-1", name = "我的名字", category = "my-cat", nameCustom = true, categoryCustom = true),
        )
        val catalog = listOf(catalogFeed("src-1", name = "Official Name", category = "official"))
        val merged = SourceCatalog.reconcile(room, catalog).upserts.single()
        assertEquals("我的名字", merged.name)
        assertEquals("my-cat", merged.category)
        assertTrue(merged.nameCustom && merged.categoryCustom)
    }

    @Test
    fun `official rename applies when user never touched the name`() {
        val room = listOf(entity("src-1")) // default name "Feed src-1", not customized
        val catalog = listOf(catalogFeed("src-1", name = "New Official Name"))
        val merged = SourceCatalog.reconcile(room, catalog).upserts.single()
        assertEquals("New Official Name", merged.name)
        assertFalse(merged.nameCustom)
    }

    // ---- Extra: removed builtin source -> soft deprecate, never delete; re-add revives ----

    @Test
    fun `removed builtin is soft-deprecated then revived when re-added`() {
        val room = listOf(entity("src-1"), entity("src-gone"))
        val catalog = listOf(catalogFeed("src-1"))

        val result = SourceCatalog.reconcile(room, catalog)
        assertEquals(listOf("src-gone"), result.deprecated)
        val gone = result.upserts.first { it.id == "src-gone" }
        assertTrue(gone.deprecated)

        val revived = SourceCatalog.reconcile(result.upserts, catalog + catalogFeed("src-gone"))
        val back = revived.upserts.first { it.id == "src-gone" }
        assertFalse(back.deprecated)
    }

    // ---- Real asset parses in the new catalog format ----

    @Test
    fun `real builtin_feeds asset parses as versioned catalog with all sources`() {
        val f = File("src/main/assets/builtin_feeds.json")
        assumeTrue(f.exists())
        val catalog = BuiltinFeeds.loadCatalog(f.readText())
        assertTrue("catalogVersion should be >= 3, was ${catalog.catalogVersion}", catalog.catalogVersion >= 3)
        assertEquals(70, catalog.feeds.size)
        assertNotNull(catalog.feeds.firstOrNull { it.id == "tnews365" })
        // P2: chinanews must be in the catalog (task-book top priority domestic source)
        assertEquals(
            "TELEGRAM_PUBLIC",
            catalog.feeds.first { it.id == "tnews365" }.sourceType,
        )
        assertNotNull(catalog.feeds.firstOrNull { it.id == "chinanews-scroll" })
    }
}
