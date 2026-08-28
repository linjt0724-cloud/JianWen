package com.ljt.news.data.feeds

import org.jsoup.Jsoup

/** Pure normalization / dedup-key logic. JVM-testable, no Android deps. */
object Normalizer {

    /** Strip HTML tags and collapse whitespace; decodes entities via jsoup. */
    fun htmlToText(html: String?): String? {
        if (html.isNullOrBlank()) return null
        val text = Jsoup.parse(html).wholeText().replace(Regex("\\s+"), " ").trim()
        return text.ifEmpty { null }
    }

    /** Clean light HTML for reader display: remove scripts/styles/iframes. */
    fun sanitizeHtml(html: String): String =
        Jsoup.parse(html).apply {
            select("script,style,iframe,form,noscript").remove()
            body().select("a").forEach { it.attr("rel", "nofollow") }
        }.body().html()

    /**
     * V0.2.3: article image selection — enclosure wins, then first <img> in the HTML.
     * Only absolute http(s) URLs are accepted; anything else (relative, data:, javascript:)
     * is rejected so Coil never receives an unusable URL (有图/无图/错误URL 统一收口).
     */
    fun pickImageUrl(enclosure: String?, html: String?): String? {
        val enc = enclosure?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (enc != null) return enc
        val img = html?.let {
            Regex("<img[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)
        }?.trim()
        return img?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    /** Legacy source-agnostic key retained for compatibility callers. New ingestion uses [ArticleIdentity]. */
    fun dedupKey(guid: String?, link: String?, title: String, publishedAt: Long): String {
        guid?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return "g:" + if (it.startsWith("http://", true) || it.startsWith("https://", true)) normalizeUrl(it) else it.trim()
        }
        link?.trim()?.takeIf { it.isNotEmpty() }?.let { return "l:${normalizeUrl(it)}" }
        return "t:" + "${title.trim().lowercase()}#${publishedAt / 60_000}".hashCode().toString()
    }

    /**
     * Canonical article URL: normalize web transport/host, discard fragments and known tracking
     * query parameters only. Business query parameters remain part of the identity.
     */
    fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        return try {
            val parsed = java.net.URI(trimmed)
            if (parsed.scheme == null || parsed.host == null) return trimmed.lowercase().substringBefore('#')
            val host = parsed.host.lowercase()
            val port = parsed.port.takeIf { it != -1 && it != 80 && it != 443 }?.let { ":$it" }.orEmpty()
            val path = (parsed.rawPath ?: "").removeSuffix("/")
            val keptQuery = parsed.rawQuery
                ?.split('&')
                ?.filter { part -> !isTrackingParameter(part.substringBefore('=')) }
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString("&")
            // HTTP/HTTPS variants of an article are treated as the same canonical web resource.
            "https://$host$port$path" + keptQuery?.let { "?$it" }.orEmpty()
        } catch (_: Exception) {
            trimmed.lowercase().substringBefore('#')
        }
    }

    private fun isTrackingParameter(rawName: String): Boolean {
        val name = rawName.lowercase()
        return name.startsWith("utm_") || name.startsWith("at_") || name.startsWith("mc_") ||
            name in setOf("ref", "from", "spm", "fbclid", "gclid", "dclid", "igshid")
    }
}
