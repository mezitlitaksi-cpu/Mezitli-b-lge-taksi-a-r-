package com.mezitlibolgetaksi.musteri

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object AppLanguage {
    private const val PREFS = "app_preferences"
    private const val KEY = "language"

    val codes = arrayOf("tr", "en", "ar", "ru", "de", "fr")
    val names = arrayOf("Türkçe", "English", "العربية", "Русский", "Deutsch", "Français")

    fun current(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "tr") ?: "tr"

    fun save(context: Context, code: String) {
        if (code in codes) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, code).apply()
    }

    fun wrap(context: Context): Context {
        val locale = Locale.forLanguageTag(current(context))
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
