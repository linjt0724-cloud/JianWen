package com.ljt.news.ui.brief

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.ai.AiError
import com.ljt.news.data.db.DailyBriefEntity
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.asString
import com.ljt.news.ui.common.resolve
import com.ljt.news.ui.common.uiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BriefUiState(
    val generating: Boolean = false,
    /** V0.3.6: resolved by the Composable layer, never raw text. */
    val error: UiMessage? = null,
)

class BriefViewModel : ViewModel() {

    private val _state = MutableStateFlow(BriefUiState())
    val state: StateFlow<BriefUiState> = _state

    private val _events = MutableSharedFlow<UiMessage>()
    val events: SharedFlow<UiMessage> = _events

    val latest: StateFlow<DailyBriefEntity?> = NewsGraph.briefDao.observeLatestByType("daily")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** V0.2: weekly brief */
    val latestWeekly: StateFlow<DailyBriefEntity?> = NewsGraph.briefDao.observeLatestByType("weekly")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** V0.3.2 P6: append-only archive of every generated brief. */
    val history: StateFlow<List<com.ljt.news.data.db.BriefHistoryEntity>> =
        NewsGraph.briefHistoryDao.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Manual generation is the reliable path (spec §43); AI failure falls back to rules. */
    fun generate() {
        if (_state.value.generating) return
        viewModelScope.launch {
            _state.value = _state.value.copy(generating = true, error = null)
            try {
                val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val cal = java.util.Calendar.getInstance()
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                val articles = NewsGraph.articleDao.inTimeRange(cal.timeInMillis, System.currentTimeMillis())
                // V0.3.1 fix: `stateIn(...).value` on a fresh StateFlow returned the initial
                // empty list before Room ever emitted — event clusters & followed topics were
                // silently missing from the AI prompt. first() awaits the real first emission.
                val clusters = NewsGraph.eventClusterDao.observeAll().first()
                val topics = NewsGraph.topicDao.observeAll().first()
                    .filter { it.enabled }.map { it.name }

                val result: Result<String> = NewsGraph.aiRepository()?.dailyBrief(articles, clusters, topics)
                    ?: Result.failure(Exception(AiError.MARKER_NOT_CONFIGURED))

                val content = result.getOrElse {
                    // V0.3.0 P8: AI 失败不阻断 — 规则兜底简报
                    com.ljt.news.domain.BriefFallback.daily(articles, clusters, NewsGraph.aiOutputLanguage())
                }
                NewsGraph.briefDao.upsert(
                    DailyBriefEntity(date = todayKey, content = content,
                        createdAt = System.currentTimeMillis(), briefType = "daily"),
                )
                // V0.3.2 P6: archive to history (append-only, keeps source article ids)
                NewsGraph.briefHistoryDao.insert(
                    com.ljt.news.data.db.BriefHistoryEntity(
                        briefType = "daily",
                        content = content,
                        createdAt = System.currentTimeMillis(),
                        articleIdsJson = com.ljt.news.data.repo.JsonLists.encodeLongs(articles.map { it.id }),
                    ),
                )
                if (result.isFailure) {
                    _events.emit(uiText(R.string.brief_msg_ai_fallback))
                }
                _state.value = _state.value.copy(generating = false)
            } catch (e: Exception) {
                _state.value = _state.value.copy(generating = false, error = uiText(AiError.from(e).messageRes))
            }
        }
    }

