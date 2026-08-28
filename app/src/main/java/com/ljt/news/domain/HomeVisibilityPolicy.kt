package com.ljt.news.domain

import com.ljt.news.data.db.ArticleListRow

/**
 * V0.3.3 (task book §15/§25): single source of truth for "is this article allowed on the
 * home feed?". Every home module (全部新闻 / 今日精选 / 事件) must reuse this so category
 * visibility is enforced consistently — never re-implemented in four places.
 *
 * Three layers, kept strictly separate (task book §25):
 *   1. Subscription  -> which sources are *fetched* (feeds.enabled, enforced at SQL layer
 *      via `feedId IN (enabledIds)` in ArticleDao.observeListPage).
 *   2. Home category -> which categories are *visible on the home* (this policy).
 *   3. 今日精选       -> ordering/prioritization of already-visible news (never hides a
 *      category the user left visible).
 *
 * Note: subscription (enabled) + hidden-source (InfoFilter) are pushed into SQL; this
 * pure function only decides the *category visibility* layer so it stays trivially testable
 * on the light ArticleListRow projection (bounded to ≤2000 rows, never full entities).
 */
object HomeVisibilityPolicy {

    /**
     * @param row the lightweight list row
     * @param visibleCategories the set of categories the user left visible on the home
     *        (from SettingsRepository.homeVisibleCategories; off = hidden on home only,
     *         subscription + data untouched — task book §14).
     * @return true when the article's category is still shown on the home.
     */
    fun isCategoryVisible(row: ArticleListRow, visibleCategories: Set<String>): Boolean =
        row.category in visibleCategories

    /** Same decision for a bare category string (used by event-cluster filtering). */
    fun isCategoryVisible(category: String, visibleCategories: Set<String>): Boolean =
        category in visibleCategories
}
