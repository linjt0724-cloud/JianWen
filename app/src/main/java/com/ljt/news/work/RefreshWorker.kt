package com.ljt.news.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ljt.news.NewsGraph
import com.ljt.news.domain.Rules
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Background refresh: fetch all enabled feeds, insert new articles, run local rules +
 * (optional) AI importance rating on candidates, then post grouped notifications.
 * A single failing feed never fails the whole worker.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val settings = NewsGraph.settingsRepository.snapshot()
            val result = NewsGraph.newsRepository.refreshEnabled()
            // V0.3.1: a refresh where EVERY enabled source failed is a network/parse outage,
            // not a success — let WorkManager back off and retry instead of recording success.
            if (result.results.isNotEmpty() && result.results.none { it.ok }) {
                return Result.retry()
            }
            if (result.newArticles.isEmpty()) return Result.success()

            // local rules: keyword watch boost
            val keywords = NewsGraph.keywordDao.getEnabled().map { it.keyword }
            val boosted = result.newArticles
                .filter { Rules.keywordHits(it.title, it.summaryText, keywords).isNotEmpty() }
                .map { it.dedupKey }
                .toSet()

            // optional AI importance rating on candidates (never blocks notifications)
            var ratingMap: Map<String, Int> = emptyMap()
            runBestEffort { ratingMap = rateCandidates(result.newArticles, keywords) }

            // V0.2: batch title translation for scannable home cards
            runBestEffort { translateRecentTitles() }

            // V0.2: weibo hot search top 10 (isolated failure, never blocks news)
            runBestEffort { NewsGraph.newsRepository.refreshHot() }
            // V0.3.0 P3: zhihu hot list rides along, equally isolated
            runBestEffort { NewsGraph.newsRepository.refreshHotlist(com.ljt.news.data.feeds.HotList.SOURCE_ZHIHU) }
            // V0.3.0 P6: same-event clustering rebuild (rules-only)
            runBestEffort { NewsGraph.newsRepository.rebuildEventClusters() }

            if (settings.notificationsEnabled && Notifications.permissionGranted(applicationContext)) {
                val allowedCats = settings.notifyCategories
                val enriched = if (ratingMap.isEmpty()) result.newArticles else {
                    result.newArticles.map { a ->
                        ratingMap[a.dedupKey]?.let { r -> a.copy(aiRating = r) } ?: a
                    }
                }
                val notifiable = enriched.filter {
                    it.category in allowedCats ||
                        NotificationSelector.isTNews365(it) ||
                        it.dedupKey in boosted ||
                        it.aiRating == 2
                }
                if (notifiable.isNotEmpty()) {
                    Notifications.notifyNewArticles(applicationContext, notifiable, boosted)
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private inline fun runBestEffort(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** V0.2: translate newest untranslated non-Chinese titles in one AI request.
     *  V0.2.3: logic moved to NewsGraph so manual/open refresh shares the same path. */
    private suspend fun translateRecentTitles() {
        NewsGraph.translateRecentTitles(limit = 20)
    }

    private suspend fun rateCandidates(
        newArticles: List<com.ljt.news.data.db.ArticleEntity>,
        keywords: List<String>,
    ): Map<String, Int> {
        val aiConfig = NewsGraph.settingsRepository.aiConfigOnce()
        if (!aiConfig.configured) return emptyMap()
        val now = System.currentTimeMillis()
        val candidates = Rules.pickCandidates(
            newArticles,
            now,
            keyOf = { it.dedupKey },
            titleOf = { it.title },
            summaryOf = { it.summaryText },
            timeOf = { it.publishedAt },
            categoryOf = { it.category },
            keywords = keywords,
        )
        if (candidates.isEmpty()) return emptyMap()
        val provider = com.ljt.news.data.ai.OpenAiCompatProvider(
            aiConfig.baseUrl,
            com.ljt.news.data.ai.CryptoStore.decrypt(aiConfig.keyCipher),
            aiConfig.model,
        )
        val repo = com.ljt.news.data.ai.AiRepository(provider, NewsGraph.articleDao, NewsGraph.aiOutputLanguage())
        val ratings = repo.rateBatch(candidates.map { Triple(it.dedupKey, it.title, it.summaryText.orEmpty()) })
        return ratings.associate { it.key to it.rating }
    }

    companion object {
        const val UNIQUE_NAME = "periodic_refresh"

        fun schedule(context: Context, intervalMinutes: Int) {
            val wm = WorkManager.getInstance(context)
            if (intervalMinutes <= 0) {
                wm.cancelUniqueWork(UNIQUE_NAME)
                return
            }
            val clamped = intervalMinutes.coerceAtLeast(15)
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(clamped.toLong(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
