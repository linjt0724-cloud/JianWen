package com.ljt.news.data.repo

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ljt.news.data.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class AiConfig(val baseUrl: String, val keyCipher: String, val model: String) {
    val configured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank()
}

/** V0.2.3: one saved AI vendor config; several can coexist, one is active. Key stored encrypted. */
@Serializable
data class ProviderConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val keyCipher: String = "",
) {
    val configured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank()
}

class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val safeData: Flow<Preferences> = appContext.dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    private object Keys {
        val onboarded = booleanPreferencesKey("onboarded")
        val refreshIntervalMin = intPreferencesKey("refresh_interval_min") // 0 = manual
        val autoRefreshOnOpen = booleanPreferencesKey("auto_refresh_on_open")
        val notificationsEnabled = booleanPreferencesKey("notifications_enabled")
        val notifyCategories = stringPreferencesKey("notify_categories") // csv of category
        val defaultCategory = stringPreferencesKey("default_category")
        val showRead = booleanPreferencesKey("show_read")
        val aiBaseUrl = stringPreferencesKey("ai_base_url")
        val aiKeyCipher = stringPreferencesKey("ai_key_cipher")
        val aiModel = stringPreferencesKey("ai_model")
        val lastBriefAt = longPreferencesKey("last_brief_at")
        val retentionDays = intPreferencesKey("retention_days")
        // V0.2.3 multi-provider storage
        val aiProvidersJson = stringPreferencesKey("ai_providers_json")
        val aiActiveId = stringPreferencesKey("ai_active_id")
        // V0.2.3 reading experience / home order
        val readerFontScale = intPreferencesKey("reader_font_scale")
        val readerTheme = stringPreferencesKey("reader_theme")
        val categoryOrder = stringPreferencesKey("category_order")
        // V0.3.2 P3: home category visibility — off ≠ unsubscribe, data is still saved
        val homeVisibleCategories = stringPreferencesKey("home_visible_categories")
        // V0.3.6: app UI language. Stored as AppLanguage.storageKey (stable, UI-language
        // neutral). Only affects presentation + newly generated AI content.
        val appLanguage = stringPreferencesKey("app_language")
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val onboarded: Flow<Boolean> = safeData.map { it[Keys.onboarded] ?: false }.distinctUntilChanged()
    val refreshIntervalMin: Flow<Int> = safeData.map { it[Keys.refreshIntervalMin] ?: 60 }.distinctUntilChanged()
    val autoRefreshOnOpen: Flow<Boolean> = safeData.map { it[Keys.autoRefreshOnOpen] ?: true }.distinctUntilChanged()
    val notificationsEnabled: Flow<Boolean> = safeData.map { it[Keys.notificationsEnabled] ?: true }.distinctUntilChanged()
    val notifyCategories: Flow<Set<String>> = safeData.map {
        it[Keys.notifyCategories] ?: "ai,tech,world,finance,energy,sports,zh,other"
    }.distinctUntilChanged().map { raw ->
        raw.split(",").filter(String::isNotBlank).toSet()
    }.distinctUntilChanged()
    val defaultCategory: Flow<String> = safeData.map { it[Keys.defaultCategory] ?: "all" }.distinctUntilChanged()
    val showRead: Flow<Boolean> = safeData.map { it[Keys.showRead] ?: true }.distinctUntilChanged()
    val lastBriefAt: Flow<Long> = safeData.map { it[Keys.lastBriefAt] ?: 0L }.distinctUntilChanged()
    val retentionDays: Flow<Int> = safeData.map { it[Keys.retentionDays] ?: 90 }.distinctUntilChanged()

    /** V0.3.6: app UI language. Default [AppLanguage.SYSTEM]. */
    val appLanguage: Flow<AppLanguage> =
        safeData.map { AppLanguage.fromStorage(it[Keys.appLanguage]) }.distinctUntilChanged()

