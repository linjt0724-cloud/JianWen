package com.ljt.news

import com.ljt.news.domain.HomeCategoryLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.2 P3/P4: home category visibility + ordering (pure logic, JVM-runnable).
 *
 * P3 acceptance: turning a category off removes it from the home tab row WITHOUT
 * touching subscriptions/data; turning it back on restores it (save/restore contract,
 * simulated here on the pure layer — DataStore persistence is device-accepted).
 * P4 acceptance: consecutive moves must not discard each other (regression for the
 * old moveCategory that recomputed from the fixed default list).
 */
class V032HomeCategoryTest {

    private val CATS = listOf("ai", "tech", "world", "finance", "energy", "sports", "zh", "other")

    @Test
    fun `all categories visible by default - all and hot pinned first`() {
        val tabs = HomeCategoryLogic.visibleTabs(emptyList(), emptySet(), CATS)
        assertEquals("all", tabs[0])
        assertEquals("hot", tabs[1])
        assertEquals(CATS.size + 2, tabs.size)
        assertTrue(tabs.containsAll(CATS))
    }

    @Test
    fun `turning a category off hides it - data and order survive`() {
        val tabs = HomeCategoryLogic.visibleTabs(emptyList(), setOf("sports"), CATS)
        assertFalse("sports" in tabs)
        assertTrue("all" in tabs && "hot" in tabs) // pinned, never hideable
        assertEquals(CATS.size + 1, tabs.size)
    }

    @Test
    fun `turning a category back on restores it`() {
        val hiddenThen = HomeCategoryLogic.visibleTabs(emptyList(), setOf("sports"), CATS)
        assertFalse("sports" in hiddenThen)
        val restored = HomeCategoryLogic.visibleTabs(emptyList(), emptySet(), CATS)
        assertTrue("sports" in restored) // save/restore round-trip
    }

    @Test
    fun `saved order is honored and hidden categories stay hidden`() {
        val saved = listOf("tech", "ai", "world", "finance")
        val tabs = HomeCategoryLogic.visibleTabs(saved, setOf("world"), CATS)
        // pinned, then visible saved order, then visible defaults
        assertEquals(listOf("all", "hot", "tech", "ai", "finance"), tabs.take(5))
        assertFalse("world" in tabs)
    }

    @Test
    fun `v032-p4 - consecutive moves accumulate instead of discarding`() {
        // start empty (fresh DataStore); first move puts ai second
        var order = HomeCategoryLogic.movedOrder(emptyList(), "ai", 1, CATS)
        assertEquals(listOf("tech", "ai", "world", "finance", "energy", "sports", "zh", "other"), order)
        // second move on the CURRENT order — tech down one → ai must stay second
        order = HomeCategoryLogic.movedOrder(order, "tech", 1, CATS)
        assertEquals(listOf("ai", "tech", "world", "finance", "energy", "sports", "zh", "other"), order)
    }

    @Test
    fun `v032-p4 - move respects current saved order, not the default list`() {
        val saved = listOf("world", "ai", "tech", "finance")
        val moved = HomeCategoryLogic.movedOrder(saved, "finance", -1, CATS)
        assertEquals(listOf("world", "ai", "finance", "tech"), moved.take(4))
        // boundary: first item cannot move up
        assertEquals(saved, HomeCategoryLogic.movedOrder(saved, "world", -1, CATS))
    }
}
