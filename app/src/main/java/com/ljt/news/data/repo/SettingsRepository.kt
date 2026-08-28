package com.ljt.news.data.repo

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ljt.news.data.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "settings")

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

class SettingsRepository(private val context: Context) {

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

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[Keys.onboarded] ?: false }
    val refreshIntervalMin: Flow<Int> = context.dataStore.data.map { it[Keys.refreshIntervalMin] ?: 60 }
    val autoRefreshOnOpen: Flow<Boolean> = context.dataStore.data.map { it[Keys.autoRefreshOnOpen] ?: true }
    val notificationsEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.notificationsEnabled] ?: true }
    val notifyCategories: Flow<Set<String>> = context.dataStore.data.map {
        (it[Keys.notifyCategories] ?: "ai,tech,world,finance,energy,sports,zh,other").split(",").filter(String::isNotBlank).toSet()
    }
    val defaultCategory: Flow<String> = context.dataStore.data.map { it[Keys.defaultCategory] ?: "all" }
    val showRead: Flow<Boolean> = context.dataStore.data.map { it[Keys.showRead] ?: true }
    val lastBriefAt: Flow<Long> = context.dataStore.data.map { it[Keys.lastBriefAt] ?: 0L }
    val retentionDays: Flow<Int> = context.dataStore.data.map { it[Keys.retentionDays] ?: 90 }

    /** V0.3.6: app UI language. Default [AppLanguage.SYSTEM]. */
    val appLanguage: Flow<AppLanguage> =
        context.dataStore.data.map { AppLanguage.fromStorage(it[Keys.appLanguage]) }

    suspend fun snapshot(): SettingsSnapshot {
        val p = context.dataStore.data.first()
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

    suspend fun setOnboarded(v: Boolean) = context.dataStore.edit { it[Keys.onboarded] = v }
    suspend fun setRefreshInterval(min: Int) = context.dataStore.edit { it[Keys.refreshIntervalMin] = min }
    suspend fun setAutoRefreshOnOpen(v: Boolean) = context.dataStore.edit { it[Keys.autoRefreshOnOpen] = v }
    suspend fun setNotificationsEnabled(v: Boolean) = context.dataStore.edit { it[Keys.notificationsEnabled] = v }
    suspend fun setNotifyCategories(cats: Set<String>) =
        context.dataStore.edit { it[Keys.notifyCategories] = cats.joinToString(",") }
    suspend fun setDefaultCategory(c: String) = context.dataStore.edit { it[Keys.defaultCategory] = c }
    suspend fun setShowRead(v: Boolean) = context.dataStore.edit { it[Keys.showRead] = v }
    suspend fun setLastBriefAt(t: Long) = context.dataStore.edit { it[Keys.lastBriefAt] = t }
    suspend fun setRetentionDays(days: Int) = context.dataStore.edit { it[Keys.retentionDays] = days }

    /** V0.3.6: synchronous read used by [com.ljt.news.MainActivity.attachBaseContext]. */
    suspend fun appLanguageOnce(): AppLanguage =
        AppLanguage.fromStorage(context.dataStore.data.first()[Keys.appLanguage])

    suspend fun setAppLanguage(mode: AppLanguage) =
        context.dataStore.edit { it[Keys.appLanguage] = mode.storageKey }

    fun observeAiConfig(): Flow<AiConfig> = context.dataStore.data.map {
        AiConfig(it[Keys.aiBaseUrl] ?: "", it[Keys.aiKeyCipher] ?: "", it[Keys.aiModel] ?: "")
    }

    // ---------- V0.2.3 multi-provider ----------

    /** Reads saved providers; migrates the legacy single config into the list on first read. */
    suspend fun providersOnce(): List<ProviderConfig> {
        val p = context.dataStore.data.first()
        val raw = p[Keys.aiProvidersJson]
        if (!raw.isNullOrBlank()) {
            return runCatching { json.decodeFromString(ListSerializer(ProviderConfig.serializer()), raw) }
                .getOrDefault(emptyList())
        }
        // legacy single config -> migrate
        val legacyBase = p[Keys.aiBaseUrl].orEmpty()
        val legacyModel = p[Keys.aiModel].orEmpty()
        if (legacyBase.isNotBlank() && legacyModel.isNotBlank()) {
            val migrated = listOf(
                ProviderConfig(
                    id = "default",
                    name = inferProviderName(legacyBase),
                    baseUrl = legacyBase,
                    model = legacyModel,
                    keyCipher = p[Keys.aiKeyCipher].orEmpty(),
                ),
            )
            persistProviders(migrated, "default")
            return migrated
        }
        return emptyList()
    }

    fun observeProviders(): Flow<List<ProviderConfig>> = context.dataStore.data.map { p ->
        val raw = p[Keys.aiProvidersJson]
        if (raw.isNullOrBlank()) {
            val legacyBase = p[Keys.aiBaseUrl].orEmpty()
            val legacyModel = p[Keys.aiModel].orEmpty()
            if (legacyBase.isNotBlank() && legacyModel.isNotBlank()) {
                listOf(
                    ProviderConfig(
                        id = "default",
                        name = inferProviderName(legacyBase),
                        baseUrl = legacyBase,
                        model = legacyModel,
                        keyCipher = p[Keys.aiKeyCipher].orEmpty(),
                    ),
                )
            } else emptyList()
        } else {
            runCatching { json.decodeFromString(ListSerializer(ProviderConfig.serializer()), raw) }
                .getOrDefault(emptyList())
        }
    }

    private suspend fun persistProviders(list: List<ProviderConfig>, activeId: String) {
        context.dataStore.edit { p ->
            p[Keys.aiProvidersJson] = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
            p[Keys.aiActiveId] = activeId
        }
    }

    suspend fun activeProviderIdOnce(): String? =
        context.dataStore.data.first()[Keys.aiActiveId]

    fun observeActiveProviderId(): Flow<String?> = context.dataStore.data.map { it[Keys.aiActiveId] }

    suspend fun saveProvider(cfg: ProviderConfig, makeActive: Boolean = true) {
        val list = providersOnce().toMutableList()
        val idx = list.indexOfFirst { it.id == cfg.id }
        if (idx >= 0) list[idx] = cfg else list.add(cfg)
        val currentActive = activeProviderIdOnce()
        val activeId = if (makeActive || list.none { it.id == currentActive }) cfg.id else currentActive ?: cfg.id
        persistProviders(list, activeId)
    }

    suspend fun deleteProvider(id: String) {
        val list = providersOnce().filterNot { it.id == id }
        val currentActive = activeProviderIdOnce()
        val newActive = when {
            currentActive != id -> currentActive
            list.isNotEmpty() -> list.first().id
            else -> null
        }
        context.dataStore.edit { p ->
            p[Keys.aiProvidersJson] = json.encodeToString(ListSerializer(ProviderConfig.serializer()), list)
            if (newActive != null) p[Keys.aiActiveId] = newActive else p.remove(Keys.aiActiveId)
        }
    }

    suspend fun setActiveProvider(id: String) {
        context.dataStore.edit { it[Keys.aiActiveId] = id }
    }

    /** Active provider as AiConfig; falls back through active → first → legacy. */
    suspend fun aiConfigOnce(): AiConfig {
        val list = providersOnce()
        val activeId = activeProviderIdOnce()
        val chosen = list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
        if (chosen != null) return AiConfig(chosen.baseUrl, chosen.keyCipher, chosen.model)
        // no providers at all — fall back to legacy keys (fresh install)
        val p = context.dataStore.data.first()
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
    val readerFontScale: Flow<Int> = context.dataStore.data.map { it[Keys.readerFontScale] ?: 1 }
    /** "system" | "light" | "dark" — applies to the reader screen only */
    val readerTheme: Flow<String> = context.dataStore.data.map { it[Keys.readerTheme] ?: "system" }
    /** csv of category ids for home tab order ("all"/"hot" always pinned in front by UI) */
    val categoryOrder: Flow<List<String>> = context.dataStore.data.map {
        (it[Keys.categoryOrder] ?: "").split(",").filter(String::isNotBlank)
    }

    /** V0.3.2 P3: categories visible on the home tab row (default: all). Off = hidden on
     *  home only; subscriptions and data are untouched. */
    val homeVisibleCategories: Flow<Set<String>> = context.dataStore.data.map {
        val raw = it[Keys.homeVisibleCategories]
        if (raw.isNullOrBlank()) com.ljt.news.data.repo.NewsRepository.CATEGORIES.toSet()
        else raw.split(",").filter(String::isNotBlank).toSet()
    }

    suspend fun setReaderFontScale(v: Int) = context.dataStore.edit { it[Keys.readerFontScale] = v.coerceIn(0, 2) }
    suspend fun setReaderTheme(v: String) = context.dataStore.edit { it[Keys.readerTheme] = v }
    suspend fun setCategoryOrder(order: List<String>) =
        context.dataStore.edit { it[Keys.categoryOrder] = order.joinToString(",") }

    /** V0.3.2 P3: turn one home category on/off (CSV persist, default-on semantics). */
    suspend fun setHomeCategoryVisible(category: String, on: Boolean) {
        context.dataStore.edit { p ->
            val current = (p[Keys.homeVisibleCategories]
                ?.takeIf { it.isNotBlank() }?.split(",")?.filter(String::isNotBlank)
                ?: com.ljt.news.data.repo.NewsRepository.CATEGORIES).toMutableSet()
            if (on) current.add(category) else current.remove(category)
            p[Keys.homeVisibleCategories] = current.joinToString(",")
        }
    }

    suspend fun saveAi(baseUrl: String, keyCipher: String, model: String) = context.dataStore.edit {
        if (baseUrl.isNotBlank()) it[Keys.aiBaseUrl] = baseUrl.trimEnd('/')
        if (keyCipher.isNotEmpty()) it[Keys.aiKeyCipher] = keyCipher
        if (model.isNotBlank()) it[Keys.aiModel] = model.trim()
    }
}
