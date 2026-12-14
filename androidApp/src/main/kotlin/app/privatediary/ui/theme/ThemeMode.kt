package app.privatediary.ui.theme

/**
 * Light/dark choice (SPEC 4.15, docs/design/android-ui.md section 2). Stored as [key] in a plain DataStore that is
 * readable before unlock (SPEC 3.5: the lock screen must draw in the right theme); holds nothing else.
 */
enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        /** An unknown or missing value means [SYSTEM]. */
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}
