package com.ljt.news

import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.data.i18n.AppLanguageResolver
import com.ljt.news.data.i18n.AiOutputLanguage
import com.ljt.news.data.i18n.SupportedLocales
import com.ljt.news.data.repo.NewsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * V0.3.6 internationalization contract (task book §28).
 *
 * These tests are pure JVM — no Android framework, no Robolectric — because the pieces that
 * matter (locale resolution, ID → resource mapping, AI output language) are all pure Kotlin.
 * Resource *completeness* is verified separately by [V036ResourceParityTest], which parses the
 * XML directly: a missing zh translation is invisible to a unit test that only reads R constants.
 */
class V036I18nTest {

    // ---------------- 1. Supported locales ----------------

    @Test fun `supported locales are exactly zh-CN and en`() {
        assertEquals(listOf("zh-CN", "en"), SupportedLocales.TAGS)
        assertEquals(2, SupportedLocales.ALL.size)
    }

    @Test fun `non-zh non-en systems fall back to English`() {
        assertEquals(
            SupportedLocales.EN,
            AppLanguageResolver.resolveFromSystem(listOf(Locale.forLanguageTag("ja-JP"), Locale.FRENCH)),
        )
        assertEquals(
            SupportedLocales.EN,
            AppLanguageResolver.resolveFromSystem(emptyList()),
        )
    }

    // ---------------- 2. Follow-system resolver ----------------

    @Test fun `follow system picks zh for any Chinese locale`() {
        for (tag in listOf("zh", "zh-CN", "zh-Hans-CN", "zh-TW", "zh-HK")) {
            assertEquals(
                "tag=$tag",
                SupportedLocales.ZH_CN,
                AppLanguageResolver.resolveFromSystem(listOf(Locale.forLanguageTag(tag))),
            )
        }
    }

    @Test fun `follow system picks en for any English locale`() {
        for (tag in listOf("en", "en-US", "en-GB", "en-AU")) {
            assertEquals(
                "tag=$tag",
                SupportedLocales.EN,
                AppLanguageResolver.resolveFromSystem(listOf(Locale.forLanguageTag(tag))),
            )
        }
    }

    @Test fun `follow system honours locale list priority`() {
        // A Chinese-speaking user with English as the preferred language stays on English.
        assertEquals(
            SupportedLocales.EN,
            AppLanguageResolver.resolveFromSystem(listOf(Locale.US, Locale.SIMPLIFIED_CHINESE)),
        )
        assertEquals(
            SupportedLocales.ZH_CN,
            AppLanguageResolver.resolveFromSystem(listOf(Locale.SIMPLIFIED_CHINESE, Locale.US)),
        )
    }

    @Test fun `explicit choices override the system locale`() {
        val system = listOf(Locale.SIMPLIFIED_CHINESE)
        assertEquals(SupportedLocales.EN, AppLanguageResolver.resolve(AppLanguage.EN, system))
        assertEquals(SupportedLocales.ZH_CN, AppLanguageResolver.resolve(AppLanguage.ZH_CN, listOf(Locale.US)))
        assertEquals(SupportedLocales.ZH_CN, AppLanguageResolver.resolve(AppLanguage.SYSTEM, system))
    }

    // ---------------- 3. Storage round-trip ----------------