    /** V0.2: 7-day brief — re-analyzes the past week, not a merge of dailies (spec §37). */
    fun generateWeekly() {
        if (_state.value.generating) return
        viewModelScope.launch {
            _state.value = _state.value.copy(generating = true, error = null)
            try {
                val weekAgo = System.currentTimeMillis() - 7L * 24 * 3_600_000
                val articles = NewsGraph.articleDao.inTimeRange(weekAgo, System.currentTimeMillis(), limit = 400)
                val cats = com.ljt.news.data.repo.NewsRepository.CATEGORIES
                // V0.3.1: same fix as daily — await the real first emission instead of an
                // eagerly-created empty StateFlow value.
                val topics = NewsGraph.topicDao.observeAll().first()
                    .filter { it.enabled }.map { it.name }
                val result: Result<String> = NewsGraph.aiRepository()?.weeklyBrief(articles, cats, topics)
                    ?: Result.failure(Exception(AiError.MARKER_NOT_CONFIGURED))
                val content = result.getOrElse {
                    com.ljt.news.domain.BriefFallback.daily(articles, NewsGraph.eventClusterDao.observeAll().first(), NewsGraph.aiOutputLanguage())
                }
                val weekKey = SimpleDateFormat("yyyy-'W'ww", Locale.US).format(Date())
                NewsGraph.briefDao.upsert(
                    DailyBriefEntity(date = weekKey, content = content,
                        createdAt = System.currentTimeMillis(), briefType = "weekly"),
                )
                // V0.3.2 P6: archive to history (append-only)
                NewsGraph.briefHistoryDao.insert(
                    com.ljt.news.data.db.BriefHistoryEntity(
                        briefType = "weekly",
                        content = content,
                        createdAt = System.currentTimeMillis(),
                        articleIdsJson = com.ljt.news.data.repo.JsonLists.encodeLongs(articles.map { it.id }),
                    ),
                )
                if (result.isFailure) {
                    _events.emit(uiText(R.string.brief_msg_ai_fallback))
                }
                _state.value = _state.value.copy(generating = false)
            } catch (e: Exception) {
                _state.value = _state.value.copy(generating = false, error = uiText(AiError.from(e).messageRes))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefScreen(
    onOpenHistory: () -> Unit = {},
    viewModel: BriefViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latest by viewModel.latest.collectAsStateWithLifecycle()
    val latestWeekly by viewModel.latestWeekly.collectAsStateWithLifecycle()
    var showWeekly by androidx.compose.runtime.remember { mutableStateOf(false) }
    // V0.3.1 fix: SnackbarHostState must survive recomposition, and the ViewModel's
    // events (e.g. "AI 简报失败，已生成规则简报") must actually be collected.
    val snackbarHost = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    var sharingImage by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHost.showSnackbar(it.resolve(context)) }
    }
    val currentBrief = if (showWeekly) latestWeekly else latest

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (showWeekly) stringResource(R.string.brief_title_weekly) else stringResource(R.string.brief_title_daily)) },
                actions = {
                    // V0.3.2 P6: brief history entry
                    androidx.compose.material3.IconButton(onClick = onOpenHistory) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Filled.History,
                            contentDescription = stringResource(R.string.cd_brief_history),
                        )
                    }
                    // V0.2.3: export/share brief as plain text via system share sheet
                    if (currentBrief != null && !state.generating) {
                        // V0.3.6: resolved in the Composable scope — onClick is not one.
                        val shareBody = stringResource(
                            R.string.brief_share_body,
                            stringResource(R.string.app_name),
                            if (showWeekly) stringResource(R.string.brief_period_weekly) else stringResource(R.string.brief_period_daily),
                            currentBrief.date,
                            currentBrief.content,
                        )
                        val shareTitle = stringResource(R.string.brief_share_title)
                        val shareImageAction = stringResource(R.string.brief_share_image_action)
                        val shareImageFailed = stringResource(R.string.brief_share_image_failed)
                        val shareFooter = stringResource(R.string.brief_share_image_footer)
                        val appName = stringResource(R.string.app_name)
                        val cardTitle = if (showWeekly) stringResource(R.string.brief_title_weekly) else stringResource(R.string.brief_title_daily)
                        androidx.compose.material3.IconButton(
                            enabled = !sharingImage,
                            onClick = {
                                if (sharingImage) return@IconButton
                                sharingImage = true
                                val data = BriefShareCardFormatter.build(
                                    appName = appName,
                                    title = cardTitle,
                                    dateLabel = currentBrief.date,
                                    rawMarkdown = currentBrief.content,
                                    footer = shareFooter,
                                )
                                scope.launch {
                                    try {
                                        val file = BriefShareImageRenderer.renderToCacheFile(context, data, darkTheme)
                                        BriefShareImageRenderer.shareImageFile(context, file, shareTitle)
                                    } catch (_: Exception) {
                                        snackbarHost.showSnackbar(shareImageFailed)
                                    } finally {
                                        sharingImage = false
                                    }
                                }
                            },
                        ) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.Image,
                                contentDescription = shareImageAction,
                            )
                        }
                        androidx.compose.material3.IconButton(onClick = {
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    android.content.Intent.EXTRA_TEXT,
                                    shareBody,
                                )
                            }
                            runCatching {
                                context.startActivity(
                                    android.content.Intent.createChooser(send, shareTitle),
                                )
                            }
                        }) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.Share,
                                contentDescription = stringResource(R.string.cd_export_share),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !showWeekly,
                    onClick = { showWeekly = false },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(R.string.brief_tab_today)) }
                SegmentedButton(
                    selected = showWeekly,
                    onClick = { showWeekly = true },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(R.string.brief_tab_week)) }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { if (showWeekly) viewModel.generateWeekly() else viewModel.generate() },
                enabled = !state.generating,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.generating) {
                    CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                } else {
                    val hasCurrent = if (showWeekly) latestWeekly != null else latest != null
                    Text(
                        when {
                            showWeekly -> if (hasCurrent) stringResource(R.string.brief_regenerate_weekly) else stringResource(R.string.brief_generate_weekly)
                            else -> if (hasCurrent) stringResource(R.string.brief_regenerate_daily) else stringResource(R.string.brief_generate_daily)
                        },
                    )
                }
            }
            state.error?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            if (currentBrief == null && !state.generating && state.error == null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (showWeekly) stringResource(R.string.brief_empty_title_weekly) else stringResource(R.string.brief_empty_title_daily),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (showWeekly)
                                stringResource(R.string.brief_empty_hint_weekly)
                            else
                                stringResource(R.string.brief_empty_hint_daily),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            currentBrief?.let { brief ->
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.brief_generated_at, brief.date),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth()) {
                    // V0.2.3: proper Markdown rendering (headings/lists/bold/breaks)
                    com.ljt.news.ui.common.MarkdownText(
                        markdown = brief.content,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** V0.3.2 P6: brief history list — every generated daily/weekly brief, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefHistoryScreen(
    onOpenItem: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: BriefViewModel = viewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.brief_history_title)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (history.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(80.dp))
                Text(stringResource(R.string.brief_history_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.brief_history_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(history, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth().clickable { onOpenItem(item.id) }) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (item.briefType == "weekly") stringResource(R.string.brief_title_weekly) else stringResource(R.string.brief_title_daily),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    fmt.format(java.util.Date(item.createdAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                item.content.replace('\n', ' ').take(80),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** V0.3.2 P6: one archived brief, rendered as markdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefHistoryDetailScreen(
    historyId: Long,
    onBack: () -> Unit,
) {
    val itemFlow = remember(historyId) { NewsGraph.briefHistoryDao.observeById(historyId) }
    val item by itemFlow.collectAsStateWithLifecycle(initialValue = null)
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (item?.briefType == "weekly") stringResource(R.string.brief_title_weekly) else stringResource(R.string.brief_title_daily)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
        ) {
            item?.let { brief ->
                Text(
                    stringResource(R.string.brief_generated_on, fmt.format(java.util.Date(brief.createdAt))),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth()) {
                    com.ljt.news.ui.common.MarkdownText(
                        markdown = brief.content,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } ?: Text(stringResource(R.string.brief_history_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
