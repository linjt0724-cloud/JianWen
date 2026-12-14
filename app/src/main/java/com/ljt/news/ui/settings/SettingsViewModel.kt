package com.ljt.news.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljt.news.BuildConfig
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.data.ai.AiError
import com.ljt.news.data.ai.CryptoStore
import com.ljt.news.data.ai.OpenAiCompatProvider
import com.ljt.news.data.i18n.AppLanguage
import com.ljt.news.data.repo.AiConfig
import com.ljt.news.data.db.KeywordEntity
import com.ljt.news.data.repo.NewsRepository
import com.ljt.news.data.repo.StorageManager
import com.ljt.news.ui.common.UiMessage
import com.ljt.news.ui.common.uiText
import com.ljt.news.work.RefreshWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val refreshIntervalMin: Int = 60,
    val autoRefreshOnOpen: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val notifyCategories: Set<String> = NewsRepository.CATEGORIES.toSet(),
    val permissionGranted: Boolean = false,
)

data class AiUiState(val baseUrl: String = "", val model: String = "", val hasKey: Boolean = false)

class SettingsViewModel : ViewModel() {

    val categories = NewsRepository.CATEGORIES

    private val permissionFlow = MutableStateFlow(notifPermission())

    val state: StateFlow<SettingsUiState> =
        combine(
            NewsGraph.settingsRepository.refreshIntervalMin,
            NewsGraph.settingsRepository.autoRefreshOnOpen,
            NewsGraph.settingsRepository.notificationsEnabled,
            NewsGraph.settingsRepository.notifyCategories,
            permissionFlow,
        ) { interval, auto, notif, cats, perm ->
            SettingsUiState(interval, auto, notif, cats, perm)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    val keywords: StateFlow<List<KeywordEntity>> = NewsGraph.keywordDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- V0.3.0 P7: content blocking (keywords + hidden sources) ----------
    val blockedKeywords: StateFlow<List<com.ljt.news.data.db.BlockedKeywordEntity>> =
        NewsGraph.blockedDao.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val feeds: StateFlow<List<com.ljt.news.data.db.FeedEntity>> = NewsGraph.feedDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addBlockedKeyword(raw: String) {
        val kw = raw.trim()
        if (kw.isEmpty()) return
        viewModelScope.launch {
            NewsGraph.blockedDao.insert(com.ljt.news.data.db.BlockedKeywordEntity(keyword = kw))
        }
    }

    fun deleteBlockedKeyword(id: Long) = viewModelScope.launch {
        NewsGraph.blockedDao.delete(id)
    }

    fun setBlockedEnabled(id: Long, on: Boolean) = viewModelScope.launch {
        NewsGraph.blockedDao.setEnabled(id, on)
    }

    fun setFeedHidden(feed: com.ljt.news.data.db.FeedEntity, hidden: Boolean) = viewModelScope.launch {
        NewsGraph.feedDao.setHidden(feed.id, hidden)
    }

    val testingAi = MutableStateFlow(false)

    // V0.3.6: events carry a string-resource id, not text — the Composable layer resolves it
    // with the currently active UI language (任务书 §20).
    private val _events = MutableSharedFlow<UiMessage>()
    val events: SharedFlow<UiMessage> = _events

    // ---------- V0.3.6: app UI language ----------
    val appLanguage: Flow<AppLanguage> = NewsGraph.settingsRepository.appLanguage

    /**
     * Emitted AFTER the new language has been persisted, so `Activity.recreate()` re-reads the
     * new value in `MainActivity.attachBaseContext`. The ViewModel never touches the Activity.
     */
    private val _languageChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val languageChanged: SharedFlow<Unit> = _languageChanged

    fun setLanguage(mode: AppLanguage) {
        viewModelScope.launch {
            NewsGraph.settingsRepository.setAppLanguage(mode)
            _languageChanged.emit(Unit)
        }
    }

    /** V0.3.0: full APK identity for acceptance — version, versionCode, build commit. */
    val appVersion: String =
        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.GIT_HASH}"

    // ---------- V0.2: storage management ----------

