package com.example.util

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.view.View
import com.example.ui.theme.AppLanguage
import java.util.Locale

object LocaleHelper {
    private const val PREFS_NAME = "aether_locale_prefs"
    private const val KEY_APP_LANGUAGE = "app_language"
    private val systemDefaultLocale: Locale = Locale.getDefault()

    fun getSavedLanguage(context: Context): AppLanguage {
        val raw = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_APP_LANGUAGE, AppLanguage.SYSTEM.name)
        }.getOrNull()
        return when (raw) {
            AppLanguage.PERSIAN.name -> AppLanguage.PERSIAN
            AppLanguage.ENGLISH.name -> AppLanguage.ENGLISH
            else -> AppLanguage.SYSTEM
        }
    }

    fun getEffectiveLanguage(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = runCatching { context.getSystemService(LocaleManager::class.java) }.getOrNull()
            if (lm != null) {
                val appLocales = lm.applicationLocales
                if (!appLocales.isEmpty) {
                    val tag = appLocales[0]?.language.orEmpty()
                    if (tag.equals("fa", ignoreCase = true)) return AppLanguage.PERSIAN
                    if (tag.equals("en", ignoreCase = true)) return AppLanguage.ENGLISH
                }
            }
        }
        return getSavedLanguage(context)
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
                    systemDefaultLocale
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

    /**
     * Builds a minimal delta Configuration overriding only locale and layoutDirection so
     * ContextThemeWrapper.applyOverrideConfiguration preserves dynamic display/window metrics
     * and keeps the Activity's base ContextImpl intact.
     */
    fun createOverrideConfiguration(baseContext: Context): Configuration? {
        val language = getEffectiveLanguage(baseContext)
        val baseConfig = baseContext.resources.configuration
        if (language == AppLanguage.SYSTEM) {
            val sysLocale = resolveLocale(AppLanguage.SYSTEM, baseConfig)
            Locale.setDefault(sysLocale)
            return null
        }

        val targetLocale = resolveLocale(language, baseConfig)
        Locale.setDefault(targetLocale)

        val currentLocale = if (!baseConfig.locales.isEmpty) baseConfig.locales[0] else null
        val targetDir = if (isPersian(language, baseConfig)) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        if (currentLocale?.language.equals(targetLocale.language, ignoreCase = true) &&
            baseConfig.layoutDirection == targetDir
        ) {
            return null
        }

        return Configuration().apply {
            setLocale(targetLocale)
            setLocales(LocaleList(targetLocale))
            setLayoutDirection(targetLocale)
        }
    }

    fun applyLanguage(context: Context, language: AppLanguage) {
        saveLanguage(context, language)
        val targetLocale = resolveLocale(language, context.resources.configuration)
        Locale.setDefault(targetLocale)

        val activity = context.findActivity()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = runCatching { context.getSystemService(LocaleManager::class.java) }.getOrNull()
            if (lm != null) {
                val targetList = when (language) {
                    AppLanguage.PERSIAN -> LocaleList.forLanguageTags("fa")
                    AppLanguage.ENGLISH -> LocaleList.forLanguageTags("en")
                    AppLanguage.SYSTEM -> LocaleList.getEmptyLocaleList()
                }
                val currentTags = lm.applicationLocales.toLanguageTags()
                val targetTags = targetList.toLanguageTags()
                Handler(Looper.getMainLooper()).post {
                    if (currentTags != targetTags) {
                        lm.applicationLocales = targetList
                    } else if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                        activity.recreate()
                    }
                }
                return
            }
        }

        if (activity != null) {
            Handler(Looper.getMainLooper()).post {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    activity.recreate()
                }
            }
        }
    }

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
