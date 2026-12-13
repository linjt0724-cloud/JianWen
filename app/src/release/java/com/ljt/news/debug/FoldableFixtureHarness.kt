package com.ljt.news.debug

import android.content.Intent

data class FixtureLaunchConfig(
    val darkOverride: Boolean? = null,
    val initialArticleId: Long? = null,
    val initialCategory: String? = null,
    val forceReducedMotion: Boolean? = null,
)

/** Release no-op: no fixture data or test harness is shipped in release builds. */
object FoldableFixtureHarness {
    fun prepare(intent: Intent?, isFirstCreate: Boolean = true): FixtureLaunchConfig = FixtureLaunchConfig()
}
