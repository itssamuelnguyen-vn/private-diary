package app.privatediary.desktop.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * The two typefaces of the desktop app (docs/design/desktop-ui.md section 3), bundled in the app's resources and
 * never fetched from the Internet: Be Vietnam Pro for the interface, Lora for what the user writes. Both are under
 * the SIL Open Font License (the licence files sit next to the fonts); the files are used exactly as published
 * (sources and SHA-256 in SPEC 9.3). Every weight used has its own file, so Compose never fakes bold or italic.
 */
object AppFonts {
    /** Resource folder of the font files. */
    const val DIRECTORY: String = "fonts"

    /** Every bundled font file with the weight and style it provides. */
    val FILES: List<FontFile> = listOf(
        FontFile("BeVietnamPro-Regular.ttf", FontWeight.Normal, FontStyle.Normal),
        FontFile("BeVietnamPro-Medium.ttf", FontWeight.Medium, FontStyle.Normal),
        FontFile("BeVietnamPro-SemiBold.ttf", FontWeight.SemiBold, FontStyle.Normal),
        FontFile("BeVietnamPro-Bold.ttf", FontWeight.Bold, FontStyle.Normal),
        FontFile("Lora-Regular.ttf", FontWeight.Normal, FontStyle.Normal),
        FontFile("Lora-Italic.ttf", FontWeight.Normal, FontStyle.Italic),
        FontFile("Lora-SemiBold.ttf", FontWeight.SemiBold, FontStyle.Normal),
        FontFile("Lora-Bold.ttf", FontWeight.Bold, FontStyle.Normal),
        FontFile("Lora-BoldItalic.ttf", FontWeight.Bold, FontStyle.Italic),
    )

    /** Be Vietnam Pro: buttons, labels, lists, dialog titles. */
    val ui: FontFamily by lazy { family("BeVietnamPro-") }

    /** Lora: entry title and body, day numbers, the lock screen title. */
    val serif: FontFamily by lazy { family("Lora-") }

    /** The bytes of a bundled font file, or null if it is missing from the classpath. */
    fun read(fileName: String): ByteArray? =
        AppFonts::class.java.getResourceAsStream("/$DIRECTORY/$fileName")?.use { it.readBytes() }

    private fun family(prefix: String): FontFamily {
        val fonts: List<Font> = FILES.filter { it.fileName.startsWith(prefix) }.mapNotNull { file ->
            read(file.fileName)?.let { bytes ->
                androidx.compose.ui.text.platform.Font(file.fileName, bytes, file.weight, file.style)
            }
        }
        // A missing file never stops the app: the interface then falls back to the default typeface.
        return if (fonts.isEmpty()) FontFamily.Default else FontFamily(fonts)
    }

    /** One bundled font file. */
    class FontFile(val fileName: String, val weight: FontWeight, val style: FontStyle)
}
