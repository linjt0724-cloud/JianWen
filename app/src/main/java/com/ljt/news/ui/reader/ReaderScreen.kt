package com.ljt.news.ui.reader

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.webkit.WebView
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ljt.news.R
import com.ljt.news.ui.common.asString
import com.ljt.news.ui.common.resolve
import com.ljt.news.ui.util.relativeTime
import com.ljt.news.domain.Bilingual
import com.ljt.news.ui.adaptive.AdaptiveLayoutPolicy
import com.ljt.news.ui.adaptive.BlockBox
import com.ljt.news.ui.adaptive.ReadingAnchor
import com.ljt.news.ui.adaptive.ReadingAnchorMath
import com.ljt.news.ui.theme.NewsDarkColors
import com.ljt.news.ui.theme.NewsLightColors
import com.ljt.news.ui.theme.NewsSepiaColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    articleId: Long,
    onBack: () -> Unit,
    twoPane: Boolean = false,
    initialAnchor: ReadingAnchor? = null,
    onAnchorChanged: (ReadingAnchor) -> Unit = {},
    viewModel: ReaderViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showNote by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // V0.2.3: reader-only font scale & theme override
    val fontScale by com.ljt.news.NewsGraph.settingsRepository.readerFontScale.collectAsStateWithLifecycle(initialValue = ReaderAppearance.FONT_SCALE_DEFAULT)
    val readerThemePref by com.ljt.news.NewsGraph.settingsRepository.readerTheme.collectAsStateWithLifecycle(initialValue = ReaderThemeOption.SYSTEM.storageKey)
    val themeOption = ReaderAppearance.themeFromStorage(readerThemePref)
    val sysDark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = when (themeOption) {
        ReaderThemeOption.SYSTEM -> MaterialTheme.colorScheme
        ReaderThemeOption.LIGHT -> if (!sysDark) MaterialTheme.colorScheme else NewsLightColors
        ReaderThemeOption.SEPIA -> NewsSepiaColors
        ReaderThemeOption.DARK -> if (sysDark) MaterialTheme.colorScheme else NewsDarkColors
    }
    val factor = ReaderAppearance.fontScaleFactor(fontScale)
    val base = MaterialTheme.typography
    val scaledTypography = remember(base, factor) {
        if (factor == 1f) base else base.copy(
            headlineSmall = base.headlineSmall.copy(fontSize = base.headlineSmall.fontSize * factor),
            titleMedium = base.titleMedium.copy(fontSize = base.titleMedium.fontSize * factor),
            titleLarge = base.titleLarge.copy(fontSize = base.titleLarge.fontSize * factor),
            bodyLarge = base.bodyLarge.copy(fontSize = base.bodyLarge.fontSize * factor),
            bodyMedium = base.bodyMedium.copy(fontSize = base.bodyMedium.fontSize * factor),
            labelMedium = base.labelMedium.copy(fontSize = base.labelMedium.fontSize * factor),
        )
    }

    LaunchedEffect(articleId) {
        // V0.3.1: history is recorded inside load() once the article row arrives —
        // calling markRead() here raced the load and left history permanently empty.
        viewModel.load(articleId)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(it.resolve(context)) }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.releaseTts() }
    }

    MaterialTheme(colorScheme = scheme, typography = scaledTypography) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.releaseTts()
                        onBack()
                    }) {
                        Icon(
                            if (twoPane) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(
                                if (twoPane) R.string.cd_close_reader else R.string.cd_back,
                            ),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showAppearance = true }) {
                        Icon(Icons.Filled.TextFields, contentDescription = stringResource(R.string.cd_reader_appearance))
                    }
                    state.article?.let { article ->
                        IconButton(onClick = { viewModel.toggleReadLater() }) {
                            Icon(
                                if (article.readLater) Icons.Filled.Bookmarks else Icons.Filled.BookmarkBorder,
                                contentDescription = stringResource(R.string.cd_read_later),
                            )
                        }
                        IconButton(onClick = { showNote = true }) {
                            Icon(Icons.Filled.EditNote, contentDescription = stringResource(R.string.cd_note))
                        }
                        IconButton(onClick = { viewModel.toggleFavorite() }) {
                            Icon(
                                if (article.favorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                contentDescription = stringResource(R.string.cd_favorite),
                            )
                        }
                        IconButton(onClick = {
                            if (article.link.isNotBlank()) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(article.link)))
                                }
                            }
                        }) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = stringResource(R.string.cd_open_original))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> Column(
                Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { Spacer(Modifier.height(80.dp)); CircularProgressIndicator() }

            state.article == null -> Text(
                stringResource(R.string.reader_missing),
                modifier = Modifier.padding(padding).padding(32.dp),
            )

            else -> ReaderBody(
                state = state,
                viewModel = viewModel,
                contentPadding = padding,
                initialAnchor = initialAnchor,
                onAnchorChanged = onAnchorChanged,
            )
        }
    }
    }

    if (showNote) {
        NoteDialog(
            initial = state.article?.note,
            onSave = { viewModel.saveNote(it); showNote = false },
            onDismiss = { showNote = false },
        )
    }

    if (showAppearance) {
        MaterialTheme(colorScheme = scheme) {
            ReaderAppearanceSheet(
                fontScale = ReaderAppearance.clampFontScale(fontScale),
                themeOption = themeOption,
                onFontScaleChanged = { next ->
                    scope.launch {
                        com.ljt.news.NewsGraph.settingsRepository.setReaderFontScale(ReaderAppearance.clampFontScale(next))
                    }
                },
                onThemeChanged = { option ->
                    scope.launch {
                        com.ljt.news.NewsGraph.settingsRepository.setReaderTheme(option.storageKey)
                    }
                },
                onDismiss = { showAppearance = false },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReaderAppearanceSheet(
    fontScale: Int,
    themeOption: ReaderThemeOption,
    onFontScaleChanged: (Int) -> Unit,
    onThemeChanged: (ReaderThemeOption) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.reader_appearance_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.settings_reading_font_size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { onFontScaleChanged(ReaderAppearance.stepFontScale(fontScale, -1)) },
                    enabled = fontScale > ReaderAppearance.FONT_SCALE_MIN,
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.reader_font_decrease))
                }
                Text(
                    "${ReaderAppearance.fontScalePercent(fontScale)}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
                IconButton(
                    onClick = { onFontScaleChanged(ReaderAppearance.stepFontScale(fontScale, 1)) },
                    enabled = fontScale < ReaderAppearance.FONT_SCALE_MAX,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.reader_font_increase))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((value, labelRes) in listOf(
                    0 to R.string.settings_reading_font_small,
                    1 to R.string.settings_reading_font_medium,
                    2 to R.string.settings_reading_font_large,
                )) {
                    FilterChip(
                        selected = fontScale == value,
                        onClick = { onFontScaleChanged(value) },
                        label = { Text(stringResource(labelRes)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            Text(
                stringResource(R.string.settings_reading_theme),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((option, labelRes) in listOf(
                    ReaderThemeOption.SYSTEM to R.string.settings_reading_theme_system,
                    ReaderThemeOption.LIGHT to R.string.settings_reading_theme_light,
                    ReaderThemeOption.SEPIA to R.string.settings_reading_theme_sepia,
                    ReaderThemeOption.DARK to R.string.settings_reading_theme_dark,
                )) {
                    FilterChip(
                        selected = themeOption == option,
                        onClick = { onThemeChanged(option) },
                        label = { Text(stringResource(labelRes)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun NoteDialog(initial: String?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_note_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.reader_note_placeholder)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderBody(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    contentPadding: PaddingValues,
    initialAnchor: ReadingAnchor? = null,
    onAnchorChanged: (ReadingAnchor) -> Unit = {},
) {
    val article = state.article!!
    val scrollState = rememberScrollState()
    var bodyTop by remember(article.id) { mutableIntStateOf(0) }
    val blockBoxes = remember(article.id) { mutableStateMapOf<Int, BlockBox>() }
    var anchorRestored by remember(article.id) { mutableStateOf(initialAnchor == null) }

    // Restore the reflow-proof reading anchor once the content has laid out after a fold/unfold,
    // rotation, or process restore.
    LaunchedEffect(article.id, initialAnchor) {
        if (anchorRestored || initialAnchor == null) return@LaunchedEffect
        snapshotFlow {
            Triple(scrollState.maxValue, bodyTop, blockBoxes.size)
        }.distinctUntilChanged().collect { (maxScroll, bTop, _) ->
            if (anchorRestored) return@collect
            if (maxScroll <= 0 && initialAnchor.pageFraction > 0f) return@collect
            val target = ReadingAnchorMath.offsetFor(
                anchor = initialAnchor,
                maxScroll = maxScroll,
                bodyTop = bTop,
                blocks = blockBoxes.values.toList(),
            ) ?: return@collect
            scrollState.scrollTo(target)
            anchorRestored = true
        }
    }

    // Report the reading anchor when scrolling settles (or on initial restore) so 60/120fps
    // pixel drags do not spam SavedStateHandle writes.
    LaunchedEffect(article.id, scrollState, anchorRestored) {
        if (!anchorRestored) return@LaunchedEffect
        snapshotFlow { scrollState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { inProgress ->
                if (!inProgress) {
                    val anchor = ReadingAnchorMath.anchorFor(
                        scroll = scrollState.value,
                        maxScroll = scrollState.maxValue,
                        bodyTop = bodyTop,
                        blocks = blockBoxes.values.toList(),
                    )
                    onAnchorChanged(anchor)
                }
            }
    }

    Box(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(scrollState),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = AdaptiveLayoutPolicy.READING_MAX_WIDTH_DP.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
        // V0.2.3: hero image with graceful degradation (no image / load failure → neutral box)
        article.imageUrl?.takeIf { it.startsWith("http") }?.let { url ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(190.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        // V0.2.3: zh title primary when available; original as secondary — never blank, never duplicated
        // V0.3.1 fix: SelectionContainer is a text-selection scope, NOT a layout — putting
        // the two titles + spacer as its direct children made them overlap. A Column inside
        // provides the vertical arrangement while keeping the whole block selectable.
        val zhTitle = article.titleZh?.takeIf { it.isNotBlank() }
        SelectionContainer {
            Column {
                if (zhTitle != null) {
                    Text(zhTitle, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        article.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(article.title, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val formattedTime = remember(article.publishedAt) { exactTime(article.publishedAt) }
        Text(
            stringResource(
            R.string.reader_meta,
            article.feedName,
            formattedTime,
            relativeTime(article.publishedAt),
        ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val domain = remember(article.link) { article.link.takeIf { it.isNotBlank() }?.let(::domainOf) }
        domain?.let {
            Text(it, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)
        }

        Spacer(Modifier.height(12.dp))

        // reading mode switch
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Bilingual.Mode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.mode == mode,
                    onClick = { viewModel.setMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = Bilingual.Mode.entries.size),
                ) { Text(mode.label(), style = MaterialTheme.typography.labelMedium) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (state.mode == Bilingual.Mode.BILINGUAL) {
            // V0.2.3: legend so the user can tell original vs translation at a glance
            Text(
                stringResource(R.string.reader_bilingual_legend),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        // action row: AI summary / highlight / key-points / translate / TTS.
        // V0.3.1: FlowRow so narrow screens and large fonts wrap instead of clipping controls.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AssistChip(
                onClick = { viewModel.generateSummary(false) },
                label = { Text(if (state.summarizing) stringResource(R.string.reader_summary_generating) else stringResource(R.string.reader_summary_action)) },
                leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.height(16.dp)) },
            )
            // V0.3.0 P4: single-color highlight mode
            AssistChip(
                onClick = { viewModel.setHighlightMode(!state.highlightMode) },
                label = {
                    Text(
                        if (state.highlightMode) stringResource(R.string.reader_highlight_active)
                        else if (state.highlights.isNotEmpty()) pluralStringResource(R.plurals.highlight_count, state.highlights.size, state.highlights.size)
                        else stringResource(R.string.reader_highlight_idle),
                    )
                },
            )
            // V0.2.3: AI key-points extraction
            AssistChip(
                onClick = {
                    viewModel.generateKeyPoints(force = article.keyPoints != null)
                },
                label = {
                    Text(
                        if (state.keyPointing) stringResource(R.string.reader_keypoints_generating)
                        else if (article.keyPoints == null) stringResource(R.string.reader_keypoints_action)
                        else stringResource(R.string.reader_keypoints_regenerate),
                    )
                },
                leadingIcon = { if (state.keyPointing) CircularProgressIndicator(Modifier.height(14.dp).width(14.dp), strokeWidth = 2.dp) },
            )
            val titleIsChinese = remember(article.title) { Bilingual.isMostlyChinese(article.title) }
            if (state.mode != Bilingual.Mode.ORIGINAL && !titleIsChinese) {
                AssistChip(
                    onClick = { viewModel.translate(force = false) },
                    label = {
                        Text(
                            when {
                                state.translating -> stringResource(R.string.reader_translate_running)
                                article.translatedAt != null -> stringResource(R.string.reader_translate_regenerate)
                                else -> stringResource(R.string.reader_translate_action)
                            },
                        )
                    },
                    leadingIcon = { if (state.translating) CircularProgressIndicator(Modifier.height(14.dp).width(14.dp), strokeWidth = 2.dp) },
                )
            }
            // TTS controls
            when (state.ttsState.state) {
                TtsManager.State.SPEAKING -> {
                    IconButton(onClick = { viewModel.ttsPause() }, modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.cd_pause), modifier = Modifier.height(18.dp))
                    }
                    IconButton(onClick = { viewModel.ttsStop() }, modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.cd_stop), modifier = Modifier.height(18.dp))
                    }
                    IconButton(onClick = { viewModel.ttsJump(1) }, modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cd_next_paragraph), modifier = Modifier.height(18.dp))
                    }
                }
                TtsManager.State.PAUSED -> {
                    IconButton(onClick = { viewModel.ttsPlayOrResume() }, modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.cd_resume), modifier = Modifier.height(18.dp))
                    }
                    IconButton(onClick = { viewModel.ttsStop() }, modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.cd_stop), modifier = Modifier.height(18.dp))
                    }
                }
                else -> {}
            }
        }
        if (state.ttsState.totalParagraphs > 0 && state.ttsState.currentParagraph >= 0 &&
            (state.ttsState.state == TtsManager.State.SPEAKING || state.ttsState.state == TtsManager.State.PAUSED)
        ) {
            Text(
                stringResource(
                R.string.reader_tts_progress,
                state.ttsState.currentParagraph + 1,
                state.ttsState.totalParagraphs,
            ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        state.aiError?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        article.keyPoints?.let { kp ->
            Spacer(Modifier.height(10.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        stringResource(R.string.reader_keypoints_card_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    com.ljt.news.ui.common.MarkdownText(markdown = kp)
                }
            }
        }

        article.aiSummary?.let { summary ->
            Spacer(Modifier.height(10.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    SelectionContainer {
                        Text(summary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // body by mode
        Box(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords -> bodyTop = coords.positionInParent().y.toInt() },
        ) {
            SelectionContainer {
                when (state.mode) {
                    Bilingual.Mode.ORIGINAL -> OriginalBody(state)
                    else -> BilingualBlocks(
                        state = state,
                        onToggleHighlight = viewModel::toggleHighlight,
                        onBlockPositioned = { idx, localTop, height ->
                            val newBox = BlockBox(idx, bodyTop + localTop, height)
                            if (blockBoxes[idx] != newBox) blockBoxes[idx] = newBox
                        },
                    )
                }
            }
        }

        // explicit "view original" affordance at the end
        if (article.link.isNotBlank()) {
            Spacer(Modifier.height(20.dp))
            val ctx = LocalContext.current
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(article.link))) }
            }) { Text(stringResource(R.string.reader_view_original)) }
        }
        Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun BilingualBlocks(
    state: ReaderUiState,
    onToggleHighlight: (Int) -> Unit,
    onBlockPositioned: (index: Int, topInBody: Int, height: Int) -> Unit = { _, _, _ -> },
) {
    val blocks = state.blocks
    if (blocks.isEmpty()) {
        FallbackText(state.article!!)
        return
    }
    Column {
        var paragraphIndex = -1
        for ((index, block) in blocks.withIndex()) {
            val currentParagraphIndex = if (block.kind == Bilingual.Kind.PARAGRAPH) ++paragraphIndex else -1
            Column(
                Modifier.onGloballyPositioned { coords ->
                    onBlockPositioned(index, coords.positionInParent().y.toInt(), coords.size.height)
                },
            ) {
            when (block.kind) {
                Bilingual.Kind.IMAGE -> AsyncImage(
                    model = block.original,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                Bilingual.Kind.HEADING -> {
                    // V0.2.3: zh primary, original secondary for instant visual distinction
                    Text(
                        block.zh ?: block.original,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (block.zh != null && state.mode == Bilingual.Mode.BILINGUAL) {
                        Text(
                            block.original,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Bilingual.Kind.PARAGRAPH -> {
                    val highlighted = state.ttsState.currentParagraph == currentParagraphIndex
                    val userHighlighted = index in state.highlights
                    val mainColor =
                        if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    val highlightBg =
                        if (userHighlighted) MaterialTheme.colorScheme.tertiaryContainer else androidx.compose.ui.graphics.Color.Transparent
                    val clickModifier =
                        if (state.highlightMode) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onToggleHighlight(index) }
                        } else Modifier
                    if (state.mode == Bilingual.Mode.BILINGUAL) {
                        // V0.2.3: zh is the primary reading style; original muted & smaller below
                        Text(
                            block.zh ?: block.original,
                            style = MaterialTheme.typography.bodyLarge,
                            color = mainColor,
                            modifier = clickModifier.background(highlightBg).padding(vertical = 2.dp),
                        )
                        if (block.zh != null) {
                            Text(
                                block.original,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    } else {
                        // ZH_ONLY: prefer translation, fall back to original
                        Text(
                            block.zh ?: block.original,
                            style = MaterialTheme.typography.bodyLarge,
                            color = mainColor,
                            modifier = clickModifier.background(highlightBg).padding(vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            }
        }
    }
}

@Composable
private fun OriginalBody(state: ReaderUiState) {
    val article = state.article!!
    val displayHtml = state.displayHtml ?: article.contentHtml
    if (!displayHtml.isNullOrBlank()) {
        HtmlContent(html = displayHtml)
    } else {
        FallbackText(article)
    }
}

@Composable
private fun FallbackText(article: com.ljt.news.data.db.ArticleEntity) {
    if (!article.summaryText.isNullOrBlank()) {
        Text(article.summaryText!!, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.reader_summary_only),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            stringResource(R.string.reader_no_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val DOMAIN_REGEX = Regex("https?://([^/]+)")

fun exactTime(epochMillis: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).apply {
        timeZone = java.util.TimeZone.getDefault()
    }.format(java.util.Date(epochMillis))

fun domainOf(url: String): String? =
    DOMAIN_REGEX.find(url)?.groupValues?.get(1)

@Composable
fun HtmlContent(html: String) {
    AndroidWebView(html)
}

@Composable
private fun AndroidWebView(html: String) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = { webView ->
            if (webView.tag != html) {
                webView.tag = html
                webView.loadDataWithBaseURL(null, wrapHtml(html), "text/html", "utf-8", null)
            }
        },
    )
}

private fun wrapHtml(html: String): String = """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{font-family:sans-serif;line-height:1.7;font-size:16px;color:#333;margin:0;padding:0;}
img{max-width:100%;height:auto;} pre{overflow-x:auto;background:#f5f5f5;padding:8px;}
</style></head><body>$html</body></html>
""".trimIndent()

/**
 * V0.3.6: these labels describe the **Chinese** translation feature, so they must stay
 * accurate in English too — "Chinese" means the Chinese translation, never "English
 * translation" (任务书 §25).
 */
@Composable
private fun Bilingual.Mode.label(): String = stringResource(
    when (this) {
        Bilingual.Mode.BILINGUAL -> R.string.reader_mode_bilingual
        Bilingual.Mode.ZH_ONLY -> R.string.reader_mode_chinese
        Bilingual.Mode.ORIGINAL -> R.string.reader_mode_original
    },
)
