package com.ljt.news

import androidx.lifecycle.SavedStateHandle
import com.ljt.news.data.db.ArticleDao
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.domain.EventClusterer
import com.ljt.news.ui.adaptive.ReadingSessionViewModel
import com.ljt.news.ui.reader.TtsErrorAction
import com.ljt.news.ui.reader.decideTtsErrorAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class TechDebtRegressionTest {

    @Test
    fun `decideTtsErrorAction skips transient errors stops at end and fails after repeated errors`() {
        assertEquals(TtsErrorAction.SKIP_NEXT, decideTtsErrorAction(consecutiveErrors = 1, currentIndex = 0, totalSize = 4))
        assertEquals(TtsErrorAction.SKIP_NEXT, decideTtsErrorAction(consecutiveErrors = 2, currentIndex = 1, totalSize = 4))
        assertEquals(TtsErrorAction.STOP_END, decideTtsErrorAction(consecutiveErrors = 1, currentIndex = 3, totalSize = 4))
        assertEquals(TtsErrorAction.FAIL_ERROR, decideTtsErrorAction(consecutiveErrors = 3, currentIndex = 0, totalSize = 4))
    }

    @Test
    fun `EventClusterer clusterRows matches cluster output identically`() {
        val now = 1_700_000_000_000L
        val full = listOf(
            ArticleEntity(
                id = 1, feedId = "s1", feedName = "Reuters", category = "world", dedupKey = "k1",
                guid = "g1", link = "https://a/1", title = "Oil prices climb sharply", author = null,
                publishedAt = now, summaryText = "s1", contentHtml = "<p>heavy html</p>", imageUrl = null,
            ),
            ArticleEntity(
                id = 2, feedId = "s2", feedName = "BBC", category = "world", dedupKey = "k2",
                guid = "g2", link = "https://b/2", title = "Oil prices climb sharply today", author = null,
                publishedAt = now - 60_000L, summaryText = "s2", contentHtml = "<p>more html</p>", imageUrl = null,
            ),
            ArticleEntity(
                id = 3, feedId = "s3", feedName = "TechCrunch", category = "tech", dedupKey = "k3",
                guid = "g3", link = "https://c/3", title = "New smartphone chip announced", author = null,
                publishedAt = now - 120_000L, summaryText = "s3", contentHtml = null, imageUrl = null,
            ),
        )
        val light = full.map { ArticleDao.ClusterArticleRow(it.id, it.feedName, it.title, it.publishedAt) }
        assertEquals(EventClusterer.cluster(full), EventClusterer.clusterRows(light))
    }

    @Test
    fun `ReadingSessionViewModel caches reader stores and releases unused ones explicitly`() {
        val vm = ReadingSessionViewModel(SavedStateHandle())
        val owner1a = vm.readerOwnerFor(101L)
        val owner1b = vm.readerOwnerFor(101L)
        val owner2 = vm.readerOwnerFor(202L)

        assertSame(owner1a, owner1b)
        assertNotSame(owner1a, owner2)
        assertEquals(2, vm.cachedReaderStoreCount())

        vm.releaseUnusedReaderStores(activeArticleId = 202L)
        assertEquals(1, vm.cachedReaderStoreCount())
        assertSame(owner2, vm.readerOwnerFor(202L))

        vm.releaseUnusedReaderStores(activeArticleId = null)
        assertEquals(0, vm.cachedReaderStoreCount())
    }
}
