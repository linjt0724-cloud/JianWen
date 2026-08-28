package com.ljt.news.data.ai

import com.ljt.news.data.i18n.AiOutputLanguage

/**
 * V0.3.6 — all AI prompt text in one place, with a zh / en variant for every **newly
 * generated** piece of content (任务书 §23).
 *
 * Scope rules:
 *  - Summary / Key points / Brief / Event review follow the resolved app UI language.
 *  - Full-text translation and title localization keep their existing **Chinese target**
 *    semantics. They are not "UI text" — they are the product's 中文翻译 / 双语阅读 feature,
 *    and their cached storage schema (`titleZh`, `translationJson`) is unchanged (任务书 §23/§25).
 *  - Prompts are protocol strings, not UI strings: they live here rather than in
 *    `strings.xml` because they are never displayed and must stay byte-stable.
 */
object AiPrompts {

    // ------------------------------------------------------------------ shared bits

    /** Localized category name used only as context inside a prompt. */
    fun category(lang: AiOutputLanguage, id: String): String {
        val zh = mapOf(
            "all" to "全站", "hot" to "热榜", "ai" to "AI", "tech" to "科技",
            "world" to "国际", "finance" to "财经", "energy" to "油气能源",
            "sports" to "体育", "zh" to "中文", "other" to "其他",
        )
        val en = mapOf(
            "all" to "All", "hot" to "Trending", "ai" to "AI", "tech" to "Tech",
            "world" to "World", "finance" to "Finance", "energy" to "Energy",
            "sports" to "Sports", "zh" to "Chinese", "other" to "Other",
        )
        return (if (lang == AiOutputLanguage.CHINESE) zh else en)[id] ?: id
    }

    private fun languageName(lang: AiOutputLanguage): String =
        if (lang == AiOutputLanguage.CHINESE) "简体中文 (Simplified Chinese)" else "English"

    // ------------------------------------------------------------------ summary

    fun summarySystem(lang: AiOutputLanguage): String = if (lang == AiOutputLanguage.CHINESE) {
        "你是中文新闻摘要助手。用简体中文输出 3~5 条要点，每条一行以“• ”开头，第一行为“核心内容”。" +
            "只依据给定内容，不要编造；保留关键数字与专有名词。"
    } else {
        "You are a news summarization assistant. Write 3-5 bullet points in English, " +
            "one per line, each starting with \"• \". The first line must be \"Key takeaway\". " +
            "Use only the supplied content — never invent anything — and preserve key figures and proper nouns."
    }

    fun summaryUser(lang: AiOutputLanguage, title: String, content: String): String {
        val noBody = if (lang == AiOutputLanguage.CHINESE) "（无正文）" else "(no body text)"
        val titleLabel = if (lang == AiOutputLanguage.CHINESE) "标题" else "Title"
        val bodyLabel = if (lang == AiOutputLanguage.CHINESE) "正文/摘要" else "Body / summary"
        return "$titleLabel：$title\n$bodyLabel：\n${content.ifBlank { noBody }}"
    }

    // ------------------------------------------------------------------ key points

    fun keyPointsSystem(lang: AiOutputLanguage): String = if (lang == AiOutputLanguage.CHINESE) {
        "你是中文新闻分析师。只依据给定内容输出以下三节，用简体中文，不要编造：\n" +
            "## 三句话总结\n恰好三句，每句一行。\n" +
            "## 关键数字\n列出文中出现的数字/日期/金额并说明含义；没有则写「无」。\n" +
            "## 影响分析\n2~3 句：对行业/市场/读者意味着什么。"
    } else {
        "You are a news analyst. Using only the supplied content, output these three " +
            "sections in English and never invent anything:\n" +
            "## Three-sentence summary\nExactly three sentences, one per line.\n" +
            "## Key numbers\nList the figures, dates and amounts that appear and explain what " +
            "they mean; write \"None\" if there are none.\n" +
            "## Impact\n2-3 sentences on what this means for the industry, the market or the reader."
    }

    fun keyPointsUser(lang: AiOutputLanguage, title: String, content: String): String {
        val titleLabel = if (lang == AiOutputLanguage.CHINESE) "标题" else "Title"
        val bodyLabel = if (lang == AiOutputLanguage.CHINESE) "正文/摘要" else "Body / summary"
        return "$titleLabel：$title\n$bodyLabel：\n$content"
    }

    // ------------------------------------------------------------------ importance rating

    /** Rating output is JSON; only the free-text `reason` follows the UI language. */
    fun ratingSystem(): String =
        "You are a news importance rater. Output one JSON object only — no other text and no code fences."

