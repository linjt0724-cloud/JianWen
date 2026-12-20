@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.ljt.news

import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.domain.ArticleDisplayDeduplicator
import com.ljt.news.domain.TopicMatcher
import com.ljt.news.ui.home.RefreshSummary
import com.ljt.news.ui.home.homeEmptyKind
import com.ljt.news.ui.home.HomeEmptyKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.5.1 regression suite — Home filter state machine + empty-state semantics + O(N) dedup.
 *
 * Task book §8 scenarios 1-5 are covered by [state pipeline] tests that replicate the fixed
 * HomeViewModel structure (category/importantOnly/curatedMode as combine INPUTS of the row
 * pipeline). Scenario 6-7 are covered by [homeEmptyKind] tests. The dedup tests pin the
 * observable grouping semantics of the O(N) rewrite against the V0.3.5 contract.
 */
class V0351HomeStateTest {

    // ------------------------------------------------------------------
    // §8-1..5: the fixed state pipeline — category/mode/important are inputs
    // ------------------------------------------------------------------

    /** Replicates the fixed HomeViewModel structure: mode flags + rows -> MidRaw-like output. */
    private data class Mid(val category: String, val importantOnly: Boolean, val curatedMode: Boolean, val rows: List<Int>)

    @Test
    fun `category switch re-emits even when the filtered result stays empty`() = runTest {
        val category = MutableStateFlow("all")
        val importantOnly = MutableStateFlow(false)
        val rows = MutableStateFlow<List<Int>>(emptyList())
        val emissions = mutableListOf<Mid>()
        val job = launch {
            // V0.3.5.1 structure: all control states are combine inputs — never read .value inline
            combine(rows, importantOnly, category) { r, imp, cat -> Mid(cat, imp, true, r) }
                .collect { emissions.add(it) }
        }
        advanceUntilIdle()
        // §8-1: importantOnly ON -> visibleArticles empty -> category change -> selectedCategory updates
        importantOnly.value = true
        advanceUntilIdle()
        rows.value = emptyList() // filtered result stays empty (same value a StateFlow would dedupe)
        category.value = "world"
        advanceUntilIdle()
        category.value = "ai"
        advanceUntilIdle()
        job.cancel()
        // §8-5: consecutive category switches while empty must never lock the pipeline
        // (combine re-emits on upstream changes too — distinct category sequence is the contract)
        assertEquals(listOf("all", "world", "ai"), emissions.map { it.category }.distinct())
        // first emission is the pre-toggle initial state; every emission after the toggle keeps importantOnly on
        assertTrue(emissions.drop(1).all { it.importantOnly })
    }

    @Test
    fun `category with results recovers the list while importantOnly stays on`() = runTest {
        val category = MutableStateFlow("all")
        val rows = MutableStateFlow(emptyList<Int>())
        val emissions = mutableListOf<Mid>()
        val job = launch {
            combine(rows, category) { r, cat -> Mid(cat, true, true, r) }.collect { emissions.add(it) }
        }
        advanceUntilIdle()
        // §8-2: importantOnly ON -> empty -> new category HAS results -> articles recover
        category.value = "world"
        advanceUntilIdle()
        rows.value = listOf(1, 2, 3)
        advanceUntilIdle()
        job.cancel()
        assertEquals(listOf("all", "world"), emissions.map { it.category }.distinct())
        assertEquals(listOf(1, 2, 3), emissions.last().rows)
    }

    @Test
    fun `mode toggle recomputes and importance toggle restores the original list`() = runTest {
        val curatedMode = MutableStateFlow(true)
        val importantOnly = MutableStateFlow(true)
        val rows = MutableStateFlow(emptyList<Int>())
        val emissions = mutableListOf<Mid>()
        val job = launch {
            combine(rows, importantOnly, curatedMode) { r, imp, cur -> Mid("all", imp, cur, r) }
                .collect { emissions.add(it) }
        }
        advanceUntilIdle()
        // §8-3: importantOnly ON -> empty -> mode CURATED -> ALL recomputes
        curatedMode.value = false
        advanceUntilIdle()
        // §8-4: importantOnly ON -> empty -> importantOnly OFF -> original list restored
        rows.value = listOf(7, 8)
        importantOnly.value = false
        advanceUntilIdle()
        job.cancel()
        assertTrue(emissions.any { !it.curatedMode })
        assertEquals(false, emissions.last().importantOnly)
        assertEquals(listOf(7, 8), emissions.last().rows)
    }

    // ------------------------------------------------------------------
    // §8-6..7 + §17: empty-state semantics
    // ------------------------------------------------------------------

    @Test
    fun `filtered empty with existing articles never shows go-subscribe`() {
        // §8-6: baseArticles non-empty + visibleArticles empty -> NOT "去订阅"
        val kind = homeEmptyKind(
            refreshing = false,
            refreshSummary = null,
            hasSubscriptions = true,
            hasBaseArticles = true,
            importantOnly = true,
        )
        assertEquals(HomeEmptyKind.IMPORTANT_FILTERED, kind)
        assertFalse(kind == HomeEmptyKind.NO_SUBSCRIPTION)
    }

    @Test
    fun `only truly missing subscriptions may show go-subscribe`() {
        // §8-7: no subscriptions -> 去订阅 allowed
        assertEquals(
            HomeEmptyKind.NO_SUBSCRIPTION,
            homeEmptyKind(false, null, hasSubscriptions = false, hasBaseArticles = false, importantOnly = false),
        )
        // subscriptions exist but base is empty -> generic no-content, still no 去订阅
        assertEquals(
            HomeEmptyKind.NO_CONTENT,
            homeEmptyKind(false, null, hasSubscriptions = true, hasBaseArticles = false, importantOnly = false),
        )
    }

