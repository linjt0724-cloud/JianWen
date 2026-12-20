package com.ljt.news

import com.ljt.news.ui.reader.ReaderAppearance
import com.ljt.news.ui.reader.ReaderThemeOption
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderAppearanceTest {

    @Test
    fun `font scale clamping and stepping stay within bounds`() {
        assertEquals(0, ReaderAppearance.clampFontScale(-5))
        assertEquals(0, ReaderAppearance.clampFontScale(0))
        assertEquals(1, ReaderAppearance.clampFontScale(1))
        assertEquals(2, ReaderAppearance.clampFontScale(2))
        assertEquals(2, ReaderAppearance.clampFontScale(9))

        assertEquals(0, ReaderAppearance.stepFontScale(0, -1))
        assertEquals(1, ReaderAppearance.stepFontScale(0, 1))
        assertEquals(2, ReaderAppearance.stepFontScale(1, 1))
        assertEquals(2, ReaderAppearance.stepFontScale(2, 1))
    }

    @Test
    fun `font scale factor and percent map expected presets`() {
        assertEquals(0.875f, ReaderAppearance.fontScaleFactor(0), 0.0001f)
        assertEquals(1.0f, ReaderAppearance.fontScaleFactor(1), 0.0001f)
        assertEquals(1.15f, ReaderAppearance.fontScaleFactor(2), 0.0001f)
        assertEquals(88, ReaderAppearance.fontScalePercent(0))
        assertEquals(100, ReaderAppearance.fontScalePercent(1))
        assertEquals(115, ReaderAppearance.fontScalePercent(2))
    }

    @Test
    fun `themeFromStorage parses valid keys case-insensitively and falls back to SYSTEM`() {
        assertEquals(ReaderThemeOption.SYSTEM, ReaderAppearance.themeFromStorage(null))
        assertEquals(ReaderThemeOption.SYSTEM, ReaderAppearance.themeFromStorage(""))
        assertEquals(ReaderThemeOption.SYSTEM, ReaderAppearance.themeFromStorage("unknown"))
        assertEquals(ReaderThemeOption.LIGHT, ReaderAppearance.themeFromStorage("light"))
        assertEquals(ReaderThemeOption.SEPIA, ReaderAppearance.themeFromStorage(" SEPIA "))
        assertEquals(ReaderThemeOption.DARK, ReaderAppearance.themeFromStorage("Dark"))
    }
}
