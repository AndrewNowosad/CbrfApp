package ru.cbrf.rates.util

import android.content.Context
import android.content.res.Configuration
import ru.cbrf.rates.data.local.prefs.AppPreferences
import java.util.Locale

object LocaleHelper {
    fun wrap(base: Context): Context {
        selectedLocaleOrNull(base)?.let { Locale.setDefault(it) }
        return localized(base)
    }

    /**
     * [context] with resources in the app-selected language, without touching the default locale.
     * For contexts the app doesn't own (e.g. Glance widgets).
     */
    fun localized(context: Context): Context {
        val locale = selectedLocaleOrNull(context) ?: return context
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    /**
     * Locale chosen in app settings, or the system default when set to AUTO.
     * Usable outside Activity contexts (e.g. Glance widgets).
     */
    fun selectedLocale(context: Context): Locale =
        selectedLocaleOrNull(context) ?: Locale.getDefault()

    private fun selectedLocaleOrNull(context: Context): Locale? {
        val lang = context.getSharedPreferences(AppPreferences.LANG_PREFS, Context.MODE_PRIVATE)
            .getString(AppPreferences.KEY_LANGUAGE_SP, "AUTO") ?: "AUTO"
        return when (lang) {
            "RU" -> Locale("ru")
            "EN" -> Locale("en")
            else -> null
        }
    }
}