    @Test fun `stored language keys are stable and unknown values fall back to system`() {
        assertEquals("system", AppLanguage.SYSTEM.storageKey)
        assertEquals("zh-CN", AppLanguage.ZH_CN.storageKey)
        assertEquals("en", AppLanguage.EN.storageKey)

        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("garbage"))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromStorage("zh-CN"))
        assertEquals(AppLanguage.EN, AppLanguage.fromStorage("en"))
    }

    // ---------------- 4. Category IDs → localized labels ----------------

    @Test fun `every internal category ID maps to a display resource`() {
        val ids = listOf("all", "hot", "ai", "tech", "world", "finance", "energy", "sports", "zh", "other")
        val seen = mutableSetOf<Int>()
        for (id in ids) {
            val res = NewsRepository.categoryLabelRes(id)
            assertTrue("id=$id must map to a real resource", res != 0)
            seen += res
        }
        // all / hot / "other" fallback must not collapse into one accidental duplicate.
        assertNotEquals(
            NewsRepository.categoryLabelRes("all"),
            NewsRepository.categoryLabelRes("hot"),
        )
        assertTrue("labels should be distinct per ID", seen.size >= 9)
    }

    @Test fun `unknown category IDs fall back to the other label`() {
        assertEquals(
            NewsRepository.categoryLabelRes("other"),
            NewsRepository.categoryLabelRes("does-not-exist"),
        )
    }

    // ---------------- 5. AI output language resolver ----------------

    @Test fun `ai output language follows the resolved UI locale`() {
        assertEquals(
            AiOutputLanguage.CHINESE,
            AppLanguageResolver.aiOutputLanguage(AppLanguage.ZH_CN, listOf(Locale.US)),
        )
        assertEquals(
            AiOutputLanguage.ENGLISH,
            AppLanguageResolver.aiOutputLanguage(AppLanguage.EN, listOf(Locale.SIMPLIFIED_CHINESE)),
        )
        // "Follow system" must follow the DEVICE, not a hardcoded default.
        assertEquals(
            AiOutputLanguage.CHINESE,
            AppLanguageResolver.aiOutputLanguage(AppLanguage.SYSTEM, listOf(Locale.SIMPLIFIED_CHINESE)),
        )
        assertEquals(
            AiOutputLanguage.ENGLISH,
            AppLanguageResolver.aiOutputLanguage(AppLanguage.SYSTEM, listOf(Locale.US)),
        )
    }

    @Test fun `ai prompts are language parameterized`() {
        val zh = com.ljt.news.data.ai.AiPrompts.summarySystem(AiOutputLanguage.CHINESE)
        val en = com.ljt.news.data.ai.AiPrompts.summarySystem(AiOutputLanguage.ENGLISH)
        assertNotEquals(zh, en)
        assertTrue("Chinese prompt must ask for Chinese output", zh.contains("简体中文"))
        assertTrue("English prompt must ask for English output", en.contains("English"))

        assertNotEquals(
            com.ljt.news.data.ai.AiPrompts.keyPointsSystem(AiOutputLanguage.CHINESE),
            com.ljt.news.data.ai.AiPrompts.keyPointsSystem(AiOutputLanguage.ENGLISH),
        )
        assertNotEquals(
            com.ljt.news.data.ai.AiPrompts.briefSystem(AiOutputLanguage.CHINESE),
            com.ljt.news.data.ai.AiPrompts.briefSystem(AiOutputLanguage.ENGLISH),
        )
        assertNotEquals(
            com.ljt.news.data.ai.AiPrompts.weeklySystem(AiOutputLanguage.CHINESE),
            com.ljt.news.data.ai.AiPrompts.weeklySystem(AiOutputLanguage.ENGLISH),
        )
        assertNotEquals(
            com.ljt.news.data.ai.AiPrompts.eventSystem(AiOutputLanguage.CHINESE),
            com.ljt.news.data.ai.AiPrompts.eventSystem(AiOutputLanguage.ENGLISH),
        )
        assertNotEquals(
            com.ljt.news.data.ai.AiPrompts.ratingUser(AiOutputLanguage.CHINESE, "- 0|k|t|s"),
            com.ljt.news.data.ai.AiPrompts.ratingUser(AiOutputLanguage.ENGLISH, "- 0|k|t|s"),
        )
    }

    @Test fun `translation prompts keep their Chinese target semantics`() {
        // 任务书 §23/§25: the translation feature is unchanged — it always targets Chinese.
        val sys = com.ljt.news.data.ai.AiPrompts.translateSystem()
        assertTrue(sys.contains("英译中"))
        assertTrue(com.ljt.news.data.ai.AiPrompts.titleLocalizeUser("1|id|T|ctx").contains("中文"))
        assertEquals("中文", com.ljt.news.data.ai.AiPrompts.category(AiOutputLanguage.CHINESE, "zh"))
        assertEquals("Chinese", com.ljt.news.data.ai.AiPrompts.category(AiOutputLanguage.ENGLISH, "zh"))
    }

    // ---------------- 6. Rules fallback is localized ----------------

    @Test fun `rules fallback brief renders in both languages`() {
        val zh = com.ljt.news.domain.BriefFallback.daily(emptyList(), emptyList(), AiOutputLanguage.CHINESE)
        val en = com.ljt.news.domain.BriefFallback.daily(emptyList(), emptyList(), AiOutputLanguage.ENGLISH)
        assertNotEquals(zh, en)
        assertTrue(zh.contains("规则生成"))
        assertTrue(en.contains("rule-based"))
    }

    @Test fun `rules fallback default stays Chinese for backwards compatibility`() {
        // Existing behaviour (and V030BriefFallbackTest) must keep passing.
        assertTrue(
            com.ljt.news.domain.BriefFallback.daily(emptyList(), emptyList()).contains("规则生成"),
        )
    }
}