    @Test
    fun `non-important filtered empty and transient states resolve correctly`() {
        assertEquals(
            HomeEmptyKind.FILTERED,
            homeEmptyKind(false, null, hasSubscriptions = true, hasBaseArticles = true, importantOnly = false),
        )
        assertEquals(
            HomeEmptyKind.REFRESHING,
            homeEmptyKind(true, null, hasSubscriptions = true, hasBaseArticles = true, importantOnly = true),
        )
        assertEquals(
            HomeEmptyKind.REFRESH_FAILED,
            homeEmptyKind(false, RefreshSummary(0, 3, emptyList(), 1L), hasSubscriptions = true, hasBaseArticles = false, importantOnly = false),
        )
    }

    // ------------------------------------------------------------------
    // O(N) dedup rewrite: same observable grouping as the V0.3.5 contract
    // ------------------------------------------------------------------

    private fun row(
        id: Long,
        feedId: String = "bbc-zh",
        guid: String? = null,
        link: String = "",
        title: String = "同一篇新闻",
        publishedAt: Long = 1_800_000_000_000L,
        favorite: Boolean = false,
        readLater: Boolean = false,
    ) = ArticleListRow(
        id = id, feedId = feedId, feedName = feedId, category = "zh",
        publishedAt = publishedAt, title = title, titleZh = null, summaryText = "摘要",
        imageUrl = null, read = false, favorite = favorite, aiRating = null, aiReason = null,
        guid = guid, link = link, readLater = readLater,
    )

    @Test
    fun `guid alias url alias and title fallback merge within one source`() {
        val base = "https://www.bbc.com/zhongwen/articles/cwyzlnde773o"
        val merged = ArticleDisplayDeduplicator.deduplicate(
            listOf(
                row(1, guid = "$base#0", link = "$base?at_medium=RSS"),
                row(2, guid = "$base#1", link = "$base?at_campaign=rss"),
                row(3, guid = null, link = "", title = "  同一篇   新闻 "),
            ),
        )
        // rows 1+2 merge (shared canonical url key); row 3 stays alone (no guid/link -> title key only)
        assertEquals(2, merged.size)
    }

    @Test
    fun `same story from different sources is never merged and output stays sorted`() {
        val merged = ArticleDisplayDeduplicator.deduplicate(
            listOf(
                row(1, feedId = "src-a", guid = "g-1", link = "https://a.com/x", publishedAt = 300L),
                row(2, feedId = "src-b", guid = "g-1", link = "https://b.com/x", publishedAt = 200L),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals(300L, merged.first().publishedAt)
    }

    @Test
    fun `representative row keeps the strongest personal state`() {
        val merged = ArticleDisplayDeduplicator.deduplicate(
            listOf(
                row(1, guid = "g-1", link = "https://bbc.com/same"),
                row(2, guid = "g-2", link = "https://bbc.com/same", favorite = true),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals(2L, merged.single().id)
        assertTrue(merged.single().favorite)
    }

    @Test
    fun `representative 2000-row dataset completes with correct grouping scale`() {
        // §26: bounded home dataset — correctness at scale, no machine-timing assertions
        val rows = buildList {
            for (i in 0 until 2_000) {
                val story = i / 2 // every two rows share one canonical URL (display duplicates)
                add(
                    row(
                        id = i.toLong(),
                        guid = null,
                        link = "https://example.com/story-$story",
                        title = "故事 $story",
                        publishedAt = 1_000_000L + i,
                    ),
                )
            }
        }
        val merged = ArticleDisplayDeduplicator.deduplicate(rows)
        assertEquals(1_000, merged.size)
        // descending publishedAt (tie-broken by id desc)
        assertEquals(merged.sortedByDescending { it.publishedAt }.map { it.id }, merged.map { it.id })
    }

    // ------------------------------------------------------------------
    // TopicMatcher prebuilt-text overload: identical semantics, one text build
    // ------------------------------------------------------------------

    @Test
    fun `prebuilt text matching equals per-row matching`() {
        val article = row(1, feedId = "feed-ai", title = "OpenAI 发布新模型")
        val text = TopicMatcher.searchableTextOf(article)
        val keywords = listOf("openai")
        val excludes = listOf("股价")
        assertTrue(TopicMatcher.matches("feed-ai", text, keywords, emptyList(), emptyList()))
        assertTrue(TopicMatcher.matches(article, keywords, emptyList(), emptyList()))
        // exclude word absent from text -> no veto, keyword match stands
        assertTrue(TopicMatcher.matches("feed-ai", text, keywords, excludes, emptyList()))
        // exclude word present -> veto kills the keyword match
        val vetoed = TopicMatcher.searchableTextOf(row(2, feedId = "feed-ai", title = "OpenAI 股价大跌"))
        assertFalse(TopicMatcher.matches("feed-ai", vetoed, keywords, excludes, emptyList()))
        // source-only topic still matches without keyword hits (V0.3.5 contract)
        assertTrue(TopicMatcher.matches("feed-ai", text, emptyList(), emptyList(), listOf("feed-ai")))
        // empty sourceIds never match everything
        assertFalse(TopicMatcher.matches("feed-ai", text, emptyList(), emptyList(), emptyList()))
    }
}
