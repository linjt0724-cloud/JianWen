package com.ljt.news.ui.topics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.db.TopicEntity
import com.ljt.news.domain.TopicMatcher
import com.ljt.news.ui.home.ArticleCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * V0.3.0 P5 + V0.3.2 P5 redesign: 关注主题 — user-defined virtual feeds from local keyword matching.
 * No extra internet crawling: the topic feed is filtered from already-fetched news.
 * V0.3.2: matching fields = title / titleZh / summary / contentHtml (never category or feedName);
 * optional exclude words veto; UI is a one-level list with a drill-in detail page.
 */
class TopicsViewModel : ViewModel() {

    val topics: StateFlow<List<TopicEntity>> = NewsGraph.topicDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val selectedTopicId = MutableStateFlow<Long?>(null)

    /** Topic detail page state: the topic itself. */
    val selectedTopic: StateFlow<TopicEntity?> = combine(topics, selectedTopicId) { ts, id ->
        ts.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * V0.3.2 P5: detail feed loads FULL rows (up to 1000, topics page only) so the matcher
     * can read contentHtml. Bounded and off the home list path — the home list stays light.
     */
    val feed: StateFlow<List<ArticleEntity>> = combine(
        selectedTopic,
        NewsGraph.articleDao.observePage(
            category = "all",
            includeRead = true,
            limit = 1_000,
            offset = 0,
        ),
    ) { topic, articles ->
        if (topic == null || !topic.enabled) emptyList()
        else {
            val kws = TopicMatcher.parseKeywords(topic.keywords)
            val excludes = TopicMatcher.parseKeywords(topic.excludeKeywords)
            val sourceIds = TopicMatcher.parseSourceIds(topic.sourceIds)
            articles.filter { TopicMatcher.matches(it, kws, excludes, sourceIds) }.take(100)
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Source selector uses stable ids, while UI always renders the current display name. */
    val feeds: StateFlow<List<FeedEntity>> = NewsGraph.feedDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val feedNames: StateFlow<Map<String, String>> = feeds.map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun select(id: Long) {
        selectedTopicId.value = id
    }

    fun upsert(name: String, keywords: String, excludeKeywords: String = "", sourceIds: String = "") {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            val existing = topics.value.firstOrNull { it.name == trimmedName }
            NewsGraph.topicDao.upsert(
                TopicEntity(
                    id = existing?.id ?: 0,
                    name = trimmedName,
                    keywords = TopicMatcher.parseKeywords(keywords).joinToString(", "),
                    excludeKeywords = TopicMatcher.parseKeywords(excludeKeywords).joinToString(", "),
                    sourceIds = TopicMatcher.parseSourceIds(sourceIds).joinToString(","),
                    enabled = existing?.enabled ?: true,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                ),
            )
        }
    }

    fun setEnabled(topic: TopicEntity, on: Boolean) {
        viewModelScope.launch { NewsGraph.topicDao.setEnabled(topic.id, on) }
    }

    fun delete(topic: TopicEntity) {
        viewModelScope.launch {
            NewsGraph.topicDao.delete(topic.id)
            if (selectedTopicId.value == topic.id) selectedTopicId.value = null
        }
    }
}

/** V0.3.2 P5: one-level topic list — 我的关注. Tap a topic to drill into its feed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicsScreen(
    onOpenTopic: (Long) -> Unit,
    onOpenArticle: (Long) -> Unit,
    viewModel: TopicsViewModel = viewModel(),
) {
    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val feedNames by viewModel.feedNames.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TopicEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.topics_title)) },
                actions = {
                    IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_new_topic)) }
                },
            )
        },
    ) { padding ->
        if (topics.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(80.dp))
                Text(stringResource(R.string.topics_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.topics_empty_hint),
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
                items(topics, key = { it.id }) { topic ->
                    Card(Modifier.fillMaxWidth().clickable { onOpenTopic(topic.id) }) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    topic.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = topic.enabled,
                                    onCheckedChange = { viewModel.setEnabled(topic, it) },
                                )
                            }
                            Text(
                                stringResource(R.string.topics_keywords_label, topic.keywords),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (topic.excludeKeywords.isNotBlank()) {
                                Text(
                                    stringResource(R.string.topics_exclude_label, topic.excludeKeywords),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val sourceNames = remember(topic.sourceIds, feedNames) {
                                TopicMatcher.parseSourceIds(topic.sourceIds)
                                    .mapNotNull { feedNames[it] }.filter { it.isNotBlank() }
                            }
                            if (sourceNames.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.topics_sources_label, sourceNames.joinToString(", ")),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row {
                                TextButton(onClick = { editing = topic }) { Text(stringResource(R.string.action_edit), style = MaterialTheme.typography.labelSmall) }
                                TextButton(onClick = { viewModel.delete(topic) }) {
                                    Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding || editing != null) {
        TopicDialog(
            initial = editing,
            feeds = feeds,
            onSave = { name, keywords, excludes, sources ->
                viewModel.upsert(name, keywords, excludes, sources)
                adding = false; editing = null
            },
            onDismiss = { adding = false; editing = null },
        )
    }
}

/** V0.3.2 P5: drill-in detail page — one topic's related news list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicDetailScreen(
    topicId: Long,
    onBack: () -> Unit,
    onOpenArticle: (Long) -> Unit,
    viewModel: TopicsViewModel = viewModel(),
) {
    androidx.compose.runtime.LaunchedEffect(topicId) { viewModel.select(topicId) }
    val topic by viewModel.selectedTopic.collectAsStateWithLifecycle()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val feedNames by viewModel.feedNames.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(topic?.name ?: stringResource(R.string.topic_detail_default_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
    ) { padding ->
        when {
            topic == null -> Unit
            !topic!!.enabled -> {
                Column(Modifier.fillMaxSize().padding(padding).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(80.dp))
                    Text(stringResource(R.string.topic_disabled), style = MaterialTheme.typography.titleMedium)
                }
            }
            feed.isEmpty() -> {
                Column(Modifier.fillMaxSize().padding(padding).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(80.dp))
                    Text(stringResource(R.string.topic_no_match_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.topic_no_match_keywords, topic!!.keywords),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.topic_no_match_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "hdr", contentType = "topic_header") {
                        Column(Modifier.padding(horizontal = 2.dp, vertical = 2.dp)) {
                            if (topic!!.keywords.isNotBlank()) Text(
                                stringResource(R.string.topics_keywords_label, topic!!.keywords), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val sourceNames = remember(topic!!.sourceIds, feedNames) {
                                TopicMatcher.parseSourceIds(topic!!.sourceIds).mapNotNull { feedNames[it] }
                            }
                            if (sourceNames.isNotEmpty()) Text(
                                stringResource(R.string.topics_sources_label, sourceNames.joinToString(", ")), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (topic!!.excludeKeywords.isNotBlank()) {
                                Text(
                                    stringResource(R.string.topics_exclude_label, topic!!.excludeKeywords),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(feed, key = { it.id }, contentType = { "article" }) { article ->
                        val row = remember(article) { com.ljt.news.data.db.ArticleListRow.from(article) }
                        ArticleCard(row) { onOpenArticle(article.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicDialog(
    initial: TopicEntity?,
    feeds: List<FeedEntity>,
    onSave: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var keywords by remember { mutableStateOf(initial?.keywords ?: "") }
    var excludes by remember { mutableStateOf(initial?.excludeKeywords ?: "") }
    var selectedSources by remember { mutableStateOf(TopicMatcher.parseSourceIds(initial?.sourceIds ?: "").toSet()) }
    var sourceQuery by remember { mutableStateOf("") }
    val filteredFeeds = remember(feeds, sourceQuery) {
        if (sourceQuery.isBlank()) feeds else feeds.filter {
            it.name.contains(sourceQuery, ignoreCase = true) || it.id.contains(sourceQuery, ignoreCase = true)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) stringResource(R.string.topic_dialog_new_title)
                else stringResource(R.string.topic_dialog_edit_title),
            )
        },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.topic_field_name)) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text(stringResource(R.string.topic_field_keywords)) },
                    minLines = 2,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = excludes,
                    onValueChange = { excludes = it },
                    label = { Text(stringResource(R.string.topic_field_excludes)) },
                    minLines = 1,
                )
                Text(
                    stringResource(R.string.topic_match_scope),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.topic_sources_section), style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = sourceQuery, onValueChange = { sourceQuery = it },
                    label = { Text(stringResource(R.string.topic_search_sources)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                    items(filteredFeeds, key = { it.id }) { feed ->
                        val checked = feed.id in selectedSources
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedSources = if (checked) selectedSources - feed.id else selectedSources + feed.id
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on -> selectedSources = if (on) selectedSources + feed.id else selectedSources - feed.id },
                            )
                            Text("${feed.name} · ${feed.id}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (keywords.isNotBlank() || selectedSources.isNotEmpty()),
                onClick = { onSave(name, keywords, excludes, selectedSources.joinToString(",")) },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
