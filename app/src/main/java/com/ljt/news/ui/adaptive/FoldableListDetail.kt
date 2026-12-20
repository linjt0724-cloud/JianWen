package com.ljt.news.ui.adaptive

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

object FoldTestTags {
    const val LIST_PANE = "fold_list_pane"
    const val LEFT_SWIPE_BOUNDARY = "fold_left_swipe_boundary"
    const val DETAIL_PANE = "fold_detail_pane"
    const val EMPTY_PANE = "fold_empty_pane"
    const val READER_LAYER = "fold_reader_layer"
    const val HINGE_GAP = "fold_hinge_gap"
}

/**
 * List ⇄ reader container used by the home reading flow.
 *
 * - [PaneMode.SINGLE]: the list stays composed underneath; the reader slides over it. The list
 *   therefore keeps its exact scroll position and is revealed live under a predictive back
 *   swipe. It is hidden from accessibility while covered.
 * - [PaneMode.LIST_DETAIL]: list on the left, reader (or [empty]) on the right. The split line
 *   snaps to a vertical crease; an occluding hinge becomes a gap.
 * - Back (button, gesture, predictive swipe) closes the reader / clears the detail instead of
 *   leaving the app; when nothing is open the handler is disabled and back falls through.
 * - [reducedMotion] removes every transition (state changes are instant).
 *
 * Pure UI: content comes in via slots so it can be exercised with fake data in tests.
 */
@Composable
fun FoldableListDetail(
    mode: PaneMode,
    selectedId: Long?,
    reducedMotion: Boolean,
    fold: WindowFold?,
    onBack: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable (articleId: Long, twoPane: Boolean) -> Unit,
    empty: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    var areaLeftPx by remember { mutableFloatStateOf(0f) }
    val backProgress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    // A new article always starts un-dragged.
    LaunchedEffect(selectedId) { if (selectedId != null) backProgress.snapTo(0f) }

    PredictiveBackHandler(enabled = selectedId != null) { events ->
        try {
            events.collect { e -> if (!reducedMotion) backProgress.snapTo(e.progress) }
            onBack()
        } catch (e: CancellationException) {
            scope.launch { backProgress.animateTo(0f, tween(if (reducedMotion) 0 else 160)) }
            throw e
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { areaLeftPx = it.positionInWindow().x },
    ) {
        val density = LocalDensity.current.density
        val localFold = fold?.toLocal(areaLeftPx, density)
        val spec = AdaptiveLayoutPolicy.spec(mode, maxWidth.value, localFold)

        if (spec.mode == PaneMode.LIST_DETAIL) {
            Row(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .width(spec.listWidthDp.dp)
                        .fillMaxHeight()
                        .testTag(FoldTestTags.LIST_PANE),
                ) {
                    LeftPaneGestureBoundary(Modifier.fillMaxSize()) { list() }
                }
                if (spec.gapDp > 0f) {
                    Spacer(
                        Modifier
                            .width(spec.gapDp.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag(FoldTestTags.HINGE_GAP),
                    )
                } else {
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                        .testTag(FoldTestTags.DETAIL_PANE),
                ) {
                    if (selectedId != null) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val p = backProgress.value
                                    alpha = 1f - 0.35f * p
                                    translationX = p * 32.dp.toPx()
                                },
                        ) { key(selectedId) { detail(selectedId, true) } }
                    } else {
                        Box(Modifier.fillMaxSize().testTag(FoldTestTags.EMPTY_PANE)) { empty() }
                    }
                }
            }
        } else {
            SinglePane(selectedId, reducedMotion, { backProgress.value }, list, detail)
        }
    }
}

@Composable
private fun SinglePane(
    selectedId: Long?,
    reducedMotion: Boolean,
    backProgressProvider: () -> Float,
    list: @Composable () -> Unit,
    detail: @Composable (articleId: Long, twoPane: Boolean) -> Unit,
) {
    var lastId by remember { mutableStateOf(selectedId) }
    if (selectedId != null) lastId = selectedId
    val readerOpen = selectedId != null
    val visibleState = remember { MutableTransitionState(readerOpen) }
    visibleState.targetState = readerOpen
    val readerAnimating = !visibleState.isIdle
    val isBackIdle by remember(backProgressProvider) { derivedStateOf { backProgressProvider() == 0f } }
    // While the reader fully covers the list, skip drawing it and hide it from TalkBack.
    val listCovered = readerOpen && isBackIdle && !readerAnimating

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .testTag(FoldTestTags.LIST_PANE)
                .graphicsLayer { alpha = if (listCovered) 0f else 1f }
                .then(if (listCovered) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            LeftPaneGestureBoundary(Modifier.fillMaxSize()) { list() }
        }

        AnimatedVisibility(
            visibleState = visibleState,
            enter = if (reducedMotion) EnterTransition.None else
                slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 8 } +
                    fadeIn(tween(180)),
            exit = if (reducedMotion) ExitTransition.None else
                slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 4 } +
                    fadeOut(tween(160)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = backProgressProvider()
                        translationX = p * size.width * 0.35f
                        alpha = 1f - 0.2f * p
                    }
                    .background(MaterialTheme.colorScheme.background)
                    .testTag(FoldTestTags.READER_LAYER),
            ) {
                lastId?.let { id -> key(id) { detail(id, false) } }
            }
        }
    }
}
