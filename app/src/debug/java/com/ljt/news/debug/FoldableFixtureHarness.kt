package com.ljt.news.debug

import android.content.Intent
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.ljt.news.NewsGraph
import com.ljt.news.data.db.ArticleEntity
import com.ljt.news.data.db.EventClusterEntity
import com.ljt.news.data.db.FeedEntity
import com.ljt.news.data.db.HotItemEntity
import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.work.RefreshWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

data class FixtureLaunchConfig(
    val darkOverride: Boolean? = null,
    val initialArticleId: Long? = null,
    val initialCategory: String? = null,
    val forceReducedMotion: Boolean? = null,
)

/**
 * Debug/candidate-only local fixture harness for repeatable foldable & integration acceptance.
 *
 * Activated strictly via launch intent extras (zero network, zero account, zero AI key):
 *   adb shell am start -n com.ljt.news.foldable/com.ljt.news.MainActivity \
 *       --ez foldable_fixture true \
 *       [--es fixture_lang zh|en] \
 *       [--es fixture_dark dark|light] \
 *       [--el fixture_article_id 9001] \
 *       [--es fixture_category all|hot|tech|finance] \
 *       [--ez fixture_reduced_motion true] \
 *       [--ez fixture_seed_image_cache true]
 */
object FoldableFixtureHarness {

    const val EXTRA_ENABLE = "foldable_fixture"
    const val EXTRA_DARK = "fixture_dark"
    const val EXTRA_ARTICLE_ID = "fixture_article_id"
    const val EXTRA_CATEGORY = "fixture_category"
    const val EXTRA_REDUCED_MOTION = "fixture_reduced_motion"
    const val EXTRA_LANG = "fixture_lang"
    const val EXTRA_SEED_IMAGE_CACHE = "fixture_seed_image_cache"
    const val EXTRA_RESET_DB = "fixture_reset"

    const val ID_DEEP_READ = 9001L
    const val ID_LONG_TITLE = 9002L
    const val ID_TECH_BRIEF = 9003L
    const val ID_TECH_DEEP = 9009L

    fun prepare(intent: Intent?, isFirstCreate: Boolean = true): FixtureLaunchConfig {
        if (intent == null || !intent.getBooleanExtra(EXTRA_ENABLE, false)) {
            return FixtureLaunchConfig()
        }
        if (isFirstCreate) {
            val lang = when (intent.getStringExtra(EXTRA_LANG)?.lowercase()) {
                "zh", "zh-cn" -> AppLanguage.ZH_CN
                "en" -> AppLanguage.EN
                else -> AppLanguage.ZH_CN
            }
            val seedImageCache = intent.getBooleanExtra(EXTRA_SEED_IMAGE_CACHE, true)
            val resetDb = intent.getBooleanExtra(EXTRA_RESET_DB, true)
            runBlocking(Dispatchers.IO) {
                NewsGraph.settingsRepository.setAppLanguage(lang)
                seedLocalFixtures(seedImageCache = seedImageCache, resetDb = resetDb)
            }
        }
        val darkOverride = when (intent.getStringExtra(EXTRA_DARK)?.lowercase()) {
            "dark" -> true
            "light" -> false
            else -> null
        }
        val articleId = if (isFirstCreate && intent.hasExtra(EXTRA_ARTICLE_ID)) {
            intent.getLongExtra(EXTRA_ARTICLE_ID, -1L).takeIf { it > 0L }
        } else null
        val category = if (isFirstCreate) {
            intent.getStringExtra(EXTRA_CATEGORY)?.takeIf { it.isNotBlank() }
        } else null
        val reducedMotion = if (intent.hasExtra(EXTRA_REDUCED_MOTION)) {
            intent.getBooleanExtra(EXTRA_REDUCED_MOTION, false)
        } else null
        return FixtureLaunchConfig(
            darkOverride = darkOverride,
            initialArticleId = articleId,
            initialCategory = category,
            forceReducedMotion = reducedMotion,
        )
    }

