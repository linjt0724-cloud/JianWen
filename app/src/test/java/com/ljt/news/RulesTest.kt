package com.ljt.news

import com.ljt.news.domain.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {

    private val now = 10L * 3_600_000 // t0 = 10h epoch-ish reference

    @Test
    fun `title keyword hit scores higher than summary hit`() {
        val titleHit = Rules.score("OpenAI 发布新模型", null, now - 3_600_000, "tech", listOf("openai"), now)
        val summaryHit = Rules.score("行业快讯", "今天聊聊 OpenAI", now - 3_600_000, "tech", listOf("OpenAI"), now)
        assertTrue(titleHit > summaryHit)
        assertTrue(summaryHit >= Rules.CANDIDATE_THRESHOLD)
    }

    @Test
    fun `recency adds score`() {
        val fresh = Rules.score("油价上涨", "crude oil up", now - 3_600_000, "finance", emptyList(), now)
        val stale = Rules.score("油价上涨", "crude oil up", now - 72L * 3_600_000, "finance", emptyList(), now)
        assertTrue(fresh > stale)
    }

    @Test
    fun `high priority category bonus applies`() {
        val aiScore = Rules.score("通用标题", "内容", now - 3_600_000, "ai", emptyList(), now)
        val otherScore = Rules.score("通用标题", "内容", now - 3_600_000, "zh", emptyList(), now)
        assertEquals(1, aiScore - otherScore)
    }

    @Test
    fun `candidates respect window threshold and cap`() {
        val articles = (1..40).map { i ->
            Triple("key-$i", "DeepSeek 相关新闻 $i", "摘要 $i")
        }
        val picked = Rules.pickCandidates(
            articles,
            now,
            keyOf = { it.first },
            titleOf = { it.second },
            summaryOf = { it.third },
            timeOf = { now - 60_000 },
            categoryOf = { "tech" },
            keywords = listOf("deepseek"),
        )
        assertEquals(Rules.MAX_CANDIDATES, picked.size)
        assertTrue(picked.all { it.second.contains("DeepSeek") })
    }

    @Test
    fun `old articles never become candidates`() {
        val articles = listOf(Triple("k", "OpenAI 新闻", "s"))
        val picked = Rules.pickCandidates(
            articles,
            now,
            keyOf = { it.first },
            titleOf = { it.second },
            summaryOf = { it.third },
            timeOf = { now - 96L * 3_600_000 },
            categoryOf = { "ai" },
            keywords = listOf("openai"),
        )
        assertTrue(picked.isEmpty())
    }

    @Test
    fun `keyword match case insensitive`() {
        val hits = Rules.keywordHits("SAMSUNG Galaxy launch", null, listOf("samsung", "CNOOC"))
        assertEquals(listOf("samsung"), hits.map { it.keyword })
    }
}
