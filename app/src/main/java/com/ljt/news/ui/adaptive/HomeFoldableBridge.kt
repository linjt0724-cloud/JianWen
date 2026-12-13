package com.ljt.news.ui.adaptive

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/**
 * Single low-conflict integration contract between the foldable shell ([FoldableListDetail] +
 * [ReadingSessionViewModel]) and the Home page (whether the public baseline or the incoming
 * 「晨报纸墨」homepage + channel horizontal pager).
 *
 * Keeping all four integration concerns behind one optional bridge parameter lets the homepage
 * evolve its header, cards, pager, and image cache independently:
 *  1. Selected article highlight & open callback ([selectedArticleId], [onOpenArticle])
 *  2. Active channel synchronization ([category], [onCategoryChanged])
 *  3. Per-channel list scroll restoration ([listPositionFor], [onListPositionChanged])
 *  4. Left-pane-exclusive horizontal channel swipe ([enableFallbackChannelSwipe],
 *     [LeftPaneGestureBoundary], [leftPaneChannelSwipe])
 */
@Stable
data class HomeFoldableBridge(
    val paneMode: PaneMode = PaneMode.SINGLE,
    val selectedArticleId: Long? = null,
    val category: String = "all",
    /**
     * Set to `false` once the incoming homepage brings its own `HorizontalPager`, so gestures are
     * handled solely by that pager inside [LeftPaneGestureBoundary] without double-detection.
     */
    val enableFallbackChannelSwipe: Boolean = true,
    val onOpenArticle: (Long) -> Unit = {},
    val onCategoryChanged: (String) -> Unit = {},
    val listPositionFor: (String) -> ListPosition = { ListPosition() },
    val onListPositionChanged: (category: String, index: Int, offset: Int) -> Unit = { _, _, _ -> },
)

/**
 * Pure, unit-testable rules for left-pane-exclusive channel horizontal swipe:
 * - Never intercepts touches starting inside [EDGE_BACK_GUARD_DP] of either edge (preserves
 *   system predictive-back / edge gestures).
 * - Requires strict horizontal dominance ([HORIZONTAL_DOMINANCE_RATIO]) so vertical list scrolling
 *   is never misrecognized as switching channels.
 */
object ChannelSwipeDecision {
    const val EDGE_BACK_GUARD_DP = 28f
    const val MIN_SWIPE_DISTANCE_DP = 56f
    const val HORIZONTAL_DOMINANCE_RATIO = 1.75f

    fun isInEdgeGuard(startXDp: Float, paneWidthDp: Float): Boolean =
        paneWidthDp <= EDGE_BACK_GUARD_DP * 2f ||
            startXDp < EDGE_BACK_GUARD_DP ||
            startXDp > (paneWidthDp - EDGE_BACK_GUARD_DP)

    fun isHorizontalDominant(dxDp: Float, dyDp: Float): Boolean =
        abs(dxDp) >= abs(dyDp) * HORIZONTAL_DOMINANCE_RATIO

    /**
     * @return the next/previous channel ID when a completed drag qualifies as a channel swipe,
     *   or `null` when it should be ignored (edge back zone, vertical scroll, short drag, or
     *   already at the first/last tab).
     */
    fun targetCategory(
        tabs: List<String>,
        currentCategory: String,
        startXDp: Float,
        paneWidthDp: Float,
        totalDxDp: Float,
        totalDyDp: Float,
    ): String? {
        if (tabs.size <= 1) return null
        if (isInEdgeGuard(startXDp, paneWidthDp)) return null
        if (abs(totalDxDp) < MIN_SWIPE_DISTANCE_DP) return null
        if (!isHorizontalDominant(totalDxDp, totalDyDp)) return null
        val index = tabs.indexOf(currentCategory)
        if (index < 0) return null
        // Drag left (dx < 0) -> next tab; drag right (dx > 0) -> previous tab
        val nextIndex = if (totalDxDp < 0f) index + 1 else index - 1
        return tabs.getOrNull(nextIndex)
    }
}

