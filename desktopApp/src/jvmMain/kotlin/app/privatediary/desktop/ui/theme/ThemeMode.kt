package app.privatediary.desktop.ui.theme

/** The theme choice in Settings (docs/design/desktop-ui.md section 1): follow Windows (default), light or dark. */
enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    /** Whether the app is dark, given whether Windows apps are dark now ([systemDark]). */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /** The mode stored as [key]; anything unknown (or null) means [SYSTEM]. */
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}
