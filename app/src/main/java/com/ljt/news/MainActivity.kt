package com.ljt.news

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.data.i18n.AppLocaleManager
import com.ljt.news.debug.FoldableFixtureHarness
import com.ljt.news.ui.nav.AppRoot
import com.ljt.news.ui.theme.NewsTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    /**
     * V0.3.6: apply the persisted app UI language before any resource is resolved.
     *
     * The preference is the single source of truth — there is no mutable global Locale.
     * "Follow system" leaves the base context untouched, so device language changes (and
     * Android 13+ per-app language changes made in system settings) keep working without
     * needing an app restart.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            AppLocaleManager.attach(
                base = newBase,
                mode = readLanguage(),
                systemLocales = AppLocaleManager.systemLocales(newBase),
            ),
        )
    }

    /**
     * One synchronous DataStore read at Activity attach time. The preferences file is a few
     * hundred bytes and DataStore reads it on its own IO dispatcher, so the block is
     * negligible; the timeout guarantees startup can never be stuck on it.
     */
    private fun readLanguage(): AppLanguage {
        if (!NewsGraph.isInitialized) return AppLanguage.SYSTEM
        return runCatching {
            runBlocking { withTimeoutOrNull(2_000) { NewsGraph.settingsRepository.appLanguageOnce() } }
        }.getOrNull() ?: AppLanguage.SYSTEM
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // V0.2 fix: auto status-bar icon appearance for light/dark themes
        enableEdgeToEdge()
        val fixture = FoldableFixtureHarness.prepare(intent, isFirstCreate = savedInstanceState == null)
        setContent {
            NewsTheme(darkTheme = fixture.darkOverride ?: isSystemInDarkTheme()) {
                AppRoot(
                    initialArticleId = fixture.initialArticleId,
                    initialCategory = fixture.initialCategory,
                    forceReducedMotion = fixture.forceReducedMotion,
                )
            }
        }
    }
}