/**
 * Confines any inner horizontal pager / swipe gesture strictly to the left list pane:
 * - Clips pointer bounds to the left pane so touches in the right reader pane never enter it.
 * - Absorbs unconsumed horizontal nested-scroll and fling leftovers at the left-pane boundary,
 *   while leaving vertical scroll 100% untouched.
 */
@Composable
fun LeftPaneGestureBoundary(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val horizontalSink = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = Offset(available.x, 0f)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                Velocity(available.x, 0f)
        }
    }
    Box(
        modifier = modifier
            .clipToBounds()
            .nestedScroll(horizontalSink)
            .testTag(FoldTestTags.LEFT_SWIPE_BOUNDARY),
    ) {
        content()
    }
}

/**
 * Lightweight channel horizontal-swipe modifier for the list pane before a full `HorizontalPager`
 * is merged. Automatically becomes a no-op when [enabled] is `false`.
 */
fun Modifier.leftPaneChannelSwipe(
    enabled: Boolean,
    tabs: List<String>,
    currentCategory: String,
    onSelectCategory: (String) -> Unit,
): Modifier {
    if (!enabled || tabs.size <= 1) return this
    return this.pointerInput(tabs, currentCategory) {
        val slopPx = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val density = this.density
            val paneWidthDp = size.width / density
            val startXDp = down.position.x / density
            if (ChannelSwipeDecision.isInEdgeGuard(startXDp, paneWidthDp)) return@awaitEachGesture

            var totalDxPx = 0f
            var totalDyPx = 0f
            var lockedHorizontal = false
            var rejectedAsVertical = false

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                totalDxPx += delta.x
                totalDyPx += delta.y

                if (!lockedHorizontal && !rejectedAsVertical) {
                    val absX = abs(totalDxPx)
                    val absY = abs(totalDyPx)
                    if (absY > slopPx && !ChannelSwipeDecision.isHorizontalDominant(absX, absY)) {
                        rejectedAsVertical = true
                    } else if (absX > slopPx && ChannelSwipeDecision.isHorizontalDominant(absX, absY)) {
                        lockedHorizontal = true
                    }
                }
                if (lockedHorizontal) {
                    change.consume()
                }
            }

            if (lockedHorizontal && !rejectedAsVertical) {
                val target = ChannelSwipeDecision.targetCategory(
                    tabs = tabs,
                    currentCategory = currentCategory,
                    startXDp = startXDp,
                    paneWidthDp = paneWidthDp,
                    totalDxDp = totalDxPx / density,
                    totalDyDp = totalDyPx / density,
                )
                if (target != null) onSelectCategory(target)
            }
        }
    }
}

/**
 * Remembers a [LazyListState] for [category] backed by [HomeFoldableBridge] per-channel scroll
 * memory. Guards against transient empty or previous-category emissions so asynchronous Room
 * queries never clamp and overwrite a channel's saved scroll offset with `(0, 0)`.
 */
@Composable
fun rememberBridgedChannelListState(
    category: String,
    itemCount: Int,
    itemsMatchCategory: Boolean,
    bridge: HomeFoldableBridge?,
): LazyListState = key(category) {
    val saved = remember(category) { bridge?.listPositionFor?.invoke(category) ?: ListPosition() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = saved.index.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = saved.offset.coerceAtLeast(0),
    )
    val latestBridge by rememberUpdatedState(bridge)
    val readyForCategory = itemCount > 0 && itemsMatchCategory
    val latestReady by rememberUpdatedState(readyForCategory)
    var initialRestored by remember(category) {
        mutableStateOf(saved == ListPosition())
    }

    LaunchedEffect(category, readyForCategory, itemCount) {
        if (!readyForCategory) return@LaunchedEffect
        if (!initialRestored) {
            val targetIndex = saved.index.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
            if (listState.firstVisibleItemIndex != targetIndex ||
                listState.firstVisibleItemScrollOffset != saved.offset
            ) {
                listState.scrollToItem(targetIndex, saved.offset.coerceAtLeast(0))
            }
            initialRestored = true
        }
    }

    LaunchedEffect(category, listState, initialRestored) {
        if (!initialRestored) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                if (latestReady) {
                    latestBridge?.onListPositionChanged?.invoke(category, index, offset)
                }
            }
    }
    listState
}
