package com.ljt.news.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.ai.AiRepository
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.uiText
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.feeds.PageExtractor
import com.ljt.news.data.feeds.ReaderTailCleanup
import com.ljt.news.data.ai.AiError
import com.ljt.news.domain.Bilingual
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class ReaderUiState(
    val loading: Boolean = true,
    val article: ArticleEntity? = null,
    val summarizing: Boolean = false,
    val translating: Boolean = false,
    /** V0.2.3: AI key-points extraction in progress */
    val keyPointing: Boolean = false,
    val extracting: Boolean = false,
    val mode: Bilingual.Mode = Bilingual.Mode.BILINGUAL,
    /** segmented content blocks for bilingual/zh-only rendering */
    val blocks: List<Bilingual.Block> = emptyList(),
    val displayHtml: String? = null,
    /** V0.3.6: localized message resolved by the Composable layer. */
    val aiError: UiMessage? = null,
    val ttsState: TtsManager.TtsState = TtsManager.TtsState(),
    /** V0.3.0 P4: single-color highlight mode (tap paragraph to toggle) */
    val highlightMode: Boolean = false,
    /** V0.3.0 P4: highlighted paragraph block indexes */
    val highlights: Set<Int> = emptySet(),
)

class ReaderViewModel : ViewModel() {

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state

    private val _events = MutableSharedFlow<UiMessage>()
    val events: SharedFlow<UiMessage> = _events

    private var fullTextTried = false

    /** V0.3.1: history is recorded exactly once, when the article row actually arrives. */
    private var openedRecorded = false

    private var loadJob: Job? = null
    private var loadedArticleId: Long? = null

    // TTS lives with the ViewModel; released on clear / explicit stop
    private var ttsInstance: TtsManager? = null
    private val tts: TtsManager
        get() = ttsInstance ?: TtsManager(NewsGraph.appContext!!).also { ttsInstance = it }

    fun load(id: Long) {
        if (loadedArticleId == id && loadJob?.isActive == true) return
        loadJob?.cancel()
        loadedArticleId = id
        fullTextTried = false
        openedRecorded = false
        loadJob = viewModelScope.launch {
            NewsGraph.articleDao.observeById(id).collect { article ->
                _state.value = _state.value.copy(
                    loading = false,
                    article = article,
                    highlights = article?.let { com.ljt.news.domain.Highlights.decode(it.highlightsJson) } ?: emptySet(),
                )
                rebuildBlocks(article)
                if (article != null) {
                    // V0.3.1 fix: the old flow called markRead() immediately after load(),
                    // but load() returns before the article is fetched — state.article was
                    // still null, so openedAt never got written and 我的→历史 stayed empty.
                    recordOpenedOnce(id)
                    maybeExtractFullText(article)
                }
            }
        }
    }

    private fun recordOpenedOnce(id: Long) {
        if (openedRecorded) return
        openedRecorded = true
        viewModelScope.launch { NewsGraph.articleDao.markOpened(id, System.currentTimeMillis()) }
    }

