package com.ljt.news.data.i18n

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * V0.3.6 — applies the user's UI language to an Activity context.
 *
 * Implementation notes (任务书 §16):
 *  - Uses `Context.createConfigurationContext()` + `Configuration.setLocales()`, i.e. the
 *    official per-context configuration override. It does **not** call the deprecated
 *    `Resources.updateConfiguration()` and it does **not** keep a mutable global Locale
 *    singleton — the single source of truth stays the persisted preference (DataStore).
 *  - `MainActivity` is a plain `ComponentActivity` (no AppCompat), so the AppCompatDelegate
 *    per-app locale helper is unavailable without a theme/Activity rewrite. Per-context
 *    wrapping is the matching official mechanism for this architecture and behaves
 *    identically on API 26 → 35.
 *  - "Follow system" leaves the base context untouched, so a device language change (or an
 *    Android 13+ per-app language change made in system settings) is honoured automatically.
 */
object AppLocaleManager {

    /** Wrap [base] so every resource lookup in it — including Compose `stringResource` — uses [locale]. */
    fun wrap(base: Context, locale: Locale): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /**
     * Resolve the persisted setting into a context.
     * Returns [base] untouched when the mode is [AppLanguage.SYSTEM].
     */
    fun attach(base: Context, mode: AppLanguage, systemLocales: List<Locale>): Context {
        if (mode == AppLanguage.SYSTEM) return base
        return wrap(base, AppLanguageResolver.resolve(mode, systemLocales))
    }

    /** Device locales, newest API shape with a safe fallback for API < 24 (minSdk is 26). */
    fun systemLocales(context: Context): List<Locale> {
        val list = context.resources.configuration.locales
        if (list.isEmpty) return listOf(Locale.getDefault())
        val out = ArrayList<Locale>(list.size())
        for (i in 0 until list.size()) out.add(list[i])
        return out
    }
}
