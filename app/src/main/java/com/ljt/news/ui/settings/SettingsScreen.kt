package com.ljt.news.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ljt.news.R
import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.data.i18n.UiLabels.labelRes
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.data.repo.StorageManager
import com.ljt.news.ui.common.asString
import com.ljt.news.ui.common.resolve
import com.ljt.news.data.update.StableUpdate
import com.ljt.news.data.update.StableUpdateClient
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel = viewModel()) {
    val s by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    // V0.3.6: switching the UI language re-creates the Activity so `attachBaseContext`
    // re-applies the new locale. The ViewModel emits only AFTER the preference is persisted.
    val activity = context as? Activity

    LaunchedEffect(Unit) { viewModel.events.collect { snackbar.showSnackbar(it.resolve(context)) } }
    LaunchedEffect(Unit) { viewModel.languageChanged.collect { activity?.recreate() } }

    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = SettingsGroup.entries.firstOrNull { it.name == selectedName }
    BackHandler(enabled = selected != null) { selectedName = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(selected?.title ?: R.string.nav_settings)) },
                navigationIcon = {
                    if (selected != null) {
                        IconButton(onClick = { selectedName = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        key(selectedName) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                when (selected) {
                    null -> SettingsGroups { selectedName = it.name }
                    SettingsGroup.Reading -> {
                        // V0.3.6: app UI language — Follow system / 简体中文 / English.
                        SectionTitle(stringResource(R.string.settings_section_language))
                        LanguageSection(viewModel)
                        SectionTitle(stringResource(R.string.settings_section_block))
                        BlockSection(viewModel)

                        SectionTitle(stringResource(R.string.settings_section_reading))
                        ReadingSection(viewModel)

                        // V0.3.2 P3: home category visibility management
                        SectionTitle(stringResource(R.string.settings_section_home_categories))
                        HomeCategorySection(viewModel)

                        SectionTitle(stringResource(R.string.settings_section_category_order))
                        CategoryOrderSection(viewModel)
                    }
                    SettingsGroup.Sources -> {
                        SectionTitle(stringResource(R.string.settings_section_refresh))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(stringResource(R.string.settings_refresh_frequency), style = MaterialTheme.typography.bodyMedium)
                                listOf(0, 15, 30, 60, 120).forEach { min ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(selected = s.refreshIntervalMin == min, onClick = { viewModel.setRefreshInterval(min) })
                                        Text(refreshIntervalLabel(min), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                SwitchRow(stringResource(R.string.settings_auto_refresh_on_open), s.autoRefreshOnOpen) { viewModel.setAutoRefresh(it) }
                            }
                        }
                        // V0.3.0 P9: grouped entry points — 新闻源 / 简报 belong to their own pages
                        // V0.3.2 P1: long-term refresh status lives here (transient feedback moved to home Snackbar)
                        SectionTitle(stringResource(R.string.settings_section_feeds))
                        FeedStatusSection(viewModel)

                        SectionTitle(stringResource(R.string.settings_section_brief))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    stringResource(R.string.settings_brief_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        SectionTitle(stringResource(R.string.settings_section_notifications))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                SwitchRow(stringResource(R.string.settings_notifications_enable), s.notificationsEnabled) {
                                    viewModel.setNotifications(it, context)
                                }
                                if (!s.permissionGranted) {
                                    Text(
                                        stringResource(R.string.settings_notifications_permission_missing),
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(top = 4.dp).let {
                                            it.then(Modifier)
                                        },
                                    )
                                    OutlinedButton(onClick = {
                                        if (Build.VERSION.SDK_INT >= 33) {
                                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            })
                                        }
                                    }) { Text(stringResource(R.string.settings_notifications_open_system)) }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(R.string.settings_notifications_categories), style = MaterialTheme.typography.labelMedium)
                                for (c in viewModel.categories) {
                                    SwitchRow(
                                        stringResource(viewModel.categoryLabelRes(c)),
                                        c in s.notifyCategories,
                                    ) { on -> viewModel.toggleCategory(c, on) }
                                }
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                KeywordSection(viewModel)
                            }
                        }
                    }
                    SettingsGroup.Ai -> {
                        SectionTitle(stringResource(R.string.settings_section_ai))
                        AiSection(viewModel)
                    }
                    SettingsGroup.Storage -> {
                        SectionTitle(stringResource(R.string.settings_section_data))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    stringResource(R.string.settings_data_opml_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        StorageSection(viewModel)
                    }
                    SettingsGroup.About -> {
                        StableReleaseRow()
                        SectionTitle(stringResource(R.string.settings_section_about))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    stringResource(R.string.settings_about_reliability_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    stringResource(R.string.settings_about_reliability_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                }) { Text(stringResource(R.string.settings_about_battery)) }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(R.string.settings_about_version, stringResource(R.string.app_name), viewModel.appVersion),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun StableReleaseRow() {
    val context = LocalContext.current
    val installed = remember(context.packageName) { StableUpdateClient.identity(context) }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<StableUpdate.Result?>(null) }
    val canCheck = installed != null && StableUpdate.isStable(installed)
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_update_title), style = MaterialTheme.typography.titleMedium)
            if (!canCheck) {
                Text(stringResource(R.string.settings_update_preview), style = MaterialTheme.typography.bodyMedium)
            } else {
                OutlinedButton(enabled = !checking, onClick = {
                    checking = true
                    result = null
                    scope.launch {
                        try {
                            result = StableUpdateClient.check(requireNotNull(installed))
                        } finally {
                            checking = false
                        }
                    }
                }) {
                    Text(stringResource(if (checking) R.string.settings_update_checking else R.string.settings_update_check))
                }
            }
            when (val r = result) {
                is StableUpdate.Result.Available -> {
                    Text(stringResource(R.string.settings_update_found, r.version))
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.releasePage))) }
                            .onFailure { result = StableUpdate.Result.NotAvailable }
                    }) { Text(stringResource(R.string.settings_update_release_page)) }
                }
                null, StableUpdate.Result.Unsupported -> Unit
                else -> Text(stringResource(when (r) {
                    StableUpdate.Result.Current -> R.string.settings_update_current
                    StableUpdate.Result.IncompatibleAndroid -> R.string.settings_update_android
                    StableUpdate.Result.Invalid -> R.string.settings_update_invalid
                    else -> R.string.settings_update_unavailable
                }))
            }
        }
    }
}