    fun ratingUser(lang: AiOutputLanguage, listing: String): String {
        val head = if (lang == AiOutputLanguage.CHINESE) "对下列新闻判断重要度" else "Rate the importance of the following news items"
        val scale = if (lang == AiOutputLanguage.CHINESE) {
            "rating 取值：fire=重大、star=值得关注、normal=普通。"
        } else {
            "rating values: fire=major, star=noteworthy, normal=ordinary."
        }
        val reasonRule = if (lang == AiOutputLanguage.CHINESE) {
            "reason 用不超过 20 字的中文说明。"
        } else {
            "Write reason in English, at most 12 words."
        }
        return "IMPORTANTNESS\n$head：\n$listing\n\n$scale\n$reasonRule\n" +
            "严格返回 JSON / Return strict JSON: {\"items\":[{\"key\":\"...\",\"rating\":\"fire\",\"reason\":\"...\"}]}"
    }

    // ------------------------------------------------------------------ daily brief

    fun briefSystem(lang: AiOutputLanguage): String = if (lang == AiOutputLanguage.CHINESE) {
        "你是中文新闻编辑。生成「今天值得关注的 5~10 件事」简报：\n" +
            "每件事占一项，格式：\n" +
            "**N. 事件标题**（若与你关注的某主题相关，在其后加小标签「与你关注的「主题」有关」）\n" +
            "- 一句话结论：…\n- 为什么重要：…\n- 关键数字：…（没有写「无」）\n- 来源：N 家媒体报道（媒体名用顿号分隔，仅列简报中出现的）\n" +
            "同一事件即使 7 家媒体报道也只占一项；末尾加 2~3 句「今天整体发生了什么」。用简体中文。"
    } else {
        "You are a news editor. Produce a brief of the 5-10 things worth attention today, in English.\n" +
            "One item per entry:\n" +
            "**N. Event headline** (append a small tag \"related to your topic <topic>\" when it matches a followed topic)\n" +
            "- One-line takeaway: …\n- Why it matters: …\n- Key numbers: … (write \"None\" if there are none)\n" +
            "- Sources: N outlets (comma separated, only outlets that appear in this brief)\n" +
            "A single event covered by 7 outlets still counts as one item. Finish with 2-3 sentences on " +
            "\"what happened overall today\"."
    }

    fun dailyBriefUser(
        lang: AiOutputLanguage,
        topicLine: String,
        eventLines: String,
        articleLines: String,
    ): String = buildString {
        appendLine("DAILY_INTEL")
        appendLine(topicLine)
        if (lang == AiOutputLanguage.CHINESE) {
            appendLine("同事件多篇报道已合并为事件（每事件一行，含媒体数）。")
            appendLine("事件列表：")
            appendLine(eventLines)
            appendLine("其他重要文章：")
        } else {
            appendLine("Reports about the same event are merged into one event line (with the outlet count).")
            appendLine("Events:")
            appendLine(eventLines)
            appendLine("Other important articles:")
        }
        appendLine(articleLines)
    }

    fun noTopics(lang: AiOutputLanguage): String =
        if (lang == AiOutputLanguage.CHINESE) "（无关注主题）" else "(no followed topics)"

    fun topicsLabel(lang: AiOutputLanguage, joined: String): String =
        if (lang == AiOutputLanguage.CHINESE) "关注主题：$joined" else "Followed topics: $joined"

    fun noMultiSourceEvent(lang: AiOutputLanguage): String =
        if (lang == AiOutputLanguage.CHINESE) "（今天没有多源事件）" else "(no multi-source events today)"

    fun eventLine(lang: AiOutputLanguage, index: Int, outletCount: Int, title: String, sources: String): String =
        if (lang == AiOutputLanguage.CHINESE) {
            "$index. 【事件·${outletCount}家媒体】$title ($sources)"
        } else {
            "$index. [Event · $outletCount outlets] $title ($sources)"
        }

    // ------------------------------------------------------------------ weekly brief

    fun weeklySystem(lang: AiOutputLanguage): String = if (lang == AiOutputLanguage.CHINESE) {
        "你是中文新闻编辑。基于最近 7 天的新闻样本生成「本周回顾」：" +
            "输出结构为——开头一行「本周最重要的 10 件事」（编号列表，每条一句话）；" +
            "然后按关注主题分节（只列有内容的主题），每节 1~3 条一句话要点；" +
            "再写一小节「持续发酵的事件」（跨多日出现、仍在发展的，不超过 3 条，各一句话）；" +
            "最后写一小节「新出现的趋势」（本周才开始且可能延续的，不超过 3 条）。用简体中文。"
    } else {
        "You are a news editor. Build a \"week in review\" from the last 7 days of samples, in English. " +
            "Structure: a line \"The 10 most important things this week\" followed by a numbered list " +
            "(one sentence each); then a section per followed topic that actually has content " +
            "(1-3 one-line bullets each); then a section \"Still developing\" (stories spanning several " +
            "days and still moving, max 3, one sentence each); finally \"New trends\" (started this week " +
            "and likely to continue, max 3)."
    }

