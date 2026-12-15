package app.privatediary.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi

/**
 * The app's own language (docs/design/android-ui.md section 6), through the framework's per-app language API
 * (`LocaleManager`, API 33+; no appcompat). Older phones follow the system language and do not show the setting.
 * The choice is kept by Android itself, not by the app.
 */
object AppLanguage {
    /** "" follows the system; otherwise one of [TAGS]. */
    const val SYSTEM: String = ""
    val TAGS: List<String> = listOf("vi", "en")

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The chosen language tag, or [SYSTEM]. Always [SYSTEM] below API 33. */
    fun current(context: Context): String =
        if (isSupported) currentApi33(context) else SYSTEM

    /** Applies [tag] ([SYSTEM] or one of [TAGS]); Android recreates the Activity in the new language. */
    fun set(context: Context, tag: String) {
        if (isSupported) setApi33(context, tag)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun currentApi33(context: Context): String {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        return if (locales.isEmpty) SYSTEM else locales[0].language.takeIf { it in TAGS } ?: SYSTEM
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setApi33(context: Context, tag: String) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (tag == SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }
}