    private val _storageStats = MutableStateFlow<com.ljt.news.data.repo.StorageStats?>(null)
    val storageStats: StateFlow<com.ljt.news.data.repo.StorageStats?> = _storageStats
    val retentionDays: StateFlow<Int> = NewsGraph.settingsRepository.retentionDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 90)

    // ---------- V0.2.3: reading experience ----------
    val readerFontScale: StateFlow<Int> = NewsGraph.settingsRepository.readerFontScale
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)
    val readerTheme: StateFlow<String> = NewsGraph.settingsRepository.readerTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "system")

    fun setReaderFontScale(v: Int) = viewModelScope.launch { NewsGraph.settingsRepository.setReaderFontScale(v) }
    fun setReaderTheme(v: String) = viewModelScope.launch { NewsGraph.settingsRepository.setReaderTheme(v) }

    // ---------- V0.2.3: home category order ----------
    val categoryOrder: StateFlow<List<String>> = NewsGraph.settingsRepository.categoryOrder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- V0.3.2 P3: home category visibility ----------
    val homeVisibleCategories: StateFlow<Set<String>> =
        NewsGraph.settingsRepository.homeVisibleCategories
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NewsRepository.CATEGORIES.toSet())

    /**
     * V0.3.2 P4 fix: move a category within the CURRENT saved order (HomeCategoryLogic).
     * The V0.3.0 implementation recomputed from the fixed default category list, so the
     * second move always discarded the first — home order could never be truly customized.
     */
    fun moveCategory(category: String, delta: Int) = viewModelScope.launch {
        val current = NewsGraph.settingsRepository.categoryOrder.first()
        val moved = com.ljt.news.domain.HomeCategoryLogic.movedOrder(current, category, delta, NewsRepository.CATEGORIES)
        if (moved == current) return@launch
        NewsGraph.settingsRepository.setCategoryOrder(moved)
        _events.emit(uiText(R.string.settings_msg_category_order_updated))
    }

    fun toggleHomeCategory(category: String, on: Boolean) = viewModelScope.launch {
        NewsGraph.settingsRepository.setHomeCategoryVisible(category, on)
    }

    fun refreshStorage() = viewModelScope.launch {
        NewsGraph.appContext?.let { ctx ->
            _storageStats.value = com.ljt.news.data.repo.StorageManager.stats(ctx)
        }
    }

    fun applyRetention(days: Int) = viewModelScope.launch {
        NewsGraph.settingsRepository.setRetentionDays(days)
        if (days > 0) {
            val deleted = com.ljt.news.data.repo.StorageManager.applyRetention(days)
            _events.emit(uiText(R.string.settings_msg_retention_cleaned, deleted))
        } else {
            _events.emit(uiText(R.string.settings_msg_retention_all))
        }
        refreshStorage()
    }

    private val _clearingNews = MutableStateFlow(false)
    val clearingNews: StateFlow<Boolean> = _clearingNews.asStateFlow()
    private val _newsClearResult = MutableStateFlow<StorageManager.NewsCacheClearResult?>(null)
    val newsClearResult: StateFlow<StorageManager.NewsCacheClearResult?> = _newsClearResult.asStateFlow()

    fun clearNewsCache() = viewModelScope.launch {
        if (!_clearingNews.compareAndSet(expect=false, update=true)) return@launch
        _newsClearResult.value = null
        try {
            val ctx = NewsGraph.appContext ?: error("App context unavailable")
            _newsClearResult.value = StorageManager.clearNewsCache(ctx)
            refreshStorage()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            _events.emit(uiText(R.string.settings_news_cache_clear_failed))
        } finally {
            _clearingNews.value = false
        }
    }

    private val _clearingImages = MutableStateFlow(false)
    val clearingImages: StateFlow<Boolean> = _clearingImages.asStateFlow()
    private val _imageClearResult = MutableStateFlow<StorageManager.ImageCacheClearResult?>(null)
    val imageClearResult: StateFlow<StorageManager.ImageCacheClearResult?> = _imageClearResult.asStateFlow()

    fun clearImageCache() = viewModelScope.launch {
        if (!_clearingImages.compareAndSet(expect = false, update = true)) return@launch
        _imageClearResult.value = null
        try {
            val ctx = NewsGraph.appContext
            _imageClearResult.value = if (ctx == null) {
                StorageManager.ImageCacheClearResult(StorageManager.ImageCacheClearStatus.UNAVAILABLE)
            } else {
                StorageManager.clearImageCache(ctx)
            }
            refreshStorage()
        } finally {
            _clearingImages.value = false
        }
    }

    private fun AiConfig.toUi() = AiUiState(baseUrl, model, keyCipher.isNotBlank())

    /** V0.3.6: display only — the category ID itself is never translated (任务书 §9). */
    fun categoryLabelRes(c: String): Int = NewsRepository.categoryLabelRes(c)

    private fun notifPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            NewsGraph.appContext?.let {
                ContextCompat.checkSelfPermission(it, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } ?: false
        } else true

    fun setRefreshInterval(min: Int) = viewModelScope.launch {
        NewsGraph.settingsRepository.setRefreshInterval(min)
        RefreshWorker.schedule(NewsGraph.appContext!!, min)
    }

    fun setAutoRefresh(v: Boolean) = viewModelScope.launch {
        NewsGraph.settingsRepository.setAutoRefreshOnOpen(v)
    }

    fun setNotifications(v: Boolean, context: Context) = viewModelScope.launch {
        if (v && Build.VERSION.SDK_INT >= 33 && !notifPermission()) {
            // request via system dialog happens in UI; here just open settings hint event
            _events.emit(uiText(R.string.settings_msg_notification_permission))
        }
        NewsGraph.settingsRepository.setNotificationsEnabled(v)
        permissionFlow.value = notifPermission()
    }

    fun toggleCategory(category: String, on: Boolean) = viewModelScope.launch {
        val current = NewsGraph.settingsRepository.notifyCategories.first()
        val updated = if (on) current + category else current - category
        NewsGraph.settingsRepository.setNotifyCategories(updated)
    }

    // ---------- Keywords ----------

    fun addKeyword(keyword: String) = viewModelScope.launch {
        NewsGraph.keywordDao.insert(KeywordEntity(keyword = keyword))
    }

    fun deleteKeyword(id: Long) = viewModelScope.launch {
        NewsGraph.keywordDao.delete(id)
    }

    fun setKeywordEnabled(id: Long, enabled: Boolean) = viewModelScope.launch {
        NewsGraph.keywordDao.setEnabled(id, enabled)
    }

    // ---------- AI (V0.2.3 multi-provider) ----------

    val providers: StateFlow<List<com.ljt.news.data.repo.ProviderConfig>> =
        NewsGraph.settingsRepository.observeProviders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProviderId: StateFlow<String?> =
        NewsGraph.settingsRepository.observeActiveProviderId()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** ai config of the ACTIVE provider, for the "当前使用" line */
    val aiConfig: StateFlow<AiUiState> = NewsGraph.settingsRepository.observeAiConfig()
        .map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiUiState())

    fun switchProvider(id: String) = viewModelScope.launch {
        NewsGraph.settingsRepository.setActiveProvider(id)
        val p = NewsGraph.settingsRepository.providersOnce().firstOrNull { it.id == id }
        _events.emit(uiText(R.string.settings_msg_provider_switched, p?.name ?: id))
    }

    /**
     * [defaultName] is the localized fallback supplied by the UI; the ViewModel never builds
     * user-facing text itself (任务书 §20).
     */
    fun saveProvider(id: String?, name: String, baseUrl: String, apiKey: String, model: String, defaultName: String) =
        viewModelScope.launch {
            if (baseUrl.isBlank() || model.isBlank()) {
                _events.emit(uiText(R.string.settings_msg_provider_fields_required))
                return@launch
            }
            val existing = id?.let { pid -> providersOnceSnapshot(pid) }
            val cipher = when {
                apiKey.isNotBlank() -> CryptoStore.encrypt(apiKey.trim())
                existing != null -> existing.keyCipher
                else -> ""
            }
            val cfg = com.ljt.news.data.repo.ProviderConfig(
                id = id ?: java.util.UUID.randomUUID().toString(),
                name = name.ifBlank { inferName(baseUrl) ?: defaultName },
                baseUrl = baseUrl.trim().trimEnd('/'),
                model = model.trim(),
                keyCipher = cipher,
            )
            NewsGraph.settingsRepository.saveProvider(cfg, makeActive = true)
            _events.emit(uiText(R.string.settings_msg_provider_saved, cfg.name))
        }

    fun deleteProvider(id: String) = viewModelScope.launch {
        NewsGraph.settingsRepository.deleteProvider(id)
        _events.emit(uiText(R.string.settings_msg_provider_deleted))
    }

    private suspend fun currentCipher(): String = NewsGraph.settingsRepository.aiConfigOnce().keyCipher

    private suspend fun providersOnceSnapshot(pid: String) =
        NewsGraph.settingsRepository.providersOnce().firstOrNull { it.id == pid }

    /** Host-derived default provider name; null when the URL has no recognizable host. */
    private fun inferName(baseUrl: String): String? =
        Regex("https?://([^/]+)").find(baseUrl)?.groupValues?.get(1)?.substringBefore(".")

    fun testAi(baseUrl: String, apiKey: String, model: String, savedCipher: String? = null) = viewModelScope.launch {
        if (baseUrl.isBlank() || model.isBlank()) {
            _events.emit(uiText(R.string.settings_msg_test_fields_required))
            return@launch
        }
        testingAi.value = true
        val key = apiKey.trim().ifBlank { CryptoStore.decrypt(savedCipher ?: currentCipher()) }
        val provider = OpenAiCompatProvider(baseUrl, key, model.trim())
        val result = provider.testConnection()
        testingAi.value = false
        _events.emit(
            result.fold(
                onSuccess = { uiText(R.string.settings_msg_test_ok) },
                onFailure = { uiText(AiError.from(it).messageRes) },
            ),
        )
    }
}
