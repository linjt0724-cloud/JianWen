package com.ljt.news

import com.ljt.news.R
import com.ljt.news.ui.mine.MineViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.3 P1 (ISSUE 5): the 2×2 card mapping is pure and unit-testable. */
class V033MineCardsTest {

    private val order = MineViewModel.Section.entries

    @Test
    fun `buildCards - 4 cards in section order with correct counts`() {
        val counts = mapOf(
            MineViewModel.Section.FAVORITES to 3,
            MineViewModel.Section.READ_LATER to 0,
            MineViewModel.Section.HISTORY to 12,
            MineViewModel.Section.NOTED to 1,
        )
        val cards = MineViewModel.buildCards(order, counts, MineViewModel.Section.FAVORITES)
        assertEquals(4, cards.size)
        assertEquals(R.string.mine_section_favorites, cards[0].labelRes)
        assertEquals(3, cards[0].count)
        assertEquals(R.string.mine_section_read_later, cards[1].labelRes)
        assertEquals(0, cards[1].count)
        assertEquals(R.string.mine_section_history, cards[2].labelRes)
        assertEquals(12, cards[2].count)
        assertEquals(R.string.mine_section_noted, cards[3].labelRes)
        assertEquals(1, cards[3].count)
    }

    @Test
    fun `buildCards - selected flag set only on the chosen section`() {
        val cards = MineViewModel.buildCards(order, emptyMap(), MineViewModel.Section.NOTED)
        assertTrue(cards[3].selected)
        assertFalse(cards[0].selected)
        assertFalse(cards[1].selected)
        assertFalse(cards[2].selected)
    }

    @Test
    fun `buildCards - missing count defaults to zero`() {
        val cards = MineViewModel.buildCards(order, emptyMap(), MineViewModel.Section.FAVORITES)
        cards.forEach { assertEquals(0, it.count) }
    }
}
