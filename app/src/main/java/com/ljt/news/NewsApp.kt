package com.ljt.news

import android.app.Application
import android.content.Context
import android.util.Log
import com.ljt.news.data.i18n.AiOutputLanguage
import com.ljt.news.data.ai.AiRepository
import com.ljt.news.data.db.AppDatabase
import com.ljt.news.data.feeds.SourceCatalog
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.data.repo.SettingsRepository
import com.ljt.news.work.RefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tiny service locator (DEC-003: constructor injection, no DI framework). */
object NewsGraph {
    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var newsRepository: NewsRepository
        private set
    /** V0.3.6: safe readiness probe for startup paths that run before/around [init]. */
    val isInitialized: Boolean get() = ::settingsRepository.isInitialized

    val feedDao get() = database.feedDao()
    val articleDao get() = database.articleDao()
    val briefDao get() = database.briefDao()
    val briefHistoryDao get() = database.briefHistoryDao()
    val keywordDao get() = database.keywordDao()
    val hotDao get() = database.hotDao()
    val topicDao get() = database.topicDao()
    val eventClusterDao get() = database.eventClusterDao()
    val blockedDao get() = database.blockedDao()
    var appContext: Context? = null
        private set

    private val _catalogReady = MutableStateFlow(false)

    fun init(context: Context) {
        if (::database.isInitialized) return
        appContext = context.applicationContext
        database = AppDatabase.get(context)
        settingsRepository = SettingsRepository(context)
        newsRepository = NewsRepository(
            database.feedDao(), database.articleDao(), database.hotDao(),
            database.catalogMetaDao(), database.eventClusterDao(),
        )
    }

    /**
     * V0.3.1: ordered startup — catalog reconcile completes BEFORE the first home refresh
     * is allowed to run. [catalogReady] flips to true afterwards (even when reconcile fails,
     * so the app never deadlocks waiting for it). Also flips for non-onboarded users:
     * onboarding drives its own sync.
     */
    suspend fun ensureCatalogSynced(): SourceCatalog.Result? {
        val ctx = appContext ?: return null
        val result = try {
            withContext(Dispatchers.IO) {
                if (!settingsRepository.onboarded.first()) return@withContext null
                val text = ctx.assets.open("builtin_feeds.json").bufferedReader().use { it.readText() }
                newsRepository.reconcileBuiltinCatalog(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        _catalogReady.value = true
        return result
    }

    /** V0.3.1: gate the first refresh on catalog readiness (no more race with reconcile). */
    val catalogReady: StateFlow<Boolean> = _catalogReady

    /**
     * V0.3.6: language for **newly generated** AI content (summary / key points / brief /
     * event review / rating reasons). Resolved from the persisted app UI language with the
     * device locales — "Follow system" therefore follows the real device language.
     * Stored AI output is never rewritten on a language switch (任务书 §24).
     */
    suspend fun aiOutputLanguage(): com.ljt.news.data.i18n.AiOutputLanguage {
        if (!isInitialized) return AiOutputLanguage.CHINESE
        val mode = settingsRepository.appLanguageOnce()
        val locales = appContext?.let { com.ljt.news.data.i18n.AppLocaleManager.systemLocales(it) }
            ?: listOf(java.util.Locale.getDefault())
        return com.ljt.news.data.i18n.AppLanguageResolver.aiOutputLanguage(mode, locales)
    }

    /** Build an AI repository from stored config; null when AI is not configured. */
    suspend fun aiRepository(): AiRepository? {
        val cfg = settingsRepository.aiConfigOnce()
        if (!cfg.configured) return null
        val provider = com.ljt.news.data.ai.OpenAiCompatProvider(
            cfg.baseUrl,
            com.ljt.news.data.ai.CryptoStore.decrypt(cfg.keyCipher),
            cfg.model,
        )
        return AiRepository(provider, articleDao, aiOutputLanguage())
    }

    /**
     * Batch-translate the newest untranslated non-Chinese titles in ONE AI request.
     * Shared by RefreshWorker (background) and manual/open refresh so the home list
     * gets zh titles promptly instead of waiting for the next background cycle.
     * Cost control: titles only, single batched request, cached in Room (spec §17).
     */
    suspend fun translateRecentTitles(limit: Int = 40) {
        val cfg = settingsRepository.aiConfigOnce()
        if (!cfg.configured) return
        val provider = com.ljt.news.data.ai.OpenAiCompatProvider(
            cfg.baseUrl,
            com.ljt.news.data.ai.CryptoStore.decrypt(cfg.keyCipher),
            cfg.model,
        )
        // Title translation always targets 简体中文 — the resolution above only governs
        // newly generated editorial content, not the translation feature (任务书 §23).
        val repo = AiRepository(provider, articleDao, AiOutputLanguage.CHINESE)
        val untranslated = articleDao.untranslatedTitleRows(limit)
        if (untranslated.isNotEmpty()) {
            try {
                repo.translateTitleRows(untranslated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
}

class NewsApp : Application() {
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t ->
            Log.e("NewsApp", "Startup failed", t)
        },
    )

    override fun onCreate() {
        super.onCreate()
        // V0.3.1: global crash capture — persist stack traces to internal storage so any
        // freeze/ANR/exception is diagnosable instead of a silent black box. The default
        // handler still runs afterwards (app restarts via the OS).
        installCrashCapture()
        NewsGraph.init(this)
        // V0.3.1: single ordered startup job — reconcile catalog FIRST (gates first refresh),
        // then conditional FTS sync, then restore the periodic schedule. No more three
        // unrelated GlobalScope coroutines racing the home screen's initial refresh.
        appScope.launch {
            if (SettingsRepository.readMirroredLanguage(this@NewsApp) == null) {
                val lang = NewsGraph.settingsRepository.appLanguageOnce()
                SettingsRepository.writeMirroredLanguage(this@NewsApp, lang)
            }
            NewsGraph.ensureCatalogSynced()
            NewsGraph.newsRepository.reindexSearch()
            val interval = NewsGraph.settingsRepository.refreshIntervalMin.first()
            RefreshWorker.schedule(this@NewsApp, interval)
        }
    }

    private fun installCrashCapture() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val file = java.io.File(filesDir, "crash_${System.currentTimeMillis()}.log")
                file.writeText(
                    buildString {
                        appendLine("time=${System.currentTimeMillis()}")
                        appendLine("thread=${thread.name}")
                        appendLine(throwable.stackTraceToString())
                    },
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
