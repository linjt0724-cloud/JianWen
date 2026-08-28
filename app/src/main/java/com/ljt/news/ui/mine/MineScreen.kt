package com.ljt.news.ui.mine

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.annotation.StringRes
import androidx.compose.ui.Alignment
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
import com.ljt.news.data.db.ArticleListRow
import com.ljt.news.ui.home.ArticleCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * V0.3.0 P4: 「我的」— single discoverable entry aggregating
 * 收藏 / 稍后阅读 / 历史 / 有备注 (task book §44, §88).
 */
/** V0.3.3 P1 (ISSUE 5): a single card shown in the 2×2 grid. */
data class MineCard(
    val section: MineViewModel.Section,
    @StringRes val labelRes: Int,
    val count: Int,
    val selected: Boolean,
)

class MineViewModel : ViewModel() {

    /** V0.3.6: sections carry a string resource, not text — the ViewModel has no locale. */
    enum class Section(@StringRes val labelRes: Int) {
        FAVORITES(R.string.mine_section_favorites),
        READ_LATER(R.string.mine_section_read_later),
        HISTORY(R.string.mine_section_history),
        NOTED(R.string.mine_section_noted),
    }

    private val section = MutableStateFlow(Section.FAVORITES)

    // V0.3.1: all lists surface the light projection
    private val favorites = NewsGraph.articleDao.observeFavorites().map { list -> list.map { ArticleListRow.from(it) } }
    private val readLater = NewsGraph.articleDao.observeReadLater().map { list -> list.map { ArticleListRow.from(it) } }
    private val history = NewsGraph.articleDao.observeHistory().map { list -> list.map { ArticleListRow.from(it) } }
    private val noted = NewsGraph.articleDao.observeNoted().map { list -> list.map { ArticleListRow.from(it) } }

    val items: StateFlow<List<ArticleListRow>> = combine(
        section, favorites, readLater, history, noted,
    ) { sec, fav, later, hist, notes ->
        when (sec) {
            Section.FAVORITES -> fav
            Section.READ_LATER -> later
            Section.HISTORY -> hist
            Section.NOTED -> notes
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val current: StateFlow<Section> = section

    // V0.3.3 P1 (ISSUE 5): per-section counts power the 2×2 function cards.
    private val favCount = favorites.map { it.size }
    private val laterCount = readLater.map { it.size }
    private val histCount = history.map { it.size }
    private val notedCount = noted.map { it.size }

    val counts: StateFlow<Map<Section, Int>> = combine(favCount, laterCount, histCount, notedCount) { f, l, h, n ->
        mapOf(Section.FAVORITES to f, Section.READ_LATER to l, Section.HISTORY to h, Section.NOTED to n)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** V0.3.3 P1 (ISSUE 5): pure 2×2 card mapping — unit-testable, no Compose. */
    val cards: StateFlow<List<MineCard>> = combine(current, counts) { sel, c ->
        buildCards(Section.entries, c, sel)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun select(sec: Section) {
        section.value = sec
    }

    companion object {
        /** Pure: section order + counts + selected -> ordered 2×2 card list. */
        fun buildCards(
            order: List<Section>,
            counts: Map<Section, Int>,
            selected: Section,
        ): List<MineCard> = order.map { sec ->
            MineCard(sec, sec.labelRes, counts[sec] ?: 0, sec == selected)
        }

        /** Fixed two-card rows for the screen's non-scrolling 2×2 header. */
        fun cardRows(cards: List<MineCard>): List<List<MineCard>> = cards.chunked(2)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MineScreen(onOpenArticle: (Long) -> Unit, viewModel: MineViewModel = viewModel()) {
    val current by viewModel.current.collectAsState()
    val items by viewModel.items.collectAsState()
    val cards by viewModel.cards.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_mine)) }) },
    ) { padding ->
        // V0.3.5: exactly one vertical scroll owner. The fixed-height grid previously clipped
        // bottom cards on device font/inset combinations; these two natural-height Rows cannot.
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "mine_cards") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MineViewModel.cardRows(cards).forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            row.forEach { card ->
                                MineSectionCard(
                                    card = card,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.select(card.section) },
                                )
                            }
                            // Section is fixed at four cards, but keep an explicit spacer for
                            // future-safe two-column geometry if a card is ever conditionally absent.
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (items.isEmpty()) {
                item(key = "mine_empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(60.dp))
                        val emptyRes: Int = when (current) {
                            MineViewModel.Section.FAVORITES -> R.string.mine_empty_favorites
                            MineViewModel.Section.READ_LATER -> R.string.mine_empty_read_later
                            MineViewModel.Section.HISTORY -> R.string.history_empty_title
                            MineViewModel.Section.NOTED -> R.string.mine_empty_noted
                        }
                        Text(
                            stringResource(emptyRes),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(items, key = { it.id }) { article ->
                    ArticleCard(article) { onOpenArticle(article.id) }
                }
            }
        }
    }
}

/** V0.3.3 P1 (ISSUE 5): one cell of the 2×2 grid — label + count, selected = filled tonal. */
@Composable
private fun MineSectionCard(card: MineCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val selected = card.selected
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 4.dp else 1.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(card.labelRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                pluralStringResource(R.plurals.article_count, card.count, card.count),
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
