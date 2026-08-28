package com.ljt.news

import com.ljt.news.data.ai.AiOutputParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOutputParserTest {

    @Test
    fun `parses json_object wrapper`() {
        val raw = """{"items":[{"key":"k1","rating":"fire","reason":"重大发布"},{"key":"k2","rating":"star","reason":"值得关注"}]}"""
        val ratings = AiOutputParser.parseRatings(raw)
        assertEquals(2, ratings.size)
        assertEquals(2, ratings[0].rating)
        assertEquals(1, ratings[1].rating)
        assertEquals("重大发布", ratings[0].reason)
    }

    @Test
    fun `parses bare array and numeric ratings`() {
        val raw = """[{"key":"a","rating":2,"reason":"r"},{"key":"b","rating":"normal","reason":""}]"""
        val ratings = AiOutputParser.parseRatings(raw)
        assertEquals(2, ratings.size)
        assertEquals(2, ratings[0].rating)
        assertEquals(0, ratings[1].rating)
    }

    @Test
    fun `tolerates markdown fences and chatter`() {
        val raw = "好的，结果如下：\n```json\n{\"items\":[{\"key\":\"x\",\"rating\":\"fire\",\"reason\":\"y\"}]}\n```\n以上。"
        val ratings = AiOutputParser.parseRatings(raw)
        assertEquals(listOf("x"), ratings.map { it.key })
    }

    @Test
    fun `malformed json yields empty list not exception`() {
        assertTrue(AiOutputParser.parseRatings("这不是 JSON").isEmpty())
        assertTrue(AiOutputParser.parseRatings("{\"items\": broken").isEmpty())
        assertTrue(AiOutputParser.parseRatings("").isEmpty())
    }

    @Test
    fun `unknown keys are dropped by caller via filter - parser keeps all`() {
        val raw = """{"items":[{"key":"known","rating":"fire","reason":"ok"},{"rating":9}]}"""
        val ratings = AiOutputParser.parseRatings(raw)
        // entries without key are skipped
        assertEquals(listOf("known"), ratings.map { it.key })
    }

    @Test
    fun `extract finds balanced braces with strings containing braces`() {
        val body = AiOutputParser.extractJsonBody("""prefix {"a":"}{ }","items":[1]} suffix""")
        assertEquals("""{"a":"}{ }","items":[1]}""", body)
    }

    @Test
    fun `extract returns null when unbalanced`() {
        assertNull(AiOutputParser.extractJsonBody("no json here"))
    }
}