    suspend fun snapshot(): SettingsSnapshot {
        val p = safeData.first()
        return SettingsSnapshot(
            onboarded = p[Keys.onboarded] ?: false,
            refreshIntervalMin = p[Keys.refreshIntervalMin] ?: 60,
            autoRefreshOnOpen = p[Keys.autoRefreshOnOpen] ?: true,
            notificationsEnabled = p[Keys.notificationsEnabled] ?: true,
            notifyCategories = (p[Keys.notifyCategories]
                ?: "ai,tech,world,finance,energy,sports,zh,other").split(",").filter(String::isNotBlank).toSet(),
        )
    }

    data class SettingsSnapshot(
        val onboarded: Boolean,
        val refreshIntervalMin: Int,
        val autoRefreshOnOpen: Boolean,
        val notificationsEnabled: Boolean,
        val notifyCategories: Set<String>,
    )

    suspend fun setOnboarded(v: Boolean) = appContext.dataStore.edit { it[Keys.onboarded] = v }
    suspend fun setRefreshInterval(min: Int) = appContext.dataStore.edit { it[Keys.refreshIntervalMin] = min }
    suspend fun setAutoRefreshOnOpen(v: Boolean) = appContext.dataStore.edit { it[Keys.autoRefreshOnOpen] = v }
    suspend fun setNotificationsEnabled(v: Boolean) = appContext.dataStore.edit { it[Keys.notificationsEnabled] = v }
    suspend fun setNotifyCategories(cats: Set<String>) =
        appContext.dataStore.edit { it[Keys.notifyCategories] = cats.joinToString(",") }
    suspend fun setDefaultCategory(c: String) = appContext.dataStore.edit { it[Keys.defaultCategory] = c }
    suspend fun setShowRead(v: Boolean) = appContext.dataStore.edit { it[Keys.showRead] = v }
    suspend fun setLastBriefAt(t: Long) = appContext.dataStore.edit { it[Keys.lastBriefAt] = t }
    suspend fun setRetentionDays(days: Int) = appContext.dataStore.edit { it[Keys.retentionDays] = days }

    /** V0.3.6: synchronous read used by [com.ljt.news.MainActivity.attachBaseContext]. */
    suspend fun appLanguageOnce(): AppLanguage =
        AppLanguage.fromStorage(safeData.first()[Keys.appLanguage])

    suspend fun setAppLanguage(mode: AppLanguage) {
        writeMirroredLanguage(appContext, mode)
        appContext.dataStore.edit { it[Keys.appLanguage] = mode.storageKey }
    }

    fun observeAiConfig(): Flow<AiConfig> = safeData.map {
        AiConfig(it[Keys.aiBaseUrl] ?: "", it[Keys.aiKeyCipher] ?: "", it[Keys.aiModel] ?: "")
    }.distinctUntilChanged()

    // ---------- V0.2.3 multi-provider ----------

    private fun decodeProviders(p: Preferences): List<ProviderConfig> {
        val raw = p[Keys.aiProvidersJson]
        if (!raw.isNullOrBlank()) {
            return runCatching { json.decodeFromString(ListSerializer(ProviderConfig.serializer()), raw) }
                .getOrDefault(emptyList())
        }
        val legacyBase = p[Keys.aiBaseUrl].orEmpty()
        val legacyModel = p[Keys.aiModel].orEmpty()
        return if (legacyBase.isNotBlank() && legacyModel.isNotBlank()) {
            listOf(
                ProviderConfig(
                    id = "default",
                    name = inferProviderName(legacyBase),
                    baseUrl = legacyBase,
                    model = legacyModel,
                    keyCipher = p[Keys.aiKeyCipher].orEmpty(),
                ),
            )
        } else {
            emptyList()
        }
    }