private enum class SettingsGroup(val title: Int, val caption: Int) {
    Reading(R.string.settings_group_reading, R.string.settings_group_reading_hint),
    Sources(R.string.settings_group_sources, R.string.settings_group_sources_hint),
    Ai(R.string.settings_section_ai, R.string.settings_group_ai_hint),
    Storage(R.string.settings_section_storage, R.string.settings_group_storage_hint),
    About(R.string.settings_section_about, R.string.settings_group_about_hint),
}

@Composable
private fun SettingsGroups(onSelect: (SettingsGroup) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth()) {
            SettingsGroup.entries.forEachIndexed { index, group ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onSelect(group) }
                        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            stringResource(group.title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(group.caption),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** V0.3.6: the persisted interval value (0/15/30/60/120) is unchanged — only its label is localized. */
@Composable
private fun refreshIntervalLabel(min: Int): String = when (min) {
    0 -> stringResource(R.string.settings_refresh_manual)
    60, 120 -> stringResource(R.string.settings_refresh_hours, min / 60)
    else -> stringResource(R.string.settings_refresh_minutes, min)
}

/** V0.3.6: app UI language picker. Values stay the stable [AppLanguage.storageKey] tokens. */
@Composable
private fun LanguageSection(viewModel: SettingsViewModel) {
    val current by viewModel.appLanguage.collectAsState(initial = AppLanguage.SYSTEM)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.settings_language_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for (mode in AppLanguage.entries) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = current == mode, onClick = { viewModel.setLanguage(mode) })
                    Text(stringResource(mode.labelRes()), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

/** V0.3.2 P1: per-source long-term health (success/fail counts, last fetch, error hint). */
@Composable
private fun FeedStatusSection(viewModel: SettingsViewModel) {
    val feeds by viewModel.feeds.collectAsState()
    val visible = feeds.filter { it.enabled && !it.deprecated }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.settings_feeds_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (visible.isEmpty()) {
                Text(
                    stringResource(R.string.settings_feeds_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                for (feed in visible.take(40)) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            feed.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            feedStatusLabel(feed),
                            style = MaterialTheme.typography.labelSmall,
                            color = feedStatusColor(feed),
                        )
                    }
                    feed.lastError?.takeIf { feed.lastStatusOk == false }?.let { err ->
                        Text(
                            err.take(60),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun feedStatusLabel(feed: com.ljt.news.data.db.FeedEntity): String {
    val last = feed.lastFetchAt
    val at = if (last != null && last > 0) {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(last))
    } else stringResource(R.string.settings_feed_never_updated)
    return when {
        feed.lastStatusOk == true -> stringResource(R.string.settings_feed_status_ok, at)
        feed.lastStatusOk == false -> stringResource(
            R.string.settings_feed_status_failed,
            pluralStringResource(R.plurals.times_count, feed.failCount, feed.failCount),
        )
        else -> stringResource(R.string.settings_feed_status_idle, at)
    }
}

@Composable
private fun feedStatusColor(feed: com.ljt.news.data.db.FeedEntity) =
    when (feed.lastStatusOk) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/** V0.3.0 P7: block keywords + hide sources (both are noise filters, reversible). */
@Composable
private fun BlockSection(viewModel: SettingsViewModel) {
    val blocked by viewModel.blockedKeywords.collectAsState()
    val feeds by viewModel.feeds.collectAsState()
    var newKeyword by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.settings_block_keywords_title), style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newKeyword,
                    onValueChange = { newKeyword = it },
                    placeholder = { Text(stringResource(R.string.settings_block_keywords_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    if (newKeyword.isNotBlank()) {
                        viewModel.addBlockedKeyword(newKeyword)
                        newKeyword = ""
                    }
                }) { Text(stringResource(R.string.action_add)) }
            }
            for (kw in blocked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = kw.enabled, onCheckedChange = { viewModel.setBlockedEnabled(kw.id, it) })
                    Text(kw.keyword, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = { viewModel.deleteBlockedKeyword(kw.id) }) { Text(stringResource(R.string.action_delete)) }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(stringResource(R.string.settings_hidden_sources_title), style = MaterialTheme.typography.labelMedium)
            val hiddenList = feeds.filter { it.hidden }
            if (hiddenList.isEmpty()) {
                Text(
                    stringResource(R.string.settings_hidden_sources_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (feed in hiddenList) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(feed.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.setFeedHidden(feed, false) }) { Text(stringResource(R.string.settings_hidden_sources_unhide)) }
                }
            }
            Text(
                stringResource(R.string.settings_hidden_sources_tip),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun KeywordSection(viewModel: SettingsViewModel) {
    val keywords by viewModel.keywords.collectAsState()
    var newKeyword by remember { mutableStateOf("") }

    Text(stringResource(R.string.settings_keywords_title), style = MaterialTheme.typography.labelMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = newKeyword,
            onValueChange = { newKeyword = it },
            placeholder = { Text(stringResource(R.string.settings_keywords_placeholder)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            if (newKeyword.isNotBlank()) {
                viewModel.addKeyword(newKeyword.trim())
                newKeyword = ""
            }
        }) { Text(stringResource(R.string.action_add)) }
    }
    for (kw in keywords) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = kw.enabled, onCheckedChange = { viewModel.setKeywordEnabled(kw.id, it) })
            Text(kw.keyword, modifier = Modifier.weight(1f).padding(start = 8.dp))
            TextButton(onClick = { viewModel.deleteKeyword(kw.id) }) { Text(stringResource(R.string.action_delete)) }
        }
    }
}

/** V0.2.3: multi-provider management — several vendors coexist, one is active. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AiSection(viewModel: SettingsViewModel) {
    val providers by viewModel.providers.collectAsState()
    val activeId by viewModel.activeProviderId.collectAsState()
    val testing by viewModel.testingAi.collectAsState()

    var editingExisting by remember { mutableStateOf<com.ljt.news.data.repo.ProviderConfig?>(null) }
    var addingNew by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val active = providers.firstOrNull { it.id == activeId }
            Text(
                if (active != null) {
                    stringResource(R.string.settings_ai_active, active.name, active.model)
                } else {
                    stringResource(R.string.settings_ai_active_none)
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            if (providers.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
                Text(stringResource(R.string.settings_ai_saved_providers), style = MaterialTheme.typography.labelMedium)
                for (p in providers) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        RadioButton(selected = p.id == activeId, onClick = { viewModel.switchProvider(p.id) })
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                p.model,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { editingExisting = p; addingNew = false }) { Text(stringResource(R.string.action_edit)) }
                        TextButton(onClick = { viewModel.deleteProvider(p.id) }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 2.dp))
            if (!addingNew && editingExisting == null) {
                Button(onClick = { addingNew = true; editingExisting = null }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_ai_add_provider))
                }
            } else {
                ProviderEditor(
                    viewModel = viewModel,
                    existing = editingExisting,
                    testing = testing,
                    onDone = { addingNew = false; editingExisting = null },
                )
            }
        }
    }
}

/** V0.2.3: add/edit one provider config. Presets use FlowRow so no item can be cut off. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ProviderEditor(
    viewModel: SettingsViewModel,
    existing: com.ljt.news.data.repo.ProviderConfig?,
    testing: Boolean,
    onDone: () -> Unit,
) {
    var presetPick by remember { mutableStateOf<com.ljt.news.data.ai.AiProviders.Preset?>(null) }
    // V0.3.6: preset labels are string resources — the old substringBefore("（") hack is gone.
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (preset in com.ljt.news.data.ai.AiProviders.ALL) {
            androidx.compose.material3.FilterChip(
                selected = false,
                onClick = { presetPick = preset },
                label = {
                    Text(
                        stringResource(preset.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
    }

    val presetName = presetPick?.labelRes?.let { stringResource(it) }
    var name by remember(existing, presetPick) { mutableStateOf(existing?.name ?: presetName ?: "") }
    var baseUrl by remember(existing, presetPick) { mutableStateOf(existing?.baseUrl ?: presetPick?.baseUrl ?: "") }
    var model by remember(existing, presetPick) { mutableStateOf(existing?.model ?: presetPick?.model ?: "") }
    var apiKey by remember(existing) { mutableStateOf("") }
    // Auto-generated fallback name when the user leaves the field blank — localized, never
    // stored as a translated business value.
    val defaultName = presetName ?: stringResource(R.string.settings_ai_default_name)

    Text(
        stringResource(R.string.settings_ai_recommend),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.settings_ai_field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text(stringResource(R.string.settings_ai_field_base_url)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
        value = apiKey,
        onValueChange = { apiKey = it },
        label = {
            Text(
                if (existing?.keyCipher?.isNotBlank() == true) stringResource(R.string.settings_ai_field_api_key_saved)
                else stringResource(R.string.settings_ai_field_api_key),
            )
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text(stringResource(R.string.settings_ai_field_model)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row {
        Button(onClick = {
            viewModel.saveProvider(existing?.id, name, baseUrl, apiKey, model, defaultName)
            onDone()
        }) { Text(stringResource(R.string.settings_ai_save_and_enable)) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = { viewModel.testAi(baseUrl, apiKey, model, existing?.keyCipher) },
            enabled = !testing,
        ) { Text(if (testing) stringResource(R.string.settings_ai_testing) else stringResource(R.string.settings_ai_test_connection)) }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onDone) { Text(stringResource(R.string.action_cancel)) }
    }
}

/** V0.2.3: reader font scale + reading theme */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReadingSection(viewModel: SettingsViewModel) {
    val fontScale by viewModel.readerFontScale.collectAsState()
    val theme by viewModel.readerTheme.collectAsState()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.settings_reading_font_size), style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for ((v, labelRes) in listOf(
                    0 to R.string.settings_reading_font_small,
                    1 to R.string.settings_reading_font_medium,
                    2 to R.string.settings_reading_font_large,
                )) {
                    androidx.compose.material3.FilterChip(
                        selected = fontScale == v,
                        onClick = { viewModel.setReaderFontScale(v) },
                        label = { Text(stringResource(labelRes), style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(stringResource(R.string.settings_reading_theme), style = MaterialTheme.typography.labelMedium)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // Persisted values stay "system"/"light"/"sepia"/"dark" — only labels are localized.
                for ((v, labelRes) in listOf(
                    "system" to R.string.settings_reading_theme_system,
                    "light" to R.string.settings_reading_theme_light,
                    "sepia" to R.string.settings_reading_theme_sepia,
                    "dark" to R.string.settings_reading_theme_dark,
                )) {
                    androidx.compose.material3.FilterChip(
                        selected = theme == v,
                        onClick = { viewModel.setReaderTheme(v) },
                        label = { Text(stringResource(labelRes), style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }
    }
}

/** V0.3.2 P3: toggle which categories appear on the home tab row (off ≠ unsubscribe). */
@Composable
private fun HomeCategorySection(viewModel: SettingsViewModel) {
    val visible by viewModel.homeVisibleCategories.collectAsState()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.settings_home_categories_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for (c in viewModel.categories) {
                SwitchRow(stringResource(viewModel.categoryLabelRes(c)), c in visible) { on ->
                    viewModel.toggleHomeCategory(c, on)
                }
            }
        }
    }
}

/** V0.2.3: user-defined home category order (all/hot stay pinned in front). */
@Composable
private fun CategoryOrderSection(viewModel: SettingsViewModel) {
    val order by viewModel.categoryOrder.collectAsState()
    val ordered = remember(order) {
        order.filter { it in NewsRepository.CATEGORIES } + NewsRepository.CATEGORIES.filter { it !in order }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.settings_category_order_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for ((index, c) in ordered.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(viewModel.categoryLabelRes(c)), modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (index > 0) viewModel.moveCategory(c, -1) }, enabled = index > 0) { Text("↑") }
                    TextButton(onClick = { if (index < ordered.size - 1) viewModel.moveCategory(c, 1) }, enabled = index < ordered.size - 1) { Text("↓") }
                }
            }
        }
    }
}

/** V0.2: storage management with itemized cleanup; favorites are always protected */
@Composable
private fun StorageSection(viewModel: SettingsViewModel) {
    val stats by viewModel.storageStats.collectAsState()
    val clearingImages by viewModel.clearingImages.collectAsState()
    val imageClearResult by viewModel.imageClearResult.collectAsState()
    val retention by viewModel.retentionDays.collectAsState()
    val clearingNews by viewModel.clearingNews.collectAsState()
    val newsClearResult by viewModel.newsClearResult.collectAsState()
    var confirmNews by rememberSaveable { mutableStateOf(false) }
    if (confirmNews) AlertDialog(
        onDismissRequest = { confirmNews = false },
        title = { Text(stringResource(R.string.settings_news_cache_clear)) },
        text = { Text(stringResource(R.string.settings_news_cache_scope)) },
        confirmButton = { TextButton(onClick = { confirmNews = false; viewModel.clearNewsCache() }) {
            Text(stringResource(R.string.settings_news_cache_confirm))
        } },
        dismissButton = { TextButton(onClick = { confirmNews = false }) {
            Text(stringResource(android.R.string.cancel))
        } },
    )

    LaunchedEffect(Unit) { viewModel.refreshStorage() }

    SectionTitle(stringResource(R.string.settings_section_storage))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            stats?.let { s ->
                Text(
                    stringResource(
                        R.string.settings_storage_db,
                        StorageManager.formatBytes(s.dbBytes),
                        pluralStringResource(R.plurals.article_count, s.articleCount, s.articleCount),
                        pluralStringResource(R.plurals.article_count, s.favoriteCount, s.favoriteCount),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.settings_storage_cache,
                        pluralStringResource(R.plurals.article_count, s.translatedCount, s.translatedCount),
                        pluralStringResource(R.plurals.article_count, s.summarizedCount, s.summarizedCount),
                        StorageManager.formatBytes(s.imageCacheBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            } ?: CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(stringResource(R.string.settings_storage_retention), style = MaterialTheme.typography.labelMedium)
            for (options in StorageManager.RETENTION_OPTIONS.chunked(2)) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for (days in options) {
                    androidx.compose.material3.FilterChip(
                        selected = retention == days,
                        enabled = !clearingNews,
                        onClick = { viewModel.applyRetention(days) },
                        label = {
                            Text(
                                stringResource(StorageManager.retentionLabelRes(days), days),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            OutlinedButton(onClick = { confirmNews = true }, enabled = !clearingNews) {
                Text(stringResource(if (clearingNews) R.string.settings_news_cache_clearing else R.string.settings_news_cache_clear))
            }
            Text(stringResource(R.string.settings_news_cache_scope), style = MaterialTheme.typography.bodySmall)
            newsClearResult?.let { result ->
                Text(stringResource(R.string.settings_news_cache_counts, result.removed, result.retainedHistory),
                    style = MaterialTheme.typography.bodySmall)
                val freed = result.freedBytes
                Text(if (freed == null) stringResource(R.string.settings_news_cache_measure_unavailable)
                    else stringResource(R.string.settings_news_cache_freed, StorageManager.formatBytes(freed)),
                    style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            OutlinedButton(onClick = { viewModel.clearImageCache() }, enabled = !clearingImages) {
                Text(stringResource(
                    if (clearingImages) R.string.settings_storage_clearing_images
                    else R.string.settings_storage_clear_image_cache,
                ))
            }
            Text(
                stringResource(R.string.settings_storage_image_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            imageClearResult?.let { result ->
                val message = when (result.status) {
                    StorageManager.ImageCacheClearStatus.CLEARED -> stringResource(
                        R.string.settings_storage_image_result,
                        StorageManager.formatBytes(result.freedBytes),
                        StorageManager.formatBytes(result.beforeBytes ?: 0L),
                        StorageManager.formatBytes(result.afterBytes ?: 0L),
                    )
                    StorageManager.ImageCacheClearStatus.EMPTY -> stringResource(R.string.settings_storage_image_empty)
                    StorageManager.ImageCacheClearStatus.NO_SPACE_RELEASED -> stringResource(R.string.settings_storage_image_unchanged)
                    StorageManager.ImageCacheClearStatus.UNAVAILABLE -> stringResource(R.string.settings_storage_image_unavailable)
                    StorageManager.ImageCacheClearStatus.FAILED -> stringResource(R.string.settings_storage_image_error)
                }
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                stringResource(R.string.settings_storage_retention_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
