package com.ljt.news.data.feeds

import com.prof18.rssparser.RssParser
import com.prof18.rssparser.model.RssChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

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
        val cleanUrl = url.trim()
        val direct = try {
            fetchChannel(cleanUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (direct != null && direct.items.isNotEmpty()) {
            Preview(cleanUrl, direct.title, direct.link ?: guessSite(cleanUrl), direct.items.size)
        } else {
            // discovery fallback
            val html = withContext(Dispatchers.IO) {
                val parsed = java.net.URL(cleanUrl)
                if (parsed.protocol != "http" && parsed.protocol != "https") {
                    throw Exception(com.ljt.news.data.repo.ErrorMarkers.NOT_A_FEED)
                }
                val conn = (parsed.openConnection() as? java.net.HttpURLConnection)
                    ?: throw Exception(com.ljt.news.data.repo.ErrorMarkers.NOT_A_FEED)
                try {
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 10_000
                    val bytes = conn.inputStream.use { inp ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = inp.read(buf, 0, minOf(buf.size, MAX_PROBE_BYTES - total))
                            if (n < 0 || total >= MAX_PROBE_BYTES) break
                            out.write(buf, 0, n)
                            total += n
                        }
                        out.toByteArray()
                    }
                    org.jsoup.Jsoup.parse(ByteArrayInputStream(bytes), null, cleanUrl)
                } finally {
                    conn.disconnect()
                }
            }
            val candidate = html.selectFirst("link[rel=alternate][type*=rss],link[rel=alternate][type*=atom]")
                ?.attr("href")?.trim()
                ?.let { abs(it, cleanUrl) }
                ?: throw Exception(com.ljt.news.data.repo.ErrorMarkers.NOT_A_FEED)
            val channel = fetchChannel(candidate)
            if (channel.items.isEmpty()) {
                throw Exception(com.ljt.news.data.repo.ErrorMarkers.FEED_NO_ARTICLES)
            }
            Preview(candidate, channel.title, channel.link ?: guessSite(cleanUrl), channel.items.size)
        }
    }.onFailure { if (it is CancellationException) throw it }

    private fun abs(href: String, base: String): String =
        try { java.net.URI(base).resolve(href).toString() } catch (_: Exception) { href }

    private fun guessSite(url: String): String =
        SITE_REGEX.find(url)?.value ?: url

    companion object {
        private const val MAX_PROBE_BYTES = 1 * 1024 * 1024
        private val SITE_REGEX = Regex("(https?://[^/]+)")
    }
}
