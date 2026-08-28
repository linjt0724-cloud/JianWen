package com.ljt.news.ui.subs

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.R
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.asString
import com.ljt.news.ui.common.resolve

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubsScreen(viewModel: SubsViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { viewModel.importOpml(it) } }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/xml"),
    ) { uri -> uri?.let { viewModel.exportOpml(it) } }

    var editing by remember { mutableStateOf<FeedEntity?>(null) }
    var adding by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.events.collect { snackbar.showSnackbar(it.resolve(context)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.subs_title)) },
                actions = {
                    IconButton(onClick = { adding = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_rss))
                    }
                    IconButton(onClick = {
                        importLauncher.launch(arrayOf("application/xml", "text/xml", "text/*", "application/octet-stream"))
                    }) {
                        Icon(Icons.Filled.FileUpload, contentDescription = stringResource(R.string.cd_import_opml))
                    }
                    IconButton(onClick = {
                        exportLauncher.launch("news-subscriptions.opml")
                    }) {
                        Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.cd_export_opml))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (state.feeds.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(60.dp))
                Text(stringResource(R.string.subs_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.subs_empty_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            // V0.2.3: categories are collapsible; default expanded
            var collapsed by remember { mutableStateOf(setOf<String>()) }
            val visible = state.filtered
            // Resolved outside the LazyColumn: the list content block is not a @Composable scope.
            val searchHeader = stringResource(R.string.subs_search_results)
            Column(Modifier.fillMaxSize().padding(padding)) {
                // V0.3.0 P2: source catalog filter tabs — filter IDs stay "all"/"enabled"
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.FilterChip(
                        selected = state.filter == "all",
                        onClick = { viewModel.setFilter("all") },
                        label = { Text(stringResource(R.string.subs_filter_all, state.feeds.count { !it.deprecated })) },
                    )
                    androidx.compose.material3.FilterChip(
                        selected = state.filter == "enabled",
                        onClick = { viewModel.setFilter("enabled") },
                        label = { Text(stringResource(R.string.subs_filter_enabled, state.feeds.count { it.enabled && !it.deprecated })) },
                    )
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // V0.3.6: the search-result group header is a display label only, never a
                    // persisted category value.
                    val grouped: Map<String, List<FeedEntity>> = if (state.query.isNotBlank()) {
                        mapOf(searchHeader to visible)
                    } else {
                        visible.groupBy { it.category }
                    }
                    for ((category, feeds) in grouped) {
                        val isCollapsed = category in collapsed && state.query.isBlank()
                        item(key = "header_$category") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { collapsed = if (isCollapsed) collapsed - category else collapsed + category }
                                    .padding(top = 8.dp, start = 4.dp, end = 4.dp),
                            ) {
                                Text(
                                    if (isCollapsed) "▸" else "▾",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    categoryHeaderLabel(category, searchHeader),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    stringResource(
                                        R.string.subs_group_summary,
                                        pluralStringResource(R.plurals.source_count, feeds.size, feeds.size),
                                        pluralStringResource(R.plurals.source_enabled_count, feeds.count { it.enabled }, feeds.count { it.enabled }),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!isCollapsed) {
                            items(feeds, key = { it.id }) { feed ->
                                FeedRow(
                                    feed = feed,
                                    onToggle = { viewModel.setEnabled(feed, it) },
                                    onClick = { editing = feed },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        AddFeedDialog(
            viewModel = viewModel,
            onDismiss = { adding = false },
        )
    }
    editing?.let { feed ->
        EditFeedDialog(
            feed = feed,
            isBuiltin = feed.builtin,
            onSave = { name, category, notifyMode, hidden -> viewModel.update(feed, name, category, notifyMode, hidden); editing = null },
            onDelete = { viewModel.delete(feed); editing = null },
            onDismiss = { editing = null },
        )
    }
}

/**
 * Group headers are either a real category ID (displayed through its label) or the
 * search-results label. IDs are never rewritten (任务书 §9).
 */
@Composable
private fun categoryHeaderLabel(category: String, searchHeader: String): String =
    if (category in NewsRepository.CATEGORIES) stringResource(NewsRepository.categoryLabelRes(category))
    else if (category == searchHeader) searchHeader
    else stringResource(NewsRepository.categoryLabelRes(category))

@Composable
private fun FeedRow(feed: FeedEntity, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        feed.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    // V0.3.0 P2: builtin vs user-added distinction
                    Text(
                        stringResource(if (feed.builtin) R.string.subs_badge_builtin else R.string.subs_badge_custom),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (feed.builtin) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .border(
                                0.5.dp,
                                if (feed.builtin) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                RoundedCornerShape(4.dp),
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                // V0.3.0 P2: three-state health — the persisted feed fields are unchanged.
                val threeDaysMs = 3L * 24 * 60 * 60 * 1000
                val neverFetched = feed.lastFetchAt == null || feed.lastFetchAt == 0L
                val stale = !neverFetched && (feed.lastFetchAt ?: 0L) < System.currentTimeMillis() - threeDaysMs
                val statusText = when {
                    feed.failCount >= 3 -> stringResource(R.string.subs_status_unavailable_warn)
                    feed.lastStatusOk == false -> stringResource(R.string.subs_status_unavailable)
                    stale -> stringResource(R.string.subs_status_stale)
                    neverFetched && feed.enabled -> stringResource(R.string.subs_status_pending_first)
                    else -> stringResource(R.string.subs_status_ok)
                }
                val statusColor = when {
                    feed.failCount >= 1 && feed.lastStatusOk == false -> MaterialTheme.colorScheme.error
                    stale -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        buildString {
                            append(statusText)
                            append(" · ").append(stringResource(NewsRepository.categoryLabelRes(feed.category)))
                            if (feed.language.isNotBlank()) append(" · ").append(feed.language.uppercase())
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (feed.notifyMode != 2) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(if (feed.notifyMode == 1) R.string.subs_notify_badge_important else R.string.subs_notify_badge_all),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = feed.enabled, onCheckedChange = onToggle)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddFeedDialog(viewModel: SubsViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsState()
    var url by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("tech") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subs_add_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.subs_add_url_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                CategoryPicker(selected = category, onSelect = { category = it })
                Spacer(Modifier.height(8.dp))
                ButtonRow(
                    previewing = state.probing,
                    previewText = state.previewText?.asString(),
                    errorText = state.addError?.asString(),
                    onPreview = { viewModel.probe(url) },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank() && !state.probing,
                onClick = {
                    viewModel.addFeed(url, category) { ok -> if (ok) onDismiss() }
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ButtonRow(previewing: Boolean, previewText: String?, errorText: String?, onPreview: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onPreview, enabled = !previewing) { Text(stringResource(R.string.subs_add_preview)) }
        if (previewing) {
            CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
        } else {
            Text(
                previewText ?: errorText ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = stringResource(NewsRepository.categoryLabelRes(selected)),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.subs_category_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (c in NewsRepository.CATEGORIES) {
                DropdownMenuItem(
                    text = { Text(stringResource(NewsRepository.categoryLabelRes(c))) },
                    onClick = { onSelect(c); expanded = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditFeedDialog(
    feed: FeedEntity,
    isBuiltin: Boolean,
    onSave: (String, String, Int, Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(feed.name) }
    var category by remember { mutableStateOf(feed.category) }
    var notifyMode by remember { mutableStateOf(feed.notifyMode) }
    var hidden by remember { mutableStateOf(feed.hidden) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subs_edit_title)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.subs_field_name)) })
                Spacer(Modifier.height(8.dp))
                CategoryPicker(selected = category, onSelect = { category = it })
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.subs_notify_mode_title), style = MaterialTheme.typography.labelMedium)
                // Persisted notifyMode stays 0/1/2 — only the labels are localized.
                listOf(
                    0 to R.string.subs_notify_mode_all,
                    1 to R.string.subs_notify_mode_important,
                    2 to R.string.subs_notify_mode_silent,
                ).forEach { (mode, labelRes) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(
                            selected = notifyMode == mode,
                            onClick = { notifyMode = mode },
                        )
                        Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                // V0.3.0 P7: hide source from home feed without unsubscribing
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.subs_hide_from_home), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = hidden, onCheckedChange = { hidden = it })
                }
                Text(
                    stringResource(R.string.subs_feed_url, feed.feedUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, category, notifyMode, hidden) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = {
            Row {
                if (!isBuiltin) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
