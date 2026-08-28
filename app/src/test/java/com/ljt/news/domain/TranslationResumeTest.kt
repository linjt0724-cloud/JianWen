package com.ljt.news.domain

import com.ljt.news.data.ai.runIncrementalTranslation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DEF-102 / DEF-104: incremental translation + resume behaviour of [runIncrementalTranslation]
 * and the resumable translation-cache encoding in [Bilingual].
 */
class TranslationResumeTest {

    private val paragraphs = List(10) { "P$it" }

    // 10 blocks, first 6 succeed, 7th (start of 2nd chunk) fails -> 1..6 kept, resumes later.
    @Test
    fun `partial success persists completed chunks and fails`() = runTest {
        val calls = mutableListOf<List<String>>()
        var lastMap = emptyMap<Int, String>()
        var saves = 0
        val result = runIncrementalTranslation(
            paragraphs = paragraphs,
            existing = emptyMap(),
            chunkSize = 6,
            translateChunk = { chunk ->
                calls.add(chunk)
                if (calls.size == 2) throw RuntimeException("API drop mid-article")
                chunk.map { "Z$it" }
            },
            onProgress = { map -> saves++; lastMap = map },
        )
        assertFalse(result.isSuccess)
        assertEquals(2, calls.size) // two translate attempts (2nd fails)
        assertEquals(2, saves) // chunk1 persisted, then failure persists again
        // indices 0..5 (the first 6) are saved; 6..9 are not
        assertEquals((0..5).toSet(), lastMap.keys)
        assertEquals("ZP0", lastMap[0])
    }

    // Pre-filled existing map (0..5 done) -> only the missing chunk is translated.
    @Test
    fun `resume skips already translated paragraphs`() = runTest {
        val existing = (0..5).associate { i -> i to "ZP$i" }
        val calls = mutableListOf<List<String>>()
        val result = runIncrementalTranslation(
            paragraphs = paragraphs,
            existing = existing,
            chunkSize = 6,
            translateChunk = { chunk -> calls.add(chunk); chunk.map { "Z$it" } },
            onProgress = {},
        )
        assertTrue(result.isSuccess)
        assertEquals(1, calls.size) // only the missing chunk (indices 6..9)
        assertEquals(listOf("P6", "P7", "P8", "P9"), calls[0])
        val list = result.getOrThrow()
        assertEquals(10, list.size)
        assertEquals("ZP0", list[0])
        assertEquals("ZP9", list[9])
    }

    @Test
    fun `full success translates all and persists each chunk`() = runTest {
        var saves = 0
        val result = runIncrementalTranslation(
            paragraphs = paragraphs,
            existing = emptyMap(),
            chunkSize = 6,
            translateChunk = { it.map { p -> "Z$p" } },
            onProgress = { saves++ },
        )
        assertTrue(result.isSuccess)
        assertEquals(10, result.getOrThrow().size)
        assertEquals(2, saves) // 2 chunks -> 2 incremental saves
    }

    // Re-translate == caller passes empty existing -> everything redone.
    @Test
    fun `re-translate starts from scratch`() = runTest {
        val calls = mutableListOf<List<String>>()
        val result = runIncrementalTranslation(
            paragraphs = paragraphs,
            existing = emptyMap(),
            chunkSize = 6,
            translateChunk = { chunk -> calls.add(chunk); chunk.map { "NEW$it" } },
            onProgress = {},
        )
        assertTrue(result.isSuccess)
        assertEquals(2, calls.size)
        assertEquals("NEWP0", result.getOrThrow()[0])
    }

    // ---- Resumable cache encoding (Bilingual) ----

    @Test
    fun `encode then parse translation map round-trips`() {
        val map = mapOf(0 to "一", 3 to "四", 9 to "十")
        val json = Bilingual.encodeTranslationMap(map)
        assertEquals(map, Bilingual.parseTranslationMap(json))
    }

    @Test
    fun `parseTranslationMap falls back to legacy array as fully-translated`() {
        val legacy = """["一","二","三"]"""
        val map = Bilingual.parseTranslationMap(legacy)
        assertEquals(mapOf(0 to "一", 1 to "二", 2 to "三"), map)
    }

    @Test
    fun `alignedBlocks maps by paragraph index, leaves gaps as original`() {
        val blocks = listOf(
            Bilingual.Block(Bilingual.Kind.HEADING, "Title"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P0"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P1"),
            Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P2"),
        )
        val json = Bilingual.encodeTranslationMap(mapOf(0 to "零", 2 to "二"))
        val aligned = Bilingual.alignedBlocks(blocks, json)
        assertNull(aligned[0].zh) // heading never translated
        assertEquals("零", aligned[1].zh)
        assertNull(aligned[2].zh) // index 1 missing -> original
        assertEquals("二", aligned[3].zh)
    }

    @Test
    fun `alignedBlocks handles null or blank json`() {
        val blocks = listOf(Bilingual.Block(Bilingual.Kind.PARAGRAPH, "P0"))
        assertEquals(blocks, Bilingual.alignedBlocks(blocks, null))
        assertEquals(blocks, Bilingual.alignedBlocks(blocks, ""))
    }
}
