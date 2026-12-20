package com.ljt.news.data.repo

import com.ljt.news.data.db.ArticleDao
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.FeedDao
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.db.HotItemEntity
import com.ljt.news.data.feeds.BuiltinFeeds
import com.ljt.news.data.feeds.ArticleIdentity
import com.ljt.news.data.feeds.HotList
import com.ljt.news.data.feeds.Normalizer
import com.ljt.news.data.feeds.RssFetcher
import com.ljt.news.data.feeds.SourceCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class FeedResult(val feedId: String, val ok: Boolean, val newCount: Int,
                      val inserted: List<ArticleEntity> = emptyList(), val error: String? = null)
data class RefreshResult(val newArticles: List<ArticleEntity>, val results: List<FeedResult>)

class NewsRepository(
    private val feedDao: FeedDao,
    private val articleDao: ArticleDao,
    private val hotDao: com.ljt.news.data.db.HotDao,
    private val catalogMetaDao: com.ljt.news.data.db.CatalogMetaDao? = null,
    private val eventClusterDao: com.ljt.news.data.db.EventClusterDao? = null,
    private val fetcher: RssFetcher = RssFetcher(),
) {
    /** V0.3.1: never run two full refresh passes at once (worker vs manual/open refresh). */
    private val refreshMutex = Mutex()

    fun observeFeeds(): Flow<List<FeedEntity>> = feedDao.observeAll()

    /**
     * V0.3.0 P0: reconcile the builtin source catalog (builtin_feeds.json) with Room.
     * Adds missing sources, refreshes official metadata, preserves user state, soft-deprecates
     * removed builtin sources. Safe to run on every app start; idempotent.
     */
    suspend fun reconcileBuiltinCatalog(catalogText: String): SourceCatalog.Result? {
        val metaDao = catalogMetaDao ?: return null
        val catalog = BuiltinFeeds.loadCatalog(catalogText)
        val existing = feedDao.getAll()
        val result = SourceCatalog.reconcile(existing, catalog.feeds)
        if (result.upserts.isNotEmpty()) {
            feedDao.upsertAll(result.upserts)
            // Article rows retain a display snapshot for light list queries. Synchronize at the
            // metadata write boundary instead of adding joins to every home/search DAO path.
            for (feed in result.upserts) synchronizeArticleMetadata(feed)
        }
        val now = System.currentTimeMillis()
        metaDao.put(com.ljt.news.data.db.CatalogMetaEntity(SourceCatalog.KEY_CATALOG_VERSION, catalog.catalogVersion.toString()))
        metaDao.put(com.ljt.news.data.db.CatalogMetaEntity(SourceCatalog.KEY_LAST_RECONCILED_AT, now.toString()))
        return result
    }

    fun observeHot(source: String = HotList.SOURCE_WEIBO): Flow<List<HotItemEntity>> = hotDao.observe(source)

    /** Keep existing article snapshots consistent after any Feed rename/category edit. */
    suspend fun synchronizeArticleMetadata(feed: FeedEntity): Int =
        articleDao.syncFeedMetadata(feed.id, feed.name, feed.category.ifBlank { "other" })

    suspend fun refreshEnabled(): RefreshResult {
        val feeds = feedDao.getEnabled()
        return refresh(feeds)
    }

    /** All entry points, including a single-source refresh from Subscription, share this lock. */
    suspend fun refresh(feeds: List<FeedEntity>): RefreshResult = refreshMutex.withLock {
        refreshUnlocked(feeds)
    }

    private suspend fun refreshUnlocked(feeds: List<FeedEntity>): RefreshResult = withContext(Dispatchers.Default) {
        coroutineScope {
            val semaphore = Semaphore(4)
            val now = System.currentTimeMillis()
            val jobs = feeds.map { feed ->
                async {
                    semaphore.withPermit {
                        refreshWithAdapter(feed, now)
                    }
                }
            }
            val results = jobs.awaitAll()
            RefreshResult(results.flatMap { it.inserted }, results)
        }
    }

    /**
     * V0.3.0 P3: single dispatch point for source types — no if/else on feed ids
     * scattered across the app. HOTLIST/API sources are not article feeds.
     */
    private fun adapterFor(feed: FeedEntity): com.ljt.news.data.feeds.ArticleSourceAdapter =
        when (com.ljt.news.data.feeds.SourceType.of(feed.sourceType)) {
            com.ljt.news.data.feeds.SourceType.TELEGRAM_PUBLIC -> telegramAdapter
            else -> rssAdapter
        }

    private val rssAdapter by lazy { com.ljt.news.data.feeds.RssSourceAdapter(fetcher) }
    private val telegramAdapter by lazy { com.ljt.news.data.feeds.TelegramSourceAdapter() }

    private suspend fun refreshWithAdapter(feed: FeedEntity, now: Long): FeedResult {
        return try {
            val drafts = adapterFor(feed).fetch(feed)
            val entities = drafts.map { d ->
                ArticleEntity(
                    feedId = feed.id,
                    feedName = feed.name,
                    category = feed.category.ifBlank { "other" },
                    dedupKey = ArticleIdentity.primaryDedupKey(feed.id, d.guid, d.link, d.title, d.publishedAt),
                    guid = d.guid,
                    link = d.link ?: "",
                    title = d.title,
                    author = d.author,
                    publishedAt = d.publishedAt,
                    summaryText = Normalizer.htmlToText(d.summaryHtml),
                    contentHtml = d.contentHtml,
                    imageUrl = d.imageUrl,
                )
            }
            insertFresh(feed, now, entities)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            feedDao.markFetched(feed.id, now, ok = false, error = e.message?.take(200))
            FeedResult(feed.id, ok = false, newCount = 0, error = e.message)
        }
    }

    /** V0.2: refresh weibo hot search Top 10 into hot_items (failure isolated). */
    suspend fun refreshHot(): Result<Int> = refreshHotlist(HotList.SOURCE_WEIBO)

    /** V0.3.0 P3: unified hotlist refresh by source key (weibo / zhihu). */
    suspend fun refreshHotlist(source: String, limit: Int = 10): Result<Int> =
        HotList.fetch(source, limit).mapCatching { entries ->
            val now = System.currentTimeMillis()
            hotDao.replaceSource(
                entries.map { e ->
                    HotItemEntity(source = source, rank = e.rank, title = e.title,
                        heat = e.heat, url = e.url, fetchedAt = now)
                },
                source,
            )
            entries.size
        }.onFailure { if (it is CancellationException) throw it }

    private suspend fun insertFresh(feed: FeedEntity, now: Long, rawEntities: List<ArticleEntity>): FeedResult {
        // Room's unique dedupKey index blocks same-key races. This additional semantic pass
        // covers older rows whose raw URL GUID had a volatile fragment (e.g. BBC #0/#1), while
        // retaining every stored row and its personal/AI state.
        val occupiedKeys = articleDao.identityRowsForFeed(feed.id)
            .flatMapTo(linkedSetOf()) { row ->
                ArticleIdentity.equivalenceKeys(feed.id, row.guid, row.link, row.title, row.publishedAt)
            }
        val entities = rawEntities.filter { entity ->
            val keys = ArticleIdentity.equivalenceKeys(
                feed.id, entity.guid, entity.link, entity.title, entity.publishedAt,
            )
            if (keys.any { it in occupiedKeys }) false else {
                occupiedKeys += keys
                true
            }
        }.groupBy { it.dedupKey }.map { it.value.first() }
        val ids = articleDao.insertAll(entities)
        // V0.3.1 fix: map the REAL row ids back onto the entities so the FTS row joins
        // correctly. V0.3.0 wrote rowid 0 for every new article, making new content
        // unsearchable until the next full startup reindex.
        val inserted = entities.mapIndexedNotNull { i, e ->
            val realId = ids[i]
            if (realId == -1L) null else e.copy(id = realId)
        }
        // keep FTS index warm with the real ids (incremental maintenance)
        inserted.forEach { a ->
            articleDao.ftsUpsert(a.id, a.title, a.titleZh, a.feedName, a.summaryText, a.contentHtml)
        }
        feedDao.markFetched(feed.id, now, ok = true, error = null)
        return FeedResult(feed.id, ok = true, newCount = inserted.size, inserted = inserted, error = null)
    }

    /** Add a user feed after a successful probe. Returns the stored entity. */
    suspend fun addUserFeed(url: String, name: String?, category: String): Result<FeedEntity> {
        return fetcher.probe(url).mapCatching { preview ->
            val id = "u_" + sha256(preview.resolvedUrl).take(16)
            val existing = feedDao.getById(id)
            if (existing != null) return Result.failure(Exception(com.ljt.news.data.repo.ErrorMarkers.FEED_ALREADY_EXISTS))
            val feed = FeedEntity(
                id = id,
                name = (name ?: preview.name ?: preview.websiteUrl ?: url).trim(),
                category = category,
                language = "",
                feedUrl = preview.resolvedUrl,
                websiteUrl = preview.websiteUrl ?: preview.resolvedUrl,
                builtin = false,
            )
            feedDao.insertIfAbsent(feed)
            feed
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun importBuiltin(selected: List<FeedEntity>) = feedDao.upsertAll(selected)

    // ---------- V0.3.0 P6: same-event clustering ----------

    /**
     * Rebuild event clusters from recently fetched articles (rules-only, no AI).
     * Runs after every refresh; replaces the cluster table in one transaction.
     * V0.3.1: moved to the Default dispatcher — clustering thousands of rows on the
     * main thread was a freeze contributor.
     */
    suspend fun rebuildEventClusters(timeWindowMs: Long = com.ljt.news.domain.EventClusterer.DEFAULT_WINDOW_MS): Int =
        kotlinx.coroutines.withContext(Dispatchers.Default) {
            val since = System.currentTimeMillis() - timeWindowMs * 2 // 48h window for a 24h moving cluster
            val recent = articleDao.recentClusterRows(since)
            val clusters = com.ljt.news.domain.EventClusterer.clusterRows(recent, timeWindowMs)
                // V0.3.2 P2: ≥2 different sources OR same-source consecutive reports (≥3) only.
                // A single source with two articles is NOT an event anymore.
                .filter { com.ljt.news.domain.EventClusterer.isEvent(it) }
            val dao = eventClusterDao ?: return@withContext 0
            dao.replaceAll(
                clusters.map { c ->
                    com.ljt.news.data.db.EventClusterEntity(
                        title = c.title,
                        articleIdsJson = com.ljt.news.data.repo.JsonLists.encodeLongs(c.articleIds),
                        sourcesJson = com.ljt.news.data.repo.JsonLists.encodeStrings(c.sources),
                        firstAt = c.firstAt,
                        lastAt = c.lastAt,
                    )
                },
            )
            clusters.size
        }

    // ---------- V0.3.0 P4: full-text search index ----------

    /**
     * V0.3.1: conditional reindex — only rebuilds when the article table and the FTS
     * index disagree (legacy rows inserted before incremental indexing went live).
     * Startup no longer pays a full read-every-contentHtml + rebuild pass on every launch.
     */
    suspend fun reindexSearch() {
        val count = articleDao.count()
        if (count == 0) return
        if (articleDao.ftsCount() == count) return // already in sync — incremental path handles the rest
        articleDao.rebuildFts()
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val CATEGORY_ALL = "all"
        const val CATEGORY_HOT = "hot"
        val CATEGORIES = listOf("ai", "tech", "world", "finance", "energy", "sports", "zh", "other")

        /**
         * V0.3.6: **display only** — maps a stable internal category ID to a string resource.
         *
         * The IDs themselves (`all`/`hot`/`ai`/`tech`/`world`/`finance`/`energy`/`sports`/`zh`/
         * `other`) are persisted business values and are never translated, rewritten or
         * affected by the UI language (任务书 §9).
         */
        @androidx.annotation.StringRes
        fun categoryLabelRes(c: String): Int = when (c) {
            "all" -> com.ljt.news.R.string.category_all
            "hot" -> com.ljt.news.R.string.category_hot
            "ai" -> com.ljt.news.R.string.category_ai
            "tech" -> com.ljt.news.R.string.category_tech
            "world" -> com.ljt.news.R.string.category_world
            "finance" -> com.ljt.news.R.string.category_finance
            "energy" -> com.ljt.news.R.string.category_energy
            "sports" -> com.ljt.news.R.string.category_sports
            "zh" -> com.ljt.news.R.string.category_zh
            "other" -> com.ljt.news.R.string.category_other
            else -> com.ljt.news.R.string.category_other
        }
    }
}
