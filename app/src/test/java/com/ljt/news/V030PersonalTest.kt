package com.ljt.news

import com.ljt.news.domain.Fts
import com.ljt.news.domain.Highlights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.0 P4: full-text search query builder + highlights persistence format. */
class V030PersonalTest {

    @Test
    fun `fts - single term is quoted`() {
        assertEquals("\"OpenAI\"", Fts.matchQuery("OpenAI"))
    }

    @Test
    fun `fts - multiple terms joined with AND, quotes stripped`() {
        assertEquals("\"DeepSeek\" AND \"模型\"", Fts.matchQuery("DeepSeek 模型"))
    }

    @Test
    fun `fts - fts operators cannot break the query`() {
        // quotes inside a term are stripped; each term is re-quoted so the MATCH
        // expression can never be terminated by user input
        assertEquals("\"a\" AND \"b\"", Fts.matchQuery("\"a\" b"))
        assertTrue(Fts.matchQuery("NOT OR *").startsWith("\""))
    }

    @Test
    fun `fts - blank input yields empty match`() {
        assertEquals("", Fts.matchQuery(""))
        assertEquals("", Fts.matchQuery("   "))
    }

    @Test
    fun `highlights - round trip encode decode`() {
        val json = Highlights.encode(listOf(0, 5, 12))
        assertEquals(setOf(0, 5, 12), Highlights.decode(json))
    }

    @Test
    fun `highlights - null, blank and garbage degrade to empty set`() {
        assertTrue(Highlights.decode(null).isEmpty())
        assertTrue(Highlights.decode("").isEmpty())
        assertTrue(Highlights.decode("not-json").isEmpty())
        assertTrue(Highlights.decode("""["x"]""").isEmpty())
    }
}
