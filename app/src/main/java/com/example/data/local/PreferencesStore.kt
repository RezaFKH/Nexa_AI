package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.util.LocaleHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aether_prefs")

class PreferencesStore(private val context: Context) {
    private object Keys {
        val BACKEND_ENABLED = booleanPreferencesKey("backend_enabled")
        val BACKEND_URL = stringPreferencesKey("backend_url")
        val ACTIVE_PROVIDER_ID = stringPreferencesKey("active_provider_id")
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        val THINK_MODE = booleanPreferencesKey("think_mode")
        val SEARCH_GROUNDING = booleanPreferencesKey("search_grounding")
        val RESEARCH_MODE = booleanPreferencesKey("research_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val SKILLS_SEEDED = booleanPreferencesKey("skills_seeded")
        val NOTIFICATION_PROMPTED = booleanPreferencesKey("notification_prompted")
        val TERMUX_MODE = booleanPreferencesKey("termux_mode")
        val TERMUX_CONFIRM_BEFORE_RUN = booleanPreferencesKey("termux_confirm_before_run")
        val TERMUX_WORKDIR = stringPreferencesKey("termux_workdir")
        val TERMUX_CONNECTED = booleanPreferencesKey("termux_connected")
    }

    val backendEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.BACKEND_ENABLED] ?: false }
    val backendUrl: Flow<String> = context.dataStore.data.map { it[Keys.BACKEND_URL] ?: "http://10.0.2.2:3000" }
    val activeProviderId: Flow<String?> = context.dataStore.data.map { it[Keys.ACTIVE_PROVIDER_ID] }
    val activeModelId: Flow<String?> = context.dataStore.data.map { it[Keys.ACTIVE_MODEL_ID] }
    val thinkMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.THINK_MODE] ?: false }
    val searchGrounding: Flow<Boolean> = context.dataStore.data.map { it[Keys.SEARCH_GROUNDING] ?: true }
    val researchMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.RESEARCH_MODE] ?: false }
    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        when (prefs[Keys.THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }
    val appLanguage: Flow<AppLanguage> = context.dataStore.data.map { prefs ->
        when (prefs[Keys.APP_LANGUAGE]) {
            AppLanguage.PERSIAN.name -> AppLanguage.PERSIAN
            AppLanguage.ENGLISH.name -> AppLanguage.ENGLISH
            AppLanguage.SYSTEM.name -> AppLanguage.SYSTEM
            else -> LocaleHelper.getEffectiveLanguage(context)
        }
    }
    val skillsSeeded: Flow<Boolean> = context.dataStore.data.map { it[Keys.SKILLS_SEEDED] ?: false }
    val notificationPrompted: Flow<Boolean> = context.dataStore.data.map { it[Keys.NOTIFICATION_PROMPTED] ?: false }
    val termuxMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.TERMUX_MODE] ?: false }
    val termuxConfirmBeforeRun: Flow<Boolean> = context.dataStore.data.map { it[Keys.TERMUX_CONFIRM_BEFORE_RUN] ?: true }
    val termuxWorkDir: Flow<String> = context.dataStore.data.map {
        it[Keys.TERMUX_WORKDIR]?.takeIf { dir -> dir.isNotBlank() }
            ?: com.example.termux.TermuxBridge.DEFAULT_WORKDIR
    }
    val termuxConnected: Flow<Boolean> = context.dataStore.data.map { it[Keys.TERMUX_CONNECTED] ?: false }

    suspend fun setBackendConfig(enabled: Boolean, url: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BACKEND_ENABLED] = enabled
            prefs[Keys.BACKEND_URL] = url.trim().trimEnd('/')
        }
    }

    suspend fun setActiveSelection(providerId: String?, modelId: String?) {
        context.dataStore.edit { prefs ->
            if (providerId != null) prefs[Keys.ACTIVE_PROVIDER_ID] = providerId else prefs.remove(Keys.ACTIVE_PROVIDER_ID)
            if (modelId != null) prefs[Keys.ACTIVE_MODEL_ID] = modelId else prefs.remove(Keys.ACTIVE_MODEL_ID)
        }
    }

    suspend fun setThinkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.THINK_MODE] = enabled }
    }

    suspend fun setSearchGrounding(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SEARCH_GROUNDING] = enabled }
    }

    suspend fun setResearchMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.RESEARCH_MODE] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    fun saveAppLanguageSync(language: AppLanguage) {
        LocaleHelper.saveLanguage(context, language)
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        LocaleHelper.saveLanguage(context, language)
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun markSkillsSeeded() {
        context.dataStore.edit { it[Keys.SKILLS_SEEDED] = true }
    }

    suspend fun markNotificationPrompted() {
        context.dataStore.edit { it[Keys.NOTIFICATION_PROMPTED] = true }
    }

    suspend fun setTermuxMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TERMUX_MODE] = enabled }
    }

    suspend fun setTermuxConfirmBeforeRun(confirm: Boolean) {
        context.dataStore.edit { it[Keys.TERMUX_CONFIRM_BEFORE_RUN] = confirm }
    }

    suspend fun setTermuxWorkDir(workDir: String) {
        val cleaned = workDir.trim().ifBlank { com.example.termux.TermuxBridge.DEFAULT_WORKDIR }
        context.dataStore.edit { it[Keys.TERMUX_WORKDIR] = cleaned }
    }

    suspend fun setTermuxConnected(connected: Boolean) {
        context.dataStore.edit { it[Keys.TERMUX_CONNECTED] = connected }
    }
}
