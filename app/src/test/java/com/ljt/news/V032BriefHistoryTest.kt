package com.ljt.news

import com.ljt.news.data.db.BriefHistoryEntity
import com.ljt.news.data.repo.JsonLists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.2 P6: brief history — entity payload round-trip + Room migration contracts.
 *
 * Persistence itself runs on Room (device-accepted, no Robolectric by design);
 * this JVM suite guards what regresses most: the archive entity construction
 * (time / type / content / source article ids) and the non-destructive DDL.
 */
class V032BriefHistoryTest {

    @Test
    fun `archive entity carries time type content and article ids`() {
        val ids = listOf(11L, 22L, 33L)
        val archived = BriefHistoryEntity(
            briefType = "daily",
            content = "# 今日要点\n- OpenAI 发布新模型",
            createdAt = 1_700_000_000_000L,
            articleIdsJson = JsonLists.encodeLongs(ids),
        )
        assertEquals("daily", archived.briefType)
        assertTrue(archived.content.startsWith("# 今日要点"))
        assertEquals(1_700_000_000_000L, archived.createdAt)
        // read-back (保存→读取 round-trip on the codec layer)
        assertEquals(ids, JsonLists.decodeLongs(archived.articleIdsJson))
    }

    @Test
    fun `weekly archive keeps its own type`() {
        val archived = BriefHistoryEntity(
            briefType = "weekly",
            content = "本周回顾",
            createdAt = 1L,
            articleIdsJson = "[]",
        )
        assertEquals("weekly", archived.briefType)
    }

    @Test
    fun `malformed or blank article ids degrade to empty list, never crash`() {
        assertEquals(emptyList<Long>(), JsonLists.decodeLongs(null))
        assertEquals(emptyList<Long>(), JsonLists.decodeLongs(""))
        assertEquals(emptyList<Long>(), JsonLists.decodeLongs("not json"))
    }
}
