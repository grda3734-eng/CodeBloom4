package com.example.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.view.View
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.text.TextUtilsCompat
import java.util.Locale

enum class AppLanguage(
    val tag: String,
    val nativeName: String,
    val englishName: String,
    val codeBadge: String,
    val explicitRtl: Boolean?
) {
    SYSTEM("system", "System Default", "System Auto", "AUTO", null),
    ENGLISH("en", "English", "English", "EN", false),
    PERSIAN("fa", "فارسی", "Persian", "FA", true),
    ARABIC("ar", "العربية", "Arabic", "AR", true),
    SPANISH("es", "Español", "Spanish", "ES", false),
    FRENCH("fr", "Français", "French", "FR", false),
    GERMAN("de", "Deutsch", "German", "DE", false),
    CHINESE("zh", "简体中文", "Chinese", "ZH", false),
    JAPANESE("ja", "日本語", "Japanese", "JA", false);

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: SYSTEM
    }
}

object StudioLocaleManager {

    private val systemDefaultLocale: Locale = Locale.getDefault()

    fun resolveLocale(language: AppLanguage): Locale {
        return if (language == AppLanguage.SYSTEM) {
            systemDefaultLocale
        } else {
            Locale.forLanguageTag(language.tag)
        }
    }

    fun isRtl(language: AppLanguage): Boolean {
        language.explicitRtl?.let { return it }
        val locale = resolveLocale(language)
        return TextUtilsCompat.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
    }

    fun layoutDirectionFor(language: AppLanguage): LayoutDirection =
        if (isRtl(language)) LayoutDirection.Rtl else LayoutDirection.Ltr

    fun createLocalizedContextWrapper(baseContext: Context, language: AppLanguage): Pair<Context, Configuration> {
        val locale = resolveLocale(language)
        Locale.setDefault(locale)
        val newConfig = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val resourceContext = baseContext.createConfigurationContext(newConfig)

        // Wrap baseContext (preserving Activity chain for CredentialManager / startActivity)
        // while delegating resources & assets to the new locale configuration.
        val wrapped = object : ContextWrapper(baseContext) {
            override fun getResources() = resourceContext.resources
            override fun getAssets() = resourceContext.assets
            override fun createConfigurationContext(overrideConfiguration: Configuration): Context {
                return resourceContext.createConfigurationContext(overrideConfiguration)
            }
        }
        return wrapped to newConfig
    }

    fun syncPlatformPerAppLocale(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val localeManager = context.getSystemService(LocaleManager::class.java)
                val targetList = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList(Locale.forLanguageTag(language.tag))
                }
                if (localeManager.applicationLocales != targetList) {
                    localeManager.applicationLocales = targetList
                }
            }
        }
    }
}

tailrec fun Context?.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
