package app.privatediary.shared.backup

import app.privatediary.shared.model.BackupSettings

/**
 * The only settings a backup carries (SPEC 7.1: display and writing settings of SPEC 4.15; never keys, security
 * settings, reminders or paired devices), each with the values it may take. 4b reads and writes settings with these
 * key names. Adding a key here is a SPEC change (SPEC 7.1 lists them).
 */
object BackupSettingKeys {
    const val THEME: String = "theme"
    const val FONT_SCALE: String = "font_scale"
    const val WEEK_START: String = "week_start"
    const val LANGUAGE: String = "language"
    const val MOOD_ENABLED: String = "mood_enabled"
    const val ON_THIS_DAY_ENABLED: String = "on_this_day_enabled"

    private const val MIN_FONT_SCALE = 0.5
    private const val MAX_FONT_SCALE = 2.0
    private val DECIMAL = Regex("^[0-9]\\.[0-9]{1,2}$")
    private val BOOLEANS = setOf("true", "false")

    private val RULES: Map<String, (String) -> Boolean> = mapOf(
        THEME to { it in setOf("light", "dark", "system") },
        FONT_SCALE to { DECIMAL.matches(it) && it.toDouble() in MIN_FONT_SCALE..MAX_FONT_SCALE },
        WEEK_START to { it in setOf("monday", "saturday", "sunday") },
        LANGUAGE to { it in setOf("vi", "en") },
        MOOD_ENABLED to { it in BOOLEANS },
        ON_THIS_DAY_ENABLED to { it in BOOLEANS },
    )

    /** The allowed keys. */
    val ALLOWED: Set<String> = RULES.keys

    /** Those the app keeps in `settings_secure`, and those it keeps outside the encrypted database (SPEC 3.5). */
    val IN_DATABASE: Set<String> = setOf(FONT_SCALE, WEEK_START, MOOD_ENABLED, ON_THIS_DAY_ENABLED)
    val OUTSIDE_DATABASE: Set<String> = setOf(THEME, LANGUAGE)

    /** True when [key] is allowed and [value] is one of its values. */
    fun isAllowed(key: String, value: String): Boolean = RULES[key]?.invoke(value) == true

    /** Writer side: every pair must be allowed, or [BackupException.InvalidContent] (the key is not in the message). */
    internal fun requireAllowed(settings: BackupSettings) {
        ensure(settings.values.all { (k, v) -> isAllowed(k, v) }) {
            BackupException.InvalidContent("Setting not allowed in a backup")
        }
    }

    /** Reader side: the allowed pairs only; the others (a newer app's settings, or a foreign file's) are dropped. */
    internal fun keepAllowed(settings: BackupSettings): BackupSettings =
        BackupSettings(settings.values.filter { (k, v) -> isAllowed(k, v) })
}