    /**
     * V0.3.5.1 perf fix: full-content HTML segmentation + translation realignment are pure CPU
     * work and used to run on the main thread inside the first collect — a visible jank source
     * when entering the reader. Computation now runs on Dispatchers.Default; emission stays on Main.
     */
    private suspend fun rebuildBlocks(article: ArticleEntity?) {
        article ?: return
        val (aligned, displayHtml) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val source = article.contentHtml
            val purified = source?.let { ReaderTailCleanup.removeFromFragment(it, article.link) }
            val html = source ?: article.summaryText?.let { "<p>${it}</p>" } ?: ""
            val original = if (html.isBlank()) emptyList() else Bilingual.segment(html)
            val cleaned = if (purified != null && purified != source) Bilingual.segment(purified) else original
            // Highlighter and reading anchors use block positions. Never remove an interior block.
            val prefixSafe = cleaned.isNotEmpty() && cleaned == original.take(cleaned.size)
            val blocks = if (prefixSafe) cleaned else original
            val display = if (prefixSafe) purified else source
            // re-apply cached translation when present (handles legacy + resumable formats)
            val translated = if (!article.translationJson.isNullOrBlank()) {
                Bilingual.alignedBlocks(blocks, article.translationJson)
            } else blocks
            translated to display
        }
        _state.value = _state.value.copy(blocks = aligned, displayHtml = displayHtml)
    }

    /**
     * Feeds that only ship a summary get one lazy full-text extraction attempt
     * from the original page. Failure degrades silently to summary + 查看原文.
     * V0.3.0 P1: the same fetch also backfills og:image when the article has no
     * thumbnail (priority: enclosure/media -> content img -> og:image -> none).
     */
    private fun maybeExtractFullText(article: ArticleEntity) {
        if (fullTextTried || (article.contentHtml != null && article.imageUrl != null) || article.link.isBlank()) return
        fullTextTried = true
        viewModelScope.launch {
            _state.value = _state.value.copy(extracting = true)
            val html = PageExtractor.fetch(article.link)
            if (html != null) {
                val extracted = PageExtractor.extractFromHtml(html, article.link)
                if (extracted != null) {
                    NewsGraph.articleDao.fillContentHtmlIfShorter(article.id, extracted, 200)
                    // observeById flow will emit the updated row and rebuild blocks
                }
                // 宁缺勿错：only fills when imageUrl is still absent; never replaces an existing image
                if (article.imageUrl == null) {
                    PageExtractor.extractOgImage(html)?.let {
                        NewsGraph.articleDao.setImageUrlIfAbsent(article.id, it)
                    }
                }
            }
            _state.value = _state.value.copy(extracting = false)
        }
    }

    fun setMode(mode: Bilingual.Mode) {
        _state.value = _state.value.copy(mode = mode)
        if (state.value.ttsState.state == TtsManager.State.SPEAKING ||
            state.value.ttsState.state == TtsManager.State.PAUSED
        ) {
            ttsStop() // reading material changes with the mode; stop to stay coherent
        }
    }

    fun markRead() {
        val id = _state.value.article?.id ?: return
        viewModelScope.launch { NewsGraph.articleDao.markOpened(id, System.currentTimeMillis()) }
    }

    fun toggleFavorite() {
        val article = _state.value.article ?: return
        viewModelScope.launch {
            NewsGraph.articleDao.setFavorite(article.id, !article.favorite)
        }
    }

    // ---------- V0.3.0 P4: personal layer (read later / note / highlights) ----------

    fun toggleReadLater() {
        val article = _state.value.article ?: return
        viewModelScope.launch {
            NewsGraph.articleDao.setReadLater(article.id, !article.readLater)
        }
    }

    fun saveNote(text: String?) {
        val article = _state.value.article ?: return
        viewModelScope.launch {
            NewsGraph.articleDao.saveNote(article.id, text?.trim()?.takeIf { it.isNotBlank() })
            _events.emit(uiText(if (text.isNullOrBlank()) R.string.reader_msg_note_cleared else R.string.reader_msg_note_saved))
        }
    }

    fun setHighlightMode(on: Boolean) {
        _state.value = _state.value.copy(highlightMode = on)
    }

    /** Toggle highlight on a paragraph block and persist immediately. */
    fun toggleHighlight(blockIndex: Int) {
        val article = _state.value.article ?: return
        val next = if (blockIndex in _state.value.highlights) {
            _state.value.highlights - blockIndex
        } else {
            _state.value.highlights + blockIndex
        }
        _state.value = _state.value.copy(highlights = next)
        viewModelScope.launch {
            NewsGraph.articleDao.saveHighlights(article.id, com.ljt.news.domain.Highlights.encode(next))
        }
    }

    fun generateSummary(force: Boolean) {
        val article = _state.value.article ?: return
        if (_state.value.summarizing) return
        viewModelScope.launch {
            _state.value = _state.value.copy(summarizing = true, aiError = null)
            val repo = NewsGraph.aiRepository()
            if (repo == null) {
                _state.value = _state.value.copy(
                    summarizing = false,
                    aiError = uiText(R.string.error_ai_not_configured),
                )
                return@launch
            }
            repo.summarize(article, force).fold(
                onSuccess = { _state.value = _state.value.copy(summarizing = false) },
                onFailure = { e ->
                    _state.value = _state.value.copy(
                        summarizing = false,
                        aiError = uiText(AiError.from(e).messageRes),
                    )
                },
            )
        }
    }

    /** V0.2: full-text paragraph translation with local cache. */
    fun translate(force: Boolean) {
        val article = _state.value.article ?: return
        if (_state.value.translating) return
        viewModelScope.launch {
            _state.value = _state.value.copy(translating = true, aiError = null)
            val repo = NewsGraph.aiRepository()
            if (repo == null) {
                _state.value = _state.value.copy(
                    translating = false,
                    aiError = uiText(R.string.error_ai_not_configured),
                )
                return@launch
            }
            val current = NewsGraph.articleDao.getById(article.id) ?: article
            repo.translateArticle(current, force).fold(
                onSuccess = {
                    val fresh = NewsGraph.articleDao.getById(article.id)
                    rebuildBlocks(fresh)
                    _state.value = _state.value.copy(translating = false)
                    _events.emit(uiText(R.string.reader_msg_translation_done))
                },
                onFailure = { e ->
                    _state.value = _state.value.copy(
                        translating = false,
                        aiError = uiText(AiError.from(e).messageRes),
                    )
                },
            )
        }
    }

    /** V0.2.3: AI key-points extraction (三句话/关键数字/影响分析), user-triggered & cached. */
    fun generateKeyPoints(force: Boolean) {
        val article = _state.value.article ?: return
        if (_state.value.keyPointing) return
        viewModelScope.launch {
            _state.value = _state.value.copy(keyPointing = true, aiError = null)
            val repo = NewsGraph.aiRepository()
            if (repo == null) {
                _state.value = _state.value.copy(
                    keyPointing = false,
                    aiError = uiText(R.string.error_ai_not_configured),
                )
                return@launch
            }
            val current = NewsGraph.articleDao.getById(article.id) ?: article
            repo.keyPoints(current, force).fold(
                onSuccess = { _state.value = _state.value.copy(keyPointing = false) },
                onFailure = { e ->
                    _state.value = _state.value.copy(
                        keyPointing = false,
                        aiError = uiText(AiError.from(e).messageRes),
                    )
                },
            )
        }
    }

    // ---------- TTS ----------

    fun ttsToggle() {
        val s = state.value.ttsState.state
        if (s == TtsManager.State.SPEAKING) ttsPause()
        else if (s == TtsManager.State.PAUSED) ttsPlayOrResume()
        else ttsStart()
    }

    private fun ttsStart() {
        val paragraphs = readableParagraphs() ?: return
        tts.prepare(paragraphs.map { it.second })
        tts.playOrResume(paragraphIndexOfCurrent())
    }

    fun ttsPlayOrResume() = ttsStart()

    fun ttsPause() = tts.pause()

    fun ttsStop() = tts.stop()

    fun ttsJump(delta: Int) = tts.jump(delta)

    /** pairs of (blockIndexInParagraphOrder, text) — prefers zh per spec §40 */
    private fun readableParagraphs(): List<Pair<Int, String>>? {
        val article = _state.value.article ?: return null
        val preferZh = state.value.mode != Bilingual.Mode.ORIGINAL
        val blocks = _state.value.blocks.ifEmpty {
            Bilingual.segment(article.contentHtml ?: "<p>${article.summaryText.orEmpty()}</p>")
        }
        val list = blocks.withIndex()
            .filter { it.value.kind == Bilingual.Kind.PARAGRAPH }
            .mapNotNull { (_, b) ->
                val text = if (preferZh) b.zh ?: b.original else b.original
                text.takeIf { it.isNotBlank() }
            }
        if (list.isEmpty()) {
            viewModelScope.launch { _events.emit(uiText(R.string.reader_msg_nothing_to_read)) }
            return null
        }
        return list.mapIndexed { i, t -> i to t }
    }

    private fun paragraphIndexOfCurrent(): Int =
        state.value.ttsState.currentParagraph.coerceAtLeast(0)

    fun releaseTts() {
        ttsInstance?.release()
        ttsInstance = null
    }

    override fun onCleared() {
        releaseTts()
        super.onCleared()
    }
}
