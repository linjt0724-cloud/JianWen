package com.ljt.news.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.annotation.StringRes
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.R
import com.ljt.news.data.db.ArticleListRow
import kotlinx.coroutines.flow.collect
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.ui.util.preciseTime

private val HOME_TABS = listOf("all", "hot", "ai", "tech", "world", "finance", "energy", "sports", "zh", "other")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenArticle: (Long) -> Unit,
    onOpenSubs: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsState()
    val hot by viewModel.hot.collectAsState()
    val hotZhihu by viewModel.hotZhihu.collectAsState()
    val clusters by viewModel.clusters.collectAsState()
    val savedOrder by viewModel.tabs.collectAsState()
    // V0.2.3: dynamic tab order — all/hot pinned, then user order, then remaining defaults
    val tabs = remember(savedOrder) {
        listOf("all", "hot") + savedOrder.filter { it !in listOf("all", "hot") } +
            HOME_TABS.filter { it !in listOf("all", "hot") && it !in savedOrder }
    }
    val listState = rememberLazyListState()
    // V0.3.2 P1: refresh outcome as a transient Snackbar (3-5s auto-dismiss) instead of a
    // permanently-anchored banner; long-term per-source status lives in 设置 → 新闻源状态.
    val snackbarHost = remember { SnackbarHostState() }
    // V0.3.3: refresh completion is a ONE-SHOT event (SharedFlow replay=0). collect in
    // LaunchedEffect(Unit) so each refresh shows the Snackbar exactly once — returning to the
    // home screen never replays a stale "更新完成" (task book §17-§20).
    // V0.3.6: the summary is parked in state first, because the Snackbar text is built from
    // string/plural resources and those are @Composable — they cannot be resolved from inside
    // the effect coroutine.
    var pendingSummary by remember { mutableStateOf<RefreshSummary?>(null) }
    LaunchedEffect(Unit) {
        viewModel.refreshEvent.collect { summary -> pendingSummary = summary }
    }
    pendingSummary?.let { summary ->
        val message = refreshDoneMessage(summary)
        val actionLabel = if (summary.failCount > 0) stringResource(R.string.action_view) else null
        LaunchedEffect(summary) {
            val result = snackbarHost.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                duration = androidx.compose.material3.SnackbarDuration.Short,
            )
            pendingSummary = null
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) onOpenSettings()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    // V0.2.3: search & history entries
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search))
                    }
                    IconButton(onClick = onOpenHistory) {
                        Icon(Icons.Filled.History, contentDescription = stringResource(R.string.cd_history))
                    }
                    if (state.refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                    } else {
                        IconButton(onClick = { viewModel.refresh() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.cd_refresh))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ScrollableTabRow(
                selectedTabIndex = tabs.indexOf(state.category).coerceAtLeast(0),
                edgePadding = 12.dp,
            ) {
                for (tab in tabs) {
                    Tab(
                        selected = state.category == tab,
                        onClick = { viewModel.selectCategory(tab) },
                        text = { Text(categoryTabLabel(tab), style = MaterialTheme.typography.labelLarge) },
                    )
                }
            }

            // V0.3.5.1: mode/importance controls live OUTSIDE the article list so they stay
            // clickable no matter what the content area shows (empty results must never trap
            // the user). Same chips, same hierarchy as V0.3.5 — just always visible.
            if (state.category == "all") {
                val controls = homeControlPresentation(state.curatedMode, state.importantOnly)
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(
                        stringResource(R.string.home_mode_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilterChip(
                            selected = controls.curatedSelected,
                            onClick = { if (!state.curatedMode) viewModel.toggleCurated() },
                            label = { Text(stringResource(controls.curatedLabelRes)) },
                        )
                        androidx.compose.material3.FilterChip(
                            selected = !controls.curatedSelected,
                            onClick = { if (state.curatedMode) viewModel.toggleCurated() },
                            label = { Text(stringResource(controls.allNewsLabelRes)) },
                        )
                    }
                    if (controls.showsImportanceFilter) {
                        Text(
                            stringResource(R.string.home_filter_title),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        androidx.compose.material3.FilterChip(
                            selected = controls.importantSelected,
                            onClick = { viewModel.toggleImportant() },
                            label = { Text(stringResource(R.string.home_filter_important_only)) },
                        )
                    }
                }
            }

            when {
                state.category == "hot" -> {
                    HotListContent(hot, hotZhihu, onRetry = { viewModel.refresh() })
                }
                state.articles.isEmpty() -> {
                    HomeEmptyContent(
                        state = state,
                        onOpenSubs = onOpenSubs,
                        onRetry = { viewModel.refresh() },
                        onDisableImportant = { if (state.importantOnly) viewModel.toggleImportant() },
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // V0.3.0 P6 + V0.3.2 P2: same-event aggregation on the 全部 tab.
                        // V0.3.2: events are now strict (≥2 sources or same-source consecutive ≥3),
                        // and the home presence is a slim entry row instead of five big cards.
                        if (state.category == "all" && clusters.isNotEmpty()) {
                            item(key = "clusters_hdr") {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.home_clusters_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        pluralStringResource(
                                            R.plurals.event_count, clusters.size, clusters.size,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            items(clusters.take(3), key = { "cluster_${it.id}" }) { c ->
                                val srcCount = com.ljt.news.data.repo.JsonLists.decodeStrings(c.sourcesJson).size
                                Row(
                                    Modifier.fillMaxWidth().clickable { onOpenEvent(c.id) }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "▸ ${c.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        pluralStringResource(R.plurals.outlet_count, srcCount, srcCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        items(state.articles, key = { it.id }) { article ->
                            ArticleCard(article) { onOpenArticle(article.id) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * V0.3.6: category tabs are display-only labels resolved from the stable internal IDs
 * ("all"/"hot"/"ai"/…); the IDs themselves are never translated (任务书 §9).
 */
@Composable
private fun categoryTabLabel(id: String): String =
    stringResource(NewsRepository.categoryLabelRes(id))

/** Pure presentation contract: mode choices are exclusive; importance is an extra filter only. */
internal data class HomeControlPresentation(
    val curatedSelected: Boolean,
    val importantSelected: Boolean,
    val showsImportanceFilter: Boolean,
    @StringRes val curatedLabelRes: Int = R.string.home_mode_curated,
    @StringRes val allNewsLabelRes: Int = R.string.home_mode_all,
)

internal fun homeControlPresentation(curatedMode: Boolean, importantOnly: Boolean): HomeControlPresentation =
    HomeControlPresentation(
        curatedSelected = curatedMode,
        importantSelected = importantOnly,
        showsImportanceFilter = !curatedMode,
    )

/** V0.3.6: the one-shot refresh outcome, rendered from resources in composable scope. */
@Composable
private fun refreshDoneMessage(summary: RefreshSummary): String {
    val ok = pluralStringResource(R.plurals.source_count, summary.okCount, summary.okCount)
    val fail = if (summary.failCount == 0) {
        stringResource(R.string.home_refresh_all_ok)
    } else {
        pluralStringResource(R.plurals.failure_count, summary.failCount, summary.failCount)
    }
    return stringResource(R.string.home_refresh_ok, ok, fail)
}

/** V0.3.0 P3: unified hot page — weibo + zhihu sections, future sources plug in here. */
@Composable
private fun HotListContent(
    weibo: List<com.ljt.news.data.db.HotItemEntity>,
    zhihu: List<com.ljt.news.data.db.HotItemEntity>,
    onRetry: () -> Unit,
) {
    if (weibo.isEmpty() && zhihu.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.home_hot_empty_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.home_hot_empty_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.TextButton(onClick = onRetry) {
                Text(stringResource(R.string.action_refresh))
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (weibo.isNotEmpty()) {
            item(key = "hdr_weibo") {
                Text(
                    stringResource(R.string.home_hot_weibo_header, weibo.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            items(weibo, key = { "w_${it.id}" }) { item -> HotRow(item) }
        }
        if (zhihu.isNotEmpty()) {
            item(key = "hdr_zhihu") {
                Text(
                    stringResource(R.string.home_hot_zhihu_header, zhihu.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
            }
            items(zhihu, key = { "z_${it.id}" }) { item -> HotRow(item) }
        }
    }
}

@Composable
private fun HotRow(item: com.ljt.news.data.db.HotItemEntity) {
    val context = LocalContext.current
    ElevatedCard(Modifier.fillMaxWidth().clickable {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url))) }
    }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${item.rank}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = when (item.rank) {
                    1 -> MaterialTheme.colorScheme.error
                    2, 3 -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.width(28.dp),
            )
            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            item.heat?.let { heat ->
                Text(
                    formatHeat(heat),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * V0.3.6: 万 is a Chinese reading unit, so it lives in the resource — English keeps a plain
 * decimal above the same 10,000 threshold.
 */
@Composable
private fun formatHeat(v: Long): String =
    if (v >= 10_000) stringResource(R.string.home_heat_wan, "${v / 10_000}")
    else stringResource(R.string.home_heat_plain, "$v")

/** V0.3.2 P0: text-only homepage card — 来源 · 时间 · 分类 / title / AI importance / summary.
 *  Images stay in the reader only (removed here to fix layout drift and raise information density). */
@Composable
fun ArticleCard(article: ArticleListRow, onClick: () -> Unit) {
    ElevatedCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    article.feedName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    " · ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    preciseTime(article.publishedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    " · ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(NewsRepository.categoryLabelRes(article.category)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            // zh title primary when available; original as secondary line
            val titleZh = article.titleZh
            if (!titleZh.isNullOrBlank()) {
                Text(
                    titleZh,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (article.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (article.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    article.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontStyle = null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            } else {
                Text(
                    article.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (article.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = if (article.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            article.summaryText?.let { summary ->
                Spacer(Modifier.height(4.dp))
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                when (article.aiRating) {
                    2 -> Badge(containerColor = MaterialTheme.colorScheme.errorContainer) {
                        Text(stringResource(R.string.home_badge_important))
                    }
                    1 -> Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) { Text("⭐") }
                }
                article.aiReason?.takeIf { it.isNotBlank() && (article.aiRating ?: 0) > 0 }?.let { reason ->
                    Spacer(Modifier.width(6.dp))
                    Text(
                        reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * V0.3.6: preciseTime / relativeTime now live in com.ljt.news.ui.util.TimeText — they read
 * localized strings (刚刚 / 时间未知 / plurals) and must not be duplicated here.
 *
 * V0.3.1: always-on refresh feedback — 更新成功数量 / 失败源数量 / 最后更新时间.
 * V0.3.2 P1: replaced by a transient Snackbar in HomeScreen; this banner is retired.
 * Keep [RefreshSummary] in HomeViewModel (EmptyState still consumes it).
 */

/**
 * V0.3.5.1: which empty state the home content area should show. Pure and unit-testable —
 * the contract is: "去订阅" only for truly-missing subscriptions; importance-filtered empties
 * get their own message plus a one-tap way out; everything else never implies "no news".
 */
internal enum class HomeEmptyKind {
    REFRESHING,
    REFRESH_FAILED,
    NO_SUBSCRIPTION,
    IMPORTANT_FILTERED,
    FILTERED,
    NO_CONTENT,
}

internal fun homeEmptyKind(
    refreshing: Boolean,
    refreshSummary: RefreshSummary?,
    hasSubscriptions: Boolean,
    hasBaseArticles: Boolean,
    importantOnly: Boolean,
): HomeEmptyKind = when {
    refreshing -> HomeEmptyKind.REFRESHING
    refreshSummary != null && refreshSummary.okCount == 0 && refreshSummary.failCount > 0 -> HomeEmptyKind.REFRESH_FAILED
    !hasSubscriptions -> HomeEmptyKind.NO_SUBSCRIPTION
    hasBaseArticles && importantOnly -> HomeEmptyKind.IMPORTANT_FILTERED
    hasBaseArticles -> HomeEmptyKind.FILTERED
    else -> HomeEmptyKind.NO_CONTENT
}

@Composable
private fun HomeEmptyContent(
    state: HomeUiState,
    onOpenSubs: () -> Unit,
    onRetry: () -> Unit,
    onDisableImportant: () -> Unit,
) {
    val kind = homeEmptyKind(
        refreshing = state.refreshing,
        refreshSummary = state.refreshSummary,
        hasSubscriptions = state.hasSubscriptions,
        hasBaseArticles = state.hasBaseArticles,
        importantOnly = state.importantOnly,
    )
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (kind) {
            HomeEmptyKind.REFRESHING -> {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.home_empty_refreshing), style = MaterialTheme.typography.titleMedium)
            }
            HomeEmptyKind.REFRESH_FAILED -> {
                Text(stringResource(R.string.home_empty_refresh_failed_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                val failCount = state.refreshSummary?.failCount ?: 0
                Text(
                    stringResource(
                        R.string.home_empty_refresh_failed_body,
                        pluralStringResource(R.plurals.home_failed_source_count, failCount, failCount),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.action_retry))
                }
            }
            HomeEmptyKind.NO_SUBSCRIPTION -> {
                Text(stringResource(R.string.home_empty_no_news_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_empty_no_sub_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.TextButton(onClick = onOpenSubs) {
                    Text(stringResource(R.string.home_empty_no_sub_action))
                }
            }
            HomeEmptyKind.IMPORTANT_FILTERED -> {
                Text(stringResource(R.string.home_empty_important_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_empty_important_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.TextButton(onClick = onDisableImportant) {
                    Text(stringResource(R.string.home_empty_important_action))
                }
            }
            HomeEmptyKind.FILTERED -> {
                Text(stringResource(R.string.home_empty_filtered_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_empty_filtered_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HomeEmptyKind.NO_CONTENT -> {
                Text(stringResource(R.string.home_empty_no_news_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_empty_no_content_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.action_refresh))
                }
            }
        }
    }
}
