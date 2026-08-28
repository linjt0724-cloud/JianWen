package com.ljt.news

import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.domain.HomeCategoryLogic
import com.ljt.news.domain.HomeVisibilityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.3 (ISSUE 1 + ISSUE 3): 关闭首页分类后，该分类的新闻必须同时从首页内容中消失，
 * 但订阅与数据保持不变。HomeVisibilityPolicy 是唯一判断入口，所有首页模块（全部新闻 /
 * 今日精选 / 事件）共用它，并与 HomeCategoryLogic 的 tab 可见性保持一致。
 */
class V033HomeVisibilityTest {

    private val CATS = setOf("ai", "tech", "world", "finance", "energy", "sports", "zh", "other")

    private fun row(id: Long, category: String) = ArticleListRow(
        id = id, feedId = "f$id", feedName = "src$id", category = category,
        publishedAt = 0, title = "t", titleZh = null, summaryText = null, imageUrl = null,
        read = false, favorite = false, aiRating = null, aiReason = null,
    )

    @Test
    fun `isCategoryVisible - row visible when its category is in the home set`() {
        val visible = setOf("ai", "tech", "world")
        assertTrue(HomeVisibilityPolicy.isCategoryVisible(row(1, "ai"), visible))
        assertTrue(HomeVisibilityPolicy.isCategoryVisible(row(2, "world"), visible))
        assertFalse(HomeVisibilityPolicy.isCategoryVisible(row(3, "sports"), visible))
    }

    @Test
    fun `isCategoryVisible - bare category overload matches`() {
        val visible = setOf("ai", "tech")
        assertTrue(HomeVisibilityPolicy.isCategoryVisible("ai", visible))
        assertFalse(HomeVisibilityPolicy.isCategoryVisible("zh", visible))
    }

    @Test
    fun `closing a category removes both its tab and its home articles (union invariant)`() {
        val hidden = setOf("sports")
        // tab row must drop sports
        val tabs = HomeCategoryLogic.visibleTabs(emptyList(), hidden, CATS.toList())
        assertFalse("sports" in tabs)
        // AND every sports article must be filtered by the unified policy
        val rows = listOf(row(1, "ai"), row(2, "sports"), row(3, "world"))
        val shown = rows.filter { HomeVisibilityPolicy.isCategoryVisible(it, CATS - hidden) }
        assertEquals(listOf(1L, 3L), shown.map { it.id })
        assertEquals(0, shown.count { it.category == "sports" })
    }

    @Test
    fun `reopening a category restores both tab and home articles`() {
        val hidden = setOf("sports")
        val closedTabs = HomeCategoryLogic.visibleTabs(emptyList(), hidden, CATS.toList())
        assertFalse("sports" in closedTabs)
        val openTabs = HomeCategoryLogic.visibleTabs(emptyList(), emptySet(), CATS.toList())
        assertTrue("sports" in openTabs)

        val rows = listOf(row(2, "sports"))
        val shownWhenClosed = rows.filter { HomeVisibilityPolicy.isCategoryVisible(it, CATS - hidden) }
        val shownWhenOpen = rows.filter { HomeVisibilityPolicy.isCategoryVisible(it, CATS) }
        assertEquals(0, shownWhenClosed.size)
        assertEquals(1, shownWhenOpen.size)
    }
}
