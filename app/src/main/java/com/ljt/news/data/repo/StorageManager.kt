package com.ljt.news.data.repo

import android.content.Context
import coil.imageLoader
import com.ljt.news.NewsGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageStats(
    val dbBytes: Long,
    val imageCacheBytes: Long,
    val articleCount: Int,
    val favoriteCount: Int,
    val translatedCount: Int,
    val summarizedCount: Int,
    val textBytes: Long,
)

/**
 * Storage management: stats + cleanup. Favorites are ALWAYS protected from retention deletes.
 */
object StorageManager {

    data class Retention(val days: Int) // 0 = keep all

    val RETENTION_OPTIONS = listOf(0, 30, 90, 180)
    const val DEFAULT_RETENTION_DAYS = 90

    /**
     * V0.3.6: retention option display is now a string resource so the English UI does not
     * render "90 天"; 0 (keep all) has its own string instead of a Chinese literal.
     */
    @androidx.annotation.StringRes
    fun retentionLabelRes(days: Int): Int =
        if (days == 0) com.ljt.news.R.string.storage_retention_all else com.ljt.news.R.string.storage_retention_days

    suspend fun stats(context: Context): StorageStats = withContext(Dispatchers.IO) {
        val dao = NewsGraph.articleDao
        val dbFile = context.getDatabasePath("news.db")
        StorageStats(
            dbBytes = dbFile?.length() ?: 0L,
            imageCacheBytes = imageCacheSize(context),
            articleCount = dao.count(),
            favoriteCount = dao.favoriteCount(),
            translatedCount = dao.translatedCount(),
            summarizedCount = dao.summarizedCount(),
            textBytes = dao.textBytes(),
        )
    }

    fun imageCacheSize(context: Context): Long = try {
        context.imageLoader.diskCache?.size ?: 0L
    } catch (_: Exception) {
        0L
    }

    suspend fun clearImageCache(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            context.imageLoader.diskCache?.clear()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Delete non-favorite articles older than [days]; days<=0 is a no-op. Returns deleted count. */
    suspend fun applyRetention(days: Int): Int {
        if (days <= 0) return 0
        val threshold = System.currentTimeMillis() - days.toLong() * 24L * 3_600_000L
        return NewsGraph.articleDao.deleteOlderThan(threshold)
    }

    /** Clear AI translation caches older than threshold; summaries/keeps favorites untouched rows-wise. */
    suspend fun clearOldTranslationCaches(days: Int): Int {
        val threshold = System.currentTimeMillis() - days.toLong() * 24L * 3_600_000L
        return NewsGraph.articleDao.clearOldTranslations(threshold)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1 shl 30 -> "%.1f GB".format(bytes.toDouble() / (1 shl 30))
        bytes >= 1 shl 20 -> "%.1f MB".format(bytes.toDouble() / (1 shl 20))
        bytes >= 1 shl 10 -> "%.0f KB".format(bytes.toDouble() / (1 shl 10))
        else -> "$bytes B"
    }
}
