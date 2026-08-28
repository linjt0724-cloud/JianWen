package com.ljt.news.domain

/**
 * V0.3.2 P3/P4: pure home-tab logic — category visibility + ordering.
 * Kept as pure functions so the DataStore/Room layers stay thin and testable without
 * Android dependencies (task book P9 requires category visibility save/restore tests).
 */
object HomeCategoryLogic {

    /** Home tab list: all/hot pinned first, then visible user order, then visible defaults. */
    fun visibleTabs(savedOrder: List<String>, hiddenCategories: Set<String>, allCategories: List<String>): List<String> {
        val pinned = listOf("all", "hot")
        val ordered = savedOrder.filter { it in allCategories && it !in hiddenCategories }
        val defaults = allCategories.filter { it !in savedOrder && it !in hiddenCategories }
        return pinned + ordered + defaults
    }

    /**
     * V0.3.2 P4 fix: move a category within the CURRENT saved order — never the default
     * category list. The old implementation recomputed from the fixed default order, so a
     * second move silently discarded the first (order could never be truly customized).
     */
    fun movedOrder(currentOrder: List<String>, category: String, delta: Int, allCategories: List<String>): List<String> {
        val current = currentOrder.filter { it in allCategories }
        val movable = (current + allCategories.filter { it !in current }).toMutableList()
        val idx = movable.indexOf(category)
        if (idx < 0) return currentOrder // unknown category — untouched
        val target = idx + delta
        if (target < 0 || target >= movable.size) return currentOrder // boundary — untouched
        movable.removeAt(idx)
        movable.add(target, category)
        return movable
    }
}
