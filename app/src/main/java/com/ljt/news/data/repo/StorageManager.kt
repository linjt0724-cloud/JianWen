package com.ljt.news.data.repo

import android.content.Context
import androidx.room.withTransaction
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.ljt.news.NewsGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val dbMaintenanceMutex = Mutex()
    private val imageCacheMutex = Mutex()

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
        val agg = NewsGraph.articleDao.storageAggregate()
        StorageStats(
            dbBytes = measuredDatabaseBytes(context),
            imageCacheBytes = imageCacheSize(context),
            articleCount = agg.articleCount,
            favoriteCount = agg.favoriteCount,
            translatedCount = agg.translatedCount,
            summarizedCount = agg.summarizedCount,
            textBytes = agg.textBytes,
        )
    }

    @OptIn(ExperimentalCoilApi::class)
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

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearImageCache(context: Context): ImageCacheClearResult = withContext(Dispatchers.IO) {
        imageCacheMutex.withLock {
            val cache = try {
                context.imageLoader.diskCache
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                return@withLock ImageCacheClearResult(ImageCacheClearStatus.FAILED)
            } ?: return@withLock ImageCacheClearResult(ImageCacheClearStatus.UNAVAILABLE)
            clearMeasuredImageCache({ cache.size }, { cache.clear() })
        }
    }

    data class NewsCacheClearResult(val removed: Int, val retainedHistory: Int, val freedBytes: Long?, val compacted: Boolean)

    private fun measuredDatabaseBytes(context: Context): Long = runCatching {
        context.getDatabasePath("news.db").let {
            it.length() + File(it.path + "-wal").length() + File(it.path + "-shm").length()
        }
    }.getOrDefault(0L)

    suspend fun clearNewsCache(context: Context): NewsCacheClearResult = withContext(Dispatchers.IO) {
        dbMaintenanceMutex.withLock {
            val before = measuredDatabaseBytes(context)
            val database = NewsGraph.database
            val dao = NewsGraph.articleDao
            val counts = database.withTransaction {
                val retainedHistory = dao.clearOpenedNewsCache()
                val removed = dao.deleteUnopenedNewsCache()
                if (removed != 0 || retainedHistory != 0) {
                    dao.rebuildFts()
                }
                removed to retainedHistory
            }
            if (counts.first == 0 && counts.second == 0) return@withLock NewsCacheClearResult(0, 0, 0L, true)
            val compacted = try {
                val connection = database.openHelper.writableDatabase
                val preIdle = connection.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                    it.moveToFirst() && it.getInt(0) == 0
                }
                connection.execSQL("VACUUM")
                val postIdle = connection.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                    it.moveToFirst() && it.getInt(0) == 0
                }
                preIdle && postIdle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            NewsCacheClearResult(
                counts.first,
                counts.second,
                if (compacted) (before - measuredDatabaseBytes(context)).coerceAtLeast(0L) else null,
                compacted,
            )
        }
    }

    /** Delete non-favorite articles older than [days]; days<=0 is a no-op. Returns deleted count. */
    suspend fun applyRetention(days: Int): Int {
        if (days <= 0) return 0
        return withContext(Dispatchers.IO) {
            dbMaintenanceMutex.withLock {
                val threshold = System.currentTimeMillis() - days.toLong() * 24L * 3_600_000L
                val database = NewsGraph.database
                val dao = NewsGraph.articleDao
                database.withTransaction {
                    val deleted = dao.deleteOlderThan(threshold)
                    if (deleted > 0) dao.rebuildFts()
                    deleted
                }
            }
        }
    }

    /** Clear AI translation caches older than threshold; days<=0 is a no-op. */
    suspend fun clearOldTranslationCaches(days: Int): Int {
        if (days <= 0) return 0
        return withContext(Dispatchers.IO) {
            dbMaintenanceMutex.withLock {
                val threshold = System.currentTimeMillis() - days.toLong() * 24L * 3_600_000L
                val database = NewsGraph.database
                val dao = NewsGraph.articleDao
                database.withTransaction {
                    val updated = dao.clearOldTranslations(threshold)
                    if (updated > 0) dao.rebuildFts()
                    updated
                }
            }
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1 shl 30 -> "%.1f GB".format(bytes.toDouble() / (1 shl 30))
        bytes >= 1 shl 20 -> "%.1f MB".format(bytes.toDouble() / (1 shl 20))
        bytes >= 1 shl 10 -> "%.0f KB".format(bytes.toDouble() / (1 shl 10))
        else -> "$bytes B"
    }
}
