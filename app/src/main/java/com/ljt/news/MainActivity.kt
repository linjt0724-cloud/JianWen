package com.ljt.news

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.data.i18n.AppLocaleManager
import com.ljt.news.data.repo.SettingsRepository
import com.ljt.news.debug.FoldableFixtureHarness
import com.ljt.news.ui.nav.AppRoot
import com.ljt.news.ui.theme.NewsTheme
import com.ljt.news.work.Notifications

class MainActivity : ComponentActivity() {

    private var pendingNotificationArticleId by mutableStateOf<Long?>(null)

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
                mode = readLanguage(newBase),
                systemLocales = AppLocaleManager.systemLocales(newBase),
            ),
        )
    }

    /**
     * Synchronous read from the lightweight SharedPreferences locale mirror so cold start
     * never blocks the main thread on DataStore via runBlocking. First launch after upgrading
     * from a version without the mirror safely falls back to [AppLanguage.SYSTEM] until
     * [com.ljt.news.NewsApp] populates the mirror in the background.
     */
    private fun readLanguage(base: Context): AppLanguage =
        SettingsRepository.readMirroredLanguage(base) ?: AppLanguage.SYSTEM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // V0.2 fix: auto status-bar icon appearance for light/dark themes
        enableEdgeToEdge()
        val fixture = FoldableFixtureHarness.prepare(intent, isFirstCreate = savedInstanceState == null)
        if (fixture.initialArticleId == null && savedInstanceState == null) {
            pendingNotificationArticleId = extractNotificationArticleId(intent)
        }
        setContent {
            NewsTheme(darkTheme = fixture.darkOverride ?: isSystemInDarkTheme()) {
                AppRoot(
                    initialArticleId = fixture.initialArticleId ?: pendingNotificationArticleId,
                    initialCategory = fixture.initialCategory,
                    forceReducedMotion = fixture.forceReducedMotion,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractNotificationArticleId(intent)?.let { pendingNotificationArticleId = it }
    }

    private fun extractNotificationArticleId(intent: Intent?): Long? =
        intent?.getLongExtra(Notifications.EXTRA_ARTICLE_ID, -1L)?.takeIf { it > 0L }
}
