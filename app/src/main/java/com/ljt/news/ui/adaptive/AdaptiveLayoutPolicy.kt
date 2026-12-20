package com.ljt.news.ui.adaptive

/**
 * Foldable reading candidate: pure pane geometry, no Android types so it is unit-testable.
 *
 * All values are in dp. A [FoldGeometry] is already translated into the coordinate space of
 * the area being split (e.g. the window minus a navigation rail).
 */
data class FoldGeometry(
    /** true = the crease runs top-to-bottom (book posture / unfolded book-style foldable). */
    val vertical: Boolean,
    /** left edge of the crease/hinge in the split area's local dp coordinates. */
    val startDp: Float,
    /** right edge; equals [startDp] for a seamless (non-occluding) fold. */
    val endDp: Float,
    /** half-opened or a physical hinge — content must not straddle it. */
    val separating: Boolean,
)

enum class PaneMode { SINGLE, LIST_DETAIL }

data class PaneSpec(
    val mode: PaneMode,
    val listWidthDp: Float,
    /** gap reserved for an occluding hinge; 0 for a seamless crease. */
    val gapDp: Float,
    val detailWidthDp: Float,
    /** true when the split line was snapped to the crease. */
    val alignedToFold: Boolean,
)

object AdaptiveLayoutPolicy {
    /** Material "medium" width — unfolded book-style foldables are 673–900dp wide. */
    const val MIN_TWO_PANE_WIDTH_DP = 600f

    /** Phones in landscape (≈360–430dp tall) stay single-pane: two panes would be letterboxes. */
    const val MIN_TWO_PANE_HEIGHT_DP = 480f

    const val LIST_MIN_DP = 280f
    const val LIST_PREFERRED_FRACTION = 0.38f
    const val LIST_MAX_DP = 420f
    const val DETAIL_MIN_DP = 320f

    /**
     * Comfortable reading measure: 640dp minus 2×20dp padding ≈ 37 CJK glyphs at 16sp,
     * ≈ 32 at the largest in-app reader size. The page is never stretched beyond this.
     */
    const val READING_MAX_WIDTH_DP = 640f

    /** Window-level decision (also drives rail vs. bottom bar in AppRoot). */
    fun mode(windowWidthDp: Float, windowHeightDp: Float): PaneMode =
        if (windowWidthDp >= MIN_TWO_PANE_WIDTH_DP && windowHeightDp >= MIN_TWO_PANE_HEIGHT_DP) {
            PaneMode.LIST_DETAIL
        } else {
            PaneMode.SINGLE
        }

    /**
     * Split [availableWidthDp] into list + detail. When a vertical crease is present the split
     * line snaps to it (so no line of body text runs across the fold) as long as both panes
     * keep a usable width; an occluding hinge becomes an empty gap.
     */
    fun spec(mode: PaneMode, availableWidthDp: Float, fold: FoldGeometry? = null): PaneSpec {
        if (mode == PaneMode.SINGLE || availableWidthDp < LIST_MIN_DP + DETAIL_MIN_DP) {
            return single(availableWidthDp)
        }
        if (fold != null && fold.vertical) {
            val list = fold.startDp
            val gap = (fold.endDp - fold.startDp).coerceAtLeast(0f)
            val detail = availableWidthDp - fold.endDp
            if (list >= LIST_MIN_DP && detail >= DETAIL_MIN_DP) {
                return PaneSpec(PaneMode.LIST_DETAIL, list, gap, detail, alignedToFold = true)
            }
            val intersects = fold.endDp > 0f && fold.startDp < availableWidthDp
            if (fold.separating && intersects) {
                // A half-open / hinged device whose crease cannot host the split: never put
                // reading content across it — fall back to one pane on the larger side.
                return single(availableWidthDp)
            }
        }
        var list = (availableWidthDp * LIST_PREFERRED_FRACTION).coerceIn(LIST_MIN_DP, LIST_MAX_DP)
        if (availableWidthDp - list < DETAIL_MIN_DP) list = availableWidthDp - DETAIL_MIN_DP
        return PaneSpec(PaneMode.LIST_DETAIL, list, 0f, availableWidthDp - list, alignedToFold = false)
    }

    private fun single(width: Float) = PaneSpec(PaneMode.SINGLE, width, 0f, 0f, alignedToFold = false)
}
