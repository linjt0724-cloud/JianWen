package com.ljt.news.ui.brief

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Pure local offline Bitmap/Canvas renderer for Brief share cards.
 * Bounds total pixel height to prevent OOM on very long briefs and cleans stale cache PNGs.
 */
object BriefShareImageRenderer {

    private const val WIDTH_PX = 1080
    private const val MAX_HEIGHT_PX = 4096
    private const val PADDING_X = 72
    private const val PADDING_Y = 72
    private const val CACHE_SUBDIR = "shared_briefs"
    private const val MAX_CACHED_FILES = 5
    private const val STALE_MS = 24L * 3_600_000L

    private class Palette(
        val bg: Int,
        val card: Int,
        val ink: Int,
        val muted: Int,
        val rule: Int,
        val accent: Int,
    )

    private fun paletteFor(darkTheme: Boolean): Palette = if (darkTheme) {
        Palette(
            bg = Color.parseColor("#161412"),
            card = Color.parseColor("#1F1B18"),
            ink = Color.parseColor("#EFE5D7"),
            muted = Color.parseColor("#B5ACA0"),
            rule = Color.parseColor("#3D3730"),
            accent = Color.parseColor("#E07668"),
        )
    } else {
        Palette(
            bg = Color.parseColor("#F3EDE2"),
            card = Color.parseColor("#FCF9F3"),
            ink = Color.parseColor("#1F1C18"),
            muted = Color.parseColor("#5C554B"),
            rule = Color.parseColor("#DCD4C7"),
            accent = Color.parseColor("#B33A2B"),
        )
    }

    suspend fun renderToCacheFile(
        context: Context,
        data: BriefShareCardData,
        darkTheme: Boolean,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        pruneOldFiles(dir)

        val palette = paletteFor(darkTheme)
        val innerPadding = 56
        val cardLeft = PADDING_X.toFloat()
        val cardRight = (WIDTH_PX - PADDING_X).toFloat()
        val contentWidth = (WIDTH_PX - 2 * PADDING_X - 2 * innerPadding).coerceAtLeast(200)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accent
            textSize = 36f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.muted
            textSize = 28f
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink
            textSize = 52f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink
            textSize = 33f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.muted
            textSize = 26f
        }

        val titleLayout = buildLayout(data.title, titlePaint, contentWidth, 1.2f)
        val footerLayout = buildLayout(data.footer, footerPaint, contentWidth, 1.2f)

        val fixedHeaderH = 14 + innerPadding + 52 + 24 + titleLayout.height + 28 + 32
        val fixedFooterH = 36 + 24 + footerLayout.height + innerPadding
        val maxBodyH = (MAX_HEIGHT_PX - 2 * PADDING_Y - fixedHeaderH - fixedFooterH).coerceAtLeast(200)

        val bodyLayouts = mutableListOf<Triple<StaticLayout, Int, Boolean>>()
        var usedBodyH = 0
        var truncated = data.truncated
        for (line in data.lines) {
            val paint = if (line.isHeading) headingPaint else bodyPaint
            val layout = buildLayout(line.text, paint, contentWidth, if (line.isHeading) 1.25f else 1.4f)
            val gapTop = if (line.isHeading && bodyLayouts.isNotEmpty()) 26 else 0
            val gapBottom = if (line.isHeading) 10 else 16
            val itemH = gapTop + layout.height + gapBottom
            if (usedBodyH + itemH > maxBodyH && bodyLayouts.isNotEmpty()) {
                truncated = true
                break
            }
            bodyLayouts.add(Triple(layout, gapTop, line.isHeading))
            usedBodyH += itemH
        }
        val ellipsisLayout = if (truncated) buildLayout("…", bodyPaint, contentWidth, 1.2f) else null
        val ellipsisH = ellipsisLayout?.height ?: 0

        val cardHeight = fixedHeaderH + usedBodyH + ellipsisH + fixedFooterH
        val totalHeight = (cardHeight + 2 * PADDING_Y).coerceAtMost(MAX_HEIGHT_PX)

        val bitmap = Bitmap.createBitmap(WIDTH_PX, totalHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.bg)

            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.card }
            val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.rule
                strokeWidth = 2f
            }
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }

            val cardTop = PADDING_Y.toFloat()
            val cardBottom = (totalHeight - PADDING_Y).toFloat()
            val cardRect = android.graphics.RectF(cardLeft, cardTop, cardRight, cardBottom)
            val cardPath = android.graphics.Path().apply {
                addRoundRect(cardRect, 24f, 24f, android.graphics.Path.Direction.CW)
            }
            canvas.drawRoundRect(cardRect, 24f, 24f, cardPaint)
            canvas.save()
            canvas.clipPath(cardPath)
            canvas.drawRect(cardLeft, cardTop, cardRight, cardTop + 14f, accentPaint)
            canvas.restore()

            val textX = cardLeft + innerPadding
            var y = cardTop + 14f + innerPadding

            // Brand + date row
            val brandBaseline = y + 36f
            canvas.drawText(data.appName, textX, brandBaseline, brandPaint)
            val dateW = datePaint.measureText(data.dateLabel)
            canvas.drawText(data.dateLabel, cardRight - innerPadding - dateW, brandBaseline, datePaint)
            y += 52f + 24f

            // Title
            canvas.save()
            canvas.translate(textX, y)
            titleLayout.draw(canvas)
            canvas.restore()
            y += titleLayout.height + 28f

            canvas.drawLine(textX, y, cardRight - innerPadding, y, rulePaint)
            y += 32f

            // Body lines
            for ((layout, gapTop, isHeading) in bodyLayouts) {
                y += gapTop
                canvas.save()
                canvas.translate(textX, y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height + if (isHeading) 10 else 16
            }
            if (ellipsisLayout != null) {
                canvas.save()
                canvas.translate(textX, y)
                ellipsisLayout.draw(canvas)
                canvas.restore()
            }

            // Footer pinned near bottom of card
            val footerTop = cardBottom - innerPadding - footerLayout.height
            canvas.drawLine(textX, footerTop - 24f, cardRight - innerPadding, footerTop - 24f, rulePaint)
            canvas.save()
            canvas.translate(textX, footerTop)
            footerLayout.draw(canvas)
            canvas.restore()

            val outFile = File(dir, "brief_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            outFile
        } finally {
            bitmap.recycle()
        }
    }

    fun shareImageFile(context: Context, file: File, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int, lineSpacingMult: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, lineSpacingMult)
            .setIncludePad(false)
            .build()

    private fun pruneOldFiles(dir: File) {
        val now = System.currentTimeMillis()
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.forEachIndexed { idx, file ->
            if (idx >= MAX_CACHED_FILES || now - file.lastModified() > STALE_MS) {
                runCatching { file.delete() }
            }
        }
    }
}
