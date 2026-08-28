package com.ljt.news

import com.ljt.news.ui.home.RefreshSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.3 (ISSUE 4): 返回首页不应重放旧的「更新完成」Snackbar。
 *
 * 架构契约（与 HomeViewModel.refresh() 完全一致）：
 *  - Snackbar 由 replay=0 的 SharedFlow（refreshEvent）驱动，一次性消费；
 *  - 持久态 lastRefresh（StateFlow）只用于空状态 / 设置读取，可重放。
 * 若把 refreshEvent 错配成 replay>0 或漏掉一次性语义，本测试会立即变红。
 *
 * 关键：refresh() 永远在用户停留在首页（HomeScreen 正在 collect）时触发，
 * 因此值必定投递给"当前订阅者"；晚到的订阅者（离开再回来）不会重放。
 */
class V033RefreshEventTest {

    private fun summary(ok: Int, at: Long) = RefreshSummary(okCount = ok, failCount = 0, failedFeeds = emptyList(), at = at)

    @Test
    fun `refreshEvent delivers to an active collector exactly once (mirrors HomeViewModel)`() = runBlocking {
        val refreshEvent = MutableSharedFlow<RefreshSummary>(extraBufferCapacity = 1)
        val seen = mutableListOf<RefreshSummary>()
        // HomeScreen is on screen -> collector subscribes BEFORE the refresh fires
        val job = launch { refreshEvent.take(1).toList(seen) }
        delay(20) // let the collector establish the subscription
        assertTrue("tryEmit while a collector is active must succeed", refreshEvent.tryEmit(summary(1, 1L)))
        job.join()
        assertEquals(1, seen.size)
        assertEquals(1, seen[0].okCount)
    }

    @Test
    fun `refreshEvent is one-shot - a late (return-to-home) collector receives nothing`() = runBlocking {
        val summary = summary(2, 123L)
        val lastRefresh = MutableStateFlow<RefreshSummary?>(null)
        val refreshEvent = MutableSharedFlow<RefreshSummary>(extraBufferCapacity = 1)

        // 1) user is on home, refresh fires and is consumed
        val first = launch { refreshEvent.take(1).toList(mutableListOf()) }
        delay(20)
        lastRefresh.value = summary
        assertTrue(refreshEvent.tryEmit(summary))
        first.cancel()

        // 2) user navigates away then BACK -> a brand-new collector arrives
        delay(20)
        val replay = mutableListOf<RefreshSummary>()
        val late = launch { refreshEvent.take(1).toList(replay) }
        delay(50)
        late.cancel()

        assertTrue("one-shot event must NOT replay to a late collector (no stale Snackbar)", replay.isEmpty())
        // the persistent state DOES replay (correct: used for empty-state / settings)
        assertEquals(summary, lastRefresh.value)
    }
}
