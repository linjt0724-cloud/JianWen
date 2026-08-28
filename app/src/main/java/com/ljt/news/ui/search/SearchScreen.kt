package com.ljt.news.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.ui.home.ArticleCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * V0.3.0 P4: local full-text search over Room FTS4 index
 * (original title / translated title / source / summary / body content).
 * V0.3.1: results use the light projection, and empty FTS hits fall back to LIKE so
 * Chinese substring queries ("芯片" inside a longer title) still match.
 * Purely local — no server involved.
 */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
class SearchViewModel : ViewModel() {
    val query = MutableStateFlow("")

    val results: StateFlow<List<ArticleListRow>> = query
        .debounce(200)
        .flatMapLatest { q ->
            if (q.isBlank()) flowOf(emptyList())
            else {
                val match = com.ljt.news.domain.Fts.matchQuery(q)
                if (match.isEmpty()) flowOf(emptyList())
                else NewsGraph.articleDao.ftsSearchList(match).flatMapLatest { rows ->
                    // V0.3.1: FTS4 unicode61 can't split contiguous Chinese text; when the
                    // FTS pass finds nothing, fall back to LIKE so substrings still hit.
                    if (rows.isNotEmpty()) flowOf(rows)
                    else NewsGraph.articleDao.searchList(q)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(q: String) {
        query.value = q
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpenArticle: (Long) -> Unit, onBack: () -> Unit, viewModel: SearchViewModel = viewModel()) {
    val q by viewModel.query.collectAsState()
    val results by viewModel.results.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_search)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = q,
                onValueChange = viewModel::setQuery,
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            when {
                q.isBlank() -> SearchHint(stringResource(R.string.search_hint_empty_query))
                results.isEmpty() -> SearchHint(stringResource(R.string.search_hint_no_result))
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(results.size) { index ->
                        val article = results[index]
                        ArticleCard(article) { onOpenArticle(article.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHint(text: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(60.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