    /** Reads saved providers; migrates the legacy single config into the list on first read. */
    suspend fun providersOnce(): List<ProviderConfig> {
        val p = safeData.first()
        val raw = p[Keys.aiProvidersJson]
        if (!raw.isNullOrBlank()) {
            return runCatching { json.decodeFromString(ListSerializer(ProviderConfig.serializer()), raw) }
                .getOrDefault(emptyList())
        }
        // legacy single config -> migrate
        val migrated = decodeProviders(p)
        if (migrated.isNotEmpty()) {
            persistProviders(migrated, "default")
        }
        return migrated
    }

    fun observeProviders(): Flow<List<ProviderConfig>> = safeData.map { p ->
        listOf(p[Keys.aiProvidersJson], p[Keys.aiBaseUrl], p[Keys.aiModel], p[Keys.aiKeyCipher])
    }.distinctUntilChanged().map { (raw, legacyBase, legacyModel, legacyKey) ->
        if (raw.isNullOrBlank()) {
            if (!legacyBase.isNullOrBlank() && !legacyModel.isNullOrBlank()) {
                listOf(
                    ProviderConfig(
                        id = "default",
                        name = inferProviderName(legacyBase),
                        baseUrl = legacyBase,
                        model = legacyModel,
                        keyCipher = legacyKey.orEmpty(),
                    ),
                )
            } else emptyList()
        } else {
            runCatching { json.decodeFromString(ListSerializer(ProviderConfig.serializer()), raw) }
                .getOrDefault(emptyList())
        }
    }.distinctUntilChanged()

    private suspend fun persistProviders(list: List<ProviderConfig>, activeId: String) {
        appContext.dataStore.edit { p ->
            p[Keys.aiProvidersJson] = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
            p[Keys.aiActiveId] = activeId
        }
    }

    suspend fun activeProviderIdOnce(): String? =
        safeData.first()[Keys.aiActiveId]

    fun observeActiveProviderId(): Flow<String?> = safeData.map { it[Keys.aiActiveId] }.distinctUntilChanged()

    suspend fun saveProvider(cfg: ProviderConfig, makeActive: Boolean = true) {
        appContext.dataStore.edit { p ->
            val list = decodeProviders(p).toMutableList()
            val idx = list.indexOfFirst { it.id == cfg.id }
            if (idx >= 0) list[idx] = cfg else list.add(cfg)
            val currentActive = p[Keys.aiActiveId]
            val activeId = if (makeActive || list.none { it.id == currentActive }) cfg.id else currentActive ?: cfg.id
            p[Keys.aiProvidersJson] = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
            p[Keys.aiActiveId] = activeId
        }
    }

    suspend fun deleteProvider(id: String) {
        appContext.dataStore.edit { p ->
            val list = decodeProviders(p).filterNot { it.id == id }
            val currentActive = p[Keys.aiActiveId]
            val newActive = when {
                currentActive != id -> currentActive
                list.isNotEmpty() -> list.first().id
                else -> null
            }
            p[Keys.aiProvidersJson] = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
            if (newActive != null) p[Keys.aiActiveId] = newActive else p.remove(Keys.aiActiveId)
        }
    }

    suspend fun setActiveProvider(id: String) {
        appContext.dataStore.edit { it[Keys.aiActiveId] = id }
    }

    /** Active provider as AiConfig; falls back through active → first → legacy. */
    suspend fun aiConfigOnce(): AiConfig {
        val p = safeData.first()
        val list = decodeProviders(p)
        val activeId = p[Keys.aiActiveId]
        val chosen = list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
        if (chosen != null) return AiConfig(chosen.baseUrl, chosen.keyCipher, chosen.model)
        // no providers at all — fall back to legacy keys (fresh install)
        return AiConfig(p[Keys.aiBaseUrl] ?: "", p[Keys.aiKeyCipher] ?: "", p[Keys.aiModel] ?: "")
    }

