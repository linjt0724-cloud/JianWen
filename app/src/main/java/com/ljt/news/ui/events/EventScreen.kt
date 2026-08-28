package com.ljt.news.ui.events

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.ai.AiError
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.EventClusterEntity
import com.ljt.news.data.repo.JsonLists
import com.ljt.news.ui.common.MarkdownText
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.asString
import com.ljt.news.ui.common.resolve
import com.ljt.news.ui.common.uiText
import com.ljt.news.ui.home.ArticleCard
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * V0.3.0 P6: event detail — one story, many sources (task book §55-57).
 * AI review is user-triggered, only over fetched articles, never inventing facts.
 */
class EventViewModel(private val eventId: Long) : ViewModel() {

    private val cluster: StateFlow<EventClusterEntity?> = NewsGraph.eventClusterDao.observeById(eventId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val loadedArticles = MutableStateFlow<List<ArticleEntity>>(emptyList())

    private val reviewText = MutableStateFlow<String?>(null)
    private val reviewing = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            cluster.collect { c ->
                if (c != null) {
                    val ids = JsonLists.decodeLongs(c.articleIdsJson)
                    loadedArticles.value = NewsGraph.articleDao.getByIds(ids)
                        .sortedByDescending { it.publishedAt }
                }
            }
        }
    }

    val state: StateFlow<Triple<EventClusterEntity?, List<ArticleEntity>, String?>> = combine(
        cluster, loadedArticles, reviewText,
    ) { c, arts, rev -> Triple(c, arts, rev) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Triple(null, emptyList(), null))

    val reviewingState: StateFlow<Boolean> = reviewing

    fun generateReview() {
        val arts = loadedArticles.value
        if (arts.isEmpty() || reviewing.value) return
        viewModelScope.launch {
            reviewing.value = true
            val repo = NewsGraph.aiRepository()
            val result = if (repo == null) {
                // V0.3.6: marker only — the UI resolves it to a localized message.
                Result.failure(Exception(com.ljt.news.data.ai.AiError.MARKER_NOT_CONFIGURED))
            } else {
                repo.summarizeEvent(arts)
            }
            result.fold(
                onSuccess = { reviewText.value = it },
                onFailure = { reviewText.value = null },
            )
            reviewing.value = false
            if (result.isFailure) {
                errorEvents.emit(
                    result.exceptionOrNull()?.let { uiText(AiError.from(it).messageRes) }
                        ?: uiText(R.string.error_generic),
                )
            }
        }
    }

    private val errorEvents = MutableSharedFlow<UiMessage>()
    val errors: kotlinx.coroutines.flow.SharedFlow<UiMessage> = errorEvents
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventScreen(
    eventId: Long,
    onOpenArticle: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: EventViewModel = viewModel(
        key = "event_$eventId",
        initializer = { EventViewModel(eventId) },
    ),
) {
    val triple = viewModel.state.collectAsState().value
    val cluster = triple.first
    val articles = triple.second
    val review = triple.third
    val reviewing by viewModel.reviewingState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { viewModel.errors.collect { snackbar.showSnackbar(it.resolve(context)) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.event_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val c = cluster
        if (c == null) {
            Text(stringResource(R.string.event_missing), Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        val sources = JsonLists.decodeStrings(c.sourcesJson)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(
                                R.string.event_source_stats,
                                pluralStringResource(R.plurals.outlet_count, sources.size, sources.size),
                                pluralStringResource(R.plurals.article_count, articles.size, articles.size),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.event_sources_label, sources.joinToString(", ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            item {
                AssistChip(
                    onClick = { viewModel.generateReview() },
                    label = { Text(if (reviewing) stringResource(R.string.event_review_generating) else stringResource(R.string.event_review_action)) },
                    leadingIcon = {
                        if (reviewing) CircularProgressIndicator(Modifier.height(14.dp).width(14.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.height(16.dp))
                    },
                )
            }
            review?.let { r ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                stringResource(R.string.event_review_section_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            MarkdownText(markdown = r)
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.event_related_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(articles, key = { it.id }) { article ->
                ArticleCard(com.ljt.news.data.db.ArticleListRow.from(article)) { onOpenArticle(article.id) }
            }
        }
    }
}
