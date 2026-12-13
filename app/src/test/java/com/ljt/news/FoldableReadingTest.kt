package com.ljt.news

import com.ljt.news.ui.adaptive.AdaptiveLayoutPolicy
import com.ljt.news.ui.adaptive.BackOutcome
import com.ljt.news.ui.adaptive.BlockBox
import com.ljt.news.ui.adaptive.FoldGeometry
import com.ljt.news.ui.adaptive.ListPosition
import com.ljt.news.ui.adaptive.PaneMode
import com.ljt.news.ui.adaptive.ReadingAnchor
import com.ljt.news.ui.adaptive.ReadingAnchorMath
import com.ljt.news.ui.adaptive.ReadingSession
import com.ljt.news.ui.adaptive.ReadingSessionReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Foldable reading candidate verification:
 * - Adaptive pane geometry (narrow, landscape phone, unfolded foldable, crease snapping, hinge gap)
 * - Reading session continuity across fold/unfold, channel switches, system back, and process restore
 * - Reflow-proof reading anchor math across width changes
 */
class FoldableReadingTest {

    // ---- AdaptiveLayoutPolicy ----

    @Test fun `narrow cover screen stays single pane`() {
        val mode = AdaptiveLayoutPolicy.mode(windowWidthDp = 390f, windowHeightDp = 844f)
        assertEquals(PaneMode.SINGLE, mode)
        val spec = AdaptiveLayoutPolicy.spec(mode, availableWidthDp = 390f)
        assertEquals(PaneMode.SINGLE, spec.mode)
        assertEquals(390f, spec.listWidthDp, 0.01f)
        assertEquals(0f, spec.detailWidthDp, 0.01f)
    }

    @Test fun `phone in landscape stays single pane to avoid cramped letterboxes`() {
        val mode = AdaptiveLayoutPolicy.mode(windowWidthDp = 844f, windowHeightDp = 390f)
        assertEquals(PaneMode.SINGLE, mode)
    }

    @Test fun `unfolded foldable enters list-detail with balanced widths`() {
        val mode = AdaptiveLayoutPolicy.mode(windowWidthDp = 840f, windowHeightDp = 720f)
        assertEquals(PaneMode.LIST_DETAIL, mode)
        // Minus ~80dp navigation rail -> 760dp available
        val spec = AdaptiveLayoutPolicy.spec(mode, availableWidthDp = 760f)
        assertEquals(PaneMode.LIST_DETAIL, spec.mode)
        assertFalse(spec.alignedToFold)
        assertEquals(0f, spec.gapDp, 0.01f)
        assertTrue(spec.listWidthDp >= AdaptiveLayoutPolicy.LIST_MIN_DP)
        assertTrue(spec.detailWidthDp >= AdaptiveLayoutPolicy.DETAIL_MIN_DP)
        assertEquals(760f, spec.listWidthDp + spec.detailWidthDp, 0.01f)
    }

