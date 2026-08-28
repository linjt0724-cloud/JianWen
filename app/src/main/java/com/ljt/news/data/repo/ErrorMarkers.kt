package com.ljt.news.data.repo

import androidx.annotation.StringRes
import com.ljt.news.R

/**
 * V0.3.6 — language-neutral failure markers thrown by the data layer.
 *
 * The data layer (Room / RSS / hot lists) has no Context, so it must never build user-facing
 * text. It throws these stable tokens instead, and the UI resolves them to a localized
 * string via [Throwable.userMessageRes] (任务书 §21).
 */
object ErrorMarkers {
    const val FEED_ALREADY_EXISTS = "FEED_ALREADY_EXISTS"
    const val NOT_A_FEED = "NOT_A_FEED"
    const val FEED_NO_ARTICLES = "FEED_NO_ARTICLES"
    const val PARSE_FAILED = "PARSE_FAILED"
    const val HOT_LIST_UNAVAILABLE = "HOT_LIST_UNAVAILABLE"
    const val HOT_LIST_UNKNOWN_SOURCE = "HOT_LIST_UNKNOWN_SOURCE"
    const val TTS_INIT_FAILED = "TTS_INIT_FAILED"
}

/** Map a data-layer throwable to a localized message resource (never exposes raw text). */
@StringRes
fun Throwable.userMessageRes(): Int = when (message) {
    ErrorMarkers.FEED_ALREADY_EXISTS -> R.string.error_feed_already_exists
    ErrorMarkers.NOT_A_FEED -> R.string.error_not_a_feed
    ErrorMarkers.FEED_NO_ARTICLES -> R.string.error_feed_no_articles
    ErrorMarkers.PARSE_FAILED -> R.string.error_parse_failed
    ErrorMarkers.HOT_LIST_UNAVAILABLE -> R.string.error_hot_list_unavailable
    ErrorMarkers.HOT_LIST_UNKNOWN_SOURCE -> R.string.error_hot_list_unknown_source
    else -> R.string.error_generic
}
