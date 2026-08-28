package com.ljt.news.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "feeds")
data class FeedEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val language: String,
    val feedUrl: String,
    val websiteUrl: String,
    val builtin: Boolean,
    val enabled: Boolean = true,
    /** 0 = notify all, 1 = important only, 2 = muted */
    val notifyMode: Int = 0,
    val lastFetchAt: Long? = null,
    val lastStatusOk: Boolean? = null,
    val failCount: Int = 0,
    val lastError: String? = null,
    /** V0.3.0: user renamed this feed — reconciliation must not overwrite name */
    val nameCustom: Boolean = false,
    /** V0.3.0: user moved this feed to another category — reconciliation must not overwrite category */
    val categoryCustom: Boolean = false,
    /** V0.3.0: builtin source removed from catalog — soft state, never physically deleted */
    val deprecated: Boolean = false,
    /** V0.3.0: SourceType name — RSS_ATOM / TELEGRAM_PUBLIC / HOTLIST / API */
    val sourceType: String = "RSS_ATOM",
    /** V0.3.0 P7: hidden from home feed without unsubscribing (task book §63) */
    val hidden: Boolean = false,
)

/** V0.3.0: tiny key-value store for source-catalog bookkeeping (catalogVersion, last reconcile time). */
@Entity(tableName = "catalog_meta")
data class CatalogMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/**
 * V0.3.0 P4: FTS4 search index over article text (rowid = article id, kept in sync by DAO).
 * Tokenizer matches the migration DDL exactly.
 */
@androidx.room.Fts4(tokenizer = androidx.room.FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "articles_fts")
data class ArticleFtsEntity(
    val title: String,
    val titleZh: String? = null,
    val feedName: String,
    val summaryText: String? = null,
    val contentHtml: String? = null,
)

/** V0.3.0 P5: user-defined topics — virtual feeds built from local keyword matching. */
@Entity(tableName = "topics", indices = [Index(value = ["name"], unique = true)])
data class TopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** multiple keywords, separated by comma or newline */
    val keywords: String,
    /** V0.3.2 P5: optional exclude words — a hit on any of these vetoes the match */
    val excludeKeywords: String = "",
    /** V0.3.4: optional followed sources — stable feed ids (comma-separated), matched on
     *  article.feedId. Never feed display names (which can change). Empty = no source filter. */
    val sourceIds: String = "",
    val enabled: Boolean = true,
    val createdAt: Long,
)

/** V0.3.0 P6: same-event clusters (rebuilt on refresh; articleIds/sources as JSON arrays). */
@Entity(tableName = "event_clusters", indices = [Index("lastAt")])
data class EventClusterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** JSON array of article ids */
    val articleIdsJson: String,
    /** JSON array of feed names */
    val sourcesJson: String,
    val firstAt: Long,
    val lastAt: Long,
)

/** V0.3.0 P7: keyword blocking — matching articles are hidden from the main feed. */
@Entity(tableName = "blocked_keywords", indices = [Index(value = ["keyword"], unique = true)])
data class BlockedKeywordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val keyword: String,
    val enabled: Boolean = true,
)

