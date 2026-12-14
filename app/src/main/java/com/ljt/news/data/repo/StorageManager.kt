package com.ljt.news.data.repo

import android.content.Context
import coil.imageLoader
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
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
        StorageStats(
            dbBytes = measuredDatabaseBytes(context),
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

    enum class ImageCacheClearStatus { CLEARED, EMPTY, NO_SPACE_RELEASED, UNAVAILABLE, FAILED }

    data class ImageCacheClearResult(
        val status: ImageCacheClearStatus,
        val beforeBytes: Long? = null,
        val afterBytes: Long? = null,
    ) {
        val freedBytes: Long get() = if (beforeBytes == null || afterBytes == null) 0L
            else (beforeBytes - afterBytes).coerceAtLeast(0L)
    }

    internal fun clearMeasuredImageCache(
        size: () -> Long,
        clear: () -> Unit,
    ): ImageCacheClearResult {
        var before: Long? = null
        return try {
            val measured = size()
            before = measured
            if (measured == 0L) ImageCacheClearResult(ImageCacheClearStatus.EMPTY, 0L, 0L)
            else {
                clear()
                val after = size()
                val status = if (after < measured) ImageCacheClearStatus.CLEARED
                    else ImageCacheClearStatus.NO_SPACE_RELEASED
                ImageCacheClearResult(status, measured, after)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            ImageCacheClearResult(ImageCacheClearStatus.FAILED, before)
        }
    }

    suspend fun clearImageCache(context: Context): ImageCacheClearResult = withContext(Dispatchers.IO) {
        val cache = try {
            context.imageLoader.diskCache
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext ImageCacheClearResult(ImageCacheClearStatus.FAILED)
        } ?: return@withContext ImageCacheClearResult(ImageCacheClearStatus.UNAVAILABLE)
        clearMeasuredImageCache({ cache.size }, { cache.clear() })
    }

    data class NewsCacheClearResult(val removed: Int, val retainedHistory: Int, val freedBytes: Long?, val compacted: Boolean)

    private fun measuredDatabaseBytes(context: Context): Long =
        context.getDatabasePath("news.db").let { it.length() + File(it.path + "-wal").length() }

    suspend fun clearNewsCache(context: Context): NewsCacheClearResult = withContext(Dispatchers.IO) {
        val before = measuredDatabaseBytes(context)
        val database = NewsGraph.database
        val dao = NewsGraph.articleDao
        val counts = database.withTransaction {
            val retainedHistory = dao.clearOpenedNewsCache()
            val removed = dao.deleteUnopenedNewsCache()
            if (removed != 0 || retainedHistory != 0) {
                dao.ftsClear()
                dao.ftsInsertAllArticles()
            }
            removed to retainedHistory
        }
        if (counts.first == 0 && counts.second == 0) return@withContext NewsCacheClearResult(0,0,0L,true)
        val compacted = try {
            val connection = database.openHelper.writableDatabase
            connection.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            connection.execSQL("VACUUM")
            connection.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        NewsCacheClearResult(counts.first, counts.second,
            if (compacted) (before - measuredDatabaseBytes(context)).coerceAtLeast(0L) else null, compacted)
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
