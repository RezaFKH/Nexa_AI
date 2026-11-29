package com.example.util

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import com.example.ui.theme.AppLanguage
import java.util.Locale

object LocaleHelper {
    private const val PREFS_NAME = "aether_locale_prefs"
    private const val KEY_APP_LANGUAGE = "app_language"

    fun getSavedLanguage(context: Context): AppLanguage {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_APP_LANGUAGE, AppLanguage.SYSTEM.name)
        return when (raw) {
            AppLanguage.PERSIAN.name -> AppLanguage.PERSIAN
            AppLanguage.ENGLISH.name -> AppLanguage.ENGLISH
            else -> AppLanguage.SYSTEM
        }
    }

    fun saveLanguage(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_LANGUAGE, language.name)
            .commit()
    }

    fun resolveLocale(language: AppLanguage, configuration: Configuration? = null): Locale {
        return when (language) {
            AppLanguage.PERSIAN -> Locale.forLanguageTag("fa")
            AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.SYSTEM -> {
                val locales = configuration?.locales
                if (locales != null && !locales.isEmpty) {
                    locales[0]
                } else {
                    Locale.getDefault()
                }
            }
        }
    }

    fun isPersian(language: AppLanguage, configuration: Configuration? = null): Boolean {
        return when (language) {
            AppLanguage.PERSIAN -> true
            AppLanguage.ENGLISH -> false
            AppLanguage.SYSTEM -> resolveLocale(language, configuration).language.equals("fa", ignoreCase = true)
        }
    }

    fun wrapContext(newBase: Context): Context {
        val language = getSavedLanguage(newBase)
        if (language == AppLanguage.SYSTEM) {
            return newBase
        }
        val locale = resolveLocale(language, newBase.resources.configuration)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
            setLayoutDirection(locale)
        }
        return newBase.createConfigurationContext(config)
    }
}
