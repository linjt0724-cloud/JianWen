package com.ljt.news.data.ai

import com.ljt.news.data.db.ArticleDao
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.i18n.AiOutputLanguage
import com.ljt.news.domain.Bilingual
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * AI repository: summary / importance rating / daily & weekly briefs /
 * full-text bilingual translation / title batch translation.
 * All failures return Result.failure — RSS features must keep working when AI is down.
 *
 * V0.3.6: [outputLanguage] decides the language of **newly generated** content
 * (summary / key points / brief / event review / rating reasons). Cached content is never
 * rewritten when the language changes — only "regenerate" produces the new language
 * (任务书 §24). Translation keeps its Chinese target semantics (任务书 §23/§25).
 */
class AiRepository(
    private val provider: AiProvider,
    private val articleDao: ArticleDao,
    private val outputLanguage: AiOutputLanguage = AiOutputLanguage.CHINESE,
) {

    // ---------- Summary ----------

    suspend fun summarize(article: ArticleEntity, force: Boolean = false): Result<String> {
        if (!force && !article.aiSummary.isNullOrBlank()) {
            return Result.success(article.aiSummary!!)
        }
        val content = withContext(Dispatchers.Default) {
            listOfNotNull(
                article.summaryText,
                article.contentHtml?.let { com.ljt.news.data.feeds.Normalizer.htmlToText(it) },
            ).joinToString("\n").take(4000)
        }
        if (article.title.isBlank() && content.isBlank()) {
            return Result.failure(Exception(ERR_CONTENT_TOO_SHORT))
        }
        val user = AiPrompts.summaryUser(outputLanguage, article.title, content)
        return provider.complete(AiPrompts.summarySystem(outputLanguage), user).mapCatching { text ->
            articleDao.saveSummary(article.id, text.trim(), System.currentTimeMillis())
            text.trim()
        }.onFailure { if (it is CancellationException) throw it }
    }

    // ---------- V0.3.0 P6: same-event review ----------

    /**
     * Summarize an event cluster across its source articles.
     * Hard constraints (task book §55-57): ONLY what the fetched articles say;
     * conflicting accounts are reported as such — never invented or adjudicated.
     */
    suspend fun summarizeEvent(articles: List<ArticleEntity>): Result<String> {
        val usable = articles.take(8).filter { it.title.isNotBlank() }
        if (usable.isEmpty()) return Result.failure(Exception(ERR_NO_ARTICLES))
        val listing = usable.mapIndexed { i, a ->
            val body = listOfNotNull(
                a.summaryText?.let { com.ljt.news.data.feeds.Normalizer.htmlToText(it) },
            ).joinToString(" ").take(400)
            "- [$i] (${a.feedName}) ${a.title}\n  ${body}"
        }.joinToString("\n")
        return provider.complete(
            AiPrompts.eventSystem(outputLanguage),
            AiPrompts.eventUser(outputLanguage, listing),
        ).map { it.trim() }
    }

    // ---------- Importance rating (batch) ----------
    suspend fun rateBatch(candidates: List<Triple<String, String, String>>): List<Rating> {
        if (candidates.isEmpty()) return emptyList()
        val listing = candidates.mapIndexed { i, (key, title, snippet) ->
            "- $i|$key|${title.take(120)}|${snippet.take(160)}"
        }.joinToString("\n")
        val raw = provider.complete(
            AiPrompts.ratingSystem(),
            AiPrompts.ratingUser(outputLanguage, listing),
            jsonMode = true,
        ).getOrElse {
            if (it is CancellationException) throw it
            return emptyList()
        }
        val parsed = AiOutputParser.parseRatings(raw)
        val validKeys = candidates.map { it.first }.toSet()
        val now = System.currentTimeMillis()
        parsed.filter { it.key in validKeys }.forEach { r ->
            articleDao.saveRatingByKey(r.key, r.rating, r.reason, now)
        }
        return parsed.filter { it.key in validKeys }
    }

    // ---------- V0.2: title batch translation ----------

    /**
     * V0.3.1: 中文新闻标题本地化 — editorial rewrite, not literal translation.
     *  - Each item carries category / feed / summary context so the model can disambiguate
     *    sports terms, quotes, nicknames and cultural references (V0.3.0 sent bare titles).
     *  - Output is keyed by article id instead of zipped by array position, so a dropped
     *    item can never misalign the remaining translations (V0.3.0 bug).
     *  - Translated titles also refresh the FTS index immediately (no more waiting for a
     *    startup reindex before a zh title is searchable).
     *
     * V0.3.6: the target language stays 简体中文 — this is the product's translation
     * feature, not UI text, and [ArticleEntity.titleZh] keeps its meaning (任务书 §23).
     */
    suspend fun translateTitles(articles: List<ArticleEntity>): Map<Long, String> =
        translateTitleRows(
            articles.map { ArticleDao.UntranslatedTitleRow(it.id, it.category, it.feedName, it.title, it.summaryText) },
        )

    /** Light-projection overload so title translation never loads contentHtml/translationJson into heap. */
    suspend fun translateTitleRows(articles: List<ArticleDao.UntranslatedTitleRow>): Map<Long, String> {
        if (articles.isEmpty()) return emptyMap()
        val numbered = articles.mapIndexed { i, a ->
            val ctx = listOfNotNull(
                "分类:${AiPrompts.category(AiOutputLanguage.CHINESE, a.category)}",
                a.feedName,
                a.summaryText?.let { "摘要:${com.ljt.news.data.feeds.Normalizer.htmlToText(it)?.take(80)}" },
            ).joinToString(" | ")
            "$i|${a.id}|${a.title.take(150)}|$ctx"
        }.joinToString("\n")
        val raw = provider.complete(AiPrompts.titleLocalizeSystem(), AiPrompts.titleLocalizeUser(numbered), jsonMode = true)
            .getOrElse {
                if (it is CancellationException) throw it
                return emptyMap()
            }
        val zhById = AiOutputParser.parseTitleTranslations(raw)
        val validIds = articles.map { it.id }.toSet()
        val valid = zhById.filterKeys { it in validIds }
        valid.forEach { (id, z) ->
            articleDao.saveTitleZh(id, z)
            articleDao.ftsUpdateTitleZh(id, z)
        }
        return valid
    }

    // ---------- V0.2: full-article paragraph translation ----------

    /**
     * Paragraph-aligned full translation with incremental persistence + resume.
     *
     * Translates [CHUNK] paragraphs per request, saving the merged index->zh map to
     * [ArticleEntity.translationJson] after every successful chunk. If the API drops
     * mid-article, already-translated chunks stay cached and a later call (with the same
     * article row) resumes from the gap instead of re-translating everything.
     * [force] clears any prior cache and re-translates from scratch.
     *
     * V0.3.6: target language remains 简体中文 (see [translateTitles]).
     */
    suspend fun translateArticle(article: ArticleEntity, force: Boolean = false): Result<List<String>> {
        val existing = if (force) emptyMap() else Bilingual.parseTranslationMap(article.translationJson)
        val html = article.contentHtml ?: article.summaryText?.let { "<p>${it}</p>" }
        if (html.isNullOrBlank()) return Result.failure(Exception(ERR_NO_BODY))

        val (paragraphs, tooShortOrChinese) = withContext(Dispatchers.Default) {
            val blocks = Bilingual.segment(html)
            val paras = Bilingual.translatableParagraphs(blocks)
            val err = when {
                paras.isEmpty() -> ERR_BODY_TOO_SHORT
                Bilingual.isMostlyChinese(paras.joinToString("").take(400)) -> ERR_ALREADY_CHINESE
                else -> null
            }
            paras to err
        }
        if (tooShortOrChinese != null) return Result.failure(Exception(tooShortOrChinese))

        val result = runIncrementalTranslation(
            paragraphs = paragraphs,
            existing = existing,
            chunkSize = CHUNK,
            chunkDelayMs = 1200, // respect free-tier QPS (~1 req/s); avoids 429 mid-article
            translateChunk = { chunk ->
                val numbered = chunk.mapIndexed { i, p -> "$i|${p.take(MAX_PARA_LEN)}" }.joinToString("\n")
                val raw = provider.complete(
                    AiPrompts.translateSystem(),
                    AiPrompts.translateUser(numbered),
                    jsonMode = true,
                ).getOrElse { throw it }
                val zh = Bilingual.parseTranslation(raw)
                if (zh.isEmpty()) throw Exception(AiError.MARKER_UNPARSEABLE)
                zh
            },
            onProgress = { map ->
                articleDao.saveTranslation(
                    article.id,
                    Bilingual.encodeTranslationMap(map),
                    System.currentTimeMillis(),
                )
            },
        )
        return result.map { list -> list.mapNotNull { it } }
    }

    // ---------- V0.2.3: key points extraction ----------

    /** 三句话总结 / 关键数字 / 影响分析, cached in articles.keyPoints. */
    suspend fun keyPoints(article: ArticleEntity, force: Boolean = false): Result<String> {
        if (!force && !article.keyPoints.isNullOrBlank()) {
            return Result.success(article.keyPoints!!)
        }
        val content = withContext(Dispatchers.Default) {
            listOfNotNull(
                article.summaryText,
                article.contentHtml?.let { com.ljt.news.data.feeds.Normalizer.htmlToText(it) },
            ).joinToString("\n").take(4000)
        }
        if (content.isBlank()) return Result.failure(Exception(ERR_CONTENT_TOO_SHORT))
        val user = AiPrompts.keyPointsUser(outputLanguage, article.titleZh ?: article.title, content)
        val raw = provider.complete(AiPrompts.keyPointsSystem(outputLanguage), user)
            .getOrElse {
                if (it is CancellationException) throw it
                return Result.failure(it)
            }
        articleDao.saveKeyPoints(article.id, raw.trim())
        return Result.success(raw.trim())
    }

    // ---------- Daily brief ----------

    /** V0.3.0 P8: event-aware daily intelligence brief (task book §66-68). */
    suspend fun dailyBrief(
        todayArticles: List<ArticleEntity>,
        clusters: List<com.ljt.news.data.db.EventClusterEntity> = emptyList(),
        topics: List<String> = emptyList(),
    ): Result<String> {
        if (todayArticles.isEmpty()) return Result.failure(Exception(ERR_NO_TODAY_ARTICLES))
        val eventLines = clusters.take(8).mapIndexed { i, c ->
            val sources = com.ljt.news.data.repo.JsonLists.decodeStrings(c.sourcesJson)
            AiPrompts.eventLine(outputLanguage, i + 1, sources.size, c.title, sources.joinToString("/"))
        }
        val articleLines = todayArticles
            .sortedByDescending { it.aiRating ?: 0 }
            .take(20)
            .filter { a -> clusters.none { c -> a.id in com.ljt.news.data.repo.JsonLists.decodeLongs(c.articleIdsJson) } }
            .mapIndexed { i, a ->
                val tag = when (a.aiRating) { 2 -> "🔥"; 1 -> "⭐"; else -> "" }
                "${i + 1}. [$tag${a.feedName}] ${a.title} — ${a.summaryText.orEmpty().take(100)}"
            }
        val topicLine = if (topics.isEmpty()) {
            AiPrompts.noTopics(outputLanguage)
        } else {
            AiPrompts.topicsLabel(outputLanguage, topics.joinToString(if (outputLanguage == AiOutputLanguage.CHINESE) "、" else ", "))
        }
        val user = AiPrompts.dailyBriefUser(
            lang = outputLanguage,
            topicLine = topicLine,
            eventLines = if (eventLines.isEmpty()) AiPrompts.noMultiSourceEvent(outputLanguage) else eventLines.joinToString("\n"),
            articleLines = articleLines.joinToString("\n"),
        )
        return provider.complete(AiPrompts.briefSystem(outputLanguage), user).map { it.trim() }
    }

    // ---------- V0.2: weekly brief ----------

    suspend fun weeklyBrief(
        weekArticles: List<ArticleEntity>,
        subscribedCategories: List<String>,
        topics: List<String> = emptyList(),
    ): Result<String> {
        if (weekArticles.isEmpty()) return Result.failure(Exception(ERR_NO_WEEK_ARTICLES))
        // sample: top rated first, then newest, capped for token budget
        val chosen = weekArticles.sortedWith(
            compareByDescending<ArticleEntity> { it.aiRating ?: 0 }.thenByDescending { it.publishedAt },
        ).take(60)
        val listing = chosen.map { a ->
            "[${AiPrompts.category(outputLanguage, a.category)}/${a.feedName}] ${a.title} — ${a.summaryText.orEmpty().take(80)}"
        }.joinToString("\n")
        val cats = subscribedCategories.joinToString { AiPrompts.category(outputLanguage, it) }.ifBlank { "-" }
        val topicLine = if (topics.isEmpty()) {
            AiPrompts.noTopics(outputLanguage)
        } else {
            AiPrompts.topicsLabel(outputLanguage, topics.joinToString(if (outputLanguage == AiOutputLanguage.CHINESE) "、" else ", "))
        }
        return provider.complete(
            AiPrompts.weeklySystem(outputLanguage),
            AiPrompts.weeklyBriefUser(outputLanguage, cats, topicLine, listing),
        ).map { it.trim() }
    }

    companion object {
        const val CHUNK = 8
        const val MAX_PARA_LEN = 1200

        /**
         * V0.3.6: internal failure markers. They are language-neutral classification tokens —
         * never shown to the user (the UI maps everything through [AiError] string resources).
         */
        const val ERR_CONTENT_TOO_SHORT = "AI_CONTENT_TOO_SHORT"
        const val ERR_NO_ARTICLES = "AI_NO_ARTICLES"
        const val ERR_NO_BODY = "AI_NO_BODY"
        const val ERR_BODY_TOO_SHORT = "AI_BODY_TOO_SHORT"
        const val ERR_ALREADY_CHINESE = "AI_ALREADY_CHINESE"
        const val ERR_NO_TODAY_ARTICLES = "AI_NO_TODAY_ARTICLES"
        const val ERR_NO_WEEK_ARTICLES = "AI_NO_WEEK_ARTICLES"
    }
}