    @Test fun `vertical seamless crease snaps split line so body text never straddles fold`() {
        val fold = FoldGeometry(vertical = true, startDp = 360f, endDp = 360f, separating = false)
        val spec = AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, availableWidthDp = 760f, fold = fold)
        assertEquals(PaneMode.LIST_DETAIL, spec.mode)
        assertTrue(spec.alignedToFold)
        assertEquals(360f, spec.listWidthDp, 0.01f)
        assertEquals(0f, spec.gapDp, 0.01f)
        assertEquals(400f, spec.detailWidthDp, 0.01f)
    }

    @Test fun `occluding vertical hinge becomes an empty gap between panes`() {
        val fold = FoldGeometry(vertical = true, startDp = 350f, endDp = 374f, separating = true)
        val spec = AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, availableWidthDp = 780f, fold = fold)
        assertEquals(PaneMode.LIST_DETAIL, spec.mode)
        assertTrue(spec.alignedToFold)
        assertEquals(350f, spec.listWidthDp, 0.01f)
        assertEquals(24f, spec.gapDp, 0.01f)
        assertEquals(406f, spec.detailWidthDp, 0.01f)
    }

    @Test fun `separating fold too narrow for split falls back to single pane`() {
        val fold = FoldGeometry(vertical = true, startDp = 180f, endDp = 200f, separating = true)
        val spec = AdaptiveLayoutPolicy.spec(PaneMode.LIST_DETAIL, availableWidthDp = 640f, fold = fold)
        assertEquals(PaneMode.SINGLE, spec.mode)
    }

    @Test fun `reading column max width keeps comfortable line measure`() {
        assertTrue(AdaptiveLayoutPolicy.READING_MAX_WIDTH_DP in 560f..680f)
    }

    // ---- ReadingSessionReducer ----

    @Test fun `single-pane open then unfold then fold back preserves article, channel, list and anchor`() {
        var s = ReadingSession()
        s = ReadingSessionReducer.category(s, "tech")
        s = ReadingSessionReducer.listPosition(s, index = 7, offset = 120)
        s = ReadingSessionReducer.select(s, 9001L)
        val anchor = ReadingAnchor(blockIndex = 4, withinBlock = 0.5f, pageFraction = 0.42f)
        s = ReadingSessionReducer.anchor(s, 9001L, anchor)

        // Simulate Activity recreation / process death via SavedStateHandle map
        val saved = ReadingSessionReducer.toMap(s)
        val restored = ReadingSessionReducer.fromMap { saved[it] }

        assertEquals(9001L, restored.selectedArticleId)
        assertEquals("tech", restored.category)
        assertEquals(ListPosition(7, 120), restored.list)
        assertEquals(anchor, restored.anchor)
    }

    @Test fun `back in single pane closes reader and keeps list position`() {
        val opened = ReadingSession(
            selectedArticleId = 9001L,
            category = "finance",
            list = ListPosition(index = 5, offset = 64),
            anchor = ReadingAnchor(2, 0.3f, 0.25f),
        )
        assertEquals(BackOutcome.CLOSE_READER_TO_LIST, ReadingSessionReducer.backOutcome(opened, PaneMode.SINGLE))
        val after = ReadingSessionReducer.back(opened, PaneMode.SINGLE)
        assertNull(after.selectedArticleId)
        assertNull(after.anchor)
        assertEquals("finance", after.category)
        assertEquals(ListPosition(5, 64), after.list)
    }

    @Test fun `back in two pane clears detail to empty state without leaving app`() {
        val opened = ReadingSession(selectedArticleId = 9001L, list = ListPosition(3, 40))
        assertEquals(BackOutcome.CLEAR_DETAIL, ReadingSessionReducer.backOutcome(opened, PaneMode.LIST_DETAIL))
        val after = ReadingSessionReducer.back(opened, PaneMode.LIST_DETAIL)
        assertNull(after.selectedArticleId)
        assertEquals(ListPosition(3, 40), after.list)
        // Second back with nothing selected is not consumed -> system / nav handles it
        assertEquals(BackOutcome.NOT_HANDLED, ReadingSessionReducer.backOutcome(after, PaneMode.LIST_DETAIL))
    }

    @Test fun `switching channel keeps open article and stale anchor reports are ignored`() {
        var s = ReadingSessionReducer.select(ReadingSession(), 9001L)
        s = ReadingSessionReducer.category(s, "hot")
        assertEquals(9001L, s.selectedArticleId)
        assertEquals("hot", s.category)

        val stale = ReadingAnchor(blockIndex = 3, withinBlock = 0.5f, pageFraction = 0.4f)
        s = ReadingSessionReducer.anchor(s, articleId = 9999L, anchor = stale)
        assertNull(s.anchor)

        val fresh = ReadingAnchor(blockIndex = 2, withinBlock = 0.25f, pageFraction = 0.2f)
        s = ReadingSessionReducer.anchor(s, articleId = 9001L, anchor = fresh)
        assertEquals(fresh, s.anchor)
    }

    // ---- ReadingAnchorMath ----

    @Test fun `paragraph anchor survives width reflow on fold and unfold`() {
        // Wide layout: 3 blocks of height 100 starting at bodyTop=200
        val wideBlocks = listOf(
            BlockBox(index = 0, top = 200, height = 100),
            BlockBox(index = 1, top = 300, height = 100),
            BlockBox(index = 2, top = 400, height = 100),
        )
        // User is halfway through block 1 (scroll = 350)
        val anchor = ReadingAnchorMath.anchorFor(scroll = 350, maxScroll = 600, bodyTop = 200, blocks = wideBlocks)
        assertEquals(1, anchor.blockIndex)
        assertEquals(0.5f, anchor.withinBlock, 0.01f)

        // Folded narrow layout: text wraps ~2x taller, header is taller too (bodyTop=300)
        val narrowBlocks = listOf(
            BlockBox(index = 0, top = 300, height = 200),
            BlockBox(index = 1, top = 500, height = 200),
            BlockBox(index = 2, top = 700, height = 200),
        )
        val restoredScroll = ReadingAnchorMath.offsetFor(anchor, maxScroll = 1200, bodyTop = 300, blocks = narrowBlocks)
        assertNotNull(restoredScroll)
        // Halfway through block 1 in narrow layout = 500 + 100 = 600
        assertEquals(600, restoredScroll)
    }

    @Test fun `anchor falls back to page fraction when blocks are unavailable`() {
        val anchor = ReadingAnchor(blockIndex = 3, withinBlock = 0.2f, pageFraction = 0.5f)
        val offset = ReadingAnchorMath.offsetFor(anchor, maxScroll = 1000, bodyTop = 200, blocks = emptyList())
        assertEquals(500, offset)
    }
}
