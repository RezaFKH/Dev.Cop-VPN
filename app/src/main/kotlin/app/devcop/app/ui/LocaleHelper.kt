package app.devcop.app.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Per-app locale wrapper for pre-Android-13 devices. On 13+ we rely on the
 * manifest localeConfig; here we additionally wrap the base context so the
 * setting works on minSdk 26 too.
 */
object LocaleHelper {
    fun wrap(context: Context, language: AppLanguage): Context {
        if (language == AppLanguage.SYSTEM) return context
        val locale = Locale.forLanguageTag(if (language == AppLanguage.FA) "fa" else "en")
        Locale.setDefault(locale)
        val config: Configuration = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
