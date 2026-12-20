package com.ljt.news.ui.adaptive

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Activity-scoped holder of the [ReadingSession].
 *
 * - Survives fold/unfold and rotation (ViewModel) and process death while the user is in
 *   another app (every change is mirrored into [SavedStateHandle] as primitives).
 * - Owns a dedicated [ViewModelStore] for the article that is open in the reading pane, so a
 *   new selection gets a fresh ReaderViewModel (the reader VM is single-article by design)
 *   while the same article keeps its VM across the fold/unfold recreation.
 */
class ReadingSessionViewModel(private val handle: SavedStateHandle) : ViewModel() {

    private val _session = MutableStateFlow(ReadingSessionReducer.fromMap { handle.get<Any?>(it) })
    val session: StateFlow<ReadingSession> = _session.asStateFlow()

    val sessionHeader: StateFlow<Pair<Long?, String>> = _session
        .map { it.selectedArticleId to it.category }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = _session.value.let { it.selectedArticleId to it.category },
        )

    fun initialAnchorFor(articleId: Long): ReadingAnchor? =
        _session.value.takeIf { it.selectedArticleId == articleId }?.anchor

    private fun update(transform: (ReadingSession) -> ReadingSession) {
        val before = _session.value
        val after = transform(before)
        if (after == before) return
        _session.value = after
        for ((k, v) in ReadingSessionReducer.toMap(after)) {
            if (handle.get<Any?>(k) != v) handle[k] = v
        }
    }

    fun select(articleId: Long) = update { ReadingSessionReducer.select(it, articleId) }

    /** @return what the back press did, so the caller can decide whether to consume it. */
    fun back(mode: PaneMode): BackOutcome {
        val outcome = ReadingSessionReducer.backOutcome(_session.value, mode)
        update { ReadingSessionReducer.back(it, mode) }
        return outcome
    }

    fun setCategory(category: String) = update { ReadingSessionReducer.category(it, category) }

    fun setListPosition(index: Int, offset: Int) = update { ReadingSessionReducer.listPosition(it, index, offset) }

    fun setCategoryListPosition(category: String, index: Int, offset: Int) =
        update { ReadingSessionReducer.categoryListPosition(it, category, index, offset) }

    fun setAnchor(articleId: Long, anchor: ReadingAnchor) = update { ReadingSessionReducer.anchor(it, articleId, anchor) }

    fun bridgeFor(
        paneMode: PaneMode,
        snapshot: ReadingSession = _session.value,
        enableFallbackChannelSwipe: Boolean = true,
    ): HomeFoldableBridge = HomeFoldableBridge(
        paneMode = paneMode,
        selectedArticleId = if (paneMode == PaneMode.LIST_DETAIL) snapshot.selectedArticleId else null,
        category = snapshot.category,
        enableFallbackChannelSwipe = enableFallbackChannelSwipe,
        onOpenArticle = ::select,
        onCategoryChanged = ::setCategory,
        listPositionFor = { cat -> _session.value.listPositionFor(cat) },
        onListPositionChanged = ::setCategoryListPosition,
    )

    // ---- per-article ViewModelStore for the reading pane ----

    private val readerStores = LinkedHashMap<Long, Pair<ViewModelStore, ViewModelStoreOwner>>()

    /**
     * Gets or creates the ViewModelStoreOwner for [articleId] without mutating or clearing
     * unrelated stores during composition. Unused stores are cleared asynchronously via
     * [releaseUnusedReaderStores] after any exit animation finishes.
     */
    fun readerOwnerFor(articleId: Long): ViewModelStoreOwner {
        readerStores[articleId]?.let { return it.second }
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
        readerStores[articleId] = store to owner
        return owner
    }

    /** Clears and removes every cached reader store except [activeArticleId]. */
    fun releaseUnusedReaderStores(activeArticleId: Long?) {
        val iterator = readerStores.entries.iterator()
        while (iterator.hasNext()) {
            val (id, pair) = iterator.next()
            if (id != activeArticleId) {
                pair.first.clear()
                iterator.remove()
            }
        }
    }

    internal fun cachedReaderStoreCount(): Int = readerStores.size

    override fun onCleared() {
        releaseUnusedReaderStores(activeArticleId = null)
        super.onCleared()
    }
}
