package com.ljt.news.data.feeds

import com.ljt.news.data.db.FeedEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * V0.3.0 P3: lightweight source-type taxonomy (task book §33-34).
 * Kept deliberately simple — no plugin system. HOTLIST/API sources are not
 * article feeds and are handled by their own subsystems (HotList etc).
 */
enum class SourceType {
    RSS_ATOM,
    TELEGRAM_PUBLIC,
    HOTLIST,
    API;

    companion object {
        fun of(raw: String?): SourceType = entries.firstOrNull { it.name == raw } ?: RSS_ATOM
    }
}

/**
 * Unified article-source abstraction: every article-producing source type converts
 * its wire format into draft [ArticleDraft]s; NewsRepository owns dedup/persist/health.
 */
data class ArticleDraft(
    val guid: String?,
    val title: String,
    val link: String?,
    val author: String?,
    val publishedAt: Long,
    val summaryHtml: String?,
    val contentHtml: String?,
    val imageUrl: String?,
)

interface ArticleSourceAdapter {
    suspend fun fetch(feed: FeedEntity): List<ArticleDraft>
}

/** Standard RSS/Atom via prof18 parser (same pipeline as v0.2.x). */
class RssSourceAdapter(private val fetcher: RssFetcher = RssFetcher()) : ArticleSourceAdapter {

    override suspend fun fetch(feed: FeedEntity): List<ArticleDraft> = withContext(Dispatchers.IO) {
        val channel = fetcher.fetchChannel(feed.feedUrl)
        channel.items.mapNotNull { item ->
            val title = item.title?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            val link = item.link?.trim()?.takeIf { it.isNotEmpty() }
            val pubAt = DateParser.parse(item.pubDate)
            val summaryHtml = item.description?.trim()?.takeIf { it.isNotEmpty() }
            val contentRaw = item.content?.trim()?.takeIf { it.isNotEmpty() }
            ArticleDraft(
                guid = item.guid,
                title = Normalizer.htmlToText(title) ?: title,
                link = link,
                author = item.author?.trim()?.takeIf { it.isNotEmpty() },
                publishedAt = pubAt,
                summaryHtml = summaryHtml,
                contentHtml = contentRaw?.let { Normalizer.sanitizeHtml(it) },
                imageUrl = Normalizer.pickImageUrl(item.image, contentRaw ?: summaryHtml),
            )
        }
    }
}

/** 竹新社 t.me/s/tnews365 public preview page (DEC-011); injectable fetcher for tests. */
class TelegramSourceAdapter(
    private val fetchLatest: suspend () -> List<TNews365.Post> = { TNews365.fetchLatest().getOrThrow() },
) : ArticleSourceAdapter {

    override suspend fun fetch(feed: FeedEntity): List<ArticleDraft> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        fetchLatest().map { post ->
            val permalink = post.postId?.let { "${TNews365.POST_URL_PREFIX}$it" } ?: TNews365.CHANNEL_URL
            ArticleDraft(
                guid = post.postId,
                title = post.text.lineSequence().firstOrNull()?.take(60)
                    ?: "竹新社 ${post.postedAt ?: now}",
                link = permalink,
                author = null,
                publishedAt = post.postedAt ?: now,
                summaryHtml = post.text.take(300),
                contentHtml = Normalizer.sanitizeHtml(post.html),
                imageUrl = null,
            )
        }
    }
}
