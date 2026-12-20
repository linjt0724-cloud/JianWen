package com.ljt.news.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedDao {
    @Query("SELECT * FROM feeds ORDER BY category, name")
    fun observeAll(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM feeds WHERE enabled = 1 AND deprecated = 0")
    suspend fun getEnabled(): List<FeedEntity>

    /** V0.3.3: enabled source ids as a Flow so the home feed re-composes when a
     *  subscription is toggled (subscription controls what the home shows). */
    @Query("SELECT id FROM feeds WHERE enabled = 1")
    fun observeEnabledIds(): Flow<List<String>>

    @Query("SELECT * FROM feeds")
    suspend fun getAll(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getById(id: String): FeedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(feeds: List<FeedEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query("DELETE FROM feeds WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE feeds SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    /** V0.3.0 P7: source hiding (keep subscription, hide from home feed) */
    @Query("SELECT id FROM feeds WHERE hidden = 1")
    fun observeHiddenIds(): Flow<List<String>>

    @Query("UPDATE feeds SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: String, hidden: Boolean)

    @Query("UPDATE feeds SET notifyMode = :mode WHERE id = :id")
    suspend fun setNotifyMode(id: String, mode: Int)

    @Query("UPDATE feeds SET lastFetchAt = :at, lastStatusOk = :ok, failCount = CASE WHEN :ok THEN 0 ELSE failCount + 1 END, lastError = :error WHERE id = :id")
    suspend fun markFetched(id: String, at: Long, ok: Boolean, error: String?)

    @Query("SELECT COUNT(*) FROM feeds")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM feeds WHERE builtin = 1 AND deprecated = 0")
    suspend fun builtinCount(): Int
}

@Dao
interface CatalogMetaDao {
    @Query("SELECT * FROM catalog_meta WHERE `key` = :key")
    suspend fun get(key: String): CatalogMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(meta: CatalogMetaEntity)

    @Query("SELECT * FROM catalog_meta")
    suspend fun getAll(): List<CatalogMetaEntity>
}

@Dao
interface ArticleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(articles: List<ArticleEntity>): List<Long>

    @Query("SELECT * FROM articles WHERE (:category = 'all' OR category = :category) AND (:includeRead OR read = 0) ORDER BY publishedAt DESC LIMIT :limit OFFSET :offset")
    fun observePage(category: String, includeRead: Boolean, limit: Int, offset: Int): Flow<List<ArticleEntity>>

    /**
     * V0.3.1: list-page light projection — reads only card columns, filters hidden sources
     * and (optionally) important-rated articles in SQL so the main thread never materializes
     * tens of thousands of full rows. Pass a non-empty sentinel in [hiddenIds] / [clusterIds]
     * when there is nothing to filter on (empty IN() lists are illegal in SQLite).
     */
    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE (:category = 'all' OR category = :category) " +
            "AND (:includeRead OR read = 0) " +
            "AND feedId IN (:enabledIds) " +
            "AND (:ratedOnly = 0 OR aiRating >= 1 OR id IN (:clusterIds)) " +
            "AND (:since IS NULL OR publishedAt >= :since) " +
            "ORDER BY publishedAt DESC LIMIT :limit OFFSET :offset",
    )
    fun observeListPage(
        category: String,
        includeRead: Boolean,
        enabledIds: List<String>,
        ratedOnly: Boolean,
        clusterIds: List<Long>,
        limit: Int,
        offset: Int,
        since: Long? = null,
    ): Flow<List<ArticleListRow>>

    /** V0.3.5: light identity snapshot used to block legacy/volatile-key duplicate inserts. */
    data class IdentityRow(
        val guid: String?,
        val link: String,
        val title: String,
        val publishedAt: Long,
    )

    @Query("SELECT guid, link, title, publishedAt FROM articles WHERE feedId = :feedId ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun identityRowsForFeed(feedId: String, limit: Int = 2_000): List<IdentityRow>

    /** V0.3.5: make persisted Article snapshots follow the current stable Feed metadata. */
    @Query(
        "UPDATE articles SET feedName = :feedName, category = :category " +
            "WHERE feedId = :feedId AND (feedName != :feedName OR category != :category)",
    )
    suspend fun syncFeedMetadata(feedId: String, feedName: String, category: String): Int

    @Query("SELECT * FROM articles WHERE favorite = 1 ORDER BY publishedAt DESC")
    fun observeFavorites(): Flow<List<ArticleEntity>>

    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE favorite = 1 ORDER BY publishedAt DESC LIMIT 500",
    )
    fun observeFavoritesList(): Flow<List<ArticleListRow>>

    @Query("SELECT * FROM articles WHERE id = :id")
    fun observeById(id: Long): Flow<ArticleEntity?>

    @Query("SELECT * FROM articles WHERE id = :id")
    suspend fun getById(id: Long): ArticleEntity?

    /** V0.3.0 P6: batch fetch for event clusters, chunked to stay well under SQLite's 999-param limit on API 26-29. */
    @Query("SELECT * FROM articles WHERE id IN (:ids)")
    suspend fun getByIdsChunk(ids: List<Long>): List<ArticleEntity>

    suspend fun getByIds(ids: List<Long>): List<ArticleEntity> {
        if (ids.isEmpty()) return emptyList()
        if (ids.size <= SQLITE_IN_CHUNK_SIZE) return getByIdsChunk(ids)
        return ids.chunked(SQLITE_IN_CHUNK_SIZE).flatMap { getByIdsChunk(it) }
    }

    /** V0.3.0 P6: candidate window for clustering (48h keeps the moving 24h window warm) */
    @Query("SELECT * FROM articles WHERE publishedAt > :since ORDER BY publishedAt DESC LIMIT 4000")
    suspend fun recentArticles(since: Long): List<ArticleEntity>

    data class ClusterArticleRow(
        val id: Long,
        val feedName: String,
        val title: String,
        val publishedAt: Long,
    )

    @Query("SELECT id, feedName, title, publishedAt FROM articles WHERE publishedAt > :since ORDER BY publishedAt DESC LIMIT 4000")
    suspend fun recentClusterRows(since: Long): List<ClusterArticleRow>

    @Query("UPDATE articles SET read = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    /** V0.2.3: reading history — marks read and records open time in one write */
    @Query("UPDATE articles SET read = 1, openedAt = :at WHERE id = :id")
    suspend fun markOpened(id: Long, at: Long)

    /** V0.2.3: most recently opened articles */
    @Query("SELECT * FROM articles WHERE openedAt IS NOT NULL ORDER BY openedAt DESC LIMIT 200")
    fun observeHistory(): Flow<List<ArticleEntity>>

    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE openedAt IS NOT NULL ORDER BY openedAt DESC LIMIT 200",
    )
    fun observeHistoryList(): Flow<List<ArticleListRow>>

    /** V0.2.3: local search over title / translated title / source / summary */
    @Query(
        "SELECT * FROM articles WHERE title LIKE '%' || :q || '%' " +
            "OR titleZh LIKE '%' || :q || '%' " +
            "OR feedName LIKE '%' || :q || '%' " +
            "OR summaryText LIKE '%' || :q || '%' " +
            "ORDER BY publishedAt DESC LIMIT 100",
    )
    fun search(q: String): Flow<List<ArticleEntity>>

    // ---------- V0.3.0 P4: full-text search (FTS4) + personal layer ----------

    /** FTS4 index: keep in sync with the article row (rowid = article id). */
    @Query(
        "INSERT OR REPLACE INTO articles_fts(rowid, title, titleZh, feedName, summaryText, contentHtml) " +
            "VALUES (:id, :title, :titleZh, :feedName, :summary, :content)",
    )
    suspend fun ftsInsert(id: Long, title: String, titleZh: String?, feedName: String, summary: String?, content: String?)

    @Query("DELETE FROM articles_fts")
    suspend fun ftsClear()

    /** V0.3.1: how many rows are currently indexed (cheap sync check for conditional rebuild). */
    @Query("INSERT INTO articles_fts(rowid,title,titleZh,feedName,summaryText,contentHtml) SELECT id,title,titleZh,feedName,summaryText,contentHtml FROM articles")
    suspend fun ftsInsertAllArticles()

    /** Rebuild FTS4 entirely inside SQLite in a single transaction (no heap copy of contentHtml). */
    @Transaction
    suspend fun rebuildFts() {
        ftsClear()
        ftsInsertAllArticles()
    }

    @Query("SELECT COUNT(*) FROM articles_fts")
    suspend fun ftsCount(): Int

    /** V0.3.1: keep the FTS index warm when a translated title lands (incremental maintenance). */
    @Query("UPDATE articles_fts SET titleZh = :titleZh WHERE rowid = :id")
    suspend fun ftsUpdateTitleZh(id: Long, titleZh: String)

    /** V0.3.1: keep the FTS index warm when full-text/og content is backfilled. */
    @Query("UPDATE articles_fts SET contentHtml = :content, summaryText = :summary WHERE rowid = :id")
    suspend fun ftsUpdateContent(id: Long, summary: String?, content: String?)

    /** V0.3.1: ensure a row exists even when the article was inserted before FTS went live. */
    @Query(
        "INSERT OR REPLACE INTO articles_fts(rowid, title, titleZh, feedName, summaryText, contentHtml) " +
            "VALUES (:id, :title, :titleZh, :feedName, :summary, :content)",
    )
    suspend fun ftsUpsert(id: Long, title: String, titleZh: String?, feedName: String, summary: String?, content: String?)

    /** FTS4 join search: query must be a valid FTS MATCH expression (built by caller). */
    @Query(
        "SELECT a.* FROM articles a INNER JOIN articles_fts f ON f.rowid = a.id " +
            "WHERE articles_fts MATCH :match ORDER BY a.publishedAt DESC LIMIT 100",
    )
    fun ftsSearch(match: String): Flow<List<ArticleEntity>>

    /** V0.3.1: FTS search over the light list projection (no full rows on the search page). */
    @Query(
        "SELECT a.id, a.feedId, a.feedName, a.category, a.publishedAt, a.title, a.titleZh, " +
            "a.summaryText, a.imageUrl, a.read, a.favorite, a.aiRating, a.aiReason, a.guid, a.link, " +
            "a.readLater, a.note, a.highlightsJson " +
            "FROM articles a INNER JOIN articles_fts f ON f.rowid = a.id " +
            "WHERE articles_fts MATCH :match ORDER BY a.publishedAt DESC LIMIT 100",
    )
    fun ftsSearchList(match: String): Flow<List<ArticleListRow>>

    /**
     * V0.3.1: LIKE-based search over the light projection — fallback so Chinese substrings
     * match even though the unicode61 FTS tokenizer can't split contiguous CJK text.
     */
    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE title LIKE '%' || :q || '%' OR titleZh LIKE '%' || :q || '%' " +
            "OR feedName LIKE '%' || :q || '%' OR summaryText LIKE '%' || :q || '%' " +
            "ORDER BY publishedAt DESC LIMIT 100",
    )
    fun searchList(q: String): Flow<List<ArticleListRow>>

    @Query("SELECT * FROM articles WHERE readLater = 1 ORDER BY publishedAt DESC LIMIT 500")
    fun observeReadLater(): Flow<List<ArticleEntity>>

    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE readLater = 1 ORDER BY publishedAt DESC LIMIT 500",
    )
    fun observeReadLaterList(): Flow<List<ArticleListRow>>

    @Query("SELECT * FROM articles WHERE note IS NOT NULL AND length(note) > 0 ORDER BY publishedAt DESC LIMIT 500")
    fun observeNoted(): Flow<List<ArticleEntity>>

    @Query(
        "SELECT id, feedId, feedName, category, publishedAt, title, titleZh, summaryText, imageUrl, " +
            "read, favorite, aiRating, aiReason, guid, link, readLater, note, highlightsJson FROM articles " +
            "WHERE note IS NOT NULL AND length(note) > 0 ORDER BY publishedAt DESC LIMIT 500",
    )
    fun observeNotedList(): Flow<List<ArticleListRow>>

    /** V0.3.0 P4: full search index snapshot (id + searchable text columns). */
    data class FtsRow(
        val id: Long,
        val title: String,
        val titleZh: String?,
        val feedName: String,
        val summaryText: String?,
        val contentHtml: String?,
    )

    @Query("SELECT id, title, titleZh, feedName, summaryText, contentHtml FROM articles")
    suspend fun ftsRows(): List<FtsRow>

    @Query("UPDATE articles SET readLater = :on WHERE id = :id")
    suspend fun setReadLater(id: Long, on: Boolean)

    @Query("UPDATE articles SET note = :text WHERE id = :id")
    suspend fun saveNote(id: Long, text: String?)

    @Query("UPDATE articles SET highlightsJson = :json WHERE id = :id")
    suspend fun saveHighlights(id: Long, json: String?)

    /** V0.2.3: cache AI key-points extraction */
    @Query("UPDATE articles SET keyPoints = :text WHERE id = :id")
    suspend fun saveKeyPoints(id: Long, text: String)

    @Query("UPDATE articles SET favorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Long, fav: Boolean)

    @Query("UPDATE articles SET aiSummary = :summary, aiUpdatedAt = :at WHERE id = :id")
    suspend fun saveSummary(id: Long, summary: String, at: Long)

    @Query("UPDATE articles SET aiRating = :rating, aiReason = :reason, aiUpdatedAt = :at WHERE dedupKey = :dedupKey")
    suspend fun saveRatingByKey(dedupKey: String, rating: Int?, reason: String?, at: Long)

    /** V0.2: batch title translation */
    @Query("UPDATE articles SET titleZh = :titleZh WHERE id = :id")
    suspend fun saveTitleZh(id: Long, titleZh: String)

    /** V0.2: full paragraph translation cache */
    @Query("UPDATE articles SET translationJson = :json, translatedAt = :at WHERE id = :id")
    suspend fun saveTranslation(id: Long, json: String, at: Long)

    /** V0.2: lazy full-text extraction cache */
    @Query("UPDATE articles SET contentHtml = :html WHERE id = :id AND (contentHtml IS NULL OR length(contentHtml) < :minLen)")
    suspend fun fillContentHtmlIfShorter(id: Long, html: String, minLen: Int)

    /** V0.3.0 P1: backfill thumbnail from og:image only when the article has no image yet */
    @Query("UPDATE articles SET imageUrl = :url WHERE id = :id AND (imageUrl IS NULL OR length(imageUrl) = 0)")
    suspend fun setImageUrlIfAbsent(id: Long, url: String)

    @Query("SELECT * FROM articles WHERE publishedAt BETWEEN :from AND :to ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun inTimeRange(from: Long, to: Long, limit: Int = 60): List<ArticleEntity>

    /** V0.2: newest untranslated non-zh titles for batch translation */
    @Query("SELECT * FROM articles WHERE titleZh IS NULL AND category != 'zh' AND title NOT GLOB '*[一-龥]*' ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun untranslatedTitles(limit: Int): List<ArticleEntity>

    data class UntranslatedTitleRow(
        val id: Long,
        val category: String,
        val feedName: String,
        val title: String,
        val summaryText: String?,
    )

    @Query("SELECT id, category, feedName, title, summaryText FROM articles WHERE titleZh IS NULL AND category != 'zh' AND title NOT GLOB '*[一-龥]*' ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun untranslatedTitleRows(limit: Int): List<UntranslatedTitleRow>

    /** V0.2: storage retention — never touches favorites; V0.3.0 P4 also protects
     *  read-later, noted and highlighted articles (user-intentionally saved data). */
    @Query(
        "DELETE FROM articles WHERE favorite = 0 AND readLater = 0 " +
            "AND (note IS NULL OR length(note) = 0) " +
            "AND (highlightsJson IS NULL OR length(highlightsJson) = 0) " +
            "AND publishedAt < :threshold AND publishedAt > 0",
    )
    suspend fun deleteOlderThan(threshold: Long): Int

    @Query(
        "DELETE FROM articles WHERE favorite=0 AND readLater=0 AND COALESCE(note,'')='' " +
            "AND COALESCE(highlightsJson,'')='' AND read=0 AND openedAt IS NULL",
    )
    suspend fun deleteUnopenedNewsCache(): Int

    @Query(
        "UPDATE articles SET contentHtml=NULL, translationJson=NULL, translatedAt=NULL, aiSummary=NULL, keyPoints=NULL " +
            "WHERE favorite=0 AND readLater=0 AND COALESCE(note,'')='' AND COALESCE(highlightsJson,'')='' " +
            "AND (read=1 OR openedAt IS NOT NULL) AND (contentHtml IS NOT NULL OR translationJson IS NOT NULL " +
            "OR translatedAt IS NOT NULL OR aiSummary IS NOT NULL OR keyPoints IS NOT NULL)",
    )
    suspend fun clearOpenedNewsCache(): Int

    /** V0.2: clear AI translation caches for old articles */
    @Query("UPDATE articles SET translationJson = NULL, translatedAt = NULL, titleZh = NULL WHERE translatedAt IS NOT NULL AND translatedAt < :threshold")
    suspend fun clearOldTranslations(threshold: Long): Int

    @Query("SELECT COUNT(*) FROM articles")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM articles WHERE favorite = 1")
    suspend fun favoriteCount(): Int

    @Query("SELECT COUNT(*) FROM articles WHERE translationJson IS NOT NULL")
    suspend fun translatedCount(): Int

    @Query("SELECT COUNT(*) FROM articles WHERE aiSummary IS NOT NULL")
    suspend fun summarizedCount(): Int

    data class ArticleStorageAggregate(
        val articleCount: Int,
        val favoriteCount: Int,
        val translatedCount: Int,
        val summarizedCount: Int,
        val textBytes: Long,
    )

    @Query(
        "SELECT COUNT(*) AS articleCount, " +
            "IFNULL(SUM(CASE WHEN favorite = 1 THEN 1 ELSE 0 END), 0) AS favoriteCount, " +
            "IFNULL(SUM(CASE WHEN translationJson IS NOT NULL THEN 1 ELSE 0 END), 0) AS translatedCount, " +
            "IFNULL(SUM(CASE WHEN aiSummary IS NOT NULL THEN 1 ELSE 0 END), 0) AS summarizedCount, " +
            "IFNULL(SUM(length(contentHtml)), 0) + IFNULL(SUM(length(translationJson)), 0) + IFNULL(SUM(length(summaryText)), 0) AS textBytes " +
            "FROM articles",
    )
    suspend fun storageAggregate(): ArticleStorageAggregate

    /** approximate stored text volume in bytes */
    @Query("SELECT IFNULL(SUM(length(contentHtml)), 0) + IFNULL(SUM(length(translationJson)), 0) + IFNULL(SUM(length(summaryText)), 0) FROM articles")
    suspend fun textBytes(): Long

    /** oldest article time, for stats */
    @Query("SELECT MIN(publishedAt) FROM articles WHERE publishedAt > 0")
    suspend fun oldestPublishedAt(): Long?

    companion object {
        const val SQLITE_IN_CHUNK_SIZE = 500
    }
}

@Dao
interface BriefDao {
    @Query("SELECT * FROM daily_briefs WHERE briefType = :type ORDER BY date DESC LIMIT 1")
    fun observeLatestByType(type: String = "daily"): Flow<DailyBriefEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(brief: DailyBriefEntity)

    @Query("DELETE FROM daily_briefs WHERE briefType = :type AND date != :keepDate")
    suspend fun deleteOthersOfType(type: String, keepDate: String)
}

/** V0.3.2 P6: brief history — append-only archive of every generated brief. */
@Dao
interface BriefHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: BriefHistoryEntity): Long

    @Query("SELECT * FROM brief_history ORDER BY createdAt DESC LIMIT 200")
    fun observeAll(): Flow<List<BriefHistoryEntity>>

    @Query("SELECT * FROM brief_history WHERE id = :id")
    fun observeById(id: Long): Flow<BriefHistoryEntity?>

    @Query("SELECT COUNT(*) FROM brief_history")
    suspend fun count(): Int
}

@Dao
interface KeywordDao {
    @Query("SELECT * FROM keywords WHERE enabled = 1")
    suspend fun getEnabled(): List<KeywordEntity>

    @Query("SELECT * FROM keywords ORDER BY keyword")
    fun observeAll(): Flow<List<KeywordEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(keyword: KeywordEntity)

    @Query("DELETE FROM keywords WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE keywords SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}

@Dao
interface HotDao {
    @Query("SELECT * FROM hot_items WHERE source = :source ORDER BY rank ASC")
    fun observe(source: String = "weibo"): Flow<List<HotItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HotItemEntity>)

    @Transaction
    suspend fun replaceSource(items: List<HotItemEntity>, source: String) {
        deleteSource(source)
        insertAll(items)
    }

    @Query("DELETE FROM hot_items WHERE source = :source")
    suspend fun deleteSource(source: String)
}

@Dao
interface TopicDao {
    @Query("SELECT * FROM topics ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE enabled = 1 ORDER BY createdAt DESC")
    suspend fun getEnabled(): List<TopicEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(topic: TopicEntity)

    @Query("DELETE FROM topics WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE topics SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}

@Dao
interface EventClusterDao {
    @Query("SELECT * FROM event_clusters ORDER BY lastAt DESC")
    fun observeAll(): Flow<List<EventClusterEntity>>

    @Query("SELECT * FROM event_clusters WHERE id = :id")
    fun observeById(id: Long): Flow<EventClusterEntity?>

    @Query("DELETE FROM event_clusters")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<EventClusterEntity>)

    @Transaction
    suspend fun replaceAll(items: List<EventClusterEntity>) {
        clear()
        insertAll(items)
    }
}

@Dao
interface BlockedKeywordDao {
    @Query("SELECT * FROM blocked_keywords ORDER BY keyword")
    fun observeAll(): Flow<List<BlockedKeywordEntity>>

    @Query("SELECT keyword FROM blocked_keywords WHERE enabled = 1")
    fun observeEnabledKeywords(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(keyword: BlockedKeywordEntity)

    @Query("DELETE FROM blocked_keywords WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE blocked_keywords SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)
}
