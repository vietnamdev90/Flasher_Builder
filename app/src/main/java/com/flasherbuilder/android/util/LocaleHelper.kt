package com.flasherbuilder.android.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object LocaleHelper {
    private const val PREFS_NAME = "app_locale_prefs"
    private const val KEY_LANG = "selected_language"
    const val LANG_VI = "vi"
    const val LANG_EN = "en"

    @JvmStatic
    fun getLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LANG, null)
        if (saved == LANG_VI || saved == LANG_EN) {
            return saved
        }
        val sysLang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (sysLang == LANG_VI) LANG_VI else LANG_EN
    }

    @JvmStatic
    fun setLanguage(context: Context, lang: String) {
        val normalized = if (lang == LANG_VI) LANG_VI else LANG_EN
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, normalized)
            .apply()
    }

    @JvmStatic
    fun toggleLanguage(context: Context): String {
        val next = if (getLanguage(context) == LANG_VI) LANG_EN else LANG_VI
        setLanguage(context, next)
        return next
    }

    @JvmStatic
    fun wrap(base: Context): Context {
        val lang = getLanguage(base)
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
