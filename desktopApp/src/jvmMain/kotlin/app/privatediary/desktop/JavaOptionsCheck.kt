package app.privatediary.desktop

import app.privatediary.desktop.ui.S
import javax.swing.JOptionPane
import javax.swing.SwingUtilities

/**
 * Review 7e-D L9: the JVM reads options from these environment variables, and `_JAVA_OPTIONS` even after the command
 * line, so a value set for another Java tool could undo the flags of the installed app (SPEC 9.2: no heap dump, no
 * crash file, no attach) or add an agent. The installed app (the shortcut passes `privatediary.sodium.library`) does
 * not start while one of them is set, and names it; a development run (`gradlew run`) is not concerned. This only
 * detects: the options took effect before main(), so an agent set on purpose has already run (review PR #154 I6).
 */
internal object JavaOptionsCheck {
    val VARIABLES: List<String> = listOf("_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS")

    /** The variables of [VARIABLES] set in [env], for an [installed] run; empty otherwise. */
    fun offending(
        env: Map<String, String> = System.getenv(),
        installed: Boolean = System.getProperty(INSTALLED_MARKER) != null,
    ): List<String> = if (!installed) emptyList() else VARIABLES.filter { !env[it].isNullOrBlank() }

    /** Names [variables] in a plain dialog and returns when it is closed. */
    fun tell(variables: List<String>) {
        val text = S.JAVA_OPTIONS_SET.format(variables.joinToString(", "))
        SwingUtilities.invokeAndWait {
            JOptionPane.showMessageDialog(null, text, S.APP_TITLE.text, JOptionPane.ERROR_MESSAGE)
        }
    }

    /** Set by the shortcut of the installed app only (SPEC 5.6). */
    private const val INSTALLED_MARKER = "privatediary.sodium.library"
}
