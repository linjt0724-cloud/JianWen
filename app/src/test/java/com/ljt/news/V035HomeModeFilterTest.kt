package com.ljt.news

import com.ljt.news.ui.home.homeControlPresentation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V035HomeModeFilterTest {

    @Test fun `curated mode and all news are exclusive content modes`() {
        val curated = homeControlPresentation(curatedMode = true, importantOnly = false)
        assertTrue(curated.curatedSelected)
        assertFalse(curated.showsImportanceFilter)
        val all = homeControlPresentation(curatedMode = false, importantOnly = false)
        assertFalse(all.curatedSelected)
        assertTrue(all.showsImportanceFilter)
    }

    @Test fun `importance remains an independent filter state`() {
        val filtered = homeControlPresentation(curatedMode = false, importantOnly = true)
        assertTrue(filtered.showsImportanceFilter)
        assertTrue(filtered.importantSelected)
        // V0.3.6: labels are string-resource ids, resolved by the Composable layer.
        assertTrue(filtered.curatedLabelRes != 0)
        assertTrue(filtered.allNewsLabelRes != 0)
    }
}
