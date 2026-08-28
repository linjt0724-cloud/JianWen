package com.ljt.news

import com.ljt.news.ui.mine.MineViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V035MineLayoutTest {

    @Test
    fun `four mine cards are rendered as exactly two complete rows`() {
        val cards = MineViewModel.buildCards(
            MineViewModel.Section.entries,
            MineViewModel.Section.entries.associateWith { 1 },
            MineViewModel.Section.FAVORITES,
        )
        val rows = MineViewModel.cardRows(cards)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.size == 2 })
        assertEquals(
            listOf(MineViewModel.Section.FAVORITES, MineViewModel.Section.READ_LATER),
            rows.first().map { it.section },
        )
        assertEquals(
            listOf(MineViewModel.Section.HISTORY, MineViewModel.Section.NOTED),
            rows.last().map { it.section },
        )
    }
}
