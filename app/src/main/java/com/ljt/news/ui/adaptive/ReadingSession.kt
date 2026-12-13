package com.ljt.news.ui.adaptive

/**
 * Foldable reading candidate: where the reader is, independent of how the window is split.
 *
 * Kept free of Android types so every transition (select / back / fold / restore / per-channel
 * scroll memory) is covered by plain JVM tests. [ReadingSessionViewModel] persists it through
 * SavedStateHandle so it survives fold/unfold, rotation, and process death while in another app.
 */
data class ReadingAnchor(
    /** paragraph block the top of the viewport sits in; -1 = still in the article header. */
    val blockIndex: Int,
    /** 0..1 position inside that block (or inside the header when [blockIndex] is -1). */
    val withinBlock: Float,
    /** 0..1 of the whole scroll range — fallback when block geometry is unavailable. */
    val pageFraction: Float,
)

data class ListPosition(val index: Int = 0, val offset: Int = 0)

data class ReadingSession(
    val selectedArticleId: Long? = null,
    val category: String = "all",
    /** channel active when [selectedArticleId] was opened; single-pane Back returns here. */
    val openedFromCategory: String? = null,
    /** scroll position of the active [category] (kept in sync with [positionsByCategory]). */
    val list: ListPosition = ListPosition(),
    /** independent scroll memory per channel so switching tabs never clobbers another channel. */
    val positionsByCategory: Map<String, ListPosition> = emptyMap(),
    /** reading position of [selectedArticleId]; null until the reader reported one. */
    val anchor: ReadingAnchor? = null,
) {
    fun listPositionFor(targetCategory: String): ListPosition =
        positionsByCategory[targetCategory]
            ?: if (targetCategory == category) list else ListPosition()
}

enum class BackOutcome {
    /** Nothing open in the reading flow — let navigation / the system handle it. */
    NOT_HANDLED,

    /** Single pane: reader closes, the list comes back at its previous scroll position. */
    CLOSE_READER_TO_LIST,

    /** Two panes: the detail clears to the empty state; the list keeps its position. */
    CLEAR_DETAIL,
}

object ReadingSessionReducer {

    fun select(session: ReadingSession, articleId: Long): ReadingSession {
        if (session.selectedArticleId == articleId) return session
        val preserved = if (session.list != ListPosition() || session.category in session.positionsByCategory) {
            session.positionsByCategory + (session.category to session.list)
        } else session.positionsByCategory
        return session.copy(
            selectedArticleId = articleId,
            openedFromCategory = session.category,
            positionsByCategory = preserved,
            anchor = null,
        )
    }

    fun backOutcome(session: ReadingSession, mode: PaneMode): BackOutcome = when {
        session.selectedArticleId == null -> BackOutcome.NOT_HANDLED
        mode == PaneMode.SINGLE -> BackOutcome.CLOSE_READER_TO_LIST
        else -> BackOutcome.CLEAR_DETAIL
    }

    fun back(session: ReadingSession, mode: PaneMode): ReadingSession =
        when (backOutcome(session, mode)) {
            BackOutcome.NOT_HANDLED -> session
            BackOutcome.CLOSE_READER_TO_LIST -> {
                val returnCat = session.openedFromCategory ?: session.category
                val preserved = if (session.list != ListPosition() || session.category in session.positionsByCategory) {
                    session.positionsByCategory + (session.category to session.list)
                } else session.positionsByCategory
                val returnList = preserved[returnCat]
                    ?: if (returnCat == session.category) session.list else ListPosition()
                session.copy(
                    selectedArticleId = null,
                    openedFromCategory = null,
                    category = returnCat,
                    list = returnList,
                    positionsByCategory = preserved,
                    anchor = null,
                )
            }
            BackOutcome.CLEAR_DETAIL -> session.copy(
                selectedArticleId = null,
                openedFromCategory = null,
                anchor = null,
            )
        }

