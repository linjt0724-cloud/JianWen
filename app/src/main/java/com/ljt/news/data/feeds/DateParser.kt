package com.ljt.news.data.feeds

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Pure JVM date parser for messy feed timestamps. Unparseable -> 0 (epoch sentinel). */
object DateParser {

    private val rfc822Formats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "dd MMM yyyy HH:mm:ss z",
        "EEE, dd MMM yyyy HH:mm Z",
    )

    private val isoFormatter: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .append(DateTimeFormatter.ISO_LOCAL_DATE)
        .optionalStart().appendLiteral('T').optionalEnd()
        .optionalStart().appendLiteral(' ').optionalEnd()
        .append(DateTimeFormatter.ISO_LOCAL_TIME)
        .optionalStart().appendOffsetId().optionalEnd()
        .optionalStart().appendLiteral('Z').optionalEnd()
        .parseDefaulting(java.time.temporal.ChronoField.OFFSET_SECONDS, 0)
        .toFormatter(Locale.US)

    fun parse(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return 0L

        // RFC 822 style (most RSS 2.0)
        for (pattern in rfc822Formats) {
            runCatching {
                val fmt = DateTimeFormatter.ofPattern(pattern, Locale.US)
                val parsed = ZonedDateTime.parse(text, fmt)
                return parsed.toInstant().toEpochMilli()
            }
            runCatching {
                val fmt = java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.US)
                    .withZone(java.time.ZoneOffset.UTC)
                val parsed = java.time.LocalDateTime.parse(text, fmt)
                return parsed.toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
            }
        }

        // ISO 8601 (Atom)
        runCatching {
            return Instant.parse(text).toEpochMilli()
        }
        runCatching {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli()
        }
        runCatching {
            return ZonedDateTime.parse(text).toInstant().toEpochMilli()
        }
        runCatching {
            return OffsetDateTime.parse(text, isoFormatter).toInstant().toEpochMilli()
        }
        // RFC 822 with wrong weekday prefix (common dirty data): drop "Www, " and retry
        val noWeekday = text.replace(Regex("^[A-Za-z]{3},\\s*"), "")
        for (pattern in listOf("dd MMM yyyy HH:mm:ss z", "dd MMM yyyy HH:mm:ss Z")) {
            runCatching {
                val fmt = DateTimeFormatter.ofPattern(pattern, Locale.US)
                return OffsetDateTime.parse(noWeekday, fmt).toInstant().toEpochMilli()
            }
        }
        return 0L
    }
}
