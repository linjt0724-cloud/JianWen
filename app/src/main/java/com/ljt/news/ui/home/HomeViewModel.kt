package com.ljt.news.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljt.news.NewsGraph
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.data.repo.FeedResult
import com.ljt.news.data.repo.JsonLists
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.domain.HomeVisibilityPolicy
import com.ljt.news.domain.InfoFilter
import com.ljt.news.domain.ArticleDisplayDeduplicator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** V0.3.1: refresh outcome surfaced in the UI (success count / failures / last time). */
data class RefreshSummary(
    val okCount: Int,
    val failCount: Int,
    val failedFeeds: List<FeedResult>,
    val at: Long,
)

data class HomeUiState(
    val category: String = "all",
    val articles: List<ArticleListRow> = emptyList(),
    val refreshing: Boolean = false,
    /** V0.3.0 P7: important-only mode (task book §64) */
    val importantOnly: Boolean = false,
    /** V0.3.2 P7: 今日精选 mode — today's news, AI-important or event-linked or topic-related */
    val curatedMode: Boolean = true,
    /** Persistent last-refresh outcome — drives the "分类为空" reason + header stats (NOT the Snackbar). */
    val refreshSummary: RefreshSummary? = null,
    /** V0.3.5.1: the user has at least one enabled (non-hidden) source. */
    val hasSubscriptions: Boolean = false,
    /** V0.3.5.1: baseArticles exist regardless of category/mode/importance filtering.
     *  visibleArticles empty + hasBaseArticles = FILTERED_EMPTY, never "go subscribe". */
    val hasBaseArticles: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {

    private val articleDao = NewsGraph.articleDao

    /** V0.3.1: bounded list size — a few thousand cards is far beyond any visible feed;
     *  never materialize 100k full rows on the main thread again. */
    private val PAGE_LIMIT = 2_000
    /** V0.3.2 P7: curated mode is bounded to today's candidates (usually a few hundred). */
    private val CURATED_LIMIT = 500

    private val category = savedState.getStateFlow("home.category", "all")
    private val refreshing = MutableStateFlow(false)
    private val showRead = MutableStateFlow(true)
    private val importantOnly = MutableStateFlow(false)
    private val curatedMode = MutableStateFlow(true)
    /** V0.3.2 P3: home-visible categories (the SET of categories still shown on home). */
    private val homeVisible = MutableStateFlow<Set<String>>(NewsRepository.CATEGORIES.toSet())
    /** V0.3.2 P4: user-defined home tab order. */
    private val categoryOrder = MutableStateFlow<List<String>>(emptyList())
    private var refreshTriggered = false

    init {
        viewModelScope.launch {
            NewsGraph.settingsRepository.categoryOrder.collect { categoryOrder.value = it }
        }
        viewModelScope.launch {
            NewsGraph.settingsRepository.homeVisibleCategories.collect { homeVisible.value = it }
        }
    }

    /**
     * V0.2.3 + V0.3.2 P3: user-defined home tabs — all/hot pinned, then visible saved order,
     * then visible defaults. Categories turned off in 设置 → 首页分类 disappear from the row
     * (subscription data is untouched).
     */
    val tabs: StateFlow<List<String>> = combine(categoryOrder, homeVisible) { order, visible ->
        val hidden = NewsRepository.CATEGORIES.toSet() - visible
        com.ljt.news.domain.HomeCategoryLogic.visibleTabs(order, hidden, NewsRepository.CATEGORIES)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---- V0.3.0 P7: noise-filter pipeline inputs ----
    private val blockedKeywords: StateFlow<List<String>> = NewsGraph.blockedDao.observeEnabledKeywords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val hiddenFeedIds: StateFlow<Set<String>> = NewsGraph.feedDao.observeHiddenIds()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** V0.3.3: enabled source ids (subscription controls what the home shows). */
    private val enabledFeedIds: StateFlow<List<String>> = NewsGraph.feedDao.observeEnabledIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** V0.3.3: feeds the home is allowed to show = enabled AND not hidden (InfoFilter). */
    private val visibleFeedIds: StateFlow<List<String>> = combine(enabledFeedIds, hiddenFeedIds) { en, hid ->
        (en - hid).toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val clusterArticleIds: StateFlow<Set<Long>> = NewsGraph.eventClusterDao.observeAll()
        .map { clusters -> clusters.flatMap { JsonLists.decodeLongs(it.articleIdsJson) }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** V0.3.5: topic criteria shared by Topic Detail and 今日精选 (keyword OR stable sourceId). */
    private data class TopicCriteria(
        val keywords: List<String>,
        val excludeWords: List<String>,
        val sourceIds: List<String>,
    )

    private val topicCriteria: StateFlow<List<TopicCriteria>> = NewsGraph.topicDao.observeAll()
        .map { topics ->
            topics.filter { it.enabled }
                .map { topic ->
                    TopicCriteria(
                        keywords = com.ljt.news.domain.TopicMatcher.parseKeywords(topic.keywords),
                        excludeWords = com.ljt.news.domain.TopicMatcher.parseKeywords(topic.excludeKeywords),
                        sourceIds = com.ljt.news.domain.TopicMatcher.parseSourceIds(topic.sourceIds),
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * V0.3.1: list-page light projection. Subscription (enabled) + hidden-source filtering are
     * pushed into SQL via `feedId IN (:enabledIds)` — the main thread only ever receives
     * ≤ PAGE_LIMIT lightweight rows per emission.
     */
    private data class QueryParams(
        val category: String,
        val includeRead: Boolean,
        val enabledIds: List<String>,
        val ratedOnly: Boolean,
        val clusterIds: List<Long>,
    )

    private val queryParams = combine(category, showRead, visibleFeedIds, importantOnly, clusterArticleIds) { cat, showR, visIds, important, clusterIds ->
        QueryParams(
            category = cat,
            includeRead = showR,
            enabledIds = visIds,
            ratedOnly = important,
            clusterIds = if (clusterIds.isEmpty()) listOf(-1L) else clusterIds.toList(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QueryParams("all", true, emptyList(), false, emptyList()))

    private data class CategoryRows(val category: String, val rows: List<ArticleListRow>)

    private val listRows: StateFlow<CategoryRows> = queryParams.flatMapLatest { p ->
        if (p.enabledIds.isEmpty()) flowOf(CategoryRows(p.category, emptyList()))
        else articleDao.observeListPage(
            category = p.category,
            includeRead = p.includeRead,
            enabledIds = p.enabledIds,
            ratedOnly = p.ratedOnly,
            clusterIds = p.clusterIds,
            limit = PAGE_LIMIT,
            offset = 0,
        ).map { CategoryRows(p.category, it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CategoryRows(category.value, emptyList()))

    // ---- V0.3.2 P7: curated daily feed (default home mode) ----
    private data class CuratedParams(
        val includeRead: Boolean,
        val enabledIds: List<String>,
        val clusterIds: Set<Long>,
        val topics: List<TopicCriteria>,
    )

    private val curatedParams = combine(
        showRead,
        visibleFeedIds,
        clusterArticleIds,
        topicCriteria,
    ) { showR, visIds, clusterIds, topics ->
        CuratedParams(
            includeRead = showR,
            enabledIds = visIds,
            clusterIds = clusterIds,
            topics = topics,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CuratedParams(true, emptyList(), emptySet(), emptyList()))

    /** Today's candidates (since midnight, light rows) filtered in memory:
     *  AI-important (aiRating >= 1) OR inside an event cluster OR matching a followed topic.
     *  V0.3.5.1: searchable text is built once per row (not once per row x topic), and the
     *  whole in-memory pass runs off the main thread. */
    private val curatedRows: StateFlow<List<ArticleListRow>> = curatedParams.flatMapLatest { p ->
        if (p.enabledIds.isEmpty()) return@flatMapLatest flowOf(emptyList())
        val todayStart = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        articleDao.observeListPage(
            category = "all",
            includeRead = p.includeRead,
            enabledIds = p.enabledIds,
            ratedOnly = false,
            clusterIds = listOf(-1L),
            limit = CURATED_LIMIT,
            offset = 0,
            since = todayStart,
        ).map { rows ->
            rows.filter { row ->
                (row.aiRating ?: 0) >= 1 ||
                    row.id in p.clusterIds ||
                    run {
                        val text = com.ljt.news.domain.TopicMatcher.searchableTextOf(row)
                        p.topics.any { topic ->
                            com.ljt.news.domain.TopicMatcher.matches(
                                row.feedId, text, topic.keywords, topic.excludeWords, topic.sourceIds,
                            )
                        }
                    }
            }
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private data class MidRaw(
        val category: String,
        val refreshing: Boolean,
        val importantOnly: Boolean,
        val curatedMode: Boolean,
        val allRows: List<ArticleListRow>,
        val curatedRows: List<ArticleListRow>,
    )

    /**
     * V0.3.5.1 state-machine fix: [category] is now a combine INPUT. The previous code read
     * `category.value` only at emission time — when a category switch produced an identical
     * (e.g. empty) list, the StateFlow dedup swallowed the change and the whole downstream
     * chain kept the stale category, locking the home screen until app restart. Controls must
     * react to every state change even when visibleArticles stays empty.
     */
    private data class ModeFlags(
        val curatedMode: Boolean,
        val refreshing: Boolean,
        val importantOnly: Boolean,
        val category: String,
    )

    private val modeFlags: StateFlow<ModeFlags> = combine(
        curatedMode,
        refreshing,
        importantOnly,
        category,
    ) { cur, ref, important, cat ->
        ModeFlags(cur, ref, important, cat)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ModeFlags(true, false, false, "all"))

    private val midRaw: StateFlow<MidRaw> = combine(
        modeFlags,
        listRows,
        curatedRows,
    ) { flags, rows, curated ->
        MidRaw(
            flags.category, flags.refreshing, flags.importantOnly, flags.curatedMode,
            rows.rows.takeIf { rows.category == flags.category }.orEmpty(), curated,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MidRaw("all", false, false, true, emptyList(), emptyList()))

    private data class Mid(
        val category: String,
        val refreshing: Boolean,
        val importantOnly: Boolean,
        val curatedMode: Boolean,
        val articles: List<ArticleListRow>,
    )

    private val mid: StateFlow<Mid> = combine(midRaw, homeVisible) { m, visible ->
        // V0.3.5: legacy identity instability may already have produced multiple DB rows.
        // Hide only logical duplicates for home; records and their personal state stay intact.
        // V0.3.5.1: dedup is now O(N) (union-find over equivalence keys) and this whole pure
        // transform runs off the main thread — it used to be O(N²) per emission on Main.
        val baseRows = ArticleDisplayDeduplicator.deduplicate(m.allRows)
            .filter { HomeVisibilityPolicy.isCategoryVisible(it, visible) }
        val curatedVisible = ArticleDisplayDeduplicator.deduplicate(m.curatedRows)
            .filter { HomeVisibilityPolicy.isCategoryVisible(it, visible) }
        val finalRows = if (m.curatedMode && m.category == "all") {
            if (curatedVisible.isNotEmpty()) curatedVisible else baseRows
        } else baseRows
        Mid(m.category, m.refreshing, m.importantOnly, m.curatedMode, finalRows)
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Mid("all", false, false, true, emptyList()))

    private data class Base(
        val category: String,
        val refreshing: Boolean,
        val importantOnly: Boolean,
        val curatedMode: Boolean,
        val articles: List<ArticleListRow>,
        val refreshSummary: RefreshSummary?,
    )

    // ---- V0.3.3: refresh completion as a ONE-SHOT event ----
    // Persistent state (lastRefresh) feeds the empty-state / 设置 → 新闻源状态.
    // The Snackbar is driven ONLY by refreshEvent (SharedFlow replay=0) so returning to the
    // home screen never re-shows a stale "更新完成" (task book §17-§20).
    private val _lastRefresh = MutableStateFlow<RefreshSummary?>(null)
    val lastRefresh: StateFlow<RefreshSummary?> = _lastRefresh.asStateFlow()

    private val _refreshEvent = MutableSharedFlow<RefreshSummary>(extraBufferCapacity = 1)
    val refreshEvent: SharedFlow<RefreshSummary> = _refreshEvent.asSharedFlow()

    private val base: StateFlow<Base> = combine(
        mid,
        blockedKeywords,
        lastRefresh,
    ) { m, blocked, summary ->
        // blocked-keyword filtering is the only in-memory pass left (few keywords, ≤ PAGE_LIMIT rows)
        Base(
            category = m.category,
            refreshing = m.refreshing,
            importantOnly = m.importantOnly,
            curatedMode = m.curatedMode,
            articles = InfoFilter.applyList(m.articles, blocked),
            refreshSummary = summary,
        )
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Base("all", false, false, true, emptyList(), null))

    /** V0.3.5.1: enabled (non-hidden) sources exist — gates the "去订阅" empty state. */
    val hasSubscriptions: StateFlow<Boolean> = visibleFeedIds
        .map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * V0.3.5.1: baseArticles exist in the enabled sources regardless of category/mode/importance.
     * A LIMIT-1 light query — distinguishes FILTERED_EMPTY from truly-no-content without
     * materializing anything. visibleArticles.isEmpty() alone must NEVER imply "no news".
     */
    private val hasBaseArticles: StateFlow<Boolean> = visibleFeedIds.flatMapLatest { ids ->
        if (ids.isEmpty()) flowOf(false)
        else articleDao.observeListPage(
            category = "all",
            includeRead = true,
            enabledIds = ids,
            ratedOnly = false,
            clusterIds = listOf(-1L),
            limit = 1,
            offset = 0,
        ).map { it.isNotEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val state: StateFlow<HomeUiState> = combine(base, hasSubscriptions, hasBaseArticles) { b, subs, baseHas ->
        HomeUiState(
            category = b.category,
            articles = b.articles,
            refreshing = b.refreshing,
            importantOnly = b.importantOnly,
            curatedMode = b.curatedMode,
            refreshSummary = b.refreshSummary,
            hasSubscriptions = subs,
            hasBaseArticles = baseHas,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    /** V0.2: weibo hot search top 10 */
    val hot: StateFlow<List<com.ljt.news.data.db.HotItemEntity>> =
        NewsGraph.hotDao.observe()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** V0.3.0 P3: zhihu hot list, same isolated pipeline as weibo */
    val hotZhihu: StateFlow<List<com.ljt.news.data.db.HotItemEntity>> =
        NewsGraph.hotDao.observe("zhihu")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---- V0.3.3: same-event clusters for the "全部" tab, with home-visibility applied ----
    private val clustersRaw: StateFlow<List<com.ljt.news.data.db.EventClusterEntity>> =
        NewsGraph.eventClusterDao.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** category of each cluster article — refreshed when clusters change (bounded query). */
    private val clusterCats = MutableStateFlow<Map<Long, String>>(emptyMap())

    init {
        viewModelScope.launch {
            clustersRaw.collect { list ->
                val ids = list.flatMap { JsonLists.decodeLongs(it.articleIdsJson) }.distinct()
                clusterCats.value = if (ids.isEmpty()) emptyMap()
                else NewsGraph.articleDao.getByIds(ids).associate { it.id to it.category }
            }
        }
    }

    /**
     * V0.3.3: an event is shown on home only if at least one of its articles belongs to a
     * still-visible category (task book §14: closing 体育 removes sports events too).
     */
    val clusters: StateFlow<List<com.ljt.news.data.db.EventClusterEntity>> =
        combine(clustersRaw, homeVisible, clusterCats) { cs, vis, cats ->
            cs.filter { c ->
                JsonLists.decodeLongs(c.articleIdsJson).any { id ->
                    HomeVisibilityPolicy.isCategoryVisible(cats[id] ?: "", vis)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            NewsGraph.settingsRepository.showRead.collect { showRead.value = it }
        }
        maybeInitialRefresh()
    }

    /** Open-app refresh waits for the catalog sync (V0.3.1 ordered startup). */
    private fun maybeInitialRefresh() {
        if (refreshTriggered) return
        refreshTriggered = true
        viewModelScope.launch {
            val settings = NewsGraph.settingsRepository.snapshot()
            if (settings.onboarded && settings.autoRefreshOnOpen) {
                NewsGraph.catalogReady.first { it }
                refresh()
            }
        }
    }

    fun selectCategory(c: String) {
        savedState["home.category"] = c
    }

    /** V0.3.0 P7: 只看重要 — always reversible, never replaces the full feed */
    fun toggleImportant() {
        importantOnly.value = !importantOnly.value
    }

    /** V0.3.2 P7: 今日精选 ⇄ 全部新闻 (curated is the default first impression) */
    fun toggleCurated() {
        curatedMode.value = !curatedMode.value
    }

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            // manual refresh must also wait for the catalog (first-run safety)
            NewsGraph.catalogReady.first { it }
            refreshing.value = true
            try {
                val result = NewsGraph.newsRepository.refreshEnabled()
                // V0.3.1: consume the per-feed results — the home UI finally knows
                // whether sources succeeded, failed or simply had nothing new.
                val results = result.results
                val summary = RefreshSummary(
                    okCount = results.count { it.ok },
                    failCount = results.count { !it.ok },
                    failedFeeds = results.filterNot { it.ok },
                    at = System.currentTimeMillis(),
                )
                _lastRefresh.value = summary
                _refreshEvent.tryEmit(summary)
                // hot lists ride along with every manual/open refresh (isolated failure;
                // weibo/zhihu failure must never affect normal news refresh)
                runCatching { NewsGraph.newsRepository.refreshHotlist(com.ljt.news.data.feeds.HotList.SOURCE_WEIBO) }
                runCatching { NewsGraph.newsRepository.refreshHotlist(com.ljt.news.data.feeds.HotList.SOURCE_ZHIHU) }
                // V0.3.0 P6: rebuild same-event clusters (rules-only, failure isolated)
                runCatching { NewsGraph.newsRepository.rebuildEventClusters() }
                // V0.2.3: batch title translation rides along too, so zh titles appear
                // right after a manual refresh instead of waiting for the background worker
                runCatching { NewsGraph.translateRecentTitles(limit = 40) }
            } catch (_: Exception) {
                // per-feed errors already recorded; UI stays usable
            } finally {
                refreshing.value = false
            }
        }
    }
}
