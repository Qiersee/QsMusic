package app.qsmusic.core.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

object AppLanguage {
    private fun preferences(context: Context) =
        context.getSharedPreferences("app_language", Context.MODE_PRIVATE)

    fun tag(context: Context): String = if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags().substringBefore(',')
    } else {
        preferences(context).getString("tag", "").orEmpty()
    }

    fun localized(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val tag = tag(context)
        if (tag.isEmpty()) return context
        val override = Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) }
        return context.createConfigurationContext(override)
    }

    fun select(context: Context, tag: String, reload: () -> Unit = {}) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            preferences(context).edit().putString("tag", tag).apply()
            reload()
        }
    }
}