    private fun inferProviderName(baseUrl: String): String {
        val host = Regex("https?://([^/]+)").find(baseUrl)?.groupValues?.get(1) ?: baseUrl
        return when {
            "bigmodel" in host -> "智谱 GLM"
            "deepseek" in host -> "DeepSeek"
            "moonshot" in host -> "Kimi"
            "openrouter" in host -> "OpenRouter"
            "dashscope" in host -> "通义 Qwen"
            "siliconflow" in host -> "硅基流动"
            "googleapis" in host -> "Gemini"
            else -> host.substringBefore(".")
        }
    }

    // ---------- V0.2.3 reading experience & home order ----------

    /** 0 = small, 1 = medium, 2 = large */
    val readerFontScale: Flow<Int> = safeData.map { it[Keys.readerFontScale] ?: 1 }.distinctUntilChanged()
    /** "system" | "light" | "dark" — applies to the reader screen only */
    val readerTheme: Flow<String> = safeData.map { it[Keys.readerTheme] ?: "system" }.distinctUntilChanged()
    /** csv of category ids for home tab order ("all"/"hot" always pinned in front by UI) */
    val categoryOrder: Flow<List<String>> = safeData.map { it[Keys.categoryOrder] ?: "" }
        .distinctUntilChanged()
        .map { raw -> raw.split(",").filter(String::isNotBlank) }
        .distinctUntilChanged()

    /** V0.3.2 P3: categories visible on the home tab row (default: all). Off = hidden on
     *  home only; subscriptions and data are untouched. */
    val homeVisibleCategories: Flow<Set<String>> = safeData.map { it[Keys.homeVisibleCategories] }
        .distinctUntilChanged()
        .map { raw ->
            if (raw.isNullOrBlank()) com.ljt.news.data.repo.NewsRepository.CATEGORIES.toSet()
            else raw.split(",").filter(String::isNotBlank).toSet()
        }.distinctUntilChanged()

    suspend fun setReaderFontScale(v: Int) = appContext.dataStore.edit { it[Keys.readerFontScale] = v.coerceIn(0, 2) }
    suspend fun setReaderTheme(v: String) = appContext.dataStore.edit { it[Keys.readerTheme] = v }
    suspend fun setCategoryOrder(order: List<String>) =
        appContext.dataStore.edit { it[Keys.categoryOrder] = order.joinToString(",") }

    /** V0.3.2 P3: turn one home category on/off (CSV persist, default-on semantics). */
    suspend fun setHomeCategoryVisible(category: String, on: Boolean) {
        appContext.dataStore.edit { p ->
            val current = (p[Keys.homeVisibleCategories]
                ?.takeIf { it.isNotBlank() }?.split(",")?.filter(String::isNotBlank)
                ?: com.ljt.news.data.repo.NewsRepository.CATEGORIES).toMutableSet()
            if (on) current.add(category) else current.remove(category)
            p[Keys.homeVisibleCategories] = current.joinToString(",")
        }
    }

    suspend fun saveAi(baseUrl: String, keyCipher: String, model: String) = appContext.dataStore.edit {
        if (baseUrl.isNotBlank()) it[Keys.aiBaseUrl] = baseUrl.trimEnd('/')
        if (keyCipher.isNotEmpty()) it[Keys.aiKeyCipher] = keyCipher
        if (model.isNotBlank()) it[Keys.aiModel] = model.trim()
    }

    companion object {
        private const val LOCALE_MIRROR_PREFS = "app_locale_mirror"
        private const val LOCALE_MIRROR_KEY = "app_language"

        /** Synchronous locale mirror for MainActivity.attachBaseContext (avoids cold-start runBlocking). */
        fun readMirroredLanguage(context: Context): AppLanguage? = runCatching {
            val prefs = context.getSharedPreferences(LOCALE_MIRROR_PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString(LOCALE_MIRROR_KEY, null) ?: return null
            AppLanguage.fromStorage(raw)
        }.getOrNull()

        fun writeMirroredLanguage(context: Context, mode: AppLanguage) {
            runCatching {
                context.getSharedPreferences(LOCALE_MIRROR_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(LOCALE_MIRROR_KEY, mode.storageKey)
                    .apply()
            }
        }
    }
}
