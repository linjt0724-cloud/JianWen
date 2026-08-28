package com.ljt.news.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.feeds.BuiltinFeeds
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.work.RefreshWorker
import kotlinx.coroutines.launch

private val ONBOARD_CATEGORIES = listOf("ai", "tech", "world", "finance", "energy", "sports", "zh")

class OnboardingViewModel : ViewModel() {

    fun builtin(): List<com.ljt.news.data.feeds.BuiltinFeed> =
        NewsGraph.appContext?.let { ctx ->
            ctx.assets.open("builtin_feeds.json").bufferedReader().use { BuiltinFeeds.loadCatalog(it.readText()).feeds }
        } ?: emptyList()

    /** Persist selected feeds and finish onboarding.
     *  V0.3.0 semantics: ALL builtin sources enter Room (catalog); the user's selection
     *  only toggles `enabled`. Un-ticked sources exist but stay disabled (task book §6). */
    fun finish(selectedIds: Set<String>, all: List<com.ljt.news.data.feeds.BuiltinFeed>, onDone: () -> Unit) {
        viewModelScope.launch {
            val ctx = NewsGraph.appContext
            if (ctx != null) {
                runCatching {
                    val text = ctx.assets.open("builtin_feeds.json").bufferedReader().use { it.readText() }
                    NewsGraph.newsRepository.reconcileBuiltinCatalog(text)
                }
            }
            all.forEach { feed ->
                NewsGraph.feedDao.setEnabled(feed.id, feed.id in selectedIds)
            }
            NewsGraph.settingsRepository.setOnboarded(true)
            RefreshWorker.schedule(NewsGraph.appContext!!, 60)
            // first refresh right away so the home screen has content
            runCatching { NewsGraph.newsRepository.refreshEnabled() }
            onDone()
        }
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = viewModel()) {
    val all = remember { viewModel.builtin() }
    var categories by remember { mutableStateOf(setOf("ai", "tech", "energy")) }

    val recommended = all.filter { it.category in categories && it.recommended }
    var selected by remember(categories) {
        mutableStateOf(recommended.filter { it.defaultEnabled }.map { it.id }.toSet())
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.onboarding_welcome, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.onboarding_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)

        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.onboarding_pick_title), style = MaterialTheme.typography.titleMedium)
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (cat in ONBOARD_CATEGORIES) {
                androidx.compose.material3.FilterChip(
                    selected = cat in categories,
                    onClick = {
                        categories = if (cat in categories) categories - cat else categories + cat
                    },
                    label = { Text(stringResource(NewsRepository.categoryLabelRes(cat))) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.onboarding_recommended, selected.size),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { selected = recommended.map { it.id }.toSet() }) {
                Text(stringResource(R.string.action_select_all))
            }
            TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.action_clear)) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(recommended, key = { it.id }) { feed ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = feed.id in selected, onCheckedChange = { on ->
                        selected = if (on) selected + feed.id else selected - feed.id
                    })
                    Column {
                        Text(feed.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${stringResource(NewsRepository.categoryLabelRes(feed.category))} · ${feed.language.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Button(
            onClick = { viewModel.finish(selected, all, onDone) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).navigationBarsPadding(),
        ) {
            Text(stringResource(R.string.onboarding_finish))
        }
    }
}