@Entity(
    tableName = "articles",
    indices = [Index(value = ["dedupKey"], unique = true), Index("publishedAt"), Index("category")],
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: String,
    val feedName: String,
    val category: String,
    /** stable dedup key: guid -> normalized link -> title+time hash */
    val dedupKey: String,
    val guid: String?,
    val link: String,
    val title: String,
    val author: String?,
    val publishedAt: Long,
    val summaryText: String?,
    val contentHtml: String?,
    val read: Boolean = false,
    val favorite: Boolean = false,
    /** 2 = fire, 1 = star, 0 = normal; null = not rated */
    val aiRating: Int? = null,
    val aiReason: String? = null,
    val aiSummary: String? = null,
    val aiUpdatedAt: Long? = null,
    /** V0.2: thumbnail from enclosure/media/first content img */
    val imageUrl: String? = null,
    /** V0.2: translated title (zh) */
    val titleZh: String? = null,
    /** V0.2: paragraph-aligned zh translation, JSON array of strings */
    val translationJson: String? = null,
    /** V0.2: when translation was generated */
    val translatedAt: Long? = null,
    /** V0.2.3: last time the user opened this article (reading history) */
    val openedAt: Long? = null,
    /** V0.2.3: AI key-points extraction (三句话总结/关键数字/影响分析) */
    val keyPoints: String? = null,
    /** V0.3.0 P4: read-later flag — "现在没时间，以后看" (kept separate from favorite) */
    val readLater: Boolean = false,
    /** V0.3.0 P4: personal note on this article */
    val note: String? = null,
    /** V0.3.0 P4: highlighted paragraph indexes, JSON array of Int */
    val highlightsJson: String? = null,
)

/**
 * V0.3.1: lightweight list-page projection. Home/topics/search lists read ONLY these
 * columns — never contentHtml/translationJson/keyPoints/note (kills the main-thread
 * full-table reload that caused freezes). Full text is loaded by the reader on demand.
 */
data class ArticleListRow(
    val id: Long,
    val feedId: String,
    val feedName: String,
    val category: String,
    val publishedAt: Long,
    val title: String,
    val titleZh: String?,
    val summaryText: String?,
    val imageUrl: String?,
    val read: Boolean,
    val favorite: Boolean,
    val aiRating: Int?,
    val aiReason: String?,
    /** V0.3.5: identity fields support non-destructive display de-duplication of legacy rows. */
    val guid: String? = null,
    val link: String = "",
    val readLater: Boolean = false,
    val note: String? = null,
    val highlightsJson: String? = null,
) {
    /** V0.3.1: adapt a full entity (reader/search internals) to the list projection. */
    companion object {
        fun from(a: ArticleEntity): ArticleListRow = ArticleListRow(
            id = a.id,
            feedId = a.feedId,
            feedName = a.feedName,
            category = a.category,
            publishedAt = a.publishedAt,
            title = a.title,
            titleZh = a.titleZh,
            summaryText = a.summaryText,
            imageUrl = a.imageUrl,
            read = a.read,
            favorite = a.favorite,
            aiRating = a.aiRating,
            aiReason = a.aiReason,
            guid = a.guid,
            link = a.link,
            readLater = a.readLater,
            note = a.note,
            highlightsJson = a.highlightsJson,
        )
    }
}

@Entity(tableName = "daily_briefs", indices = [Index(value = ["date", "briefType"], unique = true)])
data class DailyBriefEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** daily: yyyy-MM-dd local date; weekly: yyyy-'W'ww */
    val date: String,
    val content: String,
    val createdAt: Long,
    /** V0.2: "daily" or "weekly" */
    val briefType: String = "daily",
)

/**
 * V0.3.2 P6: immutable brief history — every generated daily/weekly brief is archived here.
 * Unlike daily_briefs (latest-only cache), rows are never replaced or deleted.
 */
@Entity(tableName = "brief_history", indices = [Index("createdAt")])
data class BriefHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "daily" or "weekly" */
    val briefType: String,
    val content: String,
    val createdAt: Long,
    /** JSON array of source article ids the brief was built from (empty when unavailable) */
    val articleIdsJson: String = "[]",
)

@Entity(tableName = "keywords", indices = [Index(value = ["keyword"], unique = true)])
data class KeywordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val keyword: String,
    val enabled: Boolean = true,
)

/** V0.2: hot list entries (weibo hot search etc). Refreshed in place, not accumulated. */
@Entity(
    tableName = "hot_items",
    indices = [Index(value = ["source", "rank"])],
)
data class HotItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "weibo" */
    val source: String,
    /** 1-based rank */
    val rank: Int,
    val title: String,
    /** heat value if available, else null */
    val heat: Long? = null,
    val url: String,
    val fetchedAt: Long,
)
