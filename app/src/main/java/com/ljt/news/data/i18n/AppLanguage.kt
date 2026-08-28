package com.ljt.news.data.i18n

import java.util.Locale

/**
 * V0.3.6 — App UI language (任务书 §6/§15/§16).
 *
 * This is the **UI language only**. It is deliberately decoupled from article content
 * language, feed category IDs, topic sourceIds and every persisted business value
 * (任务书 §7/§9): switching the UI to English must never rewrite stored data.
 *
 * The persisted value is [AppLanguage.storageKey] (a stable, language-neutral string).
 */
enum class AppLanguage(val storageKey: String) {
    /** Follow the device / Android 13+ per-app language setting. */
    SYSTEM("system"),

    /** 简体中文 */
    ZH_CN("zh-CN"),

    /** English */
    EN("en"),
    ;

    companion object {
        fun fromStorage(key: String?): AppLanguage =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

/** Locales the UI is actually translated into. Anything else falls back to [DEFAULT]. */
object SupportedLocales {
    val ZH_CN: Locale = Locale.forLanguageTag("zh-CN")
    val EN: Locale = Locale.forLanguageTag("en")

    /** Non zh / non en systems fall back to English (best default for overseas users). */
    val DEFAULT: Locale = EN

    val ALL: List<Locale> = listOf(ZH_CN, EN)

    /** Values for res/xml/locale_config.xml (Android 13+ system App Language page). */
    val TAGS: List<String> = listOf("zh-CN", "en")
}

/**
 * Language handed to **newly generated** AI content (summary / key points / brief /
 * event review). Existing cached AI output is never rewritten — see task book §24.
 */
enum class AiOutputLanguage { CHINESE, ENGLISH }

/**
 * Pure resolution rules — no Android Context, no mutable global state, fully unit-testable
 * (任务书 §16 + test requirement §28.15/§28.16).
 */
object AppLanguageResolver {

    /** Pick the best supported locale for a device locale list (任务书 §15 "跟随系统"). */
    fun resolveFromSystem(systemLocales: List<Locale>): Locale {
        for (locale in systemLocales) {
            val tag = locale.toLanguageTag()
            if (tag.startsWith("zh")) return SupportedLocales.ZH_CN
            if (tag.startsWith("en")) return SupportedLocales.EN
        }
        return SupportedLocales.DEFAULT
    }

    fun resolve(mode: AppLanguage, systemLocales: List<Locale>): Locale = when (mode) {
        AppLanguage.SYSTEM -> resolveFromSystem(systemLocales)
        AppLanguage.ZH_CN -> SupportedLocales.ZH_CN
        AppLanguage.EN -> SupportedLocales.EN
    }

    /**
     * Locale used to build AI generation prompts. Derived from the *resolved* UI locale, so
     * "Follow system" honours the real device language (任务书 §23).
     */
    fun aiOutputLanguage(resolved: Locale): AiOutputLanguage =
        if (resolved.toLanguageTag().startsWith("zh")) AiOutputLanguage.CHINESE
        else AiOutputLanguage.ENGLISH

    fun aiOutputLanguage(mode: AppLanguage, systemLocales: List<Locale>): AiOutputLanguage =
        aiOutputLanguage(resolve(mode, systemLocales))
}
