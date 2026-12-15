package app.privatediary.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.privatediary.R

/**
 * The two bundled typefaces (docs/design/android-ui.md section 3), the same files as the desktop (SHA-256 in
 * SPEC 9.3, checked by `BundledFontsTest`), never fetched from the Internet: Be Vietnam Pro for the interface, Lora
 * for what the user writes. Every weight used has its own file, so nothing is faked.
 */
object DiaryFonts {
    val ui: FontFamily = FontFamily(
        Font(R.font.bevietnampro_regular, FontWeight.Normal),
        Font(R.font.bevietnampro_medium, FontWeight.Medium),
        Font(R.font.bevietnampro_semibold, FontWeight.SemiBold),
        Font(R.font.bevietnampro_bold, FontWeight.Bold),
    )

    val serif: FontFamily = FontFamily(
        Font(R.font.lora_regular, FontWeight.Normal),
        Font(R.font.lora_italic, FontWeight.Normal, FontStyle.Italic),
        Font(R.font.lora_semibold, FontWeight.SemiBold),
        Font(R.font.lora_bold, FontWeight.Bold),
        Font(R.font.lora_bolditalic, FontWeight.Bold, FontStyle.Italic),
    )
}

/** Styles outside the Material type scale (docs/design/android-ui.md section 3). All sizes in sp. */
@Immutable
data class DiaryTextStyles(
    /** Entry body, writing and reading: Lora 18 / 30. */
    val body: TextStyle,
    /** Entry title in the editor and the entry view: Lora 28 / 36, 600. */
    val entryTitle: TextStyle,
    /** Day number on a timeline card: Lora 26 / 28, 600. */
    val dayNumber: TextStyle,
    /** Upper-case group label ("THÁNG 12, 2026"): 12 / 16, 600, letter spacing 0.08 em. */
    val groupLabel: TextStyle,
    /** Recovery key groups: monospace 20. */
    val keyGroup: TextStyle,
)

val DiaryStyles: DiaryTextStyles = DiaryTextStyles(
    body = TextStyle(fontFamily = DiaryFonts.serif, fontSize = 18.sp, lineHeight = 30.sp),
    entryTitle = TextStyle(
        fontFamily = DiaryFonts.serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    dayNumber = TextStyle(
        fontFamily = DiaryFonts.serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 28.sp,
    ),
    groupLabel = TextStyle(
        fontFamily = DiaryFonts.ui,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.08.em,
    ),
    keyGroup = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 20.sp, lineHeight = 28.sp),
)

val LocalDiaryStyles = staticCompositionLocalOf { DiaryStyles }

/** The Material type scale in Be Vietnam Pro, with Lora for the large display titles. */
val DiaryTypography: Typography = Typography().let { base ->
    fun TextStyle.ui(weight: FontWeight = FontWeight.Normal) = copy(fontFamily = DiaryFonts.ui, fontWeight = weight)
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = DiaryFonts.serif),
        displayMedium = base.displayMedium.copy(fontFamily = DiaryFonts.serif),
        displaySmall = base.displaySmall.copy(
            fontFamily = DiaryFonts.serif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 32.sp,
            lineHeight = 40.sp,
        ),
        headlineLarge = base.headlineLarge.ui(FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.ui(FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.ui(FontWeight.SemiBold),
        titleLarge = base.titleLarge.ui(FontWeight.SemiBold).copy(fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = base.titleMedium.ui(FontWeight.SemiBold),
        titleSmall = base.titleSmall.ui(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.ui(),
        bodyMedium = base.bodyMedium.ui(),
        bodySmall = base.bodySmall.ui(),
        labelLarge = base.labelLarge.ui(FontWeight.Medium),
        labelMedium = base.labelMedium.ui(FontWeight.Medium),
        labelSmall = base.labelSmall.ui(FontWeight.Medium),
    )
}
