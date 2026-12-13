package com.ljt.news

import com.ljt.news.data.repo.StorageManager
import com.ljt.news.data.repo.StorageManager.ImageCacheClearStatus
import com.ljt.news.domain.HomeCategoryLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderStorageCandidateTest {
    private val tabs = listOf("all", "hot", "finance", "tech")

    @Test fun swipeMovesOneVisiblePageInUserOrder() {
        assertEquals("finance", HomeCategoryLogic.swipeTarget(tabs, "hot", -120f, 56f))
        assertEquals("hot", HomeCategoryLogic.swipeTarget(tabs, "finance", 120f, 56f))
    }

    @Test fun shortSwipesAndEdgesDoNotSwitch() {
        assertNull(HomeCategoryLogic.swipeTarget(tabs, "hot", 55f, 56f))
        assertNull(HomeCategoryLogic.swipeTarget(tabs, "all", 120f, 56f))
        assertNull(HomeCategoryLogic.swipeTarget(tabs, "tech", -120f, 56f))
        assertNull(HomeCategoryLogic.swipeTarget(tabs, "hidden", -120f, 56f))
    }

    @Test fun diagonalScrollIsNotAHorizontalSwipe() {
        assertFalse(HomeCategoryLogic.isClearlyHorizontal(70f, 65f))
        assertFalse(HomeCategoryLogic.isClearlyHorizontal(-55f, 120f))
        assertTrue(HomeCategoryLogic.isClearlyHorizontal(-100f, 20f))
    }

    @Test fun cacheReportsTheMeasuredDecrease() {
        var bytes = 1200L
        val result = StorageManager.clearMeasuredImageCache({ bytes }, { bytes = 100L })
        assertEquals(ImageCacheClearStatus.CLEARED, result.status)
        assertEquals(1100L, result.freedBytes)
    }

    @Test fun emptyAndUnchangedCacheAreNotFalseSuccess() {
        var called = false
        val empty = StorageManager.clearMeasuredImageCache({ 0L }, { called = true })
        assertFalse(called)
        assertEquals(ImageCacheClearStatus.EMPTY, empty.status)
        val noChange = StorageManager.clearMeasuredImageCache({ 200L }, {})
        assertEquals(ImageCacheClearStatus.NO_SPACE_RELEASED, noChange.status)
        assertEquals(0L, noChange.freedBytes)
    }

    @Test fun failedClearDoesNotClaimUnmeasuredBytes() {
        val result = StorageManager.clearMeasuredImageCache({ 1234L }, { error("write error") })
        assertEquals(ImageCacheClearStatus.FAILED, result.status)
        assertEquals(0L, result.freedBytes)
    }
}
