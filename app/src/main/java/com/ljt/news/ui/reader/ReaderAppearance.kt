package com.ljt.news.ui.reader

/**
 * Pure Kotlin helper for reader appearance controls (font size & reading theme).
 * Shared between ReaderScreen's quick appearance sheet and SettingsScreen.
 */
enum class ReaderThemeOption(val storageKey: String) {
    SYSTEM("system"),
    LIGHT("light"),
    SEPIA("sepia"),
    DARK("dark"),
}

object ReaderAppearance {
    const val FONT_SCALE_MIN = 0
    const val FONT_SCALE_DEFAULT = 1
    const val FONT_SCALE_MAX = 2

    fun clampFontScale(value: Int): Int = value.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)

    fun stepFontScale(current: Int, delta: Int): Int = clampFontScale(current + delta)

    fun fontScaleFactor(scale: Int): Float = when (clampFontScale(scale)) {
        0 -> 0.875f
        2 -> 1.15f
        else -> 1.0f
    }

    fun fontScalePercent(scale: Int): Int = when (clampFontScale(scale)) {
        0 -> 88
        2 -> 115
        else -> 100
    }

    fun themeFromStorage(raw: String?): ReaderThemeOption {
        val normalized = raw?.trim()?.lowercase() ?: return ReaderThemeOption.SYSTEM
        return ReaderThemeOption.entries.firstOrNull { it.storageKey == normalized }
            ?: ReaderThemeOption.SYSTEM
    }
}
