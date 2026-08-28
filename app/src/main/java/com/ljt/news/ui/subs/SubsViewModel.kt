package com.ljt.news.ui.subs

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.repo.ErrorMarkers
import com.ljt.news.data.repo.OpmlCodec
import com.ljt.news.data.repo.userMessageRes
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SubsUiState(
    val feeds: List<FeedEntity> = emptyList(),
    val query: String = "",
    /** V0.3.0 P2: source catalog filter — "all" | "enabled" */
    val filter: String = "all",
    val filtered: List<FeedEntity> = emptyList(),
    val probing: Boolean = false,
    /** V0.3.6: localized message resolved by the Composable layer. */
    val previewText: UiMessage? = null,
    val addError: UiMessage? = null,
)

class SubsViewModel : ViewModel() {

    private val _state = MutableStateFlow(SubsUiState())
    val state: StateFlow<SubsUiState> = _state

    // V0.3.6: events carry a resource id, not raw text — the language is resolved on render.
    private val _events = MutableSharedFlow<UiMessage>()
    val events: SharedFlow<UiMessage> = _events

    private var lastPreviewUrl: String? = null

    init {
        viewModelScope.launch {
            NewsGraph.feedDao.observeAll().collect { feeds ->
                _state.value = _state.value.copy(feeds = feeds).refilter()
            }
        }
    }

    fun search(q: String) {
        _state.value = _state.value.copy(query = q).refilter()
    }

    /** V0.3.0 P2: catalog filter tabs — IDs stay "all"/"enabled" */
    fun setFilter(f: String) {
        _state.value = _state.value.copy(filter = f).refilter()
    }

    private fun SubsUiState.refilter(): SubsUiState {
        val q = query.trim().lowercase()
        // deprecated sources are soft-removed from the catalog — hide them
        var list = feeds.filterNot { it.deprecated }
        if (filter == "enabled") list = list.filter { it.enabled }
        if (q.isNotEmpty()) {
            list = list.filter {
                it.name.lowercase().contains(q) || it.category.contains(q) || it.feedUrl.lowercase().contains(q)
            }
        }
        return copy(filtered = list)
    }

    // ---------- Add feed ----------

    fun probe(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(probing = true, previewText = null, addError = null)
            val result = runCatching { probeInternal(url) }
            result.fold(
                onSuccess = { preview ->
                    lastPreviewUrl = preview.first
                    _state.value = _state.value.copy(
                        probing = false,
                        previewText = uiText(R.string.subs_preview_ok, preview.second, preview.third),
                    )
                },
                onFailure = { e ->
                    // Never surface raw exception text — markers map to localized strings.
                    _state.value = _state.value.copy(probing = false, addError = uiText(e.userMessageRes()))
                },
            )
        }
    }

    private suspend fun probeInternal(url: String): Triple<String, String, Int> =
        withContext(Dispatchers.IO) {
            val fetcher = com.ljt.news.data.feeds.RssFetcher()
            val channel = fetcher.fetchChannel(url)
            Triple(url, channel.title ?: url, channel.items.size)
        }

    fun addFeed(url: String, category: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(probing = true, addError = null)
            val targetUrl = lastPreviewUrl ?: url
            val result = NewsGraph.newsRepository.addUserFeed(targetUrl, name = null, category = category)
            _state.value = _state.value.copy(probing = false)
            result.fold(
                onSuccess = { feed ->
                    _events.emit(uiText(R.string.subs_msg_added, feed.name))
                    onDone(true)
                },
                onFailure = { e ->
                    _state.value = _state.value.copy(addError = uiText(e.userMessageRes()))
                    onDone(false)
                },
            )
        }
    }

    // ---------- Manage ----------

    fun setEnabled(feed: FeedEntity, enabled: Boolean) {
        viewModelScope.launch {
            NewsGraph.feedDao.setEnabled(feed.id, enabled)
            if (enabled) {
                // V0.3.1: enabling a source must not leave the category silently empty —
                // trigger an immediate single-source refresh so the category shows content
                // (or a real error) instead of a blank page.
                _events.emit(uiText(R.string.subs_msg_enabled_updating, feed.name))
                val result = runCatching {
                    NewsGraph.newsRepository.refresh(listOf(feed.copy(enabled = true)))
                }
                result.fold(
                    onSuccess = { r ->
                        val ok = r.results.firstOrNull()?.ok == true
                        val count = r.newArticles.size
                        _events.emit(
                            if (ok) uiText(R.string.subs_msg_update_done, feed.name, count)
                            else uiText(R.string.subs_msg_update_failed_network, feed.name),
                        )
                    },
                    onFailure = { e ->
                        // V0.3.6: no raw exception text in the UI (markers only).
                        if (e.message == ErrorMarkers.NOT_A_FEED) {
                            _events.emit(uiText(R.string.error_not_a_feed))
                        } else {
                            _events.emit(uiText(R.string.subs_msg_update_failed, feed.name))
                        }
                    },
                )
            }
        }
    }

    fun update(feed: FeedEntity, name: String, category: String, notifyMode: Int, hidden: Boolean = feed.hidden) {
        viewModelScope.launch {
            val newName = name.trim()
            // V0.3.0: mark user overrides so catalog reconciliation preserves them
            val nameCustom = feed.nameCustom || newName != feed.name
            val categoryCustom = feed.categoryCustom || category != feed.category
            val updated = feed.copy(
                name = newName,
                category = category,
                notifyMode = notifyMode,
                hidden = hidden,
                nameCustom = nameCustom,
                categoryCustom = categoryCustom,
            )
            NewsGraph.feedDao.update(updated)
            NewsGraph.newsRepository.synchronizeArticleMetadata(updated)
        }
    }

    fun delete(feed: FeedEntity) {
        if (feed.builtin) return
        viewModelScope.launch { NewsGraph.feedDao.delete(feed.id) }
    }

    // ---------- OPML ----------

    fun importOpml(uri: Uri) = launchIo(uri) { context, u ->
        val text = context.contentResolver.openInputStream(u)?.bufferedReader()?.readText()
            ?: return@launchIo
        val entries = OpmlCodec.parse(text)
        if (entries.isEmpty()) {
            _events.emit(uiText(R.string.subs_msg_opml_empty))
            return@launchIo
        }
        val entities = entries.map {
            FeedEntity(
                id = "u_" + it.feedUrl.hashCode().toString(16),
                name = it.name,
                category = it.category ?: "other",
                language = "",
                feedUrl = it.feedUrl,
                websiteUrl = it.websiteUrl ?: it.feedUrl,
                builtin = false,
            )
        }
        NewsGraph.feedDao.upsertAll(entities)
        _events.emit(uiText(R.string.subs_msg_opml_imported, entities.size))
    }

    fun exportOpml(uri: Uri) = launchIo(uri) { context, u ->
        val all = NewsGraph.feedDao.getAll()
        val xml = OpmlCodec.export(all.sortedWith(compareBy({ it.category }, { it.name })))
        context.contentResolver.openOutputStream(u)?.use { os -> os.write(xml.toByteArray()) }
        _events.emit(uiText(R.string.subs_msg_opml_exported, all.size))
    }

    private fun launchIo(uri: Uri, block: suspend (Context, Uri) -> Unit) {
        viewModelScope.launch {
            try {
                val appContext = NewsGraph.appContext!!
                withContext(Dispatchers.IO) { block(appContext, uri) }
            } catch (e: Exception) {
                // V0.3.6: localized, and never leaks raw exception text.
                _events.emit(uiText(e.userMessageRes()))
            }
        }
    }
}
