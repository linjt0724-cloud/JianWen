package com.ljt.news.data.feeds

import com.prof18.rssparser.RssParser
import com.prof18.rssparser.model.RssChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thin wrapper around prof18/RSS-Parser so the rest of the app never touches the lib directly. */
class RssFetcher {

    private val parser = com.prof18.rssparser.RssParserBuilder().build()

    /** Fetch + parse a feed. Throws on network/parse errors — caller handles. */
    suspend fun fetchChannel(url: String): RssChannel = withContext(Dispatchers.IO) {
        parser.getRssChannel(url.trim())
    }

    data class Preview(
        val resolvedUrl: String,
        val name: String?,
        val websiteUrl: String?,
        val itemCount: Int,
    )

    /**
     * Probe a user-supplied URL. If it doesn't parse as a feed, try feed auto-discovery
     * by scanning HTML <link rel="alternate"> tags (cheap jsoup scan).
     */
    suspend fun probe(url: String): Result<Preview> = runCatching {
        val direct = runCatching { fetchChannel(url) }.getOrNull()
        if (direct != null && direct.items.isNotEmpty()) {
            Preview(url, direct.title, direct.link ?: guessSite(url), direct.items.size)
        } else {
            // discovery fallback
            val html = withContext(Dispatchers.IO) {
                java.net.URL(url).openConnection().apply {
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }.getInputStream().use { inp ->
                    org.jsoup.Jsoup.parse(inp, null, url)
                }
            }
            val candidate = html.selectFirst("link[rel=alternate][type*=rss],link[rel=alternate][type*=atom]")
                ?.attr("href")?.trim()
                ?.let { abs(it, url) }
                ?: throw Exception(com.ljt.news.data.repo.ErrorMarkers.NOT_A_FEED)
            val channel = fetchChannel(candidate)
            if (channel.items.isEmpty()) {
                throw Exception(com.ljt.news.data.repo.ErrorMarkers.FEED_NO_ARTICLES)
            }
            Preview(candidate, channel.title, channel.link ?: guessSite(url), channel.items.size)
        }
    }

    private fun abs(href: String, base: String): String =
        try { java.net.URI(base).resolve(href).toString() } catch (_: Exception) { href }

    private fun guessSite(url: String): String =
        Regex("(https?://[^/]+)").find(url)?.value ?: url
}
