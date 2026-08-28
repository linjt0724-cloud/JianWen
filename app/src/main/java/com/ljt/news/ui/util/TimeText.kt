package com.ljt.news.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.ljt.news.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * V0.3.6 — localized time presentation (任务书 §18).
 *
 * Storage is untouched: `publishedAt` / `openedAt` remain epoch-millis Longs. Only the
 * rendered string depends on the current app locale. Suffixes are no longer hardcoded —
 * zh renders "3 分钟前", en renders "3 min ago", and counts go through plurals so English
 * never shows "1 articles".
 */
private const val MAX_RELATIVE_DAYS = 7

/** "08-23 08:28 · 1 hr ago" — exact local time plus a short relative suffix. */
@Composable
fun preciseTime(epochMillis: Long): String {
    if (epochMillis <= 0) return stringResource(R.string.time_unknown)
    val abs = absoluteFormat().format(Date(epochMillis))
    val rel = relativeText(epochMillis)
    return if (rel.isEmpty()) abs else "$abs · $rel"
}

/** Standalone relative time used by the reader header; falls back to the absolute date. */
@Composable
fun relativeTime(epochMillis: Long): String {
    if (epochMillis <= 0) return stringResource(R.string.time_unknown)
    val rel = relativeText(epochMillis)
    return if (rel.isEmpty()) absoluteFormat().format(Date(epochMillis)) else rel
}

/** Compact suffix (no leading/trailing space) — meant to be appended to an exact time. */
@Composable
private fun relativeText(epochMillis: Long): String {
    val minutes = (System.currentTimeMillis() - epochMillis) / 60_000L
    return when {
        minutes < 1 -> stringResource(R.string.time_just_now)
        minutes < 60 -> pluralStringResource(R.plurals.minutes_ago, minutes.toInt(), minutes.toInt())
        minutes < 60 * 24 -> pluralStringResource(R.plurals.hours_ago, (minutes / 60).toInt(), (minutes / 60).toInt())
        minutes < 60 * 24 * MAX_RELATIVE_DAYS -> pluralStringResource(
            R.plurals.days_ago, (minutes / 60 / 24).toInt(), (minutes / 60 / 24).toInt(),
        )
        else -> ""
    }
}

/**
 * Locale-aware absolute pattern: zh uses "MM-dd HH:mm", English uses a month abbreviation.
 * Built per call because the locale can change at runtime (language switch), unlike the old
 * process-wide `SimpleDateFormat` constant.
 */
@Composable
private fun absoluteFormat(): SimpleDateFormat = SimpleDateFormat(
    if (currentLocale().toLanguageTag().startsWith("zh")) "MM-dd HH:mm" else "MMM d HH:mm",
    currentLocale(),
)

@Composable
private fun currentLocale(): Locale =
    androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        ?: Locale.getDefault()