    fun weeklyBriefUser(
        lang: AiOutputLanguage,
        categories: String,
        topicLine: String,
        listing: String,
    ): String = if (lang == AiOutputLanguage.CHINESE) {
        "WEEKLY_INTEL\n订阅分类：$categories\n$topicLine\n最近 7 天新闻样本（含重复报道，可判断持续发酵）：\n$listing"
    } else {
        "WEEKLY_INTEL\nSubscribed categories: $categories\n$topicLine\nLast 7 days of samples " +
            "(duplicates included so you can spot what keeps developing):\n$listing"
    }

    // ------------------------------------------------------------------ event review

    fun eventSystem(lang: AiOutputLanguage): String = if (lang == AiOutputLanguage.CHINESE) {
        "你是中文新闻编辑。只基于用户给出的报道内容做事件综述，不得补充报道之外的事实，" +
            "不同来源说法不一致时明确写「各来源说法不同」并分别列出，不做对错裁决。用简体中文。"
    } else {
        "You are a news editor. Write an event review using only the supplied reports — never add " +
            "facts from outside them. When sources disagree, say \"sources differ\" explicitly and " +
            "list each account; do not adjudicate which is right. Write in English."
    }

    fun eventUser(lang: AiOutputLanguage, listing: String): String {
        val head = if (lang == AiOutputLanguage.CHINESE) "下面是同一事件的多篇报道" else "Here are several reports on the same event"
        return buildString {
            appendLine("EVENT_REVIEW")
            appendLine("$head：")
            appendLine(listing)
            appendLine()
            if (lang == AiOutputLanguage.CHINESE) {
                appendLine("请给出（中文，markdown 短段落）：")
                appendLine("1. 共同事实（仅基于上述内容）")
                appendLine("2. 各来源表述差异（如有；没有就写“各来源口径一致”）")
                appendLine("3. 尚未确认的信息")
                appendLine("禁止补充上述内容之外的事实。")
            } else {
                appendLine("Give the following (in English, short markdown paragraphs):")
                appendLine("1. Common facts (based only on the content above)")
                appendLine("2. Differences between sources (if none, write \"all sources agree\")")
                appendLine("3. Information not yet confirmed")
                appendLine("Do not add facts beyond the content above.")
            }
        }
    }

    // ------------------------------------------------------------------ translation
    // Intentionally NOT language-parameterized: the product's translation feature always
    // targets 简体中文 (Room v12 titleZh / translationJson semantics are unchanged).

    fun titleLocalizeSystem(): String =
        "你是中文新闻标题编辑。把英文新闻标题改写为地道的中文新闻标题：\n" +
            "- 不是逐字翻译，是新闻编辑式本地化：保留事实、专名、数字与语气，按中文习惯调整语序；\n" +
            "- 引号内的事件名、绰号、比赛术语（如 the 'Hand of God' football → 马拉多纳“上帝之手”比赛用球）保持可读；\n" +
            "- 不夸张、不加戏、不补事实；\n" +
            "- 只输出要求的 JSON，不要任何其他文字。"

    fun titleLocalizeUser(numbered: String): String =
        "TITLE_LOCALIZE\n把下列新闻标题改写为地道的中文新闻标题（编辑式本地化，不是逐字翻译）：\n$numbered\n" +
            "要求：保留事实、专名、数字；按中文标题习惯调整语序；引号内的事件名/绰号/术语保持可读；不逐字直译，不夸张。\n" +
            "严格返回 JSON：{\"items\":[{\"id\":<文章id>,\"zh\":\"中文标题\"}]}，id 必须与输入一致。"

    fun translateSystem(): String =
        "你是专业新闻翻译。英译中时避免翻译腔：不用“被”字滥用，拆短长句，还原动词，" +
            "保留人名机构名与数字。只输出要求的 JSON，不要输出任何其他文字。"

    fun translateUser(numbered: String): String =
        "FULL_TRANSLATE\n逐段翻译以下新闻段落（保持编号顺序，不要合并或拆分段落）：\n$numbered\n" +
            "严格返回 JSON：{\"t\":[\"段1译文\",\"段2译文\",...]}"

    /** Machine-readable markers used by [AiError.from] — never shown to the user. */
    fun outputLanguageNote(lang: AiOutputLanguage): String =
        "Output language: ${languageName(lang)}"
}