/** AI service presets so users only need to pick a vendor and paste a key. */
object AiProviders {
    /**
     * V0.3.6: preset labels/notes are string-resource ids so the AI setup sheet reads
     * naturally in both UI languages. Brand names themselves are never translated (任务书 §12).
     */
    data class Preset(
        val id: String,
        val labelRes: Int,
        val baseUrl: String,
        val model: String,
        val noteRes: Int,
    )

    val ALL = listOf(
        Preset("zhipu", com.ljt.news.R.string.ai_preset_zhipu, "https://open.bigmodel.cn/api/paas/v4", "glm-4.7-flash",
            com.ljt.news.R.string.ai_preset_zhipu_note),
        Preset("deepseek", com.ljt.news.R.string.ai_preset_deepseek, "https://api.deepseek.com/v1", "deepseek-chat",
            com.ljt.news.R.string.ai_preset_deepseek_note),
        Preset("siliconflow", com.ljt.news.R.string.ai_preset_siliconflow, "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct",
            com.ljt.news.R.string.ai_preset_siliconflow_note),
        Preset("kimi", com.ljt.news.R.string.ai_preset_kimi, "https://api.moonshot.cn/v1", "moonshot-v1-8k",
            com.ljt.news.R.string.ai_preset_kimi_note),
        Preset("qwen", com.ljt.news.R.string.ai_preset_qwen, "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus",
            com.ljt.news.R.string.ai_preset_qwen_note),
        Preset("gemini", com.ljt.news.R.string.ai_preset_gemini, "https://generativelanguage.googleapis.com/v1beta/openai/", "gemini-2.0-flash",
            com.ljt.news.R.string.ai_preset_gemini_note),
        Preset("openrouter", com.ljt.news.R.string.ai_preset_openrouter, "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free",
            com.ljt.news.R.string.ai_preset_openrouter_note),
    )
}
