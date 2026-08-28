package com.ljt.news.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Lightweight Markdown renderer for AI briefs (V0.2.3).
 * Supports exactly what the prompts emit: headings (#, ##, ###), bullet lists (-, *, •),
 * ordered lists (1.), **bold** spans and line breaks. Anything else renders as plain text,
 * so malformed output can never crash or look broken.
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    Column(modifier) {
        for (rawLine in markdown.lines()) {
            val line = rawLine.trimEnd()
            when {
                line.isBlank() -> androidx.compose.foundation.layout.Spacer(Modifier.padding(vertical = 2.dp))

                line.startsWith("###") -> Text(
                    boldAnnotated(line.removePrefix("###").trim()),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                )

                line.startsWith("##") -> Text(
                    boldAnnotated(line.removePrefix("##").trim()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )

                line.startsWith("#") -> Text(
                    boldAnnotated(line.removePrefix("#").trim()),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )

                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") ->
                    Text(
                        "•  " + boldAnnotated(line.substring(2).trim()),
                        style = style,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )

                ORDERED_ITEM.matches(line) -> Text(
                    boldAnnotated(line),
                    style = style,
                    modifier = Modifier.padding(bottom = 2.dp),
                )

                else -> Text(boldAnnotated(line), style = style, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

private val ORDERED_ITEM = Regex("^\\d+[.、)]\\s*\\S.*$")

/** Renders **bold** spans; unmatched markers stay as literal text. */
internal fun boldAnnotated(text: String): AnnotatedString {
    val builder = AnnotatedString.Builder()
    var rest = text
    while (true) {
        val start = rest.indexOf("**")
        if (start < 0) {
            builder.append(rest)
            break
        }
        val end = rest.indexOf("**", start + 2)
        if (end < 0) {
            builder.append(rest)
            break
        }
        builder.append(rest.substring(0, start))
        builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        builder.append(rest.substring(start + 2, end))
        builder.pop()
        rest = rest.substring(end + 2)
    }
    return builder.toAnnotatedString()
}
