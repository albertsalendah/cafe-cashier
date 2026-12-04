package com.albertsalendah.cafecashier.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

/** The languages the café can choose in Settings. SYSTEM follows the phone's own language. */
enum class AppLanguage(val code: String, val tag: String?) {
    SYSTEM("system", null),
    ENGLISH("en", "en"),
    INDONESIAN("id", "id")
}

/** Unknown or missing codes mean "follow the phone". */
fun appLanguageFromCode(code: String?): AppLanguage =
    AppLanguage.entries.firstOrNull { it.code == code } ?: AppLanguage.SYSTEM

// The chosen language is a setting of THIS phone (not of the café), so it lives in SharedPreferences
// and is not part of a backup, like the last signed-in user.
class LanguageStore(context: Context) {
    private val prefs = context.getSharedPreferences("language", Context.MODE_PRIVATE)

    fun get(): AppLanguage = appLanguageFromCode(prefs.getString("language", null))

    fun set(language: AppLanguage) {
        prefs.edit().putString("language", language.code).commit()
    }
}

// A copy of this context that uses [language] for texts, dates and so on. Called from attachBaseContext
// of the Application and of the activity, so every screen reads the chosen language. SYSTEM uses the
// phone's own language list, which also undoes an earlier choice made in the same process.
fun Context.withLanguage(language: AppLanguage): Context {
    val tag = language.tag
    val locales = if (tag == null) {
        Resources.getSystem().configuration.locales
    } else {
        LocaleList(Locale.forLanguageTag(tag))
    }
    Locale.setDefault(locales[0])
    val config = Configuration(resources.configuration)
    config.setLocales(locales)
    return createConfigurationContext(config)
}