    @OptIn(ExperimentalCoilApi::class)
    private suspend fun seedLocalFixtures(seedImageCache: Boolean, resetDb: Boolean) {
        val settings = NewsGraph.settingsRepository
        settings.setOnboarded(true)
        settings.setAutoRefreshOnOpen(false)
        settings.setRefreshInterval(0)
        NewsGraph.appContext?.let { ctx ->
            runCatching { RefreshWorker.schedule(ctx, 0) }
        }
        if (resetDb) {
            NewsGraph.database.clearAllTables()
        }
        // If builtin catalog already reconciled, keep builtin online sources disabled in fixture mode
        for (feed in NewsGraph.feedDao.getAll()) {
            if (feed.builtin && feed.enabled) {
                NewsGraph.feedDao.setEnabled(feed.id, false)
            }
        }

        val now = System.currentTimeMillis()
        val feeds = listOf(
            FeedEntity(
                id = "fixture_paper",
                name = "南风晨报（虚构）",
                category = "zh",
                language = "zh",
                feedUrl = "https://fixture.local/paper.xml",
                websiteUrl = "https://fixture.local",
                builtin = false,
                enabled = true,
            ),
            FeedEntity(
                id = "fixture_tech",
                name = "硅谷观察（虚构）",
                category = "tech",
                language = "en",
                feedUrl = "https://fixture.local/tech.xml",
                websiteUrl = "https://fixture.local",
                builtin = false,
                enabled = true,
            ),
            FeedEntity(
                id = "fixture_world",
                name = "环球经济周刊（虚构）",
                category = "finance",
                language = "zh",
                feedUrl = "https://fixture.local/finance.xml",
                websiteUrl = "https://fixture.local",
                builtin = false,
                enabled = true,
            ),
        )
        NewsGraph.feedDao.upsertAll(feeds)

        val deepBody = buildString {
            append("<h2>一、从单手通勤到桌面展读的真实痛点</h2>")
            append("<p>清晨七点半的地铁车厢里，大多数读者习惯单手拇指快速扫过标题与摘要，看到值得细读的报道才会停下来点开正文。当手机合上时，单栏紧凑排布最省力，任何多余的装饰都会打断节奏。</p>")
            append("<p>到了办公室或书桌前，将折叠屏展开的瞬间，用户最不希望看到的是“页面重新回到顶部”或“正在读的文章突然消失”。左侧继续保留新闻流方便横向对比，右侧无缝延续刚才读到的那一行，才是折叠屏真正有价值的阅读动线。</p>")
            append("<h2>二、为什么不能把手机页面直接拉宽</h2>")
            append("<p>排版学里一个流传百年的经验是：中文单行最佳字数大约在 30 到 40 字之间，英文则在 60 到 75 个字符左右。把手机排版原封不动地拉宽到 800dp，视线换行时极易串行，久读会迅速疲劳。</p>")
            append("<p>因此，在展开态右侧正文区中，我们将阅读栏最大宽度收敛在 640dp 以内并居中留白，左右两侧让暖纸底色自然呼吸。这样既保持了纸质报纸专栏的克制感，又给大字体模式留出了充足的折行余地。</p>")
            append("<h2>三、折痕避让与段落级锚点续读</h2>")
            append("<p>折叠屏展开后，屏幕中央往往存在物理折痕或铰链区。若正文段落跨过折痕，反光与弯折会让中间两三个字难以辨认。通过读取窗口折痕位置，左右分栏线会自动吸附到折痕处，让列表在左翼、正文在右翼各安其位。</p>")
            append("<p>当设备从展开合回外屏时，正文宽度缩小近半，原本 6 行的段落会重排为 11 行，单纯记录像素滚动距离必然错位。段落级锚点会记住“第 N 段内的相对进度”，重排完成后重新定位到同一句话附近。</p>")
            append("<h2>四、返回手势与减少动画</h2>")
            append("<p>在单栏阅读正文时触发系统返回或边缘侧滑，应当平滑退回列表并保持刚才的滚动位置，而不是直接退出整个应用；在展开双栏时触发返回，则清空右侧正文回到干净空态。</p>")
            append("<p>同时，完整尊重系统的“移除动画”无障碍开关：关闭动画后，所有面板切换与返回反馈立即生效，不播放冗余过渡，也不叠加任何开屏动画或重型视觉特效。</p>")
            append("<p>这段文字用于验证长文滚动与跨折叠续读：如果你在折叠前正好读到这里，展开或合上后应当仍能一眼找到这一段，而无需重新翻找。</p>")
            append("<p>最后一段用于测试底部留白与“查看原文”入口的完整可达性，确保在大字体模式下底部操作不会被导航栏遮挡。</p>")
        }

        val techDeepBody = buildString {
            append("<h2>一、外屏切频道点开科技长文</h2>")
            append("<p>本篇为「科技」频道第 3 条以后的虚构长文样本（#9009），专门用于验证：在外屏切换到科技频道、向下滚动列表后点开文章，展开与合上时能否完整保持阅读上下文。</p>")
            append("<p>在双栏展开状态下，左侧列表与右侧正文各自拥有独立的手势作用域：在左侧列表内横向滑动或点击切换频道，不会打断右侧正在阅读的科技长文。</p>")
            append("<h2>二、左侧换频道不抢右侧手势</h2>")
            append("<p>反过来，当读者在右侧正文区域做水平滑动手势（例如阅读代码块、横向划词或尝试拖拽）时，由于横滑检测严格限定在左栏边界（LeftPaneGestureBoundary）之内，右侧手势绝不会误触发左侧频道的切换。</p>")
            append("<p>更重要的是，每个频道在会话层都拥有独立的列表滚动记忆（positionsByCategory）。即使在展开态将左栏切去财经频道浏览，切回科技频道或合上屏幕按返回退出正文时，列表依然能恢复到原先滚动的位置。</p>")
            append("<h2>三、离线缓存边界与收藏保护</h2>")
            append("<p>简闻将图片磁盘缓存（Coil DiskCache）与结构化正文数据库（Room 中的收藏标记、抓取正文 HTML、双语段落译文与 AI 摘要缓存）严格隔离。</p>")
            append("<p>在「设置 → 存储与清理」中执行「清理图片缓存」时，仅清空图片磁盘缓存字节数，绝不删除任何收藏文章、稍后阅读、个人批注，也不会清空已缓存的正文与译文段落。</p>")
            append("<p>如果你在展开前正好读到这一个科技专栏段落，展开到双栏、在左栏切换频道、再合回外屏后，这一段依然稳稳停留在视野中央。</p>")
        }

        val baseArticles = listOf(
            ArticleEntity(
                id = ID_DEEP_READ,
                feedId = "fixture_paper",
                feedName = "南风晨报（虚构）",
                category = "zh",
                dedupKey = "fixture_deep_read_9001",
                guid = "fixture-9001",
                link = "https://fixture.local/articles/9001",
                title = "折叠屏上的慢阅读：如何在合上单手扫读与展开专栏细读之间自然衔接",
                author = "简闻虚构编辑部",
                publishedAt = now - 15 * 60_000L,
                summaryText = "一份面向折叠屏形态的阅读交互实验记录：讨论窄屏单栏、展开双栏行宽控制、折痕避让与段落级续读锚点。",
                contentHtml = deepBody,
                favorite = true,
                aiRating = 2,
                aiReason = "折叠屏阅读长文样本（已收藏 + 本地摘要缓存）",
                aiSummary = "【本地虚构摘要缓存】本文梳理了折叠屏从外屏扫读到内屏双栏续读的四项关键体验：640dp 专栏限宽、折痕吸附、段落级重排锚点与无障碍减动画支持。",
                aiUpdatedAt = now - 10 * 60_000L,
            ),
            ArticleEntity(
                id = ID_LONG_TITLE,
                feedId = "fixture_world",
                feedName = "环球经济周刊（虚构）",
                category = "finance",
                dedupKey = "fixture_long_title_9002",
                guid = "fixture-9002",
                link = "https://fixture.local/articles/9002",
                title = "超长标题压力测试：全球多地电网储能与跨区域绿电调度机制在经历连续三个季度的成本下行后，正从示范试点全面转向商业化并网运行阶段（虚构数据）",
                author = "虚构财经组",
                publishedAt = now - 42 * 60_000L,
                summaryText = "用于验收大字体与窄屏列表下的长标题折行、省略号截断及卡片高度稳定性，不依赖任何在线数据源。",
                contentHtml = "<p>本篇为本地虚构测试样本，专门用于检查超长中文标题在窄屏、大字体以及双栏左侧列表中的排版表现。</p><p>在正文顶部，标题允许自然折行而不裁剪关键信息；在左侧列表中则收敛至清晰的两到三行，避免单张卡片撑满整屏。</p>",
                aiRating = 1,
                aiReason = "超长标题与大字体折行测试样本",
            ),
            ArticleEntity(
                id = ID_TECH_BRIEF,
                feedId = "fixture_tech",
                feedName = "硅谷观察（虚构）",
                category = "tech",
                dedupKey = "fixture_tech_brief_9003",
                guid = "fixture-9003",
                link = "https://fixture.local/articles/9003",
                title = "Open-Weight On-Device Models Reach Sub-Second Summarization on Midrange Phones",
                titleZh = "端侧开源小模型在中端手机上实现亚秒级新闻摘要（虚构）",
                author = "Fixture Tech Desk",
                publishedAt = now - 60 * 60_000L,
                summaryText = "双语标题与中英对照阅读样本：展示中文主标题、英文副标题以及不依赖 AI Key 的本地缓存渲染。",
                contentHtml = "<p>On-device quantization advances now allow compact language models to summarize 1,500-word news reports in under a second without sending reading history to remote servers.</p><p>Engineers note that predictable layout and offline-first storage remain just as important as raw inference speed for daily news readers.</p>",
                favorite = true,
                translationJson = """["端侧量化技术的进步，如今让紧凑型语言模型无需将阅读记录发送到远端服务器，即可在 1 秒内完成千字新闻报道摘要。","工程师指出，对于日常新闻阅读器而言，可预期的排版与离线优先的本地存储与推理速度同样重要。"]""",
                translatedAt = now - 50 * 60_000L,
                aiRating = 2,
                aiReason = "双语译文缓存与收藏保护样本",
                aiSummary = "【本地虚构摘要缓存】端侧量化模型实现本地亚秒级摘要，离线存储与确定性排版同样关键。",
                aiUpdatedAt = now - 50 * 60_000L,
            ),
        )

        val extraArticles = (4..18).map { idx ->
            val isTech = idx in setOf(5, 6, 8, 9, 11, 13, 15, 17)
            val cat = when {
                isTech -> "tech"
                idx % 2 == 0 -> "finance"
                else -> "zh"
            }
            val feedId = when (cat) {
                "tech" -> "fixture_tech"
                "finance" -> "fixture_world"
                else -> "fixture_paper"
            }
            val feedName = when (cat) {
                "tech" -> "硅谷观察（虚构）"
                "finance" -> "环球经济周刊（虚构）"
                else -> "南风晨报（虚构）"
            }
            ArticleEntity(
                id = 9000L + idx,
                feedId = feedId,
                feedName = feedName,
                category = cat,
                dedupKey = "fixture_item_${9000 + idx}",
                guid = "fixture-${9000 + idx}",
                link = "https://fixture.local/articles/${9000 + idx}",
                title = if (9000L + idx == ID_TECH_DEEP) {
                    "科技深度样本 #9：端侧阅读器手势隔离与跨折叠列表位置恢复实测（虚构）"
                } else {
                    "本地虚构${if (cat == "tech") "科技" else if (cat == "finance") "财经" else "晨报"}简讯 #$idx：列表滚动与返回原位样本"
                },
                author = "虚构记者",
                publishedAt = now - idx * 25 * 60_000L,
                summaryText = "第 $idx 条本地虚构新闻摘要（分类：$cat）。向上滚动列表后点开正文再返回，应恢复该频道滚动位置。",
                contentHtml = if (9000L + idx == ID_TECH_DEEP) techDeepBody else {
                    "<p>这是第 $idx 条本地虚构新闻的正文内容。你可以从外屏切换频道后点开它，再展开成双栏、切换左栏频道或合上屏幕返回，验证选中项、频道与滚动位置是否完整保留。</p><p>第二段补充说明：本条数据完全存于本地 Room 数据库，无需网络连接或任何外部凭据。</p>"
                },
                aiRating = if (idx % 4 == 0 || 9000L + idx == ID_TECH_DEEP) 1 else 0,
            )
        }

        // Replace fixture rows cleanly so upgrades to fixture text/flags take effect deterministically
        val allArticles = baseArticles + extraArticles
        NewsGraph.articleDao.insertAll(allArticles)
        // Ensure favorite / translation / summary cache flags on 9001 & 9003 are always present even on re-seed
        NewsGraph.articleDao.setFavorite(ID_DEEP_READ, true)
        NewsGraph.articleDao.setFavorite(ID_TECH_BRIEF, true)
        NewsGraph.articleDao.saveSummary(
            ID_DEEP_READ,
            "【本地虚构摘要缓存】本文梳理了折叠屏从外屏扫读到内屏双栏续读的四项关键体验：640dp 专栏限宽、折痕吸附、段落级重排锚点与无障碍减动画支持。",
            now - 10 * 60_000L,
        )
        NewsGraph.articleDao.saveSummary(
            ID_TECH_BRIEF,
            "【本地虚构摘要缓存】端侧量化模型实现本地亚秒级摘要，离线存储与确定性排版同样关键。",
            now - 50 * 60_000L,
        )
        NewsGraph.articleDao.saveTranslation(
            ID_TECH_BRIEF,
            """["端侧量化技术的进步，如今让紧凑型语言模型无需将阅读记录发送到远端服务器，即可在 1 秒内完成千字新闻报道摘要。","工程师指出，对于日常新闻阅读器而言，可预期的排版与离线优先的本地存储与推理速度同样重要。"]""",
            now - 50 * 60_000L,
        )

        val hotWeibo = listOf(
            HotItemEntity(source = "weibo", rank = 1, title = "【虚构】折叠屏离线晨报阅读体验实测", heat = 1_280_000L, url = "https://fixture.local/hot/1", fetchedAt = now),
            HotItemEntity(source = "weibo", rank = 2, title = "【虚构】大字体无障碍模式下的排版细节", heat = 860_000L, url = "https://fixture.local/hot/2", fetchedAt = now),
            HotItemEntity(source = "weibo", rank = 3, title = "【虚构】今日早高峰通勤阅读习惯观察", heat = 540_000L, url = "https://fixture.local/hot/3", fetchedAt = now),
        )
        val hotZhihu = listOf(
            HotItemEntity(source = "zhihu", rank = 1, title = "【虚构】为什么折叠屏展开后正文行宽不宜超过 40 个汉字？", heat = 420_000L, url = "https://fixture.local/zhihu/1", fetchedAt = now),
            HotItemEntity(source = "zhihu", rank = 2, title = "【虚构】有哪些让人觉得克制耐看的移动端阅读器设计？", heat = 290_000L, url = "https://fixture.local/zhihu/2", fetchedAt = now),
        )
        NewsGraph.hotDao.replaceSource(hotWeibo, "weibo")
        NewsGraph.hotDao.replaceSource(hotZhihu, "zhihu")

        NewsGraph.eventClusterDao.clear()
        NewsGraph.eventClusterDao.insertAll(
            listOf(
                EventClusterEntity(
                    title = "【虚构事件】端侧离线阅读与折叠屏交互演进",
                    articleIdsJson = "[$ID_DEEP_READ,$ID_TECH_BRIEF]",
                    sourcesJson = """["南风晨报（虚构）","硅谷观察（虚构）"]""",
                    firstAt = now - 95 * 60_000L,
                    lastAt = now - 15 * 60_000L,
                ),
            ),
        )
        NewsGraph.newsRepository.reindexSearch()

        // Seed synthetic bytes into Coil's diskCache so Settings -> Clear Image Cache can verify
        // clearing imageCacheBytes -> 0 without touching favorites or cached article text.
        if (seedImageCache) {
            runCatching {
                val diskCache = NewsGraph.appContext?.imageLoader?.diskCache
                if (diskCache != null) {
                    val payload = ByteArray(32 * 1024) { (it % 251).toByte() }
                    for (key in listOf("fixture_img_9001", "fixture_img_9003")) {
                        val editor = diskCache.openEditor(key)
                        if (editor != null) {
                            diskCache.fileSystem.write(editor.data) { write(payload) }
                            diskCache.fileSystem.write(editor.metadata) { writeUtf8("HTTP/1.1 200 OK\n") }
                            editor.commit()
                        }
                    }
                }
            }
        }
    }
}