    /**
     * A changed channel keeps the open article (the reader is independent of the list) and
     * restores that channel's own remembered [ListPosition].
     */
    fun category(session: ReadingSession, category: String): ReadingSession {
        if (session.category == category) return session
        val preserved = if (session.list != ListPosition() || session.category in session.positionsByCategory) {
            session.positionsByCategory + (session.category to session.list)
        } else session.positionsByCategory
        val nextList = preserved[category] ?: ListPosition()
        return session.copy(
            category = category,
            list = nextList,
            positionsByCategory = preserved,
        )
    }

    fun listPosition(session: ReadingSession, index: Int, offset: Int): ReadingSession =
        categoryListPosition(session, session.category, index, offset)

    fun categoryListPosition(
        session: ReadingSession,
        category: String,
        index: Int,
        offset: Int,
    ): ReadingSession {
        val clamped = ListPosition(index.coerceAtLeast(0), offset.coerceAtLeast(0))
        val prevForCat = session.listPositionFor(category)
        val nextMap = session.positionsByCategory + (category to clamped)
        val nextActiveList = if (category == session.category) clamped else session.list
        if (prevForCat == clamped && nextActiveList == session.list && category in session.positionsByCategory) {
            return session
        }
        return session.copy(
            list = nextActiveList,
            positionsByCategory = nextMap,
        )
    }

    /** Reports from a reader that is no longer the selected article are ignored. */
    fun anchor(session: ReadingSession, articleId: Long, anchor: ReadingAnchor): ReadingSession =
        if (session.selectedArticleId != articleId || session.anchor == anchor) session
        else session.copy(anchor = anchor)

    // ---- flat key/value form used by SavedStateHandle (primitives only, Bundle-safe) ----

    private const val K_SELECTED = "fold.selected"
    private const val K_CATEGORY = "fold.category"
    private const val K_OPENED_CATEGORY = "fold.openedCategory"
    private const val K_LIST_INDEX = "fold.listIndex"
    private const val K_LIST_OFFSET = "fold.listOffset"
    private const val K_CATEGORY_POSITIONS = "fold.categoryPositions"
    private const val K_ANCHOR_BLOCK = "fold.anchorBlock"
    private const val K_ANCHOR_WITHIN = "fold.anchorWithin"
    private const val K_ANCHOR_PAGE = "fold.anchorPage"

    val KEYS = listOf(
        K_SELECTED,
        K_CATEGORY,
        K_OPENED_CATEGORY,
        K_LIST_INDEX,
        K_LIST_OFFSET,
        K_CATEGORY_POSITIONS,
        K_ANCHOR_BLOCK,
        K_ANCHOR_WITHIN,
        K_ANCHOR_PAGE,
    )

    internal fun encodePositions(map: Map<String, ListPosition>): String =
        map.entries
            .filter { (k, _) -> k.isNotBlank() && !k.contains(';') && !k.contains(':') }
            .sortedBy { it.key }
            .joinToString(";") { (k, v) -> "$k:${v.index}:${v.offset}" }

