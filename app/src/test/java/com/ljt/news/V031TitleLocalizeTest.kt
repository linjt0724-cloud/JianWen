package com.ljt.news

import com.ljt.news.data.ai.AiOutputParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.1: editorial title localization parsing — keyed by article id so a dropped or
 * reordered model item can never shift a translation onto the wrong title.
 */
class V031TitleLocalizeTest {

    @Test
    fun `parse - keyed by id regardless of order`() {
        val raw = """{"items":[{"id":7,"zh":"中文A"},{"id":3,"zh":"中文B"}]}"""
        assertEquals(mapOf(7L to "中文A", 3L to "中文B"), AiOutputParser.parseTitleTranslations(raw))
    }

    @Test
    fun `parse - dropped item never misaligns the others`() {
        // the old positional zip would shift if the model skipped one; keyed map cannot
        val raw = """{"items":[{"id":1,"zh":"一"},{"id":3,"zh":"三"}]}"""
        assertEquals(mapOf(1L to "一", 3L to "三"), AiOutputParser.parseTitleTranslations(raw))
    }

    @Test
    fun `parse - bare array form is accepted`() {
        val raw = """[{"id":5,"zh":"五"}]"""
        assertEquals(mapOf(5L to "五"), AiOutputParser.parseTitleTranslations(raw))
    }

    @Test
    fun `parse - blank zh entries are skipped`() {
        val raw = """{"items":[{"id":1,"zh":"  "},{"id":2,"zh":"有效"}]}"""
        assertEquals(mapOf(2L to "有效"), AiOutputParser.parseTitleTranslations(raw))
    }

    @Test
    fun `parse - garbage and missing id degrade to empty map`() {
        assertTrue(AiOutputParser.parseTitleTranslations("not json").isEmpty())
        assertTrue(AiOutputParser.parseTitleTranslations("").isEmpty())
        assertTrue(AiOutputParser.parseTitleTranslations("""{"items":[{"zh":"无id"}]}""").isEmpty())
    }
}
