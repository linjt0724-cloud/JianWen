package com.ljt.news

import com.ljt.news.ui.adaptive.ChannelSwipeDecision
import com.ljt.news.ui.adaptive.ListPosition
import com.ljt.news.ui.adaptive.PaneMode
import com.ljt.news.ui.adaptive.ReadingAnchor
import com.ljt.news.ui.adaptive.ReadingSession
import com.ljt.news.ui.adaptive.ReadingSessionReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Targeted tests for the Home × Foldable integration bridge:
 * - Per-channel scroll position isolation & SavedStateHandle serialization
 * - Left-pane horizontal channel swipe rules (edge-back guard, vertical scroll dominance, tab bounds)
 * - Left-pane channel change independence from right-pane open article & anchor
 */
class HomeFoldableBridgeTest {

    private val tabs = listOf("all", "hot", "ai", "tech", "world", "finance")

    @Test fun `per-channel scroll positions survive channel switches and SavedState round-trip`() {
        var s = ReadingSession()
        // Scroll 'all' to (2, 48)
        s = ReadingSessionReducer.categoryListPosition(s, "all", index = 2, offset = 48)
        // Switch to 'tech' -> starts at (0, 0), scroll to (5, 112), select article 9009
        s = ReadingSessionReducer.category(s, "tech")
        assertEquals(ListPosition(0, 0), s.list)
        s = ReadingSessionReducer.categoryListPosition(s, "tech", index = 5, offset = 112)
        s = ReadingSessionReducer.select(s, 9009L)
        val anchor = ReadingAnchor(blockIndex = 3, withinBlock = 0.4f, pageFraction = 0.5f)
        s = ReadingSessionReducer.anchor(s, 9009L, anchor)

        // Unfolded left pane switches to 'finance' and scrolls to (1, 20)
        s = ReadingSessionReducer.category(s, "finance")
        assertEquals(9009L, s.selectedArticleId)
        assertEquals(anchor, s.anchor)
        assertEquals(ListPosition(0, 0), s.list)
        s = ReadingSessionReducer.categoryListPosition(s, "finance", index = 1, offset = 20)

        // Switching back to 'tech' restores (5, 112) untouched
        s = ReadingSessionReducer.category(s, "tech")
        assertEquals(ListPosition(5, 112), s.list)
        assertEquals(ListPosition(2, 48), s.listPositionFor("all"))
        assertEquals(ListPosition(1, 20), s.listPositionFor("finance"))

        // Process death / rotation SavedState map round-trip preserves all three channels + anchor
        val saved = ReadingSessionReducer.toMap(s)
        val restored = ReadingSessionReducer.fromMap { saved[it] }
        assertEquals("tech", restored.category)
        assertEquals(9009L, restored.selectedArticleId)
        assertEquals(anchor, restored.anchor)
        assertEquals(ListPosition(5, 112), restored.list)
        assertEquals(ListPosition(2, 48), restored.listPositionFor("all"))
        assertEquals(ListPosition(5, 112), restored.listPositionFor("tech"))
        assertEquals(ListPosition(1, 20), restored.listPositionFor("finance"))

        // Fold back to single pane & press Back WITHOUT manually switching left pane back ->
        // still returns to origin channel 'tech' at (5, 112)!
        val foldedWhileOnFinance = ReadingSessionReducer.category(restored, "finance")
        val afterDirectFoldBack = ReadingSessionReducer.back(foldedWhileOnFinance, PaneMode.SINGLE)
        assertNull(afterDirectFoldBack.selectedArticleId)
        assertEquals("tech", afterDirectFoldBack.category)
        assertEquals(ListPosition(5, 112), afterDirectFoldBack.list)
        // While finance's own scroll position (1, 20) is also preserved
        assertEquals(ListPosition(1, 20), afterDirectFoldBack.listPositionFor("finance"))
    }

    @Test fun `horizontal swipe inside left pane switches adjacent channels`() {
        // Drag left (-120dp, dy=12dp) from middle of 340dp left pane -> next tab
        assertEquals(
            "world",
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "tech",
                startXDp = 180f,
                paneWidthDp = 340f,
                totalDxDp = -120f,
                totalDyDp = 12f,
            ),
        )
        // Drag right (+120dp, dy=-10dp) -> previous tab
        assertEquals(
            "ai",
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "tech",
                startXDp = 150f,
                paneWidthDp = 340f,
                totalDxDp = 120f,
                totalDyDp = -10f,
            ),
        )
    }

    @Test fun `vertical or diagonal list scroll is never misrecognized as channel switch`() {
        // Fast vertical scroll with slight thumb drift (dx=-70dp, dy=-90dp) -> rejected
        assertNull(
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "tech",
                startXDp = 170f,
                paneWidthDp = 340f,
                totalDxDp = -70f,
                totalDyDp = -90f,
            ),
        )
    }

    @Test fun `edge gestures inside 28dp back zone are never intercepted by channel swipe`() {
        // Left edge predictive back swipe
        assertNull(
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "tech",
                startXDp = 16f,
                paneWidthDp = 340f,
                totalDxDp = 140f,
                totalDyDp = 4f,
            ),
        )
        // Right edge predictive back swipe
        assertNull(
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "tech",
                startXDp = 325f,
                paneWidthDp = 340f,
                totalDxDp = -140f,
                totalDyDp = 4f,
            ),
        )
    }

    @Test fun `swiping past first or last tab returns null cleanly`() {
        assertNull(
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "all",
                startXDp = 160f,
                paneWidthDp = 340f,
                totalDxDp = 130f,
                totalDyDp = 0f,
            ),
        )
        assertNull(
            ChannelSwipeDecision.targetCategory(
                tabs = tabs,
                currentCategory = "finance",
                startXDp = 160f,
                paneWidthDp = 340f,
                totalDxDp = -130f,
                totalDyDp = 0f,
            ),
        )
    }
}