    internal fun decodePositions(raw: String?): Map<String, ListPosition> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, ListPosition>()
        for (part in raw.split(';')) {
            val tokens = part.split(':')
            if (tokens.size != 3) continue
            val cat = tokens[0].trim()
            val idx = tokens[1].toIntOrNull()?.coerceAtLeast(0) ?: continue
            val off = tokens[2].toIntOrNull()?.coerceAtLeast(0) ?: continue
            if (cat.isNotEmpty()) out[cat] = ListPosition(idx, off)
        }
        return out
    }

    fun toMap(s: ReadingSession): Map<String, Any?> {
        val mergedPositions = if (s.list != ListPosition() || s.category in s.positionsByCategory) {
            s.positionsByCategory + (s.category to s.list)
        } else s.positionsByCategory
        return mapOf(
            K_SELECTED to (s.selectedArticleId ?: -1L),
            K_CATEGORY to s.category,
            K_OPENED_CATEGORY to (s.openedFromCategory ?: ""),
            K_LIST_INDEX to s.list.index,
            K_LIST_OFFSET to s.list.offset,
            K_CATEGORY_POSITIONS to encodePositions(mergedPositions),
            K_ANCHOR_BLOCK to (s.anchor?.blockIndex ?: Int.MIN_VALUE),
            K_ANCHOR_WITHIN to (s.anchor?.withinBlock ?: 0f),
            K_ANCHOR_PAGE to (s.anchor?.pageFraction ?: 0f),
        )
    }

    fun fromMap(get: (String) -> Any?): ReadingSession {
        val selected = (get(K_SELECTED) as? Long)?.takeIf { it >= 0 }
        val category = (get(K_CATEGORY) as? String)?.takeIf { it.isNotBlank() } ?: "all"
        val openedFrom = if (selected != null) {
            (get(K_OPENED_CATEGORY) as? String)?.takeIf { it.isNotBlank() }
        } else null
        val fallbackList = ListPosition(
            index = (get(K_LIST_INDEX) as? Int ?: 0).coerceAtLeast(0),
            offset = (get(K_LIST_OFFSET) as? Int ?: 0).coerceAtLeast(0),
        )
        val decodedMap = decodePositions(get(K_CATEGORY_POSITIONS) as? String)
        val activeList = decodedMap[category] ?: fallbackList
        val finalMap = if (activeList != ListPosition() && category !in decodedMap) {
            decodedMap + (category to activeList)
        } else decodedMap
        val block = get(K_ANCHOR_BLOCK) as? Int
        val anchor = if (selected != null && block != null && block != Int.MIN_VALUE) {
            ReadingAnchor(
                blockIndex = block,
                withinBlock = (get(K_ANCHOR_WITHIN) as? Float ?: 0f).coerceIn(0f, 1f),
                pageFraction = (get(K_ANCHOR_PAGE) as? Float ?: 0f).coerceIn(0f, 1f),
            )
        } else null
        return ReadingSession(
            selectedArticleId = selected,
            category = category,
            openedFromCategory = openedFrom,
            list = activeList,
            positionsByCategory = finalMap,
            anchor = anchor,
        )
    }
}

/**
 * Maps a scroll offset to a reflow-proof [ReadingAnchor] and back.
 *
 * Folding changes the reader width, so text re-wraps and every pixel offset moves. Anchoring
 * to "paragraph N, x% into it" lands on the same sentence after the re-wrap.
 *
 * @param blocks top/height of each body block in the scroll content's coordinate space, by
 *   block index. Missing entries (not laid out) are skipped.
 */
data class BlockBox(val index: Int, val top: Int, val height: Int)

object ReadingAnchorMath {

    fun anchorFor(scroll: Int, maxScroll: Int, bodyTop: Int, blocks: List<BlockBox>): ReadingAnchor {
        val page = if (maxScroll > 0) (scroll.toFloat() / maxScroll).coerceIn(0f, 1f) else 0f
        if (blocks.isEmpty() || scroll < bodyTop) {
            val within = if (bodyTop > 0) (scroll.toFloat() / bodyTop).coerceIn(0f, 1f) else 0f
            return ReadingAnchor(blockIndex = -1, withinBlock = within, pageFraction = page)
        }
        val sorted = blocks.sortedBy { it.top }
        val hit = sorted.lastOrNull { it.top <= scroll } ?: sorted.first()
        val within = if (hit.height > 0) ((scroll - hit.top).toFloat() / hit.height).coerceIn(0f, 1f) else 0f
        return ReadingAnchor(blockIndex = hit.index, withinBlock = within, pageFraction = page)
    }

    /**
     * Target scroll for [anchor] in the current layout, or null when the anchored block is not
     * laid out yet (the caller retries on the next layout pass).
     */
    fun offsetFor(anchor: ReadingAnchor, maxScroll: Int, bodyTop: Int, blocks: List<BlockBox>): Int? {
        val raw = when {
            anchor.blockIndex < 0 -> if (bodyTop > 0) (anchor.withinBlock * bodyTop).toInt() else 0
            blocks.isEmpty() -> (anchor.pageFraction * maxScroll).toInt()
            else -> {
                val box = blocks.firstOrNull { it.index == anchor.blockIndex } ?: return null
                box.top + (anchor.withinBlock * box.height).toInt()
            }
        }
        return raw.coerceIn(0, maxScroll.coerceAtLeast(0))
    }
}
